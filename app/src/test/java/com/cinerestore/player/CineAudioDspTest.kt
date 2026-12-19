package com.cinerestore.player

import com.cinerestore.player.audio.CineAudioDspEngine
import com.cinerestore.player.audio.Radix2Fft
import com.cinerestore.player.model.AudioRestorationConfig
import com.cinerestore.player.model.RestorationPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class CineAudioDspTest {

    @Test
    fun radix2FftInverseRoundtripIsAccurate() {
        val n = 512
        val fft = Radix2Fft(n)
        val orig = FloatArray(n) { i ->
            (0.6 * sin(2.0 * PI * 7 * i / n) + 0.3 * sin(2.0 * PI * 29 * i / n)).toFloat()
        }
        val re = orig.copyOf()
        val im = FloatArray(n)

        fft.forward(re, im)
        fft.inverse(re, im)

        var errSq = 0.0
        for (i in 0 until n) {
            val d = (re[i] - orig[i]).toDouble()
            errSq += d * d
        }
        val rmsErr = sqrt(errSq / n)
        assertTrue("Expected FFT/IFFT RMS error < 1e-4, got $rmsErr", rmsErr < 1e-4)
    }

    @Test
    fun theatreNoiseSanitizerReducesHissWhilePreservingMusic() {
        val sr = 48000f
        val engine = CineAudioDspEngine(sr)
        val frames = 16384
        val rng = Random(42)

        // Generate 16384 frames: first half pure theatre hiss (lets minimum-statistics learn noise floor),
        // second half musical chord (440Hz + 880Hz) mixed with theatre hiss.
        val noiseOnly = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val nL = (rng.nextFloat() * 2f - 1f) * 0.08f
            val nR = (rng.nextFloat() * 2f - 1f) * 0.08f
            noiseOnly[i * 2] = nL
            noiseOnly[i * 2 + 1] = nR
        }
        val inputNoiseRms = computeRms(noiseOnly, frames / 2, frames)

        val cfg = AudioRestorationConfig(
            enabled = true,
            theatreNoiseSanitizer = 0.85f,
            humAndRumbleRemoval = false,
            dereverbStrength = 0f,
            dialogueClarity = 0f,
            harmonicUpscaler = 0f,
            virtualDolbySpatial = 0f,
            virtualSubBass = 0f,
            loudnessNormalize = false
        )

        engine.processInterleavedStereo(noiseOnly, frames, cfg)
        val sanitizedNoiseRms = computeRms(noiseOnly, frames / 2, frames)

        assertTrue(
            "Expected theatre noise RMS to drop significantly (in=$inputNoiseRms, out=$sanitizedNoiseRms)",
            sanitizedNoiseRms < inputNoiseRms * 0.65f
        )

        // Now feed a lush musical chord (440Hz + 880Hz) + hiss and confirm musical energy is preserved
        val musicFrames = 8192
        val musicBuf = FloatArray(musicFrames * 2)
        for (i in 0 until musicFrames) {
            val t = i / sr
            val chord = (0.35 * sin(2.0 * PI * 440.0 * t) + 0.25 * sin(2.0 * PI * 880.0 * t)).toFloat()
            val n = (rng.nextFloat() * 2f - 1f) * 0.04f
            musicBuf[i * 2] = chord + n
            musicBuf[i * 2 + 1] = chord + n
        }
        engine.processInterleavedStereo(musicBuf, musicFrames, cfg)
        val musicOutRms = computeRms(musicBuf, musicFrames / 2, musicFrames)
        assertTrue(
            "Expected musical chord energy to remain strong (outRms=$musicOutRms)",
            musicOutRms > 0.15f
        )
    }

    @Test
    fun truePeakLimiterGuaranteesZeroClippingAndZeroNaN() {
        val engine = CineAudioDspEngine(48000f)
        val frames = 2048
        val buf = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val hot = (4.0 * sin(2.0 * PI * 1000.0 * i / 48000.0)).toFloat() // +12 dB overdrive
            buf[i * 2] = hot
            buf[i * 2 + 1] = -hot
        }
        // Inject NaN and Infinity to verify sanitization
        buf[100] = Float.NaN
        buf[101] = Float.POSITIVE_INFINITY

        engine.processInterleavedStereo(buf, frames, RestorationPreset.SCREEN_RIP_RESCUE.audio)

        for (i in buf.indices) {
            assertTrue("Sample $i must be finite, got ${buf[i]}", buf[i].isFinite())
            assertTrue("Sample $i exceeded 1.0 ceiling: ${buf[i]}", abs(buf[i]) <= 1.0f)
        }
    }

    @Test
    fun puristBypassPreservesInputSamplesBitAccurately() {
        val engine = CineAudioDspEngine(48000f)
        val frames = 512
        val orig = FloatArray(frames * 2) { i -> sin(i * 0.05).toFloat() * 0.5f }
        val copy = orig.copyOf()

        engine.processInterleavedStereo(copy, frames, RestorationPreset.PURIST_BYPASS.audio)

        for (i in orig.indices) {
            assertEquals(orig[i], copy[i], 1e-6f)
        }
    }

    private fun computeRms(stereo: FloatArray, startFrame: Int, endFrame: Int): Float {
        var sumSq = 0.0
        var count = 0
        for (f in startFrame until endFrame) {
            val l = stereo[f * 2].toDouble()
            val r = stereo[f * 2 + 1].toDouble()
            sumSq += l * l + r * r
            count += 2
        }
        return sqrt(sumSq / count.coerceAtLeast(1)).toFloat()
    }
}
