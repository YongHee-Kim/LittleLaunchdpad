package com.littlelaunchpad.app.instruments.agent.audio

import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Chromium's DynamicsCompressorNode (its DynamicsCompressorKernel) for one channel: a 6 ms
 * look-ahead, a soft knee followed by a fixed ratio, automatic make-up gain, a 2.5 ms detector
 * release and the adaptive release curve. The instruments feed it mono, as the browser does.
 */
internal class DynamicsCompressor(
    sampleRate: Int,
    private val threshold: Float,
    private val knee: Float,
    private val ratio: Float,
    private val attack: Float,
    private val release: Float,
) {
    private val sampleRate = sampleRate.toFloat()
    private val preDelay = FloatArray(MAX_PRE_DELAY_FRAMES)
    private var readIndex = 0
    private var writeIndex: Int
    private var detectorAverage = 0f
    private var compressorGain = 1f
    private var maxAttackCompressionDiffDb = -1f

    private val linearThreshold = decibelsToLinear(threshold)
    private var k = 0f
    private val slope = 1 / ratio
    private val kneeThresholdDb = threshold + knee
    private val kneeThreshold = decibelsToLinear(kneeThresholdDb)
    private val yKneeThresholdDb: Float

    init {
        val frames = min((PRE_DELAY * this.sampleRate).toInt(), MAX_PRE_DELAY_FRAMES - 1)
        writeIndex = frames
        k = kAtSlope(1 / ratio)
        yKneeThresholdDb = linearToDecibels(kneeCurve(kneeThreshold, k))
    }

    fun process(input: FloatArray, output: FloatArray) {
        val fullRangeGain = saturate(1f, k)
        val makeupGain = (1 / fullRangeGain).pow(0.6f)
        val masterLinearGain = decibelsToLinear(0f) * makeupGain

        val attackFrames = max(0.001f, attack) * sampleRate
        val releaseFrames = sampleRate * release
        val satReleaseFrames = 0.0025f * sampleRate

        val y1 = releaseFrames * RELEASE_ZONE_1
        val y2 = releaseFrames * RELEASE_ZONE_2
        val y3 = releaseFrames * RELEASE_ZONE_3
        val y4 = releaseFrames * RELEASE_ZONE_4
        val kA = 0.9999999999999998f * y1 + 1.8432219684323923e-16f * y2 - 1.9373394351676423e-16f * y3 + 8.824516011816245e-18f * y4
        val kB = -1.5788320352845888f * y1 + 2.3305837032074286f * y2 - 0.9141194204840429f * y3 + 0.1623677525612032f * y4
        val kC = 0.5334142869106424f * y1 - 1.272736789213631f * y2 + 0.9258856042207512f * y3 - 0.18656310191776226f * y4
        val kD = 0.08783463138207234f * y1 - 0.1694162967925622f * y2 + 0.08588057951595272f * y3 - 0.00429891410546283f * y4
        val kE = -0.042416883008123074f * y1 + 0.1115693827987602f * y2 - 0.09764676325265872f * y3 + 0.028494263462021576f * y4

        var frame = 0
        repeat(QUANTUM / DIVISION_FRAMES) {
            if (detectorAverage.isNaN() || detectorAverage.isInfinite()) detectorAverage = 1f
            val desiredGain = detectorAverage
            val scaledDesiredGain = asin(desiredGain) / PI_OVER_TWO
            val envelopeRate: Float
            val isReleasing = scaledDesiredGain > compressorGain
            var compressionDiffDb = linearToDecibels(compressorGain / scaledDesiredGain)
            if (isReleasing) {
                maxAttackCompressionDiffDb = -1f
                if (compressionDiffDb.isNaN() || compressionDiffDb.isInfinite()) compressionDiffDb = -1f
                var x = compressionDiffDb.coerceIn(-12f, 0f)
                x = 0.25f * (x + 12)
                val x2 = x * x
                val x3 = x2 * x
                val x4 = x2 * x2
                val adaptiveReleaseFrames = kA + kB * x + kC * x2 + kD * x3 + kE * x4
                val dbPerFrame = SPACING_DB / adaptiveReleaseFrames
                envelopeRate = decibelsToLinear(dbPerFrame)
            } else {
                if (compressionDiffDb.isNaN() || compressionDiffDb.isInfinite()) compressionDiffDb = 1f
                if (maxAttackCompressionDiffDb == -1f || maxAttackCompressionDiffDb < compressionDiffDb) {
                    maxAttackCompressionDiffDb = compressionDiffDb
                }
                val effAttenDiffDb = max(0.5f, maxAttackCompressionDiffDb)
                val x = 0.25f / effAttenDiffDb
                envelopeRate = 1 - x.pow(1 / attackFrames)
            }

            var detector = detectorAverage
            var gain = compressorGain
            repeat(DIVISION_FRAMES) {
                val undelayed = input[frame]
                preDelay[writeIndex] = undelayed
                val absInput = if (undelayed > 0) undelayed else -undelayed

                val shapedInput = saturate(absInput, k)
                val attenuation = if (absInput <= 0.0001f) 1f else shapedInput / absInput
                var attenuationDb = -linearToDecibels(attenuation)
                attenuationDb = max(2f, attenuationDb)
                val dbPerFrame = attenuationDb / satReleaseFrames
                val satReleaseRate = decibelsToLinear(dbPerFrame) - 1
                val rate = if (attenuation > detector) satReleaseRate else 1f
                detector += (attenuation - detector) * rate
                detector = min(1f, detector)
                if (detector.isNaN() || detector.isInfinite()) detector = 1f

                if (envelopeRate < 1) {
                    gain += (scaledDesiredGain - gain) * envelopeRate
                } else {
                    gain *= envelopeRate
                    gain = min(1f, gain)
                }
                val postWarpGain = sin(PI_OVER_TWO * gain)
                val totalGain = masterLinearGain * postWarpGain
                output[frame] = preDelay[readIndex] * totalGain

                frame++
                readIndex = (readIndex + 1) and PRE_DELAY_MASK
                writeIndex = (writeIndex + 1) and PRE_DELAY_MASK
            }
            detectorAverage = flushDenormal(detector)
            compressorGain = flushDenormal(gain)
        }
    }

    private fun kneeCurve(x: Float, k: Float): Float {
        if (x < linearThreshold) return x
        return linearThreshold + (1 - exp(-k * (x - linearThreshold))) / k
    }

    private fun saturate(x: Float, k: Float): Float {
        return if (x < kneeThreshold) {
            kneeCurve(x, k)
        } else {
            val xDb = linearToDecibels(x)
            val yDb = yKneeThresholdDb + slope * (xDb - kneeThresholdDb)
            decibelsToLinear(yDb)
        }
    }

    private fun slopeAt(x: Float, k: Float): Float {
        if (x < linearThreshold) return 1f
        val x2 = (x * 1.001).toFloat()
        val xDb = linearToDecibels(x)
        val x2Db = linearToDecibels(x2)
        val yDb = linearToDecibels(kneeCurve(x, k))
        val y2Db = linearToDecibels(kneeCurve(x2, k))
        return (y2Db - yDb) / (x2Db - xDb)
    }

    private fun kAtSlope(desiredSlope: Float): Float {
        val x = decibelsToLinear(threshold + knee)
        var minK = 0.1f
        var maxK = 10000f
        var k = 5f
        repeat(15) {
            val slope = slopeAt(x, k)
            if (slope < desiredSlope) maxK = k else minK = k
            k = sqrt(minK * maxK)
        }
        return k
    }

    private companion object {
        const val PRE_DELAY = 0.006f
        const val MAX_PRE_DELAY_FRAMES = 1024
        const val PRE_DELAY_MASK = MAX_PRE_DELAY_FRAMES - 1
        const val DIVISION_FRAMES = 32
        const val SPACING_DB = 5f
        const val PI_OVER_TWO = 1.5707964f
        const val RELEASE_ZONE_1 = 0.09f
        const val RELEASE_ZONE_2 = 0.16f
        const val RELEASE_ZONE_3 = 0.42f
        const val RELEASE_ZONE_4 = 0.98f

        fun flushDenormal(v: Float): Float = if (v > -java.lang.Float.MIN_NORMAL && v < java.lang.Float.MIN_NORMAL) 0f else v

        fun decibelsToLinear(db: Float): Float = 10f.pow(0.05f * db)
        fun linearToDecibels(linear: Float): Float = 20 * log10(linear)
    }
}
