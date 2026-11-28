package com.illrock.driveplayer.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.illrock.driveplayer.AppContainer
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.ui.browser.BrowserScreen
import com.illrock.driveplayer.ui.browser.BrowserViewModel
import com.illrock.driveplayer.ui.browser.FolderRef
import com.illrock.driveplayer.ui.library.LibraryEntry
import com.illrock.driveplayer.ui.library.LibraryHomeScreen
import com.illrock.driveplayer.ui.library.SongsScreen
import com.illrock.driveplayer.ui.library.AlbumsScreen
import com.illrock.driveplayer.ui.library.AlbumDetailScreen
import com.illrock.driveplayer.ui.library.ArtistsScreen
import com.illrock.driveplayer.ui.library.ArtistDetailScreen
import com.illrock.driveplayer.library.ScanStatus
import com.illrock.driveplayer.ui.player.PlayerScreen
import com.illrock.driveplayer.ui.queue.QueueScreen
import com.illrock.driveplayer.ui.theme.IllrockColors
import com.illrock.driveplayer.ui.theme.MistBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import com.illrock.driveplayer.data.TrackRef
import com.illrock.driveplayer.ui.components.LocalTrackActions
import com.illrock.driveplayer.ui.components.TrackActions
import com.illrock.driveplayer.ui.playlists.AddToPlaylistDialog
import com.illrock.driveplayer.ui.playlists.FavoritesScreen
import com.illrock.driveplayer.ui.playlists.PlaylistDetailScreen
import com.illrock.driveplayer.ui.playlists.PlaylistsScreen
import com.illrock.driveplayer.ui.search.SearchScreen
import com.illrock.driveplayer.util.toUserMessage

