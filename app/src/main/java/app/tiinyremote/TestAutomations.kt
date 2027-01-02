package app.tiinyremote

import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.FlowRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

// Tests → Test automations: what runs by itself.

/** A switch of Tests → Test automations: what it does, and how it stands (how many are open). */
private data class AutoTest(val level: String, val title: String, val text: String, val state: String, val needsNight: Boolean)

/**
 * The three levels, by themselves on the NAS: Quick check (the floor: day or night, whenever the Tiiny is free; new
 * and updated models too), Reference and Quality (models without results, in a night shift with nothing else queued).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AutoTestSwitches(s: UiState, t: Tests, nas: Boolean, tonight: Boolean, onRefresh: () -> Unit = {}) {
    var on by remember { mutableStateOf(listOf(QualityMath.QUICK, QualityMath.REFERENCE, "quality", "gaps", "decision", "science", "temperature", "newmodels", "truth").associateWith { t.autoOn(it) }) }
    val decisionLog by t.decisionHistory.collectAsState()
    val tempLog by t.tempHistory.collectAsState()
    val decisionOpen = remember(s.models, decisionLog) { t.decisionOwed(s.models).size }
    val tempOpen = remember(s.models, tempLog, StateLine.tiinyOs) { t.temperatureOwed(s.models).size }
    val history by t.qualityHistory.collectAsState()
    val freshSets by t.freshSets.collectAsState()
    val chats = remember(s.models) { t.testable(s.models) }
    val speedLog by t.speedHistory.collectAsState()
    // Recounted also when one of the other tests' results comes in (5.8.106: only ⟳ Check for gaps saw those).
    val others = listOf(t.decisionHistory.collectAsState().value.size, t.memHistory.collectAsState().value.size, t.reuseHistory.collectAsState().value.size,
        t.tempHistory.collectAsState().value.size, t.translateHistory.collectAsState().value.size)
    val gapCount = remember(s.models, history, speedLog, freshSets, others) { t.gaps(s.models).count }
    // New models (5.8.111): what has no result in the Memory, Reuse, Speed or Translate test.
    val newOpen = remember(s.models, others, speedLog, on) { t.newModels(s.models) }
    val newSaid = remember(s.models, newOpen) { newModelsSaid(newOpen, t.helperModel(s.models) != null, t.translateGrader(s.models) != null) }
    val scienceOpen = remember(s.models, history) { t.scienceLatest(chats).let { l -> chats.count { m -> ScienceMath.open(l[m.testKey]).isNotEmpty() } } }
    val truthOpen = remember(s.models, history, on) { t.truthOwed(s.models).size }
    fun open(set: String) = chats.count { m -> history.none { it.set == set && it.model == m.testKey && !it.average.isNaN() } }
    for ((level, title, text, state, needsNight) in listOf(
        AutoTest(QualityMath.QUICK, "Quick check", "The floor: the Reference's ${QualityMath.QUICK_SET.tasks.size} tasks with one right answer, checked by the app. Every chat model once, and again after an update; whenever the Tiiny is free, day or night.", "${open(QualityMath.QUICK)} not checked yet.", false),
        AutoTest(QualityMath.REFERENCE, "Reference", "The ${QualityMath.TASKS.size} fixed tasks (strong or weak; renewed in 5.8.27, so every model owes them once). Models without results run in a night shift with nothing else queued, up to 8 a night.", "${open(QualityMath.REFERENCE)} without results.", true),
        AutoTest("quality", "Quality", "The current Quality set (the best among the strong). Models without results run in a night shift with nothing else queued, up to 4 a night.",
            freshSets.firstOrNull()?.let { q -> "${open(q.id)} without results." } ?: "No Quality set yet: ✦ New Quality set above (or once a month by itself with the night shift on).", true),
        AutoTest("gaps", "Gaps", "Results out of date or incomplete are tested again in a night shift with nothing else queued. One kind a night, the recommended models first. Renewed tasks of the Quality set: each model answers only them, graded by their writer. The kept tests' missing answers (or a grader's own answers, by the second). Reference results of models updated since (up to 8), or graded by another grader than the kept one. Quality results of updated models (up to 4). Speed pairs with \"—\" columns or an updated model (up to 8). Tasks answered without thinking: asked again with twice the room, up to 4. Last the Decision, Memory, Reuse, Temperature and Translate results of updated models, and Translate results without a prose mark. Each gap is tried once.", "$gapCount open.", true),
        AutoTest("newmodels", "New models", "A model without a result gets the Memory test, the Reuse check, the Translate test (the Tests page's languages) and the Speed test (paired with your helper). All open jobs go into tonight's queue at once. Each model is tried once per version.", newSaid, true),
        // 5.8.28: the decision and the temperature test by themselves too.
        AutoTest("decision", "Decision", "The decision test for the models that fit beside the chat model (at most ${DecisionTest.NPU_LIMIT.toInt()}% of the NPU) and have no result asked the current way, or were updated since. In a night shift with nothing else queued, up to 9 a night.", "$decisionOpen to test.", true),
        // 5.8.153: the Science test.
        AutoTest("science", "Science", "The Science test for the chat models. First those with a result and open questions (the new ones, or answers the app couldn't read): up to 3 a night, asked those alone. Then one model without a result a night: all ${ScienceBank.ITEMS.size} questions take hours. In a night shift with nothing else queued.", "$scienceOpen to ask.", true),
        AutoTest("temperature", "Temperature", "The temperature test for the chat models that think and have no verdict on the TiinyOS there now (again after a TiinyOS update). In a night shift with nothing else queued, up to 4 a night.", "$tempOpen to test.", true),
        // 5.8.163: the Truth test.
        AutoTest("truth", "Truth", "The Truth test for the chat models without a result: ${count(TRUTH_NIGHT, "model")} a night, since its ${TruthBank.ITEMS.size} questions take a model hours. Each model is tried once per version. Marked by the best model by quality (the best itself by the second best). In a night shift with nothing else queued, before the Science test.", "$truthOpen to test.", true),
    ).sortedBy { it.title }) { // A–Z: Decision, Gaps, New models, Quality, Quick check, Reference, Science, Temperature, Truth
        val can = if (needsNight) tonight else nas
        // What it does is an explanation; how many are open and what it needs always show (5.9.5).
        SettingSwitch(
            title, text, on.getValue(level),
            state = state + if (!can) (if (needsNight) " Needs the NAS agent (Automate → Connectors) and the night shift (Settings)." else " Needs the NAS agent (Automate → Connectors).") else "",
            enabled = can || on.getValue(level),
            switch = Modifier.whyOff(off((!can && !on.getValue(level)) to if (needsNight) "Needs the NAS agent and the night shift (Settings)." else WhyOff.NAS)),
        ) {
            t.setAuto(level, it)
            on = on + (level to it)
            // Switched on: asked at once, not at the next round (every 10 minutes).
            if (it) t.autoTests(s.models, tonight, asked = true)
        }
    }
    // Every gap at once: checked afresh, then sent in blocks (8 Reference or speed pairs, 4 Quality, renewed or more
    // room), now or tonight; the count and time are asked first.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var plan by remember { mutableStateOf<GapPlan?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    // The newest state after the model list was read again (not the one the button was tapped in).
    val sNow by androidx.compose.runtime.rememberUpdatedState(s)
    fun check(then: (GapPlan) -> Unit = {}) {
        checking = true
        onRefresh()
        scope.launch {
            kotlinx.coroutines.delay(1_500) // the model list read again first (an update makes new gaps)
            val p = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { t.gapPlan(sNow.models) } }.getOrNull()
            plan = p
            checking = false
            p?.let(then)
        }
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        TextButton(onClick = { check { if (it.open > 0) confirm = "now" } }, enabled = nas && !checking, modifier = Modifier.whyOff(off(!nas to WhyOff.NAS, checking to "Checking already…"))) { BtnLabel("All gaps now", Icons.Filled.PlayArrow, note = "The NAS fills every gap, starting now; asks first") }
        TextButton(onClick = { check { if (it.open > 0) confirm = "night" } }, enabled = tonight && !checking, modifier = Modifier.whyOff(off(!tonight to "Needs the NAS agent and the night shift (Settings).", checking to "Checking already…"))) { BtnLabel("All gaps tonight", symbol = "🌙", note = "The NAS fills every gap in tonight's night shift; asks first") }
        TextButton(onClick = { check() }, enabled = !checking, modifier = Modifier.whyOff(off(checking to "Checking already…"))) { BtnLabel("Check for gaps", symbol = "⟳", note = "Count what's missing or out of date in the results") }
    }
    if (checking) Text("Checking for gaps…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else plan?.let { Text(it.summary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    confirm?.let { whenToRun ->
        val p = plan ?: return@let
        ScaledAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (whenToRun == "night") "All gaps tonight?" else "All gaps now?") },
            text = {
                Text(
                    p.summary() + if (whenToRun == "night") " What doesn't fit tonight waits for the next night."
                    else " The NAS runs them one after another and keeps the Tiiny busy meanwhile.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirm = null
                    // Sent in the tests' own scope (5.8.108): in the page's scope, leaving the page stopped the sending
                    // after 6 blocks (25 Dec: "couldn't send them all (rememberCoroutineScope left the composition)").
                    val models = sNow.models
                    val sending = t.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { t.sendAllGaps(models, whenToRun) }
                            .onFailure { ApiLog.add("Gaps: couldn't send them all (${it.message})", "Test", isProblem = true) }
                    }
                    scope.launch { sending.join(); check() }
                }, modifier = Modifier.hint("Send these jobs to the NAS")) { BtnLabel(if (whenToRun == "night") "Tonight" else "Run now", symbol = if (whenToRun == "night") "🌙" else null, icon = if (whenToRun == "night") null else Icons.Filled.PlayArrow) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
}
