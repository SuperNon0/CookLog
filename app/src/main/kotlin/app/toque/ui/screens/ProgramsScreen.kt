package app.toque.ui.screens

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.R
import app.toque.core.i18n.tr
import app.toque.core.machine.Accessory
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobSpec
import app.toque.core.machine.Programs
import app.toque.core.machine.Snapshot
import app.toque.core.smart.SmartProgram
import app.toque.ui.Anim
import app.toque.ui.HoldButton
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.ProgImages
import app.toque.ui.ProgressLine
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui
import app.toque.ui.accelerateOnHold
import app.toque.ui.tap

/** Un programme de la grille et ses réglages, gardés tant que l'appli est ouverte. */
class Programme(
    val image: Int, val name: String, val text: String,
    var seconds: Int, val min: Int, val max: Int, val step: Int,
    /** Préchauffage fixe proposé au démarrage (vapeur), en secondes. */
    val preheatSeconds: Int = 0,
    val smart: SmartProgram? = null,
    /** Fabrique le programme (durée en ms, température) ; null pour le Turbo, qui se tient au doigt. */
    val make: ((Long, Int) -> JobSpec)?,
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
        fun duration(s: Int): String = when {
            s < 3600 -> Ui.duration(s)
            s % 3600 == 0 -> "${s / 3600} h"
            else -> "${s / 3600} h ${"%02d".format((s % 3600) / 60)}"
        }

        fun all(): List<Programme> {
            val base = listOf(
                Programme(R.drawable.prog_petrir, JobKind.KNEAD.label, tr("Pâtes à pain, pizza, brioche. Alterne sens inverse et normal à vitesse 4."),
                    45, 30, 120, 5) { ms, _ -> Programs.knead(ms) },
                Programme(R.drawable.prog_vapeur, JobKind.STEAM.label,
                    if (SmartProgram.available) tr("Mettez au moins 500 g d'eau dans le bol. 120 °C, brassage doux à vitesse 1 comme l'appli du Smart.")
                    else tr("Mettez au moins 500 g d'eau dans le bol. 120 °C, la lame reste immobile."),
                    1200, 300, 3600, 60, preheatSeconds = (Programs.STEAM_PREHEAT_MS / 1000L).toInt()) { ms, _ -> Programs.steam(ms) },
                Programme(R.drawable.prog_rissoler, JobKind.TOAST.label, tr("Dorer oignons, lardons, viandes à 130 °C, avec un brassage doux en sens inverse."),
                    420, 180, 840, 30) { ms, _ -> Programs.toast(ms) },
            )
            val smart = if (!SmartProgram.available) emptyList() else SmartProgram.values().map { p ->
                Programme(image(p), p.label, p.description, p.defaultS, p.minS, p.maxS, p.stepS, smart = p) { ms, c -> p.job(ms, c) }
            }
            val turbo = Programme(R.drawable.prog_turbo, tr("Turbo"),
                tr("Turbo : impulsions à vitesse maximale, sans chauffe, 3 s maximum par appui."), 0, 0, 0, 0, make = null)
            return base + smart + turbo
        }

        private fun image(p: SmartProgram): Int = when (p) {
            SmartProgram.PUREE -> R.drawable.prog_mixer
            SmartProgram.SMOOTHIE -> R.drawable.prog_smoothie
            SmartProgram.KETTLE -> R.drawable.prog_bouilloire
            SmartProgram.SLOW_COOK -> R.drawable.prog_mijoter
            SmartProgram.SOUS_VIDE -> R.drawable.prog_sous_vide
            SmartProgram.FERMENT -> R.drawable.prog_fermenter
            SmartProgram.RICE -> R.drawable.prog_riz
            SmartProgram.EGGS -> R.drawable.prog_oeufs
            SmartProgram.CLEANING -> R.drawable.prog_prelavage
        }
    }
}

