package hu.videovago

import hu.videovago.LosslessCrop.BitReader
import hu.videovago.LosslessCrop.BitWriter
import java.io.ByteArrayOutputStream

/**
 * Lets an H.264 cut start at an "open" keyframe.
 *
 * Many encoders write only the very first keyframe as an IDR picture; the later ones are plain
 * I pictures that may be preceded by pictures needing older frames. Some decoders show nothing
 * until they meet an IDR picture, so a cut starting at an open keyframe stays blank until the
 * next one, or to the end. Here the first picture of the cut gets an IDR header, and the picture
 * numbers that follow are shifted to match, up to the next real IDR picture. Only headers
 * change: the coded picture data is copied as it is.
 *
 * Plain Kotlin on purpose (no Android classes), so it can be tested on any JVM.
 */
class AvcStart {
    class Unsupported(why: String) : Exception(why)

    private val spsById = HashMap<Int, Sps>()
    private val ppsById = HashMap<Int, Pps>()

    /** Between a converted keyframe and the next real IDR picture. */
    var active = false
        private set

    /** A reference picture was left out, so the picture numbers have a hole: see [allowGaps]. */
    var gap = false
        private set

    private var frameNumShift = 0
    private var orderShift = 0
    private var prevRef = 0         // frame number of the previous reference picture, shifted
    private var prevRefCount = 0    // the same, without wrapping around
    private var ids = 0

    /** Takes note of the parameter sets in a codec config or sample. */
    fun headers(annexB: ByteArray) {
        for (n in nals(annexB, headersOnly = true)) learn(annexB, n)
    }

    private fun learn(b: ByteArray, n: Nal) {
        if (n.type == 7) Sps(LosslessCrop.unescape(b, n.start, n.end)).let { spsById[it.id] = it }
        if (n.type == 8) Pps(LosslessCrop.unescape(b, n.start, n.end)).let { ppsById[it.id] = it }
    }

    /**
     * Returns the sample to write in place of [sample] (one access unit, Annex B, decoding order).
     * With [start] it is a keyframe no later picture looks behind; an open one is converted.
     */
    fun convert(sample: ByteArray, start: Boolean): ByteArray {
        val list = nals(sample, headersOnly = false)
        for (n in list) learn(sample, n)
        val pictures = list.filter { it.type in 1..5 }
        if (pictures.isEmpty()) return sample
        if (pictures.any { it.type in 2..4 }) throw Unsupported("data partitioning")
        if (pictures[0].type == 5) {
            active = false
            return sample
        }
        if (!start && !active) return sample

        val out = ByteArrayOutputStream(sample.size + 64)
        var copied = 0
        var firstField: Boolean? = null     // parity of the picture being converted
        var ends = false
        var fn = -1
        var bottom = false
        var count = 0
        for (n in pictures) {
            val s = Slice(sample, n)
            val max = 1 shl s.sps.frameNumBits
            if (start && firstField == null) {
                if (!s.intra || s.refIdc == 0) throw Unsupported("keyframe is not an I picture")
                if (!s.sps.uniformOrder) throw Unsupported("picture order")
                frameNumShift = s.frameNum
                orderShift = s.order + minOf(0, s.orderDelta)
                prevRef = 0
                prevRefCount = 0
                active = true
                firstField = s.bottom
                ids++
            }
            val idr = start && s.bottom == firstField
            if (idr && !s.intra) throw Unsupported("keyframe is not an I picture")
            val now = Math.floorMod(s.frameNum - frameNumShift, max)
            if (now != fn || s.bottom != bottom) {      // first slice of a picture
                val step = Math.floorMod(now - prevRef, max)
                if (step > 1) gap = true
                count = prevRefCount + step
                fn = now
                bottom = s.bottom
                if (s.refIdc != 0) {
                    prevRef = now
                    prevRefCount = count
                }
            }
            if (s.marks.any { it[0] == 5 }) ends = true
            out.write(sample, copied, n.start - copied)
            s.write(out, now, Math.floorMod(s.order - orderShift, 1 shl s.sps.orderBits), idr, count)
            copied = n.end
        }
        out.write(sample, copied, sample.size - copied)
        if (ends) active = false            // this picture restarts the numbering itself
        return out.toByteArray()
    }

    private class Nal(val start: Int, val end: Int, val type: Int)

    private class Sps(nal: ByteArray) {
        val id: Int
        val chroma: Int             // ChromaArrayType
        val separate: Boolean
        val frameNumBits: Int
        val orderType: Int
        var orderBits = 1
        var deltaAlwaysZero = false
        var uniformOrder = true
        val gapsPos: Int
        val frameOnly: Boolean

