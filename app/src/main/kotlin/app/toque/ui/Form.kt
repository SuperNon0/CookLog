package app.toque.ui

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import app.toque.core.i18n.tr

/** Champs de saisie communs aux réglages et au formulaire de recette. */
object Form {
    /** Champ d'une ligne, ou de plusieurs avec [lines]. */
    fun field(c: Context, value: String, hint: String, lines: Int = 1) = EditText(c).also { dress(it, value, hint, lines) }

    /** Habille un champ, quel que soit son type (saisie assistée comprise). */
    fun dress(e: EditText, value: String, hint: String, lines: Int = 1) = e.run {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.uf(if (lines > 1) 17f else 19f))
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.TEXT3)
        this.hint = hint
        background = Ui.round(Ui.SURFACE2, Ui.R_BOUTON, Ui.STROKE, 1f)
        if (lines > 1) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            minLines = lines
            gravity = Gravity.TOP
            setPadding(Ui.u(14), Ui.u(12), Ui.u(14), Ui.u(12))
        } else {
            setSingleLine()
            setPadding(Ui.u(14), 0, Ui.u(14), 0)
        }
        // Le type de saisie remet la police d'Android : on repose la nôtre.
        typeface = Ui.REGULAR
        setText(value)
    }

    fun toggle(c: Context, label: String, initial: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = Ui.horizontal(c)
        row.addView(Ui.text(c, label, 17f, Ui.TEXT).apply { setLineSpacing(0f, 1.1f) }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(14) })
        var state = initial
        val track = FrameLayout(c)
        val knob = View(c)
        track.addView(knob, Ui.flp(Ui.u(26), Ui.u(26), Gravity.CENTER_VERTICAL))
        fun paint() {
            track.background = Ui.round(if (state) Ui.ACCENT else Ui.SURFACE3, 17f)
            knob.background = Ui.round(if (state) Ui.ON_ACCENT else Ui.SURFACE, 13f)
            (knob.layoutParams as FrameLayout.LayoutParams).leftMargin = if (state) Ui.u(26) else Ui.u(4)
            knob.requestLayout()
            track.contentDescription = label + " : " + if (state) tr("Oui") else tr("Non")
        }
        paint()
        track.isClickable = true
        track.tap { state = !state; paint(); onChange(state) }
        row.addView(track, LinearLayout.LayoutParams(Ui.u(56), Ui.u(34)))
        return row
    }

    /** Réglage à boutons : libellé, « − » de plus en plus fins, valeur, puis « + ». Un appui maintenu répète. */
    fun stepper(c: Context, label: String, steps: List<Pair<String, Int>>, value: () -> String, bump: (Int) -> Unit): LinearLayout {
        val row = Ui.horizontal(c)
        row.addView(Ui.text(c, label, 16f, Ui.TEXT2), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val shown = Ui.text(c, value(), 19f, Ui.TEXT, Ui.MEDIUM).apply { gravity = Gravity.CENTER; maxLines = 1 }
        fun button(sign: Int, step: Pair<String, Int>) {
            val b = Ui.button(c, (if (sign < 0) "−" else "+") + step.first, Ui.Style.SECONDARY, height = 46, textSize = 15f) {}
            b.setPadding(Ui.u(12), 0, Ui.u(12), 0)
            accelerateOnHold(b) { bump(sign * step.second); shown.text = value() }
            row.addView(b, Ui.lp(Ui.WRAP, Ui.WRAP, l = 6))
        }
        for (s in steps.sortedByDescending { it.second }) button(-1, s)
        row.addView(shown, LinearLayout.LayoutParams(Ui.u(124), Ui.WRAP).apply { leftMargin = Ui.u(6) })
        for (s in steps.sortedBy { it.second }) button(1, s)
        return row
    }

    /** Petite liste qui s'ouvre sous [anchor] ; [selected] est mise en couleur. */
    fun menu(anchor: View, options: List<String>, selected: Int = -1, width: Int = Ui.u(230), onPick: (Int) -> Unit) {
        val c = anchor.context
        val list = Ui.vertical(c)
        list.setPadding(0, Ui.u(6), 0, Ui.u(6))
        val scroll = ScrollView(c).apply { addView(list); background = Ui.round(Ui.SURFACE, Ui.R_BOUTON, Ui.STROKE, 1f) }
        val popup = PopupWindow(scroll, width, Ui.WRAP, false)
        for ((i, name) in options.withIndex()) {
            val row = Ui.text(c, name, 18f, if (i == selected) Ui.ACCENT else Ui.TEXT)
            row.setPadding(Ui.u(16), Ui.u(12), Ui.u(16), Ui.u(12))
            row.background = Ui.pressable(Ui.round(0, 0f), 0f)
            row.isClickable = true
            row.tap { popup.dismiss(); onPick(i) }
            list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
        popup.setBackgroundDrawable(ColorDrawable(0))
        popup.isOutsideTouchable = true
        popup.elevation = Ui.uf(8f)
        popup.showAsDropDown(anchor, 0, Ui.u(4))
    }
}
