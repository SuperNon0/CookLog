package app.toque.core.machine

import kotlin.math.abs

/**
 * Mesure le temps que met le poids affiché à se poser après un ajout ou un retrait : du premier
 * changement au dernier. Il dit si un retard vient du filtrage de la carte du robot (le chiffre
 * grimpe longtemps) ou de l'appli.
 */
class SettleTimer(private val minGrams: Int = 5, private val quietMs: Long = 800) {
    class Settle(val grams: Int, val ms: Long)

    private var rest: Int? = null
    private var shown = 0
    private var startedAt = -1L
    private var changedAt = 0L

    var last: Settle? = null
        private set

    /** Poids affiché à l'instant [nowMs] ; renvoie la mesure quand le poids vient de se poser. */
    fun feed(nowMs: Long, weightG: Int): Settle? {
        val from = rest ?: weightG.also { rest = it; shown = it }
        if (startedAt < 0) {
            // La balance bouge d'un ou deux grammes au repos.
            if (abs(weightG - from) < minGrams) { shown = weightG; return null }
            startedAt = nowMs
            changedAt = nowMs
            shown = weightG
            return null
        }
        if (weightG != shown) {
            if (abs(weightG - shown) > 1) changedAt = nowMs
            shown = weightG
        }
        if (nowMs - changedAt < quietMs) return null
        val done = Settle(weightG - from, changedAt - startedAt)
        rest = weightG
        startedAt = -1
        if (abs(done.grams) < minGrams) return null
        last = done
        return done
    }
}
