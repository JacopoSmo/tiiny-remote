package app.tiinyremote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Share

/**
 * One column of a statistics table: its heading, the text of a row (the column is as wide as its widest cell), and, for a column with a best value, the
 * number and whether higher or lower is better (the best gets 🏆). [cap]: at most that many characters show (model
 * names: 25, the rest as "…"); sorting still goes by the whole text.
 */
class StatCol<T>(
    val title: String,
    val text: (T) -> String,
    val value: ((T) -> Double?)? = null,
    val higherBetter: Boolean = true,
    val cap: Int = 0,
    /** Rows that can be the best of the column (the others show and sort by their number, but get no 🏆). */
    val counts: (T) -> Boolean = { true },
    /** What a tap on a row's cell says (5.8.127): a heading and a text; null: nothing to say, the cell isn't tappable. */
    val tap: ((T) -> Pair<String, String>?)? = null,
) {
    /** The row's text as shown: cut to [cap] characters, the last of them "…". */
    fun shown(row: T): String = text(row).let { t ->
        if (cap < 2 || cap >= t.length) return t
        // Not halfway through an emoji (a pair of UTF-16 halves).
        val keep = if (Character.isHighSurrogate(t[cap - 2])) cap - 2 else cap - 1
        t.take(keep) + "…"
    }
}

/** At most this many characters of a model's name show in a statistics table. */
const val NAME_CAP = 25

/** A heading as shown: "t/s" and the like stay whole on one line (word joiners around the slash). */
private fun headText(t: String) = t.replace("/", "\u2060/\u2060")

/** A named order of the rows ("Best together"): the chip above the table. */
class StatSort<T>(val label: String, val comparator: Comparator<T>)

/** What a row's number is when it has none: never the best, last in any order. */
internal fun Double?.real(): Double? = this?.takeIf { !it.isNaN() }

/**
 * What the marks in a table or a list mean. Always shown (5.8.44): it stood in the grey explanations, which can be
 * switched off, and a ◆ or ✱ beside a grade meant nothing without it.
 */
