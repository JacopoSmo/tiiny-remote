package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * What a working model (⏳) is doing: the tasks the Tiiny lists for it (who asked, what kind, how long), this app's
 * own requests to it with what they're for, and the NAS agent's running job. Read again every 3 seconds while open.
 */
@Composable
fun WorkDialog(model: ModelInfo, settings: AppSettings, onInterrupt: () -> Unit, onGo: () -> Unit = {}, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var lines by remember { mutableStateOf(listOf(WorkText.Line("Asking the Tiiny…"))) }
    var askNas by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model.id) {
        while (isActive) {
            lines = withContext(Dispatchers.IO) { WorkText.lines(ctx, model, settings) }
            delay(3000)
        }
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        // The name may break after its hyphens and dots: a long one was cut in mid-word ("Uncensore / d").
        title = { ClosableTitle(onClose) { Text("What ${WorkText.breakable(model.name.substringAfterLast('/'))} is doing") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // Where a job runs: its page opens, and this window and the status menu close (5.8.54: the menu stayed
                // open over the page). The first job's button sits left of Interrupt; a further job with another
                // page keeps its own under its line.
                val go: (String) -> Unit = { page -> Nav.request.value = page; onClose(); onGo() }
                val first = lines.firstOrNull { it.go.isNotBlank() }
                for (l in lines) {
                    Text(l.text, style = MaterialTheme.typography.bodyMedium)
                    if (l.go.isNotBlank() && l.go != first?.go) TextButton(onClick = { go(l.go) }) {
                        BtnLabel("Go to job", note = "Open the page this job runs on", link = true)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    if (first != null) TextButton(onClick = { go(first.go) }) {
                        BtnLabel("Go to job", note = "Open the page this job runs on", link = true)
                    }
                    // Stuck? Ends every chat answer on the Tiiny (whoever asked; only chat answers, said by Tiiny support 21 Dec); the models stay loaded. Asks with a second tap;
                    // while the NAS runs a job it names the job and asks in a window, as Unload does (5.8.83).
                    val nasJob = NasNow.running
                    if (nasJob != null) DangerButton("Interrupt", onClick = { askNas = nasJob }, symbol = "■",
                        note = "Stuck? Ends every chat answer on the Tiiny; asks first, as the NAS is running a job there")
                    else DangerButton("Interrupt", onClick = { onInterrupt(); onClose() }, symbol = "■", twice = true,
                        asks = "Tap again: end every chat answer on the Tiiny (chats, tests, NAS jobs)", note = "Stuck? Ends every chat answer on the Tiiny; images, video, OCR and 3D go on, and the models stay loaded. Tap twice")
                }
            }
        },
        confirmButton = {},
    )
    // Its own window, after this one (one ✕ per window).
    askNas?.let { job ->
        ScaledAlertDialog(
            onDismissRequest = { askNas = null },
            title = { Text("Interrupt on the Tiiny?") },
            text = { Text("The NAS is running \"$job\". Interrupting ends every chat answer on the Tiiny, that job's current answer too; the job goes on with its next step, and the models stay loaded. Images, video, OCR and 3D go on.") },
            confirmButton = { StopButton(onClick = { askNas = null; onInterrupt(); onClose() }, text = "Interrupt", note = "End every chat answer on the Tiiny now, the NAS job's current answer too") },
            dismissButton = { TextButton(onClick = { askNas = null }) { BtnLabel("Cancel", symbol = "✕", note = "Leave the Tiiny as it is") } },
        )
    }
}

/**
 * The models with ⏳ also where the app itself has work on one (5.8.52): the Tiiny's own report came up to a minute
 * late for an image, and not at all between the requests of a long job.
 */
@Composable
internal fun List<ModelInfo>.withOwnWork(): List<ModelInfo> {
    val tick by Work.changes.collectAsState()
    val nas by Work.nasNow.collectAsState()
    return remember(this, tick, nas) { map { if (!it.busy && it.running && (Work.busy(it.id) || Work.nasUses(it.id, nas))) it.copy(busy = true) else it } }
}

object WorkText {
    /** A task the Tiiny lists without saying whose it is or what kind: "API", or the app's own technical names. */
    internal fun unnamed(t: Work.Task) = t.app == "API" || t.app == Work.IMAGE_APP_ID || t.app == Work.APP_ID

    /** The kind of work, when the Tiiny says one: not its filler words, and not the asker's name again. */
    internal fun kindSaid(t: Work.Task): String? =
        t.kind.takeIf { it.isNotBlank() && it != "work" && !it.equals("API", ignoreCase = true) && !it.equals(t.app, ignoreCase = true) && !it.equals(Work.IMAGE_APP_ID, ignoreCase = true) }

