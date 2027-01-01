package hu.videovago

import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in pixels. */
data class PxRect(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * Cropping without re-encoding. H.264 and HEVC streams carry a cropping window in their
 * sequence header (SPS): the decoder outputs only that part of the picture. Rewriting those
 * four numbers changes the real output resolution while every coded picture stays as it was.
 *
 * Plain Kotlin on purpose (no Android classes), so it can be tested on any JVM.
 */
object LosslessCrop {
    const val AVC = "video/avc"
    const val HEVC = "video/hevc"

    fun supports(mime: String) = mime == AVC || mime == HEVC

    // ---------------------------------------------------------------- geometry

    /**
     * Largest [ratioW]:[ratioH] rectangle inside a [w]x[h] picture, centred on the given
     * fractions as far as it fits, shrunk by [scale]. Everything is even, as 4:2:0 video needs it.
     */
    fun fit(w: Int, h: Int, ratioW: Int, ratioH: Int, cx: Float, cy: Float, scale: Float = 1f): PxRect {
        var cw = w
        var ch = h
        if (w.toLong() * ratioH > h.toLong() * ratioW) cw = min(w, even(h * ratioW.toDouble() / ratioH))
        else ch = min(h, even(w * ratioH.toDouble() / ratioW))
        if (scale < 1f) {
            cw = max(2, even(cw * scale.toDouble()))
            ch = max(2, even(ch * scale.toDouble()))
        }
        val x = even((cx * w - cw / 2f).toDouble()).coerceIn(0, max(0, w - cw))
        val y = even((cy * h - ch / 2f).toDouble()).coerceIn(0, max(0, h - ch))
        return PxRect(x, y, cw, ch)
    }

    private fun even(v: Double) = (v / 2).roundToInt() * 2

    /**
     * Maps a rectangle of the displayed picture back to the stored one.
     * [w]x[h] is the stored size, [rotationCw] the clockwise rotation applied for display.
     */
    fun toStored(r: PxRect, w: Int, h: Int, rotationCw: Int): PxRect = when (rotationCw) {
        90 -> PxRect(r.y, h - r.x - r.w, r.h, r.w)
        180 -> PxRect(w - r.x - r.w, h - r.y - r.h, r.w, r.h)
        270 -> PxRect(w - r.y - r.h, r.x, r.h, r.w)
        else -> r
    }

    // ---------------------------------------------------------------- bitstream

    /** Output size described by the first sequence header, or null if there is none. */
    fun sizeOf(mime: String, annexB: ByteArray): Pair<Int, Int>? {
        for (n in headerNals(mime, annexB, annexB.size)) {
            if (n.isSps) return parse(mime, unescape(annexB, n.start, n.end)).let { it.outW to it.outH }
        }
        return null
    }

    /** Whether the stream uses more than 8 bits per sample (Main10, High10 and above). */
    fun isHighBitDepth(mime: String, annexB: ByteArray): Boolean {
        val n = headerNals(mime, annexB, annexB.size).firstOrNull { it.isSps } ?: return false
        val b = unescape(annexB, n.start, minOf(n.end, n.start + 8))
        return if (mime == HEVC) (b[3].toInt() and 31) >= 2 else (b[1].toInt() and 0xff) in intArrayOf(110, 122, 244)
    }

    /**
     * Puts [headers] (parameter sets) in front of a sample's picture data. An access unit
     * delimiter, if there is one, has to stay first.
     */
    fun withHeaders(mime: String, sample: ByteArray, headers: ByteArray): ByteArray {
        var at = 0
        val first = headerNals(mime, sample, sample.size).firstOrNull()
        if (first != null) {
            val head = sample[first.start].toInt() and 0xff
            val isDelimiter = if (mime == HEVC) ((head shr 1) and 63) == 35 else (head and 31) == 9
            if (isDelimiter) at = first.end
        }
        val out = ByteArrayOutputStream(sample.size + headers.size)
        out.write(sample, 0, at)
        out.write(headers)
        out.write(sample, at, sample.size - at)
        return out.toByteArray()
    }

    /** True if there is a sequence header before the picture data. */
    fun hasSps(mime: String, size: Int, at: (Int) -> Byte): Boolean = scan(mime, size, at).any { it.isSps }

    /**
     * Returns [annexB] (codec config, or a whole sample) with every sequence header
     * cropped to [r]; all other bytes are copied unchanged.
     */
    fun rewrite(mime: String, annexB: ByteArray, r: PxRect): ByteArray {
        val out = ByteArrayOutputStream(annexB.size + 32)
        var copied = 0
        for (n in headerNals(mime, annexB, annexB.size)) {
            if (!n.isSps) continue
            out.write(annexB, copied, n.start - copied)
            out.write(cropSps(mime, unescape(annexB, n.start, n.end), r))
            copied = n.end
        }
        out.write(annexB, copied, annexB.size - copied)
        return out.toByteArray()
    }

    private class Nal(val start: Int, val end: Int, val isSps: Boolean)

    private fun headerNals(mime: String, b: ByteArray, size: Int) = scan(mime, size) { b[it] }

    /** NAL units up to the first one with picture data (sequence headers always come before it). */
    private fun scan(mime: String, size: Int, at: (Int) -> Byte): List<Nal> {
        val out = ArrayList<Nal>()
        var start = -1
        var sps = false
        var i = 0
        while (i + 2 < size) {
            if (at(i + 2) > 1) { i += 3; continue }
            if (at(i).toInt() != 0 || at(i + 1).toInt() != 0 || at(i + 2).toInt() != 1) { i++; continue }
            if (start >= 0) out += Nal(start, trimZeros(start, i, at), sps)
            start = i + 3
            if (start >= size) return out
            val head = at(start).toInt() and 0xff
            if (mime == HEVC) {
                val type = (head shr 1) and 63
                if (type < 32) return out
                // only the base layer; layer id is 6 bits across the two header bytes
                val layer = if (start + 1 < size) ((head and 1) shl 5) or ((at(start + 1).toInt() and 0xff) shr 3) else 0
                sps = type == 33 && layer == 0
            } else {
                val type = head and 31
                if (type in 1..5) return out
                sps = type == 7
            }
            i = start
        }
        if (start >= 0) out += Nal(start, trimZeros(start, size, at), sps)
        return out
    }

    private fun trimZeros(start: Int, end: Int, at: (Int) -> Byte): Int {
        var e = end
        while (e > start && at(e - 1).toInt() == 0) e--
        return e
    }

    internal fun unescape(b: ByteArray, start: Int, end: Int): ByteArray {
        val out = ByteArray(end - start)
        var n = 0
        var zeros = 0
        for (i in start until end) {
            val v = b[i].toInt()
            if (zeros >= 2 && v == 3) { zeros = 0; continue }
            out[n++] = b[i]
            zeros = if (v == 0) zeros + 1 else 0
        }
        return out.copyOf(n)
    }

    internal fun escape(b: ByteArray): ByteArray {
        val out = ByteArray(b.size + b.size / 2 + 4)
        var n = 0
        var zeros = 0
        for (x in b) {
            val v = x.toInt() and 0xff
            if (zeros >= 2 && v <= 3) { out[n++] = 3; zeros = 0 }
            out[n++] = x
            zeros = if (v == 0) zeros + 1 else 0
        }
        if (zeros > 0) out[n++] = 3        // a unit must not end in zero
        return out.copyOf(n)
    }

    /** What is needed from an SPS: picture size, cropping window, and where the window is stored. */
    private class Sps(
        val codedW: Int, val codedH: Int, val unitX: Int, val unitY: Int,
        val flagPos: Int, val restPos: Int,
        val left: Int, val right: Int, val top: Int, val bottom: Int,
    ) {
        val outW get() = codedW - left - right
        val outH get() = codedH - top - bottom
    }

    private fun cropSps(mime: String, nal: ByteArray, r: PxRect): ByteArray {
        val s = parse(mime, nal)
        // the new window is relative to what the stream shows now
        val left = s.left + r.x
        val top = s.top + r.y
        val right = s.codedW - left - r.w
        val bottom = s.codedH - top - r.h
        require(r.x >= 0 && r.y >= 0 && r.w > 0 && r.h > 0 && right >= s.right && bottom >= s.bottom) {
            "A kivágás kilóg a képből."
        }
        require(left % s.unitX == 0 && right % s.unitX == 0 && top % s.unitY == 0 && bottom % s.unitY == 0) {
            "Ennél a videónál ez a kivágás nem lehetséges újrakódolás nélkül."
        }
        val w = BitWriter()
        val rd = BitReader(nal)
        repeat(s.flagPos) { w.bit(rd.bit()) }
        w.bit(1)
        w.ue(left / s.unitX)
        w.ue(right / s.unitX)
        w.ue(top / s.unitY)
        w.ue(bottom / s.unitY)
        // the rest, up to and including the stop bit
        var last = nal.size * 8 - 1
        while (last > s.restPos && (nal[last shr 3].toInt() shr (7 - (last and 7))) and 1 == 0) last--
        rd.pos = s.restPos
        while (rd.pos <= last) w.bit(rd.bit())
        return escape(w.bytes())
    }

    private fun parse(mime: String, nal: ByteArray) = if (mime == HEVC) parseHevc(nal) else parseAvc(nal)

    /** Reads the SPS part only higher profiles have. Returns chroma_format_idc, -1 for separate planes. */
    internal fun avcChroma(r: BitReader, profile: Int): Int {
        var chroma = 1
        var separate = false
        if (profile in intArrayOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)) {
            chroma = r.ue()
            if (chroma == 3) separate = r.bit() == 1
            r.ue(); r.ue(); r.skip(1)               // bit depths, transform bypass
            if (r.bit() == 1) {                     // scaling lists
                for (i in 0 until (if (chroma != 3) 8 else 12)) {
                    if (r.bit() == 0) continue
                    var lastScale = 8
                    var next = 8
                    for (j in 0 until (if (i < 6) 16 else 64)) {
                        if (next != 0) next = (lastScale + r.se() + 256) and 255
                        if (next != 0) lastScale = next
                    }
                }
            }
        }
        return if (separate) -1 else chroma
    }

    private fun parseAvc(nal: ByteArray): Sps {
        val r = BitReader(nal)
        r.skip(8)
        val profile = r.u(8)
        r.skip(16)                                  // constraint flags, level
        r.ue()                                      // sps id
        val c = avcChroma(r, profile)
        val separate = c < 0
        val chroma = if (separate) 3 else c
        r.ue()                                      // log2_max_frame_num
        when (r.ue()) {                             // picture order count type
            0 -> r.ue()
            1 -> {
                r.skip(1); r.se(); r.se()
                repeat(r.ue()) { r.se() }
            }
        }
        r.ue(); r.skip(1)                           // reference frames, gaps allowed
        val mbW = r.ue() + 1
        val mapH = r.ue() + 1
        val frameOnly = r.bit()
        if (frameOnly == 0) r.skip(1)
        r.skip(1)                                   // direct_8x8_inference
        val planar = chroma == 0 || separate
        return window(
            r, mbW * 16, mapH * 16 * (2 - frameOnly),
            if (!planar && chroma != 3) 2 else 1,
            (if (!planar && chroma == 1) 2 else 1) * (2 - frameOnly),
        )
    }

    private fun parseHevc(nal: ByteArray): Sps {
        val r = BitReader(nal)
        r.skip(16 + 4)
        val subLayers = r.u(3)
        r.skip(1)
        r.skip(96)                                  // general profile, tier, level
        if (subLayers > 0) {
            val present = IntArray(subLayers) { r.u(2) }
            r.skip(2 * (8 - subLayers))
            for (p in present) r.skip((if (p and 2 != 0) 88 else 0) + (if (p and 1 != 0) 8 else 0))
        }
        r.ue()                                      // sps id
        val chroma = r.ue()
        val separate = chroma == 3 && r.bit() == 1
        val w = r.ue()
        val h = r.ue()
        val planar = chroma == 0 || separate
        return window(r, w, h, if (!planar && chroma != 3) 2 else 1, if (!planar && chroma == 1) 2 else 1)
    }

    private fun window(r: BitReader, w: Int, h: Int, ux: Int, uy: Int): Sps {
        val flagPos = r.pos
        val c = IntArray(4)
        if (r.bit() == 1) for (i in 0..3) c[i] = r.ue()
        return Sps(w, h, ux, uy, flagPos, r.pos, c[0] * ux, c[1] * ux, c[2] * uy, c[3] * uy)
    }

    internal class BitReader(private val b: ByteArray) {
        var pos = 0
        fun bit(): Int {
            require(pos < b.size * 8) { "Hibás videófejléc." }
            val v = (b[pos shr 3].toInt() shr (7 - (pos and 7))) and 1
            pos++
            return v
        }
        fun skip(n: Int) { pos += n }
        fun u(n: Int): Int { var v = 0; repeat(n) { v = (v shl 1) or bit() }; return v }
        fun ue(): Int {
            var zeros = 0
            while (bit() == 0) require(++zeros < 31) { "Hibás videófejléc." }
            return (1 shl zeros) - 1 + u(zeros)
        }
        fun se(): Int { val k = ue(); return if (k and 1 == 1) (k + 1) / 2 else -(k / 2) }
    }

    internal class BitWriter {
        private val out = ByteArrayOutputStream()
        private var cur = 0
        private var n = 0
        fun bit(v: Int) {
            cur = (cur shl 1) or v
            if (++n == 8) { out.write(cur); cur = 0; n = 0 }
        }
        val partial get() = n != 0
        fun u(v: Int, bits: Int) { for (i in bits - 1 downTo 0) bit((v shr i) and 1) }
        /** Whole bytes of [b] from [from] on; only on a byte boundary. */
        fun raw(b: ByteArray, from: Int) { check(n == 0); out.write(b, from, b.size - from) }
        fun ue(v: Int) {
            val x = v + 1
            val len = 32 - Integer.numberOfLeadingZeros(x)
            repeat(len - 1) { bit(0) }
            for (i in len - 1 downTo 0) bit((x shr i) and 1)
        }
        fun bytes(): ByteArray { while (n != 0) bit(0); return out.toByteArray() }
    }
}
