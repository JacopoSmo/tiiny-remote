package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under Writer: what a tap on New Quality set would do now. */
class FreshLineTest {
    @Test fun wholeSet() =
        assertEquals("A tap now: Arete would write the whole set anew.", freshLine(null, "Arete", 5))

    @Test fun nothingToWrite() =
        assertEquals("Nothing to write now: every task's writer is still the best at it. For a whole new set, pick a Writer and switch on Whole set.", freshLine(emptyList(), "Arete", 5))

    /** The buttons' reason is the same sentence, and there is none while something would be written (5.8.55). */
    @Test fun greyedOnlyWhenNothing() {
        assertEquals(freshLine(emptyList(), "Arete", 5), freshIdle(emptyList()))
        assertEquals(null, freshIdle(null))
        assertEquals(null, freshIdle(listOf("A" to listOf("Code"))))
    }

    @Test fun oneTaskOfFive() =
        assertEquals("A tap now: Qwen4-35B-A3B would rewrite Summary; 4 tasks stay.", freshLine(listOf("Qwen4-35B-A3B" to listOf("Summary")), "Arete", 5))

    @Test fun twoWriters() =
        assertEquals(
            "A tap now: A would rewrite Summary, Reasoning; B would rewrite Translation; 1 task stays.",
            freshLine(listOf("A" to listOf("Summary", "Reasoning"), "B" to listOf("Translation")), "Arete", 4),
        )

    @Test fun restingTaskNamed() {
        val rest = "Summary rests until the automatic renewal (about 15 Jan)"
        assertEquals("Nothing to write now: $rest; the other tasks' writers are still the best at them. For a whole new set, pick a Writer and switch on Whole set.", freshLine(emptyList(), "Arete", 5, rest))
        assertEquals("A tap now: A would rewrite Code; 4 tasks stay. $rest.", freshLine(listOf("A" to listOf("Code")), "Arete", 5, rest))
    }

    @Test fun restsForThirtyDays() {
        val day = 86_400_000L
        assertEquals(true, QualityMath.rests(1_000L, 1_000L + 29 * day, 30))
        assertEquals(false, QualityMath.rests(1_000L, 1_000L + 30 * day, 30))
        assertEquals(false, QualityMath.rests(0L, 5 * day, 30))   // never written anew
    }

    /** Chat's image sizes for a model that lists none: Create's own, in multiples of 64 at about 1024 × 1024. */
    @Test fun chatSizesAsCreate() {
        assertEquals("1024x1024", chatImageSize(null, ""))
        assertEquals("1152x896", chatImageSize(null, "landscape"))
        assertEquals("896x1152", chatImageSize(null, "portrait"))
        assertEquals("1344x768", chatImageSize(null, "wide"))
    }
}
