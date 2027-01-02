package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
