package app.toque

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import app.toque.core.recipelog.RlAlert
import app.toque.core.recipelog.RlAlertQueue
import java.util.UUID

/**
 * Envoie les alertes du robot à RecipeLog, seul endroit qui le fait. Tout se passe sur un fil à part :
 * un site lent ou absent ne retarde jamais la machine ni l'écran.
 */
class Alertes(private val app: ToqueApp, saved: Map<String, Any?>?, store: (Map<String, Any?>?) -> Unit) {
    private val queue = RlAlertQueue({ SystemClock.elapsedRealtime() }, { System.currentTimeMillis() }, { UUID.randomUUID().toString() }, store)
    private val worker by lazy { HandlerThread("alertes").apply { start() }.let { Handler(it.looper) } }
    private val step = Runnable { run() }

    init {
        if (saved != null) { queue.load(saved); worker.postDelayed(step, 30_000) }
    }

    fun send(type: RlAlert.Type, vararg fields: Pair<String, Any?>) {
        // Robot pas relié à RecipeLog : personne à prévenir.
        if (!app.recipeLog.linked) return
        queue.add(type, linkedMapOf(*fields))
        worker.removeCallbacks(step)
        worker.post(step)
    }

    private fun run() {
        while (true) {
            val a = queue.due() ?: break
            val (code, retry) = app.recipeLog.event(a.body(SystemClock.elapsedRealtime()))
            if (queue.result(a, code, retry)) app.log.write("alertes", if (code == 204 || code == 200) "${a.type.key} envoyée" else "${a.type.key} abandonnée : réponse $code")
        }
        queue.waitMs()?.let { worker.removeCallbacks(step); worker.postDelayed(step, it.coerceAtLeast(1_000)) }
    }
}
