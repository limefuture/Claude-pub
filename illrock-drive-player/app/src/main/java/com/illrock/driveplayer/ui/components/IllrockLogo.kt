package com.illrock.driveplayer.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.illrock.driveplayer.ui.theme.IllrockColors

/** The app's own mark: ring + play wedge + cloud arc. */
@Composable
fun IllrockLogo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(IllrockColors.Accent, radius = w * 0.40f, center = c, style = Stroke(w * 0.055f))
        val p = Path().apply {
            moveTo(c.x - w * 0.11f, c.y - w * 0.17f)
            lineTo(c.x + w * 0.19f, c.y)
            lineTo(c.x - w * 0.11f, c.y + w * 0.17f)
            close()
        }
        drawPath(p, IllrockColors.Accent)
        drawArc(
            IllrockColors.AccentSoft, startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(c.x - w * 0.2f, c.y + w * 0.30f), size = Size(w * 0.4f, w * 0.25f),
            style = Stroke(w * 0.035f, cap = StrokeCap.Round),
        )
    }
}
