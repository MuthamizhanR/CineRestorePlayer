package com.cinerestore.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class CineSemanticColors(
    val dlssAccent: Color,
    val dolbyAccent: Color,
    val cinemaViolet: Color,
    val success: Color,
    val overlayScrim: Color,
    val cardElevated: Color
)

val LocalCineColors = staticCompositionLocalOf {
    CineSemanticColors(
        dlssAccent = Color(0xFF00E5FF),
        dolbyAccent = Color(0xFFFFC107),
        cinemaViolet = Color(0xFF8B5CF6),
        success = Color(0xFF10B981),
        overlayScrim = Color(0xB3090B10),
        cardElevated = Color(0xFF1A202E)
    )
}

private val CineDarkColorScheme = darkColorScheme(
    primary = Color(0xFF00E5FF),
    onPrimary = Color(0xFF041318),
    secondary = Color(0xFFFFC107),
    onSecondary = Color(0xFF1A1200),
    tertiary = Color(0xFF8B5CF6),
    background = Color(0xFF090B10),
    onBackground = Color(0xFFF3F6FC),
    surface = Color(0xFF121620),
    onSurface = Color(0xFFF3F6FC),
    surfaceVariant = Color(0xFF1A202E),
    onSurfaceVariant = Color(0xFF94A3B8),
    error = Color(0xFFEF4444)
)

@Composable
fun CineRestoreTheme(content: @Composable () -> Unit) {
    val semantic = CineSemanticColors(
        dlssAccent = Color(0xFF00E5FF),
        dolbyAccent = Color(0xFFFFC107),
        cinemaViolet = Color(0xFF8B5CF6),
        success = Color(0xFF10B981),
        overlayScrim = Color(0xB3090B10),
        cardElevated = Color(0xFF1A202E)
    )
    CompositionLocalProvider(LocalCineColors provides semantic) {
        MaterialTheme(
            colorScheme = CineDarkColorScheme,
            content = content
        )
    }
}
