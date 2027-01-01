package app.toque.core.recipelog

import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str

/**
 * Ce que le robot signale à RecipeLog, qui décide de prévenir le téléphone. Le son et l'écran du robot
 * restent la vraie alerte : ceci est un plus, jamais une sécurité.
 */
class RlAlert(
    val id: String, val type: Type, val fields: Map<String, Any?>,
    /** Heure du jour en ms, null tant que le robot n'est pas à l'heure. */
    val at: Long?,
    /** Horloge interne, null après un redémarrage : on ne sait plus depuis combien de temps. */
    internal val clock: Long?,
) {
    enum class Type(val key: String) { DONE("fin"), TIMER("minuteur"), TEMPERATURE("temperature"), STOPPED("arret"), CANCELLED("annulee") }

    fun body(now: Long): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>("id" to id, "type" to type.key)
        for ((k, v) in fields) if (v != null) out[k] = if (v is String) v.take(MAX_TEXT) else v
        if (at != null) out["quand"] = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(at))
        if (clock != null) out["ilYaS"] = (now - clock).coerceAtLeast(0) / 1000
        return out
    }

    companion object { const val MAX_TEXT = 300 }
}

/**
 * File d'envoi. Nouveaux essais après 10 s, 1 min, puis toutes les 5 min ; abandon après 15 min, sauf un
 * arrêt de sécurité, gardé 24 h et retrouvé après un redémarrage. [clock] : horloge interne ; [wall] :
 * heure du jour.
 */
class RlAlertQueue(private val clock: () -> Long, private val wall: () -> Long, private val newId: () -> String, private val store: (Map<String, Any?>?) -> Unit) {
    private class Waiting(val alert: RlAlert, val since: Long, var tries: Int = 0, var next: Long)
    private val waiting = ArrayList<Waiting>()
    private var lastTimer = Long.MIN_VALUE / 2

    @Synchronized
    fun load(m: Map<String, Any?>) {
        for (e in m["alertes"].list()) {
            val o = e.obj()
            val at = (o["at"] as? Number)?.toLong()
            if (at != null && timeKnown(wall()) && wall() - at > KEEP_STOP_MS) continue
            waiting += Waiting(RlAlert(o.str("id") ?: continue, RlAlert.Type.STOPPED, o["champs"].obj(), at, null), clock(), next = clock())
        }
    }

    @Synchronized
    fun add(type: RlAlert.Type, fields: Map<String, Any?>) {
        val now = clock()
        if (type == RlAlert.Type.TIMER) {
            // Plusieurs minuteurs dans la même minute : un seul évènement.
            if (now - lastTimer < 60_000) return
            lastTimer = now
        }
        waiting += Waiting(RlAlert(newId(), type, fields, wall().takeIf { timeKnown(it) }, now), now, next = now)
        while (waiting.size > MAX) waiting.remove(waiting.firstOrNull { it.alert.type != RlAlert.Type.STOPPED } ?: waiting.first())
        if (type == RlAlert.Type.STOPPED) save()
    }

    /** Le plus ancien à envoyer maintenant, null s'il n'y a rien. */
    @Synchronized
    fun due(): RlAlert? {
        val now = clock()
        val old = waiting.filter { now - it.since > if (it.alert.type == RlAlert.Type.STOPPED) KEEP_STOP_MS else KEEP_MS }
        if (old.isNotEmpty()) { waiting.removeAll(old); save() }
        return waiting.firstOrNull { it.next <= now }?.alert
    }

    /** Attente avant le prochain essai, null s'il n'y a plus rien. */
    @Synchronized
    fun waitMs(): Long? = waiting.minOfOrNull { it.next }?.let { (it - clock()).coerceAtLeast(0) }

    /** Résultat d'un envoi. [code] : réponse HTTP, 0 sans réponse. Vrai s'il ne sera plus réessayé. */
    @Synchronized
    fun result(a: RlAlert, code: Int, retryAfterS: Int = 0): Boolean {
        val w = waiting.firstOrNull { it.alert === a } ?: return true
        if (code == 0 || code == 429 || code >= 500) {
            val wait = longArrayOf(10_000, 60_000).getOrElse(w.tries) { 300_000 }
            w.tries++
            w.next = clock() + maxOf(wait, retryAfterS * 1000L)
            return false
        }
        waiting.remove(w)
        if (a.type == RlAlert.Type.STOPPED) save()
        return true
    }

    private fun save() {
        val stops = waiting.filter { it.alert.type == RlAlert.Type.STOPPED }
        store(if (stops.isEmpty()) null else linkedMapOf("alertes" to stops.map { linkedMapOf("id" to it.alert.id, "champs" to it.alert.fields, "at" to it.alert.at) }))
    }

    companion object {
        const val KEEP_MS = 15 * 60_000L
        const val KEEP_STOP_MS = 24 * 3_600_000L
        const val MAX = 20
        /** Avant 2026, l'heure du robot n'est pas encore réglée. */
        fun timeKnown(ms: Long): Boolean = ms > 1_767_225_600_000L
    }
}
