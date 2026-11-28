package com.illrock.driveplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.ui.unit.dp
import com.illrock.driveplayer.ui.theme.IllrockColors

enum class LibraryEntry(val label: String, val icon: ImageVector, val available: Boolean, val note: String? = null) {
    MyDrive("Mappaszerkezet", Icons.Rounded.Storage, true),
    Shared("Velem megosztott", Icons.Rounded.FolderShared, true),
    Folders("Könyvtár mappák", Icons.Rounded.LibraryMusic, false, "3. fázis"),
    Artists("Előadók", Icons.Rounded.Person, false, "3. fázis"),
    Albums("Albumok", Icons.Rounded.Album, false, "3. fázis"),
    Songs("Dalok", Icons.Rounded.MusicNote, false, "3. fázis"),
    Playlists("Lejátszási listák", Icons.AutoMirrored.Rounded.PlaylistPlay, false, "4. fázis"),
    Favorites("Kedvencek", Icons.Rounded.Favorite, false, "4. fázis"),
}

@Composable
fun LibraryHomeScreen(
    email: String?,
    contentPadding: PaddingValues,
    onOpen: (LibraryEntry) -> Unit,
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
        LibraryEntry.entries.forEach { entry ->
            item(key = entry.name) {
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
