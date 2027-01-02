package app.tiinyremote
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


// MainViewModel: the WireGuard VPN.

internal fun MainViewModel.learnWireGuard(addrs: Set<String>, how: String) {
    if (addrs.isEmpty() || addrs == wgAddrs) return
    wgAddrs = addrs
    otherAddrs = otherAddrs - addrs
    vpnPrefs.edit().putStringSet("wg_addresses", addrs).putStringSet("other_addresses", otherAddrs).apply()
    log("WireGuard recognised by its address (${addrs.joinToString(", ")}), $how: another app's VPN isn't taken for it any more.")
}

/**
 * Forgets which address is WireGuard's (and which VPNs were taken for another app's): after a new WireGuard profile
 * the old address made the app call the new tunnel "another VPN" (13 Dec). Learnt again when the app next switches it.
 */
fun MainViewModel.forgetWireGuard(why: String) {
    if (wgAddrs.isEmpty() && otherAddrs.isEmpty()) return
    wgAddrs = emptySet()
    otherAddrs = emptySet()
    stuckOnce = null
    vpnPrefs.edit().remove("wg_addresses").remove("other_addresses").apply()
    log("WireGuard's learnt address is forgotten ($why). Until the app has switched the tunnel on away from home and the Tiiny answered through it, a VPN that's on is taken for WireGuard, but doesn't count for unlocking and isn't switched off by itself at home.")
    updateVpnStatus()
}

/**
 * A VPN that is on, isn't WireGuard's known one, and that the app didn't just ask for: another app's (a tracker
 * protection, say). Its address is remembered, so it is never taken for WireGuard (5.8.39). 5.8.37 accepted any VPN
 * that appeared after asking WireGuard on: on 14 Dec the tracker protection came back on at that moment and was
 * learnt as WireGuard, and the app then tried in vain to switch it off at home.
 */
private fun MainViewModel.noteOtherVpn() {
    if (wgAddrs.isEmpty() || _state.value.vpn.switching) return
    val now = Vpn.addresses(app)
    if (now.isEmpty() || now.any { it in wgAddrs } || otherAddrs.containsAll(now)) return
    // The Tailscale app's VPN is known by its own address range (5.8.136): it has its own place on the VPN page.
    if (now.any { TailscaleApp.own(it) }) return
    // The newest sixteen, by an order kept beside the set (5.8.84): a set has none, so which stayed was chance.
    var order = vpnPrefs.getString("other_addresses_order", "").orEmpty().split(',').filter { it.isNotBlank() }
    for (a in now) order = keepNewest(order, otherAddrs + now, a, 16)
    otherAddrs = order.toSet()
    vpnPrefs.edit().putStringSet("other_addresses", otherAddrs).putString("other_addresses_order", order.joinToString(",")).apply()
    log("A VPN with another address than WireGuard's is on (${now.joinToString(", ")}): remembered as another app's, so it's never taken for WireGuard.")
}

/**
 * Proof that the VPN that is on leads home: the phone is on no Wi-Fi with the Tiiny's address range, and the Tiiny's
 * address still takes a connection. Only WireGuard's tunnel can do that; another app's VPN doesn't reach your home.
 * At home this can't be told, so nothing is learnt there.
 */
internal suspend fun MainViewModel.tunnelProved(): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val st = settings
    runCatching {
        if (Vpn.homeSeen(app, st.tiinyUrl, st.tiinyUrlAlt) != Vpn.HomeSeen.NOT_THERE) return@runCatching false
        val u = java.net.URL(TiinyApi.normalize(st.tiinyUrl))
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(u.host, if (u.port > 0) u.port else u.defaultPort), 2500) }
        true
    }.getOrDefault(false)
}

