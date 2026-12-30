package app.toque.recipes

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.toque.Prefs
import app.toque.ToqueApp
import app.toque.core.i18n.tr
import app.toque.core.machine.Snapshot
import app.toque.core.recipelog.RlClient
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlException
import app.toque.core.recipelog.RlHttps
import app.toque.core.recipelog.RlLinkState
import app.toque.core.recipelog.RlOrder
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipelog.RlResult
import app.toque.core.recipelog.RlSite
import app.toque.core.recipelog.RlState
import app.toque.core.recipelog.RlStore
import app.toque.core.recipelog.RlSync
import app.toque.core.recipelog.RlTransport
import app.toque.core.recipelog.RlUpdate
import app.toque.core.recipes.Recipe
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Liaison avec le site RecipeLog : copie hors ligne des recettes, écriture, état du robot et ordre
 * « Ouvrir sur le robot ». C'est toujours le robot qui appelle. Rien ici ne démarre le moteur ni la
 * chauffe : un ordre inconnu de cette version est refusé.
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
        if (e is RlException && e.keyCut) cut = true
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
            val key = "$status ${c?.recipe?.id} ${c?.step}"
            val now = SystemClock.elapsedRealtime()
            val every = maxOf(if (s.busy) 5_000L else 60_000L, backoff)
            // Un changement (début, pause, alerte, étape) part sans attendre, deux secondes au moins après le précédent envoi.
            val due = last == 0L || now - last >= every || (backoff == 0L && key != lastKey && now - last >= 2_000L)
            if (!due) continue
            last = now
            lastKey = key
            try {
                val program = app.launchedProgram?.takeIf { it.first == s.jobLabel }?.second
                val orders = client(gen)?.state(RlState.payload(s, c, program, System.currentTimeMillis())) ?: return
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

    /** Traite un ordre une seule fois, même reçu par les deux chemins, et répond à RecipeLog. */
    private fun handle(gen: Int, o: RlOrder, receivedAt: Long) = synchronized(orderLock) {
        val r = store.resultOf(o.id) ?: execute(o, receivedAt).also {
            store.setResult(o.id, it)
            app.log.write("recipelog", "ordre ${o.type} : ${it.key} ${it.message}")
        }
        try {
            if (gen == generation) client(gen)?.result(o.id, r)
        } catch (e: Exception) {
            app.log.write("recipelog", "réponse à l'ordre ${o.type} : ${e.message}")
        }
    }

    private fun execute(o: RlOrder, receivedAt: Long): RlResult {
        fun expired() = SystemClock.elapsedRealtime() - receivedAt >= o.expiresInMs
        if (expired()) return RlResult.EXPIRED
        if (o.type != "ouvrir") return RlResult.refused(tr("Cette version de CookLog ne sait pas faire cela à distance."))
        val local = store.get(o.recipe)
        val raw = try {
            client()?.recipe(o.recipe, local?.let { RlRecipes.version(it) })?.also { m ->
                store.put(m)
                RlRecipes.toRecipe(m)?.let { publish(listOf(it), emptyList()) }
            } ?: local
        } catch (e: Exception) {
            if (e is RlException && e.code == 404) null else local
        }
        val recipe = raw?.let { RlRecipes.toRecipe(it) } ?: return RlResult.refused(tr("Recette introuvable sur le robot."))
        var result = RlResult.refused(tr("CookLog n'est pas affiché sur le robot."))
        val done = CountDownLatch(1)
        var abandoned = false
        main.post {
            synchronized(done) {
                if (abandoned) return@post
                result = if (expired()) RlResult.EXPIRED else opener?.let { open -> open(recipe, o.multiplier)?.let { RlResult.refused(it) } ?: RlResult.OK } ?: result
                done.countDown()
            }
        }
        if (!done.await(10, TimeUnit.SECONDS)) synchronized(done) { abandoned = done.count > 0 }
        return result
    }

    private companion object {
        const val SYNC_EVERY_MS = 15 * 60_000L
    }
}
