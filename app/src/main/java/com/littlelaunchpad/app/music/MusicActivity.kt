package com.littlelaunchpad.app.music

import android.content.ActivityNotFoundException
import android.graphics.RectF
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isInvisible
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.music.MusicPlaybackController.State
import com.littlelaunchpad.app.music.MusicPlaybackController.Status
import com.littlelaunchpad.app.music.agent.DrumInstrument
import com.littlelaunchpad.app.music.agent.DrumSoundPlayer
import com.littlelaunchpad.app.settings.agent.ScreenOrientation
import com.littlelaunchpad.app.ui.applySafeAreaPadding
import com.littlelaunchpad.app.ui.enableChildEdgeToEdge

/**
 * The basic music player screen (docs/00_mucisplayer/design.md). It reads
 * [MusicPlaybackController] state and sends button actions; the controller owns playback.
 *
 * On first use, or when folder access is lost, it opens Android's folder picker. Cancelling
 * the picker returns to the launcher.
 */
class MusicActivity : ComponentActivity(), MusicPlaybackController.Listener {

    private val controller = MusicPlaybackController
    private lateinit var folderStore: MusicFolderStore

    private lateinit var homeButton: MusicControlButton
    private lateinit var lockButton: MusicLockButton
    private lateinit var trackCountView: TextView
    private lateinit var instrumentButton: ImageButton
    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var previousButton: MusicControlButton
    private lateinit var playButton: MusicControlButton
    private lateinit var nextButton: MusicControlButton
    private var instrument: DrumInstrument? = null
    private var drumSounds: DrumSoundPlayer? = null

    /** While locked, every player button is dimmed and disabled and Back is ignored. */
    private var locked = false

