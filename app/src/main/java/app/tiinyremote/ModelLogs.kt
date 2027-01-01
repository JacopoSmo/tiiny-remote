package app.tiinyremote

import android.content.Context
import org.json.JSONObject
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The Tiiny's own model logs (5.8.73), read as Tiiny's developer pages describe them (dev.tiiny.ai, Model logs; read
 * 19 Dec 2026): each start of a model is a session, kept 7 days, with a status and, once ended, a `stop_reason`
 * (explicit_stop, explicit_unload, scheduler_eviction, startup_failed). Read-only, with the API key.
 *
 * Two uses: after a load the Tiiny dropped, the session's stop reason and last lines go to the app's log (so 🔬 Analyse
 * and a shared log have them); and twice a day at most, the sessions of the last 7 days that failed to start or were
 * pushed out are listed there. The Tiiny masks request content and generated text in these logs itself.
 *
 * Not yet seen on a Tiiny: the lines of a real drop. What comes back is written as it is.
 */
object ModelLogs {
    private const val BASE = "/api/v1/model-logs"
    private const val REVIEW_EVERY_MS = 12 * 3600_000L
    private val said: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var reviewTried = 0L
    /** The route didn't answer (503 logging off or busy, 404 an older service): not asked again for an hour. */
    @Volatile private var offUntil = 0L

    private fun s(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)

    /** "2026-12-14T09:43:21.330043+00:00" as "14 Dec 10:43:21" in [zone]; as it came when it can't be read. */
    fun time(iso: String, zone: ZoneId = ZoneId.systemDefault()): String = runCatching {
        OffsetDateTime.parse(iso).atZoneSameInstant(zone).format(DateTimeFormatter.ofPattern("d MMM HH:mm:ss", Locale.UK))
    }.getOrDefault(iso)

    /** A stop reason in plain words; one the pages don't name, as it came. */
    fun stopWords(reason: String): String = when (reason) {
        "explicit_stop" -> "stopped on request"
        "explicit_unload" -> "unloaded on request"
        "scheduler_eviction" -> "pushed out to make room for another load"
        "startup_failed" -> "failed to start"
        else -> reason
    }

    /** The plain conclusion when a load was pushed out (5.8.100): the cause is the other load, not the model. */
    fun evicted(reason: String, name: String): String =
        if (reason == "scheduler_eviction") " So nothing is wrong with $name: another model was loading at the same time and the Tiiny made room for it." else ""

    /** A session that didn't end by an ordinary stop or unload: it failed to start or was pushed out. */
    fun unusual(o: JSONObject) = s(o, "status") == "failed" || s(o, "stop_reason") in setOf("scheduler_eviction", "startup_failed")

    /** One session in a line: the model, when it started and ended, its status and why it stopped. */
    fun sessionLine(o: JSONObject, zone: ZoneId = ZoneId.systemDefault()): String {
        val ended = s(o, "ended_at")
        val reason = s(o, "stop_reason")
        return s(o, "model_id").substringAfterLast('/') + ": started " + time(s(o, "created_at"), zone) +
            (if (ended.isNotBlank()) ", ended " + time(ended, zone) else ", still running") +
            " (status " + s(o, "status").ifBlank { "?" } + (if (reason.isNotBlank()) "; " + stopWords(reason) else "") + ")"
    }

    /** One log line of a session, short: the time, where it is from, its event and message. */
    fun entryLine(o: JSONObject, zone: ZoneId = ZoneId.systemDefault()): String {
        val event = s(o, "event")
        val details = o.optJSONObject("details")?.toString().orEmpty()
        return time(s(o, "ts"), zone).substringAfter(' ').substringAfter(' ') + " " + s(o, "source") + "/" + s(o, "level") +
            (if (event.isNotBlank()) " $event" else "") + ": " + s(o, "message").take(240) + (if (details.length > 2) " " + details.take(240) else "")
    }

    /**
     * Of a model's newest sessions (newest first): the one to write to the log now. The session of this very load,
     * by the Tiiny's own id for it ([startup], the load stream's "startup_session_id"; the same id stood in the model
     * log on 19 Dec 2026); without an id, the newest session alone. Only once ended, failed to start or pushed out,
     * and [fresh]. (5.8.74 took the newest three: after an app restart a 49-minute-old session was written again.)
     */
    fun toSay(newest: List<JSONObject>, startup: String, fresh: (String) -> Boolean): List<JSONObject> =
        (if (startup.isNotBlank()) newest.filter { s(it, "startup_session_id") == startup } else newest.take(1))
            .filter { s(it, "ended_at").isNotBlank() && unusual(it) && s(it, "session_id").isNotBlank() && fresh(s(it, "session_id")) }

