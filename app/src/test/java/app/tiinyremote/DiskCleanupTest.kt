package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.109: disk clean-up on the Tiiny (Settings → Tiiny). */
class DiskCleanupTest {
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
