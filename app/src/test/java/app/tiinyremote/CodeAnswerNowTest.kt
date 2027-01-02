package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ⏩ Answer now in Code: what it meets when the step under way ends. */
class CodeAnswerNowTest {
    private fun now(pressed: Boolean = true, calls: Int = 0, finish: String = "", text: String = "") = StepLimit.now(pressed, calls, finish, text)

    @Test
    fun whileItThinks() {
        assertEquals(StepLimit.Now.THINKING, now())
        assertEquals(StepLimit.Now.NO, now(pressed = false))
    }

    /** 5.9.4: a cut call was sent back to the model as broken, which wrote it again: the press did nothing. */
    @Test
    fun whileItWritesAFile() {
        assertEquals(StepLimit.Now.CALL, now(calls = 1))
        assertEquals(StepLimit.Now.CALL, now(calls = 1, text = "Now the page:"))
        // Whole already when it was pressed: the file is written, and the steps after it go without thinking.
        assertEquals(StepLimit.Now.LATER, now(calls = 1, finish = "tool_calls"))
        assertTrue(StepLimit.NOW_CODE.contains("nothing of it was carried out"))
        assertTrue(StepLimit.NOW_DROPPED.contains("go on"))
    }

    /** 5.9.4: the answer ended in the middle without a word about it. */
    @Test
    fun whileItWritesItsAnswer() {
        assertEquals(StepLimit.Now.TEXT, now(text = "The page has"))
        // Through at that moment: it is a whole answer.
        assertEquals(StepLimit.Now.NO, now(text = "The page has two parts.", finish = "stop"))
    }
}
