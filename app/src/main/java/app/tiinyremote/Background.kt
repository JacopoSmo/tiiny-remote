package app.tiinyremote

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the app working while it's in the background (Settings → "Keep working in the background"): while a tool job,
 * a chat answer, the speed test or a model download is going on, a foreground service with a quiet notification keeps
 * Android from stopping the app. It ends by itself when nothing is left to do.
 */
object Background {
    /** The app is on screen (set by MainActivity): then "done" notifications aren't needed. */
    @Volatile
    var visible = false

    private val reasons = LinkedHashMap<String, String>()

    /** The reason key for Settings → "Stay connected in the background". */
    const val CONNECTED = "connected"
    private var running = false

    /** What one part of the app is doing (`label`), or that it's done (null). */
    fun set(ctx: Context, key: String, label: String?) {
        val now = synchronized(this) {
            if (label == null) reasons.remove(key) else reasons[key] = label
            current()
        }
        if (now == lastApplied) return // nothing changed (the download check repeats every few seconds)
        apply(ctx.applicationContext, now)
    }

    /** The service ended (stopped, or Android ended it): the next job starts it again. */
    @Synchronized
    fun serviceGone() {
        running = false
        lastApplied = UNSET // the same label again must start it anew
    }

    /** Closing the app (sidebar ⏻): every reason dropped and the service stopped, its notification with it. */
    fun stopAll(ctx: Context) {
        synchronized(this) { reasons.clear() }
        apply(ctx.applicationContext, null)
        try {
            ctx.applicationContext.stopService(Intent(ctx.applicationContext, WorkService::class.java))
        } catch (e: Exception) {
        }
        androidx.core.app.NotificationManagerCompat.from(ctx).cancel(Notifier.WORK_ID)
    }

    /** Stay connected is among the reasons: Android should start the notice again if it ends it (5.8.22). */
    fun connected() = synchronized(this) { CONNECTED in reasons }

    /** After the setting changed: start or stop the service to match. */
    fun refresh(ctx: Context) = apply(ctx.applicationContext, synchronized(this) { current() })

    private fun current(): String? =
        reasons.values.firstOrNull()?.let { if (reasons.size > 1) "$it (and ${reasons.size - 1} more)" else it }

    @Volatile
    private var lastApplied: String? = null

    /** The last start was refused (logged once until one works). */
    private var refused = false

    /** No label applied yet (differs from every label and from null). */
    private const val UNSET = "\u0000unset"

    @Synchronized
    private fun apply(app: Context, label: String?) {
        lastApplied = label
        // Jobs keep the service only with "Keep working" on; "Stay connected" is its own choice.
        val keep = Store(app).load().keepRunning || synchronized(this) { CONNECTED in reasons }
        val intent = Intent(app, WorkService::class.java)
        if (label != null && keep) {
            if (!running) {
                try {
                    ContextCompat.startForegroundService(app, intent.putExtra("label", label))
                    running = true
                    refused = false
                } catch (e: Exception) {
                    lastApplied = UNSET // tried again with the next call, not only once the label changes
                    // Android refuses to start it while the app is in the background: the work goes on regardless.
                    // 5.8.25: said plainly, and not as a problem (it read like a fault, with Android's own wording).
                    if (!refused) ApiLog.add("Android didn't let the app show its background notice just now (the app was started " +
                        "in the background). Nothing is lost: the work goes on, and Stay connected checks every 15 minutes; " +
                        "opening the app brings the notice back.", "Device", isProblem = false)
                    refused = true
                }
            } else {
                Notifier.updateWork(app, label)
            }
        } else if (running) {
            running = false
            try {
                // Through the service itself, so it has called startForeground before it stops (else Android crashes it).
                app.startService(intent.setAction(WorkService.STOP))
            } catch (e: Exception) {
                app.stopService(intent)
            }
        }
    }
}

