package com.illrock.driveplayer.ui.search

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.illrock.driveplayer.AppContainer
import com.illrock.driveplayer.data.db.TrackEntity
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.playback.PlaybackUi
import com.illrock.driveplayer.sort.NaturalOrder
import com.illrock.driveplayer.ui.components.CoverImage
import com.illrock.driveplayer.ui.components.TrackRow
import com.illrock.driveplayer.ui.components.toRowData
import com.illrock.driveplayer.ui.theme.IllrockColors
import com.illrock.driveplayer.util.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

/** Accent- and case-insensitive form: "Árvíztűrő" → "arvizturo". */
private fun norm(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

private data class LocalResults(
    val artists: List<Pair<String, String?>>,          // name, cover
    val albums: List<TrackEntity>,                      // one representative track per album
    val songs: List<TrackEntity>,
)

@Composable
fun SearchScreen(
    container: AppContainer,
    playback: PlaybackUi,
    contentPadding: PaddingValues,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenFolder: (DriveFile) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val all by container.library.tracksById.collectAsStateWithLifecycle()
    var local by remember { mutableStateOf(LocalResults(emptyList(), emptyList(), emptyList())) }
    var driveResults by remember { mutableStateOf<List<DriveFile>?>(null) }
    var driveLoading by remember { mutableStateOf(false) }
    var driveError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val player = container.player

    // Local library search runs as you type (off the main thread).
    LaunchedEffect(query, all) {
        driveResults = null; driveError = null
        val q = norm(query.trim())
        if (q.length < 2) { local = LocalResults(emptyList(), emptyList(), emptyList()); return@LaunchedEffect }
        local = withContext(Dispatchers.Default) {
            val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
            fun matches(vararg fields: String?) = words.all { w -> fields.any { it != null && norm(it).contains(w) } }
            val tracks = all.values
            LocalResults(
                artists = tracks.filter { matches(it.artist) || matches(it.albumArtist) }
                    .groupBy { it.albumArtist ?: it.artist }.map { (name, ts) -> name to ts.firstNotNullOfOrNull { it.coverPath } }
                    .sortedWith { a, b -> NaturalOrder.compare(a.first, b.first) }.take(12),
                albums = tracks.filter { matches(it.album, it.albumArtist ?: it.artist) }
                    .groupBy { it.albumKey }.map { (_, ts) -> ts.firstOrNull { it.coverPath != null } ?: ts.first() }
                    .sortedWith { a, b -> NaturalOrder.compare(a.album, b.album) }.take(20),
                songs = tracks.filter { matches(it.title, it.artist, it.album, it.name) }
                    .sortedWith { a, b -> NaturalOrder.compare(a.title, b.title) }.take(200),
            )
        }
    }

    fun searchDrive() {
        val q = query.trim()
        if (q.length < 2) return
        focus.clearFocus()
        driveLoading = true; driveError = null
        scope.launch {
            try {
                driveResults = container.driveApi.search(q)
                    .sortedWith(compareBy<DriveFile> { !it.isFolder }.thenComparator { a, b -> NaturalOrder.compare(a.name, b.name) })
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                driveError = e.toUserMessage()
            } finally { driveLoading = false }
        }
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = contentPadding) {
        item {
            Column(Modifier.padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)) {
                Text("Keresés", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.size(12.dp))
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Előadó, album, cím vagy fájlnév") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Törlés") } },
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searchDrive() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = IllrockColors.Card, unfocusedContainerColor = IllrockColors.Card,
                        focusedBorderColor = IllrockColors.InkSoft, unfocusedBorderColor = IllrockColors.Line,
                    ),
                )
            }
        }
        val q = query.trim()
        if (q.length < 2) {
            item { Hint("Írj be legalább 2 karaktert. A zenetárban gépelés közben keres, a teljes Drive-on a gombra (vagy az Enterre).") }
            return@LazyColumn
        }
        if (local.artists.isNotEmpty()) {
            item { Section("Előadók") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(local.artists, key = { it.first }) { (name, cover) ->
                        Column(Modifier.width(84.dp).clickable { onOpenArtist(name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            CoverImage(cover, Modifier.size(72.dp).clip(CircleShape), corner = 36.dp, placeholder = Icons.Rounded.Person)
                            Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
        if (local.albums.isNotEmpty()) {
            item { Section("Albumok") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(local.albums, key = { it.albumKey }) { t ->
                        Column(Modifier.width(120.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpenAlbum(t.albumKey) }) {
                            CoverImage(t.coverPath, Modifier.fillMaxWidth().aspectRatio(1f), corner = 10.dp, placeholder = Icons.Rounded.Album)
                            Text(t.album, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp))
                            Text(t.albumArtist ?: t.artist, style = MaterialTheme.typography.bodySmall, color = IllrockColors.TextDim,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (local.songs.isNotEmpty()) {
            item { Section("Dalok (${local.songs.size})") }
            itemsIndexed(local.songs, key = { _, t -> "s" + t.fileId }) { i, t ->
                TrackRow(
                    data = t.toRowData(), number = null,
                    isCurrent = t.fileId == playback.fileId, isPlaying = playback.isPlaying,
                    onClick = { player.playTracks(local.songs, i) },
                    onPlayNext = { player.playNextTracks(listOf(t)) },
                    onAddToQueue = { player.addTracksToQueue(listOf(t)) },
                )
            }
        }
        if (local.artists.isEmpty() && local.albums.isEmpty() && local.songs.isEmpty()) {
            item { Hint("Nincs találat a zenetárban.") }
        }

        // --- Drive-wide search --------------------------------------------------------------
        item { Section("A teljes Google Drive-on") }
        when {
            driveLoading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            driveError != null -> item { Hint(driveError!!, error = true) }
            driveResults == null -> item {
                OutlinedButton(onClick = ::searchDrive, modifier = Modifier.padding(horizontal = 24.dp)) {
                    Icon(Icons.Rounded.Cloud, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text("Keresés a Drive-on: „$q”", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            driveResults!!.isEmpty() -> item { Hint("Nincs ilyen nevű mappa vagy hangfájl a Drive-on.") }
            else -> {
                val files = driveResults!!
                val audio = files.filter { it.isAudio }
                items(files.filter { it.isFolder }, key = { "d" + it.id }) { f ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenFolder(f) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverImage(null, Modifier.size(52.dp), placeholder = Icons.Rounded.Folder)
                        Spacer(Modifier.width(14.dp))
                        Text(f.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                itemsIndexed(audio, key = { _, f -> "a" + f.id }) { i, f ->
                    TrackRow(
                        data = f.toRowData(all[f.id]), number = null,
                        isCurrent = f.id == playback.fileId, isPlaying = playback.isPlaying,
                        onClick = { player.playFiles(audio, i) },
                        onPlayNext = { player.playNext(listOf(f), null) },
                        onAddToQueue = { player.addToQueue(listOf(f), null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
private fun Hint(text: String, error: Boolean = false) {
    Text(text, color = if (error) MaterialTheme.colorScheme.error else IllrockColors.TextDim,
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
}

