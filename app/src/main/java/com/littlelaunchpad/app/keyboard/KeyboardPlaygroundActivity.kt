package com.littlelaunchpad.app.keyboard

import com.littlelaunchpad.app.settings.agent.BackBlocker
import com.littlelaunchpad.app.settings.agent.ScreenOrientation
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.littlelaunchpad.app.R
import com.littlelaunchpad.app.music.MusicControlButton
import com.littlelaunchpad.app.ui.applySafeAreaPadding
import com.littlelaunchpad.app.ui.enableChildEdgeToEdge

/**
 * Keyboard Playground (docs/02_KeyboardPlayGround/design.md). Each press on a connected
 * physical keyboard, Bluetooth or USB, shows the key on the two-set Korean layout and, for an
 * assigned key, the animal's picture, Korean name and sound from KeyBoardPlayGround.json.
 * The on-screen keyboard and other virtual input never play.
 */
class KeyboardPlaygroundActivity : ComponentActivity() {

    private lateinit var animals: Map<String, AnimalEntry>
    private lateinit var monitor: KeyboardConnectionMonitor
    private var sounds: AnimalSoundPlayer? = null

    private lateinit var keyView: TextView
    private lateinit var promptView: TextView
    private lateinit var pictureView: ImageView
    private lateinit var nameView: TextView

    private var connected = false

    /** The last key shown in the top strip, or null before the first press. */
    private var keyLabel: String? = null

    /** The property of the animal on screen, or null when no animal is shown. */
    private var animalKey: String? = null

