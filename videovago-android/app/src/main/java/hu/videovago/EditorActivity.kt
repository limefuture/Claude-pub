package hu.videovago

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class EditorActivity : Activity() {

    companion object {
        const val EXTRA_MULTI = "multi"
        /** List of videos to put after each other. */
        const val EXTRA_JOIN = "join"
        /** Trims a clip for the join editor: returns the range instead of saving a file. */
        const val EXTRA_PRETRIM = "pretrim"
        private const val EXTRA_IN = "in"
        private const val EXTRA_OUT = "out"
        private const val EXTRA_ROTATION = "rotation"
        private const val REQ_ADD = 2
        private const val REQ_TRIM = 3
        private const val MIN_LEN_US = 50_000L
        private const val MAX_ZOOM = 10f

        /** 0:05.52 – short time format of the editor. */
        fun t(us: Long): String {
            val cs = max(us, 0) / 10_000
            val h = cs / 360_000
            val m = (cs / 6000) % 60
            val s = (cs / 100) % 60
            val f = cs % 100
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, f)
            else String.format(Locale.US, "%d:%02d.%02d", m, s, f)
        }
    }

    // views
    private lateinit var texture: TextureView
    private lateinit var videoBox: FrameLayout
    private lateinit var overlay: PreviewOverlayView
    private lateinit var txtLoading: TextView
    private lateinit var rotBadge: TextView
    private lateinit var txtPos: TextView
    private lateinit var txtDur: TextView
    private lateinit var seek: SeekStripView
    private lateinit var strip: FilmstripView
    private lateinit var txtHeader: TextView
    private lateinit var txtStart: TextView
    private lateinit var txtEnd: TextView
    private lateinit var txtTotal: TextView
    private lateinit var editName: EditText
    private lateinit var btnPlay: ImageButton
    private lateinit var btnVolume: ImageButton
    private lateinit var btnRotate: ImageButton
    private lateinit var btnCrop: ImageButton
    private lateinit var btnClips: ImageButton
    private lateinit var btnAdd: ImageButton
    private lateinit var btnDelete: ImageButton
    private lateinit var btnAudio: ImageButton
    private lateinit var btnWave: ImageButton
    private lateinit var btnZoomIn: ImageButton
    private lateinit var btnZoomOut: ImageButton
    private lateinit var edgeButtons: List<ImageButton>

    // state
    private val ui = Handler(Looper.getMainLooper())
    private val clips = mutableListOf<Clip>()        // one, or several in join mode
    private var cur = 0                              // the clip under the playhead, loaded in the player
    private val previews = HashMap<Clip, MediaPreview>()
    private val waves = HashMap<Clip, FloatArray>()
    private var join = false
    private var pretrim = false
    private var trimming: Clip? = null               // the clip being cut in the pre-trim editor
    private var multi = true
    private var loading = false
    private var playing = false
    private var player: MediaPlayer? = null
    private var playerReady = false
    private var surface: Surface? = null
    private var posUs = 0L
    private var rotation: Int                        // of the current clip
        get() = clips.getOrNull(cur)?.rotation ?: 0
        set(v) { clips.getOrNull(cur)?.rotation = v }
    private var zoom = 1f                            // preview zoom and pan, display only
    private var panX = 0f
    private var panY = 0f
    private var cropRatio: Pair<Int, Int>? = null    // 9:16 or 16:9 frame, null when not cropping
    private var cropScale = 1f                       // 1 = as large as fits
    private var cropAnchor = 0f to 0f                // the corner that stays while another is dragged
    private var cropX = 0.5f                         // its centre, as a fraction of the finished picture
    private var cropY = 0.5f
    private var previewMuted = false
    private var keepAudio = true
    private var showWave = true
    private var separateFiles = false
    private var previewResult = true
    private var edited = false

    private var keep = Segment(0, 0)                 // trim mode
    private val removes = mutableListOf<Segment>()   // multi-cut mode, kept sorted
    private var selected = -1

    private var exporting = false
    private var cancelExport: () -> Unit = {}

    private var dur = 0L
    private var keys = LongArray(0)
    private val info get() = clips.getOrNull(cur)?.info
    private val frameUs: Long
        get() = info?.fps?.takeIf { it > 1 }?.let { (1_000_000.0 / it).toLong() } ?: 33_333L

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!playing) return
            if (playerReady && p.isPlaying) {
                val c = clips[cur]
                if (c.outUs < c.info.durationUs && p.currentPosition * 1000L >= c.outUs - frameUs / 2) {
                    clipEnded()         // cut before the end of the file
                } else {
                    posUs = playerPos(p)
                    if (previewResult) skipRemoved()
                    updatePosition()
                }
            }
            ui.postDelayed(this, 30)
        }
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_editor)
        val list = intent.getStringArrayListExtra(EXTRA_JOIN)?.map { Uri.parse(it) }
        join = list != null
        val uris = list ?: listOfNotNull(intent.data)
        if (uris.isEmpty()) { finish(); return }
        pretrim = intent.getBooleanExtra(EXTRA_PRETRIM, false)
        multi = join || intent.getBooleanExtra(EXTRA_MULTI, true)

        texture = findViewById(R.id.texture)
        videoBox = findViewById(R.id.videoBox)
        overlay = findViewById(R.id.overlay)
        txtLoading = findViewById(R.id.txtLoading)
        rotBadge = findViewById(R.id.rotBadge)
        txtPos = findViewById(R.id.txtPos)
        txtDur = findViewById(R.id.txtDur)
        seek = findViewById(R.id.seek)
        strip = findViewById(R.id.strip)
        txtHeader = findViewById(R.id.txtHeader)
        txtStart = findViewById(R.id.txtStart)
        txtEnd = findViewById(R.id.txtEnd)
        txtTotal = findViewById(R.id.txtTotal)
        editName = findViewById(R.id.editName)
        btnPlay = findViewById(R.id.btnPlay)
        btnVolume = findViewById(R.id.btnVolume)
        btnRotate = findViewById(R.id.btnRotate)
        btnCrop = findViewById(R.id.btnCrop)
        btnClips = findViewById(R.id.btnClips)
        btnAdd = findViewById(R.id.btnAdd)
        btnDelete = findViewById(R.id.btnDelete)
        btnAudio = findViewById(R.id.btnAudio)
        btnWave = findViewById(R.id.btnWave)
        btnZoomIn = findViewById(R.id.btnZoomIn)
        btnZoomOut = findViewById(R.id.btnZoomOut)
        edgeButtons = listOf(
            findViewById(R.id.btnStartPrev), findViewById(R.id.btnStartNext),
            findViewById(R.id.btnEndPrev), findViewById(R.id.btnEndNext),
        )

        txtHeader.text = if (join) "Összefűzés" else if (pretrim) "Elővágás" else if (multi) "Törölt részek" else "Megtartott rész"
        // the header is full in these modes; help is in the menu as well
        findViewById<View>(R.id.btnInfo).visibility = if (multi) View.GONE else View.VISIBLE
        btnAdd.visibility = if (multi) View.VISIBLE else View.GONE
        btnDelete.visibility = if (multi) View.VISIBLE else View.GONE
        strip.trimMode = !multi

        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                surface = Surface(st)
                player?.setSurface(surface)
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                player?.setSurface(null)
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        videoBox.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutVideo() }

        findViewById<View>(R.id.btnSetStart).setOnClickListener { braceAt(true) }
        findViewById<View>(R.id.btnSetEnd).setOnClickListener { braceAt(false) }
        findViewById<View>(R.id.btnToStart).setOnClickListener { pause(); seekTo(currentSegment()?.startUs ?: 0, true) }
        btnPlay.setOnClickListener { togglePlay() }
        btnVolume.setOnClickListener {
            previewMuted = !previewMuted
            val v = if (previewMuted) 0f else 1f
            player?.setVolume(v, v)
            btnVolume.setImageResource(if (previewMuted) R.drawable.ic_volume_off else R.drawable.ic_volume)
        }
        btnRotate.setOnClickListener { turnTo(rotation + 90) }
        btnRotate.setOnLongClickListener { turnTo(0); toast("Forgatás visszaállítva"); true }

        if (pretrim) {
            // these belong to the finished file, not to one clip
            btnAudio.visibility = View.GONE
            (editName.parent.parent as View).visibility = View.GONE
        }
        btnCrop.visibility = if (join || pretrim) View.GONE else View.VISIBLE
        btnClips.visibility = if (join) View.VISIBLE else View.GONE
        btnCrop.setOnClickListener { chooseCrop() }
        btnClips.setOnClickListener { showClips() }
        overlay.onPinch = ::pinch
        overlay.onDrag = ::dragPreview
        overlay.onReset = ::resetZoom
        overlay.onCornerGrab = ::grabCorner
        overlay.onCornerDrag = ::dragCorner

        findViewById<View>(R.id.btnInfo).setOnClickListener { showHelp() }
        btnAdd.setOnClickListener { addSegment() }
        btnDelete.setOnClickListener { deleteSelected() }
        btnAudio.setOnClickListener {
            keepAudio = !keepAudio
            toast(if (keepAudio) "A kimenetben megmarad a hang" else "A kimenet hang nélkül készül")
            refreshButtons()
        }
        btnWave.setOnClickListener { showWave = !showWave; strip.showWave = showWave; refreshButtons() }
        btnZoomIn.setOnClickListener { strip.zoomBy(2f) }
        btnZoomOut.setOnClickListener { strip.zoomBy(0.5f) }
        strip.onZoomChanged = { refreshButtons() }

        edgeButtons[0].setOnClickListener { nudge(start = true, forward = false) }
        edgeButtons[1].setOnClickListener { nudge(start = true, forward = true) }
        edgeButtons[2].setOnClickListener { nudge(start = false, forward = false) }
        edgeButtons[3].setOnClickListener { nudge(start = false, forward = true) }

        findViewById<View>(R.id.btnSettings).setOnClickListener { showSettings() }
        findViewById<View>(R.id.btnClose).setOnClickListener { confirmClose() }
        findViewById<View>(R.id.btnMore).setOnClickListener { showMenu(it) }
        findViewById<View>(R.id.btnExport).setOnClickListener { startExport() }

        seek.onSeek = { t, done -> pause(); seekTo(t, done) }
        strip.onSeek = { t -> pause(); seekTo(t, true) }
        strip.onSelect = { i -> selected = i; refreshSegments() }
        strip.onEdgeDrag = { isStart, t, done -> pause(); setEdge(isStart, t, done) }

        setEnabledAll(false)
        load(uris)
    }

    override fun onPause() {
        super.onPause()
        pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacksAndMessages(null)
        cancelExport()
        previews.values.forEach { it.close() }
        player?.release()
        player = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = confirmClose()

    // ------------------------------------------------------------------ loading

    private fun load(uris: List<Uri>) {
        loading = true
        Thread {
            val loaded = ArrayList<Clip>()
            val failed = ArrayList<String>()
            for (u in uris) {
                try {
                    loaded += Clip(u, LosslessCutter.probe(this, u))
                } catch (e: Exception) {
                    failed += e.message ?: e.javaClass.simpleName
                }
            }
            ui.post { onLoaded(loaded, failed) }
        }.start()
    }

    private fun onLoaded(loaded: List<Clip>, failed: List<String>) {
        loading = false
        if (isFinishing || isDestroyed) return
        if (failed.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(if (failed.size == 1) "Nem sikerült megnyitni" else "${failed.size} videó nem nyitható meg")
                .setMessage(failed.distinct().joinToString("\n"))
                .setPositiveButton("OK") { _, _ -> if (clips.isEmpty()) finish() }
                .setCancelable(false)
                .show()
        }
        if (loaded.isEmpty()) return
        val first = clips.isEmpty()
        val thumbH = (64 * resources.displayMetrics.density).toInt()
        for (c in loaded) previews[c] = MediaPreview(this, c.uri, c.info, thumbH) { ui.post { strip.invalidate() } }
        Thread {
            for (c in loaded) {
                val wf = previews[c]?.computeWaveform() ?: continue
                ui.post { waves[c] = wf; refreshWave() }
            }
        }.start()

        if (!first) {
            changeClips { clips += loaded }
            if (loaded.size == 1) askPretrim(loaded[0]) else showClips()
            return
        }
        clips += loaded
        keep = Segment(0, clips.sumOf { it.lengthUs })
        if (pretrim) {
            keep = Segment(
                intent.getLongExtra(EXTRA_IN, 0L).coerceIn(0L, keep.endUs),
                intent.getLongExtra(EXTRA_OUT, keep.endUs).coerceIn(0L, keep.endUs),
            )
            rotation = intent.getIntExtra(EXTRA_ROTATION, 0)
            posUs = keep.startUs
        }
        val vi = loaded[0].info
        editName.setText(vi.name.substringBeforeLast('.') + if (join) "_osszefuzve" else "_vagott")
        val sideways = vi.rotation == 90 || vi.rotation == 270
        val dw = if (sideways) vi.height else vi.width
        val dh = if (sideways) vi.width else vi.height
        strip.aspect = dw.toFloat() / max(1, dh)
        strip.thumbs = timelineThumbs

        txtLoading.visibility = View.GONE
        setEnabledAll(true)
        refreshTimeline()
        preparePlayer()
        showClip()
        if (clips.all { it.info.audioTrack < 0 }) {
            keepAudio = false
            btnAudio.isEnabled = false
        }
        refreshButtons()
        if (join) showClips()
    }

    // ------------------------------------------------------------------ timeline of clips

    private fun offsetOf(i: Int): Long {
        var t = 0L
        for (k in 0 until i) t += clips[k].lengthUs
        return t
    }

    private fun clipAt(t: Long): Int {
        var end = 0L
        for (i in clips.indices) {
            end += clips[i].lengthUs
            if (t < end) return i
        }
        return max(0, clips.size - 1)
    }

    /** Recomputes everything that depends on which clips there are and in what order. */
    private fun refreshTimeline() {
        val all = ArrayList<Long>()
        val borders = ArrayList<Long>()
        var off = 0L
        for (c in clips) {
            if (off > 0) borders += off
            val k = c.info.keyframes.filter { it >= c.inUs - 500 && it < c.outUs }.map { max(0L, it - c.inUs) }
            // a clip can always start at its beginning
            if (k.isEmpty() || k[0] > 500) all += off
            for (x in k) all += off + x
            off += c.lengthUs
        }
        keys = all.toLongArray()
        dur = off
        txtDur.text = t(dur)
        strip.durationUs = dur
        strip.borders = borders.toLongArray()
        seek.durationUs = dur
        refreshWave()
        refreshSegments()
        updatePosition()
    }

    private fun refreshWave() {
        if (!join) {
            strip.waveform = waves[clips[0]]
            return
        }
        if (dur <= 0) return
        val n = (dur / 25_000L).toInt().coerceIn(64, 8000)
        val out = FloatArray(n)
        var i = 0
        var off = 0L
        for (b in 0 until n) {
            val t = dur * b / n
            while (i < clips.size - 1 && t >= off + clips[i].lengthUs) off += clips[i++].lengthUs
            val w = waves[clips[i]] ?: continue
            out[b] = w[((t - off + clips[i].inUs).toDouble() / clips[i].info.durationUs * w.size).toInt().coerceIn(0, w.size - 1)]
        }
        strip.waveform = out
    }

    private val timelineThumbs = object : FilmstripView.ThumbSource {
        private fun <T> on(t: Long, f: (MediaPreview, Long) -> T): T? {
            if (clips.isEmpty()) return null
            val i = clipAt(t)
            return previews[clips[i]]?.let { f(it, clips[i].inUs + t - offsetOf(i)) }
        }
        override fun get(keyUs: Long) = on(keyUs) { p, x -> p.get(x) }
        override fun request(keyUs: Long) { on(keyUs) { p, x -> p.request(x) } }
        override fun nearest(t: Long) = on(t) { p, x -> p.nearest(x) }
    }

    /** Adds, removes or reorders clips; the parts marked for removal stay with their clip. */
    private fun changeClips(change: () -> Unit) {
        pause()
        val cuts = HashMap<Clip, List<Segment>>()
        clips.forEachIndexed { i, c ->
            val off = offsetOf(i)
            cuts[c] = removes.mapNotNull {
                val a = max(it.startUs - off, 0L)
                val b = min(it.endUs - off, c.lengthUs)
                if (b > a) Segment(c.inUs + a, c.inUs + b) else null      // in the source's time
            }
        }
        val shown = clips.getOrNull(cur)
        change()
        removes.clear()
        clips.forEachIndexed { i, c ->
            val off = offsetOf(i)
            for (cut in cuts[c].orEmpty()) {
                val s = Segment(max(cut.startUs, c.inUs) - c.inUs, min(cut.endUs, c.outUs) - c.inUs)
                if (s.endUs - s.startUs < MIN_LEN_US) continue
                val prev = removes.lastOrNull()
                if (prev != null && prev.endUs == off + s.startUs) prev.endUs = off + s.endUs
                else removes += Segment(off + s.startUs, off + s.endUs)
            }
        }
        selected = -1
        edited = true
        cur = clips.indexOf(shown)
        if (cur < 0) {
            cur = 0
            posUs = 0
            preparePlayer()
        } else {
            posUs = offsetOf(cur) + (player?.takeIf { playerReady }?.let { playerPos(it) - offsetOf(cur) } ?: 0L)
        }
        refreshTimeline()
        seekTo(posUs, true)
        showClip()
    }

    /** Shows the picture settings of the clip under the playhead. */
    private fun showClip() {
        rotBadge.visibility = if (rotation != 0) View.VISIBLE else View.GONE
        rotBadge.text = "↻ $rotation°"
        resetZoom()
        refreshButtons()
    }

    /** Opens the current clip; seeks to the playhead and goes on playing if it was. */
    private fun preparePlayer() {
        player?.release()
        playerReady = false
        val p = MediaPlayer()
        player = p
        try {
            p.setDataSource(this, clips[cur].uri)
            surface?.let { p.setSurface(it) }
            p.setOnPreparedListener {
                if (player !== p) return@setOnPreparedListener
                playerReady = true
                txtLoading.visibility = View.GONE
                val v = if (previewMuted) 0f else 1f
                p.setVolume(v, v)
                p.seekTo((clips[cur].inUs + posUs - offsetOf(cur)) / 1000, MediaPlayer.SEEK_CLOSEST)
                if (playing) p.start()
            }
            p.setOnCompletionListener {
                if (player !== p) return@setOnCompletionListener
                clipEnded()
            }
            p.setOnErrorListener { _, what, extra ->
                if (player === p) {
                    playing = false
                    btnPlay.setImageResource(R.drawable.ic_play)
                    txtLoading.visibility = View.VISIBLE
                    txtLoading.text = "Az előnézet nem játszható le ezen a telefonon ($what/$extra).\nA vágás ettől még működhet."
                }
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            txtLoading.visibility = View.VISIBLE
            txtLoading.text = "Az előnézet nem indítható: ${e.message}"
        }
    }

    /** Goes on with the next clip, or stops after the last one. */
    private fun clipEnded() {
        if (playing && cur < clips.size - 1) {
            seekTo(offsetOf(cur + 1), true)
            return
        }
        playing = false
        player?.takeIf { playerReady && it.isPlaying }?.pause()
        btnPlay.setImageResource(R.drawable.ic_play)
        posUs = dur
        updatePosition()
    }

    // ------------------------------------------------------------------ playback

    private fun togglePlay() {
        if (player == null || info == null) return
        if (playing) {
            pause()
            return
        }
        // start from the beginning of the result when at the end
        val kept = keeps()
        val lastEnd = kept.lastOrNull()?.endUs ?: dur
        if (posUs >= lastEnd - frameUs) seekTo(kept.firstOrNull()?.startUs ?: 0, true)
        else if (previewResult && !multi && posUs < keep.startUs) seekTo(keep.startUs, true)
        playing = true
        if (playerReady) player?.start()
        btnPlay.setImageResource(R.drawable.ic_pause)
        ui.removeCallbacks(ticker)
        ui.post(ticker)
    }

    private fun pause() {
        playing = false
        val p = player ?: return
        if (playerReady && p.isPlaying) {
            p.pause()
            posUs = playerPos(p)
            updatePosition()
        }
        btnPlay.setImageResource(R.drawable.ic_play)
    }

    private fun playerPos(p: MediaPlayer): Long =
        offsetOf(cur) + (p.currentPosition * 1000L - clips[cur].inUs).coerceIn(0L, max(0L, clips[cur].lengthUs - 1))

    /** "Preview result": jump over removed ranges while playing. */
    private fun skipRemoved() {
        for (r in removedRanges()) {
            if (posUs >= r.startUs && posUs < r.endUs - frameUs) {
                if (r.endUs >= dur - frameUs) pause() else seekTo(r.endUs, true)
                return
            }
        }
    }

    private fun seekTo(tUs: Long, precise: Boolean) {
        if (info == null) return
        posUs = tUs.coerceIn(0L, dur)
        val i = clipAt(posUs)
        if (i != cur) {
            cur = i
            preparePlayer()
            showClip()
        } else if (playerReady) {
            player?.seekTo(
                (clips[cur].inUs + posUs - offsetOf(cur)) / 1000,
                if (precise) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_PREVIOUS_SYNC,
            )
        }
        updatePosition()
    }

    private fun updatePosition() {
        txtPos.text = t(posUs)
        seek.posUs = posUs
        strip.posUs = posUs
    }

    // ------------------------------------------------------------------ segments

    private fun currentSegment(): Segment? = if (multi) removes.getOrNull(selected) else keep

    private fun removedRanges(): List<Segment> =
        if (multi) removes
        else listOfNotNull(
            Segment(0, keep.startUs).takeIf { keep.startUs > 0 },
            Segment(keep.endUs, dur).takeIf { keep.endUs < dur },
        )

    private fun keeps(): List<Segment> {
        if (!multi) return listOf(keep.copy())
        val out = mutableListOf<Segment>()
        var cur = 0L
        for (r in removes.sortedBy { it.startUs }) {
            if (r.startUs - cur > MIN_LEN_US / 5) out += Segment(cur, r.startUs)
            cur = max(cur, r.endUs)
        }
        if (dur - cur > MIN_LEN_US / 5) out += Segment(cur, dur)
        return out
    }

    /**
     * Lossless cuts can only *start* on a keyframe. The edges where kept video starts
     * (trim start, and the end of a removed range) snap to the previous keyframe,
     * so nothing wanted is lost; if there is none inside the range, to the next one.
     */
    private fun snapKeepStart(t: Long, lowerBound: Long): Long {
        if (keys.isEmpty() || t >= dur) return t
        var k = LosslessCutter.prevKey(keys, t)
        if (k <= lowerBound + frameUs) k = LosslessCutter.nextKey(keys, t, dur)
        return k
    }

    private fun neighbours(i: Int): Pair<Long, Long> {
        val lo = removes.getOrNull(i - 1)?.endUs ?: 0L
        val hi = removes.getOrNull(i + 1)?.startUs ?: dur
        return lo to hi
    }

    private fun setEdge(isStart: Boolean, tUs: Long, done: Boolean) {
        if (info == null) return
        edited = true
        val shown: Long
        if (!multi) {
            if (isStart) {
                var a = tUs.coerceIn(0L, keep.endUs - MIN_LEN_US)
                if (done) a = snapKeepStart(a, -1).coerceAtMost(keep.endUs - MIN_LEN_US)
                keep.startUs = max(0L, a)
                shown = keep.startUs
            } else {
                keep.endUs = tUs.coerceIn(keep.startUs + MIN_LEN_US, dur)
                shown = keep.endUs
            }
        } else {
            val s = removes.getOrNull(selected) ?: return
            val (lo, hi) = neighbours(selected)
            if (isStart) {
                s.startUs = tUs.coerceIn(lo, s.endUs - MIN_LEN_US)
                shown = s.startUs
            } else {
                var b = tUs.coerceIn(s.startUs + MIN_LEN_US, hi)
                if (done && b < dur) b = snapKeepStart(b, s.startUs).coerceIn(s.startUs + MIN_LEN_US, hi)
                s.endUs = b
                shown = s.endUs
            }
        }
        seekTo(shown, done)
        refreshSegments()
    }

    /** { and } buttons: move the selected edge to the playhead (or create a range in multi-cut). */
    private fun braceAt(isStart: Boolean) {
        if (info == null) return
        if (multi && selected < 0) {
            val inside = removes.indexOfFirst { posUs >= it.startUs && posUs <= it.endUs }
            if (inside >= 0) {
                selected = inside
            } else {
                val lo = removes.lastOrNull { it.endUs <= posUs }?.endUs ?: 0L
                val hi = removes.firstOrNull { it.startUs >= posUs }?.startUs ?: dur
                val len = defaultLen()
                val s = if (isStart) Segment(posUs, min(hi, posUs + len)) else Segment(max(lo, posUs - len), posUs)
                if (s.endUs - s.startUs < MIN_LEN_US) return toast("Itt nincs hely új résznek.")
                insertSegment(s)
                return
            }
        }
        setEdge(isStart, posUs, true)
    }

    private fun defaultLen() = max(1_000_000L, dur / 10)

    private fun addSegment() {
        if (info == null) return
        val inside = removes.indexOfFirst { posUs >= it.startUs && posUs < it.endUs }
        if (inside >= 0) {
            selected = inside
            refreshSegments()
            return toast("Itt már van kijelölt rész.")
        }
        val hi = removes.firstOrNull { it.startUs > posUs }?.startUs ?: dur
        var s = Segment(posUs, min(hi, posUs + defaultLen()))
        if (s.endUs - s.startUs < MIN_LEN_US) {
            val lo = removes.lastOrNull { it.endUs <= posUs }?.endUs ?: 0L
            s = Segment(max(lo, posUs - defaultLen()), posUs)
        }
        if (s.endUs - s.startUs < MIN_LEN_US) return toast("Itt nincs hely új résznek.")
        insertSegment(s)
    }

    private fun insertSegment(s: Segment) {
        if (s.endUs < dur) {
            val hi = removes.firstOrNull { it.startUs >= s.endUs }?.startUs ?: dur
            s.endUs = snapKeepStart(s.endUs, s.startUs).coerceIn(s.startUs + MIN_LEN_US, hi)
        }
        removes.add(s)
        removes.sortBy { it.startUs }
        selected = removes.indexOf(s)
        edited = true
        refreshSegments()
    }

    private fun deleteSelected() {
        if (selected !in removes.indices) return
        removes.removeAt(selected)
        selected = -1
        edited = true
        refreshSegments()
    }

    /** < > buttons: both edges jump keyframe to keyframe, whichever side they are on. */
    private fun nudge(start: Boolean, forward: Boolean) {
        val s = currentSegment() ?: return
        val edge = if (start) s.startUs else s.endUs
        val (lo, hi) = if (multi) neighbours(selected) else 0L to dur
        val target = (
            if (forward) LosslessCutter.nextKey(keys, edge, dur)
            else LosslessCutter.prevKey(keys, edge, strict = true).let { if (it < edge) it else lo }
            ).coerceIn(lo, hi)
        // never push an edge through the other one
        val fits = if (start) target <= s.endUs - MIN_LEN_US else target >= s.startUs + MIN_LEN_US
        if (!fits || target == edge) return toast("Ebben az irányban nincs több lépés.")
        edited = true
        if (start) s.startUs = target else s.endUs = target
        strip.reveal(target)
        seekTo(target, true)
        refreshSegments()
    }

    private fun refreshSegments() {
        val segs = if (multi) removes.toList() else listOf(keep)
        strip.segments = segs
        strip.selected = if (multi) selected else 0
        seek.removed = removedRanges()
        seek.marks = segs.flatMap { listOf(it.startUs, it.endUs) }
            .filter { it in 1 until dur }.toLongArray()
        val cur = currentSegment()
        txtStart.text = cur?.let { t(it.startUs) } ?: "--:--"
        txtEnd.text = cur?.let { t(it.endUs) } ?: "--:--"
        txtTotal.text = "Összesen: " + t(keeps().sumOf { it.endUs - it.startUs })
        refreshButtons()
    }

    private fun refreshButtons() {
        val hasSel = currentSegment() != null && info != null
        for (b in edgeButtons) setIconEnabled(b, hasSel)
        setIconEnabled(btnDelete, multi && selected >= 0)
        setIconEnabled(btnZoomOut, strip.zoom > 1.01f)
        setIconEnabled(btnZoomIn, strip.zoom < 399f)
        tint(btnAudio, if (!keepAudio) R.color.teal else R.color.muted)
        tint(btnWave, if (showWave) R.color.teal else R.color.muted)
        tint(btnCrop, if (cropRatio != null) R.color.teal else R.color.text)
        tint(btnRotate, if (rotation != 0) R.color.teal else R.color.text)
    }

    private fun setIconEnabled(b: ImageButton, on: Boolean) {
        b.isEnabled = on
        tint(b, if (on) (if (b === btnAdd) R.color.teal else R.color.text) else R.color.disabled)
    }

    private fun tint(b: ImageButton, colorRes: Int) {
        b.imageTintList = ColorStateList.valueOf(getColor(colorRes))
    }

    // ------------------------------------------------------------------ rotation

    private fun turnTo(r: Int) {
        val target = ((r % 360) + 360) % 360
        // the crop frame stays on the same part of the picture
        repeat(((target - rotation + 360) % 360) / 90) {
            val x = cropX
            cropX = 1 - cropY
            cropY = x
        }
        rotation = target
        edited = true
        if (cropRatio != null && cropFull()) cropScale = 0.75f
        showClip()
    }

    /** Size of the finished picture before cropping, with the stored and the added rotation. */
    private fun displaySize(): Pair<Int, Int> {
        val vi = info ?: return 1 to 1
        return if ((vi.rotation + rotation) % 180 != 0) vi.height to vi.width else vi.width to vi.height
    }

    private fun layoutVideo() {
        val vi = info ?: return
        val cw = videoBox.width.toFloat()
        val ch = videoBox.height.toFloat()
        if (cw <= 0 || ch <= 0) return
        val srcSideways = vi.rotation == 90 || vi.rotation == 270
        val vw = (if (srcSideways) vi.height else vi.width).toFloat()
        val vh = (if (srcSideways) vi.width else vi.height).toFloat()
        val s = min(cw / vw, ch / vh)
        val w = (vw * s).toInt()
        val h = (vh * s).toInt()
        val lp = texture.layoutParams as FrameLayout.LayoutParams
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            lp.gravity = Gravity.CENTER
            texture.layoutParams = lp
        }
        texture.rotation = rotation.toFloat()
        val sideways = rotation == 90 || rotation == 270
        val fit = if (sideways) min(cw / h, ch / w) else 1f

        // two-finger zoom: scale around the middle of the box, then pan; never past the edges
        val shownW = (if (sideways) h else w) * fit * zoom
        val shownH = (if (sideways) w else h) * fit * zoom
        val maxX = max(0f, (shownW - cw) / 2)
        val maxY = max(0f, (shownH - ch) / 2)
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
        texture.scaleX = fit * zoom
        texture.scaleY = fit * zoom
        texture.translationX = panX
        texture.translationY = panY

        val left = (cw - shownW) / 2 + panX
        val top = (ch - shownH) / 2 + panY
        val r = cropRect()
        val k = shownW / displaySize().first
        overlay.show(
            RectF(left, top, left + shownW, top + shownH),
            r?.let { RectF(left + it.x * k, top + it.y * k, left + (it.x + it.w) * k, top + (it.y + it.h) * k) },
            r?.let { "${it.w}×${it.h}" } ?: "",
        )
    }

    // ------------------------------------------------------------------ preview zoom & crop

    private fun pinch(factor: Float, fx: Float, fy: Float, dx: Float, dy: Float) {
        val z = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        // the point under the fingers stays under the fingers
        val px = fx - videoBox.width / 2f
        val py = fy - videoBox.height / 2f
        panX = px - (px - panX) * z / zoom + dx
        panY = py - (py - panY) * z / zoom + dy
        zoom = z
        layoutVideo()
    }

    private fun resetZoom() {
        zoom = 1f
        panX = 0f
        panY = 0f
        layoutVideo()
    }

    /** One finger moves the crop frame if there is one, otherwise the zoomed picture. */
    private fun dragPreview(dx: Float, dy: Float) {
        val r = cropRect()
        if (r == null) {
            panX += dx
            panY += dy
        } else {
            val (dw, dh) = displaySize()
            val k = min(videoBox.width.toFloat() / dw, videoBox.height.toFloat() / dh) * zoom
            // clamp to the reachable range, so the frame answers at once when the finger turns back
            val hx = r.w / 2f / dw
            val hy = r.h / 2f / dh
            cropX = (cropX + dx / k / dw).coerceIn(min(hx, 1 - hx), max(hx, 1 - hx))
            cropY = (cropY + dy / k / dh).coerceIn(min(hy, 1 - hy), max(hy, 1 - hy))
            edited = true
        }
        layoutVideo()
    }

    /** The crop frame in pixels of the finished (rotated) picture, or null when not cropping. */
    private fun cropRect(): PxRect? {
        val (rw, rh) = cropRatio ?: return null
        val (w, h) = displaySize()
        return LosslessCrop.fit(w, h, rw, rh, cropX, cropY, cropScale)
    }

    /** True if the frame covers the whole picture, so there is nothing to crop. */
    private fun cropFull(): Boolean {
        val (w, h) = displaySize()
        return cropRect()?.let { it.w >= w && it.h >= h } ?: true
    }

    private fun chooseCrop() {
        val vi = info ?: return
        if (!vi.canCrop) {
            AlertDialog.Builder(this)
                .setTitle("Itt nem vágható ki")
                .setMessage(
                    "Újrakódolás nélkül csak H.264 és HEVC videóból lehet kivágni egy képrészt. " +
                        "Ez a videó más formátumú (${vi.videoMime}).",
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val options = listOf("Teljes kép" to null, "Álló (9:16)" to (9 to 16), "Fekvő (16:9)" to (16 to 9))
        val pm = PopupMenu(this, btnCrop)
        options.forEachIndexed { i, (name, ratio) ->
            pm.menu.add(1, i, i, name).setCheckable(true).setChecked(ratio == cropRatio)
        }
        pm.menu.setGroupCheckable(1, true, true)
        pm.setOnMenuItemClickListener {
            setCrop(options[it.itemId].second)
            true
        }
        pm.show()
    }

    private fun setCrop(ratio: Pair<Int, Int>?) {
        if (ratio == cropRatio) return
        cropRatio = ratio
        cropX = 0.5f
        cropY = 0.5f
        cropScale = 1f
        if (ratio != null) {
            // same shape as the video: start smaller, so there is something to move and resize
            if (cropFull()) cropScale = 0.75f
            toast("Húzd a keretet a helyére, a sarkainál méretezheted")
        }
        edited = true
        layoutVideo()
        refreshButtons()
    }

    /** A corner is grabbed (sx, sy = -1 or 1): the opposite one stays where it is. */
    private fun grabCorner(sx: Int, sy: Int) {
        val r = cropRect() ?: return
        cropAnchor = (if (sx > 0) r.x else r.x + r.w).toFloat() to (if (sy > 0) r.y else r.y + r.h).toFloat()
    }

    private fun dragCorner(sx: Int, sy: Int, x: Float, y: Float) {
        val (rw, rh) = cropRatio ?: return
        val (w, h) = displaySize()
        val v = overlay.videoRect
        val k = v.width() / w
        if (k <= 0) return
        val (ax, ay) = cropAnchor
        val ratio = rw.toFloat() / rh
        val largest = LosslessCrop.fit(w, h, rw, rh, 0.5f, 0.5f)
        val room = min(if (sx > 0) w - ax else ax, (if (sy > 0) h - ay else ay) * ratio)
        // the short side stays at least 240 px, very small pictures are a problem for decoders
        val least = min(largest.w.toFloat(), 240 * max(1f, ratio))
        val wanted = max(((x - v.left) / k - ax) * sx, ((y - v.top) / k - ay) * sy * ratio)
        val cw = wanted.coerceIn(min(least, room), room)
        cropScale = min(1f, cw / largest.w)
        cropX = (ax + sx * cw / 2) / w
        cropY = (ay + sy * cw / ratio / 2) / h
        edited = true
        layoutVideo()
    }

    // ------------------------------------------------------------------ list of clips

    private fun pickMore() {
        @Suppress("DEPRECATION")
        startActivityForResult(MainActivity.videoPicker(this, multiple = true), REQ_ADD)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_TRIM) {
            val c = trimming
            trimming = null
            if (clips.isEmpty()) return
            if (c != null && c in clips && resultCode == RESULT_OK && data != null) {
                changeClips {
                    c.inUs = data.getLongExtra(EXTRA_IN, c.inUs)
                    c.outUs = data.getLongExtra(EXTRA_OUT, c.outUs)
                    c.rotation = data.getIntExtra(EXTRA_ROTATION, c.rotation)
                }
            }
            preparePlayer()
            showClips()
            return
        }
        if (requestCode != REQ_ADD || resultCode != RESULT_OK || data == null) return
        val uris = MainActivity.pickedVideos(this, data)
        if (uris.isNotEmpty()) {
            toast("Betöltés…")
            load(uris)
        }
    }

    private fun askPretrim(c: Clip) {
        AlertDialog.Builder(this)
            .setTitle("Videó hozzáadva")
            .setMessage("${c.info.name} (${t(c.lengthUs)})\n\nElőbb kiválasztod, melyik része kerüljön be?")
            .setPositiveButton("Előbb megvágom") { _, _ -> openPretrim(c) }
            .setNegativeButton("Egészben marad", null)
            .show()
    }

    private fun openPretrim(c: Clip) {
        pause()
        // the other editor needs the decoder; the player is reopened when it returns
        player?.release()
        player = null
        playerReady = false
        trimming = c
        @Suppress("DEPRECATION")
        startActivityForResult(
            Intent(this, EditorActivity::class.java)
                .setDataAndType(c.uri, "video/*")
                .putExtra(EXTRA_MULTI, false)
                .putExtra(EXTRA_PRETRIM, true)
                .putExtra(EXTRA_IN, c.inUs)
                .putExtra(EXTRA_OUT, c.outUs)
                .putExtra(EXTRA_ROTATION, c.rotation)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            REQ_TRIM,
        )
    }

    private fun showClips() {
        var dlg: AlertDialog? = null
        val d = resources.displayMetrics.density
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            rows.removeAllViews()
            val whole = JoinPlan(clips.map { Part(it, it.inUs, it.outUs) })
            clips.forEachIndexed { i, c ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding((20 * d).toInt(), 0, (8 * d).toInt(), (4 * d).toInt())
                }
                val side = c.totalRotation % 180 != 0
                val size = if (side) "${c.info.height}×${c.info.width}" else "${c.info.width}×${c.info.height}"
                val diff = whole.difference(c)
                val label = TextView(this).apply {
                    setTextColor(getColor(R.color.text))
                    textSize = 15f
                    setPadding((20 * d).toInt(), (6 * d).toInt(), (20 * d).toInt(), 0)
                    text = "${i + 1}. ${c.info.name}\n$size, ${t(c.lengthUs)}" +
                        (if (c.trimmed) " (elővágva, eredetileg ${t(c.info.durationUs)})" else "") +
                        (if (diff != null) "\nEltér: $diff" else "") +
                        (c.info.soundFault?.let { "\n⚠️ A hangja $it, a hiányzó rész néma lesz." } ?: "")
                }
                rows.addView(label)
                fun button(icon: Int, turn: Float, hint: String, on: Boolean, act: () -> Unit) {
                    val b = ImageButton(this)
                    b.setImageResource(icon)
                    b.rotation = turn
                    b.background = null
                    b.contentDescription = hint
                    b.isEnabled = on
                    tint(b, if (on) R.color.text else R.color.disabled)
                    b.setOnClickListener { act(); fill() }
                    row.addView(b, LinearLayout.LayoutParams((44 * d).toInt(), (48 * d).toInt()))
                }
                button(R.drawable.ic_cut, 0f, "Elővágás", true) { dlg?.dismiss(); openPretrim(c) }
                button(R.drawable.ic_chevron_left, 90f, "Előrébb", i > 0) { changeClips { clips.add(i - 1, clips.removeAt(i)) } }
                button(R.drawable.ic_chevron_right, 90f, "Hátrébb", i < clips.size - 1) { changeClips { clips.add(i + 1, clips.removeAt(i)) } }
                button(R.drawable.ic_delete, 0f, "Eltávolítás", clips.size > 1) {
                    changeClips { clips.removeAt(i) }
                    previews.remove(c)?.close()
                    waves.remove(c)
                }
                rows.addView(row)
            }
            rows.addView(TextView(this).apply {
                setTextColor(getColor(R.color.muted))
                textSize = 13f
                setPadding((20 * d).toInt(), (10 * d).toInt(), (20 * d).toInt(), 0)
                text = if (clips.all { whole.difference(it) == null }) "Minden videó azonos formátumú: az export veszteségmentes."
                else "Az eltérő videókat egy közös fájlhoz át kell kódolni, a többi változatlanul másolódik."
            })
        }
        fill()
        dlg = AlertDialog.Builder(this)
            .setTitle("Videók sorrendje")
            .setView(ScrollView(this).apply { addView(rows) })
            .setPositiveButton("Kész", null)
            .setNeutralButton("Videó hozzáadása") { _, _ -> if (loading) toast("Betöltés folyamatban…") else pickMore() }
            .show()
    }

    // ------------------------------------------------------------------ dialogs & menu

    private fun showHelp() {
        val msg = if (join) {
            "A videók egymás után, közös idővonalon vannak, fehér vonal jelzi a határukat. A lista gombbal adhatsz " +
                "hozzájuk újat, cserélheted a sorrendet, az ollóval pedig előre megvághatod őket. A felesleges részeket a + gombbal jelöld ki pirossal. " +
                "A forgatás mindig a lejátszófejnél lévő videóra vonatkozik.\n\n" +
                "Az azonos méretű, kodekű és forgatású videók változatlanul, újrakódolás nélkül másolódnak egy fájlba. " +
                "Az eltérőket mentéskor át kell kódolni, erről az app előbb megkérdez."
        } else if (pretrim) {
            "Állítsd be, melyik része kerüljön az összefűzésbe: húzd a keret széleit, vagy használd a { } és a < > gombokat. " +
                "A pipa visszavisz az összefűzéshez, ilyenkor még nem készül fájl. Később bármikor módosíthatod."
        } else if (multi) {
            "Jelöld ki pirossal azokat a részeket, amelyeket ki akarsz vágni: + gomb (vagy { és } a lejátszófej helyén). " +
                "A kijelölt rész széleit húzással vagy a < > gombokkal állíthatod, a többi rész összefűzve marad meg."
        } else {
            "Állítsd be a megtartandó részt: húzd a keret széleit, vagy használd a { és } gombot a lejátszófej helyén, " +
                "és a < > gombokat a finomhangoláshoz."
        }
        AlertDialog.Builder(this)
            .setTitle(if (join) "Összefűzés" else if (pretrim) "Elővágás" else if (multi) "Több vágás" else "Vágás")
            .setMessage(
                msg + "\n\nVeszteségmentes vágásnál a megtartott rész csak kulcskockánál kezdődhet, ezért az app " +
                    "ezeket a széleket a legközelebbi kulcskockára igazítja. A rész vége húzással vagy a { } gombokkal " +
                    "bármelyik képkockára állítható. A < > gombok mindkét szélen kulcskockánként lépnek.\n\n" +
                    "A videót két ujjal nagyíthatod, dupla koppintásra visszaáll. A képsáv ugyanígy, vagy a nagyító " +
                    "gombokkal nagyítható.\n\n" +
                    (if (join || pretrim) "" else "A kivágás gombbal álló (9:16) vagy fekvő (16:9) keretet tehetsz a videóra: húzással " +
                        "mozgathatod, a sarkainál méretezheted. A mentett videó felbontása a kereté lesz, a kép " +
                        "újrakódolása nélkül. A levágott képrész a fájlban rejtve megmarad, ezért a fájl nem lesz kisebb.\n\n") +
                    "A forgatás a fájl adatai közé kerül, " +
                    "a képpontokat nem változtatja.",
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showSettings() {
        if (info == null) return
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (8 * d).toInt(), (24 * d).toInt(), 0)
        }
        val chkAudio = CheckBox(this).apply {
            text = "Hang megtartása"
            isChecked = keepAudio
            isEnabled = clips.any { it.info.audioTrack >= 0 }
        }
        val chkSeparate = CheckBox(this).apply {
            text = "A megmaradt részek mentése külön fájlokba"
            isChecked = separateFiles
            visibility = if (multi) View.VISIBLE else View.GONE
        }
        box.addView(chkAudio)
        box.addView(chkSeparate)
        val rot = rotation
        val cropSize = cropRect()?.let { "${it.w}×${it.h}" } ?: "nincs"
        box.addView(TextView(this).apply {
            setTextColor(getColor(R.color.muted))
            textSize = 13f
            setPadding(0, (10 * d).toInt(), 0, 0)
            text = "Formátum: MP4, az eredeti kódolt képkockák másolata" +
                (if (join) " (csak az eltérő videók kódolódnak újra)\n" else " (újrakódolás nélkül)\n") +
                (if (join) "" else "Forgatás: " + (if (rot == 0) "nincs" else "$rot° jobbra") + "\n" + "Kivágás: $cropSize\n") +
                "Mentés helye: Filmek/Videovago"
        })
        AlertDialog.Builder(this)
            .setTitle("Kimeneti beállítások")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                keepAudio = chkAudio.isChecked
                separateFiles = chkSeparate.isChecked
                refreshButtons()
            }
            .setNegativeButton("Mégse", null)
            .show()
    }

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Eredmény előnézete (törölt részek átugrása)")
            .setCheckable(true)
            .setChecked(previewResult)
        pm.menu.add(0, 2, 1, "Videó adatai")
        pm.menu.add(0, 3, 2, "Súgó")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> previewResult = !previewResult
                2 -> showVideoInfo()
                3 -> showHelp()
            }
            true
        }
        pm.show()
    }

    private fun showVideoInfo() {
        val vi = info ?: return
        val kf = vi.keyframes
        val avg = if (kf.size > 1) (kf.last() - kf.first()) / 1e6 / (kf.size - 1) else 0.0
        AlertDialog.Builder(this)
            .setTitle(vi.name)
            .setMessage(
                "Felbontás: ${vi.width}×${vi.height}\n" +
                    "Képkocka/mp: " + String.format(Locale.US, "%.2f", vi.fps) + "\n" +
                    "Videó: ${vi.videoMime}\n" +
                    "Hang: ${listOfNotNull(vi.audioMime, vi.soundFault).joinToString(", ").ifEmpty { "nincs" }}\n" +
                    "Hossz: ${t(vi.durationUs)}\n" +
                    (if (vi.sizeBytes > 0) "Méret: " + String.format(Locale.US, "%.1f MB", vi.sizeBytes / 1e6) + "\n" else "") +
                    (if (vi.rotation != 0) "Tárolt forgatás: ${vi.rotation}°\n" else "") +
                    "Kulcskockák: ${kf.size}" + (if (avg > 0) String.format(Locale.US, " (átlag %.2f mp-enként)", avg) else ""),
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun confirmClose() {
        if (exporting) return toast("Mentés folyamatban…")
        if (!edited) return finish()
        AlertDialog.Builder(this)
            .setMessage("Kilépsz a szerkesztőből? A módosítások elvesznek.")
            .setPositiveButton("Kilépés") { _, _ -> finish() }
            .setNegativeButton("Mégse", null)
            .show()
    }

    // ------------------------------------------------------------------ export

    /** Kept ranges split at the borders of the clips. */
    private fun parts(): List<Part> {
        val out = ArrayList<Part>()
        for (k in keeps()) {
            clips.forEachIndexed { i, c ->
                val off = offsetOf(i)
                val a = max(k.startUs - off, 0L)
                val b = min(k.endUs - off, c.lengthUs)
                if (b - a > MIN_LEN_US / 5) out += Part(c, c.inUs + a, c.inUs + b)
            }
        }
        return out
    }

    private fun startExport() {
        val vi = info ?: return
        if (exporting) return
        if (keeps().isEmpty()) return toast("A teljes videót eltávolítanád – nincs mit menteni.")
        pause()
        if (pretrim) {
            setResult(
                RESULT_OK,
                Intent().putExtra(EXTRA_IN, keep.startUs).putExtra(EXTRA_OUT, keep.endUs).putExtra(EXTRA_ROTATION, rotation),
            )
            finish()
            return
        }
        if (join) return startJoin()
        val c = LosslessCutter(this, clips[0].uri, vi)
        val list = keeps()
        val name = editName.text.toString()
        val keepA = keepAudio
        val sep = multi && separateFiles
        val rot = rotation
        val shown = cropRect()?.takeIf { !cropFull() }
        val crop = shown?.let { LosslessCrop.toStored(it, vi.width, vi.height, (vi.rotation + rot) % 360) }
        runExport("Mentés újrakódolás nélkül", { c.cancelled = true }) { progress ->
            val outs = c.export(list, rot, keepA, sep, name, crop, progress)
            val cropShown = if (crop != null) LosslessCutter.decodesCropped(this, outs.first(), crop) else null
            Done(outs, c.skipped, shown, cropShown, 0)
        }
    }

    private fun startJoin() {
        val parts = parts()
        if (parts.isEmpty()) return toast("Nincs mit menteni.")
        if (separateFiles) return exportSeparately(parts)
        val plan = JoinPlan(parts)
        if (plan.reencode.isEmpty()) return exportJoined(plan)
        val which = plan.reencode.map { it.clip }.distinct()
            .joinToString("\n") { "• ${it.info.name} (${plan.difference(it)})" }
        val dlg = AlertDialog.Builder(this)
            .setTitle(if (plan.blocked != null) "Nem fűzhető egy fájlba" else "Eltérő videók")
            .setNegativeButton("Mégse", null)
            .setNeutralButton("Külön fájlokba, veszteségmentesen") { _, _ -> exportSeparately(parts) }
        if (plan.blocked != null) {
            dlg.setMessage("${plan.blocked}\n\nEltérő videók:\n$which")
        } else {
            dlg.setMessage(
                "Egy videófájlban csak azonos méretű, kodekű és forgatású részek másolhatók változatlanul. " +
                    "Ezek eltérnek:\n$which\n\nCsak ezeket kódolja újra az app jó minőségben, a többi rész " +
                    "veszteségmentesen másolódik.",
            )
            dlg.setPositiveButton("Mentés egy fájlba") { _, _ -> exportJoined(plan) }
        }
        dlg.show()
    }

    private fun exportJoined(plan: JoinPlan) {
        val j = Joiner(this, plan, keepAudio)
        val name = outputBase()
        val n = plan.reencode.map { it.clip }.distinct().size
        runExport(if (n == 0) "Mentés újrakódolás nélkül" else "Mentés", { j.cancelled = true }) { progress ->
            Done(listOf(j.export(name, progress)), emptyList(), null, null, n)
        }
    }

    private fun exportSeparately(parts: List<Part>) {
        val name = outputBase()
        val keepA = keepAudio
        val total = parts.sumOf { it.lengthUs }.toFloat()
        val cutters = parts.map { LosslessCutter(this, it.clip.uri, it.clip.info) }
        val rots = parts.map { it.clip.rotation }
        runExport("Mentés újrakódolás nélkül", { cutters.forEach { it.cancelled = true } }) { progress ->
            var done = 0L
            val outs = parts.mapIndexed { i, p ->
                val u = cutters[i].export(
                    listOf(Segment(p.startUs, p.endUs)), rots[i], keepA, false, "${name}_${i + 1}", null,
                ) { f, _ -> progress((done + f * p.lengthUs) / total, "${i + 1}/${parts.size} mentése") }
                done += p.lengthUs
                u.first()
            }
            Done(outs, cutters.flatMap { it.skipped }.distinct(), null, null, 0)
        }
    }

    private fun outputBase() = LosslessCutter.cleanName(editName.text.toString()) ?: "osszefuzve"

    private class Done(
        val outs: List<Uri>, val skipped: List<String>, val crop: PxRect?, val cropShown: Boolean?, val reencoded: Int,
    )

    /** Runs [work] in the background behind a progress dialog. */
    private fun runExport(title: String, cancel: () -> Unit, work: ((Float, String) -> Unit) -> Done) {
        exporting = true
        cancelExport = cancel
        // the preview must not hold a decoder the export may need
        player?.release()
        player = null
        playerReady = false
        val d = resources.displayMetrics.density
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(getColor(R.color.teal))
        }
        val label = TextView(this).apply { setTextColor(getColor(R.color.muted)); text = "Indul…" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (8 * d).toInt(), (24 * d).toInt(), 0)
            addView(bar)
            addView(label)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Megszakítás") { _, _ -> cancel() }
            .show()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val t0 = System.currentTimeMillis()
        Thread {
            var result: Done? = null
            var error: String? = null
            var last = 0L
            try {
                result = work { f, msg ->
                    val now = System.currentTimeMillis()
                    if (now - last > 80) {
                        last = now
                        ui.post {
                            bar.progress = (f * 1000).toInt()
                            label.text = "$msg – ${(f * 100).toInt()}%"
                        }
                    }
                }
            } catch (e: LosslessCutter.Cancelled) {
                // result stays null
            } catch (e: Throwable) {
                error = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                exporting = false
                cancelExport = {}
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                runCatching { dlg.dismiss() }
                if (isDestroyed) return@post
                preparePlayer()
                val r = result
                when {
                    r != null -> showDone(r, (System.currentTimeMillis() - t0) / 1000.0)
                    error != null -> AlertDialog.Builder(this)
                        .setTitle("Hiba a mentéskor")
                        .setMessage(error)
                        .setPositiveButton("OK", null)
                        .show()
                    else -> toast("Megszakítva")
                }
            }
        }.start()
    }

    private fun showDone(done: Done, secs: Double) {
        val outs = done.outs
        val skipped = done.skipped
        val crop = done.crop
        val cropShown = done.cropShown
        edited = false
        val msg = buildString {
            append(if (outs.size == 1) "A videó elkészült" else "${outs.size} videó elkészült")
            append(String.format(Locale.US, " (%.1f mp)", secs))
            append(
                if (done.reencoded == 0) ", újrakódolás nélkül."
                else ". ${done.reencoded} eltérő videót újra kellett kódolni, a többi veszteségmentes másolat.",
            )
            append("\n\nHelye: Filmek/Videovago")
            if (crop != null) {
                append("\n\nFelbontás: ${crop.w}×${crop.h}. A levágott képrész rejtve a fájlban marad.")
                if (cropShown == false) {
                    append(
                        "\n\nFigyelem: ennek a telefonnak a dekódere nem jól kezeli a kivágást, ezért itt torz vagy " +
                            "vágatlan kép látszhat. Más lejátszóban (például VLC) a kép jó lehet.",
                    )
                }
            }
            if (skipped.isNotEmpty()) append("\n\nKimaradt: ${skipped.joinToString()} (az MP4 nem támogatja).")
            clips.firstOrNull { it.info.soundFault != null }?.let {
                append("\n\n⚠️ Az eredeti videó hangja az Androiddal ${it.info.soundFault}, a hiányzó rész néma lett. Az eredetit ne töröld le!")
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Kész")
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .setNeutralButton("Lejátszás") { _, _ ->
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(outs.first(), "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { startActivity(i) }.onFailure { toast("Nincs videólejátszó alkalmazás.") }
            }
            .setNegativeButton("Megosztás") { _, _ ->
                val i = if (outs.size == 1) {
                    Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, outs[0])
                } else {
                    Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(outs))
                }
                i.type = "video/mp4"
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(i, "Megosztás"))
            }
            .show()
    }

    // ------------------------------------------------------------------ helpers

    private fun setEnabledAll(on: Boolean) {
        val ids = intArrayOf(
            R.id.btnSetStart, R.id.btnSetEnd, R.id.btnToStart, R.id.btnPlay, R.id.btnVolume, R.id.btnRotate,
            R.id.btnCrop, R.id.btnClips,
            R.id.btnAdd, R.id.btnDelete, R.id.btnAudio, R.id.btnWave, R.id.btnZoomIn, R.id.btnZoomOut,
            R.id.btnSettings, R.id.btnExport, R.id.btnMore, R.id.btnInfo,
        )
        for (id in ids) {
            val v = findViewById<View>(id)
            v.isEnabled = on
            v.alpha = if (on) 1f else 0.4f
        }
        seek.isEnabled = on
        overlay.isEnabled = on
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
