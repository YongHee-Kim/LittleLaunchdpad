package com.littlelaunchpad.app.instruments.agent.harmonica

import com.littlelaunchpad.app.instruments.agent.audio.AudioParam
import com.littlelaunchpad.app.instruments.agent.audio.Biquad
import com.littlelaunchpad.app.instruments.agent.audio.Instrument
import com.littlelaunchpad.app.instruments.agent.audio.LoopingBufferSource
import com.littlelaunchpad.app.instruments.agent.audio.Oscillator
import com.littlelaunchpad.app.instruments.agent.audio.PeriodicWave
import com.littlelaunchpad.app.instruments.agent.audio.RenderContext
import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import com.littlelaunchpad.app.instruments.agent.audio.Voice
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The harmonica voice from docs/03_Instruments/sound-synthesis.md: a reed tone built from a
 * fixed harmonic series, shaped by a breath-dependent low-pass and a +3 dB presence peak, with
 * band-passed breath noise, a short attack and a 35 ms release. Optional throat vibrato and
 * downward bends. Notes are held until released, up to 14 s.
 *
 * A released note fades over 35 ms, as the site's recipe intends. In the browser the fade ramp
 * starts from the end of the attack instead, so a held note stops almost at once
 * (docs/03_Instruments/design.md, The release). [releaseLikeSite] reproduces that cut. It exists
 * so tests can compare everything else with the site's own renders sample for sample.
 */
internal class HarmonicaInstrument(private val releaseLikeSite: Boolean = false) : Instrument {
    override val maxVoices = 12

    private lateinit var noise: FloatArray
    private val waves = HashMap<Int, PeriodicWave>()
    private var sine: PeriodicWave? = null

    override fun prepare(context: RenderContext) {
        val length = floor(2.0 * context.sampleRate).toInt()
        noise = FloatArray(length) { (2 * context.random.next() - 1).toFloat() }
    }

    /** Builds the wavetables for these pitches ahead of time, so the first touch does not wait. */
    fun warmUp(context: RenderContext, frequencies: Collection<Double>) {
        for (f in frequencies) wave(context, f)
        sineWave(context)
    }

    override fun strike(
        context: RenderContext,
        frequency: Double,
        velocity: Double,
        time: Double,
        vibrato: Boolean,
    ): Voice = HarmonicaVoice(context, frequency, velocity, time, vibrato)

    private fun wave(context: RenderContext, frequency: Double): PeriodicWave {
        val count = harmonicCount(frequency, context.sampleRate)
        return waves.getOrPut(count) {
            val imag = FloatArray(count + 1)
            for (i in 0 until count) imag[i + 1] = HARMONICS[i].toFloat()
            PeriodicWave(context.sampleRate, imag)
        }
    }

    private fun sineWave(context: RenderContext) = sine ?: PeriodicWave.sine(context.sampleRate).also { sine = it }

