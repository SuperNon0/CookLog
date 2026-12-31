package app.toque.ui.screens

import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.core.ring.RingColour
import app.toque.ui.Anim
import app.toque.ui.Icon
import app.toque.ui.KnobView
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui

/**
 * Bouton rotatif : la molette de l'écran suit celle du robot, et les compteurs montrent que chaque cran
 * est reçu, même tournée très vite. En bas, on peut réapprendre à l'appli les gestes gauche, droite et appui.
 */
class KnobScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Bouton rotatif")
    override val section = Section.SETTINGS
    private lateinit var knob: KnobView
    private lateinit var right: TextView
    private lateinit var left: TextView
    private lateinit var press: TextView
    private lateinit var speed: TextView
    private lateinit var stray: TextView
    private lateinit var info: TextView
    private var capture: String? = null

    private var turnedRight = 0
    private var turnedLeft = 0
    private var pressed = 0
    private var best = 0
    private var strayFrom = 0
    /** Instants des derniers crans, pour la vitesse sur une seconde. */
    private val recent = ArrayDeque<Long>()

    override fun build(): View {
        val root = Ui.horizontal(c, Gravity.TOP)
        root.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(18))
        knob = KnobView(c)
        root.addView(knob, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = Ui.u(20) })

        val side = Ui.vertical(c)
        val card = Ui.card(c)
        card.addView(Ui.title(c, tr("Essayez la molette"), 22f))
        card.addView(Ui.text(c, tr("Comptez vos crans en tournant, lentement puis très vite : les nombres doivent être les mêmes."), 15.5f, Ui.TEXT2)
            .apply { setLineSpacing(0f, 1.18f) }, Ui.lp(t = 6))
        fun line(label: String): TextView {
            val row = Ui.horizontal(c)
            row.addView(Ui.text(c, label, 16.5f, Ui.TEXT2), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val v = Ui.text(c, "0", 27f, Ui.TEXT, Ui.CHIFFRE)
            row.addView(v)
            card.addView(row, Ui.lp(t = 7))
            return v
        }
        right = line(tr("Crans à droite"))
        left = line(tr("Crans à gauche"))
        press = line(tr("Appuis"))
        speed = line(tr("Record sur une seconde"))
        stray = line(tr("Faux crans écartés"))
        card.addView(Ui.button(c, tr("Recommencer à zéro"), Ui.Style.SECONDARY, Icon.Kind.SYNC, height = 48, textSize = 16f) { reset() }, Ui.lp(Ui.WRAP, Ui.WRAP, t = 12))
        side.addView(card)

        val learn = Ui.card(c)
        info = Ui.text(c, "", 15.5f, Ui.TEXT2).apply { setLineSpacing(0f, 1.18f) }
        learn.addView(info)
        val row = Ui.horizontal(c)
        fun b(label: String, which: String) = row.addView(Ui.button(c, label, Ui.Style.SECONDARY, height = 46, textSize = 15.5f) { ask(which) }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        b(tr("Gauche"), "left")
        b(tr("Droite"), "right")
        b(tr("Appui"), "press")
        row.addView(Ui.button(c, tr("Par défaut"), Ui.Style.GHOST, height = 46, textSize = 15.5f) {
            a.prefs.knobLeft = -1; a.prefs.knobRight = -1; a.prefs.knobPress = -1
            cancel()
        })
        learn.addView(row, Ui.lp(t = 10))
        side.addView(learn, Ui.lp(t = 14))
        root.addView(Ui.scroll(c, side), LinearLayout.LayoutParams(Ui.u(440), Ui.MATCH))
        reset()
        explain()
        return root
    }

    private fun reset() {
        turnedRight = 0; turnedLeft = 0; pressed = 0; best = 0
        strayFrom = a.knobFilter.ignored
        recent.clear()
        paint()
    }

    private fun paint() {
        right.text = "$turnedRight"
        left.text = "$turnedLeft"
        press.text = "$pressed"
        speed.text = "$best"
        stray.text = "${a.knobFilter.ignored - strayFrom}"
    }

    private fun explain() {
        val changed = listOf(a.prefs.knobLeft, a.prefs.knobRight, a.prefs.knobPress).any { it >= 0 }
        info.text = if (changed) tr("Gestes réappris. « Par défaut » remet ceux du robot.")
            else tr("Un geste n'est pas reconnu ? Touchez-le ici, puis faites-le sur la molette.")
    }

    private fun ask(which: String) {
        capture = which
        info.text = tr("Faites maintenant l'action « %s » sur le bouton du robot…", when (which) {
            "left" -> tr("tourner à gauche")
            "right" -> tr("tourner à droite")
            else -> tr("appuyer")
        })
        a.knobListener = { e -> learn(e) }
    }

    private fun learn(e: KeyEvent) {
        when (capture) {
            "left" -> a.prefs.knobLeft = e.keyCode
            "right" -> a.prefs.knobRight = e.keyCode
            "press" -> a.prefs.knobPress = e.keyCode
        }
        cancel()
    }

    private fun cancel() {
        capture = null
        a.knobListener = null
        explain()
    }

    override fun onHide() {
        if (capture != null) cancel()
    }

    override fun onSnapshot(s: Snapshot) {
        // La même couleur que l'anneau du robot.
        knob.ring = when (if (a.prefs.knobColours) RingColour.of(s) else RingColour.WHITE) {
            RingColour.RED -> Ui.DANGER
            RingColour.ORANGE -> Ui.WARN
            RingColour.GREEN -> Ui.OK
            RingColour.CYAN -> Ui.COOL
            RingColour.WHITE -> Ui.ACCENT
        }
    }

    override fun onKnob(delta: Int): Boolean {
        val n = kotlin.math.abs(delta)
        if (delta > 0) turnedRight += n else turnedLeft += n
        val now = android.os.SystemClock.uptimeMillis()
        repeat(n) { recent.addLast(now) }
        while (recent.isNotEmpty() && now - recent.first() > 1000) recent.removeFirst()
        best = maxOf(best, recent.size)
        knob.turn(delta)
        paint()
        return true
    }

    override fun onKnobPress(): Boolean {
        pressed++
        knob.press()
        paint()
        Anim.gonfler(press)
        return true
    }
}
