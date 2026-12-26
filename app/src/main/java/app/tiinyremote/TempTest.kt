package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Temperature test (5.8.27): what a looser temperature for thinking and a tighter one for the answer cost and
 * bring on this Tiiny. A request carries one temperature, so the real split takes two requests: think, stop at the
 * end of the thinking, then write the answer. The test asks one small sum three ways, once after a short and once
 * after a long conversation, and (5.8.101) a longer task with several steps the same three ways, and times them:
 *  - one request, as today (the thinking temperature throughout);
 *  - split, continued: the second request starts the answer with the thinking already in it (needs the Tiiny to
 *    continue a started answer);
 *  - split, handed over: the second request gets the thinking as text and doesn't think again (works anywhere).
 * It says whether the Tiiny stops at the end of the thinking when asked, whether it continues a started answer, how
 * much of the conversation it reuses instead of reading again, and what the split adds in seconds.
 *
 * 5.8.28: up to [MAX_MODELS] models in turn (each loaded for it), on the phone, on the NAS (agent 2.9.9, which sends
 * the measurements back; the report is written here from them, the same way) or tonight; the results kept per
 * model and TiinyOS service version (📊 Statistics).
 */
object TempTest {
    const val MAX_MODELS = 12  // 5.8.31 (9 before)

    const val QUESTION = "Three friends split a bill of 87.60 francs. Anna pays twice as much as Ben, and Cara pays 10 francs " +
        "less than Anna. How much does Ben pay? Give the amount in francs on the last line."

    /** Ben pays 19.52 (5x − 10 = 87.60). */
    fun right(answer: String) = Regex(RIGHT).containsMatchIn(answer)
    const val RIGHT = "19[.,]52"

    /**
     * The longer task (5.8.101): four steps, and an answer that explains them, so the thinking and the answer are
     * both long enough for their temperatures to matter. One sum said little: every model got it right every way.
     */
    const val QUESTION_2 = "A workshop makes chairs and tables. A chair takes 3 hours of work and a table takes 5 hours. Last week the " +
        "workshop worked 61 hours and made 15 pieces in all. A chair sells for 80 francs and a table for 140 francs. The materials cost " +
        "25 francs for a chair and 45 francs for a table, and each hour of work costs the workshop 15 francs. What was last week's " +
        "profit in francs? Explain each step briefly, then give the amount on the last line."

    /**
     * 230: 7 chairs and 8 tables (c + t = 15, 3c + 5t = 61); sold for 560 + 1,120 = 1,680; materials 175 + 360 = 535;
     * work 61 × 15 = 915; 1,680 − 535 − 915 = 230. None of the steps' own figures holds "230".
     */
    const val RIGHT_2 = "(?<![\\d.,'’])230(?![\\d'’]|[.,]\\d)"
    fun right2(answer: String) = Regex(RIGHT_2).containsMatchIn(answer)

    /** About 20,000 characters of harmless notes before the question: what a long chat costs to read again. */
    fun filler(): String = (1..260).joinToString(" ") { "Note $it: the delivery for stand $it comes on day ${it % 28 + 1} with ${it * 3 % 17 + 2} crates." }

    const val SHORT = "Short question"
    const val LONG = "Long conversation (about 20,000 characters before the question)"
    const val HARD = "Longer task (several steps)"

    /** What is asked: a name, whether the long conversation comes first, the question, and its right answer (a pattern). */
    class Task(val name: String, val long: Boolean, val question: String, val right: String)

    val TASKS = listOf(Task(SHORT, false, QUESTION, RIGHT), Task(LONG, true, QUESTION, RIGHT), Task(HARD, false, QUESTION_2, RIGHT_2))
    const val HANDOVER_HEAD = "\n\nYour reasoning so far:\n"
    const val HANDOVER_TAIL = "\n\nGive the final answer now."

    /** One request: its time, whether the sum came out right, why it failed ("wrote on": didn't stop where asked). */
    class Run(
        val seconds: Double, val right: Boolean, val why: String? = null, val reasoning: String = "", val prompt: Int = 0, val cached: Int = 0,
        val thought: Boolean = false, val reasoned: Boolean = reasoning.isNotBlank(),
    ) {
        companion object {
            fun from(o: JSONObject?): Run? = o?.let {
                Run(it.optDouble("secs", 0.0), it.optBoolean("right"), it.optString("why").ifBlank { null }, prompt = it.optInt("prompt"),
                    cached = it.optInt("cached"), thought = it.optBoolean("thought"), reasoned = it.optBoolean("reasoned"))
            }
        }
    }

    /** One of the two conversations: the four requests, as far as it got (null: not asked, stopped before). */
    class Phase(val name: String, val one: Run?, val a: Run? = null, val b: Run? = null, val h: Run? = null)

