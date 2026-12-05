package com.littlelaunchpad.app.instruments.agent.audio

import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/** One sounding note. Its times are context seconds. */
interface Voice {
    /** When the note will have faded out; the engine's voice limit ignores notes past it. */
    val endsAt: Double

    /** True once the voice has stopped producing sound and can be dropped. */
    val isFinished: Boolean

    fun release(time: Double)

    /** Bends the pitch by [cents] (0 or less) at [time]. Instruments that cannot bend ignore it. */
    fun bend(cents: Double, time: Double) {}

    /** Adds this quantum of the voice into [mix]. */
    fun render(mix: FloatArray)
}

/** A playable sound: shared data made once per engine, and a voice per note. */
interface Instrument {
    val maxVoices: Int

    /** Builds shared data such as noise buffers. Runs once, after the engine builds its reverb. */
    fun prepare(context: RenderContext)

    fun strike(context: RenderContext, frequency: Double, velocity: Double, time: Double, vibrato: Boolean): Voice
}

/**
 * The melodic instrument bus, rebuilt from Tonalics' PlayEngine: each note feeds an equal-power
 * dry and reverb send (a mono 0.9 s room), both go through a compressor (threshold -10 dB, knee 8,
 * ratio 9, attack 3 ms, release 120 ms) and a master gain. A new note beyond the instrument's
 * voice limit releases the oldest one.
 *
 * Call [strike] and the voice methods between [render] calls, from the render thread only; they
 * take effect at the start of the next quantum, as live input does in the browser.
 */
class PlayEngine(
    sampleRate: Int,
    private val instrument: Instrument,
    random: RandomSource,
    volume: Float = 0.8f,
    reverbMix: Double = 0.24,
) {
    val context = RenderContext(sampleRate, random)

    private val master = AudioParam(context, 1f)
    private val dry = AudioParam(context, 1f)
    private val wet = AudioParam(context, 1f)
    private val compressor = DynamicsCompressor(sampleRate, threshold = -10f, knee = 8f, ratio = 9f, attack = 0.003f, release = 0.12f)
    private val convolver: Convolver

    private val rendering = ArrayList<Voice>()
    private val active = ArrayList<Voice>()
    private val mix = FloatArray(QUANTUM)
    private val wetIn = FloatArray(QUANTUM)
    private val reverb = FloatArray(QUANTUM)
    private val bus = FloatArray(QUANTUM)
    private val compressed = FloatArray(QUANTUM)

    /** Throat vibrato for new notes. */
    var vibrato = false

    init {
        master.setValue(volume)
        val room = buildRoom(context)
        convolver = Convolver(room, Convolver.normalizationScale(room, sampleRate))
        setReverbMix(reverbMix)
        instrument.prepare(context)
    }

    fun setReverbMix(mix: Double) {
        val now = context.time
        dry.setTargetAtTime(cos(mix * Math.PI / 2).toFloat(), now, 0.02)
        wet.setTargetAtTime(sin(mix * Math.PI / 2).toFloat(), now, 0.02)
    }

    /** Starts a note now. Returns its voice for release and bends. */
    fun strike(frequency: Double, velocity: Double = 1.0): Voice {
        val now = context.time
        val voice = instrument.strike(context, frequency, velocity, now, vibrato)
        rendering += voice
        active.removeAll { it.endsAt <= now }
        if (active.size >= instrument.maxVoices) active.removeAt(0).release(now)
        active += voice
        return voice
    }

    /** Releases every sounding note. */
    fun silence() {
        val now = context.time
        for (voice in active) voice.release(now)
        active.clear()
    }

    /** Renders the next quantum of the left channel into [out]; the right channel is the same. */
    fun render(out: FloatArray) {
        mix.fill(0f)
        val iterator = rendering.iterator()
        while (iterator.hasNext()) {
            val voice = iterator.next()
            voice.render(mix)
            if (voice.isFinished) iterator.remove()
        }
        dry.process()
        wet.process()
        master.process()
        val dryGain = dry.values
        val wetGain = wet.values
        for (i in 0 until QUANTUM) wetIn[i] = mix[i] * wetGain[i]
        convolver.process(wetIn, reverb)
        for (i in 0 until QUANTUM) bus[i] = mix[i] * dryGain[i] + reverb[i]
        compressor.process(bus, compressed)
        val masterGain = master.values
        for (i in 0 until QUANTUM) out[i] = compressed[i] * masterGain[i]
        context.frame += QUANTUM
    }

    companion object {
        /** The room: 0.9 s of noise fading as (1 - t)^2.2, drawn before the instrument's own noise. */
        fun buildRoom(context: RenderContext): FloatArray {
            val length = floor(0.9 * context.sampleRate).toInt()
            return FloatArray(length) { i ->
                val t = i.toDouble() / length
                ((2 * context.random.next() - 1) * (1 - t).pow(2.2)).toFloat()
            }
        }
    }
}
