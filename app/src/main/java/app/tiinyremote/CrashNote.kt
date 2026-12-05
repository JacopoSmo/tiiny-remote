package app.tiinyremote

import android.content.Context
import java.io.File

/**
 * When the app crashes, the reason is written to a file before Android closes it; at the next start it goes into the
 * log ("[App] Tiiny Remote crashed last time…"), so a shared log says what happened. Redacted like every log line.
 */
object CrashNote {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")

    fun install(ctx: Context) {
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
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 120_000L) return null
        val started = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).getLong("started", 0L)
        return if (f.lastModified() - started in 0..60_000L) runCatching { f.readText() }.getOrNull() else null
    }

    /** When this start began (a crash soon after it counts as a crash at start). */
    fun started(ctx: Context) = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putLong("started", System.currentTimeMillis()).commit()

    /** Puts the last crash, if any, into the log once. */
    fun report(ctx: Context) {
        val f = file(ctx)
        if (!f.exists()) return
        val text = runCatching { f.readText() }.getOrNull()
        f.delete()
        if (!text.isNullOrBlank()) ApiLog.add("Tiiny Remote crashed last time (please send this log):\n" + ApiLog.redact(text).take(4000), "App")
    }
}