fun MainViewModel.updateVpnStatus() {
    val ctx = app
    val st = settings
    noteOtherVpn()
    // A VPN with an address of Tailscale's own is the Tailscale app's, never WireGuard's (5.8.136): while WireGuard's
    // address isn't learnt, any VPN counted as WireGuard.
    val ts = TailscaleApp.on(ctx)
    val wg = !ts && Vpn.wireGuardOn(ctx, wgAddrs, otherAddrs)
    val onHome = if (st.tiinyUrl.isBlank()) null else Vpn.onHomeNetwork(ctx, st.tiinyUrl, st.tiinyUrlAlt)
    val tsAddress = Tailscale.saved(ctx)
    // The Tiiny over Tailscale ([Route]): the Tailscale app's VPN is on, this isn't home, and the Tiiny told its address there.
    val over = VpnChoice.overTailscale(ts, wg, onHome, tsAddress != null)
    val hosts = listOf(st.tiinyUrl, st.tiinyUrlAlt).filter { it.isNotBlank() }.mapNotNull { u -> runCatching { java.net.URL(TiinyApi.normalize(u)).host }.getOrNull() }.toSet()
    if (Route.set(if (over) hosts else emptySet(), if (over) tsAddress else null)) {
        // Filed under VPN by name (5.8.137): log() files by the word, and the second line, without it, went under Unlock.
        ApiLog.add(
            if (Route.on) "Reaching the Tiiny at its Tailscale address now (the Tailscale app's VPN is on, away from home). The NAS agent isn't in the Tailscale network: Automate, the tests on the NAS and its alerts aren't reached this way."
            else "No longer reaching the Tiiny at its Tailscale address: back to its usual address.",
            "VPN",
        )
        otherTried = 0L
        NpuFeed.wayChanged()
    }
    val status = VpnStatus(
        wireguardInstalled = Vpn.installed(ctx),
        permitted = Vpn.permitted(ctx),
        active = wg,
        other = !wg && !ts && Vpn.active(ctx),
        known = wgAddrs.isNotEmpty(),
        onHome = onHome,
        switching = _state.value.vpn.switching,
        tailscale = ts,
        tailscaleReady = tsAddress != null && TailscaleApp.installed(ctx),
        overTailscale = Route.on,
    )
    // The way to the Tiiny changed (a VPN came or went, home or away): its other address and the way past the VPN
    // are tried at once again, not after the 2 minutes between tries (15 Dec: four minutes after the VPN went off).
    val was = _state.value.vpn
    if (was.active != status.active || was.other != status.other || was.onHome != status.onHome || was.tailscale != status.tailscale) {
        otherTried = 0L
        // The live channels too (5.8.138): one that failed on the way before would wait an hour (28 Dec 2026, 15:12:52:
        // WireGuard came on two seconds after both had failed, and they stayed off).
        NpuFeed.wayChanged()
    }
    _state.update { it.copy(vpn = status) }
}

/**
 * Which VPN the one-tap button switches, and when the Tiiny is reached over Tailscale (5.8.136). Pure, so it can be tested.
 */
object VpnChoice {
    const val WIREGUARD = "wireguard"
    const val TAILSCALE = "tailscale"

    /** The VPN to switch on: the primary when both are set up, else the one that is; WireGuard when neither is (it says what is missing). */
    fun first(primary: String, wireGuardReady: Boolean, tailscaleReady: Boolean): String = when {
        wireGuardReady && tailscaleReady -> if (primary == TAILSCALE) TAILSCALE else WIREGUARD
        tailscaleReady -> TAILSCALE
        else -> WIREGUARD
    }

    /** The Tiiny is reached at its Tailscale address: the Tailscale app's VPN is on, WireGuard's isn't, this isn't home, and the address is known. */
    fun overTailscale(tailscaleOn: Boolean, wireGuardOn: Boolean, onHome: Boolean?, addressKnown: Boolean): Boolean =
        tailscaleOn && !wireGuardOn && onHome != true && addressKnown
}

/**
 * What automatic switching does now (5.8.140), for whichever VPN is the primary one. Pure, so it is tested as a table.
 * Until 5.8.139 only WireGuard was switched by itself.
 */
