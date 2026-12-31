package app.tiinyremote

import android.content.Context
import org.json.JSONObject

/**
 * How long the tests take, measured (5.8.88): per model, what one unit of a test took it, on the phone and on the NAS
 * alike. An estimate is the sum over the models ticked, so it differs with the models, as the tests do. Until
 * 5.8.87 the Tests page reckoned with fixed sums that took every model for the same: a Quality set of 12 models was
 * said to take 2 h 46 min and took 6 h 1 min and 6 h 29 min (NAS, 20 and 21 Dec 2026); the Reference of 8 models took
 * 40 minutes with one eight and 2 h 19 min with another (14 Dec).
 *
 * The units: one task answered ("quick", "reference", "quality", "science", "truth": the seconds a record already
 * carries), one answer graded ("grade", for the Truth test "truthgrade", by grader), one model through the test, loading included ("decision", "temperature", "memory"),
 * one run of a pair ("speed"). The times are kept apart from the results, so clearing a statistic keeps them.
 */
object TestTime {
    /**
     * Seconds per unit while no model of the kind is measured, from the NAS jobs in the logs of 14 to 21 Dec 2026
     * (one Tiiny; all Tiinys have the same NPU). They are averages over all models of a job, loading included: the
     * logs hold no time per model.
     * quick: 7 jobs, 11,225 s for 315 model-tasks. decision: 841 s for 14 models. temperature: 5,916 s for 28 models.
     * grade: the five graded tasks of the Quality set of 21 Dec, 2,750 s for 60 answers. quality and reference: the
     * jobs' time less their grading at that rate, per model-task (19,895 s for 132; 6,752 s for 156).
     * memory and reuse: not run yet when this was written: a guess (a load and two short requests each).
     */
    internal val SEED = mapOf(
        "quick" to 36.0, "reference" to 43.0, "quality" to 151.0, "grade" to 46.0,
        "truth" to 30.0, // 5.8.161: a guess (a short answer after some thinking), until the first runs are measured
        // 5.8.165: figures of their own. science: the first figure it had until now (the Quality sets'), until a run
        // is measured. truthgrade: the first Truth run (31 Dec 2026, NAS): 40 answers marked in about 26 minutes.
        "science" to 151.0, "truthgrade" to 40.0,
        "decision" to 60.0, "temperature" to 211.0, "memory" to 90.0, "reuse" to 90.0,
        // The Translate test: one translation of one to three sentences, and one direction's marks. From the first runs
        // (22 Dec 2026, phone): 24 translations in 56 s, 6 directions graded in 90 s. 5.8.96 guessed 8 s and 25 s.
        "translate" to 2.5, "tgrade" to 15.0,
    )

    /** A model whose own loading time the Tiiny doesn't give counts with this (seconds). */
    const val LOAD_S = 30.0

    /** [seconds] in all; [measured] of the [of] models (or pairs) had figures of their own. */
    data class Estimate(val seconds: Long, val measured: Int, val of: Int) {
        /** "About 1 h 50 min (6 of 8 models measured)". */
        fun said(what: String = "model"): String = "About ${Tools.fmtDuration(TestTime.round(seconds))} (${basis(what)})"

        /** What the figure rests on: "6 of 8 models measured". */
        fun basis(what: String = "model"): String = when {
            of == 0 -> "nothing chosen"
            measured == of -> if (of == 1) "measured for this $what" else "all $of ${what}s measured"
            measured == 0 -> "none of these ${what}s measured yet: a first figure from other runs"
            else -> "$measured of $of ${what}s measured"
        }
    }

    private fun round(sec: Long) = if (sec >= 120) (sec + 30) / 60 * 60 else sec

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("test_time", Context.MODE_PRIVATE)

    /** The next average: the first figure as it is, later ones counting a fifth at least (the newer count more). */
    internal fun next(avg: Double, n: Int, v: Double): Double = if (n <= 0) v else avg + (v - avg) / minOf(n + 1, 5)

    /** One unit of [kind] took [who] [seconds]. Figures that can't be (none, negative, over a day) are left out. */
    fun note(ctx: Context, kind: String, who: String, seconds: Double) {
        if (who.isBlank() || !seconds.isFinite() || seconds <= 0 || seconds > 86_400) return
        val p = prefs(ctx)
        val (avg, n) = read(p.getString("$kind|$who", null))
        p.edit().putString("$kind|$who", "${next(avg, n, seconds)}|${n + 1}").apply()
    }

    /** The keys that are [m]'s: by its id, by the names its records carry, and the speed pairs it is part of. */
    internal fun isOf(key: String, id: String, names: Set<String>): Boolean {
        val who = key.substringAfter('|')
        return who == id || who in names || (key.startsWith("speed|") && who.split(" + ").any { it in names })
    }

