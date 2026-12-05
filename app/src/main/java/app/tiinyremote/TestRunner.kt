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
 * The speed and quality tests of the Test page: run on the phone, or on the NAS agent (which measures the same and
 * sends back the raw values; SpeedMath and QualityMath turn them into results either way). Owned by the
 * StudioViewModel, sharing its guard on the Tiiny's models ([deviceBusy]) so a test never swaps models under a job.
 */
/**
 * Room for the grader per task, as on the NAS (agent grade_room): 16,000 let one task run 14 minutes for nothing.
 * Measured 29 Nov with one model's answers (Qwen3.8 grading): 387 to 2,941 tokens. So 6,000 for one answer, 1,500
 * more for each further answer side by side, at most 16,000; the log keeps measuring, to tune it with nine.
 */
internal const val GRADE_ROOM = 6000

/** Who "graded" a set checked entirely by code (the quick check). */
internal const val CHECKED_BY = "the app"
internal fun gradeRoom(answers: Int): Int = minOf(16000, GRADE_ROOM + 1500 * (answers - 1).coerceAtLeast(0))

/** The title of a NAS job that writes a fresh set of quality tasks: its answer becomes the set (NightShift.import). */
/** Job titles: "<what> · <details>", the same pattern for every job on the NAS. */
internal const val FRESH_TITLE = "New Quality set"
internal const val RECS_TITLE = "Recommended models"

/** "1 model", "3 models". */
internal fun count(n: Int, word: String) = "$n $word" + if (n != 1) "s" else ""

/** The short name of a set of tasks for a job's title: "Reference" or "Quality set". */
internal fun setShort(setId: String) = if (setId == QualityMath.REFERENCE) "Reference" else "Quality set"

