package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * The rule for the two NPU alerts (5.8.67, NAS agent 2.9.20). The NAS agent has the same one (npu_alert_step in
 * parts/alerts.py) and its tests the same cases: keep the two alike.
 *
 * Above: the load has been over its mark for the set time without a break. It is told at the first such reading at
 * which the work isn't the app's or the NAS agent's own, and ends when the load is back at or under the mark.
 * Below: the load has been under its mark for the set time after it was at or over it, so an idle Tiiny says
 * nothing. It is told once per quiet spell, and not when the work that ended was own.
 */
object AlertMath {
    /** What is kept between readings. */
    class State {
        var hiSince: Long? = null
        var hiOn = false
        var loSince: Long? = null
        var wasBusy = false
        var busyOwn = false
    }

    enum class What { ABOVE_START, ABOVE_END, BELOW }

    data class Event(val what: What, val since: Long, val util: Double)

    /** One reading: [now] and [forMs] in milliseconds, [util] in percent; a mark that is null is off. */
    fun step(st: State, now: Long, util: Double, own: Boolean, above: Int?, below: Int?, forMs: Long): List<Event> {
        val out = ArrayList<Event>()
        if (above != null && util > above) {
            val since = st.hiSince ?: now.also { st.hiSince = it }
            if (!st.hiOn && now - since >= forMs && !own) {
                st.hiOn = true
                out += Event(What.ABOVE_START, since, util)
            }
        } else {
            if (st.hiOn) out += Event(What.ABOVE_END, st.hiSince ?: now, util)
            st.hiSince = null
            st.hiOn = false
        }
        if (below != null && util < below) {
            val since = st.loSince ?: now.also { st.loSince = it }
            if (st.wasBusy && now - since >= forMs) {
                st.wasBusy = false
                if (!st.busyOwn) out += Event(What.BELOW, since, util)
            }
        } else {
            st.loSince = null
            if (below != null) {
                st.wasBusy = true
                st.busyOwn = own
            }
        }
        return out
    }
}

/**
 * 🔔 Alerts (Settings → In the background): heat above a mark, and the NPU's load above or below a mark for a set
 * time. One switch for all three (the heat alert's, as before 5.8.67).
 *
 * Who watches: the NAS agent, when it is set up with ntfy and is 2.9.20 or newer. It reads also with the app closed
 * and tells by ntfy, and the phone then stays quiet, so nothing is told twice. Otherwise this phone: heat while the
 * app is open and every 5 minutes with Stay connected, the NPU's load only while the app is open.
 */
object Alerts {
    /** [above] and [below] in percent, null = off; [forS] seconds; [own]: also for the app's and the NAS agent's own work. */
    data class Setup(val on: Boolean, val heat: Int, val above: Int?, val below: Int?, val forS: Int, val own: Boolean)

    const val FOR_DEFAULT = 60

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("heat", Context.MODE_PRIVATE)

    fun setup(ctx: Context): Setup = prefs(ctx).let { p ->
        Setup(
            on = HeatAlert.on(ctx), heat = HeatAlert.limit(ctx),
            above = p.getInt("npu_above", -1).takeIf { it in 0..99 }, below = p.getInt("npu_below", -1).takeIf { it in 1..100 },
            forS = p.getInt("npu_for", FOR_DEFAULT).coerceIn(15, 600), own = p.getBoolean("npu_own", false),
        )
    }

    fun set(ctx: Context, s: Setup) {
        HeatAlert.set(ctx, s.on, s.heat)
        prefs(ctx).edit().putInt("npu_above", s.above ?: -1).putInt("npu_below", s.below ?: -1)
            .putInt("npu_for", s.forS.coerceIn(15, 600)).putBoolean("npu_own", s.own).apply()
    }

    /** What the NAS agent gets with the app's setup ("alerts"). */
    fun json(s: Setup): JSONObject = JSONObject().put("on", s.on).put("heat", s.heat)
        .put("npu_above", s.above ?: JSONObject.NULL).put("npu_below", s.below ?: JSONObject.NULL)
        .put("for_s", s.forS).put("own", s.own)

    /** True when the NAS agent tells the alerts ([agentTells] of the connectors now, with what is known of the agent). */
    fun agentTells(ctx: Context): Boolean = runCatching {
        val c = AutoStore(ctx).connectors()
        val setUp = agentTells(c.nasReady, c.ntfyUrl, NasAgent.featuresKnown(c))
        val silent = setUp && NasAgent.silent(c)
        // Said once each way (5.8.76).
        if (silent != saidSilent) {
            saidSilent = silent
            ApiLog.add(
                if (silent) "Alerts: the NAS agent hasn't answered for 3 minutes; this phone tells the alerts until it does (heat with the app open or Stay connected, the NPU's load with the app open)."
                else "Alerts: the NAS agent answers again and tells the alerts.",
                "Device", isProblem = silent,
            )
        }
        agentTells(c.nasReady, c.ntfyUrl, NasAgent.featuresKnown(c), silent)
    }.getOrDefault(false)

    @Volatile private var saidSilent = false

