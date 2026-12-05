package com.littlelaunchpad.app.instruments.agent.harmonica

import kotlin.math.pow

/** One reed: a hole played by blowing or drawing, with its pitch and its place in the scale. */
data class HarmonicaNote(
    val hole: Int,
    val blow: Boolean,
    val midi: Int,
    val cents: Double,
    /** 0 = do, 1 = re, … 6 = ti, counted from the harmonica's key. */
    val degree: Int,
) {
    /** Computed as the site's touch handler does: the equal-tempered pitch, then the cents. */
    val frequency: Double get() = 440 * 2.0.pow((midi - 69) / 12.0) * 2.0.pow(cents / 1200)
}

/**
 * A 10-hole Richter harmonica as on tonalics.com: the C layout, shifted for other keys, in equal
 * or just tuning (docs/03_Instruments/sound-synthesis.md, Harmonica). The starting set is the C
 * harmonica in equal tuning.
 */
class HarmonicaNotes(val keyShift: Int = 0, val just: Boolean = false) {

    val blow: List<HarmonicaNote> = (0 until HOLES).map { note(it, blow = true) }
    val draw: List<HarmonicaNote> = (0 until HOLES).map { note(it, blow = false) }

    /** Every pitch the harmonica can play, for warming up the synthesizer. */
    val frequencies: List<Double> get() = (blow + draw).map { it.frequency }

    private fun note(index: Int, blow: Boolean): HarmonicaNote {
        val midi = (if (blow) BLOW_MIDI else DRAW_MIDI)[index] + keyShift
        val cents = if (just) (if (blow) BLOW_JUST_CENTS else DRAW_JUST_CENTS)[index] else 0.0
        val degree = DEGREES.getValue(((if (blow) BLOW_MIDI else DRAW_MIDI)[index] - 60).mod(12))
        return HarmonicaNote(hole = index + 1, blow = blow, midi = midi, cents = cents, degree = degree)
    }

    companion object {
        const val HOLES = 10

        private val BLOW_MIDI = intArrayOf(60, 64, 67, 72, 76, 79, 84, 88, 91, 96)
        private val DRAW_MIDI = intArrayOf(62, 67, 71, 74, 77, 81, 83, 86, 89, 93)
        private val BLOW_JUST_CENTS = doubleArrayOf(0.0, -14.0, 2.0, 0.0, -14.0, 2.0, 0.0, -14.0, 2.0, 0.0)
        private val DRAW_JUST_CENTS = doubleArrayOf(2.0, 0.0, -14.0, 2.0, -31.0, 4.0, -14.0, 2.0, -31.0, 4.0)

        /** Semitones above the key's do for the seven scale degrees of a major scale. */
        private val DEGREES = mapOf(0 to 0, 2 to 1, 4 to 2, 5 to 3, 7 to 4, 9 to 5, 11 to 6)

        /** Shifts from C for the keys the site offers, from G (-5) to F♯ (+6). */
        val KEY_SHIFTS = mapOf(
            "G" to -5, "A♭" to -4, "A" to -3, "B♭" to -2, "B" to -1, "C" to 0,
            "D♭" to 1, "D" to 2, "E♭" to 3, "E" to 4, "F" to 5, "F♯" to 6,
        )
    }
}
