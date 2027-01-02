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

/**
 * Room for the grader per task, as on the NAS (agent grade_room): 16,000 let one task run 14 minutes for nothing.
 * Measured 29 Nov with one model's answers (Qwen3.8 grading): 387 to 2,941 tokens. So 6,000 for one answer, 1,500
 * more for each further answer side by side, at most 16,000; the log keeps measuring, to tune it with nine.
 */
internal const val GRADE_ROOM = 6000

/** Who "graded" a set checked entirely by code (the quick check). */
internal const val CHECKED_BY = "the app"
internal fun gradeRoom(answers: Int, reasoning: Boolean = false, long: Boolean = false, context: Int? = null, chars: Int = 0): Int {
    val base = GRADE_ROOM + 1500 * (answers - 1).coerceAtLeast(0)
    val room = when {
        // Ten to twelve answers side by side (5.8.31, agent 2.9.12: the pickers take twelve): the rule runs on at
        // 1,500 tokens an answer, to 24,000 for twelve, twice that for a reasoning task or long answers.
        answers >= 10 -> minOf(WIDE_GRADE_ROOM, GRADE_ROOM + 1500 * answers).let { if (reasoning || long) 2 * it else it }
        // Reasoning, or long answers whatever the task is called: twice the room, 16,000 to 32,000 (5.7.12): grading
        // nine answers to the reasoning task thought past 16,000 and wrote nothing.
        reasoning || long -> (2 * base).coerceIn(16000, MAX_GRADE_ROOM)
        else -> minOf(16000, base)
    }
    // Never more than the grader's context window has left after the prompt (about 3 characters a token), where the
    // Tiiny says how large it is.
    return if (context != null && context > 0) minOf(room, context - chars / 3 - 500).coerceAtLeast(2000) else room
}

/** The room for twelve answers side by side; a reasoning task or long answers get twice this. */
internal const val WIDE_GRADE_ROOM = 24000

/** The most a grading may be given once more after an empty one at its cap, for this many answers and this grader. */
internal fun mostGradeRoom(answers: Int, context: Int? = null, chars: Int = 0): Int {
    val most = if (answers >= 10) 2 * WIDE_GRADE_ROOM else MAX_GRADE_ROOM
    return if (context != null && context > 0) minOf(most, context - chars / 3 - 500).coerceAtLeast(2000) else most
}

/** The most room a grading gets: also what an empty grading at its cap is given once more. */
internal const val MAX_GRADE_ROOM = 32000

/** Answers this long to grade side by side (about 6,000 tokens of them) get the reasoning task's room too. */
internal const val LONG_GRADE_CHARS = 24_000

/** Room for a thinking model to think before it answers a task; twice this when it ran out. */
internal const val THINK_ROOM = 16384

/**
 * Job titles: "<what> · <details>", the same pattern for every job on the NAS. FRESH_TITLE: a job that writes a fresh
 * set of quality tasks (its answer becomes the set, NightShift.import).
 */
internal const val FRESH_TITLE = "New Quality set"
internal const val RECS_TITLE = "Recommended models"

/** "1 model", "3 models". */
internal fun count(n: Int, word: String) = "$n $word" + if (n != 1) "s" else ""
internal fun count(n: Long, word: String) = "$n $word" + if (n != 1L) "s" else ""

/** The short name of a set of tasks for a job's title: "Reference" or "Quality set". */
/**
 * The log's line for one table cleared. 5.9.0: the Science and Truth statistics are named as their own; the line
 * said "Quality statistics: Science cleared by you".
 */
internal fun clearedSaid(setId: String, title: String, gone: Int): String =
    if (QualityMath.isApart(setId)) "$title statistics: cleared by you (${count(gone, "result")}; the other tests' results stay)"
    else "Quality statistics: $title cleared by you (${count(gone, "result")}; the other tables stay)"

internal fun setShort(setId: String) = when (setId) { QualityMath.REFERENCE -> "Reference"; QualityMath.QUICK -> "Quick check"; else -> if (QualityMath.isScience(setId)) "Science" else if (QualityMath.isTruth(setId)) "Truth" else "Quality set" }

/**
 * The speed and quality tests of the Tests page: run on the phone, or on the NAS agent (which measures the same and
 * sends back the raw values; SpeedMath and QualityMath turn them into results either way). Owned by the
 * StudioViewModel, sharing its guard on the Tiiny's models ([deviceBusy]) so a test never swaps models under a job.
 */