    private inner class HarmonicaVoice(
        private val context: RenderContext,
        frequency: Double,
        velocity: Double,
        time: Double,
        vibrato: Boolean,
    ) : Voice {
        private val start = max(time, context.time)
        private val output = AudioParam(context, 1f)
        private val reed = Oscillator(context, wave(context, frequency))
        private val baseDetune = -4 * velocity
        private val lowpass = Biquad(context, Biquad.Type.LOWPASS)
        private val cutoff = min(0.45 * context.sampleRate, 2400 * 2.8333333333333335.pow(velocity.coerceIn(0.0, 1.0)))
        private val presence = Biquad(context, Biquad.Type.PEAKING)
        private val tone = AudioParam(context, 1f)
        private val bendGain = AudioParam(context, 1f)
        private val tremolo = AudioParam(context, 1f)
        private val throat: Oscillator?
        private val tremoloDepth: AudioParam?
        private val pitchDepth: AudioParam?
        private val breath = LoopingBufferSource(context, noise)
        private val breathFilter = Biquad(context, Biquad.Type.BANDPASS)
        private val breathGain = AudioParam(context, 1f)

        private var noteEnd = start + MAX_SECONDS

        private val toneBuffer = FloatArray(QUANTUM)
        private val breathBuffer = FloatArray(QUANTUM)
        private val throatBuffer = FloatArray(QUANTUM)
        private val tremoloBuffer = FloatArray(QUANTUM)
        private val pitchBuffer = FloatArray(QUANTUM)

        init {
            val sampleRate = context.sampleRate
            val attack = attackFor(frequency)
            output.setValue(1f)
            reed.frequency.setValue(frequency.toFloat())
            reed.detune.setValueAtTime(baseDetune.toFloat(), start)
            lowpass.frequency.setValueAtTime(cutoff.toFloat(), start)
            lowpass.q.setValue(0.6f)
            presence.frequency.setValue(min(1600.0, 0.4 * sampleRate).toFloat())
            presence.q.setValue(1.1f)
            presence.gain.setValue(3f)
            tone.setValueAtTime(1e-4f, start)
            tone.exponentialRampToValueAtTime((0.14 * (0.55 + 0.45 * velocity)).toFloat(), start + attack)
            bendGain.setValueAtTime(1f, start)
            tremolo.setValue(1f)

            if (vibrato) {
                throat = Oscillator(context, sineWave(context))
                throat.frequency.setValue((5.2 * (0.93 + 0.14 * context.random.next())).toFloat())
                tremoloDepth = AudioParam(context, 1f).apply {
                    setValueAtTime(0f, start)
                    setTargetAtTime(0.28f, start + 0.22, 0.08)
                }
                pitchDepth = AudioParam(context, 1f).apply {
                    setValueAtTime(0f, start)
                    setTargetAtTime(7f, start + 0.22, 0.08)
                }
                throat.start(start)
                tremolo.modulation = tremoloBuffer
                reed.detune.modulation = pitchBuffer
            } else {
                throat = null
                tremoloDepth = null
                pitchDepth = null
            }

            breathFilter.frequency.setValue(min(0.4 * sampleRate, max(1800.0, 3 * frequency)).toFloat())
            breathFilter.q.setValue(0.8f)
            breathGain.setValueAtTime(1e-4f, start)
            breathGain.exponentialRampToValueAtTime((0.03 * velocity).toFloat(), start + 0.01)
            breathGain.exponentialRampToValueAtTime((0.006 * velocity).toFloat(), start + attack + 0.06)

            reed.start(start)
            breath.start(start, 1.5 * context.random.next())
            stopSources(noteEnd + RELEASE + STOP_DELAY)
        }

        override val endsAt: Double get() = noteEnd + RELEASE

        override val isFinished: Boolean get() = reed.isFinished && breath.isFinished

        override fun release(time: Double) {
            val at = maxOf(time, context.time, start)
            if (at >= noteEnd + RELEASE) return
            noteEnd = min(noteEnd, at)
            for (gain in arrayOf(tone, breathGain)) {
                if (releaseLikeSite) gain.cancelAndHoldAtTime(at) else gain.holdAtTime(at)
                gain.exponentialRampToValueAtTime(1e-4f, at + RELEASE)
            }
            stopSources(at + RELEASE + STOP_DELAY)
        }

        override fun bend(cents: Double, time: Double) {
            val at = max(time, context.time)
            val down = min(0.0, cents)
            val semitones = -down / 100
            reed.detune.setTargetAtTime((baseDetune + down).toFloat(), at, 0.014)
            lowpass.frequency.setTargetAtTime((cutoff * 0.8.pow(semitones)).toFloat(), at, 0.02)
            bendGain.setTargetAtTime(0.9.pow(semitones).toFloat(), at, 0.02)
        }

        private fun stopSources(time: Double) {
            reed.stop(time)
            breath.stop(time)
            throat?.stop(time)
        }

        override fun render(mix: FloatArray) {
            if (throat != null && tremoloDepth != null && pitchDepth != null) {
                throat.render(throatBuffer)
                tremoloDepth.process()
                pitchDepth.process()
                for (i in 0 until QUANTUM) {
                    tremoloBuffer[i] = throatBuffer[i] * tremoloDepth.values[i]
                    pitchBuffer[i] = throatBuffer[i] * pitchDepth.values[i]
                }
            }
            reed.render(toneBuffer)
            lowpass.process(toneBuffer)
            presence.process(toneBuffer)
            tone.process()
            bendGain.process()
            tremolo.process()
            breath.render(breathBuffer)
            breathFilter.process(breathBuffer)
            breathGain.process()
            output.process()
            val toneGain = tone.values
            val bend = bendGain.values
            val pulse = tremolo.values
            val breathLevel = breathGain.values
            val out = output.values
            for (i in 0 until QUANTUM) {
                val reedSample = toneBuffer[i] * toneGain[i] * bend[i] * pulse[i]
                val breathSample = breathBuffer[i] * breathLevel[i]
                mix[i] += (reedSample + breathSample) * out[i]
            }
        }
    }

    companion object {
        private const val MAX_SECONDS = 14.0
        private const val RELEASE = 0.035
        private const val STOP_DELAY = 0.02

        /** Sine amplitudes of harmonics 1 to 24: 1, then 0.9 / n^0.8 · e^(-(n-2)/14). */
        val HARMONICS = DoubleArray(24) { i ->
            val n = i + 1
            if (n == 1) 1.0 else 0.9 / n.toDouble().pow(0.8) * exp(-(n - 2) / 14.0)
        }

        /** As many harmonics as stay below 45% of the sample rate, at most 24. */
        fun harmonicCount(frequency: Double, sampleRate: Int): Int {
            var n = 0
            while (n < HARMONICS.size && frequency * (n + 1) < 0.45 * sampleRate) n++
            return max(1, n)
        }

        fun attackFor(frequency: Double) = min(0.07, max(0.012, 9 / frequency))
    }
}
