package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.160: what a step changed in a file, line by line with numbers. */
class Step160Test {
    private val old = (1..12).joinToString("\n") { "line $it" } + "\n"

    private fun shown(d: List<EditDiff.Line>) = d.map { EditDiff.label(it) + " " + it.text }

    @Test fun `a changed line shows as gone and new with their numbers`() {
        val d = EditDiff.make(old, old.replace("line 6\n", "six\n"))
        assertEquals(listOf("4 line 4", "5 line 5", "-6 line 6", "+6 six", "7 line 7", "8 line 8"), shown(d))
        assertEquals("+1 −1", EditDiff.count(d))
    }

    @Test fun `numbers after an added line are the new file's`() {
        val d = EditDiff.make(old, old.replace("line 2\n", "line 2\nextra\n"))
        assertEquals(listOf("1 line 1", "2 line 2", "+3 extra", "4 line 3", "5 line 4"), shown(d))
    }

    @Test fun `changes far apart are folded between`() {
        val d = EditDiff.make(old, old.replace("line 1\n", "one\n").replace("line 12\n", "twelve\n"))
        assertEquals(1, d.count { it.kind == '…' })
        assertEquals("⋯", EditDiff.label(d.first { it.kind == '…' }))
        assertEquals(listOf("-1", "+1"), d.take(2).map { EditDiff.label(it) })
        assertEquals(listOf("-12", "+12"), d.takeLast(2).map { EditDiff.label(it) })
    }

    @Test fun `a new file is all new, a deleted one all gone, no change is nothing`() {
        assertEquals(listOf("+1 a", "+2 b"), shown(EditDiff.make("", "a\nb\n")))
        assertEquals(listOf("-1 a", "-2 b"), shown(EditDiff.make("a\nb\n", "")))
        assertTrue(EditDiff.make(old, old).isEmpty())
    }

    @Test fun `a very long change is cut and says so`() {
        val d = EditDiff.make("", (1..3000).joinToString("\n") { "x$it" })
        assertEquals(EditDiff.MOST + 1, d.size)
        assertTrue(d.last().text.contains("isn't shown"))
    }

    @Test fun `kept and read back, a change is the same`() {
        val d = EditDiff.make(old, old.replace("line 6\n", "a\tb with a tab\n").replace("line 1\n", ""))
        assertEquals(d, EditDiff.unpack(EditDiff.pack(d)))
        assertTrue(EditDiff.unpack("nonsense\n\n-\tx\ty").isEmpty())
    }

    @Test fun `Windows line ends do not show`() {
        assertEquals(listOf("1 a", "-2 b", "+2 c"), shown(EditDiff.make("a\r\nb\r\n", "a\r\nc\r\n")))
    }

    @Test fun `the agent this app comes with`() {
        assertEquals("2.9.59", NasAgent.NEWEST)
    }
}
