package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.153: the Science test of its own: what a model still owes, what a tap asks, its statistics and its ranking. */
class ScienceSectionTest {
    private val all = ScienceBank.ITEMS
    private fun id(i: String) = all.first { it.id == i }.taskId

    /** A result: the first 35 questions (or all 50), with [wrong] wrong and [none] without a mark. */
    private fun rec(model: String, first35: Boolean, wrong: Set<String> = emptySet(), none: Set<String> = emptySet(), at: Long = 1L, secs: Double = 100.0) = QualityRecord(
        at, model, CHECKED_BY, 5.0, secs,
        all.filter { !first35 || it.id !in ScienceBank.ADDED }.associate { it.taskId to (if (it.id in none) Double.NaN else if (it.id in wrong) 1.0 else 10.0) },
        set = QualityMath.SCIENCE,
    )

    @Test fun `a result of the first 35 owes the 15 new questions and nothing else`() {
        assertEquals(ScienceBank.ADDED.map { id(it) }.toSet(), ScienceMath.open(rec("A", first35 = true)).toSet())
        assertEquals(50, ScienceMath.open(null).size)
        assertTrue(ScienceMath.open(rec("A", first35 = false)).isEmpty())
        // An answer the app couldn't read has no mark: it stays open.
        assertEquals(listOf(id("S3")), ScienceMath.open(rec("A", first35 = false, none = setOf("S3"))))
    }

    @Test fun `one tap asks the open questions of the models that have a result, the others all`() {
        val p = ScienceMath.plan(listOf("a" to rec("A", true), "b" to null, "c" to rec("C", false), "d" to rec("D", true, none = setOf("O5"))))
        assertEquals(listOf("a", "d"), p.part)
        assertEquals(16, p.partTasks.size)                       // the 15 new ones and O5
        assertEquals(listOf("b", "c"), p.full)                   // no result; nothing open (asked anew)
        assertEquals("A tap now: 2 models answer the 16 open questions; the other answers stay. The next tap sends the other 2 models, for all 50.", ScienceMath.said(p, 0))
        val one = ScienceMath.plan(listOf("b" to null))
        assertEquals("A tap now: 1 model answers all 50 questions. 1 chosen model is at the NAS already and not sent again.", ScienceMath.said(one, 1))
        assertEquals("", ScienceMath.said(ScienceMath.plan(emptyList()), 0))
    }

    @Test fun `the statistics count right, wrong and open, the most right first`() {
        val rows = ScienceMath.rows(listOf(
            rec("Old", true, at = 1), rec("B", false, wrong = setOf("P1", "C4"), at = 2), rec("A", false, wrong = setOf("O5"), none = setOf("S9"), at = 3, secs = 50.0),
            rec("B", true, at = 1), rec("Other", false).copy(set = QualityMath.REFERENCE),
        ))
        assertEquals(listOf("A", "B", "Old"), rows.map { it.model })
        assertEquals(listOf(48, 48, 35), rows.map { it.right })    // A before B: equal, and quicker
        assertEquals(listOf("P1", "C4"), rows[1].wrong)
        assertEquals(listOf("S9"), rows[0].open)
        assertEquals(listOf(true, true, false), rows.map { it.current })
        assertEquals("Most right: A, 48 of 49 counted", ScienceMath.best(rows))
        assertNull(ScienceMath.best(emptyList()))
        val text = ScienceMath.text(rows)
        assertTrue("A: 48 right of 49 counted · wrong: O5 · open: S9 · 50.0 s per answer" in text)
        assertTrue("Old: 35 right of 35 counted · open: 15 questions" in text)
    }

    private fun t(id: String, right: Int, sec: Double = 100.0) = RecRank.Tested(id, id, scienceRight = right, scienceSec = sec)

    @Test fun `three right answers are a clear gap, less is a tie the clearly quicker wins`() {
        assertEquals(3, ScienceMath.GAP)
        val pick = t("pick", 44)
        assertEquals("best", RecRank.scienceBest(listOf(pick, t("best", 47, 300.0)), pick)?.id)             // a clear gap: slower, and first all the same
        assertNull(RecRank.scienceBest(listOf(pick, t("near", 46)), pick))                                    // two apart, as quick: tied, the pick stays
        assertEquals("quick", RecRank.scienceBest(listOf(pick, t("quick", 43, 80.0)), pick)?.id)             // tied and clearly quicker
        assertNull(RecRank.scienceBest(listOf(pick, t("abit", 45, 95.0)), pick))                              // quicker by 5%: inside the band
        assertNull(RecRank.scienceBest(listOf(pick, t("untested", -1, 10.0)), pick))                          // no result that counts
        // Above the pick by a clear gap, two tied: the quicker of those.
        assertEquals("b", RecRank.scienceBest(listOf(pick, t("a", 49, 200.0), t("b", 48, 150.0)), pick)?.id)
    }

    @Test fun `Scientific work is picked and worded by the Science test`() {
        val base = mapOf("science" to listOf("pick", "second"))
        val picks = RecRank.picks(listOf(t("pick", 44), t("second", 47)), base, "x")
        assertEquals("second", picks.getValue("science").id)
        assertEquals("by your tests: 47 of 50 right in the Science test (the set's pick pick: 44)", picks.getValue("science").why)
        val kept = RecRank.confirmed(listOf(t("pick", 46), t("second", 47)), base, "x", emptySet())
        assertEquals("by your tests: 46 of 50 right in the Science test; none you tested is clearly better", kept.getValue("science").why)
        // A pick without a result that counts: the set stands.
        assertNull(RecRank.picks(listOf(t("pick", -1), t("second", 50)), base, "x")["science"])
        assertTrue("science" in RecRank.RANKED)
    }

    @Test fun `Science is a part of the Tests page and no choice under Tasks`() {
        assertTrue("science" in TEST_PARTS)
        assertEquals("Test" to null, StartLook.typeOf("sciencetest"))
        for (i in all.filter { it.id in ScienceBank.ADDED }) assertEquals(i.id, ScienceCheck.Outcome.RIGHT, ScienceCheck.judge(i, "Work.\nANSWER: " + ScienceCheck.shown(i.ref)).outcome)
        // A wrong turn is named.
        assertTrue("rule of three" in ScienceCheck.judge(all.first { it.id == "S9" }, "ANSWER: 2.5").why)
    }
}
