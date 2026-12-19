package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The log's line on how much of a long prompt the Tiiny reused (5.8.70). */
class ReuseLineTest {
    @Test fun aShortPromptGetsNoLine() = assertNull(reuseLine(3999, 3000))

    @Test fun aLongPromptSaysWhatWasReused() =
        assertEquals("Prompt of 12,345 tokens: the Tiiny reused 2,100 of them (17%) from the request before.", reuseLine(12345, 2100))

    @Test fun nothingReusedIsSaidToo() =
        assertEquals("Prompt of 4,000 tokens: the Tiiny reused 0 of them (0%) from the request before.", reuseLine(4000, 0))

    @Test fun aCountAboveThePromptIsHeldToIt() =
        assertEquals("Prompt of 5,000 tokens: the Tiiny reused 5,000 of them (100%) from the request before.", reuseLine(5000, 9000))
}
