package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a model really takes of the NPU's memory, learnt on this Tiiny (5.8.88). The Tiiny checks whether a model fits
 * by the share it registered at install; some take more once they work (Tiiny support, 16 Dec 2026:
 * flux-3-image-klein registers 22% and takes about 35% from its first image on). Two sources:
 *
 * - The Memory test: the model alone on the NPU, read empty, loaded, at work and after. That is its whole take.
 * - Ordinary use: how far the memory rose while the model alone was at work, on the phone (NpuGate.work) and on the
 *   NAS (the agent's telemetry). That is only what came on top of what it held when loaded, so it is a floor: the
 *   model takes at least that. The middle of the last five rises counts, since another program's work on the Tiiny
 *   in the same minute can't be told apart.
 *
 * [share] is reckoned with only where it is more than the model registers (RealShare): the Tiiny itself refuses a
 * load by the registered share, so counting less would promise room the Tiiny doesn't give.
 */
object MemLearn {
    /** A learnt share counts once it is this many points over the registered one (readings wobble by a point or two). */
    const val MARGIN = 2.0
    private const val KEEP = 5

    /** What is known of one model: the test's share (percent of the NPU's memory; NaN: not tested) and the rises seen. */
    data class Known(
        val tested: Double = Double.NaN, val testedAt: Long = 0L, val rises: List<Double> = emptyList(), val nas: Double = Double.NaN,
        /** Was the model at work in the test? If not ([tested] is what loading took), it may take more once it works. */
        val whole: Boolean = true,
    ) {
        /**
         * The floor from ordinary use: the middle of the rises seen on the phone (two at least: one alone may be
         * another program's work), or what the NAS saw, whichever is more.
         */
        val floor: Double get() = listOf(if (rises.size >= 2) SpeedMath.median(rises) else Double.NaN, nas).filter { !it.isNaN() }.maxOrNull() ?: Double.NaN

        /** The share to reckon with: the most of what the test read and the floor seen in use. */
        val share: Double get() = listOf(tested, floor).filter { !it.isNaN() }.maxOrNull() ?: Double.NaN
    }

    private val known = java.util.concurrent.ConcurrentHashMap<String, Known>()
    @Volatile private var store: android.content.SharedPreferences? = null

    /** Read once at the start (Tests): RealShare is asked everywhere, without a Context. */
    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("mem_learn", Context.MODE_PRIVATE)
        store = p
        val o = runCatching { JSONObject(p.getString("models", "{}") ?: "{}") }.getOrDefault(JSONObject())
        known.clear()
        for (id in o.keys()) o.optJSONObject(id)?.let { e ->
            val r = e.optJSONArray("rises") ?: JSONArray()
            known[id] = Known(e.optDouble("tested"), e.optLong("at"), (0 until r.length()).map { r.optDouble(it) }.filter { !it.isNaN() }, e.optDouble("nas"), e.optBoolean("whole", true))
        }
    }

    private fun save() {
        val o = JSONObject()
        for ((id, k) in known) o.put(id, JSONObject().putNum("tested", k.tested).put("at", k.testedAt).put("rises", JSONArray(k.rises)).putNum("nas", k.nas).put("whole", k.whole))
        store?.edit()?.putString("models", o.toString())?.apply()
    }

    internal fun forget() = known.clear()

    /** Everything learnt starts afresh, kept so (5.8.96, once). */
    fun forgetAll() { known.clear(); save() }

    /** [id] was updated (5.8.96): what it took before says nothing about the new version. */
    fun forgetOne(id: String) { if (known.remove(id) != null) save() }

    fun of(id: String): Known? = known[id]

    /** The share (percent) to reckon [id] with where it is more than [said] by [MARGIN]; null otherwise. */
    fun share(id: String, said: Double?): Double? = known[id]?.share?.takeIf { !it.isNaN() && it > (said ?: 0.0) + MARGIN }

    /** The Memory test measured [id]: [pct] of the NPU's memory. [whole]: at work too; false: loaded only. */
    fun tested(id: String, pct: Double, at: Long, whole: Boolean = true) {
        if (pct.isNaN() || pct < 0) return
        known[id] = (known[id] ?: Known()).copy(tested = pct, testedAt = at, whole = whole)
        save()
    }

    /** While [id] alone was at work the memory rose from [beforeMb] to [peakMb] of [totalMb]. */
    fun rose(id: String, beforeMb: Double, peakMb: Double, totalMb: Double) {
        if (id.isBlank() || totalMb <= 0 || peakMb < beforeMb) return
        val k = known[id] ?: Known()
        known[id] = k.copy(rises = (listOf((peakMb - beforeMb) * 100 / totalMb) + k.rises).take(KEEP))
        save()
    }

    /** The NAS agent's own figures (its /status, "memory": id → rise_mb, total_mb). */
    fun fromNas(o: JSONObject?) {
        o ?: return
        var changed = false
        for (id in o.keys()) o.optJSONObject(id)?.let { e ->
            val total = e.optDouble("total_mb")
            val rise = e.optDouble("rise_mb")
            // Not what the agent measured before the model was updated (5.8.96; its own figures start afresh too, from 2.9.37).
            if (!total.isNaN() && total > 0 && !rise.isNaN() && rise >= 0 && e.optInt("n") >= 2 && e.optLong("at") >= ModelFresh.since(id)) {
                val pct = rise * 100 / total
                if (known[id]?.nas != pct) { known[id] = (known[id] ?: Known()).copy(nas = pct); changed = true }
            }
        }
        if (changed) save()
    }

    /** The model card's line; null: nothing learnt. [totalGb]: the NPU's memory, to say it in GB too. */
    fun line(id: String, totalGb: Double?): String? {
        val k = known[id] ?: return null
        fun gb(pct: Double) = totalGb?.let { String.format(java.util.Locale.ROOT, " (%.1f GB)", pct * it / 100) }.orEmpty()
        return when {
            !k.tested.isNaN() && k.whole -> "${Math.round(k.share)}% of the NPU's memory${gb(k.share)} at most, alone on the NPU (Memory test)"
            !k.tested.isNaN() && (k.floor.isNaN() || k.floor <= k.tested) -> "${Math.round(k.tested)}% of the NPU's memory${gb(k.tested)} after loading; not measured at work (Memory test, loaded only)"
            !k.floor.isNaN() -> "at least ${Math.round(k.floor)}%${gb(k.floor)} more while it works than while it only sits loaded (seen in use)"
            else -> null
        }
    }

    // ---------- the hook: NpuGate.work tells when a model's request begins and ends ----------

    private class Watch(val model: String, val before: Double, val total: Double, val began: Long) { @Volatile var peak = before; @Volatile var mixed = false }
    @Volatile private var watch: Watch? = null

    /** When the app last loaded or unloaded a model (AppStops): a reading from around then isn't whose it seems. */
    @Volatile private var changedAt = 0L
    private const val SETTLED_MS = 45_000L

    fun changed(now: Long = System.currentTimeMillis()) { changedAt = now }

    /** A request to [model] begins; [solo]: no other request is running. Only then, and with a fresh reading, is it watched. */
    fun begin(model: String?, solo: Boolean): Any? {
        if (!solo) { watch?.mixed = true; return null }
        val (used, total) = Stats.npuMemNow() ?: return null
        // The reading to compare with must be from after the last load or unload had settled: a model loaded in
        // between would be counted to the one at work.
        if (model.isNullOrBlank() || Stats.npuMemAt < changedAt + SETTLED_MS) return null
        return Watch(model, used, total, System.currentTimeMillis()).also { watch = it }
    }

    /** A new reading of the NPU's memory (the live status, or the app's own asking). */
    fun reading(usedMb: Double) { watch?.let { if (usedMb > it.peak) it.peak = usedMb } }

    /** The request [token] began with is over. */
    fun end(token: Any?) {
        val w = token as? Watch ?: return
        if (watch === w) watch = null
        // The reading after the request counts too (a short request may end between two readings).
        Stats.npuMemNow()?.first?.let { if (it > w.peak) w.peak = it }
        if (!w.mixed && changedAt < w.began && w.peak > w.before) rose(w.model, w.before, w.peak, w.total)
    }
}
