package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
