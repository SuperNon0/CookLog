package app.toque.core.recipelog

import app.toque.core.i18n.tr
import app.toque.core.json.Json
import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.recipes.Recipe
import java.io.File

/**
 * Copie des recettes RecipeLog gardée sur le robot, telles que reçues, plus les brouillons pas
 * encore envoyés et les ordres déjà traités. Tout marche sans Internet à partir d'ici.
 */
class RlStore(private val dir: File) {
    private val recipes = File(dir, "recettes")
    private val drafts = File(dir, "brouillons")
    private val stateFile = File(dir, "etat.json")
    private val ingredientFile = File(dir, "ingredients.json")

    /** Site d'où vient la copie. */
    var site = ""; private set
    /** Date de RecipeLog à la dernière synchronisation réussie. */
    var since = ""; private set
    private var format = 0
    private val handled = LinkedHashMap<String, RlResult>()

    init {
        val m = read(stateFile).orEmpty()
        site = m.str("site").orEmpty()
        since = m.str("depuis").orEmpty()
        format = m.int("format") ?: 0
        for (e in m["ordres"].list()) e.obj().let { o -> o.str("id")?.let { handled[it] = RlResult(o.str("resultat").orEmpty(), o.str("message").orEmpty()) } }
    }

    /** Faux après une mise à jour qui change la conversion : tout le catalogue est à refaire. */
    val converted: Boolean get() = format == FORMAT

    /**
     * Prépare la copie pour ce site : celle d'un autre site est effacée (ses identifiants ne valent rien ici).
     * Les brouillons restent. Ceux d'une recette existante deviennent des recettes nouvelles : envoyés
     * avec leur ancien identifiant, ils pourraient écraser une autre recette du nouveau site.
     */
    @Synchronized
    fun useSite(origin: String) {
        if (site == origin) return
        recipes.deleteRecursively()
        ingredientFile.delete()
        for (d in drafts()) if (d.id != null) {
            putDraft(d.copy(key = "", id = null, version = 0))
            removeDraft(d.key)
        }
        handled.clear()
        site = origin
        since = ""
        save()
    }

    @Synchronized
    fun synced(now: String) {
        since = now
        format = FORMAT
        save()
    }

    private fun save() = write(stateFile, linkedMapOf("site" to site, "depuis" to since, "format" to format,
        "ordres" to handled.map { linkedMapOf("id" to it.key, "resultat" to it.value.key, "message" to it.value.message) }))

    // ------------------------------------------------------------------ recettes

    @Synchronized
    fun ids(): Set<String> = names(recipes)

    @Synchronized
    fun get(id: String): Map<String, Any?>? = read(File(recipes, "$id.json"))

    @Synchronized
    fun put(m: Map<String, Any?>) { RlRecipes.id(m)?.let { write(File(recipes, "$it.json"), m) } }

    @Synchronized
    fun remove(id: String) { File(recipes, "$id.json").delete() }

    /** Ingrédients et unités donnés par le site à la dernière synchro, tels que reçus. */
    var ingredients: Map<String, Any?>
        @Synchronized get() = read(ingredientFile).orEmpty()
        @Synchronized set(v) { write(ingredientFile, v) }

    // ------------------------------------------------------------------ brouillons

    @Synchronized
    fun drafts(): List<RlDraft> = names(drafts).sorted().mapNotNull { draft(it) }

    /** Brouillon gardé, avec la version de RecipeLog dont il est parti. */
    @Synchronized
    fun draft(key: String): RlDraft? {
        val m = read(File(drafts, "$key.json")) ?: return null
        val saved = m["recette"].obj()
        // Les pesées du brouillon visent ses propres lignes d'ingrédients, plus celles de la recette reçue.
        return RlRecipes.draft(saved).copy(key = key, id = m.str("id")?.ifEmpty { null }, version = m.int("version") ?: 0)
    }

    @Synchronized
    fun putDraft(d: RlDraft): RlDraft {
        val key = d.key.ifEmpty { d.id ?: generateSequence(1) { it + 1 }.map { "nouveau-$it" }.first { !File(drafts, "$it.json").exists() } }
        write(File(drafts, "$key.json"), linkedMapOf("id" to d.id.orEmpty(), "version" to d.version, "recette" to RlRecipes.body(d)))
        return d.copy(key = key)
    }

