package app.tiinyremote

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

/** Code's "Open in Chrome" server: only the project's files, only under its secret path, only for this phone's names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PreviewServerTest {
    private val dir = kotlin.io.path.createTempDirectory("proj").toFile()
    private val secret = File(dir.parentFile, "secret-${System.nanoTime()}.txt").apply { writeText("app data") }

    @After fun done() { PreviewServer.stop(); dir.deleteRecursively(); secret.delete() }

    private fun get(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        return c.responseCode to runCatching { (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText() }.getOrDefault("")
    }

    private fun raw(port: Int, request: String): String = Socket("127.0.0.1", port).use { s ->
        s.getOutputStream().write(request.toByteArray()); s.getInputStream().bufferedReader().readText()
    }

    @Test fun servesTheProjectOnly() {
        File(dir, "index.html").writeText("<p>hi</p>")
        File(dir, "css").mkdirs(); File(dir, "css/a b.css").writeText("p{}")
        val url = PreviewServer.urlFor(androidx.test.core.app.ApplicationProvider.getApplicationContext(), dir, File(dir, "index.html"))
        assertTrue(url.startsWith("http://127.0.0.1:"))
        val (code, body) = get(url)
        assertEquals(200, code); assertEquals("<p>hi</p>", body)
        val base = url.substringBeforeLast('/')
        assertEquals(200, get("$base/css/a%20b.css").first)
        // Outside the project, or without the secret path: nothing.
        assertEquals(403, get("$base/%2E%2E/${secret.name}").first)
        assertEquals(404, get(base.substringBeforeLast('/') + "/index.html").first)
        // The app's own files in the project (the Code conversation, git) aren't served.
        File(dir, ".tiiny").mkdirs(); File(dir, ".tiiny/chat.json").writeText("{}")
        assertEquals(403, get("$base/.tiiny/chat.json").first)
        val (_, port) = URL(url).let { it.path to it.port }
        val path = URL(url).path
        // Another name for 127.0.0.1 (a page's DNS trick) is refused; a POST too.
        assertTrue(raw(port, "GET $path HTTP/1.1\r\nHost: evil.example:$port\r\n\r\n").startsWith("HTTP/1.1 403"))
        assertTrue(raw(port, "POST $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n").startsWith("HTTP/1.1 405"))
        val head = raw(port, "GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n")
        assertTrue(head.contains("Content-Security-Policy: default-src 'self' https:"))
    }
}
