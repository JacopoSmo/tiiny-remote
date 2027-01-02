package app.tiinyremote

import java.io.BufferedInputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * Code's "Open in Chrome": a project's web page served to the phone's own browser, so everything a browser offers
 * works (picking files, the camera, the microphone: Chrome counts 127.0.0.1 as secure).
 *
 * - Only this phone: bound to 127.0.0.1, never the network.
 * - Only this project, read-only: GET and HEAD of its own files, under a random secret path (another app on the phone
 *   that finds the port still can't read anything), with the Host checked (a web page can't reach it by a name that
 *   points to 127.0.0.1).
 * - Not the app's own files in the project: nothing in a folder or file whose name starts with a dot (.tiiny holds
 *   the Code conversation, .git the history), so a page can't read and send them.
 * - Its pages carry a rule they can't lift: they load and connect only to themselves and to encrypted addresses
 *   (https, wss), so a page can't read from the Tiiny, the NAS or the router, which speak plain http on the home
 *   network (a plain link or a page change still goes where it points, as in any browser, without the page seeing it).
 * - Ends after 30 minutes without a request, or when another project is opened in it; meanwhile the app's
 *   notification keeps it running, so Android doesn't stop it while Chrome is in front.
 */
object PreviewServer {
    private const val IDLE_MS = 30 * 60_000L

    /**
     * Every request's page rule: itself, data and blob, inline scripts and styles as written, and of the web only
     * the [sites] allowed for previews (5.8.44: any https address loaded before, without the once-per-site question
     * the preview in the app asks). Each site with and without www, encrypted only (https, wss).
     */
    fun csp(sites: Collection<String>): String {
        val ok = sites.map { it.lowercase().removePrefix("www.") }.filter { Regex("""[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:\d{1,5})?""").matches(it) }.distinct().sorted()
        val web = ok.joinToString("") { " https://$it https://www.$it" }
        val live = ok.joinToString("") { " wss://$it wss://www.$it" }
        return "default-src 'self'$web data: blob: 'unsafe-inline' 'unsafe-eval'; " +
            "connect-src 'self'$web$live data: blob:; media-src 'self'$web data: blob: mediastream:; " +
            "form-action 'self'; base-uri 'self'; frame-ancestors 'none'"
    }

    /** A project file's type for a page, here and in the app's own preview (5.9.7: two lists); null: not one of these. */
    internal fun type(ext: String): String? = MIME[ext.lowercase()]

    private val MIME = mapOf(
        "html" to "text/html; charset=utf-8", "htm" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
        "js" to "text/javascript; charset=utf-8", "mjs" to "text/javascript; charset=utf-8", "json" to "application/json; charset=utf-8",
        "txt" to "text/plain; charset=utf-8", "md" to "text/plain; charset=utf-8", "csv" to "text/csv; charset=utf-8",
        "xml" to "application/xml", "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
        "gif" to "image/gif", "webp" to "image/webp", "ico" to "image/x-icon", "wasm" to "application/wasm",
        "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "otf" to "font/otf",
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg", "mp4" to "video/mp4", "webm" to "video/webm",
        "glb" to "model/gltf-binary", "gltf" to "model/gltf+json", "pdf" to "application/pdf",
    )

    private var server: ServerSocket? = null
    private var root: File? = null
    private var token = ""
    @Volatile private var lastUse = 0L

    /** The address of [page] (a file inside [folder]) for the browser; the server is started for that folder if needed. */
    @Synchronized
    fun urlFor(ctx: android.content.Context, folder: File, page: File): String {
        val dir = folder.canonicalFile
        app = ctx.applicationContext
        if (server?.isClosed != false || root != dir) start(dir)
        lastUse = System.currentTimeMillis()
        val rel = page.canonicalFile.relativeTo(dir).invariantSeparatorsPath
        val path = rel.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "http://127.0.0.1:${server!!.localPort}/$token/$path"
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        root = null
        app?.let { runCatching { Background.set(it, "preview", null) } }
    }

    private var app: android.content.Context? = null

    private fun start(dir: File) {
        stop()
        val s = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        server = s
        root = dir
        lastUse = System.currentTimeMillis()
        Thread({ accept(s, dir, token) }, "preview-server").apply { isDaemon = true }.start()
        app?.let { runCatching { Background.set(it, "preview", "Showing ${dir.name} to Chrome") } }
        runCatching { ApiLog.add("Code: a project opened in the browser (only on this phone, read-only, for 30 minutes after the last use)", "Code") }
    }

