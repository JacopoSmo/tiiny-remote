package app.tiinyremote

import org.json.JSONArray

// Gaps: results out of date or incomplete, found and tried once each (the switch on the Test page), and the tests kept
// with missing answers or self-graded. Part of Tests, in its own file.

/**
 * The gaps: Reference and Quality results of models updated since (another version); Reference grades by another
 * grader than today's (the best model by quality; for its own answers the second best), so all compare; speed
 * pairs with "—" columns (measured before code speed and the model's own timings) or with a model updated since.
 * A gap is tried once (a failure doesn't come back every night); an update makes it a new gap.
 */
internal fun Tests.gaps(models: List<ModelInfo>): Tests.Gaps {
    if (knownModels.isEmpty()) knownModels = models.filter { it.isChat }
    val chats = testable(models)
    val tried = json("gaps_tried")
    val seen = json("result_versions")
    // A result without a version noted was measured with the version there now (before 5.4.2 none was noted).
    val seed = HashMap<String, String>()
    fun changed(key: String, now: String): Boolean {
        if (!seen.has(key)) { seed[key] = now; return false }
        return seen.optString(key) != now
    }
    // The Reference is compared by its kept grader (not the day's best): only results by another one are gaps.
    val judge = referenceGrader(models)?.takeIf { j -> prefs.getString("reference_grader", "") == j.testKey }
    val second = judge?.let { j -> bestModels(models).firstOrNull { it.id != j.id } }
    val history = _qualityHistory.value
    fun latest(set: String, m: ModelInfo) = history.filter { it.set == set && it.model == m.testKey && !it.average.isNaN() }.maxByOrNull { it.at }
    val reference = chats.mapNotNull { m ->
        val r = latest(QualityMath.REFERENCE, m) ?: return@mapNotNull null
        val want = if (m.id == judge?.id) second?.testKey else judge?.testKey
        val why = when {
            changed("${QualityMath.REFERENCE}:${m.testKey}", m.versionLabel) -> "ver:${QualityMath.REFERENCE}:${m.testKey}:${m.versionLabel}"
            want != null && r.judge != want -> "grader:${m.testKey}:$want"
            else -> null
        }
        m.takeIf { why != null && !tried.has(why) }
    }
    val qualitySet = _sets.value.firstOrNull()
    val quality = if (qualitySet == null) emptyList() else chats.filter { m ->
        latest(qualitySet.id, m) != null && changed("${qualitySet.id}:${m.testKey}", m.versionLabel) &&
            !tried.has("ver:${qualitySet.id}:${m.testKey}:${m.versionLabel}")
    }
    val rank = chats.withIndex().associate { (i, m) -> m.testKey to i }
    val pairs = _speedHistory.value.groupBy { it.big to it.small }.mapNotNull { (k, l) ->
        val big = chats.firstOrNull { it.testKey == k.first } ?: return@mapNotNull null
        val small = chats.firstOrNull { it.testKey == k.second } ?: return@mapNotNull null
        val r = l.maxBy { it.at }
        val why = when {
            changed("speed:${big.testKey}+${small.testKey}", "${big.versionLabel}|${small.versionLabel}") ->
                "ver:speed:${big.testKey}+${small.testKey}:${big.versionLabel}|${small.versionLabel}"
            r.bigCodeRate.isNaN() || r.bigDecode.isNaN() -> "cols:${big.testKey}+${small.testKey}"
            else -> null
        }
        (big to small).takeIf { why != null && !tried.has(why) }
    }.sortedBy { (b, sm) -> minOf(rank.getValue(b.testKey), rank.getValue(sm.testKey)) }
    noteVersions(seed)
    return Tests.Gaps(reference, quality, pairs)
}

