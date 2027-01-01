package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.cooking.JobOrigin
import app.toque.core.cooking.KeepWarm
import app.toque.core.i18n.tr
import app.toque.core.machine.Accessory
import app.toque.core.machine.EventType
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobSpec
import app.toque.core.machine.JobState
import app.toque.core.machine.MachineEvent
import app.toque.core.machine.Programs
import app.toque.core.machine.SafetyPolicy
import app.toque.core.machine.Snapshot
import app.toque.core.machine.TemperatureTable
import app.toque.core.recipes.Ingredients
import app.toque.core.recipes.KitchenTimer
import app.toque.core.recipes.Quantities
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.Scaling
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepTimer
import app.toque.core.recipes.WeighState
import app.toque.core.recipes.WeighTarget
import app.toque.core.recipes.Weighing
import app.toque.ui.HoldButton
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.tap
import app.toque.ui.WeighSession

/**
 * Cuisine pas à pas. Chaque étape « machine » se lance d'un appui ; à la fin du programme,
 * l'étape suivante s'affiche toute seule. Les réglages qui se suivent sans geste à faire entre
 * eux partent ensemble, en un seul programme : la machine passe de l'un à l'autre sans arrêter
 * la lame (sauf changement de sens). La progression est mémorisée (reprise après coupure).
 */
class CookScreen(a: MainActivity, base: Recipe, startStep: Int, factor: Double = 1.0) : Screen(a) {
    /** Multiplicateur des quantités : durées, températures et vitesses restent celles de la recette. */
    val factor = Scaling.clamp(factor)
    val recipe = Scaling.scale(base, factor)
    override val title = recipe.title
    override val section = Section.RECIPES
    /** Aucun programme ne tourne : la recette attend la personne (pesée, geste, étape à lancer). */
    override val cookWaiting: Boolean get() = !a.snapshot.busy
    override val subtitle: String
        get() {
            if (recipe.steps.isEmpty()) return ""
            // Les minuteurs des autres étapes restent visibles.
            val t = a.timers.next?.takeIf { !it.isFor(recipe.id, index) }
            return tr("Étape %d sur %d", index + 1, recipe.steps.size) +
                recipe.steps[index].part.let { if (it.isEmpty()) "" else " · $it" } +
                (if (Scaling.isOne(factor)) "" else " · ×" + Scaling.label(factor)) +
                if (t != null) " · " + tr("Minuteur : %s", Ui.clock(t.remainingMs)) else ""
        }
    var index = startStep.coerceIn(0, maxOf(0, recipe.steps.size - 1))
        private set
    /** Étapes faites, programme lancé : gardés par l'appli, pour les retrouver après un tour sur un autre écran. */
    private val progress = a.app.cuisine.progress(recipe.id, this.factor)
    private val reviewed get() = progress.reviewed
    private val done get() = progress.done
    private var launchedStep by progress::launchedStep
    private var launchedCount by progress::launchedCount
    private var seenPhase by progress::seenPhase
    private var hotBlendOk by progress::hotBlendOk
    /** Message fixe de l'étape (vérification, refus), réaffiché hors cuisson. */
    private var panelInfo = ""

