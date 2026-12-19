package com.cinerestore.player.video

import com.cinerestore.player.model.QualityTier

/**
 * Adaptive Real-Time GPU Quality Governor with EMA smoothing and hysteresis.
 *
 * Ensures CineRestore's DLSS-V shader pipeline runs smoothly at 30-60 FPS on
 * mid-range and flagship Android GPUs without frame drops or thermal throttling.
 */
class QualityGovernor(
    initialTier: QualityTier = QualityTier.ULTRA,
    private val stepDownFramesRequired: Int = 18,
    private val stepUpFramesRequired: Int = 90
) {
    private var currentTier: QualityTier = initialTier
    private var emaGpuPassMs: Float = 6.0f
    private var overloadCounter: Int = 0
    private var headroomCounter: Int = 0

    val activeTier: QualityTier
        get() = currentTier

    val smoothedGpuPassMs: Float
        get() = emaGpuPassMs

    fun reset(tier: QualityTier = QualityTier.ULTRA) {
        currentTier = tier
        emaGpuPassMs = 6.0f
        overloadCounter = 0
        headroomCounter = 0
    }

    /**
     * Records a GPU render pass duration in milliseconds and returns the
     * recommended [QualityTier] after applying hysteresis.
     */
    fun recordFrameTimeMs(passTimeMs: Float, autoEnabled: Boolean, manualTier: QualityTier): QualityTier {
        val safeMs = passTimeMs.coerceIn(0.1f, 200f)
        emaGpuPassMs = emaGpuPassMs * 0.85f + safeMs * 0.15f

        if (!autoEnabled) {
            currentTier = manualTier
            overloadCounter = 0
            headroomCounter = 0
            return currentTier
        }

        val stepDownThresholdMs = when (currentTier) {
            QualityTier.ULTRA -> 14.5f
            QualityTier.BALANCED -> 18.5f
            QualityTier.PERFORMANCE -> 24.0f
            QualityTier.ECO -> Float.MAX_VALUE
        }

        val stepUpThresholdMs = when (currentTier) {
            QualityTier.ECO -> 11.0f
            QualityTier.PERFORMANCE -> 9.5f
            QualityTier.BALANCED -> 7.5f
            QualityTier.ULTRA -> -1f
        }

        if (emaGpuPassMs > stepDownThresholdMs) {
            overloadCounter++
            headroomCounter = 0
            if (overloadCounter >= stepDownFramesRequired) {
                currentTier = stepDown(currentTier)
                overloadCounter = 0
            }
        } else if (stepUpThresholdMs > 0f && emaGpuPassMs < stepUpThresholdMs) {
            headroomCounter++
            overloadCounter = 0
            if (headroomCounter >= stepUpFramesRequired) {
                currentTier = stepUp(currentTier)
                headroomCounter = 0
            }
        } else {
            overloadCounter = (overloadCounter - 1).coerceAtLeast(0)
            headroomCounter = (headroomCounter - 1).coerceAtLeast(0)
        }

        return currentTier
    }

    private fun stepDown(tier: QualityTier): QualityTier = when (tier) {
        QualityTier.ULTRA -> QualityTier.BALANCED
        QualityTier.BALANCED -> QualityTier.PERFORMANCE
        QualityTier.PERFORMANCE -> QualityTier.ECO
        QualityTier.ECO -> QualityTier.ECO
    }

    private fun stepUp(tier: QualityTier): QualityTier = when (tier) {
        QualityTier.ECO -> QualityTier.PERFORMANCE
        QualityTier.PERFORMANCE -> QualityTier.BALANCED
        QualityTier.BALANCED -> QualityTier.ULTRA
        QualityTier.ULTRA -> QualityTier.ULTRA
    }
}