/** Tous les programmes en images. Toucher une image ouvre ses réglages ; rien ne démarre d'ici. */
class ProgramsScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Programmes")
    override val section = Section.PROGRAMS

    val progs = Programme.all()
    private val cards = ArrayList<LinearLayout>()
    private val metas = ArrayList<TextView>()
    private var selected = 0
    private lateinit var rangees: LinearLayout

    override fun build(): View {
        val cols = if (progs.size > 8) 5 else 4
        val list = Ui.vertical(c)
        list.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(14))
        var row = Ui.horizontal(c, Gravity.TOP)
        for ((i, p) in progs.withIndex()) {
            if (i % cols == 0) {
                row = Ui.horizontal(c, Gravity.TOP)
                list.addView(row, Ui.lp(t = if (i == 0) 0 else 12))
            }
            row.addView(card(i, p, if (cols == 5) 116 else 130), LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { if (i % cols < cols - 1) rightMargin = Ui.u(12) })
        }
        // Rangée incomplète : cases vides pour garder la largeur des cartes.
        val reste = (cols - progs.size % cols) % cols
        repeat(reste) { k -> row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f).apply { if (k < reste - 1) rightMargin = Ui.u(12) }) }
        rangees = list
        refresh()
        return Ui.scroll(c, list)
    }

    private fun card(i: Int, p: Programme, photo: Int): LinearLayout {
        val card = Ui.vertical(c)
        card.clipToOutline = true
        Ui.lift(card)
        val cadre = FrameLayout(c)
        cadre.setBackgroundColor(Ui.SURFACE2)
        val image = ProgImages.vue(c)
        ProgImages.poser(image, p.image, vignette = true)
        cadre.addView(image, Ui.flp())
        card.addView(cadre, LinearLayout.LayoutParams(Ui.MATCH, Ui.u(photo)))
        val bas = Ui.vertical(c)
        bas.setPadding(Ui.u(13), Ui.u(7), Ui.u(10), Ui.u(9))
        bas.addView(Ui.ellipsize(Ui.text(c, p.name, 16.5f, Ui.TEXT, Ui.MEDIUM)))
        val meta = Ui.ellipsize(Ui.text(c, "", 13.5f, Ui.TEXT2))
        bas.addView(meta, Ui.lp(t = 1))
        card.addView(bas)
        card.isClickable = true
        card.contentDescription = p.name
        card.tap { selected = i; ouvrir() }
        cards += card
        metas += meta
        return card
    }

    private fun ouvrir() {
        refresh()
        a.push(ProgramScreen(a, progs[selected]))
    }

    private fun refresh() {
        for ((i, p) in progs.withIndex()) {
            metas[i].text = when {
                p.make == null -> tr("3 s maximum")
                p.celsius > 0 -> Programme.duration(p.seconds) + " · " + tr("%d °C", p.celsius)
                else -> Programme.duration(p.seconds)
            }
            // Bord par-dessus l'image : elle le cacherait s'il restait au fond de la carte.
            cards[i].background = Ui.carte()
            cards[i].foreground = if (i == selected) Ui.round(0, Ui.R_CARTE, Ui.ACCENT, 2.5f) else null
        }
    }

    override fun onOpen() {
        view // la page est construite à la première ouverture
        Anim.cascade(rangees)
    }

    override fun onShow() = refresh()

    override fun onKnob(delta: Int): Boolean {
        selected = (selected + delta).coerceIn(0, progs.size - 1)
        refresh()
        val carte = cards[selected]
        carte.requestRectangleOnScreen(android.graphics.Rect(0, 0, carte.width, carte.height))
        return true
    }

    override fun onKnobPress(): Boolean {
        ouvrir()
        return true
    }
}

/** Un programme : son image, ce qu'il fait, ses réglages et Démarrer. */
class ProgramScreen(a: MainActivity, private val p: Programme) : Screen(a) {
    override val title = p.name
    override val section = Section.PROGRAMS

