package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.i18n.trKey
import app.toque.core.machine.Accessory
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobSpec
import app.toque.core.machine.Programs
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.StepMachine
import app.toque.core.smart.SmartProgram
import app.toque.ui.Anim
import app.toque.ui.Carrousel
import app.toque.ui.DessinView
import app.toque.ui.HoldButton
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Points
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.accelerateOnHold
import app.toque.ui.tap

/** Un programme et ses réglages, gardés tant que l'appli est ouverte. */
class Programme(
    /** Clé de son dessin ([app.toque.ui.ProgDessin]). */
    val dessin: String, val name: String, val text: String,
    var seconds: Int, val min: Int, val max: Int, val step: Int,
    /** Préchauffage fixe proposé au démarrage (vapeur), en secondes. */
    val preheatSeconds: Int = 0,
    val smart: SmartProgram? = null,
    /** Fabrique le programme (durée en ms, température). */
    val make: (Long, Int) -> JobSpec,
) {
    var celsius = smart?.defaultC ?: 0
    val steam get() = preheatSeconds > 0
    val adjustableDuration get() = min < max

    fun bumpDuration(dir: Int) {
        if (!adjustableDuration) return
        // Pas plus fin au début de la plage (une minute), puis le pas du programme.
        val pas = if (smart != null && step >= 300 && seconds + dir * 60 < 600) 60 else step.coerceAtLeast(1)
        seconds = (seconds + dir * pas).coerceIn(min, max)
    }

    /** Reprend la durée et la température d'une cuisson passée. */
    fun reprendre(m: StepMachine) {
        seconds = m.seconds.coerceIn(min, max)
        smart?.let { if (it.heated && m.tempC > 0) celsius = it.clampTemperature(m.tempC) }
    }

    fun bumpTemperature(dir: Int) {
        val p = smart ?: return
        if (p.adjustableTemperature) celsius = p.clampTemperature(celsius + dir * p.stepC)
    }

    /** Heure de fin annoncée. Sous-vide : le minuteur ne part qu'une fois la température atteinte. */
    fun end(): String = when {
        steam -> tr("Fin vers %s · %s avec préchauffage", Ui.endClock(seconds), Ui.endClock(seconds + preheatSeconds))
        smart?.preheat == true -> tr("Fin vers %s après préchauffage", Ui.endClock(seconds))
        else -> tr("Fin vers %s", Ui.endClock(seconds))
    }

    companion object {
        /** Cuisson des œufs, eau froide au départ. Durées à ajuster : elles dépendent de la taille et du nombre d'œufs. */
        val OEUFS = listOf(trKey("Coque") to 480, trKey("Mollet") to 600, trKey("Dur") to 840)

        fun duration(s: Int): String = when {
            s < 3600 -> Ui.duration(s)
            s % 3600 == 0 -> "${s / 3600} h"
            else -> "${s / 3600} h ${"%02d".format((s % 3600) / 60)}"
        }

        fun all(): List<Programme> {
            val base = listOf(
                Programme("petrir", JobKind.KNEAD.label, tr("Pâtes à pain, pizza, brioche. Alterne sens inverse et normal à vitesse 4."),
                    45, 30, 120, 5) { ms, _ -> Programs.knead(ms) },
                Programme("vapeur", JobKind.STEAM.label,
                    if (SmartProgram.available) tr("Mettez au moins 500 g d'eau dans le bol. 120 °C, brassage doux à vitesse 1 comme l'appli du Smart.")
                    else tr("Mettez au moins 500 g d'eau dans le bol. 120 °C, la lame reste immobile."),
                    1200, 300, 3600, 60, preheatSeconds = (Programs.STEAM_PREHEAT_MS / 1000L).toInt()) { ms, _ -> Programs.steam(ms) },
                Programme("rissoler", JobKind.TOAST.label, tr("Dorer oignons, lardons, viandes à 130 °C, avec un brassage doux en sens inverse."),
                    420, 180, 840, 30) { ms, _ -> Programs.toast(ms) },
            )
            val smart = if (!SmartProgram.available) emptyList() else SmartProgram.values().map { p ->
                Programme(dessin(p), p.label, p.description, p.defaultS, p.minS, p.maxS, p.stepS, smart = p) { ms, c -> p.job(ms, c) }
            }
            return base + smart
        }

        private fun dessin(p: SmartProgram): String = when (p) {
            SmartProgram.PUREE -> "mixer"
            SmartProgram.SMOOTHIE -> "smoothie"
            SmartProgram.KETTLE -> "bouilloire"
            SmartProgram.SLOW_COOK -> "mijoter"
            SmartProgram.SOUS_VIDE -> "sous-vide"
            SmartProgram.FERMENT -> "fermenter"
            SmartProgram.RICE -> "riz"
            SmartProgram.EGGS -> "oeufs"
            SmartProgram.CLEANING -> "prelaver"
        }
    }
}

