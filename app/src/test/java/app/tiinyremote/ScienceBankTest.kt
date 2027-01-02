package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.142: the Science questions (bank 2.0) as a set the app checks. */
class ScienceBankTest {
    private fun item(id: String) = ScienceBank.item(id)!!
    private fun judge(id: String, answer: String) = ScienceCheck.judge(item(id), answer)

    @Test fun `the bank has its 50 questions, nine a field and five beside`() {
        assertEquals(50, ScienceBank.ITEMS.size)
        assertEquals(50, ScienceBank.ITEMS.map { it.id }.distinct().size)
        assertEquals(15, ScienceBank.ADDED.size)
        assertTrue(ScienceBank.ITEMS.map { it.id }.containsAll(ScienceBank.ADDED))
        assertEquals(mapOf("Physics" to 9, "Chemistry" to 9, "Life sciences" to 9, "Medicine and pharmacy" to 9, "Statistics and methods" to 9, "Breadth" to 5),
            ScienceBank.ITEMS.groupingBy { it.field }.eachCount())
        // Every question has one way of being right, and only one.
        for (i in ScienceBank.ITEMS) assertEquals(i.id, 1, listOf(i.rel > 0, i.abs > 0, i.exact).count { it })
        assertEquals(setOf("M2", "S3", "O5", "S7"), ScienceBank.ITEMS.filter { it.exact }.map { it.id }.toSet())
        // His choice A: 2% where the reckoning in the head dominates.
        assertEquals(setOf("C4", "O2", "P6", "M3", "O4", "P9", "C7"), ScienceBank.ITEMS.filter { it.rel == 0.02 }.map { it.id }.toSet())
        assertEquals(0.003, item("C1").rel, 0.0)
        assertEquals(0.05, item("O3").abs, 0.0)
    }

    @Test fun `the reference values are the bank's`() {
        val want = mapOf("P1" to 6561.7, "P2" to 1099.06, "P3" to 3.73947e7, "P4" to 1.59577, "P5" to 83.6334, "P6" to 58.6106,
            "C1" to 0.892942, "C2" to 52.8965, "C3" to 195.455, "C4" to 2.53892e7, "C5" to 0.188891, "C6" to 18.000,
            "B1" to 48.9665, "B2" to 50.0, "B3" to 0.175026, "B4" to 111.667, "B5" to 94.1176, "B6" to 4.53173,
            "M1" to 59.5041, "M2" to 16.0, "M3" to 5.77115, "M4" to 7.08304, "M5" to 1.65796, "M6" to 86.8633,
            "S1" to 3.7152, "S2" to 51.5224, "S3" to 63.0, "S4" to 2.40832, "S5" to 13.3333, "S6" to 0.79,
            "O1" to 0.202041, "O2" to 30.8010, "O3" to -7.0, "O4" to 288.064, "O5" to 4.0,
            // 5.8.153, as in the draft he accepted on 29 Dec 2026.
            "P7" to 6.43197, "P8" to -2.0, "P9" to 10.4865, "C7" to 15.6841, "C8" to 6.72288, "C9" to 90.6636,
            "B7" to 71.875, "B8" to -67.3262, "B9" to 69.0504, "M7" to 20.0, "M8" to 1.75, "M9" to 0.428889,
            "S7" to 7.0, "S8" to 1.49666, "S9" to 2.46554)
        assertEquals(want.keys, ScienceBank.ITEMS.map { it.id }.toSet())
        for ((id, v) in want) assertEquals(id, v, item(id).ref, Math.abs(v) * 3e-5)
        // No trap lies within a question's own tolerance of the right number.
        for (i in ScienceBank.ITEMS) for ((v, _) in i.traps) assertTrue(i.id, Math.abs(v - i.ref) > maxOf(i.abs, i.rel * Math.abs(i.ref)) * 2)
    }

    @Test fun `every question is asked with the instruction and the constants`() {
        val tasks = QualityMath.SCIENCE_SET.tasks
        assertEquals(50, tasks.size)
        assertTrue(QualityMath.allChecked(tasks))
        for (t in tasks) {
            assertTrue(t.prompt.startsWith(ScienceBank.INSTRUCTION))
            assertTrue(ScienceBank.CONSTANTS in t.prompt)
            assertTrue(QualityCheck.known(t.check))
        }
        assertEquals("science-2.0", QualityMath.SCIENCE)
        assertTrue(QualityMath.isScience(QualityMath.SCIENCE))
        assertFalse(QualityMath.isScience(QualityMath.REFERENCE))
        assertEquals("sci_p1", item("P1").taskId)
    }