    private var duration: TextView? = null
    private var finish: TextView? = null
    private var temperature: TextView? = null
    private var start: View? = null
    private var turbo: HoldButton? = null
    private var water: ProgressLine? = null
    private var waterText: TextView? = null

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(16))

        val gauche = Ui.vertical(c)
        val cadre = FrameLayout(c)
        cadre.background = Ui.round(Ui.SURFACE2, Ui.R_FEUILLE)
        cadre.clipToOutline = true
        val image = ProgImages.vue(c)
        ProgImages.poser(image, p.image, vignette = false)
        cadre.addView(image, Ui.flp())
        // Avec le bandeau de cuisson, c'est l'image qui rétrécit, jamais la consigne.
        gauche.addView(cadre, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        gauche.addView(Ui.text(c, p.text, 17f, Ui.TEXT2).apply { setLineSpacing(0f, 1.2f) }, Ui.lp(t = 14))
        if (p.steam) gauche.addView(eau(), Ui.lp(t = 10))
        root.addView(gauche, LinearLayout.LayoutParams(0, Ui.MATCH, 1.35f).apply { rightMargin = Ui.u(18) })

        val droite = Ui.vertical(c)
        droite.background = Ui.carte()
        droite.setPadding(Ui.u(24), Ui.u(20), Ui.u(24), Ui.u(22))
        Ui.lift(droite)
        if (p.make == null) {
            droite.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
            droite.addView(Ui.text(c, tr("3 s maximum"), 34f, Ui.TEXT, Ui.CHIFFRE).apply { gravity = Gravity.CENTER })
            droite.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
            val b = HoldButton(c, tr("Maintenir pour Turbo"), onDown = {
                a.machine.turboDown(Accessory.BLADE) { v -> if (!v.ok) a.refusal(v) }
            }, onUp = { a.machine.turboUp() })
            turbo = b
            droite.addView(b, Ui.lp(Ui.MATCH, Ui.u(72)))
        } else {
            // La durée seule se place au milieu de la carte.
            if (p.smart?.heated != true) droite.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
            duration = reglage(droite, tr("Durée"), Icon.Kind.CLOCK, p.adjustableDuration, 46f, fast = true) { d -> p.bumpDuration(d); refresh() }
            finish = Ui.text(c, "", 14f, Ui.TEXT2).apply { gravity = Gravity.CENTER }
            droite.addView(finish, Ui.lp(Ui.MATCH, Ui.WRAP, t = 4))
            val smart = p.smart
            if (smart != null && smart.heated) {
                droite.addView(Ui.divider(c), Ui.lp(Ui.MATCH, Ui.u(1), t = 16, b = 16))
                temperature = reglage(droite, tr("Température"), Icon.Kind.THERMO, smart.adjustableTemperature, 38f) { d -> p.bumpTemperature(d); refresh() }
            }
            droite.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
            val b = Ui.button(c, tr("Démarrer"), Ui.Style.PRIMARY, Icon.Kind.PLAY, height = 66, textSize = 21f) { launch() }
            start = b
            droite.addView(b, Ui.lp(t = 12))
        }
        root.addView(droite, LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        refresh()
        return root
    }

    /** Eau dans le bol : au moins 500 g pour la vapeur. */
    private fun eau(): View {
        val w = Ui.vertical(c)
        w.background = Ui.round(Ui.COOL_SOFT, Ui.R_BOUTON)
        w.setPadding(Ui.u(14), Ui.u(10), Ui.u(14), Ui.u(12))
        val t = Ui.text(c, "", 15f, Ui.COOL, Ui.MEDIUM)
        w.addView(t)
        val l = ProgressLine(c).apply { color = Ui.COOL; track = Ui.SURFACE }
        w.addView(l, Ui.lp(Ui.MATCH, Ui.u(8), t = 7))
        waterText = t
        water = l
        return w
    }

    /** Titre, puis « − valeur + » ; sans boutons quand la valeur est fixe. */
    private fun reglage(dans: LinearLayout, titre: String, icon: Icon.Kind, adjustable: Boolean, taille: Float, fast: Boolean = false, bump: (Int) -> Unit): TextView {
        val tete = Ui.horizontal(c, Gravity.CENTER)
        tete.addView(Icon(c, icon, Ui.TEXT2), LinearLayout.LayoutParams(Ui.u(17), Ui.u(17)).apply { rightMargin = Ui.u(7) })
        tete.addView(Ui.label(c, titre))
        dans.addView(tete, Ui.lp())
        val ligne = Ui.horizontal(c)
        fun bouton(k: Icon.Kind, d: Int) {
            val b = Ui.button(c, "", Ui.Style.SECONDARY, k, height = 58) { bump(d) }
            b.contentDescription = titre + if (d < 0) " −" else " +"
            if (fast) accelerateOnHold(b) { bump(d) }
            ligne.addView(b)
        }
        if (adjustable) bouton(Icon.Kind.MINUS, -1)
        val valeur = Ui.text(c, "", taille, Ui.TEXT, Ui.CHIFFRE).apply { gravity = Gravity.CENTER; maxLines = 1 }
        ligne.addView(valeur, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        if (adjustable) bouton(Icon.Kind.PLUS, 1)
        dans.addView(ligne, Ui.lp(t = 8))
        return valeur
    }

    private fun launch() {
        p.make?.let { a.startJob(it(p.seconds * 1000L, p.celsius)) }
    }

    private fun refresh() {
        duration?.text = Programme.duration(p.seconds)
        temperature?.text = tr("%d °C", p.celsius)
        if (p.make != null) finish?.text = p.end()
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
        if (p.make == null && a.snapshot.turboActive) a.machine.turboUp()
    }

    override fun onSnapshot(s: Snapshot) {
        start?.let { Ui.setButtonEnabled(it, !s.busy) }
        water?.progress = if (s.hasSample) s.weightG / 500f else 0f
        waterText?.text = when {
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
        p.bumpDuration(delta)
        refresh()
        return true
    }

    override fun onKnobPress(): Boolean {
        if (p.make != null && !a.snapshot.busy) launch()
        return true
    }
}
