package app.toque.ui.screens

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlIngredients
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipelog.RlSection
import app.toque.core.recipelog.RlStep
import app.toque.recipes.RecipeLogLink
import app.toque.ui.Form
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.tap

/**
 * Créer ou modifier une recette RecipeLog sur le robot : nom, ingrédients, parties et étapes. Rien
 * ne part avant « Enregistrer » ; si l'envoi échoue, le brouillon reste sur le robot.
 */
class RecipeEditScreen(a: MainActivity, private var draft: RlDraft) : Screen(a) {
    override val title = if (draft.id == null) tr("Nouvelle recette") else tr("Modifier la recette")
    override val section = Section.RECIPELOG
    override val subtitle: String get() = if (saving) tr("Enregistrement…") else message

    private val original = draft
    private val sections = ArrayList(draft.sections)
    private var stepsChanged = false
    private var saving = false
    private var leaving = false
    private var message = ""
    private lateinit var name: EditText
    private lateinit var category: EditText
    private lateinit var servings: EditText
    private lateinit var ingredients: IngredientBlocks
    private lateinit var list: LinearLayout
    private lateinit var info: TextView
    private lateinit var saveButton: LinearLayout

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(14))
        val body = Ui.horizontal(c, Gravity.TOP)

        val left = Ui.vertical(c)
        fun label(t: String, top: Int = 12) = left.addView(Ui.label(c, t, Ui.TEXT2, 12f), Ui.lp(t = top, b = 6))
        label(tr("Nom"), 0)
        name = Form.field(c, draft.title, tr("Riz au lait")).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        left.addView(name, Ui.lp(Ui.MATCH, Ui.u(52)))
        val row = Ui.horizontal(c, Gravity.BOTTOM)
        val catBox = Ui.vertical(c)
        catBox.addView(Ui.label(c, tr("Catégorie"), Ui.TEXT2, 12f), Ui.lp(b = 6))
        category = Form.field(c, draft.category, tr("Desserts"))
        catBox.addView(category, Ui.lp(Ui.MATCH, Ui.u(52)))
        row.addView(catBox, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(10) })
        val servBox = Ui.vertical(c)
        servBox.addView(Ui.label(c, tr("Parts"), Ui.TEXT2, 12f), Ui.lp(b = 6))
        servings = Form.field(c, if (draft.servings > 0) "${draft.servings}" else "", "4").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        servBox.addView(servings, Ui.lp(Ui.MATCH, Ui.u(52)))
        row.addView(servBox, LinearLayout.LayoutParams(Ui.u(84), Ui.WRAP))
        left.addView(row, Ui.lp(t = 12))
        label(tr("Ingrédients"))
        ingredients = IngredientBlocks(a, RlIngredients.items(draft))
        left.addView(ingredients.view, Ui.lp(b = 12))
        // Une fourchette (« 100 à 120 g ») ne passe pas par la liaison : le robot ne la voit même pas.
        if (draft.id != null) left.addView(Ui.text(c, tr("Si une quantité a une fourchette dans RecipeLog (100 à 120 g), enregistrer ici ne garde que la première valeur."), 14f, Ui.TEXT3)
            .apply { setLineSpacing(0f, 1.1f) }, Ui.lp(b = 12))
        body.addView(Ui.scroll(c, left), LinearLayout.LayoutParams(0, Ui.MATCH, 0.47f).apply { rightMargin = Ui.u(20) })

        list = Ui.vertical(c)
        list.setPadding(0, 0, 0, Ui.u(12))
        body.addView(Ui.scroll(c, list), LinearLayout.LayoutParams(0, Ui.MATCH, 0.53f))
        root.addView(body, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))

        val end = Ui.horizontal(c)
        info = Ui.ellipsize(Ui.text(c, "", 15f, Ui.WARN), 2)
        end.addView(info, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(14) })
        if (draft.key.isNotEmpty() && a.app.recipeLog.store.draft(draft.key) != null) {
            end.addView(Ui.button(c, tr("Supprimer le brouillon"), Ui.Style.GHOST, height = 54, textSize = 16f) { dropDraft() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        }
        saveButton = Ui.button(c, tr("Enregistrer dans RecipeLog"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 54) { save() }
        end.addView(saveButton)
        root.addView(end, Ui.lp(t = 10))
        paint()
        return root
    }

    // ------------------------------------------------------------------ étapes

    private fun paint() {
        list.removeAllViews()
        for ((i, sec) in sections.withIndex()) {
            // Une seule partie sans nom : la recette n'a pas de parties, rien à montrer.
            if (sections.size > 1 || sec.name.isNotEmpty()) list.addView(partHead(i, sec), Ui.lp(t = if (i == 0) 0 else 18, b = 8))
            for ((k, s) in sec.steps.withIndex()) list.addView(stepRow(i, k, s), Ui.lp(b = 8))
            list.addView(Ui.button(c, tr("Ajouter une étape"), Ui.Style.GHOST, Icon.Kind.PLUS, height = 46, textSize = 16f) { editStep(i, sections[i].steps.size) }, Ui.lp(Ui.WRAP, Ui.WRAP))
        }
        list.addView(Ui.button(c, tr("Ajouter une partie"), Ui.Style.GHOST, Icon.Kind.PLUS, height = 46, textSize = 16f) {
            change { sections += RlSection(tr("Partie %d", sections.size + 1)) }
        }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 12))
    }

    private fun change(edit: () -> Unit) {
        edit()
        stepsChanged = true
        paint()
    }

    private fun partHead(i: Int, sec: RlSection): View {
        val row = Ui.horizontal(c)
        val f = Form.field(c, sec.name, tr("Nom de la partie"))
        f.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c1: Int, a1: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c1: Int) {}
            override fun afterTextChanged(s: Editable?) {
                sections[i] = sections[i].copy(name = s?.toString().orEmpty())
                stepsChanged = true
            }
        })
        row.addView(f, LinearLayout.LayoutParams(0, Ui.u(48), 1f))
        if (sections.size > 1) row.addView(small(Icon.Kind.CLOSE, tr("Retirer la partie")) {
            // Les étapes ne sont pas perdues : elles rejoignent la partie voisine.
            change {
                val gone = sections.removeAt(i)
                val j = maxOf(0, i - 1)
                sections[j] = sections[j].copy(steps = if (i == 0) gone.steps + sections[j].steps else sections[j].steps + gone.steps)
            }
        })
        return row
    }

    private fun stepRow(i: Int, k: Int, s: RlStep): View {
        val row = Ui.horizontal(c)
        row.background = Ui.carte()
        row.setPadding(Ui.u(14), Ui.u(8), Ui.u(8), Ui.u(8))
        val col = Ui.vertical(c)
        val n = sections.take(i).sumOf { it.steps.size } + k + 1
        col.addView(Ui.ellipsize(Ui.text(c, "$n.  " + s.text.ifBlank { what(s) }, 16.5f, Ui.TEXT), 2))
        if (what(s).isNotEmpty() && s.text.isNotBlank()) col.addView(Ui.text(c, what(s), 14.5f, Ui.ACCENT, Ui.MEDIUM), Ui.lp(t = 3))
        col.isClickable = true
        col.contentDescription = tr("Modifier l'étape %d", n)
        col.tap { editStep(i, k) }
        row.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val last = i == sections.size - 1 && k == sections[i].steps.size - 1
        if (n > 1 || i > 0) row.addView(small(Icon.Kind.CHEVRON_DOWN, tr("Monter"), up = true) { change { move(i, k, -1) } })
        if (!last) row.addView(small(Icon.Kind.CHEVRON_DOWN, tr("Descendre")) { change { move(i, k, 1) } })
        row.addView(small(Icon.Kind.CLOSE, tr("Supprimer l'étape")) {
            a.confirm(tr("Supprimer l'étape %d ?", n), s.text.ifBlank { what(s) }, tr("Supprimer"), danger = true) {
                change { sections[i] = sections[i].copy(steps = sections[i].steps.filterIndexed { x, _ -> x != k }) }
            }
        })
        return row
    }

    private fun what(s: RlStep): String = s.machine?.summary ?: s.weigh?.let { (tr("Peser %d g", it.grams) + " " + it.label).trim() }
        ?: s.timer?.let { tr("Minuteur : %s", it.summary) } ?: s.other?.get("program")?.toString().orEmpty()

    private fun small(icon: Icon.Kind, label: String, up: Boolean = false, onClick: () -> Unit): View =
        Ui.button(c, "", Ui.Style.GHOST, icon, height = 42, textSize = 14f) { onClick() }.apply {
            contentDescription = label
            if (up) Ui.buttonIcon(this)?.rotation = 180f
        }.let { b -> LinearLayout(c).apply { setPadding(Ui.u(6), 0, 0, 0); addView(b) } }

    /** Au bord d'une partie, l'étape passe dans la partie voisine. */
    private fun move(i: Int, k: Int, by: Int) {
        val steps = ArrayList(sections[i].steps)
        val s = steps.removeAt(k)
        val to = k + by
        if (to in 0..steps.size) {
            steps.add(to, s)
            sections[i] = sections[i].copy(steps = steps)
            return
        }
        val j = i + by
        if (j !in sections.indices) return
        sections[i] = sections[i].copy(steps = steps)
        sections[j] = sections[j].copy(steps = if (by < 0) sections[j].steps + s else listOf(s) + sections[j].steps)
    }

    private fun editStep(i: Int, k: Int) {
        a.push(StepEditScreen(a, sections[i].steps.getOrNull(k), lines()) { s ->
            val steps = ArrayList(sections[i].steps)
            if (k < steps.size) steps[k] = s else steps += s
            change { sections[i] = sections[i].copy(steps = steps) }
        })
    }

    private fun lines(): List<String> = ingredients.items().map { it.text }.filter { it.isNotEmpty() }

    // ------------------------------------------------------------------ enregistrement

    private fun current(): RlDraft = draft.copy(title = name.text.toString().trim(), category = category.text.toString().trim(),
        servings = servings.text.toString().trim().toIntOrNull()?.coerceIn(0, 999) ?: 0, ingredients = lines(), items = ingredients.items(), sections = sections.toList())

    private val dirty: Boolean
        get() {
            val d = current()
            return stepsChanged || d.title != original.title || d.category != original.category || d.servings != original.servings || d.items.orEmpty().filter { it.name.isNotBlank() } != RlIngredients.items(original)
        }

    private fun save() {
        if (saving) return
        val d = current()
        val problem = d.problems().firstOrNull()
        if (problem != null) {
            info.text = (if (problem.first.isEmpty()) "" else tr("Étape %s", problem.first) + " : ") + problem.second
            return
        }
        a.hideKeyboard()
        busy(true)
        val link = a.app.recipeLog
        Thread {
            val r = link.save(d)
            view.post { saved(r) }
        }.start()
    }

    private fun busy(on: Boolean) {
        saving = on
        info.text = ""
        Ui.setButtonEnabled(saveButton, !on)
        if (a.current === this) a.refreshTitle()
    }

    private fun saved(r: RecipeLogLink.Saved) {
        busy(false)
        val shown = a.current === this
        when (r) {
            is RecipeLogLink.Saved.Done -> {
                leaving = true
                a.toast(tr("Enregistrée dans RecipeLog"), Ui.OK)
                if (shown) finish(r.recipe)
            }
            is RecipeLogLink.Saved.Conflict -> {
                draft = r.draft
                if (shown) a.replace(ConflictScreen(a, r.draft, r.server))
            }
            is RecipeLogLink.Saved.Kept -> {
                // Le prochain appui reprend ce brouillon, sans en créer un second.
                draft = r.draft
                stepsChanged = true
                info.text = r.message + "\n" + tr("Le brouillon est gardé sur le robot.")
            }
        }
    }

    /** Retour sur la fiche à jour, à la place de celle d'avant. */
    private fun finish(r: app.toque.core.recipes.Recipe) = a.backTo(RecipeScreen(a, r)) { it is RecipeScreen || it is RecipeEditScreen }

    private fun dropDraft() = a.confirm(tr("Supprimer le brouillon ?"), tr("La recette de RecipeLog ne change pas."), tr("Supprimer"), danger = true) {
        a.app.recipeLog.forget(draft)
        leaving = true
        a.back()
    }

    override fun canLeave(): Boolean {
        if (leaving) return true
        if (saving) return false
        if (!dirty) return true
        a.confirm(tr("Quitter sans enregistrer ?"), if (a.app.recipeLog.store.draft(draft.key) != null) tr("Le brouillon reste tel qu'au dernier envoi. Les changements faits depuis seront perdus.")
            else tr("Les changements seront perdus."), tr("Quitter"), tr("Continuer"), danger = true) {
            leaving = true
            a.back()
        }
        return false
    }
}

