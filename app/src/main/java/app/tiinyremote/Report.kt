package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * 🐞 Bug reporter (Activity): a GitHub issue for the developer, opened pre-filled in the browser. The user signs in
 * with their own GitHub account and taps Submit there; the app holds no GitHub key. The issue carries the description,
 * the app and Android version and the log's issues (cleaned, as all of the log is); all of the log's issues (not the
 * whole log, 5.8.28: the issue is public) are copied to paste below it. GitHub only: issues there are public, which the dialog says.
 */
object Report {
    const val REPO = "JacopoSmo/tiiny-remote"
    /** GitHub's address can't be much longer: the issue text is kept under this. */
    private const val URL_ROOM = 6_000

    /**
     * Home-network addresses (5.8.44: the issue is public): each becomes "[home address 1]", "[home address 2]"…, the
     * same address the same number all through one report, so the Tiiny and the NAS can still be told apart.
     * 10.x, 172.16–31.x, 192.168.x, 100.64–127.x (shared, as Tailscale uses), 169.254.x and IPv6 fc00::/7 and fe80::/10.
     */
    class Hider {
        private val seen = LinkedHashMap<String, Int>()
        fun hide(text: String): String = HOME.replace(text) { m -> "[home address ${seen.getOrPut(m.value.lowercase()) { seen.size + 1 }}]" }
    }

    private val HOME = Regex(
        "(?<![0-9.])(?:10\\.\\d{1,3}|192\\.168|172\\.(?:1[6-9]|2\\d|3[01])|169\\.254|100\\.(?:6[4-9]|[7-9]\\d|1[01]\\d|12[0-7]))\\.\\d{1,3}\\.\\d{1,3}(?![0-9]|\\.\\d)" +
            "|(?<![0-9A-Fa-f:])(?:f[cd][0-9a-f]{2}|fe[89ab][0-9a-f]):[0-9a-f:]{2,39}(?![0-9A-Fa-f])",
        RegexOption.IGNORE_CASE,
    )

    /** The issue in its parts: [lines] are the log's issues that fit, in order, as they are posted. */
    class Parts(val head: String, val lines: List<String>, val tail: String) {
        val text get() = head + lines.joinToString("") + (if (lines.isEmpty()) "(none)\n" else "") + tail
    }

    fun parts(ctx: Context, title: String, what: String, issues: List<LogEntry>, state: String? = null, hider: Hider = Hider()): Parts {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        // Four backticks around the log: a line with ``` in it can't end the block (and turn the rest into links or @mentions).
        fun clean(t: String) = hider.hide(t.replace("````", "` ` ` `"))
        var room = URL_ROOM - Uri.encode(title).length
        val tail = "````\n\nAll of the log's issues were copied by the app: paste them below if they help."
        // What happened: cut so the address stays short (text in other scripts takes more room encoded).
        var w = hider.hide(what.trim())
        while (w.isNotEmpty() && Uri.encode(w).length > room / 2) w = w.dropLast(maxOf(1, w.length / 10))
        val head = buildString {
            append(w).append("\n\n")
            append("**App:** ").append(AppUpdate.appName(ctx)).append(' ').append(version)
            append(" · **Android:** ").append(android.os.Build.VERSION.RELEASE).append("\n\n")
            // How things stand (5.8.21): the same line as Analyse and Share log, without the models' names (public).
            state?.let { append("**State:** ").append(clean(it).replace("\n", " · ")).append("\n\n") }
            append("**Issues in the log** (newest first; keys, passwords, email addresses and the phone's address removed; home-network addresses replaced):\n````\n")
        }
        room -= Uri.encode(head).length + Uri.encode(tail).length + Uri.encode("(none)\n").length
        val lines = ArrayList<String>()
        for (e in issues) {
            val l = clean("${e.time}  [${e.type}] ${e.text.take(500)}\n")
            val n = Uri.encode(l).length
            if (n > room) break
            room -= n
            lines += l
        }
        return Parts(head, lines, tail)
    }

    fun body(ctx: Context, title: String, what: String, issues: List<LogEntry>, state: String? = null): String =
        parts(ctx, title, what, issues, state).text

