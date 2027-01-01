package app.toque.core

import app.toque.core.cooking.BowlVolume
import app.toque.core.cooking.CookEntry
import app.toque.core.cooking.CookJournal
import app.toque.core.cooking.JobCodec
import app.toque.core.cooking.JobOrigin
import app.toque.core.cooking.JobTracker
import app.toque.core.cooking.KeepWarm
import app.toque.core.cooking.Preset
import app.toque.core.cooking.Presets
import app.toque.core.cooking.ReadyPlan
import app.toque.core.cooking.RecipeRecorder
import app.toque.core.cooking.SavedJob
import app.toque.core.cooking.rest
import app.toque.core.cooking.toStep
import app.toque.core.json.Json
import app.toque.core.json.obj
import app.toque.core.machine.JobKind
import app.toque.core.machine.JobSpec
import app.toque.core.machine.JobState
import app.toque.core.machine.LinkState
import app.toque.core.machine.Programs
import app.toque.core.machine.Snapshot
import app.toque.core.machine.TemperatureTable
import app.toque.core.protocol.Direction
import app.toque.core.recipelog.RlRecipes
import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.IngredientGroup
import app.toque.core.recipes.KitchenTimer
import app.toque.core.recipes.KitchenTimers
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.Step
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepTimer
import app.toque.core.smart.SmartProgram
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Minuteurs, reprise après coupure, carnet, réglages gardés, recette enregistrée en cuisinant. */
class CookingTest {
    private var saved = TemperatureTable.current
    @Before fun smart() { saved = TemperatureTable.current; TemperatureTable.current = TemperatureTable.SMART }
    @After fun restore() { TemperatureTable.current = saved }

    private val min = 60_000L
    /** Passage par le texte du fichier, comme sur le robot. */
    private fun file(m: Map<String, Any?>) = Json.parse(Json.write(m)).obj()

    // ---------------------------------------------------------------- minuteurs

    private var clock = 1_000_000L
    private var wall = 1_800_000_000_000L
    private fun pass(ms: Long) { clock += ms; wall += ms }

    @Test fun severalTimersRingEachInTurn() {
        val t = KitchenTimers({ clock }, { wall })
        val a = t.start("Pâte", StepTimer(600))!!
        t.start("Œufs", StepTimer(60), "r", 3)!!
        assertEquals("Œufs", t.next!!.label)
        assertEquals("Œufs", t.find("r", 3)!!.label); assertNull(t.find("r", 2))
        pass(60_000)
        assertEquals(listOf("Œufs"), t.tick().map { it.label }); assertTrue(t.tick().isEmpty())
        t.ringing!!.add(120_000)
        assertNull(t.ringing); assertEquals(120_000L, t.find("r", 3)!!.remainingMs)
        t.remove(a); assertEquals(1, t.list.size)
        repeat(3) { assertNotNull(t.start("x", StepTimer(5))) }
        assertTrue(t.full); assertNull(t.start("de trop", StepTimer(5)))
    }

    private fun twoTimers() = KitchenTimers({ clock }, { wall }).apply {
        start("Four", StepTimer(1800)); start("Pause", StepTimer(300))!!.pause(); start("Court", StepTimer(120))
    }

    @Test fun timersSurviveAnAppRestart() {
        val m = file(twoTimers().save("7"))
        clock += 60_000; wall -= 5 * 3_600_000L // l'heure du jour change, pas l'horloge interne
        val t = KitchenTimers({ clock }, { wall }).apply { restore(m, "7") }
        assertEquals(listOf(1740_000L, 300_000L, 60_000L), t.list.map { it.remainingMs })
        assertEquals(KitchenTimer.State.PAUSED, t.list[1].state)
    }

    @Test fun timersSurviveAPowerCut() {
        val m = file(twoTimers().save("7"))
        clock = 20_000; wall += 10 * min
        val t = KitchenTimers({ clock }, { wall }).apply { restore(m, "8") }
        assertEquals(20 * min, t.list[0].remainingMs)
        assertEquals("fini pendant la coupure : il sonne et le dit", listOf("Court"), t.tick().map { it.label })
        assertEquals(8 * min, t.ringing!!.lateMs)
    }

