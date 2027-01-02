package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.128: the Writer menu lists every chat model by result; one table of the Quality statistics can be cleared. */
class WriterMenuTest {
    @Test fun `the Writer menu is the grader menu with Automatic first`() {
        assertEquals("Automatic (task by task)", WRITER_AUTO)
        val a = GraderList.Row("a/Best", "Best")
        val b = GraderList.Row("a/Other", "Other", running = true)
        val c = GraderList.Row("a/New", "New")
        val options = listOf("" to WRITER_AUTO) + GraderList.options(listOf(a to 9.8, b to 9.3), "the newest Quality set", listOf(a, b, c), mapOf("a/Other" to 8.9), "a/Other")
        assertEquals("" to WRITER_AUTO, options.first())
        // Everyone is there: the graded ones best first with their grade, the one not tested under them.
        assertEquals(listOf("a/Best", "a/Other", "a/New"), options.map { it.first }.filter { it.isNotEmpty() && it != MENU_HEADING })
        assertTrue(options.any { it.second == "☐ Best$MENU_TAIL · 9.8" })
        assertTrue(options.any { it.second == "☑ ● Other$MENU_TAIL · 9.3 / 8.9" })
        assertTrue(options.any { it.first == MENU_HEADING && it.second == GraderList.UNTESTED })
    }
}
