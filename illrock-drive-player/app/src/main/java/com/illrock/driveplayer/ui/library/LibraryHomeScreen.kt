package com.illrock.driveplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.layout.height
import android.text.format.DateUtils
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import com.illrock.driveplayer.library.ScanProgress
import com.illrock.driveplayer.library.ScanStatus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storage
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.illrock.driveplayer.data.FavoriteFolder
import com.illrock.driveplayer.ui.components.FolderTile
import com.illrock.driveplayer.ui.theme.IllrockColors

enum class LibraryEntry(val label: String, val icon: ImageVector, val available: Boolean, val note: String? = null) {
    MyDrive("Mappaszerkezet", Icons.Rounded.Storage, true),
    Shared("Velem megosztott", Icons.Rounded.FolderShared, true),
    Artists("Előadók", Icons.Rounded.Person, true),
    Albums("Albumok", Icons.Rounded.Album, true),
    Songs("Dalok", Icons.Rounded.MusicNote, true),
    Playlists("Lejátszási listák", Icons.AutoMirrored.Rounded.PlaylistPlay, false, "4. fázis"),
    Favorites("Kedvencek", Icons.Rounded.Favorite, false, "4. fázis"),
}

@Composable
fun LibraryHomeScreen(
    email: String?,
    favorites: List<FavoriteFolder>,
    scan: ScanStatus,
    onRefreshLibrary: () -> Unit,
    onCancelScan: () -> Unit,
    contentPadding: PaddingValues,
    onOpen: (LibraryEntry) -> Unit,
    onOpenFavorite: (FavoriteFolder) -> Unit,
    onPlayFavorite: (FavoriteFolder, Boolean) -> Unit,
    onRemoveFavorite: (FavoriteFolder) -> Unit,
    onSignOut: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 28.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Zenetár", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menü") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (email != null) DropdownMenuItem(text = { Text(email) }, onClick = {}, enabled = false)
                        DropdownMenuItem(text = { Text("Kijelentkezés") }, onClick = { menu = false; onSignOut() })
                    }
                }
            }
        }
        item(key = "scan") { ScanCard(scan, favorites.isNotEmpty(), onRefreshLibrary, onCancelScan) }
        LibraryEntry.entries.forEach { entry ->
            item(key = entry.name) { EntryRow(entry, onOpen) }
            if (entry == LibraryEntry.MyDrive) {
                if (favorites.isEmpty()) {
                    item(key = "fav-hint") {
                        Text(
                            "Tipp: egy mappa ⋮ menüjében a „Kitűzés a főoldalra” ide teszi a mappát.",
                            style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
                            modifier = Modifier.padding(start = 80.dp, end = 24.dp, bottom = 8.dp),
                        )
                    }
                }
                favorites.forEach { fav ->
                    item(key = "fav-" + fav.id) {
                        FavoriteRow(fav, onOpenFavorite, onPlayFavorite, onRemoveFavorite)
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(24.dp)) {
                Text(
                    "A halványan jelölt nézetek a következő fázisokban kerülnek be.",
                    style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
                )
            }
        }
    }
}

@Composable
private fun EntryRow(entry: LibraryEntry, onOpen: (LibraryEntry) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = entry.available) { onOpen(entry) }
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(IllrockColors.Card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.icon, null, Modifier.size(20.dp),
                tint = if (entry.available) IllrockColors.Ink else IllrockColors.TextDim.copy(alpha = 0.5f))
        }
        Spacer(Modifier.width(18.dp))
        Text(
            entry.label,
            style = MaterialTheme.typography.titleMedium,
            color = if (entry.available) IllrockColors.Ink else IllrockColors.TextDim.copy(alpha = 0.6f),
            modifier = Modifier.weight(1f),
        )
        if (entry.note != null) {
            Text(entry.note, style = MaterialTheme.typography.labelSmall, color = IllrockColors.TextDim.copy(alpha = 0.7f))
        }
    }
}

/** A pinned folder, indented under "Mappaszerkezet". */
@Composable
private fun FavoriteRow(
    fav: FavoriteFolder,
    onOpen: (FavoriteFolder) -> Unit,
    onPlay: (FavoriteFolder, Boolean) -> Unit,
    onRemove: (FavoriteFolder) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { onOpen(fav) }, onLongClick = { menu = true })
            .padding(start = 44.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp)) {
            FolderTile(Modifier.size(44.dp))
            Icon(
                Icons.Rounded.Star, null,
                Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape).background(IllrockColors.Card).padding(2.dp),
                tint = IllrockColors.Accent,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(fav.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (fav.parentName != null) {
                Text(fav.parentName, style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim, maxLines = 1)
            }
        }
        IconButton(onClick = { onPlay(fav, false) }) { Icon(Icons.Rounded.PlayArrow, "Lejátszás", tint = IllrockColors.InkSoft) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menü", tint = IllrockColors.TextDim) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Lejátszás") }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                    onClick = { menu = false; onPlay(fav, false) })
                DropdownMenuItem(text = { Text("Keverve lejátszás") }, leadingIcon = { Icon(Icons.Rounded.Shuffle, null) },
                    onClick = { menu = false; onPlay(fav, true) })
                DropdownMenuItem(text = { Text("Eltávolítás a főoldalról") }, leadingIcon = { Icon(Icons.Rounded.StarBorder, null) },
                    onClick = { menu = false; onRemove(fav) })
            }
        }
    }
}

@Composable
private fun ScanCard(s: ScanStatus, hasFolders: Boolean, onRefresh: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp)).background(IllrockColors.Card).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${s.trackCount} szám a zenetárban", fontWeight = FontWeight.SemiBold)
                val line = when {
                    s.running || s.queued -> s.progressText
                    s.lastError != null -> "Hiba: ${s.lastError}"
                    !hasFolders -> "Tűzz ki mappákat, ezekből épül a zenetár."
                    s.lastScanAt > 0 -> "Frissítve: " + DateUtils.getRelativeTimeSpanString(s.lastScanAt)
                    else -> "Még nem volt beolvasás."
                }
                Text(
                    line, style = MaterialTheme.typography.bodySmall,
                    color = if (s.lastError != null && !s.running) MaterialTheme.colorScheme.error else IllrockColors.TextDim,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            if (s.running || s.queued) {
                TextButton(onClick = onCancel) { Text("Leállítás") }
            } else {
                TextButton(onClick = onRefresh, enabled = hasFolders) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Frissítés")
                }
            }
        }
        if (s.running || s.queued) {
            Spacer(Modifier.height(8.dp))
            val determinate = s.total > 0 && s.phase != ScanProgress.Phase.LISTING
            if (determinate) {
                LinearProgressIndicator(
                    progress = { (s.done.toFloat() / s.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(end = 10.dp), color = IllrockColors.Accent,
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 10.dp), color = IllrockColors.Accent)
            }
        }
    }
}
