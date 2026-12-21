package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.86: the small update before Part 3, with the figures of 21 Dec. */
class SmallUpdateTest {
    private fun store(id: String, share: Double) = StoreModel(id = id, name = id.substringAfterLast('/'), type = "Text Generation", params = "", npuUsage = share,
        sizeBytes = 0L, desc = "", input = "", output = "", supported = emptyList(), thinks = false, versionLabel = "", contextWindow = null)

    // Tiiny support, 21 Dec: an installed model keeps its share from install; the Store lists the current one.
    @Test fun theStoresNewerShareIsReckonedWith() {
        RealShare.forgetStore()
        assertEquals(1.0, RealShare.of("Qwen/Qwen3-Embedding-0.6B", 1.0))
        RealShare.fromStore(listOf(store("Qwen/Qwen3-Embedding-0.6B", 2.0), store("black-forest-labs/flux-3-image-klein", 36.0)))
        assertEquals(2.0, RealShare.of("Qwen/Qwen3-Embedding-0.6B", 1.0))
        assertEquals("the Store now lists 2%", RealShare.storeNote("Qwen/Qwen3-Embedding-0.6B", 1.0))
        assertEquals("the Store now lists 2%", RealShare.note("Qwen/Qwen3-Embedding-0.6B", 1.0))
        assertNull(RealShare.storeNote("Qwen/Qwen3-Embedding-0.6B", 2.0))          // reinstalled: they agree
        assertEquals(36.0, RealShare.of("flux-3-image-klein", 22.0))                 // by its short name too
        assertEquals(14.0, RealShare.extra("flux-3-image-klein", 22.0), 0.001)
        RealShare.forgetStore()
        assertEquals("really about 36%", RealShare.note("x/flux-3-image-klein", 22.0)) // the known one without the Store
    }

    // Parakeet answered "Request failed" on a nearly full NPU (Tiiny support, 21 Dec).
    @Test fun aBareRequestFailedOnANearlyFullNpuSaysSo() {
        val full = 46_700.0 to 49_049.6   // 45.6 of 47.9 GB, 95%
        val said = requestFailedSaid("Request failed", full)
        assertTrue(said, said.startsWith("Request failed. The NPU's memory was nearly full just then (45.6 of 47.9 GB (95%) used)"))
        assertEquals("Request failed", requestFailedSaid("Request failed", 38_700.0 to 49_049.6)) // 79%: not said
        assertEquals("Request failed", requestFailedSaid("Request failed", null))
        assertEquals("model not loaded", requestFailedSaid("model not loaded", full))
    }

    // The PCIe fault of 16 Dec 13:11 still stood in the status on 21 Dec; the Tiiny's clock has been 8 hours ahead.
    @Test fun aFaultKeptInTheStatusIsAnEarlierOne() {
        assertTrue(Stats.faultIsOld(7_200.0, sawCleanBefore = false))   // 5 days ago, there when the app started
        assertTrue(Stats.faultIsOld(-480.0, sawCleanBefore = false))    // a time 8 hours ahead says nothing
        assertTrue(Stats.faultIsOld(null, sawCleanBefore = false))
        assertFalse(Stats.faultIsOld(3.0, sawCleanBefore = false))      // minutes ago: new
        assertFalse(Stats.faultIsOld(-480.0, sawCleanBefore = true))    // came after a clean status: new, whatever the clock
    }

    // Unlimited-Ocr: 318×1023 refused (30 tiles), 318×400 read in 13 s (Tiiny support, 21 Dec).
    @Test fun aVeryTallImageIsCutIntoPartsAtGapsBetweenLines() {
        assertTrue(readsInParts("baidu/Unlimited-Ocr"))
        assertFalse(readsInParts("PaddlePaddle/PP-OCRv6-Medium"))
        assertEquals(listOf(400), ocrCuts(318, 400))            // the one that was read: whole
        assertEquals(listOf(1152), ocrCuts(1536, 1152))         // an ordinary photo: whole
        assertEquals(listOf(1536), ocrCuts(1152, 1536))         // upright too
        assertEquals(listOf(636), ocrCuts(318, 636))            // twice as tall: still whole
        val cuts = ocrCuts(318, 1023)                           // the one that was refused
        assertEquals(listOf(397, 794, 1023), cuts)
        var from = 0
        for (c in cuts) { assertTrue(c - from <= 318 * OCR_PART_SHAPE); from = c }
        // An even row (a gap between lines) in the last fifth of the part is where it is cut.
        assertEquals(350, ocrCuts(318, 1023) { if (it == 350) 0.0 else 50.0 }.first())
    }

