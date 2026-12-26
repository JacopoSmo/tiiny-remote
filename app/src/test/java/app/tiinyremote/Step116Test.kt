package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.116: the decision model's check of a project's passages (PassageCheck). */
class Step116Test {
    @Test fun `the set is sixteen pairs, half of them helping`() {
        assertEquals(16, PassageCheck.SET.size)
        assertEquals(8, PassageCheck.SET.count { it.helps })
        // Each question stands twice: once with a passage that helps, once with one that doesn't.
        assertTrue(PassageCheck.SET.groupBy { it.question }.values.all { l -> l.size == 2 && l.count { it.helps } == 1 })
        assertTrue(PassageCheck.SET.all { PassageCheck.state(it.question, it.passage).length < 2100 })
    }

    @Test fun `a passage goes only at a clear no, and two always stay`() {
        // 0.25 or less: goes. An unsure no (0.4) and no answer at all stay.
        assertEquals(listOf(0, 2, 3), PassageCheck.keep(listOf(0.9, 0.2, 0.4, null)))
        assertEquals(listOf(0, 1, 2), PassageCheck.keep(listOf(0.9, 0.6, 0.26)))
        // Every one a clear no: the two likeliest stay, in their order.
        assertEquals(listOf(1, 3), PassageCheck.keep(listOf(0.05, 0.2, 0.1, 0.15)))
        assertEquals(listOf(0, 2), PassageCheck.keep(listOf(0.9, 0.1, 0.2)))
        assertEquals(listOf(0), PassageCheck.keep(listOf(0.1)))
        assertTrue(PassageCheck.keep(emptyList()).isEmpty())
    }

    @Test fun `fourteen right and at most one helpful passage lost`() {
        assertTrue(PassageCheck.passed(14, 16, 1))
        assertTrue(PassageCheck.passed(16, 16, 0))
        assertFalse(PassageCheck.passed(13, 16, 0))
        assertFalse(PassageCheck.passed(14, 16, 2))
        assertFalse(PassageCheck.passed(14, 0, 0)) // never asked
        val r = DecisionRecord(1L, "v/d3", "d3", "classify", 16, 18, 0.1, 0, 7.0, passRight = 15, passAsked = 16, passLost = 0)
        assertNull(PassageCheck.whyNot(r))
        assertTrue("project search: 15 of 16 right, 0 helpful called no (passed)" in r.line())
        assertTrue("hasn't been asked" in PassageCheck.whyNot(r.copy(passAsked = 0))!!)
        assertTrue("didn't pass" in PassageCheck.whyNot(r.copy(passRight = 12))!!)
        // Kept and read back; a result from before has none.
        assertEquals(r, DecisionRecord.from(r.json()))
        assertEquals(0, DecisionRecord.from(r.copy(passAsked = 0, passRight = 0).json()).passAsked)
        assertFalse("project search" in r.copy(passAsked = 0).line())
    }

    @Test fun `the NAS is told the pairs as the app sends them`() {
        val spec = DecisionTest.spec(emptyList())
        assertEquals(16, spec.getJSONArray("passages").length())
        assertEquals(PassageCheck.GOES_AT, spec.getDouble("passage_goes_at"), 0.0)
        assertEquals(PassageCheck.INSTRUCTIONS, spec.getString("passage_instructions"))
        assertEquals("2.9.46", NasAgent.NEWEST)
    }
}
