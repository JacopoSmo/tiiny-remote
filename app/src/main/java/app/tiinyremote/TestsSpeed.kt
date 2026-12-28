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

// Tests: the speed test.

/**
 * Models the speed tests found about as quick at the helper job (within 15%) as the quickest measured
 * recommended helper, and no heavier on the NPU than the heaviest recommended one (+5 points): 👍 too.
 */
fun Tests.measuredHelpers(models: List<ModelInfo>, recIds: Set<String>): Set<String> {
    val jobs = (_speedHistory.value.map { it.small to it.smallJob } + _speedHistory.value.map { it.big to it.bigJob })
        .filter { !it.second.isNaN() }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, l) -> l.average() }
    return SpeedMath.measuredHelpers(jobs, models.map { Triple(it.id, it.testKey, it.npuUsage) }, recIds)
}

internal fun Tests.loadSpeedHistory(): List<SpeedRecord> = try {
    val a = JSONArray(prefs.getString("speed_history", "[]"))
    // Prompt enhancers were tested before 5.4.0 by mistake: their old results are left out.
    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> SpeedRecord.from(o) } }
        .filter { !isPromptEnhancerName(it.big) && !isPromptEnhancerName(it.small) }
} catch (e: Exception) {
    emptyList()
}

internal fun Tests.addSpeedHistory(r: SpeedRecord) {
    noteOs("speed")
    // One at a time (5.8.29): a test on the phone and a result from the NAS kept at the same moment each added to
    // the list as it was, and the later one wrote the earlier one away.
    synchronized(_speedHistory) {
        // 400 (5.8.31; 100 before): one run of 3 helpers × 12 main models is 36 records, so 100 held under three runs.
        val list = (listOf(r) + _speedHistory.value).take(400)
        prefs.edit().putString("speed_history", JSONArray(list.map { it.json() }).toString()).apply()
        _speedHistory.value = list
    }
}

fun Tests.clearSpeedHistory() {
    ApiLog.add("Speed statistics: cleared by you (Clear history)", "Test")
    prefs.edit().remove("speed_history").apply()
    _speedHistory.value = emptyList()
    clearChatSpeeds()
}

/**
 * Measures how fast the chat model and the helper write alone, then at the same time, and the helper twice at
 * once (how pages are condensed), [runs] times (1–5), and averages: one run can be off by several percent. Both
 * must be loaded; nothing is swapped. Tells whether parallel work pays off.
 */
fun Tests.speedTest(big: ModelInfo, small: ModelInfo, runs: Int = 1) {
    if (_speed.value?.startsWith("Testing") == true) return
    if (!deviceBusy.compareAndSet(false, true)) {
        note("The Tiiny is busy with a job: run the test when it's done.")
        return
    }
    val n = runs.coerceIn(1, 5)
    speedStop = false
    NpuGate.testing = true
    _speed.value = "Testing…"
    // Kept running with the screen off, like the test of several pairs (5.8.28: Android could end it there).
    Background.set(app, "speed", "Speed test · ${big.name} + ${small.name}")
    scope.launch {
        try {
            val out = withContext(Dispatchers.IO) { measurePair(client().also { speedClient = it }, big, small, n, "") }
            setSpeedFailed(_speedFailed.value.filter { !(it.bigId == big.id && it.smallId == small.id) })
            _speed.value = out
            ApiLog.add("Speed test: " + out.replace("\n", " "), "Test")
            Notifier.done(app, "Speed test finished", out)
        } catch (e: Exception) {
            _speed.value = if (speedStop) "Speed test: stopped by you." else "Speed test failed: ${e.message}"
            ApiLog.add(if (speedStop) "Speed test: stopped by you" else "Speed test failed: ${e.message}", "Test", isProblem = !speedStop)
            if (!speedStop) setSpeedFailed(failedOf(listOf(big to small)))
        } finally {
            Background.set(app, "speed", null)
            speedStop = false
            _speedStopping.value = false
            speedClient = null
            NpuGate.testing = false
            deviceBusy.set(false)
        }
    }
}

