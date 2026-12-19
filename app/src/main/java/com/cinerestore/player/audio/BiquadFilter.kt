package com.cinerestore.player.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-allocation Direct Form II Transposed Biquad IIR Filter (RBJ Audio EQ Cookbook).
 */
class BiquadFilter {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f

    private var z1 = 0f
    private var z2 = 0f

    fun reset() {
        z1 = 0f
        z2 = 0f
    }

    fun setIdentity() {
        b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
    }

    fun setHighPass(sampleRate: Float, freqHz: Float, q: Float = 0.70710677f) {
        val fc = freqHz.coerceIn(10f, sampleRate * 0.45f)
        val w0 = (2.0 * PI * fc / sampleRate).toFloat()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2f * q.coerceAtLeast(0.1f))
        val a0 = 1f + alpha
        b0 = ((1f + cosW0) * 0.5f) / a0
        b1 = (-(1f + cosW0)) / a0
        b2 = ((1f + cosW0) * 0.5f) / a0
        a1 = (-2f * cosW0) / a0
        a2 = (1f - alpha) / a0
    }

    fun setLowPass(sampleRate: Float, freqHz: Float, q: Float = 0.70710677f) {
        val fc = freqHz.coerceIn(10f, sampleRate * 0.45f)
        val w0 = (2.0 * PI * fc / sampleRate).toFloat()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2f * q.coerceAtLeast(0.1f))
        val a0 = 1f + alpha
        b0 = ((1f - cosW0) * 0.5f) / a0
        b1 = (1f - cosW0) / a0
        b2 = ((1f - cosW0) * 0.5f) / a0
        a1 = (-2f * cosW0) / a0
        a2 = (1f - alpha) / a0
    }

    fun setNotch(sampleRate: Float, freqHz: Float, q: Float = 28f) {
        val fc = freqHz.coerceIn(10f, sampleRate * 0.45f)
        val w0 = (2.0 * PI * fc / sampleRate).toFloat()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2f * q.coerceAtLeast(0.5f))
        val a0 = 1f + alpha
        b0 = 1f / a0
        b1 = (-2f * cosW0) / a0
        b2 = 1f / a0
        a1 = (-2f * cosW0) / a0
        a2 = (1f - alpha) / a0
    }

    fun setPeakingEq(sampleRate: Float, freqHz: Float, q: Float, gainDb: Float) {
        if (kotlin.math.abs(gainDb) < 0.05f) {
            setIdentity()
            return
        }
        val fc = freqHz.coerceIn(20f, sampleRate * 0.45f)
        val a = 10.0.pow(gainDb / 40.0).toFloat()
        val w0 = (2.0 * PI * fc / sampleRate).toFloat()
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2f * q.coerceAtLeast(0.2f))
        val a0 = 1f + alpha / a
        b0 = (1f + alpha * a) / a0
        b1 = (-2f * cosW0) / a0
        b2 = (1f - alpha * a) / a0
        a1 = (-2f * cosW0) / a0
        a2 = (1f - alpha / a) / a0
    }

    fun process(input: Float): Float {
        val out = b0 * input + z1
        z1 = b1 * input - a1 * out + z2
        z2 = b2 * input - a2 * out
        // Denormal protection
        if (z1 > -1e-20f && z1 < 1e-20f) z1 = 0f
        if (z2 > -1e-20f && z2 < 1e-20f) z2 = 0f
        return out
    }
}