/** The foreground service behind Background: a notification saying what's going on, nothing else. */
class WorkService : Service() {
    companion object {
        const val STOP = "app.tiinyremote.STOP"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // No intent: Android started the notice again after ending it (Stay connected asks it to, 5.8.22). The app's
        // checks start with the app itself (TiinyApp), which sets the notice's text again.
        val restarted = intent == null
        if (restarted) ApiLog.add("Stay connected: Android started the background notice again after ending it", "Device")
        val n = Notifier.work(this, intent?.getStringExtra("label") ?: "Connected · checking the Tiiny…")
        // Android 14+: "special use" (staying connected to your own device) has no daily time limit; dataSync before.
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifier.WORK_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(Notifier.WORK_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(Notifier.WORK_ID, n)
            }
        } catch (e: Exception) {
            // Android may refuse a restarted one from the background (Android 12 on): the 15-minute check goes on.
            ApiLog.add(if (restarted) "Stay connected: Android didn't let the background notice start again (${e.javaClass.simpleName}); the 15-minute check goes on"
                else "The background notice couldn't start (${e.javaClass.simpleName}); the work goes on while Android lets it", "Device")
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == STOP) {
            // Only if no start came after this stop (work that began right after other work ended keeps the service).
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
            return START_NOT_STICKY
        }
        if (restarted && (!Store(this).load().stayConnected || StayConnected.quitted(this))) { stopSelf(); return START_NOT_STICKY }
        if (restarted) runCatching { (application as TiinyApp).main() }
        // With Stay connected, Android is asked to start it again if it ends it to save memory (it ended the whole
        // app before: 9 Dec, the Tiiny was unlocked only once the app was opened again).
        return if (Background.connected() || (restarted && Store(this).load().stayConnected)) START_STICKY else START_NOT_STICKY
    }

    /** Android 15 allows this kind of service 6 hours a day; when they're used up it must stop at once. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ApiLog.add("Android ended background work (its daily limit for it is used up); the app keeps working while open")
        stopSelf()
    }

    override fun onDestroy() {
        if (Background.connected()) ApiLog.add("Stay connected: the background notice ended (Android stopped it); Android starts it again when it can, and the 15-minute check goes on", "Device")
        Background.serviceGone()
        super.onDestroy()
    }
}

/** Notifications: the quiet "working" one, and "done" ones (Settings → "Notify when a job is done"). */
object Notifier {
    const val WORK_ID = 1
    private const val WORK = "work"
    private const val DONE = "done"
    private const val HEAT = "heat"
    // "Done" notices count on from the clock (5.8.84): from 100 at every start of the app, a new one took a number an
    // earlier one still on screen had, and replaced it.
    private val ids = AtomicInteger(doneStart(System.currentTimeMillis()))

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(WORK, "Working in the background", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(DONE, "Finished jobs", NotificationManager.IMPORTANCE_DEFAULT))
        // "Heat alerts" before 5.8.67; the same channel (your sound and importance for it stay), now for all three.
        nm.createNotificationChannel(NotificationChannel(HEAT, "Alerts", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx,
        0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun allowed(ctx: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun work(ctx: Context, label: String): Notification {
        channels(ctx)
        return NotificationCompat.Builder(ctx, WORK)
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle(AppUpdate.appName(ctx) + if (label.startsWith("Connected")) "" else " is working")
            .setContentText(label)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .build()
    }

    fun updateWork(ctx: Context, label: String) {
        if (allowed(ctx)) ctx.getSystemService(NotificationManager::class.java).notify(WORK_ID, work(ctx, label))
    }

    /** "Tiiny Remote x.y.z is out": from the daily update check (Settings), whatever the "done" setting says. */
    fun update(ctx: Context, version: String) {
        val app = ctx.applicationContext
        if (!allowed(app)) return
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val n = NotificationCompat.Builder(app, "updates")
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle("${AppUpdate.appName(app)} $version is out")
            .setContentText("Open Settings in the app and tap Update app.")
            .setAutoCancel(true)
            .setContentIntent(openApp(app))
            .build()
        app.getSystemService(NotificationManager::class.java).notify(UPDATE_ID, n)
    }

    private const val UPDATE_ID = 2

    /** "TiinyOS x is offered" (5.8.131): once per version, with Tiiny's notes when there are any; opens the app. */
    fun osUpdate(ctx: Context, o: OsUpdate.Offer) {
        val app = ctx.applicationContext
        if (!allowed(app)) return
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("tiinyos", "TiinyOS updates", NotificationManager.IMPORTANCE_DEFAULT))
        val text = OsUpdate.WHERE + (if (o.notes.isEmpty()) "" else "\n\n" + o.notes)
        val n = NotificationCompat.Builder(app, "tiinyos")
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle("TiinyOS ${o.version} is offered")
            .setContentText(OsUpdate.WHERE)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(app))
            .build()
        app.getSystemService(NotificationManager::class.java).notify(OS_UPDATE_ID, n)
    }

    private const val OS_UPDATE_ID = 7506

    /** A step of the TiinyOS update that waits for you, or failed (5.9.7); in the place of the offer's notice. */
    fun osStep(ctx: Context, title: String, text: String) {
        val app = ctx.applicationContext
        if (!allowed(app)) return
        val nm = app.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("tiinyos", "TiinyOS updates", NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(OS_UPDATE_ID, NotificationCompat.Builder(app, "tiinyos")
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(app))
            .build())
    }

    /** An automation's result (or failure): always, on its own channel, private on the lock screen; opens Automate. */
    fun automation(ctx: Context, run: AutoRun) {
        val app = ctx.applicationContext
        if (!allowed(app)) return
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("automations", "Automate", NotificationManager.IMPORTANCE_DEFAULT))
        val title = if (run.ok) run.name else "${run.name} didn't work"
        // Plain text: links as their words, list stars as bullets, no Markdown signs.
        val text = run.text.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1").replace(Regex("(?m)^\\s*[*-]\\s+"), "• ")
            .replace(Regex("[#*_`>]"), "").trim().take(1500)
        val open = PendingIntent.getActivity(
            app,
            3,
            Intent(app, MainActivity::class.java).putExtra(MainActivity.OPEN, "automations")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, "automations")
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(app, "automations").setSmallIcon(R.drawable.ic_stat_tiiny)
                    .setContentTitle("${AppUpdate.appName(app)}: an automation finished").build(),
            )
            .build()
        // Its own number per run: each run starts the app afresh, and a counter from 100 made the evening's result
        // replace the morning's.
        app.getSystemService(NotificationManager::class.java).notify(0x4000_0000 or (run.id.hashCode() and 0x3FFF_FFFF), n)
    }

    /** 🔔 An alert (heat above its mark, the NPU's load above or below its own): also while the app is open. One notification per kind ([id]). */
    fun alert(ctx: Context, id: Int, title: String, text: String) {
        val app = ctx.applicationContext
        if (!allowed(app)) return
        channels(app)
        val n = NotificationCompat.Builder(app, HEAT)
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(app))
            .build()
        app.getSystemService(NotificationManager::class.java).notify(id, n)
    }
    const val HEAT_ID = 7501
    const val SYSTEM_TEST_ID = 7504

    /** 🩺 The nightly System test found problems: tapping opens 🔬 Analyse with the night's log. */
    fun nightCheck(ctx: Context, title: String, text: String, at: Long) {
        val app = ctx.applicationContext
        if (!allowed(app)) return
        channels(app)
        val n = NotificationCompat.Builder(app, DONE)
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + "\nTap: 🔬 Analyse"))
            .setAutoCancel(true)
            .setContentIntent(QuickAccess.pending(app, "analyse@$at", 40))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        // A number of its own (5.8.84): it shared 7502 with the "NPU above" alert, so each replaced the other.
        app.getSystemService(NotificationManager::class.java).notify(SYSTEM_TEST_ID, n)
    }

    /** "Done" notice, when that's turned on and the app isn't on screen (you'd see it there anyway). */
    fun done(ctx: Context, title: String, text: String) {
        val app = ctx.applicationContext
        if (Background.visible || !Store(app).load().notifyDone || !allowed(app)) return
        channels(app)
        val n = NotificationCompat.Builder(app, DONE)
            .setSmallIcon(R.drawable.ic_stat_tiiny)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(app))
            // On the lock screen only "Tiiny Remote: done": the text (a chat answer, for one) shows once unlocked.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(app, DONE)
                    .setSmallIcon(R.drawable.ic_stat_tiiny)
                    .setContentTitle(AppUpdate.appName(app))
                    .setContentText("A job is done")
                    .build(),
            )
            .build()
        app.getSystemService(NotificationManager::class.java).notify(ids.incrementAndGet(), n)
    }
}


/** Work that outlives a screen (a backup): the app's own scope, on the main thread like a screen's. */
object AppScope : kotlinx.coroutines.CoroutineScope {
    override val coroutineContext = kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main
}


/** Written beside it first, then swapped in: an app or phone stopped mid-write can't leave a broken file behind. */
internal fun atomicWrite(f: java.io.File, text: String) {
    val tmp = java.io.File(f.parentFile, f.name + ".tmp")
    // On the storage before the swap: a power cut right after can't leave an empty file behind.
    java.io.FileOutputStream(tmp).use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.fd.sync() }
    if (!tmp.renameTo(f)) {
        f.delete()
        if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
    }
}

/** Where the "done" notices' numbers start for an app started at [now]: above every fixed number, and different from start to start. */
internal fun doneStart(now: Long): Int = 100_000 + (now / 1000 % 1_000_000_000L).toInt()
