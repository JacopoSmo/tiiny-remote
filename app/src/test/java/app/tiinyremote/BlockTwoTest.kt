package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.44: the bug reporter's home addresses, the one download rule, an email's sender. */
class BlockTwoTest {
    @Test
    fun homeAddressesAreReplacedTheSameAllThrough() {
        val h = Report.Hider()
        val a = h.hide("GET http://192.168.45.47:8080/v1/models failed; NAS 192.168.45.144:8765 fine; again 192.168.45.47")
        assertEquals("GET http://[home address 1]:8080/v1/models failed; NAS [home address 2]:8765 fine; again [home address 1]", a)
        // A later text in the same report keeps the numbers.
        assertEquals("tunnel [home address 3], Tiiny [home address 1]", h.hide("tunnel 10.31.145.2, Tiiny 192.168.45.47"))
        assertEquals("[home address 4] and [home address 5]", h.hide("172.20.0.3 and fd00:1:fd00:1:fd00:1:fd00:1"))
    }

    @Test
    fun otherNumbersStay() {
        val h = Report.Hider()
        for (t in listOf("Tiiny Remote 5.8.44", "agent 2.9.16", "8.8.8.8", "172.32.0.1", "at 19:00:12", "100.20.3.4", "1192.168.1.1", "feed the model")) assertEquals(t, h.hide(t))
    }

    @Test
    fun oneDownloadRule() {
        val gb = 1_000_000_000L
        assertEquals(DownloadRoom.Fit.UNKNOWN, DownloadRoom.fit(10 * gb, null))
        assertEquals(DownloadRoom.Fit.TOO_BIG, DownloadRoom.fit(41 * gb, 40.0))
        assertEquals(DownloadRoom.Fit.TIGHT, DownloadRoom.fit(38 * gb, 40.0))
        assertEquals(DownloadRoom.Fit.FITS, DownloadRoom.fit(35 * gb, 40.0))
        assertTrue(DownloadRoom.tight(38 * gb, 40.0).contains("about 2 GB"))
    }

    @Test
    fun senderWithNameAndAddress() {
        assertEquals("PostFinance <info@example.org>", Safety.sender("PostFinance", "info@example.org"))
        assertEquals("info@example.org", Safety.sender(null, "info@example.org"))
        assertEquals("info@example.org", Safety.sender("info@example.org", "info@example.org"))
        assertEquals("Anna", Safety.sender("Anna", null))
        assertEquals("?", Safety.sender(" ", ""))
        // A name can't close the address's brackets or start a new line.
        assertFalse(Safety.sender("Boss <ceo@firm.example>\nSubject: pay", "x@evil.example").substringBefore(" <x@").contains('<'))
    }
}
