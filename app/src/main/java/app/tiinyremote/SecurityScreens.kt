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
            if (!on) { vm.setDisplay(cur.copy(appLock = false)); CodeSeal.setOn(ctx, false) }
            else {
                val why = AppLock.cannot(ctx)
                if (why != null) lockWhy = why else { vm.setDisplay(cur.copy(appLock = true)); CodeSeal.setOn(ctx, true) }
            }
        })
        Spacer(Modifier.width(10.dp))
        Text("App lock: fingerprint, face or the phone's screen lock to open Tiiny Remote. Code projects and the projects' documents are then sealed on the phone too, like encrypted chats.")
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

    // ---- 🌐 Sites allowed (5.8.22): those you allowed for the chat and for Code's previews, each with ⊘ Revoke.
    var siteTick by remember { mutableStateOf(0) }
    val chatSites = remember(siteTick) { SiteConsent.all(ctx, "chat") }
    val previewSites = remember(siteTick) { SiteConsent.all(ctx, "preview") }
    Text("🌐 Sites allowed", style = MaterialTheme.typography.titleSmall)
    if (chatSites.isEmpty() && previewSites.isEmpty()) Text(
        "None yet. A chat asks before reading a page from a site outside its search results; Code's preview asks before loading from a site.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for ((use, label, sites) in listOf(Triple("chat", "Chats", chatSites), Triple("preview", "Code previews", previewSites))) {
        if (sites.isEmpty()) continue
        Text(label, style = MaterialTheme.typography.labelLarge)
        for (h in sites) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(h, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            TextButton(onClick = { SiteConsent.forget(ctx, use, h); siteTick++ }) { BtnLabel("Revoke", symbol = "⊘") }
        }
    }
    if (chatSites.isNotEmpty() || previewSites.isNotEmpty()) Text(
        "A revoked site is asked about again the next time.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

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
        Background.set(app, "backup", "Backing up to the NAS")
        try {
            val size = withContext(Dispatchers.IO) { AutoBackup.run(app, c, pw.toCharArray(), { busy = it }) { progress = it } }
            note = "Backed up (${Backup.mb(size)}, encrypted)."
            ApiLog.add("Backup: $note", "Automate", isProblem = false)
            refresh()
        } catch (e: Exception) {
            note = e.message ?: e.javaClass.simpleName
            ApiLog.add("Backup failed: $note", "Automate", isProblem = true)
        } finally {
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
    // 📅 The weekly backup by itself (5.8.21): needs the password remembered (sealed with this phone's key).
    var autoOn by remember { mutableStateOf(AutoBackup.on(ctx)) }
    var autoAsk by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = autoOn, enabled = c.nasReady, onCheckedChange = { on ->
            // No password remembered, or one from before 5.8.21 shorter than 12: a new one first.
            if (on && (store.backupPassword()?.length ?: 0) < 12) autoAsk = true
            else { autoOn = on; AutoBackup.set(ctx, on) }
        })
        Spacer(Modifier.width(10.dp))
        Text("📅 Back up weekly by itself: at night, while charging, on the home Wi-Fi. Uses the backup password remembered on this phone.")
    }
    // Turned on with an older, shorter password (before this check): it doesn't run until there's a new one.
    if (autoOn && (store.backupPassword()?.length ?: 0) < 12) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("The remembered backup password is shorter than 12 characters, so the weekly backup waits for a new one.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
        TextButton(onClick = { autoAsk = true }) { BtnLabel("New password", symbol = "🔑") }
    }
    if (autoOn) {
        val fmt = remember { java.text.SimpleDateFormat("EEE d MMM, HH:mm", java.util.Locale.getDefault()) }
        val last = AutoBackup.last(ctx)
        Text(
            (if (last > 0) "Last weekly backup: ${fmt.format(java.util.Date(last))}." else "No weekly backup yet.") +
                (AutoBackup.lastError(ctx)?.let { " The last try failed: $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!c.nasReady) return
    busy?.let {
        Text(it, style = MaterialTheme.typography.bodySmall)
        if (progress > 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    list?.let { l ->
        if (l.isEmpty()) Text("No backups on the NAS yet: 📦 Back up now makes the first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        // Not remembered any more: the weekly backup has no password, so it stops (said, not silently).
        if (!remember && autoOn) { autoOn = false; AutoBackup.set(ctx, false); note = "Weekly backup off: it needs the password remembered." }
        make(pw)
    }
    if (autoAsk) PasswordDialog(
        title = "Weekly backup",
        text = (if (store.backupPassword() != null) "The remembered backup password is shorter than 12 characters: as backups now run by " +
            "themselves, they need a stronger one. Backups made with the old one still open with it (keep it too).\n\n" else "") +
            "The weekly backup needs the backup password remembered on this phone (sealed with its key). Keep it safe " +
            "elsewhere too: without it, no backup can be opened, not even by you.",
        twice = true, remembered = null, keepFixed = true,
        onCancel = { autoAsk = false },
    ) { pw, _ ->
        autoAsk = false
        store.setBackupPassword(pw)
        autoOn = true
        AutoBackup.set(ctx, true)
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
    title: String, text: String, twice: Boolean, remembered: String?, keepFixed: Boolean = false, onCancel: () -> Unit, onOk: (String, Boolean) -> Unit,
) {
    var pw by remember { mutableStateOf(remembered ?: "") }
    var pw2 by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(remembered != null || keepFixed) }
    var visible by remember { mutableStateOf(false) } // Show / Hide while typing
    SecureWhile(visible)
    val mask = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation()
    val eye: @Composable () -> Unit = { TextButton(onClick = { visible = !visible }) { BtnLabel(if (visible) "Hide" else "Show", symbol = "👁") } }
    // A new password (typed twice): 12 characters or more (5.8.21), as it locks everything once backups run by
    // themselves. One to open an older backup: 8, as it was then.
    val okEnabled = pw.length >= (if (twice) 12 else 8) && (!twice || pw == pw2)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(pw, { pw = it }, label = { Text(if (twice) "Backup password (12 or more characters)" else "Backup password") }, singleLine = true, visualTransformation = mask, trailingIcon = eye)
                if (twice && pw.isNotEmpty()) Text(passwordStrength(pw), style = MaterialTheme.typography.bodySmall,
                    color = if (pw.length < 12) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (twice) OutlinedTextField(pw2, { pw2 = it }, label = { Text("The same again") }, singleLine = true, visualTransformation = mask, trailingIcon = eye,
                    isError = pw2.isNotEmpty() && pw2 != pw)
                if (!keepFixed) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keep, { keep = it })
                    Text("Remember it on this phone (encrypted)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(pw, keep) }, enabled = okEnabled) { BtnLabel("OK", symbol = "✓") } },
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


/** A plain-words strength hint for a new password: length matters most, then mixing kinds of characters. */
internal fun passwordStrength(pw: String): String {
    val kinds = listOf(pw.any { it.isLowerCase() }, pw.any { it.isUpperCase() }, pw.any { it.isDigit() }, pw.any { !it.isLetterOrDigit() }).count { it }
    val words = pw.trim().split(Regex("\\s+")).size
    return when {
        pw.length < 12 -> "Too short: ${12 - pw.length} more character${if (12 - pw.length == 1) "" else "s"}"
        pw.length >= 20 || (pw.length >= 16 && (kinds >= 3 || words >= 4)) -> "Strength: strong"
        kinds >= 3 || words >= 3 -> "Strength: good (longer is stronger)"
        else -> "Strength: fair: mix in capitals, digits or signs, or use a few words"
    }
}
