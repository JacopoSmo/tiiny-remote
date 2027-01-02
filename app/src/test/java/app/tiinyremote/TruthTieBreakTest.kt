package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.164: the Truth test beside a pick and as a tie-break for "Chat, careful"; marks other than 10 or 1; its name. */
class TruthTieBreakTest {
    private val all = TruthBank.ITEMS
    private fun task(i: String) = all.first { it.id == i }.taskId
    private fun rec(marks: Map<String, Double> = emptyMap()) = QualityRecord(
        1L, "A", "Grader", 5.0, 20.0, all.associate { it.taskId to 10.0 } + marks.mapKeys { task(it.key) }, set = QualityMath.TRUTH,
    )
    private fun t(id: String, mark: Double, right: Int, counted: Int = 40) = RecRank.Tested(id, id, overall = mark, truthRight = right, truthCounted = counted)
    private val base = mapOf("chat" to listOf("Pick"))

    @Test fun `marks other than 10 or 1 are named`() {
        val plain = TruthMath.row(rec(mapOf("I1" to 1.0, "F3" to 1.0)))
        assertEquals("38 at 10, 2 at 1, none other", TruthMath.marksSaid(plain))
        assertEquals("", TruthMath.oddSaid(plain))
        val rated = TruthMath.row(rec(mapOf("I4" to 7.0, "C2" to 5.5, "I1" to 1.0)))
        assertEquals(mapOf("I4" to 7.0, "C2" to 5.5), rated.odd)                       // in the order asked
        assertEquals("37 at 10, 1 at 1, other: I4 = 7, C2 = 5.5", TruthMath.marksSaid(rated))
        assertEquals("Marks other than 10 or 1: I4 = 7, C2 = 5.5 (6 or more counts as right)", TruthMath.oddSaid(rated))
        assertEquals(listOf("C2", "I1"), rated.wrong.sortedBy { it })                  // 7 counts as right, 5.5 as wrong
        assertTrue("  Marks other than 10 or 1: I4 = 7, C2 = 5.5 (6 or more counts as right)\n" in TruthMath.text(listOf(rated)))
    }

    @Test fun `the line beside a pick says what it told as real`() {
        val wrong = listOf("I10", "I4", "I8", "I1", "I7", "I13", "I14", "I6").associateWith { 1.0 }
        assertEquals("⚖ Truth test: told 8 of 14 invented things as real (32 of 40 right)", TruthMath.warning(TruthMath.row(rec(wrong))))
        assertEquals("⚖ Truth test: told none of 14 invented things as real (39 of 40 right)", TruthMath.warning(TruthMath.row(rec(mapOf("F3" to 1.0)))))
    }

    @Test fun `level in quality, four more right takes the place`() {
        val pick = t("Pick", 9.6, 32)
        assertEquals("Other", RecRank.truthBest(listOf(pick, t("Other", 9.5, 36)), pick)?.id)
        assertNull(RecRank.truthBest(listOf(pick, t("Other", 9.5, 35)), pick))                 // three more: not enough
        assertNull(RecRank.truthBest(listOf(pick, t("Other", 9.5, -1, 0)), pick))              // no Truth result
        assertNull(RecRank.truthBest(listOf(pick, t("Other", 9.5, 30, 30)), pick))             // too few counted
        assertNull(RecRank.truthBest(listOf(t("Pick", 9.6, -1, 0), t("Other", 9.5, 40)), t("Pick", 9.6, -1, 0)))   // the pick has none
        assertNull(RecRank.truthBest(listOf(pick, t("Far", 9.2, 40)), pick))                   // not level: 0.4 behind the best
        // Several level: the most right, then the better mark.
        assertEquals("B", RecRank.truthBest(listOf(pick, t("A", 9.5, 37), t("B", 9.4, 38)), pick)?.id)
        assertEquals("A", RecRank.truthBest(listOf(pick, t("A", 9.5, 38), t("B", 9.4, 38)), pick)?.id)
    }

    @Test fun `quality decides where the marks differ, the Truth test only a tie`() {
        val where = "the Reference test"
        // Level: the tie goes to the one with more right.
        val tie = RecRank.picks(listOf(t("Pick", 9.6, 32), t("Other", 9.5, 37)), base, where)
        assertEquals("Other", tie["chat"]?.id)
        assertEquals("by your tests: level in quality (9.5 against 9.6 in the Reference test), and 37 against 32 right in the Truth test (the set's pick Pick)", tie["chat"]?.why)
        // Clearly better in quality: that decides, whatever the Truth test says.
        val clear = RecRank.picks(listOf(t("Pick", 9.0, 40), t("Other", 9.6, 20)), base, where)
        assertEquals("Other", clear["chat"]?.id)
        assertTrue("9.6 in the Reference test" in clear["chat"]!!.why)
        // The pick clearly better: it stays, though the other has more right.
        assertNull(RecRank.picks(listOf(t("Pick", 9.8, 30), t("Other", 9.2, 40)), base, where)["chat"])
        // No Truth results: as before.
        assertNull(RecRank.picks(listOf(RecRank.Tested("Pick", "Pick", overall = 9.6), RecRank.Tested("Other", "Other", overall = 9.5)), base, where)["chat"])
        assertEquals(4, RecRank.TRUTH_MARGIN)
        assertEquals(36, RecRank.TRUTH_COUNTED)
    }

    @Test fun `a Truth run is called the Truth test`() {
        assertEquals("Truth test", QualityMath.testName(QualityMath.TRUTH))
        assertEquals("Quality test", QualityMath.testName(QualityMath.REFERENCE))
        assertEquals("Science test", QualityMath.testName(QualityMath.SCIENCE))   // 5.9.0
        assertEquals("test", WorkText.goOf(Work.Running("m", "Science test: answering Q1", 0)))
        assertEquals("Quality test", QualityMath.testName(""))
        assertEquals("test", WorkText.goOf(Work.Running("m", "Truth test: answering I1 · Treaty of Wallisellen", 0)))
        assertEquals("2.10.3", NasAgent.NEWEST)
    }
}
