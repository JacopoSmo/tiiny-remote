package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
