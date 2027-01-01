package app.toque.core.ring

/**
 * Filtre des crans de la molette. La molette du Smart envoie parfois un ou deux crans dans le mauvais
 * sens (relevé : « LLLRLLRLLLL ») : la valeur réglée repartait d'un coup de l'autre côté.
 *
 * Un cran à contresens reste donc en attente :
 * - la rotation reprend dans le premier sens : c'était un parasite, il est écarté ;
 * - [confirm] crans de suite dans le nouveau sens : vrai demi-tour, ils comptent tous ;
 * - plus rien pendant [quietMs] : on a dépassé et on est revenu, [settle] les compte. Sauf un cran
 *   isolé à moins de [jitterMs] du précédent : aucune main ne se retourne aussi vite.
 * Après une pause de [quietMs], le demi-tour est probable : deux crans, ou [holdMs] d'attente, suffisent.
 * Sans cette attente, un parasite en début de geste comptait (relevé de Noë, 2027-01-01).
 */
class KnobDebounce(private val quietMs: Long = 250, private val confirm: Int = 3, private val jitterMs: Long = 60,
    private val holdMs: Long = 120) {
    private var dir = 0
    private var last = 0L
    private var pending = 0
    private var pendingGap = 0L
    private var need = confirm

    /** Attente avant d'appeler [settle], tant que des crans sont en suspens. */
    var waitMs = quietMs
        private set

    /** Crans reçus et crans parasites écartés, pour la page « Bouton rotatif ». */
    var received = 0
        private set
    var ignored = 0
        private set

    /** Des crans attendent : appeler [settle] après [waitMs] sans nouveau cran. */
    val waiting: Boolean get() = pending > 0

    /** Un cran (+1 ou −1) à l'instant [nowMs] ; renvoie les crans à appliquer (0 : en attente). */
    fun feed(step: Int, nowMs: Long): Int {
        val d = if (step > 0) 1 else -1
        val gap = nowMs - last
        last = nowMs
        received++
        val late = if (pending > 0 && gap >= waitMs) settle() else 0
        if (dir == 0) dir = d
        if (d == dir) {
            ignored += pending
            pending = 0
            return late + d
        }
        if (pending == 0) {
            pendingGap = gap
            val paused = gap >= quietMs
            need = if (paused) 2 else confirm
            waitMs = if (paused) holdMs else quietMs
        }
        if (++pending < need) return late
        dir = d
        return late + (d * pending).also { pending = 0 }
    }

    /** La main s'est arrêtée (ou appuie) : renvoie les crans en attente qui comptent. */
    fun settle(): Int {
        val n = pending
        pending = 0
        if (n == 0) return 0
        if (n == 1 && pendingGap < jitterMs) {
            ignored++
            return 0
        }
        dir = -dir
        return dir * n
    }
}
