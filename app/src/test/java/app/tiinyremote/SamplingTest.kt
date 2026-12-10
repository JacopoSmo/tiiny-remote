package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplingTest {
    @Test fun parsesAndBounds() {
        val o = Sampling.parse("""{"think":5,"answer":0,"penalty":9,"long_only":true}""")!!
        assertEquals(2.0, o.think, 0.0)
        assertEquals(0.05, o.answer, 0.0) // never greedy
        assertEquals(2.0, o.penalty, 0.0)
        assertTrue(o.longOnly)
    }

    @Test fun badTextIsNothing() {
        assertNull(Sampling.parse(null))
        assertNull(Sampling.parse("{}"))
        assertNull(Sampling.parse("not json"))
    }

    @Test fun roundTrip() = assertEquals(Sampling.LONG, Sampling.parse(Sampling.LONG.json().toString()))

    @Test fun numbers() {
        assertEquals("0.93", Sampling.num(0.93))
        assertEquals("0.7", Sampling.num(0.7))
        assertEquals("1.0", Sampling.num(1.0))
    }

    @Test fun theSum() {
        assertTrue(TempTest.right("Ben pays 19.52 francs."))
        assertTrue(TempTest.right("19,52"))
        assertFalse(TempTest.right("Ben pays 39.04"))
        assertTrue(TempTest.filler().length in 15_000..25_000)
    }
}
