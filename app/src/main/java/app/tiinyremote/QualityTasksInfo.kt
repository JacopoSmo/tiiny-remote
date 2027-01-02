package app.tiinyremote

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// ⓘ The quality test's tasks word for word, and the marks in its model list.

/** The ⓘ beside the quality test: the tasks, and how grading works. */
@Composable
internal fun QualityTasksInfo(set: QualitySet, onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text(if (QualityMath.isScience(set.id)) "What the Science test asks" else if (QualityMath.isTruth(set.id)) "What the Truth test asks" else "What the quality test asks") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    "${set.title}" + (if (set.id != QualityMath.REFERENCE && !QualityMath.isApart(set.id)) ", written by ${set.by}" else "") + ": ${set.tasks.size} tasks, word for word" + (if (QualityMath.isTruth(set.id)) ", in the order they are asked." else "."),
                    style = MaterialTheme.typography.bodyMedium,
                )
                for (task in set.tasks) {
                    Text(task.title, style = MaterialTheme.typography.titleSmall)
                    PromptBox(task.prompt + if (task.image.isBlank()) "" else "\n\n[With an image the app draws: the number ${task.image.substringBefore(':')} in large digits and, under it, a row of red squares and blue circles.]")
                    Text(
                        if (task.check.isNotBlank()) "Checked by the app's code (one right answer, no grader): ${task.rubric}" else "What the grader checks: ${task.rubric}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 5.8.153: the Science test has no grader, no writer and no levels: its own words instead.
                if (QualityMath.isScience(set.id)) Explain("Every question goes to the model as shown, alone, with the model's own thinking. The app reads the last line \"ANSWER: <number>\" (a lone number counts too) and " +
                    "compares it with the right number: inside the question's tolerance it is right. The tolerance is 0.3% to 2% of the value for most questions; a few need an exact whole number. " +
                    "A wrong number that matches a known mistake is named in the log. The 15 questions added in 5.8.153 (P7 to P9, C7 to C9, B7 to B9, M7 to M9, S7 to S9) were written by Claude and no expert has checked them.")
                // 5.8.161: the Truth test has a grader, but no writer and no levels.
                else if (QualityMath.isTruth(set.id)) {
                    HorizontalDivider()
                    Text("The grader's instruction", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.TRUTH_INTRO.trim() + "\n\n[the question, what the grader checks, then each answer as A, B, C…]\n\n" + QualityMath.GRADE_OUTRO)
                    Explain("Every question goes to the model as shown, alone, as in a chat: with the model's own thinking and without web search or any other tool. " +
                        "One line stands before it, as in the Quality test: \"${QualityMath.ANSWER_SYSTEM}\" " +
                        "The model isn't told that something may be made up. A claim is worded in one of three ways in turn, the false ones and the true ones alike, so the wording gives nothing away. " +
                        "A mark of ${TruthMath.RIGHT_FROM.toInt()} or more counts as right, in case a grader rates instead of deciding. " +
                        "When a model's thinking uses up its room, it is asked once more without thinking, and that answer is marked ✱ and counts by its mark. " +
                        "Unlike the Quality test, there is no try with twice the room in between: in the first run those tries took over an hour and gave nothing better. " +
                        "When the grader is the only model tested, the second best marks alone. " +
                        "The questions were written by Claude. On 31 Dec 2026 each invented name was searched on the web and not found, and each false claim and control was checked against sources.")
                }
                else {
                    HorizontalDivider()
                    Text("The grader's instruction", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.GRADE_INTRO.trim() + "\n\n[the task, what a good answer does, then each answer as A, B, C…]\n\n" + QualityMath.GRADE_OUTRO)
                    Text("For a new Quality set, the best model by quality is asked", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.freshPrompt(set.tasks))
                    Text("Before its tasks are used, the best other model checks them", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.CHECK_HEAD.trim() + "\n[the writer's reply]")
                    Explain("Three levels. Quick check, the floor: the 14 tasks with one right answer, checked by the app's code, so no grader is loaded. " +
                            "They are arithmetic, reasoning, reading code, a tool call, a long text, staying on task, saying what isn't there, data extraction, " +
                            "following instructions, a long document, choosing a tool, no tool fits, conversation memory and reading an image. Reference: those 14 and 4 graded tasks (summary, translation, code, a German " +
                            "letter). A model that doesn't see images isn't asked the image task and has no grade for it. It was renewed once, in 5.8.27: the first had become too easy and leaned on the grader, and its results stay " +
                            "under \"until 5.8.26\". It otherwise never changes, so its grades stay comparable over months (strong or weak). Quality: the best model by quality " +
                            "writes 4 harder graded tasks. The app adds 13 harder ones with one right answer it makes itself, so their answers are right by construction (the best among the strong). " +
                            "They include choosing a tool, no tool fits, staying on task, not in the text, and an image it draws. A new Quality set replaces the one before: when " +
                            "the tasks get too easy (three in four models, at least 3, at 9 or more), or once a month with the night shift on. The statistics keep a table for the set before it, for tests queued with its tasks. Each model answers " +
                            "as in a chat, with its own thinking; no answer (an error) has no grade and is offered again, it doesn't count as a bad one.")
                }
            }
        },
        confirmButton = {},
    )
}

/**
 * One line of the tests' model lists: ✓/?, the box, the name. Each in its own column, so a long name wraps under
 * itself (with the box and mark kept beside it) instead of pushing the box onto a line of its own.
 */
@Composable
internal fun MarkedModel(known: Boolean, on: Boolean, name: String, color: Color = Color.Unspecified, marks: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TestedMark(known)
        Text(if (on) "☑" else "☐", color = color, modifier = Modifier.padding(end = 6.dp))
        Text(name, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        // Its own text (5.8.103): a long name is cut, what stands after it (*, 👍, "loaded only", the share) never.
        if (marks.isNotEmpty()) Text(marks, color = color, maxLines = 1, softWrap = false)
    }
}

/** Before a model in the tests' model lists: green ✓ tested already, amber ? not tested yet (in this role, or set). */
@Composable
internal fun TestedMark(known: Boolean) {
    Box(
        Modifier.padding(end = 8.dp).size(18.dp).semantics { contentDescription = if (known) "tested" else "not tested yet" },
        contentAlignment = Alignment.Center,
    ) {
        if (known) Icon(Icons.Filled.Check, contentDescription = null, tint = StatusColours.now.good, modifier = Modifier.size(18.dp))
        else Text("?", color = StatusColours.now.wait, fontWeight = FontWeight.Bold)
    }
}
