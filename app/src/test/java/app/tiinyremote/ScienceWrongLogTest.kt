package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.148: what a model wrote where its Science answer was wrong or unreadable, for the log. */
class ScienceWrongLogTest {
    private fun item(id: String) = ScienceBank.ITEMS.first { it.id == id }

    @Test fun `right answers give no line`() {
        val all = ScienceBank.ITEMS.associate { it.id to "Work.\nANSWER: ${ScienceCheck.shown(it.ref)}" }
        assertEquals(emptyList<String>(), ScienceCheck.details(all))
        assertEquals(emptyList<String>(), ScienceCheck.details(emptyMap()))
    }

    @Test fun `a wrong answer says what was expected, what was read and its line`() {
        val l = ScienceCheck.details(mapOf("M2" to "So about seventeen.\nANSWER: 17 patients"))
        assertEquals(listOf("M2 (NNT from hazards), expected 16: wrong, read as 17; its ANSWER line: «17 patients»"), l)
    }

    @Test fun `a known mistake is named`() {
        val c4 = item("C4")
        val (value, what) = c4.traps.first()
        val l = ScienceCheck.details(mapOf("C4" to "ANSWER: ${ScienceCheck.shown(value)}")).single()
        assertTrue(l, l.startsWith("C4 (${c4.title}), expected ${ScienceCheck.shown(c4.ref)}: wrong, read as ${ScienceCheck.shown(value)} ($what); its ANSWER line: «"))
    }

    @Test fun `an answer without a readable line shows its end and how it came about`() {
        val long = "x".repeat(300) + " so the count of stereoisomers is\n\nfour in   all"
        val l = ScienceCheck.details(mapOf("O5" to long, "S3" to "ANSWER: between 60 and 63", "P1" to "<think>long</think>"),
            mapOf("O5" to "without thinking, stopped at the length limit", "S3" to "")).associateBy { it.substringBefore(" ") }
        assertTrue(l.getValue("O5"), l.getValue("O5").startsWith("O5 (Stereoisomer count), expected 4: no line \"ANSWER: <number>\"; ${fmtTokens(long.length)} characters, ending: «"))
        assertTrue(l.getValue("O5").endsWith("is four in all» [without thinking, stopped at the length limit]"))
        assertEquals("S3 (Sample size), expected 63: 2 numbers on the ANSWER line; its ANSWER line: «between 60 and 63»", l.getValue("S3"))
        assertEquals("P1 (${item("P1").title}), expected ${ScienceCheck.shown(item("P1").ref)}: no answer", l.getValue("P1"))
    }

    @Test fun `a long line is cut short`() {
        val l = ScienceCheck.details(mapOf("M2" to "ANSWER: 17 " + "word ".repeat(60))).single()
        assertTrue(l.length < 220)
        assertTrue(l.endsWith("…»"))
    }
}