object VpnAuto {
    enum class Act { NONE, PRIMARY_ON, TAILSCALE_OFF, WIREGUARD_OFF }

    /**
     * [wireGuardKnown]: WireGuard's VPN is told by its learnt address (one not told apart may be another app's, which
     * WireGuard can't switch off). [tailscaleOurs]: Tailscale is set up for the Tiiny here; a Tailscale app used for
     * other things only is never switched off. [otherOn]: another app's VPN. [reachable]: the Tiiny answers now.
     * [first]: the VPN to switch on ([VpnChoice.first]).
     */
    fun decide(
        onHome: Boolean?, wireGuardOn: Boolean, wireGuardKnown: Boolean, tailscaleOn: Boolean, tailscaleOurs: Boolean,
        otherOn: Boolean, reachable: Boolean, offAtHome: Boolean, first: String,
    ): Act = when {
        onHome == true -> when {
            !offAtHome -> Act.NONE
            wireGuardOn && wireGuardKnown -> Act.WIREGUARD_OFF
            tailscaleOn && tailscaleOurs -> Act.TAILSCALE_OFF
            else -> Act.NONE
        }
        wireGuardOn -> Act.NONE
        // The primary is on already: whether it reaches the Tiiny is the change-over's matter ([watchPrimary]).
        first == VpnChoice.TAILSCALE && tailscaleOn -> Act.NONE
        // Away: not while a VPN is on and the Tiiny answers through it (13 Dec: nine tries in a day against a working
        // tunnel the app didn't know, each opening WireGuard and failing).
        onHome == false -> if ((otherOn || tailscaleOn) && reachable) Act.NONE else Act.PRIMARY_ON
        // The app can't tell where it is: only when the Tiiny can't be reached.
        else -> if (reachable) Act.NONE else Act.PRIMARY_ON
    }

    /** The other one of the two. */
    fun secondary(primary: String): String = if (primary == VpnChoice.TAILSCALE) VpnChoice.WIREGUARD else VpnChoice.TAILSCALE

    fun name(which: String): String = if (which == VpnChoice.TAILSCALE) "Tailscale" else "WireGuard"

    /** How long the primary has to reach the Tiiny, from the moment its switch began. */
    const val CHANGE_AFTER_MS = 30_000L

    /** And at least this long after the switch itself ended (a tunnel just up isn't judged by one look). */
    const val SETTLE_MS = 6_000L

    /** The app opened WireGuard itself so lately that it is why the app isn't on screen. */
    const val OPENED_MS = 3 * 60_000L

    /**
     * Why the change-over isn't made though the primary didn't reach the Tiiny, or null: it is made. 5.9.5: it ended
     * without a word whenever the app wasn't on screen, and the app itself had gone off it by opening WireGuard to wake
     * it (1 and 2 Jan 2027: four times no VPN at all, away from home).
     */
    fun noChange(homeNow: Boolean?, homeBefore: Boolean?, onScreen: Boolean, openedWireGuard: Boolean): String? = when {
        homeNow == true -> "you're on your home network"
        homeNow != homeBefore -> "the network changed meanwhile"
        !onScreen && !openedWireGuard -> "the app isn't on screen"
        else -> null
    }

    fun changingSaid(primary: String): String = "${name(primary)}, the primary VPN, didn't reach the Tiiny within ${CHANGE_AFTER_MS / 1000} s: switching it off and ${name(secondary(primary))}, the secondary, on." +
        (if (secondary(primary) == VpnChoice.TAILSCALE) " Over Tailscale the NAS isn't reached." else "") + " The primary is tried again when your network changes."
}

/** WireGuard can be switched by the app: a tunnel is named, its app is there, and the app may control it. */
internal fun MainViewModel.wireGuardReady(): Boolean = _state.value.vpn.let { settings.vpnConfigured && it.wireguardInstalled && it.permitted }

/**
 * The one-tap button: switches off the VPN that is on (WireGuard's or the Tailscale app's), else switches the primary
 * one on, and pauses automatic switching for 10 minutes.
 */
