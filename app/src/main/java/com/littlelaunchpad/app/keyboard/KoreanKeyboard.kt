package com.littlelaunchpad.app.keyboard

import android.view.KeyEvent

/**
 * The physical two-set (두벌식) Korean layout. Lookups use the physical key, never the
 * character the IME would produce, so the playground behaves the same in any input language.
 */
object KoreanKeyboard {

    /** Unshifted and shifted jamo printed on each letter key of a two-set keyboard. */
    private val jamo: Map<Char, Pair<String, String>> = mapOf(
        'q' to ("ㅂ" to "ㅃ"), 'w' to ("ㅈ" to "ㅉ"), 'e' to ("ㄷ" to "ㄸ"),
        'r' to ("ㄱ" to "ㄲ"), 't' to ("ㅅ" to "ㅆ"), 'y' to ("ㅛ" to "ㅛ"),
        'u' to ("ㅕ" to "ㅕ"), 'i' to ("ㅑ" to "ㅑ"), 'o' to ("ㅐ" to "ㅒ"),
        'p' to ("ㅔ" to "ㅖ"), 'a' to ("ㅁ" to "ㅁ"), 's' to ("ㄴ" to "ㄴ"),
        'd' to ("ㅇ" to "ㅇ"), 'f' to ("ㄹ" to "ㄹ"), 'g' to ("ㅎ" to "ㅎ"),
        'h' to ("ㅗ" to "ㅗ"), 'j' to ("ㅓ" to "ㅓ"), 'k' to ("ㅏ" to "ㅏ"),
        'l' to ("ㅣ" to "ㅣ"), 'z' to ("ㅋ" to "ㅋ"), 'x' to ("ㅌ" to "ㅌ"),
        'c' to ("ㅊ" to "ㅊ"), 'v' to ("ㅍ" to "ㅍ"), 'b' to ("ㅠ" to "ㅠ"),
        'n' to ("ㅜ" to "ㅜ"), 'm' to ("ㅡ" to "ㅡ"),
    )

    /**
     * Linux evdev scan codes of the letter keys (KEY_Q = 16 ... KEY_M = 50). Bluetooth and USB
     * keyboards both report these, and unlike key codes they ignore the keyboard layout chosen
     * in Android settings.
     */
    private val scanCodeLetters: Map<Int, Char> = buildMap {
        "qwertyuiop".forEachIndexed { i, c -> put(16 + i, c) }
        "asdfghjkl".forEachIndexed { i, c -> put(30 + i, c) }
        "zxcvbnm".forEachIndexed { i, c -> put(44 + i, c) }
    }

    /** The physical letter key, by scan code first and Android key code as a fallback. */
    fun physicalLetter(scanCode: Int, keyCode: Int): Char? =
        scanCodeLetters[scanCode]
            ?: if (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
                'a' + (keyCode - KeyEvent.KEYCODE_A)
            } else {
                null
            }

    /** The jamo on [letter] (a lowercase a–z key), with or without Shift. */
    fun jamoFor(letter: Char, shift: Boolean): String {
        val pair = jamo.getValue(letter)
        return if (shift) pair.second else pair.first
    }

    /**
     * Resolves an ordinary key press against [animals], whose properties follow
     * KeyBoardPlayGround.json: a lowercase letter is the key alone, an uppercase letter is Shift
     * with that key, and any other key is named by the character it types.
     *
     * Shift with a key whose jamo does not change (Shift+S is still ㄴ) falls back to the
     * unshifted entry, as typing on a two-set keyboard would.
     */
    fun resolve(
        letter: Char?,
        character: Char?,
        shift: Boolean,
        animals: Map<String, AnimalEntry>,
    ): KeyPress? {
        if (letter != null) {
            val label = jamoFor(letter, shift)
            val property = if (shift) letter.uppercase() else letter.toString()
            val sameWithoutShift = shift && label == jamoFor(letter, shift = false)
            val entryKey = when {
                property in animals -> property
                sameWithoutShift && letter.toString() in animals -> letter.toString()
                else -> null
            }
            val shownLabel = entryKey?.let { animals.getValue(it).keyLabel } ?: label
            return KeyPress(shownLabel, entryKey)
        }
        if (character == null || !isPrintable(character)) return null
        val property = character.toString()
        val entryKey = property.takeIf { it in animals }
        return KeyPress(entryKey?.let { animals.getValue(it).keyLabel } ?: property, entryKey)
    }

    private fun isPrintable(c: Char) = !c.isWhitespace() && !c.isISOControl()
}

/** What an ordinary key press shows: its label and, when one is assigned, the animal's key. */
data class KeyPress(val label: String, val entryKey: String?)
