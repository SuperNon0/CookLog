package app.toque

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import app.toque.core.cooking.CookEntry
import app.toque.core.cooking.CookJournal
import app.toque.core.cooking.JobOrigin
import app.toque.core.cooking.JobTracker
import app.toque.core.cooking.Preset
import app.toque.core.cooking.Presets
import app.toque.core.cooking.ReadyPlan
import app.toque.core.cooking.RecipeRecorder
import app.toque.core.cooking.SavedJob
import app.toque.core.cooking.targetC
import app.toque.core.json.Json
import app.toque.core.json.obj
import app.toque.core.machine.JobSpec
import app.toque.core.machine.JobState
import app.toque.core.machine.SafetyPolicy
import app.toque.core.machine.Snapshot
import app.toque.core.recipelog.RlAlert
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipes.KitchenTimers
import app.toque.core.recipes.Recipe
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** Où en est une recette guidée. Gardé hors de l'écran, pour survivre à un changement de partie de l'appli. */
class CookProgress(val recipeId: String, val factor: Double) {
    val reviewed = HashSet<Int>()
    val done = HashSet<Int>()
    var launchedStep = -1
    /** Étapes couvertes par le programme lancé (plusieurs quand elles sont enchaînées). */
    var launchedCount = 1
    /** Dernière phase de la série vue à l'écran (on ne suit que les changements de phase). */
    var seenPhase = -1
    /** « Mixer quand même » à chaud déjà accepté pendant cette recette : pas de nouvelle question. */
    var hotBlendOk = false

    /** Le programme lancé est fini. Rend la dernière étape faite, -1 si rien n'était lancé. */
    fun finish(): Int {
        if (launchedStep < 0) return -1
        val last = launchedStep + launchedCount - 1
        for (k in launchedStep..last) done += k
        launchedStep = -1
        launchedCount = 1
        return last
    }
}

/**
 * Ce que la cuisine retient d'un écran à l'autre et d'une coupure à l'autre : minuteurs, programme en
 * cours, réglages gardés, horaire prévu, carnet, recette enregistrée. Tout se passe sur le fil
 * principal, sauf l'écriture des fichiers. Rien ici ne commande le robot.
 */
