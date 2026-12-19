package com.cinerestore.player.model

import android.net.Uri
import kotlin.math.abs

enum class QualityTier(val label: String, val shaderLevel: Int) {
    ECO("Eco (Battery)", 0),
    PERFORMANCE("Performance (60fps)", 1),
    BALANCED("Balanced (HD+)", 2),
    ULTRA("Ultra (DLSS-V Max)", 3)
}

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    CROP("Zoom Crop"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    ORIGINAL("Original")
}

data class VideoRestorationConfig(
    val enabled: Boolean = true,
    val denoiseStrength: Float = 0.65f,
    val deblockStrength: Float = 0.60f,
    val dehazeStrength: Float = 0.55f,
    val blackLevelRecovery: Float = 0.50f,
    val contrastBoost: Float = 0.35f,
    val colorRecovery: Float = 0.45f,
    val sharpeningRcas: Float = 0.72f,
    val edgeSuperRes: Float = 0.70f,
    val temporalStability: Float = 0.45f,
    val vignetteRecovery: Float = 0.25f,
    val autoQualityGovernor: Boolean = true,
    val manualQualityTier: QualityTier = QualityTier.ULTRA,
    val splitScreenEnabled: Boolean = false,
    val splitPosition: Float = 0.5f
) {
    fun clamped(): VideoRestorationConfig = copy(
        denoiseStrength = denoiseStrength.coerceIn(0f, 1f),
        deblockStrength = deblockStrength.coerceIn(0f, 1f),
        dehazeStrength = dehazeStrength.coerceIn(0f, 1f),
        blackLevelRecovery = blackLevelRecovery.coerceIn(0f, 1f),
        contrastBoost = contrastBoost.coerceIn(0f, 1f),
        colorRecovery = colorRecovery.coerceIn(0f, 1f),
        sharpeningRcas = sharpeningRcas.coerceIn(0f, 1f),
        edgeSuperRes = edgeSuperRes.coerceIn(0f, 1f),
        temporalStability = temporalStability.coerceIn(0f, 0.85f),
        vignetteRecovery = vignetteRecovery.coerceIn(0f, 1f),
        splitPosition = splitPosition.coerceIn(0.05f, 0.95f)
    )

    fun isIdentity(): Boolean = !enabled || (
        denoiseStrength <= 0.001f &&
            deblockStrength <= 0.001f &&
            dehazeStrength <= 0.001f &&
            blackLevelRecovery <= 0.001f &&
            contrastBoost <= 0.001f &&
            colorRecovery <= 0.001f &&
            sharpeningRcas <= 0.001f &&
            edgeSuperRes <= 0.001f &&
            temporalStability <= 0.001f &&
            vignetteRecovery <= 0.001f
        )
}

data class AudioRestorationConfig(
    val enabled: Boolean = true,
    val theatreNoiseSanitizer: Float = 0.75f,
    val humAndRumbleRemoval: Boolean = true,
    val dereverbStrength: Float = 0.60f,
    val dialogueClarity: Float = 0.55f,
    val harmonicUpscaler: Float = 0.50f,
    val virtualDolbySpatial: Float = 0.65f,
    val virtualSubBass: Float = 0.45f,
    val loudnessNormalize: Boolean = true,
    val eqBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
) {
    fun clamped(): AudioRestorationConfig = copy(
        theatreNoiseSanitizer = theatreNoiseSanitizer.coerceIn(0f, 1f),
        dereverbStrength = dereverbStrength.coerceIn(0f, 1f),
        dialogueClarity = dialogueClarity.coerceIn(0f, 1f),
        harmonicUpscaler = harmonicUpscaler.coerceIn(0f, 1f),
        virtualDolbySpatial = virtualDolbySpatial.coerceIn(0f, 1f),
        virtualSubBass = virtualSubBass.coerceIn(0f, 1f),
        eqBandsDb = List(5) { idx ->
            (eqBandsDb.getOrElse(idx) { 0f }).coerceIn(-12f, 12f)
        }
    )

    fun isIdentity(): Boolean = !enabled || (
        theatreNoiseSanitizer <= 0.001f &&
            !humAndRumbleRemoval &&
            dereverbStrength <= 0.001f &&
            dialogueClarity <= 0.001f &&
            harmonicUpscaler <= 0.001f &&
            virtualDolbySpatial <= 0.001f &&
            virtualSubBass <= 0.001f &&
            !loudnessNormalize &&
            eqBandsDb.all { abs(it) <= 0.05f }
        )
}

