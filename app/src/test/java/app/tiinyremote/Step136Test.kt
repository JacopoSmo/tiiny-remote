package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.136: the VPN page: which VPN is switched first, and the Tiiny reached at its Tailscale address. */
class Step136Test {
    @Test fun `the primary counts only when both are set up`() {
        assertEquals(VpnChoice.TAILSCALE, VpnChoice.first("tailscale", true, true))
        assertEquals(VpnChoice.WIREGUARD, VpnChoice.first("wireguard", true, true))
        // One set up: that one, whatever was chosen.
        assertEquals(VpnChoice.TAILSCALE, VpnChoice.first("wireguard", false, true))
        assertEquals(VpnChoice.WIREGUARD, VpnChoice.first("tailscale", true, false))
        // Neither: WireGuard, whose switch says what is missing.
        assertEquals(VpnChoice.WIREGUARD, VpnChoice.first("tailscale", false, false))
    }

    @Test fun `the Tiiny is reached over Tailscale only away, with Tailscale on and its address known`() {
        assertTrue(VpnChoice.overTailscale(true, false, false, true))
        assertTrue(VpnChoice.overTailscale(true, false, null, true))
        assertFalse(VpnChoice.overTailscale(true, false, true, true))  // at home: the usual address
        assertFalse(VpnChoice.overTailscale(false, false, false, true))
        assertFalse(VpnChoice.overTailscale(true, true, false, true))  // WireGuard leads home
        assertFalse(VpnChoice.overTailscale(true, false, false, false))
    }

    @Test fun `only the Tiiny's own addresses are exchanged and only for an address of Tailscale's`() {
        try {
            assertTrue(Route.set(setOf("192.168.45.47", "192.168.0.88"), "100.101.102.103"))
            assertTrue(Route.on)
            assertEquals("100.101.102.103", Route.host("192.168.45.47"))
            assertEquals("100.101.102.103", Route.host("192.168.0.88"))
            // The NAS keeps its address: it isn't in the Tailscale network.
            assertEquals("192.168.45.144", Route.host("192.168.45.144"))
            assertEquals("http://100.101.102.103/api/v1/models/?x=1", Route.url(java.net.URL("http://192.168.45.47/api/v1/models/?x=1")).toString())
            assertEquals("http://100.101.102.103:9109/api/stats", Route.url(java.net.URL("http://192.168.45.47:9109/api/stats")).toString())
            assertEquals("https://192.168.45.144:8765/status", Route.url(java.net.URL("https://192.168.45.144:8765/status")).toString())
            // Set again the same: nothing changed.
            assertFalse(Route.set(setOf("192.168.45.47", "192.168.0.88"), "100.101.102.103"))
            // An address outside Tailscale's range never becomes the route.
            assertTrue(Route.set(setOf("192.168.45.47"), "203.0.113.9"))
            assertFalse(Route.on)
            assertEquals("192.168.45.47", Route.host("192.168.45.47"))
        } finally {
            Route.set(emptySet(), null)
        }
    }

    @Test fun `the Tiiny's Tailscale address is kept only while it is signed in and on`() {
        fun state(signedIn: Boolean, on: Boolean, vararg a: String) = Tailscale.State(signedIn, on, "", "", a.toList(), false, false, null)
        assertEquals("100.101.102.103", Tailscale.addressOf(state(true, true, "fd7a:115c:a1e0::1", "100.101.102.103")))
        assertNull(Tailscale.addressOf(state(true, false, "100.101.102.103")))
        assertNull(Tailscale.addressOf(state(false, false)))
        assertNull(Tailscale.addressOf(state(true, true, "192.168.45.47")))
        assertNull(Tailscale.addressOf(null))
    }

    @Test fun `the page says how it stands`() {
        assertTrue(VpnPage.now(VpnStatus(active = true)).startsWith("On now: WireGuard"))
        assertTrue("the NAS isn't reached" in VpnPage.now(VpnStatus(tailscale = true, overTailscale = true, onHome = false)))
        assertTrue("usual address" in VpnPage.now(VpnStatus(tailscale = true, onHome = true)))
        assertEquals("No VPN is on.", VpnPage.now(VpnStatus()))
        assertEquals("Primary: Tailscale. Secondary: WireGuard.", VpnPage.choice(VpnChoice.TAILSCALE, true, true))
        assertTrue(VpnPage.whyNoChoice(true, false).startsWith("Only WireGuard is set up"))
        assertEquals("Not set up", VpnPage.tailscaleLine(VpnStatus()))
    }

    @Test fun `the VPN page is in the menu after Translate and has its guide`() {
        assertEquals(11, DEFAULT_TOP.last())
        assertEquals("VPN", navEntry(11).first)
        assertEquals("VPN", pageGuide(11).first)
        assertTrue(pageGuide(11).second.isNotEmpty())
        // An order saved before the page existed gets it after Translate.
        assertEquals(listOf(2, 7, 11, 5, 8, 1, 6, 10), topOrder("2,7,5,8,1,6,10"))
    }
}
