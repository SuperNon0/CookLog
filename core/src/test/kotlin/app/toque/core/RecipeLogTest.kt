package app.toque.core

import app.toque.core.json.Json
import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobState
import app.toque.core.machine.LinkState
import app.toque.core.machine.Snapshot
import app.toque.core.machine.TemperatureTable
import app.toque.core.recipelog.RlAlert
import app.toque.core.recipelog.RlAlertQueue
import app.toque.core.recipelog.RlClient
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlException
import app.toque.core.recipelog.RlHttps
import app.toque.core.recipelog.RlLinkState
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipelog.RlRequest
import app.toque.core.recipelog.RlResponse
import app.toque.core.recipelog.RlResult
import app.toque.core.recipelog.RlSection
import app.toque.core.recipelog.RlSite
import app.toque.core.recipelog.RlState
import app.toque.core.recipelog.RlStep
import app.toque.core.recipelog.RlStore
import app.toque.core.recipelog.RlSync
import app.toque.core.recipelog.RlUpdate
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeCodec
import app.toque.core.recipes.Scaling
import app.toque.core.recipes.StepProgram
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress

/** Contrat RecipeLog / CookLog, version 1 : tout ce qui se vérifie sans le site ni le robot. */
class RecipeLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private val site = RlSite.parse("noe.example.cc")!!
    private val key = "clk_" + "a".repeat(43)
    private val sent = ArrayList<RlRequest>()
    private var answer: (RlRequest) -> RlResponse = { RlResponse(404, "{}") }
    private val client = RlClient(site, key) { sent += it; answer(it) }

    @Before fun smart() { TemperatureTable.current = TemperatureTable.SMART }
    @After fun reset() { TemperatureTable.current = TemperatureTable.CONNECT }

    /** Exemple du contrat (§8), avec `preheat` toujours envoyé. */
    private val rice = """{"id":812,"version":7,"updated":"2026-12-29T14:02:11.000Z","title":"Riz au lait vanille","author":"Noë","category":"Desserts","tags":["CookLog"],
      "servings":4,"yield":{"count":4,"label":"parts"},"totalMassG":1000,"multiplier":2,"prepMinutes":5,"totalMinutes":49,"hasImage":false,"notes":"Riz rond uniquement.","source":null,
      "ingredients":["800 g Lait entier","120 g Riz rond","80 g Sucre","1 gousse Vanille"],
      "ingredientsDetail":[{"name":"Lait entier","qty":800,"unit":"g","group":""},{"name":"Riz rond","qty":120,"unit":"g","group":""},{"name":"Sucre","qty":80,"unit":"g","group":""},{"name":"Vanille","qty":1,"unit":"gousse","group":""}],
      "sections":[{"name":"Cuisson","steps":[
        {"text":"Verser le lait dans le bol.","weigh":{"label":"Lait entier","grams":800,"ingredient":0}},
        {"text":"Chauffer.","machine":{"program":"manuel","seconds":480,"speed":1,"tempC":90,"reverse":true,"accessory":"blade","pulses":0,"preheat":false}},
        {"text":"Ajouter le riz.","weigh":{"label":"Riz rond","grams":120,"ingredient":1}},
        {"text":"Cuire doucement.","machine":{"program":"mijoter","seconds":2100,"speed":0,"tempC":90,"reverse":false,"accessory":"blade","pulses":0,"preheat":false}}]},
       {"name":"Finition","steps":[{"text":"Verser en ramequins."},{"text":"Laisser refroidir.","timer":{"seconds":3600}}]}]}"""
    private val riceMap get() = Json.parse(rice).obj()

    private fun recipe(id: Int, version: Int = 1, title: String = "Recette $id") = """{"id":$id,"version":$version,"title":"$title","sections":[]}"""
    private fun list(ids: List<Int>, changed: List<Pair<Int, Int>>, total: Int? = ids.size, now: String = "2026-12-29T15:40:00.000Z") =
        """{"maintenant":"$now","recettes":[${changed.joinToString(",") { """{"id":${it.first},"version":${it.second}}""" }}],"ids":[${ids.joinToString(",")}]""" +
            (if (total == null) "" else ""","total":$total""") + "}"

    // ---- adresse

    @Test fun addressIsHttpsOnlyAndBoundToOneSite() {
        assertEquals("https://noe.recipelog.cc", RlSite.parse(" Noe.RecipeLog.cc ")!!.origin)
        assertEquals("https://noe.recipelog.cc", RlSite.parse("https://noe.recipelog.cc:443/cooklog?x=1")!!.origin)
        assertEquals("https://noe.recipelog.cc:8443", RlSite.parse("noe.recipelog.cc:8443")!!.origin)
        for (bad in listOf("", "http://noe.recipelog.cc", "robot", "ftp://a.b", "a b.cc", "moi@noe.recipelog.cc", "https://x:y@noe.recipelog.cc", "é.cc/")) assertNull(bad, RlSite.parse(bad))
        assertTrue(site.owns("https://noe.example.cc/cooklog/relier?code=K7"))
        for (bad in listOf("http://noe.example.cc/x", "https://noe.example.cc.evil.cc/x", "https://noe.example.cc@evil.cc/", "https://evil.cc/noe.example.cc", "https://noe.example.cc:8443/x", "noe.example.cc")) assertFalse(bad, site.owns(bad))
    }

    // ---- liaison

    private val secret = "s".repeat(32)
    private fun linkAnswer(url: String) = RlResponse(201, """{"code":"K7M4Q9TX","secret":"$secret","url":"$url","expire":"x"}""")

    @Test fun linkingNeverSendsAKeyAndStaysOnTheSite() {
        answer = { linkAnswer("https://noe.example.cc/cooklog/relier?code=K7M4Q9TX") }
        val link = client.startLink("Monsieur Cuisine", "SKMS", "1.6.0")
        answer = { RlResponse(202, """{"etat":"attente"}""") }
        assertTrue(client.pollLink(link) is RlLinkState.Waiting)
        assertEquals("https://noe.example.cc/api/cooklog/v1/liaison/K7M4Q9TX", sent.last().url)
        assertEquals(secret, sent.last().headers["X-Liaison"])
        assertTrue(sent.none { "Authorization" in it.headers })
        answer = { RlResponse(200, """{"etat":"relie","cle":"$key","robot":"rbt_12"}""") }
        assertEquals(key, (client.pollLink(link) as RlLinkState.Linked).key)
        answer = { RlResponse(410, """{"erreur":"refuse"}""") }
        assertFalse((client.pollLink(link) as RlLinkState.Closed).expired)
        answer = { RlResponse(410, """{"erreur":"expire"}""") }
        assertTrue((client.pollLink(link) as RlLinkState.Closed).expired)
        answer = { RlResponse(404, """{"erreur":"inconnu"}""") }
        assertTrue((client.pollLink(link) as RlLinkState.Closed).expired)

        answer = { linkAnswer("https://evil.cc/relier") }
        try { client.startLink("a", "b", "c"); fail() } catch (e: RlException) { assertEquals("site", e.error) }
        answer = { RlResponse(200, """{"etat":"relie","cle":"clk_court"}""") }
        try { client.pollLink(link); fail() } catch (e: RlException) { assertEquals("illisible", e.error) }
    }

    @Test fun errorsAreTold() {
        fun error(code: Int, body: String, headers: Map<String, String> = emptyMap()): RlException {
            answer = { RlResponse(code, body, headers) }
            try { client.me() } catch (e: RlException) { return e }
            throw AssertionError("pas d'erreur")
        }
        assertTrue(error(401, "").keyCut)
        assertEquals("module", error(403, """{"erreur":"module"}""").error)
        assertTrue(error(403, """{"erreur":"droit","droit":"ecrire"}""").message!!.contains("ecrire"))
        assertEquals(30, error(429, "{}", mapOf("retry-after" to "30")).retryAfterS)
        assertFalse(error(403, """{"erreur":"lecture_seule"}""").message!!.contains("?"))
        assertTrue(error(413, "").message!!.contains("trop longue"))
        error(503, "<html>", mapOf("retry-after" to "120")).let { assertEquals(120, it.retryAfterS); assertTrue(it.message!!.contains("maintenance")) }
        assertEquals("redirection", error(302, "", mapOf("location" to "https://evil.cc")).error)
        assertEquals("illisible", error(200, "<html>").error)
        answer = { throw java.net.ConnectException() }
        try { client.me(); fail() } catch (e: RlException) { assertEquals(0, e.code) }
        answer = { RlResponse(200, """{"site":{"nom":"RecipeLog de Noë"},"droits":["lire","etat"],"dossier":{"nom":"CookLog"}}""") }
        assertEquals(setOf("lire", "etat"), client.me().rights)
        assertEquals("Bearer $key", sent.last().headers["Authorization"])
    }

    /** Vrai appel réseau : en-têtes, corps, 304 sans corps, et redirection jamais suivie. */
    @Test fun transportNeverFollowsRedirects() {
        val hits = ArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            hits += x.requestMethod + " " + x.requestURI + " " + String(x.requestBody.readBytes()) + " " + x.requestHeaders.getFirst("If-Match")
            when (x.requestURI.path) {
                "/loin" -> { x.responseHeaders.add("Location", "/ailleurs"); x.sendResponseHeaders(302, -1) }
                "/idem" -> x.sendResponseHeaders(304, -1)
                "/conflit" -> { val b = "{\"erreur\":\"conflit\"}".toByteArray(); x.sendResponseHeaders(409, b.size.toLong()); x.responseBody.write(b) }
                else -> { val b = "{\"é\":1}".toByteArray(); x.responseHeaders.add("ETag", "\"7\""); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.write(b) }
            }
            x.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val http = RlHttps("CookLog", requireHttps = false)
            fun go(method: String, path: String, body: String? = null) = http.send(RlRequest(method, base + path, mapOf("If-Match" to "\"3\""), body, 5000))
            assertEquals(302, go("GET", "/loin").code)
            assertTrue(hits.none { "ailleurs" in it })
            assertEquals(304, go("GET", "/idem").code)
            val put = go("PUT", "/conflit", "{\"a\":\"é\"}")
            assertEquals(409, put.code)
            assertEquals("{\"erreur\":\"conflit\"}", put.body)
            assertEquals("PUT /conflit {\"a\":\"é\"} \"3\"", hits.last())
            val ok = go("GET", "/")
            assertEquals("{\"é\":1}", ok.body)
            assertEquals("\"7\"", ok.headers["etag"])
            try { RlHttps("CookLog").send(RlRequest("GET", base, emptyMap(), null, 1000)); fail() } catch (_: java.io.IOException) {}
        } finally {
            server.stop(0)
        }
    }

    // ---- conversion

    @Test fun recipeKeepsPartsAndStepNumbers() {
        val r = RlRecipes.toRecipe(riceMap)!!
        assertEquals("rl-812", r.id)
        assertEquals("812", RlRecipes.siteId(r.id))
        assertEquals(listOf("1.1", "1.2", "1.3", "1.4", "2.1", "2.2"), r.steps.map { it.ref })
        assertEquals(listOf(true, false, false, false, true, false), r.steps.indices.map { r.startsPart(it) })
        assertEquals("Finition", r.steps[4].part)
        assertEquals(2.0, r.multiplier, 1e-9)
        assertEquals(StepProgram.SLOW_COOK, r.steps[3].machine!!.program)
        assertTrue(r.steps.all { it.machine?.valid != false })
        assertEquals("800", r.allIngredients[0].qty)
        assertEquals(1000, Scaling.totalGrams(r))
        // Même chose une fois rangée dans le catalogue, et à ×2.
        assertEquals(r, RecipeCodec.decode(RecipeCodec.encode(r)))
        assertEquals("2.2", Scaling.scale(r, 2.0).steps.last().ref)
        assertEquals(1600, Scaling.scale(r, 2.0).steps[0].weigh!!.grams)
    }

    @Test fun unknownProgramIsShownAndSentBackUntouched() {
        val m = Json.parse("""{"id":1,"version":1,"title":"T","sections":[{"name":"","steps":[{"text":"Râper","machine":{"program":"raper","seconds":9,"x":1}}]}]}""").obj()
        val s = RlRecipes.toRecipe(m)!!.steps.single()
        assertNull(s.machine)
        assertTrue(s.text.contains("raper"))
        assertEquals(m["sections"], RlRecipes.body(RlRecipes.draft(m))["sections"])
        assertNull(RlRecipes.toRecipe(mapOf("id" to "../x", "title" to "T")))
    }

    @Test fun editingKeepsWhatDidNotChange() {
        val d = RlRecipes.draft(riceMap)
        val same = RlRecipes.body(d)
        assertEquals(riceMap["ingredients"], same["ingredients"])
        assertEquals(riceMap["ingredientsDetail"], same["ingredientsDetail"])
        assertEquals(Json.write(riceMap["sections"]), Json.write(same["sections"]))
        // Ni l'identifiant, ni ce que le formulaire ne montre pas.
        assertEquals(setOf("title", "category", "servings", "ingredients", "ingredientsDetail", "sections"), same.keys)

        // Une ligne ajoutée en tête, une changée : les pesées suivent leur ingrédient.
        val e = d.copy(ingredients = listOf("2 pincées sel", "800 g Lait entier", "150 g Riz rond", "80 g Sucre", "Vanille"))
        val b = RlRecipes.body(e)
        val steps = b["sections"].list()[0].obj()["steps"].list().map { it.obj() }
        assertEquals(1, steps[0]["weigh"].obj().int("ingredient"))
        assertNull(steps[2]["weigh"].obj()["ingredient"])
        val detail = b["ingredientsDetail"].list().map { it.obj() }
        assertEquals("Riz rond", detail[2].str("name"))
        assertEquals(150, detail[2].int("qty"))
        assertEquals("Vanille", detail[4].str("name"))
        assertNull(detail[4]["qty"])

        // Le brouillon gardé sur le robot dit la même chose une fois relu, plusieurs fois de suite.
        val store = RlStore(tmp.newFolder())
        val kept = store.putDraft(e)
        assertEquals("812", kept.key)
        assertEquals(Json.write(b), Json.write(RlRecipes.body(store.draft("812")!!)))
        store.putDraft(store.draft("812")!!)
        assertEquals(Json.write(b), Json.write(RlRecipes.body(store.draft("812")!!)))
        assertEquals(7, store.draft("812")!!.version)
        val n1 = store.putDraft(e.copy(key = "", id = null, version = 0))
        assertEquals("nouveau-1", n1.key)
        assertNull(store.draft("nouveau-1")!!.id)
        assertEquals(2, store.drafts().size)
        store.removeDraft("812")
        assertEquals(1, store.drafts().size)
    }

    @Test fun onlyTheFormCountsAsAConflict() {
        val photo = Json.parse(rice.replace("\"version\":7", "\"version\":8").replace("\"hasImage\":false", "\"hasImage\":true").replace("uniquement", "seulement")).obj()
        assertTrue(RlRecipes.sameForm(riceMap, photo))
        assertFalse(RlRecipes.sameForm(riceMap, Json.parse(rice.replace("\"seconds\":480", "\"seconds\":500")).obj()))
        assertFalse(RlRecipes.sameForm(riceMap, Json.parse(rice.replace("120 g Riz rond", "130 g Riz rond")).obj()))
    }

    @Test fun draftProblems() {
        val d = RlRecipes.draft(riceMap)
        assertEquals(emptyList<Any>(), d.problems())
        val bad = d.copy(title = " ", sections = listOf(RlSection("", listOf(
            RlStep("a", machine = d.sections[0].steps[1].machine!!.copy(speed = 8)), RlStep("b", weigh = app.toque.core.recipes.Weigh("x", 6000)), RlStep()))))
        assertEquals(listOf("", "1.1", "1.2", "1.3"), bad.problems().map { it.first })
    }

    // ---- synchronisation

    private inner class Robot {
        val store = RlStore(tmp.newFolder()).apply { useSite(this@RecipeLogTest.site.origin) }
        val catalogue = LinkedHashMap<String, Recipe>()
        var slept = 0L
        val sync = RlSync(client, store, { catalogue.keys.mapNotNull { RlRecipes.siteId(it) }.toSet() },
            { up, gone -> up.forEach { catalogue[it.id] = it }; gone.forEach { catalogue.remove(RlRecipes.appId(it)) } }, { slept += it })

        fun serve(list: String, vararg recipes: String) {
            val byId = recipes.associateBy { Json.parse(it).obj().str("id") }
            answer = { r ->
                val path = r.url.substringAfter("/v1").substringBefore('?')
                if (path == "/recettes") RlResponse(200, list) else byId[path.substringAfterLast('/')]?.let { RlResponse(200, it) } ?: RlResponse(404, "{}")
            }
        }
    }

    @Test fun syncCopiesUpdatesAndRemoves() {
        val r = Robot()
        r.serve(list(listOf(1, 2, 3), listOf(1 to 1, 2 to 1, 3 to 1)), recipe(1), recipe(2), recipe(3))
        val first = r.sync.run()
        assertEquals(3, first.updated)
        assertEquals(setOf("rl-1", "rl-2", "rl-3"), r.catalogue.keys)
        assertFalse("depuis" in sent.first { "/recettes" in it.url }.url)

        sent.clear()
        r.serve(list(listOf(1, 3), listOf(3 to 2), now = "B"), recipe(3, 2, "Neuve"))
        val second = r.sync.run()
        assertEquals("https://noe.example.cc/api/cooklog/v1/recettes?depuis=2026-12-29T15%3A40%3A00.000Z", sent[0].url)
        assertEquals(2, sent.size)
        assertEquals(1, second.removed)
        assertEquals("Neuve", r.catalogue["rl-3"]!!.title)
        assertEquals(setOf("rl-1", "rl-3"), r.catalogue.keys)
        assertEquals("B", r.store.since)
        // Une recette absente du robot est redemandée, même si elle n'a pas changé.
        r.serve(list(listOf(1, 3, 9), emptyList()), recipe(9))
        r.sync.run()
        assertTrue("rl-9" in r.catalogue)
    }

    @Test fun nothingIsErasedWhenInDoubt() {
        val r = Robot()
        r.serve(list(listOf(1, 2), listOf(1 to 1, 2 to 1)), recipe(1), recipe(2))
        r.sync.run()
        val doubtful = listOf(list(emptyList(), emptyList()), list(listOf(1), emptyList(), total = 2), list(listOf(1), emptyList(), total = null),
            """{"maintenant":"x","recettes":[]}""", """{"maintenant":"x","recettes":[],"ids":[1,"../2"],"total":2}""")
        for (l in doubtful) {
            r.serve(l)
            val res = r.sync.run()
            assertEquals(l, 2, res.total)
            assertTrue(l, res.warning.isNotEmpty())
            assertEquals(l, 2, r.catalogue.size)
        }
        val since = r.store.since
        for (a in listOf(RlResponse(401, "{}"), RlResponse(403, """{"erreur":"module"}"""), RlResponse(500, ""), RlResponse(200, "{\"ids\":[1"), RlResponse(302, ""))) {
            answer = { a }
            try { r.sync.run(); fail() } catch (_: RlException) {}
            assertEquals(2, r.catalogue.size)
            assertEquals(2, r.store.ids().size)
            assertEquals(since, r.store.since)
        }
    }

    @Test fun interruptedSyncResumes() {
        val r = Robot()
        val full = list(listOf(1, 2, 3), listOf(1 to 1, 2 to 1, 3 to 1))
        r.serve(full, recipe(1), recipe(2), recipe(3))
        val ok = answer
        answer = { if (it.url.endsWith("/3")) throw java.net.SocketTimeoutException() else ok(it) }
        try { r.sync.run(); fail() } catch (_: RlException) {}
        // Ce qui est arrivé est déjà visible ; la date n'avance pas.
        assertEquals(2, r.catalogue.size)
        assertEquals("", r.store.since)
        r.catalogue.remove("rl-2")
        answer = ok
        assertEquals(1, r.sync.run().updated)
        assertEquals(3, r.catalogue.size)
    }

    @Test fun syncWaitsWhenAskedTo() {
        val r = Robot()
        r.serve(list(listOf(1), listOf(1 to 1)), recipe(1))
        val ok = answer
        var refused = 0
        answer = { if (it.url.endsWith("/1") && refused++ < 1) RlResponse(429, "{}", mapOf("retry-after" to "7")) else ok(it) }
        assertEquals(1, r.sync.run().updated)
        assertEquals(7_000L, r.slept)
        assertEquals("2026-12-29T15:40:00.000Z", r.store.since)
    }

    @Test fun anotherSiteStartsFromScratch() {
        val dir = tmp.newFolder()
        val s = RlStore(dir)
        s.useSite("https://a.cc")
        s.put(riceMap)
        s.synced("d")
        s.setResult("cmd_1", RlResult.OK)
        s.useSite("https://a.cc")
        assertEquals(setOf("812"), RlStore(dir).ids())
        assertEquals("d", RlStore(dir).since)
        assertEquals("ok", RlStore(dir).resultOf("cmd_1")!!.key)
        s.useSite("https://b.cc")
        assertEquals(emptySet<String>(), RlStore(dir).ids())
        assertEquals("", RlStore(dir).since)
        assertNull(RlStore(dir).resultOf("cmd_1"))
    }

    @Test fun draftsSurviveANewAddress() {
        val dir = tmp.newFolder()
        val s = RlStore(dir)
        // Écrit avant toute liaison.
        s.putDraft(RlDraft(title = "Soupe", ingredients = listOf("400 g carottes")))
        s.useSite("https://a.cc")
        s.putDraft(RlRecipes.draft(riceMap).copy(title = "Riz au lait de mamie"))
        s.useSite("https://b.cc")
        val left = RlStore(dir).drafts()
        assertEquals(setOf("Soupe", "Riz au lait de mamie"), left.map { it.title }.toSet())
        assertTrue("aucun ne peut écraser une recette du nouveau site", left.all { it.id == null && it.version == 0 })
        assertEquals(RlRecipes.draft(riceMap).sections.map { it.steps.size }, left.first { it.title != "Soupe" }.sections.map { it.steps.size })
    }

    // ---- alertes

    @Test fun alertsRetryThenGiveUp() {
        var clock = 1_000L
        var wall = 1_798_655_000_000L
        var kept: Map<String, Any?>? = null
        var n = 0
        fun queue() = RlAlertQueue({ clock }, { wall }, { "id${n++}" }) { m -> kept = m?.let { Json.parse(Json.write(it)).obj() } }
        val q = queue()
        q.add(RlAlert.Type.DONE, linkedMapOf("plat" to "Risotto", "detail" to "x".repeat(400), "recette" to null))
        val a = q.due()!!
        clock += 3_000
        val b = a.body(clock)
        assertEquals("fin", b["type"]); assertEquals(300, (b["detail"] as String).length); assertFalse("recette" in b); assertEquals(3L, b["ilYaS"])
        assertTrue(b["quand"].toString(), Regex("2026-12-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ").matches(b["quand"] as String))
        // Envoi au faux site : adresse, clé et réponse.
        answer = { RlResponse(204, "") }
        client.event(b)
        assertEquals("POST", sent.last().method); assertTrue(sent.last().url.endsWith("/v1/evenements")); assertTrue(sent.last().headers["Authorization"]!!.startsWith("Bearer clk_"))
        // Pas de réponse : 10 s, 1 min, 5 min, avec le même identifiant.
        for (wait in listOf(10_000L, 60_000L, 300_000L, 300_000L)) {
            assertFalse(q.result(a, 0)); assertNull(q.due()); assertEquals(wait, q.waitMs()); clock += wait; assertEquals("id0", q.due()!!.id)
        }
        clock += RlAlertQueue.KEEP_MS; assertNull("trop vieux", q.due()); assertNull(q.waitMs())
        // RecipeLog pas encore à jour, ou clé coupée : pas de nouvel essai.
        for (code in listOf(204, 400, 401, 403, 404, 413)) { q.add(RlAlert.Type.DONE, emptyMap()); assertTrue(q.result(q.due()!!, code)); assertNull(q.waitMs()) }
        answer = { RlResponse(404, "{}") }
        assertEquals(404, try { client.event(b); 0 } catch (e: RlException) { e.code })
        // Minuteurs dans la même minute : un seul.
        q.add(RlAlert.Type.TIMER, mapOf("nom" to "Riz")); q.add(RlAlert.Type.TIMER, mapOf("nom" to "Œufs"))
        assertTrue(q.result(q.due()!!, 204)); assertNull(q.due()); assertNull("rien à garder", kept)
        // Arrêt de sécurité : gardé après un redémarrage, sans durée inventée.
        q.add(RlAlert.Type.STOPPED, mapOf("raison" to "Moteur bloqué")); assertFalse(q.result(q.due()!!, 503))
        clock = 5; wall += 3_600_000
        val again = queue().apply { load(kept!!) }
        val stop = again.due()!!
        assertEquals("Moteur bloqué", stop.body(clock)["raison"]); assertFalse("ilYaS" in stop.body(clock)); assertTrue("quand" in stop.body(clock))
        assertTrue(again.result(stop, 204)); assertNull(kept)
        // Robot pas à l'heure : aucune date inventée.
        wall = 0; again.add(RlAlert.Type.STOPPED, emptyMap()); assertFalse("quand" in again.due()!!.body(clock))
    }

    // ---- écriture

    @Test fun conflictOverwritesNothing() {
        val d = RlRecipes.draft(riceMap)
        answer = { RlResponse(409, """{"erreur":"conflit","serveur":${rice.replaceFirst("\"version\":7", "\"version\":8")}}""") }
        val c = client.update("812", 7, RlRecipes.body(d)) as RlUpdate.Conflict
        assertEquals(8, RlRecipes.version(c.server))
        assertEquals("\"7\"", sent.last().headers["If-Match"])
        assertEquals("PUT", sent.last().method)
        answer = { RlResponse(200, rice) }
        assertTrue(client.update("812", 8, RlRecipes.body(d)) is RlUpdate.Saved)
        // Réponse d'une autre recette : refusée.
        try { client.update("813", 8, RlRecipes.body(d)); fail() } catch (e: RlException) { assertEquals("illisible", e.error) }
        assertTrue(RlRecipes.outline(d).any { it.startsWith("1.4 Cuire doucement.") })
    }

    // ---- ordres et état

    @Test fun ordersNeedADeadline() {
        answer = { RlResponse(200, """{"commandes":[{"id":"cmd_1","type":"ouvrir","recette":812,"multiplier":2,"expireDansS":300},
            {"id":"cmd_2","type":"ouvrir","recette":812},{"id":"../x","type":"ouvrir"},{"type":"ouvrir"}]}""") }
        val o = client.orders(25)
        assertEquals(listOf("cmd_1", "cmd_2"), o.map { it.id })
        assertEquals(300_000L, o[0].expiresInMs)
        assertEquals("812", o[0].recipe)
        assertEquals(0L, o[1].expiresInMs)
        assertTrue(sent.last().url.endsWith("/commandes?attente=25"))
        answer = { RlResponse(204, "") }
        assertEquals(0, client.state(mapOf("etat" to "repos")).size)
        client.result("cmd_1", RlResult.refused("Couvercle ouvert"))
        assertEquals("""{"resultat":"refuse","message":"Couvercle ouvert"}""", sent.last().body)
    }

    @Test fun stateFollowsTheContract() {
        val r = RlRecipes.toRecipe(riceMap)!!
        val s = Snapshot(link = LinkState.READY, hasSample = true, actualTempC = 88, targetTempC = 90, weightG = 1240, bowlDetected = true,
            jobActive = true, jobKind = JobKind.MANUAL.name, jobState = JobState.RUNNING.name, remainingMs = 1_714_200)
        val p = RlState.payload(s, RlState.Cooking(r, 3, 2.0), "mijoter", 0L)
        assertEquals("cuisson", p["etat"])
        assertEquals(mapOf("id" to 812L, "etape" to "1.4", "total" to 6, "multiplier" to 2.0), p["recette"])
        assertEquals("mijoter", p["programme"])
        assertEquals(88, p["tempC"])
        assertEquals(1715L, p["resteS"])
        assertEquals("ferme", p["couvercle"])
        assertEquals("en_place", p["bol"])
        assertEquals("1970-01-01T00:00:00.000Z", p["quand"])
        val idle = s.copy(jobActive = false, jobKind = "", jobState = "", actualTempC = 0, lidOpen = true)
        val q = RlState.payload(idle, RlState.Cooking(r, 0, 1.0), null, 0L)
        assertEquals("pesee", q["etat"])
        assertNull(q["tempC"])
        assertNull(q["programme"])
        assertEquals("ouvert", q["couvercle"])
        // Une recette Lidl n'est pas nommée à RecipeLog ; une alerte l'est toujours.
        assertNull(RlState.payload(idle, RlState.Cooking(r.copy(id = "web-1"), 1, 1.0), null, 0L)["recette"])
        assertEquals("alerte", RlState.status(idle.copy(faultCode = "E1"), null))
        assertEquals("pause", RlState.status(s.copy(jobState = JobState.PAUSED.name), null))
        assertNotNull(Json.write(p))
    }
}
