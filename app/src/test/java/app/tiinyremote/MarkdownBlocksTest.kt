package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** An answer's paragraphs, made one by one (5.8.21), are the answer again when joined: nothing lost or doubled. */
class MarkdownBlocksTest {
    @Test
    fun joinedTheyAreTheText() {
        val texts = listOf(
            "One\n\nTwo\n\nThree",
            "# Head\n\n- a\n- b\n\n```\ncode\n\nmore code\n```\n\nend",
            "a\n\n\n\nb",
            "\n\nstarts empty",
            "ends empty\n\n",
            "| a | b |\n|---|---|\n| 1 | 2 |\n\nafter",
            "```\nunclosed\n\nstill code",
            "",
        )
        for (t in texts) assertEquals(t, blocksOf(t).joinToString("\n\n"))
    }

    @Test
    fun codeBlocksStayWhole() {
        val b = blocksOf("x\n\n```\na\n\nb\n```\n\ny")
        assertEquals(listOf("x", "```\na\n\nb\n```", "y"), b)
    }
}
