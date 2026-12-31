package app.toque.core

import app.toque.core.machine.SettleTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettleTimerTest {
    @Test fun measuresTheClimb() {
        val t = SettleTimer()
        assertNull(t.feed(0, 0))
        for ((ms, g) in listOf(1000L to 60, 1200L to 140, 1400L to 190, 1600L to 200, 1800L to 200)) assertNull(t.feed(ms, g))
        val s = t.feed(2600, 200)!!
        assertEquals(200, s.grams)
        assertEquals(600L, s.ms)
        assertNull("une seule fois", t.feed(3600, 200))
    }

    @Test fun noiseAtRestIsNotAWeighing() {
        val t = SettleTimer()
        for (i in 0..50) assertNull(t.feed(i * 200L, i % 3))
        assertNull(t.last)
    }

    @Test fun aSpikeThatComesBackIsNotAWeighing() {
        val t = SettleTimer()
        t.feed(0, 0); t.feed(200, 300); t.feed(400, 0)
        assertNull(t.feed(1400, 0))
        assertEquals(-50, run { t.feed(2000, -50); t.feed(3000, -50) }!!.grams)
    }
}
