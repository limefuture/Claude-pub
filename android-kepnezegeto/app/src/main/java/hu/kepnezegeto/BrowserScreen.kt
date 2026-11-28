package hu.kepnezegeto

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(state: AppState) {
    val dir = state.currentDir
    val dirKey = dir?.absolutePath ?: ""
    var listing by remember(dir) { mutableStateOf<DirListing?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(dir, reload) {
        listing = if (dir == null) null else withContext(Dispatchers.IO) { listDir(dir) }
    }
    // Visszatéréskor (pl. másik appból) frissítjük a mappát.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload++ }

    var selection by remember(dir) { mutableStateOf<Set<String>>(emptySet()) }
    val selecting = selection.isNotEmpty()

    val gridState = remember(dir) { LazyGridState(state.scrollPositions[dirKey] ?: 0) }
    DisposableEffect(gridState) {
        onDispose { state.scrollPositions[dirKey] = gridState.firstVisibleItemIndex }
    }

    BackHandler(enabled = selecting || state.canGoUp(dir)) {
        if (selecting) selection = emptySet()
        else if (dir != null) state.openDir(state.upTarget(dir))
    }

    fun toggle(f: File) {
        val p = f.absolutePath
        selection = if (p in selection) selection - p else selection + p
    }

    fun selectedItems(): List<PlaylistItem> {
        val l = listing ?: return emptyList()
        return l.folders.filter { it.absolutePath in selection }.map { PlaylistItem(it.absolutePath, true) } +
            l.images.filter { it.absolutePath in selection }.map { PlaylistItem(it.absolutePath, false) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (selecting) {
                        Text("${selection.size} kijelölve")
                    } else {
                        Column {
                            Text(state.displayName(dir), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (dir != null) {
                                Text(
                                    dir.absolutePath,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (selecting) {
                        IconButton(onClick = { selection = emptySet() }) {
                            Icon(Icons.Filled.Close, "Kijelölés megszüntetése")
                        }
                    } else if (dir != null && state.canGoUp(dir)) {
                        IconButton(onClick = { state.openDir(state.upTarget(dir)) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Fel")
                        }
                    }
                },
                actions = {
                    if (selecting) {
                        IconButton(onClick = {
                            val l = listing
                            if (l != null) {
                                selection = (l.folders + l.images).map { it.absolutePath }.toSet()
                            }
                        }) { Icon(Icons.Filled.SelectAll, "Összes kijelölése") }
                        IconButton(onClick = {
                            state.addRequest = selectedItems()
                            selection = emptySet()
                        }) { Icon(Icons.Filled.PlaylistAdd, "Hozzáadás listához") }
                        IconButton(onClick = {
                            state.slideshowRequest = SlideshowRequest("${selection.size} kijelölt elem", selectedItems())
                            selection = emptySet()
                        }) { Icon(Icons.Filled.PlayArrow, "Diavetítés a kijelöltekből") }
                    } else {
                        if (dir != null) {
                            IconButton(onClick = {
                                state.slideshowRequest = SlideshowRequest(
                                    state.displayName(dir),
                                    listOf(PlaylistItem(dir.absolutePath, true)),
                                )
                            }) { Icon(Icons.Filled.PlayArrow, "Diavetítés ebből a mappából") }
                        }
                        OrientationToggleButton()
                        IconButton(onClick = { state.push(Screen.Playlists) }) {
                            Icon(Icons.Filled.PlaylistPlay, "Lejátszási listák")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val modifier = Modifier.padding(padding).fillMaxSize()
        if (dir == null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                contentPadding = PaddingValues(4.dp),
                modifier = modifier,
            ) {
                items(state.roots, key = { it.dir.absolutePath }) { root ->
                    Tile(
                        label = root.name,
                        selected = false,
                        hidden = false,
                        onClick = { state.openDir(root.dir) },
                        onLongClick = {},
                    ) {
                        Icon(
                            Icons.Filled.SdStorage,
                            null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        } else {
            val l = listing
            when {
                l == null -> Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                l.isEmpty -> Box(modifier.padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Ebben a mappában nincs kép vagy almappa.", textAlign = TextAlign.Center)
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    state = gridState,
                    contentPadding = PaddingValues(4.dp),
                    modifier = modifier,
                ) {
                    items(l.folders, key = { "d:" + it.absolutePath }) { f ->
                        Tile(
                            label = f.name,
                            selected = f.absolutePath in selection,
                            hidden = f.isHiddenEntry(),
                            onClick = { if (selecting) toggle(f) else state.openDir(f) },
                            onLongClick = { toggle(f) },
                        ) {
                            Icon(
                                Icons.Filled.Folder,
                                null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    itemsIndexed(l.images, key = { _, f -> "i:" + f.absolutePath }) { index, f ->
                        val context = LocalContext.current
                        Tile(
                            label = f.name,
                            selected = f.absolutePath in selection,
                            hidden = f.isHiddenEntry(),
                            maxLines = 1,
                            onClick = {
                                if (selecting) toggle(f) else state.push(Screen.Viewer(l.images, index))
                            },
                            onLongClick = { toggle(f) },
                        ) {
                            AsyncImage(
                                model = remember(f) { thumbRequest(context, f) },
                                contentDescription = f.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(
    label: String,
    selected: Boolean,
    hidden: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    maxLines: Int = 2,
    content: @Composable BoxScope.() -> Unit,
) {
    Column(
        Modifier
            .padding(4.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .alpha(if (hidden) 0.55f else 1f),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            content()
            if (selected) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                )
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Kijelölve",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp),
        )
    }
}
