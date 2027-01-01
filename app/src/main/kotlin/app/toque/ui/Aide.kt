package app.toque.ui

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import app.toque.core.i18n.tr

/**
 * Bulle « ? » (règle d'Encre) : les explications s'ouvrent au toucher au lieu de remplir la page.
 * Une consigne de sécurité ne va jamais ici : elle reste visible.
 */
object Aide {
    /** Bouton « ? » de 44, à poser à côté d'un titre ou d'un réglage. [texte] est relu à chaque ouverture. */
    fun bouton(c: Context, texte: () -> String): View {
        val zone = FrameLayout(c)
        val rond = Ui.text(c, "?", 16f, Ui.TEXT2, Ui.BOLD).apply {
            gravity = Gravity.CENTER
            background = Ui.round(Ui.SURFACE2, 14f, Ui.STROKE, 1f)
        }
        zone.addView(rond, Ui.flp(Ui.u(28), Ui.u(28), Gravity.CENTER))
        zone.layoutParams = LinearLayout.LayoutParams(Ui.u(44), Ui.u(44))
        zone.isClickable = true
        zone.contentDescription = tr("Aide")
        zone.tap { ouvrir(zone, texte()) }
        return zone
    }

    fun bouton(c: Context, texte: String): View = bouton(c) { texte }

    /** [v] suivi de son « ? ». [large] : [v] prend toute la largeur (interrupteur), sinon le « ? » le suit de près. */
    fun avec(c: Context, v: View, texte: String, large: Boolean = false): LinearLayout {
        val row = Ui.horizontal(c)
        row.addView(v, if (large) LinearLayout.LayoutParams(0, Ui.WRAP, 1f) else LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        row.addView(bouton(c, texte), LinearLayout.LayoutParams(Ui.u(44), Ui.u(44)).apply { leftMargin = Ui.u(if (large) 8 else 2) })
        return row
    }

    private fun ouvrir(ancre: View, texte: String) {
        val c = ancre.context
        val largeur = Ui.u(400)
        val bulle = Ui.text(c, texte, 16f, Ui.TEXT).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(Ui.u(18), Ui.u(15), Ui.u(18), Ui.u(16))
            background = Ui.round(Ui.SURFACE3, Ui.R_CARTE, Ui.STROKE, 1f)
        }
        // Sans le focus : la barre d'Android reste cachée, comme pour les menus déroulants.
        val popup = PopupWindow(bulle, largeur, Ui.WRAP, false)
        popup.setBackgroundDrawable(ColorDrawable(0))
        popup.isOutsideTouchable = true
        popup.elevation = Ui.uf(8f)
        bulle.setOnClickListener { popup.dismiss() }
        // On change d'écran avec la molette ou une autre page : la bulle ne reste pas seule.
        val depart = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = popup.dismiss()
        }
        ancre.addOnAttachStateChangeListener(depart)
        popup.setOnDismissListener { ancre.removeOnAttachStateChangeListener(depart) }
        popup.showAsDropDown(ancre, (ancre.width - largeur) / 2, 0)
        Anim.arriver(bulle)
    }
}
