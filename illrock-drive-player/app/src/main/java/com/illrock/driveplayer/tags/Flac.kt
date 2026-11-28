package com.illrock.driveplayer.tags

internal object VorbisComment {
    /** Little-endian vendor + "KEY=value" list (FLAC VORBIS_COMMENT, OGG comment header). */
    fun parse(b: ByteArray, start: Int, out: TagInfo) {
        var p = start
        if (p + 4 > b.size) return
        val vendorLen = b.u32le(p).toInt(); p += 4 + vendorLen
        if (vendorLen < 0 || p + 4 > b.size) return
        val count = b.u32le(p).toInt(); p += 4
        repeat(count) {
            if (p + 4 > b.size) return
            val len = b.u32le(p).toInt(); p += 4
            if (len < 0 || p + len > b.size) return
            val entry = String(b, p, len, Charsets.UTF_8); p += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq)
                val value = entry.substring(eq + 1)
                if (key.equals("METADATA_BLOCK_PICTURE", ignoreCase = true)) {
                    runCatching { Flac.parsePicture(java.util.Base64.getMimeDecoder().decode(value), 0, out) }
                } else out.applyField(key, value)
            }
        }
    }
}

internal object Flac {
    /** [start] = offset of "fLaC" in the file. */
    suspend fun parse(src: RangeSource, start: Long, out: TagInfo) {
        var pos = start + 4
        var guard = 0
        while (guard++ < 64) {
            val h = src.read(pos, 4)
            if (h.size < 4) return
            val last = (h.u8(0) and 0x80) != 0
            val type = h.u8(0) and 0x7F
            val len = h.u24be(1)
            when (type) {
                0 -> { // STREAMINFO
                    val s = src.read(pos + 4, len)
                    if (s.size >= 18) {
                        val sampleRate = (s.u8(10) shl 12) or (s.u8(11) shl 4) or (s.u8(12) shr 4)
                        val totalSamples = ((s.u8(13) and 0x0F).toLong() shl 32) or s.u32be(14)
                        out.sampleRate = sampleRate
                        if (sampleRate > 0 && totalSamples > 0) out.durationMs = totalSamples * 1000 / sampleRate
                    }
                }
                4 -> VorbisComment.parse(src.read(pos + 4, len), 0, out)
                6 -> if (out.pictureType != 3) parsePicture(src.read(pos + 4, len), 0, out)
            }
            pos += 4 + len
            if (last) return
        }
    }

    fun parsePicture(b: ByteArray, start: Int, out: TagInfo) {
        var p = start
        if (p + 8 > b.size) return
        val type = b.u32be(p).toInt(); p += 4
        val mimeLen = b.u32be(p).toInt(); p += 4 + mimeLen
        if (p + 4 > b.size) return
        val descLen = b.u32be(p).toInt(); p += 4 + descLen
        p += 16 // width, height, depth, colours
        if (p + 4 > b.size) return
        val dataLen = b.u32be(p).toInt(); p += 4
        if (dataLen <= 0 || p + dataLen > b.size) return
        out.offerPicture(b.copyOfRange(p, p + dataLen), type)
    }
}
