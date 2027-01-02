package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
