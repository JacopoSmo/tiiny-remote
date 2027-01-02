package app.tiinyremote

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.window.DialogProperties

/**
 * A button's content: a sign (icon or symbol) and/or the word, as Settings → Labels says. A button without a sign
 * always shows its word; with pictograms only, the word is still read out by TalkBack.
 * [note] (5.8.25): what the button does, said on a long press (with pictograms only, after its word); every button
 * has one (button_notes.py), except the self-evident Cancel, Close and OK.
 */
@Composable
fun BtnLabel(
    text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, symbol: String? = null, tag: String? = null, note: String? = null,
    /** A button that leads to another page of the app (5.8.78): "→" stands in front of its sign, whatever Labels says. */
    link: Boolean = false,
) {
    val style = LocalUi.current.labels
    val hasSign = icon != null || symbol != null
    val showSign = hasSign && style != "words"
    val showWord = !hasSign || style != "icons"
    val gap = if (showWord) Modifier.padding(end = 6.dp) else Modifier
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // The word for TalkBack when only the sign shows (when the word shows, it's read already), and on a long press
        // (5.8.22: with Labels on "Pictograms only", every such button says what it does, and the long press doesn't do it).
        modifier = when {
            !showWord -> Modifier.clearAndSetSemantics { contentDescription = text }.hint(if (note != null) "$text: $note" else text)
            note != null -> Modifier.hint(note)
            else -> Modifier
        },
    ) {
        if (link) SignText(SIGN_LINK, modifier = Modifier.padding(end = 4.dp))
        if (showSign) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = gap.size(18.dp))
            else SignText(symbol!!, modifier = gap) // SignText draws the SIGN_* pictograms; plain Text showed them as a stray glyph
        }
        if (showWord) Text(text, maxLines = 1)
        // Pictograms only: a short word still says which one, where several buttons share a sign (📜 IMAP, 📜 iCal…).
        else if (tag != null) Text(tag, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

/**
 * The language of dates on the screen: the phone's (5.8.11; everywhere on screen since 5.8.78). What goes into the log
 * or a shared report keeps English dates, so a log reads the same whatever the phone's language.
 */
val SCREEN: java.util.Locale get() = java.util.Locale.getDefault()

/** The mark of a link to another page of the app; ↗ is for what leaves the app (the browser, another app). */
const val SIGN_LINK = "→"

/** A dialog's title with a small ✕ to close it, instead of a Close button taking a whole row. */
@Composable
fun ClosableTitle(onClose: () -> Unit, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f)) { content() }
        androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.hint("Close").then(Modifier.size(36.dp))) {
            Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close")
        }
    }
}

/** What is wrong or missing, in one line under the control it belongs to (5.9.5: one form for all, always shown). */
@Composable
fun ErrorLine(text: String, modifier: Modifier = Modifier) =
    SignText(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

/**
 * Something that is on or off (5.9.5: one form for all): its title, grey what it does ([explain], shown with Explanations
 * on), how it stands ([state]: what it needs, a count, what it costs; always shown), and the switch at the right.
 */
@Composable
fun SettingSwitch(
    title: String, explain: String, checked: Boolean, modifier: Modifier = Modifier, state: String = "", enabled: Boolean = true,
    titleStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge, switch: Modifier = Modifier, onChange: (Boolean) -> Unit,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SignText(title, style = titleStyle)
            if (explain.isNotBlank()) Explain(explain)
            if (state.isNotBlank()) SignText(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(Space.section))
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, modifier = switch)
    }
}

