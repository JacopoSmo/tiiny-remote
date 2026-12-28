@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import org.json.JSONObject

/**
 * Tailscale on the Tiiny (5.8.132), which TiinyOS brings along since service 0.1.60: signing the Tiiny in to your
 * Tailscale network, remote access on and off, signing out. You sign in on Tailscale's own page; the app never sees
 * that login and opens no link that doesn't start with [LOGIN_PAGE].
 *
 * Tiiny's developer pages (read 25 Dec 2026) don't describe these requests. They were learnt from the MIT-licensed
 * tiiny-control-panel (github.com/0xStian/tiiny-control-panel, tailnet.py, read again 28 Dec 2026). Only the first was
 * seen on a Tiiny before this was built (service 0.1.64, 25 Dec: HTTP 200, not signed in, off):
 *   GET  /api/v1/sys/tailscale                       signed in? on? the addresses, a sign-in under way
 *   POST /api/v1/sys/tailscale/login                 {"return_login_url": true}
 *   POST /api/v1/sys/tailscale/operations/ID/cancel
 *   POST /api/v1/sys/tailscale/enable, /disable, /logout
 * Seen on a Tiiny with service 0.1.64 on 28 Dec 2026: sign in, switch on and switch off each answer HTTP 202 with
 * {disconnect_expected, operation: {error, login_url, operation_id, state, type "up" or "down"}}; signing in switches
 * remote access on as well. Sign out and Cancel were not pressed that day.
 * Asked over Tailscale itself, switching off and signing out want {"confirmed": true}: they cut the way they came by.
 *
 * The status answer can repeat the API key (0.1.60 did) and holds the Tailscale account's name: no answer is logged
 * raw, only its HTTP code, the Tiiny's error code and the names of its fields (AskedOnce.shape).
 */
object Tailscale {
    const val BASE = "/api/v1/sys/tailscale"
    const val LOGIN_PAGE = "https://login.tailscale.com/"
    const val SINCE = "0.1.60"
    /** A change that is finished; in any other state it is still going on (as the other project reads it). */
    private val OVER = setOf("completed", "succeeded", "failed", "timeout", "cancelled", "canceled")
    private val ID = Regex("[\\w.:-]{1,80}")
    private val CODE = Regex("[A-Za-z0-9_.-]{1,60}")

    /** A sign-in (or another change) the Tiiny is busy with. [url]: Tailscale's page for it, or empty; [oddUrl]: it gave a link that leads elsewhere. */
    data class Op(val id: String, val state: String, val active: Boolean, val url: String, val oddUrl: Boolean, val error: String, val signIn: Boolean = true)

    data class State(
        val signedIn: Boolean, val on: Boolean, val account: String, val name: String, val addresses: List<String>,
        val overTailscale: Boolean, val approval: Boolean, val op: Op?,
    )

    /** What a button's request came to. [Confirm]: the Tiiny wants to hear first that cutting this connection is fine. */
    sealed class Did {
        object Ok : Did()
        object Confirm : Did()
        data class No(val why: String) : Did()
    }

