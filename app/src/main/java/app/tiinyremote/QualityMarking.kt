package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

// The quality test's marking: the grader's question, its verdicts, and the figures made of them.

/** The labels A, B, C… for [n] answers. */
fun QualityMath.labels(n: Int): List<String> = (0 until n).map { ('A' + it).toString() }

/** The order the answers of [task] are shown in: shuffled with a fixed seed per test, so no model always comes first. */
fun QualityMath.order(models: List<String>, task: String, seed: Long): List<String> =
    models.shuffled(java.util.Random(seed xor task.hashCode().toLong()))

/**
 * The grader's prompt for one task: the rubric, then each answer under its label. The NAS agent builds the same
 * from [GRADE_INTRO] and [GRADE_OUTRO] (sent with the test): both are checked against one example.
 */
fun QualityMath.gradePrompt(task: QualityTask, answers: List<Pair<String, String>>, intro: String = GRADE_INTRO, outro: String = GRADE_OUTRO): String = buildString {
    append(intro)
    append("TASK:\n").append(task.prompt).append("\n\n")
    append("WHAT A GOOD ANSWER DOES:\n").append(task.rubric).append("\n\n")
    for ((label, text) in answers) {
        append("=== ANSWER ").append(label).append(" ===\n")
        // A long answer is shown to 6,000 characters, and the grader is told so (5.8.31; the NAS agent the same
        // words from 2.9.12): an answer that seemed to stop mid-sentence was graded as unfinished.
        val shown = text.ifBlank { "(no answer)" }
        append(shown.take(6000)).append(if (shown.length > 6000) GRADE_CUT else "").append("\n\n")
    }
    append(outro)
}

/**
 * Reads the grader's reply: label → (score 1–10, the short reason). JSON first (anywhere in the reply, after any
 * thinking); else lines like "A: 7". Scores outside 1–10 are clamped; labels not in [labels] are ignored.
 */
fun QualityMath.parseVerdict(reply: String, labels: List<String>): Map<String, Pair<Double, String>> {
    val text = reply.withoutThinking()
    val out = LinkedHashMap<String, Pair<Double, String>>()
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start in 0 until end) try {
        val o = JSONObject(text.substring(start, end + 1))
        for (l in labels) {
            val v = o.opt(l) ?: continue
            val (score, why) = when (v) {
                is JSONObject -> v.optDouble("score") to v.optString("why")
                is Number -> v.toDouble() to ""
                else -> v.toString().toDoubleOrNull() to ""
            }
            if (score != null && !score.isNaN()) out[l] = score.coerceIn(1.0, 10.0) to why
        }
    } catch (_: Exception) {
    }
    // JSON that doesn't parse: most often a reason quoting the answer with unescaped quotes ("why": "nutzt "Sie"
    // korrekt"), as in every grade of the German letter. Each label's score is still plain to read.
    if (out.isEmpty()) for (l in labels) {
        Regex(""""$l"\s*:\s*(?:\{[^{}]*?"score"\s*:\s*)?"?(\d{1,2}(?:\.\d+)?)""").find(text)?.let { m ->
            val why = Regex(""""why"\s*:\s*"(.*?)"\s*[,}]""", RegexOption.DOT_MATCHES_ALL)
                .find(text, m.range.last)?.groupValues?.get(1).orEmpty().take(300)
            out[l] = m.groupValues[1].toDouble().coerceIn(1.0, 10.0) to why
        }
    }
    if (out.isEmpty()) for (l in labels) {
        Regex("""(?m)^\W*(?:answer\s+)?$l\W{0,3}[:=\-–]\s*(\d{1,2}(?:\.\d)?)""", RegexOption.IGNORE_CASE).find(text)?.let {
            out[l] = it.groupValues[1].toDouble().coerceIn(1.0, 10.0) to ""
        }
    }
    return out
}