    /** True between launching the folder picker and receiving its result. */
    private var awaitingFolder = false

    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri -> onFolderPicked(treeUri) }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (!locked) leavePlayer()
        }
    }

    override fun onStart() {
        super.onStart()
        ScreenOrientation.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableChildEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.music_activity)
        volumeControlStream = AudioManager.STREAM_MUSIC
        applySafeAreaPadding(findViewById(R.id.music_root))
        bindViews()
        onBackPressedDispatcher.addCallback(this, backCallback)

        locked = savedInstanceState?.getBoolean(STATE_LOCKED) ?: false
        awaitingFolder = savedInstanceState?.getBoolean(STATE_AWAITING_FOLDER) ?: false

        folderStore = MusicFolderStore(this)
        controller.init(applicationContext)
        controller.attach(this)
        if (!awaitingFolder) openSavedFolder(rescan = savedInstanceState == null)
        onMusicStateChanged(controller.state)
    }

    override fun onResume() {
        super.onResume()
        drumSounds = DrumSoundPlayer(this)
    }

    override fun onPause() {
        drumSounds?.release()
        drumSounds = null
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LOCKED, locked)
        outState.putBoolean(STATE_AWAITING_FOLDER, awaitingFolder)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        updateKeepScreenOn(controller.state.isPlaying, hasFocus)
    }

    override fun onDestroy() {
        controller.detach(this, finishing = isFinishing)
        super.onDestroy()
    }

    private fun bindViews() {
        homeButton = findViewById<MusicControlButton>(R.id.music_home_button).apply {
            setStyle(HOME_STYLE)
            setContent(R.drawable.ic_home, HOME_ICON, getString(R.string.music_home))
            setOnClickListener { if (!locked) leavePlayer() }
        }
        previousButton = findViewById<MusicControlButton>(R.id.music_previous_button).apply {
            setStyle(SIDE_STYLE)
            setContent(R.drawable.music_ic_previous, PREVIOUS_ICON, getString(R.string.music_previous))
            setOnClickListener { if (!locked) controller.previous() }
        }
        playButton = findViewById<MusicControlButton>(R.id.music_play_button).apply {
            setStyle(PLAY_STYLE)
            setOnClickListener { if (!locked) controller.togglePlayStop() }
        }
        nextButton = findViewById<MusicControlButton>(R.id.music_next_button).apply {
            setStyle(SIDE_STYLE)
            setContent(R.drawable.music_ic_next, NEXT_ICON, getString(R.string.music_next))
            setOnClickListener { if (!locked) controller.next() }
        }
        lockButton = findViewById<MusicLockButton>(R.id.music_lock_button).apply {
            onHoldComplete = {
                locked = !locked
                render(controller.state)
            }
        }
        trackCountView = findViewById(R.id.music_track_count)
        instrumentButton = findViewById<ImageButton>(R.id.music_instrument).apply {
            setOnClickListener {
                if (!locked) instrument?.let { drumSounds?.play(it) }
            }
        }
        titleView = findViewById(R.id.music_title)
        artistView = findViewById(R.id.music_artist)
    }

    // Folder setup

    private fun openSavedFolder(rescan: Boolean) {
        val treeUri = folderStore.load()
        when {
            treeUri == null || !folderStore.hasReadGrant(treeUri) -> launchFolderPicker(treeUri)
            rescan || !controller.isShowing(treeUri) -> controller.open(treeUri)
        }
    }

    private fun launchFolderPicker(previous: Uri?) {
        if (awaitingFolder) return
        controller.stop()
        try {
            pickFolder.launch(previous?.let(::initialLocation))
            awaitingFolder = true
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.music_picker_unavailable, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    /** The picker opens at the previous folder when that URI is still meaningful. */
    private fun initialLocation(treeUri: Uri): Uri? = try {
        DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun onFolderPicked(treeUri: Uri?) {
        awaitingFolder = false
        if (treeUri == null || !folderStore.adopt(treeUri)) {
            // Cancelled: back to the launcher; the picker appears again on the next visit.
            finish()
            return
        }
        controller.open(treeUri)
    }

    // Controller callbacks

    override fun onMusicStateChanged(state: State) {
        updateKeepScreenOn(state.isPlaying, hasWindowFocus())
        if (state.status == Status.ACCESS_LOST && !awaitingFolder) {
            launchFolderPicker(state.folder)
        }
        render(state)
    }

    private fun updateKeepScreenOn(isPlaying: Boolean, hasFocus: Boolean) {
        window.decorView.keepScreenOn = isPlaying && hasFocus
    }

    override fun onMusicTrackFailed() {
        // A failed song may mean the folder grant was revoked while the screen was open.
        val treeUri = controller.state.folder ?: return
        if (!folderStore.hasReadGrant(treeUri)) launchFolderPicker(treeUri)
    }

    // Rendering

    private fun render(state: State) {
        val track = state.currentTrack
        val title = if (state.status == Status.EMPTY) {
            getString(R.string.music_empty)
        } else {
            track?.title.orEmpty()
        }
        val artist = track?.let { it.artist ?: getString(R.string.music_unknown_artist) }.orEmpty()
        showText(titleView, title)
        showText(artistView, artist)
        renderInstrument(track?.displayName?.let(DrumInstrument::forFilename))
        val trackNumber = if (track == null) 0 else state.index + 1
        trackCountView.text = getString(R.string.music_track_count, trackNumber, state.tracks.size)

        if (state.isPlaying) {
            playButton.setContent(R.drawable.music_ic_stop, STOP_ICON, getString(R.string.music_stop))
        } else {
            playButton.setContent(R.drawable.music_ic_play, PLAY_ICON, getString(R.string.music_play))
        }

        val unlocked = !locked
        homeButton.isEnabled = unlocked
        previousButton.isEnabled = unlocked && state.hasPrevious
        playButton.isEnabled = unlocked && state.canPlay
        nextButton.isEnabled = unlocked && state.hasNext
        lockButton.setLocked(locked)
    }

    private fun renderInstrument(selected: DrumInstrument?) {
        if (instrument != selected) {
            instrument = selected
            instrumentButton.setImageResource(selected?.pictureRes ?: 0)
            instrumentButton.contentDescription = selected?.let {
                getString(R.string.music_instrument_action, getString(it.nameRes))
            }
        }
        instrumentButton.isInvisible = selected == null
        instrumentButton.isEnabled = selected != null && !locked
        instrumentButton.alpha = if (locked) MusicControlButton.DISABLED_ALPHA else 1f
    }

    /** One line, trailing dots on overflow; accessibility services get the full text. */
    private fun showText(view: TextView, text: String) {
        if (view.text.toString() != text) view.text = text
        view.contentDescription = text.ifEmpty { null }
    }

    /** Home and Back: stop and return to the launcher grid. */
    private fun leavePlayer() {
        controller.stop()
        finish()
    }

    private companion object {
        const val STATE_LOCKED = "music_locked"
        const val STATE_AWAITING_FOLDER = "music_awaiting_folder"

        // Button geometry in reference units of each button's own box
        // (from docs/00_mucisplayer/basic-player.svg).
        val HOME_STYLE = MusicControlButton.Style(
            refWidth = 85f, refHeight = 48f, cornerRadius = 16f,
            labelSize = 21f, labelCenterX = 63f, labelBaseline = 32f,
            colorRes = R.color.music_chip, pressedColorRes = R.color.music_chip_pressed,
        )
        val SIDE_STYLE = MusicControlButton.Style(
            refWidth = 98f, refHeight = 114f, cornerRadius = 27f,
            labelSize = 24f, labelCenterX = 49f, labelBaseline = 92f,
            colorRes = R.color.music_side, pressedColorRes = R.color.music_side_pressed,
        )
        val PLAY_STYLE = MusicControlButton.Style(
            refWidth = 144f, refHeight = 144f, cornerRadius = 40f,
            labelSize = 30f, labelCenterX = 72f, labelBaseline = 120f,
            colorRes = R.color.music_play, pressedColorRes = R.color.music_play_pressed,
        )
        val HOME_ICON = RectF(8f, 7f, 42f, 41f)
        val PREVIOUS_ICON = RectF(31f, 23f, 65f, 55f)
        val NEXT_ICON = RectF(33f, 23f, 67f, 55f)
        val PLAY_ICON = RectF(49.5f, 24f, 102.5f, 77f)
        val STOP_ICON = RectF(45.5f, 24f, 98.5f, 77f)
    }
}
