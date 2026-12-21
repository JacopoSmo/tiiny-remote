package app.tiinyremote

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Where ⤒ and ⤓ go in a page that scrolls as one piece (5.8.67): to the section start above or below, by the starts
 * the page knows ([marks], in scroll pixels); without any, nine tenths of a screen.
 */
object JumpMath {
    /** A few pixels' slack: a start just landed on counts as "here", so the next press goes on to the one before. */
    const val SLACK = 8

    fun up(value: Int, marks: List<Int>, viewport: Int): Int =
        if (marks.isEmpty()) (value - viewport * 9 / 10).coerceAtLeast(0)
        else marks.filter { it < value - SLACK }.maxOrNull()?.coerceAtLeast(0) ?: 0

    fun down(value: Int, max: Int, marks: List<Int>, viewport: Int): Int =
        if (marks.isEmpty()) (value + viewport * 9 / 10).coerceAtMost(max)
        else marks.filter { it > value + SLACK }.minOrNull()?.coerceAtMost(max) ?: max
}

/**
 * ⤒ ⤓ at the bottom right of a long page (5.8.67; Chat alone had such buttons before, each with one press). One press:
 * one section up or down ([what] names it in the long-press note). Two quick presses: to the top or to the end. Each
 * shows only while there is something in its direction. To tell two presses from one, a single press acts after the
 * double-press time (about 0.3 s).
 */
@Composable
fun BoxScope.JumpButtons(
    canUp: Boolean, canDown: Boolean, what: String, lift: Dp = 0.dp,
    onUp: suspend () -> Unit, onTop: suspend () -> Unit, onDown: suspend () -> Unit, onBottom: suspend () -> Unit,
) {
    if (!canUp && !canDown) return
    val scope = rememberCoroutineScope()
    Column(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp + lift), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        if (canUp) JumpButton("⤒", "Up: one $what. Press twice quickly: to the top", { scope.launch { onUp() } }, { scope.launch { onTop() } })
        if (canDown) JumpButton("⤓", "Down: one $what. Press twice quickly: to the end", { scope.launch { onDown() } }, { scope.launch { onBottom() } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun JumpButton(sign: String, note: String, onOnce: () -> Unit, onTwice: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape, color = MaterialTheme.colorScheme.secondaryContainer, shadowElevation = 3.dp,
        modifier = Modifier.size(40.dp).hint(note).clip(shape).combinedClickable(onClick = onOnce, onDoubleClick = onTwice),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(sign, style = MaterialTheme.typography.titleMedium) }
    }
}

/**
 * For a list that draws only what is on screen: a section is one of its items (a message, a log entry, a result).
 * [canDown]: the page's own answer to "is there more below" (Chat's, which counts a streaming answer's end);
 * [onMoved]: said before each move (true: upwards); [toBottom]: the page's own way to its end.
 */
@Composable
fun BoxScope.JumpButtons(
    list: LazyListState, what: String, lift: Dp = 0.dp, canDown: Boolean? = null,
    onMoved: (up: Boolean) -> Unit = {}, toBottom: (suspend () -> Unit)? = null,
) {
    val up by remember(list) { derivedStateOf { list.canScrollBackward } }
    val down by remember(list) { derivedStateOf { list.canScrollForward } }
    suspend fun bottom() {
        onMoved(false)
        if (toBottom != null) return toBottom()
        val last = list.layoutInfo.totalItemsCount - 1
        if (last < 0) return
        list.animateScrollToItem(last)
        list.scrollBy(1_000_000f) // the end of a tall last item too
    }
    JumpButtons(
        up, canDown ?: down, what, lift,
        onUp = {
            // Partway down an item: to where it starts; at its start: to the one before.
            list.layoutInfo.visibleItemsInfo.firstOrNull()?.let { first ->
                onMoved(true)
                list.animateScrollToItem(if (first.offset < -JumpMath.SLACK) first.index else (first.index - 1).coerceAtLeast(0))
            }
        },
        onTop = { onMoved(true); list.animateScrollToItem(0) },
        onDown = {
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull()
            val next = (first?.index ?: 0) + 1
            if (first == null || next > list.layoutInfo.totalItemsCount - 1) bottom() else { onMoved(false); list.animateScrollToItem(next) }
        },
        onBottom = { bottom() },
    )
}

/**
 * For a page that scrolls as one piece: [marks] gives the section starts in scroll pixels (Code's messages, Translate's
 * result); none: one press moves nine tenths of a screen.
 */
@Composable
fun BoxScope.JumpButtons(
    scroll: ScrollState, what: String, lift: Dp = 0.dp, marks: () -> List<Int> = { emptyList() }, onMoved: (up: Boolean) -> Unit = {},
) {
    JumpButtons(
        scroll.canScrollBackward, scroll.canScrollForward, what, lift,
        onUp = { onMoved(true); scroll.animateScrollTo(JumpMath.up(scroll.value, marks(), scroll.viewportSize)) },
        onTop = { onMoved(true); scroll.animateScrollTo(0) },
        onDown = { onMoved(false); scroll.animateScrollTo(JumpMath.down(scroll.value, scroll.maxValue, marks(), scroll.viewportSize)) },
        onBottom = { onMoved(false); scroll.animateScrollTo(scroll.maxValue) },
    )
}
