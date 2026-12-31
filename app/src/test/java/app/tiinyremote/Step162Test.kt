package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.162: ⤶ Wrap on unless switched off; a code block in Chat found whole, with its language's word. */
class Step162Test {
    @Test fun `wrap is on unless it was switched off`() {
        assertTrue(wrapOn(""))        // never chosen, or switched off before 5.8.162 (kept alike then)
        assertTrue(wrapOn("on"))
        assertFalse(wrapOn("off"))
    }

    @Test fun `a code block's word and its closing line`() {
        assertEquals("python", fenceWord("```python"))
        assertEquals("kotlin title", fenceWord("  ``` kotlin title "))
        assertEquals("", fenceWord("```"))
        val lines = "Text\n```py\nx = 1\n# note\n```\nAfter\n```\nopen".lines()
        assertEquals(4, fenceEnd(lines, 1))
        assertEquals(lines.size, fenceEnd(lines, 6))      // still open: an answer being written
        assertEquals(2, fenceEnd(listOf("a", "```", "```"), 1))   // an empty block
    }

    @Test fun `a block's word is a language the colours know, and a comment over two lines is one part`() {
        assertEquals("python", CodeColours.langOf(fenceWord("```py")))
        assertEquals("", CodeColours.langOf(fenceWord("```")))
        val body = "/* one\n   two */\nval x = 1"
        val spans = CodeColours.spans(body, CodeColours.langOf("kotlin"))
        assertEquals(CodeColours.Kind.COMMENT, spans.first().kind)
        assertEquals(0 to body.indexOf("*/") + 2, spans.first().start to spans.first().end)
    }

    @Test fun `the app names the agent it comes with`() {
        assertEquals("2.9.61", NasAgent.NEWEST)
    }
}
