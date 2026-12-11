package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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

    fun body(ctx: Context, title: String, what: String, issues: List<LogEntry>, state: String? = null): String {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        // Four backticks around the log: a line with ``` in it can't end the block (and turn the rest into links or @mentions).
        fun clean(t: String) = t.replace("````", "` ` ` `")
        var room = URL_ROOM - Uri.encode(title).length
        val tail = "````\n\nAll of the log's issues were copied by the app: paste them below if they help."
        // What happened: cut so the address stays short (text in other scripts takes more room encoded).
        var w = what.trim()
        while (w.isNotEmpty() && Uri.encode(w).length > room / 2) w = w.dropLast(maxOf(1, w.length / 10))
        val head = buildString {
            append(w).append("\n\n")
            append("**App:** ").append(AppUpdate.appName(ctx)).append(' ').append(version)
            append(" · **Android:** ").append(android.os.Build.VERSION.RELEASE).append("\n\n")
            // How things stand (5.8.21): the same line as Analyse and Share log, without the models' names (public).
            state?.let { append("**State:** ").append(clean(it).replace("\n", " · ")).append("\n\n") }
            append("**Issues in the log** (newest first; keys, passwords, email addresses and the phone's address removed; the Tiiny's and NAS's home addresses stay):\n````\n")
        }
        room -= Uri.encode(head).length + Uri.encode(tail).length
        val lines = StringBuilder()
        for (e in issues) {
            val l = clean("${e.time}  [${e.type}] ${e.text.take(500)}\n")
            val n = Uri.encode(l).length
            if (n > room) break
            room -= n
            lines.append(l)
        }
        if (issues.isEmpty()) lines.append("(none)\n")
        return head + lines + tail
    }

    fun open(ctx: Context, title: String, body: String, fullLog: String) {
        // Marked sensitive: the keyboard and Android's clipboard preview don't show it (kept: it's pasted into the issue).
        Clip.copy(ctx, fullLog.take(50_000), "Tiiny Remote log", secret = true, clear = false)
        val url = "https://github.com/$REPO/issues/new?title=" + Uri.encode(title.trim()) + "&body=" + Uri.encode(body)
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** The dialog: title, what happened, what goes into the issue (shown before sending), and where it goes. */
@Composable
fun ReportDialog(s: UiState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf("") }
    var what by remember { mutableStateOf("") }
    // Not the Search entries: they can name what was searched for or opened, and the issue is public.
    val issues = remember { ApiLog.entries.value.filter { it.error && it.type != "Search" }.take(40) }
    val body = remember(title, what) { Report.body(ctx, title, what, issues, StateLine.build(ctx, s, public = true)) }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("🐞 Bug reporter") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Opens a GitHub issue for the developer in your browser: sign in there and tap Submit. Issues on GitHub are public: anyone can read them (keys, passwords, email addresses and your phone's address are removed; the home addresses of the Tiiny and NAS stay). Only the log's issues go, here and in what's copied for pasting: no search entries, no model names in the state line. Issue lines themselves can still name a model or a chat: read what goes before you submit. For the whole log, use Share log and send it privately.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Field(title, { title = it.take(120) }, "Title", placeholder = "e.g. Chat stops after the first answer")
                Field(what, { what = it.take(2000) }, "What happened", lines = 3, placeholder = "What you did, what you expected, what came instead")
                Text("What goes into the issue:", style = MaterialTheme.typography.labelLarge)
                Text(
                    body, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    runCatching { Report.open(ctx, title, body, buildReport(ctx, s, public = true)) }
                        .onFailure { ApiLog.add("Bug reporter: couldn't open the browser (${it.message})", "Device") }
                    onClose()
                },
                enabled = title.isNotBlank() && what.isNotBlank(),
                modifier = Modifier.whyOff(off(title.isBlank() to "Give it a title.", what.isBlank() to "Say what happened.")),
            ) { BtnLabel("Open GitHub", symbol = "↗", note = "Opens the pre-filled issue in the browser; you submit it there") }
        },
        dismissButton = { TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
