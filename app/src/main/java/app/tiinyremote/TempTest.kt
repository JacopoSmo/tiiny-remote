package app.tiinyremote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Temperature test (5.8.27): what a looser temperature for thinking and a tighter one for the answer cost and
 * bring on this Tiiny. A request carries one temperature, so the real split takes two requests: think, stop at the
 * end of the thinking, then write the answer. The test asks one small sum three ways, once after a short and once
 * after a long conversation, and times them:
 *  - one request, as today (the thinking temperature throughout);
 *  - split, continued: the second request starts the answer with the thinking already in it (needs the Tiiny to
 *    continue a started answer);
 *  - split, handed over: the second request gets the thinking as text and doesn't think again (works anywhere).
 * It says whether the Tiiny stops at the end of the thinking when asked, whether it continues a started answer, how
 * much of the conversation it reuses instead of reading again, and what the split adds in seconds.
 */
object TempTest {
    data class State(val running: Boolean = false, val step: String = "", val report: String = "", val at: Long = 0)

    val state = MutableStateFlow(State())
    @Volatile private var stop = false

    const val QUESTION = "Three friends split a bill of 87.60 francs. Anna pays twice as much as Ben, and Cara pays 10 francs " +
        "less than Anna. How much does Ben pay? Give the amount in francs on the last line."

    /** Ben pays 19.52 (5x − 10 = 87.60). */
    fun right(answer: String) = Regex("19[.,]52").containsMatchIn(answer)

    /** About 20,000 characters of harmless notes before the question: what a long chat costs to read again. */
    fun filler(): String = (1..260).joinToString(" ") { "Note $it: the delivery for stand $it comes on day ${it % 28 + 1} with ${it * 3 % 17 + 2} crates." }

    class Run(val seconds: Double, val right: Boolean, val why: String? = null, val reasoning: String = "", val prompt: Int = 0, val cached: Int = 0, val thought: Boolean = false)

    fun init(ctx: android.content.Context) {
        val p = ctx.getSharedPreferences("temp_test", android.content.Context.MODE_PRIVATE)
        state.value = State(report = p.getString("report", "") ?: "", at = p.getLong("at", 0))
    }

    fun stopNow() { stop = true }

    private fun stopped() = stop

    /** One request, timed by the clock. [stopAtThink]: asked to end where the thinking ends; cut here if it writes on. */
    private fun ask(c: DeviceClient, model: String, mode: String, messages: JSONArray, temp: Double, think: Boolean, stopAtThink: Boolean = false, more: (JSONObject) -> Unit = {}): Run {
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
            Run((System.nanoTime() - t0) / 1e9, right(d.content), reasoning = d.reasoning, prompt = d.promptTokens, cached = d.cachedTokens,
                thought = d.reasoning.length > 200, why = if (stopAtThink && wrote) "wrote on" else null)
        } catch (e: Exception) {
            Run((System.nanoTime() - t0) / 1e9, false, why = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun user(text: String) = JSONObject().put("role", "user").put("content", text)

    private fun secs(v: Double) = "${Math.round(v)} s"

    /** The whole test for [model]; returns the report. Runs on a background thread. */
    fun run(c: DeviceClient, model: ModelInfo, think: Double, answer: Double, step: (String) -> Unit): String {
        val mode = Tools.thinkingMode(c, model.id)
        val lines = ArrayList<String>()
        lines += "Temperature test · ${model.name} · thinking ${Sampling.num(think)} · answer ${Sampling.num(answer)}"
        var stops: Boolean? = null
        var continues: Boolean? = null
        var whyNot = ""
        var reuse = ""
        val extra = ArrayList<Pair<String, Double>>()
        for ((name, before) in listOf("Short question" to "", "Long conversation (about 20,000 characters before the question)" to filler() + "\n\n")) {
            if (stopped()) break
            val q = before + QUESTION
            step("$name: one request…")
            val one = ask(c, model.id, mode, JSONArray().put(user(q)), think, think = true)
            if (one.why != null) { lines += "$name: the request failed (${one.why})."; continue }
            if (stopped()) break
            step("$name: thinking alone…")
            val a = ask(c, model.id, mode, JSONArray().put(user(q)), think, think = true, stopAtThink = true)
            if (stopped()) break // a request cut by Stop says nothing
            if (a.why != null && a.why != "wrote on") { lines += "$name: the thinking request failed (${a.why})."; continue }
            if (a.reasoning.isBlank()) { lines += "$name: one request ${secs(one.seconds)} (${if (one.right) "right" else "wrong"}); the model didn't think, so there's nothing to split."; continue }
            stops = (stops ?: true) && a.why == null
            if (stopped()) break
            step("$name: the answer, continued…")
            val b = ask(c, model.id, mode, JSONArray().put(user(q)).put(JSONObject().put("role", "assistant").put("content", "<think>\n${a.reasoning.trim()}\n</think>\n\n")),
                answer, think = true) { it.put("continue_final_message", true).put("add_generation_prompt", false) }
            if (stopped()) break
            // Continued for real: it answered, and without thinking it all through again.
            val took = b.why == null && !b.thought
            continues = (continues ?: true) && took
            if (!took && whyNot.isEmpty()) whyNot = b.why ?: "it started thinking again"
            if (b.prompt > 0) reuse = "${b.cached} of ${b.prompt} prompt tokens reused in the second request"
            if (stopped()) break
            step("$name: the answer, handed over…")
            val h = ask(c, model.id, mode, JSONArray().put(user(q + "\n\nYour reasoning so far:\n${a.reasoning.trim()}\n\nGive the final answer now.")), answer, think = false)
            fun part(what: String, r: Run, total: Double) = if (r.why != null && r.why != "wrote on") "$what: failed (${r.why})"
                else "$what ${secs(total)} (${if (total >= one.seconds) "+" else "−"}${secs(Math.abs(total - one.seconds))}, ${if (r.right) "right" else "wrong"})"
            lines += "$name: one request ${secs(one.seconds)} (${if (one.right) "right" else "wrong"}) · " +
                part("split, continued", b, a.seconds + b.seconds) + " · " + part("split, handed over", h, a.seconds + h.seconds)
            if (took) extra += name to (a.seconds + b.seconds - one.seconds)
        }
        if (stopped()) lines += "Stopped before the end."
        stops?.let { lines += "Stops at the end of the thinking when asked: " + if (it) "yes" else "no (it wrote on, and was cut off here; the Tiiny may finish that answer by itself first)" }
        continues?.let { lines += "Continues a started answer: " + if (it) "yes" else "no ($whyNot)" }
        if (reuse.isNotEmpty()) lines += "Reading again: $reuse."
        lines += when {
            stopped() -> "No verdict: the test was stopped."
            continues == true && stops == true -> "The split works on this Tiiny" + (extra.maxOfOrNull { it.second }?.let { "; it added at most ${secs(maxOf(0.0, it))} here" } ?: "") +
                ". One sum says little about quality: the times and the two yes are what counts."
            continues == false || stops == false -> "The real split isn't possible on this Tiiny as it is; \"handed over\" works anywhere, at the times above."
            else -> "No verdict: the test didn't get far enough."
        }
        return lines.joinToString("\n")
    }

    /** Started from the Test page: one at a time, never while a job has the Tiiny. */
    fun start(ctx: android.content.Context, st: StudioViewModel, model: ModelInfo) {
        val t = st.tests
        if (state.value.running) return
        if (!t.deviceBusy.compareAndSet(false, true)) { t.note("The Tiiny is busy with a job: run the test when it's done."); return }
        stop = false
        val own = Sampling.own(model.id) ?: Sampling.LONG
        state.value = state.value.copy(running = true, step = "Starting…")
        Background.set(t.app, "temperature", "Temperature test")
        t.scope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    Work.labelled("Temperature test") { run(t.client(), model, own.think, own.answer) { s -> state.value = state.value.copy(step = s) } }
                }
                val at = System.currentTimeMillis()
                ctx.getSharedPreferences("temp_test", android.content.Context.MODE_PRIVATE).edit().putString("report", report).putLong("at", at).apply()
                state.value = State(report = report, at = at)
                ApiLog.add(report, "Test", isProblem = false)
            } catch (e: Exception) {
                state.value = state.value.copy(running = false, step = "")
                ApiLog.add("Temperature test failed: ${e.message}", "Test", isProblem = true)
                t.note("Temperature test failed: ${e.message}")
            } finally {
                t.deviceBusy.set(false)
                Background.set(t.app, "temperature", null)
            }
        }
    }
}

