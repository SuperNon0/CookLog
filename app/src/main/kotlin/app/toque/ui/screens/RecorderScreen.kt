package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.Weighing
import app.toque.ui.Form
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui

/**
 * « Ma recette en cours » : on cuisine librement, l'appli note. Les cuissons s'ajoutent seules quand
 * elles finissent ; ici, on ajoute ce qu'on pèse et ce qu'on fait à la main.
 */
class RecorderScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Ma recette en cours")
    override val section = Section.MANUAL
    private val rec get() = a.app.cuisine.recorder
    private lateinit var list: LinearLayout
    private lateinit var weight: TextView
    private lateinit var name: EditText
    private lateinit var gesture: EditText
    private lateinit var counted: EditText
    private lateinit var finish: LinearLayout
    private var zero: Int? = null
    private var net = 0
    private var shown = -1

    override fun build(): View {
        a.app.cuisine.startRecorder()
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(18))
        val left = Ui.vertical(c)
        list = Ui.vertical(c)
        left.addView(Ui.scroll(c, list), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        val end = Ui.horizontal(c)
        end.addView(Ui.button(c, tr("Abandonner"), Ui.Style.GHOST, height = 54, textSize = 16f) { giveUp() })
        end.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        finish = Ui.button(c, tr("Terminer la recette"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 54) { finishRecipe() }
        end.addView(finish)
        left.addView(end, Ui.lp(t = 12))
        root.addView(left, LinearLayout.LayoutParams(0, Ui.MATCH, 0.52f).apply { rightMargin = Ui.u(20) })

        val right = Ui.vertical(c)
        fun card(): LinearLayout = Ui.vertical(c).apply {
            background = Ui.carte()
            Ui.lift(this)
            setPadding(Ui.u(20), Ui.u(14), Ui.u(20), Ui.u(16))
        }
        fun add(card: LinearLayout, f: EditText, go: () -> Unit) {
            val row = Ui.horizontal(c)
            row.addView(f, LinearLayout.LayoutParams(0, Ui.u(52), 1f).apply { rightMargin = Ui.u(10) })
            row.addView(Ui.button(c, tr("Ajouter"), Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 52, textSize = 16f) { go() })
            card.addView(row, Ui.lp(t = 10))
        }
        val scale = card()
        scale.addView(Ui.label(c, tr("Ce que je pèse"), Ui.TEXT2, 12.5f))
        val row = Ui.horizontal(c)
        weight = Ui.text(c, "", 52f, Ui.TEXT, Ui.CHIFFRE)
        row.addView(weight, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(Ui.button(c, tr("Remettre à zéro"), Ui.Style.GHOST, height = 48, textSize = 16f) { zero = null; onSnapshot(a.snapshot) })
        scale.addView(row, Ui.lp(t = 4))
        name = Form.field(c, "", tr("Ingrédient (carottes, lait…)"))
        add(scale, name) { addWeigh() }
        right.addView(scale)

        val hand = card()
        hand.addView(Ui.label(c, tr("Ce que je compte"), Ui.TEXT2, 12.5f))
        counted = Form.field(c, "", tr("2 œufs, 1 pincée de sel…"))
        add(hand, counted) { take(counted) { rec?.ingredient(it) } }
        hand.addView(Ui.label(c, tr("Ce que je fais"), Ui.TEXT2, 12.5f), Ui.lp(t = 16))
        gesture = Form.field(c, "", tr("Racler les bords, laisser reposer…"))
        add(hand, gesture) { take(gesture) { rec?.gesture(it) } }
        right.addView(hand, Ui.lp(t = 14))
        right.addView(Ui.text(c, tr("Lancez vos cuissons depuis Cuisson ou Programmes, comme d'habitude : elles s'ajoutent ici avec leur durée réelle."), 15.5f, Ui.TEXT2)
            .apply { setLineSpacing(0f, 1.2f) }, Ui.lp(t = 16))
        val go = Ui.horizontal(c)
        go.addView(Ui.button(c, tr("Cuisson"), Ui.Style.SECONDARY, Icon.Kind.POT, height = 52, textSize = 16f) { a.open(Section.MANUAL) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        go.addView(Ui.button(c, tr("Programmes"), Ui.Style.SECONDARY, Icon.Kind.GRID, height = 52, textSize = 16f) { a.open(Section.PROGRAMS) })
        right.addView(go, Ui.lp(t = 12))
        root.addView(Ui.scroll(c, right), LinearLayout.LayoutParams(0, Ui.MATCH, 0.48f))
        return root
    }

    private fun take(f: EditText, add: (String) -> Unit) {
        val t = f.text.toString().trim()
        if (t.isEmpty()) return
        add(t)
        f.setText("")
        changed()
    }

    private fun changed() {
        a.hideKeyboard()
        a.app.cuisine.saveRecorder()
        paint()
    }

    private fun addWeigh() {
        val n = name.text.toString().trim()
        if (n.isEmpty()) { a.toast(tr("Écrivez d'abord le nom de l'ingrédient"), Ui.WARN, refus = true); return }
        if (rec?.weigh(n, net) != true) { a.toast(tr("Rien sur la balance, ou plus de %d g", Weighing.MAX_GRAMS), Ui.WARN, refus = true); return }
        name.setText("")
        zero = null
        changed()
        onSnapshot(a.snapshot)
    }

    override fun onShow() {
        if (rec == null) a.app.cuisine.startRecorder()
        zero = null
        paint()
        a.timerChanged()
    }

    private fun paint() {
        val r = rec ?: return
        shown = r.steps.size + r.ingredients.size * 1000
        list.removeAllViews()
        val loose = r.ingredients.filterIndexed { i, _ -> r.steps.none { it.ingredient == i } }
        if (loose.isNotEmpty()) list.addView(Ui.text(c, tr("Aussi : %s", loose.joinToString(", ")), 16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }, Ui.lp(b = 12))
        for ((i, s) in r.steps.withIndex()) {
            val row = Ui.horizontal(c)
            row.setPadding(Ui.u(14), Ui.u(6), Ui.u(6), Ui.u(6))
            row.minimumHeight = Ui.u(54)
            row.background = Ui.round(Ui.SURFACE, Ui.R_BOUTON, Ui.LINE, 1f)
            val icon = if (s.machine != null) Icon.Kind.POT else if (s.weigh != null) Icon.Kind.SCALE else Icon.Kind.PENCIL
            row.addView(Icon(c, icon, if (s.machine != null) Ui.ACCENT else Ui.TEXT2), LinearLayout.LayoutParams(Ui.u(22), Ui.u(22)).apply { rightMargin = Ui.u(12) })
            val w = s.weigh
            row.addView(Ui.ellipsize(Ui.text(c, if (w != null) tr("%d g", w.grams) + " " + w.label else s.text, 17f, Ui.TEXT), 2), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val x = Ui.button(c, "", Ui.Style.GHOST, Icon.Kind.CLOSE, height = 44) { r.removeStep(i); changed() }
            x.contentDescription = tr("Supprimer")
            row.addView(x)
            list.addView(row, Ui.lp(b = 8))
        }
        if (r.empty) list.addView(Ui.text(c, tr("Cuisinez : chaque pesée, chaque geste et chaque cuisson deviendra une étape. Tout est gardé, même si le robot s'éteint."), 18f, Ui.TEXT2)
            .apply { setLineSpacing(0f, 1.25f) }, Ui.lp(t = 8))
        Ui.setButtonEnabled(finish, !r.empty)
    }

    override fun onSnapshot(s: Snapshot) {
        // Une cuisson vient de s'ajouter.
        rec?.let { if (it.steps.size + it.ingredients.size * 1000 != shown) paint() }
        if (!s.hasSample) { weight.text = "—"; net = 0; return }
        if (s.busy) { weight.text = "—"; net = 0; zero = null; return }
        val z = zero ?: s.weightG.also { zero = it }
        net = maxOf(0, s.weightG - z)
        weight.text = tr("%d g", net)
    }

    private fun finishRecipe() {
        if (a.snapshot.busy) { a.toast(tr("Une cuisson tourne encore : attendez la fin pour qu'elle soit notée"), Ui.WARN, refus = true); return }
        val r = rec ?: return
        // Le brouillon est écrit avant de fermer l'enregistrement : rien ne se perd entre les deux.
        val d = a.app.recipeLog.store.putDraft(r.draft(""))
        a.app.cuisine.stopRecorder()
        a.timerChanged()
        a.replace(RecipeEditScreen(a, d))
    }

    private fun giveUp() {
        fun go() {
            a.app.cuisine.stopRecorder()
            a.timerChanged()
            a.back()
        }
        if (rec?.empty != false) go()
        else a.confirm(tr("Abandonner cette recette ?"), tr("Ce qui a été noté sera perdu."), tr("Abandonner"), tr("Continuer"), danger = true) { go() }
    }
}
