package app.tiinyremote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Disk clean-up on the Tiiny (5.8.109), which TiinyOS has since service 0.1.64: the Tiiny looks for what is left over
 * on its disk, by kind, and removes the kinds it is told to. What counts as left over is the Tiiny's decision; the app
 * shows what it found and passes on the kinds ticked.
 *
 * Tiiny's developer pages (read 25 Dec 2026) don't describe these requests. They were learnt from the MIT-licensed
 * tiiny-control-panel (github.com/0xStian/tiiny-control-panel, v1.7.1) and the first one was checked on a Tiiny with
 * service 0.1.64 on 25 Dec: without the Tiiny's own id in X-Device-Id it answers 400 INVALID_DEVICE_TARGET, with the
 * serial number from /api/v1/sys/device_info it answers {api_version: 1, categories: [4], device_id, enabled: true}.
 *   GET  …/capabilities       is it available
 *   POST …/scans              look (no body; nothing is removed); good for a few minutes and for one clean-up
 *   GET  …/scans/ID           how far it is, and what it found by kind
 *   POST …/jobs               {request_id, scan_id, categories}: remove these kinds
 *   GET  …/jobs/REQUEST_ID    how far that is, and what it freed
 * A TiinyOS without them answers 404 with no JSON: the card then says which service it needs.
 */
object CleanUp {
    const val BASE = "/api/v1/sys/storage/cleanup"
    const val SINCE = "0.1.64"

    /** The Tiiny's four kinds by their own names, in words. Another kind shows under its own name. */
    internal val KINDS = mapOf(
        "invalid_downloads" to "Broken downloads",
        "model_installation_files" to "Model installation files",
        "unused_agent_images" to "Unused agent files",
        "unused_update_files" to "Unused update files",
    )

    fun kindName(kind: String): String = KINDS[kind] ?: kind.replace('_', ' ').replaceFirstChar { it.uppercase() }

    data class Kind(val kind: String, val count: Int, val bytes: Long, val missing: Boolean)
    data class Scan(val id: String, val done: Boolean, val state: String, val kinds: List<Kind>, val percent: Int)
    data class Job(val id: String, val done: Boolean, val state: String, val percent: Int, val removed: Int, val skipped: Int, val failed: Int, val freed: Long?)

    /** null: this TiinyOS doesn't have it; else whether it is switched on there, and if not, why. */
    data class Can(val enabled: Boolean, val why: String = "")

    /** The Tiiny said no; [code] is its own reason. */
    class Refused(val code: String, message: String) : Exception(message)

    private val SCANNED = setOf("ready", "partial", "failed")
    private val CLEANED = setOf("succeeded", "partial", "failed")
    private val OLD_LIST = setOf("SCAN_EXPIRED", "SCAN_NOT_FOUND", "SCAN_ALREADY_USED")
    private val NOT_ME = setOf("DEVICE_TARGET_MISMATCH", "INVALID_DEVICE_TARGET")

    /** The Tiiny's refusal in words; an unknown one with its own code and text. */
    internal fun reason(code: String, message: String, http: Int): String = when (code) {
        in OLD_LIST -> "The list is too old or was used already. Look again, then clean up."
        "SCAN_BUSY" -> "The Tiiny is looking already. Try again in a moment."
        "CLEANUP_IN_PROGRESS" -> "The Tiiny is cleaning up already. Wait until that's done."
        "CLEANUP_DISABLED" -> "The Tiiny says disk clean-up isn't available on it."
        "STORAGE_NOT_READY" -> "The Tiiny's disk isn't ready. After a restart, unlock it first."
        "CLEANUP_STATE_UNAVAILABLE" -> "The Tiiny can't clean up right now. Try again later."
        in NOT_ME -> "The Tiiny took this for a request to another Tiiny. Try again."
        else -> "The Tiiny refused" + (if (code.isNotBlank()) " ($code)" else " (HTTP $http)") +
            (if (message.isNotBlank()) ": " + message.replace(Regex("\\s+"), " ").take(160) else ".")
    }

    private fun JSONObject.count(key: String): Long = (opt(key) as? Number)?.toLong()?.coerceAtLeast(0) ?: 0L

    internal fun scanOf(o: JSONObject): Scan {
        val state = o.optString("state").lowercase(Locale.ROOT)
        val list = o.optJSONArray("categories") ?: JSONArray()
        val kinds = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { it.optString("category").isNotBlank() }.map {
            Kind(it.optString("category"), it.count("candidate_count").toInt(), it.count("estimated_bytes"), it.optString("state") == "unavailable")
        }
        return Scan(o.optString("scan_id"), state in SCANNED, state, kinds, (o.optJSONObject("progress")?.count("percent") ?: 0L).coerceAtMost(100).toInt())
    }

