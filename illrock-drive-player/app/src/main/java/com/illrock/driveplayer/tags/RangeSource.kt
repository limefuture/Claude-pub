package com.illrock.driveplayer.tags

import com.illrock.driveplayer.drive.DriveApi

/**
 * Random access to a Drive file through HTTP Range requests, with one read-ahead block so
 * that parsing many small fields costs only a few requests.
 */
class RangeSource(
    /** Fetches bytes [start, endInclusive]. */
    private val fetchRange: suspend (start: Long, endInclusive: Long) -> ByteArray,
    /** File size if known; reads past it return fewer bytes. */
    val size: Long,
) {
    constructor(api: DriveApi, fileId: String, size: Long) :
        this({ a, b -> api.downloadRange(fileId, a, b) }, size)

    private var blockStart = 0L
    private var block = ByteArray(0)
    var bytesFetched = 0L
        private set
    var requests = 0
        private set

    suspend fun read(offset: Long, length: Int): ByteArray {
        if (length <= 0 || offset < 0 || offset >= size) return ByteArray(0)
        val end = minOf(offset + length, size)
        if (offset >= blockStart && end <= blockStart + block.size) {
            return block.copyOfRange((offset - blockStart).toInt(), (end - blockStart).toInt())
        }
        if (bytesFetched > MAX_TOTAL) throw IllegalStateException("tag read budget exceeded")
        val fetch = maxOf(end - offset, READ_AHEAD.toLong()).coerceAtMost(size - offset)
        block = fetchRange(offset, offset + fetch - 1)
        blockStart = offset
        bytesFetched += block.size
        requests++
        val avail = minOf(end - offset, block.size.toLong()).toInt()
        return block.copyOfRange(0, avail)
    }

    companion object {
        const val READ_AHEAD = 64 * 1024
        /** Safety cap per file (big embedded covers are fine, whole albums are not). */
        const val MAX_TOTAL = 24L * 1024 * 1024
    }
}

/** Small helpers for parsing big/little-endian fields out of byte arrays. */
internal fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
internal fun ByteArray.u16be(i: Int) = (u8(i) shl 8) or u8(i + 1)
internal fun ByteArray.u24be(i: Int) = (u8(i) shl 16) or (u8(i + 1) shl 8) or u8(i + 2)
internal fun ByteArray.u32be(i: Int): Long = ((u8(i).toLong() shl 24) or (u8(i + 1).toLong() shl 16) or (u8(i + 2).toLong() shl 8) or u8(i + 3).toLong())
internal fun ByteArray.u64be(i: Int): Long = (u32be(i) shl 32) or u32be(i + 4)
internal fun ByteArray.u16le(i: Int) = u8(i) or (u8(i + 1) shl 8)
internal fun ByteArray.u32le(i: Int): Long = (u8(i).toLong() or (u8(i + 1).toLong() shl 8) or (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24))
internal fun ByteArray.u64le(i: Int): Long = u32le(i) or (u32le(i + 4) shl 32)
internal fun ByteArray.ascii(i: Int, n: Int) = String(this, i, n, Charsets.ISO_8859_1)
internal fun ByteArray.syncsafe(i: Int) = (u8(i) and 0x7F shl 21) or (u8(i + 1) and 0x7F shl 14) or (u8(i + 2) and 0x7F shl 7) or (u8(i + 3) and 0x7F)
