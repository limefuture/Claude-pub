package hu.kepnezegeto

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class PlaylistItem(val path: String, val isFolder: Boolean)

data class Playlist(val id: String, val name: String, val items: List<PlaylistItem>)

data class SlideshowSettings(
    val random: Boolean = false,
    val seconds: Int = 5,
    val includeSubfolders: Boolean = false,
    val loop: Boolean = true,
)

/** Lejátszási listák, a telefonon helyben, egy JSON fájlban tárolva. */
class PlaylistStore(context: Context) {
    private val file = File(context.filesDir, "playlists.json")
    val playlists = mutableStateListOf<Playlist>()

    init {
        load()
    }

    private fun load() {
        try {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val itemsArr = o.getJSONArray("items")
                val items = (0 until itemsArr.length()).map { k ->
                    val io = itemsArr.getJSONObject(k)
                    PlaylistItem(io.getString("path"), io.getBoolean("folder"))
                }
                playlists.add(Playlist(o.getString("id"), o.getString("name"), items))
            }
        } catch (e: Exception) {
            // Sérült fájl esetén üres listákkal indulunk.
        }
    }

    private fun save() {
        val arr = JSONArray()
        for (p in playlists) {
            val items = JSONArray()
            for (it in p.items) items.put(JSONObject().put("path", it.path).put("folder", it.isFolder))
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("items", items))
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(arr.toString())
            tmp.delete()
        }
    }

    fun get(id: String): Playlist? = playlists.firstOrNull { it.id == id }

    fun create(name: String): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim(), emptyList())
        playlists.add(p)
        save()
        return p
    }

    private fun update(id: String, change: (Playlist) -> Playlist) {
        val i = playlists.indexOfFirst { it.id == id }
        if (i >= 0) {
            playlists[i] = change(playlists[i])
            save()
        }
    }

    fun rename(id: String, name: String) = update(id) { it.copy(name = name.trim()) }

    fun delete(id: String) {
        playlists.removeAll { it.id == id }
        save()
    }

    /** Hozzáadja az elemeket (a már bent lévőket kihagyja); visszaadja, hányat adott hozzá. */
    fun addItems(id: String, items: List<PlaylistItem>): Int {
        var added = 0
        update(id) { p ->
            val existing = p.items.map { it.path }.toMutableSet()
            val fresh = items.filter { existing.add(it.path) }
            added = fresh.size
            p.copy(items = p.items + fresh)
        }
        return added
    }

    fun removeItem(id: String, index: Int) = update(id) { p ->
        if (index !in p.items.indices) p
        else p.copy(items = p.items.filterIndexed { i, _ -> i != index })
    }

    fun moveItem(id: String, from: Int, to: Int) = update(id) { p ->
        if (from !in p.items.indices || to !in p.items.indices) p
        else {
            val list = p.items.toMutableList()
            val item = list.removeAt(from)
            list.add(to, item)
            p.copy(items = list)
        }
    }
}

/** A kép illesztése a képernyőhöz, mint a VLC képarány gombja. */
enum class DisplayMode(val label: String) {
    FIT("Teljes kép (fekete sávokkal)"),
    FILL("Képernyő kitöltése (vágással)"),
    STRETCH("Nyújtás (torzítással)");

    fun next(): DisplayMode = entries[(ordinal + 1) % entries.size]
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("beallitasok", Context.MODE_PRIVATE)

    var lastDir: String?
        get() = sp.getString("lastDir", null)
        set(value) {
            sp.edit().putString("lastDir", value).apply()
        }

    fun loadSettings() = SlideshowSettings(
        random = sp.getBoolean("random", false),
        seconds = sp.getInt("seconds", 5),
        includeSubfolders = sp.getBoolean("sub", false),
        loop = sp.getBoolean("loop", true),
    )

    var displayMode: DisplayMode
        get() = DisplayMode.entries.firstOrNull { it.name == sp.getString("displayMode", null) } ?: DisplayMode.FIT
        set(value) {
            sp.edit().putString("displayMode", value.name).apply()
        }

    fun saveSettings(s: SlideshowSettings) {
        sp.edit()
            .putBoolean("random", s.random)
            .putInt("seconds", s.seconds)
            .putBoolean("sub", s.includeSubfolders)
            .putBoolean("loop", s.loop)
            .apply()
    }
}
