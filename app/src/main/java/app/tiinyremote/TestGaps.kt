package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

// Gaps: results out of date or incomplete, found and tried once each (the switch on the Tests page), and the tests kept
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
    return Tests.Gaps(reference, quality, pairs, updatedGaps(models, GapFacts(
        seen = { k -> seen.optString(k).takeIf { seen.has(k) } }, tried = { tried.has(it) }, updatedAt = { ModelFresh.updated(it) },
        translate = _translateHistory.value.map { it.id }.toSet(), temperature = _tempHistory.value.map { it.id }.toSet(),
        decision = _decisionHistory.value.map { it.id }.toSet(),
        reuse = _reuseHistory.value.groupBy { it.id }.mapValues { (_, l) -> l.maxOf { it.at } },
        memory = _memHistory.value.groupBy { it.id }.mapValues { (_, l) -> l.maxOf { it.at } },
        noProse = noProse(_translateHistory.value, TranslateTexts.PROSE.keys, TranslateTexts.MARKED),
    )))
}

/** The five kinds of test whose results Gaps runs again after a model update (5.8.105), in the order they're sent. */
internal val GAP_KINDS = listOf("decision", "memory", "reuse", "temperature", "translate")

/** How many models go into one job of [kind] (Translate and Temperature take minutes a model). */
internal fun gapBlock(kind: String) = when (kind) { "translate", "temperature" -> 4; "decision" -> 9; else -> 8 }

/**
 * What [updatedGaps] goes by. [seen]: the model version kept with a result ("translate:<model>"), null when none was.
 * [translate], [temperature], [decision]: the models (ids) with a result. [reuse], [memory]: each model's newest
 * result (ms); these two carry no version, so they go by when the model was seen updated ([updatedAt], 0: never).
 */
internal class GapFacts(
    val seen: (String) -> String?, val tried: (String) -> Boolean, val updatedAt: (String) -> Long,
    val translate: Set<String>, val temperature: Set<String>, val decision: Set<String>,
    val reuse: Map<String, Long>, val memory: Map<String, Long>,
    /** 5.8.111: the models (ids) with a Translate result from a language that has a prose passage now, but no prose mark. */
    val noProse: Set<String> = emptySet(),
)

/** "Translate", as the kinds are called on the Tests page. */
internal fun gapWord(kind: String) = kind.replaceFirstChar { it.uppercase() }

internal fun gapTitle(kind: String, n: Int) = "Gaps · ${gapWord(kind)} ${if (kind == "reuse") "check" else "test"}, " + count(n, "updated model")

/** One job of an updated-model gap: its kind, title, what the NAS is sent, and the models in it. */
internal class GapJob(val kind: String, val title: String, val spec: JSONObject, val models: List<ModelInfo>)

/**
 * The jobs for the models updated since their result ([Tests.Gaps.updated]), in blocks of [gapBlock]. Translate: each
 * model again in the languages its own results are in (else the ones chosen on the Tests page), marked by the
 * Translate test's grader; without a grader no Translate job.
 */
internal fun Tests.updatedJobs(models: List<ModelInfo>, g: Tests.Gaps): List<GapJob> {
    val out = ArrayList<GapJob>()
    for (kind in GAP_KINDS) {
        val l = g.updated[kind].orEmpty()
        if (kind == "translate") {
            val judge = translateGrader(models) ?: continue
            val byLangs = l.groupBy { m ->
                _translateHistory.value.filter { it.id == m.id }.flatMap { listOf(it.from, it.to) }.distinct()
                    .filter { it in TranslateTexts.TEXTS }.sorted().take(TranslateTest.MOST).takeIf { it.size >= 2 } ?: translateLangs()
            }
            // "updated model" only where every model of the block was updated; a missing prose mark is no update (5.8.111).
            val seen = json("result_versions")
            fun updated(m: ModelInfo) = seen.has("translate:${m.testKey}") && seen.optString("translate:${m.testKey}") != m.versionLabel
            for ((langs, ms) in byLangs) for (b in ms.chunked(gapBlock(kind))) {
                out += GapJob(kind, if (b.all { updated(it) }) gapTitle(kind, b.size) else "Gaps · Translate test, " + count(b.size, "model") + " again", TranslateTest.spec(b, judge, secondGrader(models, judge, b) ?: translateSecond(models, judge, b), langs), b)
            }
        } else for (b in l.chunked(gapBlock(kind))) out += GapJob(kind, gapTitle(kind, b.size), when (kind) {
            "decision" -> DecisionTest.spec(b)
            "memory" -> MemoryTest.spec(b)
            "reuse" -> ReuseTest.spec(b)
            else -> TempTest.spec(b)
        }, b)
    }
    return out
}

