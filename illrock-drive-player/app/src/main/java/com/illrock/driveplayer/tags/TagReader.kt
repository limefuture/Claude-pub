package com.illrock.driveplayer.tags

import com.illrock.driveplayer.drive.DriveApi

/**
 * Reads tags + embedded cover + duration of a Drive file while downloading only the parts
 * that hold them (typically the first 64 KB – a few hundred KB with a large cover).
 */
class TagReader(private val api: DriveApi?) {

    data class Result(val tags: TagInfo, val bytesFetched: Long, val requests: Int)

    suspend fun read(fileId: String, sizeBytes: Long?, extension: String): Result {
        val size = sizeBytes?.takeIf { it > 0 } ?: Long.MAX_VALUE
        return read(RangeSource(api!!, fileId, size), extension)
    }

    suspend fun read(src: RangeSource, extension: String): Result {
        val size = src.size
        val out = TagInfo()
        val head = src.read(0, 16)
        var offset = 0L
        // ID3v2 can precede MP3, AAC and (rarely) FLAC data.
        val id3Size = Id3.v2Size(src.read(0, 10))
        if (id3Size > 0) {
            Id3.parseV2(src.read(0, id3Size), out)
            offset = id3Size.toLong()
        }
        val magic = if (offset == 0L) head else src.read(offset, 12)
        when {
            magic.size >= 4 && magic.ascii(0, 4) == "fLaC" -> Flac.parse(src, offset, out)
            magic.size >= 4 && magic.ascii(0, 4) == "OggS" -> Ogg.parse(src, out)
            magic.size >= 12 && magic.ascii(4, 4) == "ftyp" -> Mp4.parse(src, out)
            magic.size >= 12 && magic.ascii(0, 4) == "RIFF" && magic.ascii(8, 4) == "WAVE" -> Wav.parse(src, out)
            else -> {
                // MPEG audio (MP3) or raw AAC: frame header for duration, ID3v1 as last resort.
                val hasV1 = size != Long.MAX_VALUE && size > 128 && run {
                    val tail = src.read(size - 128, 128)
                    if (out.title == null) Id3.parseV1(tail, out)
                    tail.size == 128 && tail.ascii(0, 3) == "TAG"
                }
                if (extension == "mp3" || extension != "aac") {
                    val audioBytes = if (size == Long.MAX_VALUE) 0 else size - offset - (if (hasV1) 128 else 0)
                    val durationFromTlen = out.durationMs
                    Mp3.parse(src.read(offset, 8192), audioBytes, out)
                    if (durationFromTlen != null && out.durationMs == null) out.durationMs = durationFromTlen
                }
            }
        }
        if (out.bitrateKbps == null && out.durationMs != null && size != Long.MAX_VALUE && out.durationMs!! > 0) {
            out.bitrateKbps = (size * 8 / out.durationMs!!).toInt()
        }
        return Result(out, src.bytesFetched, src.requests)
    }
}
