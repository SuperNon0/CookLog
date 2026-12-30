package app.toque.core.cooking

import app.toque.core.i18n.tr
import app.toque.core.json.obj
import app.toque.core.machine.JobSpec
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipelog.RlSection
import app.toque.core.recipelog.RlStep
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.Weigh
import app.toque.core.recipes.Weighing

/** « Enregistrer ma recette en cuisinant » : note les pesées, les gestes et les cuissons, dans l'ordre. */
class RecipeRecorder(ingredients: List<String> = emptyList(), steps: List<RlStep> = emptyList()) {
    private val ing = ArrayList(ingredients)
    private val list = ArrayList(steps)
    val ingredients: List<String> get() = ing
    val steps: List<RlStep> get() = list
    val empty: Boolean get() = ing.isEmpty() && list.isEmpty()

    fun weigh(name: String, grams: Int): Boolean {
        val n = name.trim()
        if (n.isEmpty() || grams !in 1..Weighing.MAX_GRAMS) return false
        ing += tr("%d g", grams) + " " + n
        list += RlStep(tr("Pesez : %s", n), weigh = Weigh(n, grams), ingredient = ing.size - 1)
        return true
    }

    /** Ingrédient compté (« 2 œufs ») ou geste. */
    fun ingredient(line: String) { line.trim().takeIf { it.isNotEmpty() }?.let { ing += it } }
    fun gesture(text: String) { text.trim().takeIf { it.isNotEmpty() }?.let { list += RlStep(it) } }

    /** Cuisson finie ou arrêtée, avec sa durée réelle. Faux si elle est trop courte ou sans équivalent dans une recette. */
    fun cooked(spec: JobSpec, ms: Long): Boolean {
        if (ms < 3_000) return false
        val m = spec.toStep(ms) ?: return false
        list += RlStep(m.summary, machine = m)
        return true
    }

    /** Impulsions de Turbo qui se suivent : une seule étape. */
    fun turbo() {
        val p = list.lastOrNull()?.machine?.takeIf { it.program == StepProgram.TURBO }
        val m = StepMachine(StepProgram.TURBO, pulses = (p?.pulses ?: 0) + 1)
        if (p != null) list.removeAt(list.size - 1)
        list += RlStep(m.summary, machine = m)
    }

    fun removeStep(i: Int) {
        val s = list.removeAt(i)
        // La ligne d'ingrédient de cette pesée part avec elle.
        s.ingredient?.let { k ->
            if (k in ing.indices) ing.removeAt(k)
            for ((j, o) in list.withIndex()) o.ingredient?.let { if (it > k) list[j] = o.copy(ingredient = it - 1) }
        }
    }

    fun draft(title: String): RlDraft = RlDraft(title = title.trim(), ingredients = ing.toList(), sections = listOf(RlSection(steps = list.toList())))

    fun toMap(): Map<String, Any?> = linkedMapOf("recette" to RlRecipes.body(draft("x")))

    companion object {
        fun fromMap(m: Map<String, Any?>): RecipeRecorder {
            val d = RlRecipes.draft(m["recette"].obj())
            return RecipeRecorder(d.ingredients, d.sections.flatMap { it.steps })
        }
    }
}
