package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.90: where a test runs, and a run button's time with pictograms only. */
class RunsOnTest {
    @Test fun theTimeOfARunButtonIsItsTag() {
        // 22 Dec 2026, Labels on "pictograms only": Create's image button showed its pictogram and no time.
        assertEquals("about 3 min 18 s", runTag("Generate  ·  about 3 min 18 s"))
        assertEquals("~5 min", runTag("Apply edit  ·  ~5 min"))
        assertEquals("~2 min", runTag("Make video  ·  ~2 min"))
        assertEquals("12 pages", runTag("Read text  ·  12 pages"))
        assertNull(runTag("Make video"))
        assertNull(runTag("Speak"))
    }

    @Test fun aTestRunsOnTheNasUnlessThePhoneWasChosen() {
        assertTrue(TestWhere.nas("memory", true))        // set up, nothing chosen: the NAS, as until 5.8.89
        assertTrue(!TestWhere.nas("memory", false))      // no agent: the phone
        TestWhere.set("memory", "phone")
        assertTrue(!TestWhere.nas("memory", true))
        assertTrue(TestWhere.nas("reuse", true))         // chosen per test
        TestWhere.set("memory", "nas")
        assertTrue(TestWhere.nas("memory", true))
    }
}
