package app.tiinyremote

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LOCK_AFTER = listOf("0" to "At once", "60" to "After 1 minute away", "300" to "After 5 minutes away", "900" to "After 15 minutes away")

/** Settings → Privacy: the app lock and the encrypted backup to the NAS. */
@Composable
fun PrivacySection(vm: MainViewModel, cur: AppSettings) {
    val ctx = LocalContext.current

    // ---- App lock
    var lockWhy by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = cur.appLock, onCheckedChange = { on ->
            if (!on) vm.setDisplay(cur.copy(appLock = false))
            else {
                val why = AppLock.cannot(ctx)
                if (why != null) lockWhy = why else vm.setDisplay(cur.copy(appLock = true))
            }
        })
        Spacer(Modifier.width(10.dp))
        Text("App lock: fingerprint, face or the phone's screen lock to open Tiiny Remote")
    }
    lockWhy?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (cur.appLock) SettingDropdown("Lock", LOCK_AFTER, cur.lockAfter.toString()) { vm.setDisplay(cur.copy(lockAfter = it.toInt())) }

    // ---- Recent apps
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = cur.hideRecents, onCheckedChange = { vm.setDisplay(cur.copy(hideRecents = it)) })
        Spacer(Modifier.width(10.dp))
        Text("🙈 Hide in recent apps: no preview of the app there")
    }
    if (cur.hideRecents && android.os.Build.VERSION.SDK_INT < 33) Text(
        "⚠ On this phone (Android 12 or older) it also blocks screenshots and screen recordings of the app.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // ---- The log across restarts
    var keepLog by remember { mutableStateOf(LogKeep.on(ctx)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = keepLog, onCheckedChange = { keepLog = it; LogKeep.setOn(ctx, it) })
        Spacer(Modifier.width(10.dp))
        Text("Keep the log after a restart: the newest ${LogKeep.KEEP} entries, encrypted on this phone, without keys or passwords. Off deletes them.")
    }

    // ---- Backup
    val c = remember { AutoStore(ctx).connectors() }
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(BackupListCache.fresh()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var note by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<Backup.Entry?>(null) } // restore: password for this one
    var makeAsk by remember { mutableStateOf(false) }
    var delAsk by remember { mutableStateOf<Backup.Entry?>(null) }
    var restored by remember { mutableStateOf<java.io.File?>(null) } // the unpacked backup, waiting to be put in place
    val store = remember { Store(ctx) }

    fun refresh() = scope.launch {
        note = null
        list = try { withContext(Dispatchers.IO) { NasAgent.backups(c) }.also { BackupListCache.keep(it) } } catch (e: Exception) { note = e.message; null }
    }
    // Asked once when Settings opens, then again only after 5 minutes, a backup made or deleted, or Refresh.
    LaunchedEffect(c.nasReady) { if (c.nasReady && list == null) refresh() }

    // Runs on when you leave Settings or turn the phone (the app's own scope, kept alive in the background); the
    // result is also in the log.
    fun make(pw: String) = AppScope.launch {
        // The app's context, not the screen's: the screen may be gone (turned, left) while this runs on.
        val app = ctx.applicationContext
        busy = "Packing"; progress = 0f; note = null
        val file = java.io.File(app.cacheDir, "backup.trb")
        Background.set(app, "backup", "Backing up to the NAS")
        try {
            withContext(Dispatchers.IO) { Backup.create(app, pw.toCharArray()) { what -> busy = "Packing: $what" } }
            busy = "Sending to the NAS"
            withContext(Dispatchers.IO) { NasAgent.uploadBackup(c, Backup.newName(), file) { progress = it } }
            note = "Backed up (${Backup.mb(file.length())}, encrypted)."
            ApiLog.add("Backup: $note", "Automate", isProblem = false)
            refresh()
        } catch (e: Exception) {
            note = e.message ?: e.javaClass.simpleName
            ApiLog.add("Backup failed: $note", "Automate", isProblem = true)
        } finally {
            file.delete() // also when sending failed: no copy left lying in the cache
            busy = null
            Background.set(app, "backup", null)
        }
    }

    fun restore(e: Backup.Entry, pw: String) = scope.launch {
        busy = "Fetching from the NAS"; progress = 0f; note = null
        val file = java.io.File(ctx.cacheDir, "restore.trb")
        try {
            withContext(Dispatchers.IO) { NasAgent.downloadBackup(c, e.name, file) { progress = it } }
            busy = "Unpacking"
            // Checked and unpacked now; put in place only when the app closes (below), so nothing the app still writes
            // meanwhile (a setting kept in memory, say) lands on top of the restored files.
            restored = withContext(Dispatchers.IO) { Backup.unpack(ctx, file, pw.toCharArray()) { what -> busy = "Unpacking: $what" } }
        } catch (ex: Exception) {
            note = ex.message ?: ex.javaClass.simpleName
        } finally {
            file.delete()
            busy = null
        }
    }

    Text(
        "Backup: settings, chats, the Gallery, voices, Code projects and automations, encrypted on this phone with a " +
            "backup password and kept by the NAS agent (the newest five). The NAS can't read it; without the password nobody can.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Without the NAS agent the buttons stay, greyed, with where to set it up.
    if (!c.nasReady) Text("Needs the NAS agent: Automate → Connectors → NAS agent.", style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { makeAsk = true }, enabled = busy == null && c.nasReady, modifier = Modifier.whyOff(off(!c.nasReady to "Needs the NAS agent: Automate → Connectors.", (busy != null) to WhyOff.WORKING))) { BtnLabel("Back up now", symbol = "📦") }
        OutlinedButton(onClick = { refresh() }, enabled = busy == null && c.nasReady, modifier = Modifier.whyOff(off(!c.nasReady to "Needs the NAS agent: Automate → Connectors.", (busy != null) to WhyOff.WORKING))) { BtnLabel("Reload", symbol = SIGN_REFRESH) }
    }
    if (!c.nasReady) return
    busy?.let {
        Text(it, style = MaterialTheme.typography.bodySmall)
        if (progress > 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    list?.let { l ->
        if (l.isEmpty()) Text("No backups on the NAS yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val fmt = remember { java.text.SimpleDateFormat("EEE d MMM yyyy, HH:mm", java.util.Locale.getDefault()) }
        for (e in l) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(fmt.format(java.util.Date(e.time * 1000)), style = MaterialTheme.typography.bodyMedium)
                Text("${e.name.substringAfter('_').substringAfter('_')} · ${Backup.mb(e.size)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { ask = e }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) { BtnLabel("Restore", symbol = "⤓") }
            TextButton(onClick = { delAsk = e }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete) }
        }
    }

    if (makeAsk) PasswordDialog(
        title = "Back up now",
        text = "The backup password locks the backup. Keep it safe: without it, the backup can't be opened (not even by you).",
        twice = store.backupPassword() == null,
        remembered = store.backupPassword(),
        onCancel = { makeAsk = false },
    ) { pw, remember ->
        makeAsk = false
        store.setBackupPassword(if (remember) pw else null)
        make(pw)
    }
    ask?.let { e ->
        PasswordDialog(
            title = "Restore this backup?",
            text = "Everything in Tiiny Remote on this phone is replaced by the backup. Then the app closes; open it again. " +
                "On another phone, Connectors may need their passwords once more.",
            twice = false, remembered = store.backupPassword(), onCancel = { ask = null },
        ) { pw, _ -> ask = null; restore(e, pw) }
    }
    delAsk?.let { e ->
        ConfirmDelete(
            "Delete this backup from the NAS?", "It can't be brought back.",
            onDelete = {
                delAsk = null
                scope.launch {
                    try { withContext(Dispatchers.IO) { NasAgent.deleteBackup(c, e.name) } } catch (ex: Exception) { note = ex.message }
                    refresh()
                }
            },
            onCancel = { delAsk = null },
        )
    }
    restored?.let { stage ->
        val cancelRestore = { stage.deleteRecursively(); restored = null; note = "Not restored." }
        AlertDialog(
            // ✕ or a tap outside cancels, as Cancel does: the unpacked copy goes.
            onDismissRequest = cancelRestore,
            title = { ClosableTitle(cancelRestore) { Text("Ready to restore") } },
            text = { Text("The backup is checked. Tiiny Remote puts it in place and closes; open it again: everything is as it was in the backup.") },
            confirmButton = {
                TextButton(onClick = {
                    note = "Restoring…"
                    restored = null
                    // Off the screen's thread: it deletes and moves the Gallery and the chats, which can take a while.
                    kotlin.concurrent.thread(name = "restore") {
                        Backup.swap(ctx, stage)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            (ctx as? Activity)?.finishAffinity()
                            kotlin.system.exitProcess(0)
                        }
                    }
                }) { BtnLabel("Restore and close", symbol = "↺") }
            },
            dismissButton = {
                TextButton(onClick = cancelRestore) { BtnLabel("Cancel", symbol = "✕") }
            },
        )
    }
}

@Composable
private fun PasswordDialog(
    title: String, text: String, twice: Boolean, remembered: String?, onCancel: () -> Unit, onOk: (String, Boolean) -> Unit,
) {
    var pw by remember { mutableStateOf(remembered ?: "") }
    var pw2 by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(remembered != null) }
    var visible by remember { mutableStateOf(false) } // Show / Hide while typing
    val mask = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation()
    val eye: @Composable () -> Unit = { TextButton(onClick = { visible = !visible }) { BtnLabel(if (visible) "Hide" else "Show", symbol = "👁") } }
    val okEnabled = pw.length >= 8 && (!twice || pw == pw2)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(pw, { pw = it }, label = { Text("Backup password (8 or more characters)") }, singleLine = true, visualTransformation = mask, trailingIcon = eye)
                if (twice) OutlinedTextField(pw2, { pw2 = it }, label = { Text("The same again") }, singleLine = true, visualTransformation = mask, trailingIcon = eye,
                    isError = pw2.isNotEmpty() && pw2 != pw)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keep, { keep = it })
                    Text("Remember it on this phone (encrypted)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(pw, keep) }, enabled = okEnabled) { Text("OK") } },
        dismissButton = { TextButton(onClick = onCancel) { BtnLabel("Cancel", symbol = "✕") } },
    )
}

/** The NAS's list of backups as last fetched: Settings asks the NAS again only when it's older than 5 minutes. */
internal object BackupListCache {
    @Volatile private var list: List<Backup.Entry>? = null
    @Volatile private var at = 0L

    fun fresh(): List<Backup.Entry>? = list?.takeIf { System.currentTimeMillis() - at < 5 * 60_000 }

    fun keep(l: List<Backup.Entry>) {
        list = l
        at = System.currentTimeMillis()
    }
}
