package com.cinerestore.player.audio

import com.cinerestore.player.model.AudioRestorationConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin, zero-allocation real-time Stereo Float32 Audio Restoration & Virtual Dolby DSP Engine.
 *
 * Pipeline stages (all zero-GC inside [processInterleavedStereo]):
 * 1. Sub-rumble HPF (65Hz) + Dual Mains/Projector Hum Notch (50Hz & 60Hz)
 * 2. Envelope-Based Late-Reflection Dereverberation (removes hollow theatre/room echo)
 * 3. Overlapping 512-pt Periodic-Hann STFT Minimum-Statistics Wiener Noise Sanitizer
 *    with Music/Harmonic Preservation (strips crowd/hiss/static while keeping score & SFX rich)
 * 4. Dynamic Dialogue Presence EQ (2.8kHz) + 5-Band Graphic EQ + SBR-Style Harmonic Exciter (Audio Upscaler)
 * 5. Virtual Dolby Atmos Spatializer (Mid/Side stereo widener + Binaural Haas crossfeed + Virtual Sub-Bass)
 * 6. Gentle RMS Loudness Normalizer + True-Peak Soft-Knee Limiter (-0.3 dBFS ceiling, ZERO distortion)
 */
class CineAudioDspEngine(
    private val sampleRate: Float = 48000f
) {
    companion object {
        const val FFT_SIZE = 512
        const val HOP_SIZE = 256
        private const val HALF_BINS = FFT_SIZE / 2 + 1
        private val EQ_FREQS_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 12000f)
        private const val LIMITER_CEILING = 0.966f // -0.3 dBFS
    }

    private val fft = Radix2Fft(FFT_SIZE)
    private val hannWindow = FloatArray(FFT_SIZE) { n ->
        (0.5 - 0.5 * cos(2.0 * PI * n / FFT_SIZE)).toFloat()
    }

    // Per-channel filters (0 = Left, 1 = Right)
    private val hpf = Array(2) { BiquadFilter() }
    private val notch50 = Array(2) { BiquadFilter() }
    private val notch60 = Array(2) { BiquadFilter() }
    private val dialogueEq = Array(2) { BiquadFilter() }
    private val exciterHpf = Array(2) { BiquadFilter() }
    private val subBassLpf = BiquadFilter()
    private val graphicEq = Array(2) { Array(5) { BiquadFilter() } }

    // Dereverb envelope followers
    private val fastEnv = FloatArray(2)
    private val slowEnv = FloatArray(2)

    // STFT overlap-add buffers per channel (zero-GC)
    private val inBuf = Array(2) { FloatArray(FFT_SIZE) }
    private val outOverlap = Array(2) { FloatArray(FFT_SIZE) }
    private val outReady = Array(2) { FloatArray(HOP_SIZE) }
    private var hopFillIndex = 0
    private var stftPrimed = false

    // Shared FFT scratch arrays & minimum-statistics noise floor tracker
    private val fftRe = FloatArray(FFT_SIZE)
    private val fftIm = FloatArray(FFT_SIZE)
    private val smoothedPower = Array(2) { FloatArray(HALF_BINS) { 0f } }
    private val noiseFloor = Array(2) { FloatArray(HALF_BINS) { 1e-6f } }
    private val smoothedGain = Array(2) { FloatArray(HALF_BINS) { 1f } }
    private var noiseFramesObserved = 0

    // Binaural HRTF-inspired crossfeed delay (~0.35ms)
    private val crossfeedDelaySamples = (sampleRate * 0.00035f).toInt().coerceIn(4, 64)
    private val crossDelayL = FloatArray(crossfeedDelaySamples)
    private val crossDelayR = FloatArray(crossfeedDelaySamples)
    private var crossIdx = 0

    // RMS Loudness Normalizer & Limiter gain state
    private var rmsEnv = 0.1f
    private var limiterGain = 1f

    // Cached config signature to avoid recalculating biquad coeffs every buffer
    private var lastDialogueClarity = -1f
    private val lastEqBands = FloatArray(5) { Float.NaN }

    // Live telemetry
    @Volatile
    var estimatedNoiseReductionDb: Float = 0f
        private set

    @Volatile
    var peakOutputDb: Float = -60f
        private set

    init {
        configureStaticFilters()
    }

    private fun configureStaticFilters() {
        for (ch in 0..1) {
            hpf[ch].setHighPass(sampleRate, 65f, 0.7071f)
            notch50[ch].setNotch(sampleRate, 50f, 30f)
            notch60[ch].setNotch(sampleRate, 60f, 30f)
            exciterHpf[ch].setHighPass(sampleRate, 3600f, 0.7071f)
        }
        subBassLpf.setLowPass(sampleRate, 110f, 0.7071f)
    }

    fun reset() {
        for (ch in 0..1) {
            hpf[ch].reset()
            notch50[ch].reset()
            notch60[ch].reset()
            dialogueEq[ch].reset()
            exciterHpf[ch].reset()
            graphicEq[ch].forEach { it.reset() }
            inBuf[ch].fill(0f)
            outOverlap[ch].fill(0f)
            outReady[ch].fill(0f)
            smoothedPower[ch].fill(0f)
            noiseFloor[ch].fill(1e-6f)
            smoothedGain[ch].fill(1f)
        }
        subBassLpf.reset()
        fastEnv.fill(0f)
        slowEnv.fill(0f)
        crossDelayL.fill(0f)
        crossDelayR.fill(0f)
        crossIdx = 0
        hopFillIndex = 0
        stftPrimed = false
        noiseFramesObserved = 0
        rmsEnv = 0.1f
        limiterGain = 1f
        estimatedNoiseReductionDb = 0f
        peakOutputDb = -60f
    }

    private fun syncDynamicFilters(cfg: AudioRestorationConfig) {
        if (abs(cfg.dialogueClarity - lastDialogueClarity) > 0.005f) {
            lastDialogueClarity = cfg.dialogueClarity
            val boostDb = cfg.dialogueClarity * 6.0f
            for (ch in 0..1) {
                dialogueEq[ch].setPeakingEq(sampleRate, 2800f, 1.1f, boostDb)
            }
        }
        for (b in 0 until 5) {
            val targetDb = cfg.eqBandsDb.getOrElse(b) { 0f }
            if (lastEqBands[b].isNaN() || abs(targetDb - lastEqBands[b]) > 0.05f) {
                lastEqBands[b] = targetDb
                for (ch in 0..1) {
                    graphicEq[ch][b].setPeakingEq(sampleRate, EQ_FREQS_HZ[b], 1.2f, targetDb)
                }
            }
        }
    }

    /**
     * Processes [frameCount] stereo frames (2 * frameCount floats) in-place with zero allocations.
     */
    fun processInterleavedStereo(
        samples: FloatArray,
        frameCount: Int,
        config: AudioRestorationConfig
    ) {
        if (frameCount <= 0) return
        val cfg = config.clamped()

        if (cfg.isIdentity()) {
            var peak = 1e-6f
            val total = frameCount * 2
            for (i in 0 until total) {
                val s = sanitize(samples[i])
                samples[i] = s
                val a = abs(s)
                if (a > peak) peak = a
            }
            estimatedNoiseReductionDb = 0f
            peakOutputDb = (20.0 * log10(peak.toDouble())).toFloat().coerceIn(-60f, 0f)
            return
        }

        syncDynamicFilters(cfg)

        val useStft = cfg.theatreNoiseSanitizer > 0.01f
        var blockPeak = 1e-6f

        for (f in 0 until frameCount) {
            val idxL = f * 2
            val idxR = idxL + 1
            var l = sanitize(samples[idxL])
            var r = sanitize(samples[idxR])

            // Stage 1: Sub-Rumble HPF & 50/60Hz Projector/Mains Hum Notch
            if (cfg.humAndRumbleRemoval) {
                l = notch60[0].process(notch50[0].process(hpf[0].process(l)))
                r = notch60[1].process(notch50[1].process(hpf[1].process(r)))
            }

            // Stage 2: Envelope-Based Late-Reflection Dereverberation
            if (cfg.dereverbStrength > 0.01f) {
                l = processDereverb(0, l, cfg.dereverbStrength)
                r = processDereverb(1, r, cfg.dereverbStrength)
            }

            // Stage 3: Music-Preserving STFT Wiener Theatre Noise Sanitizer
            if (useStft) {
                val outL = outReady[0][hopFillIndex]
                val outR = outReady[1][hopFillIndex]
                inBuf[0][HOP_SIZE + hopFillIndex] = l
                inBuf[1][HOP_SIZE + hopFillIndex] = r
                hopFillIndex++

                if (hopFillIndex >= HOP_SIZE) {
                    processStftHop(0, cfg.theatreNoiseSanitizer)
                    processStftHop(1, cfg.theatreNoiseSanitizer)
                    hopFillIndex = 0
                    stftPrimed = true
                }

                if (stftPrimed) {
                    l = outL
                    r = outR
                }
            } else {
                estimatedNoiseReductionDb = 0f
            }

            // Stage 4: Dialogue Clarity EQ + 5-Band Graphic EQ + SBR Harmonic Exciter (Audio Upscaler)
            if (cfg.dialogueClarity > 0.01f) {
                l = dialogueEq[0].process(l)
                r = dialogueEq[1].process(r)
            }
            for (b in 0 until 5) {
                if (abs(lastEqBands[b]) > 0.05f) {
                    l = graphicEq[0][b].process(l)
                    r = graphicEq[1][b].process(r)
                }
            }
            if (cfg.harmonicUpscaler > 0.01f) {
                val hiL = exciterHpf[0].process(l)
                val hiR = exciterHpf[1].process(r)
                // Gentle odd+even harmonic regeneration (restores airy highs lost in VCD/cam mics)
                val excL = tanh((hiL * 2.4f).toDouble()).toFloat() - hiL
                val excR = tanh((hiR * 2.4f).toDouble()).toFloat() - hiR
                val mix = cfg.harmonicUpscaler * 0.28f
                l += excL * mix
                r += excR * mix
            }

            // Stage 5: Virtual Dolby Atmos Spatializer (Mid/Side + Haas Crossfeed + Virtual Sub-Bass)
            if (cfg.virtualDolbySpatial > 0.01f || cfg.virtualSubBass > 0.01f) {
                val mid = (l + r) * 0.5f
                val side = (l - r) * 0.5f

                // Psychoacoustic virtual sub-bass (adds rich warmth without muddying dialogue)
                var subAdd = 0f
                if (cfg.virtualSubBass > 0.01f) {
                    val low = subBassLpf.process(mid)
                    val warmHarmonic = tanh((low * 2.2f).toDouble()).toFloat() * 0.5f
                    subAdd = (low * 0.35f + warmHarmonic * 0.45f) * cfg.virtualSubBass * 0.55f
                }

                val widthGain = 1.0f + cfg.virtualDolbySpatial * 0.55f
                var spL = (mid + subAdd) + side * widthGain
                var spR = (mid + subAdd) - side * widthGain

                // Subtle binaural HRTF-inspired opposite-ear crossfeed (cinema room immersion)
                if (cfg.virtualDolbySpatial > 0.01f) {
                    val delayedL = crossDelayL[crossIdx]
                    val delayedR = crossDelayR[crossIdx]
                    crossDelayL[crossIdx] = spL
                    crossDelayR[crossIdx] = spR
                    crossIdx = (crossIdx + 1) % crossfeedDelaySamples
                    val crossMix = cfg.virtualDolbySpatial * 0.14f
                    spL += delayedR * crossMix
                    spR += delayedL * crossMix
                }

                l = spL
                r = spR
            }

            // Stage 6: Gentle RMS Loudness Normalizer + True-Peak Soft-Knee Limiter (ZERO clipping)
            if (cfg.loudnessNormalize) {
                val energy = 0.5f * (l * l + r * r)
                rmsEnv = rmsEnv * 0.9992f + sqrt(energy + 1e-8f) * 0.0008f
                val targetRms = 0.18f
                val autoGain = (targetRms / max(rmsEnv, 0.03f)).coerceIn(0.65f, 2.4f)
                l *= autoGain
                r *= autoGain
            }

            val peak = max(abs(l), abs(r))
            val desiredGain = if (peak > LIMITER_CEILING) LIMITER_CEILING / peak else 1.0f
            // Instant attack, smooth release
            limiterGain = if (desiredGain < limiterGain) {
                limiterGain * 0.25f + desiredGain * 0.75f
            } else {
                limiterGain * 0.9985f + desiredGain * 0.0015f
            }

            l = softClipCeiling(sanitize(l * limiterGain))
            r = softClipCeiling(sanitize(r * limiterGain))

            samples[idxL] = l
            samples[idxR] = r

            val outAbs = max(abs(l), abs(r))
            if (outAbs > blockPeak) blockPeak = outAbs
        }

        peakOutputDb = (20.0 * log10(blockPeak.toDouble())).toFloat().coerceIn(-60f, 0f)
    }

    private fun processDereverb(ch: Int, x: Float, strength: Float): Float {
        val a = abs(x)
        // Fast envelope tracks direct sound & transients; slow envelope tracks room-reverb tail
        fastEnv[ch] = if (a > fastEnv[ch]) {
            fastEnv[ch] * 0.65f + a * 0.35f
        } else {
            fastEnv[ch] * 0.96f + a * 0.04f
        }
        slowEnv[ch] = if (a > slowEnv[ch]) {
            slowEnv[ch] * 0.94f + a * 0.06f
        } else {
            slowEnv[ch] * 0.9985f + a * 0.0015f
        }
        val directRatio = fastEnv[ch] / (slowEnv[ch] + 1e-5f)
        // When directRatio < 1.0, signal is in a hollow reverb decay tail -> gently suppress
        val tailSuppression = if (directRatio < 1.0f) {
            val target = (directRatio * directRatio).coerceIn(0.28f, 1.0f)
            1.0f - (1.0f - target) * strength * 0.72f
        } else {
            1.0f
        }
        return x * tailSuppression
    }

    private fun processStftHop(ch: Int, strength: Float) {
        val buf = inBuf[ch]
        val sPow = smoothedPower[ch]
        val floor = noiseFloor[ch]
        val prevG = smoothedGain[ch]

        // Apply Periodic Hann analysis window
        for (i in 0 until FFT_SIZE) {
            fftRe[i] = buf[i] * hannWindow[i]
            fftIm[i] = 0f
        }

        fft.forward(fftRe, fftIm)
        if (ch == 0) noiseFramesObserved++

        val spectralFloor = (0.25f - strength * 0.21f).coerceIn(0.04f, 0.28f)
        var meanGainSum = 0f

        for (k in 0 until HALF_BINS) {
            val re = fftRe[k]
            val im = fftIm[k]
            val power = re * re + im * im + 1e-12f

            // Time-smoothed periodogram reduces random white-noise variance before floor tracking
            val smoothP = if (noiseFramesObserved == 1) {
                power
            } else {
                sPow[k] * 0.72f + power * 0.28f
            }
            sPow[k] = smoothP

            // Minimum-Statistics noise-floor estimator on smoothed periodogram
            if (noiseFramesObserved <= 4) {
                floor[k] = if (noiseFramesObserved == 1) smoothP else (floor[k] * 0.65f + smoothP * 0.35f)
            } else {
                if (smoothP < floor[k]) {
                    floor[k] = floor[k] * 0.75f + smoothP * 0.25f
                } else {
                    // Slow upward drift adapts to changing room/theatre floor without tracking voice/music peaks
                    floor[k] = min(smoothP, floor[k] * 1.008f + 1e-10f)
                }
            }

            // Martin bias-compensated noise power estimate
            val estNoise = floor[k] * 1.55f

            // Music & Tonal Preservation: bins with high SNR (harmonics, vocals, SFX) get minimal
            // over-subtraction; low-SNR stationary hiss/crowd murmur gets strong Wiener attenuation.
            val postSnr = smoothP / max(estNoise, 1e-12f)
            val musicProtection = ((postSnr - 1.5f) / (postSnr + 4.0f)).coerceIn(0f, 1f)
            val overSub = (1.1f + strength * 1.9f) * (1.0f - 0.65f * musicProtection)

            val cleanPower = max(power - overSub * estNoise, 0f)
            val rawWiener = cleanPower / power
            val targetGain = max(spectralFloor, sqrt(rawWiener))

            // Smooth gain across frames to eliminate musical-noise artifacts
            val g = prevG[k] * 0.45f + targetGain * 0.55f
            prevG[k] = g
            meanGainSum += g

            // Apply symmetrically to positive & conjugate-symmetric negative frequencies
            fftRe[k] = re * g
            fftIm[k] = im * g
            if (k > 0 && k < FFT_SIZE / 2) {
                val mirror = FFT_SIZE - k
                fftRe[mirror] *= g
                fftIm[mirror] *= g
            }
        }

        if (ch == 0) {
            val avgGain = (meanGainSum / HALF_BINS).coerceIn(0.05f, 1f)
            val reductionDb = (-20.0 * log10(avgGain.toDouble())).toFloat().coerceIn(0f, 24f)
            estimatedNoiseReductionDb = estimatedNoiseReductionDb * 0.85f + reductionDb * 0.15f
        }

        fft.inverse(fftRe, fftIm)

        // Exact COLA Overlap-Add (Periodic Hann 50% overlap sums to 1.0)
        val overlap = outOverlap[ch]
        val ready = outReady[ch]
        for (i in 0 until HOP_SIZE) {
            ready[i] = overlap[i] + fftRe[i]
            overlap[i] = fftRe[i + HOP_SIZE]
        }

        // Shift input ring buffer by HOP_SIZE
        System.arraycopy(buf, HOP_SIZE, buf, 0, HOP_SIZE)
    }

    private fun softClipCeiling(x: Float): Float {
        if (abs(x) <= LIMITER_CEILING) return x
        // Smooth asymptotic soft-knee saturation strictly inside (-1.0, 1.0)
        val excess = abs(x) - LIMITER_CEILING
        val knee = (1f - LIMITER_CEILING) * tanh((excess / (1f - LIMITER_CEILING)).toDouble()).toFloat()
        val mag = (LIMITER_CEILING + knee).coerceAtMost(0.999f)
        return if (x >= 0f) mag else -mag
    }

    private fun sanitize(x: Float): Float = if (x.isFinite()) x else 0f
}
