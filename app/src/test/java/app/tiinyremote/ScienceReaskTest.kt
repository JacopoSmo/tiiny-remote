package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 5.8.149: only the unreadable answers of a Science run are asked again. */
class ScienceReaskTest {
    private fun id(i: String) = ScienceBank.ITEMS.first { it.id == i }.taskId
    private fun right(i: String) = "ANSWER: " + ScienceCheck.shown(ScienceBank.ITEMS.first { it.id == i }.ref)

    private val raw = QualityRaw(CHECKED_BY, listOf(
        QualityAnswer(id("M2"), "A", right("M2"), 60.0),
        QualityAnswer(id("O5"), "A", "…and so the isomers are", 600.0, noThink = true),               // no ANSWER line, ended by itself
        QualityAnswer(id("S3"), "A", "<think>only thinking</think>", 60.0),                        // nothing after the thinking
        QualityAnswer(id("M2"), "B", "ANSWER: 17", 60.0),                                           // wrong: stays
        QualityAnswer(id("S3"), "B", "ANSWER: between 60 and 63", 60.0),                            // two numbers
        QualityAnswer(id("O5"), "B", "", 0.0),                                                      // not given
    ), emptyMap(), emptyMap(), set = QualityMath.SCIENCE)

    @Test fun `unreadable answers count as not given and the others stay`() {
        val again = QualityMath.forAgain(raw)
        fun text(m: String, i: String) = again.answers.first { it.model == m && it.task == id(i) }.text
        assertEquals(right("M2"), text("A", "M2"))
        assertEquals("", text("A", "O5"))
        assertEquals("", text("A", "S3"))
        assertEquals("ANSWER: 17", text("B", "M2"))       // a wrong number isn't asked again
        assertEquals("", text("B", "S3"))
        assertEquals(raw.answers.size, again.answers.size) // the rows stay: the run still names its models
        // Once done, nothing more changes.
        assertEquals(again, QualityMath.forAgain(again))
    }

    @Test fun `what is missing is then just those questions`() {
        val tasks = ScienceBank.tasks().filter { it.id in setOf(id("M2"), id("O5"), id("S3")) }
        val (answers, _) = QualityMath.missing(QualityMath.forAgain(raw), tasks)
        assertEquals(setOf("A" to id("O5"), "A" to id("S3"), "B" to id("S3"), "B" to id("O5")), answers.toSet())
        // Before 5.8.149 only B's O5 (no text at all) could be asked again.
        assertEquals(setOf("B" to id("O5")), QualityMath.missing(raw, tasks).first.toSet())
    }

    @Test fun `other sets are left as they are`() {
        val reference = raw.copy(set = QualityMath.REFERENCE)
        assertSame(reference, QualityMath.forAgain(reference))
    }
}
