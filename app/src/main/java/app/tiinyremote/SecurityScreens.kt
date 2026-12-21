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

/** Settings → Privacy and backup: the app lock and the encrypted backup to the NAS. */
@Composable
fun PrivacySection(vm: MainViewModel, cur: AppSettings) {
    val ctx = LocalContext.current

    // ---- App lock
    var lockWhy by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("App lock: fingerprint, face or the phone's screen lock to open Tiiny Remote. Code projects, the projects' documents and automations' results are then sealed on the phone too, like encrypted chats.", modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Space.section))
        Switch(checked = cur.appLock, onCheckedChange = { on ->
            // Switching it off asks for the phone's unlock first (5.8.28: anyone holding the open app could switch it
            // off, and 👁 Show then showed every key without asking).
            if (!on) {
                var c: android.content.Context? = ctx
                while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) c = c.baseContext
                val act = c as? androidx.fragment.app.FragmentActivity
                val off = { vm.setDisplay(cur.copy(appLock = false)); CodeSeal.setOn(ctx, false) }
                // Asked wherever the phone can ask. Only a phone whose screen lock is gone (nothing to ask with) switches
                // it off unasked; a screen the question can't be put on leaves it on and says so (5.8.77: it switched off).
                when {
                    AppLock.cannot(ctx) != null -> off()
                    act != null -> AppLock.confirm(act, "Switch the App lock off") { off() }
                    else -> lockWhy = "The phone's unlock couldn't be asked for here, so the App lock stays on. Close this page and try again."
                }
            } else {
                val why = AppLock.cannot(ctx)
                if (why != null) lockWhy = why else { vm.setDisplay(cur.copy(appLock = true)); CodeSeal.setOn(ctx, true) }
            }
        })
    }
    lockWhy?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (cur.appLock) SettingDropdown("Lock", LOCK_AFTER, cur.lockAfter.toString()) { vm.setDisplay(cur.copy(lockAfter = it.toInt())) }

    // ---- Recent apps
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("🙈 Hide in recent apps: no preview of the app there", modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Space.section))
        Switch(checked = cur.hideRecents, onCheckedChange = { vm.setDisplay(cur.copy(hideRecents = it)) })
    }
    if (cur.hideRecents && android.os.Build.VERSION.SDK_INT < 33) Text(
        "⚠ On this phone (Android 12 or older) it also blocks screenshots and screen recordings of the app.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // ---- The log across restarts
    var keepLog by remember { mutableStateOf(LogKeep.on(ctx)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Keep the log after a restart: the newest ${LogKeep.KEEP} entries, encrypted on this phone, without keys or passwords. Off deletes them.", modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Space.section))
        Switch(checked = keepLog, onCheckedChange = { keepLog = it; LogKeep.setOn(ctx, it) })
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
            TextButton(onClick = { SiteConsent.forget(ctx, use, h); siteTick++ }) { BtnLabel("Revoke", symbol = "⊘", note = "Take the permission back; the site is asked about again next time") }
        }
    }
    if (chatSites.isNotEmpty() || previewSites.isNotEmpty()) Explain("A revoked site is asked about again the next time.")

    // ---- Backup
    val c = remember { AutoStore(ctx).connectors() }
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(BackupListCache.fresh()) }
    // What the backup or restore is doing, and how far: process-wide (5.8.22), as both run on in the app's scope;
    // back in Settings the buttons stay off meanwhile, so a second one can't start beside it.
    var busy by RestoreHold.busy
    var progress by RestoreHold.progress
    var note by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<Backup.Entry?>(null) } // restore: password for this one
    var makeAsk by remember { mutableStateOf(false) }
    var delAsk by remember { mutableStateOf<Backup.Entry?>(null) }
    // The unpacked backup, waiting to be put in place: kept outside the screen (5.8.22), so folding the section,
    // leaving Settings or the app lock doesn't drop it.
    var restored by RestoreHold.stage
    val store = remember { Store(ctx) }

    fun refresh() = scope.launch {
        note = null
        list = try { withContext(Dispatchers.IO) { NasAgent.backups(c) }.also { BackupListCache.keep(it) } } catch (e: Exception) { note = e.message; null }
    }
    // Asked once when Settings opens, then again only after 5 minutes, a backup made or deleted, or ⟳ Reload.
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

    // In the app's scope as Back up now (5.8.22: leaving Settings cancelled a download half-way).
    fun restore(e: Backup.Entry, pw: String) = AppScope.launch {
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

    Explain("Backup: settings, chats, the Gallery, voices, Code projects and automations, encrypted on this phone with a " +
            "backup password and kept by the NAS agent (the newest five). The NAS can't read it; without the password nobody can.")
    // Without the NAS agent the buttons stay, greyed, with where to set it up.
    if (!c.nasReady) Text(WhyOff.NAS, style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        OutlinedButton(onClick = { makeAsk = true }, enabled = busy == null && c.nasReady, modifier = Modifier.whyOff(off(!c.nasReady to WhyOff.NAS, (busy != null) to WhyOff.WORKING))) { BtnLabel("Back up now", symbol = "📦", note = "Encrypt a backup on this phone and store it on the NAS") }
        OutlinedButton(onClick = { refresh() }, enabled = busy == null && c.nasReady, modifier = Modifier.whyOff(off(!c.nasReady to WhyOff.NAS, (busy != null) to WhyOff.WORKING))) { BtnLabel("Reload", symbol = SIGN_REFRESH, note = "Ask the NAS for its list of backups again") }
    }
    // 📅 The weekly backup by itself (5.8.21): needs the password remembered (sealed with this phone's key).
    var autoOn by remember { mutableStateOf(AutoBackup.on(ctx)) }
    var autoAsk by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("📅 Back up weekly by itself: at night, while charging, on the home Wi-Fi. Uses the backup password remembered on this phone.", modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Space.section))
        Switch(checked = autoOn, enabled = c.nasReady, modifier = Modifier.whyOff(off(!c.nasReady to WhyOff.NAS)), onCheckedChange = { on ->
            // No password remembered, or one from before 5.8.21 shorter than 12: a new one first.
            if (on && (store.backupPassword()?.length ?: 0) < 12) autoAsk = true
            else { autoOn = on; AutoBackup.set(ctx, on) }
        })
    }
    // Turned on with an older, shorter password (before this check): it doesn't run until there's a new one.
    if (autoOn && (store.backupPassword()?.length ?: 0) < 12) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (store.backupPassword() == null) "No backup password is remembered on this phone (one remembered on another phone can't be read here), so the weekly backup waits for one."
            else "The remembered backup password is shorter than 12 characters, so the weekly backup waits for a new one.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
        TextButton(onClick = { autoAsk = true }) { BtnLabel("New password", symbol = "🔐", note = "Set a new backup password, for the weekly backup") }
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
        // The date keeps its width; the buttons go on the next line when they don't fit beside it (5.8.76).
        for (e in l) TextWithButtons(text = {
            Column {
                Text(fmt.format(java.util.Date(e.time * 1000)), style = MaterialTheme.typography.bodyMedium)
                Text("${e.name.substringAfter('_').substringAfter('_')} · ${Backup.mb(e.size)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }) {
            // A–Z: Delete, Restore.
            TextButton(onClick = { delAsk = e }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete, note = "Delete this backup from the NAS; asks first") }
            TextButton(onClick = { ask = e }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) { BtnLabel("Restore", symbol = "📥", note = "Put this backup onto the phone; asks first") }
        }
    }

    if (makeAsk) PasswordDialog(
        title = "Back up now",
        text = "The backup password locks the backup. Keep it safe: without it, the backup can't be opened (not even by you).",
        twice = store.backupPassword() == null,
        remembered = store.backupPassword(),
        newOne = true,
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
        text = (if ((store.backupPassword()?.length ?: 12) < 12) "The remembered backup password is shorter than 12 characters: as backups now run by " +
            "themselves, they need a stronger one. Backups made with the old one still open with it (keep it too).\n\n" else "") +
            "The weekly backup needs the backup password remembered on this phone (sealed with its key). Keep it safe " +
            "elsewhere too: without it, no backup can be opened, not even by you.",
        twice = true, remembered = null, askKeep = false,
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
                "On another phone, the backup password needs remembering again, and the kept log stays behind.",
            twice = false, remembered = store.backupPassword(), askKeep = false, onCancel = { ask = null },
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
        ScaledAlertDialog(
            // ✕ or a tap outside cancels, as Cancel does: the unpacked copy goes.
            onDismissRequest = cancelRestore,
            title = { Text("Ready to restore") },
            text = {
                // Its date from inside the backup (5.8.22), not from the NAS's list.
                val made = remember(stage) { Backup.made(stage) }
                val fmt = remember { java.text.SimpleDateFormat("EEE d MMM yyyy, HH:mm", java.util.Locale.getDefault()) }
                Text((made?.let { (t, phone) -> "Made ${fmt.format(java.util.Date(t))}" + (if (phone.isNotBlank()) " on $phone" else "") + ".\n\n" } ?: "") +
                    "The backup is checked. Tiiny Remote puts it in place and closes; open it again: everything is as it was in the backup.")
            },
            confirmButton = {
                TextButton(onClick = {
                    note = "Restoring…"
                    restored = null
                    busy = "Restoring" // the backup buttons stay off while the app's files are swapped (5.8.28)
                    // Off the screen's thread: it moves the Gallery and the chats, which can take a while.
                    kotlin.concurrent.thread(name = "restore") {
                        val failed = runCatching { Backup.swap(ctx, stage) }.exceptionOrNull()
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (failed != null) {
                                busy = null
                                note = "Couldn't restore: ${failed.message ?: failed.javaClass.simpleName}. Your data is as it was."
                                ApiLog.add("Restore failed while putting the backup in place: ${failed.javaClass.simpleName} ${failed.message.orEmpty().take(200)}", "Automate", isProblem = true)
                            } else {
                                (ctx as? Activity)?.finishAffinity()
                                kotlin.system.exitProcess(0)
                            }
                        }
                    }
                }) { BtnLabel("Restore and close", symbol = "📥", note = "Put this backup in place of what the app holds now, then close the app") }
            },
            dismissButton = {
                TextButton(onClick = cancelRestore) { BtnLabel("Cancel", symbol = "✕") }
            },
        )
    }
}

