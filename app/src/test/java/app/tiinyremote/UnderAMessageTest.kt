package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** 5.9.2: what stands under a message, texts from elsewhere for the Text tools, files in the Gallery. */
class UnderAMessageTest {
    @Test fun `a message says when, an answer also how much and how fast`() {
        assertNull(MsgFacts.line(0L, answer = true, tokens = 400, secs = 20.0, loc = Locale.UK)) // from before 5.9.2
        val at = 1_800_000_000_000L
        val day = dayTime(at, Locale.UK)
        assertEquals(day, MsgFacts.line(at, answer = false, tokens = 400, secs = 20.0, loc = Locale.UK))
        assertEquals("$day · 1,400 tokens · 20.0 t/s", MsgFacts.line(at, answer = true, tokens = 1400, secs = 70.0, loc = Locale.UK))
        // A short answer has no speed worth telling; one without a count says only when.
        assertEquals("$day · 12 tokens", MsgFacts.line(at, answer = true, tokens = 12, secs = 0.4, loc = Locale.UK))
        assertEquals("$day · 1 token", MsgFacts.line(at, answer = true, tokens = 1, secs = 0.1, loc = Locale.UK))
        assertEquals(day, MsgFacts.line(at, answer = true, tokens = 0, secs = 0.0, loc = Locale.UK))
    }

    /** As the client hands it over: [all] tokens counted, the first of them not timed. */
    private fun done(all: Int, secs: Double, prompt: Int) =
        DeviceClient.Completion("", "", emptyList(), "stop", tokens = all - 1, seconds = secs, promptTokens = prompt, counted = all)

    @Test fun `an answer's rounds add up and the last one gives the context`() {
        val one = MsgFacts.after(0, 0.0, 0, done(100, 4.95, 2_000))
        assertEquals(100, one.first)
        assertEquals(5.0, one.second, 1e-9)
        assertEquals(2_100, one.third)
        val two = MsgFacts.after(one.first, one.second, one.third, done(300, 14.95, 2_600))
        assertEquals(400, two.first)
        assertEquals(20.0, two.second, 1e-9)
        assertEquals(2_900, two.third)
        // A round whose prompt the Tiiny didn't count leaves the context as it was.
        assertEquals(2_900, MsgFacts.after(two.first, two.second, two.third, done(50, 2.0, 0)).third)
    }

    /** 5.9.4: every token is shown, and the speed beside it stays the measured one. */
    @Test fun `all tokens are counted and the speed is the measured one`() {
        val d = done(51, 2.5, 0) // 50 tokens timed in 2.5 s: 20 a second
        val (tokens, secs, _) = MsgFacts.after(0, 0.0, 0, d)
        assertEquals(51, tokens)
        assertEquals(20.0, MsgFacts.rate(tokens, secs)!!, 1e-9)
        // One token, nothing timed.
        assertEquals(1, MsgFacts.after(0, 0.0, 0, done(1, 0.0, 0)).first)
    }

    @Test fun `the context line names the window where the Tiiny gives one`() {
        assertNull(MsgFacts.context(0, 65_536))
        assertEquals("Context: 12,400 of 65,536 tokens (19%)", MsgFacts.context(12_400, 65_536))
        assertEquals("Context: 12,400 tokens", MsgFacts.context(12_400, null))
    }

    @Test fun `a text added to a list stands as one text`() {
        // Typed lines stay texts of their own; the added file, with its own blank lines, is one more.
        assertEquals("first\n\nsecond\n\nA file. With two paragraphs.", AddText.item("first\nsecond", "A file.\n\nWith two\nparagraphs."))
        assertEquals(3, items(AddText.item("first\nsecond", "A file.\n\nWith two\nparagraphs.")).size)
        assertEquals("Only this.", AddText.item("", "  Only this.  "))
        assertEquals("kept as it is\n\nAdded\n\nwith its lines.", AddText.after("kept as it is ", "Added\n\nwith its lines."))
        assertEquals("Added.", AddText.after("", "Added."))
    }

    @Test fun `a long added text is cut and said`() {
        val (short, cut) = AddText.cut(" a short one ")
        assertEquals("a short one", short); assertFalse(cut)
        val (long, was) = AddText.cut("x".repeat(AddText.MOST + 5))
        assertEquals(AddText.MOST, long.length); assertTrue(was)
        assertEquals("", AddText.said("notes.pdf", cut = false))
        assertEquals("notes.pdf: only its first 20,000 characters were added.", AddText.said("notes.pdf", cut = true))
    }

    @Test fun `a file in the Gallery is a text under Text`() {
        val e = ResultEntry("id", DOCUMENT, "notes.pdf", emptyList(), "its text", "", 1L)
        assertEquals(DOCUMENT, toolOf(e))
        assertEquals("text", categoryOf(DOCUMENT).id)
        assertTrue(DOCUMENT in TEXT_KINDS)
        val text = CATEGORIES.first { it.id == "text" }
        assertEquals(text.tools, galleryTools(text, hasAnswers = false, hasFiles = false))
        assertEquals(text.tools + ANSWER + DOCUMENT, galleryTools(text, hasAnswers = true, hasFiles = true))
        assertEquals(CATEGORIES.first { it.id == "image" }.tools, galleryTools(CATEGORIES.first { it.id == "image" }, hasAnswers = true, hasFiles = true))
        assertTrue(DOCUMENT in CHOICES)
    }

    @Test fun `a file's text is kept up to its limit`() {
        val (t, cut) = GalleryImport.fileText("y".repeat(GalleryImport.TEXT_MOST + 1))
        assertEquals(GalleryImport.TEXT_MOST, t.length); assertTrue(cut)
        assertEquals("2 files imported into the Gallery (Text → File); of 1 only the first 200,000 characters; 1 couldn't be read.", GalleryImport.saidFiles(2, 1, 1))
        assertEquals("1 file imported into the Gallery (Text → File).", GalleryImport.saidFiles(1, 0, 0))
        assertEquals("Couldn't read that file.", GalleryImport.saidFiles(0, 1, 0))
    }

    @Test fun `what is worth hearing, and the context rounded`() {
        assertTrue(DOCUMENT in READ_KINDS && "answer" in READ_KINDS)
        assertFalse("embedding" in READ_KINDS || "rerank" in READ_KINDS || "classification" in READ_KINDS)
        assertTrue(TEXT_KINDS.containsAll(READ_KINDS))
        assertEquals("Context: 1 of 3 tokens (33%)", MsgFacts.context(1, 3))
        assertEquals("Context: 2 of 3 tokens (67%)", MsgFacts.context(2, 3))
    }
}
