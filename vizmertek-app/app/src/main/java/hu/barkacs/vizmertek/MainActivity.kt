package hu.barkacs.vizmertek

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import hu.barkacs.vizmertek.Ui.dp

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accel: Sensor? = null

    private lateinit var content: FrameLayout
    private lateinit var levelView: LevelView
    private lateinit var rulerView: RulerView
    private val tabs = mutableListOf<TextView>()
    private val pages = mutableListOf<View>()
    private var current = 0

    private val prefs by lazy { getSharedPreferences("app", Context.MODE_PRIVATE) }
    private var soundOn = true
    private var tone: ToneGenerator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        soundOn = prefs.getBoolean("sound", true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        pages += buildLevelPage()
        pages += buildRulerPage()
        pages += Calculators.build(this)
        pages += Reference.build(this)
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(-1, -1)); it.visibility = View.GONE }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.CARD)
        }
        listOf("◎\nVízmérték", "📏\nVonalzó", "🧮\nKalkulátor", "📋\nSegédlet").forEachIndexed { i, s ->
            val t = TextView(this).apply {
                text = s
                gravity = Gravity.CENTER
                textSize = 12f
                setPadding(0, dp(8f), 0, dp(8f))
                setOnClickListener { select(i) }
            }
            tabs += t
            bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(bar)
        setContentView(root)

        if (accel == null) {
            AlertDialog.Builder(this)
                .setMessage("Ezen az eszközön nincs gyorsulásmérő, ezért a vízmérték nem működik. A többi funkció használható.")
                .setPositiveButton("OK", null)
                .show()
        }
        select(savedInstanceState?.getInt("tab") ?: 0)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }

    private fun select(i: Int) {
        current = i
        pages.forEachIndexed { j, v -> v.visibility = if (j == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { j, t ->
            t.setTextColor(if (j == i) Ui.ACCENT else Ui.DIM)
            t.typeface = if (j == i) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        // A billentyűzet ne maradjon nyitva fülváltáskor
        currentFocus?.let {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
        updateSensor()
    }

    // ---------- Vízmérték ----------

    private fun buildLevelPage(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        levelView = LevelView(this)
        levelView.onLevelChanged = { level -> if (level) feedback() }
        page.addView(levelView, LinearLayout.LayoutParams(-1, 0, 1f))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(8f))
        }
        fun add(v: View) = row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = dp(4f); marginEnd = dp(4f)
        })
        add(Ui.button(this, "Kalibrálás", primary = true) { confirmCalibrate() })
        lateinit var hold: android.widget.Button
        hold = Ui.button(this, "Rögzítés") {
            levelView.frozen = !levelView.frozen
            hold.text = if (levelView.frozen) "Feloldás" else "Rögzítés"
        }
        add(hold)
        lateinit var snd: android.widget.Button
        snd = Ui.button(this, if (soundOn) "🔊 Hang" else "🔇 Hang") {
            soundOn = !soundOn
            prefs.edit().putBoolean("sound", soundOn).apply()
            snd.text = if (soundOn) "🔊 Hang" else "🔇 Hang"
        }
        add(snd)
        add(Ui.button(this, "Pontosság") { chooseTolerance() })
        page.addView(row)
        return page
    }

    private fun confirmCalibrate() {
        AlertDialog.Builder(this)
            .setTitle("Kalibrálás")
            .setMessage(
                "Tedd a telefont egy biztosan vízszintes felületre (vagy élére, ha élen álló módban vagy), " +
                    "és nyomd meg a Nullázás gombot. A jelenlegi helyzet lesz a 0°.\n\n" +
                    "Tipp: ha nincs biztosan vízszintes felület, jelöld meg a telefon helyét, olvasd le az értéket, " +
                    "fordítsd meg 180°-kal – a két érték átlaga a valódi dőlés."
            )
            .setPositiveButton("Nullázás") { _, _ -> levelView.calibrate() }
            .setNeutralButton("Gyári érték") { _, _ -> levelView.resetCalibration() }
            .setNegativeButton("Mégse", null)
            .show()
    }

    private fun chooseTolerance() {
        val values = floatArrayOf(0.1f, 0.2f, 0.5f, 1f)
        val labels = arrayOf("±0,1° (nagyon pontos)", "±0,2° (alap)", "±0,5°", "±1°")
        val cur = values.indexOfFirst { it == levelView.tolerance }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Mikor jelezzen vízszintest?")
            .setSingleChoiceItems(labels, cur) { d, which ->
                levelView.tolerance = values[which]
                prefs.edit().putFloat("tol", values[which]).apply()
                d.dismiss()
            }
            .show()
    }

    private fun feedback() {
        if (!soundOn) return
        try {
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        } catch (_: RuntimeException) { }
        val vib = getSystemService(VIBRATOR_SERVICE) as? Vibrator
        vib?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    // ---------- Vonalzó ----------

    private fun buildRulerPage(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rulerView = RulerView(this)
        page.addView(rulerView, LinearLayout.LayoutParams(-1, 0, 1f))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(8f))
        }
        fun add(v: View, w: Float = 1f) = row.addView(v, LinearLayout.LayoutParams(0, -2, w).apply {
            marginStart = dp(4f); marginEnd = dp(4f)
        })
        val minus = Ui.button(this, "−") { rulerView.adjustScale(1 / 1.003f) }
        val plus = Ui.button(this, "+") { rulerView.adjustScale(1.003f) }
        val reset = Ui.button(this, "Gyári") { rulerView.resetScale() }
        lateinit var cal: android.widget.Button
        cal = Ui.button(this, "Kalibrálás", primary = true) {
            rulerView.cardMode = !rulerView.cardMode
            val on = rulerView.cardMode
            cal.text = if (on) "Kész" else "Kalibrálás"
            listOf(minus, plus, reset).forEach { it.visibility = if (on) View.VISIBLE else View.GONE }
        }
        val clear = Ui.button(this, "Törlés") { rulerView.clearMarkers() }
        listOf(minus, plus, reset).forEach { it.visibility = View.GONE }
        add(cal, 1.4f); add(minus, 0.6f); add(plus, 0.6f); add(reset); add(clear)
        page.addView(row)
        return page
    }

    // ---------- Szenzor ----------

    private var resumed = false

    override fun onResume() {
        super.onResume()
        resumed = true
        levelView.tolerance = prefs.getFloat("tol", 0.2f)
        updateSensor()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        updateSensor()
    }

    override fun onDestroy() {
        tone?.release(); tone = null
        super.onDestroy()
    }

    private var listening = false

    private fun updateSensor() {
        val want = resumed && current == 0 && accel != null
        if (want && !listening) {
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
            listening = true
        } else if (!want && listening) {
            sensorManager.unregisterListener(this)
            listening = false
        }
        // Mérés közben ne aludjon el a képernyő
        if (want) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onSensorChanged(event: SensorEvent) {
        levelView.onAccel(event.values[0], event.values[1], event.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
