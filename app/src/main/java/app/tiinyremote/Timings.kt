package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * How long things take on this Tiiny, per model and kind of work (5.8.89): each successful run's figure, the newest
 * [KEEP]. Loading in seconds ("load"), a reading in seconds ("ocr"), a chat answer in seconds per token ("chat"), and
 * the making tools as times their rule-of-thumb estimate ("image": 1.0 means the estimate was right), so one figure
 * serves every size and number of steps. Until 5.8.88 a load's seconds went to the log and nowhere else, and an
 * image's estimate was a fixed guess (75 s for 512² at 30 steps, 10 s for a "turbo" model).
 *
 * What it is used for: the estimates on the pages (the middle of the kept figures), the order among models of the same
 * share when room is made (Tools.roomOrder), and a note when a run takes clearly longer than usual ([slow]).
 */
object Timings {
    const val KEEP = 30
    /** A baseline needs this many successful runs. */
    const val MIN_RUNS = 3
    /** From this many runs on the spread is trusted (quartiles); below it only the middle is. */
    const val SPREAD_RUNS = 8
    /** With fewer than [SPREAD_RUNS] runs: slower than this many times the middle is a slow run. */
    const val FEW_FACTOR = 1.5
    /** With the spread: beyond the upper quartile by this many interquartile ranges (Tukey's fence)… */
    const val FENCE = 1.5
    /** …and at least this many times the middle, so a model whose times barely vary doesn't warn at every wobble. */
    const val LEAST_FACTOR = 1.2
    /** A load is slow only if it is also this many seconds over the middle: loads are counted in whole seconds, and 2 s for a model of 1 s is no slow run. */
    const val LOAD_LEAST_S = 5.0
    /** This many slow runs in a row are the new usual (a TiinyOS update, say): they become the baseline. */
    const val NEW_USUAL = 3

    /** The middle and the quartiles of [n] figures. */
    data class Spread(val n: Int, val q1: Double, val median: Double, val q3: Double)

    /** A run that took [times] its usual: the baseline's [median] over [n] runs. */
    data class Slow(val times: Double, val median: Double, val n: Int)

    private val runs = java.util.concurrent.ConcurrentHashMap<String, List<Double>>()   // "work|model" → newest first
    private val late = java.util.concurrent.ConcurrentHashMap<String, List<Double>>()   // slow runs in a row, not in the baseline
    private val seenNas = java.util.concurrent.ConcurrentHashMap<String, Long>()        // model → the newest NAS load taken over
    @Volatile private var store: android.content.SharedPreferences? = null

    private fun key(work: String, model: String) = "$work|$model"