    private fun get(c: DeviceClient, path: String): JSONObject? {
        if (System.currentTimeMillis() < offUntil) return null
        val r = c.request("GET", BASE + path, null, 15, log = false)
        if (r.ok) return r.json()
        if (r.code == 503 || r.code == 404) {
            offUntil = System.currentTimeMillis() + 3600_000
            ApiLog.add("The Tiiny's model log didn't answer (HTTP ${r.code}: " + (if (r.code == 503) "model logging is off on this Tiiny, or its log is busy" else "this TiinyOS service doesn't have it") + "); asked again in an hour at the earliest.", "Models", isProblem = false)
        } else ApiLog.add("GET $BASE$path -> HTTP ${r.code}: ${r.error().take(200)}", "Models", isProblem = true)
        return null
    }

    private const val PAGE = 200
    /** How many sessions the look covered: one page of [PAGE], which may not be all the Tiiny keeps. */
    fun shown(n: Int) = if (n >= PAGE) "the newest $PAGE model sessions looked at" else count(n, "model session")

    private fun items(o: JSONObject?): List<JSONObject> = o?.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    /**
     * After the Tiiny dropped the load of [id]: its newest session's line and last log lines go to the app's log,
     * once per session. In the background; a few seconds later, so the Tiiny has closed the session.
     */
    fun afterDrop(c: DeviceClient, id: String, startup: String = "") {
        Thread({
            runCatching {
                Thread.sleep(4000)
                // Only a session that has ended, and each once (5.8.74). On 19 Dec the next try of the same model was
                // already running when the app looked: it wrote that one ("still running") and then took it for
                // said, so the second drop got no lines. Up to three looks, 4 s apart, while the newest still runs.
                for (look in 1..3) {
                    val newest = items(get(c, "/sessions?model_id=" + URLEncoder.encode(id, "UTF-8") + "&session_type=model&limit=5"))
                    val due = toSay(newest, startup) { it !in said }
                    for (o in due.reversed()) {
                        val sid = s(o, "session_id")
                        if (!said.add(sid)) continue
                        val lines = items(get(c, "/sessions/" + URLEncoder.encode(sid, "UTF-8") + "/entries?order=desc&limit=12")).reversed().map { entryLine(it) }
                        ApiLog.add("The Tiiny's model log, " + sessionLine(o) + "." + evicted(s(o, "stop_reason"), id.substringAfterLast('/')) +
                            (if (lines.isEmpty()) " No lines came with it." else " Its last ${count(lines.size, "line")}:\n" + lines.joinToString("\n")), "Models", isProblem = true)
                    }
                    if (due.isNotEmpty() || newest.none { s(it, "ended_at").isBlank() }) break
                    Thread.sleep(4000)
                }
            }.onFailure { ApiLog.add("The Tiiny's model log for ${id.substringAfterLast('/')} couldn't be read: ${it.message}", "Models", isProblem = false) }
        }, "model-log").apply { isDaemon = true }.start()
    }

    /**
     * Twice a day at most: the model sessions the Tiiny still keeps (7 days) that failed to start or were pushed
     * out, listed in the app's log. One request, in the background.
     */
    fun review(ctx: Context, base: String, key: String) {
        val now = System.currentTimeMillis()
        if (now - reviewTried < 600_000) return
        reviewTried = now
        val prefs = ctx.getSharedPreferences("model_logs", Context.MODE_PRIVATE)
        if (prefs.getString("base", "") == base && now - prefs.getLong("reviewed", 0L) < REVIEW_EVERY_MS) return
        Thread({
            runCatching {
                val all = items(get(DeviceClient(base, key), "/sessions?session_type=model&limit=$PAGE"))
                if (all.isEmpty() && System.currentTimeMillis() < offUntil) return@runCatching
                prefs.edit().putString("base", base).putLong("reviewed", System.currentTimeMillis()).apply()
                val bad = all.filter { unusual(it) }
                bad.forEach { said.add(s(it, "session_id")) }
                if (bad.isEmpty()) ApiLog.add("The Tiiny's model log (it keeps 7 days; ${shown(all.size)}): none that failed to start or was pushed out.", "Models", isProblem = false)
                else ApiLog.add("The Tiiny's model log (it keeps 7 days; ${shown(all.size)}): ${bad.size} that failed to start or were pushed out" +
                    (if (bad.size > 40) " (the newest 40)" else "") + ":\n" + bad.take(40).joinToString("\n") { sessionLine(it) }, "Models", isProblem = false)
            }.onFailure { ApiLog.add("The Tiiny's model log couldn't be read: ${it.message}", "Models", isProblem = false) }
        }, "model-log-review").apply { isDaemon = true }.start()
    }
}
