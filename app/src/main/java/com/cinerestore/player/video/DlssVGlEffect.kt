package com.cinerestore.player.video

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLES30
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.cinerestore.player.model.QualityTier
import com.cinerestore.player.model.VideoRestorationConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared thread-safe controller bridging Jetpack Compose UI sliders/presets
 * with the live OpenGL ES 3.0 Media3 video render thread at 60fps with zero locking.
 */
class DlssVController(
    initialConfig: VideoRestorationConfig = VideoRestorationConfig()
) {
    private val configRef = AtomicReference(initialConfig.clamped())
    private val governor = QualityGovernor()

    @Volatile
    var lastGpuPassMs: Float = 0f
        private set

    @Volatile
    var lastFps: Float = 0f
        private set

    @Volatile
    var activeQualityTier: QualityTier = QualityTier.ULTRA
        private set

    private var lastFrameTimestampNs: Long = 0L

    fun updateConfig(config: VideoRestorationConfig) {
        configRef.set(config.clamped())
    }

    fun getConfig(): VideoRestorationConfig = configRef.get()

    internal fun onFrameRendered(gpuPassMs: Float, nowNs: Long): QualityTier {
        if (lastFrameTimestampNs > 0L) {
            val dtSec = (nowNs - lastFrameTimestampNs) / 1_000_000_000f
            if (dtSec in 0.001f..1.0f) {
                val instantFps = 1f / dtSec
                lastFps = if (lastFps <= 0.1f) instantFps else lastFps * 0.88f + instantFps * 0.12f
            }
        }
        lastFrameTimestampNs = nowNs
        lastGpuPassMs = gpuPassMs
        val cfg = configRef.get()
        activeQualityTier = governor.recordFrameTimeMs(
            passTimeMs = gpuPassMs,
            autoEnabled = cfg.autoQualityGovernor,
            manualTier = cfg.manualQualityTier
        )
        return activeQualityTier
    }
}

/**
 * Media3 [GlEffect] wrapping the 3-pass real-time DLSS-V OpenGL ES 3.0 restoration pipeline.
 */
