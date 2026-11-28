package com.illrock.driveplayer.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.illrock.driveplayer.drive.AudioFormats
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.ui.components.CoverTile
import com.illrock.driveplayer.ui.components.FolderTile
import com.illrock.driveplayer.ui.components.formatSize
import com.illrock.driveplayer.ui.theme.IllrockColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    vm: BrowserViewModel,
    playback: PlaybackUi,
    rootBackLabel: String,
    contentPadding: PaddingValues,
    needsConsent: Boolean,
    onReconnect: () -> Unit,
    onExit: () -> Unit,
    showMessage: (String) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val favorites by vm.favoriteFolders.collectAsStateWithLifecycle()
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }

    BackHandler { if (!vm.goUp()) onExit() }
    LaunchedEffect(state.toast) { state.toast?.let { showMessage(it); vm.toastShown() } }
    // After re-consent, reload whatever failed.
    LaunchedEffect(needsConsent) { if (!needsConsent && state.error != null) vm.refresh() }

    PullToRefreshBox(
        isRefreshing = state.isLoading && (state.folders.isNotEmpty() || state.tracks.isNotEmpty()),
        onRefresh = vm::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
            item(key = "header") {
                Header(state, rootBackLabel, onBack = { if (!vm.goUp()) onExit() }, vm = vm,
                    isFavorite = state.current.id in favoriteIds)
            }
            if (needsConsent) item(key = "consent") { ReconnectBanner(onReconnect) }
            if (state.scanProgress != null) item(key = "scan") { ScanBanner(state.scanProgress!!, vm::cancelScan) }
            when {
                state.isLoading && state.folders.isEmpty() && state.tracks.isEmpty() -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                state.error != null -> item(key = "error") { ErrorState(state.error!!, vm::refresh) }
                state.folders.isEmpty() && state.tracks.isEmpty() -> item(key = "empty") { EmptyState(state.unsupportedCount) }
                else -> {
                    itemsIndexed(state.folders, key = { _, f -> "f" + f.id }) { _, folder ->
                        FolderRow(folder, state.current.name, folder.id in favoriteIds, vm)
                    }
                    itemsIndexed(state.tracks, key = { _, t -> "t" + t.id }) { i, track ->
                        TrackRow(
                            number = i + 1,
                            track = track,
                            isCurrent = track.id == playback.fileId,
                            isPlaying = playback.isPlaying,
                            onClick = { vm.playTrack(track) },
                            onPlayNext = { vm.playNext(track) },
                            onAddToQueue = { vm.addToQueue(track) },
                        )
                    }
                    if (state.unsupportedCount > 0) item(key = "unsupported") {
                        Text(
                            "${state.unsupportedCount} hangfájl nem támogatott formátumú, ezért rejtve van.",
                            modifier = Modifier.padding(24.dp),
                            style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(state: BrowserUiState, rootBackLabel: String, onBack: () -> Unit, vm: BrowserViewModel, isFavorite: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onBack).padding(end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ChevronLeft, "Vissza", tint = IllrockColors.InkSoft)
            Text(state.parentName ?: rootBackLabel, color = IllrockColors.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(18.dp))
        Text(
            state.current.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (state.parentName != null) {
            Text(state.parentName!!, color = IllrockColors.TextDim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(14.dp), tint = IllrockColors.TextDim)
            Text(
                buildString {
                    append(state.tracks.size)
                    if (state.folders.isNotEmpty()) append("  ·  ${state.folders.size} mappa")
                },
                style = MaterialTheme.typography.labelMedium, color = IllrockColors.TextDim,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.playCurrentFolder(recursive = true, shuffle = true) }) {
                Icon(Icons.Rounded.Shuffle, "Keverve lejátszás (almappákkal)")
            }
            IconButton(onClick = { vm.playCurrentFolder(recursive = true) }) {
                Icon(Icons.Rounded.PlayArrow, "Lejátszás (almappákkal)")
            }
            TextButton(onClick = { vm.refresh() }) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp), tint = IllrockColors.InkSoft)
                Spacer(Modifier.width(6.dp))
                Text("Frissítés", color = IllrockColors.InkSoft)
            }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menü") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Csak ennek a mappának a számai") }, onClick = {
                        menu = false; vm.playCurrentFolder(recursive = false)
                    })
                    DropdownMenuItem(text = { Text("Mappa lejátszása következőként") }, onClick = {
                        menu = false; vm.queueFolder(state.current.id, state.current.name, next = true)
                    })
                    DropdownMenuItem(text = { Text("Mappa a várólista végére") }, onClick = {
                        menu = false; vm.queueFolder(state.current.id, state.current.name, next = false)
                    })
                    if (state.current.id != DriveApi.ROOT_ID && state.current.id != DriveApi.SHARED_WITH_ME_ID) {
                        DropdownMenuItem(
                            text = { Text(if (isFavorite) "Eltávolítás a kedvencekből" else "Kitűzés a főoldalra (kedvenc)") },
                            leadingIcon = { Icon(if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, null) },
                            onClick = { menu = false; vm.toggleFavorite(state.current.id, state.current.name) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(folder: DriveFile, parentName: String, isFavorite: Boolean, vm: BrowserViewModel) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = { vm.open(folder) }, onLongClick = { menu = true })
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderTile(Modifier.size(64.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(folder.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(parentName, style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim, maxLines = 1)
        }
        if (isFavorite) Icon(Icons.Rounded.Star, "Kedvenc", Modifier.size(18.dp), tint = IllrockColors.Accent)
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mappa menü", tint = IllrockColors.TextDim) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem("Lejátszás", Icons.Rounded.PlayArrow) { menu = false; vm.playFolder(folder.id, folder.name) }
                MenuItem("Keverve lejátszás", Icons.Rounded.Shuffle) { menu = false; vm.playFolder(folder.id, folder.name, shuffle = true) }
                MenuItem("Lejátszás következőként", Icons.AutoMirrored.Rounded.PlaylistPlay) { menu = false; vm.queueFolder(folder.id, folder.name, next = true) }
                MenuItem("Várólista végére", Icons.AutoMirrored.Rounded.PlaylistAdd) { menu = false; vm.queueFolder(folder.id, folder.name, next = false) }
                MenuItem(
                    if (isFavorite) "Eltávolítás a kedvencekből" else "Kitűzés a főoldalra (kedvenc)",
                    if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                ) { menu = false; vm.toggleFavorite(folder.id, folder.name) }
            }
        }
    }
}

