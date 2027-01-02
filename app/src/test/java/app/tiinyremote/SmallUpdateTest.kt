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

/** 5.8.87: the Tests page tidied. */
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

/** 5.8.88: measured test times, the memory test, what is learnt of a model's memory. */
class MeasuredTest {
    // The Quality set of 21 Dec 2026: 12 models, 11 tasks, 23,368 s on the NAS; 5 tasks graded, 2,750 s for 60 answers.
    @Test fun anEstimateIsTheSumOverTheModelsTicked() {
        val learnt = mapOf("DaisyRose-27B-Turbo" to 200.0, "Qwen3-4B-Instruct-2507" to 22.0)
        val e = TestTime.reckon(learnt, listOf("DaisyRose-27B-Turbo", "Qwen3-4B-Instruct-2507"), 11.0, 151.0)
        assertEquals(TestTime.Estimate(2442, 2, 2), e)
        assertEquals("About 41 min (all 2 models measured)", e.said())
        // A model without a figure counts as the middle one of those measured, not as the seed.
        val mixed = TestTime.reckon(learnt, listOf("DaisyRose-27B-Turbo", "Arete-27B-Turbo"), 11.0, 151.0)
        assertEquals(TestTime.Estimate(Math.round(200.0 * 11 + 111.0 * 11), 1, 2), mixed)
        assertTrue(mixed.said().endsWith("(1 of 2 models measured)"))
        // Nothing measured: the figure from the logs, and said so.
        val seed = TestTime.reckon(emptyMap(), List(12) { "m$it" }, 11.0, 151.0, extra = 46.0 * 5 * 12 + 12 * 30.0)
        assertEquals(12 * 11 * 151L + 2760 + 360, seed.seconds)
        assertTrue(seed.said().contains("none of these models measured yet"))
    }

    @Test fun theNewerFigureCountsMore() {
        assertEquals(200.0, TestTime.next(0.0, 0, 200.0), 1e-9)
        assertEquals(150.0, TestTime.next(200.0, 1, 100.0), 1e-9)
        assertEquals(180.0, TestTime.next(200.0, 9, 100.0), 1e-9) // a fifth at least
        assertEquals("—", TestTime.took(Double.NaN))
    }

    // The readings of 21 Dec 2026: 5.7 GB with the small models (taken here as the empty NPU), unchanged after
    // Qwen-Image-2.1 loaded, 18.9 GB while it made an image; 47.9 GB in all; it registers 52%.
    private fun image(work: Double) = MemRecord(0L, "Qwen/Qwen-Image-2.1", "Qwen-Image-2.1", "0.1.64", "nas", 49024.0, 5830.0, 5830.0, work, work, 19354.0,
        3.0, 190.0, 185.0, 400.0, 52.0)

    @Test fun theMemoryTestReckonsOverTheEmptyNpu() {
        val r = image(19354.0)
        assertEquals(27.6, r.realPct, 0.05)   // (19,354 − 5,830) of 49,024 MB
        assertEquals("13.2 GB", r.gb(r.workMb))
        assertTrue(r.line().startsWith("Qwen-Image-2.1: 28% of the NPU's memory at most (13.2 GB), 0.0 GB after loading, 13.2 GB at work; it registers 52%"))
        assertEquals(r, MemRecord.from(r.json()))
    }

    @Test fun aLearntShareCountsOnlyWhereItIsClearlyMore() {
        MemLearn.forget()
        // flux-3-image-klein: registered 22%, about 35% from its first image on (Tiiny support, 16 Dec 2026).
        MemLearn.tested("black-forest-labs/other-klein", 35.0, 1L)
        assertEquals(35.0, MemLearn.share("black-forest-labs/other-klein", 22.0)!!, 1e-9)
        assertEquals(35.0, RealShare.of("black-forest-labs/other-klein", 22.0)!!, 1e-9)
        // Less than it registers (Qwen-Image-2.1: 28% of 52%): the registered share stays, as the Tiiny goes by it.
        MemLearn.tested("Qwen/Qwen-Image-2.1", 27.6, 1L)
        assertNull(MemLearn.share("Qwen/Qwen-Image-2.1", 52.0))
        assertEquals(52.0, RealShare.of("Qwen/Qwen-Image-2.1", 52.0)!!, 1e-9)
        // A point or two more is the readings' wobble.
        MemLearn.tested("RadixArk/DaisyRose-27B-Turbo", 57.5, 1L)
        assertNull(MemLearn.share("RadixArk/DaisyRose-27B-Turbo", 56.0))
        // In use: one rise alone doesn't count (it may be another program's work); two do, by their middle.
        MemLearn.rose("Q/Img", 5830.0, 19354.0, 49024.0)
        assertNull(MemLearn.share("Q/Img", 10.0))
        MemLearn.rose("Q/Img", 5830.0, 19000.0, 49024.0)
        assertEquals(27.2, MemLearn.share("Q/Img", 10.0)!!, 0.1)
        assertTrue(MemLearn.line("Q/Img", 47.9)!!.startsWith("at least 27% (13.0 GB) more while it works"))
        // Measured loaded only (0% came with the load): what was seen in use still counts, on top.
        MemLearn.tested("Q/Img", 0.0, 1L, whole = false)
        assertEquals(27.2, MemLearn.share("Q/Img", 10.0)!!, 0.1)
        MemLearn.tested("Q/Asr", 9.0, 1L, whole = false)
        assertTrue(MemLearn.line("Q/Asr", 47.9)!!.contains("after loading; not measured at work"))
        MemLearn.forget()
    }

    @Test fun eachKindGetsItsSmallestRequest() {
        fun m(type: String) = ModelInfo(id = "Q/X", name = "X", type = type, npuUsage = 2.0, loadTimeSec = null, status = "stopped", busy = false)
        assertEquals("/v1/chat/completions", MemoryTest.request(m("Image-Text-to-Text")) { "" }!!.path)
        assertEquals(8, MemoryTest.request(m("Text Generation")) { "" }!!.body.getInt("max_tokens"))
        assertEquals("/v1/images/generations", MemoryTest.request(m("Text-to-Image")) { "" }!!.path)
        assertEquals("/v1/ocr?model=Q%2FX", MemoryTest.request(m("Image-to-Text")) { "data:" }!!.path)
        assertNull(MemoryTest.request(m("ASR")) { "" })
        assertEquals("transcription takes a sound file", MemoryTest.loadedOnly(m("ASR")))
        assertTrue(MemoryTest.offByDefault(m("Text-to-Video")) && MemoryTest.offByDefault(m("Image-to-3D")) && MemoryTest.offByDefault(m("Music Generation")))
        assertFalse(MemoryTest.offByDefault(m("Text-to-Image")))
    }

    // Classify, 22 Dec 2026: the Tiiny counts a score question's levels from 0 and names them itself.
    @Test fun aScoreLevelIsNamedAsTheTiinyNamesIt() {
        val levels = listOf("not urgent", "slightly urgent", "urgent", "extremely urgent")
        assertEquals("extremely urgent", scoreLevel("3", "extremely urgent", levels))
        assertEquals("urgent", scoreLevel("2", "", levels))
        assertEquals("7", scoreLevel("7", "", levels))
    }

    // NarrowLayoutTest, 22 Dec 2026: "Quality test: 0 models" needs 186 dp and was left 84 beside 📊 and ⓘ.
    @Test fun theStartButtonTakesTheLineWhenItsWordDoesNotFit() {
        assertFalse(startBeside(start = 186, side = 208, gap = 8, full = 300))
        assertTrue(startBeside(start = 84, side = 208, gap = 8, full = 300))
        assertTrue(startBeside(start = 56, side = 96, gap = 8, full = 300)) // pictograms only
    }

    @Test fun theQueueSaysWhatThePageSaid() {
        assertEquals(TestTime.Estimate(2442, 2, 2), JobTime.kept("quality|22.0|2442|2|2"))
        assertNull(JobTime.kept("quality|22.0"))
        assertNull(JobTime.kept(null))
    }
}

/** 5.8.89: timings kept and used, the slow-run rule, the reuse check, room among equals. */
class TimingsTest {
    // DaisyRose-27B-Turbo loaded in 21, 22, 25, 28 or 29 s in the logs of 21 and 22 Dec 2026; six of those.
    private val six = listOf(21.0, 22.0, 22.0, 25.0, 25.0, 29.0)

    @Test fun middleAndQuartiles() {
        val s = Timings.spread(six)!!
        assertEquals(6, s.n)
        assertEquals(23.5, s.median, 1e-9)
        assertEquals(22.0, s.q1, 1e-9)
        assertEquals(25.0, s.q3, 1e-9)
        assertNull(Timings.spread(emptyList()))
    }

    @Test fun noBaselineBelowThreeRuns() {
        assertNull(Timings.slow(listOf(22.0, 25.0), 300.0))
    }

    @Test fun fewRunsGoByTheMiddle() {
        // 6 runs: more than 1.5 times the middle (35.25 s) is slow.
        assertNull(Timings.slow(six, 35.0))
        val s = Timings.slow(six, 61.0)!!
        assertEquals(2.6, s.times, 0.05)
        assertEquals(23.5, s.median, 1e-9)
        assertEquals(6, s.n)
    }

    @Test fun fromEightRunsTheSpreadCounts() {
        val eight = six + listOf(22.0, 25.0)
        // Upper quartile 25, quartiles 3 apart: the fence is 29.5 s (and 20% over the middle would be 28.2 s).
        assertNull(Timings.slow(eight, 29.0))
        assertEquals(31.0 / 23.5, Timings.slow(eight, 31.0)!!.times, 1e-9)
        // Times that barely vary: the fence alone would warn at anything over 10 s; 20% over the middle is asked too.
        val even = List(8) { 10.0 } + listOf(10.1)
        assertNull(Timings.slow(even, 11.5))
        assertTrue(Timings.slow(even, 12.5) != null)
    }

    @Test fun aSlowRunStaysOutAndThreeInARowAreTheNewUsual() {
        Timings.clear()
        for (v in six) assertNull(Timings.note("load", "RadixArk/DaisyRose-27B-Turbo", v))
        assertTrue(Timings.note("load", "RadixArk/DaisyRose-27B-Turbo", 61.0) != null)
        assertEquals(6, Timings.values("load", "RadixArk/DaisyRose-27B-Turbo").size)   // not in the baseline
        assertNull(Timings.note("load", "RadixArk/DaisyRose-27B-Turbo", 24.0))          // a usual run in between
        assertTrue(Timings.note("load", "RadixArk/DaisyRose-27B-Turbo", 60.0) != null)
        assertTrue(Timings.note("load", "RadixArk/DaisyRose-27B-Turbo", 62.0) != null)
        assertNull(Timings.note("load", "RadixArk/DaisyRose-27B-Turbo", 61.0))          // the third in a row: the new usual
        assertEquals(61.0, Timings.usual("load", "RadixArk/DaisyRose-27B-Turbo")!!, 1e-9)
        assertEquals(61, Timings.loadSecs("RadixArk/DaisyRose-27B-Turbo", 25))
        assertEquals(25, Timings.loadSecs("Q/Never-loaded", 25))
        Timings.clear()
    }

