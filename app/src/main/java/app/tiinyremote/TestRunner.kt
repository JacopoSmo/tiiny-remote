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
    internal val deviceBusy: AtomicBoolean,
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
    private fun onNas(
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
        if (deviceBusy.get() && followedJob != null) {
            queue("now") { "$QUEUED_BEHIND: $title. It starts when that one is done, and its result comes into the app then." }
            ApiLog.add("$title: sent to the NAS behind the test it is running", "Test")
            return
        }
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: run the test when it's done.")
            return
        }
        NpuGate.testing = true
        flow.value = "Testing on the NAS…"
        Background.set(app, kind, "$title on the NAS")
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
                speedStop = false
                _speedStopping.value = false
                qualityStop = false
                decisionStop = false
                temperatureStop = false
                memoryStop = false
                reuseStop = false
                translateStop = false
                NpuGate.testing = false
                deviceBusy.set(false)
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

    /** Set by Stop: a test of several pairs ends at the next pause. */
    @Volatile
    internal var speedStop = false
    /** Stop asked while the phone has a model write a new Quality set (5.8.34: it had no stop). */
    @Volatile internal var freshStop = false
    fun stopFresh() { freshStop = true }
    /** The speed test's progress, then its result. */
    val speed: StateFlow<String?> = _speed.asStateFlow()

    internal val _speedHistory = MutableStateFlow(loadSpeedHistory())
    /** Every speed test, newest first (the last 400). */
    val speedHistory: StateFlow<List<SpeedRecord>> = _speedHistory.asStateFlow()

    /** The client of the running speed test, for Cancel now. */
    @Volatile
    internal var speedClient: DeviceClient? = null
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

    @Volatile
    internal var qualityStop = false
    /** What the test running on the phone is called in its status and log lines ([QualityMath.testName]; one runs at a time). */
    @Volatile internal var qualityName = "Quality test"
    /** The kind the running test's grading time is kept under ([TestTime.gradeKind]). */
    @Volatile internal var qualityGradeKind = "grade"
    @Volatile
    internal var qualityClient: DeviceClient? = null

    /** ■ Stop for the decision test (5.8.28), on the phone or followed on the NAS. */
    @Volatile
    internal var decisionStop = false
    @Volatile
    internal var decisionClient: DeviceClient? = null

    internal val _qualityHistory = MutableStateFlow(loadQuality())
    /** Every model's quality grades, newest first (the last 200). */
    val qualityHistory: StateFlow<List<QualityRecord>> = _qualityHistory.asStateFlow()

    private fun loadQuality(): List<QualityRecord> = try {
        val a = JSONArray(prefs.getString("quality_history", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> QualityRecord.from(o) } }
            .filter { !isPromptEnhancerName(it.model) }
    } catch (e: Exception) {
        // Not silently empty (5.8.88): the next result kept would have written over what couldn't be read.
        prefs.getString("quality_history", null)?.let { prefs.edit().putString("quality_history.unreadable", it).apply() }
        ApiLog.add("Quality statistics couldn't be read (${e.message}): kept aside on the phone, the list starts empty", "Test", isProblem = true)
        emptyList()
    }

    fun clearQualityHistory() {
        // 5.8.154: the Science results stay: they are no part of these statistics any more, and have their own Clear.
        // 5.8.161: the Truth test's likewise.
        val science = _qualityHistory.value.filter { QualityMath.isApart(it.set) }
        prefs.edit().putString("quality_history", JSONArray(science.map { it.json() }).toString()).apply()
        _qualityHistory.value = science
        // Said in the log (5.8.88): on 22 Dec 2026 results were gone and nothing told whether they had been cleared.
        ApiLog.add("Quality statistics: cleared by you (Clear history)" + if (science.isEmpty()) "" else "; the Science and Truth results stay", "Test")
    }

    /** One table's results alone (5.8.128): its kept results and its unfinished tests go; every other set stays. */
    fun clearQualitySet(setId: String, title: String) {
        val list = _qualityHistory.value.filter { it.set != setId }
        val gone = _qualityHistory.value.size - list.size
        prefs.edit().putString("quality_history", JSONArray(list.map { it.json() }).toString()).apply()
        _qualityHistory.value = list
        setIncomplete(_incomplete.value.filter { it.raw.set != setId })
        ApiLog.add(clearedSaid(setId, title, gone), "Test")
        // The recommendations follow the results that are left, at once (else at the next round of the tests by themselves).
        recsNow(knownModels)
    }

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

    internal val _decisionHistory = MutableStateFlow(
        runCatching { JSONArray(prefs.getString("decision_history", "[]")) }.getOrDefault(JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(DecisionRecord::from) }
        },
    )
    /** Every decision test result kept (the newest 200), newest first. */
    val decisionHistory: StateFlow<List<DecisionRecord>> = _decisionHistory.asStateFlow()

    /** A test's results, kept with one time (the test's), so "the last three tests" find them together. */
    internal fun keepDecision(list: List<DecisionRecord>, at: Long = System.currentTimeMillis(), by: String = "phone") {
        if (list.isEmpty()) return
        noteOs("decision")
        DecisionTest.missed(list).takeIf { it.isNotBlank() }?.let { ApiLog.add("Decision test, missed questions:\n$it", "Test", isProblem = false) }
        // The versions they were measured with (a NAS result: as the phone sees the models now).
        noteVersions(list.mapNotNull { r -> (installedModels + knownModels).firstOrNull { it.id == r.id }?.let { "decision:${it.testKey}" to it.versionLabel } }.toMap())
        synchronized(_decisionHistory) {
            for (r in list) TestTime.note(app, "decision", r.id, r.took)
            val all = (list.map { it.copy(at = at, by = by) } + _decisionHistory.value).take(200)
            prefs.edit().putString("decision_history", JSONArray(all.map { it.json() }).toString()).apply()
            _decisionHistory.value = all
        }
    }

    fun clearDecisionHistory() {
        prefs.edit().remove("decision_history").apply()
        _decisionHistory.value = emptyList()
        ApiLog.add("Decision statistics: cleared by you (Clear history)", "Test")
    }

    /** The decision test of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
    fun decisionOnNas(models: List<ModelInfo>, night: Boolean) {
        if (models.isEmpty()) return
        val title = "Decision test · " + if (models.size == 1) models[0].name else count(models.size, "model")
        onNas(_decision, "decision", title, DecisionTest.spec(models), night) { decisionBatch(models) }
    }

    // ---------- the temperature test (5.8.28: several models, the NAS, statistics) ----------

    internal val _temperature = MutableStateFlow<String?>(null)
    /** The temperature test: "Testing…" while it runs, then one line a model. */
    val temperature: StateFlow<String?> = _temperature.asStateFlow()

    @Volatile
    internal var temperatureStop = false
    @Volatile
    internal var temperatureClient: DeviceClient? = null

    internal val _tempHistory = MutableStateFlow(
        runCatching { JSONArray(prefs.getString("temp_history", "[]")) }.getOrDefault(JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(TempRecord::from) }
        },
    )
    val tempHistory: StateFlow<List<TempRecord>> = _tempHistory.asStateFlow()

    internal fun keepTemp(list: List<TempRecord>) {
        if (list.isEmpty()) return
        synchronized(_tempHistory) {
            for (r in list) TestTime.note(app, "temperature", r.id, r.took)
            val all = (list + _tempHistory.value).take(120)
            prefs.edit().putString("temp_history", JSONArray(all.map { it.json() }).toString()).apply()
            _tempHistory.value = all
        }
        noteVersions(list.mapNotNull { r -> (installedModels + knownModels).firstOrNull { it.id == r.id }?.let { "temperature:${it.testKey}" to it.versionLabel } }.toMap())
    }

    fun clearTempHistory() {
        prefs.edit().remove("temp_history").apply()
        _tempHistory.value = emptyList()
        ApiLog.add("Temperature statistics: cleared by you (Clear history)", "Test")
    }

    // ---------- the memory test (5.8.88) ----------

    internal val _memory = MutableStateFlow<String?>(null)
    /** The memory test: "Testing…" while it runs, then one line a model. */
    val memory: StateFlow<String?> = _memory.asStateFlow()

    @Volatile
    internal var memoryStop = false
    @Volatile
    internal var memoryClient: DeviceClient? = null

    internal val _memHistory = MutableStateFlow(
        runCatching { JSONArray(prefs.getString("mem_history", "[]")) }.getOrDefault(JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(MemRecord::from) }
        }.also { MemLearn.load(app); Timings.load(app); TestWhere.load(app); ImageFacts.load(app) },
    )
    val memHistory: StateFlow<List<MemRecord>> = _memHistory.asStateFlow()

    init { countKeptMem() }

    /** Keeps the readings, and hands them on: what each model took (MemLearn) and how long its test took (TestTime). */
    internal fun keepMem(list: List<MemRecord>) {
        if (list.isEmpty()) return
        synchronized(_memHistory) {
            val all = (list + _memHistory.value).take(200)
            prefs.edit().putString("mem_history", JSONArray(all.map { it.json() }).toString()).apply()
            _memHistory.value = all
        }
        feedMem(list)
    }

    /**
     * Once (5.8.100): the Memory results kept before such results counted are taken now, the newest of each model, when
     * it was measured after the model's figures last started afresh. The night of 22 Dec 2026 measured 49 models.
     */
    internal fun countKeptMem() {
        if (prefs.getBoolean("mem_nobase_counted", false)) return
        prefs.edit().putBoolean("mem_nobase_counted", true).apply()
        val l = _memHistory.value.filter { it.noBase && it.worked && it.at >= ModelFresh.since(it.id) }.groupBy { it.id }.values.map { d -> d.maxBy { it.at } }
        for (r in l) MemLearn.tested(r.id, r.realPct, r.at, whole = true)
        if (l.isNotEmpty()) ApiLog.add("Memory test: the kept results of ${count(l.size, "model")} measured at work now count for the room reckoning.", "Test")
    }

    private fun feedMem(list: List<MemRecord>) {
        for (r in list) {
            // A model that was at work has shown its whole take; one measured loaded only, what loading took (it may
            // take more once it works, and what is seen in use then counts on top).
            // Not from a result without the empty NPU's reading (5.8.91): whatever the NPU holds beside the model would
            // be counted for every model tested. 21 Dec 2026: d3-lite alone 5.1 GB, all six small models together 6.2 GB.
            // 5.8.100 (decided 23 Dec 2026): such a result counts when the model was at work. Each model is measured alone,
            // so the figure is its own; 49 models measured so agree with their registered share within a point, and
            // HiDream-O1-Image-Dev takes 34% where it registers 23%. Loaded only, it doesn't count: several read 0.0 GB.
            if (MemoryTest.counts(r)) MemLearn.tested(r.id, r.realPct, r.at, whole = r.worked)
            TestTime.note(app, "memory", r.id, r.took)
        }
    }

    // ---------- the reuse check (5.8.89) ----------

    internal val _reuse = MutableStateFlow<String?>(null)
    /** The reuse check: "Testing…" while it runs, then one line a model. */
    val reuse: StateFlow<String?> = _reuse.asStateFlow()

    @Volatile
    internal var reuseStop = false
    @Volatile
    internal var reuseClient: DeviceClient? = null

    internal val _reuseHistory = MutableStateFlow(
        runCatching { JSONArray(prefs.getString("reuse_history", "[]")) }.getOrDefault(JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(ReuseRecord::from) }
        },
    )
    val reuseHistory: StateFlow<List<ReuseRecord>> = _reuseHistory.asStateFlow()

    internal fun keepReuse(list: List<ReuseRecord>) {
        if (list.isEmpty()) return
        synchronized(_reuseHistory) {
            val all = (list + _reuseHistory.value).take(200)
            prefs.edit().putString("reuse_history", JSONArray(all.map { it.json() }).toString()).apply()
            _reuseHistory.value = all
        }
        for (r in list) TestTime.note(app, "reuse", r.id, r.took)
    }

    fun clearReuseHistory() {
        prefs.edit().remove("reuse_history").apply()
        _reuseHistory.value = emptyList()
        ApiLog.add("Reuse statistics: cleared by you (Clear history)", "Test")
    }

    // ---------- the Translate test (5.8.96) ----------

    internal val _translate = MutableStateFlow<String?>(null)
    /** The Translate test: "Testing…" while it runs, then one line a model. */
    val translate: StateFlow<String?> = _translate.asStateFlow()

    @Volatile
    internal var translateStop = false
    @Volatile
    internal var translateClient: DeviceClient? = null

    internal val _translateHistory = MutableStateFlow(
        // Other texts, other marks (5.8.97): what was graded on an earlier set of texts doesn't compare, so it goes.
        (if (prefs.getInt("translate_texts", 1) == TranslateTexts.VERSION) prefs.getString("translate_history", "[]") else {
            if (prefs.contains("translate_history")) ApiLog.add("Translate statistics start afresh: the test's texts changed, and marks of the old ones don't compare.", "Test")
            prefs.edit().remove("translate_history").putInt("translate_texts", TranslateTexts.VERSION).apply()
            "[]"
        }).let { kept -> runCatching { JSONArray(kept) }.getOrDefault(JSONArray()) }.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(TranslateRecord::from) }
        }.also { TranslateTop.ids = TranslateTest.top(it) },
    )
    val translateHistory: StateFlow<List<TranslateRecord>> = _translateHistory.asStateFlow()

    init {
        // Once (5.8.100): the Spanish hard-case text names its person now, so its marks so far go; the rest stays
        // (a whole run of 13 models and five languages took 2 h 37 min).
        if (!prefs.getBoolean("translate_es4", false)) {
            val l = _translateHistory.value
            val fixed = l.map { r -> if (r.from == "Spanish" && r.marks.size > 3 && !r.marks[3].isNaN()) r.copy(marks = r.marks.mapIndexed { n, m -> if (n == 3) Double.NaN else m }) else r }
            prefs.edit().putBoolean("translate_es4", true).apply { if (fixed != l) putString("translate_history", JSONArray(fixed.map { it.json() }).toString()) }.apply()
            if (fixed != l) {
                _translateHistory.value = fixed
                TranslateTop.ids = TranslateTest.top(fixed)
                ApiLog.add("Translate statistics: the marks of the Spanish hard-case text are taken out, because its wording changed; all other marks stay.", "Test")
            }
        }
    }

    init { scope.launch { OsSeen.seen.collect { l -> if (l.isNotEmpty()) withContext(Dispatchers.IO) { fillOs(l) } } } }

    /**
     * Results kept without the TiinyOS service version ("?") get it where the version was the same before and after
     * them (5.8.103); the others keep the "?".
     */
    internal fun fillOs(l: List<OsSeen.Seen>) {
        fun of(os: String, at: Long) = os.ifBlank { OsSeen.at(at, l) }
        synchronized(_memHistory) {
            val new = _memHistory.value.map { it.copy(os = of(it.os, it.at)) }
            if (new != _memHistory.value) { prefs.edit().putString("mem_history", JSONArray(new.map { it.json() }).toString()).apply(); _memHistory.value = new }
        }
        synchronized(_reuseHistory) {
            val new = _reuseHistory.value.map { it.copy(os = of(it.os, it.at)) }
            if (new != _reuseHistory.value) { prefs.edit().putString("reuse_history", JSONArray(new.map { it.json() }).toString()).apply(); _reuseHistory.value = new }
        }
        synchronized(_tempHistory) {
            val new = _tempHistory.value.map { it.copy(os = of(it.os, it.at)) }
            if (new != _tempHistory.value) { prefs.edit().putString("temp_history", JSONArray(new.map { it.json() }).toString()).apply(); _tempHistory.value = new }
        }
        synchronized(_translateHistory) {
            val new = _translateHistory.value.map { it.copy(os = of(it.os, it.at)) }
            if (new != _translateHistory.value) { prefs.edit().putString("translate_history", JSONArray(new.map { it.json() }).toString()).apply(); _translateHistory.value = new }
        }
    }

    /** Kept: each direction's marks (not what was written: that is in the log). The newest 4,000 directions. */
    internal fun keepTranslate(list: List<TranslateRecord>) {
        if (list.isEmpty()) return
        synchronized(_translateHistory) {
            val all = (list + _translateHistory.value).take(4000)
            prefs.edit().putString("translate_history", JSONArray(all.map { it.json() }).toString()).apply()
            _translateHistory.value = all
            translateTopNow()
        }
        // What one translation took the model, and what one direction's grading took the grader: for the estimates.
        for (r in list) {
            if (r.marks.isNotEmpty()) TestTime.note(app, "translate", r.id, r.took / r.marks.size)
            if (r.judgeId.isNotBlank()) TestTime.note(app, "tgrade", r.judgeId, r.gradedS)
        }
        noteVersions(list.mapNotNull { r -> (installedModels + knownModels).firstOrNull { it.id == r.id }?.let { "translate:${it.testKey}" to it.versionLabel } }.toMap())
    }

    /**
     * The models whose Translate results were measured with an older version of them (5.8.102): shown, but out of the
     * table's places, of "Translates" and of the choice of a second grader. Empty while the model list isn't in.
     */
    internal fun translateOld(models: List<ModelInfo> = installedModels + knownModels): Set<String> {
        val seen = json("result_versions")
        return models.filter { oldVersion(seen, "translate:${it.testKey}", it) }.map { it.id }.toSet()
    }

    /** "Translates" from the results that count: reckoned again when results come in and when the model list does. */
    internal fun translateTopNow(models: List<ModelInfo> = installedModels + knownModels) {
        val old = translateOld(models)
        TranslateTop.ids = TranslateTest.top(TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) }.filter { it.id !in old })
    }

    fun clearTranslateHistory() {
        prefs.edit().remove("translate_history").apply()
        _translateHistory.value = emptyList()
        TranslateTop.ids = null
        ApiLog.add("Translate statistics: cleared by you (Clear history)", "Test")
    }

    /** The Translate test on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
    fun translateOnNas(models: List<ModelInfo>, langs: List<String>, judge: ModelInfo, judge2: ModelInfo?, night: Boolean) {
        if (models.isEmpty() || langs.size < 2) return
        val title = "Translate test · " + (if (models.size == 1) models[0].name else count(models.size, "model")) + " · " + count(langs.size, "language")
        onNas(_translate, "translate", title, TranslateTest.spec(models, judge, judge2, langs), night) { translateBatch(models, langs, judge, judge2) }
    }

    /** The reuse check of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
    fun reuseOnNas(models: List<ModelInfo>, night: Boolean) {
        if (models.isEmpty()) return
        val title = "Reuse check · " + if (models.size == 1) models[0].name else count(models.size, "model")
        onNas(_reuse, "reuse", title, ReuseTest.spec(models), night) { reuseBatch(models) }
    }

    /** A NAS quality test's grading times (agent 2.9.31, "grade_took": grader → [seconds, answers graded]). */
    internal fun noteGrading(o: JSONObject?, set: String = "") {
        o ?: return
        for (g in o.keys()) o.optJSONArray(g)?.let { a ->
            val n = a.optInt(1)
            if (n > 0) TestTime.note(app, TestTime.gradeKind(set), g, a.optDouble(0) / n)
        }
    }

    fun clearMemHistory() {
        prefs.edit().remove("mem_history").apply()
        _memHistory.value = emptyList()
        ApiLog.add("Memory statistics: cleared by you (Clear history); what was learnt of the models' memory stays", "Test")
    }

    /** The memory test of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
    fun memoryOnNas(models: List<ModelInfo>, night: Boolean) {
        if (models.isEmpty()) return
        val title = "Memory test · " + if (models.size == 1) models[0].name else count(models.size, "model")
        onNas(_memory, "memory", title, MemoryTest.spec(models), night) { memoryBatch(models) }
    }

    /** The temperature test of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
    fun temperatureOnNas(models: List<ModelInfo>, night: Boolean) {
        if (models.isEmpty()) return
        val title = "Temperature test · " + if (models.size == 1) models[0].name else count(models.size, "model")
        onNas(_temperature, "temperature", title, TempTest.spec(models), night) { temperatureBatch(models) }
    }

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

    // ---------- results gone stale (5.8.28): said at each test, whatever the automations do ----------

    /** The TiinyOS service version a kind of test last ran on ("speed", "quality", "decision"). */
    internal fun noteOs(kind: String) {
        val os = StateLine.tiinyOs?.takeIf { it.isNotBlank() } ?: return
        val o = json("test_os")
        if (o.optString(kind) != os) prefs.edit().putString("test_os", o.put(kind, os).toString()).apply()
    }

    /**
     * Why [kind]'s results are out of date, in words (empty: they stand): a TiinyOS update since the test last ran,
     * and the models updated since their result. Unlike Gaps this forgets nothing: a result stays stale until it's
     * measured again, tried by an automation or not.
     */
    fun stale(kind: String, models: List<ModelInfo>): List<String> {
        val out = ArrayList<String>()
        val seen = json("result_versions")
        fun changed(key: String, now: String) = seen.has(key) && seen.optString(key) != now
        val chats = models.filter { it.isChat || it.isClassifier }
        val osNow = StateLine.tiinyOs.orEmpty()
        fun names(l: List<String>) = l.distinct().let { d -> d.take(4).joinToString(", ") + if (d.size > 4) " and ${d.size - 4} more" else "" }
        when (kind) {
            "speed" -> _speedHistory.value.map { it.big to it.small }.distinct().mapNotNull { (b, sm) ->
                val big = chats.firstOrNull { it.testKey == b } ?: return@mapNotNull null
                val small = chats.firstOrNull { it.testKey == sm } ?: return@mapNotNull null
                "${big.name} + ${small.name}".takeIf { changed("speed:$b+$sm", "${big.versionLabel}|${small.versionLabel}") }
            }.takeIf { it.isNotEmpty() }?.let { out += "Measured before a model was updated: ${names(it)}." }
            "quality" -> _qualityHistory.value.map { it.set to it.model }.distinct()
                .filter { (set, _) -> set == QualityMath.REFERENCE || set == QualityMath.QUICK || set == _sets.value.firstOrNull()?.id }
                .mapNotNull { (set, key) -> chats.firstOrNull { it.testKey == key }?.takeIf { changed("$set:$key", it.versionLabel) }?.name }
                .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
            // 5.9.1: of their own (the Science part showed the Quality test's models, the Truth part nothing). A result of an
            // older version counts as none there, so those models are asked every question again.
            "science", "truth" -> (if (kind == "truth") QualityMath.TRUTH else QualityMath.SCIENCE).let { set ->
                _qualityHistory.value.filter { it.set == set }.map { it.model }.distinct()
                    .mapNotNull { key -> chats.firstOrNull { it.testKey == key }?.takeIf { changed("$set:$key", it.versionLabel) }?.name }
                    .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
            }
            "memory" -> out += staleKept(_memHistory.value.map { StaleRow(it.id, it.at, it.os) }, models, osNow)
            "reuse" -> out += staleKept(_reuseHistory.value.map { StaleRow(it.id, it.at, it.os) }, models, osNow)
            "translate" -> translateOld(models).let { old -> models.filter { it.id in old }.map { it.name } }
                .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}. Until then they have no place in the table and no \"Translates\"." }
            "decision" -> _decisionHistory.value.map { it.id }.distinct()
                .mapNotNull { id -> chats.firstOrNull { it.id == id }?.takeIf { changed("decision:${it.testKey}", it.versionLabel) }?.name }
                .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
            "temperature" -> {
                val latest = _tempHistory.value.groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.at } }
                val here = latest.values.filter { r -> chats.any { it.id == r.id } }
                here.filter { r -> chats.first { it.id == r.id }.let { changed("temperature:${it.testKey}", it.versionLabel) } }.map { it.name }
                    .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
                if (osNow.isNotBlank()) here.filter { it.os.isNotBlank() && it.os != osNow }.takeIf { it.isNotEmpty() }?.let { l ->
                    out += "The TiinyOS service was updated (now $osNow) since these were tested: ${names(l.map { it.name })}."
                }
            }
        }
        if (kind in setOf("speed", "quality", "decision")) {
            val was = json("test_os").optString(kind)
            if (was.isNotBlank() && osNow.isNotBlank() && was != osNow) out += "The TiinyOS service was updated ($was → $osNow) since this test last ran."
        }
        return out
    }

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