fun MainViewModel.toggleVpn() {
    val v = _state.value.vpn
    if (v.switching) return // a second tap mid-switch would start a second, crossing switch
    vpnPausedUntil = System.currentTimeMillis() + 10 * 60_000
    changeJob?.cancel()
    when {
        v.tailscale -> switchTailscale(false)
        v.active -> switchVpn(false, reason = null)
        else -> primaryOn(reason = null)
    }
}

/** The primary VPN on, by itself ([reason]) or by the VPN button (null), watched for the change-over ([watchPrimary]). */
private fun MainViewModel.primaryOn(reason: String?) {
    val first = VpnChoice.first(settings.vpnPrimary, wireGuardReady(), _state.value.vpn.tailscaleReady)
    if (first == VpnChoice.TAILSCALE) switchTailscale(true, reason) else switchVpn(true, reason)
    watchPrimary(first)
}

/** "WireGuard on / off" and "Tailscale on / off" on the VPN page: that one, by name. No change-over: it is your choice. */
fun MainViewModel.switchByName(which: String, up: Boolean) {
    if (_state.value.vpn.switching) return
    changeJob?.cancel()
    vpnPausedUntil = System.currentTimeMillis() + 10 * 60_000
    if (which == VpnChoice.TAILSCALE) switchTailscale(up) else switchVpn(up, reason = null)
}

/** The Tiiny isn't reached once the switch under way has ended and [VpnAuto.CHANGE_AFTER_MS] have passed since now. */
private suspend fun MainViewModel.unreachedAfterSwitch(): Boolean {
    val began = System.currentTimeMillis()
    var ended = 0L
    while (true) {
        delay(2_000)
        if (_state.value.vpn.switching) { ended = 0L; continue }
        if (reaches()) return false
        val now = System.currentTimeMillis()
        if (ended == 0L) ended = now
        // WireGuard's own asking can take longer than the 30 s: a tunnel that has only just come up gets a few
        // seconds and two more looks before it counts as not reaching.
        if (now - began >= VpnAuto.CHANGE_AFTER_MS && now - ended >= VpnAuto.SETTLE_MS) return true
    }
}

/**
 * The change-over (5.8.140): the primary was switched on by itself or by the VPN button, and 30 seconds after that
 * began the Tiiny still isn't reached. Then the primary goes off and the secondary on. Only with both set up, away from
 * home, and with the app on screen or off it only because it opened WireGuard itself ([VpnAuto.noChange], 5.9.5). The primary isn't tried again until the network changes ([autoGaveUp]); if the
 * secondary doesn't reach the Tiiny either, nothing more is tried until then.
 */
internal fun MainViewModel.watchPrimary(primary: String) {
    changeJob?.cancel()
    val before = _state.value.vpn
    if (!(wireGuardReady() && before.tailscaleReady)) return
    val secondary = VpnAuto.secondary(primary)
    changeJob = viewModelScope.launch {
        if (!unreachedAfterSwitch()) return@launch
        updateVpnStatus()
        val v = _state.value.vpn
        VpnAuto.noChange(v.onHome, before.onHome, Background.visible, System.currentTimeMillis() - wgOpenedAt < VpnAuto.OPENED_MS)?.let { why ->
            ApiLog.add("${VpnAuto.name(primary)}, the primary VPN, didn't reach the Tiiny; ${VpnAuto.name(secondary)} isn't tried, as $why.", "VPN")
            return@launch
        }
        // Until the network changes, switching by itself rests: the primary isn't tried again.
        autoNet = v.onHome.toString()
        autoGaveUp = true
        ApiLog.add(VpnAuto.changingSaid(primary), "VPN")
        toast("${VpnAuto.name(primary)} didn't reach the Tiiny: trying ${VpnAuto.name(secondary)}" + if (secondary == VpnChoice.TAILSCALE) " (the NAS isn't reached over it)" else "")
        val why = "${VpnAuto.name(primary)} didn't reach the Tiiny"
        // Android runs one VPN at a time, and the Tailscale app isn't asked while another VPN is on: the primary goes off first.
        if (primary == VpnChoice.WIREGUARD && v.active) switchVpn(false, why)
        if (primary == VpnChoice.TAILSCALE && v.tailscale) switchTailscale(false, why)
        // A moment first: the switch just asked for marks itself as under way only once this coroutine rests.
        delay(300)
        while (_state.value.vpn.switching) delay(300)
        lastVpnSwitch = System.currentTimeMillis()
        if (secondary == VpnChoice.TAILSCALE) switchTailscale(true, why) else switchVpn(true, why)
        val failed = unreachedAfterSwitch()
        ApiLog.add(
            if (failed) "${VpnAuto.name(secondary)}, the secondary VPN, didn't reach the Tiiny either. Nothing more is switched by itself until your network changes; the VPN page's buttons switch either one."
            else "The Tiiny is reached over ${VpnAuto.name(secondary)}, the secondary VPN.",
            "VPN",
        )
        if (failed) toast("Neither VPN reached the Tiiny: see the Activity page")
    }
}

