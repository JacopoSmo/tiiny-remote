package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.131: a newer TiinyOS on offer is found, told once, and shown with Tiiny's notes when there are any. */
class OsOfferTest {
    private fun status(available: Boolean, version: String) = JSONObject().put("data", JSONObject().put("update_available", available).put("available_version", version))

    @Test fun `an offer is the version the Tiiny says is available`() {
        assertEquals("0.1.65", OsUpdate.offered(status(true, "0.1.65"), "0.1.64"))
        assertNull(OsUpdate.offered(status(false, "0.1.65"), "0.1.64"))
        assertNull(OsUpdate.offered(status(true, ""), "0.1.64"))
        // The version the Tiiny has already is no offer.
        assertNull(OsUpdate.offered(status(true, "0.1.64"), "0.1.64"))
        assertNull(OsUpdate.offered(null, "0.1.64"))
    }

    @Test fun `the entry of a version is found by its value and its notes by a telling name`() {
        val list = JSONObject("""{"data":{"versions":[
            {"version":"0.1.64","info":{"release_notes":"Old."}},
            {"version":"0.1.65","info":{"release_notes":"Faster loading.\r\n\n\n\nTailscale fixes.","size":12,"title":"x"}}]}}""")
        val e = OsUpdate.entryOf(list, "0.1.65")
        assertEquals("Faster loading.\n\nTailscale fixes.", OsUpdate.notesOf(e))
        assertNull(OsUpdate.entryOf(list, "0.2.0"))
        assertEquals("", OsUpdate.notesOf(null))
    }

    @Test fun `notes that are a text themselves are taken and long ones cut`() {
        assertEquals("All new.", OsUpdate.notesOf(JSONObject().put("tag", "1").put("info", "All new.")))
        val long = OsUpdate.notesOf(JSONObject().put("info", "a".repeat(2000)))
        assertEquals(OsUpdate.NOTES_MOST + 1, long.length)
        assertTrue(long.endsWith("…"))
        // No text with a telling name: nothing is shown, not some other field.
        assertEquals("", OsUpdate.notesOf(JSONObject().put("version", "0.1.65").put("info", JSONObject().put("url", "https://x"))))
    }

    @Test fun `what is said names both versions and where to install`() {
        val said = OsUpdate.said(OsUpdate.Offer("0.1.65", "0.1.64", ""))
        assertEquals("TiinyOS 0.1.65 is offered (your Tiiny has 0.1.64). Download and install it in Settings → Tiiny, or from the TiinyOS app on your computer.", said)
        assertFalse("has" in OsUpdate.said(OsUpdate.Offer("0.1.65", "", "")))
    }

    @Test fun `the look is due once a day`() {
        assertTrue(OsUpdate.due(100_000_000L, 0L))
        assertFalse(OsUpdate.due(100_000_000L, 100_000_000L - 3_600_000L))
        assertTrue(OsUpdate.due(100_000_000L, 100_000_000L - 24 * 3_600_000L))
    }
}
