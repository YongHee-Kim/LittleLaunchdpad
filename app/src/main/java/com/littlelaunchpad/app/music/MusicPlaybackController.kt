package com.littlelaunchpad.app.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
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
 *
 * While a song plays the controller holds audio focus. When another app or an instrument screen
 * takes the focus for good, the music stops, as the stop button would.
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
        /** Plays of the current song left, counting the one under way; 0 when repeat is off. */
        val repeatPlaysLeft: Int = 0,
    ) {
        val isRepeating: Boolean get() = repeatPlaysLeft > 0
        val currentTrack: MusicTrack? get() = if (status == Status.READY) tracks.getOrNull(index) else null
        val canPlay: Boolean get() = currentTrack != null
        val hasPrevious: Boolean get() = canPlay
        val hasNext: Boolean get() = canPlay

        /** This state with song [newIndex] selected. Repeat belongs to one song, so a change ends it. */
        fun at(newIndex: Int): State =
            copy(index = newIndex, repeatPlaysLeft = if (newIndex == index) repeatPlaysLeft else 0)
    }

    interface Listener {
        fun onMusicStateChanged(state: State)

        /** A song could not be played and was skipped. */
        fun onMusicTrackFailed() {}
    }

    private const val REPEAT_PLAYS = 5

    private val mainHandler = Handler(Looper.getMainLooper())

    /** One background thread for folder listing. */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "music-worker").apply { isDaemon = true }
    }

    private lateinit var appContext: Context
    private lateinit var folderStore: MusicFolderStore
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
    private var focusRequest: AudioFocusRequest? = null

    fun init(context: Context) {
        if (!::appContext.isInitialized) {
            appContext = context.applicationContext
            folderStore = MusicFolderStore(appContext)
        }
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

    /** Rescans [treeUri] and starts the last song played there if it is still available. */
    fun open(treeUri: Uri) {
        stopPlayer()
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
                if (tracks.isNullOrEmpty()) {
                    val status = if (tracks == null) Status.ACCESS_LOST else Status.EMPTY
                    setState(State(status = status, folder = treeUri))
                    return@post
                }
                val lastPlayed = folderStore.lastPlayedDocumentId(treeUri)
                val resumeIndex = tracks.indexOfFirst { it.documentId == lastPlayed }
                setState(
                    State(
                        status = Status.READY,
                        folder = treeUri,
                        tracks = tracks,
                        index = resumeIndex.coerceAtLeast(0),
                    ),
                )
                if (resumeIndex >= 0) play()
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
        releaseAudioFocus()
        if (state.isPlaying) setState(state.copy(isPlaying = false))
    }

    /** Selects the previous song, wrapping to the last while keeping the playing or stopped state. */
    fun previous() {
        if (state.hasPrevious) select(if (state.index == 0) state.tracks.lastIndex else state.index - 1)
    }

    /** Selects the next song, wrapping to the first while keeping the playing or stopped state. */
    fun next() {
        if (state.hasNext) select((state.index + 1) % state.tracks.size)
    }

    /**
     * Turns repeat on or off for the current song. On plays it [REPEAT_PLAYS] times in all,
     * counting the play under way, then turns itself off. A play cut short by Stop does not count.
     */
    fun toggleRepeat() {
        if (!state.canPlay) return
        setState(state.copy(repeatPlaysLeft = if (state.isRepeating) 0 else REPEAT_PLAYS))
    }

    /** Position in the current song, in milliseconds. */
    val positionMs: Long
        get() = if (state.isPlaying) player?.time?.coerceAtLeast(0L) ?: 0L else 0L

    private fun select(index: Int) {
        if (state.isPlaying) startFrom(index) else setState(state.at(index))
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
                holdAudioFocus()
                setState(state.at(i).copy(isPlaying = true))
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
        releaseAudioFocus()
        setState(state.copy(index = 0, isPlaying = false, repeatPlaysLeft = 0))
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
        if (state.isRepeating) {
            val left = state.repeatPlaysLeft - 1
            setState(state.copy(repeatPlaysLeft = left))
            if (left > 0) {
                startFrom(state.index)
                return
            }
        }
        if (state.index < state.tracks.lastIndex) startFrom(state.index + 1) else stop()
    }

    private fun onTrackPlaying(token: Int) {
        if (token != playToken || !state.isPlaying) return
        val folder = state.folder ?: return
        val track = state.currentTrack ?: return
        folderStore.rememberLastPlayed(folder, track.documentId)
    }

    private fun onTrackError(token: Int) {
        if (token != playToken || !state.isPlaying) return
        startFrom(state.index + 1)
        notifyTrackFailed()
    }

    private fun release() {
        generation++
        stopPlayer()
        releaseAudioFocus()
        player?.release()
        player = null
        libVlc?.release()
        libVlc = null
        state = State()
    }

    private fun holdAudioFocus() {
        if (focusRequest != null) return
        val manager = appContext.getSystemService(AudioManager::class.java) ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener({ change ->
                // Short interruptions such as notifications are left alone.
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    focusRequest = null
                    stop()
                }
            }, mainHandler)
            .build()
        manager.requestAudioFocus(request)
        focusRequest = request
    }

    private fun releaseAudioFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        appContext.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request)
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

    /** Forwards one song's playback events to the main thread, tagged with its token. */
    private class TrackEvents(private val token: Int) : MediaPlayer.EventListener {
        override fun onEvent(event: MediaPlayer.Event?) {
            when (event?.type) {
                MediaPlayer.Event.Playing -> mainHandler.post { onTrackPlaying(token) }
                MediaPlayer.Event.EndReached -> mainHandler.post { onTrackEnded(token) }
                MediaPlayer.Event.EncounteredError -> mainHandler.post { onTrackError(token) }
            }
        }
    }
}
