package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

// What the parts of the Tests page have in common (5.9.7; each had its own copy before): the models' list, the start
// row, the line under it, and the 📊 and ⓘ windows.

/** The models ticked for a test, kept as they are ticked ([kind]: "decision", "memory"…). */
internal class Picked(private val t: Tests, private val kind: String, first: List<String>) {
    var ids by mutableStateOf(first)
        private set

    fun set(l: List<String>) { ids = l; t.setTicked(kind, l) }
}

/** [otherwise]: the models ticked while none was chosen. Read again when the model list changes (5.8.28: opened before it arrived, the saved choice came up empty). */
@Composable
internal fun rememberPicked(t: Tests, kind: String, all: List<ModelInfo>, otherwise: () -> List<ModelInfo> = { emptyList() }): Picked =
    remember(all.map { it.id }) { Picked(t, kind, t.ticked(kind).filter { id -> all.any { it.id == id } }.ifEmpty { otherwise().map { it.id } }) }

/** A way to fill a test's list at one tap, beside "Clear the list". [why]: why it can't be used now. */
internal class PickWay(val name: String, val why: String? = null, val models: () -> List<ModelInfo>)

/**
 * "Models: 3 of 12 ▾": the models of a test. The list stays open while they are ticked. [most]: so many at most (0: any
 * number); [marks]: what the signs in the list mean; [row]: a model's line (ticked or not).
 */
@Composable
internal fun PickModels(
    pick: Picked, all: List<ModelInfo>, title: String, hint: String, locked: Boolean, marks: List<Pair<String, String>>,
    ways: List<PickWay> = emptyList(), most: Int = 0, none: String = "No chat model is on the Tiiny", row: @Composable (ModelInfo, Boolean) -> Unit,
) = Box {
    var open by remember { mutableStateOf(false) }
    val n = all.count { it.id in pick.ids }
    // A test on the NAS leaves the phone free: the next one can be chosen meanwhile (for 🌙 Tonight).
    OutlinedButton(onClick = { open = true }, enabled = !locked, modifier = Modifier.whyOff(off(locked to WhyOff.TESTING)).fillMaxWidth().hint(hint)) {
        Text("Models: " + (if (most > 0 && n == 0) "choose up to $most" else "$n of ${all.size}") + "  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        MenuTop(title) { open = false }
        if (all.isEmpty()) DropdownMenuItem(text = { Text(none) }, onClick = { open = false })
        for (w in (ways + PickWay("Clear the list") { emptyList() }).sortedBy { it.name.lowercase() }) DropdownMenuItem(
            text = { Text(w.name) }, enabled = w.why == null, modifier = Modifier.whyOff(w.why), onClick = { pick.set(w.models().map { it.id }) },
        )
        if (most > 0) HorizontalDivider()
        for (m in all) {
            val on = m.id in pick.ids
            val full = most > 0 && !on && n >= most
            WideMenuItem(
                text = { row(m, on) }, enabled = !full, modifier = Modifier.whyOff(off(full to "At most $most models: take one off first.")),
                onClick = { pick.set(if (on) pick.ids - m.id else pick.ids + m.id) },
            )
        }
        MarksKey(*marks.toTypedArray(), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

/**
 * A test's start, one layout for all (5.8.88): the wide ▶ (■ Stop while it runs), then 📊 Statistics, [tonight] and ⓘ, A to Z
 * with the ⓘ last. [why]: why it can't start; [stop]: what Stop keeps.
 */
@Composable
internal fun TestStart(
    label: String, running: Boolean, why: String?, hint: String, onStart: () -> Unit, what: String, stop: String, onStop: () -> Unit,
    stats: String, onStats: () -> Unit, info: String, onInfo: () -> Unit, tonight: @Composable () -> Unit,
) = StartRow(start = {
    if (running) StopAsking(what, stop, onStop = onStop, text = "Stop $what")
    else OutlinedButton(onClick = onStart, enabled = why == null, modifier = Modifier.whyOff(why).hint(hint)) {
        BtnLabel(/* shown beside: the Models button above says how many */ label, symbol = SIGN_PLAY)
    }
}) {
    TextButton(onClick = onStats) { BtnLabel("Statistics", symbol = "📊", note = stats) }
    tonight()
    IconButton(onClick = onInfo, modifier = Modifier.hint(info)) { Icon(Icons.Filled.Info, contentDescription = info, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** A test's line: its progress, then its result; in the NAS's queue with its state there. [fix]: words that bring a failed test's likely fix as a button (5.8.21). */
@Composable
internal fun TestLine(line: String?, st: StudioViewModel, kind: String, bar: Boolean = false, fix: String? = "failed|couldn't|can't|error") {
    if (bar && isRunning(line)) LinearProgressIndicator(Modifier.fillMaxWidth())
    line ?: return
    SignText(line, style = MaterialTheme.typography.bodyMedium)
    if (line.isQueued()) { NasJobState(st, kind); QueueLink() }
    if (fix != null && Regex("(?i)$fix").containsMatchIn(line)) NextStepButtons(line, analyse = true)
}

/** 📊 Statistics' "Installed on Tiiny": whether a model's results are shown. */
internal class ShownModels(val only: MutableState<Boolean>, private val ids: Set<String>, private val matches: (String) -> Boolean) {
    fun shows(name: String) = matches(name)
    fun shows(id: String, name: String) = !only.value || id in ids || matches(name)
}

@Composable
internal fun shownModels(st: StudioViewModel): ShownModels {
    val only = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    return ShownModels(only, st.tests.knownIds(), st.tests.installedMatcher(only.value))
}

/** A test's 📊 window: [any] results to share ([text]) and to clear. */
@Composable
internal fun StatsWindow(
    title: String, st: StudioViewModel, shown: ShownModels, onClose: () -> Unit, any: Boolean, text: () -> String, onClear: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) = TestWindow(onClose, 0.96f, 720.dp, { StatsTitle(title, st, shown.only, onClose) }, { StatsActions(title, text, any, onClear) }, content)

/** A test's ⓘ window: what it asks and does. */
@Composable
internal fun InfoWindow(title: String, onClose: () -> Unit, gap: Dp = Space.gap, content: @Composable ColumnScope.() -> Unit) =
    TestWindow(onClose, 0.92f, 640.dp, { ClosableTitle(onClose) { Text(title) } }, {}, content, gap)

@Composable
private fun TestWindow(
    onClose: () -> Unit, width: Float, most: Dp, title: @Composable () -> Unit, foot: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit, gap: Dp = Space.gap,
) = ScaledAlertDialog(
    scrollText = false, onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false),
    modifier = Modifier.fillMaxWidth(width).widthIn(max = most), title = title,
    text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap), content = content) },
    confirmButton = { foot() },
)
