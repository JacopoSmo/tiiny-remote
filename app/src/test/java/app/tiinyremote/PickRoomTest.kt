package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** Making room: the smallest model that frees enough; the helper and d3 go last. */
class PickRoomTest {
    private val loaded = mapOf("big" to 49.0, "bigger" to 56.0, "helper" to 24.0, "d3" to 7.0, "ocr" to 4.0)

    @Test fun smallestThatFreesEnough() {
        assertEquals(listOf("bigger"), Tools.pickRoom(loaded, 50.0, emptySet()))
        assertEquals(listOf("helper"), Tools.pickRoom(loaded, 20.0, emptySet()))
    }

    @Test fun helperAndD3Last() {
        val keep = setOf("helper", "d3")
        assertEquals(listOf("big"), Tools.pickRoom(loaded, 20.0, keep))     // not the helper, though it's smaller
        assertEquals(listOf("ocr"), Tools.pickRoom(loaded, 3.0, keep))      // not d3
        // Only with them does it fit: then they may go.
        assertEquals(listOf("bigger", "big", "helper"), Tools.pickRoom(loaded, 120.0, keep))
    }

    @Test fun createTakesHelperAndD3First() {
        val keep = setOf("helper", "d3")
        assertEquals(listOf("helper"), Tools.pickRoom(loaded, 20.0, keep, keepFirst = true))   // the helper, not "big"
        assertEquals(listOf("d3"), Tools.pickRoom(loaded, 5.0, keep, keepFirst = true))
        // More than both free: both, then the fewest of the rest.
        assertEquals(listOf("helper", "d3", "big"), Tools.pickRoom(loaded, 60.0, keep, keepFirst = true))
    }
}