class Tests(
    private val app: Application,
    private val scope: CoroutineScope,
    internal val prefs: SharedPreferences,
    private val client: () -> DeviceClient,
    private val deviceBusy: AtomicBoolean,
    private val note: (String) -> Unit,
    private val clearChatSpeeds: () -> Unit,
    /** Brings a finished NAS job into the app (NightShift.import); its text. */
    private val importJob: (NasAgent.NasJob) -> String,
) {
    // ---------- on the NAS agent: run now (followed here) or tonight ----------

    /** The NAS job this page follows right now (a test running on the NAS), so the general sync leaves it alone. */
    @Volatile
    var followedJob: String? = null
        private set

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
        if (night) {
            scope.launch {
                flow.value = try {
                    withContext(Dispatchers.IO) { NightShift.submit(app, kind, "night", title, spec) }.also {
                        onSent(it.id)
                        waitFor(if (flow === _speed) "speed" else "quality", it.id)
                    }
                    NightShift.queuedText(app, title, "The results come into the app in the morning.")
                } catch (e: Exception) {
                    "Couldn't send it to the NAS: ${e.message}"
                }
            }
            return
        }
        if (flow.value?.startsWith("Testing") == true) return
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: run the test when it's done.")
            return
        }
        NpuGate.testing = true
        flow.value = "Testing on the NAS…"
        Background.set(app, kind, "$title on the NAS")
        scope.launch {
            var sent = false
            try {
                val job = withContext(Dispatchers.IO) { NightShift.submit(app, kind, "now", title, spec) }
                onSent(job.id)
                sent = true
                followedJob = job.id
                var misses = 0
                while (true) {
                    kotlinx.coroutines.delay(5_000)
                    val j = try {
                        withContext(Dispatchers.IO) { NasAgent.jobs(NightShift.connectors(app), log = false) }.firstOrNull { it.id == job.id }
                            ?: throw MediaException("The NAS no longer has this test.")
                    } catch (e: MediaException) {
                        if (++misses < 12) continue
                        // A minute without the NAS: the test goes on there; its result comes in when the app reaches it.
                        throw MediaException("The NAS doesn't answer: the test goes on there, and its result comes in when the app reaches it again.")
                    }
                    misses = 0
                    if (j.active) {
                        flow.value = "Testing on the NAS: ${j.progress.ifBlank { "waiting for its turn" }}…"
                        continue
                    }
                    val out = withContext(Dispatchers.IO) {
                        importJob(j).also { NasAgent.deleteJob(NightShift.connectors(app), j.id) }
                    }
                    flow.value = out
                    ApiLog.add("$title on the NAS: " + out.replace("\n", " | "), "Chat")
                    Notifier.done(app, "$title finished", out)
                    break
                }
            } catch (e: Exception) {
                flow.value = if (sent) e.message ?: "The NAS test stopped." else "The NAS couldn't take the test (${e.message}): it runs on the phone instead."
                if (!sent) ApiLog.add("$title: the NAS couldn't take it (${e.message}); running on the phone", "Chat", isProblem = true)
            } finally {
                followedJob = null
                speedStop = false
                _speedStopping.value = false
                qualityStop = false
                NpuGate.testing = false
                deviceBusy.set(false)
                Background.set(app, kind, null)
            }
            if (!sent) fallback()
        }
    }

    /** Stop for a test on the NAS: after its current step, or at once. */
    private fun stopOnNas(now: Boolean) {
        val id = followedJob ?: return
        scope.launch(Dispatchers.IO) {
            try {
                NasAgent.stopJob(NightShift.connectors(app), id, now)
            } catch (e: Exception) {
                ApiLog.add("Couldn't stop the test on the NAS: ${e.message}", "Chat", isProblem = true)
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
            if (pairs.size == 1) speedTest(pairs[0].first, pairs[0].second, runs)
            else speedTestPairs(pairs, runs)
        }
    }

    /** The helper set in Settings: unloaded for a quality test on the NAS (with the d3 models) and loaded again after. */
    private fun aside(): List<String> = listOfNotNull(Store(app).load().helperModel.takeIf { it.isNotBlank() })

    fun qualityOnNas(models: List<ModelInfo>, judge: ModelInfo, night: Boolean, again: LastQuality? = null, judge2: ModelInfo? = null) {
        // No model to ask: only the grader's own answers graded by the second grader (from the answers kept).
        if (models.isEmpty() && (again == null || judge2 == null)) return
        rememberIds(models + judge + listOfNotNull(judge2))
        val set = again?.let { taskSet(it.raw.set) } ?: chosenTaskSet()
        val title = setShort(set.id) + " · " + when {
            models.isEmpty() -> "${judge.name}'s own answers graded by ${judge2!!.name}"
            again != null -> count(models.size, "model") + " asked again"
            else -> count(models.size, "model")
        }
        onNas(_quality, "quality", title, qSpec(models, judge, set, again?.raw, aside(), judge2), night,
            onSent = { id -> if (again != null) prefs.edit().putLong("quality_again_$id", again.at).apply() }) {
            qualityTest(models, judge, again, judge2)
        }
    }

    // ---------- what's waiting on the NAS for the speed, quality and fresh-set lines ----------

    private val _pending = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Line ("speed", "quality", "fresh") → the NAS job its "Added to tonight's queue" message is about. */
    val pending: StateFlow<Map<String, String>> = _pending.asStateFlow()

    private fun flowOf(line: String) = when (line) {
        "speed" -> _speed
        "quality" -> _quality
        else -> _fresh
    }

    private fun waitFor(line: String, jobId: String) {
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
        for ((line, id) in _pending.value) if (id !in ids && flowOf(line).value?.let { QUEUED in it } == true) {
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

    private val _speedFailed = MutableStateFlow(pairsFrom(prefs.getString("speed_failed", null)))
    /** The pairs of the last speed test that didn't finish; empty: none. */
    val speedFailed: StateFlow<List<FailedPair>> = _speedFailed.asStateFlow()

    private fun setSpeedFailed(l: List<FailedPair>) {
        _speedFailed.value = l
        prefs.edit().putString("speed_failed", pairsJson(l)).apply()
    }

    fun forgetSpeedFailed() = setSpeedFailed(emptyList())

    private fun failedOf(pairs: List<Pair<ModelInfo, ModelInfo>>) = pairs.map { (b, s) -> FailedPair(b.id, b.testKey, s.id, s.testKey) }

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
     * The recent quality tests still missing answers or grades (newest first, at most 5), each to ask again on its own,
     * for the models you mark. A later test doesn't push an incomplete one out (before, only the last test was kept).
     */
    internal val _incomplete = MutableStateFlow(loadIncomplete())
    val incomplete: StateFlow<List<LastQuality>> = _incomplete.asStateFlow()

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

    private fun setIncomplete(l: List<LastQuality>) {
        val keep = l.filter { lq ->
            val tasks = taskSet(lq.raw.set).tasks
            val (a, g) = QualityMath.missing(lq.raw, tasks)
            a.isNotEmpty() || g.isNotEmpty() || QualityMath.selfGraded(lq.raw, tasks)
        }.take(5)
        _incomplete.value = keep
        prefs.edit().putString("quality_incomplete", JSONArray(keep.map { lastJson(it) }).toString()).remove("quality_last").apply()
    }

    /** When a NAS job asked only what failed of an earlier test: that test's time (its grades make way); 0 otherwise. */
    fun againOf(jobId: String): Long = prefs.getLong("quality_again_$jobId", 0L).also { if (it > 0) prefs.edit().remove("quality_again_$jobId").apply() }

    /** Model names → ids, for asking a past test's models again (the results name them, the Tiiny wants ids). */
    private fun rememberIds(models: List<ModelInfo>) {
        val o = try { JSONObject(prefs.getString("quality_ids", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        for (m in models) o.put(m.testKey, m.id)
        prefs.edit().putString("quality_ids", o.toString()).apply()
    }

    /** The models of [last] (and its grader) among [chatModels], by the names its results use. */
    /** The second grader for asking [last] again: the one it had, if still there, else the best after the grader. */
    fun judge2Of(last: LastQuality, chatModels: List<ModelInfo>, judge: ModelInfo): ModelInfo? {
        val (tested, _) = modelsOf(last, chatModels)
        if (tested.none { it.id == judge.id }) return null
        return chatModels.firstOrNull { it.testKey == last.raw.judge2Name && it.id != judge.id } ?: secondGrader(chatModels, judge, tested)
    }

    fun modelsOf(last: LastQuality, chatModels: List<ModelInfo>): Pair<List<ModelInfo>, ModelInfo?> {
        val ids = try { JSONObject(prefs.getString("quality_ids", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        fun find(name: String) = chatModels.firstOrNull { it.id == ids.optString(name) } ?: chatModels.firstOrNull { it.testKey == name }
        return last.raw.answers.map { it.model }.distinct().mapNotNull { find(it) } to find(last.raw.judgeName)
    }

    // ---------- speed test: one model at a time, or two at once ----------

    private val _speed = MutableStateFlow<String?>(null)

    /** Set by Stop: a test of several pairs ends at the next pause. */
    @Volatile
    private var speedStop = false
    /** The speed test's progress, then its result. */
    val speed: StateFlow<String?> = _speed.asStateFlow()

    internal val _speedHistory = MutableStateFlow(loadSpeedHistory())
    /** Every speed test, newest first (the last 100). */
    val speedHistory: StateFlow<List<SpeedRecord>> = _speedHistory.asStateFlow()

    /**
     * Models the speed tests found about as quick at the helper job (within 15%) as the quickest measured
     * recommended helper, and no heavier on the NPU than the heaviest recommended one (+5 points): 👍 too.
     */
    fun measuredHelpers(models: List<ModelInfo>, recIds: Set<String>): Set<String> {
        val jobs = (_speedHistory.value.map { it.small to it.smallJob } + _speedHistory.value.map { it.big to it.bigJob })
            .filter { !it.second.isNaN() }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, l) -> l.average() }
        return SpeedMath.measuredHelpers(jobs, models.map { Triple(it.id, it.testKey, it.npuUsage) }, recIds)
    }

    private fun loadSpeedHistory(): List<SpeedRecord> = try {
        val a = JSONArray(prefs.getString("speed_history", "[]"))
        // Prompt enhancers were tested before 5.4.0 by mistake: their old results are left out.
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> SpeedRecord.from(o) } }
            .filter { !isPromptEnhancerName(it.big) && !isPromptEnhancerName(it.small) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun addSpeedHistory(r: SpeedRecord) {
        val list = (listOf(r) + _speedHistory.value).take(100)
        prefs.edit().putString("speed_history", JSONArray(list.map { it.json() }).toString()).apply()
        _speedHistory.value = list
    }

    fun clearSpeedHistory() {
        prefs.edit().remove("speed_history").apply()
        _speedHistory.value = emptyList()
        clearChatSpeeds()
    }

    /**
     * Measures how fast the chat model and the helper write alone, then at the same time, and the helper twice at
     * once (how pages are condensed), [runs] times (1–4), and averages: one run can be off by several percent. Both
     * must be loaded; nothing is swapped. Tells whether parallel work pays off.
     */
    fun speedTest(big: ModelInfo, small: ModelInfo, runs: Int = 1) {
        if (_speed.value?.startsWith("Testing") == true) return
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: run the test when it's done.")
            return
        }
        val n = runs.coerceIn(1, 5)
        speedStop = false
        NpuGate.testing = true
        _speed.value = "Testing…"
        scope.launch {
            try {
                val out = withContext(Dispatchers.IO) { measurePair(client().also { speedClient = it }, big, small, n, "") }
                setSpeedFailed(_speedFailed.value.filter { !(it.bigId == big.id && it.smallId == small.id) })
                _speed.value = out
                ApiLog.add("Speed test: " + out.replace("\n", " "), "Chat")
                Notifier.done(app, "Speed test finished", out)
            } catch (e: Exception) {
                _speed.value = if (speedStop) "Speed test stopped." else "Speed test failed: ${e.message}"
                ApiLog.add(if (speedStop) "Speed test stopped" else "Speed test failed: ${e.message}", "Chat")
                if (!speedStop) setSpeedFailed(failedOf(listOf(big to small)))
            } finally {
                speedStop = false
                _speedStopping.value = false
                speedClient = null
                NpuGate.testing = false
                deviceBusy.set(false)
            }
        }
    }

    /** The models chosen for the speed test of several pairs (Test → Speed test): ids, in order. */
    fun speedSet(key: String): List<String> = prefs.getString("set_speed.$key", null).orEmpty().split('\n').filter { it.isNotBlank() }
    fun setSpeedSet(key: String, ids: List<String>) = prefs.edit().putString("set_speed.$key", ids.joinToString("\n")).apply()

    /** The client of the running speed test, for Cancel now. */
    @Volatile
    private var speedClient: DeviceClient? = null
    private val _speedStopping = MutableStateFlow(false)
    /** Asked to stop after the current step: the button says so. */
    val speedStopping: StateFlow<Boolean> = _speedStopping.asStateFlow()

    /**
     * [now] false: the test stops after the current step (that step's answer isn't saved). True: the waiting requests
     * are broken off at once. Models loaded before a test of several pairs are still loaded back.
     */
    fun stopSpeedTest(now: Boolean) {
        speedStop = true
        _speedStopping.value = true
        stopOnNas(now)
        if (now) {
            ApiLog.add("Speed test: stopped at once", "Chat")
            speedClient?.abortAll()
        }
    }

    /**
     * The speed test for every chosen main model with every chosen helper ([runs] times each), one pair after the
     * other, loading each pair by itself (other models are unloaded for it) so you needn't change models. Each pair is
     * saved to 📊 Statistics as it finishes. Afterwards the models loaded before are loaded again.
     */
    fun speedTestAll(mains: List<ModelInfo>, helpers: List<ModelInfo>, runs: Int) =
        speedTestPairs(mains.flatMap { m -> helpers.filter { it.id != m.id }.map { m to it } }, runs)

    /** The speed test of these pairs (main model, helper) one after the other on the phone. */
    fun speedTestPairs(pairs: List<Pair<ModelInfo, ModelInfo>>, runs: Int) {
        if (_speed.value?.startsWith("Testing") == true) return
        if (pairs.isEmpty()) return
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: run the test when it's done.")
            return
        }
        val n = runs.coerceIn(1, 5)
        speedStop = false
        NpuGate.testing = true
        _speed.value = "Testing…"
        val app = app
        Background.set(app, "speed", "Speed test · " + count(pairs.size, "pair"))
        scope.launch {
            val lines = ArrayList<String>()
            val failed = ArrayList<Pair<ModelInfo, ModelInfo>>()
            var done = 0
            try {
                withContext(Dispatchers.IO) {
                    val c = client().also { speedClient = it }
                    val before = Tools.runningIds(c)
                    val p = Progress({ msg, _ -> _speed.value = "Testing: $msg…" }, { speedStop })
                    // Asks every 10 s whether the Tiiny answers again, for up to 3 minutes.
                    fun awaitBack(): Boolean {
                        val until = System.currentTimeMillis() + 180_000
                        while (System.currentTimeMillis() < until && !speedStop) {
                            p.update("the Tiiny doesn't answer, waiting for it", null)
                            if (runCatching { Tools.runningIds(c, log = false) }.isSuccess) return true
                            Thread.sleep(10_000)
                        }
                        return false
                    }
                    fun launch(m: ModelInfo) {
                        if (m.id in Tools.runningIds(c, log = false)) return
                        p.update("loading ${m.name}", null)
                        Tools.launch(c, m.id, p)
                    }
                    try {
                        for ((i, pair) in pairs.withIndex()) {
                            if (speedStop) break
                            val (big, small) = pair
                            val tag = " pair ${i + 1} of ${pairs.size}, ${big.name} + ${small.name}"
                            val share = (big.npuUsage ?: 0.0) + (small.npuUsage ?: 0.0)
                            if (share > 100) {
                                lines += "${big.name} + ${small.name}: skipped, together ${Math.round(share)}% of the NPU"
                                continue
                            }
                            // A lost connection (the Tiiny restarting, Wi-Fi): wait for it, then try the pair once more.
                            var gone = false
                            for (attempt in 1..2) {
                                try {
                                    // Only this pair on the NPU, so every pair is measured alike.
                                    for (id in Tools.runningIds(c) - setOf(big.id, small.id)) {
                                        p.update("unloading ${id.substringAfterLast('/')}", null)
                                        Tools.stop(c, id)
                                    }
                                    launch(big)
                                    launch(small)
                                    val out = measurePair(c, big, small, n, ",$tag") { awaitBack() }
                                    lines += "${big.name} + ${small.name}: " + out.replace("\n", " ")
                                    done++
                                    break
                                } catch (e: Exception) {
                                    if (speedStop) break
                                    ApiLog.add("Speed test, ${big.name} + ${small.name} failed: ${e.message}", "Chat", isProblem = true)
                                    val lost = e.message?.startsWith("Lost the connection") == true
                                    if (lost && !awaitBack()) {
                                        lines += "${big.name} + ${small.name}: failed, the Tiiny didn't answer for 3 minutes; the test ended here"
                                        failed += pairs.drop(i) // this pair and the ones not reached
                                        gone = true
                                        break
                                    }
                                    if (lost && attempt == 1) {
                                        ApiLog.add("Speed test: the Tiiny is back, trying ${big.name} + ${small.name} once more", "Chat")
                                        continue
                                    }
                                    lines += "${big.name} + ${small.name}: failed (${e.message})"
                                    failed += pair
                                    break
                                }
                            }
                            if (gone) break
                        }
                    } finally {
                        // What was loaded before comes back (best effort; a failure is only logged).
                        try {
                            if (runCatching { Tools.runningIds(c, log = false) }.isFailure) awaitBack()
                            val now = Tools.runningIds(c, log = false)
                            for (id in now - before) { _speed.value = "Testing: unloading ${id.substringAfterLast('/')}…"; Tools.stop(c, id) }
                            val quiet = Progress({ _, _ -> }, { false })
                            for (id in before - now) {
                                _speed.value = "Testing: loading ${id.substringAfterLast('/')} back…"
                                Tools.launch(c, id, quiet, wait = false)
                            }
                            for (id in before - now) Tools.waitLoaded(c, id, quiet)
                        } catch (e: Exception) {
                            ApiLog.add("Speed test: couldn't load the earlier models back: ${e.message}", "Chat", isProblem = true)
                        }
                    }
                }
                val head = (if (speedStop) "Stopped after $done of ${pairs.size} pairs" else "$done of ${pairs.size} pairs tested") +
                    (if (n > 1) ", $n runs each" else "") + ". Results in 📊 Statistics."
                // The pairs that didn't finish can be tested again on their own (a stop isn't a failure).
                setSpeedFailed(failedOf(failed.distinct()))
                _speed.value = head + "\n" + lines.joinToString("\n")
                ApiLog.add("Speed test of several pairs: $head " + lines.joinToString(" | "), "Chat")
                Notifier.done(app, "Speed test finished", head)
            } catch (e: Exception) {
                _speed.value = "Speed test failed: ${e.message}"
                ApiLog.add("Speed test of several pairs failed: ${e.message}", "Chat", isProblem = true)
            } finally {
                speedStop = false
                _speedStopping.value = false
                speedClient = null
                NpuGate.testing = false
                deviceBusy.set(false)
                Background.set(app, "speed", null)
            }
        }
    }

    /**
     * One speed test of a loaded pair on the phone ([n] runs, see SpeedMeasure), analysed by SpeedMath and kept for
     * 📊 Statistics. [tag] goes into the progress (the pair, in a test of several). Blocks: call on IO.
     */
    private suspend fun measurePair(
        c: DeviceClient, big: ModelInfo, small: ModelInfo, n: Int, tag: String, onLost: (() -> Boolean)? = null,
    ): String {
        val raw = SpeedMeasure(c, { speedStop }, { _speed.value = it }).pair(big, small, n, tag, onLost)
        return keepSpeed(raw, "phone")
    }

    /** A pair's raw measurements (from the phone or the NAS) analysed, remembered and kept for History; the text. */
    fun keepSpeed(raw: SpeedRaw, by: String, note: String = "", at: Long = 0L): String {
        val res = SpeedMath.analyze(raw, at.takeIf { it > 0 } ?: System.currentTimeMillis(), by).let { r -> if (note.isBlank()) r else r.copy(record = r.record.copy(note = note)) }
        // Remembered per model (the average): the chat uses them to decide whether the helper condenses pages.
        prefs.edit().putFloat("speed_${raw.bigId}", res.bigRate.toFloat()).putFloat("speed_${raw.smallId}", res.smallRate.toFloat()).apply()
        addSpeedHistory(res.record)
        val vb = versionOf(raw.bigName)
        val vs = versionOf(raw.smallName)
        if (vb != null && vs != null) noteVersions(mapOf("speed:${raw.bigName}+${raw.smallName}" to "$vb|$vs"))
        return res.text + if (note.isNotBlank()) "\n⚠ $note during the test: the numbers may be lower than usual." else ""
    }


    // ---------- quality test: the same tasks for every model, graded blind by the strongest one ----------

    private val _quality = MutableStateFlow<String?>(null)
    /** The quality test's progress, then its result. */
    val quality: StateFlow<String?> = _quality.asStateFlow()

    @Volatile
    private var qualityStop = false
    @Volatile
    private var qualityClient: DeviceClient? = null

    internal val _qualityHistory = MutableStateFlow(loadQuality())
    /** Every model's quality grades, newest first (the last 200). */
    val qualityHistory: StateFlow<List<QualityRecord>> = _qualityHistory.asStateFlow()

    private fun loadQuality(): List<QualityRecord> = try {
        val a = JSONArray(prefs.getString("quality_history", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> QualityRecord.from(o) } }
            .filter { !isPromptEnhancerName(it.model) }
    } catch (e: Exception) {
        emptyList()
    }

    fun clearQualityHistory() {
        prefs.edit().remove("quality_history").apply()
        _qualityHistory.value = emptyList()
    }

    // ---------- three levels: Quick check (the floor), Reference (fixed), Quality (the one current set) ----------

    internal val _sets = MutableStateFlow(loadSets().take(1))
    /** The current Quality set (a list of one, or none yet): the best model's graded tasks plus the app's harder checks. */
    val freshSets: StateFlow<List<QualitySet>> = _sets.asStateFlow()

    private fun loadSets(): List<QualitySet> = try {
        val a = JSONArray(prefs.getString("quality_sets", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> QualityMath.setFrom(o) } }
            .map { if (it.title.startsWith("Fresh, ")) it.copy(title = "Quality, " + it.title.removePrefix("Fresh, ")) else it }
    } catch (e: Exception) {
        emptyList()
    }

    /** The sets to choose for a test: the Reference and the current Quality set. */
    fun taskSets(): List<QualitySet> = listOf(QualityMath.REFERENCE_SET) + _sets.value

    /** The sets in the statistics, as the three levels: Quick check, Reference, Quality. */
    fun statSets(): List<QualitySet> = listOf(QualityMath.QUICK_SET, QualityMath.REFERENCE_SET) + _sets.value

    /** Any set by its id (the quick check's too; an old Quality set's title from History when it's gone). */
    fun taskSet(id: String): QualitySet = statSets().firstOrNull { it.id == id }
        ?: QualityMath.REFERENCE_SET.takeIf { id == QualityMath.REFERENCE }
        ?: QualitySet(id, "an earlier Quality set", 0L, "", emptyList())

    fun chosenTaskSet(): QualitySet = (prefs.getString("quality_set", QualityMath.REFERENCE) ?: QualityMath.REFERENCE)
        .let { id -> taskSets().firstOrNull { it.id == id } ?: QualityMath.REFERENCE_SET }

    fun chooseTaskSet(id: String) = prefs.edit().putString("quality_set", id).apply()

    /**
     * Keeps a new Quality set and chooses it: [tasks] (the best model's graded ones) plus the app's harder tasks with
     * one right answer (QualityGen). It replaces the one before; that one's results stay in History.
     */
    fun addFreshSet(tasks: List<QualityTask>, by: String): QualitySet {
        val made = System.currentTimeMillis()
        val day = java.time.Instant.ofEpochMilli(made).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
        val set = QualitySet("fresh$made", "Quality, $day", made, by, tasks.filter { it.check.isBlank() } + QualityGen.tasks(made))
        val list = listOf(set)
        prefs.edit().putString("quality_sets", JSONArray(list.map { QualityMath.setJson(it) }).toString())
            .putString("quality_set", set.id).remove("fresh_queued").apply()
        _sets.value = list
        return set
    }

    private val _decision = MutableStateFlow<String?>(null)

    /** The decision test (helper or d3 model for Auto thinking): "Testing…" while it runs, then its verdict. */
    val decision: StateFlow<String?> = _decision.asStateFlow()

    /**
     * Asks [helper] and the decision model [d3] the same 12 questions (DecisionTest). Loads what isn't loaded, and
     * afterwards unloads the decision model again if it wasn't loaded before.
     */
    fun decisionTest(helper: ModelInfo, d3: ModelInfo) {
        if (_decision.value?.startsWith("Testing") == true) return
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: run the test when it's done.")
            return
        }
        NpuGate.testing = true
        _decision.value = "Testing…"
        scope.launch {
            try {
                _decision.value = withContext(Dispatchers.IO) {
                    val c = client()
                    val before = Tools.runningIds(c)
                    val p = Progress({ m, _ -> _decision.value = "Testing: $m…" }, { false })
                    try {
                        for (m in listOf(helper, d3)) if (m.id !in Tools.runningIds(c, log = false)) {
                            _decision.value = "Testing: loading ${m.name}…"
                            Tools.launch(c, m.id, p)
                        }
                        val (h, d) = Work.labelled("Decision test: helper or decision model") {
                            DecisionTest.run(c, helper.id, d3.id) { _decision.value = "Testing: $it…" }
                        }
                        DecisionTest.verdict(h, d).also { ApiLog.add(it, "Chat") }
                    } finally {
                        if (d3.id !in before) runCatching { Tools.stop(c, d3.id) }
                    }
                }
            } catch (e: Exception) {
                _decision.value = "Decision test failed: ${e.message}"
                ApiLog.add("Decision test failed: ${e.message}", "Chat", isProblem = true)
            } finally {
                NpuGate.testing = false
                deviceBusy.set(false)
            }
        }
    }

    private val _fresh = MutableStateFlow<String?>(null)
    /** Making a fresh set on the phone: its progress, then what came of it. */
    val fresh: StateFlow<String?> = _fresh.asStateFlow()

    /** Part of a Quality set's update: [writer] (the best at these tasks) writes them anew. */
    data class FreshPart(val writer: ModelInfo, val tasks: List<QualityTask>)

    /**
     * How the Quality set is renewed. Null: as a whole, by the best model (there's no set with grades yet). Else per
     * task: a task is written anew by the model best at it, unless the one that wrote it is still the best (or tied
     * for it); then it stays. Empty: every task stays.
     */
    fun freshPlan(models: List<ModelInfo>): List<FreshPart>? {
        val base = _sets.value.firstOrNull { it.id == chosenTaskSet().id } ?: return null
        if (_qualityHistory.value.none { it.set == base.id && !it.average.isNaN() }) return null
        val rewrite = LinkedHashMap<String, Pair<ModelInfo, MutableList<QualityTask>>>()
        for (t in base.tasks.filter { it.check.isBlank() }) {
            val ranked = scoresAtTask(models, base.id, t.id)
            val (top, topScore) = ranked.firstOrNull() ?: continue
            val author = t.by.ifBlank { models.firstOrNull { it.name == base.by }?.testKey ?: base.by }
            if (ranked.filter { it.second == topScore }.any { (m, _) -> m.testKey == author || m.name == author }) continue
            rewrite.getOrPut(top.id) { top to ArrayList() }.second.add(t)
        }
        return rewrite.values.map { (m, l) -> FreshPart(m, l) }
    }

    /**
     * A new Quality set: as a whole by [judge] (the best model) when there's none with grades yet, else task by task
     * by the model best at each (freshPlan); now on the phone, or [night] on the NAS (one job per writer).
     */
    fun makeFreshSet(judge: ModelInfo, night: Boolean, models: List<ModelInfo> = knownModels) {
        val plan = freshPlan(models)
        if (plan != null && plan.isEmpty()) {
            _fresh.value = "Every task was written by the model that's best at it: the Quality set stays as it is."
            return
        }
        val parts = plan ?: listOf(FreshPart(judge, emptyList()))
        fun promptOf(p: FreshPart) = QualityMath.freshPrompt(p.tasks.ifEmpty { chosenTaskSet().tasks })
        // A part names the set it renews ("for"), so a reply that comes after the set changed is dropped, and its
        // writer by test name, which per-task grading matches.
        val baseId = chosenTaskSet().id
        fun titleOf(p: FreshPart) = FRESH_TITLE + (if (p.tasks.isEmpty()) "" else " · tasks ${p.tasks.joinToString(",") { it.id }} · for $baseId") +
            " · by ${p.writer.testKey}"
        if (night) {
            scope.launch {
                _fresh.value = try {
                    var last: String? = null
                    var sent = 0
                    try {
                        for (p in parts) withContext(Dispatchers.IO) { NightShift.submit(app, "chat", "night", titleOf(p), NightShift.freshSpec(p.writer, promptOf(p))) }
                            .also { last = it.id; sent++ }
                    } catch (e: Exception) {
                        if (sent == 0) throw e
                        throw MediaException("${e.message} (${sent} of ${parts.size} parts are queued; the rest stay as they are)")
                    }
                    last?.let { waitFor("fresh", it) }
                    prefs.edit().putLong("fresh_queued", System.currentTimeMillis()).apply()
                    if (plan == null) NightShift.queuedText(app, "${judge.name} writes a new Quality set", "It's chosen for the quality test in the morning.")
                    else NightShift.queuedText(app, parts.joinToString("; ") { p -> "${p.writer.name} writes ${p.tasks.joinToString(", ") { it.title }} anew" },
                        "Each is the best at those tasks; the other tasks stay. The updated set is chosen for the quality test.")
                } catch (e: Exception) {
                    "Couldn't send it to the NAS: ${e.message}"
                }
            }
            return
        }
        if (_fresh.value?.startsWith("Writing") == true) return
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: make the set when it's done.")
            return
        }
        _fresh.value = "Writing: ${parts.first().writer.name} is loading…"
        scope.launch {
            try {
                val c = withContext(Dispatchers.IO) { client() }
                val before = withContext(Dispatchers.IO) { Tools.runningIds(c) }
                val said = ArrayList<String>()
                try {
                    for (p in parts) {
                        val text = withContext(Dispatchers.IO) { writeTasks(c, p.writer, promptOf(p), p.tasks.size) }
                        said += keepFresh(text, p.writer.testKey, p.tasks.map { it.id }.ifEmpty { null }, if (p.tasks.isEmpty()) null else baseId)
                    }
                } finally {
                    // What was loaded before comes back, as after a test (best effort).
                    withContext(Dispatchers.IO) {
                        try {
                            val now = Tools.runningIds(c, log = false)
                            for (id in now - before) Tools.stop(c, id)
                            for (id in before - now) Tools.launch(c, id, Progress({ _, _ -> }, { false }), wait = false)
                        } catch (e: Exception) {
                            ApiLog.add("New Quality set: couldn't load the earlier models back: ${e.message}", "Chat", isProblem = true)
                        }
                    }
                }
                _fresh.value = said.joinToString("\n")
            } catch (e: Exception) {
                ApiLog.add("New Quality set: none (${e.message})", "Chat", isProblem = true)
                _fresh.value = "No new Quality set: ${e.message}"
            } finally {
                deviceBusy.set(false)
            }
        }
    }

    /** A renewed task: when, and the models that still owe a graded answer to the new version. */
    data class Renewal(val at: Long, val owed: Set<String>)

    /** The renewed tasks of [setId] still open (gaps), by task id. */
    fun renewals(setId: String): Map<String, Renewal> {
        val all = json("quality_renewed")
        // 5.6.13–5.6.17 kept a plain list of task ids: owed then by every model with a result in the set.
        all.optJSONArray(setId)?.let { a ->
            val owed = _qualityHistory.value.filter { it.set == setId }.map { it.model }.toSet()
            return (0 until a.length()).associate { a.optString(it) to Renewal(0L, owed) }
        }
        val o = all.optJSONObject(setId) ?: return emptyMap()
        return o.keys().asSequence().associateWith { t ->
            val r = o.optJSONObject(t) ?: JSONObject()
            Renewal(r.optLong("at"), r.optJSONArray("owed")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty())
        }
    }

    private fun saveRenewals(setId: String, map: Map<String, Renewal>) {
        val all = json("quality_renewed")
        if (map.isEmpty()) all.remove(setId) else all.put(setId, JSONObject().apply {
            map.forEach { (t, r) -> put(t, JSONObject().put("at", r.at).put("owed", JSONArray(r.owed.toList()))) }
        })
        prefs.edit().putString("quality_renewed", all.toString()).apply()
    }

    /** The tasks of [setId] renewed and not yet answered by every model again (gaps). */
    fun renewed(setId: String): Set<String> = renewals(setId).keys

    /**
     * Renewed tasks become gaps: their old grades leave every result of the set (each model's average then counts the
     * other tasks), until each installed model that had a result has a graded answer to the new version.
     */
    private fun markRenewed(setId: String, ids: Set<String>) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val chats = knownModels.map { it.testKey }.toSet()
        val owed = _qualityHistory.value.filter { it.set == setId && !it.average.isNaN() }.map { it.model }
            .filter { chats.isEmpty() || it in chats }.toSet()
        saveRenewals(setId, renewals(setId) + ids.associateWith { Renewal(now, owed) })
        // Kept tests of this set lose their answers to the old versions: asked again, they'd be graded by the new task.
        setIncomplete(_incomplete.value.map { lq ->
            if (lq.raw.set != setId) lq else lq.copy(raw = lq.raw.copy(
                answers = lq.raw.answers.filter { it.task !in ids },
                verdicts = lq.raw.verdicts.filterKeys { it !in ids }, verdicts2 = lq.raw.verdicts2.filterKeys { it !in ids },
            ))
        })
        val list = _qualityHistory.value.map { r ->
            if (r.set != setId || r.perTask.keys.none { it in ids }) r else {
                val per = r.perTask.filterKeys { it !in ids }
                val valid = per.values.filter { !it.isNaN() }
                r.copy(perTask = per, average = if (valid.isEmpty()) Double.NaN else valid.average())
            }
        }
        prefs.edit().putString("quality_history", JSONArray(list.map { it.json() }).toString()).apply()
        _qualityHistory.value = list
        ApiLog.add("Quality set: ${ids.size} renewed task(s) are gaps until each model has answered them again", "Chat")
    }

    /**
     * After a test of [setId]: the models that now have a graded answer to a renewed task leave its owed list; a task
     * nobody installed owes any more is closed. Answers from a test that started before a renewal don't count.
     */
    private fun settleRenewals(setId: String, graded: Map<String, Map<String, Double>>, started: Long) {
        val open = renewals(setId)
        if (open.isEmpty()) return
        val chats = knownModels.map { it.testKey }.toSet()
        val left = open.mapValues { (t, r) ->
            if (started in 1 until r.at) r
            else r.copy(owed = r.owed.filter { m -> graded[m]?.get(t)?.isNaN() != false }.filter { chats.isEmpty() || it in chats }.toSet())
        }.filterValues { it.owed.isNotEmpty() }
        val closed = open.keys - left.keys
        saveRenewals(setId, left)
        if (closed.isNotEmpty()) ApiLog.add("Quality set: renewed task(s) ${closed.joinToString(", ")} answered and graded by every model again", "Chat")
    }

    /** The renewed tasks of [setId] alone, as a set with the same id: what a gap test asks. */
    fun renewedSet(setId: String): QualitySet? {
        val ids = renewed(setId)
        val set = _sets.value.firstOrNull { it.id == setId } ?: return null
        return set.copy(tasks = set.tasks.filter { it.id in ids }).takeIf { it.tasks.isNotEmpty() }
    }

    /** [writer] writes tasks for a Quality set ([count] of them; 0: a whole set): its reply. */
    private fun writeTasks(c: DeviceClient, writer: ModelInfo, prompt: String, count: Int): String {
        Tools.makeRoom(c, writer.id, Progress({ m, _ -> _fresh.value = "Writing: $m" }, { false }))
        _fresh.value = "Writing: ${writer.name} writes ${if (count > 0) count else QualityMath.GRADED.size} new tasks (a few minutes)…"
        // Streamed: thinking it over takes longer than the Tiiny's gateway waits for a silent request
        // (about 10 minutes, then "Upstream model server timed out"); the pieces keep it going.
        val body = JSONObject().put("model", writer.id).put("stream", true).put("max_tokens", NightShift.FRESH_TOKENS)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", QualityMath.FRESH_SYSTEM))
                .put(JSONObject().put("role", "user").put("content", prompt)))
        // Thinking off: with it, Qwen3.8 thought for 50,000 characters and never got to the tasks.
        Tools.thinking(body, Tools.thinkingMode(c, writer.id), on = false)
        var written = 0
        var shown = 0L
        val done = Work.labelled("Writing a new Quality set") { c.streamChat(body, { content, reasoning ->
            written += content.length + reasoning.length
            val now = System.currentTimeMillis()
            if (now - shown > 1500) {
                shown = now
                _fresh.value = "Writing: ${writer.name} is writing the tasks (${written / 1000}k characters)…"
            }
        }, { false }) }
        if (!done.ended) throw MediaException("the answer stopped before its end; try again")
        return done.content
    }

    /**
     * A fresh set from a model's reply (phone or NAS): kept and chosen; the text to show. [ids]: the tasks it wrote
     * anew (an update task by task); null: a whole set.
     */
    fun keepFresh(reply: String, by: String, ids: List<String>? = null, base: String? = null): String {
        val key = knownModels.firstOrNull { it.name == by || it.testKey == by }?.testKey ?: by
        if (ids != null) {
            val now = chosenTaskSet().id
            if (base != null && base != now && prefs.getString("fresh_parent_$now", null) != base) {
                ApiLog.add("Quality test: $by's tasks were written for a set that has since been replaced: not used", "Chat")
                return "$by's renewed tasks came for an earlier Quality set: not used."
            }
            val tasks = QualityMath.parseFresh(reply, min = 1)
                ?: return "$by's reply had no usable tasks (it should be a JSON list). The tasks stay as they are."
            val (set, n) = addFreshPart(tasks.map { it.copy(by = key) }, by, ids)
            ApiLog.add("Quality test: $by wrote $n of ${ids.size} task(s) of the Quality set anew (${set.title})", "Chat")
            if (n == 0) return "$by's reply matched none of its tasks: they stay as they are."
            return "$by (the best at ${if (n != 1) "these $n tasks" else "this task"}) wrote ${if (n != 1) "them" else "it"} anew and grades ${if (n != 1) "them" else "it"} from now on" +
                (if (n < ids.size) "; ${ids.size - n} stay as they were." else ".")
        }
        val tasks = QualityMath.parseFresh(reply)
            ?: return "$by's reply had no usable set of tasks (it should be a JSON list). Try again, or with another model."
        val set = addFreshSet(tasks.map { it.copy(by = key) }, by)
        ApiLog.add("Quality test: a new Quality set by $by (${set.title}): ${tasks.size} graded tasks + ${set.tasks.size - tasks.size} checked by the app", "Chat")
        return "A new Quality set: ${tasks.size} tasks by $by and ${set.tasks.size - tasks.size} harder ones the app checks. Chosen for the next quality tests; the Reference stays for comparing over time."
    }

    /**
     * Tasks written anew into the chosen Quality set: in place while it has no grades yet and is under a day old (the
     * other writers of the same update come in a little later), else as a new set with the rest of its tasks kept.
     */
    private fun addFreshPart(tasks: List<QualityTask>, by: String, ids: List<String>): Pair<QualitySet, Int> {
        val base = _sets.value.firstOrNull { it.id == chosenTaskSet().id } ?: return addFreshSet(tasks, by) to tasks.size
        val byId = tasks.associateBy { it.id }
        val spare = ArrayDeque(tasks.filter { it.id !in ids })
        var n = 0
        val replaced = base.tasks.map { t ->
            if (t.id !in ids) t else ((byId[t.id] ?: spare.removeFirstOrNull()?.copy(id = t.id))?.let { new ->
                n++
                new.copy(title = new.title.ifBlank { t.title })
            } ?: t)
        }
        if (n == 0) return base to 0
        val now = System.currentTimeMillis()
        // A set with grades keeps its id and its other results: the renewed tasks become gaps, which each model then
        // answers alone (Gaps, tonight), graded by the task's writer; the other tasks' grades stay.
        if (_qualityHistory.value.any { it.set == base.id && !it.average.isNaN() }) {
            val ids2 = base.tasks.filter { it.id in ids && replaced.first { r -> r.id == it.id } != it }.map { it.id }.toSet()
            val set = base.copy(tasks = replaced)
            markRenewed(set.id, ids2)
            prefs.edit().putString("quality_sets", JSONArray(listOf(QualityMath.setJson(set))).toString())
                .putString("quality_set", set.id).remove("fresh_queued").apply()
            _sets.value = listOf(set)
            return set to n
        }
        // Always a new id (a test queued meanwhile with the old tasks lands on the old set, not a mixed one); while the
        // set before had no grades yet and is under a day old, it's the same update's next part: its date stays.
        val fresh = _qualityHistory.value.none { it.set == base.id } && now - base.made < 86_400_000L
        val day = java.time.Instant.ofEpochMilli(if (fresh) base.made else now).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
        val set = QualitySet("fresh$now", "Quality, $day", if (fresh) base.made else now, "the best per task",
            if (fresh) replaced else replaced.filter { it.check.isBlank() } + QualityGen.tasks(now))
        // The parts of one update name the set they renew: the newer set counts as that one too.
        val root = prefs.getString("fresh_parent_${base.id}", null)?.takeIf { fresh } ?: base.id
        prefs.edit().putString("quality_sets", JSONArray(listOf(QualityMath.setJson(set))).toString())
            .putString("quality_set", set.id).putString("fresh_parent_${set.id}", root).remove("fresh_queued").apply()
        _sets.value = listOf(set)
        return set to n
    }

    /**
     * Once a month by itself: with the night shift on, a fresh set is put in tonight's queue when the newest one is
     * older than 30 days (or there is none yet but the reference set has become too easy). Asked at most every two days.
     */
    fun autoFresh(models: List<ModelInfo>, nightOn: Boolean) {
        if (!nightOn) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("fresh_queued", 0L) < 2 * 86_400_000L) return
        val newest = _sets.value.maxOfOrNull { it.made }
        val ref = _qualityHistory.value.filter { it.set == QualityMath.REFERENCE }.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.toList()
        val due = if (newest == null) QualityMath.tooEasy(ref) else now - newest > 30 * 86_400_000L
        if (!due) return
        val judge = bestModel(models) ?: return
        prefs.edit().putLong("fresh_queued", now).apply()
        makeFreshSet(judge, night = true, models = models)
    }

    /**
     * The best model by quality (not the fastest): the best grade in the current Quality set, else in the Reference,
     * among the chat models on the Tiiny; without results, the recommended reviewer. It writes the Quality set.
     */
    fun bestModel(models: List<ModelInfo>): ModelInfo? = bestModels(models).firstOrNull() ?: Recs.reviewer(models)

    /**
     * The Reference's grader, kept (not the best model of the day): its grades compare over months only with one
     * grader. The first time it's the one that graded most Reference results so far (else the best model); after that
     * it changes only when you choose another, or when it's no longer on the Tiiny (then the best model, not kept).
     */
    fun referenceGrader(models: List<ModelInfo>): ModelInfo? {
        val chats = testable(models)
        val kept = prefs.getString("reference_grader", "").orEmpty()
        if (kept.isNotBlank()) return chats.firstOrNull { it.testKey == kept } ?: bestModel(models)
        val most = _qualityHistory.value.filter { it.set == QualityMath.REFERENCE && it.judge != CHECKED_BY && !it.average.isNaN() }
            .groupingBy { it.judge }.eachCount().entries.sortedByDescending { it.value }
            .firstNotNullOfOrNull { (j, _) -> chats.firstOrNull { it.testKey == j } }
        return (most ?: bestModel(models))?.also { setReferenceGrader(it) }
    }

    fun setReferenceGrader(m: ModelInfo) = prefs.edit().putString("reference_grader", m.testKey).apply()

    /** Who grades [setId]: the kept Reference grader for the Reference, the best model by quality for a Quality set. */
    fun graderFor(setId: String, models: List<ModelInfo>): ModelInfo? =
        if (setId == QualityMath.REFERENCE) referenceGrader(models) else bestModel(models)

    /**
     * The grader for the grader's own answers, when the grader is among the tested ones: the best model by quality
     * after it (null: none known, then it grades itself, said in the result).
     */
    fun secondGrader(models: List<ModelInfo>, judge: ModelInfo, tested: List<ModelInfo>): ModelInfo? =
        if (tested.none { it.id == judge.id }) null else bestModels(models).firstOrNull { it.id != judge.id }

    /** The models with grades, best first, by the newest set that has any (the Quality set, else the Reference). */
    internal fun bestModels(models: List<ModelInfo>): List<ModelInfo> {
        val chats = testable(models)
        for (set in _sets.value.map { it.id } + QualityMath.REFERENCE) {
            val ranked = _qualityHistory.value.filter { it.set == set && !it.average.isNaN() }.groupBy { it.model }
                .mapValues { (_, l) -> l.maxBy { it.at }.average }.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .mapNotNull { (name, _) -> chats.firstOrNull { it.testKey == name } }
            if (ranked.isNotEmpty()) return ranked
        }
        return emptyList()
    }

    /** A quality job for the NAS, with each task's own grader where the set names one (taskGraders). */
    private fun qSpec(
        models: List<ModelInfo>, judge: ModelInfo, set: QualitySet = QualityMath.REFERENCE_SET, again: QualityRaw? = null,
        aside: List<String> = emptyList(), judge2: ModelInfo? = null,
    ) = NightShift.qualitySpec(models, judge, set, again, aside, judge2, taskGraders(set, knownModels))

    /**
     * The models best at one task of a set, best first: by their newest grade in that task, ties by their overall
     * grade in the set. Only chat models on the Tiiny.
     */
    internal fun bestAtTask(models: List<ModelInfo>, setId: String, taskId: String): List<ModelInfo> = scoresAtTask(models, setId, taskId).map { it.first }

    /** [bestAtTask] with each model's grade in that task (the same records the ranking used). */
    internal fun scoresAtTask(models: List<ModelInfo>, setId: String, taskId: String): List<Pair<ModelInfo, Double>> {
        val chats = testable(models)
        return _qualityHistory.value.filter { it.set == setId && !it.average.isNaN() }.groupBy { it.model }
            .mapValues { (_, l) -> l.maxBy { it.at } }.values
            .filter { r -> r.perTask[taskId]?.isNaN() == false }
            .sortedWith(compareByDescending<QualityRecord> { it.perTask.getValue(taskId) }.thenByDescending { it.average })
            .mapNotNull { r -> chats.firstOrNull { it.testKey == r.model }?.let { it to r.perTask.getValue(taskId) } }
    }

    /**
     * Who grades each task of a Quality set: the model that wrote it (the best at it), when it's on the Tiiny; its own
     * answer by the second best at that task (else the best model after it). Tasks not in the map: the set's grader.
     */
    fun taskGraders(set: QualitySet, models: List<ModelInfo>): Map<String, Pair<ModelInfo, ModelInfo?>> {
        if (set.id == QualityMath.REFERENCE || set.id == QualityMath.QUICK) return emptyMap()
        val chats = testable(models)
        return set.tasks.filter { it.check.isBlank() && it.by.isNotBlank() }.mapNotNull { t ->
            val author = chats.firstOrNull { it.testKey == t.by } ?: return@mapNotNull null
            val second = bestAtTask(models, set.id, t.id).firstOrNull { it.id != author.id }
                ?: bestModels(models).firstOrNull { it.id != author.id }
            t.id to (author to second)
        }.toMap()
    }

    // ---------- the switches: tests that run by themselves on the NAS ----------

    fun autoOn(level: String): Boolean = prefs.getBoolean("auto_$level", false)
    fun setAuto(level: String, on: Boolean) = prefs.edit().putBoolean("auto_$level", on).apply()

    /** The chat models a test makes sense for (no prompt enhancers), the recommended ones first. */
    fun testable(models: List<ModelInfo>): List<ModelInfo> {
        val rec = Recs.set.value.recs.map { it.id }.toSet()
        return models.filter { it.isChat }
            .sortedBy { if (it.id in rec) 0 else 1 }
    }

    /**
     * The models without a result in [set]; for the quick check also those updated since theirs (another version).
     * Not those sent in the last 6 hours: a finished job's result reaches the app a little later, and in between the
     * next round sent the same models again (30 Nov: every quick check twice).
     */
    private fun untested(models: List<ModelInfo>, set: String): List<ModelInfo> {
        val sent = JSONObject(prefs.getString("auto_sent_$set", "{}") ?: "{}")
        val recent = System.currentTimeMillis() - 6 * 3600_000L
        val done = _qualityHistory.value.filter { it.set == set && !it.average.isNaN() }.map { it.model }.toSet() +
            sent.keys().asSequence().filter { sent.optLong(it) > recent }.toSet()
        val versions = JSONObject(prefs.getString("quick_versions", "{}") ?: "{}")
        return testable(models).filter { m ->
            m.testKey !in done || set == QualityMath.QUICK && versions.optString(m.id, m.versionLabel) != m.versionLabel
        }
    }

    private fun markSent(set: String, models: List<ModelInfo>) {
        val sent = JSONObject(prefs.getString("auto_sent_$set", "{}") ?: "{}")
        for (m in models) sent.put(m.testKey, System.currentTimeMillis())
        prefs.edit().putString("auto_sent_$set", sent.toString()).apply()
    }

    @Volatile private var autoWaitSaid = ""
    /** The NAS didn't answer the last round (said once until it answers again). */
    @Volatile private var autoNasLost = false

    // ---------- Gaps: results out of date or incomplete, closed by themselves in an empty night shift ----------

    /** The chat models as last seen (autoTests, every few minutes): their versions go with each result kept. */
    @Volatile internal var knownModels: List<ModelInfo> = emptyList()

    internal fun json(key: String) = try { JSONObject(prefs.getString(key, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    /** The model versions results were measured with: "<set>:<model>" and "speed:<main>+<helper>". */
    internal fun noteVersions(keys: Map<String, String>) {
        if (keys.isEmpty()) return
        val v = json("result_versions")
        keys.forEach { (k, ver) -> v.put(k, ver) }
        prefs.edit().putString("result_versions", v.toString()).apply()
    }

    private fun versionOf(testKey: String) = knownModels.firstOrNull { it.testKey == testKey }?.versionLabel

    /** What Gaps would do tonight: one job, the first kind with something to do, the recommended models first. */
    data class Gaps(val reference: List<ModelInfo>, val quality: List<ModelInfo>, val pairs: List<Pair<ModelInfo, ModelInfo>>) {
        val count get() = reference.size + quality.size + pairs.size
    }


    /**
     * Asked every few minutes (Screens): with Quick check on, the models it hasn't checked (or updated since) go to the
     * NAS to run now: it starts when the Tiiny is free and holds while the phone uses it. With Reference or Quality on,
     * the models without results go into tonight's queue, but only when it's empty (as many as fit in a night).
     */
    fun autoTests(models: List<ModelInfo>, nightOn: Boolean, asked: Boolean = false) {
        if (!NightShift.ready(app)) {
            if (asked) note("Tests by themselves need the NAS agent (Settings → Automate).")
            return
        }
        if (asked) prefs.edit().remove("auto_quick_at").remove("auto_night_day").apply()
        knownModels = models.filter { it.isChat }
        val now = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) {
            try {
                val jobs = NasAgent.jobs(NightShift.connectors(app), log = false)
                if (autoNasLost) { autoNasLost = false; ApiLog.add("Tests by themselves: the NAS answers again.", "Chat") }
                // One of ours already waiting or running: nothing new until it's done.
                // A test of ours waiting, running, or done with its results not yet in the app: nothing new until
                // they're in (Gaps at 07:39 sent 8 Reference tests again whose new results came in 3 minutes later).
                jobs.firstOrNull { (it.kind == "quality" || it.kind == "speed") && (it.active || it.status == "done") }?.let { j ->
                    // Said once per waiting job, not every 10 minutes.
                    if (autoWaitSaid != j.id) ApiLog.add(
                        "Tests by themselves: \"${j.title}\" " + (if (j.active) "is queued or running on the NAS" else "is done; its results aren't in the app yet") +
                            "; the next round waits for it", "Chat",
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
                        prefs.edit().putLong("auto_quick_at", now).putString("quick_versions", versions.toString()).apply()
                        markSent(QualityMath.QUICK, todo)
                        NightShift.submit(app, "quality", "now", "Quick check · " + count(todo.size, "model"),
                            qSpec(todo, todo.first(), QualityMath.QUICK_SET, aside = aside()))
                        ApiLog.add("Quick check: ${todo.joinToString(", ") { it.name }} sent to the NAS (runs when the Tiiny is free)", "Chat")
                        return@launch
                    }
                }
                if (!nightOn || jobs.any { it.active && it.whenToRun == "night" }) return@launch
                val today = java.time.LocalDate.now().toString()
                if (prefs.getString("auto_night_day", "") == today) return@launch
                val judge = bestModel(models) ?: return@launch
                // About 5 h: the Reference takes some 5 minutes a model plus grading, a Quality set about 25 minutes.
                for ((level, set, most) in listOf(
                    Triple(QualityMath.REFERENCE, QualityMath.REFERENCE_SET, 8),
                    Triple("quality", _sets.value.firstOrNull(), 4),
                )) {
                    if (!autoOn(level) || set == null) continue
                    val todo = untested(models, set.id).take(most)
                    if (todo.isEmpty()) continue
                    prefs.edit().putString("auto_night_day", today).apply()
                    markSent(set.id, todo)
                    val grader = graderFor(set.id, models) ?: judge
                    NightShift.submit(app, "quality", "night", setShort(set.id) + " · " + count(todo.size, "model"),
                        qSpec(todo, grader, set, aside = aside(), judge2 = secondGrader(models, grader, todo)))
                    ApiLog.add("${set.title}: ${todo.joinToString(", ") { it.name }} queued for tonight (graded by ${grader.name})", "Chat")
                    return@launch
                }
                // Gaps: nothing new to test tonight, so the results out of date or incomplete (one kind a night).
                if (autoOn("gaps")) {
                    // First renewed tasks of the Quality set: every model with a result answers them alone, each task
                    // graded by its writer (the model best at it).
                    _sets.value.firstOrNull()?.let { set -> renewedSet(set.id) }?.let { part ->
                        val owed = renewals(part.id).values.flatMap { it.owed }.toSet()
                        // Up to 4 a night, as for Quality; the others the nights after (each leaves the list once graded).
                        val ask = models.filter { it.isChat && it.testKey in owed }.take(4)
                        val grader = graderFor(part.id, models) ?: judge
                        if (ask.isEmpty()) return@let
                        prefs.edit().putString("auto_night_day", today).apply()
                        NightShift.submit(app, "quality", "night", "Gaps · renewed: ${part.tasks.joinToString(", ") { it.title }} · " + count(ask.size, "model"),
                            qSpec(ask, grader, part, aside = aside(), judge2 = secondGrader(models, grader, ask)))
                        ApiLog.add("Quality set: the renewed task(s) ${part.tasks.joinToString(", ") { it.title }} queued for tonight for ${ask.size} models", "Chat")
                        return@launch
                    }
                    // Then what a kept test is missing (answers, or grades by a second grader).
                    incompleteGap(models)?.let { (lq, ask, judge2) ->
                        val (_, grader) = modelsOf(lq, models.filter { it.isChat })
                        grader ?: return@let
                        val title = "Gaps · " + if (ask.isEmpty()) "${grader.name}'s own answers graded by ${judge2!!.name}"
                        else count(ask.size, "model") + " asked again (test of ${java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.ENGLISH).format(java.util.Date(lq.at))})"
                        rememberIds(ask + grader + listOfNotNull(judge2))
                        prefs.edit().putString("auto_night_day", today).apply()
                        val key = "inc:${lq.at}"
                        prefs.edit().putString("gaps_tried", json("gaps_tried").put(key, now).toString()).apply()
                        val job = NightShift.submit(app, "quality", "night", title,
                            qSpec(ask, grader, taskSet(lq.raw.set), lq.raw, aside(), judge2))
                        prefs.edit().putLong("quality_again_${job.id}", lq.at).apply()
                        gapsSent(job.id, listOf(key))
                        ApiLog.add("$title: queued for tonight", "Chat")
                        return@launch
                    }
                    val g = gaps(models)
                    val ref = g.reference.take(8)
                    val q = _sets.value.firstOrNull()
                    val (title, spec, which) = when {
                        ref.isNotEmpty() -> (referenceGrader(models) ?: judge).let { rg ->
                            Triple("Gaps · Reference, " + count(ref.size, "model") + " again",
                                qSpec(ref, rg, QualityMath.REFERENCE_SET, aside = aside(), judge2 = secondGrader(models, rg, ref)), "reference")
                        }
                        g.quality.isNotEmpty() && q != null -> g.quality.take(4).let { l ->
                            Triple("Gaps · Quality set, " + count(l.size, "updated model"),
                                qSpec(l, judge, q, aside = aside(), judge2 = secondGrader(models, judge, l)), "quality")
                        }
                        g.pairs.isNotEmpty() -> g.pairs.take(8).let { l ->
                            Triple("Gaps · Speed test, " + count(l.size, "pair") + " again",
                                NightShift.speedSpec(l, Store(app).load().speedRuns), "speed")
                        }
                        else -> return@launch
                    }
                    prefs.edit().putString("auto_night_day", today).apply()
                    val sent = when (which) {
                        "reference" -> g.copy(reference = ref, quality = emptyList(), pairs = emptyList())
                        "quality" -> g.copy(reference = emptyList(), quality = g.quality.take(4), pairs = emptyList())
                        else -> g.copy(reference = emptyList(), quality = emptyList(), pairs = g.pairs.take(8))
                    }
                    val keys = gapsTried(models, sent, which)
                    gapsSent(NightShift.submit(app, if (which == "speed") "speed" else "quality", "night", title, spec).id, keys)
                    ApiLog.add("$title: queued for tonight (" + when (which) {
                        "speed" -> sent.pairs.joinToString(", ") { "${it.first.name} + ${it.second.name}" }
                        "reference" -> sent.reference.joinToString(", ") { it.name }
                        else -> sent.quality.joinToString(", ") { it.name }
                    } + ")", "Chat")
                }
            } catch (e: Exception) {
                // Said once, not every 10 minutes (15 lines in one night); "reachable again" when it answers.
                if (!autoNasLost) ApiLog.add("Tests by themselves: couldn't ask the NAS (${e.message}). Said once; the next rounds try quietly.", "Chat", isProblem = true)
                autoNasLost = true
            }
        }
    }

    /** The models chosen for the quality test (ids, in order). */
    fun qualitySet(): List<String> = prefs.getString("set_quality.models", null).orEmpty().split('\n').filter { it.isNotBlank() }
    fun setQualitySet(ids: List<String>) = prefs.edit().putString("set_quality.models", ids.joinToString("\n")).apply()

    /** [now] false: stops after the current answer; true: breaks off the waiting request at once. */
    fun stopQualityTest(now: Boolean) {
        qualityStop = true
        stopOnNas(now)
        if (now) qualityClient?.abortAll()
    }

    /** A quality test's raw results (from the phone or the NAS) graded, kept for History; the text. */
    fun keepQuality(raw0: QualityRaw, by: String, note: String = "", replaces: Long = 0L, ranAt: Long = 0L, started: Long = 0L): String {
        // Answers to a task renewed after this test began were to its old version: left out (the task is a gap).
        val open = renewals(raw0.set)
        val stale = open.filterValues { started in 1 until it.at }.keys
        val raw1 = if (stale.isEmpty()) raw0 else raw0.copy(
            answers = raw0.answers.filter { it.task !in stale },
            verdicts = raw0.verdicts.filterKeys { it !in stale }, verdicts2 = raw0.verdicts2.filterKeys { it !in stale },
        )
        // A gap test: only renewed tasks answered. Judged on those alone, then merged into each model's latest result.
        val gaps = open.keys
        val gapTest = gaps.isNotEmpty() && raw1.answers.isNotEmpty() && raw1.answers.all { it.task in gaps }
        val tasks = taskSet(raw1.set).tasks.ifEmpty { QualityMath.TASKS }.let { t -> if (gapTest) t.filter { it.id in gaps } else t }
        val raw = QualityCheck.apply(raw1, tasks).let { if (QualityMath.allChecked(tasks)) it.copy(judgeName = CHECKED_BY) else it }
        // When the test ran (a NAS job's end), not when it was brought in: "latest" follows the tests' order.
        val at = ranAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        var recs = QualityMath.records(raw, at, by, tasks).map { it.copy(note = note, noThink = QualityMath.noThinkTasks(raw, it.model)) }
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
                    note = listOf(last.note, note, "renewed tasks answered anew").filter { it.isNotBlank() }.distinct().joinToString(" · "),
                )
            }
        }
        if (open.isNotEmpty()) settleRenewals(raw.set, graded, started)
        // The Reference holds the quick check's three tasks: a model without a quick check gets one from them.
        if (raw.set == QualityMath.REFERENCE) {
            val quick = QualityMath.QUICK_SET.tasks
            // Checked by an earlier test (not the run this one replaces, whose quick records go with it).
            val checked = _qualityHistory.value.filter { it.set == QualityMath.QUICK && (replaces <= 0 || it.at != replaces) }.map { it.model }.toSet()
            val sub = raw.copy(set = QualityMath.QUICK, judgeName = CHECKED_BY, answers = raw.answers.filter { a -> quick.any { it.id == a.task } })
            recs = recs + QualityMath.records(sub, at, by, quick).filter { it.model !in checked && !it.average.isNaN() }.map { it.copy(note = note) }
        }
        // Asked again: the grades of the earlier, incomplete run make way for the completed ones.
        val earlier = if (replaces > 0) _qualityHistory.value.filter { it.at != replaces } else _qualityHistory.value
        val list = (recs + earlier).take(200)
        // Asked again: which models got answers they lacked, for the first line (the log shows only that one).
        val before = _incomplete.value.firstOrNull { it.at == replaces }?.raw
        val newly = if (before == null) emptyList() else raw.answers.filter { a ->
            a.text.isNotBlank() && before.answers.none { it.task == a.task && it.model == a.model && it.text.isNotBlank() }
        }.map { it.model }.distinct()
        // The test it completes leaves the list of incomplete ones; this one joins it if it still misses something.
        // (A gap test isn't kept as incomplete: a renewed task still unanswered stays a gap and is asked next time.)
        setIncomplete((if (gapTest) emptyList() else listOf(LastQuality(raw, at, by))) + _incomplete.value.filter { it.at != replaces })
        // Tried by Gaps and still missing something: the same test, so Gaps doesn't try it again every night.
        if (replaces > 0 && json("gaps_tried").has("inc:$replaces")) prefs.edit().putString("gaps_tried", json("gaps_tried").put("inc:$at", at).toString()).apply()
        prefs.edit().putString("quality_history", JSONArray(list.map { it.json() }).toString()).apply()
        _qualityHistory.value = list
        noteVersions(recs.mapNotNull { r -> versionOf(r.model)?.let { "${r.set}:${r.model}" to it } }.toMap())
        val summary = QualityMath.summary(raw, tasks)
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
    private fun onlyLoaded(c: DeviceClient, keep: List<ModelInfo>, show: (String) -> Unit, p: Progress) {
        for (id in Tools.runningIds(c) - keep.map { it.id }.toSet()) {
            show("unloading ${id.substringAfterLast('/')}")
            Tools.stop(c, id)
        }
        for (m in keep) if (m.id !in Tools.runningIds(c, log = false)) {
            show("loading ${m.name}")
            Tools.launch(c, m.id, p)
        }
    }

    /**
     * One answer to a task, as the model answers in a chat (its own thinking), and the seconds it took. Streamed: a
     * long think outlasts the Tiiny's 10-minute wait for a silent request; room for the thinking on top.
     */
    private fun answer(c: DeviceClient, model: String, task: QualityTask): QualityAnswer {
        val thinks = Tools.thinkingMode(c, model) != "none"
        val body = JSONObject().put("model", model).put("stream", true).put("temperature", 0.3)
            .put("max_tokens", task.maxTokens + if (thinks) 16384 else 0) // 8,192 left the fresh tasks' reasoning and code empty
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", QualityMath.ANSWER_SYSTEM))
                .put(JSONObject().put("role", "user").put("content", task.prompt)))
        val t0 = System.nanoTime()
        val done = Work.labelled("Quality test: answering ${task.title}") { c.streamChat(body, { _, _ -> }, { qualityStop }) }
        val secs = (System.nanoTime() - t0) / 1e9
        val text = done.content.withoutThinking().trim()
        if (text.isNotBlank()) return QualityAnswer(task.id, "", text, secs)
        if (!thinks) throw MediaException("an empty answer")
        // Its thinking used up all its room: once more without thinking, marked (the note says which tasks).
        ApiLog.add("Quality test: ${task.title}: the thinking used up all its room; asked again without thinking", "Chat")
        val again = Tools.thinking(JSONObject(body.toString()).put("max_tokens", task.maxTokens), Tools.thinkingMode(c, model), on = false)
        val t1 = System.nanoTime()
        val retry = Work.labelled("Quality test: answering ${task.title} without thinking") { c.streamChat(again, { _, _ -> }, { qualityStop }) }
        val text2 = retry.content.withoutThinking().trim()
        if (text2.isBlank()) throw MediaException("an empty answer, also without thinking")
        return QualityAnswer(task.id, "", text2, secs + (System.nanoTime() - t1) / 1e9, noThink = true)
    }

    /**
     * The grader's reply for one task (it may think first: that's where careful grading happens). Room for thinking
     * over nine long answers, streamed: with less, the long tasks (summary, code, the letter) came back ungraded.
     */
    private fun grade(c: DeviceClient, judge: String, prompt: String, title: String = "", answers: Int = 1): String {
        val room = gradeRoom(answers)
        val body = JSONObject().put("model", judge).put("stream", true).put("max_tokens", room)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        // Steady grades at temperature 0, except Qwen models: thinking at 0 is what Qwen warns makes them repeat (a
        // grading that wrote nothing after 14 minutes); they get Qwen's own sampling.
        if (judge.contains("qwen", ignoreCase = true)) Tools.sampling(body, judge, thinking = true) else body.put("temperature", 0.0)
        val t0 = System.nanoTime()
        val done = Work.labelled("Quality test: grading $title") { c.streamChat(body, { _, _ -> }, { qualityStop }) }
        val first = done.content
        // Measured, to set GRADE_ROOM from what grading really takes: time, thinking, and whether it hit the cap.
        val secs = ((System.nanoTime() - t0) / 1e9).toLong()
        val empty = first.withoutThinking().isBlank()
        ApiLog.add(
            "Quality test: grading $title: ${secs / 60} min ${secs % 60} s, ${(done.reasoning.length + first.length) / 1000}k characters" +
                (if (done.finish == "length") ", stopped at the cap ($room tokens)" else "") + (if (empty) ", nothing written" else ""),
            "Chat",
        )
        if (!empty || qualityStop) return first
        // Thought it over and then wrote nothing (the German letter, every time with Qwen3.8): again without thinking.
        ApiLog.add("Quality test: the grader wrote nothing; grading again without thinking", "Chat")
        Tools.thinking(body, Tools.thinkingMode(c, judge), on = false)
        return Work.labelled("Quality test: grading $title (no thinking)") { c.streamChat(body, { _, _ -> }, { qualityStop }) }.content
    }

    /**
     * The quality test on the phone: each of [models] alone on the Tiiny answers every task, then [judge] alone
     * grades each task's answers blind. The models loaded before are loaded back at the end.
     */
    fun qualityTest(models: List<ModelInfo>, judge: ModelInfo, again: LastQuality? = null, judge2: ModelInfo? = null) {
        if (_quality.value?.startsWith("Testing") == true || (models.isEmpty() && (again == null || judge2 == null))) return
        rememberIds(models + judge + listOfNotNull(judge2))
        if (!deviceBusy.compareAndSet(false, true)) {
            note("The Tiiny is busy with a job: run the test when it's done.")
            return
        }
        qualityStop = false
        NpuGate.testing = true
        _quality.value = "Testing…"
        Background.set(app, "quality", "Quality test · " + if (models.isEmpty()) "${judge.name}'s own answers" else count(models.size, "model"))
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    val c = client().also { qualityClient = it }
                    val before = Tools.runningIds(c)
                    fun show(msg: String) { _quality.value = "Testing: $msg…" }
                    val p = Progress({ msg, _ -> show(msg) }, { qualityStop })
                    // Asked again: the answers that came are kept, only the missing ones are asked (and graded).
                    val given = again?.raw?.answers?.filter { it.text.isNotBlank() }.orEmpty()
                    val answers = ArrayList<QualityAnswer>(given)
                    val set = again?.let { taskSet(it.raw.set) } ?: chosenTaskSet()
                    val tasks = set.tasks
                    val asked = HashSet<String>()
                    try {
                        for ((i, m) in models.withIndex()) {
                            if (qualityStop) break
                            val todo = tasks.filter { t -> given.none { it.task == t.id && it.model == m.testKey } }
                            if (todo.isEmpty()) continue
                            onlyLoaded(c, listOf(m), ::show, p)
                            for ((k, task) in tasks.withIndex()) {
                                if (task !in todo) continue
                                asked += task.id
                                if (qualityStop) break
                                show("${m.name} (${i + 1} of ${models.size}), task ${k + 1} of ${tasks.size}: ${task.title}")
                                answers += try {
                                    answer(c, m.id, task).copy(model = m.testKey)
                                } catch (e: Exception) {
                                    if (qualityStop) throw e
                                    ApiLog.add("Quality test: ${m.name}, ${task.title}: no answer (${e.message})", "Chat", isProblem = true)
                                    QualityAnswer(task.id, m.testKey, "", 0.0)
                                }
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
                        val toGrade = tasks.filter { it !in keep && it !in checked }
                        for ((g, its) in toGrade.groupBy { graderOf(it).id }.map { (_, l) -> graderOf(l.first()) to l }) {
                            if (qualityStop) break
                            onlyLoaded(c, listOf(g), ::show, p)
                            for (task in its) {
                                if (qualityStop) break
                                show("${g.name} grades task ${tasks.indexOf(task) + 1} of ${tasks.size}: ${task.title}")
                                val shown = again?.raw?.order?.get(task.id) ?: QualityMath.order(names, task.id, seed)
                                val labels = QualityMath.labels(shown.size)
                                val prompt = QualityMath.gradePrompt(task, shown.mapIndexed { j, m ->
                                    labels[j] to (answers.firstOrNull { it.task == task.id && it.model == m }?.text ?: "")
                                })
                                order[task.id] = shown
                                verdicts[task.id] = try {
                                    grade(c, g.id, prompt, task.title, shown.size)
                                } catch (e: Exception) {
                                    if (qualityStop) throw e
                                    ApiLog.add("Quality test: grading ${task.title} failed (${e.message})", "Chat", isProblem = true)
                                    ""
                                }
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
                            onlyLoaded(c, listOf(s2), ::show, p)
                            for (task in its) {
                                if (qualityStop) break
                                show("${s2.name} grades task ${tasks.indexOf(task) + 1} of ${tasks.size}: ${task.title} (${graderOf(task).name}'s own answers)")
                                val shown = order.getValue(task.id)
                                val labels = QualityMath.labels(shown.size)
                                val prompt = QualityMath.gradePrompt(task, shown.mapIndexed { j, m ->
                                    labels[j] to (answers.firstOrNull { it.task == task.id && it.model == m }?.text ?: "")
                                })
                                verdicts2[task.id] = try {
                                    grade(c, s2.id, prompt, task.title, shown.size)
                                } catch (e: Exception) {
                                    if (qualityStop) throw e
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
                            val quiet = Progress({ _, _ -> }, { false })
                            for (id in before - now) Tools.launch(c, id, quiet, wait = false)
                        } catch (e: Exception) {
                            ApiLog.add("Quality test: couldn't load the earlier models back: ${e.message}", "Chat", isProblem = true)
                        }
                    }
                }
                val out = keepQuality(raw, "phone", replaces = again?.at ?: 0L)
                _quality.value = out
                ApiLog.add("Quality test: " + out.replace("\n", " | "), "Chat")
                Notifier.done(app, "Quality test finished", out)
            } catch (e: Exception) {
                _quality.value = if (qualityStop) "Quality test stopped: nothing was graded." else "Quality test failed: ${e.message}"
                ApiLog.add(if (qualityStop) "Quality test stopped" else "Quality test failed: ${e.message}", "Chat", isProblem = !qualityStop)
            } finally {
                qualityStop = false
                qualityClient = null
                NpuGate.testing = false
                deviceBusy.set(false)
                Background.set(app, "quality", null)
            }
        }
    }
}