        init {
            val r = BitReader(nal)
            r.skip(8)
            val profile = r.u(8)
            r.skip(16)
            id = r.ue()
            val c = LosslessCrop.avcChroma(r, profile)
            separate = c < 0
            chroma = maxOf(c, 0)
            frameNumBits = r.ue() + 4
            orderType = r.ue()
            when (orderType) {
                0 -> orderBits = r.ue() + 4
                1 -> {
                    deltaAlwaysZero = r.bit() == 1
                    r.se(); r.se()
                    uniformOrder = List(r.ue()) { r.se() }.toSet().size <= 1
                }
            }
            r.ue()
            gapsPos = r.pos
            r.skip(1)
            r.ue(); r.ue()
            frameOnly = r.bit() == 1
        }
    }

    private class Pps(nal: ByteArray) {
        val id: Int
        val sps: Int
        val cabac: Boolean
        val orderInFrame: Boolean
        val groups: Int
        var refs0 = 0
        var refs1 = 0
        var weighted = false
        var weightedB = 0
        var deblocking = false
        var redundant = false

        init {
            val r = BitReader(nal)
            r.skip(8)
            id = r.ue()
            sps = r.ue()
            cabac = r.bit() == 1
            orderInFrame = r.bit() == 1
            groups = r.ue()
            if (groups == 0) {
                refs0 = r.ue() + 1
                refs1 = r.ue() + 1
                weighted = r.bit() == 1
                weightedB = r.u(2)
                r.se(); r.se(); r.se()
                deblocking = r.bit() == 1
                r.skip(1)
                redundant = r.bit() == 1
            }
        }
    }

    /** A slice header, and what is needed to write it back with other numbers. */
    private inner class Slice(private val src: ByteArray, private val nal: Nal) {
        private var cut = 0                 // where the part that isn't unpacked begins
        private var b = ByteArray(0)
        lateinit var sps: Sps
        private lateinit var pps: Pps
        val refIdc = (src[nal.start].toInt() shr 5) and 3
        var intra = false
        var frameNum = 0
        var bottom = false
        private var field = false
        var order = 0
        var orderDelta = 0
        val marks = ArrayList<IntArray>()
        private var frameNumPos = 0
        private var idPos = 0
        private var orderPos = -1
        private var marksPos = 0
        private var marksEnd = 0
        private var end = 0

        init {
            // the header is short: unpack only the beginning, all of it if that wasn't enough
            cut = minOf(nal.end, nal.start + 600)
            while (cut < nal.end && src[cut - 1].toInt() == 0) cut++
            b = LosslessCrop.unescape(src, nal.start, cut)
            try {
                parse()
                if (end > b.size * 8 - 8 && cut < nal.end) throw IllegalArgumentException()
            } catch (e: IllegalArgumentException) {
                all()
                parse()
            }
        }

        private fun all() {
            cut = nal.end
            b = LosslessCrop.unescape(src, nal.start, cut)
        }

        private fun parse() {
            marks.clear()
            val r = BitReader(b)
            r.skip(8)
            r.ue()                                          // first macroblock
            val type = r.ue() % 5                           // P B I SP SI
            if (type > 2) throw Unsupported("switching slices")
            intra = type == 2
            val p = type == 0
            val bi = type == 1
            pps = ppsById[r.ue()] ?: throw Unsupported("missing parameter set")
            sps = spsById[pps.sps] ?: throw Unsupported("missing parameter set")
            if (pps.groups != 0) throw Unsupported("slice groups")
            if (sps.separate) r.skip(2)
            frameNumPos = r.pos
            frameNum = r.u(sps.frameNumBits)
            field = !sps.frameOnly && r.bit() == 1
            bottom = field && r.bit() == 1
            idPos = r.pos
            if (sps.orderType == 0) {
                orderPos = r.pos
                order = r.u(sps.orderBits)
                if (pps.orderInFrame && !field) orderDelta = r.se()
            } else if (sps.orderType == 1 && !sps.deltaAlwaysZero) {
                r.se()
                if (pps.orderInFrame && !field) r.se()
            }
            if (pps.redundant && r.ue() != 0) throw Unsupported("redundant pictures")
            if (bi) r.skip(1)
            var refs0 = pps.refs0
            var refs1 = pps.refs1
            if (!intra && r.bit() == 1) {
                refs0 = r.ue() + 1
                if (bi) refs1 = r.ue() + 1
            }
            if (!intra) repeat(if (bi) 2 else 1) {          // reference list changes
                if (r.bit() == 1) while (true) {
                    val op = r.ue()
                    if (op == 3) break
                    require(op < 3)
                    r.ue()
                }
            }
            if (pps.weighted && p || pps.weightedB == 1 && bi) {
                val color = sps.chroma != 0
                r.ue()
                if (color) r.ue()
                repeat(refs0 + if (bi) refs1 else 0) {
                    if (r.bit() == 1) { r.se(); r.se() }
                    if (color && r.bit() == 1) repeat(4) { r.se() }
                }
            }
            marksPos = r.pos
            if (refIdc != 0 && r.bit() == 1) while (true) {
                val op = r.ue()
                if (op == 0) break
                require(op <= 6)
                marks += when (op) {
                    3 -> intArrayOf(op, r.ue(), r.ue())
                    5 -> intArrayOf(op)
                    else -> intArrayOf(op, r.ue())
                }
            }
            marksEnd = r.pos
            if (pps.cabac && !intra) r.ue()
            r.se()
            if (pps.deblocking && r.ue() != 1) { r.se(); r.se() }
            end = r.pos
        }

        /** [count] is the picture's number since the converted keyframe, without wrapping. */
        fun write(out: ByteArrayOutputStream, frameNum: Int, order: Int, idr: Boolean, count: Int) {
            // forget orders to drop pictures from before the cut: they aren't there
            val current = if (field) 2 * count + 1 else count
            val keep = marks.filter { !((it[0] == 1 || it[0] == 3) && current - (it[1] + 1) < 0) }
            val sameLength = !idr && keep.size == marks.size
            if (!sameLength && !pps.cabac && cut < nal.end) all()      // everything behind moves by some bits

            val w = BitWriter()
            val r = BitReader(b)
            fun copy(to: Int) { while (r.pos < to) w.bit(r.bit()) }
            if (idr) {
                w.u(b[0].toInt() and 0xe0 or 5, 8)
                r.pos = 8
            }
            copy(frameNumPos)
            w.u(frameNum, sps.frameNumBits)
            r.pos += sps.frameNumBits
            copy(idPos)
            if (idr) w.ue(ids and 1)
            if (orderPos >= 0) {
                w.u(order, sps.orderBits)
                r.pos += sps.orderBits
            }
            copy(marksPos)
            if (idr) {
                w.u(0, 2)                       // show earlier pictures, no long-term use
            } else if (refIdc != 0) {
                w.bit(r.bit())
                if (marks.isNotEmpty() || r.pos < marksEnd) {
                    for (m in keep) for (v in m) w.ue(v)
                    w.ue(0)
                }
            }
            r.pos = marksEnd
            copy(end)
            if (pps.cabac) {
                // the data starts on a byte boundary
                r.pos = (r.pos + 7) and 7.inv()
                while (w.partial) w.bit(1)
                w.raw(b, r.pos shr 3)
            } else if (sameLength) {
                copy(b.size * 8)
            } else {
                var last = b.size * 8 - 1
                while ((b[last shr 3].toInt() shr (7 - (last and 7))) and 1 == 0) last--
                copy(last + 1)
            }
            val packed = LosslessCrop.escape(w.bytes())
            out.write(packed, 0, packed.size)
            out.write(src, cut, nal.end - cut)
        }
    }

