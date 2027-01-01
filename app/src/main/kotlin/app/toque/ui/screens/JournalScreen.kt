package app.toque.ui.screens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.toque.core.cooking.CookEntry
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.recipes.StepProgram
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.isSmart
import app.toque.ui.tap
import java.text.SimpleDateFormat
import java.util.Date

/** Carnet de cuisson : les dernières cuissons, leur courbe de température, et de quoi les refaire. */
class JournalScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Carnet de cuisson")
    override val section = Section.MANUAL
    private lateinit var list: LinearLayout
    private lateinit var detail: LinearLayout
    private var selected: CookEntry? = null

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(18))
        list = Ui.vertical(c)
        root.addView(Ui.scroll(c, list), LinearLayout.LayoutParams(0, Ui.MATCH, 0.42f).apply { rightMargin = Ui.u(18) })
        detail = Ui.vertical(c)
        detail.background = Ui.carte()
        Ui.lift(detail)
        detail.setPadding(Ui.u(24), Ui.u(20), Ui.u(24), Ui.u(20))
        root.addView(detail, LinearLayout.LayoutParams(0, Ui.MATCH, 0.58f))
        return root
    }

    override fun onShow() { paint() }

    private fun paint() {
        val all = a.app.cuisine.journal.entries
        if (selected !in all) selected = all.firstOrNull()
        list.removeAllViews()
        for (e in all) {
            val row = Ui.vertical(c)
            row.setPadding(Ui.u(18), Ui.u(11), Ui.u(18), Ui.u(11))
            val on = e === selected
            row.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT_SOFT else Ui.SURFACE, Ui.R_BOUTON, if (on) Ui.ACCENT else Ui.LINE, 1f), Ui.R_BOUTON)
            row.addView(Ui.ellipsize(Ui.text(c, e.label, 17f, Ui.TEXT, Ui.MEDIUM)))
            row.addView(Ui.ellipsize(Ui.text(c, day(e) + " · " + Ui.duration((e.ms / 1000).toInt()) + if (e.end == CookEntry.End.DONE) "" else " · " + end(e), 14.5f, Ui.TEXT2)), Ui.lp(t = 3))
            row.isClickable = true
            row.tap { selected = e; paint() }
            list.addView(row, Ui.lp(b = 8))
        }
        if (all.isNotEmpty()) list.addView(Ui.button(c, tr("Tout effacer"), Ui.Style.GHOST, height = 46, textSize = 15.5f) {
            a.confirm(tr("Effacer le carnet ?"), tr("Les %d cuissons notées seront perdues.", all.size), tr("Effacer"), danger = true) { a.app.cuisine.clearCooks(); paint() }
        }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 6))
        show(selected)
    }

    private fun day(e: CookEntry): String =
        if (e.at < 1_600_000_000_000L) tr("date inconnue") else SimpleDateFormat("d MMM HH:mm", I18n.locale).format(Date(e.at))

    private fun end(e: CookEntry) = when (e.end) {
        CookEntry.End.DONE -> tr("Terminé")
        CookEntry.End.STOPPED -> tr("Arrêté avant la fin")
        CookEntry.End.CUT -> tr("Interrompu par une coupure")
    }

    private fun show(e: CookEntry?) {
        detail.removeAllViews()
        if (e == null) {
            val box = Ui.vertical(c, Gravity.CENTER)
            box.addView(Ui.badge(c, Icon.Kind.BOOK, Ui.TEXT2, Ui.SURFACE2, 60))
            box.addView(Ui.text(c, tr("Vos cuissons s'écriront ici toutes seules, avec leur courbe de température."), 17f, Ui.TEXT2)
                .apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f) }, Ui.lp(t = 14))
            detail.addView(box, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
            return
        }
        detail.addView(Ui.ellipsize(Ui.title(c, e.label, 25f), 2))
        detail.addView(Ui.text(c, day(e) + " · " + end(e) + if (e.reason.isEmpty()) "" else " (" + e.reason + ")", 15.5f, if (e.end == CookEntry.End.DONE) Ui.OK else Ui.WARN), Ui.lp(t = 4))
        val m = e.machine
        detail.addView(Ui.text(c, (if (m == null) "" else tr("Réglage : %s", m.summary) + "\n") + tr("Durée réelle : %s", Ui.duration((e.ms / 1000).toInt())), 16.5f, Ui.TEXT).apply { setLineSpacing(0f, 1.25f) }, Ui.lp(t = 12))
        detail.addView(Ui.label(c, tr("Température du bol"), Ui.TEXT2, 12.5f), Ui.lp(t = 18, b = 8))
        if (e.temps.size < 3) detail.addView(Ui.text(c, tr("Pas assez de relevés pour une courbe."), 15.5f, Ui.TEXT3), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        else detail.addView(TempCurve(c, e, a.isSmart()), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        val row = Ui.horizontal(c)
        row.addView(Ui.button(c, tr("Effacer"), Ui.Style.GHOST, height = 52, textSize = 16f) { a.app.cuisine.forgetCook(e); paint() })
        row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        val r = if (e.recipeId.isEmpty()) null else a.app.recipes.get(e.recipeId)
        if (r != null) row.addView(Ui.button(c, tr("Voir la recette"), Ui.Style.SECONDARY, Icon.Kind.BOOK, height = 52, textSize = 16f) { a.push(RecipeScreen(a, r)) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        // Reprend les réglages ; c'est Démarrer, sur l'écran suivant, qui lance.
        if (m != null) row.addView(Ui.button(c, tr("Refaire"), Ui.Style.PRIMARY, Icon.Kind.REVERSE, height = 52) {
            if (m.program == StepProgram.MANUAL) a.push(ManualScreen(a, m))
            else {
                a.open(Section.PROGRAMS)
                (a.current as? ProgramsScreen)?.choisir(m)
            }
        })
        detail.addView(row, Ui.lp(t = 14))
    }
}

/** Courbe de température d'une cuisson. Sur le Smart, la base ne mesure rien sous 37 °C : la courbe part de là. */
class TempCurve(c: Context, private val e: CookEntry, private val smart: Boolean) : View(c) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Ui.uf(3f); color = Ui.HEAT; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val grid = Paint().apply { color = Ui.LINE; strokeWidth = Math.max(1f, Ui.uf(1f)) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.TEXT3; textSize = Ui.uf(13.5f); typeface = Ui.REGULAR }

    override fun onDraw(canvas: Canvas) {
        val low = if (smart) 37 else 20
        val temps = e.temps.map { maxOf(it, low) }
        val top = maxOf(60, (temps.max() + 19) / 20 * 20)
        val left = Ui.uf(52f)
        val right = width - Ui.uf(8f)
        val up = Ui.uf(10f)
        val down = height - Ui.uf(26f)
        fun y(t: Int) = down - (t - low) * (down - up) / (top - low)
        for (t in listOf(low) + (40..top step 20).filter { it - low >= 12 }) {
            canvas.drawLine(left, y(t), right, y(t), grid)
            canvas.drawText(if (t == low && smart) "<37°" else "$t°", Ui.uf(6f), y(t) + Ui.uf(5f), text)
        }
        val p = Path()
        for ((i, t) in temps.withIndex()) {
            val x = left + (right - left) * i / (temps.size - 1)
            if (i == 0) p.moveTo(x, y(t)) else p.lineTo(x, y(t))
        }
        canvas.drawPath(p, line)
        canvas.drawText("0", left, height - Ui.uf(5f), text)
        val end = Ui.duration((temps.size - 1) * e.everyS)
        canvas.drawText(end, right - text.measureText(end), height - Ui.uf(5f), text)
    }
}
