package app.toque.core.cooking

import app.toque.core.machine.Snapshot

/**
 * « Attention, bol chaud » : le bol a chauffé et la lame ne tourne pas, donc quelqu'un va le prendre.
 * [hot] reste vrai de [ON_C] jusqu'à ce qu'il soit redescendu sous [OFF_C].
 */
class HotBowl {
    var hot = false
        private set
    private var wasBusy = false
    private var lidWasOpen = false
    private var toldAt = Long.MIN_VALUE / 2

    /** Renvoie vrai quand il faut prévenir : le programme vient de s'arrêter, ou on ouvre le couvercle. */
    fun feed(nowMs: Long, s: Snapshot): Boolean {
        if (!s.hasSample) return false
        // Bol retiré : la sonde ne mesure plus rien, on garde ce qu'on savait.
        if (s.bowlDetected) hot = s.actualTempC >= if (hot) OFF_C else ON_C
        val working = s.running || s.turboActive
        val stopped = wasBusy && !working
        val opened = s.lidOpen && !lidWasOpen
        wasBusy = working
        lidWasOpen = s.lidOpen
        if (!hot || working || !(stopped || opened)) return false
        // Fin de cuisson puis couvercle ouvert : une seule fois.
        if (nowMs - toldAt < QUIET_MS) return false
        toldAt = nowMs
        return true
    }

    companion object {
        const val ON_C = 60
        const val OFF_C = 50
        const val QUIET_MS = 45_000L
    }
}