    companion object {
        /** Whether the sample's picture is an IDR picture; null if there is none. */
        fun isIdr(sample: ByteArray): Boolean? = nals(sample, false).firstOrNull { it.type in 1..5 }?.let { it.type == 5 }

        /** NAL types of a sample, for reports. */
        fun types(sample: ByteArray): List<Int> = nals(sample, false).map { it.type }

        /** Tells decoders in the sequence headers that picture numbers may have holes. */
        fun allowGaps(annexB: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(annexB.size + 4)
            var copied = 0
            for (n in nals(annexB, headersOnly = true)) {
                if (n.type != 7) continue
                val b = LosslessCrop.unescape(annexB, n.start, n.end)
                val at = Sps(b).gapsPos
                b[at shr 3] = (b[at shr 3].toInt() or (0x80 shr (at and 7))).toByte()
                out.write(annexB, copied, n.start - copied)
                val packed = LosslessCrop.escape(b)
                out.write(packed, 0, packed.size)
                copied = n.end
            }
            out.write(annexB, copied, annexB.size - copied)
            return out.toByteArray()
        }

        private fun nals(b: ByteArray, headersOnly: Boolean): List<Nal> {
            val out = ArrayList<Nal>()
            var start = -1
            fun close(end: Int) {
                if (start < 0 || start >= b.size) return
                var e = end
                while (e > start + 1 && b[e - 1].toInt() == 0) e--
                out += Nal(start, e, b[start].toInt() and 31)
            }
            var i = 0
            while (i + 2 < b.size) {
                val c = b[i + 2].toInt()
                if (c != 0 && c != 1) { i += 3; continue }
                if (c == 1 && b[i].toInt() == 0 && b[i + 1].toInt() == 0) {
                    close(i)
                    start = i + 3
                    if (headersOnly && start < b.size && b[start].toInt() and 31 in 1..5) return out
                    i += 3
                } else {
                    i++
                }
            }
            close(b.size)
            return out
        }
    }
}
