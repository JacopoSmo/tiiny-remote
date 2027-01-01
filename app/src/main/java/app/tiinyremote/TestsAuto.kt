package app.tiinyremote
import android.app.Application
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import app.tiinyremote.Tests.FailedPair
import app.tiinyremote.Tests.LastQuality
import app.tiinyremote.Tests.FreshPart
import app.tiinyremote.Tests.Renewal
import app.tiinyremote.Tests.Gaps

// Tests: the switches (tests by themselves on the NAS) and Gaps.

/** The switch's own name: the Reference and the quick check keep theirs when their tasks are renewed (5.8.27). */
private fun autoKey(level: String) = "auto_" + when (level) { QualityMath.REFERENCE -> "reference"; QualityMath.QUICK -> "quick"; else -> level }

fun Tests.autoOn(level: String): Boolean = prefs.getBoolean(autoKey(level), false)

fun Tests.setAuto(level: String, on: Boolean) = prefs.edit().putBoolean(autoKey(level), on).apply()

/** The chat models a test makes sense for (no prompt enhancers), the recommended ones first. */
fun Tests.testable(models: List<ModelInfo>): List<ModelInfo> {
    val rec = Recs.set.value.recs.map { it.id }.toSet()
    return models.filter { it.isChat }
        .sortedBy { if (it.id in rec) 0 else 1 }
}

/**
 * The models without a result in [set]; for the quick check also those updated since theirs (another version).
 * Not those sent in the last 6 hours: a finished job's result reaches the app a little later, and in between the
 * next round sent the same models again (30 Nov: every quick check twice).
 */
internal fun Tests.untested(models: List<ModelInfo>, set: String): List<ModelInfo> {
    val sent = JSONObject(prefs.getString("auto_sent_$set", "{}") ?: "{}")
    val recent = System.currentTimeMillis() - 6 * 3600_000L
    // A result counts when the model's newest one is from the set as it is today (5.8.99: the Reference and the Quick
    // check got four more tasks; a result from before has none of them, so the model is tested again).
    val tasks = taskSet(set).tasks.map { it.id }
    val done = QualityMath.complete(_qualityHistory.value.filter { it.set == set && !it.average.isNaN() }, tasks) +
        sent.keys().asSequence().filter { sent.optLong(it) > recent }.toSet()
    val versions = JSONObject(prefs.getString("quick_versions", "{}") ?: "{}")
    // 5.8.106: a Quick check whose tool tasks were marked by the rule until 5.8.102 (°) is run again once; nothing
    // renewed those marks (the Reference got new ones only from a run by hand).
    val oldRule = if (set != QualityMath.QUICK) emptySet() else QualityMath.oldRule(_qualityHistory.value.filter { it.set == set && !it.average.isNaN() }) -
        sent.keys().asSequence().filter { sent.optLong(it) > recent }.toSet()
    return testable(models).filter { m ->
        m.testKey !in done || m.testKey in oldRule || set == QualityMath.QUICK && versions.optString(m.id, m.versionLabel) != m.versionLabel
    }
}

internal fun Tests.markSent(set: String, models: List<ModelInfo>) {
    val sent = JSONObject(prefs.getString("auto_sent_$set", "{}") ?: "{}")
    val now = System.currentTimeMillis()
    // A mark older than the 6 hours it counts for does nothing any more: dropped, so the list doesn't grow for good.
    for (k in sent.keys().asSequence().toList()) if (now - sent.optLong(k) > 6 * 3600_000L) sent.remove(k)
    for (m in models) sent.put(m.testKey, now)
    prefs.edit().putString("auto_sent_$set", sent.toString()).apply()
}


// ---------- Gaps: results out of date or incomplete, closed by themselves in an empty night shift ----------


