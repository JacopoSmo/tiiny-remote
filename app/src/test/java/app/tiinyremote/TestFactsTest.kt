package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.103: missed questions, a tool's arguments in their own block, and the service version of the results. */
class TestFactsTest {
    private val tools = QualityMath.TASKS.first { it.id == "tools" }.check
    private fun score(answer: String) = QualityCheck.score(tools, answer)!!.first

    @Test fun argumentsInTheirOwnBlockAreRightToo() {
        assertEquals(10, score("""{"tool": "weather", "city": "Lugano", "date": "2026-03-07"}"""))
        assertEquals(10, score("""{"tool": "weather", "arguments": {"city": "Lugano", "date": "2026-03-07"}}"""))
        assertEquals(10, score("""{"tool": "weather", "parameters": {"city": "Lugano", "date": "2026-03-07"}}"""))
        assertEquals(9, score("```json\n{\"tool\": \"weather\", \"arguments\": {\"city\": \"Lugano\", \"date\": \"2026-03-07\"}}\n```"))
        // A wrong day, a missing city, another tool or an argument too many still cost.
        assertEquals(8, score("""{"tool": "weather", "arguments": {"city": "Lugano", "date": "2026-03-06"}}"""))
        assertEquals(8, score("""{"tool": "weather", "arguments": {"date": "2026-03-07"}}"""))
        assertEquals(8, score("""{"tool": "set_timer", "arguments": {"city": "Lugano", "date": "2026-03-07"}}"""))
        assertEquals(9, score("""{"tool": "weather", "arguments": {"city": "Lugano", "date": "2026-03-07", "unit": "C"}}"""))
        // Any other block isn't the arguments; a task without a tool is checked as before.
        assertEquals(5, score("""{"tool": "weather", "answer": {"city": "Lugano", "date": "2026-03-07"}}"""))
        assertTrue(QualityCheck.score("json={\"room\":\"A\"}", """{"arguments": {"room": "A"}}""")!!.first < 10)
    }

    @Test fun anOldToolMarkIsNamed() {
        val old = QualityRecord(1, "A", "J", 9.0, 5.0, mapOf("tools" to 5.0, "summary" to 4.0))
        assertTrue(old.oldToolMark("tools"))
        assertFalse(old.oldToolMark("summary"))
        assertFalse(old.copy(perTask = mapOf("tools" to 10.0)).oldToolMark("tools"))
        val new = QualityRecord.from(old.copy(toolRule = true).json())
        assertTrue(new.toolRule)
        assertFalse(new.oldToolMark("tools"))
        assertFalse(QualityRecord.from(old.json()).toolRule)
    }

    @Test fun missedQuestionsAreKept() {
        val r = DecisionRecord(1, "d", "d3-lite", "classify", 16, 18, 0.1, 1, 7.0, 5, 0, v = 2, misses = listOf(
            DecisionMiss("Is 221 a prime number? Show why.", "high", "medium"), DecisionMiss("ok thx", "low", "")))
        val back = DecisionRecord.from(r.json())
        assertEquals(r.misses, back.misses)
        assertEquals("• Is 221 a prime number? Show why. → High expected, Medium given\n• ok thx → Low expected, no rating given", back.missed())
        // As the NAS agent sends them; a result from before has none noted, which isn't "none missed".
        val nas = DecisionRecord.from(JSONObject("""{"id":"a","name":"A","kind":"chat","right":17,"asked":18,"npu":56,"misses":[["Prove it","high","low"]]}"""))
        assertEquals(listOf(DecisionMiss("Prove it", "high", "low")), nas.misses)
        assertTrue("(too big for a decision model)" in nas.line())
        assertNull(DecisionRecord.from(JSONObject("""{"id":"a","name":"A","right":17,"asked":18}""")).misses)
        assertEquals("d3-lite:\n" + r.missed(), DecisionTest.missed(listOf(r, r.copy(id = "e", name = "E", misses = emptyList()))))
    }

    private fun seen(vararg s: Pair<Long, String>) = s.map { OsSeen.Seen(it.first, it.second) }

    @Test fun aVersionIsKnownBetweenTwoEqualSightings() {
        val l = seen(10L to "0.1.63", 20L to "0.1.64", 30L to "0.1.64")
        assertEquals("0.1.64", OsSeen.at(25, l))
        assertEquals("0.1.64", OsSeen.at(30, l))
        assertEquals("", OsSeen.at(15, l))   // updated somewhere in between
        assertEquals("", OsSeen.at(5, l))
        assertEquals("", OsSeen.at(31, l))   // nothing seen since
        // Of a run with one version only its ends stay, whatever order they come in.
        assertEquals(seen(1L to "a", 5L to "a", 6L to "b"), OsSeen.tidy(seen(6L to "b", 3L to "a", 1L to "a", 5L to "a", 4L to "a")))
    }

    @Test fun theLogsSystemTestsAreSightings() {
        fun e(ms: Long, text: String, type: String = "Test") = LogEntry(ms, type, text, false, "08:17:54")
        val l = OsSeen.fromLog(listOf(
            e(3, "System test (24 Dec 08:17): 20 ✓ · 0 ✗ · 1 —\n✓ Tiiny (address, API key): accepted\n✓ TiinyOS service: 0.1.64\n✓ Unlock Tiiny: unlocked"),
            e(2, "System test (23 Dec 06:49): 17 ✓\n⬆ TiinyOS service: 0.1.63; 0.1.64 is available"),
            e(1, "System test (22 Dec 06:49): 17 ✓\n✓ TiinyOS service: 0.1.60 or newer"),
            e(4, "✓ TiinyOS service: 0.9.9", "Chat"),
        ))
        assertEquals(seen(3L to "0.1.64", 2L to "0.1.63"), l)
    }

    /** 5.8.104: the window "Not enough NPU room" names the NAS's job, by what its agent can do. */
    @Test fun theSwapNamesTheNasJob() {
        val new = NasNow.swapWarn("Reference · 12 models", true)
        assertTrue(new, new.startsWith("\"Reference · 12 models\" is running on the NAS now."))
        assertTrue("loads its model again" in new)
        assertFalse("incomplete" in new)
        assertTrue("incomplete" in NasNow.swapWarn("Reference · 12 models", false))
    }

    @Test fun theAgentsWordComesFirst() {
        assertEquals("0.1.64", OsSeen.of(JSONObject("""{"os":"0.1.64"}"""), 5))
        assertEquals("", OsSeen.of(JSONObject("""{"os":""}"""), 5))   // updated while the test ran
        assertEquals("0.1.64", OsSeen.versionIn(JSONObject("""{"data":{"versions":{"current":"0.1.64"}}}""")))
        assertNull(OsSeen.versionIn(JSONObject("""{"data":{}}""")))
    }
}
