package app.toque.ui.screens

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.Accessory
import app.toque.core.machine.JobKind
import app.toque.core.recipelog.RlStep
import app.toque.core.recipes.Cookidoo
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepTimer
import app.toque.core.recipes.Weigh
import app.toque.core.recipes.Weighing
import app.toque.editeur.Machine
import app.toque.editeur.Program
import app.toque.editeur.Rules
import app.toque.ui.Form
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui

/**
 * Une étape du formulaire : une consigne et, au plus, un programme, une pesée ou un minuteur. Les
 * réglages ne sortent jamais des limites du robot ([Rules], les mêmes que l'éditeur web).
 */
class StepEditScreen(a: MainActivity, private val step: RlStep?, private val ingredients: List<String>, private val done: (RlStep) -> Unit) : Screen(a) {
    override val title = if (step == null) tr("Nouvelle étape") else tr("Modifier l'étape")
    override val section = Section.RECIPELOG

    private enum class Kind { TEXT, MACHINE, WEIGH, TIMER }

    private val before = step ?: RlStep()
    private var kind = when {
        before.machine != null || before.other != null -> Kind.MACHINE
        before.weigh != null -> Kind.WEIGH
        before.timer != null -> Kind.TIMER
        else -> Kind.TEXT
    }
    private var machine = before.machine?.let { fromStep(it) } ?: Rules.defaults(Program.MANUAL)
    /** Programme inconnu de cette version : gardé tel quel tant qu'on n'en choisit pas un autre. */
    private var other = before.other
    private var grams = before.weigh?.grams ?: 100
    private var ingredient = before.ingredient
    private var seconds = before.timer?.seconds ?: 600
    private var leaving = false
    private lateinit var text: EditText
    private lateinit var label: EditText
    private lateinit var panel: LinearLayout
    private var warning: TextView? = null

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(4), Ui.u(22), Ui.u(14))
        text = Form.field(c, before.text, tr("Consigne : ce qu'il faut faire"), lines = 3).apply { maxLines = 3 }
        root.addView(text, Ui.lp())
        root.addView(Ui.segmented(c, listOf(Icon.Kind.BOOK to tr("Consigne seule"), Icon.Kind.POT to tr("Programme"), Icon.Kind.SCALE to tr("Pesée"), Icon.Kind.TIMER to tr("Minuteur")),
            kind.ordinal, 46) { i -> kind = Kind.values()[i]; paint() }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 12, b = 12))
        label = Form.field(c, before.weigh?.label.orEmpty(), tr("Ingrédient"))
        panel = Ui.vertical(c)
        root.addView(Ui.scroll(c, panel), LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        val end = Ui.horizontal(c, Gravity.END or Gravity.CENTER_VERTICAL)
        end.addView(Ui.button(c, tr("Annuler"), Ui.Style.GHOST, height = 54) { a.back() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 12))
        end.addView(Ui.button(c, tr("Valider l'étape"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 54) { finish() })
        root.addView(end, Ui.lp(t = 10))
        paint()
        return root
    }

    private fun paint() {
        panel.removeAllViews()
        warning = null
        when (kind) {
            Kind.TEXT -> panel.addView(Ui.text(c, tr("Le robot affiche la consigne et attend un appui pour passer à la suite."), 16f, Ui.TEXT2))
            Kind.MACHINE -> machinePanel()
            Kind.WEIGH -> weighPanel()
            Kind.TIMER -> panel.addView(card(Form.stepper(c, tr("Durée"), listOf(tr("30 min") to 1800, tr("1 min") to 60, tr("10 s") to 10),
                { StepTimer(seconds).summary }) { seconds = bump(seconds, it, 1, StepTimer.MAX_S, 1) }))
        }
    }

    private fun card(vararg rows: View): View {
        val box = Ui.vertical(c)
        box.background = Ui.round(Ui.SURFACE, 20f)
        box.setPadding(Ui.u(18), Ui.u(8), Ui.u(18), Ui.u(8))
        for (r in rows) box.addView(r, Ui.lp(t = 7, b = 7))
        return box
    }

    /** Grand pas : va à la valeur ronde suivante. Toujours un multiple de [grain], entre [min] et [max]. */
    private fun bump(v: Int, by: Int, min: Int, max: Int, grain: Int): Int {
        val size = kotlin.math.abs(by)
        val next = if (by > 0) (v / size + 1) * size else (v - 1).coerceAtLeast(0) / size * size
        val low = (min + grain - 1) / grain * grain
        return (next / grain * grain).coerceIn(low, max / grain * grain)
    }

    // ------------------------------------------------------------------ programme

    private fun machinePanel() {
        val names = Ui.horizontal(c)
        for (p in Program.values()) names.addView(Ui.toggleChip(c, programLabel(p), other == null && p == machine.program) {
            if (other != null || p != machine.program) machine = Rules.defaults(p)
            other = null
            paint()
        }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        val scroller = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(names) }
        panel.addView(scroller, Ui.lp(b = 12))
        // Le programme choisi reste visible quand la liste se redessine.
        val at = machine.program.ordinal
        scroller.post { names.getChildAt(at)?.let { scroller.scrollTo(maxOf(0, it.left - Ui.u(80)), 0) } }
        if (other != null) {
            panel.addView(Ui.text(c, tr("Cette étape utilise un programme inconnu de cette version. Il est gardé tel quel, sauf si vous en choisissez un autre."), 16f, Ui.WARN)
                .apply { setLineSpacing(0f, 1.15f) })
            return
        }
        val spec = Rules.spec(machine.program)
        val rows = ArrayList<View>()
        if (machine.program == Program.TURBO) {
            rows += Form.stepper(c, tr("Impulsions"), listOf("1" to 1), { "× ${machine.pulses}" }) { machine = machine.copy(pulses = (machine.pulses + it).coerceIn(1, Rules.MAX_PULSES)) }
        } else {
            val steps = when {
                spec.maxS >= 2 * 3600 -> listOf(tr("30 min") to 1800, tr("5 min") to 300, tr("1 min") to 60)
                spec.maxS <= 120 -> listOf(tr("%d s", 10) to 10, tr("%d s", spec.stepS) to spec.stepS)
                spec.stepS >= 60 || machine.program == Program.STEAM -> listOf(tr("5 min") to 300, tr("1 min") to 60)
                else -> listOf(tr("5 min") to 300, tr("1 min") to 60, tr("%d s", 1) to 1)
            }
            val steam = machine.program == Program.STEAM
            rows += Form.stepper(c, tr("Durée"), steps, { Rules.duration(machine.seconds) }) {
                machine = machine.copy(seconds = bump(machine.seconds, it, if (steam) 60 else spec.minS,
                    if (steam) STEAM_MAX_S else Rules.maxSeconds(machine), if (steam) 60 else spec.stepS))
            }
            val temps = (if (machine.program == Program.MANUAL) listOf(0) else emptyList()) + spec.temperatures
            if (temps.size > 1) {
                val fine = listOf("" + spec.stepC + " °C" to 1)
                rows += Form.stepper(c, tr("Température"), if (temps.size > 30) listOf("10 °C" to 10) + fine else fine,
                    { if (machine.tempC == 0) tr("Sans chauffe") else "${machine.tempC} °C" }) {
                    val i = temps.indexOf(machine.tempC).coerceAtLeast(0)
                    set(machine.copy(tempC = temps[(i + it).coerceIn(temps.indices)]))
                }
            }
        }
        if (machine.program == Program.MANUAL) {
            rows += Form.stepper(c, tr("Vitesse"), listOf("1" to 1), { "${machine.speed}" }) {
                val want = machine.speed + it
                set(machine.copy(speed = want))
                if (want > machine.speed) limit(tr("Vitesse %d au plus avec ces réglages.", Rules.maxSpeed(machine)))
            }
            rows += Form.toggle(c, tr("Sens inverse"), machine.reverse) { set(machine.copy(reverse = it), repaint = true) }
            rows += Form.toggle(c, tr("Fouet monté"), machine.whisk) { set(machine.copy(whisk = it), repaint = true) }
        }
        if (machine.program == Program.STEAM) rows += Form.toggle(c, tr("Préchauffer 10 min avant"), machine.preheat == true) { machine = machine.copy(preheat = it) }
        panel.addView(card(*rows.toTypedArray()))
        val w = Ui.text(c, "", 15f, Ui.WARN)
        warning = w
        panel.addView(w, Ui.lp(t = 8))
    }

    private fun limit(t: String) { warning?.text = t }

    /** Réglage ramené aux limites du robot ; la page se redessine si une autre valeur a dû changer. */
    private fun set(m: Machine, repaint: Boolean = false) {
        val n = Rules.normalize(m)
        val fixed = n.copy(seconds = n.seconds.coerceAtMost(Rules.maxSeconds(n)))
        val touched = fixed.seconds != m.seconds || (fixed.speed != m.speed && m.speed == machine.speed)
        machine = fixed
        if (repaint || touched) panel.post { paint(); if (touched) limit(tr("Réglage ramené aux limites du robot.")) }
    }

    private fun programLabel(p: Program): String {
        val s = StepProgram.of(p.key) ?: return p.key
        return s.smart?.label ?: if (s == StepProgram.MANUAL) tr("Manuel") else s.kind.label
    }

    // ------------------------------------------------------------------ pesée

    private fun weighPanel() {
        (label.parent as? LinearLayout)?.removeView(label)
        panel.addView(label, Ui.lp(Ui.MATCH, Ui.u(52), b = 10))
        val chips = Ui.horizontal(c)
        for (line in ingredients) {
            val i = Cookidoo.ingredient(line)
            val g = i.qty.replace(',', '.').toDoubleOrNull()?.let { q -> when (i.unit.lowercase()) { "g" -> q; "kg" -> q * 1000; else -> null } }?.let { Math.round(it).toInt() }
            if (g == null || g !in 1..Weighing.MAX_GRAMS) continue
            chips.addView(Ui.toggleChip(c, line, false) {
                label.setText(i.name)
                grams = g
                ingredient = null
                paint()
            }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        }
        if (chips.childCount > 0) panel.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, Ui.lp(b = 12))
        panel.addView(card(Form.stepper(c, tr("Poids"), listOf("100" to 100, "10" to 10, "1" to 1), { tr("%d g", grams) }) {
            grams = (grams + it).coerceIn(1, Weighing.MAX_GRAMS)
        }))
    }

    // ------------------------------------------------------------------ résultat

    private fun result(): RlStep {
        val t = text.text.toString().trim()
        return when (kind) {
            Kind.TEXT -> RlStep(t)
            Kind.MACHINE -> other?.let { RlStep(t, other = it) } ?: RlStep(t, machine = toStep(machine))
            Kind.WEIGH -> label.text.toString().trim().let { l ->
                // Nom ou poids changé : la pesée ne vise plus la même ligne, elle sera rapprochée à l'envoi.
                val same = before.weigh == Weigh(l, grams)
                RlStep(t, weigh = Weigh(l, grams), ingredient = if (same) ingredient else null)
            }
            Kind.TIMER -> RlStep(t, timer = StepTimer(seconds))
        }
    }

    private fun finish() {
        val r = result()
        if (r.text.isEmpty() && kind == Kind.TEXT) { a.toast(tr("Écrivez la consigne de l'étape."), Ui.WARN); return }
        r.machine?.violations()?.firstOrNull()?.let { a.toast(it.message, Ui.WARN); return }
        leaving = true
        a.back()
        done(r)
    }

    override fun canLeave(): Boolean {
        if (leaving || result() == before || (step == null && result() == RlStep())) return true
        a.confirm(tr("Abandonner cette étape ?"), tr("Les changements de cette étape seront perdus."), tr("Abandonner"), tr("Continuer"), danger = true) {
            leaving = true
            a.back()
        }
        return false
    }

    private companion object {
        /** Limite de RecipeLog pour la vapeur : une heure. */
        const val STEAM_MAX_S = 3600

        fun fromStep(m: StepMachine): Machine = Machine(Program.of(m.program.key) ?: Program.MANUAL, m.seconds, m.speed, m.tempC, m.reverse,
            m.accessory == Accessory.WHISK, m.pulses, m.preheat)

        fun toStep(m: Machine): StepMachine = StepMachine(StepProgram.of(m.program.key) ?: StepProgram.MANUAL, m.seconds, m.speed, m.tempC, m.reverse,
            if (m.whisk) Accessory.WHISK else Accessory.BLADE, m.pulses, if (m.program == Program.STEAM) m.preheat == true else null)
    }
}
