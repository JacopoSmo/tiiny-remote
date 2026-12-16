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

    /** Keep the chat model loaded (5.8.45): the helper and d3 first, then the others; never a protected model. */
    @Test fun besideTheChatModel() {
        val now = mapOf("chat" to 56.0, "helper" to 24.0, "d3" to 7.0, "ocr" to 4.0, "asr" to 5.0, "voice" to 2.0)
        val support = setOf("helper", "d3")
        val protect = setOf("chat", "voice")
        assertEquals(listOf("d3"), Tools.pickRoomBeside(now, 6.0, support, protect))
        assertEquals(listOf("helper"), Tools.pickRoomBeside(now, 20.0, support, protect))
        // More than both: both, then the fewest of the always-ready ones.
        assertEquals(listOf("helper", "d3", "ocr"), Tools.pickRoomBeside(now, 34.0, support, protect))
        assertEquals(listOf("helper", "d3", "asr", "ocr"), Tools.pickRoomBeside(now, 39.0, support, protect))
        // Only the chat model would free enough: not possible, nothing is named.
        assertEquals(null, Tools.pickRoomBeside(now, 45.0, support, protect))
        assertEquals(emptyList<String>(), Tools.pickRoomBeside(now, 0.0, support, protect))
    }
}
