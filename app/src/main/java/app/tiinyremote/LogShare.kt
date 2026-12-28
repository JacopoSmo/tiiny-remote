@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
