package com.illrock.driveplayer.tags

/** MPEG audio frame header → duration (Xing/Info/VBRI aware, CBR fallback). */
internal object Mp3 {
    private val V1L1 = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
    private val V1L2 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
    private val V1L3 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val V2L1 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256)
    private val V2L23 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    /** [b] starts at the first byte after the ID3v2 tag; [audioBytes] = bytes of audio data. */
    fun parse(b: ByteArray, audioBytes: Long, out: TagInfo) {
        var i = 0
        while (i + 4 <= b.size) {
            if (b.u8(i) == 0xFF && (b.u8(i + 1) and 0xE0) == 0xE0 && parseAt(b, i, audioBytes, out)) return
            i++
        }
    }

    private fun parseAt(b: ByteArray, i: Int, audioBytes: Long, out: TagInfo): Boolean {
        val h1 = b.u8(i + 1); val h2 = b.u8(i + 2); val h3 = b.u8(i + 3)
        val version = (h1 shr 3) and 3 // 0=2.5, 2=2, 3=1
        val layer = (h1 shr 1) and 3   // 1=III, 2=II, 3=I
        val brIdx = (h2 shr 4) and 15
        val srIdx = (h2 shr 2) and 3
        if (version == 1 || layer == 0 || brIdx == 0 || brIdx == 15 || srIdx == 3) return false
        val v1 = version == 3
        val baseRate = intArrayOf(44100, 48000, 32000)[srIdx]
        val sampleRate = when (version) { 3 -> baseRate; 2 -> baseRate / 2; else -> baseRate / 4 }
        val bitrate = when {
            v1 && layer == 3 -> V1L1; v1 && layer == 2 -> V1L2; v1 -> V1L3
            layer == 3 -> V2L1; else -> V2L23
        }[brIdx]
        val samplesPerFrame = when (layer) { 3 -> 384; 2 -> 1152; else -> if (v1) 1152 else 576 }
        val mono = ((h3 shr 6) and 3) == 3
        out.sampleRate = sampleRate

        // Xing/Info (VBR) header inside the first frame.
        val xingOff = i + 4 + if (v1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
        if (xingOff + 12 <= b.size) {
            val tag = b.ascii(xingOff, 4)
            if ((tag == "Xing" || tag == "Info") && (b.u32be(xingOff + 4) and 1L) != 0L) {
                val frames = b.u32be(xingOff + 8)
                if (frames > 0) {
                    out.durationMs = frames * samplesPerFrame * 1000L / sampleRate
                    out.bitrateKbps = if (out.durationMs!! > 0) (audioBytes * 8 / out.durationMs!!).toInt() else bitrate
                    return true
                }
            }
        }
        val vbriOff = i + 4 + 32
        if (vbriOff + 18 <= b.size && b.ascii(vbriOff, 4) == "VBRI") {
            val frames = b.u32be(vbriOff + 14)
            if (frames > 0) {
                out.durationMs = frames * samplesPerFrame * 1000L / sampleRate
                out.bitrateKbps = (audioBytes * 8 / out.durationMs!!.coerceAtLeast(1)).toInt()
                return true
            }
        }
        out.bitrateKbps = bitrate
        if (audioBytes > 0) out.durationMs = audioBytes * 8 / bitrate // kbps → ms
        return true
    }
}