@Composable
fun MarksKey(vararg marks: Pair<String, String>, modifier: Modifier = Modifier) {
    SignText(
        "Marks:  " + marks.joinToString("   ·   ") { "${it.first} ${it.second}" }, modifier = modifier,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * The statistics windows' table: chips to sort it, a heading row, one row per entry; the best value of each column
 * with a best (fastest, quickest, best grade) marked 🏆. It scrolls sideways on narrow screens.
 */
@Composable
fun <T> StatsTable(
    title: String, rows: List<T>, cols: List<StatCol<T>>, sorts: List<StatSort<T>>, centre: Boolean = false,
    /** The order it opens in: the chips stand A to Z (5.8.112), so the first isn't always the one to start with. */
    start: Int = 0,
) {
    // [centre]: results centred in their columns; model names (columns with a cap) stay at the left.
    fun centred(i: Int) = centre && cols[i].cap == 0
    var sortAt by rememberSaveable(title) { mutableStateOf(start) }
    // A tapped heading sorts by that column (-1: a chip's order instead); tapped again, the other way round.
    var byCol by rememberSaveable(title) { mutableStateOf(-1) }
    var flipped by rememberSaveable(title) { mutableStateOf(false) }
    // A tapped cell that has something to say (a grader's reason for a mark, 5.8.127).
    var said by remember { mutableStateOf<Pair<String, String>?>(null) }
    said?.let { (head, text) ->
        ScaledAlertDialog(onDismissRequest = { said = null }, confirmButton = {},
            title = { ClosableTitle({ said = null }) { Text(head, style = MaterialTheme.typography.titleMedium) } }, text = { Text(text) })
    }
    val sorted = cols.getOrNull(byCol)?.let { c -> rows.sortedWith(columnOrder(c, flipped)) }
        ?: sorts.getOrNull(sortAt)?.let { rows.sortedWith(it.comparator) } ?: rows
    // The best of each column (only when more than one row has a value: one alone isn't "best").
    val best = cols.map { c ->
        val v = c.value ?: return@map null
        val vals = rows.filter(c.counts).mapNotNull { v(it).real() }
        if (vals.size < 2) null else if (c.higherBetter) vals.max() else vals.min()
    }
    // Each column as wide as its widest cell (names and numbers are never cut); the heading may take more lines.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cellStyle = MaterialTheme.typography.bodySmall
    // Measured once per set of rows and columns (not on every recomposition or sort tap).
    val widthsPx = remember(rows, best, density, cellStyle, cols.map { it.title to it.cap }) { cols.mapIndexed { i, c ->
        fun w(t: String, bold: Boolean) = measurer.measure(t, cellStyle.copy(fontWeight = if (bold) FontWeight.Bold else null), softWrap = false, maxLines = 1).size.width
        val cells = rows.maxOfOrNull { r ->
            val top = best[i] != null && c.counts(r) && c.value?.invoke(r).real() == best[i]
            w(if (top) "🏆 " + c.shown(r) else c.shown(r), top)
        } ?: 0
        // The heading: its longest word, or half of it on two lines, plus room for the sort arrow.
        val words = headText(c.title + " ▼").split(' ').filter { it.isNotEmpty() }
        val head = maxOf(words.maxOf { w(it, true) }, w(headText(c.title + " ▼"), true) / 2)
        maxOf(cells, head)
    } }
    val widths = widthsPx.map { with(density) { it.toDp() } + CELL_PAD * 2 + 2.dp }
    // A heading on more than one line is centred over its column; one on a single line starts at the left, as the cells.
    fun headOneLine(i: Int, t: String) =
        measurer.measure(headText(t), cellStyle.copy(fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1).size.width <= widthsPx[i]
    Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (sorts.size > 1) Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((i, s) in sorts.withIndex()) FilterChip(selected = byCol < 0 && sortAt == i, onClick = { sortAt = i; byCol = -1 }, label = { Text(s.label) }, modifier = Modifier.hint("Order the table this way"))
        }
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.Bottom) {
                for ((i, c) in cols.withIndex()) {
                    val arrow = if (byCol != i) "" else if (flipped) " ▲" else " ▼"
                    TableCell(
                        headText(c.title + arrow), widths[i], bold = true, lines = 3,
                        centred = centred(i) || !headOneLine(i, c.title + arrow),
                        modifier = Modifier.clickable {
                            if (byCol == i) flipped = !flipped else { byCol = i; flipped = false }
                        },
                    )
                }
            }
            HorizontalDivider()
            for (r in sorted) Row {
                for ((i, c) in cols.withIndex()) {
                    val top = best[i] != null && c.counts(r) && c.value?.invoke(r).real() == best[i]
                    val says = c.tap?.invoke(r)
                    TableCell(if (top) "🏆 " + c.shown(r) else c.shown(r), widths[i], bold = top, centred = centred(i),
                        modifier = if (says == null) Modifier else Modifier.clickable { said = says })
                }
            }
        }
    }
}

/**
 * A column's order: numbers best first (highest, or lowest where lower is better), text A–Z; [flipped] the other way
 * round. Rows without a number go last either way.
 */
