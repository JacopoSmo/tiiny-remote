package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.112: what was decided on 25 Dec 2026 after the whole code was read. */
class Build112Test {
    @Test fun `several files share the room`() {
        assertEquals(listOf(30_000, 30_000), Docs.shares(listOf(60_000, 60_000), 60_000))
        assertEquals(listOf(12_000, 12_000, 12_000, 12_000, 12_000), Docs.shares(List(5) { 60_000 }, 60_000))
        // What a short one doesn't need goes to the others.
        assertEquals(listOf(1_000, 59_000), Docs.shares(listOf(1_000, 60_000), 60_000))
        assertEquals(listOf(500, 20_000, 39_500), Docs.shares(listOf(500, 20_000, 60_000), 60_000))
        // All fit: each whole.
        assertEquals(listOf(10, 20), Docs.shares(listOf(10, 20), 60_000))
        assertEquals(listOf(0, 7), Docs.shares(listOf(0, 7), 60_000))
    }

    @Test fun `the start of each long file goes along`() {
        val a = PickedFile("a.txt", "A".repeat(Docs.MAX_CHARS), true, "A".repeat(90_000))
        val b = PickedFile("b.txt", "B".repeat(Docs.MAX_CHARS), true, "B".repeat(70_000))
        val both = Docs.combine(listOf(a, b))!!
        assertTrue(both.text.count { it == 'A' } > 29_000)
        assertTrue(both.text.count { it == 'B' } > 29_000)
        assertTrue(both.cut)
        assertNotNull(both.full)
        assertTrue("characters of a.txt]" in both.text && "characters of b.txt]" in both.text)
        // Two short files go whole, unmarked, and nothing is kept beside them.
        val small = Docs.combine(listOf(PickedFile("x.txt", "one", false), PickedFile("y.txt", "two", false)))!!
        assertEquals("=== x.txt ===\none\n\n=== y.txt ===\ntwo", small.text)
        assertFalse(small.cut)
        assertTrue(Docs.isBundle(small.name) && Docs.isBundle(both.name) && !Docs.isBundle("2 files.txt") && !Docs.isBundle(null))
        assertNull(small.full)
        // A short one beside a long one: the short one whole, the long one cut and marked.
        val mixed = Docs.combine(listOf(PickedFile("x.txt", "one", false), b))!!
        assertTrue("=== x.txt ===\none\n" in mixed.text && "characters of b.txt]" in mixed.text && "of x.txt]" !in mixed.text)
    }

    @Test fun `an automation is not started beside itself`() {
        assertFalse(AutoRunner.isRunning("no-such-automation"))
    }
}