    private fun texts(o: JSONObject, k: String): List<String> =
        o.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { (a.opt(it) as? String)?.takeIf { s -> s.isNotBlank() } } }.orEmpty()

    private fun text(o: JSONObject?, k: String): String = (o?.opt(k) as? String).orEmpty()

    internal fun opOf(o: JSONObject?): Op? {
        if (o == null || o.length() == 0) return null
        val state = text(o, "state").lowercase()
        val active = state.isNotEmpty() && state !in OVER
        val url = if (active) text(o, "login_url") else ""
        val good = url.startsWith(LOGIN_PAGE)
        return Op(text(o, "operation_id").take(80), state.take(40), active, if (good) url else "", url.isNotEmpty() && !good, text(o, "error").take(200), signIn = state == "waiting_for_login" || url.isNotEmpty())
    }

    /** The Tiiny's status answer, read. */
    internal fun stateOf(o: JSONObject): State {
        val me = o.optJSONObject("self")
        val account = o.optJSONObject("account")
        return State(
            signedIn = o.optBoolean("authenticated"), on = o.optBoolean("enabled"),
            account = text(account, "login_name").ifBlank { text(account, "display_name") }.take(80),
            name = text(me, "dns_name").substringBefore('.').ifBlank { text(me, "hostname").ifBlank { text(o, "device_name") } }.take(60),
            addresses = (texts(o, "ipv4") + texts(o, "ipv6")).take(4),
            overTailscale = o.optBoolean("via_tailscale"), approval = text(o, "backend_state") == "NeedsMachineAuth",
            op = opOf(o.optJSONObject("operation")),
        )
    }

    /** The Tiiny's error code in an answer: at the top, or inside "detail" or "error". */
    internal fun codeIn(o: JSONObject): String = listOf(o, o.optJSONObject("detail"), o.optJSONObject("error"))
        .firstNotNullOfOrNull { d -> (d?.opt("code") as? String)?.takeIf { CODE.matches(it) } }.orEmpty()

    private fun saidIn(o: JSONObject): String = text(o.optJSONObject("detail"), "message").ifBlank { text(o.optJSONObject("error"), "message") }.ifBlank { text(o, "message") }.take(200)

    /** What the status line says: no account name, no address. */
    internal fun line(s: State): String = when {
        !s.signedIn && s.op?.active == true && s.op.signIn -> "a sign-in is under way (${s.op.state})"
        !s.signedIn -> "not signed in"
        s.approval -> "signed in; your Tailscale network still has to let the Tiiny in (its admin page, Machines)"
        !s.on -> "signed in, remote access off"
        else -> "signed in, remote access on" + (if (s.addresses.isEmpty()) ", no address yet" else "")
    }

    /** The path and body of a button's request; null: no such request ([operation] not an id the Tiiny gave). */
    internal fun request(action: String, confirmed: Boolean, operation: String = ""): Pair<String, JSONObject>? = when (action) {
        "login" -> "/login" to JSONObject().put("return_login_url", true)
        "on" -> "/enable" to JSONObject()
        "off" -> "/disable" to JSONObject().put("confirmed", confirmed)
        "logout" -> "/logout" to JSONObject().put("confirmed", confirmed)
        "cancel" -> if (ID.matches(operation)) "/operations/$operation/cancel" to JSONObject().put("confirmed", confirmed) else null
        else -> null
    }

    /** What an answer to a button's request means. */
    internal fun didOf(action: String, code: Int, o: JSONObject): Did {
        val why = codeIn(o)
        return when {
            code == 409 && why == "remote_disconnect_confirmation_required" -> Did.Confirm
            action == "cancel" && why in setOf("operation_not_found", "operation_not_cancellable") -> Did.Ok // it has just finished by itself
            code == 409 && why == "tailscale_busy" -> Did.No("The Tiiny is still busy with the last change to Tailscale. Try again in a moment.")
            code == 404 && why.isEmpty() -> Did.No("This TiinyOS has no Tailscale yet: it comes with service $SINCE.")
            code == 401 -> Did.No("The Tiiny didn't accept the API key.")
            code in 200..299 -> Did.Ok
            else -> Did.No(saidIn(o).ifBlank { "The Tiiny refused (HTTP $code${if (why.isEmpty()) "" else ", $why"})." })
        }
    }

    private val V4 = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
    private val SAFE_NAME = Regex("[A-Za-z0-9_.-]{1,40}")

    /** An IPv4 address in Tailscale's own range, 100.64.0.0/10. Only such an address is ever asked with the API key. */
    internal fun ownRange(a: String): Boolean {
        val n = V4.matchEntire(a)?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: 999 } ?: return false
        return n.all { it in 0..255 } && n[0] == 100 && n[1] in 64..127
    }

    /** What kind of address a link is, without the address: "http, its Tailscale address, port 8080". */
    internal fun kindOf(link: String): String = runCatching {
        val u = java.net.URL(link)
        val host = u.host.trim('[', ']').lowercase()
        val where = when {
            ownRange(host) || host.startsWith("fd7a:115c:a1e0:") -> "its Tailscale address"
            host.endsWith(".ts.net") -> "its Tailscale name"
            V4.matches(host) || ':' in host -> "another address"
            else -> "another name"
        }
        u.protocol.lowercase() + ", " + where + (if (u.port > 0) ", port ${u.port}" else "") + u.path.takeIf { it.length > 1 && Regex("[/\\w.-]{2,40}").matches(it) }?.let { ", path $it" }.orEmpty()
    }.getOrDefault("not a link")

    /** The ways the Tiiny names for reaching it over Tailscale ("api_base_urls"), by kind only. */
    internal fun waysOf(o: JSONObject): List<String> {
        fun links(v: Any?): List<String> = when (v) {
            is String -> listOf(v)
            is org.json.JSONArray -> (0 until v.length()).flatMap { links(v.opt(it)) }
            is JSONObject -> v.keys().asSequence().toList().flatMap { k -> links(v.opt(k)) }
            else -> emptyList()
        }
        return when (val all = o.opt("api_base_urls")) {
            is JSONObject -> all.keys().asSequence().toList().sorted().take(8).flatMap { k -> links(all.opt(k)).take(3).map { (if (SAFE_NAME.matches(k)) k else "?") + ": " + kindOf(it) } }
            else -> links(all).take(8).map { kindOf(it) }
        }
    }

    private fun noAddress(s: String) = s.replace(Regex("""/?\d{1,3}(\.\d{1,3}){3}(:\d+)?"""), "…").take(160)

    /**
     * The trial of 5.8.134: asks the Tiiny how its Tailscale stands, once, at its Tailscale [address] (off the main
     * thread). What comes back is told in words that hold no address, account or key, for the card and the log.
     * [vpnOn]: the phone has a VPN with an address in Tailscale's range, so the Tailscale app is on.
     */
    fun tryOver(key: String, address: String, vpnOn: Boolean): String {
        if (!ownRange(address)) return "not tried: the address the Tiiny names isn't in Tailscale's range, so the API key isn't sent there."
        if (!vpnOn) return "not tried: the Tailscale app's VPN isn't on on this phone. Switch it on there (WireGuard off), then try again."
        val r = try {
            DeviceClient("http://$address", key).plain("GET", BASE, null, 10)
        } catch (e: Exception) {
            return "no answer at the Tiiny's Tailscale address (${noAddress(e.message ?: e.javaClass.simpleName)})."
        }
        if (!r.ok) return "the Tiiny answered at its Tailscale address, but with HTTP ${r.code}."
        val o = r.json()
        val ways = waysOf(o)
        return "the Tiiny answered at its Tailscale address (HTTP ${r.code}). It says the request came over Tailscale: " + (if (o.optBoolean("via_tailscale")) "yes" else "no") +
            ". The ways it names for this: " + (if (ways.isEmpty()) "none" else ways.joinToString("; ")) + "."
    }

    private fun kept(ctx: android.content.Context) = ctx.getSharedPreferences("tailscale_tiiny", android.content.Context.MODE_PRIVATE)

    /** The Tiiny's Tailscale address, as it last told it while signed in with remote access on; null: none. */
    fun saved(ctx: android.content.Context): String? = kept(ctx).getString("address", null)?.takeIf { ownRange(it) }

    /** The address to keep from a status answer: only one in Tailscale's own range, only while signed in and on. */
    internal fun addressOf(s: State?): String? = s?.takeIf { it.signedIn && it.on }?.addresses?.firstOrNull { ownRange(it) }

    /** Keeps (or forgets) the Tiiny's Tailscale address after a status answer. True when it changed. */
    fun remember(ctx: android.content.Context, s: State?): Boolean {
        val a = addressOf(s)
        if (a == saved(ctx)) return false
        kept(ctx).edit().apply { if (a == null) remove("address") else putString("address", a) }.apply()
        return true
    }

    private val NAMES = mapOf("login" to "sign in", "on" to "switch on", "off" to "switch off", "logout" to "sign out", "cancel" to "cancel the sign-in")

    /** Asks the Tiiny how its Tailscale stands (off the main thread). Null: this TiinyOS has none. */
    fun status(c: DeviceClient): State? {
        val r = c.plain("GET", BASE, null, 10)
        if (r.code == 404) return null
        if (r.code == 401) throw MediaException("The Tiiny didn't accept the API key.")
        if (!r.ok) throw MediaException("The Tiiny didn't say how its Tailscale stands (HTTP ${r.code}).")
        return stateOf(r.json())
    }

    /** A button's request (off the main thread). The log gets the HTTP code, the Tiiny's error code and the answer's field names. */
    fun act(c: DeviceClient, action: String, confirmed: Boolean = false, operation: String = ""): Did {
        val (path, body) = request(action, confirmed, operation) ?: return Did.No("That sign-in is over already.")
        val r = c.plain("POST", BASE + path, body, 40)
        val o = r.json()
        val did = didOf(action, r.code, o)
        ApiLog.add("Tailscale on the Tiiny, ${NAMES[action]}: HTTP ${r.code}" + codeIn(o).let { if (it.isEmpty()) "" else " ($it)" } +
            (if (o.length() > 0) ", the answer's fields: " + AskedOnce.shape(o).take(300) else ""), "Device")
        return did
    }
}

