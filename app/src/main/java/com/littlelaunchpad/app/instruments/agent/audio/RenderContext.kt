package com.littlelaunchpad.app.instruments.agent.audio

/** Uniform numbers in [0, 1), standing in for JavaScript's `Math.random` in the recipes. */
fun interface RandomSource {
    fun next(): Double
}

/**
 * mulberry32, a small 32-bit generator. The fidelity tests seed it the same way on both sides so
 * the breath noise and the reverb impulse match the reference renders sample for sample. The app
 * seeds it from the clock.
 */
class Mulberry32(seed: Int) : RandomSource {
    private var state = seed

    override fun next(): Double {
        state += 0x6D2B79F5
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
    }
}

/**
 * The clock shared by everything inside one [PlayEngine]. Audio is produced in quanta of
 * [QUANTUM] frames, as Web Audio does, and [frame] is the first frame of the current quantum.
 * Only the render thread touches it.
 */
class RenderContext(val sampleRate: Int, val random: RandomSource) {
    val sampleRateD: Double = sampleRate.toDouble()

    var frame: Long = 0
        internal set

    /** Seconds at the start of the current quantum, computed as Chromium computes `currentTime`. */
    val time: Double get() = frame / sampleRateD

    companion object {
        const val QUANTUM = 128
    }
}
