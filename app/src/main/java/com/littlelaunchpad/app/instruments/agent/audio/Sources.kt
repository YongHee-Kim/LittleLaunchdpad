package com.littlelaunchpad.app.instruments.agent.audio

import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * A source with start and stop times, resolved to frames the way Chromium's
 * AudioScheduledSourceNode does: start and stop round up to the next frame, and the output is
 * silent outside them.
 */
internal abstract class ScheduledSource(protected val context: RenderContext) {
    private var startTime = 0.0
    private var stopTime = NO_STOP
    private var state = UNSCHEDULED

    val isFinished: Boolean get() = state == FINISHED

    fun start(time: Double) {
        if (state != UNSCHEDULED) return
        startTime = max(0.0, time)
        state = SCHEDULED
    }

    /** The last call wins, as in Web Audio. */
    fun stop(time: Double) {
        if (state == UNSCHEDULED || state == FINISHED) return
        stopTime = max(0.0, time)
    }

    /** Writes the current quantum into [out]. Returns false when the whole quantum is silent. */
    fun render(out: FloatArray): Boolean {
        if (state == UNSCHEDULED || state == FINISHED) {
            out.fill(0f)
            return false
        }
        val sampleRate = context.sampleRateD
        val quantumStart = context.frame
        val quantumEnd = quantumStart + QUANTUM
        val startFrame = ceil(startTime * sampleRate).toLong()
        val endFrame = if (stopTime == NO_STOP) -1L else ceil(stopTime * sampleRate).toLong()
        if (endFrame >= 0 && endFrame <= quantumStart) {
            state = FINISHED
            out.fill(0f)
            return false
        }
        if (startFrame >= quantumEnd) {
            out.fill(0f)
            return false
        }
        var startFrameOffset = 0.0
        if (state == SCHEDULED) {
            state = PLAYING
            startFrameOffset = startTime * sampleRate - startFrame
        }
        val offset = if (startFrame > quantumStart) min((startFrame - quantumStart).toInt(), QUANTUM) else 0
        var count = QUANTUM - offset
        if (offset > 0) out.fill(0f, 0, offset)
        var finishing = false
        if (endFrame in quantumStart until quantumEnd) {
            val zeroStart = (endFrame - quantumStart).toInt()
            val toZero = QUANTUM - zeroStart
            count = if (toZero > count) 0 else count - toZero
            out.fill(0f, zeroStart, QUANTUM)
            finishing = true
        }
        if (count > 0) produce(out, offset, count, startFrameOffset)
        if (finishing) state = FINISHED
        return count > 0
    }

    protected abstract fun produce(out: FloatArray, offset: Int, count: Int, startFrameOffset: Double)

    private companion object {
        const val NO_STOP = -1.0
        const val UNSCHEDULED = 0
        const val SCHEDULED = 1
        const val PLAYING = 2
        const val FINISHED = 3
    }
}

/**
 * Band-limited wavetables built like Chromium's PeriodicWave: one table per third of an octave,
 * each dropping the partials that would alias at that pitch, all scaled by the peak of the
 * fullest table. [imag] holds the sine amplitude of harmonic k at index k.
 */
internal class PeriodicWave(sampleRate: Int, imag: FloatArray) {
    val size: Int = when {
        sampleRate <= 24000 -> 2048
        sampleRate <= 88200 -> 4096
        else -> 16384
    }
    val mask = size - 1
    val rateScale: Float = size.toFloat() / sampleRate.toFloat()
    val inverseRateScale: Float = 1 / rateScale
    private val rangeCount = (0.5f + 3 * log2(size.toFloat())).toInt()
    private val lowestFundamental: Float = 0.5f * sampleRate / (size / 2)
    private val tables: Array<FloatArray>

    init {
        val half = size / 2
        val components = min(imag.size, half)
        val sine = DoubleArray(size) { sin(2 * Math.PI * it / size) }
        val byCut = HashMap<Int, FloatArray>()
        var scale = 0.5f
        tables = Array(rangeCount) { range ->
            val cut = min(components, partialsForRange(range) + 1)
            byCut.getOrPut(cut) {
                val table = FloatArray(size)
                for (n in 0 until size) {
                    var sum = 0.0
                    for (k in 1 until cut) sum += imag[k] * sine[(k * n) and mask]
                    table[n] = sum.toFloat()
                }
                table
            }
        }
        // Normalize every table by the peak of range 0, the one with all partials.
        var peak = 0f
        for (v in tables[0]) peak = max(peak, abs(v))
        if (peak != 0f) scale = 1f / peak
        for (table in byCut.values) for (n in 0 until size) table[n] *= scale
    }

    private fun partialsForRange(range: Int): Int {
        val centsToCull = range * CENTS_PER_RANGE
        val cullingScale = 2.0.pow((-centsToCull / 1200f).toDouble()).toFloat()
        return (cullingScale * (size / 2)).toInt()
    }

    /** The two tables to blend for [frequency], and how far toward the sparser one. */
    class Selection {
        lateinit var higher: FloatArray
        lateinit var lower: FloatArray
        var factor = 0f
    }

