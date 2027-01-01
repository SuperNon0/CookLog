package app.toque.core.ring

/**
 * Filtre des crans de la molette. La molette du Smart envoie parfois un ou deux crans dans le mauvais
 * sens (relevé : « LLLRLLRLLLL ») : la valeur réglée repartait d'un coup de l'autre côté.
 *
 * Un cran à contresens reste donc en attente, tant que la main n'a pas marqué une pause de [quietMs] :
 * - la rotation reprend dans le premier sens : c'était un parasite, il est écarté ;
 * - [confirm] crans de suite dans le nouveau sens : vrai demi-tour, ils comptent tous ;
 * - plus rien pendant [quietMs] : on a dépassé et on est revenu, [settle] les compte. Sauf un cran
 *   isolé à moins de [jitterMs] du précédent : aucune main ne se retourne aussi vite.
 */
class KnobDebounce(val quietMs: Long = 250, private val confirm: Int = 3, private val jitterMs: Long = 60) {
    private var dir = 0
    private var last = 0L
    private var pending = 0
    private var pendingGap = 0L

    /** Crans reçus et crans parasites écartés, pour la page « Bouton rotatif ». */
    var received = 0
        private set
    var ignored = 0
        private set

    /** Des crans attendent : appeler [settle] après [quietMs] sans nouveau cran. */
    val waiting: Boolean get() = pending > 0

    /** Un cran (+1 ou −1) à l'instant [nowMs] ; renvoie les crans à appliquer (0 : en attente). */
    fun feed(step: Int, nowMs: Long): Int {
        val d = if (step > 0) 1 else -1
        val gap = nowMs - last
        last = nowMs
        received++
        if (dir == 0 || gap >= quietMs) {
            val late = settle()
            dir = d
            return late + d
        }
        if (d == dir) {
            ignored += pending
            pending = 0
            return d
        }
        if (pending == 0) pendingGap = gap
        if (++pending < confirm) return 0
        dir = d
        return (d * pending).also { pending = 0 }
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
