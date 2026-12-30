package app.toque.core.cooking

import app.toque.core.json.bool
import app.toque.core.json.double
import app.toque.core.json.int
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.machine.JobSpec
import app.toque.core.machine.JobState
import app.toque.core.machine.LinkState
import app.toque.core.machine.Snapshot

/** Étape de recette d'où part un programme ; [count] étapes quand elles sont enchaînées. */
data class JobOrigin(val recipeId: String, val step: Int, val count: Int = 1, val factor: Double = 1.0)

/** Programme en cours tel qu'il était à [savedAt] (heure du jour). */
data class SavedJob(
    val spec: JobSpec, val startedAt: Long, val savedAt: Long, val elapsedMs: Long = 0, val preheating: Boolean = false,
    val origin: JobOrigin? = null, val bowlC: Int = 0,
) {
    /** Ce qu'il reste à faire, null si la reprise n'a pas de sens. */
    val rest: JobSpec? get() = spec.rest(elapsedMs, preheating)
    val leftMs: Long get() = (spec.totalMs - elapsedMs).coerceAtLeast(0L)

    /** Étape où reprendre dans la recette, les réglages déjà finis en moins. */
    val restOrigin: JobOrigin?
        get() = origin?.let { o ->
            val done = if (o.count > 1) spec.phases.size - (rest?.phases?.size ?: 1) else 0
            o.copy(step = o.step + done, count = o.count - done)
        }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "spec" to JobCodec.toMap(spec), "startedAt" to startedAt, "savedAt" to savedAt, "elapsed" to elapsedMs, "preheating" to preheating,
        "bowlC" to bowlC,
        "origin" to origin?.let { linkedMapOf("recipe" to it.recipeId, "step" to it.step, "count" to it.count, "factor" to it.factor) },
    )

    companion object {
        fun fromMap(m: Map<String, Any?>): SavedJob? {
            val o = m["origin"].obj()
            return SavedJob(
                JobCodec.fromMap(m["spec"].obj()) ?: return null, m.long("startedAt") ?: 0L, m.long("savedAt") ?: 0L, m.long("elapsed") ?: 0L,
                m.bool("preheating") ?: false,
                o.str("recipe")?.takeIf { it.isNotEmpty() }?.let { JobOrigin(it, o.int("step") ?: 0, o.int("count") ?: 1, o.double("factor") ?: 1.0) },
                m.int("bowlC") ?: 0,
            )
        }
    }
}

/**
 * Suit le programme en cours pour pouvoir le proposer après une coupure de courant ou un arrêt du
 * pilote. Il n'envoie jamais rien à la base : [interrupted] est seulement une proposition, que la
 * personne accepte ou non devant le robot.
 */
class JobTracker(private val wall: () -> Long, private val store: (Map<String, Any?>?) -> Unit) {
    /** Programme suivi, tant qu'il tourne. */
    var current: SavedJob? = null
        private set
    /** Dernier programme lancé, gardé après sa fin (« Garder au chaud »). */
    var last: JobSpec? = null
        private set
    /** Programme coupé en route, à proposer. */
    var interrupted: SavedJob? = null
        private set
    /** Vu dans le fichier au démarrage : on attend de savoir si la base le fait encore tourner. */
    private var found: SavedJob? = null
    private var lastSave = 0L
    private var lastState = ""
    private var seen = false

    fun load(m: Map<String, Any?>?) {
        found = m?.let { SavedJob.fromMap(it) }
    }

    /** La base a accepté [spec]. */
    fun started(spec: JobSpec, origin: JobOrigin?) {
        val now = wall()
        found = null
        interrupted = null
        last = spec
        seen = false
        current = SavedJob(spec, now, now, preheating = spec.preheat || spec.smart?.preheat == true, origin = origin)
        lastState = ""
        save()
    }

    /** Vrai si [interrupted] vient de changer. */
    fun update(s: Snapshot): Boolean {
        val running = s.jobActive && s.state != null && s.state != JobState.FINISHED && s.state != JobState.ABORTED
        if (running && current == null) {
            // L'interface a redémarré, le pilote a continué : on reprend le suivi.
            val f = found?.takeIf { it.spec.label == s.jobLabel && it.spec.kind.name == s.jobKind }
            found = null
            if (f != null) { current = f; last = f.spec }
        }
        val c = current
        if (c != null) {
            if (running) {
                seen = true
                val spec = c.spec.followed(s)
                last = spec
                current = c.copy(spec = spec, savedAt = wall(), elapsedMs = s.elapsedMs, preheating = s.preheating, bowlC = s.actualTempC)
                if (s.jobState != lastState || wall() - lastSave !in 0 until SAVE_MS) save()
                lastState = s.jobState
                return false
            }
            // Fini ou arrêté exprès : rien à reprendre.
            if (seen && s.jobActive) { forget(); return false }
            // Le programme a disparu sans finir : le pilote a redémarré.
            if (seen && s.link == LinkState.READY && !s.jobActive) {
                current = null
                return offer(c)
            }
            // Accepté mais jamais vu tourner (refus de la base juste après) : rien à garder.
            if (!seen && wall() - c.startedAt > NEVER_SEEN_MS) forget()
            return false
        }
        val f = found ?: return false
        if (s.link != LinkState.READY || !s.hasSample || s.busy) return false
        found = null
        return if (s.jobActive) { store(null); false } else offer(f)
    }

    private fun offer(j: SavedJob): Boolean {
        interrupted = j
        return true
    }

    /** Proposition acceptée ou refusée, programme fini. */
    fun forget() {
        current = null
        interrupted = null
        found = null
        store(null)
    }

    private fun save() {
        lastSave = wall()
        store(current?.toMap())
    }

    companion object {
        const val SAVE_MS = 10_000L
        private const val NEVER_SEEN_MS = 15_000L
        /** Un plat resté tiède plus longtemps que cela n'est plus sûr (règle des deux heures). */
        const val LONG_AWAY_MS = 2 * 3_600_000L
    }
}

/** « Garder au chaud » : Mijoter à 65 °C, proposé à la fin d'une cuisson chaude, jamais lancé tout seul. */
object KeepWarm {
    const val CELSIUS = 65
    val MINUTES = intArrayOf(30, 60, 120)
    private val NEVER = setOf("sous-vide", "fermenter", "oeufs", "bouilloire", "prelavage", "mixer", "smoothie")

    fun offered(last: JobSpec?): Boolean {
        val j = last ?: return false
        return app.toque.core.smart.SmartProgram.available && j.targetC >= 60 && j.smartProgram !in NEVER &&
            (j.kind == app.toque.core.machine.JobKind.MANUAL || j.kind == app.toque.core.machine.JobKind.TOAST) &&
            j.accessory == app.toque.core.machine.Accessory.BLADE
    }
}
