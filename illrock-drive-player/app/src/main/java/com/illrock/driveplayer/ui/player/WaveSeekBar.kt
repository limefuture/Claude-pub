package com.illrock.driveplayer.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.illrock.driveplayer.ui.theme.IllrockColors
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Bar-style seek bar. The bar heights are a *decorative* pattern seeded by the track id
 * (a real waveform would require downloading and decoding the whole file).
 */
@Composable
fun WaveSeekBar(
    seed: String?,
    progress: Float,
    onScrub: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    bars: Int = 72,
) {
    val heights = remember(seed) {
        val rnd = Random(seed?.hashCode() ?: 0)
        val phase = rnd.nextFloat() * 6f
        List(bars) { i ->
            val wave = (sin(i / 5.5f + phase) + 1f) / 2f
            (0.18f + 0.55f * wave * (0.6f + 0.4f * rnd.nextFloat()) + 0.25f * rnd.nextFloat()).coerceIn(0.12f, 1f)
        }
    }
    var scrub by remember { mutableStateOf<Float?>(null) }
    val shown = scrub ?: progress

    Canvas(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> onSeek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> scrub = (o.x / size.width).coerceIn(0f, 1f); onScrub(scrub) },
                    onHorizontalDrag = { change, _ ->
                        scrub = (change.position.x / size.width).coerceIn(0f, 1f); onScrub(scrub)
                    },
                    onDragEnd = { scrub?.let(onSeek); scrub = null; onScrub(null) },
                    onDragCancel = { scrub = null; onScrub(null) },
                )
            }
    ) {
        val slot = size.width / bars
        val barW = slot * 0.45f
        val mid = size.height / 2
        heights.forEachIndexed { i, h ->
            val x = i * slot + (slot - barW) / 2
            val frac = (i + 0.5f) / bars
            val played = frac <= shown
            val near = abs(frac - shown) < 1f / bars
            val color: Color = when {
                near -> IllrockColors.Accent
                played -> IllrockColors.Ink
                else -> IllrockColors.Ink.copy(alpha = 0.22f)
            }
            val barH = size.height * h
            drawRoundRect(color, Offset(x, mid - barH / 2), Size(barW, barH), CornerRadius(barW / 2))
        }
    }
}
