@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.tiinyremote

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// The quality test: models, tasks and grader, the tests still to finish, the switches, statistics.

/** How many models one quality test takes (5.8.31: 12, was 9; the grader's room grows with them, see gradeRoom). */
internal const val QUALITY_MOST = 12

/** Four values in one, for a list of rows. */
internal data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/** The quality test: which models, who grades, start or stop, the latest result and 📊 Quality statistics. */
@Composable
internal fun QualitySection(s: UiState, st: StudioViewModel) {
    val t = st.tests
    val chatModels = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    // Who grades each task (taskGraders) is worked out from the models on the Tiiny.
    androidx.compose.runtime.SideEffect { t.knownModels = chatModels }
    val quality by t.quality.collectAsState()
    // Read again once the model list is there (5.8.28: opened before it arrived, the saved selection came up empty).
    var chosen by remember(chatModels.isEmpty()) { mutableStateOf(t.qualitySet().filter { id -> chatModels.any { it.id == id } }) }
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = quality?.startsWith("Testing") == true
    val history0 by t.qualityHistory.collectAsState()
    // 5.9.0: without the Science and Truth results (they have statistics of their own to copy): the newest 20 of
    // all three were copied here, each as "x/10 (graded by …)".
    val ownHistory = remember(history0) { history0.filter { !QualityMath.isApart(it.set) } }
    if (ownHistory.isNotEmpty()) CopyAsText(s, "Quality tests (newest first)") { qualityLines(ownHistory) }
    var graderTick by remember { mutableStateOf(0) }
    val ctx = LocalContext.current
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("quality", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    val tonight = remember(s.settings) { NightShift.tonight(ctx, s.settings) }
    val recMains = if (s.settings.showRecs) Recs.forTasks(Recs.tasksFor("chat")).map { it.id }.toSet() else emptySet()
    val freshSets by t.freshSets.collectAsState()
    var setId by remember(freshSets) { mutableStateOf(t.chosenTaskSet().id) }
    val set = t.taskSet(setId)
    // The Quick check (5.8.28: chosen here to run it again by hand) needs no grader: the app checks every answer.
    val quick = setId == QualityMath.QUICK
    // The same grader as the tests by themselves: the Reference's kept one, else the best model by quality so far.
    // For the Quick check a model stands in (the request needs one named; it grades nothing).
    val judge = remember(s.models, history0, setId, graderTick, chosen) {
        if (quick) chatModels.firstOrNull { it.id in chosen } ?: chatModels.firstOrNull() else t.graderFor(setId, s.models)
    }
    val history by t.qualityHistory.collectAsState()
    // ✓ / ?: has this model been graded on the chosen set of tasks?
    val gradedHere = remember(history, setId) { history.filter { it.set == setId && !it.average.isNaN() }.map { it.model }.toSet() }
    RunsOnChoice("quality", "Quality test", nasReady, shared = "the Science and Truth tests")
    Box {
        var pick by remember { mutableStateOf(false) }
        // A test on the NAS leaves the phone free: the next one can be chosen meanwhile (for 🌙 Tonight).
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models take the test, up to $QUALITY_MOST"), enabled = !testing || nas) {
            Text(
                "Models: " + (if (chosen.isEmpty()) "choose up to $QUALITY_MOST" else "${chosen.size} of ${chatModels.size}") + "  ▾",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
            MenuTop("Models for the test") { pick = false }
            // The list stays open (5.8.45: it closed, and had to be opened again to choose anew).
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { chosen = emptyList(); t.setQualitySet(chosen) })
            HorizontalDivider()
            for (m in chatModels) {
                val on = m.id in chosen
                WideMenuItem(
                    text = {
                        MarkedModel(m.testKey in gradedHere, on, m.name, marks = if (m.id in recMains) "\u00A0\u00A0👍" else "")
                    },
                    enabled = on || chosen.size < QUALITY_MOST, modifier = Modifier.whyOff(off((!on && chosen.size >= QUALITY_MOST) to "At most $QUALITY_MOST models: take one off first.")),
                    onClick = { chosen = if (on) chosen - m.id else chosen + m.id; t.setQualitySet(chosen) },
                )
            }
            MarksKey("✓" to "graded already on these tasks", "?" to "not yet", "☑" to "chosen", "👍" to "recommended", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
    // Which tasks: the Reference (fixed, comparable over months) or the current Quality set the best model wrote.
    SettingDropdown(
        "Tasks",
        t.taskSets().map { it.id to (it.title + if (it.id != QualityMath.REFERENCE && it.id != QualityMath.QUICK) " · by ${it.by}" else "") },
        setId,
    ) { setId = it; t.chooseTaskSet(it) }
    // The Reference keeps its grader, so its results compare over months; it can be changed here.
    if (setId == QualityMath.REFERENCE && judge != null) {
        GraderMenu("Reference graded by", t, s.models, judge, graderTick) { t.setReferenceGrader(it); graderTick++ }
        Explain("Kept, so Reference results compare over months. Another grader: Gaps (if on) grades the Reference results again by it.")
    }
    val latestInSet = remember(history, setId) {
        history.filter { it.set == setId }.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.toList()
    }
    val fresh by t.fresh.collectAsState()
    val writing = freshMaking(fresh) // 5.8.144: while the second model checks, too
    if (QualityMath.tooEasy(latestInSet)) ErrorLine(
        "Most models score 9 or more on these tasks: they no longer tell the models apart. A new, harder Quality set helps: Next Quality set, below.",
    )
    StaleNote(s, t, "quality")
    // How long, measured model by model (5.8.88, TestTime): until 5.8.87 a fixed sum that took every model for the same.
    val took = remember(chosen, set.id, judge?.id, quality) {
        TestTime.quality(ctx, set.id, chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }.map { it.testKey to it.loadsIn },
            set.tasks.size, if (quick) 0 else set.tasks.count { it.check.isBlank() }, judge?.testKey).said()
    }
    // Does a task of this set have a grader of its own (its writer)? Reckoned once per set and model list, not at every redraw.
    val ownGraders = remember(set.id, s.models, history, judge?.id) { judge != null && t.taskGraders(set, s.models).values.any { it.first.id != judge.id } }
    Text(
        when {
            quick && chosen.isEmpty() -> "Choose the models to check. Each answers the ${set.tasks.size} tasks with one right answer; the app checks them. No grader."
            quick -> (if (nas) "On the NAS: " else "") + "Each model answers the ${set.tasks.size} tasks with one right answer; the app checks them (no grader). " +
                took + "; it keeps going in the background, and your models are loaded back at the end."
            judge == null -> "No chat model on the Tiiny to grade the answers."
            chosen.isEmpty() -> "Choose the models to compare. Each answers the same ${set.tasks.size} tasks; then ${judge.name} grades them."
            else -> (if (nas) "On the NAS: " else "") + "Each model answers the same ${set.tasks.size} tasks; then " +
                // A Quality set's tasks are graded by the model that wrote each (5.8.114: the line named one grader for all).
                (if (ownGraders) "the model that wrote a task grades its answers (the others' by ${judge.name})"
                else "${judge.name} grades each task's answers") + " side by side, without knowing who wrote which" + (if (chosen.any { it == judge.id }) {
                    val j2 = t.secondGrader(s.models, judge, chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } })
                    j2?.let { "; its own answers by ${it.name}" } ?: ""
                } else "") + ". $took; " +
                "it keeps going in the background, and your models are loaded back at the end."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // One layout for every test's start (5.8.88, the Temperature test's): what it does and how long above, then the
    // wide ▶ with 📊 and ⓘ beside it (StartRow), 🌙 Tonight right under it.
    StartRow(start = {
        if (testing) StopAsking(
            "the quality test",
            "The answers and grades finished so far are kept; the rest can be asked again later. Models loaded before are loaded back.",
            onStop = { t.stopQualityTest(now = true) },
            text = "Stop the quality test",
        ) else OutlinedButton(
            onClick = {
                val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
                if (judge != null) {
                    val judge2 = if (quick) null else t.secondGrader(s.models, judge, models)
                    if (nas) t.qualityOnNas(models, judge, night = false, judge2 = judge2) else t.phoneStart(if (quick) "The quick check" else "The quality test") { t.qualityTest(models, judge, judge2 = judge2) }
                }
            },
            enabled = chosen.isNotEmpty() && judge != null,
            modifier = Modifier.whyOff(off(chosen.isEmpty() to "Pick models first.", (judge == null) to "No grader: pick one first.")).hint("Each chosen model answers the tasks in turn; a grader marks them"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ (if (quick) "Quick check" else "Quality test") + ": " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { results = true }) { BtnLabel("Statistics", symbol = "📊", note = "All quality results so far, model by model") }
        // 🌙 Tonight beside them (5.8.114: it stood on a line of its own under the row). A to Z, the ⓘ last.
        if (judge != null) TonightButton(
            onClick = {
                val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
                t.qualityOnNas(models, judge, night = true, judge2 = if (quick) null else t.secondGrader(s.models, judge, models))
            },
            enabled = chosen.isNotEmpty(), modifier = Modifier.whyOff(off(chosen.isEmpty() to "Pick models first.")),
        )
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the quality test asks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the quality test asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    quality?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "quality"); QueueLink() }
        // A failed test: its likely fix as a button (5.8.21).
        if (Regex("(?i)failed|couldn't|can't|error|stopped").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    // The recent tests' missing answers and grades: asked again on their own, for the models you mark; the rest kept.
    val incomplete by t.incomplete.collectAsState()
    val nasQueue by st.nasQueue.collectAsState()
    // (A Science run to finish stands in the Science test's part since 5.8.153.)
    if (!testing || nas) for (lq in incomplete.filter { !QualityMath.isApart(it.raw.set) }) IncompleteQuality(lq, s, t, nas, tonight, t.againJob(lq.at, nasQueue))
    // The next Quality set (5.9.2): in a part of its own under the test. Its buttons and the Writer stood between the
    // test's choices and its start, the buttons above the Writer they go by.
    SubFold("quality_next", "Next Quality set", if (writing) "Being written…" else fresh?.lineSequence()?.firstOrNull()?.take(90) ?: "Who writes it, and when", openNow = writing) {
        // The Quality set is written by the best model by quality (not the fastest).
        val writer = remember(history, s.models) { t.bestModel(s.models) }
        // Greyed out while a tap would write nothing (5.8.55), with the reason on a long press; lit again when a task is due
        // or a Writer with Whole set is chosen (picked counts those choices, made just below).
        var picked by remember { mutableStateOf(0) }
        val nothing = remember(history, s.models, picked) { t.freshNothing(s.models) }
        // Who writes the next set: automatic (task by task), or any chat model on the Tiiny, for the whole set or only
        // for ties. Since 5.8.128 every one can be chosen, by result as in the grader menus (grade, Translate mark): until
        // then only 1st and 2nd place (3rd when close) of the newest set, so on 27 Dec 2026 one faulty task kept
        // DaisyRose and Arete out of the menu.
        val noGrades = remember(history, s.models) { t.hardestGraded(s.models) == null }
        val candidates = remember(s.models) { t.testable(s.models) }
        if (candidates.isNotEmpty()) {
            var chosen by remember(candidates) { mutableStateOf(t.freshWriter(s.models)) }
            var whole by remember { mutableStateOf(t.freshWhole()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    val options = remember(history, s.models, chosen?.id) { listOf("" to WRITER_AUTO) + t.graderOptions(s.models, chosen?.id.orEmpty()) }
                    SettingDropdown("Writer", options, chosen?.id.orEmpty(), shown = { chosen?.name ?: WRITER_AUTO }) { id ->
                        chosen = candidates.firstOrNull { it.id == id }
                        t.setFreshWriter(chosen?.id.orEmpty()); picked++
                    }
                }
                Spacer(Modifier.width(Space.gap))
                Text("Whole set", style = MaterialTheme.typography.bodySmall)
                Switch(checked = whole && chosen != null, enabled = chosen != null, modifier = Modifier.whyOff(off((chosen == null) to "Pick the writer first.")), onCheckedChange = { whole = it; t.setFreshWhole(it); picked++ })
            }
            Text(
                when {
                    chosen == null -> "Each task is written anew by the model best at it; a task whose writer is still the best stays, and one written anew rests until the automatic renewal ($FRESH_DAYS days). For the translation task the best is the best in the Translate test."
                    whole -> "${chosen!!.name} writes every task of the next set and grades them; its own answers by the second best."
                    else -> "Task by task as usual; ${chosen!!.name} writes where there's no clear best (a tie, or the first set)."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // What a tap would do now, by the grades as they stand (always shown: it's the answer to "what will this write?").
            if (writer != null) {
                val say = remember(history, s.models, chosen, whole) { t.freshSay(writer, s.models) }
                Text((if (noGrades) "No installed model has a Quality result yet, so the menu has no grades to go by. " else "") + say, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (writer != null) androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76: it was clipped on a narrow phone)
            TextButton(onClick = { t.makeFreshSet(writer, night = false) }, enabled = !writing && !testing && nothing == null,
                modifier = Modifier.whyOff(off(writing to "Writing a set already…", testing to WhyOff.TESTING, (nothing != null) to (nothing ?: "")))) { BtnLabel("New Quality set", symbol = "✦", note = "A model writes fresh tasks, so the test doesn't wear out") }
            TonightButton(onClick = { t.makeFreshSet(writer, night = true) }, enabled = !writing && nothing == null,
                modifier = Modifier.whyOff(off(writing to "Writing a set already…", (nothing != null) to (nothing ?: ""))))
        }
        fresh?.let { SignText(it, style = MaterialTheme.typography.bodySmall); if (it.isQueued()) { NasJobState(st, "fresh"); QueueLink() } }
        // Written on the phone: a stop of its own (it had none; the model wrote on for minutes).
        // 5.8.144: while the second model checks, too. Until then the button went away as the check began.
        if (freshMaking(fresh)) StopAsking(
            "writing the new Quality set",
            "Tasks already written whole are kept; the one being written isn't. Models loaded before are loaded back.",
            onStop = { t.stopFresh() },
            text = "Stop writing the set",
        )
    }
    if (results) QualityResultsDialog(st) { results = false }
    if (info) QualityTasksInfo(set) { info = false }
}

/**
 * One quality test still missing answers or grades: which, a chip per model with missing answers (all marked at first),
 * and "Ask only these again" for the marked ones (or Tonight); ✕ forgets it. Answers are independent of each other, so
 * asking some again later doesn't bias them; a task with a new answer is graded again with all its answers side by
 * side, by the same grader, so its grades stay comparable within the test.
 */
@Composable
internal fun IncompleteQuality(lq: Tests.LastQuality, s: UiState, t: Tests, nas: Boolean, tonight: Boolean, queued: NasAgent.NasJob?) {
    val (answers, grades) = remember(lq) { QualityMath.missing(lq.raw, t.taskSet(lq.raw.set).tasks) }
    // Prompt enhancers aren't asked again: they rewrite prompts instead of answering them (their chips stay off).
    val (models, grader) = t.modelsOf(lq, s.models.filter { it.isChat })
    val tasks = t.taskSet(lq.raw.set).tasks
    val selfGraded = remember(lq) { QualityMath.selfGraded(lq.raw, tasks) }
    val second = if (selfGraded && grader != null) t.judge2Of(lq, s.models.filter { it.isChat }, grader) else null
    val missingBy = answers.map { it.first }.distinct()
    var marked by remember(lq.at) { mutableStateOf(missingBy.filter { n -> models.any { it.testKey == n } }.toSet()) }
    // Grades only (no answer missing): the test's models as they were, for the grader to see all answers.
    val ask = if (missingBy.isEmpty()) models else models.filter { it.testKey in marked }
    val fmt = java.text.SimpleDateFormat(DAY_TIME, SCREEN)
    val missing = listOfNotNull(
        answers.takeIf { it.isNotEmpty() }?.let { "${count(it.size, "answer")}" },
        grades.takeIf { it.isNotEmpty() }?.let { "${count(it.size, "grade")}" },
    ).joinToString(" and ")
    Row(verticalAlignment = Alignment.Top) {
        ErrorLine(
            "The test of ${fmt.format(java.util.Date(lq.at))} (${t.taskSet(lq.raw.set).title}) " + listOfNotNull(
                missing.ifBlank { null }?.let {
                    "is missing $it; a missing answer has no grade (it isn't counted) until asked again" + if (missingBy.isNotEmpty()) ". Mark the models to ask." else "."
                },
                if (QualityMath.isScience(lq.raw.set)) "An answer without a readable ANSWER line counts as missing; a wrong one isn't asked again, nor one that reached the length limit without a result (not solved)." else null,
                if (selfGraded) "${lq.raw.judgeName} graded its own answers" + (second?.let { "; ${it.name} can grade them, from the answers kept." } ?: ".") else null,
            ).joinToString(" "), Modifier.weight(1f),
        )
        // Forgotten, its kept answers are gone (nothing can be asked or graded again): two taps.
        ClearX(true, onClear = { t.forgetIncomplete(lq.at) }, what = "forget this test")
    }
    // Already asked again (queued or running on the NAS): said, and not offered a second time.
    if (queued != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SignText(
                (if (queued.status == "running") "Being asked again on the NAS now" else "Asked again: in the NAS queue" +
                    if (queued.whenToRun == "night") " (🌙 tonight)" else "") + ".",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            )
            QueueLink()
        }
        return
    }
    if (missingBy.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        for (name in missingBy) {
            val n = answers.count { it.first == name }
            FilterChip(
                selected = name in marked,
                onClick = { marked = if (name in marked) marked - name else marked + name },
                label = { Text("$name ($n)") },
                enabled = models.any { it.testKey == name }, modifier = Modifier.whyOff(off(models.none { it.testKey == name } to "Not on your Tiiny any more.")).hint("Mark this model, to ask it again for what it missed"),
            )
        }
    }
    // Only the grader's own answers to grade (nothing missing): by the second grader, nothing asked again.
    if (missing.isEmpty() && selfGraded) {
        if (second != null && grader != null) androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76: it was clipped on a narrow phone)
            TextButton(onClick = { if (nas) t.qualityOnNas(emptyList(), grader, night = false, again = lq, judge2 = second) else t.phoneStart("The grading") { t.qualityTest(emptyList(), grader, lq, second) } }) {
                BtnLabel(/* shown beside: the line above names it */ "Grade them by ${second.name}", symbol = SIGN_REFRESH, note = "The grader's own answers, graded by a second model")
            }
            TonightButton(onClick = { t.qualityOnNas(emptyList(), grader, night = true, again = lq, judge2 = second) })
        }
        return
    }
    androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76)
        TextButton(onClick = {
            if (grader != null) {
                val judge2 = t.judge2Of(lq, s.models.filter { it.isChat }, grader)
                if (nas) t.qualityOnNas(ask, grader, night = false, again = lq, judge2 = judge2) else t.phoneStart("The " + QualityMath.testName(lq.raw.set).lowercase()) { t.qualityTest(ask, grader, lq, judge2) }
            }
        }, enabled = grader != null && ask.isNotEmpty(), modifier = Modifier.whyOff(off((grader == null) to "No grader: pick one first.", ask.isEmpty() to "Mark answers to ask again first."))) { BtnLabel("Ask only these again", symbol = SIGN_REFRESH, note = "Only the marked models answer what they missed") }
        if (grader != null) TonightButton(onClick = { t.qualityOnNas(ask, grader, night = true, again = lq, judge2 = t.judge2Of(lq, s.models.filter { it.isChat }, grader)) }, enabled = ask.isNotEmpty(), whyNot = "Mark answers to ask again first.")
    }
}

/** The Writer menu's first line: each task by the model best at it. */
internal const val WRITER_AUTO = "Automatic (task by task)"
