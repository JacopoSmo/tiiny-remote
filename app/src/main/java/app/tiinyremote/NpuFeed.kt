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
 * A live channel of the Tiiny (TiinyOS service 0.1.61, WebSockets on port 80; the key as the Tiiny takes it, which WsProbe
 * found: on 6 Dec as the WebSocket subprotocol, a Bearer header was refused). While the app is on screen.
 *
 * The messages' form isn't documented ("defined by the service"): a message counts only if it has one of [keys]. If
 * the first one doesn't, or the Tiiny refuses the connection, the feed says so once in the log and stays off for an
 * hour: the app asks as before. Plain http only (the Tiiny's own address, at home or over the VPN).
 */
class LiveFeed(
    private val label: String,
    @Volatile var path: String,
    private val keys: List<String>,
    /** What of a message counts as a change worth acting on at once ([onChange]). */
    private val signature: (JSONObject) -> String?,
    /** Silence this long counts as gone (the NPU status comes every few seconds; the models only on a change). */
    private val silenceMs: Int,
    private val connectedNote: String,
) {
    /** The label without "Live ", for the one line that names both channels. */
    private val what = label.removePrefix("Live ")
    private val FRESH_MS = 15_000L
    private val OFF_MS = 3_600_000L

    @Volatile private var latest: JSONObject? = null
    @Volatile private var latestAt = 0L
    @Volatile private var forBase = ""
    @Volatile private var offUntil = 0L
    @Volatile private var thread: Thread? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var startedAt = 0L
    @Volatile private var good = false
    /** Counts the changes of the way to the Tiiny ([retry]): a try begun before one doesn't switch the channel off. */
    @Volatile private var way = 0

    /** Called on a message whose [signature] differs from the last one's. */
    @Volatile var onChange: (() -> Unit)? = null

    /** The last message, if one came in the last 15 s from [base]'s Tiiny. */
    fun fresh(base: String): JSONObject? = latest?.takeIf { base == forBase && System.currentTimeMillis() - latestAt < FRESH_MS }

    /** [fresh] with the time the message came (5.8.80): a figure from it is as old as that, not as the moment it's read. */
    fun freshAt(base: String): Pair<JSONObject, Long>? {
        val at = latestAt
        val m = latest ?: return null
        return if (base == forBase && System.currentTimeMillis() - at < FRESH_MS) m to at else null
    }

    /** Open and answering for [base] (its messages accepted). */
    fun live(base: String): Boolean = base == forBase && good && thread?.isAlive == true

    /** Keeps it open for [base] (call it every few seconds while the app is on screen; cheap when it's open). */
    @Synchronized
    fun keep(base: String, key: String) {
        if (!base.startsWith("http://")) return
        if (base != forBase) { stop(); forBase = base; offUntil = 0L; startedAt = 0L }
        val now = System.currentTimeMillis()
        // Lost: opened again after 10 s at the soonest (asking as before covers the gap); on battery saver after a minute.
        if (thread?.isAlive == true || now < offUntil || now - startedAt < (if (Pace.saverNow()) 60_000 else 10_000)) return
        startedAt = now
        // Set before it starts: the thread checks that it's still the feed's own.
        val t = Thread({ run(base, key.trim()) }, "live-feed").apply { isDaemon = true }
        thread = t
        t.start()
    }

    /** Tried again at once (the probe found how the Tiiny takes it). */
    @Synchronized
    fun retry() {
        way++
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
        good = false
    }

    /** This thread is still the feed's (not one left over after stop() or a change of Tiiny). */
    private fun current() = thread === Thread.currentThread()

    private fun run(base: String, key: String) {
        val began = way
        var last: String? = null
        var accepted = false
        var shook = false // the handshake answered: after it, a quiet channel is normal
        try {
            val u = URI(base)
            val host = Route.host(u.host ?: return) // the Tiiny's Tailscale address while it is reached that way (5.8.136)
            // Plain TCP on the address's port: an https address would send the key unencrypted.
            if (u.scheme != "http") { off("only for an http address (an https one would send the key unencrypted)", began); return }
            val port = if (u.port > 0) u.port else 80
            if (!Net.plainOk(java.net.URL("http", host, port, "/"))) { off("plain http only goes to private addresses (home, the VPN)", began); return }
            // The look-alike Wi-Fi (5.8.76): the handshake carries the key, so it waits for the same answer as every
            // request. It went out unchecked: a feed that opened again on such a network, before the next routine
            // check had run, sent the key. Not switched off for it: tried again in 10 s, once you have answered.
            if (HomeGuard.refusal(java.net.URL("http", host, port, "/")) != null) return
            Socket().use { s ->
                synchronized(this) { if (current()) socket = s else return }
                Direct.bind(s, host)
                s.connect(InetSocketAddress(host, port), 5_000)
                s.soTimeout = 10_000 // the handshake, per read; the whole of it also has a deadline (handshake)
                val out = s.getOutputStream()
                val inp = BufferedInputStream(s.getInputStream())
                NpuFeed.handshake(out, inp, host, port, key, path, NpuFeed.auth)
                shook = true
                s.soTimeout = silenceMs
                while (!s.isClosed && current()) {
                    val text = NpuFeed.readMessage(inp, out) ?: break
                    val o = runCatching { JSONObject(text) }.getOrNull()
                    if (o == null || keys.none { o.has(it) }) {
                        if (!accepted) {
                            off("its messages aren't what this app reads (they have: ${o?.keys()?.asSequence()?.take(8)?.joinToString(", ") ?: "no JSON"})", began)
                            return
                        }
                        continue
                    }
                    if (!current()) break
                    if (!accepted) { accepted = true; good = true; LiveNotes.shared.connected(what, connectedNote) }
                    synchronized(this) {
                        if (!current()) return
                        latest = o
                        latestAt = System.currentTimeMillis()
                    }
                    val sig = signature(o)
                    if (sig != last) { last = sig; onChange?.invoke() }
                }
            }
        } catch (e: NpuFeed.FeedRefused) {
            if (current()) off(e.message ?: "refused", began)
        } catch (e: java.net.SocketTimeoutException) {
            // Quiet after the handshake (the models channel sends only on a change): opened again by the next keep().
            // No answer to the handshake itself: switched off like a refusal, not tried again every few seconds.
            if (!shook && current()) off("no answer (timeout)", began)
        } catch (e: Exception) {
            // Lost (Wi-Fi changed, the Tiiny restarted): the next keep() opens it again. Closed by stop(): nothing to say.
            if (!accepted && current()) off("couldn't connect (${e.javaClass.simpleName}: ${e.message?.let { m -> if (m.length <= 160) m else m.take(160).substringBeforeLast(' ') + "…" }})", began)
        } finally {
            synchronized(this) {
                if (current()) {
                    socket = null
                    latest = null
                    good = false
                    thread = null
                }
            }
        }
    }

    /**
     * Switched off for an hour, unless the way to the Tiiny changed while this try was under way ([began] is no longer
     * [way], 5.8.138): its failure says nothing about the new way, and the next keep() tries at once. On 28 Dec 2026 a
     * try begun over Tailscale failed two seconds after Tailscale went off, and both channels then stood off for an
     * hour though WireGuard had come on.
     */
    private fun off(why: String, began: Int) {
        if (began != way) { startedAt = 0L; return }
        offUntil = System.currentTimeMillis() + OFF_MS
        LiveNotes.shared.off(what, why)
    }
}

/**
 * What the live channels say in the log (5.8.151). Until then each channel wrote its own line at every connection and
 * every loss: 78 "connected" and 24 "off" lines in 3,000 entries (29 Dec 2026), a pair at every start of the app and
 * two pairs at every change of VPN. Now:
 * - "connected" is said at the first connection, and after an "off" that was said; what was said last is kept, so a
 *   new start of the app doesn't say it again;
 * - an "off" waits [HOLD_MS]: when the channel is back by then (a change of VPN or network), nothing is said at all;
 * - both channels in one line where they say the same within [JOIN_MS].
 * [emit] writes a line; [later] runs something after so many milliseconds; [kept] reads and [keep] stores a channel's
 * last word ("connected", "off").
 */
internal class LiveNotes(
    private val emit: (String) -> Unit, private val later: (Long, () -> Unit) -> Unit,
    private val kept: (String) -> String = { "" }, private val keep: (String, String) -> Unit = { _, _ -> },
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        const val HOLD_MS = 10_000L
        const val JOIN_MS = 3_000L
        private val timer by lazy { java.util.Timer("live-notes", true) }
        private fun prefs() = HomeGuard.app?.getSharedPreferences("live_notes", android.content.Context.MODE_PRIVATE)

        val shared = LiveNotes(
            emit = { ApiLog.add(it, "Device") },
            later = { ms, f -> timer.schedule(object : java.util.TimerTask() { override fun run() { runCatching { f() } } }, ms) },
            kept = { prefs()?.getString(it, "").orEmpty() },
            keep = { k, v -> prefs()?.edit()?.putString(k, v)?.apply() },
        )

        fun names(who: List<String>) = if (who.size == 1) "Live ${who[0]}" else "Live channels (${who.sorted().joinToString(", ")})"
    }

    private val last = HashMap<String, String>()           // channel → "connected" or "off", as said in the log
    private val pendingOff = HashMap<String, Pair<String, Long>>() // channel → why and when its hold ends
    private val pendingOn = LinkedHashMap<String, String>() // channel → its note, waiting for the other channel

    private fun lastOf(who: String) = last[who] ?: kept(who).also { last[who] = it }
    private fun set(who: String, v: String) { last[who] = v; keep(who, v) }

    @Synchronized fun connected(who: String, note: String) {
        // Back within the hold: the loss is never said, and neither is this.
        if (pendingOff.remove(who) != null && lastOf(who) == "connected") return
        if (lastOf(who) == "connected" || who in pendingOn) return
        pendingOn[who] = note
        later(JOIN_MS) { flushOn() }
    }

    @Synchronized fun off(who: String, why: String) {
        pendingOn.remove(who)
        pendingOff[who]?.let { pendingOff[who] = why to it.second; return }
        pendingOff[who] = why to now() + HOLD_MS
        later(HOLD_MS) { flushOff() }
    }

    @Synchronized private fun flushOn() {
        if (pendingOn.isEmpty()) return
        val who = pendingOn.keys.toList()
        emit(names(who) + ": connected " + (if (who.size == 1) pendingOn.getValue(who[0]) else "(the app no longer asks every few seconds while it's open; a load or unload shows at once)."))
        who.forEach { set(it, "connected") }
        pendingOn.clear()
    }

    @Synchronized private fun flushOff() {
        // Those whose hold has ended (an earlier loss's timer may fire while a later one still waits). One line for
        // the channels that give the same reason.
        val due = pendingOff.filterValues { it.second <= now() }
        for ((why, who) in due.entries.groupBy({ it.value.first }, { it.key })) {
            emit(names(who) + ": off, $why; the app asks as before.")
            who.forEach { set(it, "off"); pendingOff.remove(it) }
        }
    }
}

