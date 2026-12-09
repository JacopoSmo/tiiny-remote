package app.tiinyremote

import android.content.Context
import android.os.PowerManager

/**
 * How often the app checks the Tiiny, by what the phone is doing: on battery saver less often, with the screen off
 * hardly at all, after a while without reaching the Tiiny more slowly (each check costs battery and data).
 */
object Pace {
    private fun pm(ctx: Context) = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager

    /** Battery saver on. */
    fun saver(ctx: Context) = runCatching { pm(ctx).isPowerSaveMode }.getOrDefault(false)

    @Volatile private var app: Context? = null
    fun init(ctx: Context) { app = ctx.applicationContext }

    /** Battery saver on, where no context is at hand (live feeds, 5.8.21). */
    fun saverNow(): Boolean = app?.let { saver(it) } ?: false

    /** Charging: battery saver doesn't hold back what can wait (tests by themselves). */
    fun charging(ctx: Context): Boolean = runCatching {
        (ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager).isCharging
    }.getOrDefault(false)

    /** The screen on (the phone in use). */
    fun screenOn(ctx: Context) = runCatching { pm(ctx).isInteractive }.getOrDefault(true)
}
