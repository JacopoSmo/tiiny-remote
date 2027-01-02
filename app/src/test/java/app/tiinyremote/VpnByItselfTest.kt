package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.140: switching by itself for the primary VPN, and the change-over to the secondary. */
class VpnByItselfTest {
    private val wg = VpnChoice.WIREGUARD
    private val ts = VpnChoice.TAILSCALE

    private fun decide(
        home: Boolean?, wgOn: Boolean = false, wgKnown: Boolean = true, tsOn: Boolean = false, tsOurs: Boolean = true,
        other: Boolean = false, reach: Boolean = false, offHome: Boolean = true, first: String = wg,
    ) = VpnAuto.decide(home, wgOn, wgKnown, tsOn, tsOurs, other, reach, offHome, first)

    @Test fun `at home the one of yours that is on goes off`() {
        assertEquals(VpnAuto.Act.WIREGUARD_OFF, decide(true, wgOn = true, reach = true))
        assertEquals(VpnAuto.Act.TAILSCALE_OFF, decide(true, tsOn = true, reach = true))
        assertEquals(VpnAuto.Act.TAILSCALE_OFF, decide(true, tsOn = true, reach = true, first = ts))
        // Whichever is the primary: what is on counts.
        assertEquals(VpnAuto.Act.WIREGUARD_OFF, decide(true, wgOn = true, first = ts))
    }

    @Test fun `at home nothing goes off that isn't yours or that you want kept on`() {
        assertEquals(VpnAuto.Act.NONE, decide(true, wgOn = true, offHome = false))
        assertEquals(VpnAuto.Act.NONE, decide(true, tsOn = true, offHome = false))
        // A VPN not told apart as WireGuard's, a Tailscale not set up for the Tiiny, another app's VPN.
        assertEquals(VpnAuto.Act.NONE, decide(true, wgOn = true, wgKnown = false))
        assertEquals(VpnAuto.Act.NONE, decide(true, tsOn = true, tsOurs = false))
        assertEquals(VpnAuto.Act.NONE, decide(true, other = true))
        // And nothing is ever switched on at home, reached or not.
        assertEquals(VpnAuto.Act.NONE, decide(true, reach = false))
    }

    @Test fun `away the primary comes on unless a VPN already leads to the Tiiny`() {
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(false))
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(false, first = ts))
        // Even when the Tiiny answers with no VPN on (a port opened, say): as before 5.8.140.
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(false, reach = true))
        assertEquals(VpnAuto.Act.NONE, decide(false, wgOn = true))
        assertEquals(VpnAuto.Act.NONE, decide(false, wgOn = true, first = ts))
        // Another app's VPN, or Tailscale beside a WireGuard primary: left alone while the Tiiny answers through it.
        assertEquals(VpnAuto.Act.NONE, decide(false, other = true, reach = true))
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(false, other = true, reach = false))
        assertEquals(VpnAuto.Act.NONE, decide(false, tsOn = true, reach = true))
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(false, tsOn = true, reach = false))
        // The primary is on already: whether it reaches is the change-over's matter, not a second switch.
        assertEquals(VpnAuto.Act.NONE, decide(false, tsOn = true, reach = false, first = ts))
    }

    @Test fun `where the app can't tell the primary comes on only when the Tiiny isn't reached`() {
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(null))
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(null, first = ts))
        assertEquals(VpnAuto.Act.NONE, decide(null, reach = true))
        assertEquals(VpnAuto.Act.NONE, decide(null, wgOn = true))
        assertEquals(VpnAuto.Act.NONE, decide(null, tsOn = true, first = ts))
        assertEquals(VpnAuto.Act.PRIMARY_ON, decide(null, tsOn = true))
    }

    @Test fun `the secondary is the other one and the change is said in words`() {
        assertEquals(ts, VpnAuto.secondary(wg))
        assertEquals(wg, VpnAuto.secondary(ts))
        assertEquals(30_000L, VpnAuto.CHANGE_AFTER_MS)
        assertEquals(6_000L, VpnAuto.SETTLE_MS)
        val toTailscale = VpnAuto.changingSaid(wg)
        assertTrue(toTailscale.startsWith("WireGuard, the primary VPN, didn't reach the Tiiny within 30 s"))
        assertTrue(toTailscale.contains("Tailscale, the secondary, on."))
        assertTrue(toTailscale.contains("the NAS isn't reached"))
        val toWireGuard = VpnAuto.changingSaid(ts)
        assertTrue(toWireGuard.contains("WireGuard, the secondary, on."))
        assertFalse(toWireGuard.contains("NAS"))
        assertTrue(toWireGuard.endsWith("The primary is tried again when your network changes."))
    }

    @Test fun `the guide and What's new tell it`() {
        val vpn = pageGuide(11).second
        assertTrue(vpn.any { it.title == "By itself" && it.text.contains("30 seconds") })
        assertTrue(vpn.any { it.title == "WireGuard" && it.text.contains("WireGuard on") })
        assertFalse(vpn.any { it.text.contains("WireGuard's only for now") })
    }
}
