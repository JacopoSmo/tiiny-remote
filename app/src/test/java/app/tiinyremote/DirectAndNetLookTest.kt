package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

/** 5.8.44: the Wi-Fi's range for the way past the VPN, and what the network look keeps and leaves out. */
class DirectAndNetLookTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test fun sameRangeByPrefix() {
        assertTrue(Direct.sameRange(ip("192.168.0.220"), ip("192.168.0.88"), 24))
        assertFalse(Direct.sameRange(ip("192.168.0.220"), ip("192.168.45.47"), 24))
        assertTrue(Direct.sameRange(ip("192.168.0.220"), ip("192.168.45.47"), 16))
        assertTrue(Direct.sameRange(ip("10.1.2.3"), ip("10.1.3.200"), 22))
        assertFalse(Direct.sameRange(ip("10.1.2.3"), ip("10.1.4.1"), 22))
        assertTrue(Direct.sameRange(ip("172.21.57.233"), ip("172.21.57.234"), 30))
        assertFalse(Direct.sameRange(ip("172.21.57.233"), ip("172.21.57.236"), 30))
        assertFalse("no range", Direct.sameRange(ip("192.168.0.1"), ip("192.168.0.1"), 0))
    }

    @Test fun nothingIsSentPastTheVpnUnlessMarked() {
        Direct.clear()
        assertFalse(Direct.uses("192.168.0.88"))
        Direct.set("192.168.0.88", true)
        assertTrue(Direct.uses("192.168.0.88"))
        assertFalse(Direct.uses("192.168.45.47"))
        assertFalse(Direct.uses(null))
        Direct.set("192.168.0.88", false)
        assertFalse(Direct.uses("192.168.0.88"))
    }

    @Test fun lookKeepsAddressesAndInterfacesOnly() {
        val json = """{"interfaces":[{"name":"wlan0","type":"wifi","ssid":"My Home Net","mac":"a8:29:dc:11:22:33","ipv4":"192.168.0.88/24","state":"connected"},
            {"name":"eth0","type":"ethernet","ipv4":"192.168.45.47","gateway":"192.168.45.1"}],"hostname":"tiinyhost","public":"84.72.10.9","ok":true,"mtu":1500}"""
        val form = NetLook.form(json)
        assertTrue(form, "\"wlan0\"" in form && "\"192.168.0.88/24\"" in form && "\"192.168.45.47\"" in form && "\"wifi\"" in form)
        assertFalse("a Wi-Fi's name stays out: $form", "My Home Net" in form)
        assertFalse("a hardware address stays out: $form", "a8:29" in form)
        assertFalse("a public address stays out: $form", "84.72" in form)
        assertFalse("a name stays out: $form", "tiinyhost" in form)
        assertEquals(listOf("192.168.0.88", "192.168.45.47", "192.168.45.1"), NetLook.addresses(json))
    }

    @Test fun lookOfSomethingElse() {
        assertTrue(NetLook.form("<html>502</html>").startsWith("not JSON"))
        assertEquals(emptyList<String>(), NetLook.addresses("nope"))
        assertEquals("[\"192.168.3.4\", text]", NetLook.form("""["192.168.3.4","8.8.8.8"]"""))
    }
}