class Cuisine(private val app: ToqueApp) {
    private val dir = File(app.filesDir, "cuisine")
    private val disk = Executors.newSingleThreadExecutor { r -> Thread(r, "cuisine").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    /** Change à chaque démarrage du robot : dit si l'horloge interne est restée la même. */
    private val boot: String = try { Settings.Global.getInt(app.contentResolver, "boot_count").toString() } catch (_: Exception) { "" }

    private fun read(name: String): Map<String, Any?>? = try {
        File(dir, "$name.json").takeIf { it.isFile }?.let { Json.parse(it.readText()).obj() }
    } catch (e: Exception) {
        app.log.write("cuisine", "$name illisible : ${e.message}")
        null
    }

    /** Écrit à côté, force l'écriture sur le disque, puis remplace : une coupure laisse l'ancien ou le nouveau, jamais un bout. */
    private fun write(name: String, m: Map<String, Any?>?) {
        val text = m?.let { Json.write(it) }
        disk.execute {
            try {
                val f = File(dir, "$name.json")
                if (text == null) { f.delete(); return@execute }
                dir.mkdirs()
                val tmp = File(dir, "$name.tmp")
                FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
                if (!tmp.renameTo(f)) throw java.io.IOException("remplacement impossible")
            } catch (e: Exception) {
                app.log.write("cuisine", "$name pas écrit : ${e.message}")
            }
        }
    }

    /** Attend la fin des écritures (essais). */
    fun flush() { disk.submit {}.get() }

    // ------------------------------------------------------------------ alertes sur le téléphone, par RecipeLog

    val alertes = Alertes(app, read("alertes")) { write("alertes", it) }
    private var coldTold = false

    fun timersRang(names: List<String>) =
        alertes.send(RlAlert.Type.TIMER, "nom" to names.joinToString(" et "), "detail" to "Le robot sonne.")

    /** Titre de la recette, sinon nom du programme. */
    private fun dish(j: SavedJob): Pair<String, Recipe?> {
        val r = j.origin?.let { o -> try { app.recipes.get(o.recipeId) } catch (_: Exception) { null } }
        return (r?.title ?: j.spec.label) to r
    }

    private fun tellEnd(j: SavedJob, s: Snapshot) {
        val (dish, r) = dish(j)
        val o = j.origin
        val site = o?.let { RlRecipes.siteId(it.recipeId) }
        when {
            s.hasFault -> alertes.send(RlAlert.Type.STOPPED, "plat" to dish, "raison" to s.faultMessage, "conseil" to "Va voir le robot : la cuisson est arrêtée.")
            s.state != JobState.FINISHED -> alertes.send(RlAlert.Type.CANCELLED, "plat" to dish, "recette" to site, "detail" to s.endReason)
            // Recette guidée : seulement après sa dernière cuisson, pas à chaque étape.
            o != null && r != null && r.steps.drop(o.step + o.count).any { it.machine != null } -> Unit
            else -> alertes.send(RlAlert.Type.DONE, "plat" to dish, "recette" to site, "dureeS" to j.elapsedMs / 1000,
                "detail" to "Cuisson de ${SafetyPolicy.formatDuration(j.elapsedMs)} terminée.")
        }
    }

    private fun tellCold(j: SavedJob, s: Snapshot) {
        if (coldTold || s.pauseReason != "PREHEAT") return
        coldTold = true
        alertes.send(RlAlert.Type.TEMPERATURE, "plat" to dish(j).first, "voulueC" to j.spec.targetC, "mesureeC" to s.actualTempC,
            "detail" to "Après une heure de chauffe, l'eau n'est pas assez chaude. Le robot attend.")
    }

    // ------------------------------------------------------------------ minuteurs

    val timers = KitchenTimers({ SystemClock.elapsedRealtime() }, { System.currentTimeMillis() }).apply { read("minuteurs")?.let { restore(it, boot) } }
    private var timersKey = ""
    private var timersSavedAt = 0L

    /** À chaque battement : note les minuteurs quand l'un change, et une fois par minute pour l'heure. */
    fun keepTimers() {
        val key = timers.list.joinToString("|") { "${it.state} ${it.label} ${it.totalMs}" }
        val now = SystemClock.elapsedRealtime()
        if (key == timersKey && (key.isEmpty() || now - timersSavedAt < 60_000)) return
        timersKey = key
        timersSavedAt = now
        write("minuteurs", if (key.isEmpty()) null else timers.save(boot))
    }

    fun saveTimers() { timersKey = "?"; keepTimers() }

    // ------------------------------------------------------------------ programme en cours, carnet

    val tracker = JobTracker({ System.currentTimeMillis() }) { write("cuisson", it) }.apply { load(read("cuisson")) }
    val journal = CookJournal().apply { read("carnet")?.let { load(it) } }
    /** Un programme coupé vient d'être retrouvé : l'écran le propose. */
    var onInterrupted: (() -> Unit)? = null
    private var turboOn = false

    private var progress: CookProgress? = null

    fun progress(recipeId: String, factor: Double): CookProgress =
        progress?.takeIf { it.recipeId == recipeId && Math.abs(it.factor - factor) < 1e-6 } ?: CookProgress(recipeId, factor).also { progress = it }

    val activeProgress: CookProgress? get() = progress

    /** La recette est finie : la prochaine fois, elle repart sans rien de coché. */
    fun endProgress() { progress = null }

    fun started(spec: JobSpec, origin: JobOrigin?) {
        tracker.started(spec, origin)
        journal.begin()
        coldTold = false
    }

    private val follow: (Snapshot) -> Unit = { s -> update(s) }
    private var following = false

    /** Commence à suivre la base ; sans effet la seconde fois. */
    fun follow() {
        if (following) return
        following = true
        app.machine.onSnapshot(follow)
    }

    private fun update(s: Snapshot) {
        val before = tracker.current
        val cut = tracker.update(s)
        val now = tracker.current
        if (now != null && s.jobActive && s.hasSample) journal.sample(SystemClock.elapsedRealtime(), s.actualTempC)
        if (now != null) tellCold(now, s)
        if (before != null && now == null) {
            val done = s.state == JobState.FINISHED
            val job = if (done) before.copy(elapsedMs = before.spec.totalMs, preheating = false) else before
            journal.end(job, if (cut) CookEntry.End.CUT else if (done) CookEntry.End.DONE else CookEntry.End.STOPPED, if (done || cut) "" else s.endReason)
            write("carnet", journal.toMap())
            if (!cut && s.jobActive) tellEnd(job, s)
            // Les cuissons d'une recette guidée sont déjà dans une recette.
            if (before.origin == null && !cut) recorder?.let { if (it.cooked(job.spec, job.elapsedMs)) saveRecorder() }
        } else if (cut) {
            tracker.interrupted?.let { journal.begin(); journal.end(it, CookEntry.End.CUT); write("carnet", journal.toMap()) }
        }
        if (s.turboActive && !turboOn && app.cooking == null) recorder?.let { it.turbo(); saveRecorder() }
        turboOn = s.turboActive
        if (cut) main.post { onInterrupted?.invoke() }
    }

    fun forgetCook(e: CookEntry) { journal.remove(e); write("carnet", journal.toMap()) }
    fun clearCooks() { journal.clear(); write("carnet", null) }

    // ------------------------------------------------------------------ réglages gardés

    var presets: List<Preset> = read("reglages")?.let { Presets.fromMap(it) }.orEmpty()
        private set

    fun keep(p: Preset) { presets = Presets.put(presets, p); write("reglages", Presets.toMap(presets)) }
    fun drop(p: Preset) { presets = presets - p; write("reglages", Presets.toMap(presets)) }

    // ------------------------------------------------------------------ prêt à telle heure

    var plan: ReadyPlan? = read("horaire")?.let { ReadyPlan.fromMap(it) }
        private set

    fun plan(p: ReadyPlan?) { plan = p; write("horaire", p?.toMap()) }

    // ------------------------------------------------------------------ recette enregistrée en cuisinant

    var recorder: RecipeRecorder? = read("enregistrement")?.let { RecipeRecorder.fromMap(it) }
        private set

    fun startRecorder(): RecipeRecorder = recorder ?: RecipeRecorder().also { recorder = it; saveRecorder() }
    fun saveRecorder() { recorder?.let { write("enregistrement", it.toMap()) } }
    fun stopRecorder() { recorder = null; write("enregistrement", null) }

}
