package app.toque.core

import app.toque.core.ring.KnobDebounce
import org.junit.Assert.assertEquals
import org.junit.Test

class KnobDebounceTest {
    /** Crans "L"/"R" avec l'écart en ms avant chacun ; renvoie la somme appliquée. */
    private fun run(f: KnobDebounce, seq: String): Int {
        var t = 1000L
        var sum = 0
        for (tok in seq.trim().split(Regex("\\s+"))) {
            val gap = tok.drop(1).toLong()
            if (f.waiting && gap >= f.waitMs) sum += f.settle() // comme la minuterie de l'écran
            t += gap
            sum += f.feed(if (tok[0] == 'R') 1 else -1, t)
        }
        return sum + f.settle()
    }

    @Test fun strayStepsWhileTurningFastAreIgnored() {
        // Relevé sur le robot, tourné vite vers la gauche : 11 vrais crans, 3 parasites.
        assertEquals(-11, run(KnobDebounce(), "L0 L70 L51 R47 L52 L47 R43 L5 L42 L47 L34 R30 L1 L38"))
        // Vers la droite, avec deux crans parasites d'affilée.
        assertEquals(10, run(KnobDebounce(), "R24 R19 R4 L23 L23 R22 R25 R27 R28 R23 R21 R3"))
    }

    @Test fun reversalAfterPauseNeedsTwoStepsOrAShortWait() {
        val f = KnobDebounce()
        assertEquals(3, run(f, "R0 R30 R30"))
        assertEquals(0, f.feed(-1, 1060 + 400))
        assertEquals(120L, f.waitMs)
        assertEquals(-1, f.settle())
        assertEquals("tout de suite au deuxième cran", 3 - 2, run(KnobDebounce(), "R0 R30 R30 L400 L40"))
    }

    /** Reculs (en crans) pendant un relevé getevent, après les [skip] premiers crans. */
    private fun backwards(seq: String, d: Int, skip: Int): Int {
        val f = KnobDebounce()
        var t = 1000L
        var back = 0
        for ((i, tok) in seq.trim().split(" ").withIndex()) {
            val gap = tok.drop(1).toLong()
            var n = 0
            if (f.waiting && gap >= f.waitMs) n += f.settle()
            t += gap
            n += f.feed(if (tok[0] == 'R') 1 else -1, t)
            if (i >= skip && n * d < 0) back -= n * d
        }
        return back
    }

    @Test fun recordedOnTheRobot() {
        // Molette du robot de Noë (2027-01-01), tournée 27 s à gauche puis 25 s à droite : 1.8.0 reculait
        // 5 fois à gauche et 1 fois à droite. Reste un cran isolé (« R338 L404 »), impossible à distinguer
        // d'un vrai retour. Les 18 premiers crans de gauche partent des deux côtés : non comptés.
        assertEquals(1, backwards(LEFT, -1, 18))
        assertEquals(0, backwards(RIGHT, 1, 0))
        assertEquals(165, run(KnobDebounce(), RIGHT))
    }

