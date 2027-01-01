package app.toque.recipes

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.toque.Prefs
import app.toque.ToqueApp
import app.toque.core.i18n.tr
import app.toque.core.machine.RootShell
import app.toque.core.machine.Snapshot
import app.toque.core.machine.Verdict
import app.toque.core.recipelog.RlClient
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlException
import app.toque.core.recipelog.RlHttps
import app.toque.core.recipelog.RlGuard
import app.toque.core.recipelog.RlIngredients
import app.toque.core.recipelog.RlKnown
import app.toque.core.recipelog.RlLinkState
import app.toque.core.recipelog.RlOrder
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipelog.RlResult
import app.toque.core.recipelog.RlSession
import app.toque.core.recipelog.RlSite
import app.toque.core.recipelog.RlState
import app.toque.core.recipelog.RlStore
import app.toque.core.recipelog.RlSync
import app.toque.core.recipelog.RlTransport
import app.toque.core.recipelog.RlUpdate
import app.toque.core.recipes.Recipe
import app.toque.update.Updater
import java.io.File
import java.io.IOException

/**
 * Liaison avec le site RecipeLog : copie hors ligne des recettes, écriture, état du robot et ordres
 * venus du site. C'est toujours le robot qui appelle. Un démarrage à distance exige une session
 * acceptée devant le robot, les garde-fous de [RlGuard] et un compte à rebours (voir ui/Distance) ;
 * un ordre inconnu de cette version est refusé.
 */
class RecipeLogLink(private val app: ToqueApp) {
    /** Demande de liaison affichée dans les réglages. */
    class Pairing(val site: RlSite, val code: String = "", val url: String = "", val message: String = "", val failed: Boolean = false)

    /** Suite d'un enregistrement. */
    sealed class Saved {
        class Done(val recipe: Recipe) : Saved()
        class Conflict(val draft: RlDraft, val server: Map<String, Any?>) : Saved()
        /** Rien n'est perdu : [draft] est gardé sur le robot. */
        class Kept(val draft: RlDraft, val message: String) : Saved()
    }

    /** Ce que le contrôle à distance demande à l'écran. Appelé du fil principal. */
    interface RemoteUi {
        /** [done] reçoit une seule réponse, parfois longtemps après (demande acceptée, fin du compte à rebours). */
        fun order(o: RlOrder, recipe: Recipe?, leftMs: Long, done: (RlResult) -> Unit)
        /** Ferme la demande ou le compte à rebours en cours, s'il y en a un. */
        fun cancel(why: String? = null)
        fun notice(text: String, problem: Boolean = false)
    }

