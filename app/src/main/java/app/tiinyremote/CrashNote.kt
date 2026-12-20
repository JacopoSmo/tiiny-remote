package app.tiinyremote

import android.content.Context
import java.io.File

/**
 * When the app crashes, the reason is written to a file before Android closes it; at the next start it goes into the
 * log ("[App] Tiiny Remote crashed last time…"), so a shared log says what happened. Redacted like every log line.
 */
object CrashNote {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")

    @Volatile private var installed = false

    /** Once per process (the Application and the activity both call it; a second handler would wrap the first). */
    @Synchronized
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val frames = generateSequence(e) { it.cause }.take(3).joinToString("\ncaused by ") { t ->
                    t.javaClass.name + ": " + (t.message ?: "") + "\n" +
                        t.stackTrace.take(12).joinToString("\n") { "  at $it" }
                }
                file(app).writeText("$version · ${thread.name}\n$frames")
                runCatching { ApiLog.add("The app crashed: ${e.javaClass.simpleName}: ${e.message ?: ""}", "Device", isProblem = true); LogKeep.flush() }
                // When, by the same clock as the start's own note (a file's time can be rounded to the second).
                app.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putLong("crashed", System.currentTimeMillis()).commit()
            }
            before?.uncaughtException(thread, e)
        }
    }

    /**
     * A crash within two minutes of the previous start (the app stops each time it opens): its text, to show instead of
     * starting the app again into the same crash. Null otherwise.
     */
    fun startLoop(ctx: Context): String? {
        val f = file(ctx)
        if (!f.exists()) return androidExit(ctx)
        val p = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE)
        val crashed = p.getLong("crashed", 0L)
        val started = p.getLong("started", 0L)
        // A crash in the last 10 minutes, at most 2 minutes after a start (or before any start was noted).
        val recent = System.currentTimeMillis() - crashed in 0..600_000L
        val atStart = started == 0L || crashed - started in -5_000L..120_000L
        return if (recent && atStart) runCatching { ApiLog.redact(f.readText()) }.getOrNull() else null
    }

    /**
     * What Android itself noted about the app's last end (Android 11 on), when it was a crash in the last 10 minutes:
     * also a crash our own note can't catch (in native code, or before it was set up). Shown once.
     */
    private fun androidExit(ctx: Context): String? = runCatching {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        val am = ctx.getSystemService(android.app.ActivityManager::class.java) ?: return null
        val e = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 1).firstOrNull() ?: return null
        val p = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE)
        if (e.timestamp == p.getLong("shown_exit", 0L)) return null
        // Only an end soon after the last noted start (a crash at start): not one from normal use, nor one already
        // shown by the app's own note (report() marks it).
        val started = p.getLong("started", 0L)
        if (started != 0L && e.timestamp - started !in 0..120_000L) return null
        val crash = e.reason == android.app.ApplicationExitInfo.REASON_CRASH || e.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE ||
            e.reason == android.app.ApplicationExitInfo.REASON_ANR || e.reason == android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
        if (!crash || System.currentTimeMillis() - e.timestamp > 600_000L) return null
        p.edit().putLong("shown_exit", e.timestamp).commit()
        val trace = runCatching { e.traceInputStream?.bufferedReader()?.use { it.readText().take(6000) } }.getOrNull().orEmpty()
        ApiLog.redact("Android: reason ${e.reason} (${e.description ?: "no description"}), status ${e.status}\n$trace")
    }.getOrNull()

    /** When this start began (a crash soon after it counts as a crash at start). */
    fun started(ctx: Context) = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putLong("started", System.currentTimeMillis()).commit()

    /** Puts the last crash, if any, into the log once. */
    fun report(ctx: Context) {
        val f = file(ctx)
        if (!f.exists()) return
        val text = runCatching { f.readText() }.getOrNull()
        f.delete()
        // Android's record of the same end isn't shown again afterwards.
        if (android.os.Build.VERSION.SDK_INT >= 30) runCatching {
            ctx.getSystemService(android.app.ActivityManager::class.java)?.getHistoricalProcessExitReasons(ctx.packageName, 0, 1)?.firstOrNull()
                ?.let { ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putLong("shown_exit", it.timestamp).apply() }
        }
        if (!text.isNullOrBlank()) ApiLog.add("Tiiny Remote crashed last time (please send this log):\n" + ApiLog.redact(text).take(4000), "Device")
    }
}
