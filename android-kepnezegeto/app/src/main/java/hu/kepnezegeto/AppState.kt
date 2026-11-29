package hu.kepnezegeto

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

sealed interface Screen {
    data object Browser : Screen
    class Viewer(val images: List<File>, val start: Int) : Screen
    class Slideshow(val request: SlideshowRequest, val settings: SlideshowSettings) : Screen
    data object Playlists : Screen
    class PlaylistDetail(val id: String) : Screen
}

/** Mit vetítsünk: mappák és/vagy képek, opcionálisan egy kezdőképpel. */
data class SlideshowRequest(
    val title: String,
    val sources: List<PlaylistItem>,
    val startFile: File? = null,
)

class BackEntry(val id: Long, val screen: Screen)

class AppState(context: Context, val store: PlaylistStore) {
    val prefs = Prefs(context)
    val roots: List<StorageRoot> = storageRoots(context)

    private var nextId = 0L
    val backStack = mutableStateListOf(BackEntry(nextId++, Screen.Browser))
    var onEntryRemoved: (Long) -> Unit = {}

    /** A böngészett mappa; null = tárolók listája. */
    var currentDir by mutableStateOf(initialDir())
        private set

    var slideshowRequest by mutableStateOf<SlideshowRequest?>(null)
    var addRequest by mutableStateOf<List<PlaylistItem>?>(null)

    /** Képillesztés a nézegetőben és a diavetítésben (megjegyezve). */
    var displayMode by mutableStateOf(prefs.displayMode)
        private set

    fun cycleDisplayMode(): DisplayMode {
        displayMode = displayMode.next()
        prefs.displayMode = displayMode
        return displayMode
    }

    val scrollPositions = HashMap<String, Int>()

    private fun initialDir(): File? {
        val last = prefs.lastDir?.let(::File)
        if (last != null && last.isDirectory) return last
        return roots.firstOrNull()?.dir ?: Environment.getExternalStorageDirectory()
    }

    fun push(screen: Screen) {
        backStack.add(BackEntry(nextId++, screen))
    }

    fun pop() {
        if (backStack.size > 1) {
            val e = backStack.removeAt(backStack.lastIndex)
            onEntryRemoved(e.id)
        }
    }

    fun popToBrowser() {
        while (backStack.size > 1) pop()
    }

    fun openDir(dir: File?) {
        currentDir = dir
        if (dir != null) prefs.lastDir = dir.absolutePath
    }

    private fun isRoot(dir: File) = roots.any { it.dir.absolutePath == dir.absolutePath }

    fun canGoUp(dir: File?): Boolean = dir != null && (!isRoot(dir) || roots.size > 1)

    fun upTarget(dir: File): File? {
        if (isRoot(dir)) return null
        val parent = dir.parentFile ?: return null
        val insideRoot = roots.any { parent.absolutePath.startsWith(it.dir.absolutePath) }
        return if (insideRoot) parent else null
    }

    fun displayName(dir: File?): String {
        if (dir == null) return "Tárolók"
        roots.firstOrNull { it.dir.absolutePath == dir.absolutePath }?.let { return it.name }
        return dir.name.ifEmpty { dir.absolutePath }
    }
}
