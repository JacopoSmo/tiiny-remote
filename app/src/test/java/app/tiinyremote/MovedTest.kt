package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** "The NAS has moved" (5.8.33): only the host changes, only at exactly the old host. */
class MovedTest {
    @Test fun hostAndSwap() {
        assertEquals("192.168.3.194", Moved.hostOf("http://192.168.3.194:8888/search"))
        assertEquals("192.168.3.194", Moved.hostOf("192.168.3.194:22"))
        assertEquals("192.168.3.194", Moved.hostOf(" 192.168.3.194 "))
        assertEquals("http://192.168.45.144:8888", Moved.swapHost("http://192.168.3.194:8888", "192.168.3.194", "192.168.45.144"))
        assertEquals("192.168.45.144", Moved.swapHost("192.168.3.194", "192.168.3.194", "192.168.45.144"))
        assertEquals("https://192.168.45.144:8443/topic", Moved.swapHost("https://192.168.3.194:8443/topic", "192.168.3.194", "192.168.45.144"))
        // Another host, also one that only begins the same: untouched.
        assertEquals("http://192.168.3.19:8888", Moved.swapHost("http://192.168.3.19:8888", "192.168.3.194", "192.168.45.144"))
        assertEquals("imap.gmail.com", Moved.swapHost("imap.gmail.com", "192.168.3.194", "192.168.45.144"))
    }

    @Test fun onlyWhatLivesAtTheOldAddressMoves() {
        val s = AppSettings(searxUrl = "http://192.168.3.194:8888", nasHost = "192.168.3.194")
        val c = Connectors(
            ntfyUrl = "https://ntfy.sh/mytopic",
            mail = listOf(Mailbox(host = "imap.gmail.com", user = "a@gmail.com"), Mailbox(host = "192.168.3.194", port = 1143, user = "b@proton.me")),
        )
        val plan = Moved.plan("192.168.3.194", "192.168.45.144", s, c)
        assertEquals(listOf("searx", "nasHost", "mail:1"), plan.map { it.key })
        val s2 = Moved.settings(s, plan)
        val c2 = Moved.connectors(c, plan)
        assertEquals("http://192.168.45.144:8888", s2.searxUrl)
        assertEquals("192.168.45.144", s2.nasHost)
        assertEquals("imap.gmail.com", c2.mail[0].host)
        assertEquals("192.168.45.144", c2.mail[1].host)
        assertEquals(1143, c2.mail[1].port)
        assertEquals("https://ntfy.sh/mytopic", c2.ntfyUrl)
        // Left unticked: stays.
        assertEquals("http://192.168.3.194:8888", Moved.settings(s, plan.filter { it.key != "searx" }).searxUrl)
        // The same host, or nothing typed: nothing to ask.
        assertEquals(0, Moved.plan("192.168.3.194", "192.168.3.194", s, c).size)
        assertEquals(0, Moved.plan("", "192.168.45.144", s, c).size)
    }

    @Test fun theTiinysSecondAddressInTheNewNetwork() {
        val was = "http://192.168.3.140"
        assertEquals("http://192.168.45.143", Moved.altInNewNet("http://192.168.45.47", "http://192.168.3.143", was))
        assertEquals(null, Moved.altInNewNet("http://192.168.45.47", "http://192.168.45.49", was))
        assertEquals(null, Moved.altInNewNet("http://192.168.45.47", "", was))
        assertEquals(null, Moved.altInNewNet("http://192.168.45.47", "http://192.168.3.47", was))   // would be the first address itself
        assertEquals(null, Moved.altInNewNet("http://tiiny.local", "http://192.168.3.143", was))
        // Wi-Fi and cable in two networks, nothing moved: left alone (5.8.33 offered to move 192.168.0.88).
        assertEquals(null, Moved.altInNewNet("http://192.168.45.47", "http://192.168.0.88", "http://192.168.45.47"))
        // The first address changes, but the second was never in its old network: left alone too.
        assertEquals(null, Moved.altInNewNet("http://192.168.45.47", "http://192.168.0.88", was))
    }
}
