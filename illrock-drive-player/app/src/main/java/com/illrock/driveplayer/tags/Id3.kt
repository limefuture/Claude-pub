package com.illrock.driveplayer.tags

import java.nio.charset.Charset

/** ID3v2.2 / 2.3 / 2.4 and ID3v1 parsing. */
internal object Id3 {
    /** Total size of an ID3v2 tag starting at [b][0], header and footer included; 0 if none. */
    fun v2Size(b: ByteArray): Int {
        if (b.size < 10 || b.ascii(0, 3) != "ID3") return 0
        val footer = if (b.u8(3) == 4 && (b.u8(5) and 0x10) != 0) 10 else 0
        return 10 + b.syncsafe(6) + footer
    }

    fun parseV2(tag: ByteArray, out: TagInfo) {
        if (tag.size < 10) return
        val major = tag.u8(3)
        val flags = tag.u8(5)
        var data = tag
        var end = minOf(tag.size, 10 + tag.syncsafe(6))
        if (major <= 3 && (flags and 0x80) != 0) {
            // Whole-tag unsynchronisation (v2.2/2.3): drop 0x00 after 0xFF.
            data = deUnsync(tag.copyOfRange(10, end)).let { ByteArray(10) + it }
            end = data.size
        }
        var pos = 10
        if ((flags and 0x40) != 0 && major >= 3) {
            pos += if (major == 3) 4 + data.u32be(10).toInt() else data.syncsafe(10)
        }
        val idLen = if (major == 2) 3 else 4
        val headerLen = if (major == 2) 6 else 10
        while (pos + headerLen <= end) {
            if (data[pos].toInt() == 0) break
            val id = data.ascii(pos, idLen)
            val size = when (major) {
                2 -> data.u24be(pos + 3)
                3 -> data.u32be(pos + 4).toInt()
                else -> data.syncsafe(pos + 4)
            }
            if (size <= 0 || pos + headerLen + size > end) break
            var frame = data.copyOfRange(pos + headerLen, pos + headerLen + size)
            if (major == 4) {
                val f2 = data.u8(pos + 9)
                if ((f2 and 0x02) != 0) frame = deUnsync(frame)
                if ((f2 and 0x01) != 0 && frame.size > 4) frame = frame.copyOfRange(4, frame.size)
                if ((f2 and 0x0C) != 0) { pos += headerLen + size; continue } // compressed/encrypted
            }
            handleFrame(id, frame, out)
            pos += headerLen + size
        }
    }

    private fun handleFrame(id: String, f: ByteArray, out: TagInfo) {
        if (f.isEmpty()) return
        when (id) {
            "TIT2", "TT2" -> out.title = out.title ?: text(f)
            "TPE1", "TP1" -> out.artist = out.artist ?: text(f)
            "TALB", "TAL" -> out.album = out.album ?: text(f)
            "TPE2", "TP2" -> out.albumArtist = out.albumArtist ?: text(f)
            "TRCK", "TRK" -> out.trackNumber = out.trackNumber ?: text(f)?.let(TagInfo::leadingInt)
            "TPOS", "TPA" -> out.discNumber = out.discNumber ?: text(f)?.let(TagInfo::leadingInt)
            "TYER", "TYE", "TDRC", "TDOR" -> out.year = out.year ?: text(f)?.let(TagInfo::yearOf)
            "TCON", "TCO" -> out.genre = out.genre ?: text(f)?.let(::genreName)
            "TLEN", "TLE" -> if (out.durationMs == null) out.durationMs = text(f)?.trim()?.toLongOrNull()?.takeIf { it > 0 }
            "TXXX", "TXX" -> {
                val enc = f.u8(0)
                val (desc, next) = readString(f, 1, enc)
                val value = decode(f, next, f.size, enc)
                out.applyField(desc, value)
            }
            "APIC" -> {
                val enc = f.u8(0)
                var p = 1
                while (p < f.size && f[p].toInt() != 0) p++ // MIME (latin-1)
                p++
                if (p >= f.size) return
                val type = f.u8(p)
                val (_, next) = readString(f, p + 1, enc)
                if (next < f.size) out.offerPicture(f.copyOfRange(next, f.size), type)
            }
            "PIC" -> {
                if (f.size < 6) return
                val enc = f.u8(0)
                val type = f.u8(4)
                val (_, next) = readString(f, 5, enc)
                if (next < f.size) out.offerPicture(f.copyOfRange(next, f.size), type)
            }
        }
    }

    private fun charset(enc: Int): Charset = when (enc) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun decode(b: ByteArray, from: Int, to: Int, enc: Int): String {
        if (from >= to) return ""
        return String(b, from, to - from, charset(enc)).trimEnd('\u0000')
            .replace('\u0000', ';') // v2.4 multi-value separator
            .replace("﻿", "")
    }

    private fun text(f: ByteArray): String? = decode(f, 1, f.size, f.u8(0)).trim().takeIf { it.isNotEmpty() }

    /** Reads a terminated string; returns (string, index after terminator). */
    private fun readString(b: ByteArray, from: Int, enc: Int): Pair<String, Int> {
        val wide = enc == 1 || enc == 2
        var p = from
        if (wide) {
            while (p + 1 < b.size && !(b[p].toInt() == 0 && b[p + 1].toInt() == 0)) p += 2
            return decode(b, from, p, enc) to (p + 2)
        }
        while (p < b.size && b[p].toInt() != 0) p++
        return decode(b, from, p, enc) to (p + 1)
    }

    private fun deUnsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if (b.u8(i) == 0xFF && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    /** "(17)", "17", "(17)Rock" → name. */
    fun genreName(raw: String): String {
        val s = raw.trim()
        val m = Regex("^\\((\\d+)\\)(.*)$").find(s)
        if (m != null) return m.groupValues[2].ifBlank { GENRES.getOrNull(m.groupValues[1].toInt()) ?: s }
        s.toIntOrNull()?.let { return GENRES.getOrNull(it) ?: s }
        return s
    }

    /** 128-byte ID3v1 tag at the very end of the file. */
    fun parseV1(b: ByteArray, out: TagInfo) {
        if (b.size < 128 || b.ascii(0, 3) != "TAG") return
        fun field(i: Int, n: Int) = String(b, i, n, Charsets.ISO_8859_1).trimEnd('\u0000', ' ').takeIf { it.isNotBlank() }
        out.title = out.title ?: field(3, 30)
        out.artist = out.artist ?: field(33, 30)
        out.album = out.album ?: field(63, 30)
        out.year = out.year ?: field(93, 4)?.let(TagInfo::yearOf)
        if (b[125].toInt() == 0 && b[126].toInt() != 0) out.trackNumber = out.trackNumber ?: b.u8(126)
        out.genre = out.genre ?: GENRES.getOrNull(b.u8(127))
    }

    val GENRES = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
        "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial",
        "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk",
        "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
        "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic",
        "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
        "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes",
        "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
    )
}