@Composable
fun AppShell(
    container: AppContainer,
    email: String?,
    needsConsent: Boolean,
    openPlayerRequests: Int,
    onReconnect: () -> Unit,
    onSignOut: () -> Unit,
) {
    val player = container.player
    val playback by player.state.collectAsStateWithLifecycle()
    val queue by player.queue.collectAsStateWithLifecycle()
    val favorites by container.favorites.folders.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    // Library navigation stack of route strings:
    // "home", "browse:MyDrive|Shared|fav:<id>", "songs", "albums", "album:<key>", "artists", "artist:<name>"
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    fun push(route: String) { stack = stack + route }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    val scan by container.library.status.collectAsStateWithLifecycle(ScanStatus())
    val favoriteTrackIds by container.playlists.favoriteIds.collectAsStateWithLifecycle()
    val playlists by container.playlists.playlists.collectAsStateWithLifecycle(emptyList())
    var addToPlaylist by remember { mutableStateOf<List<TrackRef>?>(null) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var dockHeightPx by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dockPadding = PaddingValues(bottom = with(density) { dockHeightPx.toDp() } + 12.dp)
    val showMessage: (String) -> Unit = { msg -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }

    LaunchedEffect(Unit) { player.messages.collect { showMessage(it) } }
    LaunchedEffect(openPlayerRequests) { if (openPlayerRequests > 0 && playback.hasMedia) playerOpen = true }
    LaunchedEffect(playback.hasMedia) { if (!playback.hasMedia) playerOpen = false }

    BackHandler(enabled = tab != Tab.Library) { tab = Tab.Library }

    val trackActions = remember(favoriteTrackIds) {
        TrackActions(
            favoriteIds = favoriteTrackIds,
            toggleFavorite = { r ->
                val fav = container.playlists.toggleFavorite(r)
                showMessage(if (fav) "Hozzáadva a kedvencekhez" else "Eltávolítva a kedvencek közül")
            },
            addToPlaylist = { refs -> if (refs.isNotEmpty()) addToPlaylist = refs },
        )
    }
    fun addRefsTo(playlistId: Long, name: String, refs: List<TrackRef>) {
        scope.launch {
            val (added, skipped) = container.playlists.add(playlistId, refs)
            showMessage(
                "$added szám hozzáadva: $name" + if (skipped > 0) " ($skipped már szerepelt)" else ""
            )
        }
    }

    CompositionLocalProvider(LocalTrackActions provides trackActions) {
    MistBackground {
        Box(Modifier.fillMaxSize()) {
            when (tab) {
                Tab.Library -> {
                    val route = stack.last()
                    when {
                        route == "home" -> LibraryHomeScreen(
                            email = email,
                            favorites = favorites,
                            scan = scan,
                            onRefreshLibrary = { container.library.refresh() },
                            onCancelScan = { container.library.cancel() },
                            contentPadding = dockPadding,
                            onOpen = { entry ->
                                push(
                                    when (entry) {
                                        LibraryEntry.MyDrive, LibraryEntry.Shared -> "browse:" + entry.name
                                        LibraryEntry.Artists -> "artists"
                                        LibraryEntry.Albums -> "albums"
                                        LibraryEntry.Songs -> "songs"
                                        LibraryEntry.Playlists -> "playlists"
                                        LibraryEntry.Favorites -> "favorites"
                                    }
                                )
                            },
                            onOpenFavorite = { push("browse:fav:" + it.id) },
                            onPlayFavorite = { f, shuffle ->
                                scope.launch {
                                    showMessage("Számok keresése: ${f.name}…")
                                    try {
                                        val sort = container.sortPrefs.flow(BrowserViewModel.SORT_KEY).value
                                        val tracks = container.driveApi.listAudioRecursive(f.id, sort)
                                        if (tracks.isEmpty()) showMessage("Ebben a mappában nincs lejátszható zene.")
                                        else player.playFiles(tracks, 0, f.name, shuffle)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        showMessage(e.toUserMessage())
                                    }
                                }
                            },
                            onRemoveFavorite = {
                                container.favorites.remove(it.id)
                                showMessage("\u201E${it.name}\u201D eltávolítva a főoldalról")
                            },
                            onSignOut = onSignOut,
                        )
                        route.startsWith("browse:") -> {
                            val rootKey = route.removePrefix("browse:")
                            val fav = if (rootKey.startsWith("fav:")) favorites.firstOrNull { it.id == rootKey.removePrefix("fav:") } else null
                            val ref = when {
                                rootKey.startsWith("dir:") -> rootKey.removePrefix("dir:").let {
                                    FolderRef(it.substringBefore('|'), it.substringAfter('|', "Mappa"))
                                }
                                fav != null -> FolderRef(fav.id, fav.name)
                                rootKey.startsWith("fav:") -> FolderRef(rootKey.removePrefix("fav:"), "Mappa")
                                rootKey == LibraryEntry.Shared.name -> FolderRef(DriveApi.SHARED_WITH_ME_ID, "Velem megosztott")
                                else -> FolderRef(DriveApi.ROOT_ID, "Saját meghajtó")
                            }
                            val vm: BrowserViewModel = viewModel(key = "browser-$rootKey") {
                                BrowserViewModel(ref, container.driveApi, player, container.favorites, container.library, container.sortPrefs)
                            }
                            BrowserScreen(
                                vm = vm,
                                playback = playback,
                                rootBackLabel = "Zenetár",
                                contentPadding = dockPadding,
                                needsConsent = needsConsent,
                                onReconnect = onReconnect,
                                onExit = ::pop,
                                showMessage = showMessage,
                            )
                        }
                        route == "songs" -> SongsScreen(container, playback, dockPadding, onBack = ::pop)
                        route == "playlists" -> PlaylistsScreen(container, dockPadding, onBack = ::pop, onOpen = { push("playlist:$it") })
                        route.startsWith("playlist:") -> PlaylistDetailScreen(
                            container, route.removePrefix("playlist:").toLongOrNull() ?: -1L, playback, dockPadding, onBack = ::pop,
                        )
                        route == "favorites" -> FavoritesScreen(container, playback, dockPadding, onBack = ::pop)
                        route == "albums" -> AlbumsScreen(container, dockPadding, onBack = ::pop, onOpen = { push("album:" + it.albumKey) })
                        route.startsWith("album:") -> AlbumDetailScreen(
                            container, route.removePrefix("album:"), playback, dockPadding,
                            backLabel = if (stack.getOrNull(stack.size - 2)?.startsWith("artist:") == true) "Előadó" else "Albumok",
                            onBack = ::pop,
                        )
                        route == "artists" -> ArtistsScreen(container, dockPadding, onBack = ::pop, onOpen = { push("artist:$it") })
                        route.startsWith("artist:") -> ArtistDetailScreen(
                            container, route.removePrefix("artist:"), playback, dockPadding,
                            onBack = ::pop, onOpenAlbum = { push("album:" + it.albumKey) },
                        )
                        else -> { stack = listOf("home") }
                    }
                }
                Tab.Queue -> QueueScreen(queue, playback, player, dockPadding,
                    onSaveAsPlaylist = { trackActions.addToPlaylist(player.queueRefs()) })
                Tab.Sound -> ComingSoon(Icons.Rounded.Equalizer, "Hangzás", "Equalizer, basszus, térhatás és hangerő-normalizálás – az 5. fázisban érkezik.")
                Tab.Search -> SearchScreen(
                    container, playback, dockPadding,
                    onOpenArtist = { tab = Tab.Library; push("artist:$it") },
                    onOpenAlbum = { tab = Tab.Library; push("album:$it") },
                    onOpenFolder = { f -> tab = Tab.Library; push("browse:dir:${f.id}|${f.name}") },
                )
            }

            Column(Modifier.align(Alignment.BottomCenter)) {
                SnackbarHost(snackbar)
                BottomDock(
                    playback = playback,
                    selected = tab,
                    onSelect = { tab = it },
                    onOpenPlayer = { playerOpen = true },
                    onPlayPause = player::togglePlayPause,
                    onNext = player::next,
                    onPrevious = player::previous,
                    modifier = Modifier.onSizeChanged { dockHeightPx = it.height },
                )
            }

            AnimatedVisibility(
                visible = playerOpen && playback.hasMedia,
                enter = slideInVertically(tween(320)) { it },
                exit = slideOutVertically(tween(260)) { it },
            ) {
                PlayerScreen(
                    s = playback,
                    player = player,
                    onClose = { playerOpen = false },
                    onSelectTab = { playerOpen = false; tab = it },
                )
            }
        }
    }
    }

    addToPlaylist?.let { refs ->
        AddToPlaylistDialog(
            count = refs.size,
            playlists = playlists,
            onPick = { p -> addToPlaylist = null; addRefsTo(p.id, p.name, refs) },
            onCreate = { name ->
                addToPlaylist = null
                scope.launch { addRefsTo(container.playlists.create(name), name.trim(), refs) }
            },
            onDismiss = { addToPlaylist = null },
        )
    }
}

@Composable
private fun ComingSoon(icon: ImageVector, title: String, text: String) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(56.dp), tint = IllrockColors.TextDim)
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
        Text(text, color = IllrockColors.TextDim, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}
