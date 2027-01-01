package app.toque.core.recipelog

import app.toque.core.i18n.tr
import app.toque.core.json.double
import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.recipes.Cookidoo
import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.IngredientGroup
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeCodec
import app.toque.core.recipes.RecipeSource
import app.toque.core.recipes.Scaling
import app.toque.core.recipes.Step
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepTimer
import app.toque.core.recipes.Weigh
import app.toque.core.recipes.Weighing

/**
 * Une étape du formulaire : au plus un réglage, une pesée ou un minuteur. [other] garde tel quel un
 * programme que cette version ne connaît pas, pour ne pas l'effacer de RecipeLog en enregistrant.
 */
data class RlStep(
    val text: String = "",
    val machine: StepMachine? = null,
    val weigh: Weigh? = null,
    val timer: StepTimer? = null,
    /** Ligne pesée dans la liste des ingrédients. */
    val ingredient: Int? = null,
    val other: Map<String, Any?>? = null,
)

data class RlSection(val name: String = "", val steps: List<RlStep> = emptyList())

/** Recette en cours d'écriture sur le robot. [base] : la recette reçue, vide pour une nouvelle. */
data class RlDraft(
    /** Nom du brouillon gardé sur le robot : l'identifiant de la recette, ou « nouveau-1 ». */
    val key: String = "",
    val id: String? = null,
    val version: Int = 0,
    val title: String = "",
    val category: String = "",
    val servings: Int = 0,
    val ingredients: List<String> = emptyList(),
    val sections: List<RlSection> = listOf(RlSection()),
    val base: Map<String, Any?> = emptyMap(),
    /** Blocs du formulaire ; null tant qu'ils n'ont pas été ouverts ([ingredients] fait foi). */
    val items: List<RlItem>? = null,
) {
    /** Ce qui empêche d'enregistrer, avec l'étape (« 1.3 ») ou vide. */
    fun problems(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        if (title.isBlank()) out += "" to tr("Donnez un nom à la recette.")
        items?.firstOrNull { it.name.isBlank() && !it.free }?.let { out += "" to tr("Un ingrédient n'a pas de nom.") }
        for ((i, sec) in sections.withIndex()) for ((k, s) in sec.steps.withIndex()) {
            val ref = "${i + 1}.${k + 1}"
            s.machine?.violations()?.firstOrNull()?.let { out += ref to it.message }
            s.weigh?.let { if (it.grams !in 1..Weighing.MAX_GRAMS) out += ref to tr("Pesée de 1 à %d g.", Weighing.MAX_GRAMS) }
            s.timer?.let { if (it.seconds !in StepTimer.MIN_S..StepTimer.MAX_S) out += ref to tr("Minuteur de 1 s à 24 h.") }
            if (s.text.isBlank() && s.machine == null && s.weigh == null && s.timer == null && s.other == null) out += ref to tr("Étape vide.")
        }
        return out
    }
}

/** Passage du format de RecipeLog à celui de l'appli, et retour. */
object RlRecipes {
    const val ID_PREFIX = "rl-"
    private val ID = Regex("[A-Za-z0-9_-]{1,40}")

    fun appId(id: String): String = ID_PREFIX + id
    fun siteId(appId: String): String? = if (appId.startsWith(ID_PREFIX)) appId.removePrefix(ID_PREFIX) else null

    /** Identifiant RecipeLog (un nombre), en texte ; null s'il ne peut pas servir de nom de fichier. */
    fun id(m: Map<String, Any?>): String? = m.str("id")?.takeIf { ID.matches(it) }

    fun version(m: Map<String, Any?>): Int = m.int("version") ?: 0

    // ------------------------------------------------------------------ RecipeLog → appli

