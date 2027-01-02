package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.160: what a step changed in a file, line by line with numbers. */
class FileChangesTest {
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

    private fun parts(code: String, lang: String) = CodeColours.spans(code, CodeColours.langOf(lang)).map { it.kind.name.take(1) + ":" + code.substring(it.start, it.end) }

    @Test fun `a language's words, texts, comments and numbers are told apart`() {
        assertEquals(
            listOf("K:def", "K:if", "N:10", "K:return", "S:\"big\"", "C:# done"),
            parts("def size(n):\n    if n > 10: return \"big\"  # done", "python"),
        )
        assertEquals(listOf("K:val", "N:0x1F", "C:// hex", "K:fun"), parts("val a = 0x1F // hex\nfun f() {}", "kt"))
        assertEquals(listOf("C:/* over\nlines */", "K:const", "S:`a\nb`"), parts("/* over\nlines */ const s = `a\nb`", "js"))
        assertEquals(listOf("K:SELECT", "K:from", "S:'x'", "C:-- all"), parts("SELECT name from t wh a = 'x' -- all", "sql"))
    }

    @Test fun `what only looks like a comment or a text is left alone`() {
        // A "#" inside a word, an apostrophe in a sentence, a comment sign inside a text.
        assertEquals(listOf("K:echo"), parts("echo $# a#b", "sh"))
        assertEquals(listOf("K:true"), parts("note: don't stop\nok: true", "yaml"))
        assertEquals(listOf("K:val", "S:\"http://x\""), parts("val u = \"http://x\"", "kotlin"))
        assertEquals(listOf("K:fn", "K:let", "S:\"s\""), parts("fn f<'a>(x: &'a str) { let y = \"s\"; }", "rs"))
        // A range is two numbers, a version in a name is none.
        assertEquals(listOf("K:for", "K:in", "N:1", "N:10"), parts("for (i in 1..10) x2", "kotlin"))
    }

    @Test fun `tags, and what isn't known`() {
        assertEquals(listOf("K:<a href=", "S:\"x\"", "K:>", "K:</a>", "C:<!-- c -->"), parts("<a href=\"x\">link</a><!-- c -->", "html"))
        assertEquals(listOf("S:\"a\"", "N:1", "K:true"), parts("{\"a\": 1, \"b\": true}".replace("\"b\"", "b"), "json"))
        assertTrue(parts("anything \"here\" 12", "brainfuck").isEmpty())
        assertTrue(CodeColours.spans("x".repeat(CodeColours.MOST + 1), "python").isEmpty())
    }

    @Test fun `a language is known by a block's word or a file's name`() {
        assertEquals("python", CodeColours.langOf("src/tools/app.PY"))
        assertEquals("js", CodeColours.langOf("TypeScript"))
        assertEquals("shell", CodeColours.langOf("docker/Dockerfile"))
        assertEquals("toml", CodeColours.langOf(".env"))
        assertEquals("kotlin", CodeColours.langOf("kotlin title=\"Main.kt\""))
        assertEquals("python", CodeColours.langOf("my notes/first try.py"))
        assertEquals("", CodeColours.langOf("README"))
        assertEquals("", CodeColours.langOf(""))
    }

    @Test fun `a change remembers its file's name`() {
        val kept = EditDiff.unpack(EditDiff.pack(listOf(EditDiff.Line('@', 0, "src/a.py")) + EditDiff.make("a\n", "b\n")))
        assertEquals("src/a.py", kept.first { it.kind == '@' }.text)
        assertEquals(2, kept.count { it.kind != '@' })
    }

    @Test fun `the agent this app comes with`() {
        assertEquals("2.10.4", NasAgent.NEWEST)
    }
}
