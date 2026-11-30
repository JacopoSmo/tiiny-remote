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
        return when {
            kind == "math153" -> math153(text)
            kind == "extract" -> extract(text)
            kind == "bullets3" -> bullets3(text)
            kind.startsWith("number=") -> number(text, kind.removePrefix("number="))
            kind.startsWith("json=") -> json(text, kind.removePrefix("json="))
            kind.startsWith("bullets=") -> bullets(text, kind.removePrefix("bullets="))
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

    /** The answer given (as for the train: bold, else with "min", else the last number) must be [want]. */
    private fun number(t0: String, want: String): Pair<Int, String> {
        val t = t0.replace(Regex("(?<=\\d)['’,](?=\\d{3})"), "")
        val num = Regex("\\d+(?:\\.\\d+)?")
        val bold = Regex("\\*\\*([^*]*)\\*\\*").findAll(t).mapNotNull { m -> num.findAll(m.groupValues[1]).lastOrNull()?.value }.lastOrNull()
        val withUnit = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:min|Min)").findAll(t).lastOrNull()?.groupValues?.get(1)
        val all = num.findAll(t).map { it.value }.toList()
        val given = bold ?: withUnit ?: all.lastOrNull()
        return when {
            given == want -> 10 to "$want, right (checked by the app)"
            want in all -> 5 to "$want appears, but the answer given is $given (checked by the app)"
            else -> 2 to "wrong: ${given ?: "no number"}, not $want (checked by the app)"
        }
    }

    /** Exact JSON: [want]'s keys with their values (texts compared without case; lists as sets); 2 off per wrong key. */
    private fun json(t: String, want: String): Pair<Int, String> {
        val start = t.indexOf('{')
        val end = t.lastIndexOf('}')
        if (start !in 0 until end) return 1 to "no JSON (checked by the app)"
        val o = try {
            JSONObject(t.substring(start, end + 1))
        } catch (e: Exception) {
            return 2 to "JSON that doesn't parse (checked by the app)"
        }
        val w = JSONObject(want)
        fun norm(v: Any?): Any? = when (v) {
            is JSONArray -> (0 until v.length()).map { norm(v.opt(it)) }.toSet()
            is Number -> v.toDouble()
            null, JSONObject.NULL -> null
            else -> v.toString().trim().lowercase().toDoubleOrNull() ?: v.toString().trim().lowercase()
        }
        var score = 10
        val wrong = ArrayList<String>()
        if ((t.substring(0, start) + t.substring(end + 1)).replace(Regex("```(json)?"), "").isNotBlank() || "```" in t) { score -= 1; wrong.add("text around the JSON") }
        for (k in w.keys()) if (norm(o.opt(k)) != norm(w.opt(k))) { score -= 2; wrong.add(k) }
        if (o.keys().asSequence().any { !w.has(it) }) { score -= 1; wrong.add("extra keys") }
        return score.coerceIn(1, 10) to (if (wrong.isEmpty()) "all values right, only JSON" else "wrong or missing: " + wrong.joinToString(", ")) + " (checked by the app)"
    }

    /** "N,W,word": exactly N bullet points, each at most W words and with [word] in it, nothing else. */
    private fun bullets(t: String, spec: String): Pair<Int, String> {
        val (n, w, word) = spec.split(',').let { Triple(it[0].toInt(), it[1].toInt(), it.getOrElse(2) { "" }.lowercase()) }
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bullet = Regex("^([-*•–]|\\d+[.)])\\s+")
        val points = lines.filter { bullet.containsMatchIn(it) }
        if (points.isEmpty()) return 2 to "no bullet points (checked by the app)"
        val others = lines.size - points.size
        fun words(p: String) = p.replace(bullet, "").replace(Regex("[*_`]"), "").split(Regex("\\s+")).count { x -> x.any { it.isLetterOrDigit() } }
        val long = points.count { words(it) > w }
        val without = if (word.isBlank()) 0 else points.count { word !in it.lowercase() }
        var score = 10
        val wrong = ArrayList<String>()
        if (points.size != n) { score = minOf(score, 4); wrong.add("${points.size} points, not $n") }
        if (others > 0) { score = minOf(score, 4); wrong.add("$others line${if (others > 1) "s" else ""} besides the points") }
        if (long > 0) { score -= 2 * long; wrong.add("$long over $w words") }
        if (without > 0) { score -= without; wrong.add("$without without \"$word\"") }
        return score.coerceIn(1, 10) to (if (wrong.isEmpty()) "as asked" else wrong.joinToString(", ")) + " (checked by the app)"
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

/**
 * The Quality set's harder tasks with one right answer, made by the app itself, so the answer is right by
 * construction (no model can get it wrong for everyone): a longer journey to work out, a booking with changes to
 * extract, a list with more rules. New numbers and names with each set ([seed]).
 */
object QualityGen {
    fun tasks(seed: Long): List<QualityTask> {
        val r = java.util.Random(seed)
        return listOf(journey(r), booking(r), list(r))
    }

    private fun hm(min: Int) = "%d:%02d".format(min / 60, min % 60)

    private fun journey(r: java.util.Random): QualityTask {
        val start = (6 * 60) + r.nextInt(5 * 60)
        val stops = 3 + r.nextInt(4)
        val stopMin = 2 + r.nextInt(4)
        val delay = 5 + r.nextInt(16)
        val change = 8 + r.nextInt(15)
        val planned = 150 + r.nextInt(150)
        val arrive = start + planned + delay
        // Moving: from leaving to arriving, less the stops, the change of trains and the delay spent standing.
        val moving = planned + delay - stops * stopMin - change - delay
        val prompt = "A train leaves at ${hm(start)} and should arrive at ${hm(start + planned)}. On the way it stops $stops times for " +
            "$stopMin minutes each, and the passengers change trains once, waiting $change minutes on the platform. Because of a " +
            "signal fault it stands still for $delay extra minutes and arrives at ${hm(arrive)}. For how many minutes in total is a " +
            "passenger actually moving? Show the steps and give the final answer in minutes."
        return QualityTask(
            "q_journey", "Arithmetic (harder)", prompt,
            "Right answer: $moving minutes (${hm(arrive)} − ${hm(start)} = ${planned + delay} min, minus $stops × $stopMin min of stops, " +
                "$change min of changing and $delay min standing still).",
            1200, check = "number=$moving",
        )
    }

    private fun booking(r: java.util.Random): QualityTask {
        val first = listOf("Lena", "Marco", "Sofia", "Jonas", "Elif", "Tomás", "Anika", "Pavel").let { it[r.nextInt(it.size)] }
        val last = listOf("Brunner", "Keller", "Moretti", "Novak", "Schmid", "Okafor", "Lindqvist").let { it[r.nextInt(it.size)] }
        val other = listOf("Ruth", "Dario", "Ines", "Felix").let { it[r.nextInt(it.size)] }
        val month = 1 + r.nextInt(12)
        val day1 = 3 + r.nextInt(20)
        val day2 = day1 + 2 + r.nextInt(5)
        val people = 4 + r.nextInt(6)
        val words = listOf("four", "five", "six", "seven", "eight", "nine")[people - 4]
        val allergy = listOf("shellfish", "lactose", "sesame", "eggs").let { it[r.nextInt(it.size)] }
        val monthName = java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        val prompt = "Extract the booking as JSON with exactly these keys: name, date (YYYY-MM-DD), people (a number), allergies (a list). " +
            "Only JSON, nothing around it.\n\nText: \"Hello, this is $other calling for my colleague $first $last. She booked a table for " +
            "$monthName $day1, 2027, for ${people - 2} people, but please move it to $monthName $day2 and make it $words of us in the end. " +
            "One guest can't eat $allergy, and nobody needs anything else. My own name doesn't matter for the booking.\""
        val want = JSONObject().put("name", "$first $last").put("date", "2027-%02d-%02d".format(month, day2))
            .put("people", people).put("allergies", org.json.JSONArray().put(allergy))
        return QualityTask(
            "q_booking", "Data extraction (harder)", prompt,
            "Exactly: $want (the moved date and the final number count; the caller's name doesn't).",
            500, check = "json=$want",
        )
    }

    private fun list(r: java.util.Random): QualityTask {
        val n = 4 + r.nextInt(3)
        val w = 8 + r.nextInt(4)
        val (topic, word) = listOf("cycling to work" to "bike", "drinking water" to "water", "reading books" to "read", "sleeping well" to "sleep")
            .let { it[r.nextInt(it.size)] }
        val prompt = "Give exactly $n reasons for $topic, as bullet points. Each point at most $w words, and each must contain the " +
            "word \"$word\". Nothing else: no title, no introduction, no closing line."
        return QualityTask(
            "q_list", "Following instructions (harder)", prompt,
            "Exactly $n bullet points, each at most $w words and with \"$word\" in it, nothing else.",
            400, check = "bullets=$n,$w,$word",
        )
    }
}
