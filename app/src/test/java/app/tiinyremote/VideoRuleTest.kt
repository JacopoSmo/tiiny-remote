package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Video lengths: what a model takes, learnt from the Tiiny's own refusal. */
class VideoRuleTest {
    private val said = "MiniMax package supports 124..192 frames in increments of 17 for 832x480"

    @Test fun learntFromTheRefusal() {
        val (rule, size) = VideoRule.said(said)!!
        assertEquals(VideoRule(124, 192, 17), rule)
        assertEquals("832x480", size)
        assertEquals(listOf(124, 141, 158, 175, 192), rule.frames)
        assertNull(VideoRule.said("Request failed"))
    }

    @Test fun keptAsText() {
        assertEquals(VideoRule(124, 192, 17), VideoRule.of(VideoRule(124, 192, 17).text()))
        assertNull(VideoRule.of(""))
        assertNull(VideoRule.of("192,124,17"))
    }

    /** Whole seconds as they are; else rounded up at the third decimal, landing on the frame count either way. */
    @Test fun secondsToSend() {
        assertEquals("8", videoSeconds(192, 24))
        assertEquals("5.167", videoSeconds(124, 24))
        assertEquals("5.875", videoSeconds(141, 24))
        for (f in listOf(124, 141, 158, 175, 192)) {
            val s = videoSeconds(f, 24).toDouble() * 24
            assertEquals(f, Math.floor(s).toInt())
            assertEquals(f, Math.round(s).toInt())
        }
    }

    @Test fun labels() {
        assertEquals("8 s", videoLengthLabel(192, 24))
        assertEquals("5.2 s", videoLengthLabel(124, 24))
        assertEquals(
            listOf("1280x768" to "Wide 768p · 1280 × 768", "832x480" to "Wide 480p", "1344x768" to "Wide 768p · 1344 × 768"),
            sizeLabels(listOf("1280x768", "832x480", "1344x768")),
        )
    }
}
