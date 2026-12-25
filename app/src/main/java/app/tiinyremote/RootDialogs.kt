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
import androidx.compose.material3.ButtonDefaults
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

// Dialogs opened from the app's frame: chat history, the Tiiny's copies, updates, sidebar settings, quitting.
/** Chat → History: every saved chat, newest first, with when and which model; rename or delete from here too.
 *  A window, not a drop-down: the drop-down's small buttons in a row got no taps on the phone. */
@Composable
internal fun ChatHistoryMenu(
    open: Boolean, chats: List<ChatInfo>, current: String, busy: Set<String>,
    onDismiss: () -> Unit, onOpen: (ChatInfo) -> Unit, onRename: (ChatInfo) -> Unit, onDelete: (ChatInfo) -> Unit,
    projects: List<Project> = emptyList(), onProject: (Project) -> Unit = {}, onNewProject: () -> Unit = {},
    /** 🔍 Search: the chats with every word in their title or messages, and how many encrypted ones weren't searched. */
    search: (suspend (String) -> Pair<Set<String>, Int>)? = null,
    /** A chat opened from a search (5.8.21): opened with the same words searched in it, at the newest match. */
    onOpenFound: ((ChatInfo, String) -> Unit)? = null,
) {
    if (!open) return
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<Pair<Set<String>, Int>?>(null) }
    LaunchedEffect(query) {
        found = null
        if (query.isBlank() || search == null) return@LaunchedEffect
        kotlinx.coroutines.delay(300) // while typing: once it pauses
        found = search(query)
    }
    val q = query.trim()
    // Chats of a project are listed in the project; here only the others. Searching: every chat that matches.
    val ids = projects.map { it.id }.toSet()
    val loose = if (q.isNotEmpty()) chats.filter { found?.first?.contains(it.id) ?: Find.matches(it.title, q) }
        else chats.filter { it.project == null || it.project !in ids }
    val shownProjects = if (q.isNotEmpty()) projects.filter { Find.matches(it.name, q) } else projects
    var confirm by remember { mutableStateOf<String?>(null) }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = { confirm = null; onDismiss() },
        title = { ClosableTitle({ confirm = null; onDismiss() }) { Text("Chats") } },
        text = {
            Column {
                // Projects first: a name, files and chats; each question in them gets the matching pieces of the files.
                if (search != null) {
                    if (searching) SearchField(query, { query = it }, onClose = { searching = false; query = "" }, hint = "Titles and messages")
                    else SearchButton("Find chats by title and messages") { searching = true }
                    if (q.isNotEmpty()) Text(
                        if (found == null) "Searching…" else "${loose.size} chat${if (loose.size != 1) "s" else ""}" +
                            (found?.second?.takeIf { it > 0 }?.let { " · 🔒 $it encrypted not searched (open one to search it)" } ?: ""),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (p in shownProjects) Row(
                    Modifier.fillMaxWidth().clickable { onProject(p) }.padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("📁 ${p.name}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(chats.count { it.project == p.id }.let { n -> if (n == 1) "1 chat" else "$n chats" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Always with its word: a lone ＋ here could mean a new chat as well.
                TextButton(onClick = onNewProject) { BtnLabel("New project", symbol = SIGN_ADD, note = "A project: chats that share a set of files") }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                if (loose.isEmpty()) Text(if (q.isNotEmpty()) "No chat matches." else "No saved chats yet: each chat you start is kept here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(loose, key = { it.id }) { c ->
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (c.id == current) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { if (q.isNotEmpty() && onOpenFound != null) onOpenFound(c, q) else onOpen(c) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    historyTime.format(java.time.Instant.ofEpochMilli(c.updated).atZone(java.time.ZoneId.systemDefault())) +
                                        (c.model.takeIf { it.isNotBlank() }?.let { " · " + it.substringAfterLast('/') } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (c.id in busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            IconButton(onClick = { onRename(c) }, modifier = Modifier.hint("Rename")) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename", modifier = Modifier.size(20.dp))
                            }
                            // Deleted at once; the Undo bar brings it back.
                            IconButton(onClick = { onDelete(c) }, modifier = Modifier.hint("Delete")) {
                                Icon(
                                    Icons.Filled.Delete, contentDescription = "Delete",
                                    tint = if (confirm == c.id) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        },

        confirmButton = {},
    )
}

/**
 * The chats the Tiiny keeps in its vault, per day, from every app (TiinyOS does this; incognito here doesn't stop it).
 * Only whole days can be deleted: the warning says so before anything is deleted.
 */
@Composable
internal fun TiinyCopiesDialog(st: StudioViewModel, onClose: () -> Unit) {
    var days by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<List<String>?>(null) } // the days about to be deleted (the confirmation)
    LaunchedEffect(Unit) { st.tiinyChatDays { d, e -> days = d; error = e } }
    val today = java.time.LocalDate.now().toString()
    val list = ask
    if (list != null) {
        ConfirmDelete(
            if (list.size == 1) (if (list[0] == today) "Delete everything kept of today?" else "Delete everything kept of ${list[0]}?") else "Delete all ${list.size} days?",
            "Everything the Tiiny kept of ${if (list.size == 1) "that day" else "those days"} goes: chats from all apps, and the texts " +
                "sent from Create, Gallery and Translate, with what it remembered from them. TiinyOS's own chat list stays. Can't be undone.",
            onDelete = { st.deleteTiinyChatDays(list); ask = null; onClose() }, onCancel = { ask = null },
        )
        return
    }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Copies kept on the Tiiny") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    "The Tiiny keeps a copy of every text it answers, by day: chats from every app (incognito ones too), and what Create, " +
                        "the Gallery and Translate send as text (Describe, Read text, Improve prompt, lyrics, translations). " +
                        "Images, sound and videos it doesn't keep. Only whole days can be deleted.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val d = days
                when {
                    error != null -> Text("Couldn't ask the Tiiny: $error", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    d == null -> Text("Asking the Tiiny…", style = MaterialTheme.typography.bodySmall)
                    d.isEmpty() -> Text("It keeps nothing right now.", style = MaterialTheme.typography.bodyMedium)
                    else -> Text(
                        "It keeps texts of ${d.size} day${if (d.size == 1) "" else "s"}" + (if (d.size > 1) ", from ${d.first()} to ${d.last()}." else ": ${d[0]}."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            val d = days.orEmpty()
            run {
                if (d.isNotEmpty()) TextButton(onClick = { ask = d }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { BtnLabel("Delete all", Icons.Filled.Delete, note = "Delete everything the Tiiny kept, all days; asks first") }
                if (today in d) TextButton(onClick = { ask = listOf(today) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { BtnLabel("Delete today", Icons.Filled.Delete, note = "Delete what the Tiiny kept today; asks first") }
            }
        },
    )
}

/**
 * Models → ⟳: every model with an update and every update under way, with its state: update one, all of them, or
 * pause and resume. The same as each card's "Update available", in one place. Finished ones show "Updated".
 */
@Composable
internal fun UpdatesDialog(s: UiState, vm: MainViewModel, onClose: () -> Unit) {
    val downloads = s.downloads.associateBy { it.id }
    val inLine = s.queued.withIndex().associate { (i, q) -> q.id to i + 1 }
    var updateAsk by remember { mutableStateOf<List<ModelInfo>?>(null) }
    updateAsk?.let { l -> UpdateAsk(vm, l) { updateAsk = null } }
    // Models updated while this was open stay listed as "Updated" instead of vanishing.
    val seen = remember { mutableStateListOf<String>() }
    val now = s.models.filter { it.needUpdate || it.id in downloads }
    for (m in now) if (m.id !in seen) seen.add(m.id)
    val rows = seen.mapNotNull { id -> s.models.firstOrNull { it.id == id } }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Update models") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.section)) {
                if (rows.isEmpty()) Text("All models are up to date.")
                for (m in rows) {
                    val d = downloads[m.id]
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        d == null && !m.needUpdate -> "Updated ✓"
                                        d == null && m.id in inLine -> "Waiting its turn (number ${inLine[m.id]})"
                                        d == null -> "Update available" + (m.sizeBytes.takeIf { it > 0 }?.let { " · ${gbSize(it)}" } ?: "")
                                        d.failed -> "Stopped by a problem: Try again"
                                        d.paused -> "Paused" + (d.progress?.let { " at ${Math.round(it)}%" } ?: "")
                                        else -> "Updating" + (d.progress?.let { " · ${Math.round(it)}%" } ?: "…")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (d == null && !m.needUpdate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when {
                                d == null && m.id in inLine -> {}
                                d == null && m.needUpdate -> TextButton(onClick = { updateAsk = listOf(m) }) { BtnLabel("Update", symbol = "⟳", note = "Download the newer version of this model; asks first") }
                                d != null && (d.paused || d.failed) -> TextButton(onClick = { vm.resumeDownload(d) }) { BtnLabel(if (d.failed) "Try again" else "Resume", symbol = SIGN_PLAY, note = "Go on with this download") }
                                d != null -> TextButton(onClick = { vm.pauseDownload(d) }) { BtnLabel("Pause", symbol = "⏸", note = "Hold this download; Resume goes on from here") }
                            }
                        }
                        if (d != null && !d.paused && !d.failed) {
                            val p = d.progress
                            if (p != null) LinearProgressIndicator(progress = { (p / 100).toFloat() }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = {
            val waiting = rows.filter { it.needUpdate && it.id !in downloads && it.id !in inLine }
            if (waiting.size > 1) TextButton(onClick = { updateAsk = waiting }) { BtnLabel(/* shown beside: the ⟳ badge on Models and this window's rows */ "Update all (${waiting.size})", symbol = "⟳", note = "Download every waiting update, one after the other; asks first") }
        },
    )
}

/** The sidebar's ⚙: which screen the app opens on, and the order of its top part. */
@Composable
internal fun NavSettingsDialog(s: UiState, vm: MainViewModel, onClose: () -> Unit) {
    val cur = s.settings
    val order = topOrder(cur.navOrder)
    fun move(i: Int, by: Int) {
        val l = order.toMutableList()
        val j = i + by
        if (j !in l.indices) return
        l[i] = l[j].also { l[j] = l[i] }
        vm.setDisplay(cur.copy(navOrder = l.joinToString(",")))
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Sidebar") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                SettingDropdown(
                    "Start with",
                    listOf("last" to "Where you left off") + (listOf(9) + order + listOf(3, 0, 4)).map { it.toString() to navEntry(it).first },
                    cur.startScreen,
                ) { vm.setDisplay(cur.copy(startScreen = it)) }
                Text("Order", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                for ((i, t) in order.withIndex()) {
                    val (label, icon, _) = navEntry(t)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, Modifier.size(20.dp))
                        Text(label, modifier = Modifier.weight(1f).padding(start = 12.dp))
                        TextButton(onClick = { move(i, -1) }, enabled = i > 0, modifier = Modifier.whyOff(off((i <= 0) to "It's the first already.")).hint("Move up")) { Text("↑") }
                        TextButton(onClick = { move(i, 1) }, enabled = i < order.lastIndex, modifier = Modifier.whyOff(off((i >= order.lastIndex) to "It's the last already.")).hint("Move down")) { Text("↓") }
                    }
                }
            }
        },
        confirmButton = {},
    )
}

/**
 * The sidebar's ⏻: closes the app completely, background connection included. With models loaded on the Tiiny, asks
 * whether to unload them first (they'd otherwise keep their room on the NPU).
 */
@Composable
internal fun QuitDialog(s: UiState, vm: MainViewModel, working: Boolean, onClose: () -> Unit) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val loaded = s.models.filter { it.running }
    var closing by remember { mutableStateOf(false) }
    val nasJob = remember { NasNow.running }
    fun quit(unload: Boolean) {
        closing = true
        vm.quitApp(if (unload) loaded else emptyList()) {
            activity?.finishAndRemoveTask()
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
    ScaledAlertDialog(
        onDismissRequest = { if (!closing) onClose() },
        title = { Text("Shut down Tiiny Remote?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    "The app closes completely, its background connection too. Scheduled automations still run at their time." +
                        if (working) " Something is still being made or answered: it stops." else "",
                )
                if (loaded.isNotEmpty()) Text(
                    "Loaded on the Tiiny: ${loaded.joinToString(", ") { it.name }}. Unload ${if (loaded.size == 1) "it" else "them"} first?",
                    fontWeight = FontWeight.Bold,
                )
                // A job on the NAS uses these models (5.8.41): unloading them here broke it without a word, while Unload
                // and Unload all ask first.
                if (nasJob != null && loaded.isNotEmpty()) Text("The NAS is running a job ($nasJob): unloading now would break it. Keep the models loaded, or stop the job first.", color = MaterialTheme.colorScheme.error)
                if (closing) Text("Closing…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            // buttons A–Z: Keep loaded, Unload and close (or, with nothing loaded, Close alone), Cancel last (5.8.111);
            // the dialog's own row wraps when they don't fit side by side.
            if (loaded.isNotEmpty()) {
                TextButton(onClick = { quit(false) }, enabled = !closing, modifier = Modifier.whyOff(off(closing to "Closing…"))) { BtnLabel("Keep loaded, close", symbol = "⏻", note = "Close the app; the models stay on the NPU") }
                Button(onClick = { quit(true) }, enabled = !closing && nasJob == null, modifier = Modifier.whyOff(off(closing to "Closing…", (nasJob != null) to "The NAS is running a job with these models. Keep them loaded, or stop the job first."))) { BtnLabel("Unload and close", symbol = "■", note = "Take the models off the NPU, then close the app") }
            } else {
                Button(onClick = { quit(false) }, enabled = !closing, modifier = Modifier.whyOff(off(closing to "Closing…"))) { BtnLabel("Close", symbol = "⏻", note = "Close the app") }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !closing) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