/** The models chosen for the speed test of several pairs (Tests → Speed test): ids, in order. */
fun Tests.speedSet(key: String): List<String> = prefs.getString("set_speed.$key", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setSpeedSet(key: String, ids: List<String>) = prefs.edit().putString("set_speed.$key", ids.joinToString("\n")).apply()

/**
 * [now] false: the test stops after the current step (that step's answer isn't saved). True: the waiting requests
 * are broken off at once. Models loaded before a test of several pairs are still loaded back.
 */
fun Tests.stopSpeedTest(now: Boolean) {
    speedStop = true
    _speedStopping.value = true
    stopOnNas(now)
    // No log line here (5.8.31): the test's own closing line says it was stopped, once.
    if (now) speedClient?.abortAll()
}

/**
 * The speed test for every chosen main model with every chosen helper ([runs] times each), one pair after the
 * other, loading each pair by itself (other models are unloaded for it) so you needn't change models. Each pair is
 * saved to 📊 Statistics as it finishes. Afterwards the models loaded before are loaded again.
 */
fun Tests.speedTestAll(mains: List<ModelInfo>, helpers: List<ModelInfo>, runs: Int) =
    speedTestPairs(mains.flatMap { m -> helpers.filter { it.id != m.id }.map { m to it } }, runs)

/** The speed test of these pairs (main model, helper) one after the other on the phone. */
fun Tests.speedTestPairs(pairs: List<Pair<ModelInfo, ModelInfo>>, runs: Int) {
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
    val started = System.currentTimeMillis()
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
                                val out = measurePair(c, big, small, n, ",$tag", at = started) { awaitBack() }
                                lines += "${big.name} + ${small.name}: " + out.replace("\n", " ")
                                done++
                                break
                            } catch (e: Exception) {
                                if (speedStop) break
                                ApiLog.add("Speed test, ${big.name} + ${small.name} failed: ${e.message}", "Test", isProblem = true)
                                val lost = e.message?.startsWith("Lost the connection") == true
                                if (lost && !awaitBack()) {
                                    lines += "${big.name} + ${small.name}: failed, the Tiiny didn't answer for 3 minutes; the test ended here"
                                    failed += pairs.drop(i) // this pair and the ones not reached
                                    gone = true
                                    break
                                }
                                if (lost && attempt == 1) {
                                    ApiLog.add("Speed test: the Tiiny is back, trying ${big.name} + ${small.name} once more", "Test")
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
                        Tools.loadBack(c, before - now, "Speed test") { _speed.value = "Testing: $it…" }
                    } catch (e: Exception) {
                        ApiLog.add("Speed test: couldn't load the earlier models back: ${e.message}", "Test", isProblem = true)
                    }
                }
            }
            val stopped = speedStop
            val head = (if (stopped) "Stopped by you after $done of ${pairs.size} pairs" else "$done of ${pairs.size} pairs tested") +
                (if (n > 1) ", $n runs each" else "") + ". Results in 📊 Statistics."
            // The pairs that didn't finish can be tested again on their own (a stop isn't a failure).
            setSpeedFailed(failedOf(failed.distinct()))
            _speed.value = head + "\n" + lines.joinToString("\n")
            ApiLog.add("Speed test of several pairs: $head " + lines.joinToString(" | "), "Test")
            // A test you stopped isn't announced as finished (5.8.31).
            if (!stopped) Notifier.done(app, "Speed test finished", head)
        } catch (e: Exception) {
            _speed.value = "Speed test failed: ${e.message}"
            ApiLog.add("Speed test of several pairs failed: ${e.message}", "Test", isProblem = true)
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
internal suspend fun Tests.measurePair(
    c: DeviceClient, big: ModelInfo, small: ModelInfo, n: Int, tag: String, at: Long = 0L, onLost: (() -> Boolean)? = null,
): String {
    val began = System.currentTimeMillis()
    val raw = SpeedMeasure(c, { speedStop }, { _speed.value = it }).pair(big, small, n, tag, onLost)
    // [at]: one time for every pair of a test, so 📊 "last three tests" counts the test once (as for a test on the NAS).
    return keepSpeed(raw, "phone", at = at, took = (System.currentTimeMillis() - began) / 1000.0)
}

/** A pair's raw measurements (from the phone or the NAS) analysed, remembered and kept for History; the text. */
fun Tests.keepSpeed(raw: SpeedRaw, by: String, note: String = "", at: Long = 0L, took: Double = Double.NaN): String {
    val res = SpeedMath.analyze(raw, at.takeIf { it > 0 } ?: System.currentTimeMillis(), by).let { r -> r.copy(record = r.record.copy(note = note.ifBlank { r.record.note }, took = took)) }
    // What one run of this pair takes (5.8.88): the page's estimate rests on it.
    if (res.record.runs > 0) TestTime.note(app, "speed", TestTime.pair(raw.bigName, raw.smallName), took / res.record.runs)
    // Remembered per model (the average): the chat uses them to decide whether the helper condenses pages.
    prefs.edit().putFloat("speed_${raw.bigId}", res.bigRate.toFloat()).putFloat("speed_${raw.smallId}", res.smallRate.toFloat()).apply()
    addSpeedHistory(res.record)
    val vb = versionOf(raw.bigName)
    val vs = versionOf(raw.smallName)
    if (vb != null && vs != null) noteVersions(mapOf("speed:${raw.bigName}+${raw.smallName}" to "$vb|$vs"))
    return res.text + if (note.isNotBlank()) "\n⚠ $note during the test: the numbers may be lower than usual." else ""
}


// ---------- quality test: the same tasks for every model, graded blind by the strongest one ----------
