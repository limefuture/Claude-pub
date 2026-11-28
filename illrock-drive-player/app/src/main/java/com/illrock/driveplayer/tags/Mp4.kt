package com.illrock.driveplayer.tags

/** MP4/M4A: walks top-level boxes with Range reads, loads only "moov" and parses mvhd + iTunes ilst. */
internal object Mp4 {
    private const val MAX_MOOV = 24 * 1024 * 1024

    suspend fun parse(src: RangeSource, out: TagInfo) {
        var pos = 0L
        var guard = 0
        while (pos < src.size && guard++ < 64) {
            val h = src.read(pos, 16)
            if (h.size < 8) return
            var size = h.u32be(0)
            val type = h.ascii(4, 4)
            var header = 8
            if (size == 1L && h.size >= 16) { size = h.u64be(8); header = 16 }
            if (size == 0L) size = src.size - pos
            if (size < header) return
            if (type == "moov") {
                if (size > MAX_MOOV) return
                val moov = src.read(pos, size.toInt())
                parseContainer(moov, header, moov.size, out, "moov")
                return
            }
            pos += size
        }
    }

    private fun parseContainer(b: ByteArray, from: Int, to: Int, out: TagInfo, parent: String) {
        var p = from
        while (p + 8 <= to) {
            var size = b.u32be(p)
            val type = b.ascii(p + 4, 4)
            var header = 8
            if (size == 1L && p + 16 <= to) { size = b.u64be(p + 8); header = 16 }
            if (size == 0L) size = (to - p).toLong()
            if (size < header || p + size > to) return
            val start = p + header
            val end = (p + size).toInt()
            when {
                type == "mvhd" -> parseMvhd(b, start, out)
                type == "udta" || type == "trak" || type == "mdia" || type == "minf" || type == "stbl" -> parseContainer(b, start, end, out, type)
                type == "meta" -> parseContainer(b, start + 4, end, out, type) // full box: skip version/flags
                type == "ilst" -> parseIlst(b, start, end, out)
                type == "mdhd" && out.sampleRate == null -> {
                    val v = b.u8(start)
                    out.sampleRate = b.u32be(start + if (v == 1) 20 else 12).toInt().takeIf { it in 8000..384000 }
                }
            }
            p = end
        }
    }

    private fun parseMvhd(b: ByteArray, s: Int, out: TagInfo) {
        val version = b.u8(s)
        val (timescale, duration) = if (version == 1) b.u32be(s + 20) to b.u64be(s + 24) else b.u32be(s + 12) to b.u32be(s + 16)
        if (timescale > 0 && duration > 0) out.durationMs = duration * 1000 / timescale
    }

    private fun parseIlst(b: ByteArray, from: Int, to: Int, out: TagInfo) {
        var p = from
        while (p + 8 <= to) {
            val size = b.u32be(p).toInt()
            if (size < 8 || p + size > to) return
            val type = b.ascii(p + 4, 4)
            val end = p + size
            if (type == "----") parseFreeform(b, p + 8, end, out)
            else dataBox(b, p + 8, end)?.let { (flags, value) -> apply(type, flags, value, out) }
            p = end
        }
    }

    /** First "data" child: (type flags, payload). */
    private fun dataBox(b: ByteArray, from: Int, to: Int): Pair<Int, ByteArray>? {
        var p = from
        while (p + 16 <= to) {
            val size = b.u32be(p).toInt()
            if (size < 16 || p + size > to) return null
            if (b.ascii(p + 4, 4) == "data") return (b.u32be(p + 8).toInt() and 0xFFFFFF) to b.copyOfRange(p + 16, p + size)
            p += size
        }
        return null
    }

    private fun apply(type: String, flags: Int, v: ByteArray, out: TagInfo) {
        fun text() = String(v, Charsets.UTF_8).trim()
        when (type) {
            "©nam" -> out.title = out.title ?: text()
            "©ART" -> out.artist = out.artist ?: text()
            "©alb" -> out.album = out.album ?: text()
            "aART" -> out.albumArtist = out.albumArtist ?: text()
            "©day" -> out.year = out.year ?: TagInfo.yearOf(text())
            "©gen" -> out.genre = out.genre ?: text()
            "gnre" -> if (v.size >= 2) out.genre = out.genre ?: Id3.GENRES.getOrNull(v.u16be(0) - 1)
            "trkn" -> if (v.size >= 4) out.trackNumber = out.trackNumber ?: v.u16be(2).takeIf { it > 0 }
            "disk" -> if (v.size >= 4) out.discNumber = out.discNumber ?: v.u16be(2).takeIf { it > 0 }
            "covr" -> out.offerPicture(v, 3)
        }
    }

    private fun parseFreeform(b: ByteArray, from: Int, to: Int, out: TagInfo) {
        var p = from
        var name: String? = null
        var value: String? = null
        while (p + 8 <= to) {
            val size = b.u32be(p).toInt()
            if (size < 8 || p + size > to) return
            when (b.ascii(p + 4, 4)) {
                "name" -> name = String(b, p + 12, size - 12, Charsets.UTF_8)
                "data" -> value = String(b, p + 16, size - 16, Charsets.UTF_8)
            }
            p += size
        }
        if (name != null && value != null) out.applyField(name, value)
    }
}
