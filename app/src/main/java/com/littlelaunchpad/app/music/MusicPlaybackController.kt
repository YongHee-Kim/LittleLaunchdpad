package com.littlelaunchpad.app.music

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.annotation.MainThread
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Owns the queue, the current song, its position and the playing state, outside any screen.
 * Layouts read [state] and send button actions; a later layout can reuse this controller and
 * keep the current song and playing state when the parent switches layouts.
 *
 * All public methods run on the main thread. Playback uses LibVLC (stable 3.x API).
 */
@MainThread
object MusicPlaybackController {

    enum class Status {
        /** Nothing opened yet, or released after the player closed. */
        IDLE,

        /** Listing the folder. */
        SCANNING,

        /** The queue has at least one song. */
        READY,

        /** The folder has no songs. */
        EMPTY,

        /** The folder could not be listed; setup must run again. */
        ACCESS_LOST,
    }

    data class State(
        val status: Status = Status.IDLE,
        val folder: Uri? = null,
        val tracks: List<MusicTrack> = emptyList(),
        val index: Int = 0,
        val isPlaying: Boolean = false,
    ) {
        val currentTrack: MusicTrack? get() = if (status == Status.READY) tracks.getOrNull(index) else null
        val canPlay: Boolean get() = currentTrack != null
        val hasPrevious: Boolean get() = canPlay && index > 0
        val hasNext: Boolean get() = canPlay && index < tracks.lastIndex
    }

    interface Listener {
        fun onMusicStateChanged(state: State)

        /** A song could not be played and was skipped. */
        fun onMusicTrackFailed() {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** One background thread for folder listing and tag reading, in order. */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "music-worker").apply { isDaemon = true }
    }

    private lateinit var appContext: Context
    private val listeners = ArrayList<Listener>()

    var state = State()
        private set

    /** Incremented on every open and release so stale background results are dropped. */
    private var generation = 0

    /** Incremented whenever the playing media changes so stale LibVLC events are dropped. */
    private var playToken = 0

    private var libVlc: LibVLC? = null
    private var player: MediaPlayer? = null
    private var openFile: ParcelFileDescriptor? = null

    private val infoCache = HashMap<String, MusicTrackInfo>()
    private val infoLoading = HashSet<String>()

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    fun attach(listener: Listener) {
        if (listener !in listeners) listeners += listener
    }

    /** When the last screen leaves for good, playback stops and native resources are freed. */
    fun detach(listener: Listener, finishing: Boolean) {
        listeners -= listener
        if (finishing && listeners.isEmpty()) release()
    }

    /** True if [treeUri] is already open, e.g. when a screen is recreated on rotation. */
    fun isShowing(treeUri: Uri): Boolean =
        state.folder == treeUri && (state.status == Status.SCANNING ||
            state.status == Status.READY || state.status == Status.EMPTY)

    /** Stops playback and rescans [treeUri]. Selects the first song and waits for Play. */
    fun open(treeUri: Uri) {
        stopPlayer()
        infoCache.clear()
        infoLoading.clear()
        val scan = ++generation
        setState(State(status = Status.SCANNING, folder = treeUri))
        val resolver = appContext.contentResolver
        worker.execute {
            val tracks = try {
                MusicLibraryScanner.scan(resolver, treeUri)
            } catch (e: MusicLibraryScanner.AccessLostException) {
                null
            }
            mainHandler.post {
                if (scan != generation) return@post
                setState(
                    when {
                        tracks == null -> State(status = Status.ACCESS_LOST, folder = treeUri)
                        tracks.isEmpty() -> State(status = Status.EMPTY, folder = treeUri)
                        else -> State(status = Status.READY, folder = treeUri, tracks = tracks)
                    },
                )
            }
        }
    }

    fun togglePlayStop() {
        if (state.isPlaying) stop() else play()
    }

    /** Starts the selected song from its beginning. */
    fun play() {
        if (!state.canPlay || state.isPlaying) return
        startFrom(state.index)
    }

    /** Goes silent; the selected song will start again from its beginning. */
    fun stop() {
        stopPlayer()
        if (state.isPlaying) setState(state.copy(isPlaying = false))
    }

    /** Selects the previous song from its beginning, keeping the playing or stopped state. */
    fun previous() {
        if (state.hasPrevious) select(state.index - 1)
    }