    /** Posé par l'interface affichée. */
    @Volatile var remote: RemoteUi? = null
    /** Contrôle à distance accepté devant le robot. */
    val session = RlSession { SystemClock.elapsedRealtime() }
    private val version = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty() } catch (_: Exception) { "" }
    private val openedAt = SystemClock.elapsedRealtime()

    val store by lazy { RlStore(File(app.filesDir, "recipelog")) }
    private val prefs: Prefs get() = app.prefs
    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()
    private var unsubscribe: (() -> Unit)? = null
    /** Vrai réseau, remplacé dans les essais. */
    var transport: RlTransport = RlHttps("CookLog")

    /** Change à chaque liaison ou coupure : les fils lancés avant s'arrêtent d'eux-mêmes. */
    @Volatile private var generation = 0
    @Volatile private var latest: Snapshot? = null
    @Volatile var syncing = false; private set
    @Volatile var problem = ""; private set
    @Volatile var pairing: Pairing? = null; private set
    /** Clé coupée depuis RecipeLog : on attend une nouvelle liaison, les recettes restent. */
    @Volatile var cut = false; private set
    private val wake = Object()
    @Volatile private var syncAsked = false

    /** Ouvre une recette à l'écran : null si c'est fait, sinon la raison du refus. Posé par l'interface affichée. */
    @Volatile var opener: ((Recipe, Double) -> String?)? = null

    val linked: Boolean get() = prefs.recipelogKey.isNotEmpty() && RlSite.parse(prefs.recipelogSite) != null
    val canWrite: Boolean get() = linked && "ecrire" in prefs.recipelogRights
    val siteName: String get() = prefs.recipelogName.ifEmpty { RlSite.parse(prefs.recipelogSite)?.name ?: "" }

    val canPilot: Boolean get() = linked && !cut && "piloter" in prefs.recipelogRights

    fun startRemote() {
        session.start()
        app.log.write("recipelog", "contrôle à distance activé")
        changed()
    }

    fun endRemote() {
        if (session.active) app.log.write("recipelog", "contrôle à distance coupé")
        session.stop()
        remote?.cancel(tr("Contrôle à distance coupé"))
        changed()
    }

    fun onChange(l: () -> Unit): () -> Unit {
        listeners += l
        return { listeners -= l }
    }

    private fun changed() = main.post { for (l in ArrayList(listeners)) l() }

    /** Les appels d'une liaison remplacée échouent au lieu de se mêler à la nouvelle. */
    private fun client(gen: Int = generation): RlClient? = RlSite.parse(prefs.recipelogSite)?.let { site ->
        RlClient(site, prefs.recipelogKey) { r -> if (gen != generation) throw IOException("liaison remplacée") else transport.send(r) }
    }

    // ------------------------------------------------------------------ vie de la liaison

    /** (Re)lance selon la liaison enregistrée. À appeler du fil principal. */
    fun restart() {
        val gen = ++generation
        unsubscribe?.invoke()
        unsubscribe = null
        session.stop()
        cut = false
        problem = ""
        synchronized(wake) { wake.notifyAll() }
        if (!linked) return
        unsubscribe = app.machine.onSnapshot { latest = it }
        thread("recipelog-synchro") { syncLoop(gen) }
        thread("recipelog-etat") { stateLoop(gen) }
        thread("recipelog-ordres") { orderLoop(gen) }
    }

    private fun thread(name: String, block: () -> Unit) = Thread(block, name).apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }

    /** Oublie la clé. Les recettes déjà reçues restent sur le robot. */
    fun unlink() {
        cancelPairing()
        prefs.setRecipelog(prefs.recipelogSite, "")
        restart()
        changed()
    }

    /** Refus durable, à montrer tout de suite. Une maintenance ou une coupure passe seule : la synchro la signale si elle dure. */
    private fun refusal(e: Exception) = e is RlException && (e.code == 401 || (e.code == 403 && e.error != "lecture_seule"))

    private fun failed(gen: Int, e: Exception, what: String) {
        if (gen != generation) return
        val message = e.message ?: e.javaClass.simpleName
        if (message != problem) app.log.write("recipelog", "$what : $message")
        if (e is RlException && e.keyCut) { cut = true; session.stop() }
        problem = message
        changed()
    }

    // ------------------------------------------------------------------ liaison par QR code

    fun pair(site: RlSite, robot: String, version: String) {
        cancelPairing()
        val mine = Pairing(site, message = tr("Connexion à %s…", site.name))
        pairing = mine
        changed()
        thread("recipelog-liaison") {
            var current = mine
            fun show(p: Pairing): Boolean {
                if (pairing !== current) return false
                pairing = p
                current = p
                changed()
                return true
            }
            try {
                val c = RlClient(site, "", transport)
                val link = c.startLink("Monsieur Cuisine", robot, version)
                if (!show(Pairing(site, link.code, link.url))) return@thread
                val end = SystemClock.elapsedRealtime() + 5 * 60_000L
                while (pairing === current) {
                    Thread.sleep(3_000)
                    if (pairing !== current) return@thread
                    val state = try { c.pollLink(link) } catch (e: RlException) {
                        // Une coupure du Wi-Fi ne perd pas la demande.
                        if (e.code != 0 && e.code < 500 && e.code != 429) throw e
                        RlLinkState.Waiting
                    }
                    when (state) {
                        is RlLinkState.Linked -> { main.post { if (pairing === current) linkedTo(site, state.key) }; return@thread }
                        is RlLinkState.Closed -> { show(Pairing(site, message = if (state.expired) tr("Le code a expiré.") else tr("Liaison refusée dans RecipeLog."), failed = true)); return@thread }
                        RlLinkState.Waiting -> if (SystemClock.elapsedRealtime() > end) { show(Pairing(site, message = tr("Le code a expiré."), failed = true)); return@thread }
                    }
                }
            } catch (e: Exception) {
                app.log.write("recipelog", "liaison : ${e.message}")
                show(Pairing(site, message = e.message ?: e.javaClass.simpleName, failed = true))
            }
        }
    }

    fun cancelPairing() {
        if (pairing == null) return
        pairing = null
        changed()
    }

    private fun linkedTo(site: RlSite, key: String) {
        pairing = null
        // Arrête les fils de l'ancienne liaison avant de toucher à la copie.
        val gen = ++generation
        prefs.setRecipelog(site.origin, key)
        app.log.write("recipelog", "relié à ${site.name}")
        changed()
        thread("recipelog-menage") {
            synchronized(syncLock) {
                synchronized(orderLock) {
                    // Copie d'un autre site : ses identifiants désigneraient d'autres recettes ici.
                    if (store.site != site.origin) {
                        store.useSite(site.origin)
                        app.recipes.removeAllExcept(emptySet(), RlRecipes.ID_PREFIX)
                    }
                }
            }
            main.post { if (gen == generation) { restart(); changed() } }
        }
    }

    // ------------------------------------------------------------------ copie hors ligne

    fun syncNow() {
        syncAsked = true
        synchronized(wake) { wake.notifyAll() }
    }

    private fun syncLoop(gen: Int) {
        var retry = 60_000L
        while (gen == generation) {
            syncAsked = false
            val ok = sync(gen)
            if (gen != generation) return
            if (ok) ingredients(gen)
            val wait = if (ok) SYNC_EVERY_MS else maxOf(retry, askedWaitMs)
            retry = if (ok) 60_000L else (retry * 2).coerceAtMost(SYNC_EVERY_MS)
            val end = SystemClock.elapsedRealtime() + wait
            synchronized(wake) {
                while (gen == generation && !syncAsked) {
                    val left = end - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    wake.wait(left)
                }
            }
        }
    }

    private val syncLock = Any()
    /** Attente demandée par le site au dernier échec (maintenance, trop d'appels). */
    private var askedWaitMs = 0L

    /** Une synchronisation complète ; faux en cas d'échec (le robot garde sa copie). */
    fun sync(gen: Int = generation): Boolean = synchronized(syncLock) {
        val c = client(gen) ?: return false
        if (gen != generation) return false
        syncing = true
        changed()
        try {
            val me = c.me()
            if (gen != generation) return false
            prefs.recipelogName = me.siteName
            prefs.recipelogRights = me.rights
            if ("piloter" !in me.rights) session.stop()
            val r = RlSync(c, store, { app.recipes.ids().mapNotNull { RlRecipes.siteId(it) }.toSet() }, { up, gone -> if (gen == generation) publish(up, gone) }).run()
            if (gen != generation) return false
            cut = false
            problem = r.warning
            prefs.recipelogSyncMs = System.currentTimeMillis()
            if (r.updated + r.removed > 0 || r.warning.isNotEmpty())
                app.log.write("recipelog", "synchro : ${r.updated} reçue(s), ${r.removed} retirée(s), ${r.total} en tout ${r.warning}")
            true
        } catch (e: Exception) {
            askedWaitMs = ((e as? RlException)?.retryAfterS ?: 0) * 1000L
            failed(gen, e, "synchro")
            false
        } finally {
            syncing = false
            changed()
        }
    }

    /** Liste des ingrédients du site, pour la saisie ; sans elle, ceux des recettes gardées suffisent. */
    private fun ingredients(gen: Int) {
        try {
            val list = client(gen)?.ingredients() ?: return
            if (gen == generation && list != store.ingredients) store.ingredients = list
        } catch (e: Exception) {
            app.log.write("recipelog", "ingrédients : ${e.message}")
        }
    }

    /** Ingrédients à proposer pendant la saisie (lit des fichiers : hors du fil principal). */
    fun knownIngredients(): List<RlKnown> =
        RlIngredients.merge(RlIngredients.known(store.ingredients), RlIngredients.fromRecipes(store.ids().mapNotNull { store.get(it) }))

    fun units(): List<Pair<String, String>> = RlIngredients.units(store.ingredients).ifEmpty { RlIngredients.UNITS.map { it.first to tr(it.second) } }

    private fun publish(up: List<Recipe>, gone: List<String>) {
        if (gone.isNotEmpty()) app.recipes.remove(gone.map { RlRecipes.appId(it) }, rebuild = false)
        if (up.isNotEmpty()) app.recipes.upsertAll(up, rebuild = false)
        app.recipes.refreshLater()
    }

    // ------------------------------------------------------------------ écriture

    /** Envoie le brouillon (hors du fil principal). En cas d'échec, il est gardé sur le robot et rien n'est perdu. */
    fun save(d: RlDraft): Saved {
        val c = client() ?: return keep(d, tr("Le robot n'est pas relié à RecipeLog."))
        return try {
            val body = RlRecipes.body(d)
            val id = d.id
            val got = if (id == null) c.create(body) else when (val u = c.update(id, d.version, body)) {
                is RlUpdate.Saved -> u.recipe
                is RlUpdate.Conflict -> {
                    // La version monte aussi pour une photo ou une note, que cet envoi ne touche pas : pas de choix à demander.
                    val base = listOf(d.base, store.get(id).orEmpty()).firstOrNull { RlRecipes.id(it) == id && RlRecipes.version(it) == d.version }
                    val again = if (base != null && RlRecipes.sameForm(base, u.server)) c.update(id, RlRecipes.version(u.server), body) else u
                    when (again) {
                        is RlUpdate.Saved -> again.recipe
                        is RlUpdate.Conflict -> return Saved.Conflict(store.putDraft(d), again.server)
                    }
                }
            }
            accept(got, d) ?: keep(d, tr("Réponse illisible : est-ce bien l'adresse d'un site RecipeLog ?"))
        } catch (e: RlException) {
            app.log.write("recipelog", "enregistrement : ${e.code} ${e.message}")
            if (e.keyCut) cut = true
            when {
                e.code == 404 && d.id != null -> keep(d.copy(id = null, version = 0), tr("Cette recette n'existe plus dans RecipeLog. Enregistrer de nouveau la recréera."))
                e.code == 422 -> keep(d, details(e))
                else -> keep(d, e.message.orEmpty())
            }
        }
    }

    /** Garde la version de RecipeLog : le brouillon est abandonné. */
    fun accept(server: Map<String, Any?>, d: RlDraft): Saved.Done? {
        val r = RlRecipes.toRecipe(server) ?: return null
        store.put(server)
        publish(listOf(r), emptyList())
        store.removeDraft(d.key)
        changed()
        return Saved.Done(app.recipes.get(r.id) ?: r)
    }

    private fun keep(d: RlDraft, why: String): Saved.Kept {
        val kept = store.putDraft(d)
        changed()
        return Saved.Kept(kept, why)
    }

    fun forget(d: RlDraft) {
        store.removeDraft(d.key)
        changed()
    }

    private fun details(e: RlException): String {
        val list = (e.body["details"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
            .map { listOfNotNull(it["etape"]?.toString()?.let { s -> tr("Étape %s", s) }, it["message"]?.toString()?.take(120)).joinToString(" : ") }
        return if (list.isEmpty()) e.message.orEmpty() else list.take(4).joinToString("\n")
    }

    /** Envoie un évènement (hors du fil principal). Rend le code de la réponse, 0 sans réponse, et l'attente demandée en s. */
    fun event(body: Map<String, Any?>): Pair<Int, Int> {
        if (cut || "etat" !in prefs.recipelogRights) return 403 to 0
        val c = client() ?: return 401 to 0
        return try {
            c.event(body)
            204 to 0
        } catch (e: RlException) {
            if (e.keyCut) { cut = true; main.post { changed() } }
            e.code to e.retryAfterS
        }
    }

    // ------------------------------------------------------------------ état du robot

    private fun cookingNow(): RlState.Cooking? = app.cooking?.let { (r, i) -> RlState.Cooking(r, i, app.cookingFactor) }

    private fun stateLoop(gen: Int) {
        var last = 0L
        var lastKey = ""
        var backoff = 0L
        while (gen == generation) {
            Thread.sleep(1_000)
            val s = latest ?: continue
            if (cut || "etat" !in prefs.recipelogRights) continue
            val c = cookingNow()
            val status = RlState.status(s, c)
            val key = "$status ${c?.recipe?.id} ${c?.step} ${session.active}"
            val now = SystemClock.elapsedRealtime()
            val every = maxOf(if (s.busy) 5_000L else 60_000L, backoff)
            // Un changement (début, pause, alerte, étape) part sans attendre, deux secondes au moins après le précédent envoi.
            val due = last == 0L || now - last >= every || (backoff == 0L && key != lastKey && now - last >= 2_000L)
            if (!due) continue
            last = now
            lastKey = key
            try {
                val program = app.launchedProgram?.takeIf { it.first == s.jobLabel }?.second
                val orders = client(gen)?.state(RlState.payload(s, c, program, System.currentTimeMillis(), session.leftMs, version)) ?: return
                backoff = 0L
                if (gen == generation && "piloter" in prefs.recipelogRights) for (o in orders) handle(gen, o, now)
            } catch (e: Exception) {
                backoff = maxOf((backoff * 2).coerceIn(10_000L, 300_000L), ((e as? RlException)?.retryAfterS ?: 0) * 1000L)
                if (refusal(e)) failed(gen, e, "état")
            }
        }
    }

    // ------------------------------------------------------------------ ordres

    private fun orderLoop(gen: Int) {
        var backoff = 5_000L
        while (gen == generation) {
            if (cut || "piloter" !in prefs.recipelogRights) { Thread.sleep(5_000); continue }
            val t0 = SystemClock.elapsedRealtime()
            try {
                val orders = client(gen)?.orders(25) ?: return
                val at = SystemClock.elapsedRealtime()
                for (o in orders) if (gen == generation) handle(gen, o, at)
                backoff = 5_000L
                // Un site qui répond tout de suite, sans attendre les 25 s, n'est pas appelé en boucle.
                if (SystemClock.elapsedRealtime() - t0 < 3_000L) Thread.sleep(3_000)
            } catch (e: Exception) {
                if (refusal(e)) failed(gen, e, "ordres")
                Thread.sleep(maxOf(backoff, ((e as? RlException)?.retryAfterS ?: 0) * 1000L))
                backoff = (backoff * 2).coerceAtMost(120_000L)
            }
        }
    }

    private val orderLock = Any()
    /** Ordres en attente d'une réponse devant le robot : reçus de nouveau, ils ne repartent pas. */
    private val waiting = HashSet<String>()

    /** Traite un ordre une seule fois, même reçu par les deux chemins, et répond à RecipeLog. */
    private fun handle(gen: Int, o: RlOrder, receivedAt: Long) {
        val known = synchronized(orderLock) {
            if (o.id in waiting) return
            store.resultOf(o.id).also { if (it == null) waiting += o.id }
        }
        if (known != null) { send(gen, o, known); return }
        // Chacun son fil : un arrêt n'attend pas la fin d'une demande ou d'un compte à rebours.
        thread("recipelog-ordre") {
            try {
                execute(gen, o, receivedAt)
            } catch (e: Exception) {
                app.log.crash("recipelog", e)
                finish(gen, o, RlResult.refused(tr("Erreur inattendue : %s", e.message)))
            }
        }
    }

    /** Enregistre la réponse, puis l'envoie : après une relance de l'appli, l'ordre n'est pas refait. */
    private fun finish(gen: Int, o: RlOrder, r: RlResult) {
        synchronized(orderLock) {
            if (!waiting.remove(o.id)) return
            store.setResult(o.id, r)
        }
        if (r.key == RlResult.OK.key) session.use()
        app.log.write("recipelog", "ordre ${o.type} : ${r.key} ${r.message}")
        send(gen, o, r)
    }

    private fun send(gen: Int, o: RlOrder, r: RlResult) {
        try {
            if (gen == generation) client(gen)?.result(o.id, r)
        } catch (e: Exception) {
            app.log.write("recipelog", "réponse à l'ordre ${o.type} : ${e.message}")
        }
    }

    /** Dans le fil de l'ordre. Ce qui touche à la machine ou à l'écran passe par le fil principal. */
    private fun execute(gen: Int, o: RlOrder, receivedAt: Long) {
        fun left() = o.expiresInMs - (SystemClock.elapsedRealtime() - receivedAt)
        fun done(r: RlResult) = finish(gen, o, r)
        /** Réponse donnée depuis le fil principal. */
        fun later(r: RlResult) { thread("recipelog-reponse") { finish(gen, o, r) } }
        fun verdict(v: Verdict) = later(if (v.ok) RlResult.OK else RlResult.refused(v.message))
        if (left() <= 0) return done(RlResult.EXPIRED)
        when (o.type) {
            "ouvrir" -> {
                val recipe = fetch(o) ?: return done(RlResult.refused(tr("Recette introuvable sur le robot.")))
                main.post {
                    later(if (left() <= 0) RlResult.EXPIRED else opener?.let { open -> open(recipe, o.multiplier)?.let { RlResult.refused(it) } ?: RlResult.OK } ?: hidden())
                }
            }
            "demander_distance", "lancer", "reprendre", "veille" -> {
                val recipe = if (o.type == "lancer" && o.recipe.isNotEmpty()) fetch(o) else null
                main.post {
                    val ui = remote
                    if (left() <= 0) later(RlResult.EXPIRED)
                    else if (ui == null && o.type == "veille") app.machine.stop { v ->
                        later(RlResult.refused(if (v.ok) tr("Le robot est arrêté, mais CookLog n'est pas affiché : l'écran reste allumé.") else v.message))
                    }
                    else if (ui == null) later(hidden())
                    else ui.order(o, recipe, minOf(left(), ASK_MS)) { later(it) }
                }
            }
            "fin_distance" -> main.post { endRemote(); later(RlResult.OK) }
            "arreter" -> main.post {
                remote?.cancel(tr("Arrêté depuis RecipeLog"))
                // Toujours envoyé : un départ peut être plus récent que le dernier état reçu.
                val busy = latest?.busy == true
                app.machine.stop { v -> if (busy) verdict(v) else later(RlResult.OK) }
            }
            "pause" -> main.post {
                remote?.cancel(tr("Arrêté depuis RecipeLog"))
                if (latest?.running == true) app.machine.pause { verdict(it) } else later(RlResult.refused(tr("Rien n'est en marche.")))
            }
            "redemarrer_appli", "redemarrer_robot", "mettre_a_jour" -> manage(o, ::done)
            else -> done(RlResult.refused(tr("Cette version de CookLog ne sait pas faire cela à distance.")))
        }
    }

    private fun hidden() = RlResult.refused(tr("CookLog n'est pas affiché sur le robot."))

    /** La recette de l'ordre, à jour si le site répond, sinon la copie du robot. */
    private fun fetch(o: RlOrder): Recipe? {
        val local = store.get(o.recipe)
        val raw = try {
            client()?.recipe(o.recipe, local?.let { RlRecipes.version(it) })?.also { m ->
                store.put(m)
                RlRecipes.toRecipe(m)?.let { publish(listOf(it), emptyList()) }
            } ?: local
        } catch (e: Exception) {
            if (e is RlException && e.code == 404) null else local
        }
        return raw?.let { RlRecipes.toRecipe(it) }
    }

    // ------------------------------------------------------------------ gestion à distance

    private fun idle(): String? = RlGuard.manage(latest, SystemClock.elapsedRealtime() - openedAt, latest?.let { RlState.status(it, cookingNow()) } == "pesee")

    /**
     * Relancer l'appli, redémarrer le robot ou installer la dernière version publiée. Rien ne chauffe ni ne
     * tourne : pas de session exigée, mais refusé pendant une cuisson ou une pause. La réponse part avant
     * d'agir, et l'absence de cuisson est revérifiée juste avant.
     */
    private fun manage(o: RlOrder, done: (RlResult) -> Unit) {
        idle()?.let { return done(RlResult.refused(it)) }
        if (o.type != "redemarrer_appli" && !RootShell.available()) return done(RlResult.refused(tr("Accès root refusé sur le robot.")))
        if (o.type == "mettre_a_jour") return update(done)
        done(RlResult.OK)
        if (idle() != null) return
        if (o.type == "redemarrer_appli") app.relaunch() else RootShell.run("sync; svc power reboot || reboot", 15_000)
    }

    private fun update(done: (RlResult) -> Unit) {
        val updater = Updater(app)
        val found = try { updater.check() } catch (e: Updater.Failure) { return done(RlResult.refused(e.message.orEmpty())) }
        val r = found.newer ?: return done(RlResult.refused(
            if (found.published) tr("CookLog est déjà à jour (version %s).", updater.installedVersion) else tr("Aucune version n'est encore publiée : il n'y a rien à installer.")))
        done(RlResult("ok", tr("Installation de la version %s", r.version)))
        main.post {
            if (idle() != null) return@post
            remote?.notice(tr("Mise à jour demandée depuis RecipeLog : le robot va redémarrer."))
            app.machine.suspendPort { v ->
                if (!v.ok) { remote?.notice(v.message, true); return@suspendPort }
                thread("recipelog-maj") {
                    try {
                        updater.install(updater.download(r) {})
                    } catch (e: Exception) {
                        app.log.write("maj", "à distance : $e")
                        main.post { app.machine.resumePort(); remote?.notice(e.message ?: tr("Erreur"), true) }
                    }
                }
            }
        }
    }

    private companion object {
        const val SYNC_EVERY_MS = 15 * 60_000L
        /** Une demande reste au plus deux minutes à l'écran. */
        const val ASK_MS = 120_000L
    }
}