/**
 * The Tailscale app on this phone (5.8.135, a trial): can Tiiny Remote switch its VPN on and off? Read on 28 Dec 2026 in
 * the app's own source (github.com/tailscale/tailscale-android, main of 27 Dec): two ways, both open to any app and
 * without a permission. A message to its receiver (IPNReceiver, the older way), and a page of its own that shows
 * nothing and switches (AutomationActivity; newer, made because the message doesn't reliably wake a sleeping
 * Tailscale app). Which of them the installed version has isn't known beforehand, so the message is tried first, for
 * 15 seconds, then the page. By button, and since 5.8.140 by itself where Tailscale is the primary VPN or the secondary
 * taking over ([VpnAuto]); WireGuard and any other VPN are left alone by it.
 */
object TailscaleApp {
    const val PACKAGE = "com.tailscale.ipn"
    private const val ON = "com.tailscale.ipn.CONNECT_VPN"
    private const val OFF = "com.tailscale.ipn.DISCONNECT_VPN"
    const val WAIT_S = 15

    /** The last [switch] opened the Tailscale app's own switch page (the second way), which comes to the front. */
    @Volatile var pageOpened = false

    fun installed(ctx: android.content.Context): Boolean = runCatching { ctx.packageManager.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false)

    /** An address of Tailscale's own: its IPv4 range or its IPv6 one. */
    internal fun own(a: String) = Tailscale.ownRange(a) || a.lowercase().startsWith("fd7a:115c:a1e0:")