/**
 * The Tailscale app's VPN on or off (5.8.136; the two ways of asking were proved on 28 Dec 2026). [reason]: why the app
 * switches it by itself (5.8.140); null: by hand, which pauses switching by itself for 10 minutes.
 */
fun MainViewModel.switchTailscale(up: Boolean, reason: String? = null) {
    if (_state.value.vpn.switching) return
    lastVpnSwitch = System.currentTimeMillis()
    if (reason == null) vpnPausedUntil = System.currentTimeMillis() + 10 * 60_000
    viewModelScope.launch {
        _state.update { it.copy(vpn = it.vpn.copy(switching = true)) }
        val what = if (up) "on" else "off"
        log("Switching the Tailscale app's VPN $what" + (reason?.let { " because $it" } ?: "") + "…")
        val words = runCatching { withContext(Dispatchers.Default) { TailscaleApp.switch(app, up) } }.getOrElse { "it couldn't be asked (${it.javaClass.simpleName})." }
        // Switched by itself through the Tailscale app's own page: back to this app, as after WireGuard was opened.
        if (reason != null && TailscaleApp.pageOpened) Vpn.backToApp(app)
        _state.update { it.copy(vpn = it.vpn.copy(switching = false)) }
        updateVpnStatus()
        log("  Tailscale app: $words")
        val done = TailscaleApp.on(app) == up
        if (!done) toast("Tailscale didn't switch: see the Activity page") else if (reason == null) toast("Tailscale $what")
        if (!done && reason != null) {
            // As with WireGuard: not again every minute, but when the network changes or by a button.
            autoGaveUp = true
            // (Not said while a change-over is under way: [watchPrimary] says what happens next.)
            if (changeJob?.isActive != true) log("Automatic VPN switching is paused until your network changes. Tap the VPN button to switch it yourself.")
        }
        refresh()
    }
}

/**
 * Automatic VPN (only while the app is open): the primary VPN on when you're away from home (or, if the app can't
 * tell, when the Tiiny can't be reached), the one of yours that is on off again at home if you chose that. At most one
 * switch a minute (after a change of network that Android reported: 15 seconds). What is done: [VpnAuto.decide].
 */
