package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Code's read_file and a chat's long attachment come in parts of whole lines, each saying where to read on (5.8.21). */
class ReadPartTest {
    private val text = (1..3000).joinToString("\n") { "line $it " + "x".repeat(40) }

    @Test
    fun readsToTheEndInParts() {
        var from = 1
        val seen = StringBuilder()
        var rounds = 0
        while (true) {
            val (part, note) = readPart(text, from)
            assertTrue(part.length <= 60_000)
            seen.append(part)
            rounds++
            val next = Regex("from_line=(\\d+)").find(note)?.groupValues?.get(1)?.toInt() ?: break
            assertTrue(next > from)
            seen.append('\n')
            from = next
        }
        assertEquals(text, seen.toString())
        assertTrue(rounds >= 2)
    }

    @Test
    fun shortFileWhole() {
        val (part, note) = readPart("a\nb", 1)
        assertEquals("a\nb", part)
        assertEquals("", note)
    }

    @Test
    fun oneLongLineSaysSo() {
        val (part, note) = readPart("y".repeat(70_000), 1)
        assertTrue(part.contains("only its start is shown"))
        assertEquals("", note)
    }

    @Test
    fun partsStartWhereReadingOnWould() {
        val starts = partLines(text)
        assertTrue(starts.size >= 2)
        assertEquals(1, starts.first())
        // Reading part N from its first line gives what reading on gave.
        for (k in 1 until starts.size) {
            val prev = readPart(text, starts[k - 1]).second
            assertEquals(starts[k], Regex("from_line=(\\d+)").find(prev)!!.groupValues[1].toInt())
        }
        assertEquals(listOf(1), partLines("short"))
    }
}