/**
 * Delete, Clear, Forget, Unload all, Interrupt: a slightly red button with the bin (or another) sign. [twice]: for
 * what no Undo brings back, the first tap asks "Really …?" (or [asks]) and only a second one within 4 s does it.
 */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = androidx.compose.material.icons.Icons.Filled.Delete,
    twice: Boolean = false,
    /** A sign instead of [icon] ("■", "⟳"). */
    symbol: String? = null,
    /** With [twice]: what the first tap shows (what will happen), instead of "Really …?". */
    asks: String? = null,
    /** What it does, on a long press (BtnLabel's note). */
    note: String? = null,
) {
    var asked by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // Not tapped again within 4 s: back to the plain button.
    androidx.compose.runtime.LaunchedEffect(asked) { if (asked) { kotlinx.coroutines.delay(4000); asked = false } }
    androidx.compose.material3.TextButton(
        onClick = { if (!twice || asked) { asked = false; onClick() } else asked = true },
        enabled = enabled,
        modifier = modifier,
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
            contentColor = MaterialTheme.colorScheme.error,
        ),
    ) {
        // The question itself, in words whatever Labels says (5.8.77: with "Pictograms only" the first tap showed a bare ⚠,
        // so nothing said what a second tap would do). It may take two lines.
        if (asked) Row(verticalAlignment = Alignment.CenterVertically) {
            if (LocalUi.current.labels != "words") SignText("⚠", modifier = Modifier.padding(end = 6.dp))
            Text(asks ?: ("Really " + text.replaceFirstChar { it.lowercase() } + "?"))
        }
        else BtnLabel(text, if (symbol != null) null else icon, symbol, note = note)
    }
}

/** The one red Stop, for everything that makes or fetches something: chat, results, code, tests, downloads. */
@Composable
fun StopButton(onClick: () -> Unit, modifier: Modifier = Modifier, text: String = "Stop", note: String? = null, tag: String? = null) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        modifier = modifier,
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
            contentColor = MaterialTheme.colorScheme.error,
        ),
    ) { BtnLabel(text, symbol = "■", note = note, tag = tag) } // tag: what must show with pictograms only too (a recording's time)
}

/**
 * The one question before stopping: "Stop [what]?", what's kept or lost ([detail]), "Keep going" and the red Stop.
 * [extra]: a gentler way to stop (Pause, Stop after this step), shown before Stop.
 */
@Composable
fun StopAsk(
    what: String,
    detail: String,
    onStop: () -> Unit,
    onClose: () -> Unit,
    stopText: String = "Stop",
    keepText: String = "Keep going",
    extra: Pair<String, () -> Unit>? = null,
) {
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Stop $what?") } },
        text = { Text(detail) },
        confirmButton = {
            // buttons A–Z: their words are handed in, so they are put in order when drawn (5.8.111). "Keep going" leaves
            // everything as it is, so it stands last, where the ✕ button stands elsewhere (5.8.112).
            for ((_, which) in listOfNotNull(extra?.let { it.first to 0 }, stopText to 1).sortedBy { it.first.lowercase() } + (keepText to 2)) when (which) {
                0 -> extra?.let { (label, act) -> androidx.compose.material3.TextButton(onClick = { act(); onClose() }) { BtnLabel(label, symbol = "⏸", note = "The gentler way: it ends cleanly instead of being cut off") } }
                1 -> StopButton(onClick = { onStop(); onClose() }, text = stopText, note = "Stop it now, as described above")
                else -> androidx.compose.material3.TextButton(onClick = onClose) { BtnLabel(keepText, symbol = SIGN_PLAY, note = "Close this question; nothing is stopped") }
            }
        },
    )
}

/** The red Stop with its question (StopAsk) in one: tap, then confirm. */
@Composable
fun StopAsking(
    what: String,
    detail: String,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    text: String = "Stop",
    stopText: String = "Stop",
    extra: Pair<String, () -> Unit>? = null,
    /** What must show beside the ■ with pictograms only too (a stop that is pending). */
    tag: String? = null,
) {
    var ask by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    StopButton(onClick = { ask = true }, modifier = modifier, text = text, note = "Stop it; asks first and says what is kept", tag = tag)
    if (ask) StopAsk(what, detail, onStop, onClose = { ask = false }, stopText = stopText, extra = extra)
}

/**
 * ✕ that asks by a second tap: the first turns it red, a second within 3 s acts (no tap: it goes back to grey). In a
 * prompt's lower right corner it clears the text (shown only when there's something to clear; in a Box over the field,
 * BottomEnd); elsewhere [what] says what it does (forget a test kept, a list).
 */