    fun toRecipe(m: Map<String, Any?>): Recipe? {
        val id = id(m) ?: return null
        val title = m.str("title")?.trim().orEmpty()
        if (title.isEmpty()) return null
        val steps = ArrayList<Step>()
        for ((i, sec) in sections(m).withIndex()) for ((k, s) in sec.steps.withIndex()) {
            val unknown = s.other?.let { " " + tr("(programme « %s » inconnu de cette version : à régler à la main)", it.str("program") ?: "?") }.orEmpty()
            steps += Step(s.text + unknown, s.machine, s.weigh, timer = s.timer, part = sec.name, ref = "${i + 1}.${k + 1}")
        }
        val notes = listOfNotNull(m.str("notes")?.trim()?.ifEmpty { null }, m.str("source")?.trim()?.ifEmpty { null }?.let { tr("Source : %s", it) })
        return Recipe(
            id = appId(id),
            title = title,
            category = m.str("category")?.trim().orEmpty(),
            tags = m["tags"].list().mapNotNull { (it as? String)?.trim()?.ifEmpty { null } },
            servings = (m.int("servings") ?: 0).coerceAtLeast(0),
            prepMinutes = (m.int("prepMinutes") ?: 0).coerceAtLeast(0),
            totalMinutes = (m.int("totalMinutes") ?: 0).coerceAtLeast(0),
            ingredients = groups(m),
            steps = steps,
            source = RecipeSource.USER,
            notes = notes.joinToString("\n"),
            author = m.str("author")?.trim().orEmpty(),
            multiplier = Scaling.clamp(m.double("multiplier") ?: 1.0),
        )
    }

    private fun lines(m: Map<String, Any?>): List<String> = m["ingredients"].list().mapNotNull { (it as? String)?.trim()?.ifEmpty { null } }

    private fun groups(m: Map<String, Any?>): List<IngredientGroup> {
        val detail = m["ingredientsDetail"].list().map { it.obj() }.filter { !it.str("name").isNullOrBlank() }
        if (detail.isEmpty()) return lines(m).map { Cookidoo.ingredient(it) }.let { if (it.isEmpty()) emptyList() else listOf(IngredientGroup("", it)) }
        val out = LinkedHashMap<String, MutableList<Ingredient>>()
        for (d in detail) {
            val qty = d.double("qty")?.takeIf { it > 0 }?.let { number(it) }.orEmpty()
            out.getOrPut(d.str("group")?.trim().orEmpty()) { ArrayList() } += Ingredient(qty, if (qty.isEmpty()) "" else d.str("unit")?.trim().orEmpty(), d.str("name")!!.trim())
        }
        return out.map { IngredientGroup(it.key, it.value) }
    }

    internal fun number(v: Double): String =
        String.format(java.util.Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.').replace('.', ',')

    private fun sections(m: Map<String, Any?>): List<RlSection> = m["sections"].list().map { sAny ->
        val s = sAny.obj()
        RlSection(s.str("name")?.trim().orEmpty(), s["steps"].list().map { step(it.obj()) })
    }

    private fun step(s: Map<String, Any?>): RlStep {
        val text = s.str("text")?.trim().orEmpty()
        val raw = (s["machine"] as? Map<*, *>)?.obj()
        if (raw != null) {
            val mc = RecipeCodec.parseMachine(raw) ?: return RlStep(text, other = raw)
            // Le sens et la vitesse ne valent que pour la cuisson manuelle : ailleurs, le programme décide.
            return RlStep(text, if (mc.program == StepProgram.MANUAL) mc else mc.copy(speed = 0, reverse = mc.program == StepProgram.TOAST))
        }
        val w = (s["weigh"] as? Map<*, *>)?.obj()
        if (w != null) return RlStep(text, weigh = RecipeCodec.parseWeigh(w), ingredient = w.int("ingredient"))
        val t = (s["timer"] as? Map<*, *>)?.obj()
        return RlStep(text, timer = t?.let { RecipeCodec.parseTimer(it) })
    }

    // ------------------------------------------------------------------ formulaire

    fun draft(m: Map<String, Any?>): RlDraft = RlDraft(
        key = id(m).orEmpty(),
        id = id(m),
        version = version(m),
        title = m.str("title")?.trim().orEmpty(),
        category = m.str("category")?.trim().orEmpty(),
        servings = m.int("servings") ?: 0,
        ingredients = lines(m),
        sections = sections(m).ifEmpty { listOf(RlSection()) },
        base = m,
    )

    /**
     * Ce que le formulaire modifie, en entier. Le reste (notes, source, étiquettes…) n'est pas envoyé :
     * RecipeLog garde les champs absents, donc une note changée entre-temps là-bas n'est pas perdue.
     */
    fun body(d: RlDraft): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        out["title"] = d.title.trim()
        out["category"] = d.category.trim()
        out["servings"] = d.servings.coerceAtLeast(0)
        val old = lines(d.base)
        val oldDetail = d.base["ingredientsDetail"].list().map { it.obj() }
        val items = d.items?.filter { it.name.isNotBlank() }
        fun kept(i: RlItem) = i.from in oldDetail.indices && oldDetail.size == old.size
        val new = items?.map { if (kept(it)) old[it.from] else it.text } ?: d.ingredients.map { it.trim() }.filter { it.isNotEmpty() }
        // Ligne inchangée : son détail (et la pesée qui la vise) est gardé.
        val from = IntArray(new.size) { -1 }
        val used = HashSet<Int>()
        if (items != null) items.forEachIndexed { i, it -> if (kept(it)) from[i] = it.from }
        else if (oldDetail.size == old.size) for ((i, line) in new.withIndex()) {
            val j = old.indices.firstOrNull { it !in used && old[it] == line } ?: continue
            from[i] = j
            used += j
        }
        val detail = ArrayList<Map<String, Any?>>()
        for ((i, line) in new.withIndex()) {
            detail += if (items != null) {
                if (from[i] >= 0) oldDetail[from[i]] + ("group" to items[i].group.trim()) else items[i].detail()
            } else if (from[i] >= 0) oldDetail[from[i]] else {
                val p = Cookidoo.ingredient(line)
                val qty = p.qty.replace(',', '.').toDoubleOrNull()
                linkedMapOf("name" to if (qty == null) line else p.name + if (p.note.isBlank()) "" else ", " + p.note, "qty" to qty,
                    "unit" to if (qty == null) "" else p.unit, "group" to detail.lastOrNull()?.str("group").orEmpty())
            }
        }
        out["ingredients"] = new
        out["ingredientsDetail"] = detail
        out["sections"] = d.sections.filter { it.name.isNotBlank() || it.steps.isNotEmpty() }.map { sec ->
            linkedMapOf("name" to sec.name.trim(), "steps" to sec.steps.map { s -> step(s, s.ingredient?.let { j -> from.indexOf(j) }?.takeIf { it >= 0 } ?: weighed(s, detail)) })
        }
        return out
    }