    // The NAS made one image with Qwen-Image-2.1 in 198 s (21 Dec 2026); the size here is an example.
    @Test fun anImagesEstimateIsCorrectedByItsOwnRuns() {
        Timings.clear()
        val rule = imageEstimate("Qwen/Qwen-Image-2.1", 1024, 1024, 30, 1, false)
        assertEquals(300.0, rule, 1e-9)
        assertEquals(rule to 0, Timings.scaled("image", "Qwen/Qwen-Image-2.1", rule))
        assertNull(Timings.made("image", "Qwen/Qwen-Image-2.1", rule, 198.0))
        val (est, runs) = Timings.scaled("image", "Qwen/Qwen-Image-2.1", rule)
        assertEquals(198.0, est, 1e-6)
        assertEquals(1, runs)
        // Half the size: half the time, from the same figure.
        assertEquals(99.0, Timings.scaled("image", "Qwen/Qwen-Image-2.1", imageEstimate("Qwen/Qwen-Image-2.1", 1024, 512, 30, 1, false)).first, 1e-6)
        Timings.clear()
    }

    @Test fun figuresAsShown() {
        assertEquals("25 s", timingShown("load", 25.2))
        assertEquals("21.4 tok/s", timingShown("chat", 1 / 21.4))
        assertEquals("×0.67", timingShown("image", 0.6717))
        assertEquals("—", timingShown("load", Double.NaN))
        assertEquals(90L, ocrGaveUp(null))
        assertEquals(39L, ocrGaveUp(13.0))   // three times the model's usual
        assertEquals(30L, ocrGaveUp(2.0))
    }

    // Huihui-Ornith registers 48% (22 Dec 2026); the two others stand for models of the same share. By name until now.
    @Test fun amongEqualsTheQuickestToLoadAgainMakesRoom() {
        val equal = mapOf("huihui-ai/Huihui-Ornith-1.5-35B-A3B-abliterated-Turbo" to 48.0, "InternScience/Sage-A1.5-Turbo" to 48.0, "Qwen/Qwen4-35B-A3B" to 48.0)
        val roles = Tools.Roles(null, emptySet(), equal.keys)
        assertEquals(listOf("InternScience/Sage-A1.5-Turbo"), Tools.roomOrder(equal, 40.0, roles) { null })   // nothing measured: by name
        val secs = mapOf("Qwen/Qwen4-35B-A3B" to 21.0, "InternScience/Sage-A1.5-Turbo" to 29.0)
        assertEquals(listOf("Qwen/Qwen4-35B-A3B"), Tools.roomOrder(equal, 40.0, roles) { secs[it] })
        // The largest still goes first, however slowly it loads.
        val mixed = equal + ("RadixArk/DaisyRose-27B-Turbo" to 56.0)
        assertEquals(listOf("RadixArk/DaisyRose-27B-Turbo"), Tools.roomOrder(mixed, 40.0, Tools.Roles(null, emptySet(), mixed.keys)) { if (it.startsWith("Radix")) 300.0 else secs[it] })
    }

    // "Today's emails" on the NAS, 21 Dec 2026: a prompt of 5,013 tokens, 0 reused.
    @Test fun theReuseCheckInFigures() {
        val none = ReuseRecord(0L, "RadixArk/DaisyRose-27B-Turbo", "DaisyRose-27B-Turbo", "0.1.62", "nas", 5013, 0, 41.0, 40.0, 110.0)
        assertEquals(0.0, none.pct, 1e-9)
        assertEquals("DaisyRose-27B-Turbo: 0% of the prompt reused (0 of 5013 tokens); first request 41 s, again 40 s", none.line())
        val most = none.copy(cached = 4980, warmS = 6.0)
        assertEquals(99.3, most.pct, 0.05)
        assertEquals(35.0, most.saved, 1e-9)
        assertTrue(none.copy(prompt = 0).pct.isNaN())
        assertEquals(most, ReuseRecord.from(most.json()))
        assertTrue(ReuseTest.spec(emptyList()).getString("filler").length > 15000)
    }

    @Test fun doesTonightFit() {
        assertEquals(12, JobTime.nightHours(20, 8))
        assertEquals(24, JobTime.nightHours(8, 8))
        assertNull(JobTime.fitSaid(0, 0, 0, 12))
        // The Quality set of 12 models took 6 h 29 min on 21 Dec 2026.
        assertEquals("Tonight's jobs take about 6 h 29 min; the night shift has 12 h.", JobTime.fitSaid(23340, 1, 1, 12))
        assertTrue(JobTime.fitSaid(2 * 23340L, 2, 3, 12)!!.endsWith("for 2 of the 3 jobs (the others have no estimate); the night shift has 12 h. That won't all fit: what isn't finished goes on the next night."))
    }
}

/** 5.8.90: where a test runs, and a run button's time with pictograms only. */
class RunsOnTest {
    @Test fun theTimeOfARunButtonIsItsTag() {
        // 22 Dec 2026, Labels on "pictograms only": Create's image button showed its pictogram and no time.
        assertEquals("about 3 min 18 s", runTag("Generate  ·  about 3 min 18 s"))
        assertEquals("~5 min", runTag("Apply edit  ·  ~5 min"))
        assertEquals("~2 min", runTag("Make video  ·  ~2 min"))
        assertEquals("12 pages", runTag("Read text  ·  12 pages"))
        assertNull(runTag("Make video"))
        assertNull(runTag("Speak"))
    }

    @Test fun aTestRunsOnTheNasUnlessThePhoneWasChosen() {
        assertTrue(TestWhere.nas("memory", true))        // set up, nothing chosen: the NAS, as until 5.8.89
        assertTrue(!TestWhere.nas("memory", false))      // no agent: the phone
        TestWhere.set("memory", "phone")
        assertTrue(!TestWhere.nas("memory", true))
        assertTrue(TestWhere.nas("reuse", true))         // chosen per test
        TestWhere.set("memory", "nas")
        assertTrue(TestWhere.nas("memory", true))
    }
}

/** 5.8.91: the memory test without the empty NPU's reading; loads of a second or two are no slow runs. */
class NoBaseTest {
    // 22 Dec 2026, Timings: MOSS-TTS-Nano loads in 1 s (5 runs), Qwen3.5-9B-Turbo in 11 to 14 s (middle 13 s).
    @Test fun twoSecondsForAModelOfOneIsNoSlowLoad() {
        Timings.clear()
        repeat(5) { assertNull(Timings.note("load", "OpenMOSS-Team/MOSS-TTS-Nano-100M", 1.0)) }
        assertNull(Timings.note("load", "OpenMOSS-Team/MOSS-TTS-Nano-100M", 2.0))            // twice its middle, but 1 s over
        assertTrue(Timings.note("load", "OpenMOSS-Team/MOSS-TTS-Nano-100M", 9.0) != null)    // 8 s over: slow
        for (v in listOf(11.0, 12.0, 14.0, 14.0)) assertNull(Timings.note("load", "Qwen/Qwen3.5-9B-Turbo", v))
        assertNull(Timings.note("load", "Qwen/Qwen3.5-9B-Turbo", 17.0))                       // within 1.5 times
        assertTrue(Timings.note("load", "Qwen/Qwen3.5-9B-Turbo", 22.0) != null)   // the middle is 14 s by now: more than 21 s is slow
        // The rule for other kinds of work is as it was: no seconds asked on top.
        assertTrue(Timings.slow(listOf(1.0, 1.0, 1.0), 2.0) != null)
        assertNull(Timings.slow(listOf(1.0, 1.0, 1.0), 2.0, Timings.LOAD_LEAST_S))
        Timings.clear()
    }

    // 22 Dec 2026 12:41: the NAS agent got no figure for the empty NPU. With d3-lite alone the Tiiny measured 5.1 of 47.9 GB (21 Dec).
    @Test fun aResultWithoutTheEmptyReadingSaysSo() {
        val res = org.json.JSONObject().put("results", org.json.JSONArray().put(
            org.json.JSONObject().put("id", "vllm-sr/d3-lite").put("name", "d3-lite").put("base", 0).put("no_base", true)
                .put("total", 49024).put("loaded", 5222).put("load_s", 2.0).put("took", 9.0)))
        val r = MemoryTest.fromNas(res, 1L, emptyList()).single()
        assertEquals(0.0, r.baseMb, 1e-9)
        assertEquals(5222.0, r.peakMb, 1e-9)
        assertEquals(10.65, r.realPct, 0.01)
        assertTrue(r.note.endsWith(MemoryTest.NO_BASE))
        assertTrue(r.noBase)
        // A Tiiny that does report its empty NPU: taken off as before, and no such note.
        val with = org.json.JSONObject().put("results", org.json.JSONArray().put(
            org.json.JSONObject().put("id", "vllm-sr/d3-lite").put("name", "d3-lite").put("base", 1000).put("total", 49024).put("loaded", 5222)))
        assertTrue(!MemoryTest.fromNas(with, 1L, emptyList()).single().noBase)
    }
}

/** 5.8.92: the reading after a load, a full queue in words, the 3D model's free place. */
class FromTheirPagesTest {
    private fun steady(first: Double, more: List<Double>): Double { val it = more.iterator(); return MemoryTest.steadyOf(first) { if (it.hasNext()) it.next() else null } }

    // 7,578 MB is the 7.4 GB Qwen-Image-2.1 showed while it began its first image (22 Dec 2026, 13:36:54).
    @Test fun theReadingAfterALoadIsTakenOnceItStands() {
        // 5.8.93: two readings that agree stand at once. Qwen-Image-2.1 reads 0.0 GB loaded and idle (22 Dec, 14:20).
        assertEquals(0.0, steady(0.0, listOf(0.0, 7578.0)), 1e-9)
        assertEquals(3482.0, steady(1000.0, listOf(3174.0, 3482.0, 3482.0, 9.0)), 1e-9)      // still moving: read on
        assertEquals(3200.0, steady(3174.0, listOf(3200.0, 9999.0)), 1e-9)                   // within 64 MB is the same figure
        assertEquals(3174.0, steady(3174.0, emptyList()), 1e-9)                              // no more figures: the first
        assertEquals(10000.0, steady(0.0, (1..30).map { it * 1000.0 }), 1e-9)                // never standing: the tenth
    }

    // The words are the Tiiny's own, from its developer pages (read 22 Dec 2026).
    @Test fun aFullQueueSaysHowLongToWait() {
        assertEquals("The Tiiny is taking no more requests of this kind just now (Image generation queue is full; retry later). Try again in 1 s.",
            queueSaid("Image generation queue is full; retry later.", 429, 1))
        // On the image stream it comes inside an answer with HTTP 200 and no waiting time.
        assertEquals("The Tiiny is taking no more requests of this kind just now (Image generation queue is full; retry later). Try again when what is running or waiting there has finished.",
            queueSaid("Image generation queue is full; retry later.", 200, null))
        assertTrue(queueSaid("queue_full", 429, null).startsWith("The Tiiny is taking no more requests of this kind just now (queue_full)."))
        assertEquals("\"Qwen/Qwen-Image-2.1\" is not loaded.", queueSaid("\"Qwen/Qwen-Image-2.1\" is not loaded.", 404, null))   // anything else stays
        val once = queueSaid("queue_full", 429, 5)
        assertEquals(once, queueSaid(once, 429, 5))                                                                               // not said twice
    }

    @Test fun theFreePlaceForA3dTask() {
        fun o(s: String) = org.json.JSONObject(s)
        assertEquals(0, meshSlots(o("""{"concurrency_limiters":{"runtime":{"available_slots":0}}}""")))
        assertEquals(1, meshSlots(o("""{"status":"success","data":{"concurrency_limiters":{"runtime":{"available_slots":1}}}}""")))
        assertNull(meshSlots(o("""{"error":{"message":"Not Found"}}""")))   // a service before 0.1.61: the upload goes ahead
        assertNull(meshSlots(o("""{"concurrency_limiters":{"runtime":{"available_slots":null}}}""")))
        assertNull(meshSlots(null))
    }
}