@Composable
private fun PasswordDialog(
    title: String, text: String, twice: Boolean, remembered: String?, askKeep: Boolean = true,
    /** A password for a new backup: one other than the remembered is typed twice, 12 or more (5.8.22). */
    newOne: Boolean = false,
    onCancel: () -> Unit, onOk: (String, Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    // The remembered one is used, not filled in (5.8.22: it showed with 👁 Show, past the app lock); typing another is a choice.
    var useRemembered by remember { mutableStateOf(remembered != null) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(remembered != null || !askKeep) }
    var visible by remember { mutableStateOf(false) } // Show / Hide while typing
    val mask = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation()
    val eye: @Composable () -> Unit = { TextButton(onClick = {
        var c: android.content.Context? = ctx
        while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) c = c.baseContext
        val act = c as? androidx.fragment.app.FragmentActivity
        when {
            visible -> visible = false
            !Store(ctx).load().appLock -> visible = true
            act != null -> AppLock.confirm(act, "Show the backup password") { visible = true }
            else -> WhyOff.say(ctx, "Open it where the app lock can be asked")
        }
    }) { BtnLabel(if (visible) "Hide" else "Show", symbol = "👁", note = "Show or hide what's typed here") } }
    // A new password (typed twice): 12 characters or more (5.8.21), as it locks everything once backups run by
    // themselves. One to open an older backup: 8, as it was then.
    val typed = !useRemembered
    val two = typed && (twice || (newOne && remembered != null))
    val okEnabled = !typed || (pw.length >= (if (two) 12 else 8) && (!two || pw == pw2))
    ScaledAlertDialog(
        onDismissRequest = onCancel,
        // No screenshots of this window (its own; the screen's block came a frame late).
        properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (remembered != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(useRemembered, { useRemembered = it })
                    Text("Use the password remembered on this phone", style = MaterialTheme.typography.bodySmall)
                }
                if (typed) {
                    OutlinedTextField(pw, { pw = it }, label = { Text(if (two) "Backup password (12 or more characters)" else "Backup password") }, singleLine = true, visualTransformation = mask, trailingIcon = eye)
                    if (two && pw.isNotEmpty()) Text(passwordStrength(pw), style = MaterialTheme.typography.bodySmall,
                        color = if (pw.length < 12) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (two) OutlinedTextField(pw2, { pw2 = it }, label = { Text("The same again") }, singleLine = true, visualTransformation = mask, trailingIcon = eye,
                        isError = pw2.isNotEmpty() && pw2 != pw)
                    if (askKeep) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep, { keep = it })
                        Text("Remember it on this phone (encrypted)", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(if (typed) pw else remembered.orEmpty(), keep) }, enabled = okEnabled, modifier = Modifier.whyOff(off(!okEnabled to if (two && pw.length >= 12) "The two passwords differ." else "The password needs at least ${if (two) 12 else 8} characters."))) { BtnLabel("OK", symbol = "✓") } },
        dismissButton = { TextButton(onClick = onCancel) { BtnLabel("Cancel", symbol = "✕") } },
    )
}

/** A backup or restore under way, and a checked, unpacked backup waiting for "Restore and close": outlive the Settings screen (5.8.22). */
internal object RestoreHold {
    val stage = androidx.compose.runtime.mutableStateOf<java.io.File?>(null)
    val busy = androidx.compose.runtime.mutableStateOf<String?>(null)
    val progress = androidx.compose.runtime.mutableStateOf(0f)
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