@Composable
fun ClearX(visible: Boolean, onClear: () -> Unit, modifier: Modifier = Modifier, what: String = "clear the text") {
    if (!visible) return
    var armed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(armed) {
        if (armed) { kotlinx.coroutines.delay(3000); armed = false }
    }
    androidx.compose.material3.IconButton(
        onClick = { if (armed) { armed = false; onClear() } else armed = true },
        modifier = modifier.hint(what.replaceFirstChar { it.uppercase() } + " (tap twice)"),
    ) {
        Icon(
            androidx.compose.material.icons.Icons.Filled.Close,
            contentDescription = if (armed) "Tap again to $what" else what.replaceFirstChar { it.uppercase() },
            tint = if (armed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The set-up guides ("Set up NAS", "Set up SearXNG"…): the commands to run over SSH (Termius, Termux…) on the NAS, step by step, each in
 * its own box with Copy. [steps]: what the step does, then its commands.
 */
@Composable
fun TerminalGuide(
    title: String, steps: List<Pair<String, String>>, note: String,
    link: Pair<String, String>? = null, share: Boolean = false, onClose: () -> Unit,
) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 680.dp),
        title = { ClosableTitle(onClose) { Text(title) } },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // A link to the same guide elsewhere (GitHub), first.
                link?.let { (label, url) ->
                    androidx.compose.material3.TextButton(onClick = { runCatching { uri.openUri(url) } }, modifier = Modifier.hint("Opens in the browser")) { BtnLabel(label, symbol = "↗", tag = label) } // ↗: it leaves the app (5.8.155)
                }
                for ((what, cmd) in steps) {
                    // "## …" starts a part of the guide; a step without commands is only text.
                    if (what.startsWith("## ")) {
                        Text(what.removePrefix("## "), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                        continue
                    }
                    Text(what, style = MaterialTheme.typography.bodyMedium)
                    if (cmd.isBlank()) continue
                    val clipCtx = androidx.compose.ui.platform.LocalContext.current
                    Column(
                        Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, Corner.item)
                            .padding(8.dp),
                    ) {
                        Text(
                            cmd,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        )
                        Row(Modifier.align(Alignment.End)) {
                            androidx.compose.material3.TextButton(
                                // A command with the token in it: marked sensitive and cleared after 60 s (5.8.21).
                                onClick = { Clip.copy(clipCtx, cmd, "Command", secret = Clip.looksSecret(cmd)) },
                            ) { BtnLabel("Copy", symbol = "⧉", note = "Copy this command, to paste it in the terminal") }
                            // [share]: for a guide whose commands are typed on a computer and hold nothing secret
                            // (a public key), so the phone can send them there (email to yourself, a notes app).
                            if (share && !Clip.looksSecret(cmd)) androidx.compose.material3.TextButton(onClick = {
                                runCatching {
                                    clipCtx.startActivity(android.content.Intent.createChooser(
                                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                            .putExtra(android.content.Intent.EXTRA_TEXT, cmd), "Share"))
                                }
                            }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send this command to your computer (an email to yourself, a notes app)") }
                        }
                    }
                }
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {},
    )
}

/** Why 🌙 Tonight can't be used: the NAS agent isn't set up, or the night shift is off; null when it can. */
fun tonightWhyNot(ctx: android.content.Context): String? = when {
    !NightShift.ready(ctx) -> "🌙 Tonight needs the NAS agent: Automate → Connectors → NAS agent."
    !Store(ctx).load().nightShift -> "🌙 Tonight needs the night shift: Settings → Night shift."
    else -> null
}

/**
 * [tonightWhyNot] reads the settings and connectors, which decrypts their keys: with ten 🌙 buttons on screen and
 * progress redrawing them, that was much work on the screen's thread. Now at most every 10 s, off it.
 */
private object TonightCheck {
    @Volatile var last: Pair<String?, Long>? = null
    fun cached(ctx: android.content.Context): String? {
        last?.let { (why, at) -> if (System.currentTimeMillis() - at < 10_000) return why }
        return tonightWhyNot(ctx).also { last = it to System.currentTimeMillis() }
    }
}

/**
 * 🌙 Tonight, everywhere the same: without the NAS agent or the night shift it's shown greyed, and a tap says what
 * it needs (hidden, it left people wondering where it went; disabled, it couldn't say why).
 */
private const val TONIGHT_NOTE = "Plan it for tonight: the NAS agent runs it in the night shift"

@Composable
fun TonightButton(onClick: () -> Unit, enabled: Boolean = true, outlined: Boolean = false, modifier: Modifier = Modifier, whyNot: String? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Checked again every 10 s while shown: setting up the NAS agent or the night shift shows here without leaving.
    val why by androidx.compose.runtime.produceState(TonightCheck.last?.first, Unit) {
        while (true) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TonightCheck.cached(ctx) }
            kotlinx.coroutines.delay(10_000)
        }
    }
    val grey = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val act = { why?.let { WhyOff.say(ctx, it) } ?: onClick() }
    // One note (5.8.31): the label's own. The button had a second one around it, and the two came at once.
    // Greyed by hand (the button stays tappable, to say what it needs): the same label as when it can be used, so it
    // follows Labels (5.8.76: with "Pictograms only" its word showed only while it was off).
    val label: @Composable () -> Unit = {
        if (why != null) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides grey) { BtnLabel("Tonight", symbol = "🌙", note = TONIGHT_NOTE) }
        else BtnLabel("Tonight", symbol = "🌙", note = TONIGHT_NOTE)
    }
    // Off for the page's own reason ([whyNot]: nothing ticked, say): said on a tap, as every greyed control (5.8.76).
    val m = if (why == null && !enabled) modifier.whyOff(whyNot) else modifier
    if (outlined) androidx.compose.material3.OutlinedButton(onClick = act, enabled = enabled || why != null, modifier = m) { label() /* its long-press note = TONIGHT_NOTE, in the label */ }
    else androidx.compose.material3.TextButton(onClick = act, enabled = enabled || why != null, modifier = m) { label() /* its long-press note = TONIGHT_NOTE, in the label */ }
}


