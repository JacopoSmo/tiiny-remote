package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Room on the NPU by what the models really take, and what is said when the Tiiny drops a load (5.8.55). */
class NpuRoomTest {
    private fun plan(unload: Boolean, need: Double, free: Double, margin: Boolean = false) =
        Plan(unload, need, free, null, null, null, margin)

    /** 17 Dec, 09:46: klein (22% registered, really 36%) into 28% free. The Tiiny said it fits; it doesn't. */
    @Test fun kleinDoesNotFitWhereTheTiinySaysItDoes() {
        val p = plan(false, 22.0, 28.0).withReal(14.0)
        assertTrue(p.unloadRequired)
        // 22 − 13 = 9 to free: 72% registered + 36% = 108%, less 9 leaves 1% spare.
        assertEquals(13.0, p.npuAvailable!!, 0.001)
        assertTrue(p.marginTaken)
    }

    /** 17 Dec, 09:49: Qwen-Image (52%) beside a loaded klein into 62% free: 14% of that is klein's. */
    @Test fun aLoadedKleinTakesFromTheRoom() {
        val p = plan(false, 52.0, 62.0).withReal(14.0)
        assertTrue(p.unloadRequired)
        assertEquals(47.0, p.npuAvailable!!, 0.001) // 5 to free
    }

    @Test fun enoughRoomStaysEnough() {
        val p = plan(false, 22.0, 60.0).withReal(14.0)
        assertFalse(p.unloadRequired)
        assertEquals(46.0, p.npuAvailable!!, 0.001)
    }

    @Test fun nothingKnownChangesNothing() {
        val p = plan(true, 56.0, 53.0)
        assertEquals(p, p.withReal(0.0))
        assertEquals(Plan(false, null, null, null, null, null), Plan(false, null, null, null, null, null).withReal(14.0))
    }

    /** A plan that already had the margin taken off isn't charged it twice. */
    @Test fun marginOnlyOnce() {
        val p = plan(true, 22.0, 21.5, margin = true).withReal(14.0)
        assertEquals(7.5, p.npuAvailable!!, 0.001)
        assertTrue(p.marginTaken)
    }

    @Test fun realShareNote() {
        assertEquals("really about 36%", RealShare.note("black-forest-labs/flux-3-image-klein", 22.0))
        assertNull(RealShare.note("black-forest-labs/flux-3-image-klein", 36.0)) // installed anew: registers it itself
        assertNull(RealShare.note("Qwen/Qwen3.5-9B-Turbo", 24.0))
    }

    @Test fun measuredMemory() {
        assertEquals("46.1 of 48.0 GB (96%)", NpuRoom.measured(47206.0 to 49152.0))
        assertNull(NpuRoom.measured(null))
        assertNull(NpuRoom.measured(1.0 to 0.0))
    }

    /** 17 Dec, 11:25: DaisyRose into 43% registered made 99%; the Tiiny dropped it twice. */
    @Test fun droppedOnAFullNpuSaysToClearTheMemory() {
        val said = NpuRoom.dropped("DaisyRose-27B-Turbo", 99.0, 47206.0 to 49152.0, before = true)
        assertTrue(said, "The NPU was nearly full (99% registered with it; the Tiiny measured 46.1 of 48.0 GB (96%) used)." in said)
        assertTrue(said, "loaded together before, so it isn't the set" in said)
        assertTrue(said, "Unload the largest model, let this one load, then load the large one again" in said)
        assertTrue(said, "■ Unload all and load the models again, the small ones first" in said)
        // Nothing stays behind (measured 17 Dec): the message no longer says so.
        assertFalse(said, "left behind" in said)
        assertFalse(said, "may not run on this Tiiny" in said)
        assertFalse("loaded together before" in NpuRoom.dropped("DaisyRose-27B-Turbo", 99.0, null, before = false))
    }

    @Test fun droppedWithRoomToSpareStaysAsItWas() {
        val said = NpuRoom.dropped("Sage", 60.0, 20000.0 to 49152.0, before = false)
        assertTrue(said, "may not run on this Tiiny" in said)
        assertFalse(said, "Unload all" in said)
        assertEquals("The Tiiny stopped loading Sage without giving a reason", NpuRoom.droppedShort("Sage", 60.0, null))
    }

    /** Full as measured counts too, whatever the models register. */
    @Test fun fullAsMeasured() {
        assertTrue(NpuRoom.nearlyFull(85.0, 47000.0 to 49152.0))
        assertFalse(NpuRoom.nearlyFull(85.0, 40000.0 to 49152.0))
        assertTrue(NpuRoom.nearlyFull(95.0, null))
    }

    @Test fun aSetIsTheSameInAnyOrder() {
        assertEquals(NpuRoom.setKey(listOf("Qwen/Qwen3.5-9B-Turbo", "RadixArk/DaisyRose-27B-Turbo")), NpuRoom.setKey(listOf("RadixArk/DaisyRose-27B-Turbo", "Qwen/Qwen3.5-9B-Turbo")))
        assertEquals("DaisyRose-27B-Turbo|Qwen3.5-9B-Turbo", NpuRoom.setKey(listOf("Qwen/Qwen3.5-9B-Turbo", "RadixArk/DaisyRose-27B-Turbo")))
    }

    @Test fun imageReasonWithWhatToDo() {
        assertTrue("unload a model" in imageFailSaid("load hmm model failed: UNINITIALIZED(1)"))
        assertTrue("unload a model" in imageFailSaid("upload TCIM tensor failed"))
        assertEquals("Field 'x' is wrong", imageFailSaid("Field 'x' is wrong"))
    }

    @Test fun warningNamesWhatRuns() {
        val w = waitNowWarning("what Create is making")
        assertTrue(w, w.startsWith("The Tiiny is busy with what Create is making. "))
        assertTrue(w, "may get no answer in time" in w)
    }

    @Test fun roomHeld() {
        RoomHold.hold(10_000L)
        assertTrue(RoomHold.on())
        assertFalse(RoomHold.on(System.currentTimeMillis() + 20_000L))
        RoomHold.hold(0L)
    }
}
