package com.illrock.driveplayer.ui.playlists

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.illrock.driveplayer.AppContainer
import com.illrock.driveplayer.data.db.PlaylistItemEntity
import com.illrock.driveplayer.data.db.PlaylistSummary
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.sort.SortField
import com.illrock.driveplayer.sort.SortSpec
import com.illrock.driveplayer.sort.sortedBySpec
import com.illrock.driveplayer.ui.components.CoverImage
import com.illrock.driveplayer.ui.components.MenuAction
import com.illrock.driveplayer.ui.components.SortButton
import com.illrock.driveplayer.ui.components.TrackRow
import com.illrock.driveplayer.ui.components.formatTime
import com.illrock.driveplayer.ui.components.toRowData
import com.illrock.driveplayer.ui.library.EmptyLibrary
import com.illrock.driveplayer.ui.library.ScreenHeader
import com.illrock.driveplayer.ui.theme.IllrockColors
import kotlinx.coroutines.launch

val PLAYLIST_SORT_FIELDS = listOf(SortField.CUSTOM, SortField.DATE_ADDED, SortField.NAME, SortField.MODIFIED, SortField.CREATED, SortField.SIZE)
private const val PLAYLIST_SORT_KEY = "playlist"

@Composable
fun PlaylistsScreen(
    container: AppContainer,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
) {
    BackHandler(onBack = onBack)
    val playlists by container.playlists.playlists.collectAsStateWithLifecycle(emptyList())
    val known by container.library.tracksById.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSummary?>(null) }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            ScreenHeader(backLabel = "Zenetár", onBack = onBack, title = "Lejátszási listák", stats = "${playlists.size} lista") {
                TextButton(onClick = { creating = true }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Új lista")
                }
            }
        }
        if (playlists.isEmpty()) item {
            EmptyLibrary("Még nincs lejátszási listád. Hozz létre egyet, vagy egy szám ⋮ menüjében válaszd a „Hozzáadás listához…” pontot.")
        }
        items(playlists, key = { it.id }) { p ->
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(p.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(p.firstFileId?.let { known[it]?.coverPath }, Modifier.size(60.dp), placeholder = Icons.AutoMirrored.Rounded.PlaylistPlay)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.itemCount} szám", style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Lista menü", tint = IllrockColors.TextDim) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Átnevezés") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menu = false; renaming = p })
                        DropdownMenuItem(text = { Text("Törlés") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menu = false; deleting = p })
                    }
                }
            }
        }
    }

    if (creating) NameDialog("Új lejátszási lista", "", "Létrehozás", onConfirm = { name ->
        creating = false
        scope.launch { onOpen(container.playlists.create(name)) }
    }, onDismiss = { creating = false })
    renaming?.let { p ->
        NameDialog("Lista átnevezése", p.name, "Mentés", onConfirm = { container.playlists.rename(p.id, it); renaming = null },
            onDismiss = { renaming = null })
    }
    deleting?.let { p ->
        ConfirmDialog("Lista törlése", "Biztosan törlöd a(z) „${p.name}” listát? A zenefájlok a Drive-on megmaradnak.", "Törlés",
            onConfirm = { container.playlists.delete(p.id); deleting = null }, onDismiss = { deleting = null })
    }
}