    /** One request, timed by the clock. [stopAtThink]: asked to end where the thinking ends; cut here if it writes on. */
    private fun ask(c: DeviceClient, model: String, mode: String, messages: JSONArray, temp: Double, think: Boolean, stopped: () -> Boolean, stopAtThink: Boolean = false, ok: String = RIGHT, more: (JSONObject) -> Unit = {}): Run {
        val body = JSONObject().put("model", model).put("messages", messages).put("stream", true).put("max_tokens", 6000)
        Tools.thinking(body, mode, think)
        Tools.sampling(body, model, think)
        body.put("temperature", temp)
        if (stopAtThink) body.put("stop", JSONArray().put("</think>"))
        more(body)
        var wrote = false
        val t0 = System.nanoTime()
        return try {
            val d = c.streamChat(body, { text, _ -> if (text.isNotBlank()) wrote = true }, { stopped() || (stopAtThink && wrote) })
            Run((System.nanoTime() - t0) / 1e9, Regex(ok).containsMatchIn(d.content), reasoning = d.reasoning, prompt = d.promptTokens, cached = d.cachedTokens,
                thought = d.reasoning.length > 200, why = if (stopAtThink && wrote) "wrote on" else null)
        } catch (e: Exception) {
            Run((System.nanoTime() - t0) / 1e9, false, why = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun user(text: String) = JSONObject().put("role", "user").put("content", text)

    /** One plain request for the reuse check (ReuseTest, 5.8.89): no thinking, temperature 0, a short answer. */
    internal fun plain(c: DeviceClient, model: ModelInfo, text: String, stopped: () -> Boolean): Run =
        ask(c, model.id, Tools.thinkingMode(c, model.id), JSONArray().put(user(text)), 0.0, think = false, stopped = stopped) { it.put("max_tokens", 200) }

    private fun secs(v: Double) = "${Math.round(v)} s"

    /** The requests for [model] (it must be loaded), as far as [stopped] lets them go. Runs on a background thread. */
    fun measure(c: DeviceClient, model: ModelInfo, think: Double, answer: Double, stopped: () -> Boolean, step: (String) -> Unit): List<Phase> {
        val mode = Tools.thinkingMode(c, model.id)
        val out = ArrayList<Phase>()
        for (task in TASKS) {
            if (stopped()) break
            val name = task.name
            val ok = task.right
            val q = (if (task.long) filler() + "\n\n" else "") + task.question
            step("$name: one request…")
            val one = ask(c, model.id, mode, JSONArray().put(user(q)), think, think = true, stopped = stopped, ok = ok)
            if (stopped()) break
            if (one.why != null) { out += Phase(name, one); continue }
            step("$name: thinking alone…")
            val a = ask(c, model.id, mode, JSONArray().put(user(q)), think, think = true, stopped = stopped, stopAtThink = true, ok = ok)
            if (stopped()) { out += Phase(name, one); break } // a request cut by Stop says nothing
            if ((a.why != null && a.why != "wrote on") || !a.reasoned) { out += Phase(name, one, a); continue }
            step("$name: the answer, continued…")
            val b = ask(c, model.id, mode, JSONArray().put(user(q)).put(JSONObject().put("role", "assistant").put("content", "<think>\n${a.reasoning.trim()}\n</think>\n\n")),
                answer, think = true, stopped = stopped, ok = ok) { it.put("continue_final_message", true).put("add_generation_prompt", false) }
            if (stopped()) { out += Phase(name, one, a); break }
            step("$name: the answer, handed over…")
            val h = ask(c, model.id, mode, JSONArray().put(user(q + HANDOVER_HEAD + a.reasoning.trim() + HANDOVER_TAIL)), answer, think = false, stopped = stopped, ok = ok)
            if (stopped()) { out += Phase(name, one, a, b); break }
            out += Phase(name, one, a, b, h)
        }
        return out
    }

    /** The report and the record from what was measured (on the phone or by the NAS agent). */
    fun build(id: String, name: String, think: Double, answer: Double, phases: List<Phase>, stopped: Boolean, by: String = "phone", at: Long = System.currentTimeMillis()): TempRecord {
        val lines = ArrayList<String>()
        lines += "Temperature test · $name · thinking ${Sampling.num(think)} · answer ${Sampling.num(answer)}"
        var stops: Boolean? = null
        var continues: Boolean? = null
        var whyNot = ""
        var reuse = ""
        var cached = -1
        var prompt = -1
        val extra = HashMap<String, Double>()
        val alone = HashMap<String, Double>()
        // How many of the conversations each way got right (5.8.101), over those asked all three ways.
        var asked3 = 0
        val rights = IntArray(3)
        for (p in phases) {
            val one = p.one ?: continue
            if (one.why != null) { lines += "${p.name}: the request failed (${one.why})."; continue }
            alone[p.name] = one.seconds
            val a = p.a ?: continue
            if (a.why != null && a.why != "wrote on") { lines += "${p.name}: the thinking request failed (${a.why})."; continue }
            if (!a.reasoned) { lines += "${p.name}: one request ${secs(one.seconds)} (${if (one.right) "right" else "wrong"}); the model didn't think, so there's nothing to split."; continue }
            stops = (stops ?: true) && a.why == null
            val b = p.b ?: continue
            // Continued for real: it answered, and without thinking it all through again.
            val took = b.why == null && !b.thought
            continues = (continues ?: true) && took
            if (!took && whyNot.isEmpty()) whyNot = b.why ?: "it started thinking again"
            // The long conversation's figure, where reading again costs time (5.8.104); another task's only when there
            // is none. Since 5.8.101 the last task's stood here, a short one: "0 of 600" beside 99% in the long one.
            if (b.prompt > 0 && (p.name == LONG || prompt < 0)) {
                reuse = "${b.cached} of ${b.prompt} prompt tokens reused in the second request" + if (p.name == LONG) " of the long conversation" else ""
                cached = b.cached; prompt = b.prompt
            }
            val h = p.h ?: continue
            fun part(what: String, r: Run, total: Double) = if (r.why != null && r.why != "wrote on") "$what: failed (${r.why})"
                else "$what ${secs(total)} (${if (total >= one.seconds) "+" else "−"}${secs(Math.abs(total - one.seconds))}, ${if (r.right) "right" else "wrong"})"
            lines += "${p.name}: one request ${secs(one.seconds)} (${if (one.right) "right" else "wrong"}) · " +
                part("split, continued", b, a.seconds + b.seconds) + " · " + part("split, handed over", h, a.seconds + h.seconds)
            if (took) extra[p.name] = a.seconds + b.seconds - one.seconds
            asked3++
            if (one.right) rights[0]++
            if (b.right && b.why == null) rights[1]++
            if (h.right && (h.why == null || h.why == "wrote on")) rights[2]++
        }
        if (asked3 > 1) lines += "Right answers: one request ${rights[0]} of $asked3 · split, continued ${rights[1]} of $asked3 · split, handed over ${rights[2]} of $asked3."
        if (stopped) lines += "Stopped before the end."
        stops?.let { lines += "Stops at the end of the thinking when asked: " + if (it) "yes" else "no (it wrote on, and was cut off here; the Tiiny may finish that answer by itself first)" }
        continues?.let { lines += "Continues a started answer: " + if (it) "yes" else "no ($whyNot)" }
        if (reuse.isNotEmpty()) lines += "Reading again: $reuse."
        // Every task asked, and in none did the model think when asked to think alone (5.8.114): a result, not a test cut short.
        val noThink = phases.isNotEmpty() && phases.all { p -> p.one?.why == null && p.a != null && (p.a.why == null || p.a.why == "wrote on") && !p.a.reasoned }
        val verdict = when {
            stopped -> "stopped"
            noThink -> "nothink"
            continues == true && stops == true -> "works"
            continues == false || stops == false -> "no"
            else -> "none"
        }
        lines += when (verdict) {
            "stopped" -> "No verdict: the test was stopped."
            "works" -> "The split works on this Tiiny" + (extra.values.maxOrNull()?.let { "; it added at most ${secs(maxOf(0.0, it))} here" } ?: "") +
                ". A few sums say little about quality: the times and the two yes are what counts."
            "no" -> "The real split isn't possible on this Tiiny as it is; \"handed over\" works anywhere, at the times above."
            "nothink" -> "The model didn't think in this test, so there was nothing to split. A model may think in one run and not in the next: after three such runs it isn't asked again until the TiinyOS changes."
            else -> "No verdict: the test didn't get far enough."
        }
        return TempRecord(at, id, name, StateLine.tiinyOs.orEmpty(), think, answer, verdict, stops, continues,
            alone[SHORT] ?: Double.NaN, extra[SHORT] ?: Double.NaN, alone[LONG] ?: Double.NaN, extra[LONG] ?: Double.NaN, cached, prompt, lines.joinToString("\n"), by,
            oneHard = alone[HARD] ?: Double.NaN, addHard = extra[HARD] ?: Double.NaN,
            rights = if (asked3 > 0) "${rights[0]}/${rights[1]}/${rights[2]} of $asked3" else "")
    }

    /** What the NAS agent needs to ask exactly as the app does (agent 2.9.9). */
    fun spec(models: List<ModelInfo>): JSONObject = JSONObject()
        .put("models", JSONArray(models.map { m ->
            val own = Sampling.own(m.id) ?: Sampling.LONG
            JSONObject().put("id", m.id).put("name", m.name).put("think", own.think).put("answer", own.answer)
        }))
        .put("question", QUESTION).put("right", RIGHT).put("filler", filler())
        .put("phases", JSONArray(listOf(SHORT, LONG))).put("handover_head", HANDOVER_HEAD).put("handover_tail", HANDOVER_TAIL)
        // Agent 2.9.40 asks these, the longer task among them; an older one asks the two conversations above.
        .put("tasks", JSONArray(TASKS.map { JSONObject().put("name", it.name).put("long", it.long).put("question", it.question).put("right", it.right) }))

    /** The NAS agent's measurements into records. */
    fun fromNas(res: JSONObject, at: Long): List<TempRecord> {
        val a = res.optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            val ph = o.optJSONArray("phases") ?: JSONArray()
            val phases = (0 until ph.length()).mapNotNull { ph.optJSONObject(it) }.map { p ->
                Phase(p.optString("name"), Run.from(p.optJSONObject("one")), Run.from(p.optJSONObject("a")), Run.from(p.optJSONObject("b")), Run.from(p.optJSONObject("h")))
            }
            val failed = o.optString("error")
            build(o.optString("id"), o.optString("name"), o.optDouble("think"), o.optDouble("answer"), phases, o.optBoolean("stopped"), "nas", at).copy(took = o.optDouble("took"), os = OsSeen.of(res, at)).let { r ->
                if (failed.isBlank()) r else r.copy(verdict = "none", report = r.report.lineSequence().first() + "\nCouldn't be tested: $failed")
            }
        }
    }

    /** A finished batch in words: one line a model. */
    fun summary(list: List<TempRecord>): String = if (list.isEmpty()) "Temperature test: no model was tested." else
        "Temperature test of ${count(list.size, "model")}:\n" + list.joinToString("\n") { it.line() }

    /** The single report kept until 5.8.27 (one model, no statistics): shown until a new test replaces it. */
    fun legacy(ctx: android.content.Context): Pair<String, Long> = ctx.getSharedPreferences("temp_test", android.content.Context.MODE_PRIVATE)
        .let { (it.getString("report", "") ?: "") to it.getLong("at", 0) }
}

/**
 * One model's temperature test on one TiinyOS service version ([os]; "" unknown): the verdict ("works", "no", "nothink": it
 * didn't think in the test, "none": not far enough, "stopped"), the two yes/no, the seconds one request took and what the split added (short and long
 * conversation; NaN: not measured), the prompt tokens reused, and the full report.
 */
data class TempRecord(
    val at: Long, val id: String, val name: String, val os: String, val think: Double, val answer: Double, val verdict: String,
    val stops: Boolean?, val continues: Boolean?, val oneShort: Double, val addShort: Double, val oneLong: Double, val addLong: Double,
    val cached: Int, val prompt: Int, val report: String, val by: String = "phone",
    /** How long the model's test took, loading included (seconds; NaN before 5.8.88). */
    val took: Double = Double.NaN,
    /** The longer task (5.8.101): one request's seconds and what the split added; NaN: not asked or not measured. */
    val oneHard: Double = Double.NaN, val addHard: Double = Double.NaN,
    /** Right answers one request / continued / handed over, "3/2/3 of 3"; blank: not counted (before 5.8.101). */
    val rights: String = "",
) {
    val works get() = when (verdict) { "works" -> "yes"; "no" -> "no"; "nothink" -> "didn't think"; "stopped" -> "stopped"; else -> "—" }

    /** The test came to a result on its TiinyOS: nothing to test again there. */
    val settled get() = verdict in SETTLED

    fun line() = "$name" + (if (os.isNotBlank()) " (TiinyOS $os)" else "") + ": the split " + when (verdict) {
        "works" -> "works" + listOf("after a short conversation" to addShort, "after a long conversation" to addLong, "on the longer task" to addHard).filter { !it.second.isNaN() }
            .joinToString("") { (k, v) -> ", ${if (v >= 0) "+" else "−"}${Math.round(Math.abs(v))} s $k" } + (if (rights.isBlank()) "" else "; right $rights")
        "no" -> "isn't possible (stops where asked: ${yn(stops)}; continues a started answer: ${yn(continues)})"
        "nothink" -> "has nothing to split: the model didn't think in the test"
        "stopped" -> "wasn't judged: the test was stopped"
        else -> "wasn't judged: the test didn't get far enough"
    }

    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("name", name).put("os", os).put("verdict", verdict).put("cached", cached)
        .put("prompt", prompt).put("report", report).put("by", by).apply {
            putNum("think", think); putNum("answer", answer); putNum("one_short", oneShort); putNum("add_short", addShort)
            putNum("one_long", oneLong); putNum("add_long", addLong); putNum("took", took)
            putNum("one_hard", oneHard); putNum("add_hard", addHard); if (rights.isNotBlank()) put("rights", rights)
            stops?.let { put("stops", it) }; continues?.let { put("continues", it) }
        }

    companion object {
        fun yn(b: Boolean?) = when (b) { true -> "yes"; false -> "no"; null -> "—" }

        val SETTLED = setOf("works", "no", "nothink")

        /** So many runs without thinking settle a model (5.8.115, his word: three; gemma thought in its second run, not in its first). */
        const val NOTHINK_RUNS = 3

        /** Is the model [id] through on [os]? A verdict on the split (works or not), or [NOTHINK_RUNS] runs in which it didn't think. */
        fun through(history: List<TempRecord>, id: String, os: String): Boolean {
            val mine = history.filter { it.id == id && it.os == os }
            return mine.any { it.verdict == "works" || it.verdict == "no" } || mine.count { it.verdict == "nothink" } >= NOTHINK_RUNS
        }

        /** The runs in which [id] didn't think on [os], so far. */
        fun quietRuns(history: List<TempRecord>, id: String, os: String): Int = history.count { it.id == id && it.os == os && it.verdict == "nothink" }

        /**
         * A result kept before 5.8.114 as "none" though every task was asked and the model thought in none: "nothink".
         * Read from its report: a line for each task, all of them "didn't think", none failed.
         */
        fun verdictOf(kept: String, report: String): String {
            if (kept != "none") return kept
            val tasks = report.lineSequence().drop(1).filter { ": one request " in it || ": the request failed" in it || ": the thinking request failed" in it }.toList()
            return if (tasks.isNotEmpty() && tasks.all { "the model didn't think, so there's nothing to split" in it } && "Couldn't be tested" !in report && "Stopped before the end" !in report) "nothink" else kept
        }

        fun from(o: JSONObject) = TempRecord(
            o.optLong("at"), o.optString("id"), o.optString("name"), o.optString("os"), o.optDouble("think"), o.optDouble("answer"),
            verdictOf(o.optString("verdict", "none"), o.optString("report")),
            if (o.has("stops")) o.optBoolean("stops") else null, if (o.has("continues")) o.optBoolean("continues") else null,
            o.optDouble("one_short"), o.optDouble("add_short"), o.optDouble("one_long"), o.optDouble("add_long"),
            o.optInt("cached", -1), o.optInt("prompt", -1), o.optString("report"), o.optString("by", "phone"), o.optDouble("took"),
            o.optDouble("one_hard"), o.optDouble("add_hard"), o.optString("rights"),
        )
    }
}

/** The temperature test of [models] on the phone: each loaded in turn (others make room and come back at the end). */
fun Tests.temperatureBatch(models: List<ModelInfo>) {
    if (models.isEmpty() || _temperature.value?.startsWith("Testing") == true) return
    if (!deviceBusy.compareAndSet(false, true)) { note("The Tiiny is busy with a job: run the test when it's done."); return }
    NpuGate.testing = true
    temperatureStop = false
    _temperature.value = "Testing…"
    Background.set(app, "temperature", "Temperature test · " + count(models.size, "model"))
    scope.launch {
        try {
            _temperature.value = withContext(Dispatchers.IO) {
                val c = client().also { temperatureClient = it }
                val before = Tools.runningIds(c)
                val unloaded = LinkedHashSet<String>()
                val p = Progress({ m, _ -> _temperature.value = "Testing: $m…" }, { temperatureStop })
                val done = ArrayList<TempRecord>()
                val missed = ArrayList<String>()  // models that failed (wouldn't load, say): named in the result too (5.8.31)
                try {
                    for ((i, m) in models.withIndex()) {
                        if (temperatureStop) break
                        val at = if (models.size > 1) "model ${i + 1} of ${models.size}, " else ""
                        val began = System.currentTimeMillis()
                        try {
                            if (m.id !in Tools.runningIds(c, log = false)) {
                                _temperature.value = "Testing: ${at}loading ${m.name}…"
                                unloaded += Tools.makeRoom(c, m.id, p)
                            }
                            val own = Sampling.own(m.id) ?: Sampling.LONG
                            val phases = Work.labelled("Temperature test: ${m.name}") {
                                TempTest.measure(c, m, own.think, own.answer, { temperatureStop }) { _temperature.value = "Testing: $at${m.name}: $it" }
                            }
                            // The model a stop cut off has no verdict: not kept in the statistics (5.8.31, as on the NAS).
                            if (!temperatureStop) {
                                done += TempTest.build(m.id, m.name, own.think, own.answer, phases, false).copy(took = (System.currentTimeMillis() - began) / 1000.0)
                                noteVersions(mapOf("temperature:${m.testKey}" to m.versionLabel))
                            }
                        } catch (e: Exception) {
                            if (!temperatureStop) { missed += m.name; ApiLog.add("Temperature test, ${m.name}: ${e.message}", "Test", isProblem = true) }
                        } finally {
                            if (m.id !in before) runCatching { Tools.stop(c, m.id) }
                        }
                    }
                } finally {
                    // What was loaded before comes back (best effort).
                    runCatching { Tools.loadBack(c, unloaded.filter { it in before }, "Temperature test") }
                }
                keepTemp(done)
                for (r in done) ApiLog.add(r.report, "Test", isProblem = false)
                (if (temperatureStop) "Temperature test: stopped by you. Kept: the ${count(done.size, "model")} already through.\n" else "") +
                    (if (missed.isNotEmpty()) "Not tested (see the log): ${missed.joinToString(", ")}.\n" else "") + TempTest.summary(done)
            }
        } catch (e: Exception) {
            _temperature.value = "Temperature test failed: ${e.message}"
            ApiLog.add("Temperature test failed: ${e.message}", "Test", isProblem = true)
        } finally {
            temperatureStop = false
            temperatureClient = null
            NpuGate.testing = false
            deviceBusy.set(false)
            Background.set(app, "temperature", null)
        }
    }
}

/** ■ Stop: the phone's test breaks off its request and ends; one followed on the NAS is stopped there. */
fun Tests.stopTemperatureTest() {
    temperatureStop = true
    stopOnNas(now = true)
    ApiLog.add("Temperature test: stopped by you", "Test")
    temperatureClient?.abortAll()
}

/** The models chosen for the temperature test (ids). */
fun Tests.temperatureSet(): List<String> = prefs.getString("set_temperature.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setTemperatureSet(ids: List<String>) = prefs.edit().putString("set_temperature.models", ids.joinToString("\n")).apply()

/** Test → Temperature test. */
@Composable
internal fun TempSection(s: UiState, st: StudioViewModel) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val t = st.tests
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("temperature", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    val running by t.temperature.collectAsState()
    val history by t.tempHistory.collectAsState()
    val testing = running?.startsWith("Testing") == true
    val candidates = s.models.filter { it.isChat && it.thinks }.sortedBy { it.name.lowercase() }
    val osNow = StateLine.tiinyOs.orEmpty()
    // Tested on the TiinyOS there now: a model's ✓ in the list.
    val tested = remember(history, osNow) { history.filter { it.os == osNow }.map { it.id }.distinct().filter { TempRecord.through(history, it, osNow) }.toSet() }
    Explain("A looser temperature while a model thinks and a tighter one for its answer helps on long tasks. One request carries " +
        "one temperature; the real split takes two. This asks one small sum three ways, after a short and a long conversation, and a longer task with several steps, " +
        "and says whether your Tiiny can do the split and what it costs in seconds. A few minutes a model; each is loaded for it.")
    StaleNote(s, t, "temperature")
    var picked by remember(candidates.map { it.id }) {
        mutableStateOf(t.temperatureSet().filter { id -> candidates.any { it.id == id } }
            .ifEmpty { candidates.filter { it.running }.take(1).map { it.id } })
    }
    val chosen = candidates.filter { it.id in picked }
    // Who can take a result over (5.8.45; marked "split works", not "gains": it says nothing about speed): the split works for the model on this TiinyOS, and it has no Sampling values
    // of its own yet, so its long tasks still run with the model card's one temperature. [applied] redraws after Apply.
    var applied by remember { mutableStateOf(0) }
    val worksHere = remember(history, osNow) {
        history.filter { it.os == osNow }.groupBy { it.id }.mapValues { (_, l) -> l.filter { it.settled }.maxByOrNull { it.at }?.verdict }
            .filterValues { it == "works" }.keys
    }
    val gains = remember(candidates.map { it.id }, worksHere, applied) { candidates.filter { it.id in worksHere && Sampling.own(it.id) == null }.map { it.id }.toSet() }
    var undo by remember { mutableStateOf<List<String>>(emptyList()) }
    RunsOnChoice("temperature", "Temperature test", nasReady)
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, enabled = !testing || nas,
            modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models take the test (up to ${TempTest.MAX_MODELS})")) {
            Text("Models: ${chosen.size} of ${candidates.size}  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuTop("Models for the test") { open = false }
            if (candidates.isEmpty()) DropdownMenuItem(text = { Text("No chat model that thinks is on the Tiiny") }, onClick = { open = false })
            // The list stays open after each of these (5.8.45), as in the other tests.
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { picked = emptyList(); t.setTemperatureSet(picked) })
            DropdownMenuItem(text = { Text("Not tested on this TiinyOS yet") }, onClick = {
                picked = candidates.filter { it.id !in tested }.take(TempTest.MAX_MODELS).map { it.id }; t.setTemperatureSet(picked)
            })
            DropdownMenuItem(
                text = { Text("Those the split works for (${gains.size})") }, enabled = gains.isNotEmpty(),
                modifier = Modifier.whyOff(off(gains.isEmpty() to "None: no model with a split that works is still without Sampling values of its own.")),
                onClick = { picked = candidates.filter { it.id in gains }.take(TempTest.MAX_MODELS).map { it.id }; t.setTemperatureSet(picked) },
            )
            for (m in candidates) {
                val on = m.id in picked
                val own = Sampling.own(m.id)
                WideMenuItem(
                    text = { MarkedModel(m.id in tested, on, (if (m.running) "● " else "") + m.name, marks = if (own != null) "\u00A0*" else if (m.id in gains) "\u00A0🎛" else "") },
                    onClick = {
                        if (!on && picked.size >= TempTest.MAX_MODELS) WhyOff.say(ctx, "Up to ${TempTest.MAX_MODELS} models at a time.")
                        else { picked = if (on) picked - m.id else picked + m.id; t.setTemperatureSet(picked) }
                    },
                )
            }
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { MarksKey("✓" to "tested on this TiinyOS", "?" to "not yet", "☑" to "chosen", "●" to "loaded", "*" to "has Sampling values of its own", "🎛" to "the split works on this TiinyOS and it has no Sampling values of its own: Apply temperature settings sets them") }
        }
    }
    Text(
        when (chosen.size) {
            0 -> "Pick the models to test. Each is asked with its own Sampling values (Models → ⓘ → Sampling), else the long-task profile."
            1 -> (Sampling.own(chosen[0].id) ?: Sampling.LONG).let { o -> "${chosen[0].name} · thinking ${Sampling.num(o.think)} · answer ${Sampling.num(o.answer)}" +
                if (Sampling.own(chosen[0].id) == null) " (the long-task profile; set your own under Models → ⓘ → Sampling)" else "" }
            else -> "Each with its own Sampling values (Models → ⓘ → Sampling), else the long-task profile."
        } + if (chosen.isEmpty()) "" else " " + TestTime.models(ctx, "temperature", chosen.map { it.id }).said() + ".",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (nas) Explain("On the NAS: each model loads in turn; your models come back at the end. The phone can sleep meanwhile.")
    var stats by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    StartRow(start = {
        if (testing) StopAsking(
            "the temperature test",
            "Models already through stay in 📊 Statistics; the one it is on gets no verdict. Models loaded before are loaded back.",
            onStop = { t.stopTemperatureTest() },
            text = "Stop the temperature test",
        ) else OutlinedButton(
            onClick = { if (nas) t.temperatureOnNas(chosen, night = false) else t.phoneStart("The temperature test") { t.temperatureBatch(chosen) } },
            // On the NAS the phone needn't see the Tiiny (as for the other tests): the agent asks it.
            enabled = chosen.isNotEmpty() && (nas || s.device == DeviceState.ONLINE),
            modifier = Modifier.whyOff(off((!nas && s.device != DeviceState.ONLINE) to WhyOff.TIINY, chosen.isEmpty() to "Pick models first."))
                .hint("Asks a sum three ways, twice, then a longer task, and times them; a few minutes a model"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ "Temperature test: " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊", note = "All temperature results so far, by model and TiinyOS service version") }
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the temperature test does and asks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the temperature test does and asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // Apply temperature settings (5.8.45): the long-task profile for every ticked model marked "split works", at once
    // (before: model by model under Models → ⓘ → Sampling). Models with values of their own are left alone.
    val toSet = chosen.filter { it.id in gains }
    // One row, A to Z (5.8.56): Apply, Tonight, Undo. Tonight stood on a line of its own above.
    androidx.compose.foundation.layout.FlowRow(verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        OutlinedButton(
            onClick = {
                val ids = toSet.map { it.id }
                for (id in ids) Sampling.set(id, Sampling.LONG)
                undo = ids
                applied++
                ApiLog.add("Temperature settings applied to ${toSet.joinToString(", ") { it.name }}: ${Sampling.label(Sampling.LONG)}", "Test")
                scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { NasAgent.push(ctx.applicationContext) } }
            },
            enabled = toSet.isNotEmpty(),
            modifier = Modifier.whyOff(off(toSet.isEmpty() to "Tick models marked \"🎛 split works\" in the list first: they have no Sampling values of their own.")),
        ) { BtnLabel("Apply temperature settings" + if (toSet.isEmpty()) "" else ": " + count(toSet.size, "model"), symbol = "🎛", tag = toSet.size.takeIf { it > 0 }?.toString(), note = "Set thinking ${Sampling.num(Sampling.LONG.think)} and answer ${Sampling.num(Sampling.LONG.answer)} for long tasks on every ticked model marked \"split works\"; Undo follows") }
        TonightButton(onClick = { t.temperatureOnNas(chosen, night = true) }, enabled = chosen.isNotEmpty(), whyNot = "Pick models first.")
        if (undo.isNotEmpty()) TextButton(onClick = {
            for (id in undo) if (Sampling.own(id) == Sampling.LONG) Sampling.set(id, null)
            ApiLog.add("Temperature settings taken back for ${undo.size} model(s): the model card's values again", "Test")
            undo = emptyList()
            applied++
            scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { NasAgent.push(ctx.applicationContext) } }
        }) { BtnLabel("Undo", symbol = "↶", note = "Take the settings just applied back: the model card's values again") }
    }
    Explain("Apply temperature settings: each ticked model marked \"🎛 split works\" gets the long-task profile (thinking ${Sampling.num(Sampling.LONG.think)} · answer ${Sampling.num(Sampling.LONG.answer)}). " +
            "It holds for Automate, Code's Build and jobs on the NAS; chats keep the model card's values. Models with values of their own stay as they are. " +
            "The profile is there to keep long tasks from going round in circles, not to save time: 📊 Statistics shows what the split cost or saved per model. " +
            "One model at a time: Models → ⓘ → Sampling.")
    if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
    running?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "temperature"); QueueLink() }
        if (Regex("(?i)failed|couldn't|can't|error").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    // The newest report in full (each model's is in the log and in 📊 Statistics → Share).
    val newest = history.maxByOrNull { it.at }
    val (oldReport, oldAt) = remember { TempTest.legacy(ctx) }
    val report = newest?.report ?: oldReport
    if (report.isNotBlank() && !testing) {
        val fmt = java.text.SimpleDateFormat(DAY_TIME, SCREEN)
        Text(fmt.format(java.util.Date(newest?.at ?: oldAt)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.text.selection.SelectionContainer { Text(report, style = MaterialTheme.typography.bodySmall) }
        Box {
            TextButton(onClick = { Clip.copy(ctx, StateLine.build(ctx, s) + "\n\n" + report, "Temperature test") }) {
                BtnLabel("Copy as text", symbol = "⧉", note = "Copy the report, with the app's state on top")
            }
        }
    }
    if (stats) TempStatsDialog(st) { stats = false }
    if (info) TempInfo { info = false }
}

/** 📊 Temperature statistics: each model's newest result per TiinyOS service version; "to test again" where the TiinyOS has changed since. */
@Composable
internal fun TempStatsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.tempHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val ids = st.tests.knownIds()
    val all = all0.filter { !installedOnly.value || it.id in ids || on(it.name) }
    val osNow = StateLine.tiinyOs.orEmpty()
    // One row per model and TiinyOS service version: the newest with a verdict, else the newest.
    val rows = all.groupBy { it.id to it.os }.values.map { l -> l.filter { it.settled }.maxByOrNull { it.at } ?: l.maxBy { it.at } }
        .sortedWith(compareBy<TempRecord> { it.name.lowercase() }.thenByDescending { it.at })
    val newestOf = rows.groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.at } }
    fun status(r: TempRecord) = when {
        newestOf[r.id] !== r -> "earlier TiinyOS"
        osNow.isNotBlank() && r.os != osNow -> "to test again"
        !r.settled -> "to test again"
        // "Didn't think" counts after three such runs (5.8.115); until then the model is asked again.
        r.verdict == "nothink" && !TempRecord.through(all, r.id, r.os) -> "to test again (${TempRecord.quietRuns(all, r.id, r.os)} of ${TempRecord.NOTHINK_RUNS})"
        else -> "current"
    }
    fun add(v: Double) = if (v.isNaN()) "—" else (if (v >= 0) "+" else "−") + Math.round(Math.abs(v)) + " s"
    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Temperature statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (all.isEmpty()) Text("No temperature test yet: pick models above and tap Temperature test.", style = MaterialTheme.typography.bodyMedium)
                else StatsTable(
                    "By model and TiinyOS service version", rows,
                    listOf(
                        StatCol<TempRecord>("Model", { it.name }, cap = NAME_CAP),
                        StatCol("Service", { it.os.ifBlank { "?" } }),
                        StatCol("Split works", { it.works }),
                        StatCol("Stops", { TempRecord.yn(it.stops) }),
                        StatCol("Continues", { TempRecord.yn(it.continues) }),
                        StatCol("One request", { if (it.oneShort.isNaN()) "—" else "${Math.round(it.oneShort)} s" }, { it.oneShort }, higherBetter = false),
                        StatCol("Split, short", { add(it.addShort) }, { it.addShort }, higherBetter = false),
                        StatCol("Split, long", { add(it.addLong) }, { it.addLong }, higherBetter = false),
                        StatCol("Longer task", { if (it.oneHard.isNaN()) "—" else "${Math.round(it.oneHard)} s" }, { it.oneHard }, higherBetter = false),
                        StatCol("Split, task", { add(it.addHard) }, { it.addHard }, higherBetter = false),
                        StatCol("Right", { it.rights.ifBlank { "—" } }),
                        StatCol("Reused", { if (it.prompt <= 0) "—" else "${it.cached}/${it.prompt}" }),
                        StatCol("Temperatures", { "${Sampling.num(it.think)} / ${Sampling.num(it.answer)}" }),
                        StatCol("Took", { TestTime.took(it.took) }),
                        StatCol("Status", { status(it) }),
                        StatCol("When", { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                        StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
                    ),
                    listOf(
                        StatSort("Model", compareBy<TempRecord> { it.name.lowercase() }.thenByDescending { it.at }),
                        StatSort("Newest", compareByDescending<TempRecord> { it.at }),
                    ),
                )
                MarksKey(
                    "🏆" to "the best of a column", "—" to "not measured", "+" to "slower than one request", "−" to "faster than one request",
                    "?" to "TiinyOS service version not known",
                )
                Explain("One row per model and TiinyOS service version. Split works: the Tiiny stops at the end of the thinking when asked " +
                        "(Stops) and goes on from a started answer without thinking again (Continues). One request: the short " +
                        "question asked as today. Split, short and long: what the two requests took more (+) or less (−) than one, " +
                        "after a short and a long conversation. Longer task and Split, task: the same two figures for the task with several steps. " +
                        "Right: right answers of one request / continued / handed over. Reused: prompt tokens the second request didn't have to read " +
                        "again. Temperatures: thinking / answer. Took: the model's whole test, loading included. Status \"to test again\": the TiinyOS has changed since, or the " +
                        "test gave no verdict. \"didn't think\": the model didn't think in the test, so there was nothing to split; after three such runs it counts." + if (osNow.isBlank()) " The TiinyOS service version isn't known right now." else " TiinyOS service now: $osNow.")
            }
        },
        confirmButton = {
            StatsActions("Temperature statistics", {
                rows.joinToString("\n") { it.line() + " [" + status(it) + "]" } + "\n\n" + rows.filter { newestOf[it.id] === it }.joinToString("\n\n") { it.report }
            }, all.isNotEmpty(), { st.tests.clearTempHistory() })
        },
    )
}

/** ⓘ What the temperature test does and asks. */
@Composable
internal fun TempInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("What the temperature test does") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("Why", style = MaterialTheme.typography.titleMedium)
                Text("Temperature is how freely a model picks its next word. A little looser helps while it thinks (it tries more " +
                    "ways); tighter helps for the answer (it sticks to what it found). One request can carry only one " +
                    "temperature, so having both takes two requests: think, stop, then answer. The test finds out whether your " +
                    "Tiiny can do that for a model, and what it costs in time.", style = MaterialTheme.typography.bodyMedium)
                Text("What each model is asked", style = MaterialTheme.typography.titleMedium)
                Text("One small sum with one right answer:", style = MaterialTheme.typography.bodyMedium)
                Text("\"${TempTest.QUESTION}\" (Right: 19.52.)", style = MaterialTheme.typography.bodySmall)
                Text("Twice: once by itself, and once after about 20,000 characters of harmless notes (what a long chat costs to " +
                    "read again). Then a longer task with several steps, where the thinking and the answer are both long:", style = MaterialTheme.typography.bodyMedium)
                Text("\"${TempTest.QUESTION_2}\" (Right: 230.)", style = MaterialTheme.typography.bodySmall)
                Text("Each of the three times four requests:", style = MaterialTheme.typography.bodyMedium)
                for (l in listOf(
                    "One request, as today: the thinking temperature throughout.",
                    "Thinking alone: the same, asked to stop where the thinking ends. If it writes on, it is cut off here.",
                    "The answer, continued: the thinking is handed back as the start of the answer, and the model goes on at the answer temperature. This is the real split.",
                    "The answer, handed over: the thinking goes in as text and the model answers without thinking again. This works on any Tiiny.",
                )) Text("• $l", style = MaterialTheme.typography.bodySmall)
                Text("The temperatures are the model's own Sampling values (Models → ⓘ → Sampling), else the long-task profile " +
                    "(${Sampling.num(Sampling.LONG.think)} thinking, ${Sampling.num(Sampling.LONG.answer)} answer).", style = MaterialTheme.typography.bodyMedium)
                Text("What it says", style = MaterialTheme.typography.titleMedium)
                Text("Whether the Tiiny stops at the end of the thinking when asked; whether it continues a started answer without " +
                    "thinking again; how many prompt tokens the second request reused; and the seconds each way took. \"The split " +
                    "works\" needs both yes. One sum says little about quality: the two yes and the times are what counts.", style = MaterialTheme.typography.bodyMedium)
                Text("Kept per model and TiinyOS service version", style = MaterialTheme.typography.titleMedium)
                Text("Whether the split works depends on the Tiiny's software, so a result is kept with the TiinyOS service version it was " +
                    "measured on. After a TiinyOS update the statistics mark it \"to test again\".", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {},
    )
}