internal fun Tests.json(key: String) = try { JSONObject(prefs.getString(key, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

/** The model versions results were measured with: "<set>:<model>" and "speed:<main>+<helper>". */
internal fun Tests.noteVersions(keys: Map<String, String>) {
    if (keys.isEmpty()) return
    val v = json("result_versions")
    keys.forEach { (k, ver) -> v.put(k, ver) }
    prefs.edit().putString("result_versions", v.toString()).apply()
}

internal fun Tests.versionOf(testKey: String) = knownModels.firstOrNull { it.testKey == testKey }?.versionLabel

/**
 * Asked every few minutes (Screens): with Quick check on, the models it hasn't checked (or updated since) go to the
 * NAS to run now: it starts when the Tiiny is free and holds while the phone uses it. With Reference or Quality on,
 * the models without results go into tonight's queue, but only when it's empty (as many as fit in a night).
 */
fun Tests.autoTests(models: List<ModelInfo>, nightOn: Boolean, asked: Boolean = false) {
    // With the model list in hand: which Translate results still count (5.8.102; a model updated since doesn't).
    translateTopNow(models)
    recsNow(models) // 5.8.113: the recommendations follow the tests that still count
    if (!NightShift.ready(app)) {
        if (asked) note("Tests by themselves need the NAS agent (Automate → Connectors).")
        return
    }
    if (asked) prefs.edit().remove("auto_quick_at").remove("auto_night_day").apply()
    knownModels = models.filter { it.isChat }
    val now = System.currentTimeMillis()
    scope.launch(Dispatchers.IO) {
        try {
            val jobs = NasAgent.jobs(NightShift.connectors(app), log = false)
            if (autoNasLost) { autoNasLost = false; ApiLog.add("Tests by themselves: the NAS answers again.", "Test") }
            // New models (5.8.111): every open job into tonight's queue at once, before the one-at-a-time rule below.
            if (nightOn && autoOn("newmodels")) sendNewModels(models, jobs.filter { it.active || it.status == "done" }.map { it.kind }.toSet())
            // One of ours already waiting or running: nothing new until it's done.
            // A test of ours waiting, running, or done with its results not yet in the app: nothing new until
            // they're in (Gaps at 07:39 sent 8 Reference tests again whose new results came in 3 minutes later).
            jobs.firstOrNull { it.kind in setOf("quality", "speed", "decision", "temperature", "memory", "reuse", "translate") && (it.active || it.status == "done") }?.let { j ->
                // Said once per waiting job, not every 10 minutes.
                if (autoWaitSaid != j.id) ApiLog.add(
                    "Tests by themselves: \"${j.title}\" " + (if (j.active) "is queued or running on the NAS" else "is done; its results aren't in the app yet") +
                        "; the next round waits for it", "Test",
                )
                autoWaitSaid = j.id
                return@launch
            }
            if (autoOn(QualityMath.QUICK) && now - prefs.getLong("auto_quick_at", 0L) > 30 * 60_000L) {
                val todo = untested(models, QualityMath.QUICK).take(9)
                if (todo.isNotEmpty()) {
                    // The version checked: a later update (another version) is checked again.
                    val versions = JSONObject(prefs.getString("quick_versions", "{}") ?: "{}")
                    for (m in todo) versions.put(m.id, m.versionLabel)
                    // Asked again in half an hour whatever happens; "checked with this version" only once it's sent
                    // (5.8.28: a submit that failed left the re-check after a model update undone for good).
                    prefs.edit().putLong("auto_quick_at", now).apply()
                    // With the night shift on it waits for the night like the other tests (5.8.28: sent "to run now", it
                    // ran after the night's end and beside what the phone was doing).
                    val whenRun = if (nightOn) "night" else "now"
                    NightShift.submit(app, "quality", whenRun, "Quick check · " + count(todo.size, "model"),
                        qSpec(todo, todo.first(), QualityMath.QUICK_SET))
                    prefs.edit().putString("quick_versions", versions.toString()).apply()
                    markSent(QualityMath.QUICK, todo)
                    ApiLog.add("Quick check: ${todo.joinToString(", ") { it.name }} sent to the NAS (${if (nightOn) "for tonight" else "runs when the Tiiny is free"})", "Test")
                    return@launch
                }
            }
            if (!nightOn || jobs.any { it.active && it.whenToRun == "night" }) return@launch
            val today = java.time.LocalDate.now().toString()
            if (prefs.getString("auto_night_day", "") == today) return@launch
            // The decision and the temperature test by themselves (5.8.28), each model tried once per version (of the
            // model, or of TiinyOS): one that fails isn't sent again every night. True: something was queued.
            fun queueOwn(): Boolean {
                if (autoOn("decision")) decisionOwed(models).filter { !json("auto_tried").has("decision:${it.testKey}:${it.versionLabel}") }.take(9).takeIf { it.isNotEmpty() }?.let { todo ->
                    // Marked only once it is sent (5.8.31): a send that failed used up the night, and left the models
                    // "tried" for good with no job that would ever test them.
                    NightShift.submit(app, "decision", "night", "Decision test · " + count(todo.size, "model"), DecisionTest.spec(todo))
                    prefs.edit().putString("auto_night_day", today)
                        .putString("auto_tried", json("auto_tried").also { o -> for (m in todo) o.put("decision:${m.testKey}:${m.versionLabel}", now) }.toString()).apply()
                    ApiLog.add("Decision test: ${todo.joinToString(", ") { it.name }} ${queuedSaid()}", "Test")
                    return true
                }
                val os = StateLine.tiinyOs.orEmpty()
                // Asked once by itself; a model that didn't think is asked again, up to three such runs (5.8.115), each under its own key.
                fun tempKey(m: ModelInfo) = "temperature:${m.testKey}:$os" + TempRecord.quietRuns(_tempHistory.value, m.id, os).let { if (it == 0) "" else ":${it + 1}" }
                if (autoOn("temperature")) temperatureOwed(models).filter { !json("auto_tried").has(tempKey(it)) }.take(4).takeIf { it.isNotEmpty() }?.let { todo ->
                    NightShift.submit(app, "temperature", "night", "Temperature test · " + count(todo.size, "model"), TempTest.spec(todo))
                    prefs.edit().putString("auto_night_day", today)
                        .putString("auto_tried", json("auto_tried").also { o -> for (m in todo) o.put(tempKey(m), now) }.toString()).apply()
                    ApiLog.add("Temperature test: ${todo.joinToString(", ") { it.name }} ${queuedSaid()}", "Test")
                    return true
                }
                return false
            }
            // No model graded yet: Reference and Quality can't be graded tonight, but those two need no grader.
            val judge = bestModel(models) ?: run { queueOwn(); return@launch }
            // About 5 h: the Reference takes some 5 minutes a model plus grading, a Quality set about 25 minutes.
            for ((level, set, most) in listOf(
                Triple(QualityMath.REFERENCE, QualityMath.REFERENCE_SET, 8),
                Triple("quality", _sets.value.firstOrNull(), 4),
            )) {
                if (!autoOn(level) || set == null) continue
                val todo = untested(models, set.id).take(most)
                if (todo.isEmpty()) continue
                val grader = graderFor(set.id, models) ?: judge
                NightShift.submit(app, "quality", "night", setShort(set.id) + " · " + count(todo.size, "model"),
                    qSpec(todo, grader, set, judge2 = secondGrader(models, grader, todo)))
                prefs.edit().putString("auto_night_day", today).apply()
                markSent(set.id, todo)
                ApiLog.add("${set.title}: ${todo.joinToString(", ") { it.name }} ${queuedSaid()} (graded ${gradedBy(set, grader)})", "Test")
                return@launch
            }
            // 5.8.163: the Truth test by itself, before the Science test (his word of 31 Dec 2026): the models without a
            // result, [TRUTH_NIGHT] a night, each tried once per version. Marked as when started by hand.
            if (autoOn("truth")) truthOwed(models).take(TRUTH_NIGHT).takeIf { it.isNotEmpty() }?.let { todo ->
                val (grader, second) = truthGraders(todo, models) ?: (judge to null)
                NightShift.submit(app, "quality", "night", setShort(QualityMath.TRUTH) + " · " + count(todo.size, "model"),
                    qSpec(todo, grader, QualityMath.TRUTH_SET, judge2 = second))
                // Marked only once it is sent (as the Decision test): a send that failed leaves the model owed.
                prefs.edit().putString("auto_night_day", today)
                    .putString("auto_tried", json("auto_tried").also { o -> for (m in todo) o.put(truthTriedKey(m.testKey, m.versionLabel), now) }.toString()).apply()
                markSent(QualityMath.TRUTH, todo)
                ApiLog.add("Truth test: ${todo.joinToString(", ") { it.name }} ${queuedSaid()} (marked by ${grader.name})", "Test")
                return@launch
            }
            // 5.8.153: the Science test by itself. First the models with open questions (those alone), else one model
            // without a result: all its questions take hours.
            if (autoOn("science")) scienceAuto(models)?.let { s ->
                val job = NightShift.submit(app, "quality", "night", s.title, s.spec)
                if (s.redo.isNotEmpty()) prefs.edit().putString("quality_redo_${job.id}", s.redo.joinToString(",")).apply()
                prefs.edit().putString("auto_night_day", today).apply()
                scienceSent(job.id, s.ask)
                ApiLog.add("Science test: ${s.title} ${queuedSaid()} (checked by the app)", "Test")
                return@launch
            }
            if (queueOwn()) return@launch
            // Gaps: nothing new to test tonight, so the results out of date or incomplete (one kind a night).
            if (autoOn("gaps")) {
                // First renewed tasks of the Quality set: every model with a result answers them alone, each task
                // graded by its writer (the model best at it).
                renewOwed(models)?.let { (part, owing) ->
                    // Up to 4 a night, as for Quality; the others the nights after (each leaves the list once graded,
                    // or once sent: All gaps may have queued it already).
                    val ask = owing.take(4)
                    if (ask.isEmpty()) return@let
                    prefs.edit().putString("auto_night_day", today).apply()
                    sendRenewed(part, ask, models, judge, "night", now)
                    ApiLog.add("Quality set: ${count(part.tasks.size, "renewed task")} (${part.tasks.joinToString(", ") { it.title }}) ${queuedSaid()} for ${ask.size} models", "Test")
                    return@launch
                }
                // Then what a kept test is missing (answers, or grades by a second grader). One whose grader is gone
                // is set aside, and the night goes on to the next kind.
                incompleteGap(models)?.let { (lq, ask, judge2) ->
                    // Tonight counts as used before the job is sent (as for the other kinds): a refusal by the NAS isn't
                    // tried again every round of the night.
                    prefs.edit().putString("auto_night_day", today).apply()
                    val title = sendIncomplete(lq, ask, judge2, models, "night", now) ?: run { prefs.edit().remove("auto_night_day").apply(); return@let }
                    ApiLog.add("$title: ${queuedSaid()}", "Test")
                    return@launch
                }
                // Then tasks answered without thinking: asked again with twice the room to think from the start.
                roomGap(models)?.let { (part, ask, keys) ->
                    prefs.edit().putString("auto_night_day", today).apply()
                    val title = sendRoom(part, ask, keys, models, judge, "night", now)
                    ApiLog.add("$title: ${queuedSaid()} (${ask.joinToString(", ") { it.name }}: answered without thinking before)", "Test")
                    return@launch
                }
                val g = gaps(models)
                val ref = g.reference.take(8)
                val q = _sets.value.firstOrNull()
                val (title, spec, which) = when {
                    ref.isNotEmpty() -> (referenceGrader(models) ?: judge).let { rg ->
                        Triple("Gaps · Reference, " + count(ref.size, "model") + " again",
                            qSpec(ref, rg, QualityMath.REFERENCE_SET, judge2 = secondGrader(models, rg, ref)), "reference")
                    }
                    g.quality.isNotEmpty() && q != null -> g.quality.take(4).let { l ->
                        Triple("Gaps · Quality set, " + count(l.size, "updated model"),
                            qSpec(l, judge, q, judge2 = secondGrader(models, judge, l)), "quality")
                    }
                    g.pairs.isNotEmpty() -> g.pairs.take(8).let { l ->
                        Triple("Gaps · Speed test, " + count(l.size, "pair") + " again",
                            NightShift.speedSpec(l, Store(app).load().speedRuns), "speed")
                    }
                    else -> {
                        // Last the other tests of a model updated since its result (5.8.105), one job a night.
                        val j = updatedJobs(models, g).firstOrNull() ?: return@launch
                        sendUpdated(j, models, "night")
                        prefs.edit().putString("auto_night_day", today).apply()
                        ApiLog.add("${j.title}: ${queuedSaid()} (${j.models.joinToString(", ") { it.name }})", "Test")
                        return@launch
                    }
                }
                val sent = when (which) {
                    "reference" -> g.copy(reference = ref, quality = emptyList(), pairs = emptyList())
                    "quality" -> g.copy(reference = emptyList(), quality = g.quality.take(4), pairs = emptyList())
                    else -> g.copy(reference = emptyList(), quality = emptyList(), pairs = g.pairs.take(8))
                }
                // The job first, then "tried" (5.8.31, as Send all gaps does): marked before the send, a send that failed
                // left those gaps tried for good, with no job to give them back.
                val job = NightShift.submit(app, if (which == "speed") "speed" else "quality", "night", title, spec)
                prefs.edit().putString("auto_night_day", today).apply()
                gapsSent(job.id, gapsTried(models, sent, which))
                ApiLog.add("$title: ${queuedSaid()} (" + when (which) {
                    "speed" -> sent.pairs.joinToString(", ") { "${it.first.name} + ${it.second.name}" }
                    "reference" -> sent.reference.joinToString(", ") { it.name }
                    else -> sent.quality.joinToString(", ") { it.name }
                } + ")", "Test")
            }
        } catch (e: Exception) {
            // Said once, not every 10 minutes (15 lines in one night); "reachable again" when it answers.
            if (!autoNasLost) ApiLog.add("Tests by themselves: couldn't ask the NAS (${e.message}). Said once; the next rounds try quietly.", "Test", isProblem = true)
            autoNasLost = true
        } finally {
            // The 🌙 count follows what was just sent (5.8.28: it showed up to half an hour late). Only the job list.
            if (!autoNasLost) onQueued()
        }
    }
}

/**
 * The models the decision test is owed by (for Test automations): those that fit beside the chat model and have no
 * result asked the current way, or were updated since their result.
 */
fun Tests.decisionOwed(models: List<ModelInfo>): List<ModelInfo> {
    val seen = json("result_versions")
    return DecisionTest.candidates(models).filter { DecisionTest.fits(it.npuUsage) }.filter { m ->
        _decisionHistory.value.none { it.id == m.id && it.current } ||
            (seen.has("decision:${m.testKey}") && seen.optString("decision:${m.testKey}") != m.versionLabel)
    }
}

/** The chat models that think and have no temperature verdict on the TiinyOS there now (unknown version: none owed). */
fun Tests.temperatureOwed(models: List<ModelInfo>): List<ModelInfo> {
    val os = StateLine.tiinyOs?.takeIf { it.isNotBlank() } ?: return emptyList()
    return testable(models).filter { it.thinks }.filter { m -> !TempRecord.through(_tempHistory.value, m.id, os) }
}

/** The models chosen for the quality test (ids, in order). */
fun Tests.qualitySet(): List<String> = prefs.getString("set_quality.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setQualitySet(ids: List<String>) = prefs.edit().putString("set_quality.models", ids.joinToString("\n")).apply()

/** [now] false: stops after the current answer; true: breaks off the waiting request at once. */
fun Tests.stopQualityTest(now: Boolean) {
    qualityStop = true
    stopOnNas(now)
    if (now) qualityClient?.abortAll()
}

/** A quality test's raw results (from the phone or the NAS) graded, kept for History; the text. */
fun Tests.keepQuality(
    raw0: QualityRaw, by: String, note: String = "", replaces: Long = 0L, ranAt: Long = 0L, started: Long = 0L,
    /** A Gaps test of tasks answered without thinking, asked again with twice the room: merged as a gap test. */
    redo: Set<String> = emptySet(),
): String {
    // Answers to a task renewed after this test began were to its old version: left out (the task is a gap).
    val open = renewals(raw0.set)
    val stale = open.filterValues { started in 1 until it.at }.keys
    val raw1 = if (stale.isEmpty()) raw0 else raw0.copy(
        answers = raw0.answers.filter { it.task !in stale },
        verdicts = raw0.verdicts.filterKeys { it !in stale }, verdicts2 = raw0.verdicts2.filterKeys { it !in stale },
    )
    // A gap test: only renewed tasks answered. Judged on those alone, then merged into each model's latest result.
    // 5.8.153: Science answers to some of the questions only, for models that each have a result with other questions:
    // merged like a gap test, also where the note of it kept with the job was lost (else the new result would hold
    // those questions alone and stand as the model's newest).
    val scienceRedo = if (redo.isNotEmpty() || replaces > 0L || !QualityMath.isScience(raw1.set)) emptySet() else raw1.answers.map { it.task }.toSet().takeIf { asked ->
        asked.isNotEmpty() && asked.size < QualityMath.SCIENCE_SET.tasks.size && raw1.answers.map { it.model }.distinct().all { m ->
            _qualityHistory.value.any { it.set == raw1.set && it.model == m && it.perTask.any { (k, v) -> k !in asked && !v.isNaN() } }
        }
    }.orEmpty()
    val gaps = open.keys + redo + scienceRedo
    val gapTest = gaps.isNotEmpty() && raw1.answers.isNotEmpty() && raw1.answers.all { it.task in gaps }
    val tasks = taskSet(raw1.set).tasks.ifEmpty { QualityMath.TASKS }.let { t -> if (gapTest) t.filter { it.id in gaps } else t }
    val raw = QualityCheck.apply(raw1, tasks).let { if (QualityMath.allChecked(tasks)) it.copy(judgeName = CHECKED_BY) else it }
    // When the test ran (a NAS job's end), not when it was brought in: "latest" follows the tests' order.
    // Only graded again, no new answer (5.8.103): the test keeps its own time (24 Dec: all 12 models of a test that
    // ended at 07:41 stood at 11:14, when DaisyRose's own answers were graded by the second grader).
    val before = if (replaces > 0) _incomplete.value.firstOrNull { it.at == replaces }?.raw else null
    fun news(r: QualityRaw) = r.answers.filter { a ->
        a.text.isNotBlank() && before?.answers.orEmpty().none { it.task == a.task && it.model == a.model && it.text.isNotBlank() }
    }
    val at = if (before != null && news(raw).isEmpty()) replaces else ranAt.takeIf { it > 0 } ?: System.currentTimeMillis()
    // The same answer as last time? The seed is fixed (5.8.27), so a model should repeat itself word for word; where
    // it doesn't, the model, the Tiiny or its thinking changed (5.8.28). Only a mark of each answer is kept, not its text.
    val marks = json("quality_answer_marks")
    val sameAs = HashMap<String, MutableSet<String>>()
    val differs = HashMap<String, MutableSet<String>>()
    for (a in raw.answers) {
        if (a.text.isBlank() || a.text == QualityMath.NOT_ASKED) continue
        val key = "${raw.set}:${a.model}:${a.task}"
        val mark = java.security.MessageDigest.getInstance("SHA-256").digest(a.text.trim().toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        if (marks.has(key)) (if (marks.optString(key) == mark) sameAs else differs).getOrPut(a.model) { HashSet() }.add(a.task)
        marks.put(key, mark)
    }
    prefs.edit().putString("quality_answer_marks", marks.toString()).apply()
    var recs = QualityMath.records(raw, at, by, tasks).map {
        it.copy(note = note, noThink = QualityMath.noThinkTasks(raw, it.model), doubleRoom = QualityMath.doubleRoomTasks(raw, it.model),
            cut = QualityMath.cutTasks(raw, it.model),
            same = sameAs[it.model].orEmpty(), differ = differs[it.model].orEmpty())
    }
    val graded = recs.associate { it.model to it.perTask }
    if (gapTest) {
        recs = recs.mapNotNull { r ->
            // Merged into the model's latest result of the set; without one, there's nothing to complete.
            val last = _qualityHistory.value.filter { it.set == raw.set && it.model == r.model }.maxByOrNull { it.at } ?: return@mapNotNull null
            val per = last.perTask.filterKeys { it !in gaps } + r.perTask.filterValues { !it.isNaN() }
            val valid = per.values.filter { !it.isNaN() }
            r.copy(
                perTask = per, average = if (valid.isEmpty()) Double.NaN else valid.average(), secs = last.secs,
                judge = if (last.judge == r.judge) r.judge else QualityMath.PER_TASK,
                noThink = (last.noThink - gaps) + r.noThink,
                doubleRoom = (last.doubleRoom - gaps) + r.doubleRoom,
                cut = (last.cut - gaps) + r.cut,
                whys = (last.whys - gaps) + r.whys,
                toolRule = last.toolRule || r.perTask.any { (k, v) -> k in QualityMath.TOOL_TASKS && !v.isNaN() },
                same = (last.same - gaps) + r.same, differ = (last.differ - gaps) + r.differ,
                note = listOf(last.note, note, if (QualityMath.isScience(raw.set)) "open questions answered" else if (redo.isNotEmpty() && open.isEmpty()) "asked again with more room to think" else "renewed tasks answered anew").filter { it.isNotBlank() }.distinct().joinToString(" · "),
            )
        }
    }
    if (open.isNotEmpty()) settleRenewals(raw.set, graded, started)
    // The Reference holds the quick check's tasks: a model without a quick check gets one from them.
    if (raw.set == QualityMath.REFERENCE) {
        val quick = QualityMath.QUICK_SET.tasks
        // Checked by an earlier test (not the run this one replaces, whose quick records go with it).
        val checked = _qualityHistory.value.filter { it.set == QualityMath.QUICK && (replaces <= 0 || it.at != replaces) }.map { it.model }.toSet()
        val sub = raw.copy(set = QualityMath.QUICK, judgeName = CHECKED_BY, answers = raw.answers.filter { a -> quick.any { it.id == a.task } })
        recs = recs + QualityMath.records(sub, at, by, quick).filter { it.model !in checked && !it.average.isNaN() }.map { it.copy(note = note) }
    }
    // Asked again: the grades of the earlier, incomplete run make way for the completed ones.
    val earlier = if (replaces > 0) _qualityHistory.value.filter { it.at != replaces } else _qualityHistory.value
    val list = QualityMath.kept(recs + earlier, 200) // 5.9.0: a model's newest result per set stays, whatever came since
    // Asked again: which models got answers they lacked, for the first line (the log shows only that one).
    val newly = if (before == null) emptyList() else news(raw).map { it.model }.distinct()
    // The test it completes leaves the list of incomplete ones; this one joins it if it still misses something.
    // (A gap test isn't kept as incomplete: a renewed task still unanswered stays a gap and is asked next time.)
    setIncomplete((if (gapTest) emptyList() else listOf(LastQuality(raw, at, by))) + _incomplete.value.filter { it.at != replaces })
    // Tried by Gaps and still missing something: the same test, so Gaps doesn't try it again every night.
    if (replaces > 0 && json("gaps_tried").has("inc:$replaces")) prefs.edit().putString("gaps_tried", json("gaps_tried").put("inc:$at", at).toString()).apply()
    // What a task's answer takes each model (5.8.88): the seconds the records carry, kept apart from the results.
    for (r in recs) TestTime.note(app, TestTime.qualityKind(r.set), r.model, r.secs)
    prefs.edit().putString("quality_history", JSONArray(list.map { it.json() }).toString()).apply()
    _qualityHistory.value = list
    // The Science and Truth tests leave the Quality test's mark alone (5.9.1: a Truth run took "TiinyOS was updated" off it).
    if (!QualityMath.isApart(raw.set)) noteOs("quality")
    noteVersions(recs.mapNotNull { r -> versionOf(r.model)?.let { "${r.set}:${r.model}" to it } }.toMap())
    // The Truth test (5.8.161): right and wrong, by kind, instead of an average of 10; and who marked.
    val truth = QualityMath.isTruth(raw.set)
    val summary = if (!truth) QualityMath.summary(raw, tasks) else TruthMath.summary(recs, raw.judgeName +
        (if (raw.judge2Name.isBlank() || raw.verdicts2.isEmpty()) "" else "; its own answers by ${raw.judge2Name}"))
    if (truth) truthDetails(recs)
    // The Science questions (5.8.142): per model, what counts and what doesn't, and the known mistakes made.
    if (QualityMath.isScience(raw.set)) for (m in raw.answers.map { it.model }.distinct()) {
        val mine = ScienceBank.ITEMS.mapNotNull { i -> raw.answers.firstOrNull { it.model == m && it.task == i.taskId }?.let { i.id to it } }.toMap()
        ApiLog.add("Science test (bank ${ScienceBank.VERSION}), $m: " + ScienceCheck.summary(mine.mapValues { it.value.text }, mine.filterValues { it.cut }.keys), "Test")
    }
    scienceDetails(raw, at)
    val regradedOwn = before != null && before.verdicts2.isEmpty() && raw.verdicts2.isNotEmpty()
    fun line(m: String) = summary.lineSequence().firstOrNull { it.startsWith("$m:") } ?: m
    val head = when {
        replaces <= 0 -> ""
        newly.isEmpty() && regradedOwn -> "Graded again by ${raw.judge2Name}: ${line(raw.judgeName)}\n"
        newly.isEmpty() -> "Asked again: no new answers\n"
        else -> "Asked again: " + newly.joinToString("; ") { line(it) } + "\n"
    }
    return head + summary + if (note.isNotBlank()) "\n⚠ $note during the test: the answer times may be longer than usual." else ""
}

/** Only [keep] loaded on the Tiiny: the others unloaded, the missing ones loaded (and waited for). */
internal fun Tests.onlyLoaded(c: DeviceClient, keep: List<ModelInfo>, show: (String) -> Unit, p: Progress) {
    for (id in Tools.runningIds(c) - keep.map { it.id }.toSet()) {
        show("unloading ${id.substringAfterLast('/')}")
        Tools.stop(c, id)
    }
    for (m in keep) if (m.id !in Tools.runningIds(c, log = false)) {
        show("loading ${m.name}")
        Tools.launch(c, m.id, p)
    }
}

/** The seed every quality answer is asked with, on the phone and on the NAS. */
internal const val QUALITY_SEED = 20261210

/**
 * One answer to a task, as the model answers in a chat (its own thinking), and the seconds it took. Streamed: a
 * long think outlasts the Tiiny's 10-minute wait for a silent request; room for the thinking on top. Ran out of room
 * (no answer, or one cut off at the cap): once more with twice the room, then once without thinking (each marked).
 */
internal fun Tests.answer(c: DeviceClient, model: String, task: QualityTask, thinkRoom: Int = THINK_ROOM, oneTry: Boolean = false): QualityAnswer {
    val mode = Tools.thinkingMode(c, model)
    val thinks = mode != "none"
    // A fixed seed (5.8.27): the Tiiny passes it to the model, so the same model gives the same answer next month, and
    // grades compare. Qwen models at their model card's values (0.3 while thinking is near what Qwen warns makes
    // them repeat); the test keeps to the card whatever a model's own sampling is set to.
    val qwen = model.contains("qwen", ignoreCase = true)
    fun body(room: Int) = JSONObject().put("model", model).put("stream", true).put("temperature", if (!qwen) 0.3 else if (thinks) 0.6 else 0.7)
        .also { if (qwen) it.put("top_p", if (thinks) 0.95 else 0.8) }
        .put("seed", QUALITY_SEED)
        .put("max_tokens", task.maxTokens + room)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", QualityMath.ANSWER_SYSTEM))
            // With its image (5.8.101), as the app's chats send one: the image first, then the text.
            .put(JSONObject().put("role", "user").put("content", QualityImage.url(task.image).takeIf { it.isNotBlank() }?.let { url ->
                JSONArray().put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
                    .put(JSONObject().put("type", "text").put("text", task.prompt))
            } ?: task.prompt)))
    var secs = 0.0
    fun ask(b: JSONObject, what: String): Pair<String, Boolean> {
        val t0 = System.nanoTime()
        val done = Work.labelled("$qualityName: answering ${task.title}$what") { c.streamChat(b, { _, _ -> }, { qualityStop }) }
        secs += (System.nanoTime() - t0) / 1e9
        val text = done.content.withoutThinking().trim()
        return text to (text.isBlank() || done.finish == "length")
    }
    if (!thinks) {
        val (text, short0) = ask(body(0), "")
        if (text.isBlank()) throw MediaException("an empty answer")
        // Said (5.8.44): a model that doesn't think has only the task's own room; what is cut off is graded as it is.
        if (short0 && !qualityStop) ApiLog.add("$qualityName: ${task.title}: the answer was cut off at the task's room (${task.maxTokens} tokens); graded as it is", "Test")
        return QualityAnswer(task.id, "", text, secs, cut = short0 && !qualityStop)
    }
    val (first, short) = ask(body(thinkRoom), "")
    if (!short || qualityStop) return if (first.isNotBlank()) QualityAnswer(task.id, "", first, secs) else throw MediaException("an empty answer")
    // Its thinking used up the room: first twice the room (unless it had that already), then without thinking.
    // [oneTry] (5.8.163, the Truth test): straight to the try without thinking.
    if (thinkRoom < 2 * THINK_ROOM && !oneTry) {
        ApiLog.add("$qualityName: ${task.title}: the thinking used up its room; asked again with twice the room (${2 * THINK_ROOM / 1024}k)", "Test")
        val (second, short2) = ask(body(2 * THINK_ROOM), " with twice the room")
        if (!short2) return QualityAnswer(task.id, "", second, secs, doubleRoom = true)
        if (qualityStop) return if (second.isNotBlank()) QualityAnswer(task.id, "", second, secs, doubleRoom = true) else throw MediaException("an empty answer")
    }
    ApiLog.add("$qualityName: ${task.title}: the thinking used up all its room; asked again without thinking", "Test")
    val (third, short3) = ask(Tools.thinking(body(0), mode, on = false), " without thinking")
    if (third.isBlank()) throw MediaException("an empty answer, also without thinking")
    if (short3 && !qualityStop) ApiLog.add("$qualityName: ${task.title}: without thinking the answer was cut off at the task's room (${task.maxTokens} tokens); graded as it is", "Test")
    return QualityAnswer(task.id, "", third, secs, noThink = true, cut = short3 && !qualityStop)
}

/**
 * The grader's reply for one task (it may think first: that's where careful grading happens). Room for thinking
 * over nine long answers, streamed: with less, the long tasks (summary, code, the letter) came back ungraded.
 */
internal fun Tests.grade(c: DeviceClient, judge: String, prompt: String, title: String = "", answers: Int = 1, context: Int? = null): String {
    val reasoning = title.contains("reason", ignoreCase = true)
    val long = prompt.length >= LONG_GRADE_CHARS
    val full = gradeRoom(answers, reasoning, long)
    val room = gradeRoom(answers, reasoning, long, context, prompt.length)
    val most = mostGradeRoom(answers, context, prompt.length)
    if (room < full) ApiLog.add("$qualityName: grading $title: $room tokens of room instead of $full, what the grader's context window of $context leaves", "Test")
    // The fixed seed for the grader too (5.8.28): the same answers get the same grades next month.
    val body = JSONObject().put("model", judge).put("stream", true).put("max_tokens", room).put("seed", QUALITY_SEED)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
    // Steady grades at temperature 0, except Qwen models: thinking at 0 is what Qwen warns makes them repeat (a
    // grading that wrote nothing after 14 minutes); they get Qwen's own sampling.
    if (judge.contains("qwen", ignoreCase = true)) Tools.sampling(body, judge, thinking = true) else body.put("temperature", 0.0)
    val t0 = System.nanoTime()
    val done = Work.labelled("$qualityName: grading $title") { c.streamChat(body, { _, _ -> }, { qualityStop }) }
    val first = done.content
    // Measured, to set GRADE_ROOM from what grading really takes: time, thinking, and whether it hit the cap.
    val secs = ((System.nanoTime() - t0) / 1e9).toLong()
    // What grading one answer takes this grader (5.8.88), under the name its records carry, as the NAS notes it.
    TestTime.note(app, qualityGradeKind, (installedModels + knownModels).firstOrNull { it.id == judge }?.testKey ?: judge, secs.toDouble() / answers.coerceAtLeast(1))
    val empty = first.withoutThinking().isBlank()
    ApiLog.add(
        "$qualityName: grading $title: ${Tools.fmtDuration(secs.toLong())}, ${(done.reasoning.length + first.length) / 1000}k characters" +
            (if (done.finish == "length") ", stopped at the cap ($room tokens)" else "") + (if (empty) ", nothing written" else ""),
        "Test",
    )
    if (!empty || qualityStop) return first
    // Thought to the cap and wrote nothing: once more with the most room, before grading without thinking.
    if (done.finish == "length" && room < most) {
        ApiLog.add("$qualityName: grading $title: the thinking used up its room; again with ${most / 1000}k", "Test")
        body.put("max_tokens", most)
        // Not just the same thinking for longer (5.8.28): a penalty against repeating, the way out of a loop.
        body.put("presence_penalty", 0.5)
        val more = Work.labelled("$qualityName: grading $title (more room)") { c.streamChat(body, { _, _ -> }, { qualityStop }) }.content
        if (more.withoutThinking().isNotBlank() || qualityStop) return more
    }
    // Thought it over and then wrote nothing (the German letter, every time with Qwen3.8): again without thinking.
    ApiLog.add("$qualityName: the grader wrote nothing; grading again without thinking", "Test")
    Tools.thinking(body, Tools.thinkingMode(c, judge), on = false)
    body.remove("presence_penalty")
    return Work.labelled("$qualityName: grading $title (no thinking)") { c.streamChat(body, { _, _ -> }, { qualityStop }) }.content
}

/**
 * The quality test on the phone: each of [models] alone on the Tiiny answers every task, then [judge] alone
 * grades each task's answers blind. The models loaded before are loaded back at the end.
 */
fun Tests.qualityTest(models: List<ModelInfo>, judge: ModelInfo, again: LastQuality? = null, judge2: ModelInfo? = null, only: QualitySet? = null, redo: Set<String> = emptySet()) {
    // The set it runs (one asked again keeps its set), found as below; its test's own line (5.9.0).
    val setId = again?.raw?.set ?: only?.id ?: chosenTaskSet().id
    val line = lineOf(setId)
    if (line.value?.startsWith("Testing") == true || (models.isEmpty() && (again == null || judge2 == null))) return
    // When it began: answers to a task renewed meanwhile were to its old version (keepQuality leaves them out).
    val startedAt = System.currentTimeMillis()
    rememberIds(models + judge + listOfNotNull(judge2))
    if (!deviceBusy.compareAndSet(false, true)) {
        note("The Tiiny is busy with a job: run the test when it's done.")
        return
    }
    qualityStop = false
    // A Truth run's lines say "Truth test" (5.8.164), a Science run's "Science test" (5.9.0): by the set it runs.
    qualityName = QualityMath.testName(setId); qualityGradeKind = TestTime.gradeKind(setId)
    NpuGate.testing = true
    line.value = "Testing…"
    Background.set(app, "quality", "$qualityName · " + if (models.isEmpty()) "${judge.name}'s own answers" else count(models.size, "model"))
    scope.launch {
        // What the test has so far (5.8.31), kept when it is stopped or fails: every finished answer and grade. Before,
        // a stop after two hours of answers kept nothing. Only for a fresh test: one asked again adds to an earlier
        // result, which stays as it was when this run doesn't finish.
        val part = java.util.concurrent.atomic.AtomicReference<QualityRaw?>(null)
        try {
            val raw = withContext(Dispatchers.IO) {
                val c = client().also { qualityClient = it }
                val before = Tools.runningIds(c)
                fun show(msg: String) { line.value = "Testing: $msg…" }
                val p = Progress({ msg, _ -> show(msg) }, { qualityStop })
                // Asked again: the answers that came are kept, only the missing ones are asked (and graded).
                val given = again?.raw?.answers?.filter { it.text.isNotBlank() }.orEmpty()
                val answers = ArrayList<QualityAnswer>(given)
                val set = again?.let { taskSet(it.raw.set) } ?: only ?: chosenTaskSet() // [only], [redo]: see qualityOnNas
                val tasks = set.tasks
                val asked = HashSet<String>()
                try {
                    for ((i, m) in models.withIndex()) {
                        if (qualityStop) break
                        val notYet = tasks.filter { t -> given.none { it.task == t.id && it.model == m.testKey } }
                        // An image task for a model that doesn't see images (5.8.101): not asked, no grade for it. Marked
                        // before the model is loaded, and not "asked": no grade of before goes stale by it.
                        val blind = notYet.filter { it.image.isNotBlank() && !m.seesImages }
                        for (t in blind) if (answers.none { it.task == t.id && it.model == m.testKey }) {
                            answers += QualityAnswer(t.id, m.testKey, QualityMath.NOT_ASKED, 0.0)
                            ApiLog.add("$qualityName: ${m.name} doesn't see images: \"${t.title}\" isn't asked, and it has no grade for it", "Test")
                        }
                        val todo = notYet - blind.toSet()
                        if (todo.isEmpty()) continue
                        // A model that won't load costs its own answers, not everybody's (5.8.28).
                        try {
                            onlyLoaded(c, listOf(m), ::show, p)
                        } catch (e: Exception) {
                            if (qualityStop) throw e
                            ApiLog.add("$qualityName: ${m.name} couldn't be loaded (${e.message}): its tasks stay unanswered", "Test", isProblem = true)
                            for (t in todo) { asked += t.id; answers += QualityAnswer(t.id, m.testKey, "", 0.0) }
                            continue
                        }
                        // Answers lost to an NPU fault aren't the model's (5.8.44, as the NAS agent does since 2.9.15):
                        // what failed in the three minutes before a new fault shows is taken back and asked once more
                        // when the NPU is up again; a second fault with the same model leaves its open tasks unanswered.
                        // A fault is new when its mark differs from the one seen before this model (phone's clock only).
                        val queue = ArrayList(tasks.filter { it in todo })
                        val failedAt = HashMap<String, Long>()
                        var faults = 0
                        var known = Stats.faultMark(c)
                        var since = System.currentTimeMillis()
                        var pos = 0
                        /** After a failed answer. False: stop asking this model (its open tasks are left unanswered). */
                        fun lostToFault(): Boolean {
                            val mark = Stats.faultMark(c)?.takeIf { it != known } ?: return true
                            known = mark
                            val now = System.currentTimeMillis()
                            faults++
                            val lost = answers.filter { a -> a.model == m.testKey && a.text.isBlank() && (failedAt[a.task] ?: 0L).let { it > since && it >= now - 180_000 } }
                            since = now
                            val redo = tasks.filter { t -> lost.any { it.task == t.id } }
                            answers.removeAll(lost.toSet())
                            if (faults == 1) {
                                ApiLog.add("$qualityName: the Tiiny's NPU reported a fault while ${m.name} answered: ${count(redo.size, "answer")} lost to it, not counted and asked once more", "Test", isProblem = true)
                                try {
                                    onlyLoaded(c, listOf(m), ::show, p)
                                    for (t in redo) if (t !in queue.subList(pos, queue.size)) queue += t
                                    return true
                                } catch (e: Exception) {
                                    if (qualityStop) throw e
                                    ApiLog.add("$qualityName: ${m.name} couldn't be loaded again after the fault (${e.message}): its open tasks stay unanswered", "Test", isProblem = true)
                                }
                            } else {
                                ApiLog.add("$qualityName: a second NPU fault with ${m.name}: its open tasks stay unanswered (asked again as a gap)", "Test", isProblem = true)
                            }
                            val open = redo + queue.subList(pos, queue.size).filter { it !in redo }
                            for (t in open) { asked += t.id; answers += QualityAnswer(t.id, m.testKey, "", 0.0) }
                            while (queue.size > pos) queue.removeAt(queue.size - 1)
                            return false
                        }
                        var checkedEnd = false
                        while (true) {
                            var gaveUp = false
                            while (pos < queue.size && !qualityStop) {
                                val task = queue[pos++]
                                asked += task.id
                                show("${m.name} (${i + 1} of ${models.size}), task ${tasks.indexOf(task) + 1} of ${tasks.size}: ${task.title}")
                                val got = try {
                                    answer(c, m.id, task, oneTry = QualityMath.oneTry(set.id)).copy(model = m.testKey)
                                } catch (e: Exception) {
                                    if (qualityStop) throw e
                                    ApiLog.add("$qualityName: ${m.name}, ${task.title}: no answer (${e.message})", "Test", isProblem = true)
                                    failedAt[task.id] = System.currentTimeMillis()
                                    null
                                }
                                answers += got ?: QualityAnswer(task.id, m.testKey, "", 0.0)
                                if (got == null && !lostToFault()) { gaveUp = true; break }
                                // Not the answer a stop cut short: that one isn't kept.
                                if (again == null && !qualityStop) part.set(QualityRaw(judge.testKey, ArrayList(answers), emptyMap(), emptyMap(), set.id))
                            }
                            // The Tiiny reports a fault only once its NPU is up again: answers that failed in the last
                            // minute and a half get one look half a minute later, before the next model is loaded.
                            val now2 = System.currentTimeMillis()
                            if (gaveUp || qualityStop || checkedEnd || failedAt.values.none { now2 - it < 90_000 }) break
                            checkedEnd = true
                            show("${m.name}: an answer failed; looking whether the NPU reports a fault")
                            for (n in 1..6) if (!qualityStop) Thread.sleep(5_000)
                            val before2 = queue.size
                            if (qualityStop || !lostToFault() || queue.size == before2) break
                        }
                    }
                    if (qualityStop) throw MediaException("Stopped")
                    val seed = System.currentTimeMillis()
                    val names = models.map { it.testKey }
                    val order = HashMap<String, List<String>>()
                    val verdicts = HashMap<String, String>()
                    // A task keeps its grade when nothing in it was asked again and it was graded.
                    val keep = tasks.filter { t ->
                        t.id !in asked && again?.raw?.verdicts?.get(t.id).orEmpty().isNotBlank() && again?.raw?.order?.get(t.id) != null
                    }
                    for (t in keep) {
                        order[t.id] = again!!.raw.order.getValue(t.id)
                        verdicts[t.id] = again.raw.verdicts.getValue(t.id)
                    }
                    // Tasks with one right answer are checked by the app's code (QualityCheck): no grader needed for them.
                    val checked = tasks.filter { it.check.isNotBlank() && it !in keep }
                    for (t in checked) {
                        val shown = again?.raw?.order?.get(t.id) ?: QualityMath.order(names, t.id, seed)
                        order[t.id] = shown
                        verdicts[t.id] = QualityCheck.verdict(t, shown, answers)
                    }
                    // Each task by its own grader where the set names one (the model best at it), else the set's
                    // grader; grouped so each grader loads once.
                    val graders = taskGraders(set, knownModels)
                    val graderOf = { t: QualityTask -> graders[t.id]?.first ?: judge }
                    fun keepSoFar() {
                        if (again != null || qualityStop) return
                        val got = verdicts.filterValues { it.isNotBlank() }
                        part.set(QualityRaw(judge.testKey, ArrayList(answers), HashMap(order), got, set.id,
                            judges = got.keys.mapNotNull { id -> graders[id]?.first?.testKey?.let { id to it } }.toMap()))
                    }
                    keepSoFar()
                    val toGrade = tasks.filter { it !in keep && it !in checked }
                    for ((g, its) in toGrade.groupBy { graderOf(it).id }.map { (_, l) -> graderOf(l.first()) to l }) {
                        if (qualityStop) break
                        // A grader that won't load leaves its tasks ungraded (asked again as a gap), the answers kept.
                        try {
                            onlyLoaded(c, listOf(g), ::show, p)
                        } catch (e: Exception) {
                            if (qualityStop) throw e
                            ApiLog.add("$qualityName: the grader ${g.name} couldn't be loaded (${e.message}): its tasks stay ungraded", "Test", isProblem = true)
                            for (task in its) {
                                order[task.id] = again?.raw?.order?.get(task.id) ?: QualityMath.order(names, task.id, seed)
                                verdicts[task.id] = ""
                            }
                            continue
                        }
                        for (task in its) {
                            if (qualityStop) break
                            show("${g.name} grades task ${tasks.indexOf(task) + 1} of ${tasks.size}: ${task.title}")
                            val shown = again?.raw?.order?.get(task.id) ?: QualityMath.order(names, task.id, seed)
                            val labels = QualityMath.labels(shown.size)
                            val prompt = QualityMath.gradePrompt(task, shown.mapIndexed { j, m ->
                                labels[j] to (answers.firstOrNull { it.task == task.id && it.model == m }?.text ?: "")
                            }, intro = QualityMath.gradeIntro(set.id))
                            order[task.id] = shown
                            verdicts[task.id] = try {
                                grade(c, g.id, prompt, task.title, shown.size, g.contextWindow)
                            } catch (e: Exception) {
                                if (qualityStop) throw e
                                ApiLog.add("$qualityName: grading ${task.title} failed (${e.message})", "Test", isProblem = true)
                                ""
                            }
                            keepSoFar()
                        }
                    }
                    if (qualityStop) throw MediaException("Stopped")
                    // A grader among the tested models: its own answers graded by a second grader too (the same
                    // tasks, side by side), so no model grades itself; tasks graded before and not asked again keep theirs.
                    val verdicts2 = HashMap<String, String>()
                    val judges2 = HashMap<String, String>()
                    again?.raw?.verdicts2?.forEach { (id, v) -> if (id !in asked && v.isNotBlank()) verdicts2[id] = v }
                    // A kept second grade keeps the name of who gave it.
                    again?.raw?.judges2?.forEach { (id, n) -> if (id in verdicts2) judges2[id] = n }
                    val secondOf = { t: QualityTask -> if (graders[t.id] != null) graders[t.id]?.second else judge2 }
                    val todo2 = tasks.filter { t ->
                        val g = graderOf(t)
                        val s2 = secondOf(t)
                        t.check.isBlank() && t.id !in verdicts2 && order[t.id] != null && s2 != null && s2.id != g.id &&
                            answers.any { it.model == g.testKey }
                    }
                    for ((s2, its) in todo2.groupBy { secondOf(it)!!.id }.map { (_, l) -> secondOf(l.first())!! to l }) {
                        if (qualityStop) break
                        try {
                            onlyLoaded(c, listOf(s2), ::show, p)
                        } catch (e: Exception) {
                            if (qualityStop) throw e
                            ApiLog.add("$qualityName: the second grader ${s2.name} couldn't be loaded (${e.message})", "Test", isProblem = true)
                            continue
                        }
                        for (task in its) {
                            if (qualityStop) break
                            show("${s2.name} grades task ${tasks.indexOf(task) + 1} of ${tasks.size}: ${task.title} (${graderOf(task).name}'s own answers)")
                            val shown = order.getValue(task.id)
                            val labels = QualityMath.labels(shown.size)
                            val prompt = QualityMath.gradePrompt(task, shown.mapIndexed { j, m ->
                                labels[j] to (answers.firstOrNull { it.task == task.id && it.model == m }?.text ?: "")
                            }, intro = QualityMath.gradeIntro(set.id))
                            verdicts2[task.id] = try {
                                grade(c, s2.id, prompt, task.title, shown.size, s2.contextWindow)
                            } catch (e: Exception) {
                                if (qualityStop) throw e
                                ApiLog.add("$qualityName: ${s2.name} grading ${task.title} failed (${e.message})", "Test", isProblem = true)
                                ""
                            }
                            judges2[task.id] = s2.testKey
                        }
                    }
                    if (qualityStop) throw MediaException("Stopped")
                    val second = judge2?.takeIf { j2 -> j2.id != judge.id && answers.any { it.model == judge.testKey } }
                    // A kept grade keeps its grader; the others: who graded them now.
                    val judges = verdicts.keys.mapNotNull { id ->
                        (if (keep.any { it.id == id }) again?.raw?.judges?.get(id) else graders[id]?.first?.testKey)?.let { id to it }
                    }.toMap()
                    QualityRaw(judge.testKey, answers, order, verdicts, set.id, second?.testKey.orEmpty(), verdicts2, judges,
                        judges2.filterKeys { it in judges })
                } finally {
                    // What was loaded before comes back (best effort; a failure is only logged).
                    try {
                        val now = Tools.runningIds(c, log = false)
                        for (id in now - before) Tools.stop(c, id)
                        Tools.loadBack(c, before - now, qualityName) { line.value = "Testing: $it…" }
                    } catch (e: Exception) {
                        ApiLog.add("$qualityName: couldn't load the earlier models back: ${e.message}", "Test", isProblem = true)
                    }
                }
            }
            val out = keepQuality(raw, "phone", replaces = again?.at ?: 0L, started = startedAt, redo = if (again == null) redo else emptySet())
            line.value = out
            ApiLog.add("$qualityName: " + out.replace("\n", " | "), "Test")
            Notifier.done(app, "$qualityName finished", out)
        } catch (e: Exception) {
            val stopped = qualityStop
            val head = if (stopped) "$qualityName: stopped by you" else "$qualityName failed: ${e.message}"
            // The finished answers and grades are kept as an incomplete test: "Ask only these again" completes it.
            val kept = part.get()?.takeIf { r -> r.answers.any { it.text.isNotBlank() } }
            val out = try {
                kept?.let { keepQuality(it, "phone", started = startedAt, redo = if (again == null) redo else emptySet()) }
            } catch (e2: Exception) {
                ApiLog.add("$qualityName: what it had couldn't be kept (${e2.message})", "Test", isProblem = true)
                null
            }
            val n = kept?.answers?.count { it.text.isNotBlank() } ?: 0
            val g = kept?.verdicts?.size ?: 0
            line.value = when {
                out != null -> "$head. Kept: ${count(n, "answer")} and ${count(g, "grade")}; the rest can be asked from the note below.\n$out"
                again != null -> "$head. The earlier results stay as they were."
                else -> "$head. Nothing was finished yet, so nothing is kept."
            }
            ApiLog.add(head + (if (out != null) "; $n answers and $g grades kept" else ""), "Test", isProblem = !stopped)
        } finally {
            qualityStop = false
            qualityClient = null
            NpuGate.testing = false
            deviceBusy.set(false)
            Background.set(app, "quality", null)
        }
    }
}

/**
 * A Science run's answers that were wrong or unreadable, said in the log once per run ([at]): one line per model
 * (5.8.148). Also at the app's start for a run kept as still to finish, so the pilot of 28 Dec 2026 needn't run again.
 */
internal fun Tests.scienceDetails(raw: QualityRaw, at: Long) {
    if (!QualityMath.isScience(raw.set) || prefs.getBoolean("science_said_$at", false)) return
    prefs.edit().putBoolean("science_said_$at", true).apply()
    for (m in raw.answers.map { it.model }.distinct()) {
        val mine = ScienceBank.ITEMS.mapNotNull { i -> raw.answers.firstOrNull { it.model == m && it.task == i.taskId }?.let { i.id to it } }.toMap()
        val flags = mine.mapValues { (_, a) -> listOfNotNull("twice the room".takeIf { a.doubleRoom }, "without thinking".takeIf { a.noThink }, "stopped at the length limit".takeIf { a.cut }).joinToString(", ") }
        val list = ScienceCheck.details(mine.mapValues { it.value.text }, flags, mine.filterValues { it.cut }.keys)
        if (list.isNotEmpty()) ApiLog.add("Science test (bank ${ScienceBank.VERSION}), $m, what it wrote where the answer was wrong or unreadable: " + list.joinToString(" | "), "Test")
    }
}