/**
 * A part of a page that folds: its title, a line of where it stands, ▾/▸; open or folded is kept per [key].
 * [open]: how it starts the first time.
 */
@Composable
fun Fold(
    key: String, title: String, summary: String, open: Boolean = true, modifier: Modifier = Modifier,
    /** Opened from elsewhere (e.g. "Open the queue →" scrolls to the night shift): shown, whatever was kept. */
    openNow: Boolean = false,
    content: @Composable () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { ctx.getSharedPreferences("folds", android.content.Context.MODE_PRIVATE) }
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(prefs.getBoolean(key, open)) }
    if (openNow && !shown) androidx.compose.runtime.SideEffect { shown = true }
    // Settings: a long-pressed title drags its section; while one is dragged, all are shown folded (SettingsSections).
    val drag = LocalSectionDrag.current
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().then(drag?.modifier?.invoke(key) ?: Modifier)
            .clickable { if (drag?.justDragged?.invoke() != true) { shown = !shown; prefs.edit().putBoolean(key, shown).apply() } }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (shown) "▾" else "▸", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (shown && drag?.folded != true) content()
}


/**
 * A part within a section that folds (5.9.2): a smaller heading than [Fold]'s, open or folded kept the same way.
 * [openNow]: shown whatever was kept (something is going on in it).
 */
@Composable
fun SubFold(key: String, title: String, summary: String, openNow: Boolean = false, content: @Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { ctx.getSharedPreferences("folds", android.content.Context.MODE_PRIVATE) }
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(prefs.getBoolean(key, false)) }
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clickable(enabled = !openNow) { shown = !shown; prefs.edit().putBoolean(key, shown).apply() }.padding(vertical = 4.dp)
            .hint(if (openNow) "Open while something runs in it" else if (shown) "Fold this part" else "Open this part"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (shown || openNow) "▾" else "▸", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (shown || openNow) content()
}

