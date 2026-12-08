package app.tiinyremote

import android.content.Context

/**
 * 🩺 Nightly System test (Settings → In the background, off unless turned on): once a night between 3 and 5,
 * while the app runs (with Stay connected on it does in the background). A notice only when something fails; tapping
 * it opens 🔬 Analyse with the night's log.
 */
object NightCheck {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("night_check", Context.MODE_PRIVATE)
    fun on(ctx: Context) = prefs(ctx).getBoolean("on", false)
    fun set(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("on", on).apply()

    /** Now's the time: on, between 3:00 and 5:00, and not run yet today. */
    fun due(ctx: Context): Boolean {
        if (!on(ctx)) return false
        val now = java.time.LocalDateTime.now()
        if (now.hour !in 3..4) return false
        return prefs(ctx).getString("day", "") != now.toLocalDate().toString()
    }

    fun ran(ctx: Context) = prefs(ctx).edit().putString("day", java.time.LocalDate.now().toString()).apply()

    fun report(ctx: Context, r: SystemReport) {
        // A newer app version shows as ✗ in the test, but isn't a fault: no notification every night for it.
        val bad = r.checks.filter { it.state == "fail" && it.name != "App updates" }
        if (bad.isEmpty()) return
        Notifier.nightCheck(ctx, "Night check: ${bad.size} problem${if (bad.size == 1) "" else "s"}", bad.joinToString("\n") { it.line() }, r.at)
    }
}