/** The key a gap of [kind] is tried under: once per version of the model. */
internal fun gapKey(kind: String, m: ModelInfo) = "ver:$kind:${m.testKey}:${m.versionLabel}"

/**
 * The models with a result of each kind from before their update, not tried again yet (5.8.105; until then only the
 * Reference, the Quality set and the speed pairs were run again, and Qwen4-35B-A3B-Uncensored, Z-Image-Turbo and
 * VoxCPM2, updated on 24 Dec 2026, kept their old Translate, Temperature, Reuse and Memory results). A model the list
 * gives no version for is never a gap: unknown isn't old. Memory is every kind of model; the others chat models, the
 * Decision test also the classifiers that still fit beside a chat model.
 */
internal fun updatedGaps(models: List<ModelInfo>, f: GapFacts): Map<String, List<ModelInfo>> {
    fun byVersion(kind: String, m: ModelInfo) = f.seen("$kind:${m.testKey}").let { it != null && it != m.versionLabel }
    fun byTime(at: Long?, m: ModelInfo) = at != null && at < f.updatedAt(m.id)
    val chats = models.filter { it.isChat }
    return GAP_KINDS.associateWith { kind ->
        when (kind) {
            "translate" -> chats.filter { it.id in f.translate && byVersion(kind, it) }
            "temperature" -> chats.filter { it.id in f.temperature && byVersion(kind, it) }
            "decision" -> DecisionTest.candidates(models).filter { it.id in f.decision && DecisionTest.fits(it.npuUsage) && byVersion(kind, it) }
            "reuse" -> chats.filter { byTime(f.reuse[it.id], it) }
            else -> models.filter { byTime(f.memory[it.id], it) }
        }.filter { it.versionLabel.isNotBlank() && !f.tried(gapKey(kind, it)) }.sortedBy { it.name.lowercase() }
    }.let { byKind ->
        // Translate results without a prose mark (5.8.111: eight languages got their passage in 5.8.110): once each.
        val prose = chats.filter { it.id in f.noProse && !f.tried(proseKey(it)) }
        if (prose.isEmpty()) byKind else byKind + ("translate" to (byKind["translate"].orEmpty() + prose).distinctBy { it.id }.sortedBy { it.name.lowercase() })
    }.filterValues { it.isNotEmpty() }
}

/** The key a missing prose mark is tried under: once per model. */
internal fun proseKey(m: ModelInfo) = "prose:translate:${m.testKey}"

/**
 * The models (ids) whose newest Translate result of some direction lacks the prose mark though its source language has
 * a passage ([langs]: those languages).
 */
internal fun noProse(history: List<TranslateRecord>, langs: Set<String>, level: Int): Set<String> =
    history.groupBy { Triple(it.id, it.from, it.to) }.values.map { l -> l.maxBy { it.at } }
        .filter { it.from in langs && it.marks.getOrNull(level)?.isNaN() != false }.map { it.id }.toSet()

/** The gaps sent: each tried once (the same reasons as [gaps]). Returns the keys, so a job taken out gives them back. */
internal fun Tests.gapsTried(models: List<ModelInfo>, g: Tests.Gaps, which: String): List<String> {
    val tried = json("gaps_tried")
    val before = tried.keys().asSequence().toSet()
    val now = System.currentTimeMillis()
    // The kept grader only, as gaps() reckons (5.8.114): another one's key marked here could hide a later grader gap.
    val judge = referenceGrader(models)?.takeIf { j -> prefs.getString("reference_grader", "") == j.testKey }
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
        else -> for (m in g.updated[which].orEmpty()) {
            tried.put(gapKey(which, m), now)
            if (which == "translate") tried.put(proseKey(m), now)
        }
    }
    prefs.edit().putString("gaps_tried", tried.toString()).apply()
    return tried.keys().asSequence().filter { it !in before }.toList()
}

