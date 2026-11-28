package com.illrock.driveplayer.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.illrock.driveplayer.AppContainer
import com.illrock.driveplayer.drive.AudioFormats
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.ui.components.NowPlayingBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    container: AppContainer,
    needsConsent: Boolean,
    email: String?,
    onReconnect: () -> Unit,
    onSignOut: () -> Unit,
) {
    val vm: BrowserViewModel = viewModel { BrowserViewModel(container.driveApi, container.playerManager) }
    val state by vm.state.collectAsStateWithLifecycle()
    val playerState by container.playerManager.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = state.canGoUp) { vm.goUp() }

    LaunchedEffect(state.toast) {
        state.toast?.let { snackbar.showSnackbar(it); vm.toastShown() }
    }
    // After re-consent, reload whatever failed.
    LaunchedEffect(needsConsent) { if (!needsConsent && state.error != null) vm.refresh() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    navigationIcon = {
                        if (state.canGoUp) {
                            IconButton(onClick = { vm.goUp() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Vissza") }
                        }
                    },
                    title = {
                        Text(state.current.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    },
                    actions = {
                        IconButton(onClick = { vm.refresh() }) { Icon(Icons.Rounded.Refresh, "Frissítés") }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "Menü") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (email != null) {
                                    DropdownMenuItem(text = { Text(email) }, onClick = {}, enabled = false)
                                }
                                DropdownMenuItem(
                                    text = { Text("Kijelentkezés") },
                                    onClick = { menuOpen = false; onSignOut() },
                                )
                            }
                        }
                    },
                )
                Breadcrumbs(state, onClick = vm::openPathIndex)
                if (state.scanProgress != null) {
                    ScanBanner(state.scanProgress!!, onCancel = vm::cancelScan)
                }
                if (needsConsent) ReconnectBanner(onReconnect)
            }
        },
        bottomBar = {
            NowPlayingBar(
                state = playerState,
                onPlayPause = container.playerManager::togglePlayPause,
                onNext = container.playerManager::next,
                onPrevious = container.playerManager::previous,
                onSeek = container.playerManager::seekTo,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isLoading && (state.folders.isNotEmpty() || state.tracks.isNotEmpty()),
            onRefresh = vm::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                state.isLoading && state.folders.isEmpty() && state.tracks.isEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.error != null -> ErrorState(state.error!!, onRetry = vm::refresh)
                state.folders.isEmpty() && state.tracks.isEmpty() -> EmptyState(state.unsupportedCount)
                else -> FolderContent(state, vm)
            }
        }
    }
}

@Composable
private fun FolderContent(state: BrowserUiState, vm: BrowserViewModel) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(onClick = { vm.playCurrentFolder(recursive = true) }) {
                    Icon(Icons.Rounded.PlayCircle, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Mappa lejátszása")
                }
                if (state.tracks.isNotEmpty() && state.folders.isNotEmpty()) {
                    OutlinedButton(onClick = { vm.playCurrentFolder(recursive = false) }) {
                        Text("Csak ez a szint")
                    }
                }
            }
        }
        items(state.folders, key = { it.id }) { folder ->
            ListItem(
                modifier = Modifier.clickable { vm.open(folder) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.secondary) },
                headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.playFolder(folder.id, folder.name) }) {
                            Icon(Icons.Rounded.PlayCircle, "Mappa lejátszása", tint = MaterialTheme.colorScheme.primary)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                    }
                },
            )
        }
        items(state.tracks, key = { it.id }) { track ->
            ListItem(
                modifier = Modifier.clickable { vm.playTrack(track) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                leadingContent = { Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.primary) },
                headlineContent = {
                    Text(track.name.substringBeforeLast('.'), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = {
                    Text(
                        buildString {
                            append(AudioFormats.extensionOf(track.name).uppercase())
                            track.sizeBytes?.let { append(" · ").append(formatSize(it)) }
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
        if (state.unsupportedCount > 0) {
            item {
                Text(
                    "${state.unsupportedCount} hangfájl nem támogatott formátumú, ezért rejtve van.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Breadcrumbs(state: BrowserUiState, onClick: (Int) -> Unit) {
    if (state.path.size <= 1) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.path.forEachIndexed { i, ref ->
            if (i > 0) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onClick(i) }, enabled = i != state.path.lastIndex) {
                Text(ref.name, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ScanBanner(count: Int, onCancel: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Számok keresése a mappában… $count találat", Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Mégse") }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ReconnectBanner(onReconnect: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "A Google újra kéri a Drive-hozzáférés megerősítését.",
                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onReconnect) { Text("Megerősítés") }
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CloudOff, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Text(message, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Újrapróbálás") }
    }
}

@Composable
private fun EmptyState(unsupported: Int) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            if (unsupported > 0) "Ebben a mappában csak nem támogatott hangfájlok vannak ($unsupported db)."
            else "Ez a mappa üres, vagy nincs benne zene.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    else -> "${bytes / 1000} kB"
}
