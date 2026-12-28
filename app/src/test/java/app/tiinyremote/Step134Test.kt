package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.134: the trial over Tailscale asks only an address in Tailscale's own range, and tells kinds, never addresses. */
class Step134Test {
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

    @Test fun `a link is told by its kind without its address`() {
        assertEquals("http, its Tailscale address, port 8080, path /v1", Tailscale.kindOf("http://100.101.102.103:8080/v1"))
        assertEquals("https, its Tailscale name", Tailscale.kindOf("https://pocket.tail1234.ts.net"))
        assertEquals("http, another address", Tailscale.kindOf("http://192.168.45.47/"))
        assertEquals("not a link", Tailscale.kindOf("pocket"))
    }

    @Test fun `the ways the Tiiny names are listed by name and kind`() {
        val o = JSONObject("""{"api_base_urls":{"openai":"http://100.101.102.103/v1","web":["https://pocket.tail1234.ts.net"]}}""")
        assertEquals(listOf("openai: http, its Tailscale address, path /v1", "web: https, its Tailscale name"), Tailscale.waysOf(o))
        assertEquals(emptyList<String>(), Tailscale.waysOf(JSONObject("""{"api_base_urls":{}}""")))
        assertEquals(emptyList<String>(), Tailscale.waysOf(JSONObject()))
    }

    @Test fun `nothing goes out to another range or with the Tailscale app off`() {
        assertTrue(Tailscale.tryOver("key", "192.168.45.47", vpnOn = true).startsWith("not tried: the address"))
        assertTrue(Tailscale.tryOver("key", "100.101.102.103", vpnOn = false).startsWith("not tried: the Tailscale app"))
    }
}
