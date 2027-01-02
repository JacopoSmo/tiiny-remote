package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.145: the TiinyOS update by three buttons. What the page offers, from the Tiiny's two answers. */
class OsUpdateTest {
    private val ready = """{"code": 0, "data": {"activity": {"status": "idle"}, "admission": {"status": "ready"},
        "allowed_actions": ["download", "install", "clear_cache", "switch_env", "reboot", "shutdown"],
        "execution_gate": {"status": "open"}, "reboot_pending": false, "versions": {"current": "0.1.64"}}}"""
    private fun dev(s: String = ready) = OsUpdateSteps.deviceOf(JSONObject(s))!!
    private fun job(state: String, phase: String = "", type: String = "download", percent: Int? = null, target: String = "0.1.65") = OsUpdateSteps.jobOf(JSONObject(
        """{"code": 0, "data": {"id": "j1", "type": "$type", "state": "$state", "target_version": "$target", "execution": {"phase": "$phase"}""" +
            (if (percent == null) "" else """, "progress": {"percent": $percent}""") + "}}"))!!

    @Test fun `the answers seen on a Tiiny on 29 Dec are read`() {
        val d = dev()
        assertEquals("", d.blocked); assertTrue(d.idle); assertFalse(d.pending); assertEquals("0.1.64", d.current)
        assertTrue(d.allowed.containsAll(setOf("download", "install", "reboot")))
        assertNull(OsUpdateSteps.jobOf(JSONObject("""{"code": 0, "data": null}""")))
        assertNull(OsUpdateSteps.deviceOf(JSONObject("{}")))
    }

    @Test fun `nothing on offer greys the three buttons with the reason`() {
        val v = OsUpdateSteps.view(null, dev(), null, null, null)
        assertEquals("TiinyOS 0.1.64 is installed; nothing newer is offered.", v.line)
        assertEquals(OsUpdateSteps.NONE, v.download); assertEquals(OsUpdateSteps.NONE, v.install); assertEquals(OsUpdateSteps.NO_RESTART, v.restart); assertFalse(v.cancel)
    }

    @Test fun `an offer starts with Download and Install waits for it`() {
        val v = OsUpdateSteps.view("0.1.65", dev(), null, null, null)
        assertEquals(OsUpdateSteps.OK, v.download)
        assertEquals("Download it first.", v.install)
        assertEquals("TiinyOS 0.1.65 can be downloaded. Nothing is installed by that.", v.line)
    }

    @Test fun `a seen download makes Install possible but not while the NAS works`() {
        val v = OsUpdateSteps.view("0.1.65", dev(), null, "0.1.65", null)
        assertEquals("Downloaded already.", v.download); assertEquals(OsUpdateSteps.OK, v.install)
        assertEquals("The NAS is running a job on the Tiiny (Science): let it finish first.", OsUpdateSteps.view("0.1.65", dev(), null, "0.1.65", "Science").install)
        // An older download doesn't count for a newer offer.
        assertEquals("Download it first.", OsUpdateSteps.view("0.1.66", dev(), null, "0.1.65", null).install)
    }

    @Test fun `a running job shows its step and can be cancelled only while downloading`() {
        val down = OsUpdateSteps.view("0.1.65", dev(), job("RUNNING", "downloading", percent = 42), null, null)
        assertEquals("Downloading the update · 42% (TiinyOS 0.1.65).", down.line)
        assertTrue(down.cancel); assertTrue(down.busy)
        assertEquals("An update step is running.", down.download); assertEquals("An update step is running.", down.install); assertEquals(OsUpdateSteps.NO_RESTART, down.restart)
        val inst = OsUpdateSteps.view("0.1.65", dev(), job("RUNNING", "installing", type = "install"), "0.1.65", null)
        assertEquals("Installing (TiinyOS 0.1.65).", inst.line); assertFalse(inst.cancel)
    }