    private companion object {
        const val LEFT =
            "R0 R2 L38 L1 R23 R8 L1 R52 R2 L43 R0 L3 L34 L1 R41 L4 R47 L50 L61 L43 L50 L88 L38 L33 L28 L28 L25 L21 L18 L29 " +
            "L528 L50 L39 L119 L101 L52 L84 L40 L373 R40 L36 R28 L24 L3 L30 L82 L365 L27 L3 L29 L32 L38 L24 R33 L16 L382 " +
            "L46 L37 R27 L119 L58 L348 R101 R22 L1 L27 L36 L34 L318 L26 L26 R27 L3 R26 L124 L278 L24 R2 L46 R25 L49 L44 " +
            "L289 L23 L19 L22 L22 L21 R37 L14 L300 L29 L23 R20 L2 L21 L57 L325 L72 L18 L283 L27 L26 L24 L324 L48 R41 L22 " +
            "L58 R303 L44 L20 L388 L108 L357 L62 L47 L287 L23 L60 L33 L32 L24 L293 R25 R23 L31 L99 L313 R23 L2 L25 L25 L35 " +
            "R24 L11 L299 L41 L32 L24 L39 L37 L35 L296 L26 L25 L56 L343 L65 L376 R78 L48 L285 L41 R23 L1 L19 L22 L47 L294 " +
            "L67 L82 L310 L108 L263 L31 L21 L19 R59 L266 L59 L27 L21 L54 L57 L298 L28 L21 L30 L28 L81 L250 L74 L42 L353 L57 " +
            "L31 L73 L317 L76 L64 R44 L31 L4 L121 L64 L53 L42 L43 L132 L47 L35 R52 L135 L64 L94 L20 L27 L58 L33 L8 L25 L854 " +
            "L54 L108 L59 L62 L52 L51 L46 L67 R567 L20 L97 L56 L592 L78 L37 L49 L325 L26 R28 L33 L346 L22 L134 L252 L33 L32 " +
            "L26 L1 L333 L24 L81 L303 L25 L22 L67 L302 L22 L27 L144 L186 L45 L26 L312 L98 L65 L273 L51 L95 R338 L404 L33 " +
            "L32 L38 L64 L47 L329 L117 L30 L31 L86 L301 L75 R41 L52 L382 L46 L164 L382 L69 L82 L39 L357 L37 L33 L24 L30 L40 "
        const val RIGHT =
            "R0 R94 R39 L29 R75 R29 R53 L27 R32 R417 R3 R338 R28 R58 R281 R846 R35 R45 R318 R37 R25 L22 L20 R33 R293 R29 " +
            "R370 R19 L24 R29 R306 R304 R338 R29 L21 R59 R238 R28 R57 R26 R293 R247 R299 R23 R17 R33 L24 R263 R51 R275 R301 " +
            "R248 R218 R43 R28 R226 R20 R40 R203 R80 R206 R84 L196 R18 R254 R59 R781 R44 R213 R69 R209 R48 R230 R71 R279 " +
            "R54 R29 R239 R27 R46 R235 R23 R292 R61 R32 R249 R77 R233 R42 R279 R23 R268 R38 R253 R261 R25 R560 R65 R20 R29 " +
            "R216 R37 R43 R245 R321 R40 R233 R46 R24 R528 R65 R23 R266 R62 R27 R210 R40 R284 R270 R22 L37 R24 R260 R277 R24 " +
            "R278 R22 R305 R19 R18 R24 R263 R42 R20 R711 R277 R20 R30 R273 R26 R63 R263 R328 R88 R298 R31 R273 R95 R277 R74 " +
            "R241 R28 R20 R286 R36 R90 R255 R18 R19 R287 R53 R337 R15 R265 R58 R20 R290 L31 R318 R70 R35 R253 R75 R254 R68 "
    }

    @Test fun fastRealReversalLosesNoStep() {
        // Trois crans dans l'autre sens sans pause : le changement est confirmé et les trois comptent.
        assertEquals(4 - 5, run(KnobDebounce(), "R0 R30 R30 R30 L30 L30 L30 L30 L30"))
    }

    @Test fun comingBackOneStepCounts() {
        // On a dépassé de deux crans et on revient aussitôt, sans attendre un quart de seconde.
        assertEquals(6 - 2, run(KnobDebounce(), "R0 R40 R40 R40 R40 R40 L120 L110"))
        assertEquals(3 - 1, run(KnobDebounce(), "R0 R30 R30 L95"))
    }

    @Test fun straysAtMediumSpeedNeverGoBackwards() {
        // Essai de Noë (2027-01-01) : tournée longtemps, la valeur repartait d'un coup dans l'autre sens.
        // Les parasites arrivent aussi entre 90 et 250 ms : rien ne doit reculer, à aucun moment.
        for (gap in listOf(20, 50, 95, 120, 180, 240)) for ((v, d) in listOf("L" to -1, "R" to 1)) {
            val w = if (v == "L") "R" else "L"
            val f = KnobDebounce()
            var t = 1000L
            var sum = 0
            for (tok in "$v $v $v $w $v $v $w $w $v $v $v $w $v".split(" ")) {
                t += gap
                val n = f.feed(if (tok == "R") 1 else -1, t)
                assertEquals("recul à $gap ms", true, n * d >= 0)
                sum += n
            }
            assertEquals(9 * d, sum)
            assertEquals(4, f.ignored)
        }
    }

    @Test fun lastStrayStepIsDropped() {
        assertEquals(-3, run(KnobDebounce(), "L0 L50 L50 R30"))
    }

    @Test fun veryFastTurnKeepsEveryStep() {
        // Deux tours en une demi-seconde : tous les crans comptent.
        assertEquals(60, run(KnobDebounce(), List(60) { "R8" }.joinToString(" ")))
    }

    @Test fun straysAreCounted() {
        val f = KnobDebounce()
        run(f, "L0 L70 L51 R47 L52 L47 R43 L5 L42 L47 L34 R30 L1 L38")
        assertEquals(14, f.received)
        assertEquals(3, f.ignored)
        val g = KnobDebounce()
        run(g, "R0 R30 R30 L30 L30 L30")
        assertEquals("un vrai changement de sens n'est pas un parasite", 0, g.ignored)
    }

    @Test fun slowTurningIsUntouched() {
        assertEquals(0, run(KnobDebounce(), "R0 R300 L300 L300 R300 L300"))
    }
}
