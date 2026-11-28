package com.illrock.driveplayer.sort

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SortField(val label: String) {
    NAME("Név"),
    MODIFIED("Módosítás dátuma"),
    CREATED("Létrehozás dátuma"),
    SIZE("Méret"),
    /** Playlists and favorites: when the item was added. */
    DATE_ADDED("Hozzáadás dátuma"),
    /** Playlists: the user's own (drag & drop) order. */
    CUSTOM("Egyéni sorrend"),
}

data class SortSpec(val field: SortField = SortField.NAME, val ascending: Boolean = true) {
    val label: String get() = this.field.label + if (ascending) " ↑" else " ↓"
}

/** Anything sortable by the four file attributes. Dates are RFC 3339 strings (sortable as text). */
interface SortableFile {
    val sortName: String
    val sortModified: String?
    val sortCreated: String?
    val sortSize: Long?
    /** Epoch millis when added to a playlist/favorites; null elsewhere. */
    val sortAdded: Long? get() = null
}

/** "Track 2" < "Track 10", case-insensitive, accents treated like base letters. */
object NaturalOrder : Comparator<String> {
    private val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("hu")).apply {
        strength = java.text.Collator.PRIMARY
    }
    private val chunk = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val ca = chunk.findAll(a).map { it.value }.toList()
        val cb = chunk.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ca.size, cb.size)) {
            val x = ca[i]; val y = cb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val nx = x.trimStart('0'); val ny = y.trimStart('0')
                if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
            } else collator.compare(x, y)
            if (c != 0) return c
        }
        return ca.size - cb.size
    }
}

fun <T : SortableFile> comparatorFor(spec: SortSpec): Comparator<T> {
    val byName = Comparator<T> { a, b -> NaturalOrder.compare(a.sortName, b.sortName) }
    // Missing values always go last, whatever the direction; ties fall back to name.
    fun <V : Comparable<V>> by(get: (T) -> V?): Comparator<T> = Comparator { a, b ->
        val x = get(a); val y = get(b)
        when {
            x == null && y == null -> 0
            x == null -> 1
            y == null -> -1
            else -> if (spec.ascending) x.compareTo(y) else y.compareTo(x)
        }
    }
    return when (spec.field) {
        SortField.NAME, SortField.CUSTOM -> if (spec.ascending) byName else byName.reversed()
        SortField.DATE_ADDED -> by<Long> { it.sortAdded }.then(byName)
        SortField.MODIFIED -> by<String> { it.sortModified }.then(byName)
        SortField.CREATED -> by<String> { it.sortCreated }.then(byName)
        SortField.SIZE -> by<Long> { it.sortSize }.then(byName)
    }
}

/** Sorts a list; CUSTOM keeps the stored order (reversed for descending). */
fun <T : SortableFile> List<T>.sortedBySpec(spec: SortSpec): List<T> = when (spec.field) {
    SortField.CUSTOM -> if (spec.ascending) this else reversed()
    else -> sortedWith(comparatorFor(spec))
}

/** Remembers the chosen sort per screen ("browser", "songs", …). */
class SortPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sort", Context.MODE_PRIVATE)
    private val flows = mutableMapOf<String, MutableStateFlow<SortSpec>>()

    fun flow(key: String): StateFlow<SortSpec> = state(key).asStateFlow()

    fun flow(key: String, default: SortSpec): StateFlow<SortSpec> {
        if (!prefs.contains("$key.field")) flows.getOrPut(key) { MutableStateFlow(default) }
        return state(key).asStateFlow()
    }

    fun set(key: String, spec: SortSpec) {
        prefs.edit().putString("$key.field", spec.field.name).putBoolean("$key.asc", spec.ascending).apply()
        state(key).value = spec
    }

    private fun state(key: String) = flows.getOrPut(key) {
        val field = prefs.getString("$key.field", null)?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
        MutableStateFlow(SortSpec(field ?: SortField.NAME, prefs.getBoolean("$key.asc", true)))
    }
}
