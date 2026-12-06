package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * A look at the Tiiny's other WebSockets (TiinyOS 0.1.61), once per app version: whether each one connects, and the
 * form of what it sends by itself in its first seconds, to build on them (running models, speech). Only the form goes
 * into the log (keys, kinds, lengths: never a value), and nothing is sent to them, so nothing is loaded or spoken.
 */
object WsProbe {
    private val TARGETS = listOf(
        Triple("running models", "/services/model/api/v1/models/running/ws", "/api/v1/models/running/ws"),
        Triple("speech", "/services/tts/v1/synthesize/ws", null),
        Triple("model check", "/services/model/v1/model/check/ws", null),
    )

    /** Runs the look once per app version and Tiiny (in the background; the log has the outcome). */
    fun once(ctx: Context, base: String, key: String) {
        if (!base.startsWith("http://")) return
        val prefs = ctx.getSharedPreferences("ws_probe", Context.MODE_PRIVATE)
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val mark = "$version|$base"
        if (prefs.getString("done", "") == mark) return
        prefs.edit().putString("done", mark).apply()
        Thread({
            val lines = TARGETS.map { (name, path, alt) ->
                val first = probe(base, key, path)
                if (alt != null && first.startsWith("refused (HTTP 404")) "$name: $path $first; $alt ${probe(base, key, alt)}"
                else "$name: $path $first"
            }
            ApiLog.add("WebSocket look (form only, no values):\n" + lines.joinToString("\n"), "Device")
        }, "ws-probe").apply { isDaemon = true; start() }
    }

    /** One WebSocket: connects, then notes the form of up to 3 messages that come within 8 s. */
    internal fun probe(base: String, key: String, path: String, waitMs: Int = 8_000): String {
        return try {
            val u = URI(base)
            val host = u.host ?: return "no address"
            val port = if (u.port > 0) u.port else 80
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 5_000)
                val out = s.getOutputStream()
                val inp = BufferedInputStream(s.getInputStream())
                try {
                    NpuFeed.handshake(out, inp, host, port, key, path)
                } catch (e: NpuFeed.FeedRefused) {
                    return "refused (${e.message?.removePrefix("the Tiiny answered ")})"
                }
                val until = System.currentTimeMillis() + waitMs
                val seen = ArrayList<String>()
                while (seen.size < 3) {
                    val left = until - System.currentTimeMillis()
                    if (left <= 0) break
                    s.soTimeout = left.toInt()
                    val m = try { NpuFeed.readAny(inp, out) } catch (e: java.net.SocketTimeoutException) { break } ?: break
                    seen += describe(m.first, m.second)
                }
                "connected; " + if (seen.isEmpty()) "nothing sent by itself in ${waitMs / 1000} s (it may wait for a request)"
                else "${seen.size} message(s): " + seen.distinct().joinToString(" | ")
            }
        } catch (e: Exception) {
            "couldn't connect (${e.javaClass.simpleName})"
        }
    }

    /** A message's form: JSON as keys and kinds, other text or binary by its length. */
    internal fun describe(text: Boolean, data: ByteArray): String {
        if (!text) return "binary, ${data.size} bytes"
        val t = data.toString(Charsets.UTF_8).trim()
        val j: Any? = runCatching { if (t.startsWith("[")) JSONArray(t) else JSONObject(t) }.getOrNull()
        return if (j == null) "text, ${t.length} characters (not JSON)" else "JSON " + shape(j, 0).take(700)
    }

    internal fun shape(v: Any?, depth: Int): String = when {
        v == null || v == JSONObject.NULL -> "null"
        v is JSONObject -> if (depth > 4) "{…}" else v.keys().asSequence().take(20).joinToString(", ", "{", "}") { k -> "$k: ${shape(v.opt(k), depth + 1)}" }
        v is JSONArray -> if (v.length() == 0) "[]" else "[${v.length()}× ${shape(v.opt(0), depth + 1)}]"
        v is String -> "text"
        v is Boolean -> "bool"
        v is Number -> "number"
        else -> "?"
    }
}
