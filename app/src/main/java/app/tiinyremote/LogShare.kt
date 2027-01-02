@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.List
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.content.Intent
import java.util.Locale

// Sharing the log (Activity): the report and its numbers.
internal fun pct(v: Double?): String {
    if (v == null) return "?%"
    return if (v % 1.0 == 0.0) "${v.toInt()}%" else String.format(Locale.ROOT, "%.1f%%", v)
}

internal fun fmtSec(s: Int): String = Tools.fmtDuration(s.toLong()) // one way of writing a duration (5.8.114); from an hour on "1 h 5 min"

/**
 * For 🔬 Analyse after an error or a failed System test: the 15 minutes before [at] (now when 0) and 10 after; when the
 * log holds nothing then, the newest 50 entries.
 */
internal fun recentEntries(at: Long = 0L): List<LogEntry> {
    // From a System test's start: its whole run (up to 10 minutes) and its report at the end.
    val end = if (at > 0) at + 10 * 60_000L else Long.MAX_VALUE
    val start = (if (at > 0) at else System.currentTimeMillis()) - 15 * 60_000L
    return ApiLog.entries.value.filter { it.ms in start..end }.take(400).ifEmpty { ApiLog.entries.value.take(50) }
}

/** Everything useful for debugging in one text: status, the API log and the unlock log. No keys or passwords. */
/**
 * How things stand, in two lines, at the top of everything the app hands on about itself (5.8.21): 🔬 Analyse, Share
 * log, the 🐞 Bug reporter, a copied System test. Versions and states only: no addresses, names or keys. [public] (a
 * GitHub issue): how many models are loaded, not which.
 */
object StateLine {
    /** The TiinyOS service version seen last ([OsSeen]). */
    val tiinyOs: String? get() = OsSeen.now
    @Volatile var agent: String? = null

    fun build(ctx: Context, s: UiState, public: Boolean = false): String {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val running = s.models.filter { it.running }
        val npu = running.sumOf { it.npuUsage ?: 0.0 }.let { Math.round(it) }
        val first = listOfNotNull(
            "Tiiny Remote $version",
            "Android ${android.os.Build.VERSION.RELEASE}",
            tiinyOs?.let { "TiinyOS service $it" },
            agent?.let { v -> "NAS agent $v" + if (NasAgent.older(v, NasAgent.NEWEST)) " (older than ${NasAgent.NEWEST})" else " (newest)" },
        ).joinToString(" · ")
        val where = when (s.vpn.onHome) { true -> "At home"; false -> "Away"; null -> "Network unknown" } +
            if (s.vpn.active) ", WireGuard on" else if (s.vpn.tailscale) ", Tailscale on" + (if (s.vpn.overTailscale) " (the Tiiny reached over it)" else "") else if (s.vpn.onHome == false) ", VPN off" else ""
        val tiiny = "Tiiny " + when (s.device) {
            DeviceState.ONLINE -> "online, unlocked"
            DeviceState.LOCKED -> "locked"
            DeviceState.UPDATING -> "unlocked, TiinyOS being updated"
            DeviceState.RESTART_DUE -> "unlocked, waits for the restart that finishes its update"
            DeviceState.STARTING -> "unlocked, its services starting"
            else -> "not reached"
        }
        val models = "${running.size} loaded" + (if (npu > 0) ", NPU $npu%" else "") +
            if (!public && running.isNotEmpty()) " (" + running.take(3).joinToString(", ") { it.name } + (if (running.size > 3) " +${running.size - 3}" else "") + ")" else ""
        val second = listOf(where, tiiny, models, "helper " + if (s.settings.helperOn) "on" else "off",
            "Night shift " + if (s.settings.nightShift) "on" else "off").joinToString(" · ")
        return ApiLog.redact("$first\n$second")
    }
}

/**
 * [public]: for a place anyone can read (the 🐞 Bug reporter's GitHub issue, 5.8.28): the state without the models'
 * names, and only the log's issues, without the Search entries (they can name what was searched for or opened).
 */
internal fun buildReport(ctx: Context, s: UiState, types: Set<String>? = null, errorsOnly: Boolean = false, picked: List<LogEntry>? = null, public: Boolean = false): String {
    return buildString {
        append(StateLine.build(ctx, s, public)).append('\n')
        append("Status: ").append(s.device).append(ApiLog.redact(s.deviceMessage).takeIf { it.isNotBlank() }?.let { " $it" } ?: "").append("\n\n")
        // The same choice as the Activity screen, so Share sends exactly what's shown.
        val shown = picked ?: ApiLog.entries.value.filter { (types == null || it.type in types) && (!(errorsOnly || public) || it.error) && !(public && (it.type == "Search" || it.text.startsWith(TraceLog.MARK))) }.take(ApiLog.SHOWN)
        append("== Log (newest first)")
        if (public) append(": issues only, without Search")
        if (picked != null) append(": ${picked.size} chosen entr${if (picked.size == 1) "y" else "ies"}")
        else {
            if (types != null) append(": ").append(types.joinToString(", "))
            if (errorsOnly) append(", issues only")
        }
        append(" ==\n")
        append(if (shown.isEmpty()) "(none)" else LogDays.text(shown) { "${it.time}  [${ApiLog.shown(it.type)}] ${it.text}" })
    }
}

internal fun shareLog(ctx: Context, s: UiState, types: Set<String>? = null, errorsOnly: Boolean = false, picked: List<LogEntry>? = null) {
    val report = buildReport(ctx, s, types, errorsOnly, picked)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Tiiny Remote log")
        // A long log (up to 1,500 entries) goes as a .txt file: text handed to another app must stay well under 1 MB,
        // or Android refuses it.
        if (report.length > 100_000) runCatching {
            // A name of its own each time (an app that reads it later gets this log, not a newer one); older logs go.
            val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
            dir.listFiles { f -> f.name.startsWith("tiiny-remote-log") }?.forEach { it.delete() }
            val name = "tiiny-remote-log-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt"
            val f = java.io.File(dir, name)
            f.writeText(report)
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(name, uri)
            putExtra(Intent.EXTRA_TEXT, "Tiiny Remote log: attached as $name")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onFailure { putExtra(Intent.EXTRA_TEXT, report.take(100_000) + "\n\n(cut here: the log was too long to send as text)") }
        else putExtra(Intent.EXTRA_TEXT, report)
    }
    ctx.startActivity(Intent.createChooser(send, "Share log"))
}
