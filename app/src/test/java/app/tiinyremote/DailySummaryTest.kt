package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.108: the daily summary's outcome and times are shown; the update check is asked at home only. */
class DailySummaryTest {
    @Test fun theSummarysOutcomeAndTimes() {
        val said = AskedOnce.shape(JSONObject("{\"last_outcome\":\"deferred\",\"pending_outcome_reason\":\"model_not_downloaded\"," +
            "\"last_attempt_at\":\"2026-12-25T05:00:01.123456+00:00\",\"pending_day\":\"2026-12-24\",\"name\":\"summary worker\"}"))
        assertEquals("{last_attempt_at: \"2026-12-25T05:00:01.123456+00:00\", last_outcome: \"deferred\", name: text, pending_day: \"2026-12-24\", " +
            "pending_outcome_reason: \"model_not_downloaded\"}", said)
        // A sentence or anything that isn't a date stays out.
        assertEquals("{last_attempt_at: text, last_outcome: text}",
            AskedOnce.shape(JSONObject("{\"last_outcome\":\"failed: chat with Anna\",\"last_attempt_at\":\"yesterday at home\"}")))
    }

    @Test fun askedAgainUnderTheirNewNames() {
        // What 5.8.107 kept for the two questions it asked too early or too thinly doesn't count for the new ones.
        val kept = "{\"os\":\"0.1.64\",\"done\":[\"Daily summary, its hours\",\"Daily summary, its model\",\"TiinyOS update check\"]}"
        val done = AskedOnce.done("0.1.64", "0.1.64", kept)
        assertTrue("Daily summary, its model" in done)
        assertTrue(AskedOnce.UPDATE_NAME !in done)
        assertTrue(AskedOnce.SUMMARY.first().first !in done)
        assertTrue(AskedOnce.UPDATE_NAME.endsWith("at home"))
    }
}