    private fun accept(s: ServerSocket, dir: File, key: String) {
        s.soTimeout = 60_000
        while (!s.isClosed) {
            val c = try {
                s.accept()
            } catch (e: java.net.SocketTimeoutException) {
                if (System.currentTimeMillis() - lastUse > IDLE_MS) synchronized(this) { if (server === s) stop() }
                continue
            } catch (e: Exception) {
                break
            }
            val queued = System.currentTimeMillis()
            val job = Runnable {
                runCatching {
                    c.use {
                        // Waited too long behind other requests (a page asking for a hundred files at once): busy.
                        if (System.currentTimeMillis() - queued > WAIT_MS) reply(it.getOutputStream(), 503, "Busy, try again")
                        else serve(it, dir, key, s.localPort)
                    }
                }
            }
            try {
                workers.execute(job)
            } catch (e: java.util.concurrent.RejectedExecutionException) {
                runCatching { c.use { reply(it.getOutputStream(), 503, "Busy, try again") } }
            }
        }
    }

    /** At most [WORKERS] requests at a time; the others wait their turn (up to [QUEUE] of them, [WAIT_MS] at most). */
    private const val WORKERS = 8
    private const val QUEUE = 64
    private const val WAIT_MS = 15_000L
    private val workers = java.util.concurrent.ThreadPoolExecutor(
        WORKERS, WORKERS, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue(QUEUE),
        { r -> Thread(r, "preview-request").apply { isDaemon = true } },
    ).apply { allowCoreThreadTimeOut(true) }

    private fun serve(c: Socket, dir: File, key: String, port: Int) {
        c.soTimeout = 15_000
        val input = BufferedInputStream(c.getInputStream())
        val head = readHead(input) ?: return
        val lines = head.split("\r\n")
        val parts = lines.first().split(' ')
        val out = c.getOutputStream()
        if (parts.size < 3) return reply(out, 400, "Bad request")
        val method = parts[0]
        if (method != "GET" && method != "HEAD") return reply(out, 405, "Only GET in the preview")
        val host = lines.drop(1).firstOrNull { it.startsWith("host:", true) }?.substringAfter(':')?.trim()
        if (host != "127.0.0.1:$port" && host != "localhost:$port") return reply(out, 403, "Only from this phone")
        val rawPath = parts[1].substringBefore('?').substringBefore('#')
        if (rawPath.any { it.code < 0x21 || it.code == 0x7F }) return reply(out, 400, "Bad address")
        if (!rawPath.startsWith("/$key/")) return reply(out, 404, "Not found")
        lastUse = System.currentTimeMillis()
        val rel = runCatching { URLDecoder.decode(rawPath.removePrefix("/$key/").replace("+", "%2B"), "UTF-8") }.getOrNull()
            ?: return reply(out, 400, "Bad address")
        var f = File(dir, rel).canonicalFile
        if (f != dir && !f.path.startsWith(dir.path + File.separator)) return reply(out, 403, "Not this project's")
        if (f.relativeTo(dir).invariantSeparatorsPath.split('/').any { it.startsWith(".") }) return reply(out, 403, "Hidden file")
        // A file named for secrets (.env, a key, credentials.json) isn't for a web page to read (5.8.22).
        if (SecretFiles.secretName(f.relativeTo(dir).invariantSeparatorsPath)) return reply(out, 403, "Not for the page")
        // A folder: its index.html, at an address ending in / (so the page's own relative links work).
        if (f.isDirectory && !rawPath.endsWith("/")) {
            out.write("HTTP/1.1 301 Moved\r\nLocation: $rawPath/\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return out.flush()
        }
        if (f.isDirectory) f = File(f, "index.html")
        if (!f.isFile) return reply(out, 404, "Not found")
        val type = MIME[f.extension.lowercase()] ?: "application/octet-stream"
        // Opened first (it may be sealed, app lock on, 5.8.21): the length as announced is exactly what's sent.
        val body = try { CodeSeal.read(f) } catch (e: Exception) { return reply(out, 500, "Can't be opened") }
        val size = body.size.toLong()
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: $size\r\nCache-Control: no-store\r\n" +
                "Content-Security-Policy: ${csp(app?.let { a -> runCatching { SiteConsent.all(a, "preview") }.getOrNull() } ?: emptySet())}\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n" +
                "Connection: close\r\n\r\n").toByteArray(),
        )
        if (method == "GET") out.write(body)
        out.flush()
    }

    /** The request's head (up to the empty line), at most 16 KB. */
    private fun readHead(input: BufferedInputStream): String? {
        val b = java.io.ByteArrayOutputStream()
        var last4 = 0
        while (b.size() < 16_384) {
            val x = input.read()
            if (x < 0) return null
            b.write(x)
            last4 = (last4 shl 8) or x
            if (last4 == 0x0D0A0D0A) return b.toString("ISO-8859-1").trimEnd()
        }
        return null
    }

    private fun reply(out: OutputStream, code: Int, text: String) {
        val body = text.toByteArray()
        out.write("HTTP/1.1 $code $text\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body)
        out.flush()
    }
}
