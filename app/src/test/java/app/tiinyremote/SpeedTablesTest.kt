package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTablesTest {
    @Test fun pairsAveragedOverTheirTests() {
        val a = SpeedRecord(1, "Big", "Small", 5, 10.0, 20.0, 15.0, 0.0, 0, smallJob = 10.0, bigJob = 30.0)
        val b = SpeedRecord(2, "Big", "Small", 5, 12.0, 22.0, 25.0, 0.0, 1, smallJob = 12.0, bigJob = 32.0, note = "hot: 81 °C")
        val c = SpeedRecord(3, "Big", "Slow", 5, 10.0, 11.0, 5.0, 0.0, 0)
        val p = PairStats.of(listOf(a, b, c)).associateBy { it.small }
        val s = p.getValue("Small")
        assertEquals(11.0, s.bigRate, 1e-9)
        assertEquals(20.0, s.together, 1e-9)
        assertEquals(11.0, s.smallJob, 1e-9)
        assertEquals(2, s.tests)
        assertTrue(s.condenses)                 // 21 t/s against 11: 25% faster and more
        assertTrue(s.outliers)
        assertEquals("hot: 81 °C", s.note)
        assertFalse(p.getValue("Slow").condenses)
        assertTrue(p.getValue("Slow").smallJob.isNaN())
    }
}