@OptIn(UnstableApi::class)
class DlssVGlEffect(
    private val controller: DlssVController
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return DlssVShaderProgram(controller, useHdr)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class DlssVShaderProgram(
    private val controller: DlssVController,
    useHdr: Boolean
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity= */ 1) {

    private var pass1Program: Int = 0
    private var pass2Program: Int = 0
    private var pass3Program: Int = 0

    private var fboPass1: Int = 0
    private var texPass1: Int = 0
    private var fboPass2: Int = 0
    private var texPass2: Int = 0
    private var fboPrev: Int = 0
    private var texPrev: Int = 0

    private var width: Int = 0
    private var height: Int = 0
    private var hasPrevFrame: Boolean = false

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            // x, y, u, v (triangle strip)
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                    1f, -1f, 1f, 0f,
                    -1f, 1f, 0f, 1f,
                    1f, 1f, 1f, 1f
                )
            )
            position(0)
        }

    init {
        try {
            pass1Program = linkProgram(DlssVShaders.VERTEX_SHADER, DlssVShaders.PASS1_DENOISE_TEMPORAL_FRAGMENT)
            pass2Program = linkProgram(DlssVShaders.VERTEX_SHADER, DlssVShaders.PASS2_OPTICAL_RECOVERY_FRAGMENT)
            pass3Program = linkProgram(DlssVShaders.VERTEX_SHADER, DlssVShaders.PASS3_SUPER_RES_RCAS_FRAGMENT)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        if (inputWidth != width || inputHeight != height) {
            width = inputWidth.coerceAtLeast(1)
            height = inputHeight.coerceAtLeast(1)
            releaseFbos()
            val p1 = createFboTexture(width, height)
            fboPass1 = p1.first
            texPass1 = p1.second
            val p2 = createFboTexture(width, height)
            fboPass2 = p2.first
            texPass2 = p2.second
            val prev = createFboTexture(width, height)
            fboPrev = prev.first
            texPrev = prev.second
            hasPrevFrame = false
        }
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val startNs = System.nanoTime()
        val cfg = controller.getConfig()
        val tier = controller.activeQualityTier
        val texelX = 1.0f / width.toFloat()
        val texelY = 1.0f / height.toFloat()

        // Preserve Media3's bound output framebuffer
        val outputFboArr = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, outputFboArr, 0)
        val outputFbo = outputFboArr[0]

        val effectiveBypass = cfg.isIdentity()

        if (effectiveBypass) {
            // Fast single-pass identity copy directly to Media3 output FBO
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, outputFbo)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(pass3Program)
            bindTexture2D(pass3Program, "uInputTex", 0, inputTexId)
            bindTexture2D(pass3Program, "uOrigTex", 1, inputTexId)
            setUniform2f(pass3Program, "uTexelSize", texelX, texelY)
            setUniform1f(pass3Program, "uSharpeningRcas", 0f)
            setUniform1f(pass3Program, "uEdgeSuperRes", 0f)
            setUniform1i(pass3Program, "uQualityLevel", 0)
            setUniform1i(pass3Program, "uSplitEnabled", 0)
            setUniform1f(pass3Program, "uSplitPos", 0.5f)
            drawQuad()
            hasPrevFrame = false
        } else {
            // PASS 1: Bilateral Denoise + Deblock + Motion-Gated Temporal Stabilizer -> fboPass1
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboPass1)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(pass1Program)
            bindTexture2D(pass1Program, "uInputTex", 0, inputTexId)
            bindTexture2D(pass1Program, "uPrevTex", 1, texPrev)
            setUniform2f(pass1Program, "uTexelSize", texelX, texelY)
            setUniform1f(pass1Program, "uDenoiseStrength", cfg.denoiseStrength)
            setUniform1f(pass1Program, "uDeblockStrength", cfg.deblockStrength)
            setUniform1f(pass1Program, "uTemporalStability", cfg.temporalStability)
            setUniform1i(pass1Program, "uHasPrev", if (hasPrevFrame) 1 else 0)
            setUniform1i(pass1Program, "uQualityLevel", tier.shaderLevel)
            drawQuad()

            // PASS 2: Optical Screen-Rip Recovery (Dehaze, Black-Level, Contrast, Color, Vignette) -> fboPass2
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboPass2)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(pass2Program)
            bindTexture2D(pass2Program, "uInputTex", 0, texPass1)
            setUniform2f(pass2Program, "uTexelSize", texelX, texelY)
            setUniform1f(pass2Program, "uDehazeStrength", cfg.dehazeStrength)
            setUniform1f(pass2Program, "uBlackLevelRecovery", cfg.blackLevelRecovery)
            setUniform1f(pass2Program, "uContrastBoost", cfg.contrastBoost)
            setUniform1f(pass2Program, "uColorRecovery", cfg.colorRecovery)
            setUniform1f(pass2Program, "uVignetteRecovery", cfg.vignetteRecovery)
            setUniform1i(pass2Program, "uQualityLevel", tier.shaderLevel)
            drawQuad()

            // PASS 3: DLSS-V Edge-Directed Super-Resolution + RCAS Anti-Ringing + A/B Wipe -> outputFbo
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, outputFbo)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(pass3Program)
            bindTexture2D(pass3Program, "uInputTex", 0, texPass2)
            bindTexture2D(pass3Program, "uOrigTex", 1, inputTexId)
            setUniform2f(pass3Program, "uTexelSize", texelX, texelY)
            setUniform1f(pass3Program, "uSharpeningRcas", cfg.sharpeningRcas)
            setUniform1f(pass3Program, "uEdgeSuperRes", cfg.edgeSuperRes)
            setUniform1i(pass3Program, "uQualityLevel", tier.shaderLevel)
            setUniform1i(pass3Program, "uSplitEnabled", if (cfg.splitScreenEnabled) 1 else 0)
            setUniform1f(pass3Program, "uSplitPos", cfg.splitPosition)
            drawQuad()

            // Ping-pong swap: current denoised Pass 1 texture becomes next frame's temporal reference
            val tmpFbo = fboPrev
            val tmpTex = texPrev
            fboPrev = fboPass1
            texPrev = texPass1
            fboPass1 = tmpFbo
            texPass1 = tmpTex
            hasPrevFrame = true
        }

        val endNs = System.nanoTime()
        val passMs = (endNs - startNs) / 1_000_000f
        controller.onFrameRendered(passMs, endNs)
    }

    override fun release() {
        super.release()
        releaseFbos()
        if (pass1Program != 0) GLES20.glDeleteProgram(pass1Program)
        if (pass2Program != 0) GLES20.glDeleteProgram(pass2Program)
        if (pass3Program != 0) GLES20.glDeleteProgram(pass3Program)
        pass1Program = 0
        pass2Program = 0
        pass3Program = 0
    }

    private fun releaseFbos() {
        val fbos = intArrayOf(fboPass1, fboPass2, fboPrev).filter { it != 0 }.toIntArray()
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos, 0)
        val texs = intArrayOf(texPass1, texPass2, texPrev).filter { it != 0 }.toIntArray()
        if (texs.isNotEmpty()) GLES20.glDeleteTextures(texs.size, texs, 0)
        fboPass1 = 0; texPass1 = 0
        fboPass2 = 0; texPass2 = 0
        fboPrev = 0; texPrev = 0
    }

    private fun createFboTexture(w: Int, h: Int): Pair<Int, Int> {
        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            w,
            h,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null
        )

        val fboIds = IntArray(1)
        GLES20.glGenFramebuffers(1, fboIds, 0)
        val fboId = fboIds[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            texId,
            0
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return Pair(fboId, texId)
    }

    private fun drawQuad() {
        quadBuffer.position(0)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)
        quadBuffer.position(2)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glDisableVertexAttribArray(1)
    }

    private fun bindTexture2D(program: Int, name: String, unit: Int, texId: Int) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(loc, unit)
        }
    }

    private fun setUniform1f(program: Int, name: String, v: Float) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) GLES20.glUniform1f(loc, v)
    }

    private fun setUniform2f(program: Int, name: String, x: Float, y: Float) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) GLES20.glUniform2f(loc, x, y)
    }

    private fun setUniform1i(program: Int, name: String, v: Int) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) GLES20.glUniform1i(loc, v)
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("GLSL link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("GLSL compile failed: $log")
        }
        return shader
    }
}
