package app.toque.ui.screens

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AutoCompleteTextView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.Filter
import android.widget.Filterable
import android.widget.LinearLayout
import android.widget.TextView
import app.toque.core.i18n.tr
import app.toque.core.recipelog.RlIngredients
import app.toque.core.recipelog.RlItem
import app.toque.core.recipelog.RlKnown
import app.toque.ui.Form
import app.toque.ui.Icon
import app.toque.ui.MainActivity
import app.toque.ui.Ui
import app.toque.ui.tap

/**
 * Ingrédients en blocs, comme dans RecipeLog : le nom (proposé pendant la frappe), puis la quantité et
 * l'unité choisie dans une liste. « ⋯ » déplace, change en intertitre ou supprime.
 */
class IngredientBlocks(private val a: MainActivity, start: List<RlItem>) {
    /** Une ligne : un ingrédient, ou un intertitre ([heading]). */
    private class Row(var item: RlItem, var heading: Boolean = false)

    private val rows = ArrayList<Row>()
    val view: LinearLayout = Ui.vertical(a)
    @Volatile private var known: List<RlKnown> = emptyList()
    private var units: List<Pair<String, String>> = RlIngredients.UNITS.map { it.first to tr(it.second) }

    init {
        var group = ""
        for (i in start) {
            if (i.group != group) rows += Row(RlItem(i.group), heading = true)
            group = i.group
            rows += Row(i)
        }
        paint()
        Thread {
            val k = a.app.recipeLog.knownIngredients()
            val u = a.app.recipeLog.units()
            view.post { known = k; units = u }
        }.start()
    }

    /** Les ingrédients dans l'ordre, chacun sous son intertitre. */
    fun items(): List<RlItem> {
        var group = ""
        val out = ArrayList<RlItem>()
        for (r in rows) if (r.heading) group = r.item.name.trim() else out += if (r.item.group == group) r.item else r.item.copy(group = group)
        return out
    }

    fun add(item: RlItem = RlItem(), heading: Boolean = false) {
        rows += Row(item, heading)
        paint()
        // Prêt à écrire.
        if (item.name.isEmpty()) view.post { view.getChildAt(rows.size - 1)?.findViewWithTag<View>(NAME)?.requestFocus() }
    }

    private fun paint() {
        view.removeAllViews()
        var n = 0
        for (r in rows) view.addView(if (r.heading) headingRow(r) else ingredientRow(r, ++n), Ui.lp(b = 8))
        val end = Ui.horizontal(a)
        end.addView(Ui.button(a, tr("Ajouter un ingrédient"), Ui.Style.SECONDARY, Icon.Kind.PLUS, height = 46, textSize = 16f) { add() }, Ui.lp(Ui.WRAP, Ui.WRAP, r = 8))
        end.addView(Ui.button(a, tr("Intertitre"), Ui.Style.GHOST, height = 46, textSize = 16f) { add(heading = true) })
        view.addView(end, Ui.lp(Ui.WRAP, Ui.WRAP))
    }

    private fun block(): LinearLayout = Ui.vertical(a).apply {
        background = Ui.carte()
        setPadding(Ui.u(10), Ui.u(8), Ui.u(8), Ui.u(8))
    }

