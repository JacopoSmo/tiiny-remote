package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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

// The Science test (5.8.153): a part of its own on the Tests page. Until then it was a choice under the Quality
// test's Tasks (the pilot of 5.8.142). It still runs through the Quality test's machinery, so only one of the two
// runs at a time, and both show the same line while a test runs.

/** How many models one Science test takes: a question can take a thinking model minutes. */
internal const val SCIENCE_MOST = 6

/** The Science test: which models, what a tap asks, start or stop, 📊 Science statistics and ⓘ the questions. */
@Composable
internal fun ScienceSection(s: UiState, st: StudioViewModel) {
    val t = st.tests
    val ctx = LocalContext.current
    val chatModels = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    val quality by t.science.collectAsState() // 5.8.165: this test's own line
    val history by t.qualityHistory.collectAsState()
    var chosen by remember(chatModels.isEmpty()) { mutableStateOf(t.scienceSet().filter { id -> chatModels.any { it.id == id } }) }
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = quality?.startsWith("Testing") == true
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("quality", nasReady) // as the Quality test: one "Runs on" for both
    val tonight = remember(s.settings) { NightShift.tonight(ctx, s.settings) }
    val set = QualityMath.SCIENCE_SET
    val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
    val testedHere = remember(history, s.models) { t.scienceLatest(chatModels).keys }
    // Reckoned again when a result comes in, the choice changes or a job was sent (the line shown changes then).
    val plan = remember(history, chosen, quality, s.models) { t.sciencePlan(models) }
    val waiting = remember(history, chosen, quality, s.models) { t.scienceWaiting(models).size }
    val asked = plan.part.size + plan.full.size
    RunsOnChoice("quality", "Science test", nasReady, shared = "the Quality and Truth tests")
    Box {
        var pick by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models take the Science test, up to $SCIENCE_MOST"), enabled = !testing || nas) {
            Text(
                "Models: " + (if (chosen.isEmpty()) "choose up to $SCIENCE_MOST" else "${chosen.size} of ${chatModels.size}") + "  ▾",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
            MenuTop("Models for the Science test") { pick = false }
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { chosen = emptyList(); t.setScienceSet(chosen) })
            HorizontalDivider()
            for (m in chatModels) {
                val on = m.id in chosen
                WideMenuItem(
                    text = { MarkedModel(m.testKey in testedHere, on, m.name) },
                    enabled = on || chosen.size < SCIENCE_MOST, modifier = Modifier.whyOff(off((!on && chosen.size >= SCIENCE_MOST) to "At most $SCIENCE_MOST models: take one off first.")),
                    onClick = { chosen = if (on) chosen - m.id else chosen + m.id; t.setScienceSet(chosen) },
                )
            }
            MarksKey("✓" to "has a Science result", "?" to "not yet", "☑" to "chosen", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
    StaleNote(s, t, "quality")
    val took = remember(chosen, plan.partTasks.size, quality) {
        val ask = models.filter { it.id in (if (plan.part.isNotEmpty()) plan.part else plan.full) }
        val n = if (plan.part.isNotEmpty()) plan.partTasks.size else set.tasks.size
        if (ask.isEmpty()) "" else TestTime.quality(ctx, set.id, ask.map { it.testKey to it.loadsIn }, n, 0, null).said()
    }
    Text(
        if (chosen.isEmpty()) "Choose the models to ask. Each answers ${set.tasks.size} science questions (physics, chemistry, life sciences, medicine and pharmacy, statistics) with one right number each; the app checks them. No grader, and no calculator: the model reckons by itself."
        else (if (nas) "On the NAS: " else "") + "The app checks every answer (no grader). A wrong number counts against a model, and so does an answer that reaches the length limit without a result. No answer, or one without a readable \"ANSWER:\" line, isn't counted and stays open. " +
            listOf(ScienceMath.said(plan, waiting), if (took.isBlank()) "" else "$took.", "A thinking model can take minutes a question, so this is one for 🌙 Tonight.").filter { it.isNotBlank() }.joinToString(" "),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val none = off(chosen.isEmpty() to "Pick models first.", (asked == 0) to "Every chosen model is at the NAS already: its result comes first.")
    StartRow(start = {
        if (testing) StopAsking(
            "the test",
            "The answers finished so far are kept; the rest can be asked again later. Models loaded before are loaded back.",
            onStop = { t.stopQualityTest(now = true) },
            text = "Stop the test",
        ) else OutlinedButton(
            onClick = { t.scienceStart(models, nas, night = false) },
            enabled = none == null,
            modifier = Modifier.whyOff(none).hint("Each chosen model answers the questions in turn; the app checks them"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ "Science test: " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { results = true }) { BtnLabel("Statistics", symbol = "📊", note = "Every model's newest Science result") }
        TonightButton(onClick = { t.scienceStart(models, nas = true, night = true) }, enabled = none == null, modifier = Modifier.whyOff(none))
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the Science test asks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the Science test asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    quality?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "science"); QueueLink() }
    }
    // A Science run stopped part-way: asked on from here (the Quality test's own kept runs stand in its part).
    val incomplete by t.incomplete.collectAsState()
    val nasQueue by st.nasQueue.collectAsState()
    if (!testing || nas) for (lq in incomplete.filter { QualityMath.isScience(it.raw.set) }) IncompleteQuality(lq, s, t, nas, tonight, t.againJob(lq.at, nasQueue))
    if (results) ScienceResultsDialog(st) { results = false }
    if (info) QualityTasksInfo(set) { info = false }
}

/** 📊 Science statistics: every model's newest result, the most right first. */
@Composable
internal fun ScienceResultsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.qualityHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val rows = ScienceMath.rows(all0.filter { on(it.model) })
    val total = ScienceBank.ITEMS.size
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Science statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (rows.isEmpty()) Text("No Science test yet: choose models and start the Science test.", style = MaterialTheme.typography.bodyMedium)
                for (r in rows) {
                    Text(r.model, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${r.right} right of ${total - r.open.size} counted" +
                            (if (r.wrong.isEmpty()) "" else " · wrong: ${r.wrong.joinToString(", ")}") +
                            (if (r.open.isEmpty()) "" else " · open: " + if (r.open.size > 12) "${r.open.size} questions" else r.open.joinToString(", ")) +
                            (if (r.secs.isNaN()) "" else " · ${SpeedMath.f(r.secs)} s per answer") + " · " + dayTime(r.at, java.util.Locale.ENGLISH),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Explain("$total questions with one right number each: nine in each of five fields and five beside. Right is a number inside the question's tolerance. " +
                    "Open means not counted: no answer, or no readable \"ANSWER:\" line; a tap on the Science test asks those again alone. " +
                    "A clear gap is ${ScienceMath.GAP} right answers or more; below that two models are tied, and Recommended models puts the clearly quicker one first.")
            }
        },
        confirmButton = {
            StatsActions("Science statistics", { ScienceMath.text(rows) }, rows.isNotEmpty(), { st.tests.clearQualitySet(QualityMath.SCIENCE, "Science") })
        },
    )
}
