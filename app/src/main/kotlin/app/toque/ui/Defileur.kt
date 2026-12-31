package app.toque.ui

import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.ScrollView

/**
 * Défilement à la molette. Les crans s'ajoutent à ce qui reste à parcourir : avec smoothScrollBy, un cran
 * arrivé pendant le mouvement du précédent l'annulait, et une molette tournée vite avançait à peine.
 */
class Defileur(private val v: View) : Runnable {
    private var reste = 0f

    fun avancer(px: Int) {
        // On repart tout de suite dans l'autre sens, sans finir le mouvement d'avant.
        if (reste * px < 0) reste = 0f
        val arret = reste == 0f
        reste += px
        if (arret) v.postOnAnimation(this)
    }

    override fun run() {
        if (reste == 0f) return
        val d = if (kotlin.math.abs(reste) < 3f) Math.round(reste) else Math.round(reste * 0.24f)
        if (d == 0 || !v.isAttachedToWindow || !v.canScrollVertically(d)) { reste = 0f; return }
        reste -= d
        if (v is AbsListView) v.scrollListBy(d) else v.scrollBy(0, d.coerceIn(-v.scrollY, maxOf(0, bas(v) - v.scrollY)))
        v.postOnAnimation(this)
    }

    private fun bas(v: View) = ((v as? ViewGroup)?.getChildAt(0)?.height ?: 0) + v.paddingTop + v.paddingBottom - v.height

    /** Trouve la partie qui défile dans une page : la plus grande. */
    class Page {
        private var dernier: Defileur? = null

        fun sur(page: View): Defileur? {
            val v = chercher(page) ?: return null
            return dernier?.takeIf { it.v === v } ?: Defileur(v).also { dernier = it }
        }

        private fun chercher(v: View): View? {
            if (v.visibility != View.VISIBLE) return null
            if ((v is ScrollView || v is AbsListView) && (v.canScrollVertically(1) || v.canScrollVertically(-1))) return v
            val g = v as? ViewGroup ?: return null
            return (0 until g.childCount).mapNotNull { chercher(g.getChildAt(it)) }.maxByOrNull { it.width * it.height }
        }
    }
}
