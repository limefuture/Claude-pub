package hu.barkacs.vizmertek

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Buborékos vízmérték.
 *
 * - Ha a telefon laposan fekszik (a gravitáció főleg a képernyőre merőleges),
 *   kör alakú "szelencés" libellát mutat két tengellyel (X/Y dőlés).
 * - Ha élére van állítva (bármelyik oldalára), cső alakú libellát mutat,
 *   és a feliratokat úgy forgatja, hogy az élen álló telefonon is olvashatók legyenek.
 */
class LevelView(context: Context) : View(context) {

    enum class Mode { FLAT, EDGE }

    // Szűrt gyorsulásvektor (m/s²)
    private var gx = 0f
    private var gy = 0f
    private var gz = 9.81f
    private var hasData = false

    var mode = Mode.FLAT
        private set

    /** Lapos módban a két tengely dőlése, élen a dőlés fokban (kalibrálás után). */
    var angleX = 0f; private set
    var angleY = 0f; private set
    var edgeAngle = 0f; private set
    /** Melyik él van lent: 0 = alsó, 1 = bal, 2 = felső, 3 = jobb (90°-os lépések). */
    private var edgeQuarter = 0

    var frozen = false
        set(value) { field = value; invalidate() }

    /** Ezen belül (fokban) tekintjük vízszintesnek. */
    var tolerance = 0.2f

    var onLevelChanged: ((Boolean) -> Unit)? = null
    private var wasLevel = false

