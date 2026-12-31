package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.126: Scientific work as a function; "abliterated", "heretic" and "uncensored" models are candidates everywhere. */
class Step126Test {
    private fun m(id: String, type: String = "Text Generation") = StoreModel(id = id, name = id.substringAfterLast('/'), type = type, params = "27B", npuUsage = 50.0,
        sizeBytes = 17_000_000_000L, desc = "", input = "text", output = "text", supported = listOf("Reasoning"), thinks = true, versionLabel = "20261201", contextWindow = 128_000)

    @Test fun `Scientific work is a function of the chat round, named by the review`() {
        val task = Recs.TASKS.first { it.key == "science" }
        assertEquals("Scientific work", task.label)
        assertTrue("GPQA Diamond" in task.bench && "SciCode" in task.bench)
        assertFalse(task.kept)
        assertTrue("science" in Recs.ROUNDS[0].first)
        // 5.8.141: Scientific work has built-in picks (Step141Test).
        assertTrue(Recs.NO_BUILT_IN.isEmpty())
        // 5.8.153: the Science test ranks it (Step153Test).
        assertTrue("science" in RecRank.RANKED)
        assertEquals(RecChapters.AGREE, RecChapters.of("science", tested = false))
        // A first pick where the set has none is a change like any other: two who agree, with a figure.
        val votes = mapOf(
            "A" to mapOf("science" to listOf(Rec("science", "x/Sci", "GPQA Diamond 71.2"))),
            "B" to mapOf("science" to listOf(Rec("science", "x/Sci", "best at science"))),
        )
        val out = RecReview.outcome(emptyMap(), votes)
        assertEquals(1, out.proposals.size)
        assertEquals("x/Sci", out.proposals[0].picks[0].id)
        assertEquals(emptyList<String>(), out.proposals[0].now)
    }

    @Test fun `every Store model of a round's kinds is a candidate`() {
        val store = listOf(m("a/Plain-27B"), m("h/Ornith-35B-abliterated-Turbo"), m("t/Qwen-heretic"), m("o/Qwen4-Uncensored"))
        val round = Recs.rounds(store, "").first()
        for (one in store) assertTrue(one.id, one.id in round.prompt)
        assertFalse("never picked" in Recs.SYSTEM)
        assertFalse(Regex("(?i)abliterat|heretic|uncensor").containsMatchIn(Recs.SYSTEM))
    }

    @Test fun `the review's question has a number, and the agent is 2_9_50`() {
        assertEquals(2, Recs.RULES)
        assertEquals("2.9.60", NasAgent.NEWEST)
    }
}