    /** [m] was updated (5.8.96): what the tests took it is measured again; null: every model's figures go. */
    fun forget(ctx: Context, m: ModelInfo?) {
        val p = prefs(ctx)
        val names = if (m == null) emptySet() else setOf(m.name, m.testKey)
        val keys = p.all.keys.filter { m == null || isOf(it, m.id, names) }
        if (keys.isNotEmpty()) p.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    private fun read(s: String?): Pair<Double, Int> {
        val avg = s?.substringBefore('|')?.toDoubleOrNull() ?: return 0.0 to 0
        return avg to (s.substringAfter('|').toIntOrNull() ?: 1)
    }

    /** What one unit of [kind] takes [who], measured; null: not measured. */
    fun per(ctx: Context, kind: String, who: String): Double? = read(prefs(ctx).getString("$kind|$who", null)).takeIf { it.second > 0 }?.first

    /** Every measured figure of [kind]: who → seconds per unit. */
    fun all(ctx: Context, kind: String): Map<String, Double> = prefs(ctx).all.entries
        .filter { it.key.startsWith("$kind|") }.mapNotNull { e -> read(e.value as? String).takeIf { it.second > 0 }?.let { e.key.substringAfter('|') to it.first } }.toMap()

    /**
     * [units] units for each of [who], from [learnt] (who → seconds per unit): a model without a figure counts as the
     * middle one of all measured, and as [seed] while nothing is measured. [extra]: seconds on top (loading, grading).
     */
    internal fun reckon(learnt: Map<String, Double>, who: List<String>, units: Double, seed: Double, extra: Double = 0.0): Estimate {
        val middle = SpeedMath.median(learnt.values.toList()).takeIf { !it.isNaN() } ?: seed
        val sum = who.sumOf { (learnt[it] ?: middle) * units }
        return Estimate(Math.round(sum + extra), who.count { it in learnt }, who.size)
    }

    /** One of the tests a model goes through as a whole ("decision", "temperature", "memory"): [ids] in turn. */
    fun models(ctx: Context, kind: String, ids: List<String>): Estimate = reckon(all(ctx, kind), ids, 1.0, SEED[kind] ?: 60.0)

    /**
     * The Translate test: each of [ids] translates the texts (one per level, TranslateTexts.LEVELS) in [directions] directions and is loaded once; then
     * [grader] (a model's id) is loaded and marks each model's directions, one request a direction.
     */
    fun translate(ctx: Context, ids: List<String>, directions: Int, grader: String?, texts: Int = directions * TranslateTexts.LEVELS.size): Estimate {
        val grading = if (grader == null) 0.0 else LOAD_S + (per(ctx, "tgrade", grader) ?: SEED.getValue("tgrade")) * directions * ids.size
        return reckon(all(ctx, "translate"), ids, texts.toDouble(), SEED.getValue("translate"), ids.size * LOAD_S + grading)
    }

    /** The kind a Quality record's time is kept under, by its set. */
    fun qualityKind(set: String): String = when (set) {
        QualityMath.QUICK -> "quick"
        QualityMath.REFERENCE, QualityMath.REFERENCE_1 -> "reference"
        else -> if (QualityMath.isTruth(set)) "truth" else if (QualityMath.isScience(set)) "science" else "quality"
    }

    /**
     * The kind a grader's time is kept under, by the set (5.8.165): marking a Truth answer right or wrong against a note
     * is other work than grading a Quality task, and the two shared one figure per grader.
     */
    fun gradeKind(set: String): String = if (QualityMath.isTruth(set)) "truthgrade" else "grade"

    /**
     * A quality test: each of [models] (the names its records carry, with each one's loading time in seconds or null)
     * answers [tasks] tasks; [graded] of them are graded by [grader], all models' answers side by side.
     */
    fun quality(ctx: Context, set: String, models: List<Pair<String, Int?>>, tasks: Int, graded: Int, grader: String?): Estimate {
        val kind = qualityKind(set)
        val loads = models.sumOf { it.second?.toDouble() ?: LOAD_S }
        val grading = if (grader == null || graded <= 0) 0.0 else gradeKind(set).let { g -> per(ctx, g, grader) ?: SEED.getValue(g) } * graded * models.size
        return reckon(all(ctx, kind), models.map { it.first }, tasks.toDouble(), SEED.getValue(kind), loads + grading)
    }

    /** A pair's key for the speed test. */
    fun pair(big: String, small: String) = "$big + $small"

    /** Speed tests of [pairs] with [runs] runs each: measured per run where the pair has run, else the page's rule of thumb. */
    fun speed(ctx: Context, pairs: List<String>, runs: Int): Estimate {
        val learnt = all(ctx, "speed")
        val sum = pairs.sumOf { p -> learnt[p]?.let { it * runs } ?: (SpeedMath.pairMinutes(runs) * 60.0) }
        return Estimate(Math.round(sum), pairs.count { it in learnt }, pairs.size)
    }

    /** A job for the NAS, from what it is sent with ([spec]); null for a kind that isn't a test. */
    fun ofSpec(ctx: Context, kind: String, spec: JSONObject): Estimate? {
        val ms = spec.optJSONArray("models")
        val asked = (0 until (ms?.length() ?: 0)).mapNotNull { ms?.optJSONObject(it) }
        return when (kind) {
            "decision", "temperature", "memory", "reuse" -> models(ctx, kind, asked.map { it.optString("id") })
            "translate" -> (spec.optJSONArray("langs")?.length() ?: 2).let { n ->
                translate(ctx, asked.map { it.optString("id") }, n * (n - 1), spec.optJSONObject("judge")?.optString("id")?.takeIf { it.isNotBlank() })
            }
            "quality" -> {
                val ts = spec.optJSONArray("tasks")
                val tasks = (0 until (ts?.length() ?: 0)).mapNotNull { ts?.optJSONObject(it) }
                quality(ctx, spec.optString("set", QualityMath.REFERENCE), asked.map { it.optString("name") to null }, tasks.size,
                    tasks.count { !it.has("check") }, spec.optJSONObject("judge")?.optString("name")?.takeIf { it.isNotBlank() })
            }
            "speed" -> {
                val ps = spec.optJSONArray("pairs")
                speed(ctx, (0 until (ps?.length() ?: 0)).mapNotNull { ps?.optJSONObject(it) }.map {
                    pair(it.optJSONObject("big")?.optString("name").orEmpty(), it.optJSONObject("small")?.optString("name").orEmpty())
                }, spec.optInt("runs", 1))
            }
            else -> null
        }
    }

    /** "took 12 min" for a statistic's column; "—" when it wasn't measured. */
    fun took(seconds: Double): String = if (!seconds.isFinite() || seconds <= 0) "—" else Tools.fmtDuration(Math.round(seconds))
}
