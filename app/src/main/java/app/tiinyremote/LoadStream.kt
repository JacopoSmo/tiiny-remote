package app.tiinyremote

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loading a model by the Tiiny's streaming route (5.8.72), `POST /api/v1/models/{id}/launch/stream`: the Tiiny reports
 * as it loads (events "init", "progress", "done"; each a JSON with "status", "progress", "startup_stage",
 * "startup_message", "startup_error" and more; seen in six loads on 19 Dec 2026). The plain route only says "start
 * loading", and when the Tiiny then drops the model the app could only say "without giving a reason". Here the
 * reason is kept for that message, and everything that isn't ordinary progress goes to the log in full. Not seen
 * yet: what a dropped load sends. A Tiiny that refuses the route is loaded by the plain one, as before.
 */
object LoadStream {
    /** One event of the stream; [raw] is its JSON as sent. */
    class Event(val name: String, val raw: String, val status: String, val error: String, val stage: String, val message: String)

    private val ORDINARY_NAMES = setOf("init", "progress", "done")
    private val ORDINARY_STATUS = setOf("", "dispatching", "loading", "running")

    fun event(name: String, data: String): Event {
        val o = runCatching { JSONObject(data) }.getOrNull()
        fun s(key: String) = o?.takeIf { !it.isNull(key) }?.optString(key).orEmpty()
        return Event(name, data, s("status"), s("startup_error").ifBlank { s("error") }, s("startup_stage"), s("startup_message").ifBlank { s("message") })
    }

    /** Progress as seen so far: a known event, a known status, no error. Anything else is written out in full. */
    fun ordinary(e: Event): Boolean = e.name in ORDINARY_NAMES && e.status in ORDINARY_STATUS && e.error.isBlank()

    /** Why a load failed, in the Tiiny's words: its error, else its message at that moment; "" when it said neither. */
    fun reasonOf(e: Event): String = e.error.ifBlank { if (ordinary(e)) "" else e.message }.trim().take(300)

    /** How a load ended on the stream: [status] the Tiiny's last word; [reason] what it gave for a failure. */
    class End(val at: Long, val status: String, val reason: String)

    private val ends = ConcurrentHashMap<String, End>()
    private val saidFull = AtomicBoolean(false)
    /** 404 or 405 once: this TiinyOS has no such route; the plain one from then on (until the app restarts). */
    @Volatile private var missing = false

    /**
     * The Tiiny's own reason for a load of [id] whose stream ended in the last 10 minutes without the model running;
     * null when it gave none, or the load worked. The next load of the same model starts afresh.
     */
    fun reason(id: String): String? = ends[id]?.takeIf { System.currentTimeMillis() - it.at < 600_000 && it.reason.isNotBlank() && it.status != "running" }?.reason

    /** How a start went: [accepted] the Tiiny took the load (events came); else its [code] and [text], or route unknown. */
    class Start(val accepted: Boolean, val code: Int = 0, val text: String = "")

    /**
     * Starts the load and returns once the Tiiny has taken it (its first event) or refused; the rest of the stream
     * is read in the background to its end. Throws only before any event came (not reached): the caller then loads
     * by the plain route, which says why in the words the app knows.
     */
    fun start(from: DeviceClient, id: String): Start {
        // Its own connection: "Cancel now" breaks off a job's requests, and whether a broken stream also ends the
        // load on the Tiiny isn't known.
        val c = from.apart()
        if (missing) return Start(false, 404, "no streaming route")
        ends.remove(id)
        val name = id.substringAfterLast('/')
        val path = "/api/v1/models/${c.quote(id)}/launch/stream"
        val first = CountDownLatch(1)
        var refused: Start? = null
        var broke: Exception? = null
        var events = 0
        val t0 = System.currentTimeMillis()
        Thread({
            var event = "message"
            val data = StringBuilder()
            var last: Event? = null
            var done = false
            var reason = ""
            fun take() {
                if (data.isEmpty()) return
                val e = event(event, data.toString())
                data.setLength(0)
                event = "message"
                events++
                last = e
                if (e.name == "done") done = true
                reasonOf(e).takeIf { it.isNotBlank() }?.let { reason = it }
                // The whole of an event the app hasn't seen the like of; and of the first load's first and last
                // event after each start of the app, so the fields are on record.
                if (!ordinary(e)) ApiLog.add("Load stream, $name: event \"${e.name}\" in full: ${e.raw}", "Models", isProblem = true)
                else if ((events == 1 || e.name == "done") && (events == 1 && !saidFull.get() || e.name == "done" && saidFull.compareAndSet(false, true))) {
                    ApiLog.add("Load stream, $name: event \"${e.name}\" in full (once per start of the app): ${e.raw}", "Models", isProblem = false)
                }
                first.countDown()
            }
            try {
                val r = c.look(path, JSONObject().put("model_id", id), 420, { false }) { line ->
                    when {
                        line.isEmpty() -> take()
                        line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> { if (data.isNotEmpty()) data.append('\n'); data.append(line.removePrefix("data:").trimStart()) }
                    }
                }
                take()
                if (r.code !in 200..299) {
                    if (r.code == 404 || r.code == 405) missing = true
                    refused = Start(false, r.code, r.error)
                }
            } catch (e: Exception) {
                broke = e
            }
            val secs = (System.currentTimeMillis() - t0) / 1000
            if (events > 0) {
                val l = last
                ends[id] = End(System.currentTimeMillis(), l?.status.orEmpty(), reason)
                TiinyApi.invalidate()
                when {
                    done && l?.status == "running" -> ApiLog.add("Load stream, $name: loaded in $secs s ($events events).", "Models", isProblem = false)
                    else -> ApiLog.add("Load stream, $name: ended after $secs s without the model running" + (if (done) "" else " and without \"done\"") +
                        (broke?.let { " (the connection broke: ${it.message})" } ?: "") + (if (reason.isBlank()) "; the Tiiny gave no reason" else "; the Tiiny says: $reason") +
                        ". Its last event in full: ${l?.raw}", "Models", isProblem = true)
                }
            }
            first.countDown()
        }, "load-stream").apply { isDaemon = true }.start()
        // The plain route answers within 120 s too.
        if (!first.await(120, TimeUnit.SECONDS)) return Start(true)
        if (events == 0) {
            broke?.let { throw it }
            return refused ?: Start(false, 0, "the stream ended before any event")
        }
        ApiLog.add("POST $path -> HTTP 200 (streaming)", "Models", isProblem = false)
        return Start(true)
    }
}
