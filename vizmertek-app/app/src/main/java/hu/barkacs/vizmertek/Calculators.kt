package hu.barkacs.vizmertek

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import hu.barkacs.vizmertek.Ui.NumField
import hu.barkacs.vizmertek.Ui.dp
import hu.barkacs.vizmertek.Ui.fmt
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.max

/** Barkácskalkulátorok: festék, burkolat, lejtés, beton, tapéta. */
object Calculators {

    private fun calc(
        ctx: Context,
        parent: LinearLayout,
        title: String,
        desc: String,
        fields: List<NumField>,
        compute: () -> String,
    ) {
        val card = Ui.card(ctx)
        card.addView(Ui.title(ctx, title))
        card.addView(Ui.body(ctx, desc))
        card.addView(Ui.spacer(ctx, 8f))
        fields.forEach { card.addView(it.view) }
        val result = TextView(ctx).apply {
            setTextColor(Ui.TEXT)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(ctx.dp(12f), ctx.dp(12f), ctx.dp(12f), ctx.dp(12f))
            background = Ui.rounded(Ui.FIELD, 10f, ctx)
            setLineSpacing(0f, 1.2f)
        }
        card.addView(Ui.spacer(ctx, 10f))
        card.addView(result)
        val update = { result.text = try { compute() } catch (e: Exception) { "–" } }
        fields.forEach { it.onChange(update) }
        update()
        parent.addView(card)
    }

    fun build(ctx: Context): View {
        val scroll = ScrollView(ctx).apply { setBackgroundColor(Ui.BG) }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = ctx.dp(14f)
            setPadding(p, p, p, p)
        }
        scroll.addView(col)

        // --- Festék ---
        run {
            val l = NumField(ctx, "Helyiség hossza", "m", "4")
            val w = NumField(ctx, "Helyiség szélessége", "m", "3")
            val h = NumField(ctx, "Belmagasság", "m", "2,6")
            val doors = NumField(ctx, "Ajtók száma", "db", "1")
            val windows = NumField(ctx, "Ablakok száma", "db", "1")
            val coats = NumField(ctx, "Rétegek száma", "×", "2")
            val yieldF = NumField(ctx, "Kiadósság", "m²/l", "10")
            val ceiling = NumField(ctx, "Mennyezet is? (1 = igen)", "", "0")
            calc(ctx, col, "🎨 Festékszükséglet",
                "Ajtónként kb. 1,8 m², ablakonként kb. 1,5 m² felületet levon. A kiadósságot a festék dobozán találod.",
                listOf(l, w, h, doors, windows, coats, yieldF, ceiling)) {
                val walls = 2 * (l.value + w.value) * h.value
                val minus = doors.value * 1.8 + windows.value * 1.5
                val ceil = if (ceiling.value >= 1) l.value * w.value else 0.0
                val area = max(0.0, walls - minus) + ceil
                val liters = area * max(1.0, coats.value) / yieldF.value
                "Festendő felület: ${fmt(area)} m²\n" +
                    "Festék: ${fmt(liters)} l\n" +
                    "+10 % tartalékkal: ${fmt(liters * 1.1)} l"
            }
        }

        // --- Csempe / burkolat ---
        run {
            val a = NumField(ctx, "Felület hossza", "m", "3")
            val b = NumField(ctx, "Felület szélessége", "m", "2")
            val tl = NumField(ctx, "Lap hossza", "cm", "60")
            val tw = NumField(ctx, "Lap szélessége", "cm", "30")
            val joint = NumField(ctx, "Fugaszélesség", "mm", "3")
            val waste = NumField(ctx, "Vágási ráhagyás", "%", "10")
            val box = NumField(ctx, "Egy doboz tartalma", "m²", "1,44")
            calc(ctx, col, "🧱 Csempe, járólap, laminált",
                "Egyenes rakásnál 5–10 %, átlós rakásnál 15 % ráhagyás javasolt.",
                listOf(a, b, tl, tw, joint, waste, box)) {
                val area = a.value * b.value
                val tileArea = (tl.value / 100 + joint.value / 1000) * (tw.value / 100 + joint.value / 1000)
                val pcs = ceil(area / tileArea * (1 + waste.value / 100))
                val m2 = area * (1 + waste.value / 100)
                val boxes = if (box.value > 0) ceil(m2 / box.value) else Double.NaN
                "Felület: ${fmt(area, 2)} m²\n" +
                    "Lapok: ${fmt(pcs, 0)} db\n" +
                    "Ráhagyással: ${fmt(m2, 2)} m²\n" +
                    "Dobozok: ${fmt(boxes, 0)} db"
            }
        }