    @Test fun wrongClockAfterAPowerCutPausesTheTimers() {
        val m = file(twoTimers().save("7"))
        clock = 20_000; wall = 1_500_000_000_000L
        val t = KitchenTimers({ clock }, { wall }).apply { restore(m, "8") }
        assertTrue(t.list.all { it.state == KitchenTimer.State.PAUSED })
        assertEquals(listOf(1800_000L, 300_000L, 120_000L), t.list.map { it.remainingMs })
        KitchenTimers({ clock }, { wall }).restore(file(emptyMap()), "8") // fichier vide : rien ne casse
    }

    // ---------------------------------------------------------------- reprise

    private fun manual(ms: Long, level: Int = 0, speed: Int = 2) = Programs.manual(speed, level, Direction.CLOCKWISE, ms)
    private fun run(j: JobSpec, elapsed: Long, state: JobState = JobState.RUNNING, pre: Boolean = false) = Snapshot(
        link = LinkState.READY, hasSample = true, actualTempC = 80, jobActive = true, jobKind = j.kind.name, jobLabel = j.label, jobState = state.name,
        elapsedMs = elapsed, totalMs = j.totalMs, preheating = pre, jobSpeed = j.phases[0].setting.speed, jobTempLevel = j.phases[0].setting.temperatureLevel,
    )
    private val idle = Snapshot(link = LinkState.READY, hasSample = true)

    @Test fun jobRoundTrip() {
        for (j in listOf(manual(90_000, 5, 3), Programs.knead(), Programs.steam(preheat = true), Programs.toast(), SmartProgram.SLOW_COOK.job(7_200_000, 85)))
            assertEquals(j, JobCodec.fromMap(file(JobCodec.toMap(j))))
        assertNull(JobCodec.fromMap(emptyMap()))
        assertFalse(JobCodec.fromMap(file(JobCodec.toMap(manual(60_000).copy(hotBlendConfirmed = true))))!!.hotBlendConfirmed)
    }

    @Test fun onlyWhatIsLeft() {
        assertEquals(40_000L, manual(100_000).rest(60_000, false)!!.let { assertEquals(it.totalMs, it.phases[0].durationMs); it.totalMs })
        assertNull("trop peu", manual(100_000).rest(98_000, false))
        // Vapeur : le préchauffage n'est refait que s'il n'était pas fini.
        assertTrue(Programs.steam(preheat = true).rest(0, true)!!.preheat)
        assertFalse(Programs.steam(preheat = true).rest(min, false)!!.preheat)
        assertEquals(60_000L, Programs.toast(120_000).rest(60_000, false)!!.totalMs)
        // Mijoter plusieurs heures reste permis ; des œufs presque cuits ne repartent pas pour 5 min.
        assertEquals(7 * 3_600_000L, SmartProgram.SLOW_COOK.job(8 * 3_600_000L).rest(3_600_000, false)!!.totalMs)
        assertNull(SmartProgram.EGGS.job(480_000).rest(300_000, false))
        val chained = manual(60_000).let { it.copy(phases = it.phases + manual(120_000, speed = 3).phases + manual(30_000, speed = 1).phases, totalMs = 210_000) }
        val r = chained.rest(90_000, false)!!
        assertEquals(listOf(90_000L, 30_000L), r.phases.map { it.durationMs }); assertEquals(120_000L, r.totalMs)
        val back = SavedJob(chained, 0, 0, 90_000, origin = JobOrigin("r", 4, 3)).restOrigin!!
        assertEquals(5, back.step); assertEquals(2, back.count)
    }

    private var stored: Map<String, Any?>? = null
    private fun tracker() = JobTracker({ wall }) { stored = it?.let(::file) }

    @Test fun powerCutIsOfferedOnceTheRobotIsReady() {
        val j = manual(10 * min, 5)
        tracker().apply { started(j, JobOrigin("r", 2)); update(idle); update(run(j, 1_000)); wall += 4 * min; update(run(j, 4 * min)) }
        wall += 30 * min
        val t = tracker().apply { load(stored) }
        assertFalse(t.update(Snapshot())); assertNull("base pas encore prête", t.interrupted)
        assertTrue(t.update(idle))
        val i = t.interrupted!!
        assertEquals(6 * min, i.rest!!.totalMs); assertEquals(JobOrigin("r", 2), i.origin); assertEquals(80, i.bowlC)
        assertEquals(30 * min, wall - i.savedAt)
        assertFalse(t.update(idle)); assertNotNull("reste proposé, et dans le fichier", stored)
        t.forget(); assertNull(stored)
    }