    private lateinit var segments: LinearLayout
    private lateinit var text: TextView
    private lateinit var bottom: FrameLayout
    private lateinit var side: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var prevBtn: LinearLayout
    private lateinit var nextBtn: LinearLayout
    private lateinit var left: LinearLayout
    /** « Peser un ingrédient » d'une étape sans panneau, à côté de « Suivant ». */
    private lateinit var weighBtn: LinearLayout
    /** Pesée de l'étape (cible donnée par la recette), affichée dans la page. */
    private var weigh: WeighSession? = null
    /** Pesée lancée depuis une quantité repérée dans le texte, dans une fenêtre. */
    private var popup: WeighSession? = null
    private var popupQueue: List<WeighTarget> = emptyList()
    private var popupIndex = 0
    private var popupNext: LinearLayout? = null
    private var popupCounter: TextView? = null

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(14))
        segments = Ui.horizontal(c)
        root.addView(segments, Ui.lp(Ui.MATCH, Ui.u(6), b = 16))

        val body = Ui.horizontal(c, Gravity.TOP)
        left = Ui.vertical(c)
        if (!Scaling.isOne(factor)) left.addView(Ui.chip(c, tr("Quantités ×%s. Durées de la recette à ×1, vérifiez la cuisson", Scaling.label(factor)),
            Icon.Kind.SCALE, Ui.WARN, Ui.WARN_SOFT, 14.5f), Ui.lp(Ui.WRAP, Ui.WRAP, b = 12))
        text = Ui.text(c, "", 29f, Ui.TEXT, Ui.REGULAR).apply { setLineSpacing(0f, 1.2f) }
        left.addView(Ui.scroll(c, text), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        bottom = FrameLayout(c)
        left.addView(bottom, Ui.lp(t = 12))
        body.addView(left, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = Ui.u(20) })

        side = FrameLayout(c)
        panel = Ui.vertical(c)
        panel.background = Ui.carte()
        Ui.lift(panel)
        panel.setPadding(Ui.u(20), Ui.u(18), Ui.u(20), Ui.u(16))
        body.addView(side, LinearLayout.LayoutParams(Ui.u(330), Ui.MATCH))
        root.addView(body, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))

        val nav = Ui.horizontal(c)
        prevBtn = Ui.button(c, tr("Précédent"), Ui.Style.GHOST, Icon.Kind.BACK, height = 54, textSize = 17f) { go(index - 1) }
        nav.addView(prevBtn)
        nav.addView(Ui.spacer(c, weight = 1f), LinearLayout.LayoutParams(0, 1, 1f))
        weighBtn = Ui.button(c, tr("Peser un ingrédient"), Ui.Style.GHOST, Icon.Kind.SCALE, height = 54, textSize = 17f) { chooseWeigh() }
        nav.addView(weighBtn, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        nextBtn = Ui.button(c, tr("Suivant"), Ui.Style.SECONDARY, Icon.Kind.CHEVRON, height = 54, textSize = 17f, iconAfter = true) { next() }
        nav.addView(nextBtn)
        root.addView(nav, Ui.lp(t = 12))
        render()
        return root
    }

    private fun next() {
        if (index >= recipe.steps.size - 1) {
            a.prefs.guidedRecipe = ""
            a.app.cuisine.endProgress()
            a.sound(app.toque.Sounds.Kind.RECIPE)
            a.toast(tr("Bon appétit !"), Ui.OK)
            a.back()
        } else go(index + 1)
    }

    /** Retient où en est la recette, pour la reprendre depuis l'accueil. */
    private fun remember(step: Int) {
        a.prefs.guidedRecipe = recipe.id
        a.prefs.guidedStep = step
        a.prefs.guidedFactor = factor
    }

    private fun go(i: Int) {
        if (i < 0 || i >= recipe.steps.size) return
        index = i
        remember(index)
        a.app.cooking = recipe to index
        render()
    }

    private fun render() {
        val n = recipe.steps.size
        segments.removeAllViews()
        for (i in 0 until n) {
            val v = View(c)
            v.background = Ui.round(if (i < index) Ui.ACCENT else if (i == index) Ui.TEXT else Ui.SURFACE3, 3f)
            segments.addView(v, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { if (i < n - 1) rightMargin = Ui.u(5) })
        }
        a.refreshTitle()
        bottom.removeAllViews()
        side.removeAllViews()
        (panel.parent as? android.view.ViewGroup)?.removeView(panel)
        weigh = null
        gestes(false)
        if (n == 0) {
            text.text = tr("Cette recette ne contient pas d'étapes.")
            panel.removeAllViews()
            return
        }
        val step = recipe.steps[index]
        text.text = step.text.ifBlank { step.machine?.summary ?: step.timer?.let { tr("Minuteur : %s", it.summary) } ?: "" }
        Ui.setButtonEnabled(prevBtn, index > 0)
        Ui.buttonText(nextBtn)?.text = if (index == n - 1) tr("Terminer") else tr("Suivant")
        val w = step.weigh
        if (w != null) {
            // Pesée donnée par la recette : la jauge prend la place du panneau.
            val ing = matching(w.grams)
            var target = WeighTarget.grams(w.label, w.grams, step.text)
            if (target.info == null && ing != null) target = target.copy(info = Ingredients.lookup(ing.name))
            // Le libellé d'une pesée Lidl est souvent la phrase de l'étape : on préfère le nom de l'ingrédient.
            target = target.copy(label = ing?.name ?: w.label.takeIf { it.length <= 30 && it != step.text }.orEmpty())
            val session = WeighSession(a, target)
            weigh = session
            session.onState = { st -> highlightNext(st == WeighState.OK) }
            bottom.addView(session.info, Ui.flp(Ui.MATCH, Ui.WRAP))
            side.addView(session.gaugeCard(330), Ui.flp())
            if (step.machine != null) {
                // Rare : pesée et réglage dans la même étape. Le réglage passe sous la jauge, en court.
                side.removeAllViews()
                val stack = Ui.vertical(c)
                stack.addView(session.gaugeCard(330), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
                buildPanel(compact = true)
                stack.addView(panel, Ui.lp(Ui.MATCH, Ui.WRAP, t = 12))
                side.addView(stack, Ui.flp())
            }
        } else {
            // Un geste à faire sans le robot : rien à régler, le texte prend toute la place.
            if (step.machine == null && step.timer == null) gestes(true)
            else {
                buildPanel()
                side.addView(panel, Ui.flp())
            }
            // Quantités écrites dans l'étape ; sinon (recettes Thermomix) ingrédients cités, avec les
            // grammes de la liste des ingrédients.
            val found = Quantities.find(step.text, recipe.allIngredients).ifEmpty { Quantities.mentioned(step.text, recipe.allIngredients) }
            if (found.isNotEmpty()) bottom.addView(quantityChips(found), Ui.flp(Ui.MATCH, Ui.WRAP))
        }
        highlightNext(side.visibility == View.GONE)
        onSnapshot(a.snapshot)
    }

    /** Étape sans robot ni minuteur : pas de panneau, texte plus grand, « Suivant » mis en avant. */
    private fun gestes(oui: Boolean) {
        side.visibility = if (oui) View.GONE else View.VISIBLE
        (left.layoutParams as LinearLayout.LayoutParams).rightMargin = if (oui) 0 else Ui.u(20)
        left.requestLayout()
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.uf(if (oui) 36f else 29f))
        weighBtn.visibility = if (oui && Quantities.weighable(recipe.allIngredients).isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** Ingrédient de la recette dont la quantité en grammes est celle d'une pesée. */
    private fun matching(grams: Int) = recipe.allIngredients.firstOrNull { i ->
        (i.unit.equals("g", true) || i.unit.isBlank()) && i.qty.replace(',', '.').toDoubleOrNull()?.let { Math.round(it).toInt() == grams } == true
    }

    private fun highlightNext(on: Boolean) {
        nextBtn.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT else Ui.SURFACE2, Ui.R_BOUTON), Ui.R_BOUTON)
        Ui.buttonText(nextBtn)?.setTextColor(if (on) Ui.ON_ACCENT else Ui.TEXT)
        Ui.buttonIcon(nextBtn)?.color = if (on) Ui.ON_ACCENT else Ui.TEXT
    }

    /** Quantités écrites dans l'étape, à peser d'un appui. */
    private fun quantityChips(found: List<WeighTarget>): View {
        val box = Ui.vertical(c)
        box.addView(Ui.label(c, tr("À peser"), Ui.TEXT3, 12f), Ui.lp(b = 8))
        val row = Ui.horizontal(c)
        for ((i, t) in found.take(4).withIndex()) {
            val col = t.info?.color ?: Ui.COOL
            val chip = Ui.horizontal(c)
            chip.setPadding(Ui.u(14), 0, Ui.u(16), 0)
            chip.minimumHeight = Ui.u(46)
            chip.background = Ui.pressable(Ui.round(Ui.SURFACE, 23f, Ui.STROKE, 1.2f), 23f)
            Ui.lift(chip, 1f)
            chip.addView(View(c).apply { background = Ui.round(col, 8f, Ui.shade(col, 0.72f), 1.2f) },
                LinearLayout.LayoutParams(Ui.u(16), Ui.u(16)).apply { rightMargin = Ui.u(9) })
            chip.addView(Ui.text(c, WeighSession.format(t.amount, t.unit) + " " + t.unit.symbol + " " + t.label +
                if (t.tooHeavy) " · " + tr("plus de %d g", Weighing.MAX_GRAMS) else "", 16f, if (t.tooHeavy) Ui.WARN else Ui.TEXT, Ui.MEDIUM))
            chip.isClickable = true
            chip.tap { openWeigh(found, i) }
            row.addView(chip, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        }
        val sc = android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(row) }
        box.addView(sc)
        return box
    }

    /** Fenêtre de pesée : les quantités de l'étape, l'une après l'autre, avec zéro automatique. */
    private fun openWeigh(items: List<WeighTarget>, start: Int) {
        popupQueue = items
        popupIndex = start
        val session = WeighSession(a, items[start])
        popup = session
        val card = Ui.vertical(c)
        card.background = Ui.feuille(Ui.BG)
        card.setPadding(Ui.u(26), Ui.u(20), Ui.u(22), Ui.u(20))
        val head = Ui.horizontal(c)
        head.addView(Ui.badge(c, Icon.Kind.SCALE, Ui.COOL, Ui.COOL_SOFT, 42), LinearLayout.LayoutParams(Ui.u(42), Ui.u(42)).apply { rightMargin = Ui.u(12) })
        head.addView(Ui.title(c, tr("Pesée"), 25f))
        val counter = Ui.label(c, "", Ui.TEXT2, 12.5f)
        popupCounter = counter
        head.addView(counter, Ui.lp(Ui.WRAP, Ui.WRAP, l = 14, t = 4))
        head.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        val close = FrameLayout(c)
        close.background = Ui.pressable(Ui.round(Ui.SURFACE2, 21f), 21f)
        close.addView(Icon(c, Icon.Kind.CLOSE, Ui.TEXT).apply { strokeWidth = 2.2f }, Ui.flp(Ui.u(18), Ui.u(18), Gravity.CENTER))
        close.isClickable = true
        close.contentDescription = tr("Fermer")
        close.tap { closeWeigh() }
        head.addView(close, LinearLayout.LayoutParams(Ui.u(42), Ui.u(42)))
        card.addView(head)
        val body = Ui.horizontal(c, Gravity.BOTTOM)
        val left = Ui.vertical(c)
        left.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        left.addView(session.info)
        val next = Ui.button(c, "…", Ui.Style.SECONDARY, Icon.Kind.CHEVRON, height = 52, textSize = 16f, iconAfter = true) { popupAdvance() }
        popupNext = next
        left.addView(next, Ui.lp(Ui.WRAP, Ui.WRAP, t = 18))
        body.addView(left, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = Ui.u(18) })
        body.addView(session.gaugeCard(300), LinearLayout.LayoutParams(Ui.u(300), Ui.MATCH))
        card.addView(body, Ui.lp(Ui.MATCH, Ui.u(400), t = 16))
        session.onState = { st ->
            // Cible atteinte : le bouton « Ensuite » est mis en avant, mais c'est l'utilisateur qui
            // valide. Passer seul à la quantité suivante empêchait d'ajuster la première (issue #21).
            highlightPopupNext(st == WeighState.OK)
        }
        refreshPopup()
        highlightPopupNext(session.state == WeighState.OK)
        a.showOverlay(card, 820, dismissOnScrim = false)
    }

    private fun refreshPopup() {
        val n = popupQueue.size
        popupCounter?.text = if (n > 1) tr("%d sur %d", popupIndex + 1, n).uppercase() else ""
        val next = popupNext ?: return
        if (popupIndex < n - 1) {
            val t = popupQueue[popupIndex + 1]
            Ui.buttonText(next)?.text = tr("Ensuite : %s", WeighSession.format(t.amount, t.unit) + " " + t.unit.symbol + " " + t.label)
        } else Ui.buttonText(next)?.text = tr("Terminer la pesée")
    }

    private fun popupAdvance() {
        val session = popup ?: return
        if (popupIndex >= popupQueue.size - 1) { closeWeigh(); return }
        popupIndex++
        session.apply(popupQueue[popupIndex])
        highlightPopupNext(session.state == WeighState.OK)
        refreshPopup()
    }

    /** Met en avant le bouton de la fenêtre de pesée quand la quantité en cours est atteinte. */
    private fun highlightPopupNext(on: Boolean) {
        val next = popupNext ?: return
        next.background = Ui.pressable(Ui.round(if (on) Ui.ACCENT else Ui.SURFACE2, Ui.R_BOUTON), Ui.R_BOUTON)
        Ui.buttonText(next)?.setTextColor(if (on) Ui.ON_ACCENT else Ui.TEXT)
        Ui.buttonIcon(next)?.color = if (on) Ui.ON_ACCENT else Ui.TEXT
    }

    private fun closeWeigh() {
        popup = null
        a.closeOverlay()
    }

    private lateinit var startBtn: View
    private var turboBtn: HoldButton? = null
    private var reviewBtn: View? = null
    private var panelState: TextView? = null

    private fun buildPanel(compact: Boolean = false) {
        panel.removeAllViews()
        turboBtn = null
        reviewBtn = null
        timerClock = null
        val m = recipe.steps[index].machine
        val timer = recipe.steps[index].timer
        if (m == null && timer != null) {
            buildTimerPanel(timer)
            return
        }
        if (m == null) {
            val box = Ui.vertical(c, Gravity.CENTER)
            box.addView(Ui.badge(c, Icon.Kind.CHECK, Ui.TEXT2, Ui.SURFACE2, 56))
            box.addView(Ui.text(c, tr("Pas de réglage machine pour cette étape"), 17f, Ui.TEXT2).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) },
                Ui.lp(t = 14))
            panel.addView(box, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
            startBtn = Ui.button(c, tr("Étape suivante"), Ui.Style.SECONDARY, Icon.Kind.CHEVRON, height = 60, iconAfter = true) { next() }
            panel.addView(startBtn)
            addWeighLink()
            return
        }
        val kindIcon = when (m.program) {
            StepProgram.KNEAD -> Icon.Kind.KNEAD
            StepProgram.STEAM -> Icon.Kind.STEAM
            StepProgram.TOAST -> Icon.Kind.FLAME
            StepProgram.TURBO -> Icon.Kind.BOLT
            StepProgram.MANUAL -> Icon.Kind.POT
            StepProgram.SOUS_VIDE, StepProgram.SLOW_COOK, StepProgram.FERMENT, StepProgram.KETTLE -> Icon.Kind.THERMO
            StepProgram.RICE, StepProgram.EGGS -> Icon.Kind.POT
            StepProgram.PUREE, StepProgram.SMOOTHIE -> Icon.Kind.BLADE
        }
        val kindName = when (m.program) {
            StepProgram.MANUAL -> tr("Réglage machine")
            StepProgram.KNEAD -> JobKind.KNEAD.label
            StepProgram.STEAM -> JobKind.STEAM.label
            StepProgram.TOAST -> JobKind.TOAST.label
            StepProgram.TURBO -> JobKind.TURBO.label
            StepProgram.PUREE, StepProgram.SMOOTHIE, StepProgram.SOUS_VIDE, StepProgram.SLOW_COOK, StepProgram.FERMENT,
            StepProgram.KETTLE, StepProgram.RICE, StepProgram.EGGS -> m.program.smart!!.label
        }
        if (compact) {
            panel.addView(Ui.chip(c, m.summary, kindIcon, Ui.ACCENT, Ui.ACCENT_SOFT, 15f), Ui.lp(Ui.WRAP, Ui.WRAP))
        } else {
            val head = Ui.horizontal(c)
            head.addView(Ui.badge(c, kindIcon, Ui.ACCENT, Ui.ACCENT_SOFT, 44), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { rightMargin = Ui.u(12) })
            head.addView(Ui.title(c, kindName, 23f))
            panel.addView(head)

            val grid = Ui.vertical(c)
            fun line(icon: Icon.Kind, label: String, value: String, color: Int = Ui.TEXT) {
                val r = Ui.horizontal(c)
                r.setPadding(0, Ui.u(9), 0, Ui.u(9))
                r.addView(Icon(c, icon, Ui.TEXT2), LinearLayout.LayoutParams(Ui.u(20), Ui.u(20)).apply { rightMargin = Ui.u(10) })
                r.addView(Ui.text(c, label, 15.5f, Ui.TEXT2), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
                r.addView(Ui.text(c, value, 25f, color, Ui.CHIFFRE))
                if (grid.childCount > 0) grid.addView(Ui.divider(c))
                grid.addView(r)
            }
            if (m.program == StepProgram.TURBO) {
                line(Icon.Kind.BOLT, tr("Impulsions"), if (m.pulses > 0) "× ${m.pulses}" else tr("au besoin"))
            } else {
                if (m.preheat == true) line(Icon.Kind.STEAM, tr("Préchauffage"), Ui.duration((Programs.STEAM_PREHEAT_MS / 1000).toInt()))
                line(Icon.Kind.CLOCK, tr("Durée"), Ui.duration(m.seconds))
                val smart = m.program.smart
                if (smart != null && smart.heated) {
                    val t = if (m.tempC > 0) m.tempC else smart.defaultC
                    line(Icon.Kind.THERMO, tr("Température"), "$t °C", Ui.tempColor(t))
                }
                if (m.program == StepProgram.MANUAL) {
                    line(Icon.Kind.THERMO, tr("Température"), if (m.tempC > 0) "${TemperatureTable.current.celsius(m.temperatureLevel)} °C" else "—",
                        if (m.tempC > 0) Ui.tempColor(m.tempC) else Ui.TEXT2)
                    line(Icon.Kind.SPEED, tr("Vitesse"), "${m.speed}")
                    if (m.reverse) line(Icon.Kind.REVERSE, tr("Sens"), tr("Inverse"), Ui.COOL)
                    if (m.accessory == Accessory.WHISK) line(Icon.Kind.WHISK, tr("Accessoire"), Accessory.WHISK.label, Ui.WARN)
                }
            }
            panel.addView(grid, Ui.lp(t = 8))
            val chained = if (a.prefs.chainSteps) chainLength(index) else 0
            if (chained > 0) {
                val next = (index + 1..index + chained).map { recipe.steps[it].machine!!.summary }
                val list = next.take(3).joinToString("\n") { "• $it" } +
                    if (next.size > 3) "\n" + tr("… et %d autres", next.size - 3) else ""
                panel.addView(Ui.text(c, tr("Puis, enchaînés automatiquement :") + "\n" + list, 13.5f, Ui.TEXT2)
                    .apply { setLineSpacing(0f, 1.12f) }, Ui.lp(t = 10))
            }
        }
        panelState = Ui.text(c, "", 15f, Ui.WARN).apply { setLineSpacing(0f, 1.1f) }
        panel.addView(panelState, Ui.lp(t = 10))
        panel.addView(Ui.spacer(c, weight = 1f), LinearLayout.LayoutParams(1, 0, 1f))

        val violations = m.violations()
        val step = recipe.steps[index]
        panelInfo = ""
        if (violations.isNotEmpty()) {
            panelInfo = tr("Réglage refusé par la sécurité : %s. Utilisez la cuisson manuelle.", violations.first().message)
        }
        if (step.needsReview && index !in reviewed && violations.isEmpty()) {
            val rb = Ui.button(c, tr("J'ai vérifié ce réglage"), Ui.Style.GHOST, Icon.Kind.CHECK, height = 50, textSize = 16f) {
                reviewed += index
                buildPanel(compact)
                onSnapshot(a.snapshot)
            }
            reviewBtn = rb
            panel.addView(rb, Ui.lp(b = 10))
            panelInfo = tr("Réglage importé : vérifiez-le avant de lancer.")
        }
        panelState?.text = panelInfo
        if (m.program == StepProgram.TURBO) {
            val t = HoldButton(c, tr("Maintenir pour Turbo"), onDown = {
                a.machine.turboDown(m.accessory) { v -> if (!v.ok) a.refusal(v) }
            }, onUp = { a.machine.turboUp() })
            turboBtn = t
            startBtn = t
            panel.addView(t, Ui.lp(Ui.MATCH, Ui.u(64)))
        } else {
            startBtn = Ui.button(c, tr("Lancer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = if (compact) 56 else 68, textSize = 21f) { launch() }
            panel.addView(startBtn)
        }
        if (m.program == StepProgram.MANUAL && !compact) {
            val adjust = Ui.text(c, tr("Ajuster à la main"), 15.5f, Ui.TEXT2, Ui.MEDIUM).apply { gravity = Gravity.CENTER }
            adjust.setPadding(0, Ui.u(12), 0, Ui.u(4))
            adjust.isClickable = true
            adjust.tap { a.push(ManualScreen(a, m)) }
            panel.addView(adjust, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
        if (!compact) addWeighLink()
        val blocked = violations.isNotEmpty() || (step.needsReview && index !in reviewed)
        Ui.setButtonEnabled(startBtn, !blocked)
    }

    private var timerClock: TextView? = null
    /** État pour lequel les boutons du minuteur ont été dessinés. */
    private var timerShown: KitchenTimer.State? = null

    /** Étape sans le robot avec un minuteur : il compte et sonne, le moteur reste arrêté. */
    private fun buildTimerPanel(timer: StepTimer) {
        val t = a.timers.find(recipe.id, index)
        val state = t?.state ?: KitchenTimer.State.IDLE
        timerShown = state
        panelState = null
        panelInfo = ""
        val head = Ui.horizontal(c)
        head.addView(Ui.badge(c, Icon.Kind.TIMER, Ui.ACCENT, Ui.ACCENT_SOFT, 44), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { rightMargin = Ui.u(12) })
        head.addView(Ui.title(c, tr("Minuteur"), 23f))
        panel.addView(head)
        val box = Ui.vertical(c, Gravity.CENTER)
        val clock = Ui.text(c, "", 58f, Ui.TEXT, Ui.CHIFFRE).apply { gravity = Gravity.CENTER; maxLines = 1 }
        timerClock = clock
        box.addView(clock)
        val note = when (state) {
            KitchenTimer.State.RUNNING -> tr("Vous pouvez passer à la suite : il sonnera à la fin.")
            KitchenTimer.State.PAUSED -> tr("En pause")
            KitchenTimer.State.RINGING -> tr("Minuteur terminé")
            KitchenTimer.State.IDLE -> if (index in done) tr("Étape terminée") else tr("Le robot sonne à la fin. Le moteur et la chauffe restent arrêtés.")
        }
        box.addView(Ui.text(c, note, 15.5f, if (index in done && state == KitchenTimer.State.IDLE) Ui.OK else Ui.TEXT2)
            .apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) }, Ui.lp(t = 8))
        if (!a.prefs.sound) box.addView(Ui.text(c, tr("Les sons sont coupés dans les réglages : seul un message s'affichera."), 14.5f, Ui.WARN)
            .apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) }, Ui.lp(t = 8))
        panel.addView(box, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        startBtn = when (state) {
            KitchenTimer.State.IDLE -> Ui.button(c, tr("Lancer le minuteur"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 64, textSize = 19f) { startTimer(timer) }
            KitchenTimer.State.RUNNING -> Ui.button(c, tr("Pause"), Ui.Style.SECONDARY, Icon.Kind.PAUSE, height = 60) { t?.pause(); a.timerChanged() }
            KitchenTimer.State.PAUSED -> Ui.button(c, tr("Reprendre"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 60) { t?.resume(); a.timerChanged() }
            KitchenTimer.State.RINGING -> Ui.button(c, tr("Arrêter la sonnerie"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 60) { t?.let { a.stopTimer(it) } }
        }
        panel.addView(startBtn)
        if (state == KitchenTimer.State.RUNNING || state == KitchenTimer.State.PAUSED) {
            panel.addView(Ui.button(c, tr("Annuler le minuteur"), Ui.Style.GHOST, Icon.Kind.CLOSE, height = 50, textSize = 16f) { t?.let { a.stopTimer(it) } }, Ui.lp(t = 10))
        }
        addWeighLink()
        refreshTimerClock(timer)
    }

    private fun refreshTimerClock(timer: StepTimer) {
        timerClock?.text = Ui.clock(a.timers.find(recipe.id, index)?.remainingMs ?: (timer.seconds * 1000L))
    }

    private fun startTimer(timer: StepTimer) {
        remember(index)
        a.startTimer(tr("Étape %d · %s", index + 1, recipe.title), timer, recipe.id, index)
    }

    override fun onTimer() {
        a.refreshTitle()
        for (t in a.timers.list) if (t.state == KitchenTimer.State.RINGING && t.recipeId == recipe.id) done += t.step
        val step = recipe.steps.getOrNull(index) ?: return
        val timer = step.timer ?: return
        if (step.machine != null || step.weigh != null) return
        val state = a.timers.find(recipe.id, index)?.state ?: KitchenTimer.State.IDLE
        if (state != timerShown) buildPanel() else refreshTimerClock(timer)
    }

    /** « Peser un ingrédient » : n'importe quel ingrédient pesable de la recette, sans quitter l'étape. */
    private fun addWeighLink() {
        if (recipe.steps[index].weigh != null || Quantities.weighable(recipe.allIngredients).isEmpty()) return
        val link = Ui.text(c, tr("Peser un ingrédient"), 15.5f, Ui.TEXT2, Ui.MEDIUM).apply { gravity = Gravity.CENTER }
        link.setPadding(0, Ui.u(10), 0, Ui.u(4))
        link.isClickable = true
        link.tap { chooseWeigh() }
        panel.addView(link, Ui.lp(Ui.MATCH, Ui.WRAP))
    }

    private fun chooseWeigh() {
        val step = recipe.steps[index]
        val cited = Quantities.mentioned(step.text, recipe.allIngredients).map { it.label }.toSet()
        // Ceux que cite l'étape d'abord, puis les autres dans l'ordre de la recette.
        val all = Quantities.weighable(recipe.allIngredients).map { it.second }.sortedBy { if (it.label in cited) 0 else 1 }
        val card = Ui.vertical(c)
        card.background = Ui.feuille(Ui.BG)
        card.setPadding(Ui.u(26), Ui.u(20), Ui.u(22), Ui.u(20))
        val head = Ui.horizontal(c)
        head.addView(Ui.badge(c, Icon.Kind.SCALE, Ui.COOL, Ui.COOL_SOFT, 42), LinearLayout.LayoutParams(Ui.u(42), Ui.u(42)).apply { rightMargin = Ui.u(12) })
        head.addView(Ui.title(c, tr("Peser un ingrédient"), 25f), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val close = FrameLayout(c)
        close.background = Ui.pressable(Ui.round(Ui.SURFACE2, 21f), 21f)
        close.addView(Icon(c, Icon.Kind.CLOSE, Ui.TEXT).apply { strokeWidth = 2.2f }, Ui.flp(Ui.u(18), Ui.u(18), Gravity.CENTER))
        close.isClickable = true
        close.contentDescription = tr("Fermer")
        close.tap { a.closeOverlay() }
        head.addView(close, LinearLayout.LayoutParams(Ui.u(42), Ui.u(42)))
        card.addView(head)
        val list = Ui.vertical(c)
        for ((i, t) in all.withIndex()) {
            val col = t.info?.color ?: Ui.COOL
            val row = Ui.horizontal(c)
            row.setPadding(Ui.u(16), 0, Ui.u(16), 0)
            row.minimumHeight = Ui.u(54)
            row.background = Ui.pressable(Ui.round(if (t.label in cited) Ui.ACCENT_SOFT else Ui.SURFACE, 18f), 18f)
            row.addView(View(c).apply { background = Ui.round(col, 8f, Ui.shade(col, 0.72f), 1.2f) },
                LinearLayout.LayoutParams(Ui.u(16), Ui.u(16)).apply { rightMargin = Ui.u(12) })
            row.addView(Ui.text(c, t.label, 18f, Ui.TEXT, Ui.MEDIUM), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(Ui.text(c, WeighSession.format(t.amount, t.unit) + " " + t.unit.symbol, 18f, if (t.tooHeavy) Ui.WARN else Ui.TEXT2))
            row.isClickable = true
            row.tap {
                a.closeOverlay()
                openWeigh(all, i)
            }
            list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, b = 8))
        }
        val sc = android.widget.ScrollView(c).apply { addView(list) }
        card.addView(sc, Ui.lp(Ui.MATCH, Ui.u(380), t = 16))
        a.showOverlay(card, 700)
    }

    private fun launch() {
        val first = index
        val m = recipe.steps[first].machine ?: return
        val series = series(first)
        val job = series ?: m.toJob(tr("Étape %d · %s", first + 1, recipe.title), hotBlendConfirmed = hotBlendOk) ?: return
        val count = series?.phases?.size ?: 1
        remember(first)
        a.startJob(job, askPreheat = m.preheat == null, onHotConfirmed = { hotBlendOk = true },
            origin = JobOrigin(recipe.id, first, count, factor)) { v ->
            if (v.ok) {
                launchedStep = first
                launchedCount = count
                seenPhase = 0
            }
        }
    }

    /** Cuisson reprise après une coupure : l'écran la suit comme s'il l'avait lancée. */
    fun adopt(o: JobOrigin) {
        remember(o.step)
        launchedStep = o.step
        launchedCount = o.count
        seenPhase = 0
        onSnapshot(a.snapshot)
    }

    /**
     * Réglages enchaînés à partir de [first], réunis en un seul programme (une phase par étape) :
     * la machine passe directement au réglage suivant, sans arrêt ni nouvel appui. Uniquement
     * des réglages manuels avec le même accessoire ; sinon les étapes s'enchaînent une à une.
     */
    private fun series(first: Int): JobSpec? {
        if (!a.prefs.chainSteps) return null
        val n = chainLength(first)
        if (n == 0) return null
        val machines = (first..first + n).map { recipe.steps[it].machine ?: return null }
        if (machines.any { it.program != StepProgram.MANUAL || it.accessory != machines[0].accessory }) return null
        val phases = machines.map { it.toJob("", hotBlendOk)?.phases?.singleOrNull() ?: return null }
        val spec = JobSpec(
            kind = JobKind.MANUAL,
            label = tr("Étapes %d à %d · %s", first + 1, first + n + 1, recipe.title),
            phases = phases,
            totalMs = phases.sumOf { it.durationMs },
            cyclic = false,
            accessory = machines[0].accessory,
            hotBlendConfirmed = hotBlendOk,
        )
        return spec.takeIf { SafetyPolicy.checkJob(it, null).isEmpty() }
    }

    /**
     * L'étape [i] continue directement la précédente : un réglage machine seul (pas de texte
     * à suivre, pas de pesée), après une autre étape machine. Le Turbo reste toujours à l'appui.
     */
    private fun continues(i: Int): Boolean {
        val s = recipe.steps.getOrNull(i) ?: return false
        val m = s.machine ?: return false
        val prev = recipe.steps.getOrNull(i - 1)?.machine ?: return false
        // Une nouvelle partie (« Crème ») attend toujours un appui.
        if (recipe.startsPart(i)) return false
        return m.program != StepProgram.TURBO && prev.program != StepProgram.TURBO && s.weigh == null &&
            (s.text.isBlank() || s.text == m.summary) && m.violations().isEmpty()
    }

    /** Nombre d'étapes qui s'enchaîneront après l'étape [i]. */
    private fun chainLength(i: Int): Int {
        var n = 0
        while (continues(i + n + 1)) n++
        return n
    }

    override fun onSnapshot(s: Snapshot) {
        weigh?.update(s)
        popup?.update(s)
        val running = launchedStep >= 0 && s.jobActive
        if (running && launchedCount > 1 && s.phaseIndex != seenPhase &&
            s.state != JobState.FINISHED && s.state != JobState.ABORTED) {
            // Série en cours : à chaque nouveau réglage, l'écran passe à l'étape correspondante.
            seenPhase = s.phaseIndex
            val current = launchedStep + s.phaseIndex.coerceIn(0, launchedCount - 1)
            for (k in launchedStep until current) done += k
            reviewed += current
            if (current != index) {
                go(current)
                return
            }
        }
        val m = recipe.steps.getOrNull(index)?.machine ?: return
        val mine = running && index >= launchedStep && index < launchedStep + launchedCount
        val ps = panelState
        if (m.program != StepProgram.TURBO && ::startBtn.isInitialized) {
            startBtn.visibility = if (mine && s.state != JobState.FINISHED && s.state != JobState.ABORTED) View.GONE else View.VISIBLE
            if (s.busy && !mine) Ui.setButtonEnabled(startBtn, false)
            else if (reviewBtn == null && m.violations().isEmpty()) Ui.setButtonEnabled(startBtn, !s.busy)
        }
        if (!mine && ps != null) {
            if (index in done) {
                ps.setTextColor(Ui.OK)
                ps.text = tr("Étape terminée")
            } else {
                ps.setTextColor(Ui.WARN)
                ps.text = panelInfo
            }
        }
        if (mine && ps != null) {
            ps.setTextColor(if (s.preheating && s.state == JobState.RUNNING) Ui.HEAT else Ui.TEXT2)
            ps.text = when (s.state) {
                JobState.RUNNING, JobState.STARTING -> when {
                    s.preheating && s.preheatRemainingMs > 0L -> tr("Préchauffage… reste %s", Ui.clock(s.preheatRemainingMs))
                    s.preheating -> tr("Préchauffage…")
                    else -> tr("En cours… reste %s", Ui.clock(s.remainingMs))
                }
                JobState.STOPPING -> tr("Arrêt du moteur…")
                JobState.PAUSED -> if (s.pauseReason == "PREHEAT") tr("Température pas atteinte") else tr("En pause")
                JobState.FINISHED -> tr("Terminé")
                JobState.ABORTED -> s.endReason
                null -> ""
            }
        }
        turboBtn?.let { t ->
            t.isEnabled = !s.busy || s.turboActive
            t.alpha = if (t.isEnabled) 1f else 0.35f
        }
    }

    override fun onEvent(e: MachineEvent) {
        if (e.type == EventType.JOB_FINISHED && launchedStep >= 0 && index >= launchedStep && index < launchedStep + launchedCount) {
            val finished = progress.finish()
            if (index != finished) go(finished)
            // Étapes non réunissables en un programme (vapeur puis réglage…) : la suivante part seule.
            val chain = a.prefs.chainSteps && continues(finished + 1)
            view.postDelayed({
                if (index == finished) {
                    // Dernière cuisson chaude : la barre reste, avec « Garder au chaud ».
                    val cooksLater = recipe.steps.drop(finished + 1).any { it.machine != null }
                    if (cooksLater || !KeepWarm.offered(a.app.cuisine.tracker.last)) a.machine.clearFinished()
                    if (index < recipe.steps.size - 1) {
                        // Étape enchaînée : le réglage a été vu avec la première étape de la série.
                        if (chain) reviewed += finished + 1
                        go(finished + 1)
                        if (chain) launch()
                    }
                }
            }, if (chain) 400L else 1_500L)
        }
    }

    override fun onHide() {
        popup = null
    }

    override fun onKnob(delta: Int): Boolean {
        // Tournée vite, plusieurs crans d'un coup : on s'arrête à la première ou à la dernière étape.
        val i = (index + delta).coerceIn(0, maxOf(0, recipe.steps.size - 1))
        if (i != index) go(i)
        return true
    }

    override fun onKnobPress(): Boolean {
        val step = recipe.steps.getOrNull(index)
        val m = step?.machine
        val timer = step?.timer
        // Minuteur : un appui le lance, le suivant passe à la suite (il continue de compter).
        if (m == null && timer != null && index !in done && a.timers.find(recipe.id, index) == null) startTimer(timer)
        else if (m == null) next() else if (m.program != StepProgram.TURBO && startBtn.isEnabled && startBtn.visibility == View.VISIBLE) launch()
        return true
    }
}
