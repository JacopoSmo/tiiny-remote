package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * A look at the Tiiny's WebSockets (TiinyOS service 0.1.61), once per Tiiny (and again after a week): which address and which way of passing
 * the key each one takes, and the form of what it sends by itself in its first seconds, to build on them (NPU status,
 * running models, speech). Only the form goes into the log (keys, kinds, lengths: never a value), except the greeting
 * the speech and model-check channels send, which describes the channel itself (formats, supported calls): it's shown
 * with its values, ids left out. Nothing is sent to them, so nothing is loaded or spoken. The NPU status's working address and way are kept for the live feed.
 */
object WsProbe {
    private const val NPU = "NPU status"
    private val TARGETS = listOf(
        NPU to listOf(NpuFeed.PATH, "/api/v1/npu/status", "/services/model/api/v1/models/npu/status/ws", "/api/v1/models/npu/status/ws"),
        "running models" to listOf("/services/model/api/v1/models/running/ws", "/api/v1/models/running/ws"),
        "speech" to listOf("/services/tts/v1/synthesize/ws"),
        "model check" to listOf("/services/model/v1/model/check/ws", "/v1/model/check/ws"),
    )
    // The way TiinyOS service 0.1.61 takes it first (the Bearer header gets a 403 there); the others for older or newer ones.
    private val AUTHS = listOf(NpuFeed.AUTH_PROTOCOL to "key as subprotocol", NpuFeed.AUTH_HEADER to "key as Bearer", NpuFeed.AUTH_BOTH to "key both ways", 0 to "no key")

    @Volatile private var appliedFor = ""

    /** Raised when the look itself changes (what it tries), so it runs once more everywhere. */
    private const val LOOK = "1"
    private const val AGAIN_MS = 7L * 24 * 3600 * 1000

    /** Runs the look once per Tiiny and again after a week (in the background; the log has the outcome). Cheap when done. */
    fun once(ctx: Context, base: String, key: String) {
        if (!base.startsWith("http://")) return
        val prefs = ctx.getSharedPreferences("ws_probe", Context.MODE_PRIVATE)
        // What worked before for this Tiiny is used at once: once per Tiiny, not on every call (that would undo the
        // feeds' pauses after a refusal).
        if (appliedFor != base) {
            appliedFor = base
            if (prefs.getString("npu_base", "") == base) prefs.getString("npu_path", null)?.let { NpuFeed.accepted(it, prefs.getInt("npu_auth", NpuFeed.AUTH_PROTOCOL)) }
        }
        // Once per Tiiny, and again after a week (an update of the Tiiny may change what it offers). Until 5.8.75 it ran
        // again after every update of the app: with several versions a day, a set of trial connections each time.
        val mark = "$LOOK|$base"
        speechAgain(prefs, mark, base, key)
        val now = System.currentTimeMillis()
        if (prefs.getString("done", "") == mark && now - prefs.getLong("done_at", 0L) < AGAIN_MS) return
        prefs.edit().putString("done", mark).putLong("done_at", now).apply()
        Thread({ runCatching { look(base, key, prefs, mark) } }, "ws-probe").apply { isDaemon = true; start() }
    }

    private fun look(base: String, key: String, prefs: android.content.SharedPreferences, mark: String) {
        run {
            val lines = TARGETS.map { (name, paths) ->
                val fails = LinkedHashMap<String, MutableList<String>>()
                var found: String? = null
                loop@ for (path in paths) for ((auth, how) in AUTHS) {
                    val (ok, what) = probe(base, key, path, auth, withValues = name == "speech" || name == "model check")
                    if (ok) {
                        found = "$path ($how): $what"
                        if (name == NPU) {
                            NpuFeed.accepted(path, auth)
                            prefs.edit().putString("npu_base", base).putString("npu_path", path).putInt("npu_auth", auth).apply()
                        }
                        break@loop
                    }
                    fails.getOrPut(what) { mutableListOf() } += "$path ($how)"
                }
                "$name: " + (found ?: ("refused every way: " + fails.entries.joinToString("; ") { (what, where) -> "$what ← ${where.size} tries" })) +
                    if (found != null && fails.isNotEmpty()) " (before it: ${fails.keys.joinToString("; ")})" else ""
            }
            ApiLog.add("WebSocket look (the form of messages; the speech and model-check greetings with their values, ids left out):\n" + lines.joinToString("\n"), "Device",
                // A description, not a fault (5.8.26: its words "failure", "model_unavailable" put it under ⚠ Issues),
                // unless a channel refused every way.
                isProblem = lines.any { "refused every way" in it })
            if (lines.any { it.startsWith("speech:") && "connected" in it && "\"type\":\"error\"" !in it }) prefs.edit().putString("speech_seen", mark).apply()
        }
    }

    @Volatile private var speechTriedAt = 0L