/** Every model's grades from what the test brought back, best first. */
fun QualityMath.analyze(raw: QualityRaw, tasks: List<QualityTask> = TASKS): List<QualityScore> {
    val models = raw.answers.map { it.model }.distinct()
    val per = models.associateWith { LinkedHashMap<String, Double>() }
    val notes = models.associateWith { LinkedHashMap<String, String>() }
    for (task in tasks) {
        val shown = raw.order[task.id] ?: continue
        val reply = raw.verdicts[task.id] ?: continue
        val labels = labels(shown.size)
        val got = parseVerdict(reply, labels)
        for ((i, m) in shown.withIndex()) {
            val answered = raw.answers.firstOrNull { it.task == task.id && it.model == m }?.text?.isNotBlank() == true
            val g = got[labels[i]]
            // No answer is "not answered", in every task (5.8.31; in tasks the app checks since 5.8.28): it counted as
            // grade 1 where a grader marks the answers, so a model that couldn't be loaded, or whose request failed,
            // stood in the statistics with about 1 of 10 as if it had answered badly. It has no grade for that task and
            // is offered again with the test's missing answers. An answer the grader skipped stays ungraded as before.
            per[m]?.set(task.id, if (!answered) Double.NaN else g?.first ?: Double.NaN)
            if (g != null && g.second.isNotBlank()) notes[m]?.set(task.id, g.second)
        }
    }
    return models.map { m ->
        val scores = per.getValue(m)
        val valid = scores.values.filter { !it.isNaN() }
        val secs = raw.answers.filter { it.model == m && it.text.isNotBlank() && it.text != NOT_ASKED }.map { it.secs }
        QualityScore(m, scores, if (valid.isEmpty()) Double.NaN else valid.average(), if (secs.isEmpty()) Double.NaN else secs.average(), notes.getValue(m))
    }.sortedByDescending { if (it.average.isNaN()) -1.0 else it.average }
}

fun QualityMath.records(raw: QualityRaw, at: Long, by: String, tasks: List<QualityTask> = TASKS): List<QualityRecord> =
    graded(raw, tasks).map { (s, judge) ->
        QualityRecord(at, s.model, judge, s.average, s.secs, s.perTask, by, set = raw.set, toolRule = true,
            // Only for tasks that have a mark, each cut to WHY_MOST: a reason is a line, not an essay.
            whys = s.notes.filterKeys { s.perTask[it]?.isNaN() == false }.mapValues { it.value.trim().take(WHY_MOST) }.filterValues { it.isNotBlank() })
    }

/**
 * Each model's grades and who graded them: the grader's own answers by the second grader where there is one
 * (else by itself, as before), everyone else's by the grader.
 */
fun QualityMath.graded(raw: QualityRaw, tasks: List<QualityTask> = TASKS): List<Pair<QualityScore, String>> {
    val first = analyze(raw, tasks)
    if (raw.verdicts2.isEmpty() && raw.judges.isEmpty()) return first.map { it to raw.judgeName }
    // Per task: a model's answer to a task it grades itself comes from the second grader's verdict, if there is one.
    val second = analyze(raw.copy(verdicts = raw.verdicts + raw.verdicts2), tasks).associateBy { it.model }
    val graded = tasks.filter { it.check.isBlank() }.map { it.id }
    return first.map { s ->
        val own = tasks.map { it.id }.filter { t -> raw.graderOf(t) == s.model && raw.verdicts2[t].orEmpty().isNotBlank() }
        val per = LinkedHashMap(s.perTask)
        for (t in own) second[s.model]?.perTask?.get(t)?.let { per[t] = it }
        // The reason goes with the mark: for its own tasks the second grader's.
        val notes = s.notes + own.mapNotNull { t -> second[s.model]?.notes?.get(t)?.let { t to it } }
        val valid = per.values.filter { !it.isNaN() }
        val by = graded.filter { !per[it].let { v -> v == null || v.isNaN() } }
            .map { t -> if (t in own) raw.grader2Of(t) else raw.graderOf(t) }.distinct()
        s.copy(perTask = per, average = if (valid.isEmpty()) Double.NaN else valid.average(), notes = notes) to
            (by.singleOrNull() ?: if (by.isEmpty()) raw.judgeName else PER_TASK)
    }.sortedByDescending { if (it.first.average.isNaN()) -1.0 else it.first.average }
}

