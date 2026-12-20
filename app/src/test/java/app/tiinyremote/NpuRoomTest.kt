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
        // 5.8.64: the two figures each named (registered with the model, measured before its load), and no cause claimed.
        assertTrue(said, "With it the NPU would have been 99% registered; before the load the Tiiny measured 46.1 of 48.0 GB (96%) used." in said)
        assertTrue(said, "needs more free memory to start than its share says" in said)   // 5.8.73: Tiiny's developer pages
        assertFalse(said, "order they are loaded in matters" in said)
        assertFalse(said, "nearly full (" in said)
        assertTrue(said, "loaded together before, so the set itself fits" in said)
        assertTrue(said, "What has helped: ↻ Make room" in said)
        assertTrue(said, "■ Unload all and load the models again" in said)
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

    private val loaded = mapOf("RadixArk/DaisyRose-27B-Turbo" to 56.0, "Qwen/Qwen3.5-9B-Turbo" to 24.0, "zai-org/GLM-OCR" to 4.0, "vllm-sr/d3-lite" to 7.0)

    /** The helper makes way when it is loaded: the main chat model stays for Chat and Code. */
    @Test fun theHelperMakesWayFirst() =
        assertEquals("Qwen/Qwen3.5-9B-Turbo", NpuRoom.givesWay(loaded, "vllm-sr/d3-lite", "Qwen/Qwen3.5-9B-Turbo"))

    @Test fun elseTheLargestLoadedModel() {
        assertEquals("RadixArk/DaisyRose-27B-Turbo", NpuRoom.givesWay(loaded, "vllm-sr/d3-lite", ""))
        // A helper that isn't loaded doesn't count.
        assertEquals("RadixArk/DaisyRose-27B-Turbo", NpuRoom.givesWay(loaded, "vllm-sr/d3-lite", "Qwen/Qwen3-4B-Instruct-2507"))
        // By what it really takes: flux-3-image-klein registers 22% and takes about 36%.
        assertEquals("black-forest-labs/flux-3-image-klein", NpuRoom.givesWay(mapOf("black-forest-labs/flux-3-image-klein" to 22.0, "Qwen/Qwen3.5-9B-Turbo" to 24.0), "x", ""))
    }

    @Test fun neverTheDroppedModelItself() {
        assertEquals("zai-org/GLM-OCR", NpuRoom.givesWay(mapOf("vllm-sr/d3-lite" to 7.0, "zai-org/GLM-OCR" to 4.0), "vllm-sr/d3-lite", "vllm-sr/d3-lite"))
        assertNull(NpuRoom.givesWay(mapOf("vllm-sr/d3-lite" to 7.0), "vllm-sr/d3-lite", ""))
    }

    /** Always ready: d3-lite, Parakeet, GLM-OCR, Reranker, Embedding, MOSS. */
    @Test fun alwaysReadyLoadsTheLargestFirst() {
        val kept = listOf("Parakeet" to 5.0, "GLM-OCR" to 4.0, "Embedding" to 1.0, "Reranker" to 2.0, "MOSS" to 0.0, "d3-lite" to 7.0)
        assertEquals(listOf("d3-lite", "Parakeet", "GLM-OCR", "Reranker", "Embedding", "MOSS"), NpuRoom.largestFirst(kept) { it.second }.map { it.first })
        // A share that isn't known counts as large.
        assertEquals(listOf("?", "a"), NpuRoom.largestFirst(listOf<Pair<String, Double?>>("a" to 3.0, "?" to null)) { it.second }.map { it.first })
    }

    @Test fun whatTheTiinySaidIsKept() {
        assertNull(Learnt.steps("img/New"))
        Learnt.setSteps("img/New", 16)
        assertEquals(16, Learnt.steps("img/New"))
        assertFalse(Learnt.ocrByChat("ocr/New"))
        Learnt.setOcrByChat("ocr/New", true)
        assertTrue(Learnt.ocrByChat("ocr/New"))
        Learnt.setOcrByChat("ocr/New", false)
        assertFalse(Learnt.ocrByChat("ocr/New"))
    }

    /** The window's own text: short, no signs in it, and it names who makes way. */
    @Test fun theWindowIsShort() {
        val w = NpuRoom.window("d3-lite", 99.0, 43622.0 to 49050.0, "Qwen3.5-9B-Turbo", true)
        assertTrue(w, w.startsWith("With it the NPU would be 99% registered; before the load the Tiiny measured 42.6 of 47.9 GB (89%) used. The Tiiny gave no reason."))
        assertTrue(w, "Make room: Qwen3.5-9B-Turbo (the helper, so your main chat model stays) is unloaded, d3-lite is loaded, then Qwen3.5-9B-Turbo is loaded back." in w)
        assertFalse(w, "↻" in w || "■" in w)
        assertTrue(w.length < 420)
        assertTrue("(the largest loaded model)" in NpuRoom.window("d3-lite", 99.0, null, "DaisyRose-27B-Turbo", false))
        assertTrue("simply loaded again" in NpuRoom.window("d3-lite", 99.0, null, null, false))
    }

    /** 17 Dec, 17:53: GLM-OCR's "reading" of a photo. */
    @Test fun nonsenseIsSeen() {
        val bu = "ibu bu bu aniquinaen, 顿时 ubani huol ray ub, 顿时 " + "bu ".repeat(900)
        assertTrue(looksLikeNonsense(bu))
        assertTrue(looksLikeNonsense("顿时, ".repeat(80)))
        val menu = (1..120).joinToString("\n") { "Dish number $it with rice and vegetables, CHF ${10 + it}.50" }
        assertFalse(looksLikeNonsense(menu))
        val letter = "Dear Ms Keller, thank you for your letter of 3 March. We have looked into the matter and can confirm that the invoice was paid on time. " +
            "The reminder you received was sent in error, for which we apologise. You need not do anything further. Should you have any questions, " +
            "please call us on weekdays between eight and five; our staff will be glad to help you. With kind regards, the accounts department of the municipal utilities."
        assertFalse(looksLikeNonsense(letter))
        assertFalse(looksLikeNonsense("no no no")) // too short to judge
    }

    /** A load from another page waits while a swap moves models; the swap's own loads pass. */
    @Test fun aSwapHoldsOtherLoads() {
        RoomHold.swapping = true
        try {
            val began = System.currentTimeMillis()
            RoomHold.asSwap { RoomHold.awaitSwap() }
            assertTrue(System.currentTimeMillis() - began < 400)
            val t = Thread { Thread.sleep(700); RoomHold.swapping = false }
            t.start()
            RoomHold.awaitSwap()
            assertTrue(System.currentTimeMillis() - began >= 600)
            t.join()
        } finally {
            RoomHold.swapping = false
        }
    }

    /** 19 Dec 2026: d3-lite failed to start with 6.4 GB free beside seven models; Always ready tried again 30 s later. */
    @Test fun afterAFailedStartNoRetryUntilSomethingChanges() {
        val beside = setOf("daisy", "helper", "parakeet")
        assertFalse(NpuRoom.retryStart(beside, beside, 6.4, 6.4))
        assertFalse(NpuRoom.retryStart(beside, beside + "other", 6.4, 7.9))
        assertTrue(NpuRoom.retryStart(beside, setOf("daisy", "parakeet"), 6.4, 6.4))   // the helper was unloaded
        assertTrue(NpuRoom.retryStart(beside, beside, 6.4, 8.4))                        // 2 GB more free
        assertFalse(NpuRoom.retryStart(beside, beside, null, 30.0))                     // not known then: only an unload counts
        assertTrue(NpuRoom.retryStart(emptySet(), emptySet(), 40.0, 40.0))              // nothing was loaded: it wasn't the others
        assertEquals(6.4, NpuRoom.freeGb(42496.0 to 49049.6)!!, 0.01)
    }

    @Test fun aTapOnAModelThatIsThereSaysSo() {
        assertEquals("d3-lite is already loaded", NpuRoom.alreadyThere("d3-lite", "running"))
        assertEquals("d3-lite is loading already", NpuRoom.alreadyThere("d3-lite", "loading"))
        assertNull(NpuRoom.alreadyThere("d3-lite", "downloaded"))
        assertNull(NpuRoom.alreadyThere("d3-lite", null))
    }

    /**
     * A measured figure counts only if it is as new as asked (5.8.80). The log of 20 Dec 2026: the two large models
     * were unloaded at 18:26:34; at 18:43:59 the line still said 44.1 of 47.9 GB for the six small ones (the figure
     * of before; 49,024 MB is the total the Tiiny's status gave on 19 Dec). At 18:57 the Tiiny showed 6.2 GB.
     */
    @Test fun anOldFigureIsNotGivenAsNew() {
        val old = 45158.0 to 49024.0
        val measuredAt = 1_000_000L                      // before the unload
        val change = measuredAt + 17 * 60_000L           // the app sees the change 17 minutes later
        assertNull(NpuRoom.since(old, measuredAt, change))
        assertEquals("44.1 of 47.9 GB (92%)", NpuRoom.measured(NpuRoom.since(old, measuredAt, measuredAt)))
        val fresh = 6349.0 to 49024.0
        assertEquals("6.2 of 47.9 GB (13%)", NpuRoom.measured(NpuRoom.since(fresh, change + 5_000, change + 5_000)))
        assertNull(NpuRoom.since(null, change, 0))
        assertNull(NpuRoom.measured(null))
    }
}