        // --- Lejtés ---
        run {
            val len = NumField(ctx, "Távolság", "m", "2")
            val pct = NumField(ctx, "Lejtés", "%", "2")
            calc(ctx, col, "📐 Lejtés → szintkülönbség",
                "Pl. zuhanyzó, erkély, járda vagy cső esése. A vízmérték is mutatja a lejtést %-ban és mm/m-ben.",
                listOf(len, pct)) {
                val dropCm = len.value * pct.value // m * % = cm
                val angle = Math.toDegrees(atan(pct.value / 100))
                "Szintkülönbség: ${fmt(dropCm, 1)} cm (${fmt(dropCm * 10, 0)} mm)\n" +
                    "Szög: ${fmt(angle, 2)}°\n" +
                    "Méterenként: ${fmt(pct.value * 10, 0)} mm/m"
            }
        }

        run {
            val len = NumField(ctx, "Távolság", "m", "2")
            val drop = NumField(ctx, "Szintkülönbség", "cm", "3")
            calc(ctx, col, "📐 Szintkülönbség → lejtés",
                "Ha tudod, mennyit esik a felület, kiszámolja a lejtést.",
                listOf(len, drop)) {
                val pct = drop.value / len.value
                "Lejtés: ${fmt(pct, 2)} %\n" +
                    "Szög: ${fmt(Math.toDegrees(atan(pct / 100)), 2)}°\n" +
                    "Méterenként: ${fmt(pct * 10, 1)} mm/m"
            }
        }

        // --- Beton / esztrich ---
        run {
            val l = NumField(ctx, "Hossz", "m", "2")
            val w = NumField(ctx, "Szélesség", "m", "1")
            val t = NumField(ctx, "Vastagság", "cm", "10")
            val bag = NumField(ctx, "Zsák kihozatala", "l", "12,5")
            calc(ctx, col, "🪣 Beton, esztrich, aljzat",
                "Egy 25 kg-os szárazbeton-zsákból kb. 12–13 liter kész beton lesz (nézd meg a zsákon). " +
                    "Helyszíni keveréshez 1 m³ C16 betonhoz kb. 300 kg cement, 0,6 m³ homok és 0,8 m³ kavics kell.",
                listOf(l, w, t, bag)) {
                val m3 = l.value * w.value * t.value / 100
                val bags = ceil(m3 * 1000 * 1.05 / bag.value)
                "Térfogat: ${fmt(m3, 3)} m³ (${fmt(m3 * 1000, 0)} l)\n" +
                    "Zsák (+5 %): ${fmt(bags, 0)} db\n" +
                    "Cement helyszíni keveréshez: ~${fmt(m3 * 300, 0)} kg"
            }
        }

        // --- Tapéta ---
        run {
            val perim = NumField(ctx, "Falak teljes hossza", "m", "14")
            val h = NumField(ctx, "Belmagasság", "m", "2,6")
            val rw = NumField(ctx, "Tekercs szélessége", "cm", "53")
            val rl = NumField(ctx, "Tekercs hossza", "m", "10,05")
            val rep = NumField(ctx, "Mintaismétlődés", "cm", "0")
            calc(ctx, col, "🧻 Tapéta",
                "A nyílászárókat nem vonja le – a maradék a javításokra jó.",
                listOf(perim, h, rw, rl, rep)) {
                val strips = ceil(perim.value / (rw.value / 100))
                val stripLen = h.value + 0.1 + rep.value / 100
                val perRoll = kotlin.math.floor(rl.value / stripLen)
                val rolls = ceil(strips / perRoll)
                "Csíkok: ${fmt(strips, 0)} db (${fmt(stripLen, 2)} m)\n" +
                    "Tekercsenként: ${fmt(perRoll, 0)} csík\n" +
                    "Tekercs: ${fmt(rolls, 0)} db"
            }
        }

        return scroll
    }
}
