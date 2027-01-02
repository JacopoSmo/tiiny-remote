package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
