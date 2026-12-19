package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Test → Load stream look (5.8.71): what goes into the log. */
class LoadStreamLookTest {
    @Test fun aRefusalIsSaidAsThat() = assertEquals(
        "Load stream look, Kokoro-82M: HTTP 404, application/json. The Tiiny refused: {\"detail\":\"Not Found\"}. Nothing was loaded by this look.",
        LoadStreamLook.report("Kokoro-82M", 404, "application/json", "{\"detail\":\"Not Found\"}", emptyList(), 0, false, null))

    @Test fun theLinesComeAsSentWithoutTheEmptyOnes() {
        val r = LoadStreamLook.report("Kokoro-82M", 200, "text/event-stream", "", listOf("event: progress", "data: {\"progress\":10}", "", "data: {\"progress\":100}", ""), 7, false, true)
        assertEquals("Load stream look, Kokoro-82M: HTTP 200, text/event-stream. 3 line(s) with text, 2 empty, in 7 s; at the end the model is loaded.\n" +
            "event: progress\ndata: {\"progress\":10}\ndata: {\"progress\":100}", r)
    }

    @Test fun aLongStreamShowsItsStartAndItsLastLine() {
        val lines = (1..100).map { "data: {\"progress\":$it}" }
        val r = LoadStreamLook.report("M", 200, "", "", lines, 30, true, false)
        assertTrue(r.startsWith("Load stream look, M: HTTP 200. 100 line(s) with text, 0 empty, in 30 s (stopped by you); at the end the model is not loaded."))
        assertTrue("data: {\"progress\":40}" in r)
        assertTrue("data: {\"progress\":41}\n" !in r)
        assertTrue(r.endsWith("… and 60 more line(s); the last: data: {\"progress\":100}"))
    }

    @Test fun aLongLineIsCut() {
        assertEquals("x".repeat(300) + "… (50 more)", LoadStreamLook.shown("x".repeat(350)))
        assertEquals("short", LoadStreamLook.shown("short"))
    }

    @Test fun theSignHasALineIcon() = assertTrue(SIGN_LOOK in LINE_ICONS)
}
