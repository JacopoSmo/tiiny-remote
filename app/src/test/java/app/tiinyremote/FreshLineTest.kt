package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under Writer: what a tap on New Quality set would do now. */
class FreshLineTest {
    @Test fun wholeSet() =
        assertEquals("A tap now: Arete would write the whole set anew.", freshLine(null, "Arete", 5))

    @Test fun nothingToWrite() =
        assertEquals("A tap now: nothing would be written. Every task's writer is still the best at it.", freshLine(emptyList(), "Arete", 5))

    @Test fun oneTaskOfFive() =
        assertEquals("A tap now: Qwen4-35B-A3B would rewrite Summary; 4 tasks stay.", freshLine(listOf("Qwen4-35B-A3B" to listOf("Summary")), "Arete", 5))

    @Test fun twoWriters() =
        assertEquals(
            "A tap now: A would rewrite Summary, Reasoning; B would rewrite Translation; 1 task stays.",
            freshLine(listOf("A" to listOf("Summary", "Reasoning"), "B" to listOf("Translation")), "Arete", 4),
        )
}
