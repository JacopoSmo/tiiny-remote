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
        "image" to 60.0, "video" to 120.0, "music" to 3.0, "speech" to 2.0,
    )

    /** What kind of work [spec] is (the key its time is learnt under) and how many units of it. */
    fun units(kind: String, spec: JSONObject): Pair<String, Double> = when (kind) {
        "speed" -> "speed" to ((spec.optJSONArray("pairs")?.length() ?: 1) * spec.optInt("runs", 1)).toDouble()
        "quality" -> {
            val tasks = spec.optJSONArray("tasks")
            val n = tasks?.length() ?: 1
            val checked = tasks != null && (0 until n).all { tasks.optJSONObject(it)?.has("check") == true }
            (if (checked) "quality-checked" else "quality") to ((spec.optJSONArray("models")?.length() ?: 1) * n).toDouble()
        }
        "temperature", "decision", "memory" -> kind to (spec.optJSONArray("models")?.length() ?: 1).toDouble()
        "image" -> "image" to spec.optInt("count", 1).toDouble()
        "video" -> "video" to (spec.optJSONObject("body")?.let { b -> b.optInt("frames", b.optInt("num_frames", 0)).takeIf { it > 0 }?.let { it / 24.0 } ?: b.optString("seconds").toDoubleOrNull() } ?: 5.0)
        "music" -> "music" to spec.optInt("seconds", 60).toDouble()
        else -> kind to 1.0
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("job_time", Context.MODE_PRIVATE)

    /**
     * Notes what a job sent now is, to learn from it when it's done. [est] (5.8.88): a test's time as the Test page
     * reckons it, model by model (TestTime), so the queue says the same as the page.
     */
    fun sent(ctx: Context, id: String, key: String, units: Double, est: TestTime.Estimate? = null) {
        prefs(ctx).edit().putString("job_$id", "$key|$units" + (est?.let { "|${it.seconds}|${it.measured}|${it.of}" } ?: "")).apply()
    }

    /** The Test page's own estimate kept with the job when it was sent; null: none (not a test, or sent before 5.8.88). */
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

    /** Seconds per unit of [key] work: learnt, or the first guess. */
    fun per(ctx: Context, key: String): Double {
        val p = prefs(ctx)
        return if (p.getInt("n_$key", 0) > 0) p.getFloat("per_$key", 0f).toDouble() else GUESS[key] ?: 60.0
    }

    /** About how long [j] takes, in seconds, and from how many earlier jobs (0: a first guess); null if unknown. */
    fun estimate(ctx: Context, j: NasAgent.NasJob): Pair<Long, Int>? {
        val p = prefs(ctx)
        val note = p.getString("job_${j.id}", null) ?: fromTitle(j) ?: return null
        val key = note.substringBefore('|')
        val units = note.split('|').getOrNull(1)?.toDoubleOrNull() ?: return null
        val n = p.getInt("n_$key", 0)
        val per = if (n > 0) p.getFloat("per_$key", 0f).toDouble() else GUESS[key] ?: return null
        return (per * units).toLong() to n
    }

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
            j.kind == "quality" -> "quality|${n * 8}"
            else -> null
        }
    }

    private fun roundMin(sec: Long) = if (sec >= 120) (sec + 30) / 60 * 60 else sec
}
