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
    const val KEEP = 500
    private lateinit var app: Context
    private val writer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "log-keep").apply { isDaemon = true } }
    private val pending = AtomicBoolean(false)

    private fun file() = File(app.filesDir, "log.enc")
    private fun prefs() = app.getSharedPreferences("log_ui", Context.MODE_PRIVATE)
    fun on(ctx: Context) = ctx.getSharedPreferences("log_ui", Context.MODE_PRIVATE).getBoolean("keep", true)

    /** At the app's start: the kept entries come back, with a line where this start begins. */
    fun start(ctx: Context, version: String) {
        app = ctx.applicationContext
        if (!on(app)) { file().delete(); return }
        val kept = runCatching {
            val a = JSONArray(Crypto.decrypt(file().readText()) ?: return@runCatching emptyList<LogEntry>())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                LogEntry(o.getLong("ms"), o.getString("type"), o.getString("text"), o.optBoolean("error"), o.getString("time"))
            }
        }.getOrDefault(emptyList())
        ApiLog.restore(kept)
        ApiLog.add("App started ($version); the ${kept.size} entries below are from before.", "Device", isProblem = false)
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

    fun setOn(ctx: Context, keep: Boolean) {
        app = ctx.applicationContext
        prefs().edit().putBoolean("keep", keep).apply()
        if (keep) changed() else writer.execute { file().delete() }
    }

    @Synchronized
    private fun write() {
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
