package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.158: Read text picks how a PDF is read, by the text it holds itself. */
class PdfReadingTest {
    @Test fun `a PDF with text of its own is read by it`() {
        assertEquals("text", DocText.pdfRoute("word ".repeat(300), 3))
        // Exactly at the line: 100 characters a page, spaces not counted.
        assertEquals("text", DocText.pdfRoute("x".repeat(200), 2))
        assertEquals("images", DocText.pdfRoute("x".repeat(199), 2))
    }

    @Test fun `a scan is read as images`() {
        assertEquals("images", DocText.pdfRoute("", 12))
        assertEquals("images", DocText.pdfRoute("   \n\n  ", 1))
        // A page number typed on each scanned page is no text to go by.
        assertEquals("images", DocText.pdfRoute((1..40).joinToString("\n") { "Page $it" }, 40))
        assertEquals("images", DocText.pdfRoute("plenty of text ".repeat(50), 0))
    }

    @Test fun `spaces and line ends are not counted`() {
        assertEquals(6, DocText.ownChars(" a b\n\tc  d e f \n"))
        assertEquals(0, DocText.ownChars(" \n\t"))
    }

    @Test fun `the notes of Answer now say what happened`() {
        // Told to the model: no tools any more, and what couldn't be checked is to be said.
        assertTrue(StepLimit.NOW_CHAT.contains("Tool calls are no longer carried out"))
        assertTrue(StepLimit.NOW_CHAT.contains("couldn't finish checking"))
        // Three endings, three different notes under the answer.
        assertEquals(3, setOf(ANSWERED_NOW_NOTE, ANSWERED_NOW_TOOLS_NOTE, ANSWER_ENDED_NOW_NOTE).size)
        assertTrue(StepLimit.NOW_STILL_ASKED.contains("wasn't carried out"))
    }

    @Test fun `the agent this app comes with`() {
        assertEquals("2.10.4", NasAgent.NEWEST)
    }
}
