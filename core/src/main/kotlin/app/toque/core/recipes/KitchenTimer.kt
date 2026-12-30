package app.toque.core.recipes

import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str

/**
 * Minuteur sans le robot. Il ne connaît que l'horloge : il ne commande ni le moteur ni la chauffe.
 * [clock] en millisecondes, qui avance aussi écran éteint. Plusieurs à la fois : voir [KitchenTimers].
 */
class KitchenTimer(private val clock: () -> Long) {
    enum class State { IDLE, RUNNING, PAUSED, RINGING }

    var state = State.IDLE
        private set
    /** Recette et étape d'où il est parti (l'étape commence à 0), vide et -1 pour un minuteur libre. */
    var recipeId = ""
        private set
    var step = -1
        private set
    /** Nom affiché quand il sonne. */
    var label = ""
    var totalMs = 0L
        private set
    /** Fini pendant que le robot était éteint : depuis combien de temps, au retour. 0 sinon. */
    var lateMs = 0L
        private set
    private var endAt = 0L
    private var left = 0L
    private var ringingSince = 0L

    val active: Boolean get() = state != State.IDLE

    val remainingMs: Long
        get() = when (state) {
            State.RUNNING -> (endAt - clock()).coerceAtLeast(0L)
            State.PAUSED -> left
            else -> 0L
        }

    fun isFor(recipeId: String, step: Int): Boolean = active && this.recipeId == recipeId && this.step == step

    fun start(recipeId: String, step: Int, label: String, timer: StepTimer) {
        this.recipeId = recipeId
        this.step = step
        this.label = label
        totalMs = timer.seconds * 1000L
        lateMs = 0L
        endAt = clock() + totalMs
        state = State.RUNNING
    }

    fun pause() {
        if (state != State.RUNNING) return
        left = remainingMs
        state = State.PAUSED
    }

    fun resume() {
        if (state != State.PAUSED) return
        endAt = clock() + left
        state = State.RUNNING
    }

    /** Ajoute du temps ; un minuteur qui sonne repart pour cette durée. */
    fun add(ms: Long) {
        when (state) {
            State.RUNNING -> endAt += ms
            State.PAUSED -> left += ms
            State.RINGING -> { endAt = clock() + ms; lateMs = 0L; state = State.RUNNING }
            State.IDLE -> return
        }
        totalMs = maxOf(totalMs, remainingMs)
    }

    /** Annule le compte à rebours, ou arrête la sonnerie. */
    fun stop() {
        state = State.IDLE
        recipeId = ""
        step = -1
    }

    /** À appeler régulièrement. Vrai une seule fois, quand la sonnerie commence. */
    fun tick(): Boolean {
        if (state != State.RUNNING || clock() < endAt) return false
        state = State.RINGING
        ringingSince = clock()
        return true
    }

    /** Le son se répète pendant [RING_MS] ; ensuite, seul le message reste affiché. */
    val audible: Boolean get() = state == State.RINGING && clock() - ringingSince < RING_MS

    fun save(): Map<String, Any?> = linkedMapOf(
        "label" to label, "recipe" to recipeId, "step" to step, "total" to totalMs, "state" to state.name, "left" to remainingMs,
    )

    /** [gone] : temps écoulé depuis l'enregistrement, null si on ne peut pas le savoir (alors en pause). */
    internal fun restore(m: Map<String, Any?>, gone: Long?): Boolean {
        val saved = State.values().firstOrNull { it.name == m.str("state") } ?: return false
        if (saved == State.IDLE) return false
        recipeId = m.str("recipe").orEmpty()
        step = m.int("step") ?: -1
        label = m.str("label").orEmpty()
        totalMs = (m["total"] as? Number)?.toLong() ?: 0L
        val was = ((m["left"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
        when {
            saved == State.PAUSED || (saved == State.RUNNING && gone == null) -> { left = was; state = State.PAUSED }
            saved == State.RUNNING -> {
                endAt = clock() + was - gone!!
                lateMs = (gone - was).coerceAtLeast(0L)
                state = State.RUNNING // la sonnerie part au prochain [tick]
            }
            else -> { lateMs = gone ?: 0L; endAt = clock(); state = State.RUNNING }
        }
        return true
    }

    companion object {
        const val RING_MS = 5 * 60_000L
    }
}

/**
 * Les minuteurs de cuisine, [MAX] au plus, gardés dans un fichier pour survivre à une coupure.
 * [clock] : horloge qui ne recule jamais, remise à zéro au démarrage. [wall] : heure du jour, qui
 * peut être fausse juste après une coupure (le robot n'a l'heure qu'une fois en ligne).
 */
class KitchenTimers(private val clock: () -> Long, private val wall: () -> Long) {
    private val timers = ArrayList<KitchenTimer>()

    val list: List<KitchenTimer> get() = timers.toList()
    val full: Boolean get() = timers.size >= MAX
    val ringing: KitchenTimer? get() = timers.firstOrNull { it.state == KitchenTimer.State.RINGING }
    /** Le prochain à sonner. */
    val next: KitchenTimer? get() = timers.filter { it.state == KitchenTimer.State.RUNNING }.minByOrNull { it.remainingMs }

    fun find(recipeId: String, step: Int): KitchenTimer? = timers.firstOrNull { it.isFor(recipeId, step) }

    /** Lance un minuteur, null s'il y en a déjà [MAX]. */
    fun start(label: String, timer: StepTimer, recipeId: String = "", step: Int = -1): KitchenTimer? {
        if (full) return null
        return KitchenTimer(clock).also { it.start(recipeId, step, label, timer); timers += it }
    }

    fun remove(t: KitchenTimer) {
        t.stop()
        timers.remove(t)
    }

    /** Ceux dont la sonnerie commence maintenant. */
    fun tick(): List<KitchenTimer> = timers.filter { it.tick() }

    fun save(boot: String): Map<String, Any?> =
        linkedMapOf("boot" to boot, "clock" to clock(), "wall" to wall(), "timers" to timers.map { it.save() })

    /**
     * Relit les minuteurs. Même démarrage du robot : l'horloge interne suffit. Après une coupure, on
     * compte avec l'heure du jour ; si elle a reculé, elle est fausse et les minuteurs reviennent en
     * pause avec le dernier temps restant connu, plutôt que d'annoncer une heure inventée.
     */
    fun restore(m: Map<String, Any?>, boot: String) {
        val clockWas = (m["clock"] as? Number)?.toLong() ?: return
        val wallWas = (m["wall"] as? Number)?.toLong() ?: return
        val gone = if (boot.isNotEmpty() && m.str("boot") == boot && clock() >= clockWas) clock() - clockWas
        else (wall() - wallWas).takeIf { it in 0..MAX_AWAY_MS }
        timers.clear()
        for (t in m["timers"].list().take(MAX)) {
            val k = KitchenTimer(clock)
            if (k.restore(t.obj(), gone)) timers += k
        }
    }

    companion object {
        const val MAX = 4
        /** Au-delà, l'heure ne veut plus rien dire pour un minuteur. */
        const val MAX_AWAY_MS = 48 * 3_600_000L
    }
}