internal fun MainViewModel.autoVpn(reachable: Boolean, changed: Boolean = false) {
    val st = settings
    val v = _state.value.vpn
    val now = System.currentTimeMillis()
    // 5.8.140: for whichever VPN is ready, not WireGuard alone. A change-over under way is left to finish.
    val wireGuard = wireGuardReady()
    if (!st.autoVpn || !(wireGuard || v.tailscaleReady) || v.switching || changeJob?.isActive == true) return
    // [changed]: Android said the network changed (5.8.41): 15 s are enough then. 14 Dec: home, then out of the door
    // 44 s later, and the VPN waited for the minute to end.
    if (now < vpnPausedUntil || now - lastVpnSwitch < (if (changed) 15_000 else 60_000)) return
    // "Find on my Wi-Fi" keeps the Wi-Fi busy: a missed answer then doesn't mean you've left home.
    if (Discover.busySince(20_000)) return
    // A new network (home, away, unknown) gives automatic switching a fresh try after it gave up.
    val net = v.onHome.toString()
    if (net != autoNet) {
        autoNet = net
        autoGaveUp = false
    }
    if (autoGaveUp) return
    val first = VpnChoice.first(st.vpnPrimary, wireGuard, v.tailscaleReady)
    when (VpnAuto.decide(v.onHome, v.active, v.known, v.tailscale, v.tailscaleReady, v.other, reachable, st.vpnOffAtHome, first)) {
        // Only a VPN known to be WireGuard's (5.8.39): one not told apart yet may be another app's, which WireGuard
        // can't switch off (three asks, WireGuard opened, "didn't switch the VPN off").
        VpnAuto.Act.WIREGUARD_OFF -> if (wireGuard) switchVpn(false, "you're on your home network")
        VpnAuto.Act.TAILSCALE_OFF -> switchTailscale(false, "you're on your home network")
        VpnAuto.Act.PRIMARY_ON -> primaryOn(if (v.onHome == false) "you're away from your home network" else "the Tiiny can't be reached directly")
        VpnAuto.Act.NONE -> Unit
    }
}

/**
 * Android tells the app when a Wi-Fi comes or goes (5.8.40, only while the app is on screen), so leaving or coming
 * home is seen within seconds. Before, the app saw it at its next routine check: once a minute with the live channel
 * open, three times slower on battery saver, and with another app's VPN on only after that check had failed (8 s
 * more). 14 Dec: nearly three minutes from switching the Wi-Fi off to the VPN coming on.
 *
 * Away with another app's VPN on, the Tiiny's address is tried for 2.5 s instead (it may be a tunnel home the app
 * doesn't know, see [autoVpn]): no connection, and the VPN is switched on. Only a change of home / away / can't tell
 * counts; a Wi-Fi that only renews its addresses does nothing. The VPN's own coming and going isn't listened to.
 */
suspend fun MainViewModel.netLoop() {
    val cm = app.getSystemService(android.net.ConnectivityManager::class.java) ?: return
    val changes = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    val cb = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) { changes.trySend(Unit) }
        override fun onLost(network: android.net.Network) { changes.trySend(Unit) }
        override fun onLinkPropertiesChanged(network: android.net.Network, lp: android.net.LinkProperties) { changes.trySend(Unit) }
    }
    val req = android.net.NetworkRequest.Builder()
        .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        .addTransportType(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        .build()
    if (runCatching { cm.registerNetworkCallback(req, cb) }.isFailure) return
    try {
        var last = settings.let { if (it.tiinyUrl.isBlank()) null else runCatching { Vpn.onHomeNetwork(app, it.tiinyUrl, it.tiinyUrlAlt) }.getOrNull() }
        for (c in changes) {
            // The Wi-Fi settles (its addresses arrive a moment after it does), and several messages count as one.
            delay(1_500)
            while (changes.tryReceive().isSuccess) Unit
            val st = settings
            if (st.tiinyUrl.isBlank()) continue
            val now = runCatching { Vpn.onHomeNetwork(app, st.tiinyUrl, st.tiinyUrlAlt) }.getOrNull()
            if (now == last) continue
            last = now
            updateVpnStatus()
            val v = _state.value.vpn
            ApiLog.add("The network changed: " + when (now) {
                true -> "on your home network now."
                false -> "away from your home network now."
                null -> "the app can't tell whether this is home."
            }, "VPN")
            if (!Background.visible) continue
            when (now) {
                true -> autoVpn(reachable = true, changed = true)
                false -> autoVpn(reachable = (v.other || v.tailscale) && !v.active && reaches(), changed = true)
                null -> Unit
            }
            if (!_state.value.vpn.switching) refreshNow()
        }
    } finally {
        runCatching { cm.unregisterNetworkCallback(cb) }
    }
}

