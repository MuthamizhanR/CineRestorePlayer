package com.cinerestore.player.player

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.cinerestore.player.audio.CineAudioProcessor
import com.cinerestore.player.data.MediaLibraryRepository
import com.cinerestore.player.data.PlaybackHistoryStore
import com.cinerestore.player.model.AspectRatioMode
import com.cinerestore.player.model.AudioRestorationConfig
import com.cinerestore.player.model.LiveTelemetry
import com.cinerestore.player.model.RestorationPreset
import com.cinerestore.player.model.VideoItem
import com.cinerestore.player.model.VideoRestorationConfig
import com.cinerestore.player.video.DlssVController
import com.cinerestore.player.video.DlssVGlEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TrackOption(
    val id: String,
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val selected: Boolean
)

data class PlayerUiState(
    val libraryVideos: List<VideoItem> = emptyList(),
    val recentStreams: List<String> = emptyList(),
    val selectedFolder: String = "All",
    val searchQuery: String = "",
    val isInPlayer: Boolean = false,
    val currentTitle: String = "",
    val currentUri: Uri? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val isLocked: Boolean = false,
    val showTelemetryHud: Boolean = true,
    val loopPointAMs: Long? = null,
    val loopPointBMs: Long? = null,
    val sleepTimerRemainingSec: Int = 0,
    val activePreset: RestorationPreset = RestorationPreset.SCREEN_RIP_RESCUE,
    val videoConfig: VideoRestorationConfig = RestorationPreset.SCREEN_RIP_RESCUE.video,
    val audioConfig: AudioRestorationConfig = RestorationPreset.SCREEN_RIP_RESCUE.audio,
    val telemetry: LiveTelemetry = LiveTelemetry(),
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val externalSubtitleName: String? = null
)

