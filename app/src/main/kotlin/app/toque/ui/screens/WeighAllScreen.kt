package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.Quantities
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.WeighState
import app.toque.core.recipes.WeighTarget
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.WeighSession
import app.toque.ui.tap

/** Tout peser avant de commencer : les ingrédients pesables l'un après l'autre, chacun dans son récipient. [recipe] déjà multipliée. */
class WeighAllScreen(a: MainActivity, private val recipe: Recipe) : Screen(a) {
    override val title = tr("Tout peser")
    override val section = Section.RECIPES
    override val subtitle: String get() = tr("%d sur %d", done.size, targets.size) + " · " + recipe.title
    private val targets: List<WeighTarget> = Quantities.weighable(recipe.allIngredients).map { it.second }
    private val done = HashSet<Int>()
    private var index = 0
    private lateinit var list: LinearLayout
    private lateinit var session: WeighSession
    private lateinit var next: LinearLayout

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(18))
        list = Ui.vertical(c)
        val left = Ui.vertical(c)
        left.addView(Ui.scroll(c, list), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        val counted = recipe.allIngredients.size - targets.size
        if (counted > 0) left.addView(Ui.text(c, if (counted == 1) tr("Un autre ingrédient se compte (œufs, gousses, pincées) : préparez-le aussi.")
            else tr("%d autres ingrédients se comptent (œufs, gousses, pincées) : préparez-les aussi.", counted), 14.5f, Ui.TEXT3).apply { setLineSpacing(0f, 1.15f) }, Ui.lp(t = 8))
        root.addView(left, LinearLayout.LayoutParams(0, Ui.MATCH, 0.32f).apply { rightMargin = Ui.u(20) })

        session = WeighSession(a, targets[0])
        session.onState = { st -> highlight(st == WeighState.OK) }
        val mid = Ui.vertical(c)
        mid.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        mid.addView(session.info)
        mid.addView(Ui.text(c, tr("Récipient changé ? Appuyez sur Remettre à zéro."), 14.5f, Ui.TEXT3).apply { setLineSpacing(0f, 1.15f) }, Ui.lp(t = 12))
        mid.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        next = Ui.button(c, tr("Terminer la pesée"), Ui.Style.SECONDARY, Icon.Kind.CHEVRON, height = 60, iconAfter = true) { advance() }
        mid.addView(next)
        root.addView(mid, LinearLayout.LayoutParams(0, Ui.MATCH, 0.44f).apply { rightMargin = Ui.u(20) })
        root.addView(session.gaugeCard(230), LinearLayout.LayoutParams(Ui.u(230), Ui.MATCH))
        paint()
        return root
    }

    private fun highlight(on: Boolean) {
        next.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT else Ui.SURFACE2, Ui.R_BOUTON), Ui.R_BOUTON)
        Ui.buttonText(next)?.setTextColor(if (on) Ui.ON_ACCENT else Ui.TEXT)
        Ui.buttonIcon(next)?.color = if (on) Ui.ON_ACCENT else Ui.TEXT
    }

    private fun following(): Int? = (index + 1 until targets.size).firstOrNull { it !in done } ?: (0 until index).firstOrNull { it !in done }

    private fun advance() {
        done += index
        val n = following()
        if (n == null) {
            a.toast(tr("Tout est pesé"), Ui.OK)
            a.back()
        } else pick(n)
    }

    private fun pick(i: Int) {
        index = i
        session.apply(targets[i])
        highlight(false)
        paint()
    }

    private fun paint() {
        list.removeAllViews()
        for ((i, t) in targets.withIndex()) {
            val row = Ui.horizontal(c)
            row.setPadding(Ui.u(14), 0, Ui.u(16), 0)
            row.minimumHeight = Ui.u(52)
            row.background = Ui.pressable(Ui.round(if (i == index) Ui.ACCENT_SOFT else Ui.SURFACE, Ui.R_BOUTON, if (i == index) Ui.ACCENT else Ui.LINE, 1f), Ui.R_BOUTON)
            val col = t.info?.color ?: Ui.COOL
            if (i in done) row.addView(Icon(c, Icon.Kind.CHECK, Ui.OK), LinearLayout.LayoutParams(Ui.u(18), Ui.u(18)).apply { rightMargin = Ui.u(10) })
            else row.addView(View(c).apply { background = Ui.round(col, 8f, Ui.shade(col, 0.72f), 1.2f) }, LinearLayout.LayoutParams(Ui.u(16), Ui.u(16)).apply { rightMargin = Ui.u(12) })
            row.addView(Ui.ellipsize(Ui.text(c, t.label, 17f, if (i in done) Ui.TEXT3 else Ui.TEXT)), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(Ui.text(c, WeighSession.format(t.amount, t.unit) + " " + t.unit.symbol, 17f, if (t.tooHeavy) Ui.WARN else Ui.TEXT2), Ui.lp(Ui.WRAP, Ui.WRAP, l = 8))
            row.isClickable = true
            row.tap { pick(i) }
            list.addView(row, Ui.lp(b = 8))
        }
        val n = following()
        Ui.buttonText(next)?.text = if (n == null) tr("Terminer la pesée") else tr("Ensuite : %s", targets[n].label)
        a.refreshTitle()
    }

    override fun onSnapshot(s: Snapshot) = session.update(s)
    override fun onKnob(delta: Int): Boolean {
        val i = (index + delta).coerceIn(0, targets.size - 1)
        // Au bout de la liste, on ne refait pas le zéro de la pesée en cours.
        if (i != index) pick(i)
        return true
    }
    override fun onKnobPress(): Boolean { advance(); return true }
}
