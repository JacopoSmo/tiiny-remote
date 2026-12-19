package app.tiinyremote

import android.content.Context

/**
 * 🔔 The heat alert: a notification when the Tiiny's hottest sensor goes above a limit (75 °C unless changed in Settings →
 * In the background). Once per crossing: again only after it was 5 °C cooler, and at most every 30 minutes. Read while
 * the app is open, and every 5 minutes with "Stay connected" on. Since 5.8.67 one of the three 🔔 Alerts ([Alerts]):
 * when the NAS agent tells them, the phone only notes the reading (for "hot now" before a long job) and stays quiet.
 */
object HeatAlert {
    const val DEFAULT = 75

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("heat", Context.MODE_PRIVATE)
    fun on(ctx: Context) = prefs(ctx).getBoolean("on", true)
    fun limit(ctx: Context) = prefs(ctx).getInt("limit", DEFAULT)
    fun set(ctx: Context, on: Boolean, limit: Int) {
        prefs(ctx).edit().putBoolean("on", on).putInt("limit", limit.coerceIn(50, 100)).apply()
    }

    @Volatile private var armed = true
    @Volatile private var saidAt = 0L
    /** The last reading and its time (for "hot now" before a long job; state, so Create's line follows it). */
    val last = kotlinx.coroutines.flow.MutableStateFlow(Double.NaN to 0L)

    /** Hotter than the limit in a reading of the last 5 minutes. */
    fun hot(ctx: Context, reading: Pair<Double, Long> = last.value): Double? =
        reading.first.takeIf { on(ctx) && !it.isNaN() && System.currentTimeMillis() - reading.second < 300_000 && it > limit(ctx) }

    fun check(ctx: Context, hottest: Double?) {
        if (hottest == null || hottest.isNaN()) return
        last.value = hottest to System.currentTimeMillis()
        if (!on(ctx)) return
        val lim = limit(ctx)
        if (hottest <= lim - 5) armed = true
        if (hottest > lim && armed && System.currentTimeMillis() - saidAt > 30 * 60_000L) {
            armed = false
            saidAt = System.currentTimeMillis()
            if (Alerts.agentTells(ctx)) return // the NAS agent tells it by ntfy: not twice
            val t = "%.0f".format(java.util.Locale.ROOT, hottest)
            ApiLog.add("Heat alert: the Tiiny is at $t °C (alert above $lim °C).", "Device", isProblem = true)
            Notifier.alert(ctx, Notifier.HEAT_ID, "The Tiiny is at $t °C", "Above your $lim °C limit: an NPU fault gets likelier. Let it cool before a long job, or unload a model.")
        }
    }
}
