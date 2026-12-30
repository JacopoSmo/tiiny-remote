package app.tiinyremote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// Sizes, layouts and themes: the Display settings applied to dialogs and menus too.
/**
 * How the screen is laid out: compact (square screens like the Titan 2) or roomy (tall phones), and whether labels
 * are words, pictograms or both ("words", "icons", "both").
 */
data class UiPrefs(val compact: Boolean = false, val enterSends: Boolean = true, val labels: String = "both", val explain: Boolean = true)

/**
 * A grey line that explains a screen or a control (5.8.24): shown only with Settings → Display → Explanations on. Not
 * for warnings, errors, states or counts: those always show.
 */
@Composable
fun Explain(text: String, modifier: Modifier = Modifier) {
    if (!LocalUi.current.explain) return
    SignText(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Settings → Display → Labels. */
val LABEL_STYLES = listOf(
    // A–Z, as every menu.
    "both" to "Pictograms and words",
    "icons" to "Pictograms only",
    "words" to "Words only",
)

val LocalUi = compositionLocalOf { UiPrefs() }

/**
 * The app's own scale (Settings → Size of everything, Text size). Android draws dialogs, menus and pop-ups in windows
 * of their own at its default scale, so they get it handed on through these wrappers.
 */
val LocalAppDensity = compositionLocalOf<androidx.compose.ui.unit.Density?> { null }

/** Applies the app's scale inside a dialog, menu or pop-up. */
@Composable
fun AppScale(content: @Composable () -> Unit) {
    val d = LocalAppDensity.current
    if (d == null) content() else androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides d, content = content)
}

/** The share of the screen's height a dialog may take (5.8.111); the rest is the status bar and the window's own edge. */
const val DIALOG_MAX_HEIGHT = 0.85f

/**
 * AlertDialog at the app's scale.
 *
 * 5.8.111, after "Shut down Tiiny Remote?" lost its Cancel below the edge of a square screen (25 Dec 2026):
 * - the dialog is never taller than [DIALOG_MAX_HEIGHT] of the screen, so the buttons stay on it;
 * - the text scrolls when it is too long ([scrollText]; false for a text that scrolls itself or holds a list);
 * - all buttons stand in one row, [confirmButton]'s first and [dismissButton]'s after them, and go onto further
 *   lines only when they don't fit side by side. In the row they are in A–Z order by their word, the button that
 *   leaves everything as it is (✕) last: each dialog names them in that order (dialog_buttons.py checks it).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ScaledAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    scrollText: Boolean = true,
) {
    // While a dialog is open, "deleted · Undo" shows inside it (the bar below would sit behind its dimmed backdrop).
    val pending by UndoLayer.current.collectAsState()
    val noted by NoteLayer.current.collectAsState()
    androidx.compose.runtime.DisposableEffect(Unit) {
        UndoLayer.open.value++
        onDispose { UndoLayer.open.value-- }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            AppScale {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.gap, androidx.compose.ui.Alignment.End),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.tight),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    confirmButton()
                    dismissButton?.invoke()
                }
            }
        },
        // In the window's own scale, as the menus' limit: the screen's real height.
        modifier = modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * DIALOG_MAX_HEIGHT).dp),
        icon = icon?.let { i -> { AppScale(i) } },
        title = title?.let { t -> { AppScale(t) } },
        text = if (text == null && pending == null && noted == null) null else {
            {
                AppScale {
                    // Undo first: a text that fills the dialog (a scrolled list) can't push it out of sight.
                    androidx.compose.foundation.layout.Column(if (scrollText) Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier) {
                        NoteInline()
                        UndoInline()
                        text?.invoke()
                    }
                }
            }
        },
        properties = properties,
    )
}

/**
 * "Deleted · Undo" across the app: the bar at the bottom of the screen, or inside the dialog that's open (Chat's
 * history, say), so Undo is always one tap away. Screens hands it the latest undo; it goes after ten seconds.
 */
object UndoLayer {
    val open = kotlinx.coroutines.flow.MutableStateFlow(0)
    val current = kotlinx.coroutines.flow.MutableStateFlow<StudioViewModel.Undo?>(null)
    /** Set by Screens: the undo was used or has gone. */
    @Volatile var done: (StudioViewModel.Undo) -> Unit = {}
}

@androidx.compose.runtime.Composable
private fun UndoInline() {
    val u by UndoLayer.current.collectAsState()
    val undo = u ?: return
    androidx.compose.runtime.LaunchedEffect(undo) {
        kotlinx.coroutines.delay(10_000)
        UndoLayer.done(undo)
    }
    androidx.compose.material3.Surface(
        color = androidx.compose.material3.MaterialTheme.colorScheme.inverseSurface,
        contentColor = androidx.compose.material3.MaterialTheme.colorScheme.inverseOnSurface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        androidx.compose.foundation.layout.Row(Modifier.padding(start = 14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(undo.msg, modifier = Modifier.weight(1f), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            androidx.compose.material3.TextButton(onClick = { undo.undo(); UndoLayer.done(undo) }, modifier = Modifier.hint("Take back what was just done")) {
                Text("↶ Undo", color = androidx.compose.material3.MaterialTheme.colorScheme.inversePrimary)
            }
            androidx.compose.material3.IconButton(onClick = { UndoLayer.done(undo) }, modifier = Modifier.hint("Close")) {
                Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close")
            }
        }
    }
}

/** The widest a drop-down menu gets: the width of the model menu in Create and Chat. A longer line is cut with "…". */
val MENU_MAX = 330.dp

/**
 * DropdownMenu at the app's scale. The menu is placed in the phone's own scale while its items are drawn larger, so a
 * long list could run past the top and bottom of the screen: it's held to 70 % of the screen's height, and scrolls.
 */
@Composable
fun ScaledDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = androidx.compose.material3.DropdownMenu(
    expanded = expanded,
    onDismissRequest = onDismissRequest,
    // 5.8.102: never wider than MENU_MAX, so the page stays visible beside it (the lists of models to tick in the tests
    // covered the whole screen: their lines made the menu as wide as the longest of them).
    modifier = modifier.widthIn(max = MENU_MAX).heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.7f).dp),
) {
    val scope = this
    AppScale { scope.content() }
}

/**
 * The top line of a menu that stays open while you tick things in it (the tests' model lists, 5.8.45): what the list
 * is, and ✕ at the right to close it. A tap beside the menu closes it too.
 */
@Composable
fun MenuTop(title: String, onClose: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(start = 12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.hint("Close the list")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close the list")
        }
    }
}

