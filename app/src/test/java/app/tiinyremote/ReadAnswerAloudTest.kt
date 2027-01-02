package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.119: 🗣 Read aloud under an answer (ReadAloud), and the web-and-files wording the trial found. */
class ReadAnswerAloudTest {
    @Test fun `code and tables are named, addresses left out, a link's words read`() {
        val answer = "## Result\n\nUse **this**:\n\n```kotlin\nval x = 1\n```\n\nSee [the docs](https://example.org/a?b=c) or https://example.org/plain .\n\n" +
            "| Name | Value |\n|---|---|\n| a | 1 |\n\nDone."
        val say = ReadAloud.plain(answer)
        assertEquals("Result\n\nUse this:\n\ncode.\n\nSee the docs or.\n\ntable.\n\nDone.", say)
        assertFalse("val x" in say)
        assertFalse("example.org" in say)
        assertFalse("Value" in say)
        // Only code: nothing but its name is left; the app's own notes and an error aren't read.
        assertEquals("code.", ReadAloud.plain("```\nls -la\n```"))
        // One line with bars is no table.
        assertEquals("a b", ReadAloud.plain("a | b"))
    }

    @Test fun `a long answer is read to the end of a sentence`() {
        assertEquals("Short." to false, ReadAloud.cut("Short."))
        val long = "One sentence here. ".repeat(200) // 3,800 characters
        val (say, cut) = ReadAloud.cut(long)
        assertTrue(cut)
        assertTrue(say.length <= ReadAloud.MOST && say.length > ReadAloud.MOST - 30)
        assertTrue(say.endsWith("here."))
        // No sentence end near: cut at the limit.
        assertEquals(ReadAloud.MOST, ReadAloud.cut("x".repeat(5000)).first.length)
        assertEquals("", ReadAloud.note(cut = false, ownVoice = false, name = "MOSS"))
        assertEquals("Read to here: the first 3,000 characters of this answer. In MOSS's own voice: it doesn't take your saved voice.", ReadAloud.note(true, true, "MOSS"))
        assertFalse(ReadAloud.key("c1", "a") == ReadAloud.key("c2", "a"))
        // 5.9.4: a text of the Gallery isn't spoken of as an answer.
        assertEquals("Read to here: the first 3,000 characters of this text.", ReadAloud.note(cut = true, ownVoice = false, name = "MOSS", gallery = ReadAloud.ofGallery("gallery:2026-12-31_1")))
        assertFalse(ReadAloud.ofGallery("2026-12-31_1"))
    }

    @Test fun `the web-and-files question describes the answers by the message alone`() {
        val c = RouteCheck.CRITERIA
        assertTrue("only a specific document" in c.getString("files"))
        assertTrue("a remark on the conversation" in c.getString("nothing"))
        // Every message is read the same way, in a project's chat or not.
        assertEquals(RouteCheck.STATE_PREFIX + "When does the contract end?", RouteCheck.SET[6].state)
        assertEquals("2.10.4", NasAgent.NEWEST)
    }
}
