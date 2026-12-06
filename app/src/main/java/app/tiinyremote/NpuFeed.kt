package app.tiinyremote

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The Tiiny's live NPU status (TiinyOS 0.1.61): a WebSocket at /services/model/api/v1/npu/status (the Tiiny's
 * box-openapi: ws on port 80, the key as Bearer). While the app is on screen it replaces asking every 5 s, and a new
 * NPU fault shows as soon as the Tiiny sends it ([onChange]).
 *
 * The messages' form isn't documented ("defined by the service"): a message counts only if it reads like the
 * GET /api/v1/npu/status answer (devices, npu, cpu or memory). If the first one doesn't, or the Tiiny refuses the
 * connection (older TiinyOS), the feed says so once in the log and stays off for an hour: the app asks every 5 s, as
 * before. Plain http only (the Tiiny's own address, at home or over the VPN); with https it isn't used.
 */
object NpuFeed {
    const val PATH = "/services/model/api/v1/npu/status"
    private const val FRESH_MS = 15_000L
    private const val OFF_MS = 3_600_000L

    @Volatile private var latest: JSONObject? = null
    @Volatile private var latestAt = 0L
    @Volatile private var forBase = ""
    @Volatile private var offUntil = 0L
    @Volatile private var thread: Thread? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var said = ""
    @Volatile private var startedAt = 0L

    /** Called on a message whose NPU fault (reason, failure or status) differs from the last one's. */
    @Volatile var onChange: (() -> Unit)? = null

    /** The last message, if one came in the last 15 s from [base]'s Tiiny. */
    fun fresh(base: String): JSONObject? = latest?.takeIf { base == forBase && System.currentTimeMillis() - latestAt < FRESH_MS }

    /** Keeps the feed open for [base] (call it every few seconds while the app is on screen; cheap when it's open). */
    @Synchronized
    fun keep(base: String, key: String) {
        if (!base.startsWith("http://")) return
        if (base != forBase) { stop(); forBase = base; offUntil = 0L; startedAt = 0L }
        val now = System.currentTimeMillis()
        // Lost: opened again after 10 s at the soonest (asking every 5 s covers the gap).
        if (thread?.isAlive == true || now < offUntil || now - startedAt < 10_000) return
        startedAt = now
        thread = Thread({ run(base, key) }, "npu-feed").apply { isDaemon = true; start() }
    }

    /** The probe found how the Tiiny takes it: used from now on, and tried again at once. */
    @Synchronized
    fun accepted(path: String, auth: Int) {
        this.path = path
        this.auth = auth
        offUntil = 0L
        startedAt = 0L
    }

    /** Closes it (the app left the screen). */
    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        thread = null
        latest = null
    }

    private fun note(text: String) {
        if (text != said) { said = text; ApiLog.add(text, "Device") }
    }

    private fun run(base: String, key: String) {
        var lastFault: String? = null
        var good = false
        try {
            val u = URI(base)
            val host = u.host ?: return
            val port = if (u.port > 0) u.port else 80
            Socket().use { s ->
                socket = s
                s.connect(InetSocketAddress(host, port), 5_000)
                s.soTimeout = 30_000 // the Tiiny sends every few seconds; 30 s of silence counts as gone
                val out = s.getOutputStream()
                val inp = BufferedInputStream(s.getInputStream())
                handshake(out, inp, host, port, key, path, auth)
                while (!s.isClosed) {
                    val text = readMessage(inp, out) ?: break
                    val o = runCatching { JSONObject(text) }.getOrNull()
                    if (o == null || listOf("devices", "npu", "cpu", "memory").none { o.has(it) }) {
                        if (!good) {
                            off("its messages aren't the NPU status this app reads (they have: ${o?.keys()?.asSequence()?.take(8)?.joinToString(", ") ?: "no JSON"})")
                            return
                        }
                        continue
                    }
                    if (!good) { good = true; note("Live NPU status: connected (the app no longer asks every 5 s while it's open).") }
                    latest = o
                    latestAt = System.currentTimeMillis()
                    val npu = o.optJSONObject("npu")
                    val fault = (npu?.optJSONObject("reason") ?: npu?.optJSONObject("failure"))?.toString() ?: npu?.optString("status")
                    if (fault != lastFault) { lastFault = fault; onChange?.invoke() }
                }
            }
        } catch (e: FeedRefused) {
            off(e.message ?: "refused")
        } catch (e: Exception) {
            // Lost (Wi-Fi changed, the Tiiny restarted): the next keep() opens it again; polling covers the gap.
            if (!good) off("couldn't connect (${e.javaClass.simpleName}: ${e.message?.take(80)})")
        } finally {
            socket = null
            latest = null
        }
    }

    private fun off(why: String) {
        offUntil = System.currentTimeMillis() + OFF_MS
        note("Live NPU status: off, $why; the app asks every 5 s instead.")
    }

    class FeedRefused(msg: String) : Exception(msg)

    /**
     * How the key goes along: AUTH_HEADER as for every other request (Authorization: Bearer), AUTH_PROTOCOL as the
     * Tiiny's box-openapi also names it (Sec-WebSocket-Protocol: bearer, <key>), or both. The probe finds which works.
     */
    const val AUTH_HEADER = 1
    const val AUTH_PROTOCOL = 2
    const val AUTH_BOTH = 3

    /** The path and the way of passing the key that the Tiiny accepted (WsProbe sets them; until then the documented ones). */
    @Volatile var path = PATH
    @Volatile var auth = AUTH_HEADER

    internal fun handshake(out: OutputStream, inp: InputStream, host: String, port: Int, key: String, path: String, auth: Int = AUTH_HEADER) {
        val nonce = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
        val req = StringBuilder("GET $path HTTP/1.1\r\nHost: $host" + (if (port != 80) ":$port" else "") + "\r\n")
            .append("Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: $nonce\r\n")
        if (key.isNotBlank() && auth and AUTH_HEADER != 0) req.append("Authorization: Bearer $key\r\n")
        if (key.isNotBlank() && auth and AUTH_PROTOCOL != 0) req.append("Sec-WebSocket-Protocol: bearer, $key\r\n")
        out.write(req.append("\r\n").toString().toByteArray(Charsets.ISO_8859_1))
        out.flush()
        val head = StringBuilder()
        var last4 = 0
        while (head.length < 8192) {
            val b = inp.read()
            if (b < 0) throw FeedRefused("the Tiiny closed the connection")
            head.append(b.toChar())
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
        }
        val lines = head.lines()
        val status = lines.first().split(' ').getOrNull(1)
        if (status != "101") {
            // What the Tiiny says about it (a short body, if any): it tells a refused key from a missing route.
            val len = lines.firstOrNull { it.startsWith("content-length:", true) }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
            val body = if (len in 1..4096) runCatching { String(readN(inp, len)).replace(Regex("\\s+"), " ").take(120) }.getOrDefault("") else ""
            val why = when (status) {
                "401", "403" -> "the key was refused"
                "404" -> "not there (TiinyOS before 0.1.61?)"
                else -> "not a WebSocket here"
            }
            throw FeedRefused("HTTP $status, $why" + if (body.isNotBlank()) ": $body" else "")
        }
        val accept = lines.firstOrNull { it.startsWith("sec-websocket-accept:", true) }?.substringAfter(':')?.trim()
        val want = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1").digest((nonce + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
        )
        if (accept != want) throw FeedRefused("the answer wasn't a WebSocket")
    }

    /** One text message (a binary one as text too); null when closed. */
    internal fun readMessage(inp: InputStream, out: OutputStream): String? = readAny(inp, out)?.second?.toString(Charsets.UTF_8)

    /** One message, (text?, bytes), continuations joined; pings answered; null when closed. At most 1 MB. */
    internal fun readAny(inp: InputStream, out: OutputStream): Pair<Boolean, ByteArray>? {
        var text = true
        val buf = java.io.ByteArrayOutputStream()
        while (true) {
            val b0 = inp.read()
            if (b0 < 0) return null
            val b1 = inp.read()
            if (b1 < 0) return null
            val fin = b0 and 0x80 != 0
            val op = b0 and 0x0F
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = ((readN(inp, 1)[0].toLong() and 0xFF) shl 8) or (readN(inp, 1)[0].toLong() and 0xFF)
            else if (len == 127L) len = readN(inp, 8).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xFF) }
            if (len < 0 || len > 1_000_000 || buf.size() + len > 1_000_000) return null
            val mask = if (b1 and 0x80 != 0) readN(inp, 4) else null
            val data = readN(inp, len.toInt())
            if (mask != null) for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
            when (op) {
                0x8 -> { runCatching { frame(out, 0x8, ByteArray(0)) }; return null }
                0x9 -> frame(out, 0xA, data)
                0xA -> {}
                0x0, 0x1, 0x2 -> {
                    if (op == 0x2) text = false
                    buf.write(data)
                    if (fin) return text to buf.toByteArray()
                }
            }
        }
    }

    private fun readN(inp: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var got = 0
        while (got < n) {
            val r = inp.read(b, got, n - got)
            if (r < 0) throw java.io.EOFException()
            got += r
        }
        return b
    }

    /** A client frame (masked, as the protocol requires). */
    private fun frame(out: OutputStream, op: Int, data: ByteArray) {
        val m = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val h = java.io.ByteArrayOutputStream()
        h.write(0x80 or op)
        when {
            data.size < 126 -> h.write(0x80 or data.size)
            else -> { h.write(0x80 or 126); h.write(data.size shr 8 and 0xFF); h.write(data.size and 0xFF) }
        }
        h.write(m)
        for (i in data.indices) h.write(data[i].toInt() xor m[i % 4].toInt())
        synchronized(out) { out.write(h.toByteArray()); out.flush() }
    }
}