/**
 * The live NPU status (/services/model/api/v1/npu/status, the GET answer's form plus type, update_reason, ts): it
 * replaces asking every 5 s, and a new NPU fault shows as soon as the Tiiny sends it. Also the channels' shared
 * parts: the handshake and the frames.
 */
object NpuFeed {
    const val PATH = "/services/model/api/v1/npu/status"

    private val feed = LiveFeed(
        "Live NPU status", PATH, listOf("devices", "npu", "cpu", "memory"),
        signature = { o -> o.optJSONObject("npu")?.let { n -> (n.optJSONObject("reason") ?: n.optJSONObject("failure"))?.toString() ?: n.optString("status") } },
        silenceMs = 30_000, connectedNote = "(the app no longer asks every 5 s while it's open).",
    )

    /**
     * The models loaded and loading, live (/services/model/api/v1/models/running/ws: running, pending, instances with
     * their status and progress, sent on each change): a load or unload shows at once, and the app checks the model
     * list every minute instead of every 15 s while it's open.
     */
    val models = LiveFeed(
        "Live models", "/services/model/api/v1/models/running/ws", listOf("running", "instances"),
        signature = { o ->
            val inst = o.optJSONObject("instances")
            fun list(a: org.json.JSONArray?) = (0 until (a?.length() ?: 0)).joinToString(",") { i ->
                a!!.optJSONObject(i)?.let { "${it.optString("model_id")}:${it.optString("status")}" } ?: a.optString(i)
            }
            list(inst?.optJSONArray("running") ?: o.optJSONArray("running")) + "|" + list(inst?.optJSONArray("pending") ?: o.optJSONArray("pending"))
        },
        silenceMs = 600_000, connectedNote = "(a load or unload shows at once; the model list is checked every minute instead of every 15 s).",
    )