    @Test fun finishedOrStoppedIsNotOffered() {
        for (end in listOf(JobState.FINISHED, JobState.ABORTED)) {
            val j = manual(min)
            val t = tracker().apply { started(j, null); update(run(j, 1_000)); update(run(j, 30_000, end)) }
            assertNull(stored); t.update(idle); assertNull(t.interrupted); assertEquals(j, t.last)
        }
    }

    @Test fun screenRestartKeepsFollowingTheRunningJob() {
        val j = manual(10 * min)
        tracker().apply { started(j, null); update(run(j, min)) }
        val t = tracker().apply { load(stored) }
        t.update(run(j, 2 * min)); assertNull(t.interrupted); assertEquals(2 * min, t.current!!.elapsedMs)
        // Le pilote redémarre : le programme disparaît sans finir.
        assertFalse(t.update(idle.copy(link = LinkState.OFFLINE))); assertTrue(t.update(idle))
        assertEquals(8 * min, t.interrupted!!.rest!!.totalMs)
    }

    @Test fun changesMadeWhileCookingAreKept() {
        val j = manual(5 * min, 5, 2)
        val t = tracker().apply { started(j, null); update(run(j, min).copy(jobSpeed = 3, jobReverse = true, jobTempLevel = 7, totalMs = 20 * min)) }
        val s = t.current!!.spec
        assertEquals(3, s.phases[0].setting.speed); assertEquals(7, s.phases[0].setting.temperatureLevel)
        assertEquals(Direction.COUNTER_CLOCKWISE, s.phases[0].setting.direction); assertEquals(19 * min, t.current!!.rest!!.totalMs)
    }

    @Test fun keepWarmOnlyAfterRealCooking() {
        val hot = TemperatureTable.SMART.levelFor(100)
        assertTrue(KeepWarm.offered(manual(min, hot))); assertTrue(KeepWarm.offered(SmartProgram.RICE.job(1_800_000)))
        assertFalse(KeepWarm.offered(null)); assertFalse(KeepWarm.offered(manual(min)))
        for (p in listOf(SmartProgram.SOUS_VIDE, SmartProgram.EGGS, SmartProgram.KETTLE, SmartProgram.PUREE)) assertFalse(p.key, KeepWarm.offered(p.job(600_000)))
        for (m in KeepWarm.MINUTES) assertTrue(SmartProgram.SLOW_COOK.check(m * min, KeepWarm.CELSIUS).isEmpty())
        TemperatureTable.current = TemperatureTable.CONNECT
        assertFalse(KeepWarm.offered(manual(min, 7)))
    }

    // ---------------------------------------------------------------- réglages, bol, horaire

    @Test fun presets() {
        var l = Presets.put(emptyList(), Preset("Béchamel", StepMachine(seconds = 600, speed = 3, tempC = 90)))
        l = Presets.put(l, Preset("Soupe", StepMachine(seconds = 60, speed = 8)))
        l = Presets.put(l, Preset("béchamel", StepMachine(seconds = 500, speed = 3, tempC = 90)))
        assertEquals(listOf("béchamel", "Soupe"), l.map { it.name })
        assertEquals(l, Presets.fromMap(file(Presets.toMap(l))))
    }

    private fun recipe(vararg i: Ingredient, steps: List<Step> = emptyList()) = Recipe("r", "R", ingredients = listOf(IngredientGroup(items = i.toList())), steps = steps)

    @Test fun bowlTooFull() {
        assertEquals(BowlVolume.Alert.NONE, BowlVolume.check(recipe(Ingredient("2", "l", "eau"), Ingredient("500", "g", "carottes"))))
        assertEquals(BowlVolume.Alert.FULL, BowlVolume.check(recipe(Ingredient("2", "l", "eau"), Ingredient("1200", "g", "carottes"))))
        assertEquals("beurre plus léger que l'eau", 1098, BowlVolume.total(recipe(Ingredient("1000", "g", "beurre"))))
        val turbo = listOf(Step("", StepMachine(StepProgram.TURBO)))
        assertEquals(BowlVolume.Alert.FAST_LIQUID, BowlVolume.check(recipe(Ingredient("2,7", "l", "eau"), steps = turbo)))
        assertEquals(BowlVolume.Alert.NONE, BowlVolume.check(recipe(Ingredient("2,7", "l", "eau"))))
    }

