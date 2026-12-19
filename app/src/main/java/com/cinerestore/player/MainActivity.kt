package com.cinerestore.player

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.cinerestore.player.player.CinePlayerViewModel
import com.cinerestore.player.ui.LibraryScreen
import com.cinerestore.player.ui.PlayerScreen
import com.cinerestore.player.ui.theme.CineRestoreTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CinePlayerViewModel by viewModels()
    private var hasStoragePermission by mutableStateOf(false)
    private var isInPipMode by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasStoragePermission = granted
        if (granted) viewModel.refreshLibrary()
    }

    private val openVideoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Non-persistable URI is still playable for the current session
            }
            viewModel.openMedia(uri, resolveDisplayName(uri), isNetworkStream = false)
        }
    }

    private val openSubtitleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachExternalSubtitle(uri, resolveDisplayName(uri))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hasStoragePermission = checkMediaPermission()
        handleIncomingIntent(intent)

        setContent {
            CineRestoreTheme {
                val uiState by viewModel.uiState.collectAsState()

                LaunchedEffect(uiState.isInPlayer) {
                    updateSystemBars(immersive = uiState.isInPlayer)
                }

                if (uiState.isInPlayer) {
                    BackHandler(enabled = !isInPipMode) {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        viewModel.closePlayer()
                    }
                    PlayerScreen(
                        exoPlayer = viewModel.exoPlayer,
                        uiState = uiState,
                        isInPipMode = isInPipMode,
                        onBack = {
                            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            viewModel.closePlayer()
                        },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeekTo = viewModel::seekTo,
                        onSeekRelative = viewModel::seekRelative,
                        onSetSpeed = viewModel::setPlaybackSpeed,
                        onCycleAspectRatio = viewModel::cycleAspectRatio,
                        onSetAspectRatio = viewModel::setAspectRatio,
                        onToggleLock = viewModel::toggleScreenLock,
                        onToggleOrientation = ::toggleOrientation,
                        onEnterPip = ::triggerPip,
                        onApplyPreset = viewModel::applyPreset,
                        onUpdateVideo = viewModel::updateVideoConfig,
                        onUpdateAudio = viewModel::updateAudioConfig,
                        onSetLoopA = viewModel::setLoopPointA,
                        onSetLoopB = viewModel::setLoopPointB,
                        onClearLoop = viewModel::clearAbLoop,
                        onSetSleepTimer = viewModel::setSleepTimerMinutes,
                        onToggleTelemetry = viewModel::toggleTelemetryHud,
                        onSelectTrack = viewModel::selectTrack,
                        onDisableSubtitles = viewModel::disableSubtitles,
                        onPickExternalSubtitle = {
                            openSubtitleLauncher.launch(arrayOf("*/*"))
                        }
                    )
                } else {
                    LibraryScreen(
                        uiState = uiState,
                        hasStoragePermission = hasStoragePermission,
                        onRequestPermission = { permissionLauncher.launch(requiredMediaPermission()) },
                        onRefresh = viewModel::refreshLibrary,
                        onPickFile = { openVideoLauncher.launch(arrayOf("video/*")) },
                        onOpenVideo = viewModel::openMedia,
                        onSelectFolder = viewModel::selectFolder,
                        onSearchChange = viewModel::updateSearchQuery,
                        onSelectPreset = viewModel::applyPreset
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (viewModel.uiState.value.isInPlayer && viewModel.uiState.value.isPlaying) {
            triggerPip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        viewModel.persistCurrentPosition()
        if (!isInPipMode) {
            viewModel.exoPlayer.pause()
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            viewModel.openMedia(uri, resolveDisplayName(uri), isNetworkStream = uri.scheme?.startsWith("http") == true)
        }
    }

    private fun requiredMediaPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun checkMediaPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            requiredMediaPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun toggleOrientation() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun triggerPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
                // Device does not support PiP
            }
        }
    }

    private fun updateSystemBars(immersive: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (_: Exception) {
            // Fallback to URI segment
        }
        return uri.lastPathSegment ?: "Video"
    }
}
