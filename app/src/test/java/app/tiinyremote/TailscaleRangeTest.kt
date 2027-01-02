package app.tiinyremote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.134: only an address in Tailscale's own range is ever asked with the API key. */
class TailscaleRangeTest {
    @Test fun `only an address in Tailscale's own range is one`() {
        assertTrue(Tailscale.ownRange("100.64.0.1"))
        assertTrue(Tailscale.ownRange("100.127.255.254"))
        assertFalse(Tailscale.ownRange("100.63.0.1"))
        assertFalse(Tailscale.ownRange("100.128.0.1"))
        assertFalse(Tailscale.ownRange("192.168.45.47"))
        assertFalse(Tailscale.ownRange("100.100.100.999"))
        assertFalse(Tailscale.ownRange("100.100.100.100.evil.example"))
        assertFalse(Tailscale.ownRange("fd7a:115c:a1e0::1"))
    }
}