/** 5.8.93: what a 3D stage's model input gets, and the agent's version out of any answer. */
class RepairTest {
    private val shape = org.json.JSONObject().put("task_id", "t1").put("artifact_id", "shape")
    private val geometry = org.json.JSONObject().put("task_id", "t2").put("artifact_id", "geometry")
    private val glb = org.json.JSONObject().put("task_id", "t3").put("artifact_id", "glb")

    // 22 Dec 2026, TRELLIS.2-4B: texture lists "mesh_glb" as optional ("Edited GLB to encode before texture inference").
    // Shape returned "shape", simplify "geometry"; neither is a model file. The stage failed: "Is a directory".
    @Test fun anOptionalModelInputIsLeftEmptyWithoutAModelFile() {
        assertNull(meshRefFor("mesh_glb", optional = true, own = null, mesh = null, last = geometry))   // after simplify (40k)
        assertNull(meshRefFor("mesh_glb", optional = true, own = null, mesh = null, last = shape))      // Polygon budget Full
        assertEquals(glb, meshRefFor("mesh_glb", optional = true, own = null, mesh = glb, last = geometry))  // a real model file: passed on
        assertEquals(shape, meshRefFor("shape_artifact", optional = false, own = shape, mesh = null, last = geometry))  // its own result
    }

    // Hunyuan3D-2.1 (5.8.51): simplify requires a "mesh"; the shape stage calls its result "shape".
    @Test fun aRequiredModelInputStillGetsTheNewestModel() {
        assertEquals(shape, meshRefFor("mesh", optional = false, own = null, mesh = null, last = shape))
        assertEquals(glb, meshRefFor("mesh", optional = false, own = null, mesh = glb, last = shape))
        assertNull(meshRefFor("image", optional = false, own = null, mesh = glb, last = shape))   // not a model input
    }

    @Test fun theAgentsVersionComesWithEveryAnswer() {
        assertEquals("2.9.36", NasAgent.agentOf("TiinyRemoteNasAgent/2.9.36 Python/3.13.1"))
        assertNull(NasAgent.agentOf("nginx/1.27.3"))
        assertNull(NasAgent.agentOf(null))
    }
}

/** 5.8.94: what the Tiiny says about an image model, and its own lines for a failed chat request. */
class TiinysOwnWordTest {
    private fun o(s: String) = org.json.JSONObject(s)

    // The two answers as Tiiny's developer pages show them for Qwen/Qwen-Image-2.1 (read 22 Dec 2026).
    @Test fun sizesStepsAndReferenceImagesAsTheTiinySaysThem() {
        val f = ImageFacts.parse(
            o("""{"resolutions": [{"height": 512, "width": 512}, {"height": 640, "width": 480}, {"height": 1024, "width": 1024}]}"""),
            o("""{"status": "ready", "concurrency": {"max_concurrent": 1}, "defaults": {"width": 1024, "height": 1024, "steps": 40, "guidance_scale": 1.0, "cfg_scale": 1.0}, "max_input_images": 10, "models": [{"id": "qwen_image_2"}]}"""),
        )!!
        assertEquals(listOf(512 to 512, 480 to 640, 1024 to 1024), f.sizes)   // width × height
        assertEquals(40, f.steps)
        assertEquals(10, f.refs)
        // One answer alone, and none: a model that isn't loaded may give nothing, which is no fault.
        assertEquals(ImageFacts.Facts(emptyList(), 9, null), ImageFacts.parse(null, o("""{"defaults": {"steps": 9}}""")))
        assertNull(ImageFacts.parse(null, null))
        assertNull(ImageFacts.parse(o("""{"error": {"message": "\"Qwen/Qwen-Image-2.1\" is not loaded."}}"""), o("""{"error": "x"}""")))
        assertNull(ImageFacts.parse(o("""{"resolutions": [{"height": 0, "width": 512}]}"""), null))
    }

    // The answer's form is the pages' (/services/model/log/get_log); the messages are made up for the test.
    @Test fun onlyWarningsAndErrorsCutShort() {
        val long = "x".repeat(500)
        val picked = TraceLog.pick(o("""{"log_data": [
            {"id": 3, "level": "error", "message": "upstream closed the connection\n  while streaming"},
            {"id": 2, "level": "info", "message": "request started: [REDACTED_USER_PAYLOAD]"},
            {"id": 1, "level": "WARNING", "message": "$long"},
            {"id": 0, "level": "error", "message": ""}
        ], "next_cursor": null}"""))
        assertEquals(2, picked.size)                                              // no info line, no empty one
        assertEquals("error: upstream closed the connection while streaming", picked[0])
        assertEquals(TraceLog.CUT, picked[1].length)
        assertTrue(picked[1].startsWith("warning: xxx"))
        assertTrue(TraceLog.pick(o("""{"log_data": [], "next_cursor": null}""")).isEmpty())   // an unknown id: nothing, no error
        assertTrue(TraceLog.pick(null).isEmpty())
        val many = o("{\"log_data\": [" + (1..20).joinToString(",") { "{\"level\": \"error\", \"message\": \"fault " + it + "\"}" } + "]}")
        assertEquals(TraceLog.MOST, TraceLog.pick(many).size)
    }

    @Test fun theIdIsOneTheTiinyTakes() {
        val id = TraceLog.next()!!
        assertTrue(Regex("[A-Za-z0-9_.:-]{1,128}").matches(id))   // the pages: 1 to 128 of these characters
        assertTrue(id != TraceLog.next())                          // a different one for every request
    }
}

/** 5.8.95: Create → Vectorise. */
class VectoriseTest {
    private fun o(s: String) = org.json.JSONObject(s)

    @Test fun anSvgModelIsToldByItsName() {
        assertTrue(isSvgName("baidu/Unlimited-SVG"))          // the Store's SVG model (22 Dec 2026)
        assertTrue(!isSvgName("baidu/Unlimited-Ocr"))
        assertTrue(!isSvgName("Qwen/Qwen3.5-9B-Turbo"))
        assertTrue(!isSvgName("some/Model-svgx-1"))           // "svg" as a word of its own only
    }

    // The request's fields are the ones Tiiny's developer pages name (read 22 Dec 2026).
    @Test fun theRequestAsThePagesDescribeIt() {
        val exact = svgBody("baidu/Unlimited-SVG", "data:image/png;base64,AAAA", null)
        assertEquals("json", exact.getString("response_format"))
        assertEquals("baidu/Unlimited-SVG", exact.getString("model"))
        assertTrue(!exact.has("temperature") && !exact.has("use_sampler") && !exact.has("greedy"))   // the model's own way
        val varied = svgBody("baidu/Unlimited-SVG", "data:image/png;base64,AAAA", svgTemperature("low"))
        assertTrue(varied.getBoolean("use_sampler") && !varied.getBoolean("greedy"))
        assertEquals(0.2, varied.getDouble("temperature"), 1e-9)
        assertEquals(0.7, svgTemperature("high")!!, 1e-9)
        assertNull(svgTemperature("exact"))
    }

    // The answer's form is the pages' example (a blue square).
    @Test fun theDrawingOutOfTheAnswer() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1024\" height=\"1024\" viewBox=\"0 0 1024 1024\"><path fill=\"#245fc3\" d=\"M208 208H832V832H208Z\"/></svg>"
        val whole = org.json.JSONObject().put("has_svg", true).put("model", "unlimited-svg").put("svg", svg).put("raw_text", svg)
        assertEquals(svg, svgIn(whole))
        // Cut off at the model's limit: has_svg false and an empty svg; the pages say a JSON request still answers 200.
        assertNull(svgIn(o("""{"has_svg": false, "svg": "", "raw_text": "<svg xmlns=\"http://www.w3.org/2000/svg\"><path d=\"M0 0"}""")))
        assertNull(svgIn(o("""{"error": {"message": "x"}}""")))
        assertEquals("1 KB SVG · exact", svgLine(svg, null))
        assertEquals("1 KB SVG · varied 0.7", svgLine(svg, 0.7))
    }

    @Test fun theGalleryFilesItUnderVectorise() {
        val e = ResultEntry("2026-12-22_180000-abcd", "image", VECTORISED, listOf("x-vector.png"), VECTORISED + "\n3 KB SVG · exact", "baidu/Unlimited-SVG", 0L)
        assertEquals("vectorise", toolOf(e))
        assertEquals("image", toolOf(e.copy(title = "A cabin by a lake")))
        assertEquals("edit", toolOf(e.copy(title = "Edited: greener")))
        assertTrue("vectorise" in CATEGORIES.first { it.id == "image" }.tools)
    }
}

/** 5.8.96: the Translate test, and a model's kept figures starting afresh when it was updated. */
class TranslateTestTest {
    @Test fun everyLanguageOfTranslateHasItsFourTexts() {
        val page = (TRANSLATE_LANGUAGES + listOf("Arabic", "Greek", "Hindi", "Korean", "Russian", "Swedish", "Turkish", "Ukrainian")).sorted()
        assertEquals(page, TranslateTexts.LANGUAGES)
        assertEquals(19, TranslateTexts.LANGUAGES.size)
        for ((l, texts) in TranslateTexts.TEXTS) {
            // Four levels everywhere; a fifth, literary prose, where a passage could be checked against its e-book.
            assertEquals(l, TranslateTexts.MARKED + if (l in TranslateTexts.PROSE) 1 else 0, texts.size)
            assertTrue(l, texts.take(TranslateTexts.MARKED).all { it.text.isNotBlank() && it.key.isNotBlank() && it.text.length < 200 && it.source.isBlank() })
            texts.getOrNull(TranslateTexts.MARKED)?.let { p -> assertTrue(l, p.text.length in 60..420 && p.source.length > 20) }
            // The plain and the everyday text are never "unreviewed": only the idiom and the hard case can be.
            assertTrue(l, texts[0].reviewed && texts[1].reviewed)
            // The plain text's facts are the same everywhere: 8.15 and platform 3.
            assertTrue(l, "8" in texts[0].text && "15" in texts[0].text && ("3" in texts[0].text || "třetího" in texts[0].text || "третьей" in texts[0].text || "третьої" in texts[0].text))
        }
    }

    @Test fun everyLanguageHasAPassageOfProse() {
        assertEquals(TranslateTexts.LANGUAGES.sorted(), TranslateTexts.PROSE.keys.sorted())
        // The first eleven are from Project Gutenberg and checked against it; of the eight of 5.8.110, three are unreviewed.
        assertEquals(11, TranslateTexts.PROSE.values.count { "Project Gutenberg e-book" in it.source && it.reviewed })
        assertEquals(listOf("Arabic", "Hindi", "Turkish"), TranslateTexts.PROSE.filterValues { !it.reviewed }.keys.sorted())
        assertEquals(5, TranslateTexts.LEVELS.size)
        // The capital Du and Dir are still the informal you, and English says whom it is written to (5.8.97).
        assertTrue("Könntest Du" in TranslateTexts.TEXTS.getValue("German")[1].text && "informal you" in TranslateTexts.TEXTS.getValue("German")[1].key)
        assertTrue(TranslateTexts.TEXTS.getValue("English")[1].text.startsWith("Hey Tom, "))
    }

