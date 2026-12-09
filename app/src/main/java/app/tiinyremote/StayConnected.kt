package app.tiinyremote

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Stay connected's fallback (5.8.22): every 15 minutes Android's own job scheduler wakes the app, even when it had
 * ended it. The check then runs as with the app open: the status, the widgets, and unlocking a locked Tiiny (only at
 * home or through WireGuard, as always).
 */
object StayConnected {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("stay_connected", Context.MODE_PRIVATE)

    /** ⏻ Close the app: no check starts it again until it's opened (5.8.22). */
    fun quit(ctx: Context) {
        prefs(ctx).edit().putBoolean("quit", true).commit()
        WorkManager.getInstance(ctx.applicationContext).cancelUniqueWork("stay-connected")
    }

    /** Opened by you: the checks may run again. */
    fun opened(ctx: Context) {
        if (prefs(ctx).getBoolean("quit", false)) prefs(ctx).edit().putBoolean("quit", false).apply()
        schedule(ctx)
    }

    /** Closed with ⏻ and not opened since. */
    fun quitted(ctx: Context) = prefs(ctx).getBoolean("quit", false)

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (Store(ctx).load().stayConnected && !quitted(ctx)) wm.enqueueUniquePeriodicWork(
            "stay-connected", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StayConnectedWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        ) else wm.cancelUniqueWork("stay-connected")
    }
}

class StayConnectedWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? TiinyApp ?: return Result.success()
        if (!Store(app).load().stayConnected || StayConnected.quitted(app)) return Result.success()
        withContext(Dispatchers.Main) { app.main().backgroundCheck("Android's 15-minute check") }
        return Result.success()
    }
}
