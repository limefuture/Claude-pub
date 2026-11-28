package com.illrock.driveplayer.tags

/** RIFF/WAVE: fmt (rate), data size (duration), LIST/INFO and embedded "id3 " chunk. */
internal object Wav {
    suspend fun parse(src: RangeSource, out: TagInfo) {
        var pos = 12L
        var byteRate = 0L
        var guard = 0
        while (pos + 8 <= src.size && guard++ < 64) {
            val h = src.read(pos, 8)
            if (h.size < 8) return
            val id = h.ascii(0, 4)
            val size = h.u32le(4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    val f = src.read(body, minOf(size, 16L).toInt())
                    if (f.size >= 12) {
                        out.sampleRate = f.u32le(4).toInt()
                        byteRate = f.u32le(8)
                        out.bitrateKbps = (byteRate * 8 / 1000).toInt()
                    }
                }
                "data" -> {
                    val dataLen = if (size == 0xFFFFFFFFL || body + size > src.size) src.size - body else size
                    if (byteRate > 0) out.durationMs = dataLen * 1000 / byteRate
                }
                "LIST" -> if (size in 4..1_000_000) {
                    val l = src.read(body, size.toInt())
                    if (l.size >= 4 && l.ascii(0, 4) == "INFO") parseInfo(l, out)
                }
                "id3 ", "ID3 " -> if (size in 10..16_000_000) Id3.parseV2(src.read(body, size.toInt()), out)
            }
            pos = body + size + (size and 1)
        }
    }

    private fun parseInfo(l: ByteArray, out: TagInfo) {
        var p = 4
        while (p + 8 <= l.size) {
            val id = l.ascii(p, 4)
            val size = l.u32le(p + 4).toInt()
            if (size < 0 || p + 8 + size > l.size) return
            val v = String(l, p + 8, size, Charsets.UTF_8).trimEnd('\u0000').trim()
            if (v.isNotEmpty()) when (id) {
                "INAM" -> out.title = out.title ?: v
                "IART" -> out.artist = out.artist ?: v
                "IPRD" -> out.album = out.album ?: v
                "ICRD" -> out.year = out.year ?: TagInfo.yearOf(v)
                "IGNR" -> out.genre = out.genre ?: v
                "ITRK", "IPRT" -> out.trackNumber = out.trackNumber ?: TagInfo.leadingInt(v)
            }
            p += 8 + size + (size and 1)
        }
    }
}
