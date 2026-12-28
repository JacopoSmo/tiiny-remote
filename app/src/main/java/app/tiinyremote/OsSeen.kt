package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Which TiinyOS service version the Tiiny had, and when it was seen (5.8.103): kept across starts. Before, only
 * Settings → About read it and the next start forgot it, so the tests' statistics said "?" (24 Dec 2026).
 */
object OsSeen {
    private val asking = java.util.concurrent.atomic.AtomicBoolean(false)
    /** The Tiiny said [os] at [ms]. */
    data class Seen(val ms: Long, val os: String)

    /** Everything seen, oldest first; statistics fill in the version of results kept without one when it changes. */
    val seen = MutableStateFlow<List<Seen>>(emptyList())

    /** The version seen last; null: never seen. */
    val now: String? get() = seen.value.lastOrNull()?.os

    private const val KEEP = 60
    private const val EVERY_MS = 6 * 3_600_000L
    private const val AGAIN_MS = 10 * 60_000L
    @Volatile private var app: Context? = null
    @Volatile private var nextAsk = 0L

    private fun prefs() = app?.getSharedPreferences("tiiny_os", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        app = ctx.applicationContext
        seen.value = runCatching {
            val a = JSONArray(prefs()?.getString("seen", "[]") ?: "[]")
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Seen(it.optLong("ms"), it.optString("os")) }.filter { it.ms > 0 && it.os.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    /** [list] in order of time; of a run with the same version only its first and last sighting stay. */
    internal fun tidy(list: List<Seen>): List<Seen> {
        val l = list.sortedBy { it.ms }
        return l.filterIndexed { i, s -> i == 0 || i == l.lastIndex || l[i - 1].os != s.os || l[i + 1].os != s.os }.takeLast(KEEP)
    }

    /** The version at [ms]: known when the sightings before and after it say the same; else blank. */
    internal fun at(ms: Long, list: List<Seen> = seen.value): String {
        val before = list.lastOrNull { it.ms <= ms } ?: return ""
        val after = list.firstOrNull { it.ms >= ms } ?: return ""
        return if (before.os == after.os) before.os else ""
    }

    /** The version a result brought from the NAS had: the agent's own word (2.9.41), else as seen here, else today's. */
    fun of(res: JSONObject, at: Long): String = if (res.has("os")) res.optString("os") else at(at).ifBlank { now.orEmpty() }

    /** The version line of a System test in the log ("✓ TiinyOS service: 0.1.64"); not "0.1.60 or newer". */
    private val LINE = Regex("(?m)^\\S+ TiinyOS service: (\\d+(?:\\.\\d+)+)(?=;|$)")

    internal fun fromLog(entries: List<LogEntry>): List<Seen> = entries.filter { it.type == "Test" && it.text.startsWith("System test (") }
        .mapNotNull { e -> LINE.find(e.text)?.let { Seen(e.ms, it.groupValues[1]) } }

    /** The Tiiny said its version is [os]. The System tests still in the log count as sightings too. */
    fun learn(os: String, ms: Long = System.currentTimeMillis()) {
        if (os.isBlank()) return
        synchronized(this) {
            val l = tidy((seen.value + fromLog(ApiLog.entries.value) + Seen(ms, os)).distinct())
            prefs()?.edit()?.putString("seen", JSONArray(l.map { JSONObject().put("ms", it.ms).put("os", it.os) }).toString())?.apply()
            seen.value = l
        }
    }

    /** The version in the upgrade service's answer (data.versions.current); null: not there. */
    fun versionIn(o: JSONObject): String? = o.optJSONObject("data")?.optJSONObject("versions")?.optString("current")?.takeIf { it.isNotBlank() && it != "null" }

    /** Is it time to ask? At the start, after the Tiiny was locked (a restart), and every six hours. */
    fun due(now: Long = System.currentTimeMillis()): Boolean = now >= nextAsk

    /** The Tiiny restarted (an update may be the reason): asked again as soon as it answers. */
    fun askAgain() { nextAsk = 0L }

    /** Asks the Tiiny (off the main thread). Without an answer it is asked again in ten minutes. */
    fun ask(c: DeviceClient) {
        nextAsk = System.currentTimeMillis() + AGAIN_MS
        val r = c.request("GET", "/upgrade/api/v2/device", null, 10, log = false)
        val os = if (r.ok) versionIn(r.json()) else null
        if (os != null) {
            learn(os); nextAsk = System.currentTimeMillis() + EVERY_MS
            // On a thread of its own (5.8.107): the upload trial asks a chat model, and the status round that calls
            // this (temperatures, the NPU's state) waited for it. One round of questions at a time.
            if (asking.compareAndSet(false, true)) kotlin.concurrent.thread(name = "asked-once", isDaemon = true) {
                try { runCatching { AskedOnce.ask(c, os, prefs()) }; runCatching { OsUpdate.daily(c, os) } } finally { asking.set(false) }
            }
        }
    }
}
