package app.toque.core

import app.toque.core.json.int
import app.toque.core.json.list
import app.toque.core.json.obj
import app.toque.core.json.str
import app.toque.core.machine.LinkState
import app.toque.core.machine.Snapshot
import app.toque.core.machine.TemperatureTable
import app.toque.core.recipelog.RlDraft
import app.toque.core.recipelog.RlGuard
import app.toque.core.recipelog.RlIngredients
import app.toque.core.recipelog.RlItem
import app.toque.core.recipelog.RlKnown
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipelog.RlSession
import app.toque.core.recipelog.RlState
import app.toque.core.recipes.HostCheck
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.SyncProblem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress

/** Contrôle à distance, blocs d'ingrédients et recherche de la cause quand un site ne répond pas. */
class RemoteTest {
    @Before fun smart() { TemperatureTable.current = TemperatureTable.SMART; app.toque.core.smart.SmartProgram.let { } }
    @After fun reset() { TemperatureTable.current = TemperatureTable.CONNECT }

    private val ok = Snapshot(link = LinkState.READY, hasSample = true, bowlDetected = true)
    private val stir = StepMachine(StepProgram.MANUAL, seconds = 60, speed = 2)

    @Test fun sessionLastsOneHourAfterTheLastUse() {
        var t = 0L
        val s = RlSession { t }
        assertFalse(s.active)
        s.use() // n'ouvre jamais une session
        assertFalse(s.active)
        s.start()
        assertEquals(60, s.leftMin)
        t = 50 * 60_000L
        assertEquals(10, s.leftMin)
        s.use()
        assertEquals(60, s.leftMin)
        t += 3_600_000L
        assertFalse(s.active)
        s.use()
        assertFalse(s.active)
        s.start(); s.stop()
        assertFalse(s.active)
    }

    @Test fun remoteStartNeedsEverythingInPlace() {
        assertNull(RlGuard.launch(ok, stir, true))
        for ((why, s) in listOf("couvercle" to ok.copy(lidOpen = true), "bol" to ok.copy(bowlDetected = false), "alerte" to ok.copy(faultCode = "X"),
            "base" to ok.copy(link = LinkState.LOST), "base" to ok.copy(hasSample = false), "marche" to ok.copy(jobState = "PAUSED"), "marche" to ok.copy(turboActive = true)))
            assertTrue(why, RlGuard.launch(s, stir, true)!!.contains(why))
        assertNotNull("son coupé", RlGuard.launch(ok, stir, false))
        assertNotNull(RlGuard.launch(ok, StepMachine(StepProgram.TURBO, pulses = 3), true))
        assertNotNull("vapeur sans choix", RlGuard.launch(ok, StepMachine(StepProgram.STEAM, seconds = 600), true))
        assertNull(RlGuard.launch(ok, StepMachine(StepProgram.STEAM, seconds = 600, preheat = true), true))
        assertNotNull("hors limites", RlGuard.launch(ok, stir.copy(speed = 9, tempC = 100), true))
        val hot = ok.copy(actualTempC = 60)
        assertNull(RlGuard.launch(hot, stir.copy(speed = 3), true))
        assertNotNull(RlGuard.launch(hot, stir.copy(speed = 4), true))
        assertNotNull(RlGuard.launch(hot, StepMachine(StepProgram.PUREE, seconds = 30), true))
    }

    @Test fun remoteResume() {
        val p = ok.copy(jobActive = true, jobState = "PAUSED", jobSpeed = 2, pauseReason = "LID")
        assertNull(RlGuard.resume(p, true))
        assertNotNull(RlGuard.resume(ok, true))
        assertNotNull(RlGuard.resume(p.copy(lidOpen = true), true))
        assertNotNull(RlGuard.resume(p.copy(pauseReason = "SAFETY"), true))
        assertNotNull(RlGuard.resume(p.copy(jobSpeed = 5, actualTempC = 70), true))
        assertNotNull(RlGuard.resume(p, false))
    }

    @Test fun neverRestartedWhileCooking() {
        assertNull(RlGuard.manage(ok, 0))
        assertNotNull(RlGuard.manage(ok.copy(jobState = "RUNNING"), 0))
        assertNotNull(RlGuard.manage(ok.copy(jobState = "PAUSED"), 0))
        assertNotNull(RlGuard.manage(ok.copy(heaterOn = true), 0))
        assertNotNull(RlGuard.manage(ok, 0, weighing = true))
        assertNotNull("état inconnu juste après l'ouverture", RlGuard.manage(null, 5_000))
        assertNull(RlGuard.manage(null, 90_000))
        // L'appli rouverte pendant une cuisson part d'un état vide, avant la réponse du pilote.
        assertNotNull("état vide juste après l'ouverture", RlGuard.manage(Snapshot(), 5_000))
        assertNull(RlGuard.manage(Snapshot(), 90_000))
        assertNotNull("pilote perdu en pleine cuisson", RlGuard.manage(ok.copy(jobState = "RUNNING", link = LinkState.OFFLINE), 90_000))
    }