    var path: String
        get() = feed.path
        set(v) { feed.path = v }
    var onChange: (() -> Unit)?
        get() = feed.onChange
        set(v) { feed.onChange = v }

    /** The NPU status channel alone (the tests open only it). */
    internal val status get() = feed

    fun fresh(base: String) = feed.fresh(base)
    fun freshAt(base: String) = feed.freshAt(base)
    fun keep(base: String, key: String) { feed.keep(base, key); models.keep(base, key) }
    fun stop() { feed.stop(); models.stop() }

    /**
     * How the key goes along: AUTH_HEADER as for every other request (Authorization: Bearer), AUTH_PROTOCOL as the
     * Tiiny's box-openapi also names it (Sec-WebSocket-Protocol: bearer, <key>), or both. The probe finds which works.
     */
    const val AUTH_HEADER = 1
    const val AUTH_PROTOCOL = 2
    const val AUTH_BOTH = 3

    /** The way of passing the key that the Tiiny accepted (WsProbe sets it; until then the subprotocol, which 0.1.61 takes). */
    @Volatile var auth = AUTH_PROTOCOL

    /** The probe found how the Tiiny takes it: used from now on, by every channel, and tried again at once. */
    fun accepted(path: String, auth: Int) {
        this.auth = auth
        feed.path = path
        feed.retry()
        models.retry()
    }

