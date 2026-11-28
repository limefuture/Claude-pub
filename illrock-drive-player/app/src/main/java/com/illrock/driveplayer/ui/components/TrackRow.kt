package com.illrock.driveplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.illrock.driveplayer.ui.theme.IllrockColors

/** Display data for one track row (from the library DB or just from the Drive file). */
data class TrackRowData(
    val key: String,
    val fileId: String,
    val title: String,
    val subtitle: String?,
    val durationMs: Long?,
    val ext: String,
    val sizeBytes: Long?,
    val coverPath: String?,
)

/** Track row in the reference style: number, cover, title, "artist - album", "3:42 | mp3". */
@Composable
fun TrackRow(
    data: TrackRowData,
    number: Int?,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    showCover: Boolean = true,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (isCurrent) IllrockColors.Card else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) Icon(Icons.Rounded.GraphicEq, null, Modifier.size(16.dp),
                tint = if (isPlaying) IllrockColors.Accent else IllrockColors.InkSoft)
            else if (number != null) Text("$number", style = MaterialTheme.typography.labelSmall, color = IllrockColors.TextDim)
        }
        Spacer(Modifier.width(6.dp))
        if (showCover) {
            CoverImage(data.coverPath, Modifier.size(60.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(data.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold)
            if (!data.subtitle.isNullOrBlank()) {
                Text(data.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = IllrockColors.InkSoft)
            }
            Text(
                buildString {
                    data.durationMs?.takeIf { it > 0 }?.let { append(formatTime(it)).append(" | ") }
                    append(data.ext)
                    if (data.durationMs == null) data.sizeBytes?.let { append(" | ").append(formatSize(it)) }
                },
                style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Szám menü", tint = IllrockColors.TextDim) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Lejátszás következőként") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
                    onClick = { menu = false; onPlayNext() })
                DropdownMenuItem(text = { Text("Várólista végére") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = { menu = false; onAddToQueue() })
            }
        }
    }
}

fun com.illrock.driveplayer.data.db.TrackEntity.toRowData() = TrackRowData(
    key = fileId, fileId = fileId, title = title,
    subtitle = listOf(artist, album).filter { it.isNotBlank() }.distinct().joinToString(" - "),
    durationMs = durationMs, ext = extension, sizeBytes = size, coverPath = coverPath,
)

fun com.illrock.driveplayer.drive.DriveFile.toRowData(known: com.illrock.driveplayer.data.db.TrackEntity?) =
    known?.toRowData() ?: TrackRowData(
        key = id, fileId = id, title = name.substringBeforeLast('.'), subtitle = null, durationMs = null,
        ext = com.illrock.driveplayer.drive.AudioFormats.extensionOf(name), sizeBytes = sizeBytes, coverPath = null,
    )
