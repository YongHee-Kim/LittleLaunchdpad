package com.littlelaunchpad.app.keyboard

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

class KeyboardPlaygroundTest {

    private val assetDir = File("src/main/assets/${AnimalCatalog.ASSET_DIR}")
    private val animals: Map<String, AnimalEntry> by lazy {
        AnimalCatalog.parse(File(assetDir, AnimalCatalog.CONFIG_FILE).readText(Charsets.UTF_8))
    }

    /** All 19 initial consonants and the physical key (uppercase = Shift) that types each. */
    private val consonants = mapOf(
        "r" to "ㄱ", "R" to "ㄲ", "s" to "ㄴ", "e" to "ㄷ", "E" to "ㄸ", "f" to "ㄹ",
        "a" to "ㅁ", "q" to "ㅂ", "Q" to "ㅃ", "t" to "ㅅ", "T" to "ㅆ", "d" to "ㅇ",
        "w" to "ㅈ", "W" to "ㅉ", "c" to "ㅊ", "z" to "ㅋ", "x" to "ㅌ", "v" to "ㅍ",
        "g" to "ㅎ",
    )

    @Test
    fun configAssignsAnAnimalToEveryConsonant() {
        assertEquals(consonants.keys, animals.keys)
        for ((property, jamo) in consonants) {
            val entry = animals.getValue(property)
            assertEquals("keyLabel of $property", jamo, entry.keyLabel)
            val letter = property.lowercase().single()
            assertEquals(jamo, KoreanKeyboard.jamoFor(letter, shift = property[0].isUpperCase()))
            assertTrue("name of $property", entry.name.isNotBlank())
            assertTrue("picture of $property", entry.image != null)
        }
    }

    @Test
    fun everyConfiguredFileExists() {
        for ((property, entry) in animals) {
            assertTrue("sound of $property", entry.sounds.isNotEmpty())
            for (path in entry.sounds + listOfNotNull(entry.image)) {
                assertTrue("$property -> $path", File(assetDir, path).isFile)
            }
        }
    }

    @Test
    fun everyPictureDecodesAndIsItsOwn() {
        val pictures = animals.mapValues { it.value.image!! }
        // 19 species, 19 different files.
        assertEquals(pictures.size, pictures.values.toSet().size)
        for ((property, path) in pictures) {
            val image = ImageIO.read(File(assetDir, path))
            assertTrue("$property -> $path decodes", image != null && image.width > 0 && image.height > 0)
            // Sharp on a tablet, but never so large that decoding needs sampling.
            val longest = maxOf(image!!.width, image.height)
            assertTrue("$property -> $path is ${longest}px", longest in 512..1024)
        }
    }

    @Test
    fun everySoundAndPictureHasACredit() {
        val audio = creditedFiles("AudioCredits.json")
        for (path in animals.values.flatMap { it.sounds }) {
            assertTrue("credit for $path", path in audio)
        }
        val images = creditedFiles("ImageCredits.json")
        for (path in animals.values.mapNotNull { it.image }) {
            assertTrue("credit for $path", path in images)
        }
    }

    /** Files listed in a credits file, after checking each entry names its source and license. */
    private fun creditedFiles(name: String): Set<String> {
        val array = org.json.JSONArray(File(assetDir, name).readText(Charsets.UTF_8))
        return (0 until array.length()).map { i ->
            val credit = array.getJSONObject(i)
            assertTrue("$name #$i source", credit.getString("source").startsWith("https://"))
            assertTrue("$name #$i license", credit.getString("license").isNotBlank())
            credit.getString("file")
        }.toSet()
    }

    @Test
    fun physicalKeyComesFromScanCodeBeforeKeyCode() {
        // KEY_R is scan code 19; a remapping layout may report another key code for it.
        assertEquals('r', KoreanKeyboard.physicalLetter(19, KeyEvent.KEYCODE_T))
        assertEquals('q', KoreanKeyboard.physicalLetter(16, 0))
        assertEquals('m', KoreanKeyboard.physicalLetter(50, 0))
        assertEquals('a', KoreanKeyboard.physicalLetter(0, KeyEvent.KEYCODE_A))
        assertNull(KoreanKeyboard.physicalLetter(2, KeyEvent.KEYCODE_1))
    }

    @Test
    fun shiftChoosesTheDoubleConsonant() {
        assertEquals(KeyPress("ㄱ", "r"), resolve('r', shift = false))
        assertEquals(KeyPress("ㄲ", "R"), resolve('r', shift = true))
        assertEquals("까치", animals.getValue("R").name)
        assertEquals(KeyPress("ㅉ", "W"), resolve('w', shift = true))
    }

