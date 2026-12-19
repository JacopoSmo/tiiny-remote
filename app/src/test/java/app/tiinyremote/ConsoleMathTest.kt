package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 📟 Console of Code's preview (5.8.68): what is kept of a page's JavaScript console, and how it reads. */
class ConsoleMathTest {
    private val own = "p0123456789abcdef.preview.invalid"
    private fun line(level: String, text: String, src: String = "https://$own/js/app.js", n: Int = 12) = ConsoleLine(level, text, src, n)

    @Test fun levelsInABrowsersWords() {
        assertEquals("error", ConsoleMath.level("ERROR"))
        assertEquals("warning", ConsoleMath.level("WARNING"))
        assertEquals("log", ConsoleMath.level("LOG"))
        assertEquals("debug", ConsoleMath.level("DEBUG"))
        assertEquals("info", ConsoleMath.level("TIP"))
        assertEquals("log", ConsoleMath.level(""))
    }

    @Test fun whereNamesTheProjectsFileByItsPath() {
        assertEquals("js/app.js:12", ConsoleMath.where("https://$own/js/app.js", 12, own))
        assertEquals("index.html:3", ConsoleMath.where("https://$own/", 3, own))
        assertEquals("js/app.js:7", ConsoleMath.where("https://$own/js/app.js?v=2#top", 7, own))
        assertEquals("cdn.example.org/lib/x.min.js:1", ConsoleMath.where("https://cdn.example.org/lib/x.min.js", 1, own))
        assertEquals("cdn.example.org", ConsoleMath.where("https://cdn.example.org", 0, own))
        assertEquals("", ConsoleMath.where("", 0, own))
    }

    @Test fun theSameLineAgainIsCounted() {
        val l = ArrayList<ConsoleLine>()
        assertEquals(0, ConsoleMath.add(l, line("log", "tick")))
        assertEquals(0, ConsoleMath.add(l, line("log", "tick")))
        assertEquals(0, ConsoleMath.add(l, line("log", "tick")))
        assertEquals(1, l.size)
        assertEquals(3, l[0].times)
        ConsoleMath.add(l, line("error", "tick"))  // another level: its own line
        ConsoleMath.add(l, line("log", "tick"))    // not straight after the first run: its own line
        assertEquals(3, l.size)
        assertEquals("log  js/app.js:12  tick  (×3)", ConsoleMath.asText(l[0], own))
    }

    @Test fun onlyTheNewestAreKept() {
        val l = ArrayList<ConsoleLine>()
        var dropped = 0
        repeat(ConsoleMath.MOST + 5) { dropped += ConsoleMath.add(l, line("log", "n$it")) }
        assertEquals(ConsoleMath.MOST, l.size)
        assertEquals(5, dropped)
        assertEquals("n5", l.first().text)
    }

    @Test fun aLongMessageIsCutAndSaysSo() {
        assertEquals("short", ConsoleMath.cut("short"))
        val cut = ConsoleMath.cut("x".repeat(ConsoleMath.LONGEST + 40))
        assertTrue(cut.startsWith("x".repeat(ConsoleMath.LONGEST) + "…"))
        assertTrue(cut.endsWith("(40 more characters)"))
    }

    @Test fun theRequestGetsErrorsAndWarningsOrElseEverything() {
        val l = listOf(line("log", "started"), line("warning", "slow"), line("error", "Uncaught TypeError: x is not a function", n = 40))
        val t = ConsoleMath.forRequest(l, own, "index.html")
        assertEquals("The preview of index.html wrote this to its JavaScript console:\nwarning  js/app.js:12  slow\nerror  js/app.js:40  Uncaught TypeError: x is not a function\n\n", t)
        assertEquals(2, ConsoleMath.errors(l + line("error", "again")))
        assertTrue("started" in ConsoleMath.forRequest(listOf(line("log", "started")), own, "index.html"))
        assertEquals("", ConsoleMath.forRequest(emptyList(), own, "index.html"))
    }

    @Test fun theRequestTakesTheNewestWhenThereIsTooMuch() {
        val l = (1..40).map { line("error", "e$it " + "y".repeat(300), n = it) }
        val t = ConsoleMath.forRequest(l, own, "index.html")
        assertTrue(t.length < ConsoleMath.TO_BOX + 200)
        assertTrue("e40 " in t)
        assertTrue("e1 " !in t)
        assertTrue(t.indexOf("e39 ") < t.indexOf("e40 "))  // oldest first
    }

    @Test fun theConsolesSignHasALineIcon() {
        assertTrue(SIGN_CONSOLE in LINE_ICONS)
        assertTrue("↳" in LINE_ICONS)
    }
}
