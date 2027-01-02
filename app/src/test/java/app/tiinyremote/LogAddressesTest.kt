package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 5.8.138: the log names no address in Tailscale's range. */
class LogAddressesTest {
    @Test fun `an address in Tailscale's range is taken out of a log line`() {
        val line = ApiLog.redact("Live models: off, couldn't connect (ConnectException: failed to connect to /100.101.102.103 (port 80) after 5000ms)")
        assertFalse("100.101.102.103" in line)
        assertEquals("Live models: off, couldn't connect (ConnectException: failed to connect to /[an address in Tailscale's range] (port 80) after 5000ms)", line)
        assertFalse("fd7a" in ApiLog.redact("A VPN is on (fd7a:115c:a1e0::5f49:ae79)"))
    }

    @Test fun `home addresses and other numbers stay`() {
        assertEquals("failed to connect to /192.168.45.47 (port 80)", ApiLog.redact("failed to connect to /192.168.45.47 (port 80)"))
        assertEquals("the address 100.63.0.1 and 100.128.0.1 and 1100.64.0.1", ApiLog.redact("the address 100.63.0.1 and 100.128.0.1 and 1100.64.0.1"))
        assertEquals("NPU 100.64 % of 3", ApiLog.redact("NPU 100.64 % of 3"))
    }
}
