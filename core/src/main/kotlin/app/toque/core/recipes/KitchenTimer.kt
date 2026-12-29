package app.toque.core.recipes

/**
 * Minuteur d'une étape sans le robot. Il ne connaît que l'horloge : il ne commande ni le moteur ni
 * la chauffe. Un seul à la fois. [clock] en millisecondes, qui avance aussi écran éteint.
 */
class KitchenTimer(private val clock: () -> Long) {
    enum class State { IDLE, RUNNING, PAUSED, RINGING }

    var state = State.IDLE
        private set
    /** Recette et étape d'où il est parti (l'étape commence à 0). */
    var recipeId = ""
        private set
    var step = -1
        private set
    /** Nom affiché quand il sonne. */
    var label = ""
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
        endAt = clock() + timer.seconds * 1000L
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

    companion object {
        const val RING_MS = 5 * 60_000L
    }
}
