package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.114: a model that doesn't think in the Temperature test has a result of its own. */
class TempNoThinkingTest {
    private fun run(reasoned: Boolean, why: String? = null) = TempTest.Run(20.0, true, why, reasoned = reasoned)
    private fun quiet(name: String) = TempTest.Phase(name, run(false), run(false, "wrote on"))

    @Test fun noThinkingInAnyTaskIsAResult() {
        val r = TempTest.build("m", "M", 0.93, 0.7, listOf(quiet("Short question"), quiet("Long conversation"), quiet("Longer task")), stopped = false)
        assertEquals("nothink", r.verdict)
        assertTrue(r.settled)
        assertEquals("didn't think", r.works)
        assertTrue("didn't think in this test" in r.report)
        // 5.8.115: one such run doesn't settle the model; three do, and a real verdict does at once.
        val os = r.os
        assertFalse(TempRecord.through(listOf(r), "m", os))
        assertFalse(TempRecord.through(listOf(r, r), "m", os))
        assertTrue(TempRecord.through(listOf(r, r, r), "m", os))
        assertEquals(2, TempRecord.quietRuns(listOf(r, r), "m", os))
        assertTrue(TempRecord.through(listOf(r, r.copy(verdict = "no")), "m", os))
        assertFalse(TempRecord.through(listOf(r, r, r), "other", os))
        assertFalse("didn't get far enough" in r.report)
    }

    @Test fun aFailedOrStoppedTestStaysOpen() {
        val failed = TempTest.build("m", "M", 0.93, 0.7, listOf(quiet("Short question"), TempTest.Phase("Long conversation", run(false, "HTTP 500"))), stopped = false)
        assertEquals("none", failed.verdict)
        assertFalse(failed.settled)
        assertEquals("stopped", TempTest.build("m", "M", 0.93, 0.7, listOf(quiet("Short question")), stopped = true).verdict)
        assertEquals("none", TempTest.build("m", "M", 0.93, 0.7, emptyList(), stopped = false).verdict)
    }

    @Test fun anEarlierResultIsReadAgain() {
        val old = "Temperature test · M · thinking 0.93 · answer 0.7\n" +
            "Short question: one request 34 s (right); the model didn't think, so there's nothing to split.\n" +
            "Longer task: one request 54 s (right); the model didn't think, so there's nothing to split.\n" +
            "No verdict: the test didn't get far enough."
        assertEquals("nothink", TempRecord.verdictOf("none", old))
        assertEquals("none", TempRecord.verdictOf("none", old + "\nLong conversation: the request failed (HTTP 500)."))
        assertEquals("none", TempRecord.verdictOf("none", "Temperature test · M\nCouldn't be tested: lost"))
        assertEquals("works", TempRecord.verdictOf("works", old))
    }

    @Test fun oneWayOfWritingDatesNumbersAndDurations() {
        assertEquals("d MMM HH:mm", DAY_TIME)
        assertEquals("1 Jan 00:00", dayTime(java.util.GregorianCalendar(2026, 0, 1, 0, 0).timeInMillis, java.util.Locale.ENGLISH))
        assertEquals("9.5", n1(9.5)); assertEquals("—", n1(Double.NaN))
        assertEquals("9.5", SpeedMath.f(9.5)); assertEquals("—", ModelStatsMath.n1(Double.NaN))
        assertEquals("24 s", fmtSec(24)); assertEquals("1 min 5 s", fmtSec(65)); assertEquals("2 min", fmtSec(120))
        assertEquals("1 h 5 min", fmtSec(3900))
    }

    @Test fun anUnrunSetIsSaidInOneSentence() {
        assertTrue(FRESH_UNRUN.length <= 260)
        assertTrue("run it first" in FRESH_UNRUN && FRESH_WHOLE_HINT in FRESH_UNRUN)
    }
}
