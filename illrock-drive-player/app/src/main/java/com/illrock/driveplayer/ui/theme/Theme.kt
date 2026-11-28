package com.illrock.driveplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object IllrockColors {
    val Background = Color(0xFF0B0C10)
    val Surface = Color(0xFF14161C)
    val SurfaceHigh = Color(0xFF1C1F27)
    val Accent = Color(0xFFFF6A3D)
    val AccentSoft = Color(0xFFFFB547)
    val Text = Color(0xFFECEDEF)
    val TextDim = Color(0xFF9AA0AA)
    val Error = Color(0xFFFF5470)
}

private val DarkScheme = darkColorScheme(
    primary = IllrockColors.Accent,
    onPrimary = Color(0xFF1A0A04),
    secondary = IllrockColors.AccentSoft,
    onSecondary = Color(0xFF1A1204),
    background = IllrockColors.Background,
    onBackground = IllrockColors.Text,
    surface = IllrockColors.Surface,
    onSurface = IllrockColors.Text,
    surfaceVariant = IllrockColors.SurfaceHigh,
    onSurfaceVariant = IllrockColors.TextDim,
    surfaceContainer = IllrockColors.Surface,
    surfaceContainerHigh = IllrockColors.SurfaceHigh,
    error = IllrockColors.Error,
)

@Composable
fun IllrockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, typography = Typography(), content = content)
}
