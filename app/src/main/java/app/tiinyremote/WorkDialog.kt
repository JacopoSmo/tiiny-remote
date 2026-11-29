package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
fun WorkDialog(model: ModelInfo, settings: AppSettings, onInterrupt: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var lines by remember { mutableStateOf(listOf("Asking the Tiiny…")) }
    LaunchedEffect(model.id) {
        while (isActive) {
            lines = withContext(Dispatchers.IO) { WorkText.lines(ctx, model, settings) }
            delay(3000)
        }
    }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("What ${model.name.substringAfterLast('/')} is doing") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in lines) Text(l, style = MaterialTheme.typography.bodyMedium)
                // Stuck? Ends every task on the Tiiny (whoever asked); the models stay loaded. Asks with a second tap.
                var sure by remember { mutableStateOf(false) }
                TextButton(onClick = { if (sure) { onInterrupt(); onClose() } else sure = true }) {
                    if (sure) Text("Tap again: end every task on the Tiiny (chats, tests, NAS jobs)", color = MaterialTheme.colorScheme.error)
                    else BtnLabel("Interrupt", symbol = "■")
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { BtnLabel("Close", icon = androidx.compose.material.icons.Icons.Filled.Close) } },
    )
}

object WorkText {
    fun lines(ctx: android.content.Context, model: ModelInfo, settings: AppSettings): List<String> {
        val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
        val tasks = try {
            val r = c.request("GET", "/api/v1/npu/status", null, 5, log = false)
            if (r.ok) Work.tasksOf(r.json(), model.id) else null
        } catch (e: Exception) {
            null
        }
        val mine = Work.now(model.id)
        val out = ArrayList<String>()
        val now = System.currentTimeMillis()
        fun since(t: Long?) = t?.let { " · for " + ago(now - it) }.orEmpty()
        // This app's own work first: it knows what for.
        for (m in mine) out.add("This app: ${m.what}${since(m.since)}")
        // The Tiiny's list, without the app's own tasks (already said above, with what for).
        val others = tasks.orEmpty().filter { it.app != Work.APP_ID || mine.isEmpty() }
        val nasTasks = others.filter { it.app == Work.NAS_APP_ID }
        for (t in others - nasTasks.toSet()) {
            val who = when (t.app) {
                Work.APP_ID -> "This app"
                "API" -> "A program without a name (an older Tiiny Remote or NAS agent, or another app)"
                else -> t.app
            }
            out.add("$who: ${t.kind}${since(t.since)}" + if (t.waiting > 0) " · ${t.waiting} more waiting" else "")
        }
        // The NAS agent's running job, with its own progress line.
        if (nasTasks.isNotEmpty() || (mine.isEmpty() && tasks.orEmpty().isEmpty())) {
            val job = try {
                if (NightShift.ready(ctx)) NasAgent.jobs(NightShift.connectors(ctx), log = false).firstOrNull { it.status == "running" } else null
            } catch (e: Exception) {
                null
            }
            if (job != null) out.add("NAS agent: ${job.title}" + (if (job.progress.isNotBlank()) " · ${job.progress}" else "") +
                (if (job.started > 0) since(job.started) else ""))
            else if (nasTasks.isNotEmpty()) for (t in nasTasks) out.add("NAS agent: ${t.kind}${since(t.since)}")
        }
        if (out.isEmpty()) out.add(
            when {
                tasks == null -> "The Tiiny didn't say (no answer to its status)."
                model.busy -> "The Tiiny reports it busy, but doesn't say for whom. It may be Tiiny's own apps on your PC (TiinyOS), or a request that has just ended."
                else -> "Nothing right now: it's loaded and waiting."
            }
        )
        return out
    }

    private fun ago(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s < 60) "$s s" else if (s < 3600) "${s / 60} min ${s % 60} s" else "${s / 3600} h ${s % 3600 / 60} min"
    }
}
