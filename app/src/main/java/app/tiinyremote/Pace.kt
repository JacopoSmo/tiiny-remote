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

    /** The screen on (the phone in use). */
    fun screenOn(ctx: Context) = runCatching { pm(ctx).isInteractive }.getOrDefault(true)
}
