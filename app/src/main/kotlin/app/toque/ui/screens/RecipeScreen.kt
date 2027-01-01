package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.cooking.BowlVolume
import app.toque.core.i18n.I18n
import app.toque.core.i18n.tr
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipes.Ingredients
import app.toque.core.recipes.McOnline
import app.toque.core.recipes.Quantities
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.Scaling
import app.toque.core.recipes.Step
import app.toque.core.recipes.Weighing
import app.toque.recipes.Reviews
import app.toque.ui.Anim
import app.toque.ui.Icon
import app.toque.ui.ImageLoader
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.accelerateOnHold

/** Fiche recette : photo et actions à gauche ; ingrédients, étapes et avis à droite, en onglets. */
class RecipeScreen(a: MainActivity, private val base: Recipe, startFactor: Double = base.multiplier) : Screen(a) {
    /** Multiplicateur choisi pour cette cuisson ; la recette enregistrée ne change pas. */
    private var factor = Scaling.clamp(startFactor)
    private var recipe = Scaling.scale(base, factor)
    /** Identifiant dans RecipeLog, null pour une recette venue d'ailleurs. */
    private val siteId = RlRecipes.siteId(base.id)
    private lateinit var meta: LinearLayout
    private lateinit var scaleBox: LinearLayout
    override val title = recipe.title
    override val section = Section.RECIPES
    override val subtitle: String
        get() = listOf(recipe.category, if (recipe.totalMinutes > 0) Ui.minutes(recipe.totalMinutes) else "").filter { it.isNotBlank() }.joinToString(" · ")
    private lateinit var favButton: LinearLayout
    private lateinit var tabs: FrameLayout
    private lateinit var pane: FrameLayout
    private var tab = 0
    private val panes = HashMap<Int, View>()

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(18))

        // ---- colonne gauche
        val left = Ui.vertical(c)
        val header = FrameLayout(c)
        header.background = Ui.gradient(Ui.placeholderColors(recipe.title), 22f)
        header.addView(Icon(c, Icon.Kind.PLATE, Ui.placeholderInk).apply { strokeWidth = 1.2f }, Ui.flp(Ui.u(70), Ui.u(70), Gravity.CENTER))
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        header.addView(img, Ui.flp())
        header.clipToOutline = true
        header.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, Ui.uf(22f))
        }
        ImageLoader.load(img, a.app.recipes.imageFile(recipe.image), Ui.u(420))
        left.addView(header, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))

        meta = Ui.horizontal(c)
        refreshMeta()
        left.addView(meta, Ui.lp(t = 12))

        // Auteur et note du site.
        val byline = ArrayList<String>()
        if (recipe.author.isNotBlank()) byline += tr("Par %s", authorName(recipe.author))
        if (recipe.ratingCount > 0) byline += "★ " + tr("%s/5 · %d notes", rating(recipe.rating), recipe.ratingCount)
        if (byline.isNotEmpty()) {
            left.addView(Ui.ellipsize(Ui.text(c, byline.joinToString("   "), 14.5f, Ui.TEXT2)), Ui.lp(t = 10))
        }

        scaleBox = Ui.vertical(c)
        refreshScale()
        left.addView(scaleBox, Ui.lp(t = 12))

        val actions = Ui.horizontal(c)
        actions.addView(Ui.button(c, tr("Cuisiner"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 60, textSize = 20f) {
            a.push(CookScreen(a, base, 0, factor))
        }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(10) })
        favButton = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.STAR, height = 60, textSize = 22f) { toggleFavorite() }
        favButton.contentDescription = tr("Favori")
        actions.addView(favButton)
        if (siteId != null && a.app.recipeLog.canWrite) {
            val edit = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PENCIL, height = 60, textSize = 22f) { edit(siteId) }
            edit.contentDescription = tr("Modifier")
            actions.addView(edit, Ui.lp(Ui.WRAP, Ui.WRAP, l = 10))
        }
        left.addView(actions, Ui.lp(t = 14))
        val before = Ui.horizontal(c)
        if (Quantities.weighable(base.allIngredients).isNotEmpty()) before.addView(Ui.button(c, tr("Tout peser"), Ui.Style.SECONDARY, Icon.Kind.SCALE, height = 50, textSize = 16f) {
            a.push(WeighAllScreen(a, recipe))
        }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(10) })
        before.addView(Ui.button(c, tr("Prêt à…"), Ui.Style.SECONDARY, Icon.Kind.CLOCK, height = 50, textSize = 16f) {
            app.toque.ui.Feuilles.horaire(a, base, factor)
        }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        left.addView(before, Ui.lp(t = 10))
        root.addView(left, LinearLayout.LayoutParams(0, Ui.MATCH, 0.4f).apply { rightMargin = Ui.u(20) })

        // ---- colonne droite : onglets
        val right = Ui.vertical(c)
        tabs = FrameLayout(c)
        right.addView(tabs, Ui.lp(Ui.WRAP, Ui.WRAP))
        pane = FrameLayout(c)
        pane.background = Ui.carte()
        Ui.lift(pane)
        right.addView(pane, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f).apply { topMargin = Ui.u(12) })
        root.addView(right, LinearLayout.LayoutParams(0, Ui.MATCH, 0.6f))
        showTab(if (recipe.ingredients.isEmpty()) 1 else 0)
        refreshFavorite()
        return root
    }

    private fun edit(id: String) {
        val store = a.app.recipeLog.store
        // Un brouillon pas encore envoyé passe avant la copie de RecipeLog.
        val d = store.draft(id) ?: store.get(id)?.let { RlRecipes.draft(it) } ?: return
        a.push(RecipeEditScreen(a, d))
    }

    private fun refreshMeta() {
        meta.removeAllViews()
        if (recipe.totalMinutes > 0) meta.addView(Ui.chip(c, Ui.minutes(recipe.totalMinutes), Icon.Kind.CLOCK), Ui.lp(Ui.WRAP, Ui.WRAP, r = 7))
        if (recipe.servings > 0) meta.addView(Ui.chip(c, tr("%d pers.", recipe.servings), Icon.Kind.PLATE), Ui.lp(Ui.WRAP, Ui.WRAP, r = 7))
        // RecipeLog ne donne pas de difficulté.
        if (siteId == null) meta.addView(Ui.chip(c, when (recipe.difficulty) { 1 -> tr("Facile"); 2 -> tr("Moyen"); else -> tr("Difficile") }, Icon.Kind.STAR))
    }

    // ------------------------------------------------------------------ multiplicateur

    private fun refreshScale() {
        scaleBox.removeAllViews()
        val total = Scaling.totalGrams(base)
        // Rien à multiplier : ni ingrédient chiffré, ni pesée.
        if (total <= 0 && base.allIngredients.none { i -> i.qty.any { it.isDigit() } }) return
        val preset = PRESETS.indexOfFirst { Math.abs(it - factor) < 1e-6 }
        val options = ArrayList<Pair<Icon.Kind?, String>>()
        for (p in PRESETS) options += null to "×" + Scaling.label(p)
        if (total > 0) options += null to if (preset < 0) "×" + Scaling.label(factor) else tr("Masse…")
        scaleBox.addView(Ui.segmented(c, options, if (preset >= 0) preset else PRESETS.size) { i ->
            if (i < PRESETS.size) setFactor(PRESETS[i]) else { refreshScale(); chooseMass(total) }
        }, Ui.lp(Ui.WRAP, Ui.WRAP))
        if (!Scaling.isOne(factor)) scaleBox.addView(Ui.text(c, tr("Durées de la recette à ×1, vérifiez la cuisson."), 14.5f, Ui.WARN), Ui.lp(t = 8))
        when (BowlVolume.check(recipe)) {
            BowlVolume.Alert.FULL -> tr("Environ %s l si tout va dans le bol : il en tient %d au plus. Faites-le en plusieurs fois.", liters(BowlVolume.total(recipe)), BowlVolume.MAX_ML / 1000)
            BowlVolume.Alert.FAST_LIQUID -> tr("Environ %s l de liquide : à vitesse 10 ou en Turbo, %s l au plus, sinon ça déborde.", liters(BowlVolume.liquid(recipe)), liters(BowlVolume.MAX_FAST_LIQUID_ML))
            BowlVolume.Alert.NONE -> null
        }?.let { scaleBox.addView(Ui.ellipsize(Ui.text(c, it, 14.5f, Ui.DANGER).apply { setLineSpacing(0f, 1.1f) }, 3), Ui.lp(t = 6)) }
        val heavy = Scaling.tooHeavy(recipe)
        if (heavy.isNotEmpty()) {
            val names = heavy.take(2).joinToString(", ") { (if (it.label.isEmpty()) "" else it.label + " ") + tr("%d g", it.grams) }
            scaleBox.addView(Ui.ellipsize(Ui.text(c, tr("Plus de %d g : %s. À peser en plusieurs fois.", Weighing.MAX_GRAMS, names), 14.5f, Ui.DANGER), 2), Ui.lp(t = 6))
        }
    }

    private fun liters(ml: Int): String = String.format(I18n.locale, "%.1f", ml / 1000.0)

    private fun setFactor(f: Double) {
        factor = Scaling.clamp(f)
        recipe = Scaling.scale(base, factor)
        // Les avis ne dépendent pas des quantités.
        panes.remove(0)
        panes.remove(1)
        refreshMeta()
        refreshScale()
        showTab(tab)
    }

    /** Masse totale voulue : le multiplicateur s'en déduit. */
    private fun chooseMass(total: Int) {
        val low = Math.max(1, Math.ceil(total * Scaling.MIN).toInt())
        val high = Math.floor(total * Scaling.MAX).toInt()
        var grams = Math.round(total * factor).toInt().coerceIn(low, high)
        val card = Ui.vertical(c)
        card.background = Ui.feuille()
        card.setPadding(Ui.u(28), Ui.u(24), Ui.u(28), Ui.u(22))
        card.addView(Ui.title(c, tr("Masse totale voulue"), 25f))
        card.addView(Ui.text(c, tr("À ×1, les ingrédients en grammes ou en litres font environ %d g. Ceux qu'on compte (œufs, gousses…) ne sont pas dans ce total.", total),
            16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.2f) }, Ui.lp(t = 10))
        val value = Ui.text(c, "", 48f, Ui.TEXT, Ui.CHIFFRE).apply { gravity = Gravity.CENTER }
        val result = Ui.text(c, "", 17f, Ui.ACCENT, Ui.MEDIUM).apply { gravity = Gravity.CENTER }
        fun show() {
            value.text = tr("%d g", grams)
            result.text = "×" + Scaling.label(grams.toDouble() / total)
        }
        val row = Ui.horizontal(c)
        for (d in intArrayOf(-100, -10)) row.addView(massButton(d) { grams = (grams + d).coerceIn(low, high); show() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        val middle = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        middle.addView(value)
        middle.addView(result)
        row.addView(middle, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        for (d in intArrayOf(10, 100)) row.addView(massButton(d) { grams = (grams + d).coerceIn(low, high); show() }, Ui.lp(Ui.WRAP, Ui.WRAP, l = 8))
        card.addView(row, Ui.lp(t = 18, b = 22))
        val end = Ui.horizontal(c, Gravity.END or Gravity.CENTER_VERTICAL)
        end.addView(Ui.button(c, tr("Annuler"), Ui.Style.GHOST, height = 52) { a.closeOverlay() })
        end.addView(Ui.spacer(c, w = 12))
        end.addView(Ui.button(c, tr("Appliquer"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 52) {
            a.closeOverlay()
            setFactor(Scaling.factorFor(base, grams) ?: 1.0)
        })
        card.addView(end)
        show()
        a.showOverlay(card, 680)
    }

    /** « −100 », « +10 »… ; maintenu, le pas se répète. */
    private fun massButton(delta: Int, step: () -> Unit): View {
        val b = Ui.button(c, if (delta < 0) "−${-delta}" else "+$delta", Ui.Style.SECONDARY, height = 54, textSize = 18f) {}
        accelerateOnHold(b, step)
        return b
    }

    private fun showTab(i: Int) {
        tab = i
        tabs.removeAllViews()
        val opts = mutableListOf<Pair<Icon.Kind?, String>>(
            Icon.Kind.BOOK to tr("Ingrédients"),
            Icon.Kind.POT to tr("Étapes (%d)", recipe.steps.size),
        )
        val withReviews = McOnline.apiIdOf(recipe.id) != null
        if (withReviews) opts += Icon.Kind.STAR to tr("Avis")
        tabs.addView(Ui.segmented(c, opts, i) { showTab(it) })
        pane.removeAllViews()
        val v = panes.getOrPut(i) {
            when (i) {
                0 -> ingredientsPane()
                1 -> stepsPane()
                else -> reviewsPane()
            }
        }
        (v.parent as? FrameLayout)?.removeView(v)
        pane.addView(v, Ui.flp())
    }

    private fun ingredientsPane(): View {
        val ing = Ui.vertical(c)
        ing.setPadding(Ui.u(22), Ui.u(12), Ui.u(22), Ui.u(18))
        for (g in recipe.ingredients) {
            if (g.title.isNotBlank()) ing.addView(Ui.label(c, g.title, Ui.ACCENT, 12.5f), Ui.lp(t = 14, b = 2))
            for (i in g.items) {
                val row = Ui.horizontal(c, Gravity.CENTER_VERTICAL)
                val col = Ingredients.lookup(i.name)?.color
                val dot = View(c)
                dot.background = if (col != null) Ui.round(col, 7f, Ui.shade(col, 0.72f), 1.2f) else Ui.round(0, 7f, Ui.TEXT3, 1.4f)
                row.addView(dot, LinearLayout.LayoutParams(Ui.u(14), Ui.u(14)).apply { rightMargin = Ui.u(12) })
                val qty = listOf(i.qty, i.unit).filter { it.isNotBlank() }.joinToString(" ")
                if (qty.isNotEmpty()) row.addView(Ui.text(c, qty, 17f, Ui.TEXT, Ui.MEDIUM), Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
                row.addView(Ui.text(c, i.name + if (i.note.isNotBlank()) ", " + i.note else "", 17f, Ui.TEXT).apply { setLineSpacing(0f, 1.1f) },
                    LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
                ing.addView(row, Ui.lp(t = 10))
                ing.addView(Ui.divider(c), Ui.lp(Ui.MATCH, Math.max(1, Ui.u(1)), t = 10))
            }
        }
        if (recipe.ingredients.isEmpty()) ing.addView(Ui.text(c, tr("Pas de liste d'ingrédients."), 16f, Ui.TEXT3), Ui.lp(t = 8))
        if (siteId != null && recipe.notes.isNotBlank()) {
            ing.addView(Ui.label(c, tr("Notes"), Ui.ACCENT, 12.5f), Ui.lp(t = 18, b = 4))
            ing.addView(Ui.text(c, recipe.notes, 16f, Ui.TEXT2).apply { setLineSpacing(0f, 1.18f) })
        }
        return Ui.scroll(c, ing)
    }

    private fun stepsPane(): View {
        val steps = Ui.vertical(c)
        steps.setPadding(Ui.u(22), Ui.u(8), Ui.u(22), Ui.u(18))
        for ((i, s) in recipe.steps.withIndex()) {
            if (s.part.isNotEmpty() && recipe.startsPart(i)) steps.addView(Ui.title(c, s.part, 21f), Ui.lp(t = if (i == 0) 10 else 26))
            steps.addView(stepRow(i, s), Ui.lp(t = 14))
        }
        return Ui.scroll(c, steps)
    }

    private fun reviewsPane(): View {
        val box = Ui.vertical(c)
        box.setPadding(Ui.u(22), Ui.u(14), Ui.u(22), Ui.u(18))
        McOnline.apiIdOf(recipe.id)?.let { apiId ->
            box.addView(reviewsBox)
            reviewsBox.addView(section(if (recipe.ratingCount > 0)
                tr("Avis · %s/5 (%d notes)", rating(recipe.rating), recipe.ratingCount) else tr("Avis")))
            reviewsBox.addView(reviewsState, Ui.lp(t = 10))
            loadReviews(apiId, 1)
        }
        return Ui.scroll(c, box)
    }

    // ------------------------------------------------------------------ avis

    private val reviewsBox by lazy { Ui.vertical(c) }
    private val reviewsState by lazy { Ui.text(c, "", 16f, Ui.TEXT3) }
    private var moreButton: View? = null
    private var loading = false

    private fun loadReviews(apiId: Long, page: Int) {
        if (loading) return
        loading = true
        reviewsState.visibility = View.VISIBLE
        reviewsState.text = tr("Chargement des avis…")
        Thread {
            val result = try {
                Reviews.load(apiId, page)
            } catch (e: Exception) {
                null
            }
            reviewsBox.post {
                loading = false
                if (result == null) {
                    reviewsState.text = tr("Avis indisponibles (pas de connexion ?)")
                    return@post
                }
                showReviews(apiId, result)
            }
        }.start()
    }

    private fun showReviews(apiId: Long, p: McOnline.ReviewPage) {
        moreButton?.let { reviewsBox.removeView(it) }
        moreButton = null
        if (p.page == 1 && p.reviews.isEmpty()) {
            reviewsState.text = tr("Pas encore de commentaire sur cette recette.")
            return
        }
        reviewsState.visibility = View.GONE
        for (r in p.reviews) reviewsBox.addView(reviewRow(r), Ui.lp(t = 14))
        if (p.page < p.totalPages) {
            val shown = reviewsBox.childCount - 2
            val more = Ui.button(c, tr("Voir plus d'avis (%d sur %d)", shown, p.total), Ui.Style.GHOST, height = 50, textSize = 16f) {
                loadReviews(apiId, p.page + 1)
            }
            moreButton = more
            reviewsBox.addView(more, Ui.lp(Ui.WRAP, Ui.WRAP, t = 12))
        }
    }

    private fun reviewRow(r: McOnline.Review): View {
        val box = Ui.vertical(c)
        box.background = Ui.round(Ui.SURFACE2, Ui.R_BOUTON)
        box.setPadding(Ui.u(16), Ui.u(12), Ui.u(16), Ui.u(12))
        val head = Ui.horizontal(c)
        head.addView(Ui.text(c, "★".repeat(r.rating) + "☆".repeat(5 - r.rating), 17f, Ui.ACCENT), Ui.lp(Ui.WRAP, Ui.WRAP, r = 12))
        val who = listOf(r.author.ifBlank { tr("Anonyme") }, r.date).filter { it.isNotBlank() }.joinToString(" · ")
        head.addView(Ui.ellipsize(Ui.text(c, who, 15f, Ui.TEXT3)), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        box.addView(head)
        if (r.message.isNotBlank()) {
            box.addView(Ui.text(c, r.message, 17f, Ui.TEXT).apply { setLineSpacing(0f, 1.12f) }, Ui.lp(t = 6))
        }
        if (r.reply.isNotBlank()) {
            box.addView(Ui.text(c, tr("Réponse de Monsieur Cuisine : %s", r.reply), 15f, Ui.TEXT2)
                .apply { setLineSpacing(0f, 1.1f) }, Ui.lp(t = 8))
        }
        return box
    }

    private fun rating(v: Double): String = String.format(I18n.locale, "%.1f", v)

    private fun authorName(name: String): String =
        if (name.equals("Monsieur Cuisine Official", ignoreCase = true)) tr("Monsieur Cuisine (recette officielle)") else name

    private fun section(t: String): TextView = Ui.label(c, t, Ui.TEXT2, 12.5f).apply { setPadding(0, Ui.u(6), 0, 0) }

    private fun stepRow(i: Int, s: Step): View {
        val row = Ui.horizontal(c, Gravity.TOP)
        val num = Ui.text(c, "${i + 1}", 15f, Ui.ACCENT, Ui.MEDIUM).apply { gravity = Gravity.CENTER }
        num.background = Ui.round(Ui.ACCENT_SOFT, 16f)
        row.addView(num, LinearLayout.LayoutParams(Ui.u(32), Ui.u(32)).apply { rightMargin = Ui.u(14) })
        val col = Ui.vertical(c)
        if (s.text.isNotBlank()) col.addView(Ui.text(c, s.text, 17f, Ui.TEXT).apply { setLineSpacing(0f, 1.18f) })
        val chips = Ui.horizontal(c)
        s.weigh?.let { chips.addView(Ui.chip(c, tr("Peser %d g", it.grams), if (it.grams > Weighing.MAX_GRAMS) Icon.Kind.WARNING else Icon.Kind.SCALE,
            if (it.grams > Weighing.MAX_GRAMS) Ui.WARN else Ui.COOL, if (it.grams > Weighing.MAX_GRAMS) Ui.WARN_SOFT else Ui.COOL_SOFT, size = 14f), Ui.lp(Ui.WRAP, Ui.WRAP, r = 8)) }
        s.timer?.let { chips.addView(Ui.chip(c, tr("Minuteur : %s", it.summary), Icon.Kind.TIMER, Ui.COOL, Ui.COOL_SOFT, 14f)) }
        s.machine?.let { m ->
            val ok = m.valid
            chips.addView(Ui.chip(c, m.summary, if (ok) Icon.Kind.POT else Icon.Kind.WARNING,
                if (ok) Ui.ACCENT else Ui.WARN, if (ok) Ui.ACCENT_SOFT else Ui.WARN_SOFT, 14f))
        }
        if (chips.childCount > 0) col.addView(chips, Ui.lp(t = 8))
        row.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        return row
    }

    private fun toggleFavorite() {
        val now = !a.app.recipes.isFavorite(recipe.id)
        a.app.recipes.setFavorite(recipe.id, now)
        refreshFavorite()
        if (now) Ui.buttonIcon(favButton)?.let { Anim.gonfler(it) }
        a.toast(if (now) tr("Ajoutée aux favoris") else tr("Retirée des favoris"))
    }

    private fun refreshFavorite() {
        val f = a.app.recipes.isFavorite(recipe.id)
        Ui.buttonIcon(favButton)?.apply {
            set(if (f) Icon.Kind.STAR_FILLED else Icon.Kind.STAR)
            color = if (f) Ui.ACCENT else Ui.TEXT
        }
    }

    private companion object {
        val PRESETS = doubleArrayOf(0.5, 1.0, 2.0)
    }

    override fun onKnobPress(): Boolean {
        a.push(CookScreen(a, base, 0, factor))
        return true
    }
}