    @Test fun `an installed update waits for the restart button`() {
        val v = OsUpdateSteps.view("0.1.65", dev(), job("AWAITING_REBOOT", "awaiting_reboot", type = "install"), "0.1.65", null)
        assertEquals(OsUpdateSteps.OK, v.restart)
        assertEquals("The installed update waits for its restart.", v.download); assertEquals("The installed update waits for its restart.", v.install)
        val pending = dev(ready.replace("\"reboot_pending\": false", "\"pending_activation\": {\"job\": \"j1\", \"reboot_requests\": []}"))
        assertFalse(dev(ready.replace("\"reboot_pending\": false", "\"pending_activation\": {}")).pending)
        assertTrue(pending.needsRestart)
        assertEquals(OsUpdateSteps.OK, OsUpdateSteps.view(null, pending, null, null, null).restart)
        val asked = dev(ready.replace("\"reboot_pending\": false", "\"pending_activation\": {\"reboot_requests\": [{\"at\": 1}]}"))
        assertFalse(asked.needsRestart)
        assertEquals("The Tiiny is restarting.", OsUpdateSteps.view(null, asked, null, null, null).restart)
    }

    @Test fun `a Tiiny that is blocked or not ready greys both with the reason`() {
        val blocked = dev(ready.replace("{\"status\": \"open\"}", "{\"status\": \"blocked\", \"reason\": \"disk  full\"}"))
        val v = OsUpdateSteps.view("0.1.65", blocked, null, null, null)
        assertEquals("disk full", v.download); assertEquals("disk full", v.install)
        val busy = dev(ready.replace("\"idle\"", "\"busy\""))
        assertEquals("The Tiiny's update service is busy. Try again in a minute.", OsUpdateSteps.view("0.1.65", busy, null, null, null).download)
        val none = dev(ready.replace("\"download\", \"install\", ", ""))
        assertEquals("The Tiiny doesn't allow an update right now.", OsUpdateSteps.view("0.1.65", none, null, null, null).download)
        assertEquals("The Tiiny's update service gave no answer.", OsUpdateSteps.view("0.1.65", null, null, null, null).line)
        assertEquals("The Tiiny's update service gave no answer.", OsUpdateSteps.view(null, null, null, null, null).download)
    }

    @Test fun `a failed or cancelled job is said and Download is offered again`() {
        val failed = OsUpdateSteps.jobOf(JSONObject("""{"data": {"id": "j1", "type": "download", "state": "FAILED", "target_version": "0.1.65", "error": {"message": "no  space"}}}"""))!!
        val v = OsUpdateSteps.view("0.1.65", dev(), failed, null, null)
        assertTrue(v.line.startsWith("The update failed: no space. "))
        assertEquals(OsUpdateSteps.OK, v.download)
        // The log gets states only: the Tiiny's own sentence stays on the page.
        assertEquals("download of 0.1.65: FAILED (with an error text, shown on the page only)", OsUpdateSteps.logged(failed))
        assertEquals("download of 0.1.65: RUNNING, downloading", OsUpdateSteps.logged(job("RUNNING", "downloading")))
        assertEquals("job of ?: ?", OsUpdateSteps.logged(OsUpdateSteps.Job("x", "a b", "see 10.0.0.1", "", null, "v 1", "")))
        assertEquals("The update was cancelled", OsUpdateSteps.said(job("CANCELED")))
        assertEquals("Downloaded and checked", OsUpdateSteps.said(job("SUCCEEDED")))
    }

    @Test fun `versions are compared by their numbers`() {
        assertTrue(OsUpdateSteps.older("0.1.9", "0.1.61")); assertFalse(OsUpdateSteps.older("0.1.61", "0.1.61")); assertFalse(OsUpdateSteps.older("1.0", "0.1.61"))
        val old = dev(ready.replace("0.1.64", "0.1.58"))
        assertTrue(OsUpdateSteps.view("0.1.65", old, null, null, null).download.startsWith("TiinyOS 0.1.58 can't install 0.1.65 by itself"))
    }

    @Test fun `an offer the Tiiny has installed meanwhile shows no buttons`() {
        val v = OsUpdateSteps.view("0.1.64", dev(), null, "0.1.64", null)
        assertEquals("TiinyOS 0.1.64 is installed: the update is done.", v.line)
        assertEquals(OsUpdateSteps.NONE, v.download); assertEquals(OsUpdateSteps.NONE, v.install)
    }

    @Test fun `the offer is said with and without where to install it`() {
        val o = OsUpdate.Offer("0.1.65", "0.1.64", "")
        assertEquals("TiinyOS 0.1.65 is offered (your Tiiny has 0.1.64).", OsUpdate.offered(o))
        assertEquals(OsUpdate.offered(o) + " " + OsUpdate.WHERE, OsUpdate.said(o))
    }
}
