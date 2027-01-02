package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.util.Locale

/** Words and figures as the screen shows them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class WordingTest {
    /** 5.9.5: the month of a Store version in the phone's language, like every other date on the screen. */
    @Test fun aVersionsMonthIsInThePhonesLanguage() {
        val was = Locale.getDefault()
        try {
            Locale.setDefault(Locale.UK)
            assertEquals("29 Oct 2026", versionDate("20261029"))
            Locale.setDefault(Locale.GERMAN)
            assertTrue(versionDate("20261229"), versionDate("20261229")!!.startsWith("29 Dez"))
        } finally { Locale.setDefault(was) }
        assertEquals("v1.2", versionDate("v1.2")) // anything else as it is
        assertEquals("20261341", versionDate("20261341")) // no such day
        assertEquals(null, versionDate(" "))
    }

    @Test fun theTemperatureTestAsksThreeWays() {
        val said = NightShift.about("temperature", JSONObject("{\"models\":[{\"id\":\"a/Model\"}]}"))
        assertTrue(said, "asked three ways" in said)
    }

    /** 5.9.5: everyday chat is no longer judged by coding benchmarks, and Code is not named with the chat rule. */
    @Test fun theReviewJudgesEverydayChatByChat() {
        val fast = Recs.TASKS.single { it.key == "chatfast" }.bench
        assertFalse(fast, "SWE-bench" in fast || "Aider" in fast)
        assertTrue(Recs.TASKS.single { it.key == "code" }.bench.contains("SWE-bench"))
    }
}