    private val prefs = context.getSharedPreferences("level", Context.MODE_PRIVATE)
    private var offX = prefs.getFloat("offX", 0f)
    private var offY = prefs.getFloat("offY", 0f)
    private val offEdge = FloatArray(4) { prefs.getFloat("offEdge$it", 0f) }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val cBg = Color.parseColor("#121314")
    private val cVial = Color.parseColor("#2E3B1F")
    private val cVialLevel = Color.parseColor("#33691E")
    private val cLine = Color.parseColor("#E0E0E0")
    private val cGood = Color.parseColor("#66BB6A")
    private val cNear = Color.parseColor("#FFCA28")
    private val cFar = Color.parseColor("#FF7043")
    private val cDim = Color.parseColor("#9E9E9E")

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = cLine
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cDim
        textAlign = Paint.Align.CENTER
        textSize = dp(15f)
    }

    /** Nyers gyorsulásmérő-adat. Aluláteresztő szűrővel simítjuk. */
    fun onAccel(x: Float, y: Float, z: Float) {
        if (frozen) return
        if (!hasData) {
            gx = x; gy = y; gz = z; hasData = true
        } else {
            val a = 0.12f
            gx += a * (x - gx)
            gy += a * (y - gy)
            gz += a * (z - gz)
        }
        compute()
        invalidate()
    }

    private fun deg(rad: Double) = Math.toDegrees(rad).toFloat()

    private fun rawFlatX() = deg(atan2(gx.toDouble(), gz.toDouble()))
    private fun rawFlatY() = deg(atan2(gy.toDouble(), gz.toDouble()))
    private fun rawEdge(): Pair<Int, Float> {
        val theta = deg(atan2(gx.toDouble(), gy.toDouble())) // 0 = álló portré
        val q = Math.floorMod((theta / 90f).roundToInt(), 4)
        var dev = theta - (theta / 90f).roundToInt() * 90f
        if (dev > 45f) dev -= 90f
        if (dev < -45f) dev += 90f
        return q to dev
    }

    private fun compute() {
        val g = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.1f)
        // Hiszterézis, hogy a két mód ne villogjon a határon
        val zr = abs(gz) / g
        mode = when (mode) {
            Mode.FLAT -> if (zr < 0.55f) Mode.EDGE else Mode.FLAT
            Mode.EDGE -> if (zr > 0.70f) Mode.FLAT else Mode.EDGE
        }
        angleX = rawFlatX() - offX
        angleY = rawFlatY() - offY
        val (q, dev) = rawEdge()
        edgeQuarter = q
        edgeAngle = dev - offEdge[q]

        val level = isLevel()
        if (level != wasLevel) {
            wasLevel = level
            onLevelChanged?.invoke(level)
        }
    }

    fun isLevel(): Boolean = when (mode) {
        Mode.FLAT -> abs(angleX) <= tolerance && abs(angleY) <= tolerance
        Mode.EDGE -> abs(edgeAngle) <= tolerance
    }

    /** A jelenlegi helyzet legyen a nulla (az aktuális módra). */
    fun calibrate() {
        if (!hasData) return
        val e = prefs.edit()
        if (mode == Mode.FLAT) {
            offX = rawFlatX(); offY = rawFlatY()
            e.putFloat("offX", offX).putFloat("offY", offY)
        } else {
            val (q, dev) = rawEdge()
            offEdge[q] = dev
            e.putFloat("offEdge$q", dev)
        }
        e.apply()
        compute(); invalidate()
    }

    fun resetCalibration() {
        offX = 0f; offY = 0f
        offEdge.fill(0f)
        val e = prefs.edit()
        e.remove("offX").remove("offY")
        for (i in 0..3) e.remove("offEdge$i")
        e.apply()
        compute(); invalidate()
    }

    private fun colorFor(maxAbs: Float) = when {
        maxAbs <= tolerance -> cGood
        maxAbs <= 1f -> cNear
        else -> cFar
    }

    private fun fmt(v: Float, digits: Int = 1): String {
        val s = String.format(java.util.Locale("hu", "HU"), "%.${digits}f", v)
        return if (s == "-0,0" || s == "-0,00") s.substring(1) else s
    }

    private fun slopeLines(angle: Float): String {
        val t = tan(Math.toRadians(abs(angle).toDouble())).toFloat()
        return "${fmt(t * 100f)} %   ·   ${fmt(t * 1000f, 0)} mm/m"
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(cBg)
        if (mode == Mode.FLAT) drawFlat(canvas) else drawEdge(canvas)
        if (frozen) {
            small.color = cNear
            canvas.drawText("■ RÖGZÍTVE", width / 2f, dp(28f), small)
            small.color = cDim
        }
    }

    private fun drawFlat(c: Canvas) {
        val cx = width / 2f
        val r = min(width, height) * 0.40f
        val cy = dp(40f) + r

        val maxAbs = maxOf(abs(angleX), abs(angleY))
        val col = colorFor(maxAbs)

        fill.color = if (maxAbs <= tolerance) cVialLevel else cVial
        c.drawCircle(cx, cy, r, fill)
        stroke.color = cLine
        c.drawCircle(cx, cy, r, stroke)

        // Gyűrűk: 1°, 3°, 6° (a skála 10°-ig tart)
        val maxDeg = 10f
        stroke.strokeWidth = dp(1f)
        stroke.color = Color.argb(110, 255, 255, 255)
        for (d in floatArrayOf(1f, 3f, 6f)) c.drawCircle(cx, cy, r * d / maxDeg, stroke)
        c.drawLine(cx - r, cy, cx + r, cy, stroke)
        c.drawLine(cx, cy - r, cx, cy + r, stroke)
        stroke.strokeWidth = dp(2f)

        // A buborék a magasabb oldal felé mozdul
        var bx = (angleX / maxDeg) * r
        var by = (-angleY / maxDeg) * r
        val br = r * 0.13f
        val dist = hypot(bx, by)
        val lim = r - br
        if (dist > lim) { bx *= lim / dist; by *= lim / dist }
        fill.color = Color.argb(235, 245, 255, 230)
        c.drawCircle(cx + bx, cy + by, br, fill)
        stroke.color = col
        stroke.strokeWidth = dp(3f)
        c.drawCircle(cx + bx, cy + by, br, stroke)
        stroke.strokeWidth = dp(2f)

        // Célkör
        stroke.color = cGood
        c.drawCircle(cx, cy, br * 1.15f, stroke)

        // Kijelzés
        var ty = cy + r + dp(64f)
        text.color = col
        text.textSize = dp(46f)
        c.drawText("${fmt(maxAbs)}°", cx, ty, text)
        ty += dp(34f)
        text.textSize = dp(20f)
        text.color = Color.WHITE
        c.drawText("X: ${fmt(angleX)}°     Y: ${fmt(angleY)}°", cx, ty, text)
        ty += dp(26f)
        c.drawText(slopeLines(maxAbs), cx, ty, small)
        ty += dp(22f)
        c.drawText("Fekvő mód – tedd a telefont a felületre", cx, ty, small)
    }

    private fun drawEdge(c: Canvas) {
        c.save()
        // Úgy forgatjuk, hogy a lent lévő él legyen a "talaj"
        val rot = when (edgeQuarter) { 0 -> 0f; 1 -> 90f; 2 -> 180f; else -> -90f }
        c.rotate(rot, width / 2f, height / 2f)
        val swapped = edgeQuarter == 1 || edgeQuarter == 3
        val w = if (swapped) height.toFloat() else width.toFloat()
        val h = if (swapped) width.toFloat() else height.toFloat()
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        val cx = left + w / 2f

        val col = colorFor(abs(edgeAngle))

        // Cső
        val tubeW = w * 0.82f
        val tubeH = min(dp(70f), h * 0.18f)
        val tubeCy = top + h * 0.38f
        val rect = RectF(cx - tubeW / 2, tubeCy - tubeH / 2, cx + tubeW / 2, tubeCy + tubeH / 2)
        fill.color = if (abs(edgeAngle) <= tolerance) cVialLevel else cVial
        c.drawRoundRect(rect, tubeH / 2, tubeH / 2, fill)
        stroke.color = cLine
        c.drawRoundRect(rect, tubeH / 2, tubeH / 2, stroke)

        val maxDeg = 10f
        val bw = tubeH * 1.5f
        val half = tubeW / 2 - bw / 2 - dp(4f)
        val bx = (edgeAngle / maxDeg * half).coerceIn(-half, half)

        // Jelölővonalak (a buborék szélességénél)
        stroke.color = cGood
        c.drawLine(cx - bw / 2 - dp(3f), rect.top - dp(8f), cx - bw / 2 - dp(3f), rect.bottom + dp(8f), stroke)
        c.drawLine(cx + bw / 2 + dp(3f), rect.top - dp(8f), cx + bw / 2 + dp(3f), rect.bottom + dp(8f), stroke)
        // Fokbeosztás
        stroke.strokeWidth = dp(1f)
        stroke.color = Color.argb(110, 255, 255, 255)
        for (d in 1..9) {
            val off = d / maxDeg * half
            val len = if (d % 5 == 0) tubeH * 0.35f else tubeH * 0.18f
            c.drawLine(cx + off, rect.bottom, cx + off, rect.bottom - len, stroke)
            c.drawLine(cx - off, rect.bottom, cx - off, rect.bottom - len, stroke)
        }
        stroke.strokeWidth = dp(2f)

        val bRect = RectF(cx + bx - bw / 2, tubeCy - tubeH * 0.36f, cx + bx + bw / 2, tubeCy + tubeH * 0.36f)
        fill.color = Color.argb(235, 245, 255, 230)
        c.drawOval(bRect, fill)
        stroke.color = col
        stroke.strokeWidth = dp(3f)
        c.drawOval(bRect, stroke)
        stroke.strokeWidth = dp(2f)

        var ty = rect.bottom + dp(70f)
        text.color = col
        text.textSize = dp(54f)
        c.drawText("${fmt(abs(edgeAngle))}°", cx, ty, text)
        ty += dp(32f)
        c.drawText(slopeLines(edgeAngle), cx, ty, small)
        ty += dp(22f)
        val dirTxt = when {
            abs(edgeAngle) <= tolerance -> "Vízszintes / függőleges ✓"
            edgeAngle > 0 -> "A jobb oldal van magasabban"
            else -> "A bal oldal van magasabban"
        }
        c.drawText(dirTxt, cx, ty, small)
        ty += dp(22f)
        c.drawText("Élen álló mód", cx, ty, small)
        c.restore()
    }
}
