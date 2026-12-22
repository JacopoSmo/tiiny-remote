package app.tiinyremote

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loading a model by the Tiiny's streaming route, `POST /api/v1/models/{id}/launch/stream`, read as Tiiny's developer
 * pages describe it (dev.tiiny.ai, Models & Inference → Load a model; read 19 Dec 2026):
 *
 *  - It always answers HTTP 200; the outcome is in the events: "init", then "progress", and "done" at the end.
 *    Success is `done.success`.
 *  - Refused or cancelled: an "error" event, then "done" with success false. The reason is in `result.code` (before
 *    loading starts) and `result.status` (404 not on the device, 400 not downloaded, 409 being deleted or cancelled,
 *    507 not enough NPU memory even after unloading other models).
 *  - Cancelled by an unload or pushed out by another model: "done" with success false, interrupted true and a
 *    `reason` (startup_interrupted, explicit_unload, scheduler_eviction); no "error" event.
 *  - Failed to start: "error" with `startup_error`, then "done" with success false.
 *  - Only success, interrupted, reason and result count: other startup fields can be from an earlier attempt.
 *  - Closing the stream doesn't cancel the load.
 *
 * 5.8.72 read it from six successful loads alone and took the first event for "accepted": a refused load was silent.
 * A Tiiny without the route (HTTP 404 or 405), or one not reached before its first event, is loaded by the plain route.
 */
object LoadStream {
    /** One event of the stream; [raw] is its JSON as sent. */
    class Event(val name: String, val raw: String, val o: JSONObject?) {
        private fun s(key: String) = o?.takeIf { !it.isNull(key) }?.optString(key).orEmpty()
        val status get() = s("status")
        /** null when the event doesn't say. */
        val success: Boolean? get() = o?.takeIf { it.has("success") && !it.isNull("success") }?.optBoolean("success")
        val interrupted get() = o?.optBoolean("interrupted", false) ?: false
        val reason get() = s("reason")
        val startupError get() = s("startup_error")
        val result: JSONObject? get() = o?.optJSONObject("result")
    }

    fun event(name: String, data: String) = Event(name, data, runCatching { JSONObject(data) }.getOrNull())

    private val KNOWN = setOf("init", "progress", "done", "error", "heartbeat")

    /** Why a load was cancelled or pushed out, from `done.reason`, in plain words; an unknown word as it came. */
    fun interruptedWords(reason: String): String = when (reason) {
        "scheduler_eviction" -> "another load pushed it out: when NPU memory is short, the Tiiny unloads a model that is still loading first"
        "explicit_unload" -> "it was unloaded while it was loading"
        "startup_interrupted" -> "its start was interrupted"
        "" -> "the load was interrupted"
        else -> "the load was interrupted ($reason)"
    }

    const val FAILED_START = "it failed to start"
    private const val NO_MEMORY = "Failed to load model from memory"

    /**
     * A failed start in a line (5.8.74). The Tiiny's `startup_error` is long container text (seen 19 Dec 2026, three
     * failed starts of d3-lite); the whole of it is in the log with the event. Its telling line, when there:
     * "Failed to load model from memory". Else its first clause.
     */
    fun startupWords(error: String): String =
        if (NO_MEMORY in error) "$FAILED_START: the Tiiny couldn't load it into NPU memory (\"$NO_MEMORY\")"
        else "$FAILED_START: " + error.substringBefore("; container log").substringBefore(" | ").trim().take(160)

    /**
     * Why a load was refused or failed, from an "error" event: `startup_error` when the start failed, else
     * `result.status` / `result.code` in plain words with what the Tiiny adds (the shares for 507), else its message.
     */
    fun errorWords(e: Event): String {
        if (e.startupError.isNotBlank()) return startupWords(e.startupError)
        val r = e.result
        val inner = r?.optJSONObject("error")
        fun pick(key: String) = listOf(r, inner, e.o).firstNotNullOfOrNull { o -> o?.takeIf { it.has(key) && !it.isNull(key) }?.opt(key)?.toString()?.takeIf { it.isNotBlank() } }
        val status = pick("status")?.toDoubleOrNull()?.toInt()
        val code = pick("code").orEmpty()
        val shares = listOf(r, inner, e.o).firstOrNull { it?.has("npu_required") == true }?.let { o ->
            // The Tiiny's own three figures as they come: their unit isn't in its pages.
            " (the Tiiny's figures: needed ${o.opt("npu_required")}, available ${o.opt("npu_available")}, total ${o.opt("npu_total")})"
        }.orEmpty()
        return when {
            status == 507 || code == "INSUFFICIENT_STORAGE" -> "not enough NPU memory, even after unloading other models$shares"
            status == 404 -> "the model is not on the Tiiny"
            status == 400 -> "the model is not downloaded"
            status == 409 -> "the model is being deleted, an earlier cleanup failed, or the load was cancelled"
            else -> (pick("message") ?: code.ifBlank { null } ?: status?.let { "code $it" } ?: "the Tiiny gave no reason").take(300)
        }
    }

