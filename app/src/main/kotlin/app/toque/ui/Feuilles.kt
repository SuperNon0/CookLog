package app.toque.ui

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.cooking.KeepWarm
import app.toque.core.cooking.Preset
import app.toque.core.cooking.Presets
import app.toque.core.cooking.ReadyPlan
import app.toque.core.i18n.tr
import app.toque.core.recipes.KitchenTimer
import app.toque.core.recipes.KitchenTimers
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepTimer
import app.toque.core.smart.SmartProgram
import java.util.Calendar

/** Feuilles qui s'ouvrent par-dessus un écran : minuteurs, réglages gardés, horaire, garder au chaud. */
object Feuilles {
    private fun feuille(a: MainActivity, icon: Icon.Kind, title: String): LinearLayout {
        val card = Ui.vertical(a)
        card.background = Ui.feuille()
        card.setPadding(Ui.u(28), Ui.u(22), Ui.u(28), Ui.u(24))
        val head = Ui.horizontal(a)
        head.addView(Ui.badge(a, icon, Ui.ACCENT, Ui.ACCENT_SOFT, 44), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { rightMargin = Ui.u(14) })
        head.addView(Ui.title(a, title, 25f), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val fermer = Ui.button(a, "", Ui.Style.GHOST, Icon.Kind.CLOSE, height = 44) { a.closeOverlay() }
        fermer.contentDescription = tr("Fermer")
        head.addView(fermer)
        card.addView(head)
        return card
    }

    private fun note(a: MainActivity, text: String, color: Int = Ui.TEXT2) = Ui.text(a, text, 16f, color).apply { setLineSpacing(0f, 1.2f) }

    // ------------------------------------------------------------------ minuteurs

    /** Libellé et temps restant de chaque ligne, tant que la feuille est ouverte. */
    private var clocks: List<Pair<KitchenTimer, TextView>> = emptyList()
    private var shown = ""
    private var sheet: View? = null

    private fun key(a: MainActivity) = a.timers.list.joinToString("|") { "${it.state} ${it.label}" }

    /** Les minuteurs ont avancé : la feuille ouverte suit. */
    fun timersMoved(a: MainActivity) {
        val s = sheet ?: return
        if (s.parent == null || !a.overlayShown) { sheet = null; clocks = emptyList(); return }
        if (key(a) != shown && a.currentFocus !is android.widget.EditText) minuteurs(a)
        else for ((t, v) in clocks) v.text = Ui.clock(t.remainingMs)
    }

    fun minuteurs(a: MainActivity) {
        val card = feuille(a, Icon.Kind.TIMER, tr("Minuteurs"))
        val rows = ArrayList<Pair<KitchenTimer, TextView>>()
        for (t in a.timers.list) {
            val row = Ui.horizontal(a)
            row.setPadding(Ui.u(18), Ui.u(8), Ui.u(8), Ui.u(8))
            row.background = Ui.round(Ui.SURFACE2, Ui.R_BOUTON)
            row.addView(Ui.ellipsize(Ui.text(a, t.label, 17f, Ui.TEXT, Ui.MEDIUM)), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val v = Ui.text(a, Ui.clock(t.remainingMs), 28f, if (t.state == KitchenTimer.State.PAUSED) Ui.TEXT3 else Ui.TEXT, Ui.CHIFFRE)
            row.addView(v, Ui.lp(Ui.WRAP, Ui.WRAP, l = 12, r = 12))
            rows += t to v
            row.addView(Ui.button(a, "+1 min", Ui.Style.GHOST, height = 46, textSize = 15f) { t.add(60_000); a.timerChanged() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 6))
            if (t.state != KitchenTimer.State.RINGING) {
                val paused = t.state == KitchenTimer.State.PAUSED
                val b = Ui.button(a, "", Ui.Style.SECONDARY, if (paused) Icon.Kind.PLAY else Icon.Kind.PAUSE, height = 46) {
                    if (paused) t.resume() else t.pause()
                    a.timerChanged()
                }
                b.contentDescription = if (paused) tr("Reprendre") else tr("Pause")
                row.addView(b, Ui.lp(Ui.WRAP, Ui.WRAP, r = 6))
            }
            val x = Ui.button(a, "", Ui.Style.SECONDARY, Icon.Kind.CLOSE, height = 46) { a.stopTimer(t) }
            x.contentDescription = tr("Annuler le minuteur")
            row.addView(x)
            card.addView(row, Ui.lp(t = 12))
        }
        if (a.timers.full) card.addView(note(a, tr("%d minuteurs au plus en même temps.", KitchenTimers.MAX)), Ui.lp(t = 16))
        else {
            var seconds = 300
            card.addView(Ui.label(a, tr("Nouveau minuteur"), Ui.TEXT2, 12.5f), Ui.lp(t = 20, b = 8))
            val name = Form.field(a, "", tr("Nom (four, pâte…)"))
            val quick = Ui.horizontal(a)
            lateinit var stepper: LinearLayout
            fun go(s: Int) {
                a.hideKeyboard()
                val label = name.text.toString().trim().ifEmpty { tr("Minuteur %s", StepTimer(s).summary) }
                name.clearFocus()
                if (a.startTimer(label, StepTimer(s))) a.closeOverlay()
            }
            for ((i, m) in intArrayOf(1, 3, 5, 10, 15, 30, 45).withIndex()) {
                val b = Ui.button(a, "$m min", Ui.Style.SECONDARY, height = 50, textSize = 16f) { go(m * 60) }
                b.setPadding(0, 0, 0, 0)
                quick.addView(b, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { if (i > 0) leftMargin = Ui.u(8) })
            }
            card.addView(name, Ui.lp(Ui.MATCH, Ui.u(50)))
            card.addView(quick, Ui.lp(t = 12))
            stepper = Form.stepper(a, tr("Autre durée"), listOf(tr("1 h") to 3600, "5 min" to 300, "10 s" to 10), { StepTimer(seconds).summary }) { d ->
                seconds = (seconds + d).coerceIn(10, StepTimer.MAX_S)
            }
            card.addView(stepper, Ui.lp(t = 14))
            val end = Ui.horizontal(a, Gravity.END)
            end.addView(Ui.button(a, tr("Lancer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 52) { go(seconds) })
            card.addView(end, Ui.lp(t = 14))
        }
        clocks = rows
        shown = key(a)
        a.showOverlay(card, 860)
        sheet = card
    }

    // ------------------------------------------------------------------ réglages gardés

    /** [now] : le réglage affiché, à garder. [use] : pose un réglage gardé, sans rien démarrer. */
    fun reglages(a: MainActivity, now: StepMachine, use: (StepMachine) -> Unit) {
        val card = feuille(a, Icon.Kind.STAR, tr("Mes réglages"))
        val list = a.app.cuisine.presets
        if (list.isEmpty()) card.addView(note(a, tr("Gardez ici les réglages que vous refaites souvent : un appui les remet, sans démarrer.")), Ui.lp(t = 14))
        else {
            val box = Ui.vertical(a)
            for (p in list) {
                val row = Ui.horizontal(a)
                row.setPadding(Ui.u(18), Ui.u(6), Ui.u(6), Ui.u(6))
                row.minimumHeight = Ui.u(58)
                row.background = Ui.pressable(Ui.round(Ui.SURFACE2, Ui.R_BOUTON), Ui.R_BOUTON)
                val t = Ui.vertical(a)
                t.addView(Ui.ellipsize(Ui.text(a, p.name, 18f, Ui.TEXT, Ui.MEDIUM)))
                t.addView(Ui.ellipsize(Ui.text(a, p.machine.summary, 14.5f, Ui.TEXT2)), Ui.lp(t = 2))
                row.addView(t, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
                val x = Ui.button(a, "", Ui.Style.GHOST, Icon.Kind.CLOSE, height = 46) {
                    a.confirm(tr("Supprimer ce réglage ?"), p.name, tr("Supprimer"), danger = true) { a.app.cuisine.drop(p); reglages(a, now, use) }
                }
                x.contentDescription = tr("Supprimer")
                row.addView(x)
                row.isClickable = true
                row.tap { a.closeOverlay(); use(p.machine) }
                box.addView(row, Ui.lp(b = 8))
            }
            card.addView(Ui.scroll(a, box), Ui.lp(Ui.MATCH, if (list.size > 4) Ui.u(270) else Ui.WRAP, t = 16))
        }
        card.addView(Ui.label(a, tr("Garder le réglage affiché"), Ui.TEXT2, 12.5f), Ui.lp(t = 14, b = 6))
        card.addView(Ui.text(a, now.summary, 17f, Ui.TEXT))
        val row = Ui.horizontal(a)
        val name = Form.field(a, "", tr("Nom (béchamel, soupe…)"))
        row.addView(name, LinearLayout.LayoutParams(0, Ui.u(52), 1f).apply { rightMargin = Ui.u(10) })
        row.addView(Ui.button(a, tr("Garder"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 52) {
            val n = name.text.toString().trim().take(40)
            if (n.isEmpty()) a.toast(tr("Donnez-lui un nom"), Ui.WARN, refus = true)
            else if (list.size >= Presets.MAX && list.none { it.name.equals(n, true) }) a.toast(tr("%d réglages au plus : supprimez-en un", Presets.MAX), Ui.WARN, refus = true)
            else {
                a.app.cuisine.keep(Preset(n, now))
                a.closeOverlay()
                a.toast(tr("Réglage gardé : %s", n), Ui.OK)
            }
        })
        card.addView(row, Ui.lp(t = 10))
        a.showOverlay(card, 700)
    }

    // ------------------------------------------------------------------ prêt à telle heure

    fun horaire(a: MainActivity, r: Recipe, factor: Double) {
        val card = feuille(a, Icon.Kind.CLOCK, tr("Prêt à telle heure"))
        val now = System.currentTimeMillis()
        val old = a.app.cuisine.plan?.takeIf { it.recipeId == r.id && !it.over(now) }
        if (Calendar.getInstance().get(Calendar.YEAR) < 2026) {
            card.addView(note(a, tr("Le robot n'a pas encore l'heure. Connectez-le au Wi-Fi ou réglez l'heure, puis revenez ici."), Ui.WARN), Ui.lp(t = 16))
            a.showOverlay(card, 640)
            return
        }
        var minutes = old?.minutes ?: ReadyPlan.minutes(r)
        // Au quart d'heure, avec le temps de cuisiner devant soi.
        val quarter = 15 * 60_000L
        var ready = old?.readyAt ?: ((now + (minutes + 15) * 60_000L + quarter - 1) / quarter * quarter)
        val info = note(a, "", Ui.ACCENT).apply { textSize; typeface = Ui.MEDIUM }
        fun plan() = ReadyPlan(r.id, r.title, factor, ready, minutes)
        fun day(ms: Long): String {
            val c1 = Calendar.getInstance()
            val c2 = Calendar.getInstance().apply { timeInMillis = ms }
            return if (c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)) MainActivity.clock(ms) else tr("demain à %s", MainActivity.clock(ms))
        }
        fun refresh() {
            info.text = if (plan().startAt <= now) tr("Il faudrait commencer tout de suite.") else tr("Le robot sonnera à %s : c'est l'heure de commencer.", day(plan().startAt))
        }
        card.addView(note(a, r.title), Ui.lp(t = 12))
        card.addView(Form.stepper(a, tr("Prêt à"), listOf(tr("1 h") to 60, "5 min" to 5), { day(ready) }) { d ->
            ready = (ready + d * 60_000L).coerceIn(now + 5 * 60_000L, now + 23 * 3_600_000L); refresh()
        }, Ui.lp(t = 18))
        card.addView(Form.stepper(a, tr("Durée de la recette"), listOf("30 min" to 30, "5 min" to 5), { Ui.minutes(minutes) }) { d ->
            minutes = (minutes + d).coerceIn(5, 23 * 60); refresh()
        }, Ui.lp(t = 12))
        card.addView(info, Ui.lp(t = 18))
        card.addView(note(a, tr("Rien ne démarre tout seul. Le robot doit rester allumé.")), Ui.lp(t = 4))
        val row = Ui.horizontal(a, Gravity.END or Gravity.CENTER_VERTICAL)
        if (old != null) row.addView(Ui.button(a, tr("Supprimer l'horaire"), Ui.Style.GHOST, height = 52) { a.app.cuisine.plan(null); a.closeOverlay(); a.timerChanged() })
        row.addView(Ui.button(a, tr("Me prévenir"), Ui.Style.PRIMARY, Icon.Kind.CHECK, height = 52) {
            val other = a.app.cuisine.plan?.takeIf { it.recipeId != r.id && !it.over(System.currentTimeMillis()) }
            fun go() { a.app.cuisine.plan(plan()); a.closeOverlay(); a.timerChanged() }
            // Un seul horaire à la fois : on ne remplace pas l'autre sans le dire.
            if (other == null) go() else a.confirm(tr("Un horaire est déjà prévu"), tr("%s, pour %s. Le remplacer ?", other.title, MainActivity.clock(other.readyAt)), tr("Remplacer"), icon = Icon.Kind.CLOCK) { go() }
        }, Ui.lp(Ui.WRAP, Ui.WRAP, l = 12))
        card.addView(row, Ui.lp(t = 20))
        refresh()
        a.showOverlay(card, 720)
    }

    /** L'horaire prévu, touché en haut de l'écran. */
    fun horairePrevu(a: MainActivity) {
        val p = a.app.cuisine.plan ?: return
        a.confirm(tr("Prêt à %s", MainActivity.clock(p.readyAt)), tr("%s : commencer à %s.", p.title, MainActivity.clock(p.startAt)),
            tr("Ouvrir la recette"), tr("Fermer"), icon = Icon.Kind.CLOCK) { a.openPlan() }
    }

    // ------------------------------------------------------------------ garder au chaud

    fun gardeAuChaud(a: MainActivity) {
        val card = feuille(a, Icon.Kind.THERMO, tr("Garder au chaud"))
        card.addView(note(a, tr("%d °C, avec un brassage doux pendant les dix premières minutes. Le robot s'arrête seul à la fin.", KeepWarm.CELSIUS)), Ui.lp(t = 14))
        val row = Ui.horizontal(a)
        for ((i, m) in KeepWarm.MINUTES.withIndex()) {
            row.addView(Ui.button(a, Ui.minutes(m), if (i == 1) Ui.Style.PRIMARY else Ui.Style.SECONDARY, Icon.Kind.PLAY, height = 64, textSize = 19f) {
                a.closeOverlay()
                a.startJob(SmartProgram.SLOW_COOK.job(m * 60_000L, KeepWarm.CELSIUS, tr("Garder au chaud")))
            }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { if (i > 0) leftMargin = Ui.u(10) })
        }
        card.addView(row, Ui.lp(t = 20))
        a.showOverlay(card, 640)
    }
}
