package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.124: answers read aloud as they are written. */
class ReadLiveTest {
    @Test fun `the first piece is the first sentences of 40 characters or more`() {
        val a = "Paris is the capital of France. It lies on the Seine. More follows here"
        assertEquals(54, ReadLive.next(a, 0, first = true, done = false))
        assertEquals("Paris is the capital of France. It lies on the Seine. ", a.substring(0, 54))
        // Nothing whole yet, or too short while the answer is still written.
        assertEquals(-1, ReadLive.next("Short. Tiny.", 0, first = true, done = false))
        assertEquals(-1, ReadLive.next("Hi", 0, first = true, done = false))
        assertEquals(-1, ReadLive.next("", 0, first = true, done = true))
        // Finished: what is left, whole.
        assertEquals(12, ReadLive.next("Short. Tiny.", 0, first = true, done = true))
        assertEquals(2, ReadLive.next("Hi", 0, first = true, done = true))
    }

    @Test fun `later pieces join short sentences, up to the last whole one`() {
        val b = "One sentence that is long enough to stand alone, yes. Two. Three is here too and it adds some length to it. Four is not finis"
        val end = ReadLive.next(b, 0, first = false, done = false)
        assertEquals(108, end)
        assertTrue(b.substring(0, end).endsWith("to it. "))
    }

    @Test fun `a code block is never cut, and is named when read`() {
        val c = "Here is the code you asked for, in Python:\n```python\nprint('a. b')\nx = 1\n```\nThat is all. "
        val first = ReadLive.next(c, 0, first = true, done = false)
        assertEquals(43, first)
        // The block and the sentence after it are under 80 characters: joined to what comes, or taken at the end.
        assertEquals(-1, ReadLive.next(c, first, first = false, done = false))
        assertEquals(c.length, ReadLive.next(c, first, first = false, done = true))
        val said = ReadLive.say(c.substring(first))
        assertTrue(said, "code" in said && "print" !in said && "That is all." in said)
        // Still open: nothing of it is taken while it is written.
        val open = "Here is the code you asked for, in Python:\n```python\nprint('a. b')\nx = 1\n"
        assertEquals(-1, ReadLive.next(open, 43, first = false, done = false))
    }

    @Test fun `a table stays in one piece, and a list's number isn't a sentence`() {
        val d = "The table:\n\n| a | b |\n|---|---|\n| 1. x | 2 |\n\nAfter the table comes a sentence that ends here. "
        val end = ReadLive.next(d, 0, first = true, done = false)
        assertEquals(46, end)
        assertTrue(d.substring(0, end).trimEnd().endsWith("| 2 |"))
        val l = "Steps to take in order, as asked:\n1. Open the box. \n2. Close it.\n"
        assertEquals(51, ReadLive.next(l, 0, first = true, done = false))
        assertTrue(l.substring(0, 51).endsWith("1. Open the box. "))
    }

    @Test fun `the app's error at an answer's end isn't read`() {
        val x = "An answer that began well and has two sentences. Second one.\n\n" + ERROR_MARK + "connection reset"
        assertEquals(60, ReadLive.limit(x))
        assertEquals(60, ReadLive.next(x, 0, first = true, done = true))
        assertEquals(-1, ReadLive.next(x, 60, first = false, done = true))
        assertEquals(-1, ReadLive.next(ERROR_MARK + "x", 0, first = true, done = true))
    }

    @Test fun `words without an end are cut at a space, not waited for for ever`() {
        val w = "word ".repeat(450)
        assertEquals(500, ReadLive.next(w, 0, first = false, done = false))
        assertEquals(-1, ReadLive.next(w.take(1900), 0, first = false, done = false))
        assertEquals(500, ReadLive.next(w, 0, first = false, done = true))
    }

    @Test fun `why an answer is read only when it is finished`() {
        assertNull(ReadLive.whyLater("OmniVoice", loaded = true, liveChannel = true, savedVoiceIsAClip = false))
        assertEquals("OmniVoice isn't loaded", ReadLive.whyLater("OmniVoice", loaded = false, liveChannel = true, savedVoiceIsAClip = false))
        assertTrue("recording" in ReadLive.whyLater("VoxCPM2", loaded = true, liveChannel = true, savedVoiceIsAClip = true)!!)
        assertTrue("TiinyOS" in ReadLive.whyLater("OmniVoice", loaded = false, liveChannel = false, savedVoiceIsAClip = false)!!)
    }

    @Test fun `the pauses and the speeds are measured`() {
        val clock = ReadLive.Clock()
        clock.piece(); clock.wrote(1_000, 2_000)      // plays to 3,000
        clock.wrote(1_500, 1_000)                      // to 4,000
        clock.piece(); clock.wrote(5_200, 1_000)      // a pause of 1.2 s before the second piece
        clock.piece(); clock.wrote(5_500, 500)        // no pause: the sound before still plays
        assertEquals(1_000, clock.firstSoundAt)
        assertEquals(1_200, clock.longestPauseMs)
        assertEquals(6_700, clock.playEnd)
        val spoke = ReadLive.Rate().apply { add(300, 5_000); add(-1, 1_000); add(10, 0) }
        assertEquals("60", spoke.said())
        assertNull(ReadLive.Rate().apply { add(100, 2_000) }.said())
        val line = ReadLive.line("OmniVoice", 1_234, 3, 2_500, 1_200, spoke, ReadLive.Rate().apply { add(400, 4_000) }, "")
        assertEquals("Chat: answer read aloud as it was written by OmniVoice (1,234 characters in 3 pieces): first sound 2.5 s after the first written word, " +
            "longest pause between two pieces 1.2 s, written at 60 characters a second while the Tiiny spoke, 100 while it didn't", line)
        assertFalse("pause" in ReadLive.line("OmniVoice", 50, 1, null, 0, ReadLive.Rate(), ReadLive.Rate(), ", stopped by you"))
    }
}
