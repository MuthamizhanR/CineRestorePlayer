package com.cinerestore.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import com.cinerestore.player.model.AspectRatioMode
import com.cinerestore.player.model.AudioRestorationConfig
import com.cinerestore.player.model.QualityTier
import com.cinerestore.player.model.RestorationPreset
import com.cinerestore.player.model.VideoRestorationConfig
import com.cinerestore.player.player.PlayerUiState
import com.cinerestore.player.player.TrackOption
import com.cinerestore.player.ui.theme.LocalCineColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhancementStudioSheet(
    uiState: PlayerUiState,
    initialTab: Int = 0,
    onDismiss: () -> Unit,
    onApplyPreset: (RestorationPreset) -> Unit,
    onUpdateVideo: ((VideoRestorationConfig) -> VideoRestorationConfig) -> Unit,
    onUpdateAudio: ((AudioRestorationConfig) -> AudioRestorationConfig) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onToggleTelemetry: () -> Unit,
    onSelectTrack: (TrackOption, Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    val tabs = listOf("DLSS-V Video", "Dolby Audio", "VLC Tools")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 16.dp)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(label, fontWeight = FontWeight.SemiBold) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (selectedTab) {
                    0 -> VideoDlssTab(
                        uiState = uiState,
                        onApplyPreset = onApplyPreset,
                        onUpdateVideo = onUpdateVideo
                    )
                    1 -> AudioDolbyTab(
                        uiState = uiState,
                        onUpdateAudio = onUpdateAudio
                    )
                    2 -> VlcToolsTab(
                        uiState = uiState,
                        onSetSpeed = onSetSpeed,
                        onSetAspectRatio = onSetAspectRatio,
                        onSetLoopA = onSetLoopA,
                        onSetLoopB = onSetLoopB,
                        onClearLoop = onClearLoop,
                        onSetSleepTimer = onSetSleepTimer,
                        onToggleTelemetry = onToggleTelemetry,
                        onSelectTrack = onSelectTrack,
                        onDisableSubtitles = onDisableSubtitles,
                        onPickExternalSubtitle = onPickExternalSubtitle
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoDlssTab(
    uiState: PlayerUiState,
    onApplyPreset: (RestorationPreset) -> Unit,
    onUpdateVideo: ((VideoRestorationConfig) -> VideoRestorationConfig) -> Unit
) {
    val cfg = uiState.videoConfig
    val cineColors = LocalCineColors.current

    Text(
        text = "ONE-TAP RESTORATION PRESETS",
        style = MaterialTheme.typography.labelSmall,
        color = cineColors.dlssAccent,
        fontWeight = FontWeight.Bold
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(RestorationPreset.entries) { preset ->
            FilterChip(
                selected = uiState.activePreset == preset,
                onClick = { onApplyPreset(preset) },
                label = { Text(preset.title) }
            )
        }
    }

    ToggleRow(
        title = "DLSS-V Real-Time Engine",
        subtitle = "Zero-distortion 3-pass GPU super-res & cam-rip restoration",
        checked = cfg.enabled,
        onCheckedChange = { enabled -> onUpdateVideo { it.copy(enabled = enabled) } }
    )
    ToggleRow(
        title = "Live A/B Split-Screen Wipe",
        subtitle = "Drag vertical divider on video to compare Original vs Restored",
        checked = cfg.splitScreenEnabled,
        onCheckedChange = { split -> onUpdateVideo { it.copy(splitScreenEnabled = split) } }
    )
    ToggleRow(
        title = "Adaptive FPS Quality Governor",
        subtitle = "Auto-scales GPU shader tier to lock smooth 30-60 FPS",
        checked = cfg.autoQualityGovernor,
        onCheckedChange = { auto -> onUpdateVideo { it.copy(autoQualityGovernor = auto) } }
    )

    if (!cfg.autoQualityGovernor) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(QualityTier.entries) { tier ->
                FilterChip(
                    selected = cfg.manualQualityTier == tier,
                    onClick = { onUpdateVideo { it.copy(manualQualityTier = tier) } },
                    label = { Text(tier.label) }
                )
            }
        }
    }

    HorizontalDivider()

    PercentSlider("DLSS-V Edge Super-Resolution", cfg.edgeSuperRes) { v ->
        onUpdateVideo { it.copy(enabled = true, edgeSuperRes = v) }
    }
    PercentSlider("RCAS Anti-Ringing Sharpening", cfg.sharpeningRcas) { v ->
        onUpdateVideo { it.copy(enabled = true, sharpeningRcas = v) }
    }
    PercentSlider("Cam-Rip Bilateral Denoise", cfg.denoiseStrength) { v ->
        onUpdateVideo { it.copy(enabled = true, denoiseStrength = v) }
    }
    PercentSlider("VCD / MPEG Deblock", cfg.deblockStrength) { v ->
        onUpdateVideo { it.copy(enabled = true, deblockStrength = v) }
    }
    PercentSlider("Temporal Flicker Stabilizer", cfg.temporalStability, maxVal = 0.85f) { v ->
        onUpdateVideo { it.copy(enabled = true, temporalStability = v) }
    }
    PercentSlider("Screen-Rip Optical Dehaze", cfg.dehazeStrength) { v ->
        onUpdateVideo { it.copy(enabled = true, dehazeStrength = v) }
    }
    PercentSlider("Cinema Black-Level Recovery", cfg.blackLevelRecovery) { v ->
        onUpdateVideo { it.copy(enabled = true, blackLevelRecovery = v) }
    }
    PercentSlider("Local Adaptive Contrast", cfg.contrastBoost) { v ->
        onUpdateVideo { it.copy(enabled = true, contrastBoost = v) }
    }
    PercentSlider("Cinema Color Vibrance", cfg.colorRecovery) { v ->
        onUpdateVideo { it.copy(enabled = true, colorRecovery = v) }
    }
    PercentSlider("Lens Vignette Recovery", cfg.vignetteRecovery) { v ->
        onUpdateVideo { it.copy(enabled = true, vignetteRecovery = v) }
    }
}

@Composable
private fun AudioDolbyTab(
    uiState: PlayerUiState,
    onUpdateAudio: ((AudioRestorationConfig) -> AudioRestorationConfig) -> Unit
) {
    val cfg = uiState.audioConfig
    val cineColors = LocalCineColors.current

    ToggleRow(
        title = "CineAudio Real-Time DSP",
        subtitle = "Sanitizes theatre noise without losing music/SFX + True-Peak Limiter",
        checked = cfg.enabled,
        onCheckedChange = { on -> onUpdateAudio { it.copy(enabled = on) } }
    )
    ToggleRow(
        title = "Hum & Projector Rumble Filter",
        subtitle = "65Hz high-pass + 50/60Hz electrical mains notch",
        checked = cfg.humAndRumbleRemoval,
        onCheckedChange = { on -> onUpdateAudio { it.copy(enabled = true, humAndRumbleRemoval = on) } }
    )
    ToggleRow(
        title = "Cinema Loudness Normalizer",
        subtitle = "Balanced volume with -0.3 dBFS anti-distortion ceiling",
        checked = cfg.loudnessNormalize,
        onCheckedChange = { on -> onUpdateAudio { it.copy(enabled = true, loudnessNormalize = on) } }
    )

    HorizontalDivider()

    PercentSlider("Theatre / Room Noise Sanitizer", cfg.theatreNoiseSanitizer) { v ->
        onUpdateAudio { it.copy(enabled = true, theatreNoiseSanitizer = v) }
    }
    PercentSlider("Hall / Room Dereverberation", cfg.dereverbStrength) { v ->
        onUpdateAudio { it.copy(enabled = true, dereverbStrength = v) }
    }
    PercentSlider("Dialogue Clarity & Presence", cfg.dialogueClarity) { v ->
        onUpdateAudio { it.copy(enabled = true, dialogueClarity = v) }
    }
    PercentSlider("Audio Upscaler (SBR Harmonic Exciter)", cfg.harmonicUpscaler) { v ->
        onUpdateAudio { it.copy(enabled = true, harmonicUpscaler = v) }
    }
    PercentSlider("Virtual Dolby Atmos Spatializer", cfg.virtualDolbySpatial) { v ->
        onUpdateAudio { it.copy(enabled = true, virtualDolbySpatial = v) }
    }
    PercentSlider("Psychoacoustic Virtual Sub-Bass", cfg.virtualSubBass) { v ->
        onUpdateAudio { it.copy(enabled = true, virtualSubBass = v) }
    }

    HorizontalDivider()

    Text(
        text = "5-BAND GRAPHIC EQUALIZER",
        style = MaterialTheme.typography.labelSmall,
        color = cineColors.dolbyAccent,
        fontWeight = FontWeight.Bold
    )
    val bandLabels = listOf("60 Hz (Sub)", "230 Hz (Warmth)", "910 Hz (Mid)", "3.6 kHz (Voice)", "12 kHz (Air)")
    bandLabels.forEachIndexed { idx, label ->
        val db = cfg.eqBandsDb.getOrElse(idx) { 0f }
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(label, style = MaterialTheme.typography.bodySmall)
                Text(
                    String.format(Locale.US, "%+.1f dB", db),
                    style = MaterialTheme.typography.bodySmall,
                    color = cineColors.dolbyAccent
                )
            }
            Slider(
                value = db,
                onValueChange = { newDb ->
                    onUpdateAudio { curr ->
                        val updated = curr.eqBandsDb.toMutableList()
                        while (updated.size < 5) updated.add(0f)
                        updated[idx] = newDb
                        curr.copy(enabled = true, eqBandsDb = updated)
                    }
                },
                valueRange = -12f..12f
            )
        }
    }
}

