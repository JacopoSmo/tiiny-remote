package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

/**
 * Tasks with one right answer, graded by the app's code instead of the grader (idea from the Tiiny LLM Lab): faster
 * (no grading at all), the same every time, and the grader doesn't grade its own answers there. The result is
 * written as the grader would ({"A": {"score": 10, "why": "…"}}), so everything after reads it the same way.
 */
object QualityCheck {

    /** Score 1–10 and why, for one answer to a task checked by [kind]; null for an unknown kind. */
    fun score(kind: String, answer: String): Pair<Int, String>? {
        val text = answer.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        if (text.isBlank()) return 1 to "no answer"
        return when (kind) {
            "math153" -> math153(text)
            "extract" -> extract(text)
            "bullets3" -> bullets3(text)
            else -> null
        }
    }

    /**
     * The train: 153 minutes. The answer given is the last number in bold, else the last number followed by
     * "min…" (or "Minuten"), else the last number; 153 only along the way is half right.
     */
    private fun math153(t0: String): Pair<Int, String> {
        val t = t0.replace(Regex("(?<=\\d)['’](?=\\d)"), "")
        val num = Regex("\\d+(?:[.,]\\d+)?")
        val bold = Regex("\\*\\*([^*]*)\\*\\*").findAll(t).mapNotNull { m -> num.findAll(m.groupValues[1]).lastOrNull()?.value }.lastOrNull()
        val withUnit = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:min|Min)").findAll(t).lastOrNull()?.groupValues?.get(1)
        val all = num.findAll(t).map { it.value }.toList()
        val given = bold ?: withUnit ?: all.lastOrNull()
        return when {
            given == "153" -> 10 to "153 minutes, right (checked by the app)"
            "153" in all -> 5 to "153 appears, but the answer given is $given (checked by the app)"
            else -> 2 to "wrong: ${given ?: "no number"}, not 153 (checked by the app)"
        }
    }

    /** The booking: exact JSON. Each wrong or missing value costs 2; anything around the JSON 1 (a code fence too). */
    private fun extract(t: String): Pair<Int, String> {
        val start = t.indexOf('{')
        val end = t.lastIndexOf('}')
        if (start !in 0 until end) return 1 to "no JSON (checked by the app)"
        val o = try {
            JSONObject(t.substring(start, end + 1))
        } catch (e: Exception) {
            return 2 to "JSON that doesn't parse (checked by the app)"
        }
        var score = 10
        val wrong = ArrayList<String>()
        val around = (t.substring(0, start) + t.substring(end + 1)).replace(Regex("```(json)?"), "").isNotBlank()
        if (around || "```" in t) {
            score -= 1
            wrong.add("text or a code fence around the JSON")
        }
        if (o.optString("name").trim() != "Marta Keller") { score -= 2; wrong.add("name") }
        if (o.optString("date").trim() != "2026-03-14") { score -= 2; wrong.add("date") }
        if (o.optString("people").trim().toDoubleOrNull() != 5.0) { score -= 2; wrong.add("people") }
        val allergies = (o.opt("allergies") as? JSONArray)?.let { a -> (0 until a.length()).map { a.optString(it).lowercase() } }
        if (allergies == null) { score -= 2; wrong.add("allergies (no list)") }
        else {
            if (allergies.none { "nut" in it }) { score -= 1; wrong.add("nuts") }
            if (allergies.none { "gluten" in it }) { score -= 1; wrong.add("gluten") }
            if (allergies.size > 2) { score -= 1; wrong.add("extra allergies") }
        }
        val extra = o.keys().asSequence().filter { it !in setOf("name", "date", "people", "allergies") }.toList()
        if (extra.isNotEmpty()) { score -= 1; wrong.add("extra keys") }
        return score.coerceIn(1, 10) to (if (wrong.isEmpty()) "all four values right, only JSON" else "wrong or missing: " + wrong.joinToString(", ")) + " (checked by the app)"
    }

    /** Walking: exactly three bullet points, each at most 10 words, nothing else. */
    private fun bullets3(t: String): Pair<Int, String> {
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bullet = Regex("^([-*•–]|\\d+[.)])\\s+")
        val points = lines.filter { bullet.containsMatchIn(it) }
        val others = lines.size - points.size
        val long = points.count { p -> p.replace(bullet, "").replace(Regex("[*_`]"), "").split(Regex("\\s+")).count { w -> w.any { it.isLetterOrDigit() } } > 10 }
        if (points.isEmpty()) return 2 to "no bullet points (checked by the app)"
        var score = 10
        val wrong = ArrayList<String>()
        if (points.size != 3) { score = minOf(score, 4); wrong.add("${points.size} points, not 3") }
        if (others > 0) { score = minOf(score, 4); wrong.add("$others line${if (others > 1) "s" else ""} besides the points") }
        if (long > 0) { score -= 2 * long; wrong.add("$long point${if (long > 1) "s" else ""} over 10 words") }
        return score.coerceIn(1, 10) to (if (wrong.isEmpty()) "three points, short, nothing else" else wrong.joinToString(", ")) + " (checked by the app)"
    }

    /** The verdict for one checked task, as the grader would write it: each label with its score and why. */
    fun verdict(task: QualityTask, shown: List<String>, answers: List<QualityAnswer>): String {
        val labels = QualityMath.labels(shown.size)
        val o = JSONObject()
        for ((i, m) in shown.withIndex()) {
            val a = answers.firstOrNull { it.task == task.id && it.model == m }?.text.orEmpty()
            val (score, why) = score(task.check, a) ?: continue
            o.put(labels[i], JSONObject().put("score", score).put("why", why))
        }
        return o.toString()
    }

    /** [raw] with every checked task graded by code (also when a NAS agent before 2.4 had its grader do it). */
    fun apply(raw: QualityRaw, tasks: List<QualityTask>): QualityRaw {
        val checked = tasks.filter { it.check.isNotBlank() && score(it.check, "x") != null }
        if (checked.isEmpty()) return raw
        val models = raw.answers.map { it.model }.distinct()
        val order = raw.order.toMutableMap()
        val verdicts = raw.verdicts.toMutableMap()
        for (t in checked) {
            if (raw.answers.none { it.task == t.id }) continue
            val shown = order[t.id] ?: models.also { order[t.id] = it }
            verdicts[t.id] = verdict(t, shown, raw.answers)
        }
        return raw.copy(order = order, verdicts = verdicts)
    }
}