/** The Tiiny's address takes a connection (2.5 s at most): a quick look, not the routine check with its 8 s. */
private suspend fun MainViewModel.reaches(): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val u = java.net.URL(TiinyApi.normalize(settings.tiinyUrl))
        // Over Tailscale the Tiiny's address there counts (5.8.136). [tunnelProved] stays as it is: only WireGuard leads to the home address.
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(Route.host(u.host), if (u.port > 0) u.port else u.defaultPort), 2500) }
        true
    }.getOrDefault(false)
}

internal fun MainViewModel.switchVpn(up: Boolean, reason: String?) {
    val st = settings
    if (!st.vpnConfigured) {
        toast("Enter your WireGuard tunnel's name on the VPN page first.")
        return
    }
    if (!Vpn.installed(app)) {
        toast("The WireGuard app isn't installed.")
        return
    }
    if (!Vpn.permitted(app)) {
        toast("Allow Tiiny Remote to control WireGuard first (VPN page).")
        return
    }
    if (_state.value.vpn.switching) return
    lastVpnSwitch = System.currentTimeMillis()
    viewModelScope.launch {
        _state.update { it.copy(vpn = it.vpn.copy(switching = true)) }
        val what = if (up) "on" else "off"
        log("Switching the VPN $what" + (reason?.let { " because $it" } ?: "") + "…")
        // WireGuard asleep in the background may miss the first command: send it up to three times.
        var done = false
        val before = Vpn.addresses(app)
        // Asked to come on because you seemed away: before every further ask, is this home after all? 22 Dec 2026,
        // 07:04:07: the phone had just woken, the app took it for away and asked; a second later it reached the Tiiny
        // at home, and went on asking for 41 seconds, opened WireGuard and reported a failure.
        var homeAgain = false
        fun home() = up && reason != null && runCatching { Vpn.onHomeNetwork(app, st.tiinyUrl, st.tiinyUrlAlt) }.getOrNull() == true
        for (attempt in 1..3) {
            if (attempt > 1) {
                if (home()) { homeAgain = true; break }
                log("  No reaction from WireGuard yet, asking again ($attempt/3)…")
            }
            Vpn.setTunnel(app, st.wgTunnel, up)
            done = waitForVpn(up, before, seconds = 5)
            if (done) break
        }
        if (!done && !homeAgain && home()) homeAgain = true
        if (homeAgain) {
            _state.update { it.copy(vpn = it.vpn.copy(switching = false)) }
            updateVpnStatus()
            log("You're on your home network after all: the VPN isn't needed, WireGuard is left alone.")
            refresh()
            return@launch
        }
        // WireGuard is asleep: wake it by opening it, ask once more, then come back here.
        if (!done) {
            // Seen: a just-woken WireGuard ignored the first request after opening and took the next one. So ask
            // up to three times over about 25 seconds before giving up.
            log("  Opening WireGuard to wake it up, then asking again…")
            wgOpenedAt = System.currentTimeMillis()
            Vpn.openApp(app)
            delay(2_000)
            for (again in 1..3) {
                Vpn.setTunnel(app, st.wgTunnel, up)
                done = waitForVpn(up, before, seconds = 8)
                if (done) break
                if (again < 3) log("  WireGuard is open but hasn't switched yet, asking again…")
            }
            if (reason != null) Vpn.backToApp(app)
        }
        _state.update { it.copy(vpn = it.vpn.copy(switching = false)) }
        updateVpnStatus()
        if (done) {
            // Android runs one VPN at a time: what's up now at WireGuard's request is WireGuard (and what went away was).
            // Learnt only with proof (5.8.39): what came on may be another app's VPN that reconnected just then.
            if (up) {
                val now = Vpn.addresses(app)
                if (now.isNotEmpty() && now != wgAddrs && now.none { it in wgAddrs }) {
                    if (tunnelProved()) learnWireGuard(now, "now that it came on and the Tiiny answers through it")
                    else log("  A VPN came on (${now.joinToString(", ")}), but it isn't learnt as WireGuard's: that takes the Tiiny answering through it while you're away from home.")
                }
            }
            else if (wgAddrs.isEmpty() && Vpn.addresses(app).isEmpty()) learnWireGuard(before, "now that it went off")
            log("VPN is $what.")
            if (reason == null) toast("VPN $what")
            refresh()
        } else {
            log(
                "WireGuard didn't switch the VPN $what. Check that the tunnel name \"${st.wgTunnel}\" matches the " +
                    "WireGuard app exactly and that \"Allow remote control apps\" is on in WireGuard's settings. " +
                    "If it works only sometimes, Android is putting WireGuard to sleep: in Android's settings, " +
                    "set WireGuard's battery use to \"Unrestricted\" (and allow Autostart, if your phone has it)."
            )
            // Asked to go off, and the same VPN is still there: it isn't WireGuard's (another app's VPN, DuckDuckGo's
            // App Tracking Protection, say). Remembered, so it's left alone from now on.
            val still = Vpn.addresses(app)
            // Twice, so a WireGuard that merely slept through it once isn't mistaken for another VPN.
            if (!up && wgAddrs.isEmpty() && still.isNotEmpty() && still == before && stuckOnce != still) stuckOnce = still
            else if (!up && wgAddrs.isEmpty() && still.isNotEmpty() && still == before) {
                otherAddrs = otherAddrs + still
                vpnPrefs.edit().putStringSet("other_addresses", otherAddrs).apply()
                log("The VPN that's on (${still.joinToString(", ")}) didn't go off with WireGuard: it's probably another app's VPN, so it's left alone from now on.")
                updateVpnStatus()
            }
            if (reason != null) {
                // Don't keep trying every minute: wait until the network changes, or a tap on the VPN button.
                autoGaveUp = true
                // (Not said while a change-over is under way: [watchPrimary] says what happens next.)
                if (changeJob?.isActive != true) log("Automatic VPN switching is paused until your network changes. Tap the VPN button to switch it yourself.")
            }
            toast("VPN didn't switch: see the Activity page")
        }
    }
}

