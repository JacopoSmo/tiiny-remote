package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The WebSocket look notes only the form of a message, never a value. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class WsProbeTest {
    @Test fun formOnly() {
        val d = WsProbe.describe(true, """{"models":[{"id":"Qwen/secret-name","status":"running","port":9100}],"ok":true}""".toByteArray())
        assertEquals("JSON {models: [1× {id: text, status: text, port: number}], ok: bool}", d)
        assertTrue("secret-name" !in d && "running" !in d && "9100" !in d)
        assertEquals("binary, 3 bytes", WsProbe.describe(false, byteArrayOf(1, 2, 3)))
        assertEquals("text, 5 characters (not JSON)", WsProbe.describe(true, "hello".toByteArray()))
    }

    @Test fun greetingWithoutIds() {
        val g = WsProbe.greeting("""{"type":"hello","session_id":"abc123","sample_rate":24000,"audio_transport":"binary"}""".toByteArray())
        assertTrue(g, "abc123" !in g && "24000" in g && "binary" in g)
    }

    @Test fun refusedAndQuiet() {
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            server.accept().use { s ->
                s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }
                s.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
        }.apply { isDaemon = true; start() }
        val (ok, r) = WsProbe.probe("http://127.0.0.1:${server.localPort}", "", "/x/ws", NpuFeed.AUTH_HEADER, 1000)
        assertTrue(r, !ok && r.startsWith("refused (HTTP 404"))
        server.close()
    }
}
