package app.toque.core

import app.toque.core.machine.JobKind
import app.toque.core.machine.Programs
import app.toque.core.machine.TemperatureTable
import app.toque.core.recipes.Cookidoo
import app.toque.core.recipes.Ingredient
import app.toque.core.recipes.IngredientGroup
import app.toque.core.recipes.KitchenTimer
import app.toque.core.recipes.Quantities
import app.toque.core.recipes.Recipe
import app.toque.core.recipes.RecipeCodec
import app.toque.core.recipes.Scaling
import app.toque.core.recipes.Step
import app.toque.core.recipes.StepMachine
import app.toque.core.recipes.StepProgram
import app.toque.core.recipes.StepTimer
import app.toque.core.recipes.Weigh
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Étapes ajoutées par CookLog : eau, riz, œufs, préchauffage vapeur, minuteur ; et multiplicateur. */
class GuidedStepsTest {
    private var saved = TemperatureTable.current

    @Before fun smart() { saved = TemperatureTable.current; TemperatureTable.current = TemperatureTable.SMART }
    @After fun restore() { TemperatureTable.current = saved }

    // ---------------------------------------------------------------- programmes et limites

    @Test fun kettleRiceAndEggsAreSteps() {
        for ((key, seconds, temp) in listOf(Triple("bouilloire", 600, 80), Triple("riz", 2400, 100), Triple("oeufs", 480, 130))) {
            val m = RecipeCodec.parseMachine(mapOf("program" to key, "seconds" to seconds, "tempC" to temp))!!
            assertEquals(key, emptyList<Any>(), m.violations())
            val job = m.toJob("x")!!
            assertEquals(key, job.smartProgram)
            assertEquals(temp, job.exactTemperatureC)
            assertEquals(seconds * 1000L, job.totalMs)
        }
        assertNull(StepProgram.of("prelavage"))
        TemperatureTable.current = TemperatureTable.CONNECT
        assertEquals("smart_only", StepMachine(StepProgram.RICE, 600, tempC = 100).violations().single().code)
    }

    @Test fun sharedLimits() {
        fun ok(p: StepProgram, s: Int, t: Int = 0, speed: Int = 0) = StepMachine(p, s, speed, t).valid
        assertTrue(ok(StepProgram.MANUAL, 600, speed = 7)); assertFalse(ok(StepProgram.MANUAL, 601, speed = 7))
        assertTrue(ok(StepProgram.MANUAL, 1200, speed = 6))
        assertTrue(ok(StepProgram.PUREE, 120)); assertFalse(ok(StepProgram.PUREE, 125))
        assertTrue(ok(StepProgram.SMOOTHIE, 120)); assertFalse(ok(StepProgram.SMOOTHIE, 125))
        assertTrue(ok(StepProgram.SLOW_COOK, 3600, 95)); assertFalse(ok(StepProgram.SLOW_COOK, 3600, 100))
        assertTrue(ok(StepProgram.FERMENT, 3600, 37)); assertFalse(ok(StepProgram.FERMENT, 3600, 36))
        assertTrue(ok(StepProgram.RICE, 2400, 100)); assertFalse(ok(StepProgram.RICE, 2460, 100))
    }

    @Test fun steamPreheat() {
        fun parse(vararg extra: Pair<String, Any?>) =
            RecipeCodec.parseMachine(mapOf<String, Any?>("program" to "vapeur", "seconds" to 1200) + extra)!!
        assertNull(parse().preheat)
        assertEquals(false, parse("preheat" to false).preheat)
        val job = parse("preheat" to true).toJob("x")!!
        assertEquals(JobKind.STEAM, job.kind)
        assertTrue(job.preheat)
        assertEquals(Programs.STEAM_PREHEAT_MS, job.preheatDurationMs)
        // Les 10 min s'ajoutent à la durée, elles n'en font pas partie.
        assertEquals(1_200_000L, job.totalMs)
        assertFalse(parse("preheat" to false).toJob("x")!!.preheat)
        assertNull(RecipeCodec.parseMachine(mapOf("program" to "riz", "seconds" to 600, "preheat" to true))!!.preheat)
    }

    @Test fun roundTrip() {
        val r = Recipe("a", "A", steps = listOf(
            Step("v", StepMachine(StepProgram.STEAM, 1200, preheat = false)), Step("w", StepMachine(StepProgram.STEAM, 1200)),
            Step("Reposer", timer = StepTimer(5400)), Step("Riz", StepMachine(StepProgram.RICE, 1800, tempC = 100)),
        ))
        assertEquals(r, RecipeCodec.decode(RecipeCodec.encode(r)))
        assertEquals("1 h 30 min", r.steps[2].timer!!.summary)
    }

