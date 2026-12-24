package com.littlelaunchpad.app.instruments.agent.harmonica

import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.instruments.agent.audio.InstrumentAudioOutput
import com.littlelaunchpad.app.instruments.agent.audio.Mulberry32
import com.littlelaunchpad.app.instruments.agent.audio.PlayEngine
import com.littlelaunchpad.app.music.MusicControlButton
import com.littlelaunchpad.app.settings.agent.BackBlocker
import com.littlelaunchpad.app.ui.applySafeAreaPadding
import com.littlelaunchpad.app.ui.enableChildEdgeToEdge

/**
 * The harmonica (docs/03_Instruments/design.md), always in landscape. Touch a key to play it,
 * hold it to sustain the note, and slide along a row to move from note to note. A connected
 * keyboard plays too: the number row blows holes 1 to 10 and the row under it draws them.
 *
 * The starting set is a C harmonica in equal tuning, without bends or vibrato. Opening the
 * screen takes audio focus, which stops the music player; sound stops when the screen stops.
 */
class HarmonicaActivity : ComponentActivity() {

    private val notes = HarmonicaNotes()
    private var audio: InstrumentAudioOutput? = null
    private var focusRequest: AudioFocusRequest? = null

    private lateinit var harmonica: HarmonicaView
    private lateinit var message: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        enableChildEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.agent_instruments_harmonica_activity)
        volumeControlStream = AudioManager.STREAM_MUSIC
        applySafeAreaPadding(findViewById(R.id.harmonica_root))
        BackBlocker.install(this)

        findViewById<MusicControlButton>(R.id.harmonica_home_button).apply {
            setStyle(HOME_STYLE)
            setContent(R.drawable.ic_home, HOME_ICON, getString(R.string.home))
            // Touch only: keyboard focus would let Space or Enter press 홈 by accident.
            isFocusable = false
            setOnClickListener { finish() }
        }
        message = findViewById(R.id.harmonica_message)
        harmonica = findViewById<HarmonicaView>(R.id.harmonica_view).apply {
            notes = this@HarmonicaActivity.notes
            player = object : HarmonicaView.Player {
                override fun press(note: HarmonicaNote): Int = audio?.noteOn(note.frequency, TOUCH_BREATH) ?: 0
                override fun release(id: Int) {
                    audio?.noteOff(id)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        requestAudioFocus()
        message.visibility = View.INVISIBLE
        audio = InstrumentAudioOutput(this, ::createEngine, ::onSoundFailed).also { it.start() }
    }

    override fun onStop() {
        harmonica.releaseAll()
        audio?.stop()
        audio = null
        abandonAudioFocus()
        super.onStop()
    }

    /** Runs on the audio thread: the room, the breath noise and every key's wavetable. */
    private fun createEngine(sampleRate: Int): PlayEngine {
        val instrument = HarmonicaInstrument()
        val engine = PlayEngine(sampleRate, instrument, Mulberry32(System.nanoTime().toInt()))
        instrument.warmUp(engine.context, notes.frequencies)
        return engine
    }

    /** The screen stays usable without sound; 홈 still works. */
    private fun onSoundFailed() {
        harmonica.releaseAll()
        audio?.stop()
        audio = null
        message.visibility = View.VISIBLE
    }

    private fun requestAudioFocus() {
        val manager = getSystemService(AudioManager::class.java) ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                // A call or another app took the sound: let go of the held notes.
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    harmonica.releaseAll()
                }
            }
            .build()
        manager.requestAudioFocus(request)
        focusRequest = request
    }

    private fun abandonAudioFocus() {
        val request = focusRequest ?: return
        getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request)
        focusRequest = null
    }

    // Physical keyboard: 1–0 blow holes 1–10, Q–P draw them. Repeats are ignored.

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val slot = KEYS.indexOf(event.keyCode)
        if (slot < 0 || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
            return super.dispatchKeyEvent(event)
        }
        val hole = slot % HarmonicaNotes.HOLES + 1
        val blow = slot < HarmonicaNotes.HOLES
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) harmonica.pressFromKeyboard(event.keyCode, hole, blow)
            KeyEvent.ACTION_UP -> harmonica.releaseFromKeyboard(event.keyCode)
        }
        return true
    }

    private companion object {
        /** The site plays touches at full breath. */
        const val TOUCH_BREATH = 1.0

        val KEYS = intArrayOf(
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_0,
            KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_T,
            KeyEvent.KEYCODE_Y, KeyEvent.KEYCODE_U, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_O, KeyEvent.KEYCODE_P,
        )

        val HOME_STYLE = MusicControlButton.Style(
            refWidth = 85f, refHeight = 48f, cornerRadius = 16f,
            labelSize = 21f, labelCenterX = 63f, labelBaseline = 32f,
            colorRes = R.color.music_chip, pressedColorRes = R.color.music_chip_pressed,
        )
        val HOME_ICON = RectF(8f, 7f, 42f, 41f)
    }
}
