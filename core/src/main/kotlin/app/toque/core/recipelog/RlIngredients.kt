package app.toque.core.recipelog

import app.toque.core.i18n.trKey
import app.toque.core.json.double
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.recipes.Cookidoo
import java.text.Normalizer

/**
 * Un bloc d'ingrédient du formulaire, comme dans RecipeLog : nom, quantité, unité. [group] : l'intertitre
 * au-dessus (« Crème »). [from] : sa ligne dans la recette reçue tant que rien n'y a changé, sinon -1.
 */
data class RlItem(val name: String = "", val qty: String = "", val unit: String = "g", val group: String = "", val from: Int = -1) {
    fun edit(name: String = this.name, qty: String = this.qty, unit: String = this.unit): RlItem =
        if (name == this.name && qty == this.qty && unit == this.unit) this else copy(name = name, qty = qty, unit = unit, from = -1)

    private val amount: Double? get() = qty.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    /** Sans nombre, ou « selon le goût » : RecipeLog l'écrit QS. */
    val free: Boolean get() = unit == RlIngredients.FREE || amount == null

    val text: String get() = if (free) name.trim() else listOf(RlRecipes.number(amount!!), unit, name.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    fun detail(): Map<String, Any?> = linkedMapOf("name" to name.trim(), "qty" to if (free) 0 else amount,
        "unit" to if (free) RlIngredients.FREE else unit, "group" to group.trim())
}

/** Ingrédient connu de RecipeLog, avec l'unité qu'on lui donne d'habitude. */
data class RlKnown(val name: String, val unit: String = "g")

object RlIngredients {
    /** Quantité suffisante : « selon le goût ». */
    const val FREE = "QS"
    /** Unités de RecipeLog, dans son ordre. */
    val UNITS = listOf("g" to "g", "L" to "L", "cc" to trKey("c. à café"), "cs" to trKey("c. à soupe"), "pièce" to trKey("pièce"), FREE to trKey("QS (selon le goût)"))

    /** Les blocs d'une recette reçue ou d'un brouillon. */
    fun items(d: RlDraft): List<RlItem> {
        d.items?.let { return it }
        val detail = d.base["ingredientsDetail"].list().map { it.obj() }
        if (detail.isNotEmpty() && detail.size == d.ingredients.size) return detail.mapIndexed { i, m ->
            val q = m.double("qty")?.takeIf { it > 0 }
            RlItem(m.str("name")?.trim().orEmpty(), q?.let { RlRecipes.number(it) }.orEmpty(), if (q == null) FREE else m.str("unit")?.trim().orEmpty(),
                m.str("group")?.trim().orEmpty(), i)
        }
        return d.ingredients.map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val p = Cookidoo.ingredient(line)
            if (p.qty.replace(',', '.').toDoubleOrNull() == null) RlItem(line, "", FREE) else RlItem(p.name, p.qty, p.unit)
        }
    }

    private val MARKS = Regex("\\p{Mn}+")
    fun plain(s: String): String = Normalizer.normalize(s.trim().lowercase().replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD).replace(MARKS, "")

    /**
     * Comme dans RecipeLog : dès deux lettres, dix noms au plus. D'abord ceux qui commencent par le texte,
     * puis ceux dont un mot commence ainsi, puis ceux qui le contiennent ; par ordre alphabétique à chaque fois.
     */
    fun suggest(typed: String, known: List<RlKnown>, max: Int = 10): List<RlKnown> {
        val t = plain(typed)
        if (t.length < 2) return emptyList()
        fun rank(n: String): Int {
            val at = n.indexOf(t)
            if (at <= 0) return if (at == 0) 0 else 3
            return if (Regex("[^\\p{L}\\p{N}]" + Regex.escape(t)).containsMatchIn(n)) 1 else 2
        }
        return known.map { it to plain(it.name) }.map { (k, n) -> Triple(k, n, rank(n)) }.filter { it.third < 3 }
            .sortedWith(compareBy({ it.third }, { it.second })).take(max).map { it.first }
    }

    fun find(name: String, known: List<RlKnown>): RlKnown? = plain(name).let { t -> known.firstOrNull { plain(it.name) == t } }

    /** Réponse de GET /ingredients : les noms, et les unités avec leur libellé (vide si absentes). */
    fun known(m: Map<String, Any?>): List<RlKnown> = m["ingredients"].list().mapNotNull { e ->
        e.obj().str("name")?.trim()?.take(120)?.ifEmpty { null }?.let { RlKnown(it, e.obj().str("unit")?.trim()?.ifEmpty { null } ?: "g") }
    }

    fun units(m: Map<String, Any?>): List<Pair<String, String>> = m["unites"].list().mapNotNull { e ->
        val code = e.obj().str("code")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        code to (e.obj().str("nom")?.trim()?.ifEmpty { null } ?: code)
    }

    /** Ingrédients des recettes gardées sur le robot : proposés sans Internet, ou si le site ne donne pas sa liste. */
    fun fromRecipes(recipes: List<Map<String, Any?>>): List<RlKnown> = recipes.flatMap { r ->
        r["ingredientsDetail"].list().mapNotNull { e -> e.obj().str("name")?.trim()?.ifEmpty { null }?.let { RlKnown(it, e.obj().str("unit")?.trim()?.ifEmpty { null } ?: "g") } }
    }

    /** Sans doublons (majuscules et accents ne comptent pas) ; la première liste l'emporte. */
    fun merge(vararg lists: List<RlKnown>): List<RlKnown> {
        val out = LinkedHashMap<String, RlKnown>()
        for (l in lists) for (k in l) out.getOrPut(plain(k.name)) { k }
        return out.values.toList()
    }
}
