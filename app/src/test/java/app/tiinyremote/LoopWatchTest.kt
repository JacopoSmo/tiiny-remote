package app.tiinyremote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopWatchTest {
    /** Varied text that never repeats a 300-character stretch. */
    private fun varied(n: Int) = (0 until n).joinToString(" ") { "step $it checks value ${it * 7919 % 10007} against ${it * 31}" }

    @Test
    fun longVariedThinkingIsNoLoop() {
        val w = Tools.LoopWatch()
        varied(4000).chunked(50).forEach { w.feed(it) }
        assertFalse(w.looped)
    }

    @Test
    fun aRepeatedPassageIsALoop() {
        val w = Tools.LoopWatch()
        w.feed(varied(150))
        val circle = "Wait, let me reconsider the function signature. Maybe the parameter should be a list. " +
            "But the tests expect a map, so I should check the caller again before I decide anything. "
        repeat(200) { w.feed(circle) }
        assertTrue(w.looped)
    }

    @Test
    fun shortThinkingIsNeverChecked() {
        val w = Tools.LoopWatch()
        repeat(20) { w.feed("same line again and again, ") }
        assertFalse(w.looped) // under 6,000 characters
    }
}
