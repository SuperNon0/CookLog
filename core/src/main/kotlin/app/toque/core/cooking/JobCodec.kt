package app.toque.core.cooking

import app.toque.core.json.bool
import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.machine.Accessory
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobSpec
import app.toque.core.machine.Phase
import app.toque.core.machine.SafetyPolicy
import app.toque.core.machine.Setting
import app.toque.core.machine.Snapshot
import app.toque.core.machine.TemperatureTable
import app.toque.core.protocol.Direction
import app.toque.core.protocol.Operation
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.smart.SmartProgram

internal fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()

/** Programme machine en JSON, pour le retrouver après une coupure. */
object JobCodec {
    fun toMap(j: JobSpec): Map<String, Any?> = linkedMapOf(
        "kind" to j.kind.name, "label" to j.label, "total" to j.totalMs, "cyclic" to j.cyclic,
        "accessory" to j.accessory.name, "program" to j.smartProgram, "tempC" to j.exactTemperatureC,
        "preheat" to j.preheat, "preheatMs" to j.preheatDurationMs,
        "phases" to j.phases.map {
            linkedMapOf("op" to it.setting.operation.name, "speed" to it.setting.speed, "level" to it.setting.temperatureLevel,
                "dir" to it.setting.direction.name, "ms" to it.durationMs)
        },
    )

    /** Null si le fichier est abîmé. « Mixer quand même » n'est jamais gardé : il est redemandé. */
    fun fromMap(m: Map<String, Any?>): JobSpec? {
        val phases = m["phases"].list().map { pAny ->
            val p = pAny.obj()
            Phase(Setting(
                Operation.values().firstOrNull { it.name == p.str("op") } ?: return null,
                p.int("speed") ?: return null, p.int("level") ?: return null,
                Direction.values().firstOrNull { it.name == p.str("dir") } ?: return null,
            ), p.long("ms") ?: return null)
        }
        if (phases.isEmpty()) return null
        return JobSpec(
            kind = JobKind.values().firstOrNull { it.name == m.str("kind") } ?: return null,
            label = m.str("label").orEmpty(), phases = phases, totalMs = m.long("total") ?: return null,
            cyclic = m.bool("cyclic") ?: false,
            accessory = Accessory.values().firstOrNull { it.name == m.str("accessory") } ?: Accessory.BLADE,
            smartProgram = m.str("program").orEmpty(), exactTemperatureC = m.int("tempC") ?: 0,
            preheat = m.bool("preheat") ?: false, preheatDurationMs = m.long("preheatMs") ?: 0L,
        )
    }
}

/** Programme du Smart lancé, null pour les autres. */
val JobSpec.smart: SmartProgram? get() = if (smartProgram.isEmpty()) null else SmartProgram.values().firstOrNull { it.key == smartProgram }

/** Température demandée la plus haute, en °C. 0 sans chauffe. */
val JobSpec.targetC: Int
    get() = if (exactTemperatureC > 0) exactTemperatureC
    else phases.maxOf { it.setting.temperatureLevel }.let { if (it > 0) TemperatureTable.current.celsius(it) else 0 }

/** Réglages changés pendant la cuisson : le programme suit ce que la base applique. */
fun JobSpec.followed(s: Snapshot): JobSpec {
    if (kind != JobKind.MANUAL || smartProgram.isNotEmpty() || phases.size != 1 || s.totalMs <= 0) return this
    val set = phases[0].setting
    val dir = if (s.jobReverse) Direction.COUNTER_CLOCKWISE else Direction.CLOCKWISE
    if (set.speed == s.jobSpeed && set.temperatureLevel == s.jobTempLevel && set.direction == dir && totalMs == s.totalMs) return this
    return copy(phases = listOf(Phase(set.copy(speed = s.jobSpeed, temperatureLevel = s.jobTempLevel, direction = dir), s.totalMs)), totalMs = s.totalMs)
}

/**
 * Le même programme en étape de recette, avec la durée réelle [ms] ramenée dans les limites du
 * programme. Null s'il n'existe pas en étape (Prélaver, enchaînement de plusieurs réglages).
 */
fun JobSpec.toStep(ms: Long): StepMachine? {
    val s = ((ms + 500) / 1000).toInt()
    val p = smart
    val step = when {
        p != null -> StepProgram.values().firstOrNull { it.smart == p }?.let { StepMachine(it, s.coerceIn(p.minS, p.maxS), tempC = exactTemperatureC) }
        kind == JobKind.MANUAL && phases.size == 1 -> phases[0].setting.let {
            StepMachine(StepProgram.MANUAL, s.coerceAtLeast(5), it.speed, targetC, it.direction == Direction.COUNTER_CLOCKWISE, accessory)
        }
        kind == JobKind.KNEAD -> StepMachine(StepProgram.KNEAD, s.coerceIn(5, 120))
        kind == JobKind.STEAM -> StepMachine(StepProgram.STEAM, s.coerceAtLeast(60), preheat = preheat)
        kind == JobKind.TOAST -> StepMachine(StepProgram.TOAST, s.coerceIn(30, 840), tempC = targetC, reverse = true)
        else -> null
    }
    return step?.takeIf { it.valid }
}

/** Le programme sans ce qui est déjà fait. Null s'il ne reste rien d'utile, ou moins que le minimum du programme. */
fun JobSpec.rest(elapsedMs: Long, preheating: Boolean): JobSpec? {
    // Préchauffage pas fini : le minuteur n'était pas parti, tout reste à faire.
    if (preheating) return copy(hotBlendConfirmed = false)
    val left = totalMs - elapsedMs
    if (left < MIN_REST_MS) return null
    val base = copy(preheat = false, preheatDurationMs = 0L, hotBlendConfirmed = false, totalMs = left)
    val out = when {
        smart != null -> if (left < smart!!.minS * 1000L) return null else base.copy(phases = listOf(phases[0].copy(durationMs = left)))
        cyclic -> base
        else -> {
            var skip = elapsedMs
            val rest = ArrayList<Phase>()
            for (p in phases) {
                if (skip >= p.durationMs) { skip -= p.durationMs; continue }
                rest += p.copy(durationMs = p.durationMs - skip)
                skip = 0
            }
            // Un bout de phase trop court pour la base est laissé de côté.
            if (rest.size > 1 && rest[0].durationMs < MIN_REST_MS) rest.removeAt(0)
            base.copy(phases = rest, totalMs = rest.sumOf { it.durationMs })
        }
    }
    val problems = smart?.check(out.totalMs, exactTemperatureC) ?: SafetyPolicy.checkJob(out, null)
    return out.takeIf { problems.isEmpty() }
}

const val MIN_REST_MS = 5_000L