/**
 * The one question before deleting or taking something out: what (title), what goes and whether it can come back
 * (text), the red [deleteText] and Cancel. The same look and words everywhere (it was written out six times).
 */
@Composable
fun ConfirmDelete(title: String, text: String, onDelete: () -> Unit, onCancel: () -> Unit, deleteText: String = "Delete", cancelText: String = "Cancel", cancelNote: String = "Leave everything as it is") {
    ScaledAlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { Text(text) },
        // Signs as every button (5.8.22): 🗑 for the deed, ✕ for keeping things as they are.
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDelete,
            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { BtnLabel(deleteText, androidx.compose.material.icons.Icons.Filled.Delete, note = "Do it, as described above") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onCancel) { BtnLabel(cancelText, symbol = "✕", note = cancelNote) } },
    )
}

/** "↶ Undo" after a change or deletion (5.8.21): what happened, the button, and ✕ to keep it. */
@Composable
internal fun UndoBar(what: String, onUndo: () -> Unit, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.secondaryContainer, Corner.item).padding(horizontal = 8.dp)) {
        Text(what, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        androidx.compose.material3.TextButton(onClick = onUndo) { BtnLabel("Undo", symbol = "↶", note = "Take back what was just done") }
        androidx.compose.material3.TextButton(onClick = onClose, modifier = Modifier.hint("Hide")) { Text("✕") }
    }
}

/**
 * A line of text with its buttons (5.8.41). As one Row with the text taking "the rest", the buttons took what they
 * needed first: on a narrower phone, or with bigger text, the words were left a sliver and broke letter by letter
 * (the Store's count line beside five buttons). Here the text keeps its width; buttons that don't fit beside it go
 * on the next line, and wrap among themselves when even that is too narrow. NarrowLayoutTest watches for the sliver.
 */
/**
 * A test's start (5.8.88): the wide start button with 📊 and ⓘ beside it, as the Temperature test had it. Where the
 * button's word doesn't fit beside them (a narrow phone, bigger text, Labels with words), the button takes the whole
 * line and they go under it at the right. As a row with the button taking "the rest", the button was left what the
 * others didn't need and its word was cut ("Quality test: 0 models" in 84 dp; NarrowLayoutTest saw it).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun StartRow(modifier: Modifier = Modifier, start: @Composable () -> Unit, side: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(
        content = {
            androidx.compose.foundation.layout.Box(propagateMinConstraints = true) { start() }
            // A row that wraps (5.8.114): with words and bigger text the side buttons go below each other instead of being cut.
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically,
            ) { side() }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val gap = Space.gap.roundToPx()
        val full = constraints.maxWidth
        val sideP = measurables[1].measure(androidx.compose.ui.unit.Constraints(maxWidth = full))
        val beside = startBeside(measurables[0].maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity), sideP.width, gap, full)
        val startP = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixedWidth((if (beside) full - gap - sideP.width else full).coerceAtLeast(0)))
        val height = if (beside) maxOf(startP.height, sideP.height) else startP.height + sideP.height
        layout(full, height) {
            if (beside) {
                startP.placeRelative(0, (height - startP.height) / 2)
                sideP.placeRelative(full - sideP.width, (height - sideP.height) / 2)
            } else {
                startP.placeRelative(0, 0)
                sideP.placeRelative(full - sideP.width, startP.height)
            }
        }
    }
}

/** Do a start button needing [start] px and its side buttons ([side] px, [gap] between) fit in one line of [full] px? */
internal fun startBeside(start: Int, side: Int, gap: Int, full: Int): Boolean = start + gap + side <= full

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TextWithButtons(modifier: Modifier = Modifier, text: @Composable () -> Unit, buttons: @Composable RowScope.() -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.align(Alignment.CenterVertically)) { text() }
        androidx.compose.foundation.layout.FlowRow(
            Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.Center,
        ) { buttons() }
    }
}
