package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.144: a stop by the user ends the making of a Quality set; no check of a reply without tasks; why it was unusable. */
class SetWriterFaultsTest {
    private fun task(id: String) = """{"id": "$id", "title": "T", "prompt": "A prompt long enough to count as one.", "rubric": "A rubric long enough."}"""
    private fun set(n: Int) = (1..n).joinToString(", ", "[", "]") { task("t$it") }

    @Test fun `a readable reply has no fault`() {
        assertNull(QualityMath.freshFault(set(5)))
        assertNull(QualityMath.freshFault("Here they are:\n```json\n${set(4)}\n```"))
        assertNull(QualityMath.freshFault(set(1), min = 1))
    }

    @Test fun `why a reply is unusable is said`() {
        assertEquals("the reply was empty", QualityMath.freshFault("  "))
        assertEquals("the reply was empty", QualityMath.freshFault("<think>long thoughts</think>"))
        val none = "I can't write tasks tonight."
        assertEquals("it holds no list at all (${none.length} characters of other text)", QualityMath.freshFault(none))
        val cut = set(5).dropLast(40)
        assertEquals("its list breaks off before its end (${fmtTokens(cut.length)} characters): the answer was cut off or stopped", QualityMath.freshFault(cut))
        assertTrue(QualityMath.freshFault("[{\"id\": \"a\" \"prompt\": 1}]")!!.startsWith("its list isn't valid JSON"))
        val min = QualityMath.GRADED.size - 2
        assertEquals("its list holds only 1 usable task of 1 (each needs a prompt and a rubric; at least $min are needed)", QualityMath.freshFault(set(1)))
        assertEquals("its list holds no usable tasks of 1 (each needs a prompt and a rubric; at least 1 are needed)",
            QualityMath.freshFault("""[{"id": "a", "prompt": "short", "rubric": "r"}]""", min = 1))
    }

    @Test fun `the sentence for the page names the writer and the reason`() {
        val whole = QualityMath.freshUnusable("DaisyRose", "no list here", whole = true)
        assertEquals("DaisyRose's reply had no usable set of tasks: it holds no list at all (12 characters of other text). Try again, or with another model.", whole)
        assertFalse(QualityMath.freshKept(whole))
        val part = QualityMath.freshUnusable("Arete", "", whole = false)
        assertEquals("Arete's reply had no usable tasks: the reply was empty. The tasks stay as they are.", part)
        assertFalse(QualityMath.freshKept(part))
    }

    @Test fun `a stop by hand counts for its model and from its step on`() {
        UserStop.forget()
        val began = 1_000L
        assertFalse(UserStop.since(began, "Q/Checker"))
        UserStop.mark("Q/Checker", now = 999L)      // before the step began: not this step's stop
        assertFalse(UserStop.since(began, "Q/Checker"))
        UserStop.mark("Q/Other", now = 1_500L)       // another model unloaded: no stop of this one
        assertFalse(UserStop.since(began, "Q/Checker"))
        UserStop.mark("Q/Checker", now = 1_600L)
        assertTrue(UserStop.since(began, "Q/Checker"))
        UserStop.forget()
        UserStop.mark(now = 1_700L)                  // Interrupt, Unload all: every model
        assertTrue(UserStop.since(began, "Q/Checker"))
        assertTrue(UserStop.since(began, "Q/Writer"))
        UserStop.forget()
        assertFalse(UserStop.since(began, "Q/Checker"))
    }

    @Test fun `the page's stop shows while the set is written and while it is checked`() {
        assertTrue(freshMaking("Writing: DaisyRose is loading…"))
        assertTrue(freshMaking("Checking: Arete works the new tasks through (a few minutes)…"))
        assertFalse(freshMaking("A new Quality set: 3 tasks by DaisyRose"))
        assertFalse(freshMaking("Stopped: nothing changed."))
        assertFalse(freshMaking(null))
    }

    @Test fun `the agent is told that the check needs a list`() {
        assertEquals("2.10.3", NasAgent.NEWEST)
    }
}