    /** Selects the next song from its beginning, keeping the playing or stopped state. */
    fun next() {
        if (state.hasNext) select(state.index + 1)
    }

    /** Position in the current song, in milliseconds. */
    val positionMs: Long
        get() = if (state.isPlaying) player?.time?.coerceAtLeast(0L) ?: 0L else 0L

    /**
     * Cached tags for [track], or null while they are read; listeners are notified when
     * they arrive.
     */
    fun trackInfo(track: MusicTrack): MusicTrackInfo? {
        val key = track.uri.toString()
        infoCache[key]?.let { return it }
        if (infoLoading.add(key)) {
            val requested = generation
            worker.execute {
                val info = MusicMetadataReader.read(appContext, track.uri)
                mainHandler.post {
                    if (requested != generation) return@post
                    infoLoading -= key
                    infoCache[key] = info
                    setState(state)
                }
            }
        }
        return null
    }

    private fun select(index: Int) {
        if (state.isPlaying) startFrom(index) else setState(state.copy(index = index))
    }

    /**
     * Plays the first song at or after [start] that opens. When none is left, stops and
     * selects the first song.
     */
    private fun startFrom(start: Int) {
        val tracks = state.tracks
        var failed = false
        var i = start
        while (i < tracks.size) {
            if (startTrack(tracks[i])) {
                setState(state.copy(index = i, isPlaying = true))
                if (failed) notifyTrackFailed()
                return
            }
            failed = true
            i++
        }
        stopAtQueueEnd()
        if (failed) notifyTrackFailed()
    }

    private fun stopAtQueueEnd() {
        stopPlayer()
        setState(state.copy(index = 0, isPlaying = false))
    }

    private fun startTrack(track: MusicTrack): Boolean {
        stopPlayer()
        val file = try {
            appContext.contentResolver.openFileDescriptor(track.uri, "r")
        } catch (e: Exception) {
            null
        } ?: return false
        return try {
            val vlc = libVlc ?: LibVLC(appContext, arrayListOf("--no-video")).also { libVlc = it }
            val mediaPlayer = player ?: MediaPlayer(vlc).also { player = it }
            val media = Media(vlc, file.fileDescriptor)
            media.addOption(":no-video")
            mediaPlayer.setMedia(media)
            media.release() // the player keeps its own reference
            openFile = file
            mediaPlayer.setEventListener(TrackEvents(++playToken))
            mediaPlayer.play()
            true
        } catch (e: Exception) {
            closeQuietly(file)
            openFile = null
            false
        }
    }

    private fun stopPlayer() {
        playToken++
        player?.let {
            it.setEventListener(null as MediaPlayer.EventListener?)
            it.stop()
        }
        openFile?.let(::closeQuietly)
        openFile = null
    }

    private fun onTrackEnded(token: Int) {
        if (token != playToken || !state.isPlaying) return
        if (state.index < state.tracks.lastIndex) startFrom(state.index + 1) else stopAtQueueEnd()
    }

    private fun onTrackError(token: Int) {
        if (token != playToken || !state.isPlaying) return
        startFrom(state.index + 1)
        notifyTrackFailed()
    }

    private fun release() {
        generation++
        stopPlayer()
        player?.release()
        player = null
        libVlc?.release()
        libVlc = null
        infoCache.clear()
        infoLoading.clear()
        state = State()
    }

    private fun setState(newState: State) {
        state = newState
        for (listener in listeners.toList()) listener.onMusicStateChanged(newState)
    }

    private fun notifyTrackFailed() {
        for (listener in listeners.toList()) listener.onMusicTrackFailed()
    }

    private fun closeQuietly(file: ParcelFileDescriptor) {
        try {
            file.close()
        } catch (_: Exception) {
        }
    }

    /** Forwards one song's end and error events to the main thread, tagged with its token. */
    private class TrackEvents(private val token: Int) : MediaPlayer.EventListener {
        override fun onEvent(event: MediaPlayer.Event?) {
            when (event?.type) {
                MediaPlayer.Event.EndReached -> mainHandler.post { onTrackEnded(token) }
                MediaPlayer.Event.EncounteredError -> mainHandler.post { onTrackError(token) }
            }
        }
    }
}