/** Test → Temperature test. */
@Composable
internal fun TempSection(s: UiState, st: StudioViewModel) {
    val ctx = LocalContext.current
    val state by TempTest.state.collectAsState()
    val loaded = s.models.filter { it.isChat && it.thinks && it.running }
    var pick by remember { mutableStateOf<String?>(null) }
    val model = loaded.firstOrNull { it.id == pick } ?: loaded.firstOrNull()
    Explain("A looser temperature while a model thinks and a tighter one for its answer helps on long tasks. One request carries " +
        "one temperature; the real split takes two. This asks one small sum three ways, after a short and a long conversation, " +
        "and says whether your Tiiny can do the split and what it costs in seconds. A few minutes; the model must be loaded.")
    if (loaded.size > 1) SettingDropdown("Model", loaded.map { it.id to it.name }, model?.id ?: "") { pick = it }
    val own = model?.let { Sampling.own(it.id) } ?: Sampling.LONG
    Text(
        (model?.name ?: "No thinking chat model is loaded") + " · thinking ${Sampling.num(own.think)} · answer ${Sampling.num(own.answer)}" +
            if (model != null && Sampling.own(model.id) == null) " (the long-task profile; set your own under Models → ⓘ → Sampling)" else "",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.running) StopButton(onClick = { TempTest.stopNow() }, text = "Stop the temperature test", note = "Stops the request that's running; no verdict then")
        else OutlinedButton(
            onClick = { model?.let { TempTest.start(ctx, st, it) } },
            enabled = model != null && s.device == DeviceState.ONLINE,
            modifier = Modifier.whyOff(off((s.device != DeviceState.ONLINE) to WhyOff.TIINY, (model == null) to "Load a chat model that thinks first (Models).")).fillMaxWidth()
                .hint("Asks one sum three ways, twice, and times them; a few minutes"),
        ) { BtnLabel("Temperature test", symbol = SIGN_PLAY) }
    }
    if (state.running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(state.step, style = MaterialTheme.typography.bodySmall)
    }
    if (state.report.isNotBlank()) {
        val fmt = remember { java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.ENGLISH) }
        Text(fmt.format(java.util.Date(state.at)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.text.selection.SelectionContainer { Text(state.report, style = MaterialTheme.typography.bodySmall) }
        Box {
            TextButton(onClick = { Clip.copy(ctx, StateLine.build(ctx, s) + "\n\n" + state.report, "Temperature test") }) {
                BtnLabel("Copy as text", symbol = "⧉", note = "Copy the report, with the app's state on top")
            }
        }
    }
}