/** The gaps a job was sent for, by its id: taken out of the queue (✕), they're gaps again. */
internal fun Tests.gapsSent(jobId: String, keys: List<String>) {
    val m = json("gaps_jobs")
    m.put(jobId, JSONArray(keys))
    // Only the newest 60 kept (more than the NAS queue's 50): older jobs are long done.
    while (m.length() > 60) m.remove(m.keys().next())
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
        // A Science run is asked again by hand only (5.8.149): one of its questions can take an hour a model.
        if (QualityMath.isApart(lq.raw.set)) continue // the Truth test's likewise (5.8.161)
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

/** A model owing renewed tasks, sent: tried once per renewal (another renewal is a new gap). */
internal fun Tests.renewKey(setId: String, m: ModelInfo): String =
    "renew:$setId:${m.testKey}:${renewals(setId).values.maxOfOrNull { it.at } ?: 0L}"

/** The models owing the renewed tasks of the current Quality set and not sent them yet. */
internal fun Tests.renewOwed(models: List<ModelInfo>): Pair<QualitySet, List<ModelInfo>>? {
    val part = _sets.value.firstOrNull()?.let { set -> renewedSet(set.id) } ?: return null
    val owed = renewals(part.id).values.flatMap { it.owed }.toSet()
    val tried = json("gaps_tried")
    // Sent within 2 days: waits for that job. After that, still owed (the job failed or ran out of night): sent again,
    // as renewed tasks always were until graded.
    val since = System.currentTimeMillis() - 2 * 24 * 3600_000L
    return part to models.filter { it.isChat && it.testKey in owed && tried.optLong(renewKey(part.id, it), 0L) < since }
}

// ---------- every gap at once (Test automations → Gaps: Check for gaps, All gaps now, All gaps tonight) ----------

/**
 * Every open gap, in the blocks Gaps sends them in: renewed Quality-set tasks (4 models a block), the kept tests'
 * missing answers (one test a block), tasks answered without thinking (one task, 4 models a block), Reference (8),
 * Quality (4) and speed pairs (8). [seconds]: about how long all of it takes, from the jobs that finished.
 */
data class GapPlan(
    val renewed: Int = 0, val incomplete: Int = 0, val room: Int = 0, val reference: Int = 0, val quality: Int = 0,
    val pairs: Int = 0, val blocks: Int = 0, val seconds: Long = 0,
    /** 5.8.105: models updated since their result, by kind of test ([GAP_KINDS]). */
    val updated: Map<String, Int> = emptyMap(),
) {
    val open get() = renewed + incomplete + room + reference + quality + pairs + updated.values.sum()

    fun summary(): String = if (open == 0) "No gaps open." else "$open open in ${count(blocks, "block")}: " + listOfNotNull(
        renewed.takeIf { it > 0 }?.let { "$it renewed" },
        incomplete.takeIf { it > 0 }?.let { "${count(it, "kept test")}" },
        room.takeIf { it > 0 }?.let { "$it more room" },
        reference.takeIf { it > 0 }?.let { "$it Reference" },
        quality.takeIf { it > 0 }?.let { "$it Quality" },
        pairs.takeIf { it > 0 }?.let { "${count(it, "speed pair")}" },
        *GAP_KINDS.mapNotNull { k -> updated[k]?.takeIf { it > 0 }?.let { "$it ${gapWord(k)}" } }.toTypedArray(),
    ).joinToString(", ") + "; about ${Tools.fmtDuration(seconds)}."
}

/** A kept test's work, guessed: about 4 models × 8 tasks, half of it missing (in quality units). */
private const val KEPT_TEST_UNITS = 16.0

/** The kept tests with something to do (answers missing, or self-graded with a second grader there), not tried yet. */
private fun Tests.incompleteCount(models: List<ModelInfo>): Int {
    val tried = json("gaps_tried")
    val chats = models.filter { it.isChat }
    return _incomplete.value.count { lq ->
        if (tried.has("inc:${lq.at}") || QualityMath.isApart(lq.raw.set)) return@count false // Science: by hand only
        val tasks = taskSet(lq.raw.set).tasks
        val (asked, grader) = modelsOf(lq, chats)
        grader ?: return@count false
        val missingBy = QualityMath.missing(lq.raw, tasks).first.map { it.first }.toSet()
        asked.any { it.testKey in missingBy } || QualityMath.selfGraded(lq.raw, tasks) && judge2Of(lq, chats, grader) != null
    }
}

/** Tasks answered without thinking, not tried again yet: per set and task, the models. */
private fun Tests.roomGroups(models: List<ModelInfo>): List<Pair<QualitySet, List<ModelInfo>>> {
    val tried = json("gaps_tried")
    val chats = testable(models)
    val history = _qualityHistory.value
    val out = ArrayList<Pair<QualitySet, List<ModelInfo>>>()
    for (set in listOfNotNull(_sets.value.firstOrNull(), QualityMath.REFERENCE_SET)) {
        val byTask = LinkedHashMap<String, MutableList<ModelInfo>>()
        for (m in chats) {
            val last = history.filter { it.set == set.id && it.model == m.testKey && !it.average.isNaN() }.maxByOrNull { it.at } ?: continue
            for (t in last.noThink) if (set.tasks.any { it.id == t } && !tried.has(roomKey(set.id, m, t))) byTask.getOrPut(t) { ArrayList() }.add(m)
        }
        for ((task, who) in byTask) out += set.copy(tasks = set.tasks.filter { it.id == task }) to who
    }
    return out
}

/** What "All gaps" would send, counted (Check for gaps); nothing is sent or marked. */
fun Tests.gapPlan(models: List<ModelInfo>): GapPlan {
    val g = gaps(models)
    val renewedModels = renewOwed(models)
    val inc = incompleteCount(models)
    val rooms = roomGroups(models)
    val q = _sets.value.firstOrNull()
    val perQ = JobTime.per(app, "quality")
    val runs = Store(app).load().speedRuns
    val seconds = (renewedModels?.let { (part, ask) -> ask.size * part.tasks.size } ?: 0) * perQ +
        inc * KEPT_TEST_UNITS * perQ + rooms.sumOf { it.second.size } * perQ * 2 +
        g.reference.size * QualityMath.REFERENCE_SET.tasks.size * perQ + g.quality.size * (q?.tasks?.size ?: 8) * perQ +
        g.pairs.size * runs * JobTime.per(app, "speed")
    fun blocks(n: Int, size: Int) = (n + size - 1) / size
    // The other tests of models updated since (5.8.105): each job's time as the queue reckons it.
    val more = updatedJobs(models, g)
    val moreSeconds = more.sumOf { j -> JobTime.units(j.kind, j.spec).let { (key, units) -> units * JobTime.per(app, key) } }
    return GapPlan(
        renewedModels?.second?.size ?: 0, inc, rooms.sumOf { it.second.size }, g.reference.size, g.quality.size, g.pairs.size,
        blocks(renewedModels?.second?.size ?: 0, 4) + inc + rooms.sumOf { blocks(it.second.size, 4) } +
            blocks(g.reference.size, 8) + blocks(g.quality.size, 4) + blocks(g.pairs.size, 8) + more.size,
        // Counted from the jobs (5.8.107): Translate gaps without a grader have no job, and showed as open for good.
        (seconds + moreSeconds).toLong(), more.groupBy { it.kind }.mapValues { (_, l) -> l.sumOf { it.models.size } },
    )
}

/**
 * Sends every open gap to the NAS, now or tonight ([whenToRun]), in the blocks of [gapPlan]; each gap is marked
 * tried, as the night's own Gaps does (a block taken out of the queue gives its gaps back). The blocks sent.
 */
fun Tests.sendAllGaps(models: List<ModelInfo>, whenToRun: String): Int {
    val judge = bestModel(models) ?: return 0
    val now = System.currentTimeMillis()
    var sent = 0
    val label = if (whenToRun == "night") queuedSaid() else "sent to the NAS (runs now)"
    try {
        sendAllGapsInner(models, judge, whenToRun, now) { sent++ }
    } catch (e: Exception) {
        // A refusal (the NAS queue holds 50 jobs at most, say): what was sent stays sent, the rest stays open.
        ApiLog.add("Gaps: ${count(sent, "block")} $label; then the NAS refused one (${e.message}): the other gaps stay open", "Test", isProblem = true)
        return sent
    }
    ApiLog.add("Gaps: ${count(sent, "block")} $label", "Test")
    return sent
}

// One gap job of each kind, built one way for "All gaps" and for the nightly pick (5.8.26: each was written out twice,
// and the two had drifted: the nightly one marked a gap tried before the NAS had taken the job). Each returns the
// job's title. A gap is marked tried only once its job was taken: a refusal (a full queue, say) leaves it open; ✕ in
// the queue gives it back.

/** Renewed tasks of the Quality set for [ask] (up to 4), graded by the task's writer. */
internal fun Tests.sendRenewed(part: QualitySet, ask: List<ModelInfo>, models: List<ModelInfo>, judge: ModelInfo, whenToRun: String, now: Long): String {
    val grader = graderFor(part.id, models) ?: judge
    val title = "Gaps · renewed: ${part.tasks.joinToString(", ") { it.title }} · " + count(ask.size, "model")
    val job = NightShift.submit(app, "quality", whenToRun, title, qSpec(ask, grader, part, judge2 = secondGrader(models, grader, ask)))
    val keys = ask.map { renewKey(part.id, it) }
    prefs.edit().putString("gaps_tried", json("gaps_tried").apply { keys.forEach { put(it, now) } }.toString()).apply()
    gapsSent(job.id, keys)
    return title
}

/** What a kept test is missing: answers of [ask], or its grader's own answers by [judge2]. Null: its grader is gone (marked tried). */
internal fun Tests.sendIncomplete(lq: Tests.LastQuality, ask: List<ModelInfo>, judge2: ModelInfo?, models: List<ModelInfo>, whenToRun: String, now: Long): String? {
    val key = "inc:${lq.at}"
    val (_, grader) = modelsOf(lq, models.filter { it.isChat })
    if (grader == null) { prefs.edit().putString("gaps_tried", json("gaps_tried").put(key, now).toString()).apply(); return null }
    rememberIds(ask + grader + listOfNotNull(judge2))
    val title = "Gaps · " + if (ask.isEmpty()) "${grader.name}'s own answers graded by ${judge2!!.name}"
    else count(ask.size, "model") + " asked again (test of ${dayTime(lq.at, java.util.Locale.ENGLISH)})"
    val job = NightShift.submit(app, "quality", whenToRun, title, qSpec(ask, grader, taskSet(lq.raw.set), lq.raw, judge2))
    prefs.edit().putString("gaps_tried", json("gaps_tried").put(key, now).toString()).putLong("quality_again_${job.id}", lq.at).apply()
    gapsSent(job.id, listOf(key))
    return title
}

/** A task answered without thinking, asked again of [ask] with twice the room to think from the start. */
internal fun Tests.sendRoom(part: QualitySet, ask: List<ModelInfo>, keys: List<String>, models: List<ModelInfo>, judge: ModelInfo, whenToRun: String, now: Long): String {
    val task = part.tasks.first()
    val grader = graderFor(part.id, models) ?: judge
    val title = "Gaps · more room: ${task.title} · " + count(ask.size, "model")
    val job = NightShift.submit(app, "quality", whenToRun, title,
        qSpec(ask, grader, part, judge2 = secondGrader(models, grader, ask)).put("think_room", 2 * THINK_ROOM))
    prefs.edit().putString("gaps_tried", json("gaps_tried").apply { keys.forEach { put(it, now) } }.toString())
        .putString("quality_redo_${job.id}", task.id).apply()
    gapsSent(job.id, keys)
    return title
}

private fun Tests.sendAllGapsInner(models: List<ModelInfo>, judge: ModelInfo, whenToRun: String, now: Long, counted: () -> Unit) {
    // Renewed tasks of the Quality set: every model owing them, 4 a block, graded by each task's writer.
    renewOwed(models)?.let { (part, owing) ->
        for (ask in owing.chunked(4)) { sendRenewed(part, ask, models, judge, whenToRun, now); counted() }
    }
    // The kept tests' missing answers (or a grader's own answers by the second): one test a block.
    for (round in 0 until 50) {
        val (lq, ask, judge2) = incompleteGap(models) ?: break
        if (sendIncomplete(lq, ask, judge2, models, whenToRun, now) != null) counted()
    }
    // Tasks answered without thinking: one task, 4 models a block, with twice the room from the start.
    for ((part, who) in roomGroups(models)) for (ask in who.chunked(4)) {
        sendRoom(part, ask, ask.map { roomKey(part.id, it, part.tasks.first().id) }, models, judge, whenToRun, now)
        counted()
    }
    // Reference (8 a block), Quality (4), speed pairs (8).
    val g = gaps(models)
    val rg = referenceGrader(models) ?: judge
    for (ref in g.reference.chunked(8)) {
        val job = NightShift.submit(app, "quality", whenToRun, "Gaps · Reference, " + count(ref.size, "model") + " again",
            qSpec(ref, rg, QualityMath.REFERENCE_SET, judge2 = secondGrader(models, rg, ref)))
        gapsSent(job.id, gapsTried(models, g.copy(reference = ref, quality = emptyList(), pairs = emptyList()), "reference"))
        counted()
    }
    _sets.value.firstOrNull()?.let { q ->
        for (l in g.quality.chunked(4)) {
            val job = NightShift.submit(app, "quality", whenToRun, "Gaps · Quality set, " + count(l.size, "updated model"),
                qSpec(l, judge, q, judge2 = secondGrader(models, judge, l)))
            gapsSent(job.id, gapsTried(models, g.copy(reference = emptyList(), quality = l, pairs = emptyList()), "quality"))
            counted()
        }
    }
    for (l in g.pairs.chunked(8)) {
        val job = NightShift.submit(app, "speed", whenToRun, "Gaps · Speed test, " + count(l.size, "pair") + " again",
            NightShift.speedSpec(l, Store(app).load().speedRuns))
        gapsSent(job.id, gapsTried(models, g.copy(reference = emptyList(), quality = emptyList(), pairs = l), "speed"))
        counted()
    }
    // The other tests of models updated since their result: Decision, Memory, Reuse, Temperature, Translate.
    for (j in updatedJobs(models, g)) { sendUpdated(j, models, whenToRun); counted() }
}

/** One updated-model job to the NAS; its gaps count as tried once it's sent (taken out of the queue, they're gaps again). */
internal fun Tests.sendUpdated(j: GapJob, models: List<ModelInfo>, whenToRun: String) {
    val job = NightShift.submit(app, j.kind, whenToRun, j.title, j.spec)
    gapsSent(job.id, gapsTried(models, Tests.Gaps(emptyList(), emptyList(), emptyList(), mapOf(j.kind to j.models)), j.kind))
}


// ---------- New models (5.8.111) ----------
// Its own switch in Tests by themselves: a model with no result in the Memory test, the Reuse check, the Speed test or
// the Translate test gets it. Gaps is for results out of date; a model never tested is not a gap. Decision, Quality,
// Quick check, Reference and Temperature have switches of their own that take new models.

/** The kinds the switch sends, in the order they're sent. */
internal val NEW_KINDS = listOf("memory", "reuse", "speed", "translate")

/** The key a new model's test of [kind] is tried under: once per version of the model. */
internal fun newKey(kind: String, m: ModelInfo) = "new:$kind:${m.testKey}:${m.versionLabel}"

/**
 * What [newModels] goes by: the models with a result, by kind ([memory], [reuse], [translate]: ids; [speed]: the test
 * keys in any measured pair), what was tried, and the helper a new model is paired with for the Speed test (null: none set).
 */
internal class NewFacts(
    val memory: Set<String>, val reuse: Set<String>, val translate: Set<String>, val speed: Set<String>,
    val tried: (String) -> Boolean, val helper: ModelInfo?,
)

/**
 * The models without a result, by kind. Memory: every kind of model; Reuse and Translate: chat models; Speed: chat
 * models that fit on the NPU beside the helper (together at most 100%), never the helper itself.
 */
internal fun newModels(models: List<ModelInfo>, f: NewFacts): Map<String, List<ModelInfo>> {
    val chats = models.filter { it.isChat }
    return NEW_KINDS.associateWith { kind ->
        when (kind) {
            "memory" -> models.filter { it.id !in f.memory }
            "reuse" -> chats.filter { it.id !in f.reuse }
            "speed" -> f.helper?.let { h -> chats.filter { it.id != h.id && it.testKey !in f.speed && (it.npuUsage ?: 0.0) + (h.npuUsage ?: 0.0) <= 100 } }.orEmpty()
            else -> chats.filter { it.id !in f.translate }
        }.filter { !f.tried(newKey(kind, it)) }.sortedBy { it.name.lowercase() }
    }.filterValues { it.isNotEmpty() }
}

/** The helper set in Settings, if it is a chat model on the Tiiny. */
internal fun Tests.helperModel(models: List<ModelInfo>): ModelInfo? =
    Store(app).load().helperModel.takeIf { it.isNotBlank() }?.let { id -> models.firstOrNull { it.id == id && it.isChat } }

internal fun Tests.newModels(models: List<ModelInfo>): Map<String, List<ModelInfo>> {
    val tried = json("gaps_tried")
    return newModels(models, NewFacts(
        memory = _memHistory.value.map { it.id }.toSet(), reuse = _reuseHistory.value.map { it.id }.toSet(),
        translate = _translateHistory.value.map { it.id }.toSet(),
        speed = _speedHistory.value.flatMap { listOf(it.big, it.small) }.toSet(),
        tried = { tried.has(it) }, helper = helperModel(models),
    ))
}

internal fun newTitle(kind: String, n: Int) = "New models · " + when (kind) {
    "reuse" -> "Reuse check, " + count(n, "model")
    "speed" -> "Speed test, " + count(n, "pair")
    else -> "${gapWord(kind)} test, " + count(n, "model")
}

/** The jobs for [open] ([newModels]), in Gaps' blocks. Translate: the Tests page's languages, its grader; none: no Translate job. */
internal fun Tests.newJobs(models: List<ModelInfo>, open: Map<String, List<ModelInfo>>): List<GapJob> {
    val out = ArrayList<GapJob>()
    for (kind in NEW_KINDS) {
        val l = open[kind].orEmpty()
        when (kind) {
            "memory" -> for (b in l.chunked(gapBlock(kind))) out += GapJob(kind, newTitle(kind, b.size), MemoryTest.spec(b), b)
            "reuse" -> for (b in l.chunked(gapBlock(kind))) out += GapJob(kind, newTitle(kind, b.size), ReuseTest.spec(b), b)
            "speed" -> helperModel(models)?.let { h ->
                for (b in l.chunked(8)) out += GapJob(kind, newTitle(kind, b.size), NightShift.speedSpec(b.map { it to h }, Store(app).load().speedRuns), b)
            }
            else -> translateGrader(models)?.let { judge ->
                for (b in l.chunked(gapBlock(kind))) out += GapJob(kind, newTitle(kind, b.size), TranslateTest.spec(b, judge, secondGrader(models, judge, b) ?: translateSecond(models, judge, b), translateLangs()), b)
            }
        }
    }
    return out
}

/**
 * Sends every open job for new models into tonight's queue, all at once (the other switches send one kind a night). A
 * kind with a job of its own already waiting, running or just done ([busyKinds]) waits for it: its results aren't in
 * yet. Each model counts as tried only once its job was taken; ✕ in the queue gives it back. The jobs sent.
 */
internal fun Tests.sendNewModels(models: List<ModelInfo>, busyKinds: Set<String>): Int {
    var sent = 0
    try {
        for (j in newJobs(models, newModels(models)).filter { it.kind !in busyKinds }) {
            val job = NightShift.submit(app, j.kind, "night", j.title, j.spec)
            val tried = json("gaps_tried")
            val keys = j.models.map { newKey(j.kind, it) }
            val now = System.currentTimeMillis()
            for (k in keys) tried.put(k, now)
            prefs.edit().putString("gaps_tried", tried.toString()).apply()
            gapsSent(job.id, keys)
            sent++
            ApiLog.add("${j.title}: ${queuedSaid()} (${j.models.joinToString(", ") { it.name }})", "Test")
        }
    } catch (e: Exception) {
        // A refusal (the NAS queue holds 50 jobs at most, say): what was sent stays sent, the rest stays open.
        ApiLog.add("New models: ${count(sent, "job")} sent; then the NAS refused one (${e.message}): the others stay open", "Test", isProblem = true)
    }
    return sent
}

/** The switch's last sentences: what is open, and what a kind still lacks. */
internal fun newModelsSaid(open: Map<String, List<ModelInfo>>, helper: Boolean, grader: Boolean): String =
    (if (open.isEmpty()) "Nothing open." else "Open: " + NEW_KINDS.mapNotNull { k -> open[k]?.let { "${gapWord(k)} ${it.size}" } }.joinToString(", ") + ".") +
        (if (!helper) " Speed needs a helper (Settings)." else "") +
        (if (!grader && open.containsKey("translate")) " Translate needs a grader first." else "")
