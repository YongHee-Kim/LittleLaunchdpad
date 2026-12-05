package com.littlelaunchpad.app.instruments.agent.audio

import com.littlelaunchpad.app.instruments.agent.audio.RenderContext.Companion.QUANTUM
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Chromium's BiquadFilterNode: Web Audio's coefficient formulas (Q in decibels for low-pass and
 * high-pass, linear Q for band-pass and peaking) and a direct-form-I filter in double precision.
 * Coefficients follow the params sample by sample while they are automated.
 */
internal class Biquad(context: RenderContext, private val type: Type) {
    enum class Type { LOWPASS, HIGHPASS, BANDPASS, PEAKING }

    val frequency = AudioParam(context, 350f)
    val q = AudioParam(context, 1f)
    val gain = AudioParam(context, 0f)
    val detune = AudioParam(context, 0f)

    private val nyquist = 0.5 * context.sampleRate
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0

    fun process(buffer: FloatArray) {
        frequency.process()
        q.process()
        gain.process()
        detune.process()
        val constant = frequency.isConstant && q.isConstant && gain.isConstant && detune.isConstant
        if (constant) setCoefficients(0)
        for (k in 0 until QUANTUM) {
            if (!constant) setCoefficients(k)
            val x = buffer[k]
            val y = (b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2).toFloat()
            buffer[k] = y
            x2 = x1
            x1 = x.toDouble()
            y2 = y1
            y1 = y.toDouble()
        }
    }

    private fun setCoefficients(k: Int) {
        var normalized = frequency.values[k] / nyquist
        val cents = detune.values[k]
        if (cents != 0f) normalized *= 2.0.pow(cents / 1200.0)
        val qValue = q.values[k].toDouble()
        when (type) {
            Type.LOWPASS -> passParams(normalized, qValue, lowpass = true)
            Type.HIGHPASS -> passParams(normalized, qValue, lowpass = false)
            Type.BANDPASS -> bandpassParams(normalized, qValue)
            Type.PEAKING -> peakingParams(normalized, qValue, gain.values[k].toDouble())
        }
    }

    private fun passParams(cutoffIn: Double, resonanceDb: Double, lowpass: Boolean) {
        val cutoff = cutoffIn.coerceIn(0.0, 1.0)
        if (cutoff == 1.0) {
            if (lowpass) normalized(1.0, 0.0, 0.0, 1.0, 0.0, 0.0) else normalized(0.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        } else if (cutoff > 0) {
            val resonance = 10.0.pow(resonanceDb / 20)
            val theta = Math.PI * cutoff
            val alpha = sin(theta) / (2 * resonance)
            val cosw = cos(theta)
            val beta = if (lowpass) (1 - cosw) / 2 else (1 + cosw) / 2
            val mid = if (lowpass) 2 * beta else -2 * beta
            normalized(beta, mid, beta, 1 + alpha, -2 * cosw, 1 - alpha)
        } else {
            if (lowpass) normalized(0.0, 0.0, 0.0, 1.0, 0.0, 0.0) else normalized(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
    }

    private fun bandpassParams(frequencyIn: Double, qIn: Double) {
        val f = max(0.0, frequencyIn)
        val qValue = max(0.0, qIn)
        if (f > 0 && f < 1) {
            val w0 = Math.PI * f
            if (qValue > 0) {
                val alpha = sin(w0) / (2 * qValue)
                val k = cos(w0)
                normalized(alpha, 0.0, -alpha, 1 + alpha, -2 * k, 1 - alpha)
            } else {
                normalized(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
            }
        } else {
            normalized(0.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
    }

    private fun peakingParams(frequencyIn: Double, qIn: Double, dbGain: Double) {
        val f = frequencyIn.coerceIn(0.0, 1.0)
        val qValue = max(0.0, qIn)
        val a = 10.0.pow(dbGain / 40)
        if (f > 0 && f < 1) {
            if (qValue > 0) {
                val w0 = Math.PI * f
                val alpha = sin(w0) / (2 * qValue)
                val k = cos(w0)
                normalized(1 + alpha * a, -2 * k, 1 - alpha * a, 1 + alpha / a, -2 * k, 1 - alpha / a)
            } else {
                normalized(a * a, 0.0, 0.0, 1.0, 0.0, 0.0)
            }
        } else {
            normalized(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
    }

    private fun normalized(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        val inverse = 1 / na0
        b0 = nb0 * inverse
        b1 = nb1 * inverse
        b2 = nb2 * inverse
        a1 = na1 * inverse
        a2 = na2 * inverse
    }
}
