package app.tiinyremote

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

// The Science test (5.8.153): a part of its own on the Tests page. Until then it was a choice under the Quality
// test's Tasks (the pilot of 5.8.142). It still runs through the Quality test's machinery, and has a line of its own
// while it runs (5.9.0).

/** How many models one Science test takes: a question can take a thinking model minutes. */
internal const val SCIENCE_MOST = 6

/** The Science test: which models, what a tap asks, start or stop, 📊 Science statistics and ⓘ the questions. */
@Composable
internal fun ScienceSection(s: UiState, st: StudioViewModel) {
    val t = st.tests
    val ctx = LocalContext.current
    val chatModels = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    val quality by t.science.collectAsState() // 5.9.0: this test's own line
    val history by t.qualityHistory.collectAsState()
    val pick = rememberPicked(t, "science", chatModels)
    val chosen = pick.ids
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = isRunning(quality)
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
    PickModels(
        pick, chatModels, "Models for the Science test", "Choose which models take the Science test, up to $SCIENCE_MOST", locked = testing && !nas,
        marks = listOf("✓" to "has a Science result", "?" to "not yet", "☑" to "chosen"), most = SCIENCE_MOST,
    ) { m, on -> MarkedModel(m.testKey in testedHere, on, m.name) }
    StaleNote(s, t, "science")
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
    TestStart(
        "Science test: " + count(chosen.size, "model"), testing, none, "Each chosen model answers the questions in turn; the app checks them",
        onStart = { t.scienceStart(models, nas, night = false) },
        what = "the test", stop = "The answers finished so far are kept; the rest can be asked again later. Models loaded before are loaded back.",
        onStop = { t.stopQualityTest(now = true) },
        stats = "Every model's newest Science result", onStats = { results = true }, info = "What the Science test asks", onInfo = { info = true },
    ) { TonightButton(onClick = { t.scienceStart(models, nas = true, night = true) }, enabled = none == null, modifier = Modifier.whyOff(none)) }
    TestLine(quality, st, "science", fix = null)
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
    val shown = shownModels(st)
    val rows = ScienceMath.rows(all0.filter { shown.shows(it.model) })
    val total = ScienceBank.ITEMS.size
    StatsWindow("Science statistics", st, shown, onClose, rows.isNotEmpty(), { ScienceMath.text(rows) }, { st.tests.clearQualitySet(QualityMath.SCIENCE, "Science") }) {
        if (rows.isEmpty()) Text("No Science test yet: choose models and start the Science test.", style = MaterialTheme.typography.bodyMedium)
        for (r in rows) {
            Text(r.model, style = MaterialTheme.typography.titleSmall)
            Text(
                ScienceMath.rightSaid(r) +
                    (if (r.wrong.isEmpty()) "" else " · wrong: ${r.wrong.joinToString(", ")}") +
                    (if (r.open.isEmpty()) "" else " · open: " + if (r.open.size > 12) "${r.open.size} questions" else r.open.joinToString(", ")) +
                    (if (r.secs.isNaN()) "" else " · ${SpeedMath.f(r.secs)} s per answer") + " · " + dayTime(r.at),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Explain("$total questions with one right number each: nine in each of five fields and five beside. Right is a number inside the question's tolerance. " +
            "Open means not counted: no answer, or no readable \"ANSWER:\" line; a tap on the Science test asks those again alone. " +
            "A clear gap is ${ScienceMath.GAP} right answers or more; below that two models are tied, and Recommended models puts the clearly quicker one first.")
    }
}
