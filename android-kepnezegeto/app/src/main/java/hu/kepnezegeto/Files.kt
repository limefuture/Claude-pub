package hu.kepnezegeto

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import coil.decode.BitmapFactoryDecoder
import coil.request.ImageRequest
import coil.size.Precision
import java.io.File

val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "jpe", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

fun File.hasImageExtension(): Boolean = extension.lowercase() in IMAGE_EXTENSIONS

fun File.isHiddenEntry(): Boolean = name.startsWith(".")

data class DirListing(val folders: List<File>, val images: List<File>) {
    val isEmpty: Boolean get() = folders.isEmpty() && images.isEmpty()
}

data class StorageRoot(val name: String, val dir: File)

/** Természetes sorrend: "kep2" a "kep10" előtt, kis- és nagybetű nem számít. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                while (i < a.length && a[i].isDigit()) i++
                val sj = j
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }
}

private val fileOrder = Comparator<File> { a, b -> NaturalOrder.compare(a.name, b.name) }

/** Egy mappa tartalma, a rejtett (ponttal kezdődő) elemekkel együtt. */
fun listDir(dir: File): DirListing {
    val entries = dir.listFiles() ?: emptyArray()
    val folders = ArrayList<File>()
    val images = ArrayList<File>()
    for (f in entries) {
        if (f.isDirectory) folders.add(f)
        else if (f.hasImageExtension() && f.isFile) images.add(f)
    }
    folders.sortWith(fileOrder)
    images.sortWith(fileOrder)
    return DirListing(folders, images)
}

/** A mappa képei, kérésre az almappáké is (mélységi bejárás, ábécérendben). */
fun collectImages(root: File, recursive: Boolean): List<File> {
    val result = ArrayList<File>()
    val visited = HashSet<String>()
    fun walk(dir: File) {
        val canonical = try {
            dir.canonicalPath
        } catch (e: Exception) {
            dir.absolutePath
        }
        if (!visited.add(canonical)) return
        val listing = listDir(dir)
        result.addAll(listing.images)
        if (recursive) listing.folders.forEach { walk(it) }
    }
    if (root.isDirectory) walk(root)
    return result
}

/** A diavetítés képsora a források alapján, a beállítások szerint. */
fun buildSlideshow(request: SlideshowRequest, settings: SlideshowSettings): List<File> {
    val seen = HashSet<String>()
    val files = ArrayList<File>()
    for (item in request.sources) {
        val f = File(item.path)
        val found = if (item.isFolder) collectImages(f, settings.includeSubfolders)
        else if (f.isFile && f.hasImageExtension()) listOf(f) else emptyList()
        for (img in found) if (seen.add(img.absolutePath)) files.add(img)
    }
    var list: List<File> = if (settings.random) files.shuffled() else files
    val start = request.startFile
    if (start != null) {
        val idx = list.indexOfFirst { it.absolutePath == start.absolutePath }
        if (idx > 0) {
            list = if (settings.random) listOf(list[idx]) + list.filterIndexed { i, _ -> i != idx }
            else list.drop(idx) + list.take(idx)
        }
    }
    return list
}

fun storageRoots(context: Context): List<StorageRoot> {
    val sm = context.getSystemService(StorageManager::class.java)
    val roots = sm?.storageVolumes?.mapNotNull { v ->
        v.directory?.let { StorageRoot(v.getDescription(context) ?: it.name, it) }
    }.orEmpty()
    return roots.ifEmpty {
        listOf(StorageRoot("Belső tárhely", Environment.getExternalStorageDirectory()))
    }
}

const val FULL_IMAGE_MAX_PX = 3072

/** Teljes nézethez: legfeljebb 3072 px-es oldallal, hogy a memória bírja. */
fun fullImageRequest(context: Context, file: File): ImageRequest =
    ImageRequest.Builder(context)
        .data(file)
        .size(FULL_IMAGE_MAX_PX)
        .precision(Precision.INEXACT)
        .memoryCacheKey("full:" + file.absolutePath + ":" + file.lastModified())
        .build()

/** Bélyegkép: kicsi, nem animált (a GIF-ek nem mozognak a rácsban). */
fun thumbRequest(context: Context, file: File): ImageRequest =
    ImageRequest.Builder(context)
        .data(file)
        .size(320)
        .precision(Precision.INEXACT)
        .decoderFactory(BitmapFactoryDecoder.Factory())
        .memoryCacheKey("thumb:" + file.absolutePath + ":" + file.lastModified())
        .crossfade(true)
        .build()
