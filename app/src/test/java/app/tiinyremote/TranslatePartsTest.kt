package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translate in parts (5.8.24): nothing lost, no part too long, cut between paragraphs where it can. */
class TranslatePartsTest {
    @Test
    fun shortStaysWhole() {
        assertEquals(listOf("Hello there."), translateParts("  Hello there.  "))
    }

    @Test
    fun longIsCutBetweenParagraphsAndKeepsEverything() {
        val para = "Word ".repeat(300).trim() // 1,499 characters
        val text = List(20) { "$it: $para" }.joinToString("\n\n")
        val parts = translateParts(text, 6_000)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 6_000 })
        // Each part ends where a paragraph ended.
        assertTrue(parts.dropLast(1).all { it.endsWith("Word") })
        assertEquals(text.replace(Regex("\\s+"), " "), parts.joinToString(" ").replace(Regex("\\s+"), " "))
    }

    @Test
    fun oneHugeLineIsCutAtSpaces() {
        val text = "abc ".repeat(5_000).trim()
        val parts = translateParts(text, 1_000)
        assertTrue(parts.all { it.length <= 1_000 })
        assertEquals(text.length - (parts.size - 1), parts.sumOf { it.length })
    }
}