    /** Read once at the start (Tests): asked everywhere afterwards, without a Context. */
    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("timings", Context.MODE_PRIVATE)
        store = p
        val o = runCatching { JSONObject(p.getString("runs", "{}") ?: "{}") }.getOrDefault(JSONObject())
        runs.clear()
        for (k in o.keys()) o.optJSONArray(k)?.let { a -> runs[k] = (0 until a.length()).map { a.optDouble(it) }.filter { it.isFinite() && it > 0 } }
        val n = runCatching { JSONObject(p.getString("nas", "{}") ?: "{}") }.getOrDefault(JSONObject())
        seenNas.clear()
        for (k in n.keys()) seenNas[k] = n.optLong(k)
    }

    private fun save() {
        val o = JSONObject()
        for ((k, v) in runs) o.put(k, JSONArray(v))
        val n = JSONObject()
        for ((k, v) in seenNas) n.put(k, v)
        store?.edit()?.putString("runs", o.toString())?.putString("nas", n.toString())?.apply()
    }

    /** Everything forgotten (📊 Timings → Clear history). */
    fun clear() {
        // What the NAS agent has told so far stays marked as seen: its last ten loads a model would come straight back.
        runs.clear(); late.clear()
        save()
    }

    /** [model] was updated (5.8.96): its runs of every kind go; what the NAS agent told before doesn't come back. */
    fun forget(model: String) {
        for (k in runs.keys.filter { it.substringAfter('|') == model }) { runs.remove(k); late.remove(k) }
        seenNas[model] = System.currentTimeMillis()
        save()
    }

    /** The middle and quartiles of [values] (quartiles between two figures by their distance); null: no figure. */
    fun spread(values: List<Double>): Spread? {
        val v = values.filter { it.isFinite() }.sorted()
        if (v.isEmpty()) return null
        fun at(q: Double): Double {
            val pos = q * (v.size - 1)
            val lo = Math.floor(pos).toInt()
            val hi = Math.ceil(pos).toInt()
            return v[lo] + (v[hi] - v[lo]) * (pos - lo)
        }
        return Spread(v.size, at(0.25), at(0.5), at(0.75))
    }

    /**
     * Is [value] a slow run against [base], the successful runs before it? With fewer than [MIN_RUNS]: never (no
     * baseline). Up to [SPREAD_RUNS] − 1: more than [FEW_FACTOR] times the middle. From [SPREAD_RUNS]: above the upper
     * quartile plus [FENCE] interquartile ranges, and at least [LEAST_FACTOR] times the middle. The middle and the
     * quartiles, not the mean and the standard deviation: these times are skewed, and one very slow run pulls a mean up.
     */
    fun slow(base: List<Double>, value: Double, over: Double = 0.0): Slow? {
        if (base.size < MIN_RUNS || !value.isFinite() || value <= 0) return null
        val s = spread(base) ?: return null
        if (s.median <= 0) return null
        val limit = if (s.n < SPREAD_RUNS) s.median * FEW_FACTOR else maxOf(s.q3 + FENCE * (s.q3 - s.q1), s.median * LEAST_FACTOR)
        // [over]: and at least that much above the middle, in the figure's own unit (5.8.91, for loads).
        return if (value > limit && value - s.median >= over) Slow(value / s.median, s.median, s.n) else null
    }

    /**
     * A successful run of [work] by [model] took [value]. Returns what it is against the runs before, if slow; a slow
     * run stays out of the baseline, so one slow day isn't the new usual. [NEW_USUAL] slow runs in a row are: they
     * become the baseline, and that one returns null.
     */
    @Synchronized
    fun note(work: String, model: String, value: Double): Slow? {
        if (model.isBlank() || !value.isFinite() || value <= 0) return null
        val k = key(work, model)
        val base = runs[k].orEmpty()
        val verdict = slow(base, value, if (work == "load") LOAD_LEAST_S else 0.0)
        if (verdict == null) {
            late.remove(k)
            runs[k] = (listOf(value) + base).take(KEEP)
            save()
            return null
        }
        val row = (listOf(value) + late[k].orEmpty()).take(NEW_USUAL)
        if (row.size < NEW_USUAL) { late[k] = row; return verdict }
        late.remove(k)
        runs[k] = row
        save()
        return null
    }

    fun values(work: String, model: String): List<Double> = runs[key(work, model)].orEmpty()

    /** The middle of [model]'s figures for [work]; null: none kept. */
    fun usual(work: String, model: String): Double? = spread(values(work, model))?.median

    /** Every kept series: (work, model) → its figures. */
    fun all(): Map<Pair<String, String>, List<Double>> = runs.entries.associate { (k, v) -> (k.substringBefore('|') to k.substringAfter('|')) to v }

    /** A making tool's estimate [est] (seconds, by its rule of thumb) as this model's runs correct it; and how many runs that rests on (0: [est] as it is). */
    fun scaled(work: String, model: String, est: Double): Pair<Double, Int> {
        val s = spread(values(work, model)) ?: return est to 0
        return est * s.median to s.n
    }

    /** A making tool's run: it took [seconds] where the rule of thumb said [est]. */
    fun made(work: String, model: String, est: Double, seconds: Double): Slow? = if (est > 0) note(work, model, seconds / est) else null

    /** The NAS agent's loading times (its /status, "loads": model → [[when, seconds], …]): each taken over once. */
    @Synchronized
    fun fromNas(o: JSONObject?) {
        o ?: return
        var new = false
        for (model in o.keys()) {
            val a = o.optJSONArray(model) ?: continue
            val rows = (0 until a.length()).mapNotNull { a.optJSONArray(it) }.map { it.optLong(0) to it.optDouble(1) }.sortedBy { it.first }
            // Nor a load from before the model's figures started afresh (5.8.96): the agent may still hold those.
            val since = maxOf(seenNas[model] ?: 0L, ModelFresh.since(model))
            for ((at, secs) in rows) if (at > since) {
                note("load", model, secs)?.let { ApiLog.add(said("Loading on the NAS's request", model, it) { v -> "${Math.round(v)} s" }, "Models", isProblem = true) }
                seenNas[model] = at
                new = true
            }
        }
        if (new) save()
    }

    /** "DaisyRose-27B-Turbo, loading: 61 s, 2.4 times its usual (25 s, the middle of 12 runs)." */
    fun said(what: String, model: String, s: Slow, fmt: (Double) -> String): String =
        "${model.substringAfterLast('/')}, ${what.replaceFirstChar { it.lowercase() }}: ${fmt(s.times * s.median)}, " +
            String.format(java.util.Locale.ROOT, "%.1f", s.times) + " times its usual (${fmt(s.median)}, the middle of ${s.n} runs). " +
            "A hot Tiiny or a fault can slow it: 📊 in Tests → Timings shows the runs."

    /** A load of [model] took [seconds]: kept, and said in the log when it is slow. */
    fun loaded(model: String, seconds: Double) {
        note("load", model, seconds)?.let { ApiLog.add(said("Loading", model, it) { v -> "${Math.round(v)} s" }, "Models", isProblem = true) }
    }

    /** The loading time to reckon with for [model] (seconds): measured here, else [said] (the Tiiny's own figure). */
    fun loadSecs(model: String, said: Int?): Int? = usual("load", model)?.let { Math.round(it).toInt() } ?: said
}

/** How long this model takes to load: as measured on this Tiiny (5.8.89), else the Tiiny's own figure. */
val ModelInfo.loadsIn: Int? get() = Timings.loadSecs(id, loadTimeSec)
