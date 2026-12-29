package app.toque.core.recipes

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Multiplicateur d'une recette (×0,5, ×1, ×2 ou d'après une masse totale). Seules les quantités
 * changent : ingrédients, pesées, et masses ou volumes écrits dans le texte des étapes (pour que le
 * texte dise la même chose que la balance). Durées, températures, vitesses et minuteurs restent
 * ceux de la recette. Les nombres sans unité d'un texte (« 2 œufs ») ne sont pas touchés.
 */
object Scaling {
    const val MIN = 0.1
    const val MAX = 10.0

    /** Multiplicateur utilisable : 1 si [factor] n'est pas un nombre. */
    fun clamp(factor: Double): Double = if (factor.isNaN() || factor <= 0) 1.0 else factor.coerceIn(MIN, MAX)

    fun isOne(factor: Double): Boolean = abs(factor - 1.0) < 1e-6

    /** « 0,5 », « 2 », « 1,37 ». */
    fun label(factor: Double): String = number(factor, ',')

    fun scale(r: Recipe, factor: Double): Recipe {
        val f = clamp(factor)
        if (isOne(f)) return r
        return r.copy(
            servings = if (r.servings > 0) (r.servings * f).roundToInt().coerceAtLeast(1) else 0,
            ingredients = r.ingredients.map { g ->
                g.copy(items = g.items.map { it.copy(qty = quantity(it.qty, f), name = text(it.name, f), note = text(it.note, f)) })
            },
            steps = r.steps.map { s ->
                s.copy(
                    text = text(s.text, f),
                    weigh = s.weigh?.let { w -> w.copy(grams = (w.grams * f).roundToInt().coerceAtLeast(1)) },
                )
            },
        )
    }

    /**
     * Masse connue de la recette à ×1, en grammes : ingrédients en masse ou en volume, sinon pesées
     * des étapes. Les ingrédients comptés (« 2 œufs ») n'y sont pas. 0 : rien à peser.
     */
    fun totalGrams(r: Recipe): Int {
        val list = Quantities.weighable(r.allIngredients).sumOf { it.second.grams }
        return if (list > 0) list else r.steps.sumOf { it.weigh?.grams ?: 0 }
    }

    /** Multiplicateur pour obtenir [grams] au total, null si la recette n'a pas de masse connue ou si c'est hors limites. */
    fun factorFor(r: Recipe, grams: Int): Double? {
        val total = totalGrams(r)
        if (total <= 0 || grams <= 0) return null
        return (grams.toDouble() / total).takeIf { it in MIN..MAX }
    }

    /** Pesées au-delà de ce que mesure la balance (étapes, puis ingrédients de la liste). */
    fun tooHeavy(r: Recipe): List<WeighTarget> =
        (r.steps.mapNotNull { s -> s.weigh?.let { WeighTarget.grams(it.label, it.grams, s.text) } } +
            Quantities.weighable(r.allIngredients).map { it.second })
            .filter { it.tooHeavy }.distinctBy { Ingredients.norm(it.label) to it.grams }

    // ------------------------------------------------------------------ textes

    private val numbers = Regex(Quantities.number)
    private val mixed = Regex("(\\d+)\\s*([½¼¾]|\\d+\\s?/\\s?\\d+)")
    private val inText = Regex(
        "(?<![\\w,./])((?:\\d+\\s+)?${Quantities.number})(\\s*(?:-|–|à|ou)\\s*${Quantities.number})?(?=\\s*${Quantities.unit}(?![\\w]))",
        RegexOption.IGNORE_CASE,
    )

    /** Quantité d'un ingrédient (« 120 », « 1 ½ », « 1 - 2 »). */
    fun quantity(qty: String, factor: Double): String {
        if (qty.none { it.isDigit() || it in "½¼¾" }) return qty
        // « 1 ½ » est un seul nombre.
        val one = mixed.replace(qty) { m ->
            number(m.groupValues[1].toDouble() + (Quantities.parseNumber(m.groupValues[2]) ?: 0.0), ',', 4)
        }
        return numbers.replace(one) { m -> scaled(m.value, factor) }
    }

    /** Masses et volumes d'un texte. */
    fun text(s: String, factor: Double): String = inText.replace(s) { quantity(it.value, factor) }

    private fun scaled(s: String, factor: Double): String {
        val n = Quantities.parseNumber(s) ?: return s
        return number(n * factor, if ('.' in s) '.' else ',')
    }

    /** Deux décimales au plus, une à partir de 10, aucune à partir de 100. */
    private fun number(v: Double, separator: Char, decimals: Int = if (v >= 100) 0 else if (v >= 10) 1 else 2): String {
        val s = String.format(java.util.Locale.ROOT, "%.${decimals}f", v)
        return (if ('.' in s) s.trimEnd('0').trimEnd('.') else s).replace('.', separator)
    }
}