/** The text shown after a test: each model's average, best first, and who graded. */
fun QualityMath.summary(raw: QualityRaw, tasks: List<QualityTask> = TASKS): String {
    val scored = graded(raw, tasks)
    val scores = scored.map { it.first }
    val self = scores.any { it.model == raw.judgeName }
    val second = scored.firstOrNull { it.first.model == raw.judgeName && it.second != raw.judgeName }?.second
    return scores.joinToString("\n") { s ->
        "${s.model}: ${if (s.average.isNaN()) "—" else SpeedMath.f(s.average)} of 10" +
            (if (s.secs.isNaN()) "" else " · ${SpeedMath.f(s.secs)} s per answer")
    } + if (allChecked(tasks)) "\nChecked by the app (each task has one right answer)." else if (raw.judges.values.any { it != raw.judgeName })
        "\nGraded per task by the model best at it: " + tasks.filter { it.check.isBlank() && raw.verdicts[it.id] != null }
            .groupBy { raw.graderOf(it.id) }.entries.joinToString("; ") { (g, l) -> "$g (${l.joinToString(", ") { it.title }})" } +
            (if (selfGraded(raw, tasks)) ". A grader without a second one graded its own answer: read those with care." else
                ". A grader's own answer was graded by the second best at that task.") else
        "\nGraded by ${raw.judgeName}" + when {
            second != null -> "; its own answers by $second, so no model graded itself."
            self -> " (it graded its own answers too, not knowing which were its own: read its score with care)."
            else -> "."
        }
}

// How the NAS agent hands back what it got.
fun QualityMath.rawJson(r: QualityRaw): JSONObject = JSONObject().put("judge", r.judgeName).put("set", r.set)
    .put("answers", JSONArray(r.answers.map {
        JSONObject().put("task", it.task).put("model", it.model).put("text", it.text).putNum("secs", it.secs).apply { if (it.noThink) put("no_think", true); if (it.doubleRoom) put("double_room", true); if (it.cut) put("cut", true) }
    }))
    .put("order", JSONObject().apply { r.order.forEach { (k, v) -> put(k, JSONArray(v)) } })
    .put("verdicts", JSONObject().apply { r.verdicts.forEach { (k, v) -> put(k, v) } })
    .apply {
        if (r.judge2Name.isNotBlank()) put("judge2", r.judge2Name)
        if (r.verdicts2.isNotEmpty()) put("verdicts2", JSONObject().apply { r.verdicts2.forEach { (k, v) -> put(k, v) } })
        if (r.judges.isNotEmpty()) put("judges", JSONObject(r.judges as Map<*, *>))
        if (r.judges2.isNotEmpty()) put("judges2", JSONObject(r.judges2 as Map<*, *>))
    }

fun QualityMath.raw(o: JSONObject): QualityRaw {
    val a = o.optJSONArray("answers") ?: JSONArray()
    val ord = o.optJSONObject("order") ?: JSONObject()
    val ver = o.optJSONObject("verdicts") ?: JSONObject()
    return QualityRaw(
        o.optString("judge"),
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { QualityAnswer(it.optString("task"), it.optString("model"), it.optString("text"), it.optDouble("secs"), it.optBoolean("no_think"), it.optBoolean("double_room"), it.optBoolean("cut")) } },
        ord.keys().asSequence().associateWith { k -> ord.optJSONArray(k)?.let { l -> (0 until l.length()).map { l.optString(it) } } ?: emptyList() },
        ver.keys().asSequence().associateWith { ver.optString(it) },
        o.optString("set", REFERENCE_1).ifBlank { REFERENCE_1 },
        o.optString("judge2"),
        o.optJSONObject("verdicts2")?.let { v -> v.keys().asSequence().associateWith { v.optString(it) } } ?: emptyMap(),
        o.optJSONObject("judges")?.let { v -> v.keys().asSequence().associateWith { v.optString(it) } } ?: emptyMap(),
        o.optJSONObject("judges2")?.let { v -> v.keys().asSequence().associateWith { v.optString(it) } } ?: emptyMap(),
    )
}

/**
 * The grader graded its own answers (it was among the tested models) and no second grader has graded them yet:
 * that can be done afterwards, from the answers kept, without asking anything again.
 */
