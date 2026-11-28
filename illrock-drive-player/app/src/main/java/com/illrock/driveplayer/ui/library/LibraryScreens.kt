package com.illrock.driveplayer.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.illrock.driveplayer.AppContainer
import com.illrock.driveplayer.data.db.AlbumRow
import com.illrock.driveplayer.data.db.TrackEntity
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.sort.comparatorFor
import com.illrock.driveplayer.ui.components.CoverImage
import com.illrock.driveplayer.ui.components.SortButton
import com.illrock.driveplayer.ui.components.TrackRow
import com.illrock.driveplayer.ui.components.formatTime
import com.illrock.driveplayer.ui.components.toRowData
import com.illrock.driveplayer.ui.theme.IllrockColors

// ---------------------------------------------------------------------------------------------
// Shared header

@Composable
internal fun ScreenHeader(
    backLabel: String,
    onBack: () -> Unit,
    title: String,
    subtitle: String? = null,
    stats: String? = null,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 12.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onBack).padding(end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ChevronLeft, "Vissza", tint = IllrockColors.InkSoft)
            Text(backLabel, color = IllrockColors.InkSoft)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, color = IllrockColors.TextDim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        if (stats != null) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.MusicNote, null, Modifier.size(14.dp), tint = IllrockColors.TextDim)
                Text(stats, style = MaterialTheme.typography.labelMedium, color = IllrockColors.TextDim)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onShuffle != null) IconButton(onClick = onShuffle) { Icon(Icons.Rounded.Shuffle, "Keverve lejátszás") }
            if (onPlay != null) IconButton(onClick = onPlay) { Icon(Icons.Rounded.PlayArrow, "Lejátszás") }
            trailing()
        }
    }
}

private fun statsOf(tracks: List<TrackEntity>): String {
    val total = tracks.sumOf { it.durationMs ?: 0L }
    return "${tracks.size}" + if (total > 0) " | ${formatTime(total)}" else ""
}

@Composable
internal fun EmptyLibrary(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = IllrockColors.TextDim, textAlign = TextAlign.Center)
    }
}

private const val EMPTY_HINT =
    "A zenetár még üres. Tűzz ki mappákat a főoldalra (⋮ → „Kitűzés a főoldalra”), az app ezekből építi fel a zenetárat."

// ---------------------------------------------------------------------------------------------
// Songs

@Composable
fun SongsScreen(container: AppContainer, playback: PlaybackUi, contentPadding: PaddingValues, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val all by container.library.dao.observeAllTracks().collectAsStateWithLifecycle(emptyList())
    val sort by container.sortPrefs.flow("songs").collectAsStateWithLifecycle()
    val tracks = remember(all, sort) { all.sortedWith(comparatorFor(sort)) }
    val player = container.player
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            ScreenHeader(
                backLabel = "Zenetár", onBack = onBack, title = "Dalok", stats = statsOf(tracks),
                onPlay = { player.playTracks(tracks) }, onShuffle = { player.playTracks(tracks, shuffle = true) },
            ) {
                SortButton(sort, { container.sortPrefs.set("songs", it) })
                Text(sort.label, style = MaterialTheme.typography.labelMedium, color = IllrockColors.TextDim)
            }
        }
        if (tracks.isEmpty()) item { EmptyLibrary(EMPTY_HINT) }
        itemsIndexed(tracks, key = { _, t -> t.fileId }) { i, t ->
            TrackRow(
                data = t.toRowData(), number = i + 1,
                isCurrent = t.fileId == playback.fileId, isPlaying = playback.isPlaying,
                onClick = { player.playTracks(tracks, i) },
                onPlayNext = { player.playNextTracks(listOf(t)) },
                onAddToQueue = { player.addTracksToQueue(listOf(t)) },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Albums

@Composable
fun AlbumsScreen(container: AppContainer, contentPadding: PaddingValues, onBack: () -> Unit, onOpen: (AlbumRow) -> Unit) {
    BackHandler(onBack = onBack)
    val albums by container.library.dao.observeAlbums().collectAsStateWithLifecycle(emptyList())
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            ScreenHeader(backLabel = "Zenetár", onBack = onBack, title = "Albumok", stats = "${albums.size} album", horizontalPadding = 0.dp)
        }
        if (albums.isEmpty()) item(span = { GridItemSpan(2) }) { EmptyLibrary(EMPTY_HINT) }
        items(albums, key = { it.albumKey }) { a -> AlbumTile(a) { onOpen(a) } }
    }
}

