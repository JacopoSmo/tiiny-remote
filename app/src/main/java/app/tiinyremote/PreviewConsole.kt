package app.tiinyremote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** The sign of the preview's console (5.8.68). */
const val SIGN_CONSOLE = "📟"

/** One thing a previewed page's JavaScript wrote; [times] counts the same line written again straight after. */
data class ConsoleLine(val level: String, val text: String, val source: String, val line: Int, val times: Int = 1)

/**
 * What Code's preview keeps of a page's JavaScript console (5.8.68): console.log and its kin, and the errors the
 * browser view reports itself (an uncaught exception, with its file and line). Kept in memory while the preview is
 * open, nowhere else: not in the shared log.
 */
object ConsoleMath {
    /** The most lines kept; the oldest go first. A page logging in a loop mustn't fill the phone's memory. */
    const val MOST = 300
    /** The most of one message kept (a page may log a whole document). */
    const val LONGEST = 2000
    /** The most handed to the request box: the newest lines up to this many characters. */
    const val TO_BOX = 4000

    /** Android's five levels in the words a browser's console uses. */
    fun level(name: String): String = when (name.uppercase()) {
        "ERROR" -> "error"
        "WARNING" -> "warning"
        "DEBUG" -> "debug"
        "TIP" -> "info"
        else -> "log"
    }

    /** [text] cut to [LONGEST], saying so. */
    fun cut(text: String): String = if (text.length <= LONGEST) text else text.take(LONGEST) + "… (${text.length - LONGEST} more characters)"

    /**
     * A new line into [list]: the same line as the newest one is counted on it (×2, ×3…), else added; over [MOST]
     * the oldest is dropped. Returns how many were dropped (0 or 1).
     */
    fun add(list: MutableList<ConsoleLine>, new: ConsoleLine): Int {
        val last = list.lastOrNull()
        if (last != null && last.level == new.level && last.text == new.text && last.source == new.source && last.line == new.line) {
            list[list.size - 1] = last.copy(times = last.times + 1)
            return 0
        }
        list.add(new)
        if (list.size > MOST) { list.removeAt(0); return 1 }
        return 0
    }

    /**
     * Where a line came from, short: the project's own files by their path in the project ("js/app.js:12"), a
     * file from the web by its site and path. "" when the browser view named no file.
     */
    fun where(source: String, line: Int, ownHost: String): String {
        if (source.isBlank()) return ""
        val rest = source.substringAfter("://", source)
        val host = rest.substringBefore('/')
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        val name = if (host.equals(ownHost, true)) path.ifBlank { "index.html" } else if (path.isBlank()) host else "$host/$path"
        return if (line > 0) "$name:$line" else name
    }

    /** One line as text: its level, where it came from, what it says, how often. */
    fun asText(l: ConsoleLine, ownHost: String): String =
        listOf(l.level, where(l.source, l.line, ownHost), l.text).filter { it.isNotBlank() }.joinToString("  ") + (if (l.times > 1) "  (×${l.times})" else "")

    /** All of [lines] as text, oldest first: for ⧉ Copy. */
    fun asText(lines: List<ConsoleLine>, ownHost: String): String = lines.joinToString("\n") { asText(it, ownHost) }

    fun errors(lines: List<ConsoleLine>): Int = lines.count { it.level == "error" }

    /**
     * What goes into Code's request box: the errors and warnings when there are any (else everything), the newest
     * up to [TO_BOX] characters, under a line saying where they are from. "" with nothing to hand over.
     */
    fun forRequest(lines: List<ConsoleLine>, ownHost: String, page: String): String {
        val grave = lines.filter { it.level == "error" || it.level == "warning" }
        val pick = grave.ifEmpty { lines }
        if (pick.isEmpty()) return ""
        val kept = ArrayList<String>()
        var room = TO_BOX
        for (l in pick.asReversed()) {
            val t = asText(l, ownHost)
            if (t.length + 1 > room && kept.isNotEmpty()) break
            kept.add(t.take(room)); room -= t.length + 1
            if (room <= 0) break
        }
        return "The preview of $page wrote this to its JavaScript console:\n" + kept.asReversed().joinToString("\n") + "\n\n"
    }
}

/**
 * The console under the previewed page: what its JavaScript wrote, oldest first, errors in red and warnings in amber.
 * [onToBox] hands the lines to Code's request box (the preview closes); nothing is sent by itself.
 */
@Composable
fun ColumnScope.PreviewConsole(lines: SnapshotStateList<ConsoleLine>, dropped: Int, ownHost: String, page: String, onToBox: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val list = rememberLazyListState()
    // The newest line stays in view as the page writes.
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
    HorizontalDivider()
    Column(Modifier.fillMaxWidth().weight(0.8f).navigationBarsPadding().padding(horizontal = 12.dp)) {
        // The title keeps its width; buttons that don't fit beside it go on the next line (5.8.76: on a narrow phone
        // with words on the buttons, "Console" was left a sliver, as the preview's title before 5.8.71).
        val empty = off(lines.isEmpty() to "The console is empty.")
        TextWithButtons(text = { Text("$SIGN_CONSOLE Console", style = MaterialTheme.typography.titleSmall) }) {
            TextButton(onClick = { lines.clear() }, enabled = lines.isNotEmpty(), modifier = Modifier.whyOff(empty)) { BtnLabel("Clear", symbol = "🧹", note = "Empty the console; the page keeps running") }
            TextButton(onClick = { clipboard.setText(AnnotatedString(ConsoleMath.asText(lines, ownHost))) }, enabled = lines.isNotEmpty(), modifier = Modifier.whyOff(empty)) {
                BtnLabel("Copy", symbol = "⧉", note = "Copy every line of the console")
            }
            TextButton(onClick = { onToBox(ConsoleMath.forRequest(lines, ownHost, page)) }, enabled = lines.isNotEmpty(), modifier = Modifier.whyOff(empty)) {
                BtnLabel("To the request", symbol = "↳", tag = "Request", note = "Put the errors and warnings (all lines when there are none) into Code's request box and close the preview. Nothing is sent until you send it")
            }
        }
        Explain("What the page's JavaScript wrote: console.log, warnings, errors and uncaught exceptions, with file and line. Errors are red, warnings amber. Kept only while the preview is open; not in the log. 🌐 Open in Chrome has its own console, not this one.")
        if (dropped > 0) Text("The $dropped oldest lines were dropped (the newest ${ConsoleMath.MOST} are kept).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (lines.isEmpty()) Text("Nothing written yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(state = list, modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(lines) { _, l ->
                    Text(
                        ConsoleMath.asText(l, ownHost), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        color = when (l.level) { "error" -> MaterialTheme.colorScheme.error; "warning" -> Color(0xFFF9A825); else -> MaterialTheme.colorScheme.onSurface },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}