internal fun <T> columnOrder(c: StatCol<T>, flipped: Boolean): Comparator<T> {
    val v = c.value
    if (v != null) {
        val bestFirst = Comparator<T> { a, b ->
            val x = v(a).real()
            val y = v(b).real()
            when {
                x == null && y == null -> 0
                x == null -> 1
                y == null -> -1
                c.higherBetter -> y.compareTo(x)
                else -> x.compareTo(y)
            }
        }
        if (!flipped) return bestFirst
        return Comparator { a, b ->
            val x = v(a).real()
            val y = v(b).real()
            if (x == null || y == null) bestFirst.compare(a, b) else bestFirst.compare(b, a)
        }
    }
    // Text, and numbers written as text ("9.7", "—"): compared as numbers where both are, else A–Z.
    // Only a whole cell that is a number ("9.7", "12 s", "15%", "1.8×"); "DaisyRose-27B" is text.
    val whole = Regex("""^\s*(?:🏆\s*)?(-?\d+(?:\.\d+)?)\s*(?:s|%|×|x|\*)?\s*$""")
    val num = { t: T -> whole.find(c.text(t).replace(',', '.'))?.groupValues?.get(1)?.toDoubleOrNull() }
    // Numbers first (by value), then text A–Z: one consistent order (a mixed comparison could break the sort).
    // Flipped: the values turn round, but cells without a value ("—") stay at the end, as for number columns.
    val values = compareBy<T>({ num(it) }, { c.text(it).lowercase() })
    return compareBy<T> { num(it) == null && c.text(it).trim() in setOf("", "—", "-") }
        .then(compareBy<T> { num(it) == null }.let { if (flipped) it.reversed() else it })
        .then(if (flipped) values.reversed() else values)
}

private val CELL_PAD = 2.dp

/** A table cell, as wide as its column's widest cell (StatsTable measures them); headings may wrap ([lines]). */
@Composable
internal fun TableCell(text: String, width: Dp, bold: Boolean = false, lines: Int = 1, centred: Boolean = false, modifier: Modifier = Modifier) = Text(
    text,
    modifier = modifier.width(width).padding(vertical = 3.dp, horizontal = CELL_PAD),
    style = MaterialTheme.typography.bodySmall,
    fontWeight = if (bold) FontWeight.Bold else null,
    maxLines = lines,
    textAlign = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null,
    softWrap = lines > 1,
    overflow = TextOverflow.Clip,
)

/**
 * The same two at the foot of every statistics window: Share (as text) and Clear history (asks first: red, tap
 * again). The window's ✕ is in its title.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun StatsActions(title: String, text: () -> String, canClear: Boolean, onClear: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        if (canClear) DangerButton("Clear history", onClick = onClear, twice = true, note = "Delete these kept results; tap twice")
        TextButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Tiiny Remote: $title")
                .putExtra(android.content.Intent.EXTRA_TEXT, "Tiiny Remote: $title\n\n" + text())
            ctx.startActivity(android.content.Intent.createChooser(send, title).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send this table as text to another app") }
    }
}

/** Statistics' title with the "Installed on Tiiny" switch beside it (one setting for Speed and Quality statistics). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun StatsTitle(title: String, st: StudioViewModel, installedOnly: androidx.compose.runtime.MutableState<Boolean>, onClose: () -> Unit) {
    ClosableTitle(onClose) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.gap),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
            androidx.compose.material3.FilterChip(
                selected = installedOnly.value,
                onClick = { installedOnly.value = !installedOnly.value; st.tests.setStatsInstalledOnly(installedOnly.value) },
                label = { Text("Installed on Tiiny") }, modifier = Modifier.hint("Only models installed on your Tiiny now")
            )
        }
    }
}

/** Statistics show only models installed on the Tiiny (ranks counted among them); the others stay stored. */
internal fun Tests.statsInstalledOnly(): Boolean = prefs.getBoolean("stats_installed", false)

internal fun Tests.setStatsInstalledOnly(on: Boolean) = prefs.edit().putBoolean("stats_installed", on).apply()

/** Whether a result's model name is shown: always, or [only] when it's installed (by test name, name or id). */
internal fun Tests.installedMatcher(only: Boolean): (String) -> Boolean {
    if (!only) return { true }
    val keys = (installedModels + knownModels).flatMap { listOf(it.testKey, it.name, it.id, it.id.substringAfterLast('/')) }.filter { it.isNotBlank() }.toSet()
    return { n -> n in keys || n.substringAfterLast('/') in keys }
}
