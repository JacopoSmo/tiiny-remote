package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

/** 5.8.44: the Wi-Fi's range for the way past the VPN, (the network look of 5.8.44 is gone again: the Tiiny's answer holds no addresses). */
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
}