    internal fun jobOf(o: JSONObject, requestId: String): Job {
        val state = o.optString("state").lowercase(Locale.ROOT)
        return Job(
            o.optString("request_id").ifBlank { requestId }, state in CLEANED, state,
            (o.optJSONObject("progress")?.count("percent") ?: 0L).coerceAtMost(100).toInt(),
            o.count("removed_count").toInt(), o.count("skipped_count").toInt(), o.count("failed_count").toInt(),
            (o.opt("freed_bytes") as? Number)?.toLong()?.coerceAtLeast(0),
        )
    }

    /** A size for people: "3.4 GB", "120 MB", "0 MB". */
    internal fun size(bytes: Long): String =
        if (bytes >= 1_000_000_000L) gbOf(bytes) else "${Math.round(bytes / 1e6)} MB"

    internal fun items(n: Int): String = "$n item" + if (n == 1) "" else "s"

    /** Why nothing is looked for or removed now; null: go ahead. A clean-up beside a download or a job could take files in use. */
    internal fun notNow(downloading: Boolean, working: Boolean, nasJob: String?): String? = when {
        downloading -> "A download is running on the Tiiny: wait until it's done."
        nasJob != null -> "The NAS is running a job ($nasJob): wait until it's done."
        working -> WhyOff.WORKING
        else -> null
    }

    /** What a finished clean-up says. */
    internal fun done(j: Job): String =
        (if (j.state == "failed") "The clean-up failed" else if (j.state == "partial") "Cleaned up in part" else "Cleaned up") +
            (j.freed?.let { ": ${size(it)} freed" } ?: "") + " (${items(j.removed)} removed" +
            (if (j.skipped > 0) ", ${j.skipped} skipped" else "") + (if (j.failed > 0) ", ${j.failed} failed" else "") + ")."

    /** The Tiiny's serial number per address, read once: it goes only back to the Tiiny, in X-Device-Id, and never into the log. */
    private val ids = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun id(c: DeviceClient): String = ids[c.base] ?: run {
        val info = c.request("GET", "/api/v1/sys/device_info", null, 8, log = false, quiet = true)
        val sn = if (info.ok) runCatching { AskedOnce.idOf(info.json()) }.getOrNull() else null
        sn?.also { ids[c.base] = it } ?: throw MediaException("The Tiiny didn't say its serial number (HTTP ${info.code}), which its clean-up asks for.")
    }

    /** null: this TiinyOS doesn't know the request at all. Throws [Refused] with the Tiiny's reason. */
    private fun call(c: DeviceClient, method: String, path: String, body: JSONObject? = null): JSONObject? {
        val r = c.plain(method, BASE + path, body, 30, mapOf("X-Device-Id" to id(c)))
        val o = runCatching { JSONObject(r.text.trim()) }.getOrNull()
        if (r.code == 404 && o == null) return null
        if (r.ok && o != null) return o
        val inner = o?.optJSONObject("error") ?: o?.optJSONObject("detail") ?: o
        val code = inner?.optString("code").orEmpty()
        if (code in NOT_ME) ids.remove(c.base) // read again next time: the Tiiny may have been swapped at this address
        throw Refused(code, reason(code, inner?.optString("message").orEmpty(), r.code))
    }

    fun can(c: DeviceClient): Can? = try {
        call(c, "GET", "/capabilities")?.let { Can(it.opt("enabled") != false, if (it.opt("enabled") == false) reason("CLEANUP_DISABLED", "", 200) else "") }
    } catch (e: Refused) {
        if (e.code == "CLEANUP_DISABLED") Can(false, e.message.orEmpty()) else throw e
    }

    /** Start looking; nothing is removed. Without a body: the other project found that even "{}" is refused. */
    fun scan(c: DeviceClient): Scan {
        val s = scanOf(call(c, "POST", "/scans") ?: throw MediaException("This TiinyOS has no disk clean-up yet: it comes with service $SINCE."))
        if (!Regex("[\\w.:-]{1,80}").matches(s.id)) throw MediaException("The Tiiny didn't start looking.")
        return s
    }

    /** null: the Tiiny no longer has this list. */
    fun scanNow(c: DeviceClient, id: String): Scan? = try {
        call(c, "GET", "/scans/${c.quote(id)}")?.let { scanOf(it) }
    } catch (e: Refused) {
        if (e.code in OLD_LIST) null else throw e
    }

