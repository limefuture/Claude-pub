package hu.kepnezegeto

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(state: AppState) {
    val store = state.store
    val context = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lejátszási listák") },
                navigationIcon = {
                    IconButton(onClick = { state.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Vissza")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Új lista") },
            )
        },
    ) { padding ->
        if (store.playlists.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Még nincs lejátszási lista.\n\nHozz létre egyet, majd a böngészőben nyomj hosszan " +
                        "képekre vagy mappákra, és add hozzá őket a listához.",
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                items(store.playlists, key = { it.id }) { p ->
                    var menuOpen by remember { mutableStateOf(false) }
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${p.items.size} elem") },
                        leadingContent = { Icon(Icons.Filled.PlaylistPlay, null) },
                        trailingContent = {
                            Row {
                                IconButton(onClick = {
                                    if (p.items.isEmpty()) {
                                        Toast.makeText(context, "A lista üres", Toast.LENGTH_SHORT).show()
                                    } else {
                                        state.slideshowRequest = SlideshowRequest(p.name, p.items)
                                    }
                                }) { Icon(Icons.Filled.PlayArrow, "Lejátszás") }
                                Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(Icons.Filled.MoreVert, "Továbbiak")
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Átnevezés") },
                                            onClick = {
                                                menuOpen = false
                                                renaming = p
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Törlés") },
                                            onClick = {
                                                menuOpen = false
                                                deleting = p
                                            },
                                        )
                                    }
                                }
                            }
                        },
                        modifier = Modifier.clickable { state.push(Screen.PlaylistDetail(p.id)) },
                    )
                }
            }
        }
    }

    if (creating) {
        TextInputDialog(
            title = "Új lejátszási lista",
            initial = "",
            confirmLabel = "Létrehozás",
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                val p = store.create(name)
                state.push(Screen.PlaylistDetail(p.id))
            },
        )
    }
    renaming?.let { p ->
        TextInputDialog(
            title = "Átnevezés",
            initial = p.name,
            confirmLabel = "Mentés",
            onDismiss = { renaming = null },
            onConfirm = { name ->
                store.rename(p.id, name)
                renaming = null
            },
        )
    }
    deleting?.let { p ->
        ConfirmDialog(
            title = "Lista törlése",
            text = "Biztosan törlöd a(z) „${p.name}” listát? A képfájlok megmaradnak.",
            confirmLabel = "Törlés",
            onDismiss = { deleting = null },
            onConfirm = {
                store.delete(p.id)
                deleting = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(state: AppState, id: String) {
    val store = state.store
    val p = store.get(id)
    if (p == null) {
        LaunchedEffect(Unit) { state.pop() }
        return
    }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { state.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Vissza")
                    }
                },
                actions = {
                    IconButton(
                        enabled = p.items.isNotEmpty(),
                        onClick = { state.slideshowRequest = SlideshowRequest(p.name, p.items) },
                    ) { Icon(Icons.Filled.PlayArrow, "Lejátszás") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    state.popToBrowser()
                    Toast.makeText(
                        context,
                        "Nyomj hosszan képekre vagy mappákra, majd a lista ikonnal add hozzá őket",
                        Toast.LENGTH_LONG,
                    ).show()
                },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Hozzáadás") },
            )
        },
    ) { padding ->
        if (p.items.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "A lista üres. Képeket és mappákat a böngészőben, hosszú nyomással adhatsz hozzá.",
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                itemsIndexed(p.items, key = { _, item -> item.path }) { i, item ->
                    val f = remember(item.path) { File(item.path) }
                    val exists = remember(item.path) { f.exists() }
                    ListItem(
                        headlineContent = {
                            Text(f.name.ifEmpty { item.path }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            val parent = f.parent ?: ""
                            Text(
                                when {
                                    !exists -> "Nem található • $parent"
                                    item.isFolder -> "Mappa • $parent"
                                    else -> parent
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (exists) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.error,
                            )
                        },
                        leadingContent = {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (item.isFolder) {
                                    Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary)
                                } else {
                                    AsyncImage(
                                        model = remember(item.path) { thumbRequest(context, f) },
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize(),
                                    )
                                }
                            }
                        },
                        trailingContent = {
                            Row {
                                IconButton(enabled = i > 0, onClick = { store.moveItem(id, i, i - 1) }) {
                                    Icon(Icons.Filled.KeyboardArrowUp, "Feljebb")
                                }
                                IconButton(enabled = i < p.items.lastIndex, onClick = { store.moveItem(id, i, i + 1) }) {
                                    Icon(Icons.Filled.KeyboardArrowDown, "Lejjebb")
                                }
                                IconButton(onClick = { store.removeItem(id, i) }) {
                                    Icon(Icons.Filled.Close, "Eltávolítás a listából")
                                }
                            }
                        },
                        modifier = Modifier.clickable(enabled = exists) {
                            if (item.isFolder) {
                                state.openDir(f)
                                state.popToBrowser()
                            } else {
                                val imgs = p.items.filter { !it.isFolder }.map { File(it.path) }.filter { it.exists() }
                                val idx = imgs.indexOfFirst { it.absolutePath == f.absolutePath }.coerceAtLeast(0)
                                state.push(Screen.Viewer(imgs, idx))
                            }
                        },
                    )
                }
            }
        }
    }
}
