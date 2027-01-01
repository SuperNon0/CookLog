package app.toque.ui.screens

import android.view.View
import android.widget.LinearLayout
import app.toque.Sounds
import app.toque.core.i18n.tr
import app.toque.ui.Aide
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Screen
import app.toque.ui.Section
import app.toque.ui.Ui

/** Choix des sons : une série pour tout, ou un son différent pour chaque moment. Chaque choix se fait entendre. */
class SoundsScreen(a: MainActivity) : Screen(a) {
    override val title = tr("Choisir les sons")
    override val section = Section.SETTINGS
    private lateinit var list: LinearLayout

    private fun name(key: String): String = when (key) {
        Sounds.Style.APPLI.key -> tr("CookLog")
        Sounds.Style.BOIS.key -> tr("Bois")
        Sounds.Style.CRISTAL.key -> tr("Cristal")
        Sounds.Style.RETRO.key -> tr("Rétro")
        Sounds.PERSO -> tr("Le mien")
        else -> tr("Aucun")
    }

    private val moments = listOf(
        Sounds.Kind.STARTUP to tr("Ouverture de CookLog"),
        Sounds.Kind.START to tr("Début d'un programme"),
        Sounds.Kind.END to tr("Fin d'un programme, minuteur"),
        Sounds.Kind.RECIPE to tr("Recette terminée"),
        Sounds.Kind.ALERT to tr("Alerte"),
        Sounds.Kind.PAUSE to tr("Pause (couvercle, bol)"),
        Sounds.Kind.WEIGH_OK to tr("Bon poids"),
        Sounds.Kind.WEIGH_OVER to tr("Poids dépassé"),
        Sounds.Kind.TAP to tr("Appui sur une touche"),
    )

    override fun build(): View {
        list = Ui.vertical(c)
        list.setPadding(Ui.u(24), Ui.u(2), Ui.u(22), Ui.u(18))
        paint()
        return Ui.scroll(c, list)
    }

    private fun paint() {
        list.removeAllViews()
        val styles = Sounds.Style.values().map { it.key }
        val all = Ui.card(c)
        val head = Ui.horizontal(c)
        head.addView(Aide.avec(c, Ui.text(c, tr("Tous les sons"), 18f, Ui.TEXT, Ui.MEDIUM),
            tr("Change tous les sons d'un coup. Vous pouvez ensuite en changer un seul en dessous.")), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val same = styles.indexOfFirst { s -> moments.all { a.sounds.choice(it.first) == s } }
        head.addView(Ui.segmented(c, styles.map { null to name(it) }, same, 44) { i ->
            for ((k, _) in moments) a.sounds.choose(k, styles[i])
            apply(Sounds.Kind.END)
        })
        all.addView(head)
        list.addView(all)
        val card = Ui.card(c)
        for ((i, m) in moments.withIndex()) {
            val (k, label) = m
            if (i > 0) card.addView(Ui.divider(c), Ui.lp(Ui.MATCH, Math.max(1, Ui.u(1)), t = 7, b = 7))
            val row = Ui.horizontal(c)
            val play = Ui.button(c, "", Ui.Style.SECONDARY, Icon.Kind.PLAY, height = 44) { listen(k) }
            play.contentDescription = tr("Écouter")
            row.addView(play, Ui.lp(Ui.WRAP, Ui.WRAP, r = 14))
            row.addView(Ui.text(c, label, 16.5f, Ui.TEXT), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            // Une alerte ne se coupe pas ; « Le mien » n'apparaît que si le fichier est là.
            val keys = styles + (if (a.sounds.hasOwn(k)) listOf(Sounds.PERSO) else emptyList()) + (if (k == Sounds.Kind.ALERT) emptyList() else listOf(Sounds.MUET))
            row.addView(Ui.segmented(c, keys.map { null to name(it) }, keys.indexOf(a.sounds.choice(k)), 40) { n ->
                a.sounds.choose(k, keys[n])
                apply(k)
            })
            card.addView(row)
        }
        list.addView(card, Ui.lp(t = 14))
    }

    /** Recharge les sons et fait entendre celui qui vient de changer. */
    private fun apply(k: Sounds.Kind) {
        a.sounds.load()
        listen(k)
        list.post { paint() }
    }

    private fun listen(k: Sounds.Kind) {
        if (!a.prefs.sound) a.toast(tr("Les sons sont coupés dans les réglages"), Ui.WARN)
        else a.sounds.play(k)
    }
}
