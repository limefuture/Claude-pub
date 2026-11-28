package com.illrock.driveplayer.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class FavoriteFolder(val id: String, val name: String, val parentName: String? = null)

/**
 * Folders pinned to the home screen. (Phase 3 will also use them as the source folders
 * for building the music library.) Small list → SharedPreferences + JSON is plenty.
 */
class FavoriteFolderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _folders = MutableStateFlow(load())
    val folders: StateFlow<List<FavoriteFolder>> = _folders.asStateFlow()

    fun contains(id: String) = _folders.value.any { it.id == id }

    fun add(folder: FavoriteFolder) {
        if (contains(folder.id)) return
        save(_folders.value + folder)
    }

    fun remove(id: String) = save(_folders.value.filterNot { it.id == id })

    /** @return true if the folder is a favorite after the call. */
    fun toggle(folder: FavoriteFolder): Boolean {
        return if (contains(folder.id)) { remove(folder.id); false } else { add(folder); true }
    }

    fun move(from: Int, to: Int) {
        val list = _folders.value.toMutableList()
        if (from !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(from))
        save(list)
    }

    private fun load(): List<FavoriteFolder> =
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString<List<FavoriteFolder>>(it) }.getOrNull() }
            ?: emptyList()

    private fun save(list: List<FavoriteFolder>) {
        prefs.edit().putString(KEY, json.encodeToString(list)).apply()
        _folders.value = list
    }

    private companion object { const val KEY = "folders" }
}
