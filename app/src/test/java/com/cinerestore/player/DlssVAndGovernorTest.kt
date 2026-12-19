package com.cinerestore.player

import com.cinerestore.player.model.QualityTier
import com.cinerestore.player.model.RestorationPreset
import com.cinerestore.player.video.DlssVShaders
import com.cinerestore.player.video.QualityGovernor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DlssVAndGovernorTest {

    @Test
    fun qualityGovernorStepsDownOnSustainedOverloadAndRecovers() {
        val gov = QualityGovernor(
            initialTier = QualityTier.ULTRA,
            stepDownFramesRequired = 5,
            stepUpFramesRequired = 10
        )

        // Heavy GPU frames (26ms) should step down ULTRA -> BALANCED -> PERFORMANCE -> ECO
        repeat(40) {
            gov.recordFrameTimeMs(26.0f, autoEnabled = true, manualTier = QualityTier.ULTRA)
        }
        assertEquals(QualityTier.ECO, gov.activeTier)

        // Light GPU frames (4ms) should smoothly recover back to ULTRA
        repeat(120) {
            gov.recordFrameTimeMs(4.0f, autoEnabled = true, manualTier = QualityTier.ULTRA)
        }
        assertEquals(QualityTier.ULTRA, gov.activeTier)
    }

    @Test
    fun qualityGovernorRespectsManualOverride() {
        val gov = QualityGovernor(initialTier = QualityTier.ULTRA)
        val tier = gov.recordFrameTimeMs(50.0f, autoEnabled = false, manualTier = QualityTier.BALANCED)
        assertEquals(QualityTier.BALANCED, tier)
    }

    @Test
    fun allGlslEs300ShadersPassStaticAudit() {
        val shaders = mapOf(
            "VERTEX" to DlssVShaders.VERTEX_SHADER,
            "PASS1" to DlssVShaders.PASS1_DENOISE_TEMPORAL_FRAGMENT,
            "PASS2" to DlssVShaders.PASS2_OPTICAL_RECOVERY_FRAGMENT,
            "PASS3" to DlssVShaders.PASS3_SUPER_RES_RCAS_FRAGMENT
        )
        shaders.forEach { (name, src) ->
            assertTrue("$name missing #version 300 es header", src.trimStart().startsWith("#version 300 es"))
            assertFalse("$name uses deprecated texture2D()", src.contains("texture2D("))
            assertEquals(
                "$name has unbalanced curly braces",
                src.count { it == '{' },
                src.count { it == '}' }
            )
            assertTrue("$name missing main()", src.contains("void main()"))
        }

        // Verify critical uniforms exist for live UI binding & A/B split-screen comparison
        assertTrue(DlssVShaders.PASS1_DENOISE_TEMPORAL_FRAGMENT.contains("uniform sampler2D uPrevTex"))
        assertTrue(DlssVShaders.PASS2_OPTICAL_RECOVERY_FRAGMENT.contains("uniform float uDehazeStrength"))
        assertTrue(DlssVShaders.PASS3_SUPER_RES_RCAS_FRAGMENT.contains("uniform float uSplitPos"))
        assertTrue(DlssVShaders.PASS3_SUPER_RES_RCAS_FRAGMENT.contains("uniform float uSharpeningRcas"))
    }

    @Test
    fun presetsAreValidAndPuristBypassIsIdentity() {
        assertTrue(RestorationPreset.PURIST_BYPASS.video.isIdentity())
        assertTrue(RestorationPreset.PURIST_BYPASS.audio.isIdentity())
        assertFalse(RestorationPreset.SCREEN_RIP_RESCUE.video.isIdentity())
        assertFalse(RestorationPreset.SCREEN_RIP_RESCUE.audio.isIdentity())

        RestorationPreset.entries.forEach { preset ->
            val v = preset.video.clamped()
            val a = preset.audio.clamped()
            assertEquals(5, a.eqBandsDb.size)
            assertTrue(v.splitPosition in 0.05f..0.95f)
        }
    }
}
