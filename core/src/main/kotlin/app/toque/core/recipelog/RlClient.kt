package app.toque.core.recipelog

import app.toque.core.i18n.tr
import app.toque.core.json.Json
import app.toque.core.json.double
import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.SSLException

/**
 * Site RecipeLog, toujours en HTTPS. C'est le robot qui appelle le site, jamais l'inverse : rien
 * n'est ouvert sur le réseau de la maison (contrat RecipeLog / CookLog, version 1).
 */
class RlSite private constructor(val origin: String) {
    /** « noe.recipelog.cc », montré à la personne avant de relier. */
    val name: String get() = origin.removePrefix("https://")
    val base: String get() = "$origin/api/cooklog/v1"

    /** [url] mène à ce site, et pas à un autre. */
    fun owns(url: String): Boolean = url.startsWith("https://", ignoreCase = true) && parse(url)?.origin == origin

    companion object {
        private val HOST = Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")

        /** Adresse tapée (« noe.recipelog.cc », avec ou sans https:// et chemin) ; null si inutilisable ou sans HTTPS. */
        fun parse(text: String): RlSite? {
            val t = text.trim()
            val rest = when {
                t.startsWith("https://", ignoreCase = true) -> t.substring(8)
                "://" in t -> return null
                else -> t
            }
            val uri = try { URI("https://$rest") } catch (_: Exception) { return null }
            if (uri.rawUserInfo != null) return null
            val host = uri.host?.lowercase() ?: return null
            if (!HOST.matches(host)) return null
            return RlSite("https://$host" + if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}")
        }
    }
}

class RlRequest(val method: String, val url: String, val headers: Map<String, String>, val body: String?, val timeoutMs: Int)