    /** Rien de ce que le formulaire modifie ne diffère : seul le reste (photo, notes, étiquettes…) a pu changer. */
    fun sameForm(a: Map<String, Any?>, b: Map<String, Any?>): Boolean = body(draft(a)) == body(draft(b))

    /** Ligne de même nom et de même poids que la pesée. */
    private fun weighed(s: RlStep, detail: List<Map<String, Any?>>): Int? = s.weigh?.let { w ->
        detail.indexOfFirst { it.str("unit") == "g" && it.double("qty") == w.grams.toDouble() && it.str("name").equals(w.label, ignoreCase = true) }.takeIf { it >= 0 }
    }

    private fun step(s: RlStep, ingredient: Int?): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>("text" to s.text.trim())
        val m = s.machine
        when {
            s.other != null -> out["machine"] = s.other
            m != null -> {
                val manual = m.program == StepProgram.MANUAL
                val turbo = m.program == StepProgram.TURBO
                out["machine"] = linkedMapOf(
                    "program" to m.program.key, "seconds" to if (turbo) 0 else m.seconds, "speed" to if (manual) m.speed else 0,
                    "tempC" to if (turbo) 0 else m.tempC, "reverse" to (manual && m.reverse),
                    "accessory" to m.accessory.name.lowercase(), "pulses" to if (turbo) m.pulses else 0, "preheat" to (m.preheat == true),
                )
            }
            s.weigh != null -> out["weigh"] = linkedMapOf("label" to s.weigh.label, "grams" to s.weigh.grams, "ingredient" to ingredient)
            s.timer != null -> out["timer"] = linkedMapOf("seconds" to s.timer.seconds)
        }
        return out
    }

    /** Recette ligne à ligne, pour montrer côte à côte les deux versions d'un conflit. */
    fun outline(d: RlDraft): List<String> {
        val out = arrayListOf(d.title.trim())
        if (d.category.isNotBlank()) out += tr("Catégorie : %s", d.category.trim())
        if (d.servings > 0) out += tr("%d pers.", d.servings)
        out += d.ingredients.map { "• " + it.trim() }
        for ((i, sec) in d.sections.withIndex()) {
            if (sec.name.isNotBlank()) out += sec.name.trim()
            for ((k, s) in sec.steps.withIndex()) {
                val what = s.machine?.summary ?: s.weigh?.let { tr("Peser %d g", it.grams) + " " + it.label } ?: s.timer?.let { tr("Minuteur : %s", it.summary) }
                    ?: s.other?.str("program")
                out += "${i + 1}.${k + 1} " + listOfNotNull(s.text.trim().ifEmpty { null }, what?.trim()).joinToString(" · ")
            }
        }
        return out
    }
}
