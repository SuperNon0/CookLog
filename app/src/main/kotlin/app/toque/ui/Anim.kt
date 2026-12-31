package app.toque.ui

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.TextView
import app.toque.core.i18n.I18n
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Les animations communes des sites de Noë (hub/commun/v1/anim.js), refaites pour Android : mêmes ressorts,
 * mêmes durées. On n'anime que la position, la taille à l'écran et l'opacité : fluide sur le robot.
 * Si Android demande moins d'animations (échelle à 0), le résultat s'affiche tout de suite.
 *
 * Une animation montre quelque chose (ça a marché, ça vient d'ici). Rien ne bouge sans fin, sauf pendant
 * une attente ([LogoView.boucle]). Une animation ne retarde jamais une commande du robot (arrêt, pause).
 */
object Anim {
    /** Un vrai ressort (masse 1), comme sur les sites : amorti .45 = vif (rebondit), .7 = doux. */
    private class Ressort(private val amorti: Double) : TimeInterpolator {
        private val w = 6.9 / amorti
        private val wd = w * sqrt(1 - amorti * amorti)
        override fun getInterpolation(x: Float): Float = if (x >= 1f) 1f else {
            val t = x.toDouble()
            (1 - exp(-amorti * w * t) * (cos(wd * t) + (amorti * w / wd) * sin(wd * t))).toFloat()
        }
    }

    val VIF: TimeInterpolator = Ressort(0.45)
    val DOUX: TimeInterpolator = Ressort(0.7)
    /** La courbe d'Encre (--ease) : rapide au départ, se pose en douceur. */
    val SORTIE: TimeInterpolator = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)

    /** Vrai si l'appareil demande moins d'animations. */
    fun reduit(c: Context): Boolean =
        Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    private fun taille(v: View, vers: Float, duree: Long, courbe: TimeInterpolator): Animator = AnimatorSet().apply {
        playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, vers), ObjectAnimator.ofFloat(v, View.SCALE_Y, vers))
        duration = duree
        interpolator = courbe
    }

    /** Le bouton s'enfonce sous le doigt et revient avec un ressort. Posé partout par [View.tap]. */
    fun appui(v: View) {
        v.stateListAnimator = StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed, android.R.attr.state_enabled), taille(v, 0.96f, 120, SORTIE))
            addState(intArrayOf(), taille(v, 1f, 450, VIF))
        }
    }

    /** Arrivée d'un écran. [sens] : 1 on avance, -1 on revient, 0 on change de partie (il s'approche). */
    fun page(v: View, sens: Int) {
        v.animate().cancel()
        v.alpha = 0f
        v.translationX = Ui.uf(44f) * sens
        val s = if (sens == 0) 0.975f else 1f
        v.scaleX = s; v.scaleY = s
        v.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(260).setInterpolator(SORTIE).start()
    }

    /** Une fenêtre ou un message arrive : il monte un peu et se pose. */
    fun arriver(v: View) {
        v.alpha = 0f
        v.translationY = Ui.uf(26f)
        v.scaleX = 0.96f; v.scaleY = 0.96f
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(420).setInterpolator(DOUX).start()
    }

    /** Les cartes arrivent une à une, dans l'ordre : plus il y en a, plus elles se suivent de près. */
    fun cascade(g: ViewGroup, retard: Long = 0) {
        val pas = minOf(40L, 200L / maxOf(1, g.childCount - 1))
        for (i in 0 until g.childCount) {
            val v = g.getChildAt(i)
            v.alpha = 0f
            v.translationY = Ui.uf(20f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(retard + i * pas).setDuration(460).setInterpolator(DOUX).start()
        }
    }

    /** [cascade] pour une grille qui crée ses cases à l'affichage : attend qu'elles existent. */
    fun cascadeGrille(g: ViewGroup) {
        g.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                g.viewTreeObserver.removeOnPreDrawListener(this)
                cascade(g)
                return true
            }
        })
        g.invalidate()
    }

    /**
     * Un cran de molette : la valeur, déjà changée, glisse du côté d'où elle vient et se pose. Très court, et
     * repris au cran suivant : la lecture n'attend jamais.
     */
    fun cran(v: View, sens: Int) {
        if (reduit(v.context)) return
        v.animate().cancel()
        v.translationY = Ui.uf(if (sens > 0) 9f else -9f)
        v.animate().translationY(0f).setStartDelay(0).setDuration(170).setInterpolator(SORTIE).start()
    }

    /** Refus, code faux, couvercle ouvert : l'élément dit « non ». */
    fun secouer(v: View) = suite(v, View.TRANSLATION_X, 560, 0f, -16f, 14f, -11f, 8f, -5f, 2f, 0f) { Ui.uf(it) }

    /** La cloche ou l'horloge balance (fin de cuisson). */
    fun sonner(v: View) {
        v.pivotX = v.width / 2f
        v.pivotY = v.height * 0.12f
        suite(v, View.ROTATION, 950, 0f, 20f, -17f, 13f, -9f, 5f, -2f, 0f) { it }
    }

    /** Une icône ou une coche gonfle (favori, pesée bonne). */
    fun gonfler(v: View) {
        v.scaleX = 0.35f; v.scaleY = 0.2f
        v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(800).setInterpolator(VIF).start()
    }

    private fun suite(v: View, p: android.util.Property<View, Float>, duree: Long, vararg pas: Float, f: (Float) -> Float) {
        ObjectAnimator.ofFloat(v, p, *FloatArray(pas.size) { f(pas[it]) }).setDuration(duree).start()
    }

    /** Un nombre compte jusqu'à sa valeur. Jamais pour un poids ou une température en direct : la vraie valeur, tout de suite. */
    fun compter(t: TextView, vers: Int, de: Int = 0, ecrire: (Int) -> String = { String.format(I18n.locale, "%,d", it) }) {
        (t.tag as? ValueAnimator)?.cancel()
        val a = ValueAnimator.ofFloat(0f, 1f).setDuration(1100)
        a.interpolator = TimeInterpolator { x -> val r = 1 - x; 1 - r * r * r * r }
        a.addUpdateListener { t.text = ecrire(Math.round(de + (vers - de) * (it.animatedValue as Float))) }
        t.tag = a
        a.start()
    }

    internal const val TAU = (2 * PI).toFloat()
}