/** Screen layouts the user can pick in Settings → Display. */
val LAYOUTS = listOf(
    "auto" to "Auto",
    "square" to "Square",
    "tall" to "Tall",
)
val THEMES = listOf(
    "auto" to "Auto (Phone)",
    "dark" to "Dark",
    "light" to "Light",
)
// By size, not A to Z: a scale reads in its order.
val UI_SCALES = listOf("0.75" to "Extra small", "0.85" to "Small", "1.0" to "Normal", "1.15" to "Large")
val TEXT_SCALES = listOf("0.9" to "Small", "1.0" to "Normal", "1.15" to "Large", "1.3" to "Extra large")

/** Square-ish screens (width and height within 25 %) get the compact layout in Auto. */
fun isSquare(widthDp: Int, heightDp: Int): Boolean {
    val a = maxOf(widthDp, heightDp).toFloat()
    val b = minOf(widthDp, heightDp).toFloat()
    return a > 0 && a / b < 1.25f
}


/**
 * A menu entry on one line, however long (a model's name): Material's items stop at 280 dp and wrap; this one makes
 * the menu as wide as its longest entry (at most [MENU_MAX] since 5.8.102, before the whole screen), and only then cuts with "…".
 */
@androidx.compose.runtime.Composable
fun WideMenuItem(text: @androidx.compose.runtime.Composable () -> Unit, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().heightIn(min = 40.dp) // 40 since 5.8.155 (his choice A of 30 Dec 2026; 48 before, buttons are 32)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        val c = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (enabled) c else c.copy(alpha = 0.38f),
            androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.MaterialTheme.typography.labelLarge,
        ) { text() }
    }
}
