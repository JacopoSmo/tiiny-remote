package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StripBlocksTest {
    @Test
    fun blocksGoTextStays() {
        val out = WebSearch.stripBlocks("<p>Hi</p><script>evil()</script><nav>menu</nav><p>there</p>")
        assertTrue(out, "evil" !in out && "menu" !in out && "Hi" in out && "there" in out)
    }

    @Test
    fun openTagsWithoutEndAreFast() {
        val page = "<form>".repeat(200_000) + "<p>end</p>"
        val t = System.currentTimeMillis()
        val out = WebSearch.stripBlocks(page)
        assertTrue("took ${System.currentTimeMillis() - t} ms", System.currentTimeMillis() - t < 3000)
        assertTrue(out.endsWith("<p>end</p>"))
    }

    @Test
    fun uppercaseClosingTag() {
        assertEquals(" after", WebSearch.stripBlocks("<STYLE>x{}</STYLE>after").replace("  ", " "))
    }
}