/**
 * Waits for WireGuard to come up or go down. With its address known, that's what's checked; until then, a change
 * of the VPN's addresses from [before] counts (so another app's VPN already on isn't taken for WireGuard coming up).
 */
internal suspend fun MainViewModel.waitForVpn(up: Boolean, before: Set<String>, seconds: Int): Boolean {
    for (i in 0 until seconds * 2) {
        delay(500)
        val now = Vpn.addresses(app)
        val ok = if (wgAddrs.isNotEmpty()) Vpn.wireGuardOn(app, wgAddrs, otherAddrs) == up ||
            // A new WireGuard profile has a new address (5.8.37): asked to come on, and a VPN appeared that wasn't
            // there before and isn't one known as another app's. That is WireGuard; its address is learnt anew
            // right after. (It counted as "didn't switch" until Forget the learnt address was tapped.)
            // 5.8.39: only with proof that it leads home (see [tunnelProved]); asked at most a few times a wait.
            (up && now.isNotEmpty() && now != before && now.none { it in wgAddrs } && i % 4 == 3 && tunnelProved())
        else if (up) now.isNotEmpty() && now != before else now.isEmpty() || now != before
        if (ok) return true
    }
    return false
}

fun MainViewModel.openWireGuard() {
    Vpn.openApp(app)
}

fun MainViewModel.permissionResult(granted: Boolean) {
    updateVpnStatus()
    toast(if (granted) "Tiiny Remote may now switch WireGuard tunnels" else "Permission not given: VPN control stays off")
}

// ---------- Model Store, downloads, updates, deleting ----------
