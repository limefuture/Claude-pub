package hu.videovago

/** One source video on the joined timeline. */
class Clip(val uri: android.net.Uri, val info: VideoInfo) {
    /** Clockwise rotation added by the user. */
    var rotation = 0
    /** The range that is on the timeline, in the source's own time. */
    var inUs = 0L
    var outUs = info.durationUs
    val lengthUs get() = outUs - inUs
    val trimmed get() = inUs > 0 || outUs < info.durationUs
    val totalRotation get() = (info.rotation + rotation) % 360
}

/** A kept range of a clip, in the clip's own time. */
class Part(val clip: Clip, val startUs: Long, val endUs: Long) {
    val lengthUs get() = endUs - startUs
}

/**
 * Decides what can be copied. An MP4 video track has one picture size, one codec and one display
 * rotation, so parts that share those are copied untouched. The rest has to be encoded to match;
 * the format with the most footage is the target, so that as little as possible is.
 */
class JoinPlan(val parts: List<Part>) {

    data class Format(val mime: String, val w: Int, val h: Int, val rotation: Int, val highDepth: Boolean)
    data class Audio(val mime: String, val rate: Int, val channels: Int, val lc: Boolean)

    val target: Format
    val reencode: Set<Part>
    /** Why one file is not possible, or null if it is. */
    val blocked: String?

    init {
        require(parts.isNotEmpty())
        val groups = parts.groupBy { formatOf(it.clip) }
        fun longest(g: Map<Format, List<Part>>) = g.maxByOrNull { e -> e.value.sumOf { it.lengthUs } }?.key
        // only H.264 and HEVC can take encoded parts next to copied ones
        target = longest(groups.filterKeys { groups.size == 1 || LosslessCrop.supports(it.mime) }) ?: longest(groups)!!
        reencode = parts.filter { formatOf(it.clip) != target }.toSet()
        blocked = when {
            reencode.isEmpty() -> null
            target.highDepth || reencode.any { it.clip.info.highDepth } ->
                "HDR (10 bites) és hagyományos vagy eltérő formátumú videó nem fűzhető egy fájlba a színek elrontása nélkül."
            !LosslessCrop.supports(target.mime) -> "Ezek a videóformátumok nem fűzhetők egy fájlba (${target.mime})."
            else -> null
        }
    }

    /** What makes a clip different from the target, in words; null if it can be copied. */
    fun difference(clip: Clip): String? {
        val f = formatOf(clip)
        if (f == target) return null
        val why = ArrayList<String>()
        if (f.mime != target.mime) why += "más kodek"
        val turned = (f.rotation - target.rotation) % 180 != 0
        val shown = if (f.rotation % 180 != 0) f.h to f.w else f.w to f.h
        val wanted = if (target.rotation % 180 != 0) target.h to target.w else target.w to target.h
        if (shown != wanted) why += "más képméret: ${shown.first}×${shown.second}"
        else if (turned || f.rotation != target.rotation) why += "más forgatás"
        if (f.highDepth != target.highDepth) why += if (f.highDepth) "HDR" else "nem HDR"
        return why.ifEmpty { listOf("más forgatás") }.joinToString(", ")
    }

    companion object {
        fun formatOf(c: Clip) = Format(c.info.videoMime, c.info.width, c.info.height, c.totalRotation, c.info.highDepth)
        fun audioOf(c: Clip): Audio? = c.info.audioMime?.let { Audio(it, c.info.audioRate, c.info.audioChannels, c.info.audioIsLc) }
    }
}
