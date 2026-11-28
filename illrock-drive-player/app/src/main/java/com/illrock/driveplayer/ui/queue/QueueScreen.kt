package com.illrock.driveplayer.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.playback.PlayerConnection
import com.illrock.driveplayer.playback.QueueEntry
import com.illrock.driveplayer.ui.theme.IllrockColors

private val ROW_HEIGHT = 64.dp

@Composable
fun QueueScreen(
    queue: List<QueueEntry>,
    playback: PlaybackUi,
    player: PlayerConnection,
    contentPadding: PaddingValues,
    onSaveAsPlaylist: () -> Unit = {},
) {
    // Local copy so drag-reordering is instant; committed to the player on drop.
    val items = remember(queue) { queue.toMutableStateList() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragStartIndex by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        if (playback.index > 2) listState.scrollToItem(playback.index - 2)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Várólista", style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (queue.isEmpty()) "Üres" else "${playback.index + 1} / ${queue.size} szám",
                    color = IllrockColors.TextDim,
                )
            }
            IconButton(onClick = player::toggleShuffle) {
                Icon(Icons.Rounded.Shuffle, "Véletlen sorrend",
                    tint = if (playback.shuffle) IllrockColors.Accent else IllrockColors.InkSoft.copy(alpha = 0.55f))
            }
            IconButton(onClick = player::cycleRepeat) {
                Icon(
                    if (playback.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Ismétlés",
                    tint = if (playback.repeatMode != Player.REPEAT_MODE_OFF) IllrockColors.Accent else IllrockColors.InkSoft.copy(alpha = 0.55f),
                )
            }
            if (queue.isNotEmpty()) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menü") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Mentés lejátszási listaként…") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                            onClick = { menu = false; onSaveAsPlaylist() })
                        DropdownMenuItem(text = { Text("Várólista törlése") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menu = false; player.clearQueue() })
                    }
                }
            }
        }
        if (queue.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "A várólista üres. Indíts el egy számot vagy mappát a Zenetárból.",
                    color = IllrockColors.TextDim,
                )
            }
            return
        }
        Text(
            "Húzd a ≡ fogantyút az átrendezéshez, söpörd el a sort a törléshez.",
            style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(items, key = { _, e -> e.mediaId }) { index, entry ->
                val currentIndex by rememberUpdatedState(index)
                val isDragging = dragKey == entry.mediaId
                val dragModifier = Modifier.pointerInput(entry.mediaId) {
                    detectDragGestures(
                        onDragStart = { dragKey = entry.mediaId; dragStartIndex = currentIndex; dragOffset = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            val i = currentIndex
                            if (dragOffset > rowPx / 2 && i < items.lastIndex) {
                                items.add(i + 1, items.removeAt(i)); dragOffset -= rowPx
                            } else if (dragOffset < -rowPx / 2 && i > 0) {
                                items.add(i - 1, items.removeAt(i)); dragOffset += rowPx
                            }
                        },
                        onDragEnd = {
                            val to = items.indexOfFirst { it.mediaId == entry.mediaId }
                            if (dragStartIndex >= 0 && to >= 0 && to != dragStartIndex) player.moveQueueItem(dragStartIndex, to)
                            dragKey = null; dragOffset = 0f; dragStartIndex = -1
                        },
                        onDragCancel = { dragKey = null; dragOffset = 0f; dragStartIndex = -1 },
                    )
                }
                QueueRow(
                    entry = entry,
                    position = index,
                    isCurrent = entry.mediaId == playback.mediaId,
                    isPlaying = playback.isPlaying,
                    handleModifier = dragModifier,
                    onClick = { player.skipTo(entry.index) },
                    onPlayNext = { player.queueEntryPlayNext(entry.index) },
                    onRemove = { player.removeQueueItem(entry.index) },
                    modifier = Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                        .then(if (isDragging) Modifier.shadow(10.dp, RoundedCornerShape(14.dp)) else Modifier),
                )
            }
        }
    }
}

@Composable
private fun QueueRow(
    entry: QueueEntry,
    position: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    handleModifier: Modifier,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismiss = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismiss.currentValue) {
        if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) onRemove()
    }
    var menu by remember { mutableStateOf(false) }

    SwipeToDismissBox(
        state = dismiss,
        modifier = modifier,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
                    .background(IllrockColors.Accent.copy(alpha = 0.15f)).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Delete, null, tint = IllrockColors.Accent)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.Delete, null, tint = IllrockColors.Accent)
            }
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(ROW_HEIGHT)
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isCurrent) IllrockColors.Card else IllrockColors.Background)
                .clickable(onClick = onClick)
                .padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                if (isCurrent) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = if (isPlaying) IllrockColors.Accent else IllrockColors.InkSoft, modifier = Modifier.size(20.dp))
                } else {
                    Text("${position + 1}", style = MaterialTheme.typography.labelMedium, color = IllrockColors.TextDim)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium)
                Text(
                    listOf(entry.subtitle, entry.ext.uppercase()).filter { it.isNotBlank() }.joinToString(" | "),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menü", tint = IllrockColors.TextDim) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Lejátszás következőként") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
                        onClick = { menu = false; onPlayNext() },
                    )
                    DropdownMenuItem(
                        text = { Text("Eltávolítás a várólistáról") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { menu = false; onRemove() },
                    )
                }
            }
            Box(handleModifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DragHandle, "Áthelyezés", tint = IllrockColors.TextDim)
            }
        }
    }
}