    @Test fun readyPlan() {
        assertEquals(35, ReadyPlan.minutes(Recipe("r", "R", totalMinutes = 35)))
        assertEquals(15, ReadyPlan.minutes(Recipe("r", "R", steps = listOf(Step("", StepMachine(seconds = 400, speed = 1)), Step("")))))
        val p = ReadyPlan("r", "R", 2.0, readyAt = 100 * min, minutes = 40)
        assertEquals(60 * min, p.startAt); assertFalse(p.due(59 * min)); assertTrue(p.due(60 * min)); assertTrue("robot rallumé en retard", p.due(80 * min))
        assertFalse(p.due(100 * min)); assertFalse(p.copy(told = true).due(60 * min)); assertTrue(p.over(131 * min))
        assertEquals(p, ReadyPlan.fromMap(file(p.toMap())))
    }

    // ---------------------------------------------------------------- carnet et enregistrement

    @Test fun journal() {
        val j = CookJournal().apply { begin() }
        for (s in 0 until 2 * 3600) j.sample(s * 1000L, 90)
        val job = SavedJob(manual(10 * min, 5), 5, 5, 7 * min, origin = JobOrigin("r", 0))
        j.end(job, CookEntry.End.STOPPED, "Arrêt")
        val e = j.entries.single()
        assertTrue(e.temps.size <= CookJournal.MAX_POINTS); assertEquals(20, e.everyS)
        assertEquals("le réglage demandé, à refaire", 600, e.machine!!.seconds); assertEquals(7 * min, e.ms)
        assertEquals(j.entries, CookJournal().apply { load(file(j.toMap())) }.entries)
        j.end(job.copy(elapsedMs = 500), CookEntry.End.STOPPED); assertEquals("faux départ", 1, j.entries.size)
        repeat(60) { j.end(job, CookEntry.End.DONE) }
        assertEquals(CookJournal.MAX, j.entries.size)
    }

    @Test fun recordARecipe() {
        val r = RecipeRecorder()
        assertTrue(r.weigh("carottes", 400)); assertFalse(r.weigh(" ", 10)); assertFalse(r.weigh("eau", 9000)); assertTrue(r.weigh("lait", 250))
        r.gesture("Racler les bords")
        r.turbo(); r.turbo()
        assertTrue(r.cooked(manual(10 * min, TemperatureTable.SMART.levelFor(100), 1), 432_400))
        assertTrue("arrêté avant le minimum du programme", r.cooked(SmartProgram.EGGS.job(480_000), 200_000))
        assertFalse(r.cooked(manual(min), 1_000))
        val back = RecipeRecorder.fromMap(file(r.toMap()))
        assertEquals(r.ingredients, back.ingredients); assertEquals(r.steps, back.steps)
        val d = back.draft(" Soupe ")
        assertTrue(d.problems().toString(), d.problems().isEmpty())
        val steps = d.sections[0].steps
        assertEquals(listOf(0, 1), steps.mapNotNull { it.ingredient }); assertEquals(2, steps[3].machine!!.pulses)
        assertEquals(StepMachine(StepProgram.MANUAL, 432, 1, 100), steps[4].machine); assertEquals(300, steps[5].machine!!.seconds)
        back.removeStep(0)
        assertEquals(1, back.ingredients.size); assertEquals(0, back.steps[0].ingredient)
        assertNotNull(RlRecipes.toRecipe(RlRecipes.body(d) + ("id" to "1")))
    }

    @Test fun everyProgramBecomesAStep() {
        for (j in listOf(Programs.knead(), Programs.steam(preheat = true), Programs.toast()) + SmartProgram.values().filter { it != SmartProgram.CLEANING }.map { it.job(it.defaultS * 1000L) })
            assertNotNull(j.label, j.toStep(j.totalMs))
        assertNull(SmartProgram.CLEANING.job(90_000).toStep(90_000)); assertEquals(JobKind.STEAM, Programs.steam().toStep(600_000)!!.program.kind)
    }
}
