package app.tiinyremote

import android.content.Context
import org.json.JSONObject

/**
 * How long a NAS job takes, learnt from the jobs that finished: per kind of job, the seconds per unit of work (a
 * speed-test pair and run, a model and task of a quality test, an image, a second of video or song), averaged over
 * the latest ones. Until a kind has finished once, a first guess.
 */
object JobTime {
    /** First guesses, seconds per unit, until a job of the kind has finished. */
    private val GUESS = mapOf(
        "speed" to 150.0, "quality" to 45.0, "quality-checked" to 15.0, "chat" to 300.0,
        // 5.8.165: averages of their own. truth: the first run (31 Dec 2026, 40 questions in 18,248 s with marking),
        // less the 74 minutes of second tries that a run no longer makes. science: TestTime's first figure.
        "truth" to 345.0, "science" to 151.0,
        "image" to 60.0, "video" to 120.0, "music" to 3.0, "speech" to 2.0,
    )

    /** What kind of work [spec] is (the key its time is learnt under) and how many units of it. */
    fun units(kind: String, spec: JSONObject): Pair<String, Double> = when (kind) {
        "speed" -> "speed" to ((spec.optJSONArray("pairs")?.length() ?: 1) * spec.optInt("runs", 1)).toDouble()
        "quality" -> {
            val tasks = spec.optJSONArray("tasks")
            val n = tasks?.length() ?: 1
            val checked = tasks != null && (0 until n).all { tasks.optJSONObject(it)?.has("check") == true }
            // 5.8.165: a Truth job counted as "quality" and a Science job (its answers are checked by the app) as
            // "quality-checked", so their long answers went into the Quality sets' and the Quick check's averages.
            val set = spec.optString("set")
            (if (QualityMath.isTruth(set)) "truth" else if (QualityMath.isScience(set)) "science" else if (checked) "quality-checked" else "quality") to
                ((spec.optJSONArray("models")?.length() ?: 1) * n).toDouble()
        }
        "temperature", "decision", "memory", "reuse" -> kind to (spec.optJSONArray("models")?.length() ?: 1).toDouble()
        // One unit: one model's one direction (its four translations and their grading).
        "translate" -> kind to ((spec.optJSONArray("models")?.length() ?: 1) * (spec.optJSONArray("langs")?.length() ?: 2).let { it * (it - 1) }).toDouble()
        // Per model (5.8.89): all models shared one average, and a turbo model's 10 s stood beside another's 3 minutes.
        "image" -> perModel("image", spec) to spec.optInt("count", 1).toDouble()
        "video" -> "video" to (spec.optJSONObject("body")?.let { b -> b.optInt("frames", b.optInt("num_frames", 0)).takeIf { it > 0 }?.let { it / 24.0 } ?: b.optString("seconds").toDoubleOrNull() } ?: 5.0)
        "music" -> "music" to spec.optInt("seconds", 60).toDouble()
        else -> kind to 1.0
    }

    /** "image:Qwen-Image-2.1": the kind with the job's model, where the job names one. */
    private fun perModel(kind: String, spec: JSONObject): String =
        (spec.optString("model").ifBlank { spec.optJSONObject("body")?.optString("model").orEmpty() }).substringAfterLast('/').let { if (it.isBlank()) kind else "$kind:$it" }

    /** The first guess for [key] ("image:Qwen-Image-2.1" → the one for "image"). */
    private fun guess(key: String): Double? = GUESS[key] ?: GUESS[key.substringBefore(':')]

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("job_time", Context.MODE_PRIVATE)

    /**
     * Notes what a job sent now is, to learn from it when it's done. [est] (5.8.88): a test's time as the Tests page
     * reckons it, model by model (TestTime), so the queue says the same as the page.
     */
    fun sent(ctx: Context, id: String, key: String, units: Double, est: TestTime.Estimate? = null) {
        prefs(ctx).edit().putString("job_$id", "$key|$units" + (est?.let { "|${it.seconds}|${it.measured}|${it.of}" } ?: "")).apply()
    }

    /** The Tests page's own estimate kept with the job when it was sent; null: none (not a test, or sent before 5.8.88). */
    internal fun kept(note: String?): TestTime.Estimate? {
        val p = note?.split('|') ?: return null
        if (p.size < 5) return null
        return TestTime.Estimate(p[2].toLongOrNull() ?: return null, p[3].toIntOrNull() ?: return null, p[4].toIntOrNull() ?: return null)
    }

    /** A done job: its seconds per unit go into the kind's average (the newer counting more). */
    fun finished(ctx: Context, j: NasAgent.NasJob) {
        val p = prefs(ctx)
        val note = p.getString("job_${j.id}", null) ?: return
        p.edit().remove("job_${j.id}").apply()
        if (j.status != "done" || j.started <= 0 || j.finished <= j.started) return
        val key = note.substringBefore('|')
        val units = note.split('|').getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return
        val per = (j.finished - j.started) / 1000.0 / units
        val n = p.getInt("n_$key", 0)
        val avg = p.getFloat("per_$key", 0f).toDouble()
        p.edit().putFloat("per_$key", (if (n == 0) per else avg + (per - avg) / minOf(n + 1, 5)).toFloat()).putInt("n_$key", n + 1).apply()
    }

