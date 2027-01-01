package hu.videovago

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Encodes one part to the size, codec and rotation of the parts that are copied. Only used where
 * copying is impossible. The picture is turned and fitted with black bars, never stretched.
 */
class VideoReencoder(
    private val ctx: Context,
    private val part: Part,
    private val target: JoinPlan.Format,
    private val out: File,
    private val cancelled: () -> Boolean,
    private val progress: (Long) -> Unit,
) {
    fun run() {
        val info = part.clip.info
        var ex = MediaExtractor()
        var dec: MediaCodec? = null
        var enc: MediaCodec? = null
        var gl: Renderer? = null
        var muxer: MediaMuxer? = null
        var muxing = false
        try {
            ex.setDataSource(ctx, part.clip.uri, null)
            ex.selectTrack(info.videoTrack)
            val inFmt = ex.getTrackFormat(info.videoTrack)
            // the renderer turns the picture; the decoder must not do it as well
            if (inFmt.containsKey(MediaFormat.KEY_ROTATION)) inFmt.removeKey(MediaFormat.KEY_ROTATION)

            val e = MediaCodec.createEncoderByType(target.mime)
            enc = e
            val fps = info.fps.coerceIn(1.0, 240.0)
            val caps = e.codecInfo.getCapabilitiesForType(target.mime).videoCapabilities
            val wanted = target.w.toDouble() * target.h * max(fps, 24.0) * (if (target.mime == LosslessCrop.HEVC) 0.17 else 0.25)
            val outFmt = MediaFormat.createVideoFormat(target.mime, target.w, target.h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, caps.bitrateRange.clamp(min(wanted, 160e6).toInt()))
                setInteger(MediaFormat.KEY_FRAME_RATE, Math.round(fps).toInt())
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            try {
                e.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (x: Exception) {
                throw IOException("Ez a telefon nem tud ${target.w}×${target.h} méretű videót kódolni ehhez az összefűzéshez.")
            }
            val turn = (part.clip.totalRotation - target.rotation + 360) % 360
            val r = Renderer(e.createInputSurface(), info.width, info.height, target.w, target.h, turn)
            gl = r
            e.start()
            val d = MediaCodec.createDecoderByType(info.videoMime)
            dec = d
            val open = if (info.videoMime != LosslessCrop.AVC) OpenStarts.NONE
            else OpenStarts.forCuts(ctx, part.clip.uri, info.videoTrack, listOf(part.startUs), info.keyframes)
            val avc = open.converter(LosslessCutter.configOf(inFmt))
            if (open.gaps) OpenStarts.allowGaps(inFmt)
            d.configure(inFmt, r.input, null, 0)
            d.start()

            val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            var track = -1
            val bi = MediaCodec.BufferInfo()
            ex = Seek.video(ctx, part.clip.uri, info.videoTrack, ex, part.startUs, info.keyframes)
            var fed = false
            var decoded = false
            var finished = false
            var firstPts = -1L
            var lastWork = System.nanoTime()
            while (!finished) {
                if (cancelled()) throw LosslessCutter.Cancelled()
                if (System.nanoTime() - lastWork > 20_000_000_000L) throw IOException("A videó átalakítása elakadt.")
                if (!fed) {
                    // pictures shown before the first keyframe can't be decoded
                    if (avc != null) while (ex.sampleTime >= 0 && ex.sampleTime < open.times.first()) ex.advance()
                    val i = d.dequeueInputBuffer(2_000)
                    if (i >= 0) {
                        val buf = d.getInputBuffer(i)!!
                        var n = ex.readSampleData(buf, 0)
                        val start = ex.sampleTime in open.times
                        if (n > 0 && avc != null && (start || avc.active)) {
                            val bytes = ByteArray(n)
                            buf.position(0)
                            buf.get(bytes)
                            val full = avc.convert(bytes, start)
                            buf.clear()
                            buf.put(full)
                            n = full.size
                        }
                        if (n < 0) {
                            d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            d.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                if (!decoded) {
                    val o = d.dequeueOutputBuffer(bi, 2_000)
                    if (o >= 0) {
                        lastWork = System.nanoTime()
                        val t = bi.presentationTimeUs
                        val eos = bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val show = bi.size > 0 && t >= part.startUs - 500 && t < part.endUs
                        d.releaseOutputBuffer(o, show)
                        if (show) {
                            if (firstPts < 0) firstPts = t
                            r.draw((t - firstPts) * 1000)
                            progress(t - part.startUs)
                        }
                        if (eos || t >= part.endUs) {
                            decoded = true
                            fed = true
                            if (firstPts < 0) throw IOException("A videó egyik része nem dekódolható.")
                            e.signalEndOfInputStream()
                        }
                    }
                }
                while (true) {
                    val o = e.dequeueOutputBuffer(bi, if (decoded) 5_000 else 0)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = m.addTrack(e.outputFormat)
                        m.start()
                        muxing = true
                        continue
                    }
                    if (o < 0) break
                    lastWork = System.nanoTime()
                    if (bi.size > 0 && bi.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        m.writeSampleData(track, e.getOutputBuffer(o)!!, bi)
                    }
                    val eos = bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    e.releaseOutputBuffer(o, false)
                    if (eos) { finished = true; break }
                }
            }
            muxing = false
            m.stop()
        } finally {
            if (muxing) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { dec?.release() }
            runCatching { enc?.release() }
            runCatching { gl?.release() }
            ex.release()
        }
    }

    /** Draws decoder output onto the encoder's surface. All calls on the thread that made it. */
    private class Renderer(private val output: Surface, sw: Int, sh: Int, private val tw: Int, private val th: Int, turnCw: Int) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val context: android.opengl.EGLContext
        private val eglSurface: android.opengl.EGLSurface
        private val program: Int
        private val texture: SurfaceTexture
        val input: Surface
        private val waiter = HandlerThread("frames").apply { start() }
        private val lock = Object()
        private var available = false
        private val matrix = FloatArray(16)
        private val positions: FloatBuffer
        private val coords: FloatBuffer

        init {
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL" }
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            EGL14.eglChooseConfig(
                display,
                intArrayOf(
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE,
                ),
                0, configs, 0, 1, count, 0,
            )
            check(count[0] > 0) { "EGL config" }
            context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "EGL surface" }

            program = GLES20.glCreateProgram()
            for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, code)
                GLES20.glCompileShader(s)
                GLES20.glAttachShader(program, s)
            }
            GLES20.glLinkProgram(program)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
            check(ok[0] == 1) { GLES20.glGetProgramInfoLog(program) }

            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0])
            for ((k, v) in listOf(
                GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
            )) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
            texture = SurfaceTexture(tex[0])
            texture.setOnFrameAvailableListener(
                { synchronized(lock) { available = true; lock.notifyAll() } }, Handler(waiter.looper),
            )
            input = Surface(texture)

            // corners in source pixels around the centre, y down, turned clockwise, then fitted
            val turned = turnCw % 180 != 0
            val scale = min(tw.toFloat() / (if (turned) sh else sw), th.toFloat() / (if (turned) sw else sh))
            val pos = FloatArray(8)
            val uv = FloatArray(8)
            var n = 0
            for (v in 0..1) for (u in 0..1) {
                val x = (u - 0.5f) * sw
                val y = (v - 0.5f) * sh
                val (rx, ry) = when (turnCw) {
                    90 -> -y to x
                    180 -> -x to -y
                    270 -> y to -x
                    else -> x to y
                }
                pos[n] = 2 * rx * scale / tw
                pos[n + 1] = -2 * ry * scale / th
                uv[n] = u.toFloat()
                uv[n + 1] = 1f - v
                n += 2
            }
            positions = buffer(pos)
            coords = buffer(uv)
        }

        private fun buffer(a: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

        fun draw(ptsNs: Long) {
            synchronized(lock) {
                val until = System.currentTimeMillis() + 5_000
                while (!available) {
                    val left = until - System.currentTimeMillis()
                    if (left <= 0) throw IOException("A dekóder nem adott képet.")
                    lock.wait(left)
                }
                available = false
            }
            texture.updateTexImage()
            texture.getTransformMatrix(matrix)
            GLES20.glViewport(0, 0, tw, th)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, matrix, 0)
            for ((name, b) in listOf("p" to positions, "t" to coords)) {
                val a = GLES20.glGetAttribLocation(program, name)
                GLES20.glEnableVertexAttribArray(a)
                GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 0, b)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs)
            check(EGL14.eglSwapBuffers(display, eglSurface)) { "EGL swap" }
        }

        fun release() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, eglSurface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            input.release()
            texture.release()
            output.release()
            waiter.quitSafely()
        }

        private companion object {
            const val VERTEX = "uniform mat4 m; attribute vec4 p; attribute vec4 t; varying vec2 c;" +
                "void main() { gl_Position = p; c = (m * vec4(t.xy, 0.0, 1.0)).xy; }"
            const val FRAGMENT = "#extension GL_OES_EGL_image_external : require\n" +
                "precision mediump float; varying highp vec2 c; uniform samplerExternalOES s;" +
                "void main() { gl_FragColor = texture2D(s, c); }"
        }
    }
}