    /** One line of the window; [go]: the page its job runs on ("Go to job"), or blank. */
    data class Line(val text: String, val go: String = "")

    /** A model's name that may wrap after "-", "." and "_" (zero-width spaces), never in mid-word. */
    internal fun breakable(name: String) = name.replace(Regex("([-._])(?=\\S)"), "$1\u200B")

    /** The page a job of the app runs on: the one it named, else by how its line begins (chats, Code, the tests). */
    internal fun goOf(m: Work.Running): String = m.go.ifBlank {
        when {
            m.what.startsWith("Chat:") -> "chat"
            m.what.startsWith("Code:") -> "code"
            listOf("Quality test", "Speed test", "Temperature test", "Decision test", "Memory test", "Reuse check", "Science test", "Translate test", "Truth test", "Writing a new Quality set", "Reviewing the recommended").any { m.what.startsWith(it) } -> "test"
            else -> ""
        }
    }

    /** The line for one of the app's jobs: whose, what for, how far, since when. */
    internal fun own(m: Work.Running, since: String) = "${m.who}: ${m.what}" + (if (m.step.isNotBlank() && m.step != m.what) " · ${m.step}" else "") + since

    fun lines(ctx: android.content.Context, model: ModelInfo, settings: AppSettings): List<Line> {
        val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
        val tasks = try {
            val r = c.request("GET", "/api/v1/npu/status", null, 5, log = false)
            if (r.ok) Work.tasksOf(r.json(), model.id) else null
        } catch (e: Exception) {
            null
        }
        val mine = Work.now(model.id)
        val out = ArrayList<Line>()
        val now = System.currentTimeMillis()
        fun since(t: Long?) = t?.let { " · for " + ago(now - it) }.orEmpty()
        // This app's own work first: it knows what for.
        for (m in mine) out.add(Line(own(m, since(m.since)), goOf(m)))
        // The Tiiny's list, without the app's own tasks (already said above, with what for): one unnamed task of the
        // Tiiny's for each of the app's jobs is that job (video, 3D and image requests carry no name the Tiiny shows).
        var hide = mine.size
        val others = tasks.orEmpty().filter { t -> if (hide > 0 && unnamed(t)) { hide--; false } else true }.toMutableList()
        // An automation the app started on the NAS is said above by kind and name: the Tiiny's NAS entries are that one.
        if (mine.any { it.who == "NAS agent" }) others.removeAll { it.app == Work.NAS_APP_ID }
        val nasTasks = others.filter { it.app == Work.NAS_APP_ID }
        // The NAS agent's running job, with its own progress line: asked for whenever the Tiiny lists work of the NAS
        // or work without a name (the agent's video, image and 3D requests carry none), or lists nothing at all.
        val nameless = others.filter { it.app == "API" }
        if (nasTasks.isNotEmpty() || nameless.isNotEmpty() || (mine.isEmpty() && tasks.orEmpty().isEmpty())) {
            val job = try {
                if (NightShift.ready(ctx)) NasAgent.jobs(NightShift.connectors(ctx), log = false).firstOrNull { it.status == "running" } else null
            } catch (e: Exception) {
                null
            }
            if (job != null) {
                out.add(Line("NAS agent: ${job.title}" + (if (job.progress.isNotBlank()) " · ${job.progress}" else "") +
                    (if (job.started > 0) since(job.started) else ""), "nightqueue"))
                // That job is the NAS's task here, or one of the nameless ones.
                if (nasTasks.isNotEmpty()) others.removeAll(nasTasks.toSet()) else nameless.firstOrNull()?.let { others.remove(it) }
            }
        }
        for (t in others) {
            val who = when (t.app) {
                Work.APP_ID, Work.IMAGE_APP_ID -> "This app"
                Work.NAS_APP_ID -> "NAS agent"
                "API" -> "A program that doesn't give its name (another app, or an older Tiiny Remote or NAS agent)"
                else -> t.app
            }
            out.add(Line(who + (kindSaid(t)?.let { ": $it" } ?: ": the Tiiny doesn't say what") + since(t.since) + if (t.waiting > 0) " · ${t.waiting} more waiting" else ""))
        }
        if (out.isEmpty()) out.add(Line(
            when {
                tasks == null -> "The Tiiny didn't say (no answer to its status)."
                model.busy -> "The Tiiny reports it busy, but doesn't say for whom. It may be Tiiny's own apps on your computer (TiinyOS), or a request that has just ended."
                else -> "Nothing right now: it's loaded and waiting."
            }
        ))
        return out
    }

    private fun ago(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s < 60) "$s s" else if (s < 3600) "${s / 60} min ${s % 60} s" else "${s / 3600} h ${s % 3600 / 60} min"
    }
}