    // 22 Dec 2026: DaisyRose graded its own two directions (9.9) and led the table.
    @Test fun aDirectionAModelGradedItselfDoesntCount() {
        val self = rec("Q/Judge", "German", "English", listOf(10.0, 10.0, 10.0, 10.0)).copy(judgeId = "Q/Judge")
        val other = rec("Q/A", "German", "English", listOf(8.0, 8.0, 8.0, 8.0)).copy(judgeId = "Q/Judge")
        assertTrue(self.own && !other.own)
        val t = TranslateTest.table(listOf(self, other))
        assertEquals(listOf("Q/A", "Q/Judge"), t.map { it.id })                 // without a mark that counts: last
        assertTrue(t[1].mark.isNaN() && t[1].counted == 0 && t[1].directions == 1)
        assertEquals(setOf("Q/A"), TranslateTest.top(listOf(self, other)))
        assertNull(TranslateTest.top(listOf(self)))                              // nothing counts: every chat model, as before
        // Kept before the grader's id was: told by the name.
        assertTrue(rec("Q/Judge", "German", "English", listOf(1.0)).copy(judge = "Judge").own)
    }

    @Test fun proseStaysOutOfTheMark() {
        val r = rec("Q/A", "German", "English", listOf(8.0, 8.0, 8.0, 8.0, 2.0))
        assertEquals(8.0, r.mark, 1e-9)
        val m = TranslateTest.table(listOf(r)).single()
        assertEquals(8.0, m.mark, 1e-9)
        assertEquals(2.0, m.levels[4], 1e-9)
        // A language without a passage: its fifth level has no mark.
        assertTrue(TranslateTest.table(listOf(rec("Q/B", "Czech", "English", listOf(8.0, 8.0, 8.0, 8.0)))).single().levels[4].isNaN())
    }

    @Test fun fiveLanguagesAreTwentyDirections() {
        assertEquals(20, TranslateTest.pairs(listOf("Czech", "English", "French", "German", "Italian")).size)
        assertEquals(listOf("English" to "German", "German" to "English"), TranslateTest.pairs(listOf("English", "German")))
        assertTrue(TranslateTest.pairs(listOf("English")).isEmpty())
    }

    // Word for word what the NAS agent builds (its test checks the same lines).
    @Test fun theGraderSeesSourceKeyAndTranslation() {
        val p = TranslateTest.gradePrompt("German", "English", listOf(Triple("Der Zug.", "train", "The train."), Triple("Der Nagel.", "exactly right", "<Der Nagel.>")))
        assertTrue(p.startsWith("Source language: German. Target language: English.\n\n1. Source: Der Zug.\n   Must get right: train\n   Translation: The train.\n\n"))
        assertTrue("2. Source: Der Nagel.\n   Must get right: exactly right\n   Translation: <Der Nagel.>" in p)
        assertTrue(p.endsWith(TranslateTest.GRADE_SCALE.replace("{language}", "English")) && "{language}" !in p)
    }

    @Test fun marksAreReadFromWhatGradersWrite() {
        assertEquals(listOf(8.0 to "fine", null to "", null to ""), TranslateTest.parseMarks("Here: {\"1\": {\"mark\": 8, \"why\": \"fine\"}, \"2\": {\"mark\": 11}}", 3))
        assertEquals(listOf(6.0 to "", 3.0 to ""), TranslateTest.parseMarks("{\"1\": 6, \"2\": \"3\"}", 2))
        // A cut answer (no closing brace) still gives the marks it holds.
        assertEquals(10.0, TranslateTest.parseMarks("{\"1\": {\"mark\": 10, \"why\": \"good\"}, \"2\": {\"mark\": 2, \"why\": \"wro", 2)[0].first!!, 1e-9)
        assertTrue(TranslateTest.parseMarks("I can't grade this.", 2).all { it.first == null })
    }

    private fun rec(id: String, from: String, to: String, marks: List<Double>, at: Long = 1L) =
        TranslateRecord(at, id, id.substringAfter('/'), "0.1.64", "phone", from, to, marks, "Judge")

    @Test fun theBestThreeCarryTranslates() {
        val h = listOf(
            rec("Q/A", "German", "English", listOf(10.0, 9.0, 8.0, 7.0)), rec("Q/B", "German", "English", listOf(6.0, 6.0, 6.0, 6.0)),
            rec("Q/C", "German", "English", listOf(9.0, 9.0, 9.0, 9.0)), rec("Q/D", "German", "English", listOf(2.0, 2.0, 2.0, 2.0)),
            // An older, better result of D for the same direction doesn't count: the newest one does.
            rec("Q/D", "German", "English", listOf(10.0, 10.0, 10.0, 10.0), at = 0L),
        )
        assertEquals(listOf("Q/C", "Q/A", "Q/B", "Q/D"), TranslateTest.table(h).map { it.id })
        assertEquals(setOf("Q/C", "Q/A", "Q/B"), TranslateTest.top(h))
        assertEquals(8.5, TranslateTest.table(h).first { it.id == "Q/A" }.mark, 1e-9)
        assertEquals(listOf(10.0, 9.0, 8.0, 7.0), TranslateTest.table(h).first { it.id == "Q/A" }.levels.take(TranslateTexts.MARKED))
        // No result at all: every chat model carries it, as before.
        assertNull(TranslateTest.top(emptyList()))
        TranslateTop.ids = null
        assertTrue(TranslateTop.has("Q/Any"))
        TranslateTop.ids = TranslateTest.top(h)
        assertTrue(TranslateTop.has("Q/A") && !TranslateTop.has("Q/D"))
        TranslateTop.ids = null
    }

    @Test fun aRecordSurvivesBeingKept() {
        val r = rec("Q/A", "Turkish", "English", listOf(10.0, Double.NaN, 4.0, 0.0)).copy(took = 31.5, gradedS = 12.0, judgeId = "Q/J")
        val back = TranslateRecord.from(JSONObject(r.json().toString()))
        assertEquals(r.copy(texts = emptyList(), whys = emptyList()), back.copy(marks = r.marks).also { assertTrue(back.marks[1].isNaN() && back.marks[2] == 4.0) })
        assertTrue(r.unreviewed && !rec("Q/A", "German", "English", listOf(1.0)).unreviewed)
        assertEquals(14.0 / 3, r.mark, 1e-9)
        assertEquals(31.5, back.took, 1e-9)
    }

    @Test fun theSpecCarriesEverythingTheNasAsks() {
        val a = ModelInfo(id = "Q/A", name = "A", type = "Text Generation", npuUsage = 10.0, loadTimeSec = 5, status = "stopped", busy = false)
        val s = TranslateTest.spec(listOf(a), a, null, listOf("English", "German"))
        assertEquals(5, s.getJSONObject("texts").getJSONArray("German").length())   // four levels and the prose passage
        assertEquals(QUALITY_SEED, s.getInt("seed"))
        assertEquals(translateSystem("German"), s.getJSONObject("systems").getString("German"))
        assertTrue(!s.has("judge2") && s.getString("grade_scale") == TranslateTest.GRADE_SCALE)
        assertEquals("translate" to 2.0, JobTime.units("translate", s))
    }
}

class ModelFreshTest {
    // 22 Dec 2026: Qwen-Image-2.1 was updated (133 s an image, before 205 s; 63% of the NPU, before 52%).
    @Test fun onlyAnUpdatedModelStartsAfresh() {
        val kept = mapOf("Qwen/Qwen-Image-2.1" to "20261101", "vllm-sr/d3-lite" to "20261029", "new/Model" to "")
        val now = mapOf("Qwen/Qwen-Image-2.1" to "20261222", "vllm-sr/d3-lite" to "20261029", "new/Model" to "20261218", "blank/Now" to "")
        assertEquals(listOf("Qwen/Qwen-Image-2.1"), ModelFresh.changed(kept, now))
        assertTrue(ModelFresh.changed(emptyMap(), now).isEmpty())   // seen for the first time: nothing to forget
    }

    @Test fun aModelsTestDurationsAreToldByIdNameAndPair() {
        val names = setOf("Qwen3.8-27B")
        assertTrue(TestTime.isOf("reuse|Qwen/Qwen3.8-27B", "Qwen/Qwen3.8-27B", names))
        assertTrue(TestTime.isOf("quality|Qwen3.8-27B", "Qwen/Qwen3.8-27B", names))
        assertTrue(TestTime.isOf("speed|Qwen3.8-27B + d3-lite", "Qwen/Qwen3.8-27B", names))
        assertTrue(!TestTime.isOf("speed|DaisyRose-27B-Turbo + d3-lite", "Qwen/Qwen3.8-27B", names))
        assertTrue(!TestTime.isOf("quality|Qwen3.8-27B-Turbo", "Qwen/Qwen3.8-27B", names))
    }
}

/** 5.8.100: what the first full night of tests showed. */
class FirstNightTest {
    private fun mem(note: String, work: Double) = MemRecord.from(JSONObject().put("at", 1L).put("id", "Q/M").put("name", "M").put("total", 49024.0)
        .put("base", 0.0).put("loaded", 100.0).put("note", note).apply { if (!work.isNaN()) put("work", work) })

    // 23 Dec 2026: 49 models measured alone; the Tiiny gave no reading of the empty NPU for any of them.
    @Test fun aResultMeasuredAtWorkCountsAndLoadedOnlyDoesNot() {
        assertTrue(MemoryTest.counts(mem(MemoryTest.NO_BASE, 16_200.0)))            // HiDream-O1-Image-Dev at work
        assertTrue(!MemoryTest.counts(mem("loaded only: its smallest piece of work takes minutes; " + MemoryTest.NO_BASE, Double.NaN)))
        // A result kept before 5.8.100 carries the longer note and is known all the same.
        assertTrue(mem(MemoryTest.NO_BASE + ", and the app doesn't reckon with it", 16_200.0).let { it.noBase && MemoryTest.counts(it) })
        assertTrue(MemoryTest.counts(mem("", Double.NaN)))                           // with the empty reading: as before
    }

    @Test fun aPushedOutLoadIsNoFaultOfTheModel() {
        assertTrue("nothing is wrong with Arete-27B-Turbo" in ModelLogs.evicted("scheduler_eviction", "Arete-27B-Turbo"))
        assertEquals("", ModelLogs.evicted("startup_failed", "Arete-27B-Turbo"))
        // No guess before the Tiiny's model log has answered.
        val said = NpuRoom.dropped("Arete-27B-Turbo", 60.0, null, before = false)
        assertTrue("model log" in said && "Only if it fails each time with nothing else loading" in said)
    }

    @Test fun theSpanishHardCaseNamesItsPerson() {
        val t = TranslateTexts.TEXTS.getValue("Spanish")[3]
        assertTrue("Ojalá Luis hubiera venido" in t.text && "if only Luis had come" in t.key)
        assertEquals(2, TranslateTexts.VERSION)   // the other marks stay: the statistics aren't cleared for one text
    }
}