    @Test fun theNasSaysWhichAutomationsRun() {
        assertEquals(setOf("a1"), NasAgent.runningOf(JSONObject("""{"runs": [], "running": ["a1"]}""")))
        assertEquals(emptySet<String>(), NasAgent.runningOf(JSONObject("""{"runs": [], "running": []}""")))
        assertNull(NasAgent.runningOf(JSONObject("""{"runs": []}"""))) // an agent before 2.9.29
    }

    // Tiiny support, 21 Dec: app_id works on the image, video and 3D routes (a label only).
    @Test fun theImageVideoAnd3dRoutesCarryTheAppsName() {
        assertEquals("/v1/images/generations", namedRoute("/v1/images/generations"))
        assertEquals("/v1/videos", namedRoute("/v1/videos"))
        assertEquals("/v1/3d/tasks", namedRoute("/v1/3d/tasks"))
        assertNull(namedRoute("/v1/videos/abc/content"))   // a task's own path
        assertNull(namedRoute("/v1/audio/speech"))
        assertNull(namedRoute("/v1/videos", refused = setOf("/v1/videos")))
    }

    // 21 Dec 15:24: an image began beside Qwen3.5-9B-Turbo's load, unsaid.
    @Test fun workBesideALoadIsSaid() {
        assertEquals("Qwen-Image-2.1 starts working beside Qwen3.5-9B-Turbo, which is still loading: both are slower until the load is done",
            LoadStream.besideWords("Qwen/Qwen-Image-2.1", listOf("Qwen/Qwen3.5-9B-Turbo")))
        assertTrue(LoadStream.besideWords("a/A", listOf("b/B", "c/C")).contains("B and C, which are still loading"))
    }

    // 21 Dec 15:49:40: the window offered DaisyRose-27B-Turbo while the Tiiny reported it as loading.
    @Test fun theTiinysCandidateStatusIsRead() {
        val p = parsePlan(JSONObject("""{"unload_required":true,"candidate":{"model_id":"RadixArk/DaisyRose-27B-Turbo","npu_usage":56,"status":"loading"},"npu_required":52,"npu_available":39}"""))
        assertEquals("loading", p.candidateStatus)
        assertEquals("DaisyRose-27B-Turbo", p.candidateName)
    }
}

/** 5.8.87: the Test page tidied. */
class TestPageTidyTest {
    // One estimate for a pair, alone or in a batch. Measured once: 6 pairs in 4,378 s on the NAS (20 Dec), 12 minutes a pair.
    @Test fun oneEstimateForASpeedTest() {
        assertEquals(5L, SpeedMath.pairMinutes(1))
        assertEquals(11L, SpeedMath.pairMinutes(3))
        assertEquals(17L, SpeedMath.pairMinutes(5))
    }

    // 318 wide: parts of 397 rows. 804 rows left a strip of 10 as a read of its own; it joins the part before.
    @Test fun aLastStripJoinsThePartBefore() {
        assertEquals(listOf(397, 804), ocrCuts(318, 804))
        assertEquals(listOf(397, 794, 1023), ocrCuts(318, 1023)) // 229 rows left: a part of its own, as on 21 Dec
    }

    @Test fun notMeasuredIsOneDash() {
        assertEquals("—", SpeedMath.f(Double.NaN))
        assertEquals("23.4", SpeedMath.f(23.44))
    }

    // Translate → Photo: reading models first, then the chat models that see images under a heading.
    @Test fun readingModelsComeFirstThenChatModelsUnderAHeading() {
        val ocr = listOf("" to "Automatic", "PaddlePaddle/PP-OCRv6-Medium" to "● PP-OCRv6-Medium", "baidu/Unlimited-Ocr" to "○ Unlimited-Ocr")
        val chat = listOf("RadixArk/DaisyRose-27B-Turbo" to "● DaisyRose-27B-Turbo")
        val menu = readerMenu(ocr, chat)
        assertEquals(listOf("", "PaddlePaddle/PP-OCRv6-Medium", "baidu/Unlimited-Ocr", MENU_HEADING, "RadixArk/DaisyRose-27B-Turbo"), menu.map { it.first })
        assertEquals("Chat models that see images", menu[3].second)
        assertEquals(ocr, readerMenu(ocr, emptyList())) // no heading over nothing
    }
}