@Composable
private fun AlbumTile(a: AlbumRow, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        CoverImage(
            a.coverPath,
            Modifier.fillMaxWidth().aspectRatio(1f).shadow(8.dp, RoundedCornerShape(10.dp)),
            corner = 10.dp, placeholder = Icons.Rounded.Album,
        )
        Text(a.album, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        Text(a.artist, style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AlbumDetailScreen(
    container: AppContainer,
    albumKey: String,
    playback: PlaybackUi,
    contentPadding: PaddingValues,
    backLabel: String,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val tracks by container.library.dao.observeAlbum(albumKey).collectAsStateWithLifecycle(emptyList())
    val first = tracks.firstOrNull()
    val player = container.player
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            Column {
                ScreenHeader(
                    backLabel = backLabel, onBack = onBack,
                    title = first?.album ?: "",
                    subtitle = listOfNotNull(first?.albumArtist ?: first?.artist, first?.year?.toString()).joinToString(" · "),
                    stats = statsOf(tracks),
                    onPlay = { player.playTracks(tracks) }, onShuffle = { player.playTracks(tracks, shuffle = true) },
                )
                CoverImage(
                    tracks.firstNotNullOfOrNull { it.coverPath },
                    Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth(0.6f).aspectRatio(1f)
                        .shadow(16.dp, RoundedCornerShape(12.dp)),
                    corner = 12.dp, placeholder = Icons.Rounded.Album,
                )
            }
        }
        itemsIndexed(tracks, key = { _, t -> t.fileId }) { i, t ->
            TrackRow(
                data = t.toRowData().copy(subtitle = t.artist), number = t.trackNumber ?: (i + 1),
                isCurrent = t.fileId == playback.fileId, isPlaying = playback.isPlaying,
                onClick = { player.playTracks(tracks, i) },
                onPlayNext = { player.playNextTracks(listOf(t)) },
                onAddToQueue = { player.addTracksToQueue(listOf(t)) },
                showCover = false,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Artists

@Composable
fun ArtistsScreen(container: AppContainer, contentPadding: PaddingValues, onBack: () -> Unit, onOpen: (String) -> Unit) {
    BackHandler(onBack = onBack)
    val artists by container.library.dao.observeArtists().collectAsStateWithLifecycle(emptyList())
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item { ScreenHeader(backLabel = "Zenetár", onBack = onBack, title = "Előadók", stats = "${artists.size} előadó") }
        if (artists.isEmpty()) item { EmptyLibrary(EMPTY_HINT) }
        items(artists, key = { it.artist }) { a ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(a.artist) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(a.coverPath, Modifier.size(56.dp).clip(CircleShape), corner = 28.dp, placeholder = Icons.Rounded.Person)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.artist, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${a.albumCount} album · ${a.trackCount} szám", style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim)
                }
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    container: AppContainer,
    artist: String,
    playback: PlaybackUi,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenAlbum: (AlbumRow) -> Unit,
) {
    BackHandler(onBack = onBack)
    val albums by container.library.dao.observeAlbumsOfArtist(artist).collectAsStateWithLifecycle(emptyList())
    val tracks by container.library.dao.observeArtist(artist).collectAsStateWithLifecycle(emptyList())
    val player = container.player
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            ScreenHeader(
                backLabel = "Előadók", onBack = onBack, title = artist,
                stats = "${albums.size} album · ${statsOf(tracks)}",
                onPlay = { player.playTracks(tracks) }, onShuffle = { player.playTracks(tracks, shuffle = true) },
            )
        }
        if (albums.isNotEmpty()) item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(albums, key = { it.albumKey }) { a ->
                    Box(Modifier.width(140.dp)) { AlbumTile(a) { onOpenAlbum(a) } }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        itemsIndexed(tracks, key = { _, t -> t.fileId }) { i, t ->
            TrackRow(
                data = t.toRowData(), number = i + 1,
                isCurrent = t.fileId == playback.fileId, isPlaying = playback.isPlaying,
                onClick = { player.playTracks(tracks, i) },
                onPlayNext = { player.playNextTracks(listOf(t)) },
                onAddToQueue = { player.addTracksToQueue(listOf(t)) },
            )
        }
    }
}
