package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThinkRoomTest {
    private fun seen(vararg t: Int, cut: Boolean = false) = t.map { ThinkRoom.Seen(it, cut) }

    @Test
    fun fixedRoomPerPlaceAndDepth() {
        assertEquals(listOf(4, 8, 16, 24, 48), ThinkRoom.LEVELS.dropLast(1).map { ThinkRoom.default("chat", it) / 1024 })
        assertEquals(listOf(8, 16, 24, 32, 64), ThinkRoom.LEVELS.dropLast(1).map { ThinkRoom.default("ask", it) / 1024 })
        assertEquals(listOf(16, 32, 48, 64, 128), ThinkRoom.LEVELS.dropLast(1).map { ThinkRoom.default("build", it) / 1024 })
        assertEquals(128 * 1024, ThinkRoom.cap("build"))
        // Manual before a value is typed: as Max.
        assertEquals(48 * 1024, ThinkRoom.default("chat", "manual"))
    }

    @Test
    fun tooFewAnswersKeepTheFixedRoom() {
        assertNull(ThinkRoom.learnt(seen(1000, 2000, 3000)))
    }

    @Test
    fun aCutBeforeTenAnswersAsksForMoreAtOnce() {
        // Issue #1: a Build at Low cut at 16k gets 32k next time.
        assertEquals(32768, ThinkRoom.learnt(seen(16384, cut = true), fixed = 16384, cap = 131072))
    }

    @Test
    fun ninthOfTenPlusHalf() {
        // 9 of 10 need at most 6000: 9000, rounded up to whole k: 9216.
        assertEquals(9216, ThinkRoom.learnt(seen(1000, 2000, 2500, 3000, 3500, 4000, 4500, 5000, 6000, 20000)))
    }

    @Test
    fun neverBelowHalfTheFixedRoom() {
        assertEquals(16384, ThinkRoom.learnt(seen(*IntArray(10) { 1000 }), fixed = 32768))
    }

    @Test
    fun keptWithinFloorAndCap() {
        assertEquals(ThinkRoom.FLOOR, ThinkRoom.learnt(seen(*IntArray(10) { 300 })))
        assertEquals(49152, ThinkRoom.learnt(seen(*IntArray(10) { 40000 }), fixed = 4096, cap = 49152))
    }

    @Test
    fun oneCutAmongManyStillGrowsTheRoom() {
        assertEquals(12288, ThinkRoom.learnt(seen(*IntArray(19) { 2000 }) + seen(6144, cut = true)))
    }
}
