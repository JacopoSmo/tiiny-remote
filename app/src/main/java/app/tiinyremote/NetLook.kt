package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

/**
 * How the Tiiny describes its own network (5.8.44): a look only, for the log. Kept are the form of the answer, home
 * addresses, interface names and plain state words; every other text (a Wi-Fi's name, hardware addresses) shows as
 * "text". It is there to learn whether the Tiiny's second address can be filled in by itself.
 */
object NetLook {
    private val home = Regex("""^(10(\.\d{1,3}){3}|192\.168(\.\d{1,3}){2}|172\.(1[6-9]|2\d|3[01])(\.\d{1,3}){2})(/\d{1,2})?$""")
    private val iface = Regex("""^(wlan|wl|eth|en|usb|lo|docker|br|tailscale|p2p)[\w-]{0,12}$""")
    private val words = setOf(
        "wifi", "ethernet", "wired", "wireless", "lan", "wlan", "connected", "disconnected", "up", "down", "unknown",
        "unmanaged", "bridge", "loopback", "tun", "dhcp", "static", "manual", "auto",
    )

    fun form(text: String): String {
        val t = text.trim()
        val v: Any = runCatching { if (t.startsWith("[")) JSONArray(t) else JSONObject(t) }.getOrNull() ?: return "not JSON (${t.length} characters)"
        return show(v, 0).take(1500)
    }

    /** The home addresses in the answer, in its order, each once (without a /24 at the end). */
    fun addresses(text: String): List<String> {
        val out = LinkedHashSet<String>()
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> v.keys().forEach { walk(v.opt(it)) }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
                is String -> if (home.matches(v.trim())) out += v.trim().substringBefore('/')
            }
        }
        val t = text.trim()
        walk(runCatching { if (t.startsWith("[")) JSONArray(t) else JSONObject(t) }.getOrNull())
        return out.toList()
    }

    private fun show(v: Any?, depth: Int): String = when {
        v == null || v == JSONObject.NULL -> "null"
        depth > 5 -> "…"
        v is JSONObject -> v.keys().asSequence().take(24).joinToString(", ", "{", "}") { k -> "$k: ${show(v.opt(k), depth + 1)}" }
        v is JSONArray -> (0 until minOf(v.length(), 8)).joinToString(", ", "[", if (v.length() > 8) ", …]" else "]") { show(v.opt(it), depth + 1) }
        v is String -> v.trim().let { s -> if (home.matches(s) || iface.matches(s) || s.lowercase() in words) "\"$s\"" else "text" }
        v is Boolean -> v.toString()
        v is Number -> "number"
        else -> "?"
    }
}
