package app.toque.core.cooking

import app.toque.core.json.double
import app.toque.core.json.bool
import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.machine.JobSpec
import app.toque.core.recipes.Quantities
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeCodec
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram

/** Réglage manuel gardé sous un nom. */
data class Preset(val name: String, val machine: StepMachine)

object Presets {
    const val MAX = 20

    fun toMap(l: List<Preset>): Map<String, Any?> =
        linkedMapOf("presets" to l.map { linkedMapOf("name" to it.name, "machine" to RecipeCodec.machineMap(it.machine)) })

    fun fromMap(m: Map<String, Any?>): List<Preset> = m["presets"].list().mapNotNull {
        val o = it.obj()
        val mc = RecipeCodec.parseMachine(o["machine"].obj()) ?: return@mapNotNull null
        Preset(o.str("name")?.trim()?.ifEmpty { null } ?: return@mapNotNull null, mc)
    }.take(MAX)

    /** Même nom : l'ancien est remplacé. Le plus récent d'abord. */
    fun put(l: List<Preset>, p: Preset): List<Preset> = (listOf(p) + l.filter { !it.name.equals(p.name, true) }).take(MAX)
}

/** Volume des ingrédients chiffrés d'une recette, à comparer au bol du robot (notice du Smart : 3 l, 2,5 l de liquide à vitesse 10 ou en Turbo). */
object BowlVolume {
    const val MAX_ML = 3000
    const val MAX_FAST_LIQUID_ML = 2500

    private fun ml(r: Recipe, only: (liquid: Boolean) -> Boolean): Int =
        Quantities.weighable(r.allIngredients).map { it.second }.filter { only(it.unit.volume || it.info?.liquid == true) }
            .sumOf { it.grams / (it.info?.density ?: 1.0) }.toInt()

    fun total(r: Recipe): Int = ml(r) { true }
    fun liquid(r: Recipe): Int = ml(r) { it }

    enum class Alert { NONE, FULL, FAST_LIQUID }

    /** [r] déjà multipliée. */
    fun check(r: Recipe): Alert = when {
        total(r) > MAX_ML -> Alert.FULL
        liquid(r) > MAX_FAST_LIQUID_ML && r.steps.any { s ->
            s.machine?.let { it.program == StepProgram.TURBO || it.program == StepProgram.SMOOTHIE || it.speed >= 10 } == true
        } -> Alert.FAST_LIQUID
        else -> Alert.NONE
    }
}

/** « Prêt à telle heure » : rappelle quand commencer. Rien ne démarre tout seul. */
data class ReadyPlan(val recipeId: String, val title: String, val factor: Double, val readyAt: Long, val minutes: Int, val told: Boolean = false) {
    val startAt: Long get() = readyAt - minutes * 60_000L
    fun due(now: Long): Boolean = !told && now >= startAt && now < readyAt
    /** Trop tard pour être utile. */
    fun over(now: Long): Boolean = now >= readyAt + 30 * 60_000L

    fun toMap(): Map<String, Any?> = linkedMapOf("recipe" to recipeId, "title" to title, "factor" to factor, "readyAt" to readyAt, "minutes" to minutes, "told" to told)

    companion object {
        fun fromMap(m: Map<String, Any?>): ReadyPlan? {
            return ReadyPlan(
                m.str("recipe")?.ifEmpty { null } ?: return null, m.str("title").orEmpty(), m.double("factor") ?: 1.0,
                m.long("readyAt") ?: return null, m.int("minutes") ?: return null, m.bool("told") ?: false,
            )
        }

        /** Durée de la recette ; si elle ne la donne pas, celle des étapes et 2 min par étape, arrondie à 5 min. */
        fun minutes(r: Recipe): Int {
            if (r.totalMinutes > 0) return r.totalMinutes
            val s = r.steps.sumOf { (it.machine?.seconds ?: 0) + (it.timer?.seconds ?: 0) + 120 }
            return ((s + 299) / 300 * 5).coerceAtLeast(5)
        }
    }
}

/** Une cuisson du carnet. [temps] : température du bol, une valeur toutes les [everyS] secondes. */
data class CookEntry(
    val at: Long, val label: String, val machine: StepMachine?, val ms: Long, val end: End, val reason: String = "",
    val recipeId: String = "", val temps: List<Int> = emptyList(), val everyS: Int = CookJournal.SAMPLE_S,
) {
    enum class End { DONE, STOPPED, CUT }

    fun toMap(): Map<String, Any?> = linkedMapOf("at" to at, "label" to label, "machine" to machine?.let { RecipeCodec.machineMap(it) }, "ms" to ms,
        "end" to end.name, "reason" to reason, "recipe" to recipeId, "temps" to temps, "every" to everyS)

    companion object {
        fun fromMap(m: Map<String, Any?>): CookEntry? {
            return CookEntry(
            m.long("at") ?: return null, m.str("label").orEmpty(), RecipeCodec.parseMachine(m["machine"].obj()), m.long("ms") ?: 0L,
            End.values().firstOrNull { it.name == m.str("end") } ?: End.DONE, m.str("reason").orEmpty(), m.str("recipe").orEmpty(),
            m["temps"].list().mapNotNull { (it as? Number)?.toInt() }, m.int("every") ?: CookJournal.SAMPLE_S,
        )
        }
    }
}

/** Relève la température pendant une cuisson et garde les [MAX] dernières. */
class CookJournal {
    var entries: List<CookEntry> = emptyList()
        private set
    private var temps = ArrayList<Int>()
    private var every = SAMPLE_S
    private var lastSample = 0L

    fun load(m: Map<String, Any?>) { entries = m["cooks"].list().mapNotNull { CookEntry.fromMap(it.obj()) }.take(MAX) }
    fun toMap(): Map<String, Any?> = linkedMapOf("cooks" to entries.map { it.toMap() })

    fun begin() { temps = ArrayList(); every = SAMPLE_S; lastSample = Long.MIN_VALUE / 2 }

    /** [clock] : horloge qui ne recule pas. */
    fun sample(clock: Long, celsius: Int) {
        if (clock - lastSample < every * 1000L) return
        lastSample = clock
        temps.add(celsius)
        if (temps.size > MAX_POINTS) {
            // Longue cuisson : un point sur deux, relevés deux fois moins souvent.
            temps = ArrayList(temps.filterIndexed { i, _ -> i % 2 == 0 })
            every *= 2
        }
    }

    fun end(job: SavedJob, end: CookEntry.End, reason: String = "") {
        // Un arrêt immédiat n'est pas une cuisson.
        if (job.elapsedMs < 3_000 && !job.preheating) return
        entries = (listOf(CookEntry(job.startedAt, job.spec.label, job.spec.toStep(job.spec.totalMs), job.elapsedMs, end, reason,
            job.origin?.recipeId.orEmpty(), temps.toList(), every)) + entries).take(MAX)
        begin()
    }

    fun remove(e: CookEntry) { entries = entries - e }
    fun clear() { entries = emptyList() }

    companion object {
        const val MAX = 50
        const val SAMPLE_S = 10
        const val MAX_POINTS = 360
    }
}
