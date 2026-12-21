package app.tiinyremote

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * 🩺 Nightly System test (Settings → In the background, off unless turned on): once a day from 3:00, while the app
 * runs, or (5.8.21) in the background once the phone is online again: a phone in flight mode overnight runs it in the
 * morning. The NAS agent checks its side at 03:40 (agent 2.9.5) and its result is part of it. A notice only when
 * something fails; tapping it opens 🔬 Analyse with the night's log.
 */
object NightCheck {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("night_check", Context.MODE_PRIVATE)
    /** The nightly run's report, for an app that is open meanwhile: Test → System test shows it at once (it was only read at the next start). */
    val done = kotlinx.coroutines.flow.MutableStateFlow<SystemReport?>(null)
    fun on(ctx: Context) = prefs(ctx).getBoolean("on", false)
    fun set(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
        schedule(ctx)
        // The NAS's own 03:40 check follows the switch at once (5.8.28: only with the next other change to its settings).
        val app = ctx.applicationContext
        AppScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { NasAgent.push(app) } }
    }

    /** Now's the time: on, from 3:00 until noon (a phone offline at night catches up in the morning), not run today. */
    fun due(ctx: Context): Boolean {
        if (!on(ctx)) return false
        val now = java.time.LocalDateTime.now()
        if (now.hour !in 3..11) return false
        return prefs(ctx).getString("day", "") != now.toLocalDate().toString()
    }

    fun ran(ctx: Context) = prefs(ctx).edit().putString("day", java.time.LocalDate.now().toString()).apply()

    /**
     * Can the phone reach home at all right now: the Tiiny or the NAS agent takes a connection (5.8.28)? With neither
     * (asleep without network, away without the VPN) the test isn't run: it listed 13 ✗ that all meant "no connection".
     * Nothing set up to reach: true (the test then says what's missing). Blocking.
     */
    fun reachesHome(ctx: Context, s: AppSettings): Boolean {
        fun takes(address: String, standard: Int): Boolean? {
            val u = runCatching { java.net.URL(TiinyApi.normalize(address)) }.getOrNull() ?: return null
            if (u.host.isNullOrBlank()) return null
            // Over the Wi-Fi itself where the address is reached so (5.8.85: tried the usual way only).
            return runCatching { java.net.Socket().use { Direct.bind(it, u.host); it.connect(java.net.InetSocketAddress(u.host, if (u.port > 0) u.port else standard), 4_000) }; true }.getOrDefault(false)
        }
        // The Tiiny's second address counts too (5.8.85: only the first was tried, so a phone that reaches the Tiiny by
        // the second one had its nightly test "not run").
        val tiiny = if (s.tiinyConfigured) reachedByAny(listOfNotNull(takes(s.tiinyUrl, 80), s.tiinyUrlAlt.takeIf { it.isNotBlank() }?.let { takes(it, 80) })) else null
        if (tiiny == true) return true
        val nas = AutoStore(ctx).connectors().takeIf { it.nasReady }?.let { takes(it.nasUrl, 8765) }
        return nas ?: tiiny ?: true
    }

    /**
     * No connection now: not counted as the day's run (it's tried again until noon), and written down once a day as
     * one line, "not run", instead of a list of failures.
     */
    fun notRun(ctx: Context): SystemReport? {
        val today = java.time.LocalDate.now().toString()
        if (prefs(ctx).getString("no_connection_day", "") == today) return null
        prefs(ctx).edit().putString("no_connection_day", today).apply()
        return SystemReport(listOf(SysCheck("System test each night", "skip", "not run: no connection to the Tiiny or the NAS (the phone asleep without network, or away without the VPN); tried again until noon")), System.currentTimeMillis())
    }

    fun report(ctx: Context, r: SystemReport) {
        // A newer app version (⬆) isn't a fault: no notification every night for it. A newer TiinyOS is still said, as before.
        val bad = r.checks.filter { it.state == "fail" || it.state == "new" && it.name == "TiinyOS service" }
        if (bad.isEmpty()) return
        // Locked after a restart is the cause, not a fault: said as such (5.8.23).
        val lockedOnly = bad.size == 1 && bad[0].name == "Tiiny (address, API key)" && "locked after a restart" in bad[0].reason
        Notifier.nightCheck(ctx, if (lockedOnly) "Tiiny locked after a restart" else "System test each night: ${bad.size} problem${if (bad.size == 1) "" else "s"}",
            bad.joinToString("\n") { it.line() }, r.at)
    }

    /** The background part: every hour while there's a network; it runs the check only when it's due. */
    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (on(ctx)) wm.enqueueUniquePeriodicWork(
            "night-check", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NightCheckWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        ) else wm.cancelUniqueWork("night-check")
    }
}

/** The System test in the background, when it's due and the app's screen hasn't run it (5.8.21). */
class NightCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as android.app.Application
        if (!NightCheck.due(app)) return Result.success()
        if (!kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { NightCheck.reachesHome(app, Store(app).load()) }) {
            NightCheck.notRun(app)?.let { r -> ApiLog.add(r.text(), "Test", isProblem = false) }
            return Result.success()
        }
        NightCheck.ran(app)
        val at = System.currentTimeMillis()
        val out = ArrayList<SysCheck>()
        try {
            systemChecks(app, Store(app).load(), null, nightly = true) { c -> out.removeAll { it.name == c.name }; out += c }
        } catch (e: Exception) {
            out += SysCheck("System test each night", "fail", (e.message ?: e.javaClass.simpleName).take(160))
        }
        val r = SystemReport(out.toList(), at)
        app.getSharedPreferences("tiiny_remote_studio", Context.MODE_PRIVATE).edit().putString("system_last", r.json()).apply()
        NightCheck.done.value = r
        ApiLog.add(r.text(), "Test", isProblem = out.any { it.state == "fail" })
        logListsOnceADay(app, Store(app).load())
        NightCheck.report(app, r)
        return Result.success()
    }
}

/** Of the answers of several addresses (true reached, false not): reached by any; none asked: null. */
internal fun reachedByAny(answers: List<Boolean>): Boolean? = if (answers.isEmpty()) null else answers.any { it }
