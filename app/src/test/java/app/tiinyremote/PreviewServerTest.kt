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
        // No site allowed for previews: the page loads from itself only, nothing from the web (5.8.44).
        assertTrue(head, head.contains("Content-Security-Policy: default-src 'self' data: blob:"))
    }

    @org.junit.Test fun onlyAllowedSitesInThePageRule() {
        val rule = PreviewServer.csp(listOf("cdn.jsdelivr.net", "WWW.Example.org", "bad host; script-src *", "'none'"))
        assertTrue(rule, rule.startsWith("default-src 'self' https://cdn.jsdelivr.net https://www.cdn.jsdelivr.net https://example.org https://www.example.org data:"))
        assertTrue(rule, "wss://example.org" in rule)
        assertTrue("no blanket https: $rule", !Regex("""https:(?!//)""").containsMatchIn(rule))
        assertTrue("a name that isn't one is left out: $rule", "script-src" !in rule && "'none'" !in rule.substringBefore("frame-ancestors"))
    }

    @org.junit.Test fun ownAddressPerFolder() {
        val a = java.nio.file.Files.createTempDirectory("pa").toFile()
        val b = java.nio.file.Files.createTempDirectory("pb").toFile()
        File(a, "sub").mkdirs(); File(a, "sub/page one.html").writeText("x"); File(a, "index.html").writeText("i")
        File(a, ".tiiny").mkdirs(); File(a, ".tiiny/chat.json").writeText("{}"); File(a, ".env").writeText("K=1")
        assertTrue(PreviewOrigin.host(a) != PreviewOrigin.host(b))
        assertEquals(PreviewOrigin.host(a), PreviewOrigin.host(File(a.path)))
        assertTrue(Regex("""p[0-9a-f]{16}\.preview\.invalid""").matches(PreviewOrigin.host(a)))
        val url = PreviewOrigin.url(a, File(a, "sub/page one.html"))
        assertEquals("https://${PreviewOrigin.host(a)}/sub/page%20one.html", url)
        assertEquals(File(a, "sub/page one.html").canonicalFile, PreviewOrigin.fileFor(a, "/sub/page%20one.html"))
        assertEquals(File(a, "index.html").canonicalFile, PreviewOrigin.fileFor(a, "/"))
        assertEquals(null, PreviewOrigin.fileFor(a, "/../" + b.name + "/x"))
        assertEquals(null, PreviewOrigin.fileFor(a, "/%2E%2E/x"))
        assertEquals(null, PreviewOrigin.fileFor(a, "/.tiiny/chat.json"))
        assertEquals(null, PreviewOrigin.fileFor(a, "/.env"))
        assertEquals(null, PreviewOrigin.fileFor(a, "/sub%2F..%2F..%2Fetc"))
    }
}
