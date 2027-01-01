@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.List
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale

/*
 * The Tests page (sidebar, below Settings; "Test" until 5.8.139): the decision test (with the decision model), the quality
 * test, the speed test (with the fast helper model it's about), the system test and the test automations. Tests run on the NAS agent when it's set up (so the phone can
 * sleep), else on the phone.
 */

@Composable
internal fun TestScreen(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val ctx = LocalContext.current
    val nas = remember(s.settings) { NightShift.ready(ctx) }
    val tonight = remember(s.settings) { NightShift.tonight(ctx, s.settings) }
    val t = st.tests
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.section),
    ) {
        // The parts fold, in alphabetical order, each with a line of where it stands (open or folded is kept).
        // A Start tile opens its part (Nav.focus); every model on the Tiiny is known to the statistics.
        androidx.compose.runtime.SideEffect { t.installedModels = s.models }
        // A phone test held behind a job on the NAS (5.8.28): starts by itself when that's done, or now.
        val held by t.held.collectAsState()
        held?.let { h -> WaitingLine("the NAS's job \"${h.behind.take(40)}\"", what = "${h.what} starts", nowText = "Start now", onNow = { t.heldStart() }, onCancel = { t.heldCancel() }) }
        val focus by Nav.focus.collectAsState()
        // It also comes to the top of the page (5.9.1: it opened where it stood, often below the screen's edge).
        val at = remember { TEST_PARTS.associateWith { androidx.compose.foundation.relocation.BringIntoViewRequester() } }
        LaunchedEffect(focus) {
            val part = focus?.takeIf { it in TEST_PARTS } ?: return@LaunchedEffect
            kotlinx.coroutines.delay(400)
            // Taller than the screen, from the heading on: the page scrolls until the heading is at its top.
            runCatching { at.getValue(part).bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 100_000f)) }
            Nav.focus.value = null
        }
        val speedLog by t.speedHistory.collectAsState()
        val qualityLog by t.qualityHistory.collectAsState()
        val decisionLog by t.decisionHistory.collectAsState()
        val incomplete by t.incomplete.collectAsState()
        val fmt = java.text.SimpleDateFormat(DAY_TIME, SCREEN)
        // "Running…" in the heading of every test while it runs (5.9.1: only four of them said it).
        val decisionRun by t.decision.collectAsState()
        Fold("decision", "Decision test", if (isRunning(decisionRun)) RUNNING else decisionLog.groupBy { it.id }.values.map { l -> l.maxBy { it.at } }.sortedWith(DecisionTest.RANK)
            .firstOrNull()?.let { "Best: ${it.name}, ${it.right}/${it.asked} · last ${fmt.format(java.util.Date(decisionLog.maxOf { r -> r.at }))}" }
            ?: "Nothing tested yet", open = false, openNow = focus == "decision", modifier = Modifier.bringIntoViewRequester(at.getValue("decision"))) {
            DecisionSection(s, vm, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val mem by t.memory.collectAsState()
        val memLog by t.memHistory.collectAsState()
        Fold("memory", "Memory test", when {
            isRunning(mem) -> RUNNING
            memLog.isNotEmpty() -> memLog.map { it.id }.distinct().size.let { "${count(it, "model")} measured" } + " · last ${fmt.format(java.util.Date(memLog.maxOf { it.at }))}"
            else -> "Nothing measured yet"
        }, open = false, openNow = focus == "memory", modifier = Modifier.bringIntoViewRequester(at.getValue("memory"))) {
            MemorySection(s, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val qualityRun by t.quality.collectAsState()
        Fold("quality", "Quality test", listOfNotNull(
            if (isRunning(qualityRun)) RUNNING else qualityLog.filter { !QualityMath.isApart(it.set) }.maxOfOrNull { it.at }?.let { "last ${fmt.format(java.util.Date(it))}" } ?: "Nothing tested yet",
            incomplete.count { !QualityMath.isApart(it.raw.set) }.takeIf { it > 0 }?.let { "$it to finish" },
        ).joinToString(" · "), openNow = focus == "quality", modifier = Modifier.bringIntoViewRequester(at.getValue("quality"))) {
            QualitySection(s, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val reuse by t.reuse.collectAsState()
        val reuseLog by t.reuseHistory.collectAsState()
        Fold("reuse", "Reuse check", when {
            isRunning(reuse) -> RUNNING
            reuseLog.isNotEmpty() -> reuseLog.map { it.id }.distinct().size.let { "${count(it, "model")} checked" } + " · last ${fmt.format(java.util.Date(reuseLog.maxOf { it.at }))}"
            else -> "Nothing checked yet"
        }, open = false, openNow = focus == "reuse", modifier = Modifier.bringIntoViewRequester(at.getValue("reuse"))) {
            ReuseSection(s, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        // 5.8.153: the Science test as a part of its own (A to Z: after Reuse check).
        val scienceRows = remember(qualityLog) { ScienceMath.rows(qualityLog) }
        val scienceRun by t.science.collectAsState()
        Fold("science", "Science test", listOfNotNull(
            if (isRunning(scienceRun)) RUNNING else if (scienceRows.isEmpty()) "Nothing tested yet"
            else ScienceMath.best(scienceRows).orEmpty() + " · last ${fmt.format(java.util.Date(scienceRows.maxOf { it.at }))}",
            incomplete.count { QualityMath.isScience(it.raw.set) }.takeIf { it > 0 }?.let { "$it to finish" },
        ).joinToString(" · "), open = false, openNow = focus == "science", modifier = Modifier.bringIntoViewRequester(at.getValue("science"))) {
            ScienceSection(s, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val speedRun by t.speed.collectAsState()
        Fold("speed", "Speed test", if (isRunning(speedRun)) RUNNING else speedLog.maxOfOrNull { it.at }?.let { "${speedLog.map { it.big to it.small }.distinct().size} pairs measured · last ${fmt.format(java.util.Date(it))}" } ?: "Nothing measured yet",
            openNow = focus == "speed", modifier = Modifier.bringIntoViewRequester(at.getValue("speed"))) {
            SpeedSection(s, vm, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val system by t.system.collectAsState()
        Fold("system", "System test", system.summary(), open = false, openNow = focus == "system", modifier = Modifier.bringIntoViewRequester(at.getValue("system"))) {
            SystemTestSection(s, vm, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val temp by t.temperature.collectAsState()
        val tempLog by t.tempHistory.collectAsState()
        Fold("temperature", "Temperature test", when {
            isRunning(temp) -> RUNNING
            tempLog.isNotEmpty() -> "last ${fmt.format(java.util.Date(tempLog.maxOf { it.at }))}"
            else -> "Nothing tested yet"
        }, open = false, openNow = focus == "temperature", modifier = Modifier.bringIntoViewRequester(at.getValue("temperature"))) {
            TempSection(s, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val autoOn = listOf("decision" to "Decision", "gaps" to "Gaps", "newmodels" to "New models", "quality" to "Quality", QualityMath.QUICK to "Quick check", QualityMath.REFERENCE to "Reference", "science" to "Science", "temperature" to "Temperature", "truth" to "Truth")
            .filter { t.autoOn(it.first) }.map { it.second }
        Fold("auto", "Test automations", if (autoOn.isEmpty()) "All off" else "On: " + autoOn.joinToString(", "), open = false) {
            AutoTestSwitches(s, t, nas, tonight) { vm.refreshNow() }
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Fold("timings", "Timings", Timings.all().size.let { if (it == 0) "Nothing measured yet" else "$it series kept" }, open = false, openNow = focus == "timings", modifier = Modifier.bringIntoViewRequester(at.getValue("timings"))) {
            TimingsSection(st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        val translate by t.translate.collectAsState()
        val translateLog by t.translateHistory.collectAsState()
        Fold("translate", "Translate test", when {
            isRunning(translate) -> RUNNING
            translateLog.isNotEmpty() -> TranslateTest.table(translateLog).firstOrNull()?.let { "Best: ${it.name}, ${TranslateTest.f(it.mark)}/10 · " }.orEmpty() +
                "last ${fmt.format(java.util.Date(translateLog.maxOf { it.at }))}"
            else -> "Nothing tested yet"
        }, open = false, openNow = focus == "translate", modifier = Modifier.bringIntoViewRequester(at.getValue("translate"))) {
            TranslateTestSection(s, st)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        // 5.8.161: the Truth test (A to Z: after Translate test).
        val truthRows = remember(qualityLog) { TruthMath.rows(qualityLog) }
        val truthRun by t.truth.collectAsState()
        Fold("truth", "Truth test", listOfNotNull(
            if (isRunning(truthRun)) RUNNING else if (truthRows.isEmpty()) "Nothing tested yet" else TruthMath.best(truthRows).orEmpty() + " · last ${fmt.format(java.util.Date(truthRows.maxOf { it.at }))}",
            incomplete.count { QualityMath.isTruth(it.raw.set) }.takeIf { it > 0 }?.let { "$it to finish" },
        ).joinToString(" · "), open = false, openNow = focus == "truth", modifier = Modifier.bringIntoViewRequester(at.getValue("truth"))) {
            TruthSection(s, st)
        }
    }
}

private const val RUNNING = "Running…"

/** A test's status line says that it is at work, on the phone or on the NAS ("Testing: …", "Testing on the NAS…"). */
internal fun isRunning(line: String?): Boolean = line?.startsWith("Testing") == true

/** The Tests page's parts a Start tile can open. */
internal val TEST_PARTS = setOf("decision", "memory", "quality", "reuse", "science", "speed", "system", "temperature", "timings", "translate", "truth")

/** The ⓘ beside the speed test: dense vs. mixture-of-experts models, and which to use for what. */
@Composable
internal fun ModelChoiceInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("Which model for what?") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.section)) {
                Text("Two kinds of chat models", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Dense: uses all its parameters for every word (a \"27B\" model: 27 billion). Usually more careful on " +
                        "hard reasoning, but slower to write.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Mixture of experts (MoE): holds as many parameters or more, but uses only a few billion per word " +
                        "(\"A3B\" = 3 billion active). It knows about as much and writes clearly faster, but can be less " +
                        "thorough on long, tricky reasoning. Marked \"MoE\" in Models, with a filter of its own.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("How to use them", style = MaterialTheme.typography.titleSmall)
                Text(
                    "• Everyday chat, web search, summaries, quick drafts: a MoE model.\n" +
                        "• Hard problems, careful writing, analysis you want double-checked: a dense model.\n" +
                        "• Helper: a small model that answers without thinking first. It names chats and condenses long " +
                        "ones. A model that always thinks first takes longer for the same helper job. It also condenses " +
                        "web pages, but only when it's clearly faster than the chat model (see below).\n" +
                        "• Which models, and how fast on your Tiiny: 👍 in Models names the recommended ones, and " +
                        "📊 Statistics here shows what your own tests measured.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("What the speed test measures", style = MaterialTheme.typography.titleSmall)
                Text(
                    "1. How fast each model writes alone. This decides who reads web pages. It barely changes " +
                        "between runs (a few percent), and the speeds are remembered.\n\n" +
                        "2. How much sooner two jobs finish when both models work at the same time instead of one after " +
                        "the other. It varies a lot between runs (the same pair measured 7% and 18%). It shows that the " +
                        "helper can name a chat and suggest follow-ups beside the chat model at no cost: so far every pair " +
                        "came out faster together. From 10% the test calls it \"worth it\". " +
                        "The same model twice brings nothing: the Tiiny takes a model's requests in turn.\n\n" +
                        "3. How fast the main model writes code. In the Tiiny's speculative decoding a small draft model " +
                        "guesses ahead and the model checks the guesses. About 6 tokens are accepted per round for code against " +
                        "2 to 3 for prose (Tiiny support). So a 27B Turbo can write code much faster than it chats: the speed " +
                        "for Code.\n\n" +
                        "4. The model's own figures, where the Tiiny sends them: its writing speed alone, without the wait " +
                        "for the first word. From them: First word (how long a 300-token answer waits before it starts: " +
                        "reading the prompt, the Tiiny's start) and Draft gain (code against prose: how much the draft's " +
                        "guesses pay off). They come from the tests already run; a pair tested before they were kept shows " +
                        "— until tested again.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Web pages: the 25% rule", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Before answering, the helper shortens each web page it found to the parts that matter, and the " +
                        "chat model reads only those. It does this only when the helper writes at least 25% faster than " +
                        "the chat model, for example gpt-oss-20b beside the 27B (more than twice as fast). Beside an A3B " +
                        "model (as fast as gpt-oss) the chat model reads the pages itself.\n\n" +
                        "Drawbacks of condensing:\n" +
                        "• Details can get lost: exact numbers, dates, names, quotes or a side remark the helper didn't " +
                        "think important. The answer can then only be as good as the summary.\n" +
                        "• Mistakes add up: the smaller helper can misread a page, and the chat model can't notice, " +
                        "because it never sees the original.\n" +
                        "• An extra step: the helper has to read the whole page first. That only pays off when it's " +
                        "clearly faster, hence the strict 25%.\n" +
                        "When details matter, use the chat model alone (helper None) or pair the helper with an A3B model.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Test runs", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Run the test once for each chat model you pair with the helper. With 3–5 runs the results are " +
                        "averaged, the spread is shown, and the rules apply to the average, so one lucky or unlucky run " +
                        "doesn't decide. Clear outliers (far from the others, e.g. a hiccup on the Tiiny) are left out: " +
                        "1 of 3 or 4 runs, up to 2 of 5, so at least 3 always count. A short pause comes before every " +
                        "measurement. 📊 Statistics keeps the newest 400 results, to compare pairs and models over time.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("What it sends, word for word", style = MaterialTheme.typography.titleSmall)
                Text("Writing speed: each model alone, then both at once, is asked", style = MaterialTheme.typography.labelLarge)
                PromptBox(SpeedTexts.STORY)
                Text("Writing code: the main model alone (speculative decoding guesses code better than prose, so it's often faster)", style = MaterialTheme.typography.labelLarge)
                PromptBox(SpeedTexts.CODE)
                Text("Helper job: both models condense the same chat, as the app asks", style = MaterialTheme.typography.labelLarge)
                PromptBox(CONDENSE_SYSTEM + "\n\n" + SpeedTexts.JOB_TEXT)
                Text("Repeated start: the chat above ${SpeedTexts.PREFIX_NOTES} times as a long reference (about ${"%,d".format(java.util.Locale.UK, Math.round(SpeedTexts.PREFIX_TEXT.length / 400.0) * 100)} tokens), asked twice (the first time also says how fast a long prompt is read), then a new question", style = MaterialTheme.typography.labelLarge)
                PromptBox(SpeedTexts.PREFIX_Q1 + "\n" + SpeedTexts.PREFIX_Q2)
                Explain("Staying useful: these texts measure the Tiiny, not how clever a model is, so they don't wear out like quality " +
                        "tasks do. They're changed only if what you use the app for changes, e.g. much longer chats.")
            }
        },
        confirmButton = {},
    )
}

/** A prompt shown word for word, in a box like the set-up guides' commands, with Copy. */
@Composable
internal fun PromptBox(text: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .padding(8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)) }, modifier = Modifier.align(Alignment.End)) {
            BtnLabel("Copy", symbol = "⧉", note = "Copy this text")
        }
    }
}

/** The NPU faults seen, per pair of models (Activity → NPU faults), and the warnings silenced. */
@Composable
internal fun FaultSection() {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val faults = remember(tick) { FaultLog.all(ctx) }
    val silenced = remember(tick) { FaultLog.silenced(ctx) }
    val pairs = FaultMath.pairs(faults).entries.sortedByDescending { it.value.first }
    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
    if (faults.isEmpty()) Text(
        "None seen. When the Tiiny reports one (the NPU then restarts), the models on the NPU at that moment are noted here.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for ((pair, v) in pairs) {
        val (n, last) = v
        Text(
            "$pair: ${count(n, "fault")}, last ${java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()).format(fmt)}" +
                (FaultMath.hottestFor(faults, pair)?.let { " · hottest then ${Math.round(it)} °C" } ?: "") +
                if (pair in silenced) " · not warned" else "",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    val alone = faults.count { it.models.size < 2 }
    if (alone > 0) Text("${count(alone, "fault")} with one or no big model on the NPU.", style = MaterialTheme.typography.bodySmall)
    if (faults.isNotEmpty()) Explain("From two faults on, loading such a pair asks first: unload one first (they then work one after the other), load anyway, or don't warn again.")
    if (silenced.isNotEmpty() || faults.isNotEmpty()) Row {
        if (faults.isNotEmpty()) DangerButton("Forget the faults", onClick = { FaultLog.clear(ctx); tick++ }, twice = true, note = "Delete the record of NPU faults; tap twice")
        if (silenced.isNotEmpty()) TextButton(onClick = { FaultLog.unsilenceAll(ctx); tick++ }) { BtnLabel("Warn again", symbol = "⚠", note = "Ask again before loading a pair that faulted together") }
    }
}

/**
 * ⧉ Copy as text (5.8.21): a test's newest results as plain lines, with the state line on top, so pasted anywhere
 * (a chat, an issue, a note) they explain themselves.
 */
@Composable
internal fun CopyAsText(s: UiState, title: String, lines: () -> List<String>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    TextButton(onClick = {
        val body = lines().ifEmpty { listOf("(no results yet)") }
        Clip.copy(ctx, StateLine.build(ctx, s) + "\n\n$title\n" + body.joinToString("\n"), title)
    }) { BtnLabel("Copy as text", symbol = "⧉", note = "Copy all test results, with the app's state on top") }
}

private val COPY_DAY = java.text.SimpleDateFormat(DAY_TIME, java.util.Locale.ENGLISH)

internal fun speedLines(l: List<SpeedRecord>) = l.take(20).map { r ->
    "${COPY_DAY.format(java.util.Date(r.at))} · ${r.big.substringAfterLast('/')} %.1f t/s and ${r.small.substringAfterLast('/')} %.1f t/s alone".format(java.util.Locale.ROOT, r.bigRate, r.smallRate) +
        " · both at once ${gainWords(r.bothGain, "saves", "costs")} · the helper's two jobs at once ${gainWords(r.helperGain, "save", "cost")}"
}

/** A gain in words: "saves 12%", "costs 3%", or no difference (5.8.44: a loss under half a percent read "saves -0%"). */
internal fun gainWords(gain: Double, save: String, cost: String): String {
    if (gain.isNaN()) return "wasn't measured"
    val n = Math.round(gain)
    return when {
        n > 0 -> "$save $n%"
        n < 0 -> "$cost ${-n}%"
        else -> "${if (save.endsWith("s")) "makes" else "make"} no difference"
    }
}

internal fun qualityLines(l: List<QualityRecord>) = l.take(20).map { r ->
    "${COPY_DAY.format(java.util.Date(r.at))} · ${r.model.substringAfterLast('/')}: %.1f/10 (graded by ${r.judge.substringAfterLast('/')}, %.0f s)".format(java.util.Locale.ROOT, r.average, r.secs) +
        if (r.note.isNotBlank()) " · ${r.note}" else ""
}

internal fun decisionLines(l: List<DecisionRecord>) = l.take(20).map { r ->
    "${COPY_DAY.format(java.util.Date(r.at))} · ${r.name}: ${r.right} of ${r.asked} right, ${SpeedMath.f(r.medianSec)} s each, " +
        (if (r.npu.isNaN()) "NPU share not known" else "${Math.round(r.npu)}% of the NPU")
}

/**
 * At the top of a test (5.8.28): its results that no longer hold, because a model or TiinyOS was updated since. Shown
 * whatever the Test automations do (Gaps tries each once and then forgets it; this stays until it's measured again).
 */
@Composable
internal fun StaleNote(s: UiState, t: Tests, kind: String) {
    val speed by t.speedHistory.collectAsState()
    val quality by t.qualityHistory.collectAsState()
    val decision by t.decisionHistory.collectAsState()
    val temp by t.tempHistory.collectAsState()
    val translate by t.translateHistory.collectAsState()
    val memory by t.memHistory.collectAsState()
    val reuse by t.reuseHistory.collectAsState()
    val why = remember(s.models, speed, quality, decision, temp, translate, memory, reuse, StateLine.tiinyOs) { t.stale(kind, s.models) }
    if (why.isEmpty()) return
    Text("⚠ Out of date: " + why.joinToString(" ") + " Run the test again for them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** One kept result of the Memory test or the Reuse check: whose, when, and on which TiinyOS service version. */
internal class StaleRow(val id: String, val at: Long, val os: String)

/**
 * What is out of date among [rows] (5.9.1: the Memory test and the Reuse check said nothing at their top, as the other
 * tests do): each installed model's newest result, when the model was updated since ([updatedAt]) or TiinyOS was.
 */
internal fun staleKept(rows: List<StaleRow>, models: List<ModelInfo>, osNow: String, updatedAt: (String) -> Long = { ModelFresh.updated(it) }): List<String> {
    fun names(l: List<String>) = l.sortedBy { it.lowercase() }.let { d -> d.take(4).joinToString(", ") + if (d.size > 4) " and ${d.size - 4} more" else "" }
    val newest = rows.groupBy { it.id }.mapNotNull { (id, l) -> models.firstOrNull { it.id == id }?.let { it to l.maxBy { r -> r.at } } }
    val old = newest.filter { (m, r) -> r.at < updatedAt(m.id) }
    val os = if (osNow.isBlank()) emptyList() else newest.filter { (_, r) -> r.os.isNotBlank() && r.os != osNow }
    return listOfNotNull(
        old.takeIf { it.isNotEmpty() }?.let { l -> "Measured before the model was updated: ${names(l.map { it.first.name })}." },
        os.takeIf { it.isNotEmpty() }?.let { l -> "The TiinyOS service was updated (now $osNow) since these were measured: ${names(l.map { it.first.name })}." },
    )
}