    @Test fun stateTellsTheSession() {
        assertEquals(false, RlState.payload(ok, null, null, 0)["distance"].obj()["actif"])
        val d = RlState.payload(ok, null, null, 1_000, 59_000, "1.9.0")
        assertEquals(mapOf("actif" to true, "jusqua" to "1970-01-01T00:01:00.000Z"), d["distance"])
        assertEquals("1.9.0", d["appli"].obj().str("version"))
    }

    // ------------------------------------------------------------------ ingrédients

    private val base = mapOf<String, Any?>("id" to 812, "version" to 3, "title" to "Riz au lait",
        "ingredients" to listOf("800 g Lait entier", "1 gousse Vanille", "Sel"),
        "ingredientsDetail" to listOf(mapOf("name" to "Lait entier", "qty" to 800, "unit" to "g", "group" to "", "x" to 1),
            mapOf("name" to "Vanille", "qty" to 1, "unit" to "gousse", "group" to "Crème"), mapOf("name" to "Sel", "qty" to 0, "unit" to "QS", "group" to "Crème")))

    @Test fun blocksGoBackUnchanged() {
        val d = RlRecipes.draft(base)
        val items = RlIngredients.items(d)
        assertEquals(listOf("g", "gousse", "QS"), items.map { it.unit })
        assertEquals(listOf("", "Crème", "Crème"), items.map { it.group })
        val body = RlRecipes.body(d.copy(items = items))
        assertEquals(base["ingredientsDetail"], body["ingredientsDetail"])
        assertEquals(base["ingredients"], body["ingredients"])
    }

    @Test fun blocksAreWrittenLikeRecipeLog() {
        val d = RlRecipes.draft(base)
        val items = RlIngredients.items(d)
        val body = RlRecipes.body(d.copy(items = listOf(items[1].copy(group = ""), items[0].edit(qty = "0,5", unit = "L"), RlItem("Oeufs", "3", "pièce"), RlItem("Poivre"), RlItem())))
        assertEquals(listOf("1 gousse Vanille", "0,5 L Lait entier", "3 pièce Oeufs", "Poivre"), body["ingredients"])
        val out = body["ingredientsDetail"].list().map { it.obj() }
        assertEquals("", out[0].str("group"))
        assertEquals(mapOf("name" to "Lait entier", "qty" to 0.5, "unit" to "L", "group" to ""), out[1])
        assertEquals("QS", out[3].str("unit"))
        assertEquals(0, out[3].int("qty"))
        assertEquals(1, RlDraft(title = "a", items = listOf(RlItem("", "3"))).problems().size)
    }

    @Test fun suggestionsIgnoreAccents() {
        val known = listOf("Œufs", "Lait entier", "Crème", "Chocolat au lait", "Allaitante").map { RlKnown(it) }
        assertEquals(emptyList<RlKnown>(), RlIngredients.suggest("l", known))
        assertEquals(listOf("Lait entier", "Chocolat au lait", "Allaitante"), RlIngredients.suggest("LAIT", known).map { it.name })
        assertEquals("Crème", RlIngredients.find(" creme", known)!!.name)
        assertEquals("Œufs", RlIngredients.find("oeufs", known)!!.name)
        assertEquals(1, RlIngredients.merge(known.take(1), listOf(RlKnown("oeufs", "pièce"))).size)
    }

    // ------------------------------------------------------------------ site qui ne répond pas

    @Test fun exactCauseIsShown() {
        fun ip(s: String) = InetAddress.getByAddress("mc-api.tecpal.com", s.split('.').map { it.toInt().toByte() }.toByteArray())
        val refused = ConnectException("Connection refused")
        val blocked = HostCheck.run("mc-api.tecpal.com", resolve = { listOf(ip("0.0.0.0")) }, connect = { throw refused })
        assertTrue(blocked.filtered)
        val now = 1_798_000_000_000L
        assertTrue(SyncProblem.explain(refused, now, true, blocked).contains("bloque"))
        val dead = HostCheck.run("mc-api.tecpal.com", resolve = { listOf(ip("130.211.30.106")) }, connect = { throw refused })
        assertFalse(dead.filtered)
        val t = SyncProblem.explain(refused, now, true, dead)
        assertTrue(t, "ne répond pas" in t && "ConnectException, Connection refused" in t && "130.211.30.106" in t)
    }
}