    /** The Tailscale app's VPN is on: a VPN on the phone has an address of Tailscale's. */
    fun on(ctx: android.content.Context): Boolean = runCatching { Vpn.addresses(ctx).any { own(it) } }.getOrDefault(false)

    /** Why the trial isn't made, or null. [vpns]: the addresses of the VPNs on the phone now. */
    internal fun notTried(up: Boolean, installed: Boolean, vpns: Set<String>): String? = when {
        !installed -> "not tried: the Tailscale app isn't installed on this phone."
        up && vpns.any { own(it) } -> "nothing to do: the Tailscale app's VPN is on already."
        !up && vpns.none { own(it) } -> "nothing to do: the Tailscale app's VPN is off already."
        up && vpns.isNotEmpty() -> "not tried: another VPN is on on this phone (WireGuard, say). Switch that one off first; this trial leaves it alone."
        else -> null
    }

    /** What the trial came to. [way]: 1 the message, 2 the page, 0 neither; [page]: the page could be opened. */
    internal fun said(up: Boolean, way: Int, seconds: Int, page: Boolean): String {
        val what = if (up) "on" else "off"
        return when (way) {
            1 -> "the Tailscale app switched its VPN $what after a message to it (the first way), within $seconds s."
            2 -> "no reaction to the message in $WAIT_S s; the Tailscale app switched its VPN $what through its own switch page (the second way), within $seconds s more."
            else -> if (page) "the Tailscale app didn't switch its VPN $what: neither the message nor its own switch page did it within $WAIT_S s each. If the Tailscale app opened, it wants something from you first."
            else "the Tailscale app didn't switch its VPN $what: no reaction to the message in $WAIT_S s, and this version of it has no switch page of its own."
        }
    }

    private suspend fun waitFor(ctx: android.content.Context, up: Boolean): Int? {
        for (i in 1..WAIT_S * 2) {
            delay(500)
            if (on(ctx) == up) return (i + 1) / 2
        }
        return null
    }

