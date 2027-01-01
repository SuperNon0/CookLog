package app.toque.core.recipelog

import app.toque.core.i18n.tr
import app.toque.core.machine.LinkState
import app.toque.core.machine.Limits
import app.toque.core.machine.PauseReason
import app.toque.core.machine.JobState
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram

/**
 * Contrôle à distance accepté devant le robot, pour une heure. Chaque ordre exécuté et chaque appui
 * sur l'écran ou la molette remet l'heure entière. Gardé en mémoire seulement : un redémarrage le coupe.
 * [now] : horloge qui ne saute pas quand le robot se met à l'heure.
 */
class RlSession(private val now: () -> Long) {
    private var end = 0L

    val leftMs: Long @Synchronized get() = (end - now()).coerceAtLeast(0L)
    val active: Boolean get() = leftMs > 0L
    /** Minutes restantes, arrondies au-dessus (« reste 52 min »). */
    val leftMin: Int get() = ((leftMs + 59_999L) / 60_000L).toInt()

    @Synchronized fun start() { end = now() + LENGTH_MS }
    /** Utilisée : repart pour une heure. Ne rouvre jamais une session finie. */
    @Synchronized fun use() { if (active) end = now() + LENGTH_MS }
    @Synchronized fun stop() { end = 0L }

    companion object {
        const val LENGTH_MS = 3_600_000L
        const val COUNTDOWN_S = 10
    }
}

/**
 * Garde-fous des ordres venus de RecipeLog, vérifiés ici, sur le robot, avant le compte à rebours puis
 * de nouveau à la fin. Ils s'ajoutent aux règles du pilote moteur, qui a toujours le dernier mot.
 * Chaque fonction rend la raison du refus, ou null.
 */
object RlGuard {
    private const val FAST = 4

    /** Ce qui vaut pour tout démarrage, qu'on lance ou qu'on reprenne. */
    private fun ready(s: Snapshot): String? = when {
        s.hasFault -> tr("Le robot signale une alerte.")
        s.link != LinkState.READY || !s.hasSample -> tr("Le robot n'est pas relié à sa base.")
        s.lidOpen -> tr("Le couvercle est ouvert.")
        !s.bowlDetected -> tr("Le bol n'est pas en place.")
        else -> null
    }

    private fun hotFast(s: Snapshot, speed: Int): String? =
        if (speed >= FAST && s.actualTempC >= Limits.HOT_C) tr("Contenu chaud : la vitesse %d se lance seulement devant le robot.", speed) else null

    fun launch(s: Snapshot, m: StepMachine, audible: Boolean): String? {
        if (m.program == StepProgram.TURBO) return tr("Le Turbo se lance seulement devant le robot.")
        if (s.busy) return tr("Le robot est déjà en marche.")
        ready(s)?.let { return it }
        if (!audible) return tr("Le son du robot est coupé : le compte à rebours ne s'entendrait pas.")
        if (m.program == StepProgram.STEAM && m.preheat == null) return tr("Vapeur : il manque le choix du préchauffage.")
        m.violations().firstOrNull()?.let { return it.message }
        // Ces programmes vont vite sans que leur vitesse soit écrite dans l'étape.
        val fast = m.program == StepProgram.PUREE || m.program == StepProgram.SMOOTHIE || m.program == StepProgram.KNEAD
        if (fast && s.actualTempC >= Limits.HOT_C) return tr("Contenu chaud : ce programme se lance seulement devant le robot.")
        return hotFast(s, m.speed)
    }

    fun resume(s: Snapshot, audible: Boolean): String? {
        if (s.state != JobState.PAUSED) return tr("Rien n'est en pause.")
        ready(s)?.let { return it }
        // Arrêt décidé par le robot lui-même : quelqu'un doit d'abord regarder.
        if (s.pauseReason == PauseReason.SAFETY.name || s.pauseReason == PauseReason.PREHEAT.name)
            return tr("Le robot s'est mis en pause tout seul : la reprise se fait devant lui.")
        if (!audible) return tr("Le son du robot est coupé : le compte à rebours ne s'entendrait pas.")
        return hotFast(s, s.jobSpeed)
    }

    /** Relancer l'appli, redémarrer le robot, mettre à jour : jamais pendant une cuisson, une pause ou une pesée. */
    fun manage(s: Snapshot?, upMs: Long, weighing: Boolean = false): String? = when {
        weighing -> tr("Une pesée est en cours : terminez-la d'abord.")
        // D'abord : un pilote perdu en pleine cuisson garde son dernier état.
        s != null && (s.busy || s.motorOn || s.heaterOn) -> tr("Une cuisson est en cours ou en pause : arrêtez-la d'abord.")
        // Juste ouverte, l'appli ne sait pas encore si une cuisson tourne : l'état est vide tant que le pilote n'a pas répondu.
        (s == null || s.link == LinkState.OFFLINE) && upMs < 60_000L -> tr("CookLog vient de s'ouvrir : réessayez dans une minute.")
        else -> null
    }
}