    fun open(ctx: Context, title: String, body: String, fullLog: String) {
        // Marked sensitive: the keyboard and Android's clipboard preview don't show it (kept: it's pasted into the issue).
        Clip.copy(ctx, fullLog.take(50_000), "Tiiny Remote log", secret = true, clear = false)
        val url = "https://github.com/$REPO/issues/new?title=" + Uri.encode(title.trim()) + "&body=" + Uri.encode(body)
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * The dialog: title, what happened, and exactly what goes into the issue, shown before it's sent. A tap on a log line
 * leaves it out (5.8.44: lines can hold names you chose, an automation's or a file's); a second tap puts it back.
 */
@Composable
fun ReportDialog(s: UiState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf("") }
    var what by remember { mutableStateOf("") }
    // Not the Search entries: they can name what was searched for or opened, and the issue is public.
    val all = remember { ApiLog.entries.value.filter { it.error && it.type != "Search" } }
    val issues = remember { all.take(40) }
    var struck by remember { mutableStateOf(setOf<Int>()) }
    val kept = issues.filterIndexed { i, _ -> i !in struck }
    val hider = remember(title, what, struck) { Report.Hider() }
    val parts = remember(title, what, struck) { Report.parts(ctx, title, what, kept, StateLine.build(ctx, s, public = true), hider) }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { Text("🐞 Bug reporter") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    "Opens a GitHub issue for the developer in your browser: sign in there and tap Submit. Issues on GitHub are public: anyone can read them. Keys, passwords, email addresses and your phone's address are removed, and home-network addresses are replaced; a line can still hold a name you chose (an automation, a NAS job, a file): tap a line to leave it out.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Field(title, { title = it.take(120) }, "Title", placeholder = "e.g. Chat stops after the first answer")
                Field(what, { what = it.take(2000) }, "What happened", lines = 3, placeholder = "What you did, what you expected, what came instead")
                Text("What goes into the issue (tap a log line to leave it out):", style = MaterialTheme.typography.labelLarge)
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(parts.head, style = mono)
                    var n = 0
                    issues.forEachIndexed { i, e ->
                        val out = i in struck
                        // A kept line shows as it is posted; one past the room an issue's address has isn't shown.
                        val line = if (out) "${e.time}  [${e.type}] ${e.text.take(120)}" else parts.lines.getOrNull(n++)?.trimEnd()
                        if (line != null) Text(
                            line, style = mono,
                            color = if (out) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (out) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                            modifier = Modifier.fillMaxWidth()
                                .clickable(onClickLabel = if (out) "Put this line back" else "Leave this line out") { struck = if (out) struck - i else struck + i }
                                .padding(vertical = 3.dp),
                        )
                    }
                    if (issues.isEmpty()) Text("(none)", style = mono)
                    Text(parts.tail, style = mono)
                }
                val left = kept.size - parts.lines.size
                if (struck.isNotEmpty() || left > 0) Explain(
                    listOfNotNull(
                        "${struck.size} line${if (struck.size == 1) "" else "s"} left out by you (struck through; not posted, not copied)".takeIf { struck.isNotEmpty() },
                        "$left more don't fit into the issue's address; they are in the copied log".takeIf { left > 0 },
                    ).joinToString(". ") + ".",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    runCatching {
                        // The copied log: every issue but the lines struck out, with the same replaced addresses.
                        val gone = issues.filterIndexed { i, _ -> i in struck }
                        val log = buildReport(ctx, s, public = true, picked = if (gone.isEmpty()) null else all.filter { it !in gone })
                        Report.open(ctx, title, parts.text, hider.hide(log))
                    }.onFailure { ApiLog.add("Bug reporter: couldn't open the browser (${it.message})", "Device") }
                    onClose()
                },
                enabled = title.isNotBlank() && what.isNotBlank(),
                modifier = Modifier.whyOff(off(title.isBlank() to "Give it a title.", what.isBlank() to "Say what happened.")),
            ) { BtnLabel("Open GitHub", symbol = "↗", note = "Opens the pre-filled issue, as shown above, in the browser; you submit it there") }
        },
        dismissButton = { TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
