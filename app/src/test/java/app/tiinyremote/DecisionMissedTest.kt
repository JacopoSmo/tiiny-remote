package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.117: the missed pairs and messages of the Decision test's two further sets, in words. */
class DecisionMissedTest {
    @Test fun `a missed message says what was expected and what the model gave`() {
        val case = RouteCheck.SET.first { it.earlier != null && it.want == RouteCheck.FILES }
        assertEquals("(project) And for the second phase? (after: Who approved the budget of the first ph…)", case.label)
        assertEquals("(project) When does the contract end? → files expected; web 5%, files 20%, nothing 75%; the search would be left out",
            RouteCheck.missLine("(project) When does the contract end?", "files", mapOf("web" to 0.05, "files" to 0.20, "nothing" to 0.75)))
        // The first choice wrong, the search still made: said without the last part.
        assertEquals("X → files expected; web 50%, files 30%, nothing 20%", RouteCheck.missLine("X", "files", mapOf("web" to 0.5, "files" to 0.3, "nothing" to 0.2)))
        assertEquals("X → web expected; no answer", RouteCheck.missLine("X", "web", null))
        assertEquals("Q | wrong topic → doesn't help expected; yes 40%", PassageCheck.missLine("Q | wrong topic", false, 0.4))
        assertEquals("Q | P → helps expected; no answer", PassageCheck.missLine("Q | P", true, null))
        assertTrue(PassageCheck.SET.all { it.label.length <= 123 } && RouteCheck.SET.all { it.label.length <= 140 })
    }

    @Test fun `the missed ones are kept, shown and sent to the NAS by name`() {
        val r = DecisionRecord(1L, "v/d3", "d3", "classify", 18, 18, 0.1, 0, 7.0, misses = emptyList(), passRight = 15, passAsked = 16,
            routeRight = 12, routeAsked = 18, routeLost = 5, passMisses = listOf("Q | P → helps expected; yes 20%"), routeMisses = listOf("X → web expected; no answer"))
        assertEquals("• Project search: Q | P → helps expected; yes 20%\n• Web and files: X → web expected; no answer", r.missed())
        assertEquals(r, DecisionRecord.from(r.json()))
        assertTrue("d3:" in DecisionTest.missed(listOf(r)))
        // A result from 5.8.116: nothing noted, nothing claimed.
        val old = DecisionRecord.from(r.copy(passMisses = null, routeMisses = null).json())
        assertNull(old.routeMisses)
        assertEquals("", old.missed())
        // The trial of 5.8.118 is over: its result is no longer kept or sent for.
        assertEquals(false, DecisionTest.spec(emptyList()).has("probe"))
        assertEquals("2.10.3", NasAgent.NEWEST)
        val spec = DecisionTest.spec(emptyList())
        assertEquals(RouteCheck.SET[0].label, spec.getJSONArray("routes").getJSONArray(0).getString(2))
        assertEquals(PassageCheck.SET[0].label, spec.getJSONArray("passages").getJSONArray(0).getString(2))
    }
}
