package com.cinerestore.player.audio

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.cinerestore.player.model.AudioRestorationConfig
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * AndroidX Media3 [BaseAudioProcessor] bridging ExoPlayer's live PCM audio stream
 * into [CineAudioDspEngine] for real-time theatre noise sanitization & Virtual Dolby upscaling.
 *
 * Accepts PCM 16-bit or Float32 stereo/mono input, converts to Float32 stereo with zero per-call
 * heap allocations, processes through [CineAudioDspEngine], and outputs clean PCM 16-bit stereo.
 */
@OptIn(UnstableApi::class)
class CineAudioProcessor(
    initialConfig: AudioRestorationConfig = AudioRestorationConfig()
) : BaseAudioProcessor() {

    private val configRef = AtomicReference(initialConfig.clamped())
    private var engine: CineAudioDspEngine = CineAudioDspEngine(48000f)
    private var workBuffer = FloatArray(4096)

    val estimatedNoiseReductionDb: Float
        get() = engine.estimatedNoiseReductionDb

    val peakOutputDb: Float
        get() = engine.peakOutputDb

    fun updateConfig(config: AudioRestorationConfig) {
        configRef.set(config.clamped())
    }

    fun getConfig(): AudioRestorationConfig = configRef.get()

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            return AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount !in 1..2) {
            return AudioFormat.NOT_SET
        }
        engine = CineAudioDspEngine(inputAudioFormat.sampleRate.toFloat().coerceAtLeast(8000f))
        return AudioFormat(
            inputAudioFormat.sampleRate,
            /* channelCount= */ 2,
            C.ENCODING_PCM_16BIT
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val inChannels = inputAudioFormat.channelCount
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val frameCount = remaining / (bytesPerSample * inChannels)
        if (frameCount <= 0) return

        val requiredFloats = frameCount * 2
        if (workBuffer.size < requiredFloats) {
            workBuffer = FloatArray(requiredFloats)
        }

        // Convert incoming PCM (16-bit or Float32, mono or stereo) into interleaved Float32 stereo
        if (isFloat) {
            if (inChannels == 2) {
                for (i in 0 until requiredFloats) {
                    workBuffer[i] = inputBuffer.float
                }
            } else {
                for (f in 0 until frameCount) {
                    val s = inputBuffer.float
                    workBuffer[f * 2] = s
                    workBuffer[f * 2 + 1] = s
                }
            }
        } else {
            val inv32768 = 1f / 32768f
            if (inChannels == 2) {
                for (i in 0 until requiredFloats) {
                    workBuffer[i] = inputBuffer.short * inv32768
                }
            } else {
                for (f in 0 until frameCount) {
                    val s = inputBuffer.short * inv32768
                    workBuffer[f * 2] = s
                    workBuffer[f * 2 + 1] = s
                }
            }
        }

        // Real-time DSP sanitization + Virtual Dolby Atmos + True-Peak Limiter
        engine.processInterleavedStereo(workBuffer, frameCount, configRef.get())

        // Write clean 16-bit PCM stereo to Media3 output buffer
        val outBuffer = replaceOutputBuffer(frameCount * 4)
        for (i in 0 until requiredFloats) {
            val clamped = (workBuffer[i] * 32767f).toInt().coerceIn(-32768, 32767)
            outBuffer.putShort(clamped.toShort())
        }
        outBuffer.flip()
    }

    override fun onFlush() {
        engine.reset()
    }

    override fun onReset() {
        engine.reset()
    }

    companion object {
        fun detectHardwareSpatializerLabel(context: Context): String {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
                try {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    val spatializer = am?.spatializer
                    if (spatializer != null && spatializer.isAvailable && spatializer.isEnabled) {
                        return "Dolby + Android Spatializer"
                    }
                } catch (_: Exception) {
                    // Fallback to software virtualizer label
                }
            }
            return "Virtual Dolby Atmos"
        }
    }
}
