package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThinkRoomTest {
    private fun seen(vararg t: Int, cut: Boolean = false) = t.map { ThinkRoom.Seen(it, cut) }

    @Test
    fun tooFewAnswersKeepTheFixedRoom() {
        assertNull(ThinkRoom.learnt(seen(1000, 2000, 3000)))
    }

    @Test
    fun aCutBeforeTenAnswersAsksForMoreAtOnce() {
        assertEquals(16384, ThinkRoom.learnt(seen(1000) + seen(8192, cut = true), fixed = 8192))
    }

    @Test
    fun ninthOfTenPlusHalf() {
        // 9 of 10 need at most 6000: 9000, rounded up to whole k: 9216.
        assertEquals(9216, ThinkRoom.learnt(seen(1000, 2000, 2500, 3000, 3500, 4000, 4500, 5000, 6000, 20000)))
    }

    @Test
    fun neverBelowHalfTheFixedRoom() {
        // Short answers in Build (fixed 32k) keep at least 16k.
        assertEquals(16384, ThinkRoom.learnt(seen(*IntArray(10) { 1000 }), fixed = 32768))
    }

    @Test
    fun keptWithinFloorAndCap() {
        assertEquals(ThinkRoom.FLOOR, ThinkRoom.learnt(seen(*IntArray(10) { 300 })))
        assertEquals(ThinkRoom.CAP, ThinkRoom.learnt(seen(*IntArray(10) { 30000 })))
    }

    @Test
    fun oneCutAmongManyStillGrowsTheRoom() {
        // 19 short answers and one cut at 6144: the cut asks for 12288, more than the 90th percentile would.
        assertEquals(12288, ThinkRoom.learnt(seen(*IntArray(19) { 2000 }) + seen(6144, cut = true)))
    }
}