    private fun watch(e: EditText, changed: (String) -> Unit) = e.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, st: Int, c1: Int, a1: Int) {}
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c1: Int) {}
        override fun afterTextChanged(s: Editable?) = changed(s?.toString().orEmpty())
    })

    private fun small(text: String, icon: Icon.Kind?, label: String, onClick: (View) -> Unit): View {
        lateinit var b: LinearLayout
        b = Ui.button(a, text, Ui.Style.GHOST, icon, height = 44, textSize = 20f) { onClick(b) }
        b.setPadding(Ui.u(12), 0, Ui.u(12), 0)
        b.contentDescription = label
        return b
    }

    private fun gap() = Ui.lp(Ui.WRAP, Ui.WRAP, l = 6)

    private fun more(r: Row) = small("⋯", null, tr("Autres actions")) { anchor ->
        val i = rows.indexOf(r)
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (i > 0) actions += tr("Monter") to { rows.removeAt(i); rows.add(i - 1, r) }
        if (i < rows.size - 1) actions += tr("Descendre") to { rows.removeAt(i); rows.add(i + 1, r) }
        if (!r.heading) actions += tr("Transformer en intertitre") to { r.item = RlItem(r.item.name); r.heading = true }
        actions += tr("Supprimer") to { rows.remove(r) }
        Form.menu(anchor, actions.map { it.first }) { k -> actions[k].second(); paint() }
    }

    private fun remove(r: Row) = small("", Icon.Kind.CLOSE, tr("Supprimer")) { rows.remove(r); paint() }

    private fun headingRow(r: Row): View {
        val line = Ui.horizontal(a)
        val f = Form.field(a, r.item.name, tr("Intertitre (ex. Pâte, Crème, Montage)"))
        f.tag = NAME
        f.typeface = Ui.MEDIUM
        watch(f) { r.item = r.item.edit(name = it) }
        line.addView(f, LinearLayout.LayoutParams(0, Ui.u(46), 1f))
        line.addView(more(r), gap())
        line.addView(remove(r), gap())
        return line
    }

    private fun ingredientRow(r: Row, n: Int): View {
        val box = block()
        val top = Ui.horizontal(a)
        top.addView(Ui.text(a, "$n", 14f, Ui.TEXT3, Ui.MONO).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(Ui.u(26), Ui.WRAP).apply { rightMargin = Ui.u(6) })
        val fresh = Ui.text(a, tr("+ Nouvel ingrédient : il sera ajouté à RecipeLog avec la recette."), 14f, Ui.ACCENT)
        fresh.visibility = View.GONE
        val qty = Form.field(a, r.item.qty, tr("Quantité")).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,") }
        val taste = Ui.text(a, tr("selon le goût"), 16f, Ui.TEXT3)
        val unitText = Ui.text(a, "", 17f, Ui.TEXT)
        fun paintUnit() {
            unitText.text = r.item.unit.ifEmpty { "—" }
            val free = r.item.unit == RlIngredients.FREE
            qty.visibility = if (free) View.GONE else View.VISIBLE
            taste.visibility = if (free) View.VISIBLE else View.GONE
        }
        val name = AutoCompleteTextView(a)
        Form.dress(name, r.item.name, tr("Ingrédient"))
        name.tag = NAME
        name.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        name.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NEXT
        name.typeface = Ui.REGULAR
        name.threshold = 2
        name.setDropDownBackgroundDrawable(Ui.round(Ui.SURFACE, Ui.R_BOUTON, Ui.STROKE, 1f))
        name.setAdapter(Suggestions())
        name.setOnItemClickListener { list, _, at, _ ->
            val k = list.adapter.getItem(at) as RlKnown
            // L'unité habituelle de l'ingrédient, tant qu'aucune quantité n'est écrite.
            r.item = r.item.edit(name = k.name, unit = if (r.item.qty.isBlank()) k.unit else r.item.unit)
            fresh.visibility = View.GONE
            paintUnit()
            if (qty.visibility == View.VISIBLE) qty.requestFocus()
        }
        watch(name) {
            r.item = r.item.edit(name = it)
            fresh.visibility = if (it.trim().length >= 2 && known.isNotEmpty() && RlIngredients.suggest(it, known, 1).isEmpty()) View.VISIBLE else View.GONE
        }
        watch(qty) { r.item = r.item.edit(qty = it) }
        top.addView(name, LinearLayout.LayoutParams(0, Ui.u(46), 1f))
        top.addView(more(r), gap())
        box.addView(top)
        box.addView(fresh, Ui.lp(l = 32, t = 4))

        val low = Ui.horizontal(a)
        low.setPadding(Ui.u(32), 0, 0, 0)
        low.addView(qty, LinearLayout.LayoutParams(0, Ui.u(46), 1f).apply { rightMargin = Ui.u(8) })
        low.addView(taste, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { rightMargin = Ui.u(8) })
        val unit = Ui.horizontal(a)
        unit.setPadding(Ui.u(14), 0, Ui.u(10), 0)
        unit.background = Ui.pressable(Ui.round(Ui.SURFACE2, Ui.R_BOUTON, Ui.STROKE, 1f), Ui.R_BOUTON)
        unit.addView(unitText, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        unit.addView(Icon(a, Icon.Kind.CHEVRON_DOWN, Ui.TEXT2), LinearLayout.LayoutParams(Ui.u(18), Ui.u(18)))
        unit.isClickable = true
        unit.contentDescription = tr("Unité")
        unit.tap {
            // Une unité venue d'ailleurs (« gousse ») reste dans la liste tant qu'elle sert.
            val all = units + listOf(r.item.unit).filter { u -> u.isNotEmpty() && units.none { it.first == u } }.map { it to it }
            Form.menu(unit, all.map { it.second }, all.indexOfFirst { it.first == r.item.unit }) { i -> r.item = r.item.edit(unit = all[i].first); paintUnit() }
        }
        low.addView(unit, LinearLayout.LayoutParams(Ui.u(112), Ui.u(46)))
        low.addView(remove(r), gap())
        box.addView(low, Ui.lp(t = 6))
        paintUnit()
        return box
    }

    private inner class Suggestions : BaseAdapter(), Filterable {
        private var found: List<RlKnown> = emptyList()
        override fun getCount() = found.size
        override fun getItem(i: Int) = found[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup?): View =
            (old as? TextView ?: Ui.text(a, "", 17f, Ui.TEXT).apply { setPadding(Ui.u(14), Ui.u(11), Ui.u(14), Ui.u(11)) }).apply { text = found[i].name }

        override fun getFilter() = object : Filter() {
            override fun performFiltering(t: CharSequence?) = FilterResults().apply {
                val l = RlIngredients.suggest(t?.toString().orEmpty(), known)
                values = l
                count = l.size
            }
            @Suppress("UNCHECKED_CAST")
            override fun publishResults(t: CharSequence?, r: FilterResults?) {
                found = r?.values as? List<RlKnown> ?: emptyList()
                if (found.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
            }
            override fun convertResultToString(v: Any?): CharSequence = (v as? RlKnown)?.name.orEmpty()
        }
    }

    private companion object {
        const val NAME = "nom"
    }
}
