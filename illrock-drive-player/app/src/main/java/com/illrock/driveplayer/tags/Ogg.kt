package com.illrock.driveplayer.tags

/** Ogg Vorbis / Opus: identification + comment headers from the first pages, duration from the last. */
internal object Ogg {
    suspend fun parse(src: RangeSource, out: TagInfo) {
        val packets = mutableListOf<ByteArray>()
        var current = java.io.ByteArrayOutputStream()
        var pos = 0L
        var serial = -1L
        var pages = 0
        while (packets.size < 2 && pages++ < 512) {
            val h = src.read(pos, 27)
            if (h.size < 27 || h.ascii(0, 4) != "OggS") break
            if (serial < 0) serial = h.u32le(14)
            val segs = h.u8(26)
            val table = src.read(pos + 27, segs)
            if (table.size < segs) break
            var dataPos = pos + 27 + segs
            for (i in 0 until segs) {
                val len = table.u8(i)
                if (len > 0) current.write(src.read(dataPos, len))
                dataPos += len
                if (len < 255) { // packet ends here
                    packets += current.toByteArray()
                    current = java.io.ByteArrayOutputStream()
                    if (packets.size >= 2) break
                }
            }
            pos = dataPos
        }
        if (packets.isEmpty()) return
        val id = packets[0]
        var rate = 0
        var preSkip = 0
        val opus = id.size >= 19 && id.ascii(0, 8) == "OpusHead"
        when {
            opus -> {
                preSkip = id.u16le(10)
                rate = 48_000 // Opus granule positions are always 48 kHz
                out.sampleRate = id.u32le(12).toInt().takeIf { it > 0 } ?: 48_000
            }
            id.size >= 30 && id.u8(0) == 1 && id.ascii(1, 6) == "vorbis" -> {
                rate = id.u32le(12).toInt()
                out.sampleRate = rate
                id.u32le(20).toInt().takeIf { it > 0 }?.let { out.bitrateKbps = it / 1000 }
            }
        }
        if (packets.size >= 2) {
            val c = packets[1]
            when {
                opus && c.size > 8 && c.ascii(0, 8) == "OpusTags" -> VorbisComment.parse(c, 8, out)
                c.size > 7 && c.u8(0) == 3 && c.ascii(1, 6) == "vorbis" -> VorbisComment.parse(c, 7, out)
            }
        }
        // Duration: granule position of the last page.
        if (rate > 0 && src.size in 1 until Long.MAX_VALUE) {
            val tailLen = minOf(src.size, 65_536L).toInt()
            val tail = src.read(src.size - tailLen, tailLen)
            var i = tail.size - 27
            while (i >= 0) {
                if (tail[i] == 'O'.code.toByte() && tail.ascii(i, 4) == "OggS" && (serial < 0 || tail.u32le(i + 14) == serial)) {
                    val granule = tail.u64le(i + 6)
                    if (granule > 0) out.durationMs = (granule - preSkip).coerceAtLeast(0) * 1000 / rate
                    break
                }
                i--
            }
        }
    }
}
