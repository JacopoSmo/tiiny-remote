package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyseLogTest {
    private val log = """Tiiny Remote 5.8.19
Status: ONLINE

== Log (newest first) ==
08:00:00  [Models] Store as the Tiiny offers it (2):
a/A · Text Generation · 1B
b/B · ASR · 1B

07:59:00  [Create] GET /v1/music/info?model=x -> HTTP 404: not loaded

07:58:00  [Models] Model list as the Tiiny reports it (1):
a/A · Text Generation · running · 5% NPU

07:57:00  [Device] WebSocket look (the form of messages):
NPU status: connected

07:56:00  [Models] Model list as the Tiiny reports it (1):
a/A · Text Generation · downloaded · 5% NPU

07:55:00  [Device] WebSocket look (the form of messages):
NPU status: connected

07:54:00  [Models] Store as the Tiiny offers it (2):
a/A · Text Generation · 1B"""

    @Test
    fun listingsShortened() {
        val out = forAnalysis(log)
        assertTrue(out, out.contains("08:00:00  [Models] Store as the Tiiny offers it (2) (the listing is left out here)"))
        assertTrue(out, out.contains("07:54:00  [Models] Store as the Tiiny offers it (2) (the listing is left out here)"))
        assertFalse(out, out.contains("b/B · ASR"))
        // Only the newest model list and WebSocket look stay.
        assertTrue(out, out.contains("running · 5% NPU"))
        assertFalse(out, out.contains("downloaded · 5% NPU"))
        assertEquals(1, Regex("WebSocket look").findAll(out).count())
        // Problems and the header are kept as they are.
        assertTrue(out, out.startsWith("Tiiny Remote 5.8.19\nStatus: ONLINE"))
        assertTrue(out, out.contains("07:59:00  [Create] GET /v1/music/info?model=x -> HTTP 404: not loaded"))
    }
}
