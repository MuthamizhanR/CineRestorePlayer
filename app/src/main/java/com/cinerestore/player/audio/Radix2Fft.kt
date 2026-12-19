package com.cinerestore.player.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zero-allocation in-place Radix-2 Cooley-Tukey FFT / IFFT with precomputed twiddle tables.
 */
class Radix2Fft(val size: Int = 512) {
    init {
        require(size > 0 && (size and (size - 1)) == 0) { "FFT size must be a power of 2" }
    }

    private val half = size ushr 1
    private val cosTable = FloatArray(half)
    private val sinTable = FloatArray(half)
    private val bitReverse = IntArray(size)

    init {
        val levels = Integer.numberOfTrailingZeros(size)
        for (i in 0 until size) {
            bitReverse[i] = Integer.reverse(i) ushr (32 - levels)
        }
        val angleStep = (-2.0 * PI) / size.toDouble()
        for (i in 0 until half) {
            val angle = i * angleStep
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
    }

    fun forward(re: FloatArray, im: FloatArray) {
        permute(re, im)
        var len = 2
        while (len <= size) {
            val halfLen = len ushr 1
            val tableStep = size / len
            var i = 0
            while (i < size) {
                var k = 0
                for (j in i until i + halfLen) {
                    val m = j + halfLen
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val tr = re[m] * wr - im[m] * wi
                    val ti = re[m] * wi + im[m] * wr
                    re[m] = re[j] - tr
                    im[m] = im[j] - ti
                    re[j] += tr
                    im[j] += ti
                    k += tableStep
                }
                i += len
            }
            len = len shl 1
        }
    }

    fun inverse(re: FloatArray, im: FloatArray) {
        // Conjugate -> Forward FFT -> Conjugate & scale by 1/N
        for (i in 0 until size) im[i] = -im[i]
        forward(re, im)
        val invN = 1f / size.toFloat()
        for (i in 0 until size) {
            re[i] *= invN
            im[i] = -im[i] * invN
        }
    }

    private fun permute(re: FloatArray, im: FloatArray) {
        for (i in 0 until size) {
            val j = bitReverse[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
    }
}
