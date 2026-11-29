package hu.barkacs.vizmertek

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import hu.barkacs.vizmertek.Ui.dp

/** Segédlet: gyakran keresett barkácsadatok táblázatban. */
object Reference {

    private fun table(ctx: Context, parent: LinearLayout, title: String, note: String?, rows: List<List<String>>) {
        val card = Ui.card(ctx)
        card.addView(Ui.title(ctx, title))
        note?.let { card.addView(Ui.body(ctx, it)); card.addView(Ui.spacer(ctx, 8f)) }
        rows.forEachIndexed { i, cells ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(ctx.dp(6f), ctx.dp(7f), ctx.dp(6f), ctx.dp(7f))
                if (i == 0) background = Ui.rounded(Ui.FIELD, 6f, ctx)
            }
            cells.forEachIndexed { j, s ->
                row.addView(TextView(ctx).apply {
                    text = s
                    textSize = 14f
                    setTextColor(if (i == 0) Ui.ACCENT else if (j == 0) Ui.TEXT else Ui.DIM)
                    gravity = if (j == 0) Gravity.START else Gravity.CENTER_HORIZONTAL
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, if (j == 0) 1.2f else 1f))
            }
            card.addView(row)
        }
        parent.addView(card)
    }

    private fun tips(ctx: Context, parent: LinearLayout, title: String, items: List<String>) {
        val card = Ui.card(ctx)
        card.addView(Ui.title(ctx, title))
        items.forEach {
            card.addView(Ui.body(ctx, "•  $it", Ui.TEXT, 14f).apply {
                setPadding(0, ctx.dp(3f), 0, ctx.dp(3f))
            })
        }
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

        table(ctx, col, "🔩 Tipli – fúrószár – csavar",
            "A fúrószár átmérője egyezzen a tipliével. A furat legyen 5–10 mm-rel mélyebb a tipli hosszánál.",
            listOf(
                listOf("Tipli", "Fúrószár", "Csavar", "Mire"),
                listOf("5 mm", "5 mm", "2,5–3,5", "képkeret, kis polc"),
                listOf("6 mm", "6 mm", "3,5–4,5", "kép, tükör, akasztó"),
                listOf("8 mm", "8 mm", "4,5–6", "polc, függöny-karnis"),
                listOf("10 mm", "10 mm", "6–8", "faliszekrény, TV-tartó"),
                listOf("12 mm", "12 mm", "8–10", "nehéz terhek"),
                listOf("14 mm", "14 mm", "10–12", "kazán, bojler"),
            ))

        table(ctx, col, "🧰 Menetfúrás előfúró (metrikus)",
            "Belső menet vágásához ennyivel fúrj elő. Átmenő furathoz a csavarnál 0,5–1 mm-rel nagyobb.",
            listOf(
                listOf("Menet", "Előfúró", "Átmenő", "Kulcs"),
                listOf("M3", "2,5 mm", "3,4 mm", "5,5"),
                listOf("M4", "3,3 mm", "4,5 mm", "7"),
                listOf("M5", "4,2 mm", "5,5 mm", "8"),
                listOf("M6", "5,0 mm", "6,6 mm", "10"),
                listOf("M8", "6,8 mm", "9,0 mm", "13"),
                listOf("M10", "8,5 mm", "11 mm", "16/17"),
                listOf("M12", "10,2 mm", "13,5 mm", "18/19"),
            ))

        table(ctx, col, "💧 Ajánlott lejtések",
            "Tájékoztató értékek – a gyártói és szabványi előírás az irányadó.",
            listOf(
                listOf("Hol", "Lejtés", "mm/m"),
                listOf("Zuhanyzó padló", "1–2 %", "10–20"),
                listOf("Erkély, terasz", "1,5–2 %", "15–20"),
                listOf("Járda, térkő", "1,5–2,5 %", "15–25"),
                listOf("Garázsbeálló", "2 %", "20"),
                listOf("Szennyvízcső DN100", "1–2 %", "10–20"),
                listOf("Szennyvízcső DN50", "2–3 %", "20–30"),
                listOf("Ereszcsatorna", "0,3–0,5 %", "3–5"),
                listOf("Lapostető (min.)", "2 %", "20"),
            ))

        table(ctx, col, "🪚 Melyik fal, milyen fúrás?",
            null,
            listOf(
                listOf("Anyag", "Fúrás", "Tipli"),
                listOf("Beton", "ütve, SDS", "univerzális"),
                listOf("Tömör tégla", "ütve", "univerzális"),
                listOf("Üreges tégla", "ütés nélkül!", "hosszú, üreges"),
                listOf("Pórusbeton (Ytong)", "ütés nélkül", "pórusbeton-tipli"),
                listOf("Gipszkarton", "ütés nélkül", "billenő / Molly"),
                listOf("Fa, OSB", "fafúró", "nem kell"),
                listOf("Csempe", "üvegfúró, lassan", "a fal szerint"),
            ))

        tips(ctx, col, "⚠️ Biztonság és praktikák", listOf(
            "Fúrás előtt vezetékkeresővel nézd meg a falat. Konnektortól és kapcsolótól függőlegesen és vízszintesen ne fúrj – ott gyakran vezeték fut.",
            "Elektromos munkához mindig kapcsold le a kismegszakítót, és fázisceruzával ellenőrizd.",
            "Csempébe fúrásnál tegyél egy darab festőszalagot a helyére, így nem csúszik meg a fúró.",
            "Mennyezetbe fúráskor egy papírpohár a fúrószáron felfogja a port.",
            "Képek felakasztásához a vízmérték élen álló módját használd: tedd a telefont a keret tetejére.",
            "A vízmértéket egy biztosan vízszintes felületen kalibráld (Kalibrálás gomb). A pontosságot úgy ellenőrizheted, hogy 180°-kal megfordítod: ugyanazt kell mutatnia.",
            "Védőszemüveg és porálarc fúráshoz, csiszoláshoz; hallásvédő ütvefúráshoz.",
        ))

        return scroll
    }
}
