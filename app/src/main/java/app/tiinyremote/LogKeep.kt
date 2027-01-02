package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The log kept across restarts (Settings → Privacy and backup, on unless turned off): the newest [KEEP] entries,
 * already without keys, passwords and email addresses, encrypted with the phone's key store, written at most every
 * 5 s and once more when the app crashes. So 🔬 Analyse still has what led to a crash or a restart in the night.
 */
object LogKeep {
    const val KEEP = 3000 // 1,000 until 5.8.97
    private lateinit var app: Context
    private val writer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "log-keep").apply { isDaemon = true } }
    private val pending = AtomicBoolean(false)
    /** The kept entries are back (read on [writer], not at the start's main thread): writing before would lose them. */
    private val restored = AtomicBoolean(false)

    private fun file() = File(app.filesDir, "log.enc")
    private fun prefs() = app.getSharedPreferences("log_ui", Context.MODE_PRIVATE)
    fun on(ctx: Context) = ctx.getSharedPreferences("log_ui", Context.MODE_PRIVATE).getBoolean("keep", true)

    /** At the app's start: the kept entries come back, with a line where this start begins. */
    fun start(ctx: Context, version: String) {
        app = ctx.applicationContext
        writer.execute {
            if (!on(app)) { file().delete(); restored.set(true); return@execute }
            val kept = runCatching {
                val a = JSONArray(Crypto.decrypt(file().readText()) ?: return@runCatching emptyList<LogEntry>())
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    LogEntry(o.getLong("ms"), o.getString("type"), o.getString("text"), o.optBoolean("error"), o.getString("time"))
                }
            }.getOrDefault(emptyList())
            ApiLog.restore(kept)
            restored.set(true)
            ApiLog.add("App started ($version)" + if (kept.isNotEmpty()) "; the ${kept.size} entries below are from before." else ".", "Device", isProblem = false)
        }
    }

    /**
     * For what's written to the log at each start (the model list, the Store, the NPU's first reading): true only when
     * it differs from the last time ([hash] of what matters), so the kept log isn't filled with the same lists.
     */
    fun changed(name: String, hash: Int, prefix: String): Boolean {
        // Not kept, or not in the log any more (cleared, or rotated out): written again.
        if (!::app.isInitialized || !on(app) || ApiLog.entries.value.none { it.text.startsWith(prefix) }) return true
        val p = app.getSharedPreferences("log_once", Context.MODE_PRIVATE)
        if (p.getInt(name, 0) == hash && p.contains(name)) return false
        p.edit().putInt(name, hash).apply()
        return true
    }

    /** It's over (the Tiiny answers again): the same thing happening once more is new, and logged again. */
    fun forget(name: String) {
        if (!::app.isInitialized) return
        val p = app.getSharedPreferences("log_once", Context.MODE_PRIVATE)
        if (p.contains(name)) p.edit().remove(name).apply()
    }

    /** Something was added or cleared: written within 5 s. */
    fun changed() {
        if (!::app.isInitialized || !on(app)) return
        if (pending.compareAndSet(false, true)) writer.schedule({ pending.set(false); write() }, 5, TimeUnit.SECONDS)
    }

    /** Now, on this thread (the app is crashing). */
    fun flush() {
        if (::app.isInitialized && on(app)) write()
    }

    /** Clear (Activity): gone from the phone at once, not 5 s later. */
    fun clearNow() {
        if (::app.isInitialized) {
            forgetOnce()
            writer.execute { write() }
        }
    }

    /** What changed() remembers: gone with the log (Clear, switched off), so the lists come again. */
    private fun forgetOnce() = app.getSharedPreferences("log_once", Context.MODE_PRIVATE).edit().clear().apply()

    fun setOn(ctx: Context, keep: Boolean) {
        app = ctx.applicationContext
        prefs().edit().putBoolean("keep", keep).apply()
        if (keep) changed() else { forgetOnce(); writer.execute { file().delete() } }
    }

    @Synchronized
    private fun write() {
        if (!on(app)) { file().delete(); return }
        if (!restored.get()) return
        runCatching {
            val list = ApiLog.entries.value.take(KEEP)
            if (list.isEmpty()) { file().delete(); return }
            val a = JSONArray()
            list.forEach { e -> a.put(JSONObject().put("ms", e.ms).put("type", e.type).put("text", e.text).put("error", e.error).put("time", e.time)) }
            val tmp = File(app.filesDir, "log.enc.part")
            tmp.writeText(Crypto.encrypt(a.toString()))
            if (!tmp.renameTo(file())) tmp.delete()
        }
    }
}

/**
 * How the log speaks of what is yours (5.9.4): it can go into a report, so a file is named by its kind, never by its
 * name, and an error without the path it happened at.
 */
internal object LogWords {
    /** "a .html file"; "a file" where the name has no usual ending. */
    fun file(name: String): String = name.trim().substringAfterLast('/').substringAfterLast('.', "").lowercase()
        .takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }?.let { "a .$it file" } ?: "a file"

    /** What went wrong with a file: the kind of error, and the system's own reason ("ENOSPC (No space left on device)") where it gives one. */
    fun why(e: Throwable): String = e.javaClass.simpleName +
        (Regex("E[A-Z]{2,}\\d* \\([^)]*\\)").find(e.message.orEmpty())?.let { " " + it.value } ?: "")
}