    /**
     * The speech channel greets with its format only while a voice model runs (6 Dec: "No suitable model is currently
     * running" during a NAS test, which unloads everything): until it has, looked at again every 10 minutes.
     */
    private fun speechAgain(prefs: android.content.SharedPreferences, mark: String, base: String, key: String) {
        if (prefs.getString("done", "") != mark || prefs.getString("speech_seen", "") == mark) return
        val now = System.currentTimeMillis()
        if (now - speechTriedAt < 600_000) return
        speechTriedAt = now
        Thread({
            runCatching {
                val (ok, what) = probe(base, key, "/services/tts/v1/synthesize/ws", NpuFeed.auth, withValues = true)
                if (ok && "\"type\":\"error\"" !in what) {
                    prefs.edit().putString("speech_seen", mark).apply()
                    ApiLog.add("WebSocket look, speech (with a voice model running): $what", "Device", isProblem = false)
                }
            }
        }, "ws-probe-speech").apply { isDaemon = true; start() }
    }

    /** One WebSocket: (connected?, what happened); on connecting, the form of up to 3 messages that come within 8 s. */
    internal fun probe(base: String, key: String, path: String, auth: Int = NpuFeed.AUTH_HEADER, waitMs: Int = 8_000, withValues: Boolean = false): Pair<Boolean, String> {
        return try {
            val u = URI(base)
            val host = Route.host(u.host ?: return false to "no address") // over Tailscale: its address there (5.8.136)
            if (u.scheme != "http") return false to "not tried: only for an http address (the key would go unencrypted)"
            val port = if (u.port > 0) u.port else 80
            if (!Net.plainOk(java.net.URL("http", host, port, "/"))) return false to "not tried: plain http only goes to private addresses"
            // The look-alike Wi-Fi (5.8.76): the key isn't sent before you have said this is home.
            HomeGuard.refusal(java.net.URL("http", host, port, "/"))?.let { return false to "not tried: ${it.removePrefix("Not sent: ")}" }
            Socket().use { s ->
                Direct.bind(s, host) // over the Wi-Fi itself where the Tiiny is reached so (5.8.85: this look went the usual way)
                s.connect(InetSocketAddress(host, port), 5_000)
                s.soTimeout = 8_000
                val out = s.getOutputStream()
                val inp = BufferedInputStream(s.getInputStream())
                try {
                    NpuFeed.handshake(out, inp, host, port, key, path, auth)
                } catch (e: NpuFeed.FeedRefused) {
                    return false to "refused (${e.message})"
                }
                val until = System.currentTimeMillis() + waitMs
                val seen = ArrayList<String>()
                while (seen.size < 3) {
                    val left = until - System.currentTimeMillis()
                    if (left <= 0) break
                    s.soTimeout = left.toInt()
                    val m = try { NpuFeed.readAny(inp, out) } catch (e: java.net.SocketTimeoutException) { break } ?: break
                    seen += if (withValues && m.first) greeting(m.second) else describe(m.first, m.second)
                }
                true to ("connected; " + if (seen.isEmpty()) "nothing sent by itself in ${waitMs / 1000} s (it may wait for a request)"
                else count(seen.size, "message") + ": " + seen.distinct().joinToString(" | "))
            }
        } catch (e: Exception) {
            false to "couldn't connect (${e.javaClass.simpleName})"
        }
    }

    /** A message's form: JSON as keys and kinds, other text or binary by its length. */
    internal fun describe(text: Boolean, data: ByteArray): String {
        if (!text) return "binary, ${data.size} bytes"
        val t = data.toString(Charsets.UTF_8).trim()
        val j: Any? = runCatching { if (t.startsWith("[")) JSONArray(t) else JSONObject(t) }.getOrNull()
        return if (j == null) "text, ${t.length} characters (not JSON)" else "JSON " + shape(j, 0).take(700)
    }

    /** A channel's greeting with its values (strings at most 300 characters), ids and sessions left out. */
    internal fun greeting(data: ByteArray): String {
        val o = runCatching { JSONObject(data.toString(Charsets.UTF_8)) }.getOrNull() ?: return describe(true, data)
        val hidden = Regex("(?i)(^|_)(id|session|key|apikey|token|secret|password|passwd|auth|cookie)s?($|_)")
        val hiddenCamel = Regex("[a-z0-9](Id|Session|Key|Token|Secret|Password|Passwd|Auth|Cookie)s?($|[A-Z_])")
        fun clean(v: Any?, depth: Int = 0): Any? = when {
            depth > 6 -> "…"
            v is JSONObject -> JSONObject().also { c -> v.keys().forEach { k -> c.put(k, if (hidden.containsMatchIn(k) || hiddenCamel.containsMatchIn(k)) "…" else clean(v.opt(k), depth + 1)) } }
            v is JSONArray -> JSONArray().also { c -> for (i in 0 until minOf(v.length(), 20)) c.put(clean(v.opt(i), depth + 1)) }
            v is String -> v.take(300)
            else -> v
        }
        return "JSON with values " + clean(o).toString().take(1500)
    }

    internal fun shape(v: Any?, depth: Int): String = when {
        v == null || v == JSONObject.NULL -> "null"
        v is JSONObject -> if (depth > 4) "{…}" else v.keys().asSequence().take(20).joinToString(", ", "{", "}") { k -> "$k: ${shape(v.opt(k), depth + 1)}" }
        v is JSONArray -> if (v.length() == 0) "[]" else if (depth > 4) "[${v.length()}× …]" else "[${v.length()}× ${shape(v.opt(0), depth + 1)}]"
        v is String -> "text"
        v is Boolean -> "bool"
        v is Number -> "number"
        else -> "?"
    }
}