    /** How a load ended on the stream. [success] null: the stream broke before "done". [words]: why it failed, "" unknown. */
    class End(val at: Long, val success: Boolean?, val words: String, val startup: String = "")

    private val ends = ConcurrentHashMap<String, End>()
    private val saidFull = AtomicBoolean(false)
    /** 404 or 405: this Tiiny's service has no such route; the plain one for an hour, then asked again (5.8.76: it
     *  stayed off until the app restarted, also after an update of the Tiiny brought the route). */
    @Volatile private var missingUntil = 0L

    /**
     * Why the load of [id] failed, in words, when its stream said so in the last 10 minutes; null when it worked,
     * is still going on, or the stream broke without a word. The next load of the same model starts afresh.
     */
    /** The Tiiny's own id of the load of [id] that the stream last ended for ("startup_session_id"); "" unknown. */
    fun startupOf(id: String): String = ends[id]?.takeIf { System.currentTimeMillis() - it.at < 600_000 }?.startup.orEmpty()

    /** When a start of [id] last failed (a failed start, not a refusal or a push-out), by this phone's clock; null: none, or it has loaded since. */
    fun failedStartAt(id: String): Long? = ends[id]?.takeIf { it.success == false && it.words.startsWith(FAILED_START) }?.at

    /** The failed start of [id] is dealt with (something changed since): [failedStartAt] no longer holds it. */
    fun forgetFailedStart(id: String) { ends.remove(id) }

    /** The start of [id] failed for lack of NPU memory (the Tiiny's "Failed to load model from memory"), by the stream. */
    fun shortOfMemory(id: String): Boolean = ends[id]?.let { it.success == false && NO_MEMORY in it.words } == true

    fun reason(id: String): String? = ends[id]?.takeIf { System.currentTimeMillis() - it.at < 600_000 && it.success == false && it.words.isNotBlank() }?.words

    /** How a start went: [streamed] false = load by the plain route; [refused] the Tiiny's reason when it said no at once. */
    class Start(val streamed: Boolean, val refused: String? = null)

    /** What the events so far say about the start: true loading has begun, false refused (see [why]), null not yet. */
    internal class Opening {
        var why = ""
        private var lastError: Event? = null
        fun take(e: Event): Boolean? = when (e.name) {
            "progress" -> true
            "error" -> { lastError = e; null }
            "done" -> if (e.success == false) { why = if (e.interrupted) interruptedWords(e.reason) else lastError?.let { errorWords(it) } ?: errorWords(e); false } else true
            else -> null
        }
    }

    /**
     * Starts the load. Returns once loading has begun (the first "progress"), the Tiiny has refused ("done" with
     * success false before any progress), or 120 s have passed; the rest of the stream is read in the background.
     * Throws only when the Tiiny wasn't reached before any event: the caller then uses the plain route.
     */
    /** The models whose load stream is open right now (5.8.86): loads this app started, not the NAS's or TiinyOS's. */
    private val open = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** The models a request for [model] starts beside while they still load, said once per pair (5.8.86). */
    private val besideSaid = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Said in the log when a request makes [model] work while another model still loads (5.8.86): both run at once
     * and slower (Tiiny support, 21 Dec), and on 21 Dec an image began beside DaisyRose-27B-Turbo's load unsaid.
     */
    fun noteBeside(model: String) {
        if (model.isBlank()) return
        val others = (open - model).sorted()
        if (others.isEmpty()) return
        if (!besideSaid.add(model + "|" + others.joinToString(","))) return
        ApiLog.add(besideWords(model, others), "Models")
    }

