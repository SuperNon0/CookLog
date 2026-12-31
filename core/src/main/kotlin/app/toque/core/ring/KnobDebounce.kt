package app.toque.core.ring

/**
 * Filtre des crans de la molette. Tournée vite, la molette du Smart envoie parfois un ou deux crans
 * dans le mauvais sens (relevé : « LLLRLLRLLLL », 20 à 50 ms d'écart) : la valeur réglée reculait.
 *
 * Un cran à contresens arrivé à moins de [strayMs] du précédent est donc suspect : il ne compte
 * qu'après [confirm] crans dans ce sens, et ils sont alors appliqués d'un coup. Au-delà, c'est la main
 * qui a changé de sens (on a dépassé, on revient d'un cran) : il compte tout de suite.
 */
class KnobDebounce(private val strayMs: Long = 90, private val confirm: Int = 3) {
    private var dir = 0
    private var last = 0L
    private var pending = 0

    /** Crans reçus et crans parasites écartés, pour la page « Bouton rotatif ». */
    var received = 0
        private set
    var ignored = 0
        private set

    /** Un cran (+1 ou −1) à l'instant [nowMs] ; renvoie les crans à appliquer (0 : en attente). */
    fun feed(step: Int, nowMs: Long): Int {
        val d = if (step > 0) 1 else -1
        val apart = dir == 0 || nowMs - last >= strayMs
        last = nowMs
        received++
        if (d == dir || apart) {
            dir = d
            pending = 0
            return d
        }
        ignored++
        if (++pending < confirm) return 0
        dir = d
        ignored -= pending
        return (d * pending).also { pending = 0 }
    }
}
