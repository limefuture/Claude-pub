package com.illrock.driveplayer.ui.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.illrock.driveplayer.data.FavoriteFolder
import com.illrock.driveplayer.data.TrackRef
import com.illrock.driveplayer.data.toRef
import com.illrock.driveplayer.data.FavoriteFolderStore
import com.illrock.driveplayer.drive.AudioFormats
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.playback.PlayerConnection
import com.illrock.driveplayer.util.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.illrock.driveplayer.data.db.TrackEntity
import com.illrock.driveplayer.library.LibraryRepository
import com.illrock.driveplayer.sort.SortPrefs
import com.illrock.driveplayer.sort.SortSpec
import com.illrock.driveplayer.sort.comparatorFor

data class FolderRef(val id: String, val name: String)

data class BrowserUiState(
    val path: List<FolderRef>,
    val folders: List<DriveFile> = emptyList(),
    val tracks: List<DriveFile> = emptyList(),
    val unsupportedCount: Int = 0,
    val isLoading: Boolean = false,
    val error: String? = null,
    /** Non-null while collecting tracks recursively for "play folder". */
    val scanProgress: Int? = null,
    val toast: String? = null,
) {
    val current: FolderRef get() = path.last()
    val parentName: String? get() = path.getOrNull(path.size - 2)?.name
    val canGoUp: Boolean get() = path.size > 1
}

class BrowserViewModel(
    root: FolderRef,
    private val drive: DriveApi,
    private val player: PlayerConnection,
    private val favorites: FavoriteFolderStore,
    private val library: LibraryRepository,
    private val sortPrefs: SortPrefs,
) : ViewModel() {
    val favoriteFolders = favorites.folders
    val sort: StateFlow<SortSpec> = sortPrefs.flow(SORT_KEY)
    /** Tags/covers of files that are already in the library. */
    val known: StateFlow<Map<String, TrackEntity>> = library.tracksById
    private val _state = MutableStateFlow(BrowserUiState(path = listOf(root)))
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private var scanJob: Job? = null
    private val cache = mutableMapOf<String, List<DriveFile>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    val folderCovers: StateFlow<Map<String, String?>> = _state
        .map { st -> st.folders.take(900).map { it.id } }
        .distinctUntilChanged()
        .flatMapLatest { ids ->
            if (ids.isEmpty()) flowOf(emptyMap())
            else library.dao.observeFolders(ids).map { list -> list.associate { it.folderId to it.coverPath } }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        load()
        // Re-sort the visible folder whenever the sort order changes.
        viewModelScope.launch { sort.drop(1).collect { cache[_state.value.current.id]?.let(::show) } }
    }

    fun setSort(spec: SortSpec) = sortPrefs.set(SORT_KEY, spec)

    fun open(folder: DriveFile) {
        _state.update { it.copy(path = it.path + FolderRef(folder.id, folder.name)) }
        load()
    }

    fun openPathIndex(index: Int) {
        _state.update { it.copy(path = it.path.take(index + 1)) }
        load()
    }

    /** @return false when already at the root (the caller then leaves the browser). */
    fun goUp(): Boolean {
        if (!_state.value.canGoUp) return false
        _state.update { it.copy(path = it.path.dropLast(1)) }
        load()
        return true
    }

    fun refresh() {
        cache.remove(_state.value.current.id)
        load()
    }

    private fun load() {
        val folder = _state.value.current
        loadJob?.cancel()
        cache[folder.id]?.let { show(it); return }
        _state.update { it.copy(isLoading = true, error = null, folders = emptyList(), tracks = emptyList()) }
        loadJob = viewModelScope.launch {
            try {
                val children = drive.listChildren(folder.id)
                cache[folder.id] = children
                show(children)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, error = e.toUserMessage()) }
            }
        }
    }

    private fun show(children: List<DriveFile>) {
        val cmp = comparatorFor<DriveFile>(sort.value)
        _state.update {
            it.copy(
                isLoading = false,
                error = null,
                folders = children.filter { f -> f.isFolder }.sortedWith(cmp),
                tracks = children.filter { f -> f.isAudio }.sortedWith(cmp),
                unsupportedCount = children.count { f -> AudioFormats.isUnsupportedAudio(f.name, f.mimeType) },
            )
        }
    }

    /** Tap on a track: queue this folder's tracks starting at that one. */
    fun playTrack(track: DriveFile) {
        val tracks = _state.value.tracks
        player.playFiles(tracks, tracks.indexOf(track).coerceAtLeast(0), _state.value.current.name)
    }

    fun playNext(track: DriveFile) = player.playNext(listOf(track), _state.value.current.name)
    fun addToQueue(track: DriveFile) = player.addToQueue(listOf(track), _state.value.current.name)

    fun playCurrentFolder(recursive: Boolean, shuffle: Boolean = false) {
        val cur = _state.value.current
        playFolder(cur.id, cur.name, recursive, shuffle)
    }

    fun playFolder(folderId: String, name: String, recursive: Boolean = true, shuffle: Boolean = false) =
        collectFolder(folderId, recursive) { tracks ->
            player.playFiles(tracks, 0, name, shuffle)
            "${tracks.size} szám lejátszása: $name" + if (shuffle) " (véletlen sorrend)" else ""
        }

    fun queueFolder(folderId: String, name: String, next: Boolean) =
        collectFolder(folderId, recursive = true) { tracks ->
            if (next) player.playNext(tracks, name) else player.addToQueue(tracks, name)
            null
        }

    /** Collects a folder's tracks (with subfolders, current sort) for "add to playlist". */
    fun collectForPlaylist(folderId: String, name: String, onReady: (List<TrackRef>) -> Unit) =
        collectFolder(folderId, recursive = true) { tracks ->
            onReady(tracks.map { it.toRef(name) })
            null
        }

    private fun collectFolder(folderId: String, recursive: Boolean, onTracks: (List<DriveFile>) -> String?) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _state.update { it.copy(scanProgress = 0) }
            try {
                val tracks = if (recursive) {
                    drive.listAudioRecursive(folderId, sort.value) { n -> _state.update { it.copy(scanProgress = n) } }
                } else {
                    drive.listChildren(folderId).filter { it.isAudio }.sortedWith(comparatorFor(sort.value))
                }
                val msg = if (tracks.isEmpty()) "Ebben a mappában nincs lejátszható zene." else onTracks(tracks)
                if (msg != null) _state.update { it.copy(toast = msg) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(toast = e.toUserMessage()) }
            } finally {
                _state.update { it.copy(scanProgress = null) }
            }
        }
    }

    fun toggleFavorite(id: String, name: String) {
        val parent = _state.value.current.name.takeIf { id != _state.value.current.id } ?: _state.value.parentName
        val nowFav = favorites.toggle(FavoriteFolder(id, name, parent))
        _state.update {
            it.copy(toast = if (nowFav) "\u201E$name\u201D a kedvencek közé került" else "\u201E$name\u201D eltávolítva a kedvencek közül")
        }
    }

    fun cancelScan() { scanJob?.cancel() }

    companion object { const val SORT_KEY = "browser" }
    fun toastShown() = _state.update { it.copy(toast = null) }
}
