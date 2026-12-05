package com.littlelaunchpad.app.instruments.agent.audio

import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** In-place radix-2 complex FFT of a fixed power-of-two size. The inverse is unscaled. */
internal class Fft(private val size: Int) {
    private val cosTable = DoubleArray(size / 2) { cos(2 * Math.PI * it / size) }
    private val sinTable = DoubleArray(size / 2) { sin(2 * Math.PI * it / size) }
    private val reversed = IntArray(size).also { table ->
        val bits = Integer.numberOfTrailingZeros(size)
        for (i in 0 until size) table[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        for (i in 0 until size) {
            val j = reversed[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var length = 2
        while (length <= size) {
            val half = length / 2
            val step = size / length
            var start = 0
            while (start < size) {
                var t = 0
                for (k in start until start + half) {
                    val wr = cosTable[t]
                    val wi = sign * sinTable[t]
                    val m = k + half
                    val xr = re[m] * wr - im[m] * wi
                    val xi = re[m] * wi + im[m] * wr
                    re[m] = re[k] - xr
                    im[m] = im[k] - xi
                    re[k] += xr
                    im[k] += xi
                    t += step
                }
                start += length
            }
            length *= 2
        }
    }
}

/**
 * Zero-latency convolution reverb, equivalent to Chromium's ConvolverNode with normalization.
 * The first 1024 impulse samples run in 128-frame partitions every quantum; the rest runs in
 * 1024-frame partitions once every eight quanta, timed so its output is ready when needed.
 */
internal class Convolver(impulse: FloatArray, scale: Float) {
    private val head = PartitionedStage(impulse, 0, min(impulse.size, HEAD_LENGTH), QUANTUM, scale)
    private val tail = if (impulse.size > HEAD_LENGTH) {
        PartitionedStage(impulse, HEAD_LENGTH, impulse.size - HEAD_LENGTH, TAIL_BLOCK, scale)
    } else {
        null
    }
    private var tailOut = DoubleArray(TAIL_BLOCK)
    private var tailNext = DoubleArray(TAIL_BLOCK)
    private val tailInput = DoubleArray(TAIL_BLOCK)
    private var tailPosition = 0
    private val headOut = DoubleArray(QUANTUM)
    private val headInput = DoubleArray(QUANTUM)

    fun process(input: FloatArray, output: FloatArray) {
        for (i in 0 until QUANTUM) headInput[i] = input[i].toDouble()
        head.push(headInput, headOut)
        for (i in 0 until QUANTUM) output[i] = (headOut[i] + tailOut[tailPosition + i]).toFloat()
        val stage = tail ?: return
        System.arraycopy(headInput, 0, tailInput, tailPosition, QUANTUM)
        tailPosition += QUANTUM
        if (tailPosition == TAIL_BLOCK) {
            stage.push(tailInput, tailNext)
            val played = tailOut
            tailOut = tailNext
            tailNext = played
            tailPosition = 0
        }
    }

    /** Uniformly partitioned overlap-save over one stretch of the impulse response. */
    private class PartitionedStage(impulse: FloatArray, from: Int, length: Int, private val block: Int, scale: Float) {
        private val size = 2 * block
        private val bins = block + 1
        private val fft = Fft(size)
        private val parts = (length + block - 1) / block
        private val filterRe = Array(parts) { DoubleArray(bins) }
        private val filterIm = Array(parts) { DoubleArray(bins) }
        private val inputRe = Array(parts) { DoubleArray(bins) }
        private val inputIm = Array(parts) { DoubleArray(bins) }
        private var newest = 0
        private val previous = DoubleArray(block)
        private val re = DoubleArray(size)
        private val im = DoubleArray(size)

        init {
            for (p in 0 until parts) {
                re.fill(0.0)
                im.fill(0.0)
                for (i in 0 until block) {
                    val n = p * block + i
                    if (n < length) re[i] = (impulse[from + n] * scale).toDouble()
                }
                fft.transform(re, im, inverse = false)
                System.arraycopy(re, 0, filterRe[p], 0, bins)
                System.arraycopy(im, 0, filterIm[p], 0, bins)
            }
        }

        /** Takes the next [block] input samples and writes the matching [block] output samples. */
        fun push(input: DoubleArray, output: DoubleArray) {
            System.arraycopy(previous, 0, re, 0, block)
            System.arraycopy(input, 0, re, block, block)
            im.fill(0.0)
            System.arraycopy(input, 0, previous, 0, block)
            fft.transform(re, im, inverse = false)
            newest = (newest + parts - 1) % parts
            System.arraycopy(re, 0, inputRe[newest], 0, bins)
            System.arraycopy(im, 0, inputIm[newest], 0, bins)

            re.fill(0.0)
            im.fill(0.0)
            for (p in 0 until parts) {
                val slot = (newest + p) % parts
                val xr = inputRe[slot]
                val xi = inputIm[slot]
                val hr = filterRe[p]
                val hi = filterIm[p]
                for (k in 0 until bins) {
                    re[k] += xr[k] * hr[k] - xi[k] * hi[k]
                    im[k] += xr[k] * hi[k] + xi[k] * hr[k]
                }
            }
            for (k in 1 until block) {
                re[size - k] = re[k]
                im[size - k] = -im[k]
            }
            fft.transform(re, im, inverse = true)
            val scale = 1.0 / size
            for (i in 0 until block) output[i] = re[block + i] * scale
        }
    }

    companion object {
        private const val HEAD_LENGTH = 1024
        private const val TAIL_BLOCK = 1024

        /** Chromium's convolver normalization: equal RMS power, calibrated to -58 dB at 44.1 kHz. */
        fun normalizationScale(impulse: FloatArray, sampleRate: Int): Float {
            var power = 0.0
            for (v in impulse) power += v.toDouble() * v
            var rms = sqrt(power / impulse.size).toFloat()
            if (!rms.isFinite() || rms < MIN_POWER) rms = MIN_POWER
            var scale = 1 / rms
            scale *= Math.pow(10.0, (GAIN_CALIBRATION * 0.05f).toDouble()).toFloat()
            scale *= GAIN_CALIBRATION_SAMPLE_RATE / sampleRate
            return scale
        }

        private const val MIN_POWER = 0.000125f
        private const val GAIN_CALIBRATION = -58f
        private const val GAIN_CALIBRATION_SAMPLE_RATE = 44100f
    }
}