@Composable
private fun TrackRow(
    number: Int,
    track: DriveFile,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (isCurrent) IllrockColors.Card else IllrockColors.Background.copy(alpha = 0f))
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) Icon(Icons.Rounded.GraphicEq, null, Modifier.size(16.dp),
                tint = if (isPlaying) IllrockColors.Accent else IllrockColors.InkSoft)
            else Text("$number", style = MaterialTheme.typography.labelSmall, color = IllrockColors.TextDim)
        }
        Spacer(Modifier.width(6.dp))
        CoverTile(null, Modifier.size(64.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.name.substringBeforeLast('.'), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
            )
            Text(
                buildString {
                    append(AudioFormats.extensionOf(track.name))
                    track.sizeBytes?.let { append(" | ").append(formatSize(it)) }
                },
                style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Szám menü", tint = IllrockColors.TextDim) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem("Lejátszás következőként", Icons.AutoMirrored.Rounded.PlaylistPlay) { menu = false; onPlayNext() }
                MenuItem("Várólista végére", Icons.AutoMirrored.Rounded.PlaylistAdd) { menu = false; onAddToQueue() }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)

@Composable
private fun ScanBanner(count: Int, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp)).background(IllrockColors.Card).padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Számok keresése… $count találat", Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Mégse") }
        }
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = IllrockColors.Accent)
    }
}

@Composable
private fun ReconnectBanner(onReconnect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp)).background(IllrockColors.Accent.copy(alpha = 0.12f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("A Google újra kéri a Drive-hozzáférés megerősítését.", Modifier.weight(1f))
        Button(onClick = onReconnect) { Text("Megerősítés") }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CloudOff, null, Modifier.size(56.dp), tint = IllrockColors.TextDim)
        Spacer(Modifier.height(16.dp))
        Text(message, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Újrapróbálás") }
    }
}

@Composable
private fun EmptyState(unsupported: Int) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            if (unsupported > 0) "Ebben a mappában csak nem támogatott hangfájlok vannak ($unsupported db)."
            else "Ez a mappa üres, vagy nincs benne zene.",
            textAlign = TextAlign.Center, color = IllrockColors.TextDim,
        )
    }
}