    /** The trial: asks the Tailscale app, waits, and tells what happened in words for the card and the log. */
    suspend fun switch(ctx: android.content.Context, up: Boolean): String {
        pageOpened = false
        notTried(up, installed(ctx), runCatching { Vpn.addresses(ctx) }.getOrDefault(emptySet()))?.let { return it }
        val action = if (up) ON else OFF
        runCatching {
            ctx.sendBroadcast(
                android.content.Intent(action).setClassName(PACKAGE, "$PACKAGE.IPNReceiver")
                    .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND or android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
            )
        }
        waitFor(ctx, up)?.let { return said(up, 1, it, true) }
        val page = runCatching {
            ctx.startActivity(
                android.content.Intent(action).setClassName(PACKAGE, "$PACKAGE.AutomationActivity")
                    .addCategory(android.content.Intent.CATEGORY_DEFAULT).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!page) return said(up, 0, 0, false)
        pageOpened = true
        return waitFor(ctx, up)?.let { said(up, 2, it, true) } ?: said(up, 0, 0, true)
    }
}

/** VPN → Tailscale (5.8.136; Settings → Tiiny before): the Tiiny's own Tailscale. Every change by button only. */
@Composable
internal fun TailscaleCard(s: UiState, onAddress: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val online = s.device == DeviceState.ONLINE
    val client = remember(s.settings.tiinyUrl, s.settings.apiKey) { DeviceClient(s.settings.tiinyUrl, s.settings.apiKey) }
    var st by remember(client) { mutableStateOf<Tailscale.State?>(null) }
    var asked by remember(client) { mutableStateOf(false) }
    var busy by remember(client) { mutableStateOf(false) }
    var note by remember(client) { mutableStateOf("") }
    var sure by remember(client) { mutableStateOf("") } // the change the Tiiny asked a confirmation for: sent with its next tap
    var said by remember(client) { mutableStateOf("") }
    var tried by remember(client) { mutableStateOf("") }

    suspend fun look() {
        try {
            val now = withContext(Dispatchers.IO) { Tailscale.status(client) }
            st = now; asked = true
            // Kept for reaching the Tiiny over Tailscale ([Route]); forgotten when it signs out or switches off.
            if (withContext(Dispatchers.IO) { Tailscale.remember(ctx, now) }) onAddress()
            // Said in the log when it changes: the words only, no account and no address.
            val words = now?.let { Tailscale.line(it) } ?: "this TiinyOS has none"
            if (words != said) { said = words; ApiLog.add("Tailscale on the Tiiny: $words", "Device") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            note = e.message ?: "The Tiiny didn't answer."
        }
    }

    fun press(action: String, operation: String = "") {
        if (busy) return
        busy = true; note = ""
        scope.launch {
            try {
                when (val did = withContext(Dispatchers.IO) { Tailscale.act(client, action, confirmed = sure == action, operation = operation) }) {
                    is Tailscale.Did.Ok -> sure = ""
                    is Tailscale.Did.Confirm -> { sure = action; note = "This request came over Tailscale, and the change cuts that connection. Press the same button again to do it all the same." }
                    is Tailscale.Did.No -> { sure = ""; note = did.why }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                note = e.message ?: "The Tiiny didn't answer."
            }
            look()
            // A sign-in just asked for: the Tiiny may need a moment to name it. Looked for up to 10 seconds more.
            if (action == "login" && note.isEmpty()) repeat(5) {
                if (st?.op?.active == true || st?.signedIn == true) return@repeat
                delay(2_000)
                look()
            }
            busy = false
        }
    }

    LaunchedEffect(client, online) { if (online && !asked) look() }
    // A sign-in under way: asked every 3 seconds, for 10 minutes at most (the Tiiny ends it by itself too).
    LaunchedEffect(st?.op?.id, st?.op?.active) {
        if (st?.op?.active != true) return@LaunchedEffect
        repeat(200) {
            delay(3_000)
            look()
            if (st?.op?.active != true) return@LaunchedEffect
        }
    }

    Text("Tailscale on the Tiiny", style = MaterialTheme.typography.labelMedium)
    val now = st
    when {
        !online -> Text("Tailscale: shown when the Tiiny is reachable.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        !asked -> Text(note.ifBlank { "Tailscale: asking the Tiiny…" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        now == null -> Text("Tailscale comes with TiinyOS service ${Tailscale.SINCE}: this Tiiny doesn't have it yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> {
            Text(Tailscale.line(now).replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.bodySmall)
            if (now.signedIn && now.account.isNotBlank()) Text("Account: ${now.account}" + (if (now.name.isBlank()) "" else " · the Tiiny's name there: ${now.name}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (now.on && now.addresses.isNotEmpty()) Text("The Tiiny's Tailscale address: " + now.addresses.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (now.overTailscale) Text("The app reaches the Tiiny over Tailscale right now.", style = MaterialTheme.typography.bodySmall)
            now.op?.takeIf { it.oddUrl }?.let { Text("The Tiiny gave a sign-in link that doesn't lead to ${Tailscale.LOGIN_PAGE}: the app doesn't open it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            now.op?.takeIf { !it.active && it.error.isNotBlank() }?.let { Text("The last change didn't work: ${it.error}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (tried.isNotBlank()) Text("Tried over Tailscale: $tried", style = MaterialTheme.typography.bodySmall)
            val op = now.op?.takeIf { it.active }
            val own = now.addresses.firstOrNull { Tailscale.ownRange(it) }
            if (op != null && !op.signIn) Text("The Tiiny is still making the last change.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.Center) {
                // A–Z by their word, the ✕ last. Which ones stand here follows from the Tiiny's state.
                OutlinedButton(onClick = { scope.launch { note = ""; look() } }, enabled = !busy) { BtnLabel("Look again", symbol = "↻", note = "Ask the Tiiny how its Tailscale stands now") }
                if (op != null && op.url.isNotEmpty()) OutlinedButton(onClick = { runCatching { uri.openUri(op.url) } }) { BtnLabel("Open Tailscale's sign-in page", symbol = "↗", note = "Opens ${Tailscale.LOGIN_PAGE} in your browser: sign in there, then come back") }
                if (op == null && !now.signedIn) OutlinedButton(onClick = { press("login") }, enabled = !busy) { BtnLabel("Sign in", symbol = "🔑", note = "Ask the Tiiny for a sign-in link to Tailscale; you sign in on Tailscale's own page") }
                if (op == null && now.signedIn) {
                    DangerButton("Sign out", onClick = { press("logout") }, enabled = !busy, twice = true, symbol = "👋", note = "Take the Tiiny out of your Tailscale network. Tap twice")
                    if (now.on) DangerButton("Switch off", onClick = { press("off") }, enabled = !busy, twice = true, symbol = "⏻", note = "Remote access over Tailscale off; the Tiiny stays signed in. Tap twice")
                    else OutlinedButton(onClick = { press("on") }, enabled = !busy) { BtnLabel("Switch on", symbol = "📡", note = "Remote access over Tailscale on: the Tiiny gets an address in your Tailscale network") }
                }
                // 5.8.133: "Cancel", not "Cancel the sign-in". Switching on or off is such a change too while the Tiiny is at it
                // (28 Dec 2026: switch off answered state "running", type "down"), and it stood here under the sign-in's name.
                // A trial (5.8.134): does the Tiiny answer the app at its Tailscale address? Read-only, once per tap.
                if (op == null && now.signedIn && now.on && own != null) OutlinedButton(onClick = {
                    busy = true; tried = ""
                    scope.launch {
                        val words = withContext(Dispatchers.IO) {
                            val vpnOn = runCatching { Vpn.addresses(ctx).any { Tailscale.ownRange(it) } }.getOrDefault(false)
                            runCatching { Tailscale.tryOver(s.settings.apiKey, own, vpnOn) }.getOrElse { "it couldn't be tried (${it.javaClass.simpleName})." }
                        }
                        tried = words
                        ApiLog.add("Tailscale, tried at the Tiiny's Tailscale address: $words", "Device")
                        busy = false
                    }
                }, enabled = !busy) { BtnLabel("Try over Tailscale", symbol = "📶", note = "Ask the Tiiny once at its Tailscale address, with the Tailscale app on on this phone. Nothing changes") }
                if (op != null) OutlinedButton(onClick = { press("cancel", op.id) }, enabled = !busy) { BtnLabel("Cancel", symbol = "✕", note = if (op.signIn) "Give up this sign-in; nothing else changes on the Tiiny" else "Stop the change the Tiiny is still making") }
            }
        }
    }
    Explain("Tailscale: another way to reach the Tiiny from away, for those without WireGuard. The Tiiny joins your Tailscale network; you sign in on Tailscale's own page, and the app never sees that login. The Tiiny's own Tailscale (its sign-in, remote access) never changes by itself. Android runs one VPN at a time, so the Tailscale app and WireGuard can't both be on. While the Tailscale app's VPN is on away from home, the app reaches the Tiiny at its Tailscale address.")
}