/** [headers] : noms en minuscules. */
class RlResponse(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

fun interface RlTransport {
    @Throws(IOException::class)
    fun send(r: RlRequest): RlResponse
}

/** Vrai réseau : HTTPS vérifié par Android, aucune redirection suivie (la clé ne part jamais ailleurs). */
class RlHttps(private val agent: String, private val requireHttps: Boolean = true, private val maxBytes: Int = 8 * 1024 * 1024) : RlTransport {
    override fun send(r: RlRequest): RlResponse {
        if (requireHttps && !r.url.startsWith("https://")) throw IOException("HTTPS")
        val c = URL(r.url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = r.method
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = minOf(r.timeoutMs, 15_000)
            c.readTimeout = r.timeoutMs
            c.setRequestProperty("User-Agent", agent)
            c.setRequestProperty("Accept", "application/json")
            for ((k, v) in r.headers) c.setRequestProperty(k, v)
            if (r.body != null) {
                val bytes = r.body.toByteArray(Charsets.UTF_8)
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.doOutput = true
                // Taille fixée : l'appel n'est jamais rejoué tout seul, une création ne part pas deux fois.
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val input = if (code >= 400) c.errorStream else if (code == 204 || code == 304) null else c.inputStream
            val out = ByteArrayOutputStream()
            input?.use {
                val buf = ByteArray(8192)
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException(tr("réponse trop grande"))
                }
            }
            val headers = HashMap<String, String>()
            for ((k, v) in c.headerFields) if (k != null && v.isNotEmpty()) headers[k.lowercase()] = v.last()
            return RlResponse(code, String(out.toByteArray(), Charsets.UTF_8), headers)
        } finally {
            c.disconnect()
        }
    }
}

/** Appel refusé ou impossible. [code] : code HTTP, 0 sans réponse du site. */
class RlException(val code: Int, val error: String, message: String, val retryAfterS: Int = 0, val body: Map<String, Any?> = emptyMap()) : IOException(message) {
    /** Clé fausse ou coupée dans RecipeLog. */
    val keyCut: Boolean get() = code == 401
}

/** Demande de liaison en attente : [url] va dans le QR code, [code] s'affiche aussi en clair. */
class RlLink(val code: String, val secret: String, val url: String)

sealed class RlLinkState {
    object Waiting : RlLinkState()
    class Linked(val key: String, val robot: String) : RlLinkState()
    class Closed(val expired: Boolean) : RlLinkState()
}

class RlMe(val siteName: String, val folder: String, val rights: Set<String>)

/** [ids] : null si la liste reçue est absente ou incomplète, auquel cas rien n'est effacé. */
class RlList(val now: String, val changed: List<Pair<String, Int>>, val ids: Set<String>?)

sealed class RlUpdate {
    class Saved(val recipe: Map<String, Any?>) : RlUpdate()
    /** La recette a changé dans RecipeLog entre-temps : rien n'a été écrasé. */
    class Conflict(val server: Map<String, Any?>) : RlUpdate()
}

/** Ordre de RecipeLog. [expiresInMs] compté depuis sa réception : l'heure du robot peut être fausse. */
class RlOrder(val id: String, val type: String, val recipe: String, val multiplier: Double, val expiresInMs: Long,
    /** « lancer » : l'étape (« 1.2 »), ou le réglage hors recette. */
    val step: String = "", val machine: Map<String, Any?>? = null)

class RlClient(private val site: RlSite, private val key: String, private val transport: RlTransport) {

    // ------------------------------------------------------------------ liaison

    fun startLink(name: String, model: String, version: String): RlLink {
        val m = call("POST", "/liaison", linkedMapOf("nom" to name, "modele" to model, "version" to version), auth = false)
        val link = RlLink(m.str("code").orEmpty(), m.str("secret").orEmpty(), m.str("url").orEmpty())
        if (!CODE.matches(link.code) || !SECRET.matches(link.secret)) throw unreadable()
        if (!site.owns(link.url)) throw RlException(0, "site", tr("Le site a répondu avec l'adresse d'un autre site : liaison refusée."))
        return link
    }

    fun pollLink(link: RlLink): RlLinkState = try {
        val m = call("GET", "/liaison/${link.code}", headers = mapOf("X-Liaison" to link.secret), auth = false)
        when (m.str("etat")) {
            "attente" -> RlLinkState.Waiting
            "relie" -> {
                val k = m.str("cle").orEmpty()
                if (!KEY.matches(k)) throw unreadable()
                RlLinkState.Linked(k, m.str("robot").orEmpty())
            }
            else -> throw unreadable()
        }
    } catch (e: RlException) {
        // Le site ne connaît plus ce code (404) : c'est un code périmé, il faut recommencer.
        if (e.code != 410 && !(e.code == 404 && e.error == "inconnu")) throw e
        RlLinkState.Closed(expired = e.error != "refuse")
    }

    // ------------------------------------------------------------------ lecture

    fun me(): RlMe {
        val m = call("GET", "/moi")
        return RlMe(m["site"].obj().str("nom").orEmpty(), m["dossier"].obj().str("nom").orEmpty(),
            m["droits"].list().mapNotNull { it as? String }.toSet())
    }

    fun list(since: String): RlList {
        val m = call("GET", "/recettes" + if (since.isEmpty()) "" else "?depuis=" + URLEncoder.encode(since, "UTF-8"))
        val changed = m["recettes"].list().mapNotNull { e ->
            val id = RlRecipes.id(e.obj()) ?: return@mapNotNull null
            id to (e.obj().int("version") ?: 0)
        }
        val raw = m["ids"] as? List<*>
        val ids = raw?.mapNotNull { RlRecipes.id(mapOf("id" to it)) }?.toSet()
        val complete = ids != null && ids.size == raw.size && m.int("total") == ids.size
        return RlList(m.str("maintenant").orEmpty(), changed, if (complete) ids else null)
    }

    /** Recette complète ; null si [version] est toujours la bonne. */
    fun recipe(id: String, version: Int? = null): Map<String, Any?>? {
        val h = if (version == null) emptyMap() else mapOf("If-None-Match" to "\"$version\"")
        val r = send("GET", "/recettes/$id", null, h, auth = true, timeoutMs = TIMEOUT_MS)
        if (r.code == 304) return null
        return checked(parse(r), id)
    }

    /** Ingrédients et unités du site ; null si cette version de RecipeLog ne les donne pas encore au robot. */
    fun ingredients(): Map<String, Any?>? = try {
        call("GET", "/ingredients").takeIf { it["ingredients"] is List<*> }
    } catch (e: RlException) {
        if (e.code != 404 && e.code != 405) throw e
        null
    }

    // ------------------------------------------------------------------ écriture

    fun create(body: Map<String, Any?>): Map<String, Any?> = checked(call("POST", "/recettes", body), null)

    fun update(id: String, version: Int, body: Map<String, Any?>): RlUpdate = try {
        RlUpdate.Saved(checked(call("PUT", "/recettes/$id", body, mapOf("If-Match" to "\"$version\"")), id))
    } catch (e: RlException) {
        if (e.code != 409) throw e
        RlUpdate.Conflict(checked(e.body["serveur"].obj(), id))
    }

    private fun checked(m: Map<String, Any?>, id: String?): Map<String, Any?> {
        val got = RlRecipes.id(m)
        if (got == null || (id != null && got != id) || m.str("title").isNullOrBlank()) throw unreadable()
        return m
    }

    // ------------------------------------------------------------------ ordres et état

    fun orders(waitS: Int): List<RlOrder> =
        ordersOf(parse(send("GET", "/commandes?attente=$waitS", null, emptyMap(), auth = true, timeoutMs = waitS * 1000 + 15_000)))

    fun result(order: String, r: RlResult) {
        val m = linkedMapOf<String, Any?>("resultat" to r.key)
        if (r.message.isNotEmpty()) m["message"] = r.message
        call("POST", "/commandes/$order/resultat", m)
    }

    /** Envoie l'état ; la réponse peut porter des ordres en attente. */
    fun state(body: Map<String, Any?>): List<RlOrder> = ordersOf(call("POST", "/etat", body))

    /** Évènement de cuisson, que RecipeLog peut transmettre au téléphone. */
    fun event(body: Map<String, Any?>) { send("POST", "/evenements", body, emptyMap(), auth = true, timeoutMs = TIMEOUT_MS) }

    private fun ordersOf(m: Map<String, Any?>): List<RlOrder> = m["commandes"].list().mapNotNull { e ->
        val o = e.obj()
        val id = o.str("id")?.takeIf { ORDER.matches(it) } ?: return@mapNotNull null
        // Sans délai lisible, l'ordre est considéré comme expiré : il n'est jamais exécuté.
        val left = o.double("expireDansS") ?: 0.0
        RlOrder(id, o.str("type").orEmpty(), RlRecipes.id(mapOf("id" to o["recette"])).orEmpty(), o.double("multiplier") ?: 1.0,
            (left.coerceIn(0.0, 3600.0) * 1000).toLong(), o.str("etape").orEmpty(), (o["machine"] as? Map<*, *>)?.obj())
    }

    // ------------------------------------------------------------------ appels

    private fun call(method: String, path: String, body: Map<String, Any?>? = null, headers: Map<String, String> = emptyMap(), auth: Boolean = true) =
        parse(send(method, path, body, headers, auth, TIMEOUT_MS))

    private fun send(method: String, path: String, body: Map<String, Any?>?, headers: Map<String, String>, auth: Boolean, timeoutMs: Int): RlResponse {
        val h = LinkedHashMap(headers)
        if (auth) {
            if (!KEY.matches(key)) throw RlException(401, "cle", tr("Le robot n'est pas relié à RecipeLog."))
            h["Authorization"] = "Bearer $key"
        }
        val r = try {
            transport.send(RlRequest(method, site.base + path, h, body?.let { Json.write(it) }, timeoutMs))
        } catch (e: SSLException) {
            throw RlException(0, "certificat", tr("Connexion sécurisée refusée : vérifiez l'adresse et l'heure du robot."))
        } catch (e: IOException) {
            throw RlException(0, "reseau", tr("%s ne répond pas : vérifiez le Wi-Fi.", site.name))
        }
        if (r.code in 300..399 && r.code != 304) throw RlException(r.code, "redirection", tr("Le site renvoie vers une autre adresse : appel refusé."))
        if (r.code >= 400) {
            val m = try { Json.parse(r.body).obj() } catch (_: Exception) { emptyMap() }
            val error = m.str("erreur").orEmpty()
            val message = when {
                r.code == 401 -> tr("La clé du robot a été coupée dans RecipeLog. Reliez-le de nouveau.")
                r.code == 403 && error == "module" -> tr("Le module CookLog est éteint dans RecipeLog.")
                r.code == 403 && error == "lecture_seule" -> tr("RecipeLog est en lecture seule pour le moment : rien ne peut y être enregistré.")
                r.code == 403 -> tr("Ce robot n'a pas ce droit dans RecipeLog : %s.", m.str("droit") ?: "?")
                r.code == 413 -> tr("Recette trop longue pour RecipeLog.")
                r.code == 503 -> tr("RecipeLog est en maintenance pour le moment.")
                r.code == 429 -> tr("Trop de demandes : nouvel essai un peu plus tard.")
                else -> m.str("message")?.take(200)?.ifBlank { null } ?: tr("réponse %d du serveur", r.code)
            }
            throw RlException(r.code, error, message, r.headers["retry-after"]?.trim()?.toIntOrNull()?.coerceIn(1, 3600) ?: 0, m)
        }
        return r
    }

    private fun parse(r: RlResponse): Map<String, Any?> {
        if (r.code == 204) return emptyMap()
        val v = try { Json.parse(r.body) } catch (_: Exception) { throw unreadable() }
        return (v as? Map<*, *>)?.obj() ?: throw unreadable()
    }

    private fun unreadable() = RlException(0, "illisible", tr("Réponse illisible : est-ce bien l'adresse d'un site RecipeLog ?"))

    companion object {
        const val TIMEOUT_MS = 20_000
        private val KEY = Regex("clk_[A-Za-z0-9_-]{20,100}")
        private val CODE = Regex("[A-Za-z0-9]{4,20}")
        private val SECRET = Regex("[A-Za-z0-9_-]{16,128}")
        private val ORDER = Regex("[A-Za-z0-9_-]{1,80}")
    }
}

/** Réponse à un ordre. */
class RlResult(val key: String, val message: String = "") {
    companion object {
        val OK = RlResult("ok")
        fun refused(why: String) = RlResult("refuse", why)
        val EXPIRED = RlResult("expire")
    }
}