    /**
     * [m] was updated (5.8.96): the job time kept for it alone goes ("image:Qwen-Image-2.1"); null: every learnt job
     * time. The notes of jobs still on the NAS stay.
     */
    fun forget(ctx: Context, m: ModelInfo?) {
        val p = prefs(ctx)
        val short = m?.id?.substringAfterLast('/')
        val keys = p.all.keys.filter { k -> (k.startsWith("per_") || k.startsWith("n_")) && (short == null || k.substringAfter('_').substringAfter(':', "") == short) }
        if (keys.isNotEmpty()) p.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    /** Seconds per unit of [key] work: learnt, or the first guess. */
    fun per(ctx: Context, key: String): Double {
        val p = prefs(ctx)
        return if (p.getInt("n_$key", 0) > 0) p.getFloat("per_$key", 0f).toDouble() else guess(key) ?: 60.0
    }

    /** About how long [j] takes, in seconds, and from how many earlier jobs (0: a first guess); null if unknown. */
    fun estimate(ctx: Context, j: NasAgent.NasJob): Pair<Long, Int>? {
        val p = prefs(ctx)
        val note = p.getString("job_${j.id}", null) ?: fromTitle(j) ?: return null
        val key = note.substringBefore('|')
        val units = note.split('|').getOrNull(1)?.toDoubleOrNull() ?: return null
        val n = p.getInt("n_$key", 0)
        val per = if (n > 0) p.getFloat("per_$key", 0f).toDouble() else guess(key) ?: return null
        return (per * units).toLong() to n
    }

    /** About how many seconds [j] still needs (5.8.89, for "does tonight's queue fit?"); null: no estimate. */
    fun left(ctx: Context, j: NasAgent.NasJob, now: Long = System.currentTimeMillis()): Long? {
        val sec = kept(prefs(ctx).getString("job_${j.id}", null))?.seconds ?: estimate(ctx, j)?.first ?: return null
        return if (j.status == "running" && j.started > 0) (sec - (now - j.started) / 1000).coerceAtLeast(0L) else sec
    }

    /**
     * Whether tonight's jobs fit into the night shift: [seconds] for the [known] of [jobs] jobs that have an
     * estimate, the night [hours] long. Null: no job waits for the night.
     */
    fun fitSaid(seconds: Long, known: Int, jobs: Int, hours: Int): String? {
        if (jobs == 0) return null
        if (known == 0) return "Tonight's jobs have no estimate yet; the night shift has $hours h."
        val some = if (known < jobs) " for $known of the $jobs jobs (the others have no estimate)" else ""
        return "Tonight's jobs take about ${Tools.fmtDuration(seconds)}$some; the night shift has $hours h." +
            if (seconds > hours * 3600L) " That won't all fit: what isn't finished goes on the next night." else ""
    }

    /** The night shift's length in hours, from its two hours of the day (20 to 8: 12). */
    fun nightHours(from: Int, to: Int): Int = ((to - from + 24) % 24).let { if (it == 0) 24 else it }

    /** The line for a job's details: how long it takes, or how long it still has (running). */
    fun text(ctx: Context, j: NasAgent.NasJob): String? {
        val own = kept(prefs(ctx).getString("job_${j.id}", null))
        val (sec, n) = own?.let { it.seconds to 0 } ?: estimate(ctx, j) ?: return null
        if (sec <= 0) return null // nothing to count (a job that only grades): no "Takes about 0 s" (5.8.44)
        val from = own?.basis() ?: if (n > 0) "from ${if (n == 1) "the last job" else "the last $n jobs"} like it" else "a first guess, it learns from the jobs that finish"
        if (j.status == "running" && j.started > 0) {
            val left = sec - (System.currentTimeMillis() - j.started) / 1000
            return if (left > 60) "About ${Tools.fmtDuration(roundMin(left))} left ($from)." else "Should finish any minute ($from)."
        }
        return "Takes about ${Tools.fmtDuration(roundMin(sec))} ($from)."
    }

    /** A job sent before the app noted its work: from its title ("Speed test of 4 pairs", "Reference … of 4 models"). */
    private fun fromTitle(j: NasAgent.NasJob): String? {
        // "Speed test of 4 pairs" (before 5.4.10) or "Speed test · 4 pairs".
        val n = Regex("(?:of |· |, )(\\d+) (pairs?|models?)").find(j.title)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return when {
            j.kind == "speed" -> "speed|$n"
            j.kind == "quality" && j.title.startsWith("Quick check") -> "quality-checked|${n * 3}"
            j.kind == "quality" && j.title.startsWith("Truth") -> "truth|${n * TruthBank.ITEMS.size}"
            j.kind == "quality" && j.title.startsWith("Science") -> null // how many questions isn't in the title: no estimate rather than the Quality sets'
            j.kind == "quality" -> "quality|${n * 8}"
            else -> null
        }
    }

    private fun roundMin(sec: Long) = if (sec >= 120) (sec + 30) / 60 * 60 else sec
}