@OptIn(UnstableApi::class)
class CinePlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val libraryRepo = MediaLibraryRepository(application)
    private val historyStore = PlaybackHistoryStore(application)

    val dlssController = DlssVController(RestorationPreset.SCREEN_RIP_RESCUE.video)
    val cineAudioProcessor = CineAudioProcessor(RestorationPreset.SCREEN_RIP_RESCUE.audio)
    private val spatialLabel = CineAudioProcessor.detectHardwareSpatializerLabel(application)

    private val _uiState = MutableStateFlow(
        PlayerUiState(
            telemetry = LiveTelemetry(spatialModeLabel = spatialLabel)
        )
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    val exoPlayer: ExoPlayer = buildCineExoPlayer(application)

    private var currentSubtitleUri: Uri? = null

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTrackLists(tracks)
            }
        })

        viewModelScope.launch {
            historyStore.recentStreamsFlow.collect { streams ->
                _uiState.update { it.copy(recentStreams = streams) }
            }
        }

        // Live 250ms playback progress, A-B loop, sleep timer & GPU/Audio telemetry updater
        viewModelScope.launch {
            var sleepTickAccum = 0
            while (isActive) {
                val state = _uiState.value
                if (state.isInPlayer) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    val buf = exoPlayer.bufferedPosition.coerceAtLeast(0L)

                    // A-B Loop enforcement
                    val a = state.loopPointAMs
                    val b = state.loopPointBMs
                    if (a != null && b != null && b > a && pos >= b) {
                        exoPlayer.seekTo(a)
                    }

                    // Sleep timer countdown
                    var remainingSleep = state.sleepTimerRemainingSec
                    if (remainingSleep > 0) {
                        sleepTickAccum += 250
                        if (sleepTickAccum >= 1000) {
                            sleepTickAccum = 0
                            remainingSleep = (remainingSleep - 1).coerceAtLeast(0)
                            if (remainingSleep == 0) {
                                exoPlayer.pause()
                            }
                        }
                    }

                    _uiState.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur,
                            bufferedPositionMs = buf,
                            sleepTimerRemainingSec = remainingSleep,
                            telemetry = LiveTelemetry(
                                fps = dlssController.lastFps,
                                gpuPassMs = dlssController.lastGpuPassMs,
                                activeQualityTier = dlssController.activeQualityTier,
                                noiseReductionDb = cineAudioProcessor.estimatedNoiseReductionDb,
                                peakOutputDb = cineAudioProcessor.peakOutputDb,
                                spatialModeLabel = if (it.audioConfig.enabled && it.audioConfig.virtualDolbySpatial > 0.05f) {
                                    spatialLabel
                                } else {
                                    "Stereo PCM"
                                }
                            )
                        )
                    }
                }
                delay(250L)
            }
        }

        refreshLibrary()
    }

    private fun buildCineExoPlayer(context: Context): ExoPlayer {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(cineAudioProcessor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(audioAttrs, /* handleAudioFocus= */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setVideoEffects(listOf(DlssVGlEffect(dlssController)))
            }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            val raw = libraryRepo.loadDeviceVideos()
            val positions = historyStore.getAllPositions(raw.map { it.uri.toString() })
            val enriched = raw.map { item ->
                item.copy(lastPositionMs = positions[item.uri.toString()] ?: 0L)
            }
            _uiState.update { it.copy(libraryVideos = enriched) }
        }
    }

    fun selectFolder(folder: String) {
        _uiState.update { it.copy(selectedFolder = folder) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun openMedia(uri: Uri, title: String, isNetworkStream: Boolean = false) {
        viewModelScope.launch {
            val resumeMs = historyStore.getPosition(uri.toString())
            if (isNetworkStream) {
                historyStore.addRecentStream(uri.toString())
            }
            currentSubtitleUri = null
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .build()
            exoPlayer.setMediaItem(mediaItem)
            exoPlayer.prepare()
            if (resumeMs > 2000L) {
                exoPlayer.seekTo(resumeMs)
            }
            exoPlayer.playWhenReady = true
            _uiState.update {
                it.copy(
                    isInPlayer = true,
                    currentUri = uri,
                    currentTitle = title.ifBlank { uri.lastPathSegment ?: "Stream" },
                    loopPointAMs = null,
                    loopPointBMs = null,
                    externalSubtitleName = null,
                    isLocked = false
                )
            }
        }
    }

    fun attachExternalSubtitle(subtitleUri: Uri, displayName: String) {
        val mediaUri = _uiState.value.currentUri ?: return
        val currentPos = exoPlayer.currentPosition
        val wasPlaying = exoPlayer.isPlaying
        currentSubtitleUri = subtitleUri

        val mimeType = when {
            displayName.endsWith(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
            displayName.endsWith(".ass", ignoreCase = true) ||
                displayName.endsWith(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }

        val subConfig = MediaItem.SubtitleConfiguration.Builder(subtitleUri)
            .setMimeType(mimeType)
            .setLanguage("en")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .setLabel(displayName)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(mediaUri)
            .setSubtitleConfigurations(listOf(subConfig))
            .build()

        exoPlayer.setMediaItem(mediaItem, currentPos)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = wasPlaying
        _uiState.update { it.copy(externalSubtitleName = displayName) }
    }

    fun closePlayer() {
        persistCurrentPosition()
        exoPlayer.pause()
        _uiState.update { it.copy(isInPlayer = false, isLocked = false) }
        refreshLibrary()
    }

    fun persistCurrentPosition() {
        val uri = _uiState.value.currentUri?.toString() ?: return
        val pos = exoPlayer.currentPosition
        val dur = exoPlayer.duration
        viewModelScope.launch {
            historyStore.savePosition(uri, pos, dur)
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekTo(positionMs: Long) {
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        exoPlayer.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun seekRelative(deltaMs: Long) {
        seekTo(exoPlayer.currentPosition + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        exoPlayer.playbackParameters = PlaybackParameters(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun cycleAspectRatio() {
        val modes = AspectRatioMode.entries
        val next = modes[(modes.indexOf(_uiState.value.aspectRatioMode) + 1) % modes.size]
        _uiState.update { it.copy(aspectRatioMode = next) }
    }

    fun setAspectRatio(mode: AspectRatioMode) {
        _uiState.update { it.copy(aspectRatioMode = mode) }
    }

    fun toggleScreenLock() {
        _uiState.update { it.copy(isLocked = !it.isLocked) }
    }

    fun toggleTelemetryHud() {
        _uiState.update { it.copy(showTelemetryHud = !it.showTelemetryHud) }
    }

    fun setLoopPointA() {
        _uiState.update { it.copy(loopPointAMs = exoPlayer.currentPosition, loopPointBMs = null) }
    }

    fun setLoopPointB() {
        val a = _uiState.value.loopPointAMs ?: return
        val b = exoPlayer.currentPosition
        if (b > a + 500L) {
            _uiState.update { it.copy(loopPointBMs = b) }
            exoPlayer.seekTo(a)
        }
    }

    fun clearAbLoop() {
        _uiState.update { it.copy(loopPointAMs = null, loopPointBMs = null) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        _uiState.update { it.copy(sleepTimerRemainingSec = (minutes * 60).coerceAtLeast(0)) }
    }

    fun applyPreset(preset: RestorationPreset) {
        val preserveSplit = _uiState.value.videoConfig.splitScreenEnabled
        val preserveSplitPos = _uiState.value.videoConfig.splitPosition
        val vCfg = preset.video.copy(
            splitScreenEnabled = preserveSplit,
            splitPosition = preserveSplitPos
        ).clamped()
        val aCfg = preset.audio.clamped()
        dlssController.updateConfig(vCfg)
        cineAudioProcessor.updateConfig(aCfg)
        _uiState.update {
            it.copy(
                activePreset = preset,
                videoConfig = vCfg,
                audioConfig = aCfg
            )
        }
        viewModelScope.launch { historyStore.saveLastPreset(preset.name) }
    }

    fun updateVideoConfig(transform: (VideoRestorationConfig) -> VideoRestorationConfig) {
        val updated = transform(_uiState.value.videoConfig).clamped()
        dlssController.updateConfig(updated)
        _uiState.update { it.copy(videoConfig = updated) }
    }

    fun updateAudioConfig(transform: (AudioRestorationConfig) -> AudioRestorationConfig) {
        val updated = transform(_uiState.value.audioConfig).clamped()
        cineAudioProcessor.updateConfig(updated)
        _uiState.update { it.copy(audioConfig = updated) }
    }

    fun selectTrack(option: TrackOption, trackType: Int) {
        val groups = exoPlayer.currentTracks.groups
        if (option.groupIndex !in groups.indices) return
        val group = groups[option.groupIndex].mediaTrackGroup
        val params = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .setOverrideForType(TrackSelectionOverride(group, option.trackIndex))
            .build()
        exoPlayer.trackSelectionParameters = params
    }

    fun disableSubtitles() {
        val params = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        exoPlayer.trackSelectionParameters = params
    }

    private fun refreshTrackLists(tracks: Tracks) {
        val audioList = mutableListOf<TrackOption>()
        val subList = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { gIdx, group ->
            val type = group.type
            if (type == C.TRACK_TYPE_AUDIO || type == C.TRACK_TYPE_TEXT) {
                for (tIdx in 0 until group.length) {
                    val fmt = group.getTrackFormat(tIdx)
                    val lang = fmt.language?.uppercase() ?: "UND"
                    val lbl = fmt.label ?: if (type == C.TRACK_TYPE_AUDIO) {
                        "Audio ${audioList.size + 1} ($lang)"
                    } else {
                        "Subtitle ${subList.size + 1} ($lang)"
                    }
                    val opt = TrackOption(
                        id = "${type}_${gIdx}_$tIdx",
                        label = lbl,
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        selected = group.isTrackSelected(tIdx)
                    )
                    if (type == C.TRACK_TYPE_AUDIO) audioList.add(opt) else subList.add(opt)
                }
            }
        }
        _uiState.update { it.copy(audioTracks = audioList, subtitleTracks = subList) }
    }

    override fun onCleared() {
        persistCurrentPosition()
        exoPlayer.release()
        super.onCleared()
    }
}