enum class RestorationPreset(
    val title: String,
    val subtitle: String,
    val video: VideoRestorationConfig,
    val audio: AudioRestorationConfig
) {
    SCREEN_RIP_RESCUE(
        title = "Screen-Rip Rescue",
        subtitle = "Optical dehaze, temporal denoise, 4K edge-SR & room noise wipe",
        video = VideoRestorationConfig(
            enabled = true,
            denoiseStrength = 0.78f,
            deblockStrength = 0.75f,
            dehazeStrength = 0.70f,
            blackLevelRecovery = 0.65f,
            contrastBoost = 0.45f,
            colorRecovery = 0.58f,
            sharpeningRcas = 0.78f,
            edgeSuperRes = 0.80f,
            temporalStability = 0.55f,
            vignetteRecovery = 0.40f
        ),
        audio = AudioRestorationConfig(
            enabled = true,
            theatreNoiseSanitizer = 0.82f,
            humAndRumbleRemoval = true,
            dereverbStrength = 0.70f,
            dialogueClarity = 0.68f,
            harmonicUpscaler = 0.62f,
            virtualDolbySpatial = 0.70f,
            virtualSubBass = 0.50f,
            loudnessNormalize = true,
            eqBandsDb = listOf(1.5f, -1.0f, 2.5f, 2.0f, 2.5f)
        )
    ),
    CINEMA_4K_UPSCALE(
        title = "Cinema 4K Upscale",
        subtitle = "Clean HD→4K DLSS-V edge detail + Dolby Spatial Atmos",
        video = VideoRestorationConfig(
            enabled = true,
            denoiseStrength = 0.25f,
            deblockStrength = 0.20f,
            dehazeStrength = 0.18f,
            blackLevelRecovery = 0.25f,
            contrastBoost = 0.28f,
            colorRecovery = 0.22f,
            sharpeningRcas = 0.68f,
            edgeSuperRes = 0.85f,
            temporalStability = 0.30f,
            vignetteRecovery = 0.0f
        ),
        audio = AudioRestorationConfig(
            enabled = true,
            theatreNoiseSanitizer = 0.20f,
            humAndRumbleRemoval = false,
            dereverbStrength = 0.10f,
            dialogueClarity = 0.35f,
            harmonicUpscaler = 0.45f,
            virtualDolbySpatial = 0.85f,
            virtualSubBass = 0.60f,
            loudnessNormalize = true,
            eqBandsDb = listOf(2.0f, 0.5f, 1.0f, 1.5f, 2.0f)
        )
    ),
    ANIME_CRISP(
        title = "Anime / 2D Crisp",
        subtitle = "Ultra-sharp line art reconstruction & vibrant palette",
        video = VideoRestorationConfig(
            enabled = true,
            denoiseStrength = 0.45f,
            deblockStrength = 0.55f,
            dehazeStrength = 0.15f,
            blackLevelRecovery = 0.20f,
            contrastBoost = 0.32f,
            colorRecovery = 0.40f,
            sharpeningRcas = 0.88f,
            edgeSuperRes = 0.92f,
            temporalStability = 0.25f,
            vignetteRecovery = 0.0f
        ),
        audio = AudioRestorationConfig(
            enabled = true,
            theatreNoiseSanitizer = 0.15f,
            humAndRumbleRemoval = false,
            dereverbStrength = 0.0f,
            dialogueClarity = 0.40f,
            harmonicUpscaler = 0.50f,
            virtualDolbySpatial = 0.60f,
            virtualSubBass = 0.35f,
            loudnessNormalize = true,
            eqBandsDb = listOf(1.0f, 0.0f, 1.5f, 2.0f, 2.5f)
        )
    ),
    NIGHT_DIALOGUE(
        title = "Night Dialogue",
        subtitle = "Crystal-clear voices, soft peaks, comfortable late-night viewing",
        video = VideoRestorationConfig(
            enabled = true,
            denoiseStrength = 0.40f,
            deblockStrength = 0.35f,
            dehazeStrength = 0.25f,
            blackLevelRecovery = 0.30f,
            contrastBoost = 0.15f,
            colorRecovery = 0.20f,
            sharpeningRcas = 0.50f,
            edgeSuperRes = 0.55f,
            temporalStability = 0.35f,
            vignetteRecovery = 0.0f
        ),
        audio = AudioRestorationConfig(
            enabled = true,
            theatreNoiseSanitizer = 0.55f,
            humAndRumbleRemoval = true,
            dereverbStrength = 0.45f,
            dialogueClarity = 0.85f,
            harmonicUpscaler = 0.30f,
            virtualDolbySpatial = 0.30f,
            virtualSubBass = 0.15f,
            loudnessNormalize = true,
            eqBandsDb = listOf(-2.0f, -1.0f, 4.0f, 3.0f, 0.5f)
        )
    ),
    PURIST_BYPASS(
        title = "Purist Bypass",
        subtitle = "Zero processing — original unmodified video & audio",
        video = VideoRestorationConfig(
            enabled = false,
            denoiseStrength = 0f,
            deblockStrength = 0f,
            dehazeStrength = 0f,
            blackLevelRecovery = 0f,
            contrastBoost = 0f,
            colorRecovery = 0f,
            sharpeningRcas = 0f,
            edgeSuperRes = 0f,
            temporalStability = 0f,
            vignetteRecovery = 0f
        ),
        audio = AudioRestorationConfig(
            enabled = false,
            theatreNoiseSanitizer = 0f,
            humAndRumbleRemoval = false,
            dereverbStrength = 0f,
            dialogueClarity = 0f,
            harmonicUpscaler = 0f,
            virtualDolbySpatial = 0f,
            virtualSubBass = 0f,
            loudnessNormalize = false,
            eqBandsDb = listOf(0f, 0f, 0f, 0f, 0f)
        )
    )
}

data class LiveTelemetry(
    val fps: Float = 0f,
    val gpuPassMs: Float = 0f,
    val activeQualityTier: QualityTier = QualityTier.ULTRA,
    val noiseReductionDb: Float = 0f,
    val peakOutputDb: Float = -60f,
    val spatialModeLabel: String = "Virtual Dolby Atmos"
)

data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long,
    val lastPositionMs: Long = 0L
) {
    val resolutionBadge: String
        get() = when {
            height >= 2160 || width >= 3840 -> "4K"
            height >= 1440 -> "2K"
            height >= 1080 -> "1080p"
            height >= 720 -> "720p"
            height >= 480 -> "SD"
            height > 0 -> "VCD/CAM"
            else -> "VIDEO"
        }
}