/** The gaps sent: each tried once (the same reasons as [gaps]). Returns the keys, so a job taken out gives them back. */
internal fun Tests.gapsTried(models: List<ModelInfo>, g: Tests.Gaps, which: String): List<String> {
    val tried = json("gaps_tried")
    val before = tried.keys().asSequence().toSet()
    val now = System.currentTimeMillis()
    val judge = referenceGrader(models)
    val second = judge?.let { j -> bestModels(models).firstOrNull { it.id != j.id } }
    when (which) {
        "reference" -> for (m in g.reference) {
            tried.put("ver:${QualityMath.REFERENCE}:${m.testKey}:${m.versionLabel}", now)
            (if (m.id == judge?.id) second else judge)?.let { tried.put("grader:${m.testKey}:${it.testKey}", now) }
        }
        "quality" -> _sets.value.firstOrNull()?.let { q -> for (m in g.quality) tried.put("ver:${q.id}:${m.testKey}:${m.versionLabel}", now) }
        "speed" -> for ((b, sm) in g.pairs) {
            tried.put("ver:speed:${b.testKey}+${sm.testKey}:${b.versionLabel}|${sm.versionLabel}", now)
            tried.put("cols:${b.testKey}+${sm.testKey}", now)
        }
    }
    prefs.edit().putString("gaps_tried", tried.toString()).apply()
    return tried.keys().asSequence().filter { it !in before }.toList()
}

/** The gaps a job was sent for, by its id: taken out of the queue (✕), they're gaps again. */
internal fun Tests.gapsSent(jobId: String, keys: List<String>) {
    val m = json("gaps_jobs")
    m.put(jobId, JSONArray(keys))
    // Only the newest 30 kept: older jobs are long done.
    while (m.length() > 30) m.remove(m.keys().next())
    prefs.edit().putString("gaps_jobs", m.toString()).apply()
}

/** A job taken out of the queue (✕): if Gaps sent it, its gaps aren't "tried" any more. */
internal fun Tests.gapsUntry(jobId: String) {
    val m = json("gaps_jobs")
    val keys = m.optJSONArray(jobId) ?: return
    val tried = json("gaps_tried")
    for (i in 0 until keys.length()) tried.remove(keys.optString(i))
    m.remove(jobId)
    prefs.edit().putString("gaps_tried", tried.toString()).putString("gaps_jobs", m.toString()).apply()
}

/**
 * Gaps' first kind: the tests kept with missing answers (asked again, the models that missed them) or with the
 * grader's own answers graded by itself (graded again by the second, from the answers kept). One per night.
 */
internal fun Tests.incompleteGap(models: List<ModelInfo>): Triple<Tests.LastQuality, List<ModelInfo>, ModelInfo?>? {
    val tried = json("gaps_tried")
    val chats = models.filter { it.isChat }
    for (lq in _incomplete.value.sortedBy { it.at }) {
        if (tried.has("inc:${lq.at}")) continue
        val tasks = taskSet(lq.raw.set).tasks
        val (answers, _) = QualityMath.missing(lq.raw, tasks)
        val (asked, grader) = modelsOf(lq, chats)
        grader ?: continue
        val missingBy = answers.map { it.first }.toSet()
        val ask = asked.filter { it.testKey in missingBy }
        if (ask.isNotEmpty()) return Triple(lq, ask, judge2Of(lq, chats, grader))
        if (QualityMath.selfGraded(lq.raw, tasks)) judge2Of(lq, chats, grader)?.let { return Triple(lq, emptyList(), it) }
    }
    return null
}

/**
 * Gaps' "more room" kind: tasks a model answered without thinking (its thinking ran out of room), asked again with
 * twice the room from the start. The task most models share, up to 4 of them (the recommended first); each model and
 * task tried once. Null: none left.
 */
internal fun Tests.roomGap(models: List<ModelInfo>): Triple<QualitySet, List<ModelInfo>, List<String>>? {
    val tried = json("gaps_tried")
    val chats = testable(models)
    val history = _qualityHistory.value
    for (set in listOfNotNull(_sets.value.firstOrNull(), QualityMath.REFERENCE_SET)) {
        val byTask = LinkedHashMap<String, MutableList<ModelInfo>>()
        for (m in chats) {
            val last = history.filter { it.set == set.id && it.model == m.testKey && !it.average.isNaN() }.maxByOrNull { it.at } ?: continue
            for (t in last.noThink) if (set.tasks.any { it.id == t } && !tried.has(roomKey(set.id, m, t))) byTask.getOrPut(t) { ArrayList() }.add(m)
        }
        val (task, who) = byTask.entries.maxByOrNull { it.value.size }?.toPair() ?: continue
        val ask = who.take(4)
        return Triple(set.copy(tasks = set.tasks.filter { it.id == task }), ask, ask.map { roomKey(set.id, it, task) })
    }
    return null
}

internal fun roomKey(set: String, m: ModelInfo, task: String) = "room:$set:${m.testKey}:$task"