    /** The decoded picture for [pictureFor], kept so repeats and rotation do not decode again. */
    private var pictureFor: String? = null
    private var pictureDrawable: Drawable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableChildEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.keyboard_activity)
        volumeControlStream = AudioManager.STREAM_MUSIC
        applySafeAreaPadding(findViewById(R.id.keyboard_root))
        BackBlocker.install(this)

        animals = AnimalCatalog.load(assets)
        monitor = KeyboardConnectionMonitor(this, ::onKeyboardsChanged)

        findViewById<MusicControlButton>(R.id.keyboard_home_button).apply {
            setStyle(HOME_STYLE)
            setContent(R.drawable.ic_home, HOME_ICON, getString(R.string.home))
            // Touch only: keyboard focus would let Space or Enter press 홈 by accident.
            isFocusable = false
            setOnClickListener { finish() }
        }
        keyView = findViewById(R.id.keyboard_key)
        promptView = findViewById(R.id.keyboard_prompt)
        pictureView = findViewById(R.id.keyboard_picture)
        nameView = findViewById(R.id.keyboard_name)

        keyLabel = savedInstanceState?.getString(STATE_KEY)
        animalKey = savedInstanceState?.getString(STATE_ANIMAL)?.takeIf { it in animals }
    }

    override fun onStart() {
        super.onStart()
        ScreenOrientation.applyTo(this)
        sounds = AnimalSoundPlayer(assets).apply {
            preload(animals.values.flatMap { it.sounds }.toSet())
        }
        monitor.start()
        onKeyboardsChanged()
    }

    override fun onPause() {
        sounds?.stop()
        super.onPause()
    }

    override fun onStop() {
        monitor.stop()
        sounds?.release()
        sounds = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_KEY, keyLabel)
        outState.putString(STATE_ANIMAL, animalKey)
    }

    private fun onKeyboardsChanged() {
        connected = monitor.isConnected
        if (!connected) {
            // Back to the prompt: forget the key and animal and go silent.
            keyLabel = null
            animalKey = null
            sounds?.stop()
        }
        render()
    }

    // Keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!monitor.accepts(event.deviceId)) return super.dispatchKeyEvent(event)

        val press = if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
            null // Shortcuts keep their usual meaning.
        } else {
            KoreanKeyboard.resolve(
                letter = KoreanKeyboard.physicalLetter(event.scanCode, event.keyCode),
                character = typedCharacter(event),
                shift = event.isShiftPressed,
                animals = animals,
            )
        }
        val firstDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0

        if (press == null) {
            // Special keys and shortcuts: show the key, then let Android handle it as usual.
            if (firstDown && !isShortcut(event)) showSpecialKey(event.keyCode)
            return super.dispatchKeyEvent(event)
        }
        // Ordinary keys belong to the playground: one response per press, repeats ignored.
        if (firstDown) onPress(press)
        return true
    }

    /** The character the key types on its own keyboard's layout, with Shift only. */
    private fun typedCharacter(event: KeyEvent): Char? {
        val code = event.getUnicodeChar(event.metaState and KeyEvent.META_SHIFT_MASK)
        if (code == 0 || code and KeyCharacterMap.COMBINING_ACCENT != 0) return null
        return code.toChar()
    }

    private fun isShortcut(event: KeyEvent) =
        (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) &&
            !KeyEvent.isModifierKey(event.keyCode)

    private fun onPress(press: KeyPress) {
        keyLabel = press.label
        val entry = press.entryKey?.let(animals::get)
        animalKey = press.entryKey.takeIf { entry != null }
        if (entry != null && entry.sounds.isNotEmpty()) sounds?.play(entry.sounds) else sounds?.stop()
        render()
    }

    private fun showSpecialKey(keyCode: Int) {
        keyLabel = specialLabel(keyCode)
        render()
    }

    private fun specialLabel(keyCode: Int): String {
        val res = when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> R.string.keyboard_key_space
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> R.string.keyboard_key_enter
            KeyEvent.KEYCODE_DEL -> R.string.keyboard_key_backspace
            KeyEvent.KEYCODE_FORWARD_DEL -> R.string.keyboard_key_delete
            KeyEvent.KEYCODE_TAB -> R.string.keyboard_key_tab
            KeyEvent.KEYCODE_ESCAPE -> R.string.keyboard_key_escape
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> R.string.keyboard_key_shift
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> R.string.keyboard_key_ctrl
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> R.string.keyboard_key_alt
            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> R.string.keyboard_key_meta
            KeyEvent.KEYCODE_CAPS_LOCK -> R.string.keyboard_key_caps_lock
            KeyEvent.KEYCODE_KANA, KeyEvent.KEYCODE_LANGUAGE_SWITCH -> R.string.keyboard_key_hangul
            KeyEvent.KEYCODE_EISU -> R.string.keyboard_key_hanja
            KeyEvent.KEYCODE_MOVE_HOME -> R.string.keyboard_key_home
            KeyEvent.KEYCODE_MOVE_END -> R.string.keyboard_key_end
            KeyEvent.KEYCODE_PAGE_UP -> R.string.keyboard_key_page_up
            KeyEvent.KEYCODE_PAGE_DOWN -> R.string.keyboard_key_page_down
            KeyEvent.KEYCODE_INSERT -> R.string.keyboard_key_insert
            KeyEvent.KEYCODE_BACK -> R.string.keyboard_key_back
            KeyEvent.KEYCODE_MENU -> R.string.keyboard_key_menu
            KeyEvent.KEYCODE_VOLUME_UP -> R.string.keyboard_key_volume_up
            KeyEvent.KEYCODE_VOLUME_DOWN -> R.string.keyboard_key_volume_down
            KeyEvent.KEYCODE_VOLUME_MUTE -> R.string.keyboard_key_mute
            else -> 0
        }
        if (res != 0) return getString(res)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> "←"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
            KeyEvent.KEYCODE_DPAD_UP -> "↑"
            KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F${keyCode - KeyEvent.KEYCODE_F1 + 1}"
            else -> KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
        }
    }

    // Rendering

    private fun render() {
        val label = keyLabel
        val entry = animalKey?.let(animals::get)
        when {
            !connected -> showPrompt(R.string.keyboard_connect)
            label == null -> showPrompt(R.string.keyboard_press)
            else -> {
                promptView.visibility = View.INVISIBLE
                keyView.text = label
                keyView.visibility = View.VISIBLE
            }
        }
        if (!connected || label == null) keyView.visibility = View.INVISIBLE

        if (connected && entry != null) {
            val picture = pictureOf(entry)
            pictureView.setImageDrawable(picture)
            pictureView.visibility = if (picture != null) View.VISIBLE else View.INVISIBLE
            nameView.text = entry.name
            nameView.visibility = View.VISIBLE
        } else {
            pictureView.setImageDrawable(null)
            pictureView.visibility = View.INVISIBLE
            nameView.text = ""
            nameView.visibility = View.INVISIBLE
        }
    }

    private fun showPrompt(textRes: Int) {
        promptView.setText(textRes)
        promptView.visibility = View.VISIBLE
    }

    /** The picture file when one is set and readable, otherwise the text placeholder. */
    private fun pictureOf(entry: AnimalEntry): Drawable? {
        val id = "${entry.image}|${entry.placeholder}"
        if (pictureFor == id) return pictureDrawable
        val bitmap = entry.image?.let { AnimalCatalog.loadImage(assets, it, MAX_PICTURE_SIDE) }
        pictureDrawable = when {
            bitmap != null -> BitmapDrawable(resources, bitmap)
            entry.placeholder != null -> TextPictureDrawable(entry.placeholder)
            else -> null
        }
        pictureFor = id
        return pictureDrawable
    }

    private companion object {
        const val STATE_KEY = "keyboard_key"
        const val STATE_ANIMAL = "keyboard_animal"
        const val MAX_PICTURE_SIDE = 1024

        // The music player's 홈 chip (docs/00_mucisplayer/basic-player.svg), so 홈 looks and
        // sits the same in every activity.
        val HOME_STYLE = MusicControlButton.Style(
            refWidth = 85f, refHeight = 48f, cornerRadius = 16f,
            labelSize = 21f, labelCenterX = 63f, labelBaseline = 32f,
            colorRes = R.color.music_chip, pressedColorRes = R.color.music_chip_pressed,
        )
        val HOME_ICON = RectF(8f, 7f, 42f, 41f)
    }
}