fun QualityMath.selfGraded(raw: QualityRaw, tasks: List<QualityTask>): Boolean = tasks.any { t ->
    t.check.isBlank() && raw.verdicts[t.id] != null && raw.verdicts2[t.id].isNullOrBlank() &&
        raw.answers.any { it.model == raw.graderOf(t.id) && it.text.isNotBlank() }
}

/** The tasks [model] answered without thinking (its thinking ran out of room; asked again with it off). */
fun QualityMath.noThinkTasks(raw: QualityRaw, model: String): Set<String> =
    raw.answers.filter { it.model == model && it.noThink && it.text.isNotBlank() }.map { it.task }.toSet()

/** The tasks whose answer by [model] stopped at the task's length limit and was graded as it was. */
fun QualityMath.cutTasks(raw: QualityRaw, model: String): Set<String> =
    raw.answers.filter { it.model == model && it.cut && it.text.isNotBlank() }.map { it.task }.toSet()

/** The tasks [model] answered only with twice the room to think. */
fun QualityMath.doubleRoomTasks(raw: QualityRaw, model: String): Set<String> =
    raw.answers.filter { it.model == model && it.doubleRoom && !it.noThink && it.text.isNotBlank() }.map { it.task }.toSet()

/** The tasks as sent to the NAS agent (so it asks exactly these). */
fun QualityMath.tasksJson(tasks: List<QualityTask> = TASKS): JSONArray = JSONArray(tasks.map {
    JSONObject().put("id", it.id).put("title", it.title).put("prompt", it.prompt).put("rubric", it.rubric).put("max_tokens", it.maxTokens)
        .also { o -> if (it.check.isNotBlank()) o.put("check", it.check); if (it.by.isNotBlank()) o.put("by", it.by) }
        // The image itself for the NAS agent (2.9.40), and what it was made from, to read a kept set back.
        .also { o -> if (it.image.isNotBlank()) o.put("image", QualityImage.url(it.image)).put("image_key", it.image).put("not_asked", NOT_ASKED) }
})

/**
 * One try at thinking (5.8.163, his choice C of 31 Dec 2026), in the Truth test: when the thinking uses up its room,
 * the try with twice the room is left out and the model is asked once without thinking (marked ✱). In the first
 * run three such second tries took 74 minutes and gave no answer, and the two that did answer answered wrong.
 */
fun QualityMath.oneTry(setId: String) = isTruth(setId)

/**
 * At most [most] of [l] per test (Quality, Science, Truth), in the order given (5.9.0): the unfinished runs of the
 * three shared one list of five, so an unfinished Truth run could be pushed out by five newer Quality ones.
 */
fun <T> QualityMath.mostPerTest(l: List<T>, most: Int, set: (T) -> String): List<T> {
    val seen = HashMap<String, Int>()
    return l.filter { (seen.merge(testName(set(it)), 1, Int::plus) ?: 1) <= most }
}

/**
 * The results kept, of [all] (newest first): each model's newest result per set, and its newest with a mark where
 * that is another, stay whatever came since; of the older ones the newest [most] (5.9.0). Until then the newest
 * [most] of all were kept, over the Quality, Science and Truth tests together, so a Truth result of hours could
 * fall out behind newer Quick checks.
 */
fun QualityMath.kept(all: List<QualityRecord>, most: Int): List<QualityRecord> {
    val first = HashSet<Pair<String, String>>()
    val marked = HashSet<Pair<String, String>>()
    var older = 0
    return all.filter { r ->
        val key = r.set to r.model
        val a = first.add(key)
        val b = !r.average.isNaN() && marked.add(key)
        a || b || older++ < most
    }
}

/** The status line and queue slot a set's runs use (5.9.0): one each for the Quality, Science and Truth tests. */
fun QualityMath.lineName(setId: String) = if (isTruth(setId)) "truth" else if (isScience(setId)) "science" else "quality"

/** What a run of a set is called in status and log lines: a Truth run is the "Truth test" (5.8.164), a Science run the "Science test" (5.9.0). */
fun QualityMath.testName(setId: String) = if (isTruth(setId)) "Truth test" else if (isScience(setId)) "Science test" else "Quality test"

/** The grader's opening words for a set: the Truth test's own, else the Quality test's. */
fun QualityMath.gradeIntro(setId: String) = if (isTruth(setId)) TRUTH_INTRO else GRADE_INTRO