    @Test fun timerField() {
        fun step(s: Map<String, Any?>) = RecipeCodec.fromMap(mapOf("title" to "A", "steps" to listOf(s)))!!.steps.firstOrNull()
        assertEquals(StepTimer(86_400), step(mapOf("text" to "x", "timer" to mapOf("seconds" to 86_400)))!!.timer)
        assertNull(step(mapOf("text" to "x", "timer" to mapOf("seconds" to 86_401)))!!.timer)
        assertNull(step(mapOf("text" to "x", "timer" to mapOf("seconds" to 0)))!!.timer)
        // Une étape a au plus un réglage : la pesée l'emporte.
        assertNull(step(mapOf("text" to "x", "weigh" to mapOf("grams" to 5), "timer" to mapOf("seconds" to 5)))!!.timer)
        assertEquals("Minuteur : 5 min", Cookidoo.nativeStep(mapOf("text" to "", "timer" to mapOf("seconds" to 300)))!!.text)
    }

    // ---------------------------------------------------------------- minuteur

    @Test fun timerRingsOnce() {
        var now = 1_000L
        val t = KitchenTimer { now }
        t.start("r", 2, "Repos", StepTimer(10))
        assertTrue(t.isFor("r", 2)); assertFalse(t.isFor("r", 1))
        now += 4_000; assertFalse(t.tick()); assertEquals(6_000L, t.remainingMs)
        t.pause(); now += 60_000; assertFalse(t.tick()); assertEquals(6_000L, t.remainingMs)
        t.resume(); now += 5_999; assertFalse(t.tick())
        now += 1; assertTrue(t.tick()); assertFalse(t.tick())
        assertEquals(KitchenTimer.State.RINGING, t.state); assertTrue(t.audible)
        now += KitchenTimer.RING_MS; assertFalse(t.audible); assertTrue(t.active)
        t.stop(); assertFalse(t.active); assertFalse(t.isFor("r", 2))
    }

    // ---------------------------------------------------------------- multiplicateur

    private val bread = Recipe(
        "p", "Pain", servings = 4,
        ingredients = listOf(IngredientGroup(items = listOf(Ingredient("500", "g", "farine"), Ingredient("30", "cl", "eau"), Ingredient("2", "", "œufs")))),
        steps = listOf(
            Step("Ajouter 500 g de farine et 1,5 l d'eau à 37 °C, mélanger 2 min.", StepMachine(seconds = 120, speed = 3, tempC = 40)),
            Step("Farine", weigh = Weigh("farine", 500)), Step("Reposer", timer = StepTimer(3600)),
        ),
    )

    @Test fun onlyQuantitiesChange() {
        val r = Scaling.scale(bread, 2.0)
        assertEquals(listOf("1000", "60", "4"), r.allIngredients.map { it.qty })
        assertEquals("Ajouter 1000 g de farine et 3 l d'eau à 37 °C, mélanger 2 min.", r.steps[0].text)
        assertEquals(1000, r.steps[1].weigh!!.grams)
        assertEquals(bread.steps.map { it.machine to it.timer }, r.steps.map { it.machine to it.timer })
        assertEquals(8, r.servings)
        // Les pesées trouvées dans le texte suivent aussi.
        assertEquals(listOf(1000, 3000), Quantities.find(r.steps[0].text, r.allIngredients).map { it.grams })
        assertEquals(bread, Scaling.scale(bread, 1.0))
    }

    @Test fun numbers() {
        assertEquals("3", Scaling.quantity("1 ½", 2.0))
        assertEquals("0,25", Scaling.quantity("½", 0.5))
        assertEquals("2 - 4", Scaling.quantity("1 - 2", 2.0))
        assertEquals("0.75", Scaling.quantity("1.5", 0.5))
        assertEquals("un peu", Scaling.quantity("un peu", 2.0))
        assertEquals("200-300 g de riz", Scaling.text("100-150 g de riz", 2.0))
        assertEquals("Ajouter 2 œufs, vitesse 5", Scaling.text("Ajouter 2 œufs, vitesse 5", 2.0))
        assertEquals("Cuire 10 min à 100 °C", Scaling.text("Cuire 10 min à 100 °C", 2.0))
    }

    @Test fun totalMass() {
        assertEquals(800, Scaling.totalGrams(bread))
        assertEquals(1.5, Scaling.factorFor(bread, 1200)!!, 1e-9)
        assertNull(Scaling.factorFor(bread, 80_000))
        assertNull(Scaling.factorFor(Recipe("x", "X"), 500))
        assertEquals(500, Scaling.totalGrams(bread.copy(ingredients = emptyList())))
    }

    @Test fun flagsOverFiveKilos() {
        assertTrue(Scaling.tooHeavy(Scaling.scale(bread, 10.0)).isEmpty())
        val big = bread.copy(steps = listOf(Step("Farine", weigh = Weigh("farine", 2501))))
        assertEquals(5002, Scaling.tooHeavy(Scaling.scale(big, 2.0)).single().grams)
        assertTrue(Quantities.find("Ajouter 6 kg de farine").single().tooHeavy)
    }
}
