package app.tiinyremote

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One column of a statistics table: its heading, width, the text of a row, and, for a column with a best value, the
 * number and whether higher or lower is better (the best gets 🏆).
 */
class StatCol<T>(
    val title: String,
    val width: Dp,
    val text: (T) -> String,
    val value: ((T) -> Double?)? = null,
    val higherBetter: Boolean = true,
)

/** A named order of the rows ("Best together"): the chip above the table. */
class StatSort<T>(val label: String, val comparator: Comparator<T>)

/** What a row's number is when it has none: never the best, last in any order. */
internal fun Double?.real(): Double? = this?.takeIf { !it.isNaN() }

/**
 * The statistics windows' table: chips to sort it, a heading row, one row per entry; the best value of each column
 * with a best (fastest, quickest, best grade) marked 🏆. It scrolls sideways on narrow screens.
 */
@Composable
fun <T> StatsTable(title: String, rows: List<T>, cols: List<StatCol<T>>, sorts: List<StatSort<T>>) {
    var sortAt by rememberSaveable(title) { mutableStateOf(0) }
    val sorted = sorts.getOrNull(sortAt)?.let { rows.sortedWith(it.comparator) } ?: rows
    // The best of each column (only when more than one row has a value: one alone isn't "best").
    val best = cols.map { c ->
        val v = c.value ?: return@map null
        val vals = rows.mapNotNull { v(it).real() }
        if (vals.size < 2) null else if (c.higherBetter) vals.max() else vals.min()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (sorts.size > 1) Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((i, s) in sorts.withIndex()) FilterChip(selected = sortAt == i, onClick = { sortAt = i }, label = { Text(s.label) })
        }
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row { for (c in cols) TableCell(c.title, c.width, bold = true) }
            HorizontalDivider()
            for (r in sorted) Row {
                for ((i, c) in cols.withIndex()) {
                    val top = best[i] != null && c.value?.invoke(r).real() == best[i]
                    TableCell(if (top) "🏆 " + c.text(r) else c.text(r), c.width, bold = top)
                }
            }
        }
    }
}

@Composable
internal fun TableCell(text: String, width: Dp, bold: Boolean = false) = Text(
    text,
    modifier = Modifier.width(width).padding(vertical = 3.dp, horizontal = 2.dp),
    style = MaterialTheme.typography.bodySmall,
    fontWeight = if (bold) FontWeight.Bold else null,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)