    /**
     * The way to the Tiiny changed (5.8.137: it is reached over Tailscale now, or no longer; 5.8.138: also when a VPN
     * came or went, or home became away): both channels are tried again at once. One that couldn't connect stays off
     * for an hour otherwise; on 28 Dec 2026 both dropped on leaving home and never came back over Tailscale.
     */
    fun wayChanged() {
        feed.retry()
        models.retry()
    }

    class FeedRefused(msg: String) : Exception(msg)

    internal fun handshake(out: OutputStream, inp: InputStream, host: String, port: Int, key0: String, path: String, auth: Int = AUTH_HEADER) {
        // A pasted key with a line break would end the header early (or add one): such a key isn't sent at all.
        val key = key0.trim().takeIf { k -> k.none { it.code < 0x20 || it.code == 0x7F } } ?: ""
        val deadline = System.currentTimeMillis() + 15_000 // a Tiiny that answers a byte at a time doesn't hold it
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
            if (System.currentTimeMillis() > deadline) throw FeedRefused("the Tiiny took too long to answer")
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
            // Never the key itself, should the Tiiny echo it.
            val body = if (len in 1..4096) runCatching {
                String(readN(inp, len)).let { if (key.isNotEmpty()) it.replace(key, "***") else it }.replace(Regex("\\s+"), " ").take(120)
            }.getOrDefault("") else ""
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
            // The protocol's rules for a server: unmasked frames, control frames whole and short, known kinds only.
            if (b1 and 0x80 != 0) return null
            if (op >= 0x8 && (!fin || len > 125)) return null
            if (op !in listOf(0x0, 0x1, 0x2, 0x8, 0x9, 0xA)) return null
            val data = readN(inp, len.toInt())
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

    /** One text message from the client (masked, as the protocol asks). */
    internal fun sendText(out: OutputStream, text: String) = frame(out, 0x1, text.toByteArray(Charsets.UTF_8))

    /** A client frame (masked, as the protocol requires). */
    private fun frame(out: OutputStream, op: Int, data: ByteArray) {
        val m = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val h = java.io.ByteArrayOutputStream()
        h.write(0x80 or op)
        when {
            data.size < 126 -> h.write(0x80 or data.size)
            data.size < 65536 -> { h.write(0x80 or 126); h.write(data.size shr 8 and 0xFF); h.write(data.size and 0xFF) }
            else -> { h.write(0x80 or 127); for (i in 7 downTo 0) h.write((data.size.toLong() shr (8 * i) and 0xFF).toInt()) }
        }
        h.write(m)
        for (i in data.indices) h.write(data[i].toInt() xor m[i % 4].toInt())
        synchronized(out) { out.write(h.toByteArray()); out.flush() }
    }
}