    /**
     * The agent tells when it is set up, has an ntfy address and says it knows alerts; not known yet: the phone does.
     * [silent]: the agent hasn't been reached for three minutes, so the phone tells meanwhile (5.8.76).
     */
    fun agentTells(nasReady: Boolean, ntfyUrl: String, features: Set<String>?, silent: Boolean = false): Boolean =
        nasReady && ntfyUrl.isNotBlank() && features != null && "alerts" in features && !silent

    /** With the app away (Stay connected): asks the agent, so a silent one is noticed there too. Off the main thread. */
    fun askAgent(ctx: Context) {
        val c = AutoStore(ctx).connectors()
        if (agentTells(c.nasReady, c.ntfyUrl, NasAgent.featuresKnown(c))) runCatching { NasAgent.temps(c) }
    }

    /** Who watches, for Settings. */
    fun whoWatches(agent: Boolean): String =
        if (agent) "The NAS agent watches, also with the app closed, and tells you by ntfy. It reads every 15 s while the NPU works and every minute otherwise, so an alert can come up to a minute after its time. If the agent doesn't answer for 3 minutes, this phone watches until it does."
        else "This phone watches: heat while the app is open and every 5 minutes with Stay connected, the NPU's load only while the app is open. With the NAS agent and ntfy set up, the agent watches instead, also with the app closed."

    private var state = AlertMath.State()
    private var readAt = 0L

    /** True while the app or the NAS agent has work on the Tiiny, as far as the phone knows. */
    fun ownWork(): Boolean = Work.jobRunning() || Work.now().isNotEmpty() || Work.nasNow.value.isNotBlank()

    /** One reading of the NPU's load on the phone (while the app is open). Quiet when the NAS agent tells. */
    fun check(ctx: Context, util: Double?, now: Long = System.currentTimeMillis()) {
        if (util == null || util.isNaN()) return
        val s = setup(ctx)
        if (!s.on || (s.above == null && s.below == null)) return
        // More than a minute without a reading (the app was away): what went before doesn't count as "without a break".
        if (now - readAt > 60_000) state = AlertMath.State()
        readAt = now
        val events = AlertMath.step(state, now, util, !s.own && ownWork(), s.above, s.below, s.forS * 1000L)
        if (events.isEmpty() || agentTells(ctx)) return
        val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ENGLISH)
        val u = "%.0f".format(java.util.Locale.ROOT, util)
        for (e in events) when (e.what) {
            AlertMath.What.ABOVE_START -> tell(ctx, 7502, "NPU above ${s.above}% for ${s.forS} s", "The NPU has been above ${s.above}% since ${clock.format(java.util.Date(e.since))} (now $u%).")
            AlertMath.What.BELOW -> tell(ctx, 7503, "NPU below ${s.below}% for ${s.forS} s", "The NPU went quiet at ${clock.format(java.util.Date(e.since))} (now $u%).")
            AlertMath.What.ABOVE_END -> Unit
        }
    }

    private fun tell(ctx: Context, id: Int, title: String, text: String) {
        ApiLog.add("Alert: $title. $text", "Device")
        Notifier.alert(ctx, id, title, text)
    }

    private var sending: kotlinx.coroutines.Job? = null

    /**
     * Sends the marks to the NAS agent once they have rested for 3 s (5.8.68). Before, every slider let go and every
     * switch sent the whole setup at once: 17 times in five minutes on 19 Dec while the marks were being set.
     */
    @Synchronized
    fun sendSoon(ctx: Context) {
        sending?.cancel()
        val app = ctx.applicationContext
        sending = AppScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(3_000)
            runCatching { NasAgent.push(app) }
        }
    }

    @Volatile private var askedAt = 0L

    /**
     * Asks the NAS agent once what it can do, when that isn't known yet (after the app's start): until it is, the
     * phone tells the alerts itself. At most every 10 minutes; nothing when alerts are off or no agent is set up.
     */
    fun learnAgent(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - askedAt < 10 * 60_000L || !HeatAlert.on(ctx)) return
        val c = AutoStore(ctx).connectors()
        if (!c.nasReady || c.ntfyUrl.isBlank() || NasAgent.featuresKnown(c) != null) return
        askedAt = now
        AppScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { NasAgent.features(c) } }
    }

    @Volatile private var mineAt = 0L

    /**
     * Tells the NAS agent that the work on the Tiiny is the app's own, at most every 20 s and only while there is
     * some and the agent watches: its "NPU above / below" alerts then leave that work alone (the agent can't tell an
     * unnamed request of the app's from another program's). Called from the app's once-a-second and once-a-minute rounds.
     */
    fun sayMine(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - mineAt < 20_000 || !(Work.jobRunning() || Work.now().isNotEmpty())) return
        val s = setup(ctx)
        if (!s.on || s.own || (s.above == null && s.below == null) || !agentTells(ctx)) return
        mineAt = now
        AppScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { NasAgent.temps(AutoStore(ctx).connectors(), busy = true, mine = true) }
        }
    }
}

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