    @Synchronized
    fun removeDraft(key: String) { if (key.isNotEmpty()) File(drafts, "$key.json").delete() }

    // ------------------------------------------------------------------ ordres

    /** Réponse déjà donnée à cet ordre : il peut arriver deux fois, il n'est exécuté qu'une. */
    @Synchronized
    fun resultOf(order: String): RlResult? = handled[order]

    @Synchronized
    fun setResult(order: String, r: RlResult) {
        handled[order] = r
        while (handled.size > 200) handled.remove(handled.keys.first())
        save()
    }

    // ------------------------------------------------------------------ fichiers

    private fun names(d: File): Set<String> =
        d.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty().map { it.name.removeSuffix(".json") }.toSet()

    private fun read(f: File): Map<String, Any?>? = try {
        if (f.isFile) Json.parse(f.readText()).obj() else null
    } catch (_: Exception) {
        null
    }

    /** Écrit à côté puis remplace : une coupure de courant ne laisse pas de fichier à moitié écrit. */
    private fun write(f: File, m: Map<String, Any?>) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(Json.write(m))
        if (!tmp.renameTo(f)) { tmp.copyTo(f, true); tmp.delete() }
    }

    private companion object {
        const val FORMAT = 1
    }
}

class RlSyncResult(val updated: Int, val removed: Int, val total: Int, val warning: String = "")

/** Met la copie du robot au niveau de RecipeLog. */
class RlSync(
    private val client: RlClient,
    private val store: RlStore,
    /** Recettes RecipeLog présentes dans le catalogue de l'appli (identifiants de RecipeLog). */
    private val known: () -> Set<String>,
    /** Range dans le catalogue de l'appli : recettes à ajouter ou remplacer, identifiants RecipeLog à retirer. */
    private val publish: (List<Recipe>, List<String>) -> Unit,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    fun run(): RlSyncResult {
        // Reprise : reçu lors d'une synchro coupée, ou à reconvertir après une mise à jour de l'appli.
        val catalogue = if (store.converted) known() else emptySet()
        val fresh = LinkedHashSet<String>((store.ids() - catalogue))
        val removed = ArrayList<String>()
        var updated = 0
        var warning = ""
        try {
            // Relevé avant l'appel : une recette créée pendant la synchro n'est pas prise pour une recette retirée.
            val local = store.ids()
            val list = patient { client.list(store.since) }
            val changed = list.changed.filter { (id, v) -> (list.ids == null || id in list.ids) && store.get(id)?.let { RlRecipes.version(it) } != v }.map { it.first }
            for (id in LinkedHashSet(changed + (list.ids.orEmpty() - local))) {
                try {
                    val m = patient { client.recipe(id) } ?: continue
                    store.put(m)
                    fresh += id
                    updated++
                } catch (e: RlException) {
                    // Sortie du dossier entre la liste et la lecture : la prochaine synchro réglera la question.
                    if (e.code != 404) throw e
                }
            }
            when {
                list.ids == null -> warning = tr("Liste reçue incomplète : aucune recette effacée du robot.")
                list.ids.isEmpty() && local.isNotEmpty() -> warning = tr("RecipeLog a envoyé une liste vide : aucune recette effacée du robot.")
                else -> for (id in local - list.ids) {
                    store.remove(id)
                    fresh -= id
                    removed += id
                }
            }
            if (warning.isEmpty()) removed += known().filter { it !in store.ids() && it !in removed }
        } finally {
            val recipes = fresh.mapNotNull { id -> store.get(id)?.let { RlRecipes.toRecipe(it) } }
            if (recipes.isNotEmpty() || removed.isNotEmpty()) publish(recipes, removed)
        }
        // Seulement après une synchro complète : sinon la suivante redemande tout depuis la même date.
        store.synced(patientNow)
        return RlSyncResult(updated, removed.size, store.ids().size, warning)
    }

    private var patientNow = ""

    /** 120 appels par minute au plus : au-delà, le site dit combien attendre. */
    private fun <T> patient(call: () -> T): T {
        repeat(3) {
            try {
                return call().also { r -> if (r is RlList) patientNow = r.now }
            } catch (e: RlException) {
                if (e.code != 429) throw e
                sleep(e.retryAfterS.coerceIn(1, 90) * 1000L)
            }
        }
        return call()
    }
}