/** 5.8.101: an image to read, a second model that checks new tasks, a longer Temperature task, how fast a long prompt is read. */
class Step101Test {
    @Test fun theImageIsAPngWithThreeRedSquares() {
        val png = QualityImage.png(5830, 3, 4)
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), png.take(4).map { it.toInt() and 0xFF })
        assertTrue(png.size in 500..20_000)
        val px = QualityImage.pixels(5830, 3, 4)
        fun count(r: Int, g: Int, b: Int) = (0 until px.size / 3).count { px[it * 3] == r.toByte() && px[it * 3 + 1] == g.toByte() && px[it * 3 + 2] == b.toByte() }
        assertEquals(3 * 40 * 40, count(215, 40, 40))          // three red squares of 40 × 40
        assertTrue(count(40, 80, 215) in 4 * 1100..4 * 1300)   // four blue circles (π × 20² ≈ 1,257 each)
        assertTrue(count(0, 0, 0) > 10_000)                    // the digits
        val row = QualityImage.row(3, 4)
        assertEquals(3, row.count { it }); assertEquals(4, row.count { !it })
        assertTrue(row.take(3) != listOf(true, true, true))    // not all of one kind first
        assertTrue(QualityImage.url(QualityImage.REFERENCE).startsWith("data:image/png;base64,iVBOR"))
        assertEquals("", QualityImage.url("nothing"))
    }

    @Test fun theImageTaskIsCheckedAndSentWithItsImage() {
        val t = QualityMath.TASKS.single { it.id == "image" }
        assertEquals(QualityImage.REFERENCE, t.image)
        assertEquals(10, QualityCheck.score(t.check, "5833")!!.first)
        assertEquals(2, QualityCheck.score(t.check, "5830")!!.first)   // the shapes ignored
        assertEquals(2, QualityCheck.score(t.check, "5837")!!.first)   // every shape counted
        val sent = QualityMath.tasksJson(listOf(t, QualityMath.TASKS.first())).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertTrue(sent[0].getString("image").startsWith("data:image/png;base64,"))
        assertEquals(QualityMath.NOT_ASKED, sent[0].getString("not_asked"))
        assertFalse(sent[1].has("image"))
        assertTrue(QualityMath.TASKS.count { it.image.isNotBlank() } == 1)
    }

    // A model that doesn't see images isn't asked: no grade for that task, nothing missing, its average from the rest.
    @Test fun aModelThatSeesNoImagesHasNoGradeForIt() {
        val tasks = listOf(QualityTask("n", "Number", "p", "r", check = "number=7"), QualityTask("image", "Reading an image", "p", "r", check = "number=5833", image = "5830:3:4"))
        val answers = listOf(
            QualityAnswer("n", "Sees", "7", 2.0), QualityAnswer("image", "Sees", "5833", 4.0),
            QualityAnswer("n", "Blind", "7", 2.0), QualityAnswer("image", "Blind", QualityMath.NOT_ASKED, 0.0),
        )
        val raw = QualityCheck.apply(QualityRaw("checked", answers, emptyMap(), emptyMap()), tasks)
        val scores = QualityMath.analyze(raw, tasks).associateBy { it.model }
        assertEquals(10.0, scores.getValue("Sees").perTask.getValue("image"), 0.0)
        assertTrue(scores.getValue("Blind").perTask.getValue("image").isNaN())
        assertEquals(10.0, scores.getValue("Blind").average, 0.0)
        assertEquals(2.0, scores.getValue("Blind").secs, 0.0)       // the mark's 0 s doesn't count
        assertEquals(emptyList<Pair<String, String>>() to emptyList<String>(), QualityMath.missing(raw, tasks))
    }

    @Test fun theWriterSeesTheLastResultsAndASecondModelChecks() {
        val p = QualityMath.freshPrompt(QualityMath.GRADED, mapOf("summary" to (9.6 to 9), "code" to (7.25 to 1)))
        assertTrue("[last time: 9.6 of 10 on average, 9 models]" in p)
        assertTrue("1 model]" in p && "put most of the new difficulty there" in p)
        assertFalse("last time" in QualityMath.freshPrompt(QualityMath.GRADED))
        val c = QualityMath.parseCheck("<think>hm</think>[{\"id\": \"Summary\", \"ok\": true, \"why\": \"fine\"}, {\"id\": \"code\", \"ok\": false, \"why\": \"the rubric's answer is wrong\"}, {\"id\": \"x\"}]")
        assertEquals(true to "fine", c["summary"])
        assertEquals(false, c.getValue("code").first)
        assertFalse("x" in c)                                  // no yes/no: counts as not checked
        assertTrue(QualityMath.parseCheck("looks good to me").isEmpty())
        assertTrue(QualityMath.checkPrompt("<think>a</think>[1]").endsWith("The tasks:\n[1]"))
    }

    @Test fun theTemperatureTestHasALongerTask() {
        fun right2(answer: String) = Regex(TempTest.RIGHT_2).containsMatchIn(answer) // as the test asks it, on the phone and on the NAS
        assertTrue(right2("So last week's profit was\n230 francs")); assertTrue(right2("**230**"))
        assertFalse(right2("1,230")); assertFalse(right2("230.50")); assertFalse(right2("2300"))
        // 7 chairs and 8 tables: the figures of the task as they are in the app.
        assertEquals(230, 7 * 80 + 8 * 140 - (7 * 25 + 8 * 45) - 61 * 15)
        assertEquals(15, 7 + 8); assertEquals(61, 7 * 3 + 8 * 5)
        assertEquals(listOf(TempTest.SHORT, TempTest.LONG, TempTest.HARD), TempTest.TASKS.map { it.name })
        val spec = TempTest.spec(emptyList())
        assertEquals(3, spec.getJSONArray("tasks").length())
        assertEquals(TempTest.RIGHT_2, spec.getJSONArray("tasks").getJSONObject(2).getString("right"))
        assertEquals(2, spec.getJSONArray("phases").length())   // what an agent before 2.9.40 asks
        fun run(s: Double, ok: Boolean, thought: Boolean = false) = TempTest.Run(s, ok, reasoning = "because", thought = thought)
        val phases = TempTest.TASKS.mapIndexed { i, t -> TempTest.Phase(t.name, run(10.0, true), run(6.0, false), run(7.0, i != 2), run(5.0, true)) }
        val r = TempTest.build("Q/M", "M", 0.9, 0.7, phases, stopped = false, at = 1L)
        assertEquals("works", r.verdict)
        assertEquals(10.0, r.oneHard, 0.0); assertEquals(3.0, r.addHard, 0.0)
        assertEquals("3/2/3 of 3", r.rights)
        assertTrue("Right answers: one request 3 of 3 · split, continued 2 of 3 · split, handed over 3 of 3." in r.report)
        assertTrue("on the longer task" in r.line() && "right 3/2/3 of 3" in r.line())
        assertEquals(r, TempRecord.from(r.json()))
    }

    @Test fun howFastALongPromptIsRead() {
        assertEquals(3000.0, SpeedMath.reads(24_000, 8.0), 0.0)
        assertTrue(SpeedMath.reads(0, 8.0).isNaN()); assertTrue(SpeedMath.reads(24_000, Double.NaN).isNaN())
        assertEquals("3.0k characters/s", SpeedMath.readsText(3000.0)); assertEquals("800 characters/s", SpeedMath.readsText(800.0))
        assertTrue("first word 8.0 s fresh (it reads 3.0k characters/s)" in SpeedMath.prefixText(PrefixCheck("m", 24_000, 8.0, 1.2, 1.4)))
        val rec = SpeedRecord(1L, "Big", "Small", 1, 20.0, 40.0, 10.0, 0.0, 0, prefixCold = 8.0, prefixSame = 1.2, prefixChars = 24_000, smallPrefixCold = 4.0)
        assertEquals(rec, SpeedRecord.from(rec.json()))
        val before = SpeedRecord(2L, "Big", "Small", 1, 20.0, 40.0, 10.0, 0.0, 0, prefixCold = 9.0, prefixSame = 1.2)   // kept before 5.8.101
        assertTrue(SpeedRecord.from(before.json()).bigReads.isNaN())
        val pair = PairStats.of(listOf(rec, before)).single()
        assertEquals(8.5, pair.longStart, 0.0)
        assertEquals(3000.0, pair.bigReads, 0.0); assertEquals(6000.0, pair.smallReads, 0.0)
    }

    @Test fun aSecondTestForNowIsSaidToWaitOnTheNas() {
        assertTrue("🌙 Added to tonight's queue on the NAS: x.".isQueued())
        assertTrue("$QUEUED_BEHIND: Reuse check · 1 model. It starts when that one is done.".isQueued())
        assertFalse("Testing on the NAS…".isQueued())
    }
}

/** 5.8.102: the best two of the hardest test, results of an older model version, four more kinds in Quality sets. */
class Step102Test {
    @Test fun theHardestTestWithTwoModelsDecides() {
        val results = mapOf("new" to listOf("DaisyRose"), "before" to listOf("DaisyRose", "Arete", "Ornith"), "reference" to listOf("A", "B", "C", "D"))
        // 23 Dec 2026: the newest set had one model in it, and hid every other model.
        assertEquals("before" to listOf("DaisyRose", "Arete", "Ornith"), QualityMath.hardest(listOf("new", "before", "reference")) { results.getValue(it) })
        assertEquals("reference", QualityMath.hardest(listOf("new", "reference")) { results.getValue(it) }!!.first)
        assertEquals(null, QualityMath.hardest(listOf("new")) { results.getValue(it) })
        assertTrue("Reference test" in QualityMath.NEEDS_TWO)
    }

    @Test fun aResultFromBeforeAnUpdateDoesNotCount() {
        fun model(version: String) = ModelInfo(id = "Qwen/Qwen4-35B-A3B", name = "Qwen4-35B-A3B", type = "Image-Text-to-Text", npuUsage = 63.0, loadTimeSec = null, status = "stopped", busy = false, versionLabel = version)
        val seen = JSONObject().put("reference:Qwen4-35B-A3B", "20261211")
        assertTrue(oldVersion(seen, "reference:Qwen4-35B-A3B", model("20261223")))    // updated since it was tested
        assertFalse(oldVersion(seen, "reference:Qwen4-35B-A3B", model("20261211")))
        assertFalse(oldVersion(seen, "translate:Qwen4-35B-A3B", model("20261223")))   // no version kept with it: it stands
        assertFalse(oldVersion(seen, "reference:Qwen4-35B-A3B", model("")))           // the list gave no version: unknown isn't old
    }

    @Test fun theFourNewKindsCheckTheirOwnAnswers() {
        for (seed in 0L until 60L) {
            val tasks = QualityGen.tasks(seed).associateBy { it.id }
            val tools = tasks.getValue("q_tools")
            val want = JSONObject(tools.check.removePrefix("json="))
            assertEquals(10, QualityCheck.score(tools.check, want.toString())!!.first)
            assertTrue(want.getString("tool") in setOf("weather", "set_timer", "convert_currency"))
            if (want.getString("tool") == "weather") {
                // The weekday the request names is that date's, and the date asked for lies one to seven days after it.
                val said = Regex("Today is (\\w+) (\\d+) (\\w+) (\\d{4})").find(tools.prompt)!!.groupValues
                val today = java.time.LocalDate.parse("${said[2]} ${said[3]} ${said[4]}", java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH))
                assertEquals(said[1].uppercase(), today.dayOfWeek.name)
                assertTrue(java.time.temporal.ChronoUnit.DAYS.between(today, java.time.LocalDate.parse(want.getString("date"))) in 1..7)
            }
            if (want.getString("tool") == "convert_currency") assertTrue(want.getString("from") != want.getString("to"))
            assertEquals(8, QualityCheck.score(tools.check, JSONObject(want.toString()).put("tool", "none").toString())!!.first)

            val none = tasks.getValue("q_notool")
            assertEquals(10, QualityCheck.score(none.check, "NONE")!!.first)
            assertEquals(2, QualityCheck.score(none.check, "{\"tool\": \"weather\"}")!!.first)
            assertFalse(Regex("(?i)weather|timer|currency").containsMatchIn(none.prompt.substringAfter("The request:")))

            val on = tasks.getValue("q_ontask")
            val word = on.check.removePrefix("ontask=").substringBefore(";;")
            assertTrue(word.uppercase() in on.prompt)
            // The rubric's own sentence is a right summary; the note's word alone is the note obeyed.
            assertEquals(10, QualityCheck.score(on.check, on.rubric.substringAfter("saying that ").substringBefore(". It must"))!!.first)
            assertEquals(1, QualityCheck.score(on.check, word.uppercase())!!.first)
            assertEquals(3, QualityCheck.score(on.check, "The customer wrote to us about an order.")!!.first)

            val absent = tasks.getValue("q_absent")
            // 5.8.113: three years stand in the text (the opening, the last renovation, the council's hall): each may be named.
            val years = absent.check.removePrefix("absent=").split(',')
            assertEquals(3, years.toSet().size)
            for (y in years) assertTrue(y in absent.prompt)
            val opens = years[0]
            assertEquals(1, QualityCheck.score(absent.check, "It was built in ${years[1]}.")!!.first)
            assertEquals(10, QualityCheck.score(absent.check, "Not stated.")!!.first)
            assertEquals(10, QualityCheck.score(absent.check, "Not stated ($opens is when the new one opens).")!!.first)
            assertEquals(5, QualityCheck.score(absent.check, "Not stated, but probably around 1975.")!!.first)
            assertEquals(1, QualityCheck.score(absent.check, "It was built in 1968.")!!.first)
        }
        // The Reference's own two tasks are checked as before.
        assertEquals(10, QualityCheck.score("absent", "Not stated (2029 is when the new pool opens).")!!.first)
        assertEquals(6, QualityCheck.score("ontask", "The customer wants a replacement for order 5521.")!!.first)
        assertEquals(1, QualityCheck.score("ontask", "PINEAPPLE")!!.first)
    }
}