@Composable
private fun VlcToolsTab(
    uiState: PlayerUiState,
    onSetSpeed: (Float) -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onToggleTelemetry: () -> Unit,
    onSelectTrack: (TrackOption, Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit
) {
    Text("Playback Speed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(speeds) { sp ->
            FilterChip(
                selected = kotlin.math.abs(uiState.playbackSpeed - sp) < 0.02f,
                onClick = { onSetSpeed(sp) },
                label = { Text("${sp}x") }
            )
        }
    }

    Text("Aspect Ratio", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(AspectRatioMode.entries) { mode ->
            FilterChip(
                selected = uiState.aspectRatioMode == mode,
                onClick = { onSetAspectRatio(mode) },
                label = { Text(mode.label) }
            )
        }
    }

    Text("A-B Loop", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onSetLoopA, shape = RoundedCornerShape(10.dp)) {
            Text(uiState.loopPointAMs?.let { "A: ${formatDurationMs(it)}" } ?: "Set A")
        }
        OutlinedButton(
            onClick = onSetLoopB,
            enabled = uiState.loopPointAMs != null,
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(uiState.loopPointBMs?.let { "B: ${formatDurationMs(it)}" } ?: "Set B")
        }
        if (uiState.loopPointAMs != null) {
            OutlinedButton(onClick = onClearLoop, shape = RoundedCornerShape(10.dp)) {
                Text("Clear")
            }
        }
    }

    Text("Sleep Timer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    val sleepOpts = listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(sleepOpts) { (mins, label) ->
            FilterChip(
                selected = (mins == 0 && uiState.sleepTimerRemainingSec == 0) ||
                    (mins > 0 && uiState.sleepTimerRemainingSec in ((mins - 1) * 60 + 1)..(mins * 60)),
                onClick = { onSetSleepTimer(mins) },
                label = { Text(label) }
            )
        }
    }

    HorizontalDivider()

    Text("Subtitles & Audio Tracks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Button(
        onClick = onPickExternalSubtitle,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            uiState.externalSubtitleName?.let { "Loaded: $it (Change .srt/.vtt)" }
                ?: "Load External Subtitle (.srt / .vtt)"
        )
    }

    if (uiState.subtitleTracks.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = uiState.subtitleTracks.none { it.selected },
                    onClick = onDisableSubtitles,
                    label = { Text("Sub: Off") }
                )
            }
            items(uiState.subtitleTracks, key = { it.id }) { track ->
                FilterChip(
                    selected = track.selected,
                    onClick = { onSelectTrack(track, C.TRACK_TYPE_TEXT) },
                    label = { Text(track.label) }
                )
            }
        }
    }

    if (uiState.audioTracks.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(uiState.audioTracks, key = { it.id }) { track ->
                FilterChip(
                    selected = track.selected,
                    onClick = { onSelectTrack(track, C.TRACK_TYPE_AUDIO) },
                    label = { Text(track.label) }
                )
            }
        }
    }

    ToggleRow(
        title = "Live DLSS-V / Dolby Telemetry HUD",
        subtitle = "Shows live FPS, GPU pass time, quality tier & noise reduction dB",
        checked = uiState.showTelemetryHud,
        onCheckedChange = { onToggleTelemetry() }
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PercentSlider(
    label: String,
    value: Float,
    maxVal: Float = 1.0f,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                "${(value / maxVal * 100f).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(0f, maxVal),
            onValueChange = onValueChange,
            valueRange = 0f..maxVal
        )
    }
}
