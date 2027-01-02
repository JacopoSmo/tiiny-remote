package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Tiiny that answers 502: locked, or unlocked and busy with a TiinyOS update (5.9.7; the install of 2 Jan 2027). */
class OsUpdateWaitTest {
    private fun dev(more: String = "", allowed: String = "\"download\", \"install\", \"reboot\"") = OsUpdateSteps.deviceOf(JSONObject(
        """{"code": 0, "data": {"activity": {"status": "idle"}, "admission": {"status": "ready"}, "allowed_actions": [$allowed], "versions": {"current": "0.1.64"}$more}}"""))!!
    private fun job(state: String, phase: String = "", type: String = "install") = OsUpdateSteps.jobOf(JSONObject(
        """{"code": 0, "data": {"id": "j1", "type": "$type", "state": "$state", "target_version": "0.1.65", "execution": {"phase": "$phase"}}}"""))!!

    @Test fun `no answer of the update service means locked`() {
        assertNull(OsUpdateSteps.behind502(null, null))
        assertNull(OsUpdateSteps.behind502(null, job("RUNNING", "installing")))
        assertFalse(DeviceState.LOCKED.awake)
    }

    @Test fun `an install under way is an update and nothing to unlock`() {
        val (state, said) = OsUpdateSteps.behind502(dev(), job("RUNNING", "installing"))!!
        assertEquals(DeviceState.UPDATING, state)
        assertTrue(state.awake)
        assertEquals("Installing (0.1.65). Its services are away meanwhile.", said)
    }

    @Test fun `installed the Tiiny waits for its restart and the button can be tapped`() {
        val j = job("AWAITING_REBOOT", "installing")
        val (state, said) = OsUpdateSteps.behind502(dev(), j)!!
        assertEquals(DeviceState.RESTART_DUE, state)
        assertTrue(OsUpdateSteps.FINISH in said)
        // Whatever the list of actions says: the job itself waits for the restart.
        assertEquals(OsUpdateSteps.OK, OsUpdateSteps.view(null, dev(allowed = "\"shutdown\""), j, null, null).restart)
        // Without the job, by the Tiiny's own word.
        assertEquals(DeviceState.RESTART_DUE, OsUpdateSteps.behind502(dev(", \"reboot_pending\": true"), null)!!.first)
    }

    @Test fun `unlocked with nothing to update its services are starting`() {
        assertEquals(DeviceState.STARTING, OsUpdateSteps.behind502(dev(), null)!!.first)
        // Starting for over five minutes is taken for locked; not before, and not when it isn't starting.
        assertFalse(OsUpdateSteps.startingTooLong(0L, 9_000_000L))
        assertFalse(OsUpdateSteps.startingTooLong(1_000L, 1_000L + OsUpdateSteps.STARTING_MOST_MS))
        assertTrue(OsUpdateSteps.startingTooLong(1_000L, 1_001L + OsUpdateSteps.STARTING_MOST_MS))
        assertEquals(DeviceState.STARTING, OsUpdateSteps.behind502(dev(", \"reboot_pending\": false"), job("SUCCEEDED"))!!.first)
        // A download takes no service away.
        assertEquals(DeviceState.STARTING, OsUpdateSteps.behind502(dev(), job("RUNNING", "downloading", type = "download"))!!.first)
    }

    @Test fun `the answer to a button names its job`() {
        assertEquals("j_2", OsUpdateSteps.jobOf(JSONObject("""{"code": 0, "data": {"job_id": "j_2", "state": "PENDING"}, "message": ""}"""))!!.id)
    }
}