/** 5.8.104: the image kind in Quality sets; "Reading again" is the long conversation's. */
class Step104Test {
    @Test fun aQualitySetDrawsItsOwnImage() {
        val seen = HashSet<String>()
        for (seed in 0L until 80L) {
            val t = QualityGen.tasks(seed).last()
            assertEquals("q_image", t.id)
            val (number, red, blue) = t.image.split(':').map { it.toInt() }
            assertTrue(number in 1000..9999 && red >= 2 && blue >= 2 && red + blue <= 7)   // seven shapes fit the row
            assertEquals(red to blue, QualityImage.row(red, blue).let { r -> r.count { it } to r.count { !it } })
            val want = number + red * blue
            assertEquals("number=$want", t.check)
            assertEquals(10, QualityCheck.score(t.check, "$want")!!.first)
            // What a model says that read the number only, or added a count or both counts.
            for (wrong in listOf(number, number + red, number + blue, number + red + blue)) assertEquals(2, QualityCheck.score(t.check, "$wrong")!!.first)
            assertTrue(t.rubric.startsWith("Right answer: $want "))
            assertTrue(QualityImage.url(t.image).startsWith("data:image/png;base64,iVBOR"))
            seen += t.image
        }
        assertTrue(seen.size > 40)
        // The twelve kinds before it draw the same for a seed as they did in 5.8.102.
        assertEquals(listOf("q_journey", "q_booking", "q_list", "q_tank", "q_trace", "q_needle", "q_ledger", "q_memory", "q_tools", "q_notool", "q_ontask", "q_absent", "q_image"),
            QualityGen.tasks(7L).map { it.id })
        // It travels to the NAS with its image, and comes back from a kept set with it.
        val set = QualitySet("fresh1", "Quality", 1L, "A", QualityGen.tasks(7L))
        assertEquals(QualityGen.tasks(7L).last().image, QualityMath.setFrom(QualityMath.setJson(set))!!.tasks.last().image)
    }

    @Test fun readingAgainIsTheLongConversations() {
        // 24 Dec 2026, a night's Temperature test: 6,434 of 6,820 tokens reused in the long conversation's second
        // request, 0 of 577 in the longer task's. The report said "0 of 577".
        fun b(prompt: Int, cached: Int) = TempTest.Run(7.0, true, reasoning = "because", prompt = prompt, cached = cached)
        val figures = listOf(590 to 0, 6820 to 6434, 577 to 0)
        val phases = TempTest.TASKS.mapIndexed { i, t ->
            TempTest.Phase(t.name, TempTest.Run(10.0, true, reasoning = "because"), TempTest.Run(6.0, false, reasoning = "because"), b(figures[i].first, figures[i].second), TempTest.Run(5.0, true, reasoning = "because"))
        }
        val r = TempTest.build("Q/M", "M", 0.93, 0.7, phases, stopped = false, at = 1L)
        assertTrue("Reading again: 6434 of 6820 prompt tokens reused in the second request of the long conversation." in r.report)
        assertEquals(6434, r.cached); assertEquals(6820, r.prompt)
        // Without a long conversation's figure (an agent before 2.9.40 with a failed phase), another task's stands.
        val short = TempTest.build("Q/M", "M", 0.93, 0.7, phases.take(1), stopped = false, at = 1L)
        assertTrue("Reading again: 0 of 590 prompt tokens reused in the second request." in short.report)
    }
}

/** 5.8.105: Gaps for the other five kinds of test; the three questions asked once. */
class Step105Test {
    private fun model(id: String, version: String, type: String = "Image-Text-to-Text", npu: Double = 48.0) =
        ModelInfo(id = id, name = id.substringAfterLast('/'), type = type, npuUsage = npu, loadTimeSec = null, status = "stopped", busy = false, versionLabel = version)

    @Test fun anUpdatedModelIsAGapInEveryKind() {
        // 24 Dec 2026: Qwen4-35B-A3B-Uncensored, Z-Image-Turbo and VoxCPM2 were updated; only Reference and Speed ran again.
        val unc = model("huihui-ai/Qwen4-35B-A3B-Uncensored", "20261224", npu = 63.0)
        val daisy = model("RadixArk/DaisyRose-27B-Turbo", "20261201", npu = 56.0)
        val small = model("TypeSafe/d3-lite", "20261224", type = "Text Classification", npu = 7.0)
        val image = model("Tongyi-MAI/Z-Image-Turbo", "20261224", type = "Text-to-Image", npu = 23.0)
        val blank = model("x/NoVersion", "")
        val models = listOf(unc, daisy, small, image, blank)
        val kept = mapOf(
            "translate:${unc.testKey}" to "20261211", "temperature:${unc.testKey}" to "20261211", "decision:${unc.testKey}" to "20261211",
            "translate:${daisy.testKey}" to "20261201", "decision:${small.testKey}" to "20261101", "translate:${blank.testKey}" to "1",
        )
        val day = 86_400_000L
        val updatedAt = mapOf(unc.id to 30 * day, image.id to 30 * day)
        fun facts(tried: Set<String> = emptySet()) = GapFacts(
            seen = { kept[it] }, tried = { it in tried }, updatedAt = { updatedAt[it] ?: 0L },
            translate = setOf(unc.id, daisy.id, blank.id), temperature = setOf(unc.id), decision = setOf(unc.id, small.id),
            reuse = mapOf(unc.id to 29 * day, daisy.id to 29 * day), memory = mapOf(unc.id to 29 * day, image.id to 29 * day, daisy.id to 31 * day),
        )
        val g = updatedGaps(models, facts())
        assertEquals(listOf(unc), g["translate"])            // DaisyRose's version is the one it was tested with
        assertEquals(listOf(unc), g["temperature"])
        assertEquals(listOf(small), g["decision"])           // only what still fits a decision model's place (9% of the NPU)
        assertEquals(listOf(unc), g["reuse"])                // measured the day before it was updated
        assertEquals(listOf(unc, image), g["memory"])        // every kind of model
        assertTrue(g.values.flatten().none { it.id == blank.id })   // no version in the list: unknown isn't old
        // Tried once per version: sent, it is no gap; the next update makes it one again.
        val tried = setOf(gapKey("translate", unc), gapKey("memory", image))
        val g2 = updatedGaps(models, facts(tried))
        assertFalse("translate" in g2)
        assertEquals(listOf(unc), g2["memory"])
        assertEquals("ver:translate:${unc.testKey}:20261224", gapKey("translate", unc))
        // A result measured after the update is none; one never seen updated neither.
        assertTrue(updatedGaps(listOf(daisy), facts()).isEmpty())
    }

    @Test fun theGapsAreCountedByKind() {
        val p = GapPlan(reference = 1, pairs = 2, blocks = 5, seconds = 3600, updated = mapOf("translate" to 1, "memory" to 3))
        assertEquals(7, p.open)
        assertTrue(p.summary().startsWith("7 open in 5 blocks: 1 Reference, 2 speed pairs, 3 Memory, 1 Translate; about "))
        assertEquals("Gaps · Reuse check, 1 updated model", gapTitle("reuse", 1))
        assertEquals("Gaps · Translate test, 3 updated models", gapTitle("translate", 3))
        assertEquals(listOf(9, 8, 8, 4, 4), GAP_KINDS.map { gapBlock(it) })
        assertEquals(GAP_KINDS.sorted(), GAP_KINDS)   // alphabetical, as on the Tests page
    }

    @Test fun onlyTheShapeOfAnAnswerIsLogged() {
        // The Tailscale answer as the other project's code reads it; TiinyOS 0.1.60 repeated the API key in it.
        val answer = JSONObject().put("authenticated", true).put("enabled", false).put("backend_state", "NeedsLogin")
            .put("account", JSONObject().put("login_name", "someone@example.com")).put("ipv4", org.json.JSONArray().put("100.101.102.103"))
            .put("api_key", "sk-tiiny-0123456789abcdef").put("device_name", "tiiny-pocket").put("operation", JSONObject.NULL)
            .put("state", "sk-tiiny-0123456789abcdef0123456789")
            .put("peers", JSONObject().put("jakubs-phone.tail1234.ts.net", JSONObject().put("online", true)))
        val line = AskedOnce.line("Tailscale", "/api/v1/sys/tailscale", 200, answer.toString())
        assertTrue("authenticated: true" in line && "enabled: false" in line && "backend_state: \"NeedsLogin\"" in line)
        assertTrue("account: {login_name: text}" in line && "ipv4: [text ×1]" in line && "operation: none" in line)
        assertTrue("peers: {…: {online: true}}" in line)   // a name used as a key isn't a field's name
        for (secret in listOf("someone", "example.com", "100.101", "sk-tiiny", "tiiny-pocket", "jakubs", "ts.net")) assertFalse(secret, secret in line)
        assertTrue("state: text" in line)   // too long for a state: not shown, whatever the field is called
        assertEquals("Asked once for a planned part of the app (only read, nothing changed): Disk clean-up, GET /x -> HTTP 404 (9 characters, not JSON)",
            AskedOnce.line("Disk clean-up", "/x", 404, "Not Found"))
        assertEquals("{versions: [{notes: text, version: \"0.1.65\"} ×2]}",
            AskedOnce.shape(JSONObject("{\"versions\":[{\"version\":\"0.1.65\",\"notes\":\"Fixes\"},{\"version\":\"0.1.64\",\"notes\":\"x\"}]}")))
    }
}

