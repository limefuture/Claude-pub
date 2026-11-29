package hu.barkacs.vizmertek

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.abs

/**
 * Képernyő-vonalzó: bal oldalon cm/mm, jobb oldalon hüvelyk.
 * Két húzható jelölővel két pont közötti távolság mérhető.
 * A gyári DPI-érték nem mindig pontos, ezért bankkártyával kalibrálható.
 */
class RulerView(context: Context) : View(context) {

    private val prefs = context.getSharedPreferences("ruler", Context.MODE_PRIVATE)
    var scale = prefs.getFloat("scale", 1f)
        private set

    /** Kalibráló mód: bankkártya méretű téglalapot rajzol. */
    var cardMode = false
        set(v) { field = v; invalidate() }

    private val dm = resources.displayMetrics
    private val pxPerMm get() = dm.ydpi / 25.4f * scale
    private val density = dm.density
    private fun dp(v: Float) = v * density

    private val markers = floatArrayOf(-1f, -1f)
    private var dragging = -1

    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#212121"); strokeWidth = dp(1f) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#212121"); textSize = dp(13f); isFakeBoldText = true
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E53935"); strokeWidth = dp(2f) }
    private val band = Paint().apply { color = Color.argb(60, 229, 57, 53) }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#212121"); textSize = dp(30f); isFakeBoldText = true; textAlign = Paint.Align.CENTER
    }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#616161"); textSize = dp(14f); textAlign = Paint.Align.CENTER
    }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(2f); color = Color.parseColor("#1E88E5")
    }

    fun adjustScale(factor: Float) {
        scale = (scale * factor).coerceIn(0.7f, 1.4f)
        prefs.edit().putFloat("scale", scale).apply()
        invalidate()
    }

    fun resetScale() {
        scale = 1f
        prefs.edit().remove("scale").apply()
        invalidate()
    }

    fun clearMarkers() {
        markers[0] = -1f; markers[1] = -1f; invalidate()
    }

    private fun fmt(v: Float, d: Int) = String.format(Locale("hu", "HU"), "%.${d}f", v)

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.parseColor("#FFE082"))
        val mm = pxPerMm
        val h = height.toFloat()
        val w = width.toFloat()

        // Metrikus skála (bal)
        var i = 0
        while (i * mm < h) {
            val y = i * mm
            val len = when {
                i % 10 == 0 -> dp(34f)
                i % 5 == 0 -> dp(24f)
                else -> dp(14f)
            }
            c.drawLine(0f, y, len, y, tick)
            if (i % 10 == 0 && i > 0) c.drawText("${i / 10}", len + dp(4f), y + dp(5f), label)
            i++
        }
        // Hüvelyk skála (jobb), 1/16" osztás
        val pxPerSixteenth = mm * 25.4f / 16f
        var j = 0
        label.textAlign = Paint.Align.RIGHT
        while (j * pxPerSixteenth < h) {
            val y = j * pxPerSixteenth
            val len = when {
                j % 16 == 0 -> dp(34f)
                j % 8 == 0 -> dp(26f)
                j % 4 == 0 -> dp(18f)
                j % 2 == 0 -> dp(12f)
                else -> dp(7f)
            }
            c.drawLine(w - len, y, w, y, tick)
            if (j % 16 == 0 && j > 0) c.drawText("${j / 16}\"", w - len - dp(4f), y + dp(5f), label)
            j++
        }
        label.textAlign = Paint.Align.LEFT

        val cx = w / 2f
        if (cardMode) {
            // Bankkártya: 85,60 × 53,98 mm (ISO/IEC 7810 ID-1), a felső élhez igazítva
            val cw = 53.98f * dm.xdpi / 25.4f * scale
            val ch = 85.60f * mm
            val r = RectF(cx - cw / 2, 0f, cx + cw / 2, ch)
            c.drawRoundRect(r, dp(8f), dp(8f), card)
            c.drawText("Tegyél egy bankkártyát a kék keretre,", cx, ch + dp(30f), hint)
            c.drawText("és a +/− gombokkal igazítsd a méretét.", cx, ch + dp(50f), hint)
            c.drawText("Arány: ${fmt(scale * 100f, 1)} %", cx, ch + dp(80f), big.apply { textSize = dp(22f) })
            big.textSize = dp(30f)
            return
        }

        val placed = markers.filter { it >= 0f }
        for (m in placed) c.drawLine(0f, m, w, m, marker)
        val (top, bottom) = when (placed.size) {
            2 -> minOf(placed[0], placed[1]) to maxOf(placed[0], placed[1])
            1 -> 0f to placed[0]
            else -> -1f to -1f
        }
        if (top >= 0f) {
            c.drawRect(0f, top, w, bottom, band)
            val dist = (bottom - top) / mm
            val ty = h * 0.5f
            c.drawText("${fmt(dist, 1)} mm", cx, ty, big)
            c.drawText("${fmt(dist / 10f, 2)} cm  ·  ${fmt(dist / 25.4f, 2)}\"", cx, ty + dp(30f), hint)
        } else {
            c.drawText("Érints a képernyőre a méréshez.", cx, h * 0.45f, hint)
            c.drawText("Két jelölő húzható. A 0 a sárga sáv felső széle.", cx, h * 0.45f + dp(22f), hint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (cardMode) return false
        val y = e.y.coerceIn(0f, height.toFloat())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val near = markers.indices
                    .filter { markers[it] >= 0f }
                    .minByOrNull { abs(markers[it] - y) }
                dragging = when {
                    near != null && abs(markers[near] - y) < dp(40f) -> near
                    markers[0] < 0f -> 0
                    markers[1] < 0f -> 1
                    else -> markers.indices.minBy { abs(markers[it] - y) }
                }
                markers[dragging] = y
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (dragging >= 0) { markers[dragging] = y; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = -1
        }
        return true
    }
}
