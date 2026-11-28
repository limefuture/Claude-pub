package com.illrock.driveplayer.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Light, misty palette: soft greys, near-black ink, one warm illrock accent. */
object IllrockColors {
    val Background = Color(0xFFE9E9EC)
    val BackgroundTop = Color(0xFFD9D9DE)
    val Card = Color(0xFFF7F7F9)
    val CardGlass = Color(0xE6FAFAFB)
    val Ink = Color(0xFF17181C)
    val InkSoft = Color(0xFF44464D)
    val TextDim = Color(0xFF6E717A)
    val Line = Color(0xFFD2D3D8)
    val Accent = Color(0xFFE4572E)
    val Error = Color(0xFFC62828)
}

private val LightScheme = lightColorScheme(
    primary = IllrockColors.Ink,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCDCE1),
    onPrimaryContainer = IllrockColors.Ink,
    secondary = IllrockColors.Accent,
    onSecondary = Color.White,
    background = IllrockColors.Background,
    onBackground = IllrockColors.Ink,
    surface = IllrockColors.Card,
    onSurface = IllrockColors.Ink,
    surfaceVariant = Color(0xFFE1E1E6),
    onSurfaceVariant = IllrockColors.TextDim,
    surfaceContainer = IllrockColors.Card,
    surfaceContainerHigh = Color(0xFFF0F0F3),
    surfaceContainerHighest = Color(0xFFE6E6EA),
    outline = IllrockColors.Line,
    outlineVariant = IllrockColors.Line,
    error = IllrockColors.Error,
)

private val AppTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, letterSpacing = 0.2.sp),
    )
}

@Composable
fun IllrockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightScheme, typography = AppTypography, content = content)
}

/** Soft misty backdrop; [tint] (e.g. from cover art) washes in from the top. */
@Composable
fun MistBackground(modifier: Modifier = Modifier, tint: Color? = null, content: @Composable () -> Unit = {}) {
    Box(
        modifier
            .fillMaxSize()
            .background(IllrockColors.Background) // opaque base: nothing underneath may show through
            .background(
                Brush.verticalGradient(
                    0f to (tint?.copy(alpha = 0.85f) ?: IllrockColors.BackgroundTop),
                    0.38f to (tint?.copy(alpha = 0.18f) ?: IllrockColors.Background),
                    1f to IllrockColors.Background,
                )
            )
            .background(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(900f, 1400f),
                    radius = 1100f,
                )
            )
    ) { content() }
}
