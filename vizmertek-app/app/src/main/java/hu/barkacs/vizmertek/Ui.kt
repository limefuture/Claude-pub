package hu.barkacs.vizmertek

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Kis segédfüggvények a kódból épített felülethez. */
object Ui {
    val BG = Color.parseColor("#121314")
    val CARD = Color.parseColor("#1E1F22")
    val ACCENT = Color.parseColor("#FFA726")
    val TEXT = Color.parseColor("#F2F2F2")
    val DIM = Color.parseColor("#A8A8A8")
    val FIELD = Color.parseColor("#2A2C30")

    val HU: Locale = Locale("hu", "HU")

    fun Context.dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics
    ).toInt()

    fun rounded(color: Int, radius: Float, ctx: Context) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = ctx.dp(radius).toFloat()
    }

    fun title(ctx: Context, s: String) = TextView(ctx).apply {
        text = s
        setTextColor(ACCENT)
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, ctx.dp(6f))
    }

    fun body(ctx: Context, s: String, color: Int = DIM, size: Float = 14f) = TextView(ctx).apply {
        text = s
        setTextColor(color)
        textSize = size
        setLineSpacing(0f, 1.15f)
    }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, 14f, ctx)
        val p = ctx.dp(16f)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = ctx.dp(12f) }
    }

    fun button(ctx: Context, s: String, primary: Boolean = false, onClick: () -> Unit) = Button(ctx).apply {
        text = s
        isAllCaps = false
        textSize = 14f
        setTextColor(if (primary) Color.BLACK else TEXT)
        background = rounded(if (primary) ACCENT else FIELD, 10f, ctx)
        minHeight = ctx.dp(44f)
        minimumHeight = ctx.dp(44f)
        setPadding(ctx.dp(10f), 0, ctx.dp(10f), 0)
        setOnClickListener { onClick() }
    }

    /** Számmező címkével. A tizedesvessző és a pont is elfogadott. */
    class NumField(ctx: Context, label: String, unit: String, default: String) {
        val view: LinearLayout
        val edit: EditText

        init {
            view = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ctx.dp(4f), 0, ctx.dp(4f))
            }
            view.addView(TextView(ctx).apply {
                text = label
                setTextColor(TEXT)
                textSize = 15f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            edit = EditText(ctx).apply {
                setText(default)
                setTextColor(TEXT)
                textSize = 16f
                gravity = Gravity.END
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
                background = rounded(FIELD, 8f, ctx)
                setPadding(ctx.dp(10f), ctx.dp(8f), ctx.dp(10f), ctx.dp(8f))
                setSelectAllOnFocus(true)
            }
            view.addView(edit, LinearLayout.LayoutParams(ctx.dp(110f), ViewGroup.LayoutParams.WRAP_CONTENT))
            view.addView(TextView(ctx).apply {
                text = unit
                setTextColor(DIM)
                textSize = 14f
                setPadding(ctx.dp(8f), 0, 0, 0)
            }, LinearLayout.LayoutParams(ctx.dp(48f), ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val value: Double
            get() = edit.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0

        fun onChange(f: () -> Unit) {
            edit.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = f()
            })
        }
    }

    fun fmt(v: Double, digits: Int = 1): String =
        if (v.isNaN() || v.isInfinite()) "–" else String.format(HU, "%,.${digits}f", v)

    fun spacer(ctx: Context, h: Float) = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(1, ctx.dp(h))
    }
}
