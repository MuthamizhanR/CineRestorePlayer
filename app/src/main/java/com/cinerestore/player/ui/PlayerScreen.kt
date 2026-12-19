package com.cinerestore.player.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cinerestore.player.model.AspectRatioMode
import com.cinerestore.player.model.AudioRestorationConfig
import com.cinerestore.player.model.RestorationPreset
import com.cinerestore.player.model.VideoRestorationConfig
import com.cinerestore.player.player.PlayerUiState
import com.cinerestore.player.player.TrackOption
import com.cinerestore.player.ui.theme.LocalCineColors
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    exoPlayer: ExoPlayer,
    uiState: PlayerUiState,
    isInPipMode: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onCycleAspectRatio: () -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onToggleLock: () -> Unit,
    onToggleOrientation: () -> Unit,
    onEnterPip: () -> Unit,
    onApplyPreset: (RestorationPreset) -> Unit,
    onUpdateVideo: ((VideoRestorationConfig) -> VideoRestorationConfig) -> Unit,
    onUpdateAudio: ((AudioRestorationConfig) -> AudioRestorationConfig) -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onToggleTelemetry: () -> Unit,
    onSelectTrack: (TrackOption, Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val cineColors = LocalCineColors.current

    var controlsVisible by remember { mutableStateOf(true) }
    var studioSheetOpen by remember { mutableStateOf(false) }
    var studioInitialTab by remember { mutableIntStateOf(0) }
    var viewportSize by remember { mutableStateOf(IntSize(1, 1)) }
    var gestureBannerText by remember { mutableStateOf<String?>(null) }

    // Auto-hide controls after 4 seconds of playback
    LaunchedEffect(controlsVisible, uiState.isPlaying, studioSheetOpen) {
        if (controlsVisible && uiState.isPlaying && !studioSheetOpen) {
            delay(4000L)
            controlsVisible = false
        }
    }

    // Clear gesture banner shortly after gesture finishes
    LaunchedEffect(gestureBannerText) {
        if (gestureBannerText != null) {
            delay(900L)
            gestureBannerText = null
        }
    }

    val resizeMode = when (uiState.aspectRatioMode) {
        AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        AspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
        AspectRatioMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onSizeChanged { viewportSize = it }
    ) {
        // Hardware-accelerated Media3 PlayerView with live DLSS-V GlEffect attached
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        // VLC-Class Gesture Layer (disabled in PiP)
        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(uiState.isLocked, viewportSize) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (uiState.isLocked) return@detectTapGestures
                                val isRight = offset.x > viewportSize.width * 0.5f
                                val delta = if (isRight) 10_000L else -10_000L
                                onSeekRelative(delta)
                                gestureBannerText = if (isRight) "+10s >>" else "<< -10s"
                            }
                        )
                    }
                    .pointerInput(uiState.isLocked, viewportSize, uiState.videoConfig.splitScreenEnabled) {
                        var dragMode = 0 // 1=seek, 2=brightness, 3=volume, 4=splitWipe
                        var seekAccumMs = 0L
                        detectDragGestures(
                            onDragStart = { start ->
                                dragMode = 0
                                seekAccumMs = 0L
                                if (!uiState.isLocked && uiState.videoConfig.splitScreenEnabled) {
                                    val splitX = uiState.videoConfig.splitPosition * viewportSize.width
                                    if (abs(start.x - splitX) < 72f) {
                                        dragMode = 4
                                    }
                                }
                            },
                            onDrag = { change, dragAmount ->
                                if (uiState.isLocked) return@detectDragGestures
                                change.consume()
                                if (dragMode == 4) {
                                    val newSplit = (change.position.x / viewportSize.width.coerceAtLeast(1))
                                        .coerceIn(0.05f, 0.95f)
                                    onUpdateVideo { it.copy(splitPosition = newSplit) }
                                    gestureBannerText = "A/B Split ${(newSplit * 100).toInt()}%"
                                    return@detectDragGestures
                                }
                                if (dragMode == 0) {
                                    dragMode = if (abs(dragAmount.x) > abs(dragAmount.y)) {
                                        1
                                    } else if (change.position.x < viewportSize.width * 0.5f) {
                                        2
                                    } else {
                                        3
                                    }
                                }
                                when (dragMode) {
                                    1 -> {
                                        val deltaMs = (dragAmount.x * 90f).toLong()
                                        seekAccumMs += deltaMs
                                        onSeekRelative(deltaMs)
                                        val sign = if (seekAccumMs >= 0) "+" else ""
                                        gestureBannerText = "Seek $sign${seekAccumMs / 1000}s"
                                    }
                                    2 -> {
                                        activity?.window?.let { win ->
                                            val lp = win.attributes
                                            val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                            val next = (cur - dragAmount.y / viewportSize.height.coerceAtLeast(1) * 1.4f)
                                                .coerceIn(0.02f, 1.0f)
                                            lp.screenBrightness = next
                                            win.attributes = lp
                                            gestureBannerText = "Brightness ${(next * 100).toInt()}%"
                                        }
                                    }
                                    3 -> {
                                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        if (abs(dragAmount.y) > 12f) {
                                            val step = if (dragAmount.y < 0f) 1 else -1
                                            val nextVol = (curVol + step).coerceIn(0, maxVol)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                            gestureBannerText = "Volume ${(nextVol * 100 / maxVol)}%"
                                        }
                                    }
                                }
                            }
                        )
                    }
            )
        }

        // Split-Screen A/B Labels when active
        if (!isInPipMode && uiState.videoConfig.splitScreenEnabled) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = cineColors.overlayScrim,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "ORIGINAL (RAW)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = cineColors.overlayScrim,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "DLSS-V RESTORED",
                        style = MaterialTheme.typography.labelSmall,
                        color = cineColors.dlssAccent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Live Gesture Feedback Pill
        gestureBannerText?.let { pillText ->
            Surface(
                color = cineColors.overlayScrim,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = pillText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = cineColors.dlssAccent,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        // Live DLSS-V + Dolby Telemetry HUD (compact top-right pill)
        if (!isInPipMode && uiState.showTelemetryHud && !controlsVisible) {
            Surface(
                color = cineColors.overlayScrim,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                val t = uiState.telemetry
                Text(
                    text = String.format(
                        Locale.US,
                        "DLSS-V %s | %.0f FPS | %.1fms | NR -%.1fdB",
                        t.activeQualityTier.name,
                        t.fps,
                        t.gpuPassMs,
                        t.noiseReductionDb
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = cineColors.dlssAccent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Controls Overlay
        AnimatedVisibility(
            visible = !isInPipMode && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            if (uiState.isLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                ) {
                    Surface(
                        color = cineColors.overlayScrim,
                        shape = CircleShape,
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        IconButton(onClick = onToggleLock) {
                            Icon(Icons.Default.Lock, contentDescription = "Unlock", tint = cineColors.dolbyAccent)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    cineColors.overlayScrim,
                                    Color.Transparent,
                                    Color.Transparent,
                                    cineColors.overlayScrim
                                )
                            )
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.currentTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val t = uiState.telemetry
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%s • %s • %.0f FPS • NR -%.1f dB",
                                    uiState.activePreset.title,
                                    t.spatialModeLabel,
                                    t.fps,
                                    t.noiseReductionDb
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = cineColors.dlssAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                onUpdateVideo { it.copy(splitScreenEnabled = !it.splitScreenEnabled) }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Compare,
                                contentDescription = "A/B Split Compare",
                                tint = if (uiState.videoConfig.splitScreenEnabled) {
                                    cineColors.dlssAccent
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "PiP")
                        }
                        IconButton(onClick = onToggleOrientation) {
                            Icon(Icons.Default.ScreenRotation, contentDescription = "Rotate")
                        }
                        IconButton(onClick = onToggleLock) {
                            Icon(Icons.Default.LockOpen, contentDescription = "Lock Screen")
                        }
                    }

                    // Center Transport Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onSeekRelative(-10_000L) },
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Replay10, contentDescription = "-10s", modifier = Modifier.size(34.dp))
                        }
                        Spacer(modifier = Modifier.width(24.dp))
                        Surface(
                            color = cineColors.dlssAccent.copy(alpha = 0.22f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = onTogglePlayPause,
                                modifier = Modifier.size(68.dp)
                            ) {
                                Icon(
                                    imageVector = if (uiState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = cineColors.dlssAccent,
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(24.dp))
                        IconButton(
                            onClick = { onSeekRelative(10_000L) },
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Forward10, contentDescription = "+10s", modifier = Modifier.size(34.dp))
                        }
                    }

                    // Bottom Scrubber & Studio Controls
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val dur = uiState.durationMs.coerceAtLeast(1L)
                        var scrubbing by remember { mutableStateOf(false) }
                        var scrubPos by remember { mutableFloatStateOf(0f) }
                        val sliderVal = if (scrubbing) scrubPos else (uiState.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(formatDurationMs(uiState.positionMs), style = MaterialTheme.typography.labelSmall)
                            if (uiState.sleepTimerRemainingSec > 0) {
                                Text(
                                    "Sleep ${uiState.sleepTimerRemainingSec / 60}m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cineColors.dolbyAccent
                                )
                            }
                            Text(formatDurationMs(uiState.durationMs), style = MaterialTheme.typography.labelSmall)
                        }

                        Slider(
                            value = sliderVal,
                            onValueChange = {
                                scrubbing = true
                                scrubPos = it
                            },
                            onValueChangeFinished = {
                                scrubbing = false
                                onSeekTo((scrubPos * dur).toLong())
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioActionButton(
                                icon = Icons.Default.AutoAwesome,
                                label = "DLSS-V",
                                tint = cineColors.dlssAccent
                            ) {
                                studioInitialTab = 0
                                studioSheetOpen = true
                            }
                            StudioActionButton(
                                icon = Icons.Default.GraphicEq,
                                label = "Dolby Audio",
                                tint = cineColors.dolbyAccent
                            ) {
                                studioInitialTab = 1
                                studioSheetOpen = true
                            }
                            StudioActionButton(
                                icon = Icons.Default.AspectRatio,
                                label = uiState.aspectRatioMode.label,
                                tint = MaterialTheme.colorScheme.onSurface
                            ) {
                                onCycleAspectRatio()
                            }
                            StudioActionButton(
                                icon = Icons.Default.Tune,
                                label = "VLC Tools (${uiState.playbackSpeed}x)",
                                tint = MaterialTheme.colorScheme.onSurface
                            ) {
                                studioInitialTab = 2
                                studioSheetOpen = true
                            }
                        }
                    }
                }
            }
        }
    }

    if (studioSheetOpen) {
        EnhancementStudioSheet(
            uiState = uiState,
            initialTab = studioInitialTab,
            onDismiss = { studioSheetOpen = false },
            onApplyPreset = onApplyPreset,
            onUpdateVideo = onUpdateVideo,
            onUpdateAudio = onUpdateAudio,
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

@Composable
private fun StudioActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        IconButton(onClick = onClick) {
            Icon(imageVector = icon, contentDescription = label, tint = tint)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1
        )
    }
}