    /** Remove what [scanId] found of [kinds]. The request's own id lets the Tiiny tell a repeat from a new one. */
    fun start(c: DeviceClient, scanId: String, kinds: List<String>): Job {
        val rid = java.util.UUID.randomUUID().toString()
        val body = JSONObject().put("request_id", rid).put("scan_id", scanId).put("categories", JSONArray(kinds.distinct().sorted()))
        return jobOf(call(c, "POST", "/jobs", body) ?: throw MediaException("This TiinyOS has no disk clean-up yet: it comes with service $SINCE."), rid)
    }

    /** null: the Tiiny no longer knows this clean-up. */
    fun jobNow(c: DeviceClient, id: String): Job? = try {
        call(c, "GET", "/jobs/${c.quote(id)}")?.let { jobOf(it, id) }
    } catch (e: Refused) {
        if (e.code == "JOB_NOT_FOUND") null else throw e
    }
}

/** Models, beside the free space (5.8.134; Settings → Tiiny before): look for what can go, tick the kinds, confirm, see what was freed. */
@Composable
internal fun CleanUpCard(s: UiState, heading: Boolean = true) {
    val scope = rememberCoroutineScope()
    val online = s.device == DeviceState.ONLINE
    val client = remember(s.settings.tiinyUrl, s.settings.apiKey) { DeviceClient(s.settings.tiinyUrl, s.settings.apiKey) }
    var can by remember(client) { mutableStateOf<CleanUp.Can?>(null) }
    var asked by remember(client) { mutableStateOf(false) }
    var scan by remember(client) { mutableStateOf<CleanUp.Scan?>(null) }
    var job by remember(client) { mutableStateOf<CleanUp.Job?>(null) }
    var picked by remember(client) { mutableStateOf(emptySet<String>()) }
    var busy by remember(client) { mutableStateOf(false) }
    var note by remember(client) { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }

    suspend fun <T> tiiny(what: () -> T): T? = try {
        withContext(Dispatchers.IO) { what() }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        note = e.message ?: "The Tiiny didn't answer."
        null
    }

    // Asked once the Tiiny is reachable: can it do this at all.
    LaunchedEffect(client, online) {
        if (!online || asked) return@LaunchedEffect
        note = ""
        val r = tiiny { CleanUp.can(client) to true }
        if (r != null) { can = r.first; asked = true }
    }
    // A list being made: asked every 2 seconds, for 3 minutes at most.
    LaunchedEffect(scan?.id, scan?.done) {
        val id = scan?.takeIf { !it.done }?.id ?: return@LaunchedEffect
        repeat(90) {
            delay(2_000)
            // No answer this time (5.8.112): asked again in 2 seconds. It gave up at the first miss, and the card stood
            // at "Looking…" with both buttons greyed until the page was left.
            val now = tiiny { CleanUp.scanNow(client, id) to true } ?: return@repeat
            note = ""
            scan = now.first
            if (now.first?.done != false) {
                now.first?.let { f -> ApiLog.add("Disk clean-up: the Tiiny found " + f.kinds.joinToString(", ") { "${CleanUp.kindName(it.kind)} ${CleanUp.size(it.bytes)}" }.ifBlank { "nothing" }, "Device") }
                if (now.first == null) note = "The Tiiny no longer has that list. Look again."
                return@LaunchedEffect
            }
        }
        note = "The Tiiny is still looking after 3 minutes. Look again later."
        scan = null
    }
    // A clean-up at work: asked every 2 seconds, for 20 minutes at most.
    LaunchedEffect(job?.id, job?.done) {
        val id = job?.takeIf { !it.done }?.id ?: return@LaunchedEffect
        repeat(600) {
            delay(2_000)
            val now = tiiny { CleanUp.jobNow(client, id) to true } ?: return@repeat // as above: asked again
            note = ""
            job = now.first
            if (now.first?.done != false) {
                now.first?.let { ApiLog.add("Disk clean-up: " + CleanUp.done(it), "Device") }
                if (now.first == null) note = "The Tiiny no longer says how that clean-up went. Its storage figure (Models) shows what is free now."
                return@LaunchedEffect
            }
        }
        note = "The Tiiny is still cleaning up after 20 minutes. Its storage figure (Models) shows what it freed."
        job = null // the buttons come back: Look again says how the disk stands
    }

    if (heading) Text("Disk clean-up", style = MaterialTheme.typography.labelMedium)
    // How it stands is said in plain text, not as an explanation (5.8.134): with explanations off the window was empty
    // while the Tiiny couldn't be reached or didn't have this yet.
    val c = can
    when {
        !online -> Text("Disk clean-up: shown when the Tiiny is reachable.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        !asked -> Text(note.ifBlank { "Disk clean-up: asking the Tiiny…" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        c == null -> Text("Disk clean-up comes with TiinyOS service ${CleanUp.SINCE}: this Tiiny doesn't have it yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        !c.enabled -> Text(c.why.ifBlank { "The Tiiny says disk clean-up isn't available on it." }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> {
            val why = CleanUp.notNow(s.downloads.isNotEmpty(), Work.jobRunning() || busy, NasNow.running?.ifBlank { "a job" })
            val sc = scan
            val jb = job
            when {
                jb != null && !jb.done -> {
                    LinearProgressIndicator(progress = { jb.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("Cleaning up… ${jb.percent}%. It goes on on the Tiiny when you close this window.", style = MaterialTheme.typography.bodySmall)
                }
                sc != null && !sc.done -> {
                    LinearProgressIndicator(progress = { sc.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("Looking… ${sc.percent}%", style = MaterialTheme.typography.bodySmall)
                }
                sc != null -> {
                    val found = sc.kinds.filter { !it.missing && it.count > 0 }
                    if (found.isEmpty()) Text("The Tiiny found nothing to remove.", style = MaterialTheme.typography.bodySmall)
                    // A–Z by the name shown.
                    for (k in sc.kinds.sortedBy { CleanUp.kindName(it.kind) }) {
                        val has = !k.missing && k.count > 0
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = k.kind in picked, onCheckedChange = { on -> picked = if (on) picked + k.kind else picked - k.kind }, enabled = has)
                            Text(
                                CleanUp.kindName(k.kind) + ": " + if (k.missing) "couldn't be checked" else if (!has) "nothing" else "${CleanUp.size(k.bytes)}, ${CleanUp.items(k.count)}",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (sc.state == "partial") Text("The Tiiny couldn't check everything this time.", style = MaterialTheme.typography.bodySmall)
                }
            }
            jb?.takeIf { it.done }?.let { Text(CleanUp.done(it), style = MaterialTheme.typography.bodySmall) }
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            val idle = (sc == null || sc.done) && (jb == null || jb.done)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // A–Z: Clean up, Look.
                val chosen = sc?.takeIf { it.done }?.kinds.orEmpty().filter { it.kind in picked && !it.missing && it.count > 0 }
                OutlinedButton(
                    onClick = { confirm = true },
                    enabled = idle && chosen.isNotEmpty() && why == null,
                    modifier = Modifier.whyOff(off((why != null) to why.orEmpty(), chosen.isEmpty() to "Look first, then tick what should go.")),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { BtnLabel("Clean up", symbol = "🧹", note = "Remove the ticked kinds from the Tiiny's disk. Asks first") }
                Spacer(Modifier.width(Space.gap))
                OutlinedButton(
                    onClick = {
                        note = ""
                        busy = true
                        scope.launch {
                            val started = tiiny { CleanUp.scan(client) }
                            busy = false
                            if (started != null) { scan = started; job = null; picked = emptySet() }
                        }
                    },
                    enabled = idle && why == null,
                    modifier = Modifier.whyOff(off((why != null) to why.orEmpty())),
                ) { BtnLabel(if (sc == null) "Look" else "Look again", symbol = "🔍", note = "Ask the Tiiny what is left over on its disk. Nothing is removed") }
            }
            Explain(
                "Disk clean-up: the Tiiny looks for what is left over on its disk (broken downloads, files from installing models, unused agent and update files). " +
                    "Look removes nothing. What counts as left over is the Tiiny's decision; only the kinds you tick are removed. Not while a download or a job runs.",
            )
            if (confirm) {
                val chosen = sc?.kinds.orEmpty().filter { it.kind in picked && !it.missing && it.count > 0 }.sortedBy { CleanUp.kindName(it.kind) }
                ScaledAlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Remove ${CleanUp.size(chosen.sumOf { it.bytes })} from the Tiiny?") },
                    text = {
                        Column {
                            for (k in chosen) Text("${CleanUp.kindName(k.kind)}: ${CleanUp.size(k.bytes)}, ${CleanUp.items(k.count)}")
                            Text("This can't be undone.")
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            confirm = false
                            val list = sc ?: return@TextButton
                            note = ""
                            busy = true
                            scope.launch {
                                val started = tiiny { CleanUp.start(client, list.id, chosen.map { it.kind }) }
                                busy = false
                                if (started != null) {
                                    ApiLog.add("Disk clean-up: asked the Tiiny to remove " + chosen.joinToString(", ") { CleanUp.kindName(it.kind) }, "Device")
                                    job = started; scan = null; picked = emptySet()
                                }
                            }
                        }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            BtnLabel("Remove", Icons.Filled.Delete, note = "Remove these kinds now")
                        }
                    },
                    dismissButton = { TextButton(onClick = { confirm = false }) { BtnLabel("Cancel", symbol = "✕", note = "Nothing is removed") } },
                )
            }
        }
    }
}
