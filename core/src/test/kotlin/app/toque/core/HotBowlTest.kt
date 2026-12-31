package app.toque.core

import app.toque.core.cooking.HotBowl
import app.toque.core.machine.JobState
import app.toque.core.machine.Snapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HotBowlTest {
    private fun at(c: Int, cooking: Boolean = false, lid: Boolean = false, bowl: Boolean = true) =
        Snapshot(hasSample = true, bowlDetected = bowl, actualTempC = c, lidOpen = lid, jobState = if (cooking) JobState.RUNNING.name else "")

    @Test fun toldOnceAtTheEndOfAHotProgram() {
        val h = HotBowl()
        assertFalse("pas pendant la cuisson", h.feed(0, at(95, cooking = true)))
        assertTrue(h.feed(1_000, at(95)))
        assertFalse(h.feed(1_200, at(95)))
        assertFalse("couvercle ouvert juste après", h.feed(5_000, at(94, lid = true)))
        h.feed(60_000, at(90))
        assertTrue("rouvert plus tard, encore chaud", h.feed(61_000, at(88, lid = true)))
    }

    @Test fun silentWhenCold() {
        val h = HotBowl()
        h.feed(0, at(35, cooking = true))
        assertFalse(h.feed(1_000, at(35)))
        assertFalse(h.feed(2_000, at(35, lid = true)))
    }

    @Test fun staysHotUntilReallyCooler() {
        val h = HotBowl()
        h.feed(0, at(61)); assertTrue(h.hot)
        h.feed(1, at(55)); assertTrue(h.hot)
        h.feed(2, at(0, bowl = false)); assertTrue("bol retiré : toujours chaud", h.hot)
        h.feed(3, at(49)); assertFalse(h.hot)
        h.feed(4, at(55)); assertFalse(h.hot)
    }
}
