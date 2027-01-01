package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Tests → Memory test (5.8.88): what a model really takes of the NPU's memory. Each ticked model in turn, alone on the
 * NPU: everything unloaded, the memory read; the model loaded, read again; its smallest request twice, the memory read
 * every two seconds meanwhile (the highest reading counts); read once more after. The Tiiny checks whether a model
 * fits by the share it registered at install, and some take more once they work, some only then: on 21 Dec 2026
 * Qwen-Image-2.1 (registered 52%) left the reading at 5.7 GB when it loaded and stood at 18.9 GB while it made an
 * image. What the test finds is reckoned with from then on (MemLearn, RealShare) and shown on the model's card.
 */
object MemoryTest {
    /** A model's smallest piece of work: the request, and how long it may take (seconds). */
    class Req(val path: String, val body: JSONObject, val timeout: Int) {
        fun json(): JSONObject = JSONObject().put("path", path).put("body", body).put("timeout", timeout)
    }

    private const val SETTLE_MS = 3_000L
    private const val EVERY_MS = 2_000L

    /**
     * The smallest request for [m]'s kind; null where there is none to send from here: transcription takes a sound
     * file, and a song, a video or a 3D model takes minutes at its smallest. Those are measured loaded only, and the
     * result says so. [image]: a small image as a data address, for the reading models.
     */
    fun request(m: ModelInfo, image: () -> String = ::smallImage): Req? = when {
        // 5.8.100: an SVG model draws, it doesn't chat (23 Dec 2026: "Model 'baidu/Unlimited-SVG' does not support chat").
        m.isSvg -> Req("/v1/svg/vectorize", svgBody(m.id, image(), null), 600)
        m.type == "Text Generation" || m.type == "Image-Text-to-Text" -> Req("/v1/chat/completions", JSONObject().put("model", m.id)
            .put("stream", false).put("max_tokens", 8).put("temperature", 0.0)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Say OK."))), 300)
        m.isEmbedder -> Req("/v1/embeddings", JSONObject().put("model", m.id).put("input", JSONArray(listOf("memory test"))), 120)
        m.isReranker -> Req("/v1/rerank", JSONObject().put("model", m.id).put("query", "memory").put("documents", JSONArray(listOf("a memory test", "a cat"))), 120)
        m.isClassifier -> Req("/v1/systemone", JSONObject().put("model", m.id).put("state", "The door is open.")
            .put("questions", JSONObject().put("q1", JSONObject().put("type", "noul").put("instructions", "Is the door open?"))), 120)
        m.type == "Text-to-Speech" -> Req("/v1/audio/speech", JSONObject().put("model", m.id).put("response_format", "wav").put("input", "Memory test."), 300)
        m.type == "Text-to-Image" -> Req("/v1/images/generations", JSONObject().put("model", m.id).put("prompt", "a grey stone on a white table")
            .put("n", 1).put("response_format", "b64_json").put("size", "512x512"), 1800)
        m.type == "Image-to-Text" -> Req("/v1/ocr?model=" + java.net.URLEncoder.encode(m.id, "UTF-8"), JSONObject().put("input", image()).put("response_format", "json"), 300)
        else -> null
    }

    /** A result the room reckoning takes: one with the empty NPU's reading, or one of a model that was at work. */
    fun counts(r: MemRecord): Boolean = !r.noBase || r.worked

    /** Why [m] is measured loaded only; null: it gets its request. */
    fun loadedOnly(m: ModelInfo): String? = when {
        request(m) { "" } != null -> null
        m.type == "ASR" -> "transcription takes a sound file"
        else -> "its smallest piece of work takes minutes"
    }

    /** Off unless ticked one by one: a video, 3D or music model (their work can't be asked for here; loading them is slow). */
    fun offByDefault(m: ModelInfo) = m.isVideo || m.is3d || m.isMusic

    /** A small white image with a line of text, as a data address (for the reading models' request). */
    fun smallImage(): String {
        val bmp = android.graphics.Bitmap.createBitmap(320, 96, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawText("Memory test 123", 16f, 60f, android.graphics.Paint().apply { color = android.graphics.Color.BLACK; textSize = 32f; isAntiAlias = true })
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        return "data:image/png;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }

    /** The NPU's memory as the Tiiny measures it now: (used, total) in MB; null when it doesn't say. */
    fun npuMem(c: DeviceClient): Pair<Double, Double>? = npuMemWhy(c).first

    /**
     * The NPU's memory (used, total, in MB), or why there is no figure. [live]: the app's live status may stand in when it
     * is fresh (not for the empty NPU's reading: a figure from seconds before would be from before the unload).
     * [quiet]: no line in the log (the empty NPU, where no figure is the Tiiny's usual answer).
     */
    internal fun npuMemWhy(c: DeviceClient, live: Boolean = true, quiet: Boolean = false): Pair<Pair<Double, Double>?, String> {
        val why = try {
            val r = c.request("GET", "/api/v1/npu/status", null, 10, log = false)
            val o = r.json()
            val d = o.optJSONArray("devices")?.optJSONObject(0)
            val used = d?.optDouble("mem_used_mb") ?: Double.NaN
            val total = d?.optDouble("mem_total_mb") ?: Double.NaN
            if (!used.isNaN() && !total.isNaN() && total > 0) return (used to total) to ""
            "HTTP ${r.code}, " + (if (d == null) "no device in the answer; it holds: " + o.keys().asSequence().sorted().joinToString(", ") else "the device holds: " + d.keys().asSequence().sorted().joinToString(", "))
        } catch (e: Exception) {
            e.javaClass.simpleName + (e.message?.let { ": " + it.take(120) } ?: "")
        }
        val fresh = if (live) Stats.npuMemSince(System.currentTimeMillis() - LIVE_FRESH_MS) else null
        // Said once per reason (5.8.91: the answer's size was part of it, 321 or 322 bytes, so it came every 3 s).
        if (!quiet && LogKeep.changed("mem_test_why", why.hashCode(), "Memory test: asking the Tiiny for its NPU memory gave no figure")) {
            ApiLog.add("Memory test: asking the Tiiny for its NPU memory gave no figure ($why); " + (if (fresh != null) "the app's live status has it, and that is used" else "the live status has none either"), "Test", isProblem = fresh == null)
        }
        return fresh to why
    }

    /**
     * A reading the test needs (the model is loaded): asked again every [SETTLE_MS] for up to [READ_WAIT_MS], then the
     * test says what the Tiiny answered.
     */
    private fun reading(c: DeviceClient, stopped: () -> Boolean): Pair<Double, Double> {
        val until = System.currentTimeMillis() + READ_WAIT_MS
        var why = ""
        while (true) {
            val (m, w) = npuMemWhy(c)
            if (m != null) return m
            why = w
            if (stopped() || System.currentTimeMillis() >= until) break
            Thread.sleep(SETTLE_MS)
        }
        throw MediaException("The Tiiny gave no figure for its NPU memory in ${READ_WAIT_MS / 1000} s ($why).")
    }

    private const val READ_WAIT_MS = 30_000L

    /** Two readings this close (MB) are the same figure. */
    const val STEADY_MB = 64.0
    /** From this further reading on (one every [SETTLE_MS]) a figure that agrees with the one before stands. 1 since
     *  5.8.93: 5.8.92 waited for the third, on my misreading of a log (the 7.4 GB "seconds after the load" was the
     *  model already at work); Qwen-Image-2.1 really reads 0.0 GB loaded and idle (22 Dec 2026, 14:20). */
    const val STEADY_FROM = 1
    /** …and after this many the last one is taken as it is. */
    const val STEADY_MOST = 10

    /**
     * The reading after a load, once it stands: [first], then [next] again and again (it waits itself; null: no
     * figure, or stopped) until two in a row agree within [STEADY_MB], from the [STEADY_FROM]th on, [STEADY_MOST]
     * at most. Returns the last reading taken.
     */
    internal fun steadyOf(first: Double, next: () -> Double?): Double {
        var last = first
        for (i in 1..STEADY_MOST) {
            val now = next() ?: return last
            val same = Math.abs(now - last) <= STEADY_MB
            last = now
            if (same && i >= STEADY_FROM) break
        }
        return last
    }

    /**
     * The note of a result measured without the empty NPU's reading (5.8.91). 22 Dec 2026, phone and NAS agent alike:
     * with no model loaded the Tiiny's status lists no NPU at all (HTTP 200, "devices" empty), for 30 s and more, so
     * there is nothing to take off. The figure is then everything on the NPU with only this model loaded.
     */
    const val NO_BASE = "the Tiiny reports no memory for the empty NPU: the figure is everything on the NPU with only this model loaded"

    /** How a result with that note is known, also one kept before 5.8.100, whose note went on "and the app doesn't reckon with it". */
    const val NO_BASE_START = "the Tiiny reports no memory for the empty NPU"

    /** How old the live status's memory figure may be to stand in for a reading of the test's own. */
    private const val LIVE_FRESH_MS = 5_000L

    /** Runs [block] and reads the NPU's memory every two seconds meanwhile: its result and the highest reading (NaN: none). */
    private fun <T> peakWhile(c: DeviceClient, block: () -> T): Pair<T, Double> {
        val peak = java.util.concurrent.atomic.AtomicReference(Double.NaN)
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val reader = Thread {
            while (!stop.get()) {
                try { Thread.sleep(EVERY_MS) } catch (e: InterruptedException) { break }
                npuMem(c)?.first?.let { u -> if (peak.get().isNaN() || u > peak.get()) peak.set(u) }
            }
        }.apply { isDaemon = true; start() }
        val out = try {
            block()
        } finally {
            stop.set(true)
            reader.interrupt()
            runCatching { reader.join(5_000) }
        }
        return out to peak.get()
    }

    /** One model measured on the phone. Everything else is unloaded first; the caller loads back what was there. */
    fun measure(c: DeviceClient, m: ModelInfo, stopped: () -> Boolean, step: (String) -> Unit): MemRecord {
        val began = System.currentTimeMillis()
        for (id in Tools.runningIds(c, log = false)) {
            step("unloading ${id.substringAfterLast('/')}")
            Tools.stop(c, id)
        }
        Thread.sleep(SETTLE_MS)
        step("reading the NPU's memory")
        // The empty NPU: read if the Tiiny says it (asked once, nothing waited for); else the start counts as nothing.
        val empty = npuMemWhy(c, live = false, quiet = true).first
        step("loading")
        val loadAt = System.currentTimeMillis()
        Tools.makeRoom(c, m.id, Progress({ _, _ -> }, stopped))
        if (m.id !in Tools.runningIds(c, log = false)) throw MediaException("it didn't load")
        val loadS = (System.currentTimeMillis() - loadAt) / 1000.0
        Thread.sleep(SETTLE_MS)
        step("reading the NPU's memory")
        val (first, total) = reading(c, stopped)
        // Read on until the figure stands (5.8.92): 3 s after Qwen-Image-2.1 had loaded the Tiiny said 0.0 GB, and
        // 7.4 GB some seconds later (22 Dec 2026, 13:36).
        val loaded = steadyOf(first) { if (stopped()) null else { Thread.sleep(SETTLE_MS); npuMemWhy(c).first?.first } }
        val base = empty?.first ?: 0.0
        val work = doubleArrayOf(Double.NaN, Double.NaN)
        val secs = doubleArrayOf(Double.NaN, Double.NaN)
        var after = Double.NaN
        var note = loadedOnly(m)?.let { "loaded only: $it" }.orEmpty()
        val req = request(m)
        if (req != null) {
            for (i in 0..1) {
                if (stopped()) throw MediaException("stopped")
                step(if (i == 0) "its first request" else "its second request")
                val asked = System.currentTimeMillis()
                val (r, peak) = peakWhile(c) { c.request("POST", req.path, req.body, req.timeout, log = false) }
                // The second one refused after the first went through (5.8.112: it read "loaded only" then too).
                if (!r.ok) { note = if (i == 0) "its request was refused (${r.error().take(120)}): loaded only" else "its second request was refused (${r.error().take(120)}): measured with one"; break }
                secs[i] = (System.currentTimeMillis() - asked) / 1000.0
                work[i] = listOf(peak, npuMem(c)?.first ?: Double.NaN).filter { !it.isNaN() }.maxOrNull() ?: Double.NaN
            }
            Thread.sleep(SETTLE_MS)
            after = npuMem(c)?.first ?: Double.NaN
        }
        return MemRecord(
            System.currentTimeMillis(), m.id, m.name, StateLine.tiinyOs.orEmpty(), "phone", total, base, loaded, work[0], work[1], after,
            loadS, secs[0], secs[1], (System.currentTimeMillis() - began) / 1000.0, m.npuUsage ?: Double.NaN,
            listOf(note, if (empty == null) NO_BASE else "").filter { it.isNotBlank() }.joinToString("; "),
        )
    }

    /** What the NAS agent needs (agent 2.9.31): each model with the request the app would send itself. */
    fun spec(models: List<ModelInfo>): JSONObject = JSONObject().put("models", JSONArray(models.map { m ->
        JSONObject().put("id", m.id).put("name", m.name).apply { request(m)?.let { put("request", it.json()) } }
    }))

    /** The NAS agent's readings into records. [models]: the models as the phone knows them, for the registered share. */
    fun fromNas(res: JSONObject, at: Long, models: List<ModelInfo>): List<MemRecord> {
        val a = res.optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("error").isBlank() && !it.optDouble("base").isNaN() }.map { o ->
            val m = models.firstOrNull { it.id == o.optString("id") }
            val refused = o.optString("refused")
            MemRecord(
                at, o.optString("id"), o.optString("name"), OsSeen.of(res, at), "nas", o.optDouble("total"), o.optDouble("base"),
                o.optDouble("loaded"), o.optDouble("work"), o.optDouble("work2"), o.optDouble("after"), o.optDouble("load_s"),
                o.optDouble("work_s"), o.optDouble("work2_s"), o.optDouble("took"), m?.npuUsage ?: Double.NaN,
                listOf(when {
                    refused.isNotBlank() -> "its request was refused (${refused.take(120)}): loaded only"
                    !o.has("after") -> m?.let { loadedOnly(it)?.let { w -> "loaded only: $w" } } ?: "loaded only"
                    else -> ""
                }, if (o.optBoolean("no_base")) NO_BASE else "").filter { it.isNotBlank() }.joinToString("; "),
            )
        }
    }

    /** The models the agent couldn't measure, in words; blank: none. */
    fun failedOnNas(res: JSONObject): String {
        val a = res.optJSONArray("results") ?: return ""
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("error").isNotBlank() }
            .joinToString("; ") { "${it.optString("name")}: ${it.optString("error")}" }
    }

    fun summary(list: List<MemRecord>): String = if (list.isEmpty()) "Memory test: no model was measured." else
        "Memory test of ${count(list.size, "model")}:\n" + list.joinToString("\n") { it.line() }
}

/** One model's readings, all in MB of the NPU's memory (NaN: not read). [registered]: the share it registers, percent. */
data class MemRecord(
    val at: Long, val id: String, val name: String, val os: String, val by: String,
    val totalMb: Double, val baseMb: Double, val loadedMb: Double, val workMb: Double, val work2Mb: Double, val afterMb: Double,
    val loadS: Double, val workS: Double, val work2S: Double, val took: Double, val registered: Double, val note: String = "",
) {
    /** The highest reading with the model there. */
    val peakMb: Double get() = listOf(loadedMb, workMb, work2Mb, afterMb).filter { !it.isNaN() }.maxOrNull() ?: Double.NaN

    /** What it took at most, over the empty NPU: percent of the NPU's memory (NaN: not read). */
    val realPct: Double get() = if (peakMb.isNaN() || totalMb <= 0) Double.NaN else ((peakMb - baseMb) * 100 / totalMb).coerceAtLeast(0.0)

    /** What loading alone took, percent. */
    val loadPct: Double get() = if (loadedMb.isNaN() || totalMb <= 0) Double.NaN else ((loadedMb - baseMb) * 100 / totalMb).coerceAtLeast(0.0)

    /** Was it at work for the readings (its request went through at least once)? */
    val worked: Boolean get() = !workMb.isNaN()

    /** Measured without the empty NPU's reading: reckoned with when the model was at work ([MemoryTest.counts]). */
    val noBase: Boolean get() = MemoryTest.NO_BASE_START in note

    /** [mb] over the empty NPU, as "12.7 GB"; "—" when not read. */
    fun gb(mb: Double): String = if (mb.isNaN()) "—" else String.format(Locale.ROOT, "%.1f GB", ((mb - baseMb) / 1024).coerceAtLeast(0.0))

    /**
     * 5.8.151: a model measured loaded only gets no "at most" (29 Dec 2026: a video model read "0% of the NPU's memory
     * at most (0.0 GB)", which says the opposite of what is known: it takes its memory only while it makes a video).
     */
    fun line(): String = "$name: " + (if (!worked && !loadedMb.isNaN()) "${gb(loadedMb)} of the NPU's memory after loading, not measured at work" +
        (if (loadedMb - baseMb < IDLE_MB) ": such a model takes its memory only while it works" else "")
    else (if (realPct.isNaN()) "not read" else "${Math.round(realPct)}% of the NPU's memory at most (${gb(peakMb)})") +
        ", ${gb(loadedMb)} after loading" + (if (worked) ", ${gb(listOf(workMb, work2Mb).filter { !it.isNaN() }.maxOrNull() ?: Double.NaN)} at work" else "")) +
        (if (registered.isNaN()) "" else "; it registers ${Math.round(registered)}%") + (if (note.isBlank()) "" else " ($note)")

    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("name", name).put("os", os).put("by", by).put("note", note)
        .putNum("total", totalMb).putNum("base", baseMb).putNum("loaded", loadedMb).putNum("work", workMb).putNum("work2", work2Mb)
        .putNum("after", afterMb).putNum("load_s", loadS).putNum("work_s", workS).putNum("work2_s", work2S).putNum("took", took)
        .putNum("registered", registered)

    companion object {
        /** Under this much after loading (MB over the empty NPU), the model has taken next to nothing yet. */
        const val IDLE_MB = 300.0

        fun from(o: JSONObject) = MemRecord(
            o.optLong("at"), o.optString("id"), o.optString("name"), o.optString("os"), o.optString("by", "phone").ifBlank { "phone" },
            o.optDouble("total"), o.optDouble("base"), o.optDouble("loaded"), o.optDouble("work"), o.optDouble("work2"), o.optDouble("after"),
            o.optDouble("load_s"), o.optDouble("work_s"), o.optDouble("work2_s"), o.optDouble("took"), o.optDouble("registered"), o.optString("note"),
        )
    }
}

/** The memory test of [models] on the phone, one after the other. */
fun Tests.memoryBatch(models: List<ModelInfo>) {
    if (models.isEmpty() || _memory.value?.startsWith("Testing") == true) return
    if (!deviceBusy.compareAndSet(false, true)) { note("The Tiiny is busy with a job: run the test when it's done."); return }
    NpuGate.testing = true
    memoryStop = false
    _memory.value = "Testing…"
    Background.set(app, "memory", "Memory test · " + count(models.size, "model"))
    scope.launch {
        try {
            _memory.value = withContext(Dispatchers.IO) {
                val c = client().also { memoryClient = it }
                val before = Tools.runningIds(c)
                val done = ArrayList<MemRecord>()
                val missed = ArrayList<String>()
                try {
                    for ((i, m) in models.withIndex()) {
                        if (memoryStop) break
                        val at = if (models.size > 1) "model ${i + 1} of ${models.size}, " else ""
                        try {
                            val r = Work.labelled("Memory test: ${m.name}") {
                                MemoryTest.measure(c, m, { memoryStop }) { _memory.value = "Testing: $at${m.name}: $it…" }
                            }
                            if (!memoryStop) done += r
                        } catch (e: Exception) {
                            if (!memoryStop) { missed += m.name; ApiLog.add("Memory test, ${m.name}: ${e.message}", "Test", isProblem = true) }
                        } finally {
                            runCatching { Tools.stop(c, m.id) }
                        }
                    }
                } finally {
                    // What was loaded before comes back (best effort): the test unloaded everything.
                    runCatching { Tools.loadBack(c, before.toList(), "Memory test") }
                }
                keepMem(done)
                for (r in done) ApiLog.add("Memory test, ${r.line()}", "Test", isProblem = false)
                (if (memoryStop) "Memory test: stopped by you. Kept: the ${count(done.size, "model")} already through.\n" else "") +
                    (if (missed.isNotEmpty()) "Not measured (see the log): ${missed.joinToString(", ")}.\n" else "") + MemoryTest.summary(done)
            }
        } catch (e: Exception) {
            _memory.value = "Memory test failed: ${e.message}"
            ApiLog.add("Memory test failed: ${e.message}", "Test", isProblem = true)
        } finally {
            memoryStop = false
            memoryClient = null
            NpuGate.testing = false
            deviceBusy.set(false)
            Background.set(app, "memory", null)
        }
    }
}

/** ■ Stop: the phone's test breaks off its request and ends; one followed on the NAS is stopped there. */
fun Tests.stopMemoryTest() {
    memoryStop = true
    stopOnNas(now = true)
    ApiLog.add("Memory test: stopped by you", "Test")
    memoryClient?.abortAll()
}

/** The models chosen for the memory test (ids). */
fun Tests.memorySet(): List<String> = prefs.getString("set_memory.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setMemorySet(ids: List<String>) = prefs.edit().putString("set_memory.models", ids.joinToString("\n")).apply()

@Composable
internal fun MemorySection(s: UiState, st: StudioViewModel) {
    val ctx = LocalContext.current
    val t = st.tests
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("memory", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    val running by t.memory.collectAsState()
    val history by t.memHistory.collectAsState()
    val testing = running?.startsWith("Testing") == true
    val candidates = s.models.sortedBy { it.name.lowercase() }
    val osNow = StateLine.tiinyOs.orEmpty()
    // Measured on the TiinyOS there now: a model's ✓ in the list.
    val tested = remember(history, osNow) { history.filter { it.os == osNow }.map { it.id }.toSet() }
    Explain("What a model really takes of the NPU's memory: each ticked model in turn, alone on the NPU, read empty, loaded, at work and " +
        "after. The Tiiny goes by the share a model registered at install; some take more once they work. What is found is " +
        "reckoned with from then on and shown on the model's card.")
    var picked by remember(candidates.map { it.id }) { mutableStateOf(t.memorySet().filter { id -> candidates.any { it.id == id } }) }
    val chosen = candidates.filter { it.id in picked }
    RunsOnChoice("memory", "Memory test", nasReady)
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, enabled = !testing || nas,
            modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models are measured")) {
            Text("Models: ${chosen.size} of ${candidates.size}  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuTop("Models to measure") { open = false }
            if (candidates.isEmpty()) DropdownMenuItem(text = { Text("No model is on the Tiiny") }, onClick = { open = false })
            // The list stays open after each of these, as in the other tests.
            DropdownMenuItem(text = { Text("All but video, 3D and music") }, onClick = {
                picked = candidates.filter { !MemoryTest.offByDefault(it) }.map { it.id }; t.setMemorySet(picked)
            })
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { picked = emptyList(); t.setMemorySet(picked) })
            DropdownMenuItem(text = { Text("Not measured on this TiinyOS yet") }, onClick = {
                picked = candidates.filter { it.id !in tested && !MemoryTest.offByDefault(it) }.map { it.id }; t.setMemorySet(picked)
            })
            for (m in candidates) {
                val on = m.id in picked
                WideMenuItem(
                    text = { MarkedModel(m.id in tested, on, (if (m.running) "● " else "") + m.name, marks = if (MemoryTest.loadedOnly(m) != null) "\u00A0· loaded only" else "") },
                    onClick = { picked = if (on) picked - m.id else picked + m.id; t.setMemorySet(picked) },
                )
            }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                MarksKey("✓" to "measured on this TiinyOS", "?" to "not yet", "☑" to "chosen", "●" to "loaded", "loaded only" to "no request can be sent for its kind")
            }
        }
    }
    StaleNote(s, t, "memory")
    Text(
        if (chosen.isEmpty()) "Pick the models to measure. Everything is unloaded for it; your models are loaded back at the end."
        else (if (nas) "On the NAS: " else "") + "Everything is unloaded for it; your models are loaded back at the end. " +
            TestTime.models(ctx, "memory", chosen.map { it.id }).said() + ".",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var stats by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    StartRow(start = {
        if (testing) StopAsking(
            "the memory test",
            "Models already through stay in 📊 Statistics; the one it is on isn't kept. Models loaded before are loaded back.",
            onStop = { t.stopMemoryTest() },
            text = "Stop the memory test",
        ) else OutlinedButton(
            onClick = { if (nas) t.memoryOnNas(chosen, night = false) else t.phoneStart("The memory test") { t.memoryBatch(chosen) } },
            enabled = chosen.isNotEmpty() && (nas || s.device == DeviceState.ONLINE),
            modifier = Modifier.whyOff(off((!nas && s.device != DeviceState.ONLINE) to WhyOff.TIINY, chosen.isEmpty() to "Pick models first."))
                .hint("Loads each model alone and reads the NPU's memory: empty, loaded, at work, after"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ "Memory test: " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊", note = "All memory results so far, by model") }
        // 🌙 Tonight beside them (5.8.114: it stood on a line of its own under the row). A to Z, the ⓘ last.
        TonightButton(onClick = { t.memoryOnNas(chosen, night = true) }, enabled = chosen.isNotEmpty(), whyNot = "Pick models first.")
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the memory test does")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the memory test does", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
    running?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "memory"); QueueLink() }
        if (Regex("(?i)failed|couldn't|can't|error").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    if (stats) MemStatsDialog(st) { stats = false }
    if (info) MemInfo { info = false }
}

/** 📊 Memory statistics: each model's newest reading per TiinyOS service version. */
@Composable
internal fun MemStatsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.memHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val ids = st.tests.knownIds()
    val all = all0.filter { !installedOnly.value || it.id in ids || on(it.name) }
    val rows = all.groupBy { it.id to it.os }.values.map { l -> l.maxBy { it.at } }.sortedWith(compareBy<MemRecord> { it.name.lowercase() }.thenByDescending { it.at })
    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
    fun pct(v: Double) = if (v.isNaN()) "—" else "${Math.round(v)}%"
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Memory statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (all.isEmpty()) Text("No memory test yet: pick models above and tap Memory test.", style = MaterialTheme.typography.bodyMedium)
                else StatsTable(
                    "By model and TiinyOS service version", rows,
                    listOf(
                        StatCol<MemRecord>("Model", { it.name }, cap = NAME_CAP),
                        StatCol("Registers", { pct(it.registered) }, { it.registered.takeIf { v -> !v.isNaN() } }, higherBetter = false),
                        StatCol("Really", { pct(it.realPct) }, { it.realPct.takeIf { v -> !v.isNaN() } }, higherBetter = false, counts = { it.worked }),
                        StatCol("Loaded", { it.gb(it.loadedMb) }),
                        StatCol("At work", { it.gb(it.workMb) }),
                        StatCol("At work, 2nd", { it.gb(it.work2Mb) }),
                        StatCol("After", { it.gb(it.afterMb) }),
                        StatCol("Loading", { TestTime.took(it.loadS) }, { it.loadS.takeIf { v -> !v.isNaN() } }, higherBetter = false),
                        StatCol("Took", { TestTime.took(it.took) }),
                        StatCol("Service", { it.os.ifBlank { "?" } }),
                        StatCol("When", { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                        StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
                        StatCol("Note", { it.note.ifBlank { "—" } }),
                    ),
                    listOf(
                        StatSort("Model", compareBy<MemRecord> { it.name.lowercase() }.thenByDescending { it.at }),
                        StatSort("Newest", compareByDescending<MemRecord> { it.at }),
                    ),
                )
                MarksKey("🏆" to "the best of a column (Really: of the models measured at work)", "—" to "not read", "?" to "TiinyOS service version not known")
                Explain("One row per model and TiinyOS service version. Registers: the share the Tiiny goes by when it checks whether a " +
                    "model fits. Really: the most the model took of the NPU's memory, alone on the NPU. Loaded, At work, After: " +
                    "the memory over the empty NPU after loading, while its request ran (the highest reading), and afterwards. " +
                    "Where Really is more than Registers, the app reckons with Really.")
            }
        },
        confirmButton = {
            StatsActions("Memory statistics", { rows.joinToString("\n") { it.line() } }, all.isNotEmpty(), { st.tests.clearMemHistory() })
        },
    )
}

/** ⓘ What the memory test does. */
@Composable
internal fun MemInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("What the memory test does") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("Why", style = MaterialTheme.typography.titleSmall)
                Text("Each model registers a share of the NPU when it is installed, and the Tiiny checks by that share whether a model " +
                    "fits. Some models take more than they register once they work. Then the NPU overfills though the shares add " +
                    "up to less than 100%: an image fails, or a load is accepted and dropped.", style = MaterialTheme.typography.bodyMedium)
                Text("What happens to each model", style = MaterialTheme.typography.titleSmall)
                Text("1. Every model is unloaded. The Tiiny reports no memory for an empty NPU, so the start counts as nothing: " +
                    "the figure is everything on the NPU with only this model loaded. The app reckons with it when the model was at work; " +
                    "a model that was only loaded keeps its registered share.\n2. The model is loaded and the memory is read.\n" +
                    "3. It gets its smallest request, twice: a word for a chat model, one small image for an image model. The " +
                    "memory is read every two seconds meanwhile; the highest reading counts.\n4. The memory is read once more, " +
                    "and the model is unloaded.", style = MaterialTheme.typography.bodyMedium)
                Text("At the end the models loaded before are loaded back.", style = MaterialTheme.typography.bodyMedium)
                Text("Loaded only", style = MaterialTheme.typography.titleSmall)
                Text("Transcription takes a sound file, and a song, a video or a 3D model takes minutes at its smallest. Those models " +
                    "are measured loaded only, and so is a model whose request the Tiiny refuses. Video, 3D and music models are " +
                    "left out unless you tick them one by one.", style = MaterialTheme.typography.bodyMedium)
                Text("What the app does with it", style = MaterialTheme.typography.titleSmall)
                Text("Where a model took clearly more than it registers, the app reckons with what it took: when it makes room, and in " +
                    "the NPU's total. The model's card shows the figure. Ordinary use adds to it: while a model alone is at work, " +
                    "the app notes how far the memory rises.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {},
    )
}