/**
 * The models whose newest result among [records] (one set's, with the task ids [tasks]) is from that set as it is
 * today: it holds one at least of the tasks [ADDED] since, where the set has them. One is enough: a model that
 * fails a new task every time is not tested again for ever.
 */
fun QualityMath.complete(records: List<QualityRecord>, tasks: List<String>): Set<String> {
    val added = ADDED.filter { it in tasks }
    return records.groupBy { it.model }.filterValues { l -> added.isEmpty() || l.maxBy { it.at }.perTask.keys.any { it in added } }.keys
}

/** Every task of [tasks] is checked by code: nobody grades. */
fun QualityMath.allChecked(tasks: List<QualityTask>) = tasks.isNotEmpty() && tasks.all { it.check.isNotBlank() }

/** The models whose newest result of a set still has a tool task marked by the rule until 5.8.102. */
fun QualityMath.oldRule(records: List<QualityRecord>): Set<String> =
    records.groupBy { it.model }.values.map { l -> l.maxBy { it.at } }.filter { r -> TOOL_TASKS.any { r.oldToolMark(it) } }.map { it.model }.toSet()

/**
 * A kept Science run as it is asked again (5.8.149): an answer the app couldn't read (no line "ANSWER: <number>",
 * or nothing after the thinking) counts as not given, so "Ask only these again" asks just those questions and the
 * rest of the run stays. A wrong answer stays as it is: asking until the number is right would be no test. So does
 * one that reached the length limit without a result (5.8.150: counted as not solved).
 * Its text goes (the log has said what it was, [ScienceCheck.details]). Other sets come back unchanged.
 */
fun QualityMath.forAgain(raw: QualityRaw): QualityRaw {
    if (!isScience(raw.set)) return raw
    val items = ScienceBank.ITEMS.associateBy { it.taskId }
    return raw.copy(answers = raw.answers.map { a ->
        val i = items[a.task]
        // 5.8.150: an answer cut at the length limit is counted (not solved), so it isn't asked again. One that
        // 5.8.149 had already emptied gets a text again, or it would count as not given.
        if (i != null && a.cut && a.text.isBlank()) a.copy(text = ScienceCheck.OUT_OF_ROOM)
        else if (i == null || a.text.isBlank() || a.text == NOT_ASKED) a
        else when (ScienceCheck.judge(i, a.text, a.cut).outcome) {
            ScienceCheck.Outcome.FORMAT, ScienceCheck.Outcome.NONE -> a.copy(text = "")
            else -> a
        }
    })
}

/**
 * What a test is missing: (model, task) answers that didn't come (an error, a lost Tiiny), and the tasks without a
 * grade. Both empty: nothing to ask again.
 */
fun QualityMath.missing(raw: QualityRaw, tasks: List<QualityTask>): Pair<List<Pair<String, String>>, List<String>> {
    val models = raw.answers.map { it.model }.distinct()
    val answers = models.flatMap { m -> tasks.filter { t -> raw.answers.none { it.model == m && it.task == t.id && it.text.isNotBlank() } }.map { m to it.id } }
    // No grade: none came, or it can't be read for every answer shown (cut off, say).
    val grades = tasks.filter { t ->
        val v = raw.verdicts[t.id]
        val shown = raw.order[t.id] ?: return@filter v.isNullOrBlank()
        // A model that wasn't asked the task (NOT_ASKED) has no grade to wait for.
        val due = shown.count { m -> raw.answers.none { it.model == m && it.task == t.id && it.text == NOT_ASKED } }
        due > 0 && (v.isNullOrBlank() || parseVerdict(v, labels(shown.size)).size < due)
    }.map { it.id }
    return answers to grades
}

/**
 * Too easy: the latest grade of at least three models in this set, and three in four of them at 9 or more. Then
 * the test no longer tells the models apart, and a fresh set helps.
 */
fun QualityMath.tooEasy(latest: List<QualityRecord>): Boolean {
    val graded = latest.filter { !it.average.isNaN() }
    return graded.size >= 3 && graded.count { it.average >= 9.0 } * 4 >= graded.size * 3
}
