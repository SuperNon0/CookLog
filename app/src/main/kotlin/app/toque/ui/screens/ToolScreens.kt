package app.toque.ui.screens

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.toque.Prefs
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.core.protocol.Mcc
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui

/**
 * Diagnostic de la base : d'abord ce qui va ou ne va pas, en clair ; à droite les valeurs brutes et les
 * messages échangés, pour chercher une panne. Rien ici ne commande le vrai robot.
 */
class DiagnosticsScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Diagnostic")
    override val section = Section.SETTINGS
    private lateinit var table: TextView
    private lateinit var frames: TextView
    private lateinit var lines: LinearLayout
    private val states = ArrayList<Pair<Icon, TextView>>()
    /** Messages reçus de la base, pour en compter le nombre par seconde. */
    private val received = ArrayDeque<Pair<Long, Long>>()

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(6), Ui.u(24), Ui.u(20))
        val left = Ui.vertical(c)
        val why = Ui.card(c)
        why.addView(Ui.text(c, tr("La base est la carte électronique sous l'écran : elle fait tourner la lame, chauffe et pèse. CookLog lui parle plusieurs fois par seconde et montre ici ses réponses. Utile quand le robot se comporte bizarrement."),
            15.5f, Ui.TEXT2).apply { setLineSpacing(0f, 1.2f) })
        left.addView(why)
        lines = Ui.card(c)
        for (l in listOf(tr("Dialogue avec la base"), tr("Alerte"), tr("Couvercle"), tr("Bol"), tr("Lame"), tr("Chauffe"), tr("Température"), tr("Balance"))) {
            val row = Ui.horizontal(c)
            val icon = Icon(c, Icon.Kind.CHECK, Ui.OK)
            row.addView(icon, LinearLayout.LayoutParams(Ui.u(20), Ui.u(20)).apply { rightMargin = Ui.u(12) })
            row.addView(Ui.text(c, l, 16.5f, Ui.TEXT2), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val v = Ui.text(c, "", 16.5f, Ui.TEXT, Ui.MEDIUM).apply { gravity = Gravity.END }
            row.addView(v)
            states += icon to v
            lines.addView(row, Ui.lp(t = if (states.size == 1) 0 else 11))
        }
        left.addView(lines, Ui.lp(t = 14))
        root.addView(Ui.scroll(c, left), LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = Ui.u(16) })
        val right = Ui.vertical(c)
        if (a.prefs.mode == Prefs.Mode.DEMO) {
            val sim = Ui.card(c)
            sim.addView(Ui.text(c, tr("BASE SIMULÉE"), 15f, Ui.TEXT2, Ui.MEDIUM))
            val r1 = Ui.horizontal(c)
            r1.addView(Ui.button(c, tr("Ouvrir couvercle"), Ui.Style.SECONDARY, Icon.Kind.LID, height = 54, textSize = 16f) { a.machine.simulate(lid = true) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
            r1.addView(Ui.button(c, tr("Fermer"), Ui.Style.SECONDARY, height = 54, textSize = 16f) { a.machine.simulate(lid = false) })
            sim.addView(r1, Ui.lp(t = 10))
            val r2 = Ui.horizontal(c)
            r2.addView(Ui.button(c, tr("Erreur moteur"), Ui.Style.SECONDARY, Icon.Kind.WARNING, height = 54, textSize = 16f) { a.machine.simulate(error = 5) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
            r2.addView(Ui.button(c, tr("Effacer"), Ui.Style.SECONDARY, height = 54, textSize = 16f) { a.machine.simulate(error = 0) })
            sim.addView(r2, Ui.lp(t = 10))
            right.addView(sim, Ui.lp(b = 14))
        }
        val card = Ui.card(c)
        card.addView(Ui.text(c, tr("VALEURS BRUTES"), 13.5f, Ui.TEXT2, Ui.MEDIUM))
        table = Ui.text(c, "", 12.5f, Ui.TEXT).apply { typeface = Typeface.MONOSPACE; setLineSpacing(0f, 1.15f) }
        card.addView(table, Ui.lp(t = 8))
        card.addView(Ui.text(c, tr("TRAMES"), 13.5f, Ui.TEXT2, Ui.MEDIUM), Ui.lp(t = 14))
        frames = Ui.text(c, "", 12.5f, Ui.COOL).apply { typeface = Typeface.MONOSPACE; setLineSpacing(0f, 1.2f) }
        card.addView(frames, Ui.lp(t = 6))
        right.addView(card)
        root.addView(Ui.scroll(c, right), LinearLayout.LayoutParams(Ui.u(500), Ui.MATCH))
        return root
    }

    private fun set(i: Int, text: String, ok: Boolean? = true) {
        val (icon, v) = states[i]
        v.text = text
        // Une simple information (couvercle ouvert) n'est pas une erreur.
        icon.set(if (ok == false) Icon.Kind.WARNING else if (ok == null) Icon.Kind.INFO else Icon.Kind.CHECK)
        icon.color = if (ok == false) Ui.DANGER else if (ok == null) Ui.TEXT3 else Ui.OK
    }

    private fun rate(s: Snapshot): Double {
        val now = android.os.SystemClock.elapsedRealtime()
        if (received.isNotEmpty() && s.rxFrames < received.last().second) received.clear()
        received.addLast(now to s.rxFrames)
        while (received.size > 2 && now - received.first().first > 5_000) received.removeFirst()
        val (t0, n0) = received.first()
        return if (now - t0 < 1_000) -1.0 else (s.rxFrames - n0) * 1000.0 / (now - t0)
    }

    override fun onSnapshot(s: Snapshot) {
        fun yn(b: Boolean) = if (b) tr("oui") else tr("non")
        val r = rate(s)
        when {
            !s.ready || !s.hasSample -> set(0, s.link.label, false)
            r < 0 -> set(0, tr("normal"))
            else -> set(0, tr("normal, %.1f réponses par seconde", r), r > 1.0)
        }
        set(1, s.faultMessage.ifEmpty { if (s.boardErrorCode != 0) Mcc.boardErrorMessage(s.boardErrorCode) else tr("aucune") }, !s.hasFault && s.boardErrorCode == 0)
        set(2, if (!s.hasSample) "—" else if (s.lidOpen) tr("ouvert") else tr("fermé"), if (s.lidOpen || !s.hasSample) null else true)
        set(3, if (!s.hasSample) "—" else if (s.bowlDetected) tr("en place") else tr("absent"), if (s.bowlDetected && s.hasSample) true else null)
        set(4, if (s.motorOn) tr("tourne, vitesse %d", s.speedLevel) else tr("arrêtée"), if (s.motorOn) true else null)
        set(5, if (s.heaterOn) tr("en marche, consigne %d °C", s.targetTempC) else tr("arrêtée"), if (s.heaterOn) true else null)
        set(6, if (s.hasSample) tr("%d °C", s.actualTempC) else "—", if (s.hot) false else if (s.hasSample) true else null)
        val last = a.scaleSettle.last
        set(7, if (!s.hasSample) "—" else if (s.scaleState == "overload") tr("Surcharge")
            else if (last == null) tr("%d g", s.weightG)
            else tr("%d g · dernière pesée posée en %.1f s", s.weightG, last.ms / 1000.0), if (!s.hasSample) null else s.scaleState != "overload")
        table.text = buildString {
            append(tr("Liaison").padEnd(17)).append(s.link.label).append('\n')
            append(tr("Transport").padEnd(17)).append(s.transportName.ifEmpty { "—" }).append(if (s.transportUp) " (" + tr("ouvert") + ")" else " (" + tr("fermé") + ")").append('\n')
            append(tr("Âge échantillon").padEnd(17)).append(if (s.sampleAgeMs < 0) "—" else "${s.sampleAgeMs} ms").append('\n')
            append(tr("Alerte").padEnd(17)).append(s.faultMessage.ifEmpty { tr("aucune") }).append('\n')
            append(tr("Moteur / chauffe").padEnd(17)).append(yn(s.motorOn)).append(" / ").append(yn(s.heaterOn)).append('\n')
            append(tr("Régime").padEnd(17)).append(s.rpm).append(" ").append(tr("tr/min (niveau %d)", s.speedLevel)).append("\n")
            append(tr("Température").padEnd(17)).append(s.actualTempC).append(" ").append(tr("°C (consigne %d °C)", s.targetTempC)).append("\n")
            append(tr("Poids").padEnd(17)).append(s.weightG).append(" g · ").append(s.scaleState).append(if (s.scaleStable) " · " + tr("stable") else "").append('\n')
            append(tr("Couvercle ouvert").padEnd(17)).append(yn(s.lidOpen)).append('\n')
            append(tr("Bol détecté").padEnd(17)).append(yn(s.bowlDetected)).append('\n')
            append(tr("Erreur base").padEnd(17)).append(if (s.boardErrorCode == 0) tr("aucune") else "${s.boardErrorCode} · ${Mcc.boardErrorMessage(s.boardErrorCode)}").append('\n')
            append(tr("Firmware base").padEnd(17)).append(s.firmware).append('\n')
            append(tr("Programme").padEnd(17)).append(s.jobLabel.ifEmpty { "—" }).append(' ').append(s.jobState).append('\n')
            append(tr("Commande").padEnd(17)).append(s.wireOperation).append(" v").append(s.wireSpeed).append(" t").append(s.wireTempLevel).append('\n')
            append(tr("Trames TX/RX").padEnd(17)).append(s.txFrames).append(" / ").append(s.rxFrames).append(" · ").append(tr("invalides %d", s.invalidFrames))
        }
        frames.text = "TX " + s.txHex.ifEmpty { "—" } + "\n\nRX " + s.rxHex.ifEmpty { "—" }
    }
}

/** Journal de l'appli (démarrages, synchros, alertes, plantages). */
class LogScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Journal")
    override val section = Section.SETTINGS
    private lateinit var text: TextView
    private lateinit var scroll: ScrollView

    override fun build(): View {
        val root = Ui.vertical(c)
        root.setPadding(Ui.u(24), Ui.u(6), Ui.u(24), Ui.u(20))
        root.addView(Ui.text(c, tr("Tout ce que le robot a fait, le plus récent en bas : démarrages, synchros, alertes, erreurs. En cas de souci, une photo de cette page aide à trouver la cause."),
            15.5f, Ui.TEXT2).apply { setLineSpacing(0f, 1.18f) }, Ui.lp(b = 12))
        val card = Ui.card(c)
        text = Ui.text(c, "", 14f, Ui.TEXT2).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        scroll = Ui.scroll(c, text)
        card.addView(scroll, Ui.lp(Ui.MATCH, Ui.MATCH))
        root.addView(card, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        val row = Ui.horizontal(c)
        row.addView(Ui.button(c, tr("Rafraîchir"), Ui.Style.SECONDARY, Icon.Kind.SYNC, height = 56) { load() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        row.addView(Ui.button(c, tr("Effacer"), Ui.Style.GHOST, height = 56) { a.app.log.clear(); a.machine.clearLog(); load() })
        root.addView(row, Ui.lp(t = 12))
        return root
    }

    /** Journal de l'interface et celui du pilote moteur (autre appli), mêlés dans l'ordre des heures. */
    private fun load() {
        val ui = a.app.log.read()
        text.text = ui.ifEmpty { tr("Journal vide.") }
        a.machine.readLog { pilot ->
            text.text = merge(ui, pilot).ifEmpty { tr("Journal vide.") }
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun merge(a: String, b: String): String {
        val date = Regex("^(\\d\\d)/(\\d\\d) (\\d\\d:\\d\\d:\\d\\d) ")
        fun entries(t: String): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            for (line in t.lines()) {
                if (line.isEmpty()) continue
                val m = date.find(line)
                if (m != null || out.isEmpty()) out += (m?.let { "${it.groupValues[2]}${it.groupValues[1]} ${it.groupValues[3]}" } ?: "") to line
                else out[out.size - 1] = out.last().first to out.last().second + "\n" + line
            }
            return out
        }
        return (entries(a) + entries(b)).sortedBy { it.first }.joinToString("\n") { it.second }
    }

    override fun onShow() = load()
}
