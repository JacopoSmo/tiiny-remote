package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.135: the trial that asks the Tailscale app on the phone to switch its VPN. */
class VpnTrialTest {
    private val ts = setOf("100.101.102.103", "fd7a:115c:a1e0::1")
    private val wg = setOf("10.8.0.3")

    @Test fun `an address of Tailscale's is told from another VPN's`() {
        assertTrue(TailscaleApp.own("100.101.102.103"))
        assertTrue(TailscaleApp.own("FD7A:115C:A1E0::5f49"))
        assertTrue(!TailscaleApp.own("10.8.0.3"))
        assertTrue(!TailscaleApp.own("fd00::1"))
    }

    @Test fun `the trial is made only when there is something to switch and no other VPN is on`() {
        assertTrue(TailscaleApp.notTried(true, false, emptySet())!!.startsWith("not tried: the Tailscale app isn't installed"))
        assertTrue(TailscaleApp.notTried(true, true, ts)!!.startsWith("nothing to do"))
        assertTrue(TailscaleApp.notTried(false, true, emptySet())!!.startsWith("nothing to do"))
        assertTrue(TailscaleApp.notTried(false, true, wg)!!.startsWith("nothing to do"))
        // WireGuard on: asking Tailscale on would push it out, so it isn't asked.
        assertTrue(TailscaleApp.notTried(true, true, wg)!!.startsWith("not tried: another VPN"))
        assertNull(TailscaleApp.notTried(true, true, emptySet()))
        assertNull(TailscaleApp.notTried(false, true, ts))
    }

    @Test fun `a newer TiinyOS is found by the version inside its info part`() {
        val list = org.json.JSONObject("""{"data":{"current_version":"0.1.64","versions":[
            {"info":{"version":"0.1.64","description":"Old."}},
            {"info":{"version":"0.1.65","title":"Winter","description":"Faster loading.","required":false}}]}}""")
        assertEquals("Faster loading.", OsUpdate.notesOf(OsUpdate.entryOf(list, "0.1.65")))
        assertNull(OsUpdate.entryOf(list, "0.2.0"))
    }

    @Test fun `what happened names the way that worked`() {
        assertEquals("the Tailscale app switched its VPN on after a message to it (the first way), within 2 s.", TailscaleApp.said(true, 1, 2, true))
        assertTrue("the second way" in TailscaleApp.said(false, 2, 3, true))
        assertTrue("has no switch page" in TailscaleApp.said(true, 0, 0, false))
        assertTrue("neither the message nor" in TailscaleApp.said(true, 0, 0, true))
    }
}