class Tests(
    internal val app: Application,
    internal val scope: CoroutineScope,
    internal val prefs: SharedPreferences,
    internal val client: () -> DeviceClient,
    internal val deviceBusy: MutableStateFlow<Boolean>,
    internal val note: (String) -> Unit,
    internal val clearChatSpeeds: () -> Unit,
    /** Brings a finished NAS job into the app (NightShift.import); its text. */
    internal val importJob: (NasAgent.NasJob) -> String,
    /** A job was just queued on the NAS: the queue is read again at once, so the page shows it (5.7.9). */
    internal val onQueued: () -> Unit = {},
) {
    // ---------- on the NAS agent: run now (followed here) or tonight ----------

    /** The NAS job this page follows right now (a test running on the NAS), so the general sync leaves it alone. */
    @Volatile
    var followedJob: String? = null
        private set

    private val SENDING = "Sending it to the NAS…"

    /**
     * Sends a test to the NAS agent. [night]: queued for the night shift. Else it runs now on the NAS, followed here
     * in [flow] like a phone test (and Stop reaches it); the models stay untouched by the phone meanwhile. When the
     * NAS can't take it (unreachable, older than 2.0), [fallback] runs it on the phone.
     */
    internal fun onNas(
        flow: MutableStateFlow<String?>, kind: String, title: String, spec: JSONObject, night: Boolean,
        /** Told the NAS job's id once it's sent (to know later what it was asked). */
        onSent: (String) -> Unit = {},
        fallback: () -> Unit,
    ) {
        // Into the NAS's queue without following it there: for tonight, or (5.8.101) behind the test it is running.
        fun queue(whenToRun: String, said: () -> String) {
            // One tap, one job: a second tap while it's being sent does nothing (it showed nothing, so it was tapped again).
            if (flow.value == SENDING) return
            flow.value = SENDING
            scope.launch {
                flow.value = try {
                    withContext(Dispatchers.IO) { NightShift.submit(app, kind, whenToRun, title, spec) }.also {
                        onSent(it.id)
                        onQueued()
                        waitFor(if (flow === _speed) "speed" else if (flow === _decision) "decision" else if (flow === _temperature) "temperature" else if (flow === _memory) "memory" else if (flow === _reuse) "reuse" else if (flow === _translate) "translate" else if (flow === _science) "science" else if (flow === _truth) "truth" else "quality", it.id)
                    }
                    said()
                } catch (e: Exception) {
                    "Couldn't send it to the NAS: ${e.message}"
                }
            }
        }
        if (night) {
            queue("night") { NightShift.queuedText(app, title, "The results come into the app in the morning.") }
            return
        }
        if (flow.value?.startsWith("Testing") == true) return
        // 5.8.101: the NAS runs its jobs one after the other, so a second test for now waits there behind the one it is
        // running, instead of being refused here (23 Dec 2026: "I queued the second job but the queue did not work").
        // Only behind a test on the NAS: a test or job the phone itself runs still refuses it, as before.
        if (deviceBusy.value && followedJob != null) {
            queue("now") { "$QUEUED_BEHIND: $title. It starts when that one is done, and its result comes into the app then." }
            ApiLog.add("$title: sent to the NAS behind the test it is running", "Test")
            return
        }
        if (!phoneBegins(kind, "$title on the NAS", flow, PhoneRun())) return
        flow.value = "Testing on the NAS…"
        scope.launch {
            var sent = false
            // The NAS didn't answer the sending, and couldn't be asked whether the test arrived: not known.
            var unsure = false
            try {
                val job = try {
                    withContext(Dispatchers.IO) { NightShift.submit(app, kind, "now", title, spec) }
                } catch (e: Exception) {
                    // The answer may be what got lost, not the request (5.8.29): the NAS is asked whether it has the
                    // test. Before, the phone ran it too, beside the NAS's own run, and each unloaded the other's models.
                    val there = withContext(Dispatchers.IO) { runCatching { NasAgent.jobs(NightShift.connectors(app), log = false) } }
                    // The same test, waiting or running there (by its name, not its time: the two clocks may differ).
                    val mine = there.getOrNull()?.filter { j -> j.kind == kind && j.title == title && j.active && j.whenToRun != "night" }?.maxByOrNull { it.created }
                    if (mine == null) {
                        unsure = there.isFailure && (e.message ?: "").contains("time", ignoreCase = true)
                        throw e
                    }
                    ApiLog.add("$title: the NAS didn't answer the sending, but it has the test: following it there", "Test")
                    mine
                }
                onSent(job.id)
                onQueued()
                sent = true
                followedJob = job.id
                var misses = 0
                while (true) {
                    kotlinx.coroutines.delay(5_000)
                    val list = try {
                        withContext(Dispatchers.IO) { NasAgent.jobs(NightShift.connectors(app), log = false) }
                    } catch (e: MediaException) {
                        if (++misses < 12) continue
                        // A minute without the NAS: the test goes on there; its result comes in when the app reaches it.
                        throw MediaException("The NAS doesn't answer: the test goes on there, and its result comes in when the app reaches it again.")
                    }
                    misses = 0
                    // The NAS answered and the test isn't in its list (5.8.31): taken out of the queue there (✕), which
                    // is said at once. It was counted as "no answer" for a minute and then said to go on there.
                    val j = list.firstOrNull { it.id == job.id } ?: run {
                        // What the app kept for this job's result goes with it (5.8.84: it stayed in the settings for good).
                        prefs.edit().remove("speed_req_${job.id}").remove("quality_again_${job.id}").remove("quality_redo_${job.id}").apply()
                        scienceUntry(job.id)
                        throw MediaException("$title: taken out of the queue on the NAS, so there is no result.")
                    }
                    if (j.active) {
                        flow.value = "Testing on the NAS: ${j.progress.ifBlank { "waiting for its turn" }}…"
                        continue
                    }
                    val out = withContext(Dispatchers.IO) {
                        // Its removal failing isn't the test failing: the result is here, and the next sync removes it.
                        importJob(j).also { runCatching { NasAgent.deleteJob(NightShift.connectors(app), j.id, log = false) } }
                    }
                    flow.value = out
                    ApiLog.add("$title on the NAS: " + out.replace("\n", " | "), "Test")
                    // A test you stopped isn't announced as finished (5.8.31).
                    if (j.status != "stopped") Notifier.done(app, "$title finished", out)
                    break
                }
            } catch (e: Exception) {
                flow.value = if (sent) e.message ?: "The NAS test stopped."
                else if (unsure) "The NAS didn't answer, so it isn't known whether it took the test. It isn't run on the phone as well: two tests at once would spoil each other. Look at the queue (🌙) in a moment, or start it again."
                else "The NAS couldn't take the test (${e.message}): it runs on the phone instead."
                // A test that was sent and then lost sight of is in the log too (5.8.31: only the screen said so).
                // A message that names the test already isn't given its name twice (5.8.108).
                if (sent) ApiLog.add((e.message ?: "no longer followed").let { m -> if (m.startsWith("$title:")) m else "$title on the NAS: $m" }, "Test")
                if (!sent) ApiLog.add(if (unsure) "$title: the NAS didn't answer the sending nor the question whether it arrived (${e.message}); not run on the phone as well" else "$title: the NAS couldn't take it (${e.message}); running on the phone", "Test", isProblem = true)
            } finally {
                followedJob = null
                _speedStopping.value = false
                for (r in listOf(decisionRun, memoryRun, qualityRun, reuseRun, speedRun, temperatureRun, translateRun)) r.stop = false
                NpuGate.testing = false
                deviceBusy.value = false
                Background.set(app, kind, null)
            }
            if (!sent && !unsure) fallback()
        }
    }

    /** Stop for a test on the NAS: after its current step, or at once. */
    internal fun stopOnNas(now: Boolean) {
        val id = followedJob ?: return
        scope.launch(Dispatchers.IO) {
            try {
                NasAgent.stopJob(NightShift.connectors(app), id, now)
            } catch (e: Exception) {
                ApiLog.add("Couldn't stop the test on the NAS: ${e.message}", "Test", isProblem = true)
            }
        }
    }

    /**
     * The speed test of [pairs] (main model, helper) on the NAS: now ([night] false) or tonight. Without the NAS,
     * the phone runs it.
     */
    fun speedOnNas(pairs: List<Pair<ModelInfo, ModelInfo>>, runs: Int, night: Boolean) {
        if (pairs.isEmpty()) return
        val title = "Speed test · " + if (pairs.size == 1) "${pairs[0].first.name} + ${pairs[0].second.name}" else count(pairs.size, "pair")
        onNas(_speed, "speed", title, NightShift.speedSpec(pairs, runs), night, onSent = { id -> rememberRequested(id, pairs) }) {
            // Always the way that loads each pair itself (5.8.29): the one-pair test expects both loaded, and a test
            // that fell back from the NAS failed every run with "is not loaded".
            speedTestPairs(pairs, runs)
        }
    }


    /**
     * [only] (5.8.153): the tasks to ask instead of the set chosen under Tasks (the Science test's, which is no choice
     * there any more). [redo]: its tasks are answered for results that exist already; the answers are merged into each
     * model's newest result of the set, whose other grades stay.
     */
    fun qualityOnNas(models: List<ModelInfo>, judge: ModelInfo, night: Boolean, again: LastQuality? = null, judge2: ModelInfo? = null, only: QualitySet? = null, redo: Set<String> = emptySet(), sent: (jobId: String) -> Unit = {}) {
        // No model to ask: only the grader's own answers graded by the second grader (from the answers kept).
        if (models.isEmpty() && (again == null || judge2 == null)) return
        rememberIds(models + judge + listOfNotNull(judge2))
        val set = again?.let { taskSet(it.raw.set) } ?: only ?: chosenTaskSet()
        val title = setShort(set.id) + " · " + when {
            models.isEmpty() -> "${judge.name}'s own answers graded by ${judge2!!.name}"
            again != null -> count(models.size, "model") + " asked again"
            redo.isNotEmpty() -> count(models.size, "model") + ", " + count(set.tasks.size, "open question")
            else -> count(models.size, "model")
        }
        onNas(lineOf(set.id), "quality", title, qSpec(models, judge, set, again?.raw, judge2 = judge2), night,
            onSent = { id ->
                if (again != null) prefs.edit().putLong("quality_again_$id", again.at).apply()
                if (again == null && redo.isNotEmpty()) prefs.edit().putString("quality_redo_$id", redo.joinToString(",")).apply()
                sent(id)
            }) {
            qualityTest(models, judge, again, judge2, only, redo)
        }
    }

    // ---------- what's waiting on the NAS for the speed, quality and fresh-set lines ----------

    private val _pending = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Line ("speed", "quality", "science", "truth", "fresh") → the NAS job its "Added to tonight's queue" message is about. */
    val pending: StateFlow<Map<String, String>> = _pending.asStateFlow()

    private fun flowOf(line: String) = when (line) {
        "speed" -> _speed
        "quality" -> _quality
        "science" -> _science
        "truth" -> _truth
        "decision" -> _decision
        "temperature" -> _temperature
        "memory" -> _memory
        "reuse" -> _reuse
        "translate" -> _translate
        else -> _fresh
    }

    internal fun waitFor(line: String, jobId: String) {
        _pending.value = _pending.value + (line to jobId)
    }

    /** A NAS job came in: the line that waited for it shows its result instead of "Added to tonight's queue". */
    fun jobDone(jobId: String, text: String) {
        val line = _pending.value.entries.firstOrNull { it.value == jobId }?.key ?: return
        _pending.value = _pending.value - line
        flowOf(line).value = "🌙 From the NAS: " + text
    }

    /** The queue as it is now: a line waiting for a job that's gone (taken out with ✕) forgets it. */
    fun queueSeen(active: List<NasAgent.NasJob>) {
        val ids = active.map { it.id }.toSet()
        for ((line, id) in _pending.value) if (id !in ids && flowOf(line).value?.isQueued() == true) {
            _pending.value = _pending.value - line
            flowOf(line).value = null
        }
    }

    // ---------- only what failed, again ----------

    /** A pair of a speed test that didn't finish (a failure, a lost Tiiny), to test again on its own. */
    data class FailedPair(val bigId: String, val bigName: String, val smallId: String, val smallName: String)

    private fun pairsJson(l: List<FailedPair>) = JSONArray(l.map {
        JSONObject().put("big", it.bigId).put("big_name", it.bigName).put("small", it.smallId).put("small_name", it.smallName)
    }).toString()

    private fun pairsFrom(raw: String?): List<FailedPair> = try {
        val a = JSONArray(raw ?: "[]")
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { FailedPair(it.optString("big"), it.optString("big_name"), it.optString("small"), it.optString("small_name")) }
    } catch (e: Exception) {
        emptyList()
    }

    internal val _speedFailed = MutableStateFlow(pairsFrom(prefs.getString("speed_failed", null)))
    /** The pairs of the last speed test that didn't finish; empty: none. */
    val speedFailed: StateFlow<List<FailedPair>> = _speedFailed.asStateFlow()

    internal fun setSpeedFailed(l: List<FailedPair>) {
        _speedFailed.value = l
        prefs.edit().putString("speed_failed", pairsJson(l)).apply()
    }

    fun forgetSpeedFailed() = setSpeedFailed(emptyList())

    internal fun failedOf(pairs: List<Pair<ModelInfo, ModelInfo>>) = pairs.map { (b, s) -> FailedPair(b.id, b.testKey, s.id, s.testKey) }

    /** What a speed test on the NAS was asked, so the pairs that don't come back can be offered again. */
    private fun rememberRequested(jobId: String, pairs: List<Pair<ModelInfo, ModelInfo>>) {
        prefs.edit().putString("speed_req_$jobId", pairsJson(failedOf(pairs))).apply()
    }

    /** A NAS speed test came in: the asked pairs it has no result for become the ones to test again. */
    fun speedImported(jobId: String, measured: Set<Pair<String, String>>) {
        val raw = prefs.getString("speed_req_$jobId", null) ?: return
        prefs.edit().remove("speed_req_$jobId").apply()
        setSpeedFailed(pairsFrom(raw).filter { (it.bigId to it.smallId) !in measured })
    }

    /** The last quality test as it came back, to ask only what failed again: its raw results and when it was kept. */
    data class LastQuality(val raw: QualityRaw, val at: Long, val by: String)

    private fun lastJson(l: LastQuality) = JSONObject().put("raw", QualityMath.rawJson(l.raw)).put("at", l.at).put("by", l.by)
    private fun lastFrom(o: JSONObject) = LastQuality(QualityMath.raw(o.getJSONObject("raw")), o.optLong("at"), o.optString("by", "phone"))

    /**
     * The recent quality tests still missing answers or grades (newest first, at most 5 per test), each to ask again on its own,
     * for the models you mark. A later test doesn't push an incomplete one out (before, only the last test was kept).
     */
    internal val _incomplete = MutableStateFlow(loadIncomplete())
    val incomplete: StateFlow<List<LastQuality>> = _incomplete.asStateFlow()

    // 5.8.148: a Science run kept as still to finish says once what its wrong and unreadable answers were.
    init { for (lq in _incomplete.value) runCatching { scienceDetails(lq.raw, lq.at) } }

    private fun loadIncomplete(): List<LastQuality> = try {
        prefs.getString("quality_incomplete", null)?.let { JSONArray(it) }?.let { a ->
            (0 until a.length()).mapNotNull { runCatching { lastFrom(a.getJSONObject(it)) }.getOrNull() }
        } ?: prefs.getString("quality_last", null)?.let { listOf(lastFrom(JSONObject(it))) }.orEmpty() // from before 5.3.16
    } catch (e: Exception) {
        emptyList()
    }

    /** The NAS job (in [queue]) that asks the incomplete test of [at] again, if one is queued or running. */
    fun againJob(at: Long, queue: List<NasAgent.NasJob>): NasAgent.NasJob? =
        queue.firstOrNull { it.kind == "quality" && it.status != "failed" && prefs.getLong("quality_again_${it.id}", 0L) == at }

    /** Drops an incomplete test from the list (you don't want it asked again). */
    fun forgetIncomplete(at: Long) = setIncomplete(_incomplete.value.filter { it.at != at })

    internal fun setIncomplete(l0: List<LastQuality>) {
        val l = l0.map { it.copy(raw = QualityMath.forAgain(it.raw)) }
        val keep = l.filter { lq ->
            val tasks = taskSet(lq.raw.set).tasks
            val (a, g) = QualityMath.missing(lq.raw, tasks)
            a.isNotEmpty() || g.isNotEmpty() || QualityMath.selfGraded(lq.raw, tasks)
        }.let { QualityMath.mostPerTest(it, 5) { lq -> lq.raw.set } } // 5.9.0: five per test, not five in all
        _incomplete.value = keep
        prefs.edit().putString("quality_incomplete", JSONArray(keep.map { lastJson(it) }).toString()).remove("quality_last").apply()
    }

    /** The tasks a "double room" Gaps job asked again (read once, then forgotten). */
    fun redoOf(jobId: String): Set<String> = prefs.getString("quality_redo_$jobId", null).orEmpty().split(',')
        .filter { it.isNotBlank() }.toSet().also { if (it.isNotEmpty()) prefs.edit().remove("quality_redo_$jobId").apply() }

    /** When a NAS job asked only what failed of an earlier test: that test's time (its grades make way); 0 otherwise. */
    fun againOf(jobId: String): Long = prefs.getLong("quality_again_$jobId", 0L).also { if (it > 0) prefs.edit().remove("quality_again_$jobId").apply() }

    /** Model names → ids, for asking a past test's models again (the results name them, the Tiiny wants ids). */
    internal fun rememberIds(models: List<ModelInfo>) {
        val o = try { JSONObject(prefs.getString("quality_ids", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        for (m in models) o.put(m.testKey, m.id)
        prefs.edit().putString("quality_ids", o.toString()).apply()
    }

    /** The second grader for asking [last] again: the one it had, if still there, else the best after the grader. */
    fun judge2Of(last: LastQuality, chatModels: List<ModelInfo>, judge: ModelInfo): ModelInfo? {
        if (last.raw.judgeName == CHECKED_BY) return null // checked by the app: nothing to grade a second time
        val (tested, _) = modelsOf(last, chatModels)
        if (tested.none { it.id == judge.id }) return null
        return chatModels.firstOrNull { it.testKey == last.raw.judge2Name && it.id != judge.id } ?: secondGrader(chatModels, judge, tested)
    }

    /** The models of [last] (and its grader) among [chatModels], by the names its results use. */
    fun modelsOf(last: LastQuality, chatModels: List<ModelInfo>): Pair<List<ModelInfo>, ModelInfo?> {
        val ids = try { JSONObject(prefs.getString("quality_ids", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        fun find(name: String) = chatModels.firstOrNull { it.id == ids.optString(name) } ?: chatModels.firstOrNull { it.testKey == name }
        val tested = last.raw.answers.map { it.model }.distinct().mapNotNull { find(it) }
        // A set the app checks has no grader, and the request still needs a model named (it grades nothing): one of
        // the tested stands in, as at the test's start (5.8.149). Until then such a test could never be asked again:
        // "No grader: pick one first", and Gaps passed it by.
        return tested to (find(last.raw.judgeName) ?: if (last.raw.judgeName == CHECKED_BY) tested.firstOrNull() ?: chatModels.firstOrNull() else null)
    }

    // ---------- speed test: one model at a time, or two at once ----------

    internal val _speed = MutableStateFlow<String?>(null)

    /** Stop: a test of several pairs ends at the next pause, Cancel now breaks off the request under way. */
    internal val speedRun = PhoneRun()
    internal var speedStop by speedRun::stop
    /** Stop asked while the phone has a model write a new Quality set (5.8.34: it had no stop). */
    @Volatile internal var freshStop = false
    fun stopFresh() { freshStop = true }
    /** The speed test's progress, then its result. */
    val speed: StateFlow<String?> = _speed.asStateFlow()

    // Prompt enhancers were tested before 5.4.0 by mistake: their old results are left out. 400 (5.8.31; 100 before): one
    // run of 3 helpers × 12 main models is 36 records, so 100 held under three runs.
    internal val speedKept = KeptList(prefs, "speed_history", "Speed", 400, SpeedRecord::json) { o -> SpeedRecord.from(o).takeIf { !isPromptEnhancerName(it.big) && !isPromptEnhancerName(it.small) } }
    internal val _speedHistory get() = speedKept.flow
    /** Every speed test, newest first (the last 400). */
    val speedHistory: StateFlow<List<SpeedRecord>> = _speedHistory.asStateFlow()

    internal val _speedStopping = MutableStateFlow(false)
    /** Asked to stop after the current step: the button says so. */
    val speedStopping: StateFlow<Boolean> = _speedStopping.asStateFlow()

    internal val _quality = MutableStateFlow<String?>(null)
    /** The quality test's progress, then its result. */
    val quality: StateFlow<String?> = _quality.asStateFlow()

    // 5.9.0: the Science and Truth tests have lines of their own. The three shared one, so a run of one showed under
    // all three parts, and of two jobs queued for the night only the later one kept its line.
    internal val _science = MutableStateFlow<String?>(null)
    /** The Science test's progress, then its result. */
    val science: StateFlow<String?> = _science.asStateFlow()
    internal val _truth = MutableStateFlow<String?>(null)
    /** The Truth test's progress, then its result. */
    val truth: StateFlow<String?> = _truth.asStateFlow()

    /** The line of the test that [setId] belongs to. */
    internal fun lineOf(setId: String): MutableStateFlow<String?> = when (QualityMath.lineName(setId)) { "truth" -> _truth; "science" -> _science; else -> _quality }

    internal val qualityRun = PhoneRun()
    internal var qualityStop by qualityRun::stop
    /** What the test running on the phone is called in its status and log lines ([QualityMath.testName]; one runs at a time). */
    @Volatile internal var qualityName = "Quality test"
    /** The kind the running test's grading time is kept under ([TestTime.gradeKind]). */
    @Volatile internal var qualityGradeKind = "grade"

    internal val decisionRun = PhoneRun()

    internal val qualityKept = KeptList(prefs, "quality_history", "Quality", 200, QualityRecord::json) { o -> QualityRecord.from(o).takeIf { !isPromptEnhancerName(it.model) } }
    internal val _qualityHistory get() = qualityKept.flow
    /** Every model's quality grades, newest first (the last 200). */
    val qualityHistory: StateFlow<List<QualityRecord>> = _qualityHistory.asStateFlow()

    // ---------- three levels: Quick check (the floor), Reference (fixed), Quality (the one current set) ----------

    internal val _sets = MutableStateFlow(loadSets().take(1))
    /** The current Quality set (a list of one, or none yet): the best model's graded tasks plus the app's harder checks. */
    val freshSets: StateFlow<List<QualitySet>> = _sets.asStateFlow()

    // 5.8.149: a kept Science run's unreadable answers count as not given from now on, so they alone can be asked again
    // ([QualityMath.forAgain]); after the log has said what they were (the init above). Down here, not up there:
    // setIncomplete looks the run's tasks up, which needs the sets and the results (declared above this line).
    init {
        runCatching { if (_incomplete.value.any { QualityMath.forAgain(it.raw) != it.raw }) setIncomplete(_incomplete.value) }
            .onFailure { ApiLog.add("Tests: a kept Science run couldn't be prepared for asking again (${it.javaClass.simpleName})", "Test", isProblem = true) }
    }

    // The system test: only the last check is kept (it shows again after a restart), not three as in other tests.
    internal val _system = MutableStateFlow(SystemReport.fromJson(prefs.getString("system_last", null)))
    internal fun keepSystem(r: SystemReport) = prefs.edit().putString("system_last", r.json()).apply()
    /** The system test's checklist (Tests → System test). */
    val system: StateFlow<SystemReport> = _system.asStateFlow()
    init {
        // The nightly System test (a background worker) finished while the app is open: its list shows here at once.
        scope.launch { NightCheck.done.collect { r -> if (r != null && !_system.value.running) _system.value = r } }
    }
    /** The system test that runs now, by its start time; 0: none, or stopped (what a stopped one still reports is dropped). */
    @Volatile internal var systemRun = 0L

    internal val _decision = MutableStateFlow<String?>(null)

    /** The decision test: "Testing…" while it runs, then its ranking. */
    val decision: StateFlow<String?> = _decision.asStateFlow()

    internal val decisionKept = KeptList(prefs, "decision_history", "Decision", 200, DecisionRecord::json, DecisionRecord::from)
    internal val _decisionHistory get() = decisionKept.flow
    /** Every decision test result kept (the newest 200), newest first. */
    val decisionHistory: StateFlow<List<DecisionRecord>> = _decisionHistory.asStateFlow()

    // ---------- the temperature test (5.8.28: several models, the NAS, statistics) ----------

    internal val _temperature = MutableStateFlow<String?>(null)
    /** The temperature test: "Testing…" while it runs, then one line a model. */
    val temperature: StateFlow<String?> = _temperature.asStateFlow()

    internal val temperatureRun = PhoneRun()

    internal val tempKept = KeptList(prefs, "temp_history", "Temperature", 120, TempRecord::json, TempRecord::from)
    internal val _tempHistory get() = tempKept.flow
    val tempHistory: StateFlow<List<TempRecord>> = _tempHistory.asStateFlow()

    // ---------- the memory test (5.8.88) ----------

    internal val _memory = MutableStateFlow<String?>(null)
    /** The memory test: "Testing…" while it runs, then one line a model. */
    val memory: StateFlow<String?> = _memory.asStateFlow()

    internal val memoryRun = PhoneRun()

    internal val memKept = KeptList(prefs, "mem_history", "Memory", 200, MemRecord::json, MemRecord::from)
        .also { MemLearn.load(app); Timings.load(app); TestWhere.load(app); ImageFacts.load(app) }
    internal val _memHistory get() = memKept.flow
    val memHistory: StateFlow<List<MemRecord>> = _memHistory.asStateFlow()

    init { countKeptMem() }

    // ---------- the reuse check (5.8.89) ----------

    internal val _reuse = MutableStateFlow<String?>(null)
    /** The reuse check: "Testing…" while it runs, then one line a model. */
    val reuse: StateFlow<String?> = _reuse.asStateFlow()

    internal val reuseRun = PhoneRun()

    internal val reuseKept = KeptList(prefs, "reuse_history", "Reuse", 200, ReuseRecord::json, ReuseRecord::from)
    internal val _reuseHistory get() = reuseKept.flow
    val reuseHistory: StateFlow<List<ReuseRecord>> = _reuseHistory.asStateFlow()

    // ---------- the Translate test (5.8.96) ----------

    internal val _translate = MutableStateFlow<String?>(null)
    /** The Translate test: "Testing…" while it runs, then one line a model. */
    val translate: StateFlow<String?> = _translate.asStateFlow()

    internal val translateRun = PhoneRun()

    init {
        // Other texts, other marks (5.8.97): what was graded on an earlier set of texts doesn't compare, so it goes.
        if (prefs.getInt("translate_texts", 1) != TranslateTexts.VERSION) {
            if (prefs.contains("translate_history")) ApiLog.add("Translate statistics start afresh: the test's texts changed, and marks of the old ones don't compare.", "Test")
            prefs.edit().remove("translate_history").putInt("translate_texts", TranslateTexts.VERSION).apply()
        }
    }
    /** Each direction's marks (not what was written: that is in the log), the newest 4,000 directions. */
    internal val translateKept = KeptList(prefs, "translate_history", "Translate", 4000, TranslateRecord::json, TranslateRecord::from)
        .also { TranslateTop.ids = TranslateTest.top(it.list) }
    internal val _translateHistory get() = translateKept.flow
    val translateHistory: StateFlow<List<TranslateRecord>> = _translateHistory.asStateFlow()

    init {
        // Once (5.8.100): the Spanish hard-case text names its person now, so its marks so far go; the rest stays
        // (a whole run of 13 models and five languages took 2 h 37 min).
        if (!prefs.getBoolean("translate_es4", false)) {
            val l = translateKept.list
            val fixed = l.map { r -> if (r.from == "Spanish" && r.marks.size > 3 && !r.marks[3].isNaN()) r.copy(marks = r.marks.mapIndexed { n, m -> if (n == 3) Double.NaN else m }) else r }
            prefs.edit().putBoolean("translate_es4", true).apply()
            if (fixed != l) {
                translateKept.change { fixed }
                TranslateTop.ids = TranslateTest.top(fixed)
                ApiLog.add("Translate statistics: the marks of the Spanish hard-case text are taken out, because its wording changed; all other marks stay.", "Test")
            }
        }
    }

    init { scope.launch { OsSeen.seen.collect { l -> if (l.isNotEmpty()) withContext(Dispatchers.IO) { fillOs(l) } } } }

    // ---------- a phone test behind a job on the NAS (5.8.28) ----------

    /** A test to run on the phone ([what]) that waits for the job the NAS is running ([behind]). */
    class Held(val what: String, val behind: String, val start: () -> Unit)

    private val _held = MutableStateFlow<Held?>(null)
    val held: StateFlow<Held?> = _held.asStateFlow()

    /** The title of the job the NAS is running now, as the app last saw its queue (set by the view model). */
    @Volatile var nasRunning: () -> String? = { null }

    /** Starts a phone test, or holds it while the NAS runs a job (both on the Tiiny at once spoil each other's times). */
    fun phoneStart(what: String, start: () -> Unit) {
        val behind = nasRunning()
        if (behind == null) start() else {
            _held.value = Held(what, behind, start)
            ApiLog.add("$what waits for the NAS's job \"$behind\"", "Test")
        }
    }

    /** "Start now", or the NAS's job is done. */
    fun heldStart() { _held.value?.let { _held.value = null; it.start() } }

    fun heldCancel() { _held.value = null }

    /** The NAS's queue was read again: a held test starts once nothing runs there. */
    fun nasQueueChanged() { if (_held.value != null && nasRunning() == null) heldStart() }

    internal val _fresh = MutableStateFlow<String?>(null)
    /** Making a fresh set on the phone: its progress, then what came of it. */
    val fresh: StateFlow<String?> = _fresh.asStateFlow()

    /** Part of a Quality set's update: [writer] (the best at these tasks) writes them anew. */
    data class FreshPart(val writer: ModelInfo, val tasks: List<QualityTask>)

    /** A renewed task: when, and the models that still owe a graded answer to the new version. */
    data class Renewal(val at: Long, val owed: Set<String>)

    /** What Gaps would do tonight: one job, the first kind with something to do, the recommended models first. */
    data class Gaps(
        val reference: List<ModelInfo>, val quality: List<ModelInfo>, val pairs: List<Pair<ModelInfo, ModelInfo>>,
        /** 5.8.105: the other tests' results of models updated since, by kind ([GAP_KINDS]). */
        val updated: Map<String, List<ModelInfo>> = emptyMap(),
    ) {
        val count get() = reference.size + quality.size + pairs.size + updated.values.sumOf { it.size }
    }



    @Volatile internal var autoWaitSaid = ""
    /** That the NAS agent is too old to be sent tests, as last said. */
    @Volatile internal var autoOldSaid = ""
    /** The NAS didn't answer the last round (said once until it answers again). */
    @Volatile internal var autoNasLost = false
    /** The chat models as last seen (autoTests, every few minutes): their versions go with each result kept. */
    @Volatile internal var knownModels: List<ModelInfo> = emptyList()

    /** Every model on the Tiiny as the Tests page last saw it: statistics' "Installed on Tiiny" goes by these. */
    @Volatile internal var installedModels: List<ModelInfo> = emptyList()
    /** What the tests last put first among the recommendations (TestsRecs): said in the log once per change. */
    @Volatile internal var recsSaid: String? = null

    fun knownIds(): Set<String> = (installedModels + knownModels).map { it.id }.toSet()
}
