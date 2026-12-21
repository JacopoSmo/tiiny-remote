package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.83: a stop is heard while the Tiiny is busy; the room order with a small helper; song kinds; small rules. */
class StopsAndRoomTest {
    // The busy wait: 5, 10 and 20 s (35 s in all) were slept through whatever Stop said, and the request then sent.
    @Test fun aStopEndsTheBusyWaitWithinAQuarterSecond() {
        var slept = 0L
        var stop = false
        val whole = busyWait(5_000, sleep = { slept += it; if (slept >= 1_000) stop = true }) { stop }
        assertFalse(whole)
        assertEquals(1_000L, slept)
    }

    @Test fun withoutAStopTheWholeWaitPasses() {
        var slept = 0L
        assertTrue(busyWait(20_000, sleep = { slept += it }) { false })
        assertEquals(20_000L, slept)
    }

    @Test fun aStopSetBeforeTheWaitEndsItAtOnce() {
        var slept = 0L
        assertFalse(busyWait(5_000, sleep = { slept += it }) { true })
        assertEquals(0L, slept)
    }

    // The decision model never goes while the helper stays: a helper smaller than d3-lite (7 %), needing 7.
    private val daisy = "RadixArk/DaisyRose-27B-Turbo"
    private val tiny = "Qwen/Qwen3-4B-Instruct-2507"
    private val d3 = "vllm-sr/d3-lite"
    private val loaded = mapOf(daisy to 56.0, tiny to 5.0, d3 to 7.0, "nvidia/Parakeet-TDT-0.6B-V3" to 5.0)
    private val roles = Tools.Roles(tiny, setOf(d3), setOf(daisy))

    @Test fun aSmallerHelperGoesWithTheDecisionModel() {
        assertEquals(listOf(tiny), Tools.roomOrder(loaded, 5.0, roles))
        assertEquals(listOf(tiny, d3), Tools.roomOrder(loaded, 7.0, roles))
    }

    @Test fun theHelperStaysWhenNoDecisionModelGoes() {
        assertEquals(listOf(daisy), Tools.roomOrder(loaded, 56.0, roles))
    }

    // 21 Dec: a YuE2 song for Tonight, YuE2 not loaded (/v1/music/info → 404): sent as "not plain", made the
    // preview way, failed with "config field preview_seconds is not supported by task text2music".
    @Test fun onlySongGenerationHasPreviewAndResume() {
        assertTrue(plainSong("", "m-a-p/YuE2-3B"))
        assertTrue(plainSong("", "ACE-Step/AceStep-XL-Turbo"))
        assertTrue(plainSong("", "RoyalCities/Foundation-1"))
        assertTrue(plainSong("YuE2", "m-a-p/YuE2-3B"))
        assertFalse(plainSong("", "tencent/SongGeneration-v2-large"))
        assertFalse(plainSong("SongGeneration", "tencent/SongGeneration-v2-large"))
    }

    @Test fun aTaskTheTiinyNoLongerHasIsSaidAfterThreeAnswers() {
        assertFalse(taskGone(404, 1))
        assertFalse(taskGone(404, 2))
        assertTrue(taskGone(404, 3))
        assertFalse(taskGone(200, 5))
    }

    @Test fun noRoomIsNotALostConnectionOrABusyTiiny() {
        assertTrue(ChatTurn.noRoom(MediaException("This model's maximum context length is 16384 tokens")))
        assertFalse(ChatTurn.noRoom(MediaException("Lost the connection to the Tiiny (Read timed out; maximum wait reached).")))
        assertFalse(ChatTurn.noRoom(MediaException("\"m-a-p/YuE2-3B\" is not loaded. context")))
        assertFalse(ChatTurn.noRoom(MediaException("Stopped")))
    }

    // An update written in parts: the in-between part doesn't write over a kept set that has results.
    @Test fun anInBetweenPartKeepsTheSetBefore() {
        assertTrue(keepsBefore(part = false, keptHasResults = true))
        assertTrue(keepsBefore(part = true, keptHasResults = false))
        assertFalse(keepsBefore(part = true, keptHasResults = true))
    }
}
