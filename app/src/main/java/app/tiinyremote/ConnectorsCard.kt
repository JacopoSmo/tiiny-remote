package app.tiinyremote

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import android.Manifest
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Automate → Connectors: calendar, email, the NAS agent.
@Composable
internal fun ConnectorsCard(conn: Connectors, av: AutoViewModel, openLogs: () -> Unit) {
    val ctx = LocalContext.current
    val testing by av.testing.collectAsState()
    val tests by av.tests.collectAsState()
    var calOk by remember { mutableStateOf(PhoneCalendar.allowed(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { calOk = it }
    // The email accounts as typed (port 0: the field is empty); at least one form.
    // The fields start again from what's saved only when something other than a test's "tested ✓" changed: a test
    // that passes while you type in another account doesn't throw your typing away.
    val connKey = remember(conn) { conn.copy(mail = conn.mail.map { it.copy(ok = false) }) }
    var boxes by rememberDraft(connKey, "connectors.boxes") { conn.mail.ifEmpty { listOf(Mailbox()) } }
    LaunchedEffect(conn) { boxes = boxes.map { b -> b.copy(ok = conn.mail.any { it.same(b) && it.ok }) } }
    var removing by remember { mutableStateOf<Int?>(null) }
    var nasUrl by rememberDraft(connKey, "connectors.nasUrl") { conn.nasUrl }
    var token by rememberDraft(connKey, "connectors.token") { conn.nasToken }
    // One field per calendar; at least one (empty) field.
    var ics by rememberDraft(connKey, "connectors.ics") { conn.icsLinks.ifEmpty { listOf("") } }
    var dropped by rememberDraft(connKey, "connectors.dropped") { 0 }
    var ntfy by rememberDraft(connKey, "connectors.ntfy") { conn.ntfyUrl }
    var ntfyToken by rememberDraft(connKey, "connectors.ntfyToken") { conn.ntfyToken }
    var ntfyFull by rememberDraft(connKey, "connectors.ntfyFull") { conn.ntfyFull }
    // An answer under Save/Test is about the fields as they were: it goes when one of them changes (not on coming back).
    val emailFields = listOf(boxes.map { it.copy(ok = false) }) // "tested ✓" coming in isn't an edit
    val nasFields = listOf(nasUrl, token, ics, ntfy, ntfyToken, ntfyFull)
    var seenEmail by rememberDraft(connKey, "connectors.seenEmail") { emailFields }
    var seenNas by rememberDraft(connKey, "connectors.seenNas") { nasFields }
    if (emailFields != seenEmail) androidx.compose.runtime.SideEffect {
        (seenEmail.first() + boxes).forEach { av.clearTest("email:${it.user}") }
        seenEmail = emailFields; av.clearTest("email")
    }
    if (nasFields != seenNas) androidx.compose.runtime.SideEffect { seenNas = nasFields; av.clearTest("nas") }
    fun current() = Connectors(
        mail = boxes.map { b ->
            b.copy(host = b.host.filterNot { it.isWhitespace() }, user = b.user.trim(),
                port = b.port.takeIf { it in 1..65535 } ?: if (b.ssl) 993 else 143)
        }.filter { it.host.isNotBlank() || it.user.isNotBlank() || it.password.isNotBlank() },
        icsUrl = ics.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"), nasUrl = nasUrl.trim(),
        nasToken = token.trim(), ntfyUrl = ntfy.trim(), ntfyToken = ntfyToken.trim(), ntfyFull = ntfyFull,
    )
    Explain("Choose how much to connect: nothing, the calendar, email, or both. The phone reads its own calendar. Email, and the " +
            "calendar links for the NAS, are fetched from your providers. What is read stays on your phone, your Tiiny and your NAS, except a push sent with its text through the ntfy server you name.")
    // Stored but not openable by this phone (5.8.85): kept by an emptied field since 5.8.84, so it is forgotten here.
    var unopened by remember { mutableStateOf(av.unopenedSecrets()) }
    if (unopened.isNotEmpty()) {
        Text("This phone can't open what it stored for ${unopened.joinToString(", ")}. It is kept, in case the phone's key store only failed for a moment. " +
            "If it stays so, enter it again, or forget it here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        DangerButton("Forget what can't be opened", onClick = { av.forgetUnopened(); unopened = av.unopenedSecrets() }, twice = true,
            note = "Delete what is stored for these and can't be opened. This can't be undone; enter them again afterwards")
    }
    // As the parts of Test and Settings: a line between, no card around.
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Column(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            // Each connector folds, with a line of where it stands; open at first only while it isn't set up.
            Fold("conn_calendar", "Calendar", if (calOk) "Allowed: the phone's calendars, read-only" else "Not allowed yet", open = !calOk) {
            Explain("Reads the calendars on this phone (Google, Exchange, … whatever is synced), read-only.")
            var revoking by remember { mutableStateOf(false) }
            var calRevoked by remember { mutableStateOf(false) }
            if (calOk && calRevoked) Text(
                "Revoked: Android takes the access back the next time the app is closed.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else if (calOk) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Allowed ✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(Space.section))
                TextButton(onClick = { revoking = true }) { BtnLabel("Revoke", symbol = "⊘", note = "Take the calendar access back") }
            }
            else OutlinedButton(onClick = { ask.launch(Manifest.permission.READ_CALENDAR) }) { BtnLabel("Allow calendar access", symbol = "✓", note = "Let automations read the phone's calendar") }
            // Android lets an app give a permission back only as it closes (13 on); before that, in the app's settings.
            // Nothing is closed by force: running work (a chat answer, a Create job, a test) isn't lost.
            if (revoking) ScaledAlertDialog(
                onDismissRequest = { revoking = false },
                title = { Text("Revoke calendar access?") },
                text = {
                    Text(
                        if (android.os.Build.VERSION.SDK_INT >= 33) "Automations then no longer see your calendar. Android takes the access back " +
                            "the next time Tiiny Remote is closed (swipe it away in the recent apps, or restart the phone)."
                        else "Android opens the app's settings: Permissions → Calendar → Don't allow.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        revoking = false
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            ctx.revokeSelfPermissionOnKill(Manifest.permission.READ_CALENDAR)
                            ApiLog.add("Calendar: access revoked; Android takes it back when the app is next closed", "Automate", isProblem = false)
                            calRevoked = true
                        } else ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)),
                        )
                    }) { BtnLabel(if (android.os.Build.VERSION.SDK_INT >= 33) "Revoke" else "Open app settings", symbol = "⊘", note = if (android.os.Build.VERSION.SDK_INT >= 33) "Android takes the access back when the app is next closed" else "Opens Android's settings for this app: Permissions, Calendar, Don't allow") }
                },
                dismissButton = { TextButton(onClick = { revoking = false }) { BtnLabel("Cancel", symbol = "✕") } },
            )
            }
        }
    }
    // As the parts of Test and Settings: a line between, no card around.
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Column(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Fold(
                "conn_email", "Email (IMAP, read-only)",
                if (conn.emailReady) conn.mailboxes.joinToString(" · ") { it.user } else "Not set up", open = !conn.emailReady,
            ) {
            Explain("Up to ${Mailbox.MAX} accounts, each with its server's IMAP address and, for most services, an app password (see " +
                    "Set up IMAP). Nothing is marked as read, moved or deleted. The model gets each sender's name and address, " +
                    "and is told to say when the two don't fit.")
            boxes.forEachIndexed { i, b ->
                fun set(n: Mailbox) { boxes = boxes.toMutableList().also { it[i] = n } }
                // Tested and unchanged: one line with its address, folded; a new or changed one stays open.
                Fold(
                    if (b.ok) "conn_mail_ok_${b.user}" else "conn_mail_$i",
                    b.user.ifBlank { "New email account" },
                    when {
                        b.ok -> "${b.host} · tested ✓"
                        b.ready -> "${b.host.ifBlank { "?" }} · not tested yet"
                        else -> "Not filled in yet"
                    },
                    open = !b.ok, openNow = !b.ok && b.host.isBlank() && b.user.isBlank(),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        OutlinedTextField(b.host, { set(b.copy(host = it)) }, label = { Text("IMAP server, e.g. imap.gmail.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                if (b.port == 0) "" else b.port.toString(),
                                { set(b.copy(port = it.filter(Char::isDigit).take(5).toIntOrNull() ?: 0)) },
                                label = { Text("Port") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(110.dp),
                            )
                            Spacer(Modifier.width(Space.section))
                            Text(if (b.ssl) "SSL/TLS" else "STARTTLS", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(Space.gap))
                            Switch(checked = b.ssl, onCheckedChange = { set(b.copy(ssl = it, port = if (it) 993 else 143, pin = if (it) false else b.pin)) })
                        }
                        // Proton's Bridge (or another server with its own certificate): STARTTLS with the certificate pinned.
                        if (!b.ssl) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Own certificate (Proton Bridge): pinned the first time", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(Space.section))
                            Switch(checked = b.pin, onCheckedChange = { set(b.copy(pin = it)) })
                        }
                        var forgetMail by remember { mutableStateOf(false) }
                        if (b.pin) TextButton(onClick = { forgetMail = true }) { BtnLabel("Forget certificate", symbol = "⊘", note = "Only after setting it up again: the next Test trusts the new one") }
                        if (forgetMail) ScaledAlertDialog(
                            onDismissRequest = { forgetMail = false },
                            title = { Text("Forget the Bridge's certificate?") },
                            text = { Text("Only if you set the Bridge up again (its certificate is new then). The next Test trusts the certificate it meets, so do it at home on your own Wi-Fi.") },
                            confirmButton = { TextButton(onClick = { forgetMail = false; NasAgent.forgetMailPin(b); set(b.copy(ok = false, pinReset = b.pinReset + 1)) }) { BtnLabel("Forget", symbol = "⊘", note = "Forget it now; Test at home trusts the new one") } },
                            dismissButton = { TextButton(onClick = { forgetMail = false }) { BtnLabel("Cancel", symbol = "✕") } },
                        )
                        OutlinedTextField(b.user, { set(b.copy(user = it)) }, label = { Text("User (your email address)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        SecretField(b.password, { set(b.copy(password = it)) }, if (b.pin) "Bridge password (from info)" else "App password")
                        if (boxes.size > 1 || b.ready) TextButton(onClick = { removing = i }) { BtnLabel("Delete this account", Icons.Filled.Delete, note = "Remove this email account from the app") }
                    }
                }
            }
            removing?.let { i ->
                val b = boxes.getOrNull(i)
                if (b == null) removing = null
                else ConfirmDelete(
                    "Delete ${b.user.ifBlank { "this account" }}?",
                    "Its address and password are deleted from this phone${if (conn.nasReady) " and the NAS agent" else ""}. " +
                        "Automations stop reading its mail. To use it again, enter it anew.",
                    deleteText = "Delete",
                    onDelete = {
                        removing = null
                        boxes = boxes.filterIndexed { j, _ -> j != i }.ifEmpty { listOf(Mailbox()) }
                        av.saveConnectors(current(), "email")
                    },
                    onCancel = { removing = null },
                )
            }
            var imapGuide by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f)) {
                    // Another account, while there's room and the last one has something in it.
                    if (boxes.size < Mailbox.MAX) TextButton(
                        onClick = { boxes = boxes + Mailbox() },
                        enabled = boxes.last().let { it.host.isNotBlank() || it.user.isNotBlank() },
                        modifier = Modifier.whyOff(off(boxes.last().let { it.host.isBlank() && it.user.isBlank() } to "Fill in the empty account first.")),
                    ) { BtnLabel("New", symbol = "＋", note = "Another email account") }
                    TextButton(onClick = { av.saveConnectors(current(), "email") }) { BtnLabel("Save", symbol = "✓", note = "Keep the email accounts") }
                    TextButton(onClick = { av.saveConnectors(current()); av.testEmail(current()) }, enabled = boxes.any { it.ready } && testing.none { it.startsWith("email") }, modifier = Modifier.whyOff(off(boxes.none { it.ready } to "Fill in an account first (server, user, password).", testing.any { it.startsWith("email") } to WhyOff.TESTING))) {
                        BtnLabel("Test", symbol = "🔌", note = "Save, then sign in to each account to check it")
                    }
                }
            }
            // Proton Mail through Proton's Bridge on the NAS: a guide, and the account filled in for it.
            var protonGuide by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.FlowRow() {
                val nasHost = conn.nasUrl.substringAfter("://").substringBefore('/').substringBefore(':')
                // With five accounts filled in there is no room for it: said, not a button that does nothing (5.8.44).
                val protonFull = boxes.size >= Mailbox.MAX && boxes.last().let { it.host.isNotBlank() || it.user.isNotBlank() }
                if (nasHost.isNotBlank() && boxes.size <= Mailbox.MAX && boxes.none { it.pin }) TextButton(enabled = !protonFull, modifier = Modifier.whyOff(off(protonFull to "${Mailbox.MAX} accounts is the most: delete one first.")), onClick = {
                    val p = Mailbox(host = nasHost, port = 1143, ssl = false, pin = true)
                    boxes = boxes.let { l -> if (l.last().host.isBlank() && l.last().user.isBlank()) l.dropLast(1) + p else if (l.size < Mailbox.MAX) l + p else l }
                }) { BtnLabel("Add Proton", symbol = "＋", note = "An account filled in for the Bridge on your NAS") }
                TextButton(onClick = { imapGuide = true }) { BtnLabel("Set up IMAP", symbol = "📜", tag = "IMAP", note = "Step by step: an email account by IMAP") }
                TextButton(onClick = { protonGuide = true }) { BtnLabel("Set up Proton", symbol = "📜", tag = "Proton", note = "Step by step: Proton Mail through its Bridge on the NAS") }
            }
            if (protonGuide) TerminalGuide(
                "Set up Proton (Bridge on the NAS)", PROTON_STEPS,
                "Proton Mail can't be read over IMAP directly: its Bridge decrypts it and offers IMAP. Run on your NAS, it serves only " +
                    "your home network; the app and the agent pin its certificate, read only, and never send the password unencrypted.",
            ) { protonGuide = false }
            TestAnswer("email", testing, tests, openLogs)
            // Each account's test answer, named by its address.
            current().mailboxes.forEach { b ->
                val key = "email:${b.user}"
                if (key in testing || tests[key] != null) {
                    Text(b.user, style = MaterialTheme.typography.labelMedium)
                    TestAnswer(key, testing, tests, openLogs)
                }
            }
            if (imapGuide) TerminalGuide(
                "Set up IMAP (email)", IMAP_STEPS,
                "The app only reads: nothing is marked as read, moved or deleted. Passwords stay encrypted on this phone and go only to " +
                    "your mail server (and to your NAS agent, if you use one).",
            ) { imapGuide = false }
            }
        }
    }
    // As the parts of Test and Settings: a line between, no card around.
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Column(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            // What you have: no NAS (and none set up): one line instead of the whole set-up.
            val haveNasCtx = LocalContext.current
            var showNas by remember { mutableStateOf(Have.nas(haveNasCtx) || conn.nasReady) }
            // A grey line and a button of its own (5.8.157): the whole sentence was the button, without a sign.
            if (!showNas) {
                Explain("The NAS agent's set-up is hidden: Settings → What you have says you have no NAS.")
                TextButton(onClick = { showNas = true }) { BtnLabel("Show", symbol = "👁", note = "Show the NAS agent's set-up here all the same") }
            }
            if (showNas) Fold(
                "conn_nas", "NAS agent (optional, runs 24/7)",
                if (!conn.nasReady) "Not set up" else listOfNotNull(
                    conn.nasUrl, conn.icsLinks.size.takeIf { it > 0 }?.let { "${count(it, "calendar link")}" },
                    "ntfy push".takeIf { conn.ntfyUrl.isNotBlank() },
                ).joinToString(" · "),
                open = !conn.nasReady,
            ) {
            Explain("A small service in Docker on your NAS runs automations marked \"on the NAS\" even when your phone is off. " +
                    "Set it up from nas-agent/ in the Tiiny Remote repository on GitHub, then enter its address and token here. " +
                    "The app sends it the NAS automations, the Tiiny's address and key, the email details, the calendar links and the ntfy address and token. " +
                    "It also gets the settings it works by: search, night shift, alerts, load ahead and each model's sampling.")
            OutlinedTextField(nasUrl, { nasUrl = it }, label = { Text("Address, e.g. http://192.168.3.10:8765") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            // Find the NAS on my Wi-Fi (5.8.33): which address listens on the agent's port. Nothing is sent to it.
            val nasFindCtx = androidx.compose.ui.platform.LocalContext.current
            val nasFindScope = androidx.compose.runtime.rememberCoroutineScope()
            var nasFinding by remember { mutableStateOf<Float?>(null) }
            var nasFound by remember { mutableStateOf<List<String>>(emptyList()) }
            var nasFindNote by remember { mutableStateOf<String?>(null) }
            fun nasAt(ip: String): String {
                val port = nasUrl.trim().substringAfter("://").substringBefore('/').substringAfter(':', "").toIntOrNull() ?: 8765
                return (if (nasUrl.trim().startsWith("https://")) "https://" else "http://") + ip + ":" + port
            }
            TextButton(enabled = nasFinding == null, onClick = {
                nasFindNote = null; nasFound = emptyList(); nasFinding = 0f
                nasFindScope.launch {
                    try {
                        val port = nasUrl.trim().substringAfter("://").substringBefore('/').substringAfter(':', "").toIntOrNull() ?: 8765
                        val hits = Discover.findPort(nasFindCtx, port) { nasFinding = it }
                        nasFound = hits
                        nasFindNote = when (hits.size) {
                            0 -> "Nothing on this Wi-Fi answers on port $port. Is the NAS on, the agent's container running, and the phone on the same network?" + Discover.partNote(nasFindCtx)
                            1 -> { nasUrl = nasAt(hits[0]); "Found at ${hits[0]} (filled in). Test checks that it is your agent." }
                            else -> "Several addresses answer on port $port: pick one, then Test."
                        }
                    } catch (e: Exception) {
                        nasFindNote = e.message ?: "The search failed."
                    } finally {
                        nasFinding = null
                    }
                }
            }, modifier = Modifier.whyOff(off((nasFinding != null) to "The search is running."))) {
                BtnLabel("Find the NAS", symbol = "🔎", note = "Search this Wi-Fi for the address that answers on the agent's port; nothing is sent to it")
            }
            nasFinding?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            nasFindNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (nasFound.size > 1) Row { for (h in nasFound.take(4)) TextButton(onClick = { nasUrl = nasAt(h) }, modifier = Modifier.hint("Use this address for the NAS agent")) { Text(h) } }
            SecretField(token, { token = it.trim() }, "Token (AGENT_TOKEN on the NAS)")
            if (token.any { it.code !in 0x21..0x7e }) Text(
                NasAgent.TOKEN_WHY, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            Explain("The NAS can't read this phone's calendar: give it your calendars' private iCal links instead (optional, one per " +
                    "calendar, up to 10).")
            ics.forEachIndexed { i, link ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SecretField(
                        link,
                        { v ->
                            // Several links pasted at once (one per line) become several fields.
                            val parts = v.split('\n', '\r', ' ').filter { it.isNotBlank() }
                            if (parts.size > 1) {
                                val all = ics.take(i) + parts + ics.drop(i + 1)
                                dropped = (all.size - 10).coerceAtLeast(0)
                                ics = all.take(10)
                            } else ics = ics.toMutableList().also { it[i] = v.trim() }
                        },
                        if (ics.size > 1) "Private iCal (.ics) link ${i + 1}" else "Private iCal (.ics) link",
                        Modifier.weight(1f),
                    )
                    // ✕ removes a field; on the last one left it empties it.
                    if (ics.size > 1 || link.isNotBlank()) TextButton(onClick = {
                        ics = if (ics.size > 1) ics.filterIndexed { j, _ -> j != i } else listOf("")
                        dropped = 0
                    }, modifier = Modifier.hint("Remove this calendar")) { Text("✕") }
                }
            }
            if (ics.size < 10 && ics.last().isNotBlank()) TextButton(onClick = { ics = ics + "" }) { BtnLabel("Another calendar", symbol = "＋", note = "One more iCal link") }
            if (dropped > 0) Text(
                "Up to 10 calendars: the last $dropped pasted link${if (dropped == 1) " was" else "s were"} left out.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            val icsBad = ics.any { it.isNotBlank() && !Regex("^(https?|webcals?)://", RegexOption.IGNORE_CASE).containsMatchIn(it.trim()) }
            if (icsBad) Text(
                "A calendar link starts with https:// (or webcal://).", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            // ntfy needs the whole address and a topic at its end (http://192.168.3.10:8090/tiiny).
            val nt = ntfy.trim()
            val ntfyWhy = when {
                nt.isBlank() -> null
                !nt.startsWith("https://") && !nt.startsWith("http://") -> "The whole address, starting with https:// or http://"
                Regex("^https?://[^/]+/?$").matches(nt) -> "Add the topic at the end, e.g. ${nt.trimEnd('/')}/tiiny"
                else -> null
            }
            // Unencrypted (http://) to a server outside the home network (5.8.21): its token and pushes travel in plain
            // text over the internet. ntfy on the NAS (a home address) stays inside: no warning there.
            val ntfyPlain = ntfyWhy == null && nt.startsWith("http://") && WebSearch.linkIntoHome(nt).not()
            OutlinedTextField(
                ntfy, { ntfy = it }, label = { Text("Push via ntfy (optional), e.g. https://ntfy.sh/your-topic") }, singleLine = true,
                isError = ntfyWhy != null, modifier = Modifier.fillMaxWidth(),
                supportingText = (ntfyWhy ?: if (ntfyPlain) "⚠ Not encrypted, and outside your home network: the token and each push travel in plain text. Use https://." else null)
                    ?.let { w -> { Text(w) } },
            )
            if (nt.isNotBlank()) {
                SecretField(ntfyToken, { ntfyToken = it }, "ntfy access token (only for a topic with a login)")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("The whole result in the push", style = MaterialTheme.typography.bodyMedium)
                        Explain("Off: only its name. On ntfy.sh anyone who guesses the topic can read a push, so runs that read your email or calendar push only their name either way.")
                    }
                    Switch(checked = ntfyFull, onCheckedChange = { ntfyFull = it })
                }
            }
            // "The NAS has moved" (5.8.33): the agent's address changed to another host, and other entries still point
            // at the old one. Asked once, on Save or Test; each entry can be left out.
            val movedCtx = androidx.compose.ui.platform.LocalContext.current
            var movedAsk by remember { mutableStateOf<Pair<List<Moved.Entry>, Boolean>?>(null) }
            var movedOff by remember { mutableStateOf(setOf<String>()) }
            fun saveNas(test: Boolean) {
                val plan = Moved.plan(Moved.hostOf(conn.nasUrl), Moved.hostOf(nasUrl), Store(movedCtx).load(), current())
                if (plan.isNotEmpty()) { movedOff = emptySet(); movedAsk = plan to test; return }
                if (test) { av.saveConnectors(current()); av.testNas(current()) } else av.saveConnectors(current(), "nas")
            }
            movedAsk?.let { (plan, test) ->
                fun finish(chosen: List<Moved.Entry>) {
                    movedAsk = null
                    val c = Moved.connectors(current(), chosen)
                    if (chosen.any { it.key == "ntfy" }) ntfy = c.ntfyUrl
                    if (chosen.any { it.key.startsWith("mail:") }) boxes = c.mail.ifEmpty { listOf(Mailbox()) }
                    if (chosen.any { it.key == "searx" || it.key == "nasHost" }) Moved.settingsAsk.value = { s -> Moved.settings(s, chosen) }
                    if (chosen.isNotEmpty()) ApiLog.add("The NAS has moved: " + chosen.joinToString("; ") { "${it.label}: ${Moved.hostOf(it.old)} → ${Moved.hostOf(it.new)}" }, "Automate")
                    if (test) { av.saveConnectors(c); av.testNas(c) } else av.saveConnectors(c, "nas")
                    if (chosen.any { it.key.startsWith("mail:") }) av.testEmail(c)
                }
                ScaledAlertDialog(
                    onDismissRequest = { movedAsk = null },
                    title = { ClosableTitle({ movedAsk = null }) { Text("Has the NAS moved?") } },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                            Text("The NAS agent's address changes from ${Moved.hostOf(conn.nasUrl)} to ${Moved.hostOf(nasUrl)}. These still point at the old address. Change them too? Ports stay as they are.")
                            for (e in plan) Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Checkbox(checked = e.key !in movedOff, onCheckedChange = { on -> movedOff = if (on) movedOff - e.key else movedOff + e.key })
                                Text("${e.label}: ${e.old} → ${e.new}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("Moved email accounts are tested at once; 🩺 System test (Tests) then checks everything.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    // A to Z: Change these, Only the agent.
                    confirmButton = { TextButton(onClick = { finish(plan.filter { it.key !in movedOff }) }) { BtnLabel("Change these", symbol = "✓", note = "Move the ticked entries to the new address and save") } },
                    dismissButton = { TextButton(onClick = { finish(emptyList()) }) { BtnLabel("Only the agent", symbol = "🔌", note = "Save the NAS agent's new address and leave the others as they are") } },
                )
            }
            // Wrapping (5.8.112): four buttons in one fixed row were squeezed on a narrow or square screen with words shown.
            androidx.compose.foundation.layout.FlowRow {
                // A to Z (5.8.112): Forget certificate, New key, Save, Test.
                // The pinned certificate of the encrypted link (agent 1.7+): only needed after setting the agent up anew.
                var forget by remember { mutableStateOf(false) }
                if (NasAgent.pinOf(current()) != null) TextButton(onClick = { forget = true }) { BtnLabel("Forget certificate", symbol = "⊘", note = "Only after setting it up again: the next Test trusts the new one") }
                // 🔑 New key: a new token and certificate (agent 2.9.0), e.g. after a phone was lost.
                var rotateAsk by remember { mutableStateOf(false) }
                val feats = NasAgent.featuresKnown(current())
                TextButton(
                    onClick = { rotateAsk = true },
                    enabled = current().nasReady && "nas" !in testing && feats?.contains("rotate") == true,
                    modifier = Modifier.whyOff(off(!current().nasReady to "Enter the address and token and Test first.",
                        ("nas" in testing) to WhyOff.TESTING,
                        (feats == null) to "Test the agent first.",
                        (feats?.contains("rotate") == false) to "Needs the NAS agent 2.9.0: update it (Set up NAS, step 5).")),
                ) { BtnLabel("New key", symbol = "🔑", note = "A new token and certificate; the old token stops working") }
                TextButton(onClick = { saveNas(false) }) { BtnLabel("Save", symbol = "✓", note = "Keep the NAS agent's address and token") }
                TextButton(onClick = { saveNas(true) }, enabled = nasUrl.isNotBlank() && token.isNotBlank() && "nas" !in testing, modifier = Modifier.whyOff(off(nasUrl.isBlank() to "Enter the NAS agent's address first.", token.isBlank() to "Enter the NAS agent's token first.", ("nas" in testing) to WhyOff.TESTING))) {
                    BtnLabel("Test", symbol = "🔌", note = "Save, then reach the agent to check it")
                }
                if (rotateAsk) ScaledAlertDialog(
                    onDismissRequest = { rotateAsk = false },
                    title = { Text("🔑 A new key for the agent?") },
                    text = {
                        Text(
                            "The agent makes a new token and certificate, sends them to this app over the encrypted link and " +
                                "starts again with them; the old token stops working. Use it if a phone with the app was lost, " +
                                "or the token was seen. Another app using this agent then needs the new token.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { rotateAsk = false; av.keepConnectors(current()); av.rotateNas(current()) { token = it } }) { BtnLabel("Make a new key", symbol = "🔑", note = "The agent makes them and sends them here") } },
                    dismissButton = { TextButton(onClick = { rotateAsk = false }) { BtnLabel("Cancel", symbol = "✕") } },
                )
                if (forget) ScaledAlertDialog(
                    onDismissRequest = { forget = false },
                    title = { Text("Forget the agent's certificate?") },
                    text = {
                        Text(
                            "Only if you set the NAS agent up again (its certificate is new then). The next Test trusts the " +
                                "certificate it meets, so do it at home on your own Wi-Fi.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { forget = false; NasAgent.forgetPin(current()) }) { BtnLabel("Forget", symbol = "⊘", note = "Forget it now; Test at home trusts the new one") } },
                    dismissButton = { TextButton(onClick = { forget = false }) { BtnLabel("Cancel", symbol = "✕") } },
                )
            }
            TestAnswer("nas", testing, tests, openLogs)
            var guide by remember { mutableStateOf<String?>(null) }
            // The four set-up guides, side by side (wrapping when the screen is narrow).
            androidx.compose.foundation.layout.FlowRow() {
                TextButton(onClick = { guide = "ical" }) { BtnLabel("Set up iCal", symbol = "📜", tag = "iCal", note = "Step by step: your calendar for automations on the NAS") }
                TextButton(onClick = { guide = "nas" }) { BtnLabel("Set up NAS", symbol = "📜", tag = "NAS", note = "Step by step: install or update the NAS agent") }
                TextButton(onClick = { guide = "ntfy" }) { BtnLabel("Set up ntfy", symbol = "📜", tag = "ntfy", note = "Step by step: NAS results as push messages") }
                TextButton(onClick = { guide = "temps" }) { BtnLabel("Set up temperatures", symbol = "📜", tag = "Temperatures", note = "Step by step: the NAS agent reads the Tiiny's temperatures") }
            }
            when (guide) {
                "nas" -> TerminalGuide(
                    "Set up the NAS agent", NAS_STEPS,
                    "Keep port 8765 on your home network (don't forward it on the router); away from home you reach it through WireGuard.",
                    link = "The same guide on GitHub →" to "https://github.com/JacopoSmo/tiiny-remote/tree/main/nas-agent",
                ) { guide = null }
                "ical" -> TerminalGuide(
                    "Set up iCal (your calendar for the NAS)", ICAL_STEPS,
                    "The link is as good as a password: anyone with it can read your calendar. The app keeps it encrypted and sends " +
                        "it only to your NAS. Automations on the phone don't need it: they read the phone's calendar directly.",
                ) { guide = null }
                "temps" -> TempsGuide(current()) { guide = null }
                "ntfy" -> TerminalGuide(
                    "Set up ntfy (results as push messages)", NTFY_STEPS,
                    "Without ntfy, NAS results are under Automate → Results; with it, they also come to your phone as a notification, " +
                        "failures too. The address and its token are kept encrypted on this phone.",
                    link = "ntfy's own documentation →" to "https://docs.ntfy.sh/",
                ) { guide = null }
            }
            }
        }
    }
}

/** Under a Test button: "Testing…" while it runs, then its answer (green if it worked, red if not) and a way to the log. */
@Composable
private fun TestAnswer(key: String, testing: Set<String>, tests: Map<String, AutoViewModel.TestResult?>, openLogs: () -> Unit) {
    if (key in testing) {
        Text("Testing…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        return
    }
    val r = tests[key] ?: return
    Column(
        Modifier.fillMaxWidth()
            .background(
                (if (r.ok) androidx.compose.ui.graphics.Color(0xFF43A047) else MaterialTheme.colorScheme.error).copy(alpha = 0.15f),
                androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text((if (r.ok) "✓ " else "⚠ ") + r.text, style = MaterialTheme.typography.bodyMedium)
        // ✗ opens its fix (5.8.21): the likely next step as a button, as beside other errors.
        if (!r.ok) NextStepButtons(r.text, analyse = true)
        TextButton(onClick = openLogs, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { BtnLabel("Open the log", symbol = SIGN_ACTIVITY, note = "Activity: what happened, with details", link = true) }
    }
}
