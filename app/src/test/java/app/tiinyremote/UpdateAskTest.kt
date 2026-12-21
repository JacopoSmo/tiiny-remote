package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Update asks first (5.8.77). The answer is the example of Tiiny's developer pages (dev.tiiny.ai, Models & Inference →
 * Check for updates, read 20 Dec 2026), as printed there. None has been read from a Tiiny yet.
 */
class UpdateAskTest {
    private val answer = JSONObject("""{"model_id": "Qwen/Qwen3-4B-Instruct-2507", "online": true, "need_update": true,
        "local_version": "20260823", "cloud_version": "20260911", "update_title": "", "update_desc": "",
        "disk_ok": true, "required_bytes": 26174410314, "available_bytes": 633927032832}""")

    @Test fun theTiinysOwnCheckIsRead() {
        val c = TiinyApi.updateCheckOf(answer)
        assertTrue(c.needUpdate)
        assertEquals(true, c.diskOk)
        assertEquals(26174410314L, c.required)
        assertEquals("Version 20260823 → 20260911 · needs 26.2 GB · free on the Tiiny: 633.9 GB", UpdateWords.line(c, null))
        assertTrue(UpdateWords.mayStart(c))
        // Wrapped in "data", as other answers of the Tiiny are: the same.
        assertEquals(26174410314L, TiinyApi.updateCheckOf(JSONObject().put("data", answer)).required)
    }

    @Test fun noRoomOrNothingNewerDoesNotStart() {
        assertFalse(UpdateWords.mayStart(TiinyApi.updateCheckOf(JSONObject(answer.toString()).put("disk_ok", false))))
        // Offline, or gone from the store (the pages): need_update false, the rest null.
        val none = TiinyApi.updateCheckOf(JSONObject("""{"model_id": "x/y", "online": false, "need_update": false, "cloud_version": null, "disk_ok": null, "required_bytes": null}"""))
        assertFalse(none.needUpdate)
        assertNull(none.diskOk)
        assertNull(none.required)
        assertFalse(UpdateWords.mayStart(none))
        assertEquals("The Tiiny has no newer version of it right now.", UpdateWords.line(none, null))
    }

    @Test fun noAnswerLeavesTheCheckToTheTiiny() {
        // An older TiinyOS service without the route: the update may start, and the Tiiny checks at the start.
        assertTrue(UpdateWords.mayStart(null))
        assertTrue(UpdateWords.line(null, "Not Found").startsWith("The Tiiny didn't say whether there is room (Not Found)."))
    }

    @Test fun anAddressGivenAsANumberIsCheckedAsItIs() {
        assertEquals("192.168.45.47", HomeGuard.numberOf("192.168.45.47"))
        // 5.8.85: an IPv6 address is a number too (it returned null, and the look-alike Wi-Fi question was skipped).
        assertEquals("fd00::1", HomeGuard.numberOf("[fd00::1]"))
        assertEquals("fe80::1", HomeGuard.numberOf("fe80::1%wlan0"))
        assertNull(HomeGuard.numberOf("[not:an:address!]"))
        assertNull(HomeGuard.numberOf(""))
    }

    @Test fun twoAddressesOfOneKindShareARange() {
        fun b(s: String) = java.net.InetAddress.getByName(s).address
        assertTrue(Vpn.samePrefix(b("192.168.45.140"), b("192.168.45.47"), 24))
        assertFalse(Vpn.samePrefix(b("192.168.0.88"), b("192.168.45.47"), 24))
        assertTrue(Vpn.samePrefix(b("fd12:3456:789a:1::25"), b("fd12:3456:789a:1::47"), 64))
        assertFalse(Vpn.samePrefix(b("fd12:3456:789a:2::25"), b("fd12:3456:789a:1::47"), 64))
        assertFalse("an IPv4 and an IPv6 address never match", Vpn.samePrefix(b("192.168.45.140"), b("fd12:3456:789a:1::47"), 24))
        assertFalse(Vpn.samePrefix(b("192.168.45.140"), b("192.168.45.47"), 0))
    }
}