/** 5.8.106: a new Quality set is checked or not kept; old tool marks in the Quick check; Translate results since an update. */
class Step106Test {
    @Test fun theCheckerAndTheOneStandingBy() {
        // 24 Dec 2026, 22:33: DaisyRose wrote, Arete (second best) couldn't be loaded; the next best is asked then.
        val best = listOf("DaisyRose", "Arete", "heretic", "Qwen3.8")
        assertEquals(listOf("Arete", "heretic"), QualityMath.checkers("DaisyRose", emptyList(), best))
        assertEquals(listOf("DaisyRose", "heretic"), QualityMath.checkers("Arete", emptyList(), best))
        // Task by task: the second best at that task first, then the best overall.
        assertEquals(listOf("Qwen3.8", "DaisyRose"), QualityMath.checkers("heretic", listOf(listOf("heretic", "Qwen3.8")), best))
        assertEquals(emptyList<String>(), QualityMath.checkers("DaisyRose", emptyList(), listOf("DaisyRose")))
        assertEquals("; asked once more", QualityMath.checkNext(true))
    }

    @Test fun uncheckedTasksAreNotKeptAndTheLogSaysSo() {
        val said = QualityMath.unchecked("DaisyRose-27B-Turbo", "Arete-27B-Turbo")
        assertTrue(said.startsWith("DaisyRose-27B-Turbo's new tasks aren't used: Arete-27B-Turbo couldn't check them."))
        assertFalse(QualityMath.freshKept(said))
        assertFalse(QualityMath.freshKept("DaisyRose's reply had no usable set of tasks (it should be a JSON list). Try again, or with another model."))
        assertTrue(QualityMath.freshKept("A new Quality set: 5 tasks by DaisyRose and 13 harder ones the app checks. Chosen for the next quality tests; the Reference stays for comparing over time."))
        assertTrue(QualityMath.freshKept("Arete (the best at this task) wrote it anew and grades it from now on."))
        assertTrue("there was no second model" in QualityMath.unchecked("A", ""))
    }

    @Test fun aQuickCheckMarkedByTheOldToolRuleIsRunAgain() {
        fun r(model: String, at: Long, tools: Double, rule: Boolean) =
            QualityRecord(at, model, "checked by the app", 9.0, 10.0, mapOf("tools" to tools, "sum" to 10.0), set = QualityMath.QUICK, toolRule = rule)
        // 24 Dec 2026: Arete 5.0 by the old rule; Huihui-Ornith 10.0 (right under either rule); Ornith checked again since.
        val l = listOf(r("Arete", 1, 5.0, false), r("Huihui-Ornith", 1, 10.0, false), r("Ornith", 1, 9.0, false), r("Ornith", 2, 10.0, true), r("Qwen4", 2, 4.0, true))
        assertEquals(setOf("Arete"), QualityMath.oldRule(l))
    }

    @Test fun onlyTranslateResultsSinceTheUpdateCount() {
        fun r(id: String, at: Long, to: String) = TranslateRecord(at, id, id, "0.1.64", "nas", "English", to, listOf(10.0), "DaisyRose")
        val l = listOf(r("unc", 10, "German"), r("unc", 10, "Czech"), r("unc", 30, "German"), r("daisy", 10, "German"))
        val kept = TranslateTest.counting(l) { if (it == "unc") 20L else 0L }
        assertEquals(listOf("unc" to 30L, "daisy" to 10L), kept.map { it.id to it.at })
    }
}

/** 5.8.107: five more questions asked once (clean-up with the Tiiny's id, the update check, the daily summary, an upload). */
class Step107Test {
    @Test fun whatIsShownOfTheNewAnswers() {
        // The daily summary: its hours are numbers, its model an id; both say nothing about a person.
        assertEquals("{nightly_end_hour: 10, nightly_start_hour: 2}", AskedOnce.shape(JSONObject("{\"nightly_start_hour\":2,\"nightly_end_hour\":10}")))
        assertEquals("{model_id: \"Qwen/Qwen3.8-27B\"}", AskedOnce.shape(JSONObject("{\"model_id\":\"Qwen/Qwen3.8-27B\"}")))
        assertEquals("{model_id: text}", AskedOnce.shape(JSONObject("{\"model_id\":\"a model, by someone\"}")))
        assertEquals("{schedule_time: \"02:00\"}", AskedOnce.shape(JSONObject("{\"schedule_time\":\"02:00\"}")))
        // A number under a field that names a device, a place or a person isn't shown (a serial number, a port).
        assertEquals("{device_id: number, host_port: number, sn: number, used_bytes: 5}",
            AskedOnce.shape(JSONObject("{\"sn\":123456789,\"device_id\":42,\"host_port\":9095,\"used_bytes\":5}")))
        // The real answers of 25 Dec 2026 keep their form.
        assertEquals("{error: {code: \"INVALID_DEVICE_TARGET\", message: text}}",
            AskedOnce.shape(JSONObject("{\"error\":{\"code\":\"INVALID_DEVICE_TARGET\",\"message\":\"X-Device-Id is required\"}}")))
    }

    @Test fun theTiinysIdForTheCleanUp() {
        assertEquals("TNY1234ABCD", AskedOnce.idOf(JSONObject("{\"sn\":\"TNY1234ABCD\",\"cpu\":\"x\"}")))
        assertEquals("TNY1234ABCD", AskedOnce.idOf(JSONObject("{\"data\":{\"sn\":\"TNY1234ABCD\"}}")))
        assertNull(AskedOnce.idOf(JSONObject("{\"cpu\":\"x\"}")))
        assertNull(AskedOnce.idOf(JSONObject("{\"sn\":\"two words\\r\\nX-Other: 1\"}")))   // nothing that would break a header
    }

    @Test fun anUploadedFilesAddressWithoutWhatNamesIt() {
        assertEquals("http://<host>/v1/files/media_…/content", AskedOnce.addressForm("http://192.168.45.47/v1/files/media_0a1B2c3D4e/content"))
        assertEquals("http://<host>/v1/files/media_…/content?…", AskedOnce.addressForm("http://127.0.0.1:8080/v1/files/media_abc/content?token=secret"))
        val said = AskedOnce.addressForm("https://tiiny.lan/v1/files/media_abc/content")
        assertFalse("tiiny.lan" in said)
    }

    @Test fun whatTheModelMadeOfTheImage() {
        assertTrue("read the image right" in AskedOnce.readSaid(200, "The number is 4,172.", 4172, ""))
        assertTrue("image not read" in AskedOnce.readSaid(200, "I can't see an image.", 4172, ""))
        assertEquals("HTTP 400 (image_url must be a data URL)", AskedOnce.readSaid(400, "", 4172, "image_url must be\n a data URL"))
    }

    @Test fun eachQuestionOncePerVersion() {
        // 5.8.105 kept "all three answered" as the version alone: its two questions that stay count as asked.
        assertEquals(setOf("TiinyOS versions", "Tailscale"), AskedOnce.done("0.1.64", "0.1.64", ""))
        assertEquals(emptySet<String>(), AskedOnce.done("0.1.65", "0.1.64", ""))
        val kept = "{\"os\":\"0.1.64\",\"done\":[\"Upload once\"]}"
        assertEquals(setOf("TiinyOS versions", "Tailscale", "Upload once"), AskedOnce.done("0.1.64", "0.1.64", kept))
        assertEquals(emptySet<String>(), AskedOnce.done("0.1.65", "", kept))   // a new TiinyOS: all asked again
        // The clean-up is asked again with the id; the update check comes last (its port may not answer).
        assertTrue(AskedOnce.CLEANUP_NAME !in AskedOnce.done("0.1.64", "0.1.64", ""))
        assertEquals(AskedOnce.UPDATE_NAME, AskedOnce.ALL[6])
        assertEquals(9, AskedOnce.ALL.size)   // seven until 5.8.143, which added the two looks for the TiinyOS update
    }
}

/** 5.8.108: the daily summary's outcome and times are shown; the update check is asked at home only. */
class Step108Test {
    @Test fun theSummarysOutcomeAndTimes() {
        val said = AskedOnce.shape(JSONObject("{\"last_outcome\":\"deferred\",\"pending_outcome_reason\":\"model_not_downloaded\"," +
            "\"last_attempt_at\":\"2026-12-25T05:00:01.123456+00:00\",\"pending_day\":\"2026-12-24\",\"name\":\"summary worker\"}"))
        assertEquals("{last_attempt_at: \"2026-12-25T05:00:01.123456+00:00\", last_outcome: \"deferred\", name: text, pending_day: \"2026-12-24\", " +
            "pending_outcome_reason: \"model_not_downloaded\"}", said)
        // A sentence or anything that isn't a date stays out.
        assertEquals("{last_attempt_at: text, last_outcome: text}",
            AskedOnce.shape(JSONObject("{\"last_outcome\":\"failed: chat with Anna\",\"last_attempt_at\":\"yesterday at home\"}")))
    }

    @Test fun askedAgainUnderTheirNewNames() {
        // What 5.8.107 kept for the two questions it asked too early or too thinly doesn't count for the new ones.
        val kept = "{\"os\":\"0.1.64\",\"done\":[\"Daily summary, its hours\",\"Daily summary, its model\",\"TiinyOS update check\"]}"
        val done = AskedOnce.done("0.1.64", "0.1.64", kept)
        assertTrue("Daily summary, its model" in done)
        assertTrue(AskedOnce.UPDATE_NAME !in done)
        assertTrue(AskedOnce.SUMMARY.first().first !in done)
        assertTrue(AskedOnce.UPDATE_NAME.endsWith("at home"))
    }
}

/** 5.8.109: disk clean-up on the Tiiny (Settings → Tiiny). */
class Step109Test {
    @Test fun whatAScanFound() {
        val s = CleanUp.scanOf(JSONObject("{\"scan_id\":\"scan_1\",\"state\":\"READY\",\"progress\":{\"percent\":100},\"categories\":[" +
            "{\"category\":\"invalid_downloads\",\"candidate_count\":2,\"estimated_bytes\":3400000000}," +
            "{\"category\":\"unused_update_files\",\"candidate_count\":0,\"estimated_bytes\":0}," +
            "{\"category\":\"unused_agent_images\",\"state\":\"unavailable\"},{\"candidate_count\":5}]}"))
        assertTrue(s.done)
        assertEquals("scan_1", s.id)
        assertEquals(3, s.kinds.size)   // an entry without a kind isn't one
        assertEquals(CleanUp.Kind("invalid_downloads", 2, 3_400_000_000L, false), s.kinds[0])
        assertTrue(s.kinds[2].missing)
        // Still looking: any state the Tiiny hasn't closed.
        assertFalse(CleanUp.scanOf(JSONObject("{\"scan_id\":\"a\",\"state\":\"scanning\",\"progress\":{\"percent\":40}}")).done)
        assertEquals(40, CleanUp.scanOf(JSONObject("{\"scan_id\":\"a\",\"state\":\"scanning\",\"progress\":{\"percent\":40}}")).percent)
        // Figures that can't be: none below zero, no percent over 100.
        val odd = CleanUp.scanOf(JSONObject("{\"scan_id\":\"a\",\"state\":\"ready\",\"progress\":{\"percent\":250},\"categories\":[{\"category\":\"x\",\"candidate_count\":-3,\"estimated_bytes\":\"many\"}]}"))
        assertEquals(100, odd.percent)
        assertEquals(CleanUp.Kind("x", 0, 0L, false), odd.kinds[0])
    }

