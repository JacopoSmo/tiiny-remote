package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Test → Decision test: which model decides how deeply to think (Thinking on Auto) and which questions go to the
 * helper. Chat and classification models answer the same 18 questions; the ranking puts those that fit beside the
 * chat model (at most 9% of the NPU) first. The decision model is chosen here, as the helper is in Speed test.
 */
@Composable
internal fun DecisionSection(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    val t = st.tests
    val ctx = LocalContext.current
    val nasReady = remember(cur) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("decision", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    val history by t.decisionHistory.collectAsState()
    if (history.isNotEmpty()) CopyAsText(s, "Decision tests (newest first)") { decisionLines(history) }
    val decision by t.decision.collectAsState()
    val testing = decision?.startsWith("Testing") == true
    val candidates = DecisionTest.candidates(s.models)
    // Each model's newest result asked the current way; one asked the old way only when there's nothing newer.
    val latest = remember(history) { history.groupBy { it.id }.mapValues { (_, l) -> l.filter { it.current }.maxByOrNull { it.at } ?: l.maxBy { it.at } } }

    Explain("With Thinking on Auto, the decision model picks how deeply to think (Low, Medium, High) and which easy " +
            "questions the helper answers. The test asks each model 18 questions with known answers. Classification " +
            "models (like d3) only pick an option, so they're quick. Ranked first: those at most " +
            "${DecisionTest.NPU_LIMIT.toInt()}% of the NPU, as the decision model stays loaded.")

    StaleNote(s, t, "decision")

    // The decision model: chosen here (a classification model), kept ready in Settings → Always ready.
    val deciders = s.models.filter { it.isClassifier }.sortedBy { it.name.lowercase() }
    var chosen by remember(cur.decisionModel) { mutableStateOf(cur.decisionModel) }
    val chosenM = deciders.firstOrNull { it.id == chosen }
    val active = s.models.firstOrNull { it.isDecider }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SettingDropdown(
                "Decision model",
                listOf("" to "Automatic") + deciders.map { m ->
                    m.id to (if (m.running) "● " else "") + m.name + " · ${Math.round(m.npuUsage ?: 0.0)}%" +
                        (if (DecisionTest.fits(m.npuUsage)) "" else " · too big") +
                        (latest[m.id]?.let { " · ${it.right}/${it.asked}" } ?: "")
                },
                chosen,
            ) {
                chosen = it
                vm.setDisplay(cur.copy(decisionModel = it))
            }
        }
        // Load (▶) or unload (■) it here, as the helper in Speed test.
        val m = chosenM ?: active
        if (m != null) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            when {
                m.id in s.working || m.status == "loading" -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                m.running -> IconButton(onClick = { vm.unload(m) }, modifier = Modifier.hint("Unload")) { SignText("■", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> IconButton(onClick = { vm.load(m) }, modifier = Modifier.hint("Load ${m.name}")) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Load ${m.name}", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    // Warnings: too big for a decision model, or no room left for the biggest chat model beside it.
    val pick = chosenM ?: active
    val biggestChat = s.models.filter { it.isChat }.maxOfOrNull { it.npuUsage ?: 0.0 } ?: 0.0
    when {
        pick != null && !DecisionTest.fits(pick.npuUsage) -> Text(
            "${pick.name} takes ${Math.round(pick.npuUsage ?: 0.0)}% of the NPU: more than ${DecisionTest.NPU_LIMIT.toInt()}%, so it's too big for a decision model, which stays loaded beside the chat model.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        pick != null && (pick.npuUsage ?: 0.0) + biggestChat > 100 - NPU_MARGIN -> Text(
            "Beside ${pick.name}, your biggest chat model (${Math.round(biggestChat)}%) has no room to load.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        else -> {}
    }
    Text(
        when {
            chosenM != null -> "${chosenM.name} decides when it's loaded; otherwise the helper (or the app's own rule)."
            chosen.isNotBlank() -> "The chosen model isn't on the Tiiny any more: none decides until you choose another."
            active != null -> "Automatic: ${active.name} decides when it's loaded."
            else -> "Automatic: no decision model (d3) on the Tiiny, so the helper or the app's own rule decides. Download d3-lite (Models → Store) to have one."
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // A link that always says where it goes (whatever the button style), the picto in front.
    TextButton(onClick = { Nav.request.value = "alwaysready" }, modifier = Modifier.hint("Opens Settings → Always ready")) { SignText("$SIGN_LINK ⚙ Keep it loaded: Settings → Always ready", color = MaterialTheme.colorScheme.primary) }

    // Easy questions to the helper: the decision model rates the question; an easy one gets the faster helper's answer.
    val helperModel = s.models.firstOrNull { it.id == cur.helperModel && it.isChat }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("🔀 Easy questions to the helper", style = MaterialTheme.typography.bodyLarge)
            Explain("With Thinking on Auto and the decision model and the helper (${helperModel?.name ?: "none chosen: Test → Speed test"}) " +
                    "loaded, a question it rates easy (a greeting, a quick fact) is answered by the helper, which writes faster. Only in " +
                    "Chat, in chats up to about two pages, with nothing attached and no web search; the chat keeps its model. The test " +
                    "shows which questions would go there.")
        }
        Switch(checked = cur.easyToHelper, onCheckedChange = { vm.setDisplay(cur.copy(easyToHelper = it)) })
    }

    // Project search (5.8.116): the decision model leaves out passages that clearly don't help. Only once it has
    // passed its set in the test below; greyed out with the reason until then.
    val passWhy = remember(history, active?.id) {
        if (active == null) "No decision model (d3) is on the Tiiny." else PassageCheck.whyNot(history.filter { it.id == active.id }.maxByOrNull { it.at })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("📁 Project search: leave out what doesn't help", style = MaterialTheme.typography.bodyLarge)
            Explain("In a project's chat the decision model reads each passage found for your question and says whether it helps. " +
                    "One with a clear no (75% sure) is left out, two always stay, and if it fails or is slow the passages go as found. " +
                    "It can be switched on once the decision model has passed the test's project-search set: ${PassageCheck.PASS_RIGHT} of " +
                    "${PassageCheck.SET.size} right and at most ${PassageCheck.PASS_LOST} helpful passage called no.")
            if (passWhy != null) Text(passWhy, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = cur.passageCheck && passWhy == null, enabled = passWhy == null, modifier = Modifier.whyOff(passWhy),
            onCheckedChange = { vm.setDisplay(cur.copy(passageCheck = it)) })
    }

    // Web and files only when needed (5.8.116): the decision model says what a message needs, before the answer.
    val routeWhy = remember(history, active?.id) {
        if (active == null) "No decision model (d3) is on the Tiiny." else RouteCheck.whyNot(history.filter { it.id == active.id }.maxByOrNull { it.at })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("🧭 Web and files only when a message needs them", style = MaterialTheme.typography.bodyLarge)
            Explain("Before an answer the decision model says what your message needs: the web, the project's files, or neither. " +
                    "In a project's chat the files aren't searched for a message like \"Shorter please\". With Web search on, a chat " +
                    "starts without it; the first message that needs the web turns it on for the rest of that chat. A search is left " +
                    "out only at a clear no (25% or less), and if the model fails or is slow, all is as without this switch.")
            Explain("It can be switched on once the decision model has passed the test's web-and-files set: ${RouteCheck.PASS_RIGHT} of " +
                    "${RouteCheck.SET.size} right and at most ${RouteCheck.PASS_LOST} needed search left out.")
            if (routeWhy != null) Text(routeWhy, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = cur.routeCheck && routeWhy == null, enabled = routeWhy == null, modifier = Modifier.whyOff(routeWhy),
            onCheckedChange = { vm.setDisplay(cur.copy(routeCheck = it)) })
    }

    // The models to test: chat and classification models; by default the ones that fit.
    var picked by remember(candidates.map { it.id }) {
        mutableStateOf(t.decisionSet().filter { id -> candidates.any { it.id == id } }
            .ifEmpty { candidates.filter { DecisionTest.fits(it.npuUsage) }.map { it.id } })
    }
    val chosenList = candidates.filter { it.id in picked }
    RunsOnChoice("decision", "Decision test", nasReady)
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models take the test"), enabled = !testing || nas) {
            Text("Models: ${chosenList.size} of ${candidates.size}  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuTop("Models for the test") { open = false }
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { picked = emptyList(); t.setDecisionSet(picked) })
            DropdownMenuItem(
                text = { Text("Only those that fit") },
                onClick = { picked = candidates.filter { DecisionTest.fits(it.npuUsage) }.map { it.id }; t.setDecisionSet(picked) },
            )
            for (m in candidates) {
                val on = m.id in picked
                val big = !DecisionTest.fits(m.npuUsage)
                WideMenuItem(
                    text = {
                        MarkedModel(
                            m.id in latest, on,
                            m.name,
                            if (big) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Unspecified,
                            marks = "\u00A0· ${Math.round(m.npuUsage ?: 0.0)}%" + (if (m.isClassifier) " 🔀" else "") + if (big) " !" else "",
                        )
                    },
                    onClick = { picked = if (on) picked - m.id else picked + m.id; t.setDecisionSet(picked) },
                )
            }
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { MarksKey("✓" to "tested already", "?" to "not yet", "☑" to "chosen", "🔀" to "a classification model, made for deciding", "!" to "too big for a decision model") }
        }
    }
    var stats by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    // One layout for every test's start (5.8.88, the Temperature test's): what it does and how long above, then the
    // wide ▶ with 📊 and ⓘ beside it (StartRow), 🌙 Tonight right under it. The time is measured, model by model (TestTime).
    val timeCtx = androidx.compose.ui.platform.LocalContext.current
    Text(
        (if (nas) "On the NAS: each" else "Each") + " model loads in turn and answers 18 questions; your models come back at the end." +
            if (chosenList.isEmpty()) "" else " " + TestTime.models(timeCtx, "decision", chosenList.map { it.id }).said() + ".",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    StartRow(start = {
        // ■ Stop while it runs (5.8.28), on the phone and when followed on the NAS.
        if (testing) StopAsking(
            "the decision test",
            "Models already through stay in 📊 Statistics; the one it is on isn't kept. Models loaded before are loaded back.",
            onStop = { t.stopDecisionTest() },
            text = "Stop the decision test",
        ) else OutlinedButton(
            onClick = { if (nas) t.decisionOnNas(chosenList, night = false) else t.phoneStart("The decision test") { t.decisionBatch(chosenList) } },
            enabled = chosenList.isNotEmpty() && !testing,
            modifier = Modifier.whyOff(off(chosenList.isEmpty() to "Pick models first.", testing to WhyOff.TESTING))
                .hint("Each model says, for 18 questions, how deeply to think about them"),
            // The app's own label (5.8.88): it was plain text and kept its words with Labels on "Pictograms only".
        ) { BtnLabel(/* shown beside: the Models button above says how many */ "Decision test: " + count(chosenList.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊", note = "All decision results so far, model by model") }
        // 🌙 Tonight beside them (5.8.114: it stood on a line of its own under the row). A to Z, the ⓘ last.
        TonightButton(onClick = { t.decisionOnNas(chosenList, night = true) }, enabled = chosenList.isNotEmpty(), whyNot = "Pick models first.")
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the decision test asks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the decision test asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (info) DecisionInfo { info = false }
    decision?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "decision"); QueueLink() }
        // A failed test: its likely fix as a button (5.8.21).
        if (Regex("(?i)failed|couldn't|can't|error").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    if (stats) DecisionStatsDialog(st) { stats = false }
}

/** 📊 Decision statistics: each model's latest result, ranked; then the last three tests. */
@Composable
internal fun DecisionStatsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.decisionHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val ids = st.tests.knownIds()
    val all = all0.filter { !installedOnly.value || it.id in ids || on(it.name) }
    // Asked as now (the question quoted, to rate); results from until 5.8.27 stand apart below: they don't compare.
    val latest = all.filter { it.current }.groupBy { it.id }.values.map { l -> l.maxBy { it.at } }.sortedWith(DecisionTest.RANK)
    val earlier = all.filter { !it.current }.groupBy { it.id }.values.map { l -> l.maxBy { it.at } }.sortedWith(DecisionTest.RANK)
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Decision statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (all.isEmpty()) Text("No decision test yet: tick the models above and tap Test.", style = MaterialTheme.typography.bodyMedium)
                else {
                    if (latest.isEmpty()) Text("No result asked the current way yet: run the test again.", style = MaterialTheme.typography.bodyMedium)
                    else StatsTable(
                        "Ranking", latest,
                        listOf(
                            StatCol<DecisionRecord>("Model", { it.name }, cap = NAME_CAP),
                            StatCol("Right", { "${it.right}/${it.asked}" }, { it.right.toDouble() / maxOf(1, it.asked) }),
                            StatCol("Answered instead", { if (it.kind == "classify") "—" else it.answered.toString() }, { if (it.kind == "classify") null else it.answered.toDouble() }, higherBetter = false),
                            StatCol("s per question", { if (it.medianSec.isNaN()) "—" else SpeedMath.f(it.medianSec) }, { it.medianSec }, higherBetter = false),
                            StatCol("NPU", { if (it.npu.isNaN()) "—" else "${Math.round(it.npu)}%" }, { it.npu }, higherBetter = false),
                            StatCol("Fits", { if (it.fits) "✓" else "too big" }),
                            StatCol("Easy to helper", { if (it.easySent < 0) "—" else "${it.easySent}/${it.asked / 3}" + if (it.wrongSent > 0) " (+${it.wrongSent})" else "" }),
                            // 5.8.116: the two further sets (a classification model only): right of all, what was lost in brackets, ✓ passed.
                            StatCol("Web and files", { if (it.routeAsked == 0) "—" else "${it.routeRight}/${it.routeAsked}" + (if (it.routeLost > 0) " (−${it.routeLost})" else "") + if (RouteCheck.passed(it.routeRight, it.routeAsked, it.routeLost)) " ✓" else "" }),
                            StatCol("Project search", { if (it.passAsked == 0) "—" else "${it.passRight}/${it.passAsked}" + (if (it.passLost > 0) " (−${it.passLost})" else "") + if (PassageCheck.passed(it.passRight, it.passAsked, it.passLost)) " ✓" else "" }),
                        ),
                        listOf(
                            StatSort("Best", DecisionTest.RANK),
                            StatSort("Fastest", compareBy<DecisionRecord> { if (it.medianSec.isNaN()) Double.MAX_VALUE else it.medianSec }),
                            StatSort("Smallest", compareBy<DecisionRecord> { if (it.npu.isNaN()) Double.MAX_VALUE else it.npu }),
                        ), centre = true,
                    )
                    val noted = latest.filter { it.misses != null || it.passMisses != null || it.routeMisses != null || it.trial != null }
                    if (noted.isNotEmpty()) {
                        Text("Missed questions", style = MaterialTheme.typography.titleMedium)
                        for (r in noted) {
                            Text(r.name, style = MaterialTheme.typography.labelLarge)
                            Text(r.missed().ifBlank { "None" }, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (earlier.isNotEmpty()) StatsTable(
                        "Until 5.8.27 (asked differently: not comparable)", earlier,
                        listOf(
                            StatCol<DecisionRecord>("Model", { it.name }, cap = NAME_CAP),
                            StatCol("Right", { "${it.right}/${it.asked}" }, { it.right.toDouble() / maxOf(1, it.asked) }),
                            StatCol("s per question", { if (it.medianSec.isNaN()) "—" else SpeedMath.f(it.medianSec) }, { it.medianSec }, higherBetter = false),
                            StatCol("NPU", { if (it.npu.isNaN()) "—" else "${Math.round(it.npu)}%" }, { it.npu }, higherBetter = false),
                        ),
                        listOf(StatSort("Best", DecisionTest.RANK)), centre = true,
                    )
                    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
                    val keep = all.map { it.at }.distinct().sortedDescending().take(3).toSet()
                    StatsTable(
                        "Last three tests", all.filter { it.at in keep }.sortedByDescending { it.at },
                        listOf(
                            StatCol<DecisionRecord>("When", { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                            StatCol("Model", { it.name }, cap = NAME_CAP),
                            StatCol("Right", { "${it.right}/${it.asked}" }),
                            StatCol("s per question", { if (it.medianSec.isNaN()) "—" else SpeedMath.f(it.medianSec) }),
                            StatCol("Took", { TestTime.took(it.took) }),
                            StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
                            // Old runs said (5.8.30): 5 of 18 beside 18 of 18 looked like a model changing overnight.
                            StatCol("Asked", { if (it.current) "as now" else "until 5.8.27" }),
                        ),
                        listOf(StatSort("Newest", compareByDescending<DecisionRecord> { it.at })),
                    )
                }
                MarksKey(
                    "🏆" to "the best of a column", "—" to "doesn't apply or not measured",
                    "✓" to "fits: at most ${DecisionTest.NPU_LIMIT.toInt()}% of the NPU",
                    "(+n)" to "harder questions it would send to the helper too",
                )
                Explain("Right: of 18 questions with a known depth (6 Low, 6 Medium, 6 High; 12 before 5.8.27). Answered instead (chat " +
                        "models): how often the model began to answer the question instead of rating it; those count as wrong. Until " +
                        "5.8.27 chat models got the bare question, and bigger ones answered it; now it is quoted for them to rate, so " +
                        "those earlier results stand apart. s per question: the median. NPU: its " +
                        "share when loaded; fits = at most ${DecisionTest.NPU_LIMIT.toInt()}%, as a decision model stays loaded beside " +
                        "the chat model. Easy to helper (classification models): how many of the easy questions (a third of them) it would send to " +
                        "the helper; (+n) harder ones it would send too, the mistake that counts. Missed questions: of each model's latest test, " +
                        "noted since 5.8.103 (on the NAS from agent 2.9.41). Ranked: fitting first, then right " +
                        "answers, time and size.")
            }
        },
        confirmButton = {
            StatsActions("Decision statistics", { DecisionTest.summary(latest) + DecisionTest.missed(latest).let { if (it.isBlank()) "" else "\n\nMissed questions:\n$it" } + if (earlier.isEmpty()) "" else "\n\nUntil 5.8.27 (asked differently: not comparable):\n" + earlier.joinToString("\n") { it.line() } }, all.isNotEmpty(), { st.tests.clearDecisionHistory() })
        },
    )
}

/** ⓘ What the decision test asks: the 18 questions with the depth each should get, how they are asked, the ranking. */
@Composable
internal fun DecisionInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("What the decision test asks") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("What it is for", style = MaterialTheme.typography.titleMedium)
                Text("With Thinking on Auto, a small model reads each message first and says how deeply the chat model should " +
                    "think about it: Low, Medium or High. The test finds the model that says it best and fastest.", style = MaterialTheme.typography.bodyMedium)
                Text("How a model is asked", style = MaterialTheme.typography.titleMedium)
                Text("A classification model (d3) gets the message and the three options, and gives each a share; unsure (its first " +
                    "choice under 60%), the deeper of its first two counts. A chat model gets the message as quoted material with " +
                    "\"Rate this message; do not answer it\" and must reply with one word. A reply without Low, Medium or High in it " +
                    "counts as \"answered instead of rating\": wrong. Thinking on Auto asks in exactly the same way.", style = MaterialTheme.typography.bodyMedium)
                Text("The ${DecisionTest.QUESTIONS.size} questions and the depth each should get", style = MaterialTheme.typography.titleMedium)
                for (level in DecisionTest.LEVELS) {
                    Text(level.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge)
                    for ((q, want) in DecisionTest.QUESTIONS) if (want == level) Text("• " + q.replace("\n", " "), style = MaterialTheme.typography.bodySmall)
                }
                Text("The ranking", style = MaterialTheme.typography.titleMedium)
                Text("First the models that fit beside the chat model (at most ${DecisionTest.NPU_LIMIT.toInt()}% of the NPU: the decision " +
                    "model stays loaded). Then the share of right answers, then the median time per question, then the smaller " +
                    "share of the NPU. For a classification model the statistics also show how many of the easy questions it would " +
                    "hand to the helper, and how many harder ones too: the mistake that counts.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {},
    )
}
