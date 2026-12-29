package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Tiiny: a newer TiinyOS on offer, and its three steps by button (5.8.145, [OsUpdateSteps]). Shown when a
 * version is offered, a job of the Tiiny's update service runs, or an installed update waits for its restart.
 */
@Composable
internal fun OsUpdateCard(s: UiState) {
    val scope = rememberCoroutineScope()
    val online = s.device == DeviceState.ONLINE
    val client = remember(s.settings.tiinyUrl, s.settings.apiKey) { DeviceClient(s.settings.tiinyUrl, s.settings.apiKey) }
    val offer by OsUpdate.offer.collectAsState()
    var dev by remember(client) { mutableStateOf<OsUpdateSteps.Device?>(null) }
    var job by remember(client) { mutableStateOf<OsUpdateSteps.Job?>(null) }
    var looked by remember(client) { mutableStateOf(false) }
    var busy by remember(client) { mutableStateOf(false) }
    var note by remember(client) { mutableStateOf("") }
    var restarting by remember(client) { mutableStateOf(false) } // the restart was asked for here: asked on until the Tiiny answers again
    var ask by remember(client) { mutableStateOf("") } // "install" or "restart": the word asked before it
    var saidJob by remember(client) { mutableStateOf("") }
    var away by remember(client) { mutableStateOf(false) } // no answer while an update runs: expected during an install and the restart

    suspend fun look() {
        try {
            val (d, j) = withContext(Dispatchers.IO) { OsUpdateSteps.look(client) }
            // No answer while a job ran or a restart was awaited: what was known stays, so the asking goes on below.
            if (d == null && j == null && (job?.active == true || dev?.pending == true || restarting)) { away = true; return }
            away = false; if (d != null) restarting = false
            dev = d; job = j; looked = true
            // A job's step in the log when it changes (not its percent): what the update did, and when.
            val words = j?.let { OsUpdateSteps.logged(it) }.orEmpty()
            if (words.isNotEmpty() && words != saidJob) { saidJob = words; ApiLog.add("TiinyOS update, the Tiiny's job: $words", "Device") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // During an install the Tiiny is out of reach for minutes: no fault to tell.
        }
    }

    fun press(what: String) {
        if (busy) return
        busy = true; note = ""
        scope.launch {
            try {
                val version = offer?.version.orEmpty()
                val did = withContext(Dispatchers.IO) {
                    when (what) {
                        "download", "install" -> OsUpdateSteps.start(client, what, version)
                        "cancel" -> { OsUpdateSteps.cancel(client, job?.id?.takeIf { it.isNotEmpty() } ?: throw MediaException("it named no job to cancel")); "Cancel asked for" }
                        else -> { OsUpdateSteps.restart(client); "The Tiiny restarts to finish the update. It is out of reach for a few minutes and locked after it" }
                    }
                }
                if (what == "restart") restarting = true
                note = "$did."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                note = "The Tiiny said no: ${e.message ?: "no answer"}."
            }
            look()
            busy = false
        }
    }

    LaunchedEffect(client, online, offer?.version) { if (online) look() }
    // While a job runs or a restart is awaited: asked every 3 seconds. The Tiiny may be away for a long while during an
    // install (up to 45 minutes, says the code this follows); the asking goes on as long as this section is open.
    val watching = job?.active == true || dev?.pending == true || restarting
    LaunchedEffect(client, watching) {
        if (!watching) return@LaunchedEffect
        while (true) { delay(3_000); look() }
    }

    val v = OsUpdateSteps.view(offer?.version, dev, job, OsUpdateSteps.downloaded(), NasNow.running)
    // An offer the Tiiny has installed meanwhile is no offer: it is asked anew, which takes it away.
    val have = dev?.current.orEmpty()
    val o = offer?.takeIf { have.isEmpty() || OsUpdateSteps.older(have, it.version) }
    LaunchedEffect(client, have, offer?.version) {
        val known = offer?.version ?: return@LaunchedEffect
        if (have.isNotEmpty() && !OsUpdateSteps.older(have, known)) withContext(Dispatchers.IO) { runCatching { OsUpdate.check(client, have) } }
    }
    if (o == null && v.line.isEmpty()) return
    if (o != null) {
        Text(OsUpdate.offered(o), style = MaterialTheme.typography.bodySmall)
        if (o.notes.isNotEmpty()) Text(o.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!looked) return
    if (v.line.isNotEmpty()) Text(v.line, style = MaterialTheme.typography.bodySmall)
    if (away) Text("The Tiiny doesn't answer right now. During an install and the restart that is expected; the app keeps asking while this section is open.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.Center) {
        // A–Z by their word (Download, Install, Restart to finish); ✕ Cancel last.
        v.download?.let { why ->
            OutlinedButton(onClick = { press("download") }, enabled = online && !busy && !away && why == OsUpdateSteps.OK,
                modifier = Modifier.whyOff(off(!online to WhyOff.TIINY, (why != OsUpdateSteps.OK) to why))) {
                BtnLabel("Download", symbol = "⇓", note = "The Tiiny downloads and checks this TiinyOS. Nothing is installed by that, and it can be cancelled")
            }
        }
        v.install?.let { why ->
            OutlinedButton(onClick = { ask = "install" }, enabled = online && !busy && !away && why == OsUpdateSteps.OK,
                modifier = Modifier.whyOff(off(!online to WhyOff.TIINY, (why != OsUpdateSteps.OK) to why))) {
                BtnLabel("Install", symbol = "⬆", note = "Install the downloaded TiinyOS. Asks first")
            }
        }
        v.restart?.let { why ->
            OutlinedButton(onClick = { ask = "restart" }, enabled = online && !busy && !away && why == OsUpdateSteps.OK,
                modifier = Modifier.whyOff(off(!online to WhyOff.TIINY, (why != OsUpdateSteps.OK) to why))) {
                BtnLabel("Restart to finish", symbol = "🔄", note = "Restart the Tiiny so the installed update takes effect. Asks first")
            }
        }
        if (v.cancel) OutlinedButton(onClick = { press("cancel") }, enabled = online && !busy && !away, modifier = Modifier.whyOff(off(!online to WhyOff.TIINY))) {
            BtnLabel("Cancel", symbol = "✕", note = "Stop the download. Once the Tiiny installs, it has to finish")
        }
    }
    Explain("Three steps, each by your tap; nothing here happens by itself. Download: the Tiiny fetches and checks the version; that can be cancelled. Install: the Tiiny stops its models and installs it, which can take a good while and can't be stopped; it may be out of reach meanwhile. Restart to finish: the Tiiny restarts once, and the new TiinyOS runs. This follows the Tiiny's own update service; the TiinyOS app on your PC does the same.")

    if (ask.isNotEmpty()) {
        val install = ask == "install"
        ScaledAlertDialog(
            onDismissRequest = { ask = "" },
            title = { Text(if (install) "Install TiinyOS ${offer?.version.orEmpty()}?" else "Restart the Tiiny to finish the update?") },
            text = {
                Text(
                    if (install) "The Tiiny stops its models and installs the update. That can take a good while, it can't be stopped once it has begun, and the Tiiny may be out of reach meanwhile. Keep it powered. Afterwards it waits for a restart, which you start here."
                    else "The loaded models are unloaded and the Tiiny restarts into the new TiinyOS. It's back in a few minutes, locked until unlocked.",
                )
            },
            confirmButton = {
                TextButton(onClick = { val what = ask; ask = ""; press(what) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    // buttons A–Z: one button, with one of two words.
                    if (install) BtnLabel("Install", symbol = "⬆", note = "Install it now") else BtnLabel("Restart", symbol = "🔄", note = "Restart it now")
                }
            },
            dismissButton = { TextButton(onClick = { ask = "" }) { BtnLabel("Not now", symbol = "✕", note = "Nothing happens to the Tiiny") } },
        )
    }
}