    internal fun besideWords(model: String, others: List<String>): String =
        "${model.substringAfterLast('/')} starts working beside ${others.joinToString(" and ") { it.substringAfterLast('/') }}, " +
            "which ${if (others.size > 1) "are" else "is"} still loading: both are slower until the load is done"

    fun start(from: DeviceClient, id: String): Start {
        if (System.currentTimeMillis() < missingUntil) return Start(false)
        // A connection of its own: "Cancel now" breaks off a job's requests, and this one should run to its end.
        val c = from.apart()
        ends.remove(id)
        val name = id.substringAfterLast('/')
        val path = "/api/v1/models/${c.quote(id)}/launch/stream"
        val decided = CountDownLatch(1)
        val opening = Opening()
        var began: Boolean? = null
        var broke: Exception? = null
        var events = 0
        val t0 = System.currentTimeMillis()
        open += id
        besideSaid.removeAll { it.contains(id) }
        Thread({
            var event = "message"
            val data = StringBuilder()
            var lastError: Event? = null
            var done: Event? = null
            var last: Event? = null
            fun take() {
                if (data.isEmpty()) return
                val e = event(event, data.toString())
                data.setLength(0)
                event = "message"
                events++
                last = e
                if (e.name == "error") lastError = e
                if (e.name == "done") done = e
                when {
                    // Everything the app can't place, every error, and a "done" that isn't a success: in full.
                    e.name !in KNOWN || e.name == "error" || e.name == "done" && e.success == false ->
                        ApiLog.add("Load stream, $name: event \"${e.name}\" in full: ${e.raw}", "Models", isProblem = true)
                    // The first load's first and last event after each start of the app, so the fields are on record.
                    events == 1 && !saidFull.get() || e.name == "done" && saidFull.compareAndSet(false, true) ->
                        ApiLog.add("Load stream, $name: event \"${e.name}\" in full (once per start of the app): ${e.raw}", "Models", isProblem = false)
                }
                if (began == null) opening.take(e)?.let { began = it; decided.countDown() }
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
                if (r.code == 404 || r.code == 405) missingUntil = System.currentTimeMillis() + 3_600_000L
            } catch (e: Exception) {
                broke = e
            } finally {
                open -= id
            }
            val secs = (System.currentTimeMillis() - t0) / 1000
            if (events > 0) {
                val d = done
                // Judged by done.success, as the pages say; a "done" without it (an older service) by its status.
                val ok = d?.let { it.success ?: (it.status == "running" || it.status == "using") }
                val words = when {
                    d == null || ok == true -> ""
                    d.interrupted -> interruptedWords(d.reason)
                    else -> lastError?.let { errorWords(it) } ?: errorWords(d)
                }
                val startup = (d ?: last)?.o?.takeIf { !it.isNull("startup_session_id") }?.optString("startup_session_id").orEmpty()
                ends[id] = End(System.currentTimeMillis(), ok, words, startup)
                TiinyApi.invalidate()
                when (ok) {
                    true -> {
                        ApiLog.add("Load stream, $name: loaded in $secs s ($events events).", "Models", isProblem = false)
                        Timings.loaded(id, secs.toDouble()) // kept (5.8.89): until now the log's line was all there was
                    }
                    false -> {
                        ApiLog.add("Load stream, $name: not loaded after $secs s: $words.", "Models", isProblem = true)
                        // What the Tiiny's own model log says (5.8.73); not for an unload someone asked for.
                        if (d?.reason != "explicit_unload") ModelLogs.afterDrop(c, id, startup)
                    }
                    null -> ApiLog.add("Load stream, $name: the stream ended after $secs s without \"done\"" + (broke?.let { " (the connection broke: ${it.message})" } ?: "") +
                        "; whether the model loads shows in the model list. Its last event in full: ${last?.raw}", "Models", isProblem = true)
                }
            }
            decided.countDown()
        }, "load-stream").apply { isDaemon = true }.start()
        // The plain route answers within 120 s too.
        if (!decided.await(120, TimeUnit.SECONDS)) return Start(events > 0)
        if (events == 0) {
            broke?.let { throw it }
            return Start(false)
        }
        ApiLog.add("POST $path -> HTTP 200 (streaming)", "Models", isProblem = false)
        return if (began == false) Start(true, opening.why.ifBlank { "the Tiiny refused the load" }) else Start(true)
    }
}