/**
 * Un programme à la fois : son dessin au milieu, ses réglages et Démarrer dessous. La molette passe d'un programme
 * à l'autre, un appui démarre celui du milieu. « Tout voir » montre toutes les cartes.
 */
class ProgramsScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Programmes")
    override val section = Section.PROGRAMS

    val progs = Programme.all()
    private val p get() = progs[carrousel.index]
    private lateinit var carrousel: Carrousel
    private lateinit var points: Points
    private lateinit var texte: TextView
    private lateinit var eau: TextView
    private lateinit var fin: TextView
    private lateinit var reglages: LinearLayout
    private var duration: TextView? = null
    private var temperature: TextView? = null
    private var start: View? = null
    /** Coque, mollet, dur : seulement pour les œufs. */
    private var oeufs: LinearLayout? = null
    private var turbo: HoldButton? = null

    override val actions: View by lazy {
        val row = Ui.horizontal(c)
        row.addView(Ui.button(c, tr("Tout voir"), Ui.Style.SECONDARY, Icon.Kind.GRID, height = 44, textSize = 16f) { toutVoir() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 10))
        row.addView(Ui.button(c, tr("Turbo"), Ui.Style.SECONDARY, Icon.Kind.BOLT, height = 44, textSize = 16f) { ouvrirTurbo() })
        row
    }

    override fun build(): View {
        val root = Ui.vertical(c, Gravity.CENTER_HORIZONTAL)
        root.setPadding(0, 0, 0, Ui.u(18))
        carrousel = Carrousel(c, progs.map { it.dessin }, progs.map { it.name }) { montrer() }
        root.addView(carrousel, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        texte = Ui.text(c, "", 15.5f, Ui.TEXT2).apply { gravity = Gravity.CENTER; setPadding(Ui.u(24), 0, Ui.u(24), 0) }
        root.addView(texte, Ui.lp(t = 2))
        val infos = Ui.horizontal(c, Gravity.CENTER)
        eau = Ui.text(c, "", 15.5f, Ui.COOL, Ui.MEDIUM)
        infos.addView(eau, Ui.lp(Ui.WRAP, Ui.WRAP, r = 14))
        fin = Ui.text(c, "", 15f, Ui.TEXT3)
        infos.addView(fin)
        root.addView(infos, Ui.lp(t = 5))
        points = Points(c, progs.size)
        root.addView(points, Ui.lp(Ui.MATCH, Ui.u(10), t = 10))
        reglages = Ui.horizontal(c, Gravity.CENTER)
        root.addView(reglages, Ui.lp(Ui.MATCH, Ui.u(62), t = 14))
        montrer()
        return root
    }

    /** Le programme du milieu a changé : son texte et ses réglages arrivent en fondu. */
    private fun montrer() {
        if (!::reglages.isInitialized) return
        val p = p
        points.index = carrousel.index
        texte.text = p.text
        eau.visibility = if (p.steam) View.VISIBLE else View.GONE
        reglages.removeAllViews()
        duration = reglage(tr("Durée"), 156, p.adjustableDuration, fast = true) { d -> p.bumpDuration(d); refresh() }
        val smart = p.smart
        if (smart == SmartProgram.EGGS) {
            oeufs = LinearLayout(c)
            reglages.addView(oeufs, 0, Ui.lp(Ui.WRAP, Ui.WRAP, r = 24))
        } else oeufs = null
        temperature = if (smart != null && smart.heated) reglage(tr("Température"), 118, smart.adjustableTemperature) { d -> p.bumpTemperature(d); refresh() } else null
        val b = Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 60, textSize = 20f) { launch() }
        reglages.addView(b)
        start = b
        for (v in listOf<View>(texte, reglages)) {
            v.animate().cancel()
            v.alpha = 0f
            v.animate().alpha(1f).setStartDelay(0).setDuration(260).setInterpolator(Anim.SORTIE).start()
        }
        refresh()
        onSnapshot(a.snapshot)
    }

    /** « − valeur + » ; sans boutons quand la valeur est fixe. */
    private fun reglage(titre: String, largeur: Int, adjustable: Boolean, fast: Boolean = false, bump: (Int) -> Unit): TextView {
        fun bouton(k: Icon.Kind, d: Int) {
            val b = Ui.button(c, "", Ui.Style.SECONDARY, k, height = 58) { bump(d) }
            b.contentDescription = titre + if (d < 0) " −" else " +"
            if (fast) accelerateOnHold(b) { bump(d) }
            reglages.addView(b, Ui.lp(Ui.WRAP, Ui.WRAP, r = if (d > 0) 34 else 0))
        }
        if (adjustable) bouton(Icon.Kind.MINUS, -1)
        val v = Ui.text(c, "", 33f, Ui.TEXT, Ui.CHIFFRE).apply { gravity = Gravity.CENTER; maxLines = 1 }
        reglages.addView(v, LinearLayout.LayoutParams(Ui.u(largeur), Ui.WRAP).apply { if (!adjustable) rightMargin = Ui.u(14) })
        if (adjustable) bouton(Icon.Kind.PLUS, 1)
        return v
    }

    private fun refresh() {
        duration?.text = Programme.duration(p.seconds)
        temperature?.text = tr("%d °C", p.celsius)
        fin.text = p.end()
        oeufs?.let { box ->
            box.removeAllViews()
            box.addView(Ui.segmented(c, Programme.OEUFS.map { null to tr(it.first) }, Programme.OEUFS.indexOfFirst { it.second == p.seconds }, 56) { i ->
                p.seconds = Programme.OEUFS[i].second
                box.post { refresh() }
            })
        }
    }

    /** Pose au milieu le programme de [m], avec ses réglages. Rien ne démarre. */
    fun choisir(m: StepMachine) {
        view // l'écran peut ne jamais avoir été ouvert
        val i = progs.indexOfFirst { if (m.program.smart != null) it.smart == m.program.smart else it.smart == null && it.dessin == m.program.key }
        if (i < 0) return
        progs[i].reprendre(m)
        carrousel.poser(i)
        montrer()
    }

    private fun launch() {
        a.startJob(p.make(p.seconds * 1000L, p.celsius))
    }

    private fun toutVoir() = a.push(AllProgramsScreen(a, progs, carrousel.index) { i -> carrousel.poser(i); a.back() })

    /** Le Turbo n'est pas un programme : il tourne tant qu'on tient le bouton. */
    private fun ouvrirTurbo() {
        val card = Ui.vertical(c)
        card.background = Ui.feuille()
        card.setPadding(Ui.u(28), Ui.u(22), Ui.u(28), Ui.u(26))
        val head = Ui.horizontal(c)
        head.addView(Ui.badge(c, Icon.Kind.BOLT, Ui.WARN, Ui.WARN_SOFT, 44), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { rightMargin = Ui.u(14) })
        head.addView(Ui.title(c, tr("Turbo"), 25f), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val fermer = Ui.button(c, "", Ui.Style.GHOST, Icon.Kind.CLOSE, height = 44) { a.closeOverlay() }
        fermer.contentDescription = tr("Fermer")
        head.addView(fermer)
        card.addView(head)
        card.addView(Ui.text(c, tr("Turbo : impulsions à vitesse maximale, sans chauffe, 3 s maximum par appui."), 17f, Ui.TEXT2).apply { setLineSpacing(0f, 1.2f) }, Ui.lp(t = 14, b = 20))
        val b = HoldButton(c, tr("Maintenir pour Turbo"), onDown = {
            a.machine.turboDown(Accessory.BLADE) { v -> if (!v.ok) a.refusal(v) }
        }, onUp = { a.machine.turboUp() })
        turbo = b
        card.addView(b, Ui.lp(Ui.MATCH, Ui.u(84)))
        onSnapshot(a.snapshot)
        a.showOverlay(card, 520)
    }

    /** L'heure de fin suit l'horloge. */
    private val clockTick = object : Runnable {
        override fun run() {
            refresh()
            view.postDelayed(this, 15_000)
        }
    }

    override fun onShow() {
        view.removeCallbacks(clockTick)
        clockTick.run()
    }

    override fun onHide() {
        view.removeCallbacks(clockTick)
        if (a.snapshot.turboActive) a.machine.turboUp()
        turbo = null
    }

    override fun onSnapshot(s: Snapshot) {
        start?.let { Ui.setButtonEnabled(it, !s.busy) }
        eau.text = when {
            !s.hasSample -> tr("Eau : balance non connectée")
            s.weightG >= 500 -> tr("Eau : %d g, c'est assez", s.weightG)
            else -> tr("Eau : %d g sur 500 g minimum", maxOf(0, s.weightG))
        }
        turbo?.let {
            it.isEnabled = !s.busy || s.turboActive
            it.alpha = if (it.isEnabled) 1f else 0.35f
        }
    }

    override fun onKnob(delta: Int): Boolean {
        carrousel.tourner(delta)
        return true
    }

    override fun onKnobPress(): Boolean {
        // Pas pendant le mouvement : on ne démarre que le programme posé au milieu, qu'on a eu le temps de lire.
        if (!a.snapshot.busy && !carrousel.bouge) launch()
        return true
    }
}

