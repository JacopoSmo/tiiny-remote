package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.150: out of room is not solved (wrong); a lone number counts as the answer. */
class ScienceCutAnswerTest {
    private fun item(i: String) = ScienceBank.ITEMS.first { it.id == i }
    private fun id(i: String) = item(i).taskId

    @Test fun `a lone number counts as the answer`() {
        assertEquals(ScienceCheck.Outcome.RIGHT, ScienceCheck.judge(item("S3"), "63").outcome)
        assertEquals(ScienceCheck.Outcome.RIGHT, ScienceCheck.judge(item("S3"), "<think>n = 62.8</think>\n **63** ").outcome)
        assertEquals(ScienceCheck.Outcome.WRONG, ScienceCheck.judge(item("S3"), "62").outcome)
        assertEquals(ScienceCheck.Outcome.RIGHT, ScienceCheck.judge(item("C4"), "2.54 × 10^7").outcome)
        // Words, two lines or two numbers are no lone number.
        assertEquals(ScienceCheck.Outcome.FORMAT, ScienceCheck.judge(item("S3"), "63 subjects").outcome)
        assertEquals(ScienceCheck.Outcome.FORMAT, ScienceCheck.judge(item("S3"), "So:\n63").outcome)
        assertEquals(ScienceCheck.Outcome.FORMAT, ScienceCheck.judge(item("S3"), "62.8 63").outcome)
        assertNull(ScienceCheck.bare("about 63"))
    }

    @Test fun `an answer cut at the length limit without a result is not solved and counts as wrong`() {
        val long = "If C2 is R and C4 is R, the substituent at C3 coming from C2 is the same"
        val r = ScienceCheck.judge(item("O5"), long, cut = true)
        assertEquals(ScienceCheck.Outcome.WRONG, r.outcome)
        assertTrue(r.why.startsWith("not solved: the answer reached the length limit without a result"))
        assertEquals(1 to r.why, QualityCheck.score("sci=O5", long, cut = true))
        // Ended by itself without the line: a formatting slip, not counted.
        assertEquals(ScienceCheck.Outcome.FORMAT, ScienceCheck.judge(item("O5"), long).outcome)
        assertNull(QualityCheck.score("sci=O5", long))
        // Cut, but the result stands there: it is read as usual.
        assertEquals(ScienceCheck.Outcome.RIGHT, ScienceCheck.judge(item("O5"), "ANSWER: 4\nAnd further", cut = true).outcome)
    }

    @Test fun `the verdict takes the cut from the answer`() {
        val task = ScienceBank.tasks().first { it.id == id("O5") }
        val answers = listOf(QualityAnswer(id("O5"), "A", "no count yet", 600.0, noThink = true, cut = true), QualityAnswer(id("O5"), "B", "no count yet", 60.0), QualityAnswer(id("O5"), "C", "ANSWER: 4", 60.0))
        val v = QualityMath.parseVerdict(QualityCheck.verdict(task, listOf("A", "B", "C"), answers), QualityMath.labels(3))
        assertEquals(2, v.size) // A: 1 (not solved), C: 10; B has no grade
    }

    @Test fun `such an answer is not asked again and one emptied by 5_8_149 gets its text back`() {
        val raw = QualityRaw(CHECKED_BY, listOf(
            QualityAnswer(id("O5"), "A", "a long way without a count", 600.0, noThink = true, cut = true),
            QualityAnswer(id("O5"), "B", "", 600.0, noThink = true, cut = true),   // emptied by 5.8.149
            QualityAnswer(id("S3"), "C", "", 60.0),                               // not given: asked again
        ), emptyMap(), emptyMap(), set = QualityMath.SCIENCE)
        val again = QualityMath.forAgain(raw)
        assertEquals(listOf("a long way without a count", ScienceCheck.OUT_OF_ROOM, ""), again.answers.map { it.text })
        assertEquals(again, QualityMath.forAgain(again))
        val tasks = ScienceBank.tasks().filter { it.id in setOf(id("O5"), id("S3")) }
        assertEquals(setOf("A" to id("S3"), "B" to id("S3"), "C" to id("O5"), "C" to id("S3")), QualityMath.missing(again, tasks).first.toSet())
        assertEquals(ScienceCheck.Outcome.WRONG, ScienceCheck.judge(item("O5"), ScienceCheck.OUT_OF_ROOM, cut = true).outcome)
    }

    @Test fun `the log names what was not solved`() {
        val s = ScienceCheck.summary(mapOf("O5" to "no count", "M2" to "ANSWER: 15", "S3" to "63"), cut = setOf("O5"))
        assertEquals("1 right and 2 wrong of 3 that count (wrong: M2, O5); of those not solved within the room: O5", s)
        val d = ScienceCheck.details(mapOf("O5" to ScienceCheck.OUT_OF_ROOM), mapOf("O5" to "without thinking, stopped at the length limit"), setOf("O5")).single()
        assertEquals("O5 (Stereoisomer count), expected 4: not solved: the answer reached the length limit without a result, counted as wrong [without thinking, stopped at the length limit]", d)
    }
}
