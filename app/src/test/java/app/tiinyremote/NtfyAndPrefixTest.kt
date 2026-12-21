package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.81: the ntfy address kept in plain text by an earlier version is told from an encrypted one; the repeated-start text is over 4,000 tokens. */
class NtfyAndPrefixTest {
    @Test fun aPlainAddressIsToldFromAnEncryptedOne() {
        assertEquals(true, plainNtfy("https://ntfy.sh/my-topic"))
        assertEquals(true, plainNtfy("http://192.168.45.144:8090/tiiny"))
        assertEquals(true, plainNtfy("HTTPS://ntfy.sh/x"))
        // What Crypto.encrypt writes: two base64 parts with a colon between.
        assertEquals(false, plainNtfy("q83vEjRWeJASNFZ4:3q2+7wABAgMEBQYHCAkKCwwNDg8="))
        assertEquals(false, plainNtfy(""))
    }

    @Test fun theRepeatedStartTextIsOverFourThousandTokens() {
        // Counted: 12 notes, 19,167 characters; at four characters a token that is 4,791.
        assertEquals(12, SpeedTexts.PREFIX_NOTES)
        assertEquals(19_167, SpeedTexts.PREFIX_TEXT.length)
        assertTrue(SpeedTexts.PREFIX_TEXT.length / 4 > 4_000)
        assertTrue(SpeedTexts.PREFIX_TEXT.startsWith("Note 1 of a long chat"))
        assertTrue("Note 12 of a long chat" in SpeedTexts.PREFIX_TEXT)
    }
}