/** Recette changée des deux côtés : les deux versions côte à côte, et c'est la personne qui choisit. */
class ConflictScreen(a: MainActivity, private val mine: RlDraft, private val server: Map<String, Any?>) : Screen(a) {
    override val title = tr("Deux versions de la recette")
    override val section = Section.RECIPELOG
    override val subtitle = tr("Modifiée dans RecipeLog entre-temps, rien n'a été écrasé")
    private lateinit var buttons: List<LinearLayout>
    private lateinit var info: TextView

    override fun build(): View {
        val theirs = RlRecipes.draft(server)
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(14))
        val both = Ui.horizontal(c, Gravity.TOP)
        val l = RlRecipes.outline(mine)
        val r = RlRecipes.outline(theirs)
        val keepMine = Ui.button(c, tr("Garder celle du robot"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 54, textSize = 17f) { keepMine() }
        val keepTheirs = Ui.button(c, tr("Garder celle de RecipeLog"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 54, textSize = 17f) { keepTheirs() }
        buttons = listOf(keepMine, keepTheirs)
        both.addView(column(tr("Sur le robot"), l, r.toSet(), keepMine), LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = Ui.u(16) })
        both.addView(column(tr("Dans RecipeLog"), r, l.toSet(), keepTheirs), LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        root.addView(both, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        info = Ui.text(c, tr("Les différences sont en couleur. Avec Retour, votre version reste en brouillon sur le robot."), 15f, Ui.TEXT2)
        root.addView(info, Ui.lp(t = 10))
        return root
    }

    private fun column(head: String, lines: List<String>, other: Set<String>, button: View): View {
        val box = Ui.vertical(c)
        box.background = Ui.carte()
        Ui.lift(box)
        box.setPadding(Ui.u(20), Ui.u(16), Ui.u(20), Ui.u(16))
        box.addView(Ui.title(c, head, 22f))
        val text = Ui.vertical(c)
        for (line in lines) text.addView(Ui.text(c, line, 16f, if (line in other) Ui.TEXT2 else Ui.ACCENT, if (line in other) Ui.REGULAR else Ui.MEDIUM)
            .apply { setLineSpacing(0f, 1.12f) }, Ui.lp(t = 7))
        box.addView(Ui.scroll(c, text), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f).apply { topMargin = Ui.u(6); bottomMargin = Ui.u(12) })
        box.addView(button, Ui.lp())
        return box
    }

    private fun run(block: () -> RecipeLogLink.Saved?) {
        buttons.forEach { Ui.setButtonEnabled(it, false) }
        info.text = tr("Enregistrement…")
        Thread {
            val r = block()
            view.post {
                buttons.forEach { Ui.setButtonEnabled(it, true) }
                when (r) {
                    is RecipeLogLink.Saved.Done -> if (a.current === this) a.backTo(RecipeScreen(a, r.recipe)) { it is RecipeScreen || it is ConflictScreen }
                    // Encore changée pendant le choix : on montre la nouvelle.
                    is RecipeLogLink.Saved.Conflict -> if (a.current === this) a.replace(ConflictScreen(a, r.draft, r.server))
                    is RecipeLogLink.Saved.Kept -> info.text = r.message + " " + tr("Le brouillon est gardé sur le robot.")
                    null -> info.text = tr("Recette illisible.")
                }
            }
        }.start()
    }

    private fun keepMine() = run { a.app.recipeLog.save(mine.copy(version = RlRecipes.version(server))) }
    private fun keepTheirs() = run { a.app.recipeLog.accept(server, mine) }
}