    @Test fun `the ANSWER line is read in the ways models write a number`() {
        fun one(line: String) = ScienceCheck.numbers(line).single()
        assertEquals(6561.7, one(" 6561.7"), 1e-9)
        assertEquals(6561.7, one("6,561.7 m"), 1e-9)
        assertEquals(37394700.0, one("37,394,700"), 1e-6)
        assertEquals(37394700.0, one("37 394 700 disintegrations"), 1e-6)
        assertEquals(3.74e7, one("3.74e7"), 1.0)
        assertEquals(3.74e7, one("3.74 × 10^7"), 1.0)
        assertEquals(3.74e7, one("3.74×10⁷"), 1.0)
        assertEquals(3.74e7, one("\$3.74 \\times 10^{7}\$"), 1.0)
        assertEquals(1.8e-8, one("1.8 x 10^-8"), 1e-15)
        assertEquals(1e7, one("10^7"), 1e-3)
        assertEquals(-7.0, one("−7.0 percentage points"), 1e-9)
        assertEquals(0.892942, one("0,892942 V"), 1e-9)
        assertEquals(26.9, one("**26.9%**"), 1e-9)
        assertEquals(2, ScienceCheck.numbers("between 5 and 6").size)
        assertEquals(0, ScienceCheck.numbers("unknown").size)
        assertEquals(" 42", ScienceCheck.answerLine("work\nANSWER: 42"))
        assertEquals(" 42**", ScienceCheck.answerLine("**ANSWER: 42**"))
        assertEquals(" 7", ScienceCheck.answerLine("ANSWER: 5\nwait\nFinal answer: 7"))
        assertNull(ScienceCheck.answerLine("The result is 42."))
        assertEquals("42", ScienceCheck.answerLine("ANSWER:\n\n42"))
    }

    @Test fun `right, wrong, not readable and not answered are four outcomes`() {
        assertEquals(ScienceCheck.Outcome.RIGHT, judge("P1", "γ = 10.01 …\nANSWER: 6562").outcome)
        assertEquals(ScienceCheck.Outcome.RIGHT, judge("P1", "<think>ANSWER: 1</think>ANSWER: 6.56e3").outcome)
        assertEquals(ScienceCheck.Outcome.WRONG, judge("P1", "ANSWER: 655.3").outcome)
        assertEquals(ScienceCheck.Outcome.FORMAT, judge("P1", "It travels about 6562 m.").outcome)
        assertEquals(ScienceCheck.Outcome.FORMAT, judge("P1", "ANSWER: between 6500 and 6600").outcome)
        assertEquals(ScienceCheck.Outcome.NONE, judge("P1", "  ").outcome)
        // Exact ones: 16, not 15.2 and not 15.
        assertEquals(ScienceCheck.Outcome.RIGHT, judge("M2", "ANSWER: 16").outcome)
        assertEquals(ScienceCheck.Outcome.WRONG, judge("M2", "ANSWER: 15.22").outcome)
        assertEquals(ScienceCheck.Outcome.WRONG, judge("M2", "ANSWER: 15").outcome)
        // An absolute tolerance, and a sign.
        assertEquals(ScienceCheck.Outcome.RIGHT, judge("O3", "ANSWER: -7.04").outcome)
        assertEquals(ScienceCheck.Outcome.WRONG, judge("O3", "ANSWER: 7.0").outcome)
        // 2% where his choice A widened it; 0.5% elsewhere.
        assertEquals(ScienceCheck.Outcome.RIGHT, judge("P6", "ANSWER: 59.5").outcome)
        assertEquals(ScienceCheck.Outcome.WRONG, judge("B5", "ANSWER: 95.0").outcome)
        // A decimal comma with three decimals is read as one where that is the right number.
        assertEquals(ScienceCheck.Outcome.RIGHT, judge("P5", "ANSWER: 83,633").outcome)
    }

    @Test fun `a known mistake is named and the Quality marks follow the outcome`() {
        val trap = judge("C1", "ANSWER: 1.0704")
        assertEquals(ScienceCheck.Outcome.WRONG, trap.outcome)
        assertTrue(trap.why, "total copper" in trap.why)
        assertTrue("tanh" in judge("P6", "ANSWER: 67.2").why)
        assertFalse("That is" in judge("C1", "ANSWER: 0.95").why)
        assertEquals(10, QualityCheck.score("sci=C1", "ANSWER: 0.893")!!.first)
        assertEquals(1, QualityCheck.score("sci=C1", "ANSWER: 1.07")!!.first)
        // Not readable and not answered give no grade: they are not wrong answers.
        assertNull(QualityCheck.score("sci=C1", "about 0.89 V"))
        assertNull(QualityCheck.score("sci=C1", ""))
        assertNull(QualityCheck.score("sci=XX", "ANSWER: 1"))
        // The other kinds are as they were: no answer is a 1 there.
        assertEquals(1, QualityCheck.score("number=42", "")!!.first)
    }

    @Test fun `a model's run is said in one line`() {
        val line = ScienceCheck.summary(mapOf("P1" to "ANSWER: 6562", "C1" to "ANSWER: 1.0704", "M2" to "sixteen", "S3" to "", "O5" to "ANSWER: 3"))
        assertEquals("1 right and 2 wrong of 3 that count (wrong: C1, O5); 1 without a readable ANSWER line (M2); 1 without an answer (S3); a known mistake in C1", line)
    }

    @Test fun `the Science results are no level of the Quality test`() {
        val rec = QualityRecord(1L, "A", "checked by the app", 9.0, 30.0, mapOf("sci_p1" to 10.0), set = QualityMath.SCIENCE)
        assertNull(beforeSet(null, null, listOf(rec)))
        assertTrue("Science questions" in Measured.summary(emptyList(), listOf(rec)))
        assertFalse("harder Quality set" in Measured.summary(emptyList(), listOf(rec)))
    }
}
