package com.illrock.driveplayer.ui.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.illrock.driveplayer.drive.AudioFormats
import com.illrock.driveplayer.drive.DriveApi
import com.illrock.driveplayer.drive.DriveFile
import com.illrock.driveplayer.player.PlayerManager
import com.illrock.driveplayer.util.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FolderRef(val id: String, val name: String)

data class BrowserUiState(
    val path: List<FolderRef> = listOf(FolderRef(DriveApi.ROOT_ID, "Saját meghajtó")),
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
    val canGoUp: Boolean get() = path.size > 1
}

class BrowserViewModel(
    private val drive: DriveApi,
    private val player: PlayerManager,
) : ViewModel() {
    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private var scanJob: Job? = null
    private val cache = mutableMapOf<String, List<DriveFile>>()

    init { load() }

    fun open(folder: DriveFile) {
        _state.update { it.copy(path = it.path + FolderRef(folder.id, folder.name)) }
        load()
    }

    fun openPathIndex(index: Int) {
        _state.update { it.copy(path = it.path.take(index + 1)) }
        load()
    }

    /** @return false when already at the root (let the system handle Back). */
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
        _state.update {
            it.copy(
                isLoading = false,
                error = null,
                folders = children.filter { f -> f.isFolder },
                tracks = children.filter { f -> f.isAudio },
                unsupportedCount = children.count { f -> AudioFormats.isUnsupportedAudio(f.name, f.mimeType) },
            )
        }
    }

    /** Tap on a track: queue the whole folder starting at that track. */
    fun playTrack(track: DriveFile) {
        val tracks = _state.value.tracks
        player.play(tracks, tracks.indexOf(track).coerceAtLeast(0), _state.value.current.name)
    }

    fun playCurrentFolder(recursive: Boolean) {
        val cur = _state.value.current
        playFolder(cur.id, cur.name, recursive)
    }

    fun playFolder(folderId: String, name: String, recursive: Boolean = true) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _state.update { it.copy(scanProgress = 0) }
            try {
                val tracks = if (recursive) {
                    drive.listAudioRecursive(folderId) { n -> _state.update { it.copy(scanProgress = n) } }
                } else {
                    drive.listChildren(folderId).filter { it.isAudio }
                }
                if (tracks.isEmpty()) {
                    _state.update { it.copy(toast = "Ebben a mappában nincs lejátszható zene.") }
                } else {
                    player.play(tracks, 0, name)
                    _state.update { it.copy(toast = "${tracks.size} szám lejátszása: $name") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(toast = e.toUserMessage()) }
            } finally {
                _state.update { it.copy(scanProgress = null) }
            }
        }
    }

    fun cancelScan() { scanJob?.cancel() }
    fun toastShown() = _state.update { it.copy(toast = null) }
}