/** Converts the sound of a part (or silence, if it has none) to AAC with the given rate and channels. */
class AudioReencoder(
    private val ctx: Context,
    private val part: Part,
    private val rate: Int,
    private val channels: Int,
    private val out: File,
    private val cancelled: () -> Boolean,
) {
    fun run() {
        val source = if (part.clip.info.audioTrack >= 0) PcmSource() else null
        var enc: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxing = false
        try {
            val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            enc = e
            e.configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 96_000 * channels)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            e.start()
            val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            var track = -1
            val bi = MediaCodec.BufferInfo()
            val total = part.lengthUs * rate / 1_000_000    // frames; the sound is exactly as long as the part
            var done = 0L
            var fed = false
            var finished = false
            while (!finished) {
                if (cancelled()) throw LosslessCutter.Cancelled()
                if (!fed) {
                    val i = e.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val b = e.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                        b.clear()
                        val n = min(total - done, min(1024, b.capacity() / 2 / channels).toLong()).toInt()
                        val pts = done * 1_000_000 / rate
                        if (n <= 0) {
                            e.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            repeat(n) {
                                val t = (done + it).toDouble() / rate
                                for (c in 0 until channels) b.putShort(source?.sample(t, c, channels) ?: 0)
                            }
                            e.queueInputBuffer(i, 0, n * channels * 2, pts, 0)
                            done += n
                        }
                    }
                }
                val o = e.dequeueOutputBuffer(bi, if (fed) 5_000 else 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = m.addTrack(e.outputFormat)
                    m.start()
                    muxing = true
                } else if (o >= 0) {
                    if (bi.size > 0 && bi.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        m.writeSampleData(track, e.getOutputBuffer(o)!!, bi)
                    }
                    if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finished = true
                    e.releaseOutputBuffer(o, false)
                }
            }
            muxing = false
            m.stop()
        } finally {
            if (muxing) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { enc?.release() }
            source?.release()
        }
    }

    /** Decodes forward and answers "what is the sound at t seconds after the part's start". */
    private inner class PcmSource {
        private var ex = MediaExtractor()
        private val dec: MediaCodec
        private val bi = MediaCodec.BufferInfo()
        private var fed = false
        private var ended = false
        private var srcRate = part.clip.info.audioRate
        private var srcCh = max(1, part.clip.info.audioChannels)
        private var float = false
        private var chunk = FloatArray(0)       // current decoded block, interleaved
        private var chunkStart = 0.0            // seconds from the part's start
        private var last = FloatArray(srcCh)    // final frame of the previous block, for interpolation

        init {
            ex.setDataSource(ctx, part.clip.uri, null)
            ex.selectTrack(part.clip.info.audioTrack)
            val f = ex.getTrackFormat(part.clip.info.audioTrack)
            ex = Seek.audio(ctx, part.clip.uri, part.clip.info.audioTrack, ex, part.startUs)
            dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            dec.configure(f, null, null, 0)
            dec.start()
        }

        private val frames get() = chunk.size / srcCh

        /** Loads the next decoded block; false at the end. */
        private fun next(): Boolean {
            while (!ended) {
                if (cancelled()) throw LosslessCutter.Cancelled()
                if (!fed) {
                    val i = dec.dequeueInputBuffer(2_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(bi, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    srcCh = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    last = FloatArray(srcCh)
                    chunk = FloatArray(0)
                }
                if (o < 0) continue
                if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
                val size = bi.size
                if (size > 0) {
                    if (frames > 0) last = chunk.copyOfRange(chunk.size - srcCh, chunk.size)
                    val b = dec.getOutputBuffer(o)!!
                    b.position(bi.offset)
                    b.limit(bi.offset + size)
                    val s = b.slice().order(ByteOrder.nativeOrder())
                    chunk = if (float) FloatArray(size / 4) { s.getFloat(it * 4) * 32767f } else FloatArray(size / 2) { s.getShort(it * 2).toFloat() }
                    chunkStart = (bi.presentationTimeUs - part.startUs) / 1e6
                }
                dec.releaseOutputBuffer(o, false)
                if (size > 0) return true
            }
            return false
        }

        fun sample(t: Double, channel: Int, outCh: Int): Short {
            while (chunkStart + frames.toDouble() / srcRate <= t) {
                if (!next()) return 0
            }
            val p = (t - chunkStart) * srcRate
            if (p < -1) return 0                 // the sound starts later than the picture
            val i = Math.floor(p).toInt()
            val f = (p - i).toFloat()
            val v = at(i, channel, outCh) * (1 - f) + at(min(i + 1, frames - 1), channel, outCh) * f
            return v.toInt().coerceIn(-32768, 32767).toShort()
        }

        private fun at(i: Int, channel: Int, outCh: Int): Float {
            fun src(c: Int) = if (i < 0) last[c] else chunk[i * srcCh + c]
            return when {
                srcCh == 1 -> src(0)
                outCh == 1 -> (src(0) + src(1)) / 2
                srcCh == 2 -> src(channel)
                else -> (src(channel) + 0.7f * src(2)) / 1.7f      // surround: keep the centre (speech)
            }
        }

        fun release() {
            runCatching { dec.release() }
            ex.release()
        }
    }
}
