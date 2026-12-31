package hu.videovago

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Sits on top of the video: draws the crop frame and handles the gestures of the preview
 * (two fingers: zoom and pan, one finger: drag, double tap: reset).
 */
class PreviewOverlayView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    /** Zoom by a factor around a point, then move; all in view pixels. */
    var onPinch: ((factor: Float, fx: Float, fy: Float, dx: Float, dy: Float) -> Unit)? = null
    var onDrag: ((dx: Float, dy: Float) -> Unit)? = null
    var onReset: (() -> Unit)? = null

    private val video = RectF()
    private var crop: RectF? = null
    private var label = ""

    private val density = resources.displayMetrics.density
    private val dim = Paint().apply { color = 0xB3000000.toInt() }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = Color.WHITE
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        setShadowLayer(3 * density, 0f, 0f, Color.BLACK)
    }

    fun show(videoRect: RectF, cropRect: RectF?, cropLabel: String) {
        video.set(videoRect)
        crop = cropRect
        label = cropLabel
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val r = crop ?: return
        c.drawRect(video.left, video.top, video.right, r.top, dim)
        c.drawRect(video.left, r.bottom, video.right, video.bottom, dim)
        c.drawRect(video.left, r.top, r.left, r.bottom, dim)
        c.drawRect(r.right, r.top, video.right, r.bottom, dim)
        c.drawRect(r, frame)
        // keep the label visible when zoomed in
        val x = r.centerX().coerceIn(40 * density, maxOf(40 * density, width - 40 * density))
        val y = minOf(r.bottom, height.toFloat()) - 10 * density
        c.drawText(label, x, y, text)
    }

    // ---------------------------------------------------------------- touch

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val taps = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            onReset?.invoke()
            return true
        }
    })
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var dragging = false
    private var pinched = false

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                pinched = false
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                pinched = true
                anchor(e, -1)
            }
            MotionEvent.ACTION_POINTER_UP -> anchor(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val oldX = lastX
                    val oldY = lastY
                    val oldSpan = lastSpan
                    anchor(e, -1)
                    val f = if (oldSpan > slop && lastSpan > slop) lastSpan / oldSpan else 1f
                    onPinch?.invoke(f, oldX, oldY, lastX - oldX, lastY - oldY)
                } else if (!pinched) {      // a finger left over from a pinch must not move the frame
                    if (!dragging && hypot(e.x - lastX, e.y - lastY) > slop) {
                        dragging = true
                        lastX = e.x
                        lastY = e.y
                    } else if (dragging) {
                        onDrag?.invoke(e.x - lastX, e.y - lastY)
                        lastX = e.x
                        lastY = e.y
                    }
                }
            }
        }
        return true
    }

    /** Remembers the middle and the distance of the first two fingers, leaving out a lifted one. */
    private fun anchor(e: MotionEvent, lifted: Int) {
        val idx = (0 until e.pointerCount).filter { it != lifted }
        val a = idx.getOrNull(0) ?: return
        val b = idx.getOrNull(1) ?: a
        lastX = (e.getX(a) + e.getX(b)) / 2
        lastY = (e.getY(a) + e.getY(b)) / 2
        lastSpan = hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b))
    }
}
