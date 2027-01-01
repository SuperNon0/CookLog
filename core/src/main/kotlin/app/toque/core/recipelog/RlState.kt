package app.toque.core.recipelog

import app.toque.core.i18n.tr
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobState
import app.toque.core.machine.LinkState
import app.toque.core.machine.Snapshot
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.StepProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** État du robot envoyé à RecipeLog. Lecture seule : rien ici ne commande la machine. */
object RlState {
    /** Recette guidée affichée ; [step] commence à 0. */
    class Cooking(val recipe: Recipe, val step: Int, val factor: Double)

    fun status(s: Snapshot, c: Cooking?): String = when {
        s.hasFault || s.link == LinkState.LOST -> "alerte"
        s.running || s.turboActive -> "cuisson"
        s.state == JobState.PAUSED -> "pause"
        c?.recipe?.steps?.getOrNull(c.step)?.weigh != null -> "pesee"
        else -> "repos"
    }

    /** Clé du programme en cours (« mijoter »), null au repos. */
    fun program(s: Snapshot): String? {
        if (!s.busy) return null
        if (s.turboActive) return StepProgram.TURBO.key
        // Les programmes du Smart tournent comme une cuisson manuelle : leur nom les distingue.
        return when (s.kind) {
            JobKind.KNEAD -> StepProgram.KNEAD.key
            JobKind.STEAM -> StepProgram.STEAM.key
            JobKind.TOAST -> StepProgram.TOAST.key
            JobKind.TURBO -> StepProgram.TURBO.key
            JobKind.MANUAL -> StepProgram.values().firstOrNull { it.smart != null && it.smart.label == s.jobLabel }?.key ?: StepProgram.MANUAL.key
            null -> null
        }
    }

    fun payload(s: Snapshot, c: Cooking?, program: String?, nowMs: Long, remoteLeftMs: Long = 0L, version: String = ""): Map<String, Any?> {
        val id = c?.recipe?.id?.let { RlRecipes.siteId(it) }
        val step = c?.recipe?.steps?.getOrNull(c.step)
        val status = status(s, c)
        return linkedMapOf(
            "etat" to status,
            // Une recette qui ne vient pas de RecipeLog n'y est pas nommée.
            "recette" to if (id == null || c == null) null else linkedMapOf("id" to (id.toLongOrNull() ?: id),
                "etape" to step?.ref.orEmpty().ifEmpty { "1.${c.step + 1}" }, "total" to c.recipe.steps.size, "multiplier" to c.factor),
            "programme" to if (s.busy) program ?: program(s) else null,
            // La sonde du robot ne lit rien sous 37 °C : 0 veut dire « inconnu ».
            "tempC" to s.actualTempC.takeIf { s.hasSample && it >= 37 },
            "consigneC" to if (s.busy) s.targetTempC else 0,
            "vitesse" to if (s.busy) s.speedLevel else 0,
            "poidsG" to if (s.hasSample) s.weightG else null,
            "resteS" to if (s.busy) (s.remainingMs + 999) / 1000 else 0,
            "couvercle" to if (!s.hasSample) null else if (s.lidOpen) "ouvert" else "ferme",
            "bol" to if (!s.hasSample) null else if (s.bowlDetected) "en_place" else "absent",
            "distance" to if (remoteLeftMs > 0L) linkedMapOf("actif" to true, "jusqua" to iso(nowMs + remoteLeftMs)) else linkedMapOf("actif" to false),
            "alerte" to when {
                s.hasFault -> s.faultMessage.ifEmpty { s.faultCode }
                s.link == LinkState.LOST -> tr("Liaison perdue")
                else -> null
            },
            "appli" to linkedMapOf("version" to version.take(20)),
            "quand" to iso(nowMs),
        )
    }

    fun iso(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
}
