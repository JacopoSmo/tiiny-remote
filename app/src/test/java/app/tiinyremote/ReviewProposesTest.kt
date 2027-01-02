package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.115: the review proposes (RecReview); nothing is written into the set without the user's Accept. */
class ReviewProposesTest {
    private val base = mapOf("chat" to listOf("a/Built", "a/Second"), "ocr" to listOf("a/Reader"))
    private fun r(task: String, id: String, why: String = "measured 9.8 here") = Rec(task, id, why)

    @Test fun `a change needs two reviewers who agree`() {
        val votes = linkedMapOf(
            "One" to mapOf("chat" to listOf(r("chat", "a/New"), r("chat", "a/Built"))),
            "Two" to mapOf("chat" to listOf(r("chat", "a/New", "LMArena 1310"))),
            "Three" to mapOf("chat" to listOf(r("chat", "a/Other"))),
        )
        val out = RecReview.outcome(base, votes)
        val p = out.proposals.single()
        assertEquals("chat", p.task)
        assertEquals(listOf("a/New", "a/Built"), p.picks.map { it.id })
        assertEquals(listOf("One", "Two"), p.by)
        assertEquals(3, p.of)
        assertEquals(listOf("a/Built", "a/Second"), p.now)
        assertFalse(p.alone)
        // Two reviewers, two different picks: nothing is proposed, and the log says so.
        val split = RecReview.outcome(base, linkedMapOf("One" to mapOf("chat" to listOf(r("chat", "a/New"))), "Two" to mapOf("chat" to listOf(r("chat", "a/Other")))))
        assertTrue(split.proposals.isEmpty())
        assertTrue("didn't agree" in split.dropped.single())
    }

    @Test fun `a reviewer who confirms the set proposes nothing`() {
        val same = mapOf("chat" to listOf(r("chat", "a/Built"), r("chat", "a/Second")), "ocr" to listOf(r("ocr", "a/Reader")))
        val out = RecReview.outcome(base, linkedMapOf("One" to same, "Two" to same))
        assertTrue(out.proposals.isEmpty() && out.dropped.isEmpty())
        // The first pick confirmed, another second pick, by both: that is the change.
        val second = mapOf("chat" to listOf(r("chat", "a/Built"), r("chat", "a/Faster", "25 tok/s against 12")))
        assertEquals(listOf("a/Built", "a/Faster"), RecReview.outcome(base, linkedMapOf("One" to second, "Two" to second)).proposals.single().picks.map { it.id })
    }

    @Test fun `one reviewer alone is proposed and marked`() {
        val p = RecReview.outcome(base, linkedMapOf("One" to mapOf("ocr" to listOf(r("ocr", "a/Better", "OmniDocBench 94.6"))))).proposals.single()
        assertTrue(p.alone)
        assertEquals(1, p.of)
    }

    @Test fun `a change without evidence is dropped`() {
        assertTrue(RecReview.evidence("OmniDocBench 94.6, #1 open"))
        assertTrue(RecReview.evidence("measured faster here"))
        assertTrue(RecReview.evidence("by your tests"))
        assertFalse(RecReview.evidence("maker's claim, unconfirmed"))
        assertFalse(RecReview.evidence("newer generation"))
        assertFalse(RecReview.evidence(""))
        val votes = linkedMapOf(
            "One" to mapOf("ocr" to listOf(r("ocr", "a/Better", "newer generation"))),
            "Two" to mapOf("ocr" to listOf(r("ocr", "a/Better", "maker's claim, unconfirmed"))),
        )
        val out = RecReview.outcome(base, votes)
        assertTrue(out.proposals.isEmpty())
        assertTrue("without evidence" in out.dropped.single())
        // One of the two who agree names it: proposed, with that reason.
        val named = RecReview.outcome(base, votes + ("Two" to mapOf("ocr" to listOf(r("ocr", "a/Better", "OmniDocBench 94.6")))))
        assertEquals("OmniDocBench 94.6", named.proposals.single().picks[0].why)
    }

    @Test fun `only what is new is looked at`() {
        val rounds = listOf(listOf("chat", "code") to listOf("a/1", "a/2"), listOf("image", "edit") to listOf("b/1"), listOf("ocr") to listOf("c/1"))
        // The first review: everything.
        assertEquals(setOf("chat", "code", "image", "edit", "ocr"), RecReview.changed(rounds, emptySet(), testsNewer = false, marksNewer = false))
        val seen = setOf("a/1", "a/2", "b/1", "c/1")
        assertTrue(RecReview.changed(rounds, seen, testsNewer = false, marksNewer = false).isEmpty())
        // A new Store model of a round's kinds: that round's functions.
        assertEquals(setOf("image", "edit"), RecReview.changed(listOf(rounds[0], listOf("image", "edit") to listOf("b/1", "b/2"), rounds[2]), seen, false, false))
        // A newer test: the functions the tests rank; a new mark: the functions marks are given for.
        assertEquals(RecRank.RANKED.toSet(), RecReview.changed(rounds, seen, testsNewer = true, marksNewer = false))
        assertEquals(RecReview.MARKED, RecReview.changed(rounds, seen, testsNewer = false, marksNewer = true))
        assertTrue(Recs.TASKS.map { it.key }.containsAll(RecReview.MARKED))
    }

    @Test fun `a proposal is kept and read back as it was`() {
        val p = RecReview.Proposal("chat", listOf(r("chat", "a/New", "9.8 against 9.0")), listOf("One", "Two"), 3, listOf("a/Built"))
        assertEquals(p, RecReview.Proposal.from(p.json()))
    }
}
