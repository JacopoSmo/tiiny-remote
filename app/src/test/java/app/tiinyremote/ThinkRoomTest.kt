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
    fun ninthOfTenPlusHalf() {
        // 9 of 10 need at most 6000: 9000, rounded up to whole k: 9216.
        val r = ThinkRoom.learnt(seen(1000, 2000, 2500, 3000, 3500, 4000, 4500, 5000, 6000, 20000))
        assertEquals(9216, r)
    }

    @Test
    fun keptWithinFloorAndCap() {
        assertEquals(ThinkRoom.FLOOR, ThinkRoom.learnt(seen(*IntArray(10) { 300 })))
        assertEquals(ThinkRoom.CAP, ThinkRoom.learnt(seen(*IntArray(10) { 30000 })))
    }

    @Test
    fun cutOffAnswersAskForMore() {
        // Answers cut at 8192 count as needing 12288: room 18432.
        val r = ThinkRoom.learnt(seen(*IntArray(10) { 8192 }, cut = true))
        assertEquals(18432, r)
    }
}