    @Test
    fun shiftWithAnUnchangedConsonantKeepsItsAnimal() {
        assertEquals(KeyPress("ㄴ", "s"), resolve('s', shift = true))
        assertEquals(KeyPress("ㅎ", "g"), resolve('g', shift = true))
    }

    @Test
    fun unassignedKeysShowTheirLabelWithoutAnAnimal() {
        assertEquals(KeyPress("ㅏ", null), resolve('k', shift = false))
        assertEquals(KeyPress("ㅐ", null), resolve('o', shift = false))
        assertEquals(KeyPress("ㅒ", null), resolve('o', shift = true))
        assertEquals(KeyPress("1", null), KoreanKeyboard.resolve(null, '1', false, animals))
        assertEquals(KeyPress("!", null), KoreanKeyboard.resolve(null, '!', true, animals))
    }

    @Test
    fun specialKeysAreNotPlaygroundPresses() {
        assertNull(KoreanKeyboard.resolve(null, ' ', false, animals))
        assertNull(KoreanKeyboard.resolve(null, '\n', false, animals))
        assertNull(KoreanKeyboard.resolve(null, '\t', false, animals))
        assertNull(KoreanKeyboard.resolve(null, null, false, animals))
    }

    @Test
    fun futureAssignmentsWorkForAnyKey() {
        val custom = AnimalCatalog.parse(
            """{"r": {"keyLabel": "ㄱ", "name": "개", "image": "dog.png", "sound": "sounds/dog.mp3"},
                "1": {"name": "하나", "image": null, "sound": []}}""",
        )
        assertEquals(KeyPress("ㄱ", "r"), KoreanKeyboard.resolve('r', 'r', false, custom))
        // No R entry, and Shift changes ㄱ to ㄲ, so Shift+R is unassigned here.
        assertEquals(KeyPress("ㄲ", null), KoreanKeyboard.resolve('r', 'R', true, custom))
        assertEquals(KeyPress("1", "1"), KoreanKeyboard.resolve(null, '1', false, custom))
        val dog = custom.getValue("r")
        assertEquals("개", dog.name)
        assertEquals("dog.png", dog.image)
        assertEquals(listOf("sounds/dog.mp3"), dog.sounds)
    }

    @Test
    fun parseSkipsUnnamedEntriesAndUnsafePaths() {
        val parsed = AnimalCatalog.parse(
            """{"a": {"keyLabel": "ㅁ", "image": null, "sound": []},
                "b": {"name": "벌", "image": "../secret.png", "sound": ["/etc/x.mp3", "sounds/bee.mp3"]}}""",
        )
        assertEquals(setOf("b"), parsed.keys)
        val bee = parsed.getValue("b")
        assertEquals("b", bee.keyLabel)
        assertNull(bee.image)
        assertEquals(listOf("sounds/bee.mp3"), bee.sounds)
    }

    @Test
    fun onlyConnectedPhysicalKeyboardsCanPlay() {
        val bluetoothOrUsb = KeyboardInfo(7, isVirtual = false, isAlphabetic = true, isExternal = true, isEnabled = true)
        assertTrue(bluetoothOrUsb.canPlay())
        // Before API 29 Android cannot say whether a keyboard is external.
        assertTrue(bluetoothOrUsb.copy(isExternal = null).canPlay())
        // The on-screen keyboard and adb input arrive from a virtual device.
        assertFalse(bluetoothOrUsb.copy(isVirtual = true).canPlay())
        // Built-in buttons and keypads.
        assertFalse(bluetoothOrUsb.copy(isExternal = false).canPlay())
        assertFalse(bluetoothOrUsb.copy(isAlphabetic = false).canPlay())
        assertFalse(bluetoothOrUsb.copy(isEnabled = false).canPlay())
    }

    @Test
    fun debugBuildsAlsoAcceptABuiltInFullKeyboard() {
        // The emulator's "qwerty2", which carries the PC keyboard.
        val emulatorKeyboard = KeyboardInfo(1, isVirtual = false, isAlphabetic = true, isExternal = false, isEnabled = true)
        assertFalse(emulatorKeyboard.canPlay())
        assertTrue(emulatorKeyboard.canPlay(allowBuiltIn = true))
        // Still never the on-screen keyboard or a built-in keypad.
        assertFalse(emulatorKeyboard.copy(isVirtual = true).canPlay(allowBuiltIn = true))
        assertFalse(emulatorKeyboard.copy(isAlphabetic = false).canPlay(allowBuiltIn = true))
    }

    private fun resolve(letter: Char, shift: Boolean) =
        KoreanKeyboard.resolve(letter, if (shift) letter.uppercaseChar() else letter, shift, animals)
}