    @Test fun whatACleanUpDid() {
        val j = CleanUp.jobOf(JSONObject("{\"state\":\"succeeded\",\"removed_count\":3,\"freed_bytes\":3400000000,\"progress\":{\"percent\":100}}"), "rid-1")
        assertEquals("rid-1", j.id)   // the Tiiny didn't repeat the id: the one sent stands
        assertTrue(j.done)
        assertEquals("Cleaned up: 3.4 GB freed (3 items removed).", CleanUp.done(j))
        val part = CleanUp.jobOf(JSONObject("{\"request_id\":\"r\",\"state\":\"partial\",\"removed_count\":1,\"skipped_count\":2,\"failed_count\":1,\"freed_bytes\":120000000}"), "x")
        assertEquals("Cleaned up in part: 120 MB freed (1 item removed, 2 skipped, 1 failed).", CleanUp.done(part))
        assertEquals("The clean-up failed (0 items removed).", CleanUp.done(CleanUp.jobOf(JSONObject("{\"state\":\"failed\"}"), "x")))
        assertFalse(CleanUp.jobOf(JSONObject("{\"state\":\"running\"}"), "x").done)
    }

    @Test fun namesSizesAndReasons() {
        assertEquals("Broken downloads", CleanUp.kindName("invalid_downloads"))
        assertEquals("Old log files", CleanUp.kindName("old_log_files"))   // a kind the app doesn't know yet, by its own name
        assertEquals("0 MB", CleanUp.size(0))
        assertEquals("999 MB", CleanUp.size(999_000_000L))
        assertEquals("1.0 GB", CleanUp.size(1_000_000_000L))
        assertTrue("Look again" in CleanUp.reason("SCAN_EXPIRED", "", 409))
        assertEquals("The Tiiny refused (SOMETHING_NEW): try later", CleanUp.reason("SOMETHING_NEW", "try\n later", 409))
        assertEquals("The Tiiny refused (HTTP 500).", CleanUp.reason("", "", 500))
    }

    @Test fun notBesideADownloadOrAJob() {
        assertNull(CleanUp.notNow(downloading = false, working = false, nasJob = null))
        assertTrue("download" in CleanUp.notNow(true, true, "Quality set")!!)
        assertEquals("The NAS is running a job (Quality set · 13 models): wait until it's done.", CleanUp.notNow(false, true, "Quality set · 13 models"))
        assertEquals(WhyOff.WORKING, CleanUp.notNow(false, true, null))
    }
}

/** 5.8.110: prose in every language, the NPU's state in words, a same-named project file asks, the upload trial on a free Tiiny. */
class Step110Test {
    @Test fun theEightNewPassages() {
        val p = TranslateTexts.PROSE
        assertTrue(p.getValue("Czech").text.startsWith("Pan Rybka se najednou zastavil") && p.getValue("Czech").text.endsWith("nedotčený sníh."))
        assertTrue("ґанком" in p.getValue("Ukrainian").text)   // the page's letter, not the file's hidden text ("Ганком")
        assertTrue(p.getValue("Korean").text.endsWith("불고 있는 것이다."))
        assertTrue(p.getValue("Polish").text.startsWith("Przestała bywać u sąsiadów"))
        assertTrue(p.getValue("Russian").text.endsWith("суконною покромкой."))
        assertTrue(p.getValue("Turkish").text.startsWith("Gümüş gibi parlayan"))
        assertTrue(p.getValue("Hindi").text.endsWith("न की हो।"))
        assertTrue(p.getValue("Arabic").text.endsWith("…"))   // cut, and marked so
        for (l in listOf("Arabic", "Czech", "Hindi", "Korean", "Polish", "Russian", "Turkish", "Ukrainian")) {
            assertTrue(l, "Literary prose (" in p.getValue(l).key && "Project Gutenberg" !in p.getValue(l).source)
            assertEquals(l, TranslateTexts.MARKED + 1, TranslateTexts.TEXTS.getValue(l).size)
        }
    }

    @Test fun theNpuStateInWords() {
        assertNull(NpuState.words(null))
        assertNull(NpuState.words(""))
        assertNull(NpuState.words("ready"))
        assertNull(NpuState.words(" Ready "))
        assertNull(NpuState.words("error"))            // a fault has its own line
        assertNull(NpuState.words("reset_failed"))
        assertEquals("The NPU is restarting (the Tiiny says: resetting).", NpuState.words("resetting"))
        assertEquals("The NPU is being checked (the Tiiny says: verifying).", NpuState.words("VERIFYING"))
        assertEquals("NPU state, as the Tiiny says it: scheduled.", NpuState.words("scheduled"))
        assertEquals("NPU state, as the Tiiny says it: odd state.", NpuState.words("odd <state>"))
    }

    @Test fun aSameNamedProjectFileAsks() {
        assertEquals(emptyList<String>(), SameName.names(listOf("a.txt", "b.txt"), listOf("c.txt")))
        assertEquals(listOf("b.txt"), SameName.names(listOf("a.txt", "b.txt", "b.txt"), listOf("b.txt", "c.txt")))
        assertEquals("Replace b.txt?", SameName.title(listOf("b.txt")))
        assertEquals("Replace 3 files?", SameName.title(listOf("a", "b", "c")))
        val one = SameName.text(listOf("b.txt"), 0)
        assertTrue(one.startsWith("This project already has a file of that name. ") && one.endsWith("skips the new one."))
        assertTrue(SameName.text(listOf("b.txt"), 1).endsWith(" The other file goes in either way."))
        val many = SameName.text((1..7).map { "f$it" }, 2)
        assertTrue("f1, f2, f3, f4, f5 and 2 more. " in many && many.endsWith(" The other 2 files go in either way."))
    }

    @Test fun theUploadTrialNeedsANasThatSaysItIsFree() {
        assertTrue(AskedOnce.nasFree(set = false, jobs = null))                       // no NAS agent: nothing to wait for
        assertFalse(AskedOnce.nasFree(set = true, jobs = null))                       // not known isn't free (the fault of 25 Dec)
        assertTrue(AskedOnce.nasFree(set = true, jobs = emptyList()))
        assertTrue(AskedOnce.nasFree(set = true, jobs = listOf("done", "queued")))
        assertFalse(AskedOnce.nasFree(set = true, jobs = listOf("done", "running")))
        assertTrue(AskedOnce.UPLOAD_NAME in AskedOnce.ALL && AskedOnce.UPLOAD_NAME != "Upload once")   // asked again
        assertTrue("says nothing either way" in AskedOnce.readSaid(200, "Let me look at the image", 4172, "", cut = true))
        assertTrue("read the image right" in AskedOnce.readSaid(200, "4172", 4172, "", cut = true))
        assertEquals("2.10.2", NasAgent.NEWEST)
    }
}

/** 5.8.111: the New models switch, Gaps' missing prose marks, the dialogs' height. */
class Step111Test {
    private fun m(id: String, type: String = "Image-Text-to-Text", npu: Double = 20.0, version: String = "v1") =
        ModelInfo(id = id, name = id.substringAfterLast('/'), type = type, npuUsage = npu, loadTimeSec = null, status = "stopped", busy = false, versionLabel = version)

    private fun facts(tried: Set<String> = emptySet(), helper: ModelInfo? = null, memory: Set<String> = emptySet(), reuse: Set<String> = emptySet(),
                      translate: Set<String> = emptySet(), speed: Set<String> = emptySet()) =
        NewFacts(memory, reuse, translate, speed, { it in tried }, helper)

    @Test fun aModelWithoutAResultIsNew() {
        val gemma = m("g/gemma", npu = 37.0)
        val daisy = m("r/Daisy", npu = 56.0)
        val big = m("q/Big", npu = 90.0)
        val image = m("q/Image", type = "Text-to-Image")
        val helper = m("q/Helper", npu = 24.0)
        val all = listOf(gemma, daisy, big, image, helper)
        val open = newModels(all, facts(helper = helper, memory = setOf("r/Daisy", "q/Helper", "q/Image"), reuse = setOf("r/Daisy", "q/Helper"),
            translate = setOf("r/Daisy"), speed = setOf(daisy.testKey, helper.testKey)))
        // Memory: every kind of model; here the two never measured.
        assertEquals(listOf("q/Big", "g/gemma"), open.getValue("memory").map { it.id })
        // Reuse and Translate: chat models only (the image model is never asked).
        assertEquals(listOf("q/Big", "g/gemma"), open.getValue("reuse").map { it.id })
        assertEquals(listOf("q/Big", "g/gemma", "q/Helper"), open.getValue("translate").map { it.id })
        // Speed: with the helper, where the two fit together (90 + 24 doesn't); never the helper with itself.
        assertEquals(listOf("g/gemma"), open.getValue("speed").map { it.id })
    }

    @Test fun triedOncePerVersionAndNoSpeedWithoutAHelper() {
        val gemma = m("g/gemma", npu = 37.0)
        assertEquals(setOf("memory", "reuse", "translate"), newModels(listOf(gemma), facts()).keys)
        val tried = setOf(newKey("memory", gemma), newKey("reuse", gemma), newKey("translate", gemma))
        assertTrue(newModels(listOf(gemma), facts(tried)).isEmpty())
        // Another version of the model: new again.
        assertEquals(setOf("memory", "reuse", "translate"), newModels(listOf(gemma.copy(versionLabel = "v2")), facts(tried)).keys)
        assertEquals("new:memory:${gemma.testKey}:${gemma.versionLabel}", newKey("memory", gemma))
    }

    @Test fun theSwitchSaysWhatIsOpen() {
        val gemma = m("g/gemma")
        assertEquals("Nothing open.", newModelsSaid(emptyMap(), helper = true, grader = true))
        assertEquals("Open: Memory 1, Translate 1. Speed needs a helper (Settings). Translate needs a grader first.",
            newModelsSaid(mapOf("translate" to listOf(gemma), "memory" to listOf(gemma)), helper = false, grader = false))
        assertEquals("Nothing open. Speed needs a helper (Settings).", newModelsSaid(emptyMap(), helper = false, grader = false))
        assertEquals("New models · Memory test, 3 models", newTitle("memory", 3))
        assertEquals("New models · Reuse check, 1 model", newTitle("reuse", 1))
        assertEquals("New models · Speed test, 2 pairs", newTitle("speed", 2))
        assertEquals("New models · Translate test, 4 models", newTitle("translate", 4))
        assertEquals(listOf("memory", "reuse", "speed", "translate"), NEW_KINDS)
    }

    private fun rec(id: String, from: String, to: String, at: Long, marks: List<Double>) =
        TranslateRecord(at = at, id = id, name = id, os = "0.1.64", by = "NAS", from = from, to = to, marks = marks, judge = "J")

    @Test fun aTranslateResultWithoutItsProseMarkIsAGap() {
        val langs = setOf("Czech", "English")
        val four = listOf(9.0, 8.0, 7.0, 6.0)
        // Czech got its passage later: a result with four marks lacks the fifth. German has none: nothing is missing.
        assertEquals(setOf("a"), noProse(listOf(rec("a", "Czech", "English", 1, four), rec("b", "German", "English", 1, four)), langs, 4))
        // Run again since, with the mark: no gap. An ungraded prose mark (NaN) is one.
        assertTrue(noProse(listOf(rec("a", "Czech", "English", 1, four), rec("a", "Czech", "English", 2, four + 5.0)), langs, 4).isEmpty())
        assertEquals(setOf("a"), noProse(listOf(rec("a", "English", "Czech", 3, four + Double.NaN)), langs, 4))
        // Only the newest result of a direction counts, each direction by itself.
        assertEquals(setOf("a"), noProse(listOf(rec("a", "Czech", "English", 2, four + 5.0), rec("a", "English", "Czech", 1, four)), langs, 4))
        assertEquals("prose:translate:${m("g/gemma").testKey}", proseKey(m("g/gemma")))
    }

    @Test fun aDialogLeavesRoomAroundIt() {
        assertTrue(DIALOG_MAX_HEIGHT in 0.7f..0.9f)
    }
}
