package app.tiinyremote

import org.json.JSONObject

/**
 * The Tiiny's own log lines for a chat request that failed (5.8.94; its developer pages, read 22 Dec 2026). Each chat
 * request carries an id of the app's ("x-tiiny-trace-id"); the Tiiny's model service keeps its lines under it and
 * gives them back at /services/model/log/get_log?logId=…. Only chat requests are kept that way.
 *
 * Those lines "may contain content from your requests" (Tiiny's words). So: only after a failure, only lines of the
 * level warning or worse, at most [MOST], each cut to [CUT] characters; written to the app's log under [MARK], never
 * as a problem of their own, and left out of anything that goes to a public place (the 🐞 Bug reporter's GitHub
 * issue).
 */
object TraceLog {
    const val MARK = "The Tiiny's own log for this request"
    const val MOST = 8
    const val CUT = 200
    private val LEVELS = setOf("warning", "warn", "error", "critical", "fatal")

    private val seq = java.util.concurrent.atomic.AtomicLong()
    /** The id of the chat request this thread sent last. */
    private val last = ThreadLocal<String?>()

    /** A new id for a chat request of this thread: letters, digits, "-" only (the Tiiny takes 1 to 128 such characters). */
    fun next(): String? = ("tr-" + java.lang.Long.toString(System.currentTimeMillis(), 36) + "-" + seq.incrementAndGet()).also { last.set(it) }

    /** The lines to keep out of the Tiiny's answer: level warning or worse, newest first as they come, cut and counted. */
    internal fun pick(answer: JSONObject?): List<String> {
        val a = answer?.optJSONArray("log_data") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { it.optString("level").lowercase() in LEVELS && it.optString("message").isNotBlank() }
            .map { o -> (o.optString("level").lowercase() + ": " + o.optString("message").replace(Regex("\\s+"), " ").trim()).take(CUT) }
            .distinct().take(MOST)
    }

    /**
     * After a failed chat request of this thread ([why]: what the app said): the Tiiny's warning and error lines for it
     * into the log. Quiet when the Tiiny has none, or doesn't know the route (an older TiinyOS). Never throws.
     */
    fun after(c: DeviceClient, why: String?) {
        val id = last.get() ?: return
        last.set(null) // once per request
        // A request the Tiiny turned away before any model saw it has no lines there: not asked for.
        if (why != null && Regex("is not loaded|not found|unauthorized|missing_token", RegexOption.IGNORE_CASE).containsMatchIn(why)) return
        try {
            val r = c.request("GET", "/services/model/log/get_log?logId=$id&limit=200", null, 15, log = false, quiet = true)
            val lines = if (r.ok) pick(r.json()) else emptyList()
            if (lines.isNotEmpty()) ApiLog.add("$MARK ($id; warnings and errors only, each cut to $CUT characters; not sent with a public report):\n" + lines.joinToString("\n"), "Chat", isProblem = false)
        } catch (e: Exception) {
            // no lines, no line
        }
    }
}