/** « Tout voir » : tous les programmes en cartes d'une seule teinte. Toucher une carte la met au milieu ; rien ne démarre d'ici. */
class AllProgramsScreen(a: MainActivity, private val progs: List<Programme>, private var selected: Int, private val choisir: (Int) -> Unit) : Screen(a) {
    override val title = tr("Programmes")
    override val section = Section.PROGRAMS

    private val cards = ArrayList<LinearLayout>()
    private lateinit var rangees: ViewGroup

    override fun build(): View {
        val list = Ui.vertical(c)
        list.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(14))
        var row = Ui.horizontal(c, Gravity.TOP)
        for ((i, p) in progs.withIndex()) {
            if (i % 4 == 0) {
                row = Ui.horizontal(c, Gravity.TOP)
                list.addView(row, Ui.lp(t = if (i == 0) 0 else 13))
            }
            row.addView(card(i, p), LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { if (i % 4 < 3) rightMargin = Ui.u(13) })
        }
        // Rangée incomplète : cases vides pour garder la largeur des cartes.
        val reste = (4 - progs.size % 4) % 4
        repeat(reste) { k -> row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f).apply { if (k < reste - 1) rightMargin = Ui.u(13) }) }
        rangees = list
        marquer()
        return Ui.scroll(c, list)
    }

    private fun card(i: Int, p: Programme): LinearLayout {
        val card = Ui.vertical(c)
        card.background = Ui.carte()
        Ui.lift(card)
        card.addView(DessinView(c, p.dessin), LinearLayout.LayoutParams(Ui.MATCH, Ui.u(122)))
        val bas = Ui.horizontal(c)
        bas.setPadding(Ui.u(14), 0, Ui.u(14), 0)
        bas.addView(Ui.ellipsize(Ui.text(c, p.name, 16.5f, Ui.TEXT, Ui.MEDIUM)), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        bas.addView(Ui.text(c, Programme.duration(p.seconds), 14f, Ui.TEXT2), Ui.lp(Ui.WRAP, Ui.WRAP, l = 8))
        card.addView(bas, LinearLayout.LayoutParams(Ui.MATCH, Ui.u(37)))
        card.isClickable = true
        card.contentDescription = p.name
        card.tap { choisir(i) }
        cards += card
        return card
    }

    private fun marquer() {
        for ((i, v) in cards.withIndex()) v.foreground = if (i == selected) Ui.round(0, Ui.R_CARTE, Ui.ACCENT, 2.5f) else null
    }

    override fun onOpen() {
        view // la page est construite à la première ouverture
        Anim.cascade(rangees)
    }

    override fun onKnob(delta: Int): Boolean {
        selected = Math.floorMod(selected + delta, progs.size)
        marquer()
        val carte = cards[selected]
        carte.requestRectangleOnScreen(android.graphics.Rect(0, 0, carte.width, carte.height))
        return true
    }

    override fun onKnobPress(): Boolean {
        choisir(selected)
        return true
    }
}