    fun select(frequency: Float, into: Selection) {
        val f = abs(frequency)
        val ratio = if (f > 0) f / lowestFundamental else 0.5f
        val cents = log2(ratio) * 1200
        var pitchRange = 1 + cents / CENTS_PER_RANGE
        pitchRange = max(pitchRange, 0f)
        pitchRange = min(pitchRange, (rangeCount - 1).toFloat())
        val first = pitchRange.toInt()
        val second = if (first < rangeCount - 1) first + 1 else first
        into.higher = tables[first]
        into.lower = tables[second]
        into.factor = pitchRange - first
    }

    companion object {
        private const val CENTS_PER_RANGE = 400f

        fun sine(sampleRate: Int) = PeriodicWave(sampleRate, floatArrayOf(0f, 1f))
    }
}

/** Chromium's OscillatorNode reading a [PeriodicWave], with frequency and detune params. */
internal class Oscillator(context: RenderContext, private val wave: PeriodicWave) : ScheduledSource(context) {
    val frequency = AudioParam(context, 440f)
    val detune = AudioParam(context, 0f)

    private var readIndex = 0.0
    private val increments = FloatArray(QUANTUM)
    private val selection = PeriodicWave.Selection()
    private val nyquist = context.sampleRate / 2f

    override fun produce(out: FloatArray, offset: Int, count: Int, startFrameOffset: Double) {
        frequency.process()
        detune.process()
        val rateScale = wave.rateScale
        val sampleAccurate = frequency.sampleAccurate || detune.sampleAccurate
        var kRateFrequency = 0f
        if (sampleAccurate) {
            var finalScale = rateScale
            val f = frequency.values
            val d = detune.values
            if (!frequency.sampleAccurate) finalScale *= f[0]
            if (detune.sampleAccurate) {
                for (i in 0 until QUANTUM) {
                    val multiplier = exp2(d[i] * DETUNE_SCALE)
                    increments[i] = if (frequency.sampleAccurate) multiplier * f[i] else multiplier
                }
            } else {
                finalScale *= exp2(d[0] / 1200)
                for (i in 0 until QUANTUM) increments[i] = f[i]
            }
            for (i in 0 until QUANTUM) increments[i] = increments[i].coerceIn(-nyquist, nyquist) * finalScale
        } else {
            kRateFrequency = (frequency.values[0] * exp2(detune.values[0] / 1200)).coerceIn(-nyquist, nyquist)
            wave.select(kRateFrequency, selection)
        }

        var index = offset
        var n = count
        if (startFrameOffset > 0) {
            index++
            n--
            readIndex += (1 - startFrameOffset) * kRateFrequency * rateScale
        } else if (startFrameOffset < 0) {
            readIndex = -startFrameOffset * kRateFrequency * rateScale
        }

        val size = wave.size
        val inverseSize = 1.0 / size
        val mask = wave.mask
        if (sampleAccurate) {
            for (k in 0 until n) {
                val increment = increments[k]
                wave.select(wave.inverseRateScale * increment, selection)
                out[index++] = interpolate(readIndex, mask, selection)
                readIndex += increment
                readIndex -= floor(readIndex * inverseSize) * size
            }
        } else {
            val increment = kRateFrequency * rateScale
            for (k in 0 until n) {
                out[index++] = interpolate(readIndex, mask, selection)
                readIndex += increment
                readIndex -= floor(readIndex * inverseSize) * size
            }
        }
    }

    private fun interpolate(readIndex: Double, mask: Int, s: PeriodicWave.Selection): Float {
        val i0 = readIndex.toInt()
        val a = i0 and mask
        val b = (i0 + 1) and mask
        val f = readIndex - i0
        val higher = (1 - f) * s.higher[a] + f * s.higher[b]
        val lower = (1 - f) * s.lower[a] + f * s.lower[b]
        return ((1 - s.factor) * higher + s.factor * lower).toFloat()
    }

    private companion object {
        const val DETUNE_SCALE = (1.0 / 1200).toFloat()

        fun exp2(x: Float): Float = 2.0.pow(x.toDouble()).toFloat()
    }
}

/** A looping AudioBufferSourceNode at playback rate 1, reading whole frames. */
internal class LoopingBufferSource(context: RenderContext, private val buffer: FloatArray) : ScheduledSource(context) {
    private var readIndex = 0

    /** Starts at [time], [offsetSeconds] into the buffer, rounded to the nearest frame. */
    fun start(time: Double, offsetSeconds: Double) {
        val duration = buffer.size / context.sampleRateD
        val frame = offsetSeconds.coerceIn(0.0, duration) * context.sampleRateD
        val whole = floor(frame)
        readIndex = (if (frame - whole >= 0.5) whole + 1 else whole).toInt()
        start(time)
    }

    override fun produce(out: FloatArray, offset: Int, count: Int, startFrameOffset: Double) {
        var write = offset
        var left = count
        while (left > 0) {
            val n = min(left, buffer.size - readIndex)
            System.arraycopy(buffer, readIndex, out, write, n)
            write += n
            readIndex += n
            left -= n
            if (readIndex >= buffer.size) readIndex -= buffer.size
        }
    }
}
