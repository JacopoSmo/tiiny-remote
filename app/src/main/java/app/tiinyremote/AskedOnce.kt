package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

/**
 * Three questions to the Tiiny, asked once per TiinyOS version, for parts of the app that are planned (5.8.105): can it
 * clean up its disk, which TiinyOS versions does it offer, and what does it say about Tailscale. Only read (GET);
 * nothing on the Tiiny changes. Tiiny's developer pages don't describe these requests, so what a real Tiiny answers
 * has to be seen before anything is built on them.
 *
 * Only the answer's shape goes into the log: the names of its fields and what kind of value each holds. A value is
 * shown when it is yes/no, a number, or a short word under a field that names a state or a version ([SHOWN]). Texts,
 * addresses, names and anything else stay out: TiinyOS 0.1.60 repeated the API key in its Tailscale answer, and that
 * answer also holds the Tailscale account's name.
 */
object AskedOnce {
    internal val ASKED = listOf(
        "Disk clean-up" to "/api/v1/sys/storage/cleanup/capabilities",
        "TiinyOS versions" to "/upgrade/api/v2/versions",
        "Tailscale" to "/api/v1/sys/tailscale",
    )

    /** Fields whose short values say a state or a version, never who or where. */
    internal val SHOWN = setOf(
        "current", "latest", "version", "target_version", "state", "status", "backend_state", "code", "type", "kind", "category", "channel",
    )

    private val SAFE = Regex("[A-Za-z0-9_.-]{1,24}")

    /** A field's name as a program writes one (lower case, underscores). Anything else may be a name or an address used as a key: "…". */
    private val FIELD = Regex("[a-z][a-z0-9_]{0,31}")

    /** The shape of [v]: field names and kinds of value, to [depth] levels; see the class note for what is shown. */
    internal fun shape(v: Any?, key: String = "", depth: Int = 4): String = when {
        v == null || v == JSONObject.NULL -> "none"
        v is Boolean || v is Number -> v.toString()
        v is String -> if (key.lowercase() in SHOWN && SAFE.matches(v)) "\"$v\"" else if (v.isEmpty()) "empty text" else "text"
        v is JSONObject -> if (depth <= 0) "{…}" else v.keys().asSequence().toList().sorted().take(40)
            .joinToString(", ", "{", "}") { k -> (if (FIELD.matches(k)) k else "…") + ": " + shape(v.opt(k), k, depth - 1) }
        v is JSONArray -> if (v.length() == 0) "[]" else "[" + shape(v.opt(0), key, depth - 1) + " ×${v.length()}]"
        else -> "other"
    }

    /** One log line for an answer: its HTTP code and, when it is JSON, its shape (cut at 900 characters). */
    internal fun line(what: String, path: String, code: Int, text: String): String {
        val t = text.trim()
        val said = runCatching { if (t.startsWith("[")) shape(JSONArray(t)) else if (t.startsWith("{")) shape(JSONObject(t)) else null }.getOrNull()
        return "Asked once for a planned part of the app (only read, nothing changed): $what, GET $path -> HTTP $code" +
            (if (said != null) ": " + said.take(900) else if (t.isEmpty()) "" else " (${t.length} characters, not JSON)")
    }

    /** Off the main thread, after the Tiiny said its version [os]: each question once per version. */
    fun ask(c: DeviceClient, os: String, prefs: android.content.SharedPreferences?) {
        prefs ?: return
        if (prefs.getString("asked_once", "") == os) return
        var answered = 0
        for ((what, path) in ASKED) {
            val r = runCatching { c.request("GET", path, null, 10, log = false, quiet = true) }.getOrNull() ?: continue
            if (r.code <= 0) continue
            answered++
            ApiLog.add(line(what, path, r.code, r.text), "Device")
        }
        // Kept only once all three were answered (a Tiiny out of reach is asked again at the next version check).
        if (answered == ASKED.size) prefs.edit().putString("asked_once", os).apply()
    }
}