@Composable
fun PlaylistDetailScreen(
    container: AppContainer,
    playlistId: Long,
    playback: PlaybackUi,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val repo = container.playlists
    val playlist by repo.dao.observePlaylist(playlistId).collectAsStateWithLifecycle(null)
    val items by repo.dao.observeItems(playlistId).collectAsStateWithLifecycle(emptyList())
    val known by container.library.tracksById.collectAsStateWithLifecycle()
    val sort by container.sortPrefs.flow(PLAYLIST_SORT_KEY, SortSpec(SortField.CUSTOM, true)).collectAsStateWithLifecycle()
    val sorted = remember(items, sort) { items.sortedBySpec(sort) }
    val canDrag = sort.field == SortField.CUSTOM && sort.ascending
    val player = container.player
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    // Drag & drop (custom order only): local copy, committed on drop.
    val rows = remember(sorted) { sorted.toMutableStateList() }
    var dragId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowPx by remember { mutableFloatStateOf(1f) }

    val totalMs = items.sumOf { known[it.fileId]?.durationMs ?: 0L }
    fun refs() = rows.map { it.toRef() }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            ScreenHeader(
                backLabel = "Lejátszási listák", onBack = onBack, title = playlist?.name ?: "",
                stats = "${items.size}" + if (totalMs > 0) " | ${formatTime(totalMs)}" else "",
                onPlay = { player.playRefs(refs()) }, onShuffle = { player.playRefs(refs(), shuffle = true) },
            ) {
                SortButton(sort, { container.sortPrefs.set(PLAYLIST_SORT_KEY, it) }, fields = PLAYLIST_SORT_FIELDS)
                Text(sort.label, style = MaterialTheme.typography.labelMedium, color = IllrockColors.TextDim)
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menü") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Átnevezés") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menu = false; renaming = true })
                        DropdownMenuItem(text = { Text("Lista törlése") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menu = false; deleting = true })
                    }
                }
            }
            if (items.isNotEmpty()) Text(
                if (canDrag) "Húzd a ≡ fogantyút az átrendezéshez."
                else "Átrendezéshez válaszd az „Egyéni sorrend ↑” rendezést.",
                style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
        }
        if (items.isEmpty()) item { EmptyLibrary("A lista üres. Egy szám vagy mappa ⋮ menüjében válaszd a „Hozzáadás listához…” pontot.") }
        itemsIndexed(rows, key = { _, it -> "i${it.id}" }) { index, item ->
            val currentIndex by rememberUpdatedState(index)
            val dragging = dragId == item.id
            Box(
                Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                    .then(if (dragging) Modifier.shadow(10.dp, RoundedCornerShape(16.dp)) else Modifier)
                    .onSizeChanged { if (it.height > 0) rowPx = it.height.toFloat() }
            ) {
                TrackRow(
                    data = item.toRef().toRowData(known[item.fileId], key = "i${item.id}"),
                    number = index + 1,
                    isCurrent = item.fileId == playback.fileId, isPlaying = playback.isPlaying,
                    onClick = { player.playRefs(refs(), index) },
                    onPlayNext = { player.playNextRefs(listOf(item.toRef())) },
                    onAddToQueue = { player.addRefsToQueue(listOf(item.toRef())) },
                    extraActions = listOf(MenuAction("Eltávolítás a listából", Icons.Rounded.Delete) { repo.removeItem(item.id) }),
                    trailing = {
                        if (canDrag) Box(
                            Modifier.size(44.dp).pointerInput(item.id) {
                                detectDragGestures(
                                    onDragStart = { dragId = item.id; dragOffset = 0f },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                        val i = currentIndex
                                        if (dragOffset > rowPx / 2 && i < rows.lastIndex) {
                                            rows.add(i + 1, rows.removeAt(i)); dragOffset -= rowPx
                                        } else if (dragOffset < -rowPx / 2 && i > 0) {
                                            rows.add(i - 1, rows.removeAt(i)); dragOffset += rowPx
                                        }
                                    },
                                    onDragEnd = { repo.reorder(rows.map { it.id }); dragId = null; dragOffset = 0f },
                                    onDragCancel = { dragId = null; dragOffset = 0f },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.DragHandle, "Áthelyezés", tint = IllrockColors.TextDim) }
                    },
                )
            }
        }
    }

    if (renaming) NameDialog("Lista átnevezése", playlist?.name.orEmpty(), "Mentés",
        onConfirm = { repo.rename(playlistId, it); renaming = false }, onDismiss = { renaming = false })
    if (deleting) ConfirmDialog("Lista törlése", "Biztosan törlöd a(z) „${playlist?.name}” listát?", "Törlés",
        onConfirm = { repo.delete(playlistId); deleting = false; onBack() }, onDismiss = { deleting = false })
}

@Composable
fun FavoritesScreen(container: AppContainer, playback: PlaybackUi, contentPadding: PaddingValues, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val favs by container.playlists.dao.observeFavorites().collectAsStateWithLifecycle(emptyList())
    val known by container.library.tracksById.collectAsStateWithLifecycle()
    val sort by container.sortPrefs.flow("favorites", SortSpec(SortField.DATE_ADDED, false)).collectAsStateWithLifecycle()
    val sorted = remember(favs, sort) { favs.sortedBySpec(sort) }
    val refs = remember(sorted) { sorted.map { it.toRef() } }
    val player = container.player
    val totalMs = favs.sumOf { known[it.fileId]?.durationMs ?: 0L }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            ScreenHeader(
                backLabel = "Zenetár", onBack = onBack, title = "Kedvencek",
                stats = "${favs.size}" + if (totalMs > 0) " | ${formatTime(totalMs)}" else "",
                onPlay = { player.playRefs(refs) }, onShuffle = { player.playRefs(refs, shuffle = true) },
            ) {
                SortButton(sort, { container.sortPrefs.set("favorites", it) }, fields = PLAYLIST_SORT_FIELDS.drop(1))
                Text(sort.label, style = MaterialTheme.typography.labelMedium, color = IllrockColors.TextDim)
            }
        }
        if (favs.isEmpty()) item { EmptyLibrary("Még nincs kedvenc számod. A lejátszón a ♡ gombbal, vagy egy szám ⋮ menüjében jelölheted meg.") }
        itemsIndexed(sorted, key = { _, f -> f.fileId }) { i, f ->
            TrackRow(
                data = f.toRef().toRowData(known[f.fileId]), number = i + 1,
                isCurrent = f.fileId == playback.fileId, isPlaying = playback.isPlaying,
                onClick = { player.playRefs(refs, i) },
                onPlayNext = { player.playNextRefs(listOf(f.toRef())) },
                onAddToQueue = { player.addRefsToQueue(listOf(f.toRef())) },
            )
        }
    }
}

