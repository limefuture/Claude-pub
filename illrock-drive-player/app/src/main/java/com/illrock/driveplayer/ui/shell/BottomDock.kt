package com.illrock.driveplayer.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.ui.theme.IllrockColors

enum class Tab(val label: String, val icon: ImageVector) {
    Library("Zenetár", Icons.Rounded.GridView),
    Sound("Hangzás", Icons.Rounded.Equalizer),
    Search("Keresés", Icons.Rounded.Search),
    Queue("Várólista", Icons.AutoMirrored.Rounded.QueueMusic),
}

/** Floating card at the bottom: mini player on top, tab bar below (like the reference video). */
@Composable
fun BottomDock(
    playback: PlaybackUi,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onOpenPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = IllrockColors.Ink.copy(alpha = 0.25f))
            .border(1.dp, IllrockColors.Line.copy(alpha = 0.6f), RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        color = IllrockColors.CardGlass,
    ) {
        Column {
            AnimatedVisibility(visible = playback.hasMedia) {
                MiniPlayer(playback, onOpenPlayer, onPlayPause, onNext, onPrevious)
            }
            DockTabs(selected, onSelect)
        }
    }
}

/** The four tab icons. [selected] = null shows them all as inactive (e.g. on the player). */
@Composable
fun DockTabs(selected: Tab?, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(56.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { tab ->
            val active = tab == selected
            IconButton(onClick = { onSelect(tab) }) {
                Icon(
                    tab.icon, tab.label,
                    tint = if (active) IllrockColors.Ink else IllrockColors.TextDim.copy(alpha = 0.7f),
                    modifier = Modifier.size(if (active) 27.dp else 24.dp),
                )
            }
        }
    }
}

@Composable
private fun MiniPlayer(
    s: PlaybackUi,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    var drag by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            // Swipe left/right on the mini player to change track.
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (drag < -120) onNext() else if (drag > 120) onPrevious()
                        drag = 0f
                    },
                    onHorizontalDrag = { _, dx -> drag += dx },
                )
            }
            .padding(start = 12.dp, end = 16.dp, top = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .border(1.5.dp, IllrockColors.Ink, CircleShape)
                    .clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center,
            ) {
                if (s.isBuffering) CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 1.5.dp, color = IllrockColors.Accent)
                Icon(
                    if (s.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (s.isPlaying) "Szünet" else "Lejátszás",
                    tint = IllrockColors.Ink,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyLarge)
                if (s.error != null) {
                    Text(s.error, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (s.subtitle.isNotBlank()) {
                    Text(s.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val progress = if (s.durationMs > 0) (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(3.dp),
            color = IllrockColors.InkSoft,
            trackColor = IllrockColors.Line,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(2.dp))
    }
}
