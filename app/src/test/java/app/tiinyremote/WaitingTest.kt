package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What makes a question wait (the line above the input in Chat, Code and Translate). */
class WaitingTest {
    /** 5.9.4: these four weren't known here, and a question went straight into them. */
    @Test
    fun everyTestAndTheReviewHoldAQuestionBack() {
        for (name in listOf("the memory test", "the reuse check", "the translate test"))
            assertEquals(name, WaitState(tests = listOf(null to "the speed test", "Testing: Qwen3…" to name), held = true).why())
        assertEquals("the recommendation review", WaitState(review = true, held = true).why())
        // A line left from a finished test is no reason.
        assertNull(WaitState(tests = listOf("Memory test failed: no answer" to "the memory test")).why())
    }

    @Test
    fun whateverElseHoldsTheModelsCountsToo() {
        assertEquals("a job that has the Tiiny's models", WaitState(held = true).why())
        assertEquals("a helper's job", WaitState(held = true, helper = true).why())
        // A helper whose model is loaded swaps nothing and doesn't hold the guard: as before.
        assertNull(WaitState(helper = true).why())
        // Reading aloud keeps the chat's model loaded: a question goes on beside it, as before.
        assertNull(WaitState(held = true, helper = true, reading = true).why())
        // The review on the NAS doesn't hold the phone's guard; the NAS's job line covers it.
        assertEquals("the NAS's job \"Recommendations\"", WaitState(review = true, nasJob = "Recommendations").why())
    }

    @Test
    fun anAnswersOwnWorkIsNoReasonForItself() {
        assertNull(WaitState(chats = setOf("a"), chat = "a", held = true).why())
        assertEquals("the answer under way in another chat", WaitState(chats = setOf("a", "b"), chat = "a", held = true).why())
        assertEquals("the answer under way in Chat", WaitState(chats = setOf("a")).why())
        assertEquals("what Create is making", WaitState(creating = true, held = true).why())
        assertEquals("the work under way in Code", WaitState(coding = true).why())
    }

    @Test
    fun nothingAtWorkNothingToWaitFor() = assertNull(WaitState().why())
}
