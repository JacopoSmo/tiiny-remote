package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.112: small faults found by reading the app line by line. */
class ReadingRound8Test {
    @Test
    fun theEmailToolsHoursTakeTheFirstNumber() {
        assertEquals(24, hoursOf("24"))
        assertEquals(24, hoursOf("24h"))
        assertEquals(48, hoursOf("the last 48 hours"))
        assertEquals(24, hoursOf(""))
        assertEquals(24, hoursOf("a day"))
        assertEquals(1, hoursOf("0"))
    }

    @Test
    fun thinkingUnderAThousandCharactersIsCountedAsItIs() {
        assertEquals("0", thoughtSize(0))
        assertEquals("850", thoughtSize(850))
        assertEquals("1k", thoughtSize(1000))
        assertEquals("12k", thoughtSize(12_999))
    }

    @Test
    fun aBackupCutShortHasItsOwnSentence() {
        assertEquals("This backup is incomplete.", Backup.INCOMPLETE)
    }

    @Test
    fun aFeedWithoutThisChannelCantSayThereIsNoUpdate() {
        val betas = (102..111).map { "beta-5.8.$it" }
        // Without Beta only "v" counts: ten betas say nothing.
        assertTrue(feedSilent(betas) { it.startsWith("v") })
        // With Beta they are this channel's; and a feed with a "v" among them answers for everyone.
        assertFalse(feedSilent(betas) { it.startsWith("v") || it.startsWith("beta-") })
        assertFalse(feedSilent(betas + "v5.8.76") { it.startsWith("v") })
        // No releases at all: nothing to update to, not a failed check.
        assertFalse(feedSilent(emptyList()) { it.startsWith("v") })
        assertTrue(FEED_SILENT.length <= 260)
    }
}
