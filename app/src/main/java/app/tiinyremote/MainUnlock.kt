package app.tiinyremote
import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


// MainViewModel: unlocking the Tiiny (directly, or through the NAS over SSH).

internal fun MainViewModel.canUnlock(st: AppSettings) = st.directConfigured || st.nasConfigured

/**
 * Unlocks the Tiiny after a restart: directly with its password when one is saved (the way "tiiny login" does it),
 * otherwise, or if that fails, through the NAS over SSH. Then waits until the Tiiny answers again.
 */
fun MainViewModel.unlock(automatic: Boolean = false) {
    if (_state.value.unlocking) {
        // A tap by hand while the automatic one is still proving home: the tap wins (5.8.22: it was dropped silently).
        if (automatic || !unlockAuto) return
        unlockJob?.cancel()
    }
    val st = settings
    if (!canUnlock(st)) {
        toast("Enter the Tiiny's password (or the NAS login) in Settings first.")
        return
    }
    // Marked at once (5.8.22): a tap while the automatic one proves home can't start a second unlock beside it.
    _state.update { it.copy(unlocking = true) }
    unlockAuto = automatic
    val previous = unlockJob
    unlockJob = viewModelScope.launch {
        // A cancelled automatic one ends first; its finally cleared "Unlocking…", so it's set again.
        if (previous?.isActive == true) { previous.join(); _state.update { it.copy(unlocking = true) } }
        try {
            unlockSteps(st, automatic)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            log("Unlock stopped: ${e.message}")
        } finally {
            // Never leave the app stuck in "Unlocking…".
            _state.update { it.copy(unlocking = false) }
        }
    }
}

/**
 * Is this the home network, proved (5.8.22)? With the NAS agent's certificate pinned, the agent must complete the
 * encrypted handshake with exactly that certificate (a stranger's device on a hotel Wi-Fi with the same addresses
 * can't; the handshake fails before the agent's token is sent). A refused token or an error answer still proves it:
 * the handshake was done. Null: nothing to prove it with (no agent pinned).
 */
internal suspend fun MainViewModel.homeProved(): Boolean? {
    val c = withContext(Dispatchers.IO) { AutoStore(getApplication<Application>()).connectors() }
    if (!c.nasReady || NasAgent.pinOf(c) == null) return null
    return withContext(Dispatchers.IO) {
        runCatching { NasAgent.status(c); true }.getOrElse { e ->
            val m = e.message.orEmpty()
            // Only an answer over the pinned link proves it (a refused token, the agent's own error answer). Anything
            // else (not reached, another certificate, no token set, a bad address) doesn't (5.8.22: only two cases
            // were ruled out, so other failures counted as proof).
            m.startsWith("The NAS agent refused the token") || m.startsWith("The NAS agent: ") ||
                (m.startsWith("The NAS agent answered HTTP ") && "426" !in m)
        }
    }
}

internal suspend fun MainViewModel.unlockSteps(st: AppSettings, automatic: Boolean) {
    // One rule for every automatic unlock (the background one, the nightly test, Stay connected), 5.8.22: on the home
    // network or through WireGuard, and, with the NAS agent pinned, home proved by it (through the tunnel too: another
    // VPN at WireGuard's address can't show the NAS's certificate either). Said once per hold.
    var proved = false
    if (automatic) {
        val held = when {
            // 5.8.151: over Tailscale the saved login key may go by itself (the address is the Tiiny's own in the
            // Tailscale network, which no other network can answer for); the password doesn't (passwordAllowed below).
            // The NAS agent isn't in that network, so home can't be proved there and isn't asked for.
            Route.on && !unlockPlace().first -> null
            !unlockPlace().first -> "not on the home network, not through WireGuard and not over Tailscale"
            else -> when (homeProved()) {
                false -> "the NAS agent wasn't reached over its pinned encrypted link, so this may not be your home network (or the NAS is off)"
                true -> { proved = true; null }
                // No NAS agent to prove it: through WireGuard, or on a network remembered as home (5.8.28: the address
                // range alone counted, and a hotel's Wi-Fi can have the same one; the saved login key went there).
                null -> if (unlockTunnel() || withContext(Dispatchers.IO) { Vpn.homeKnown(getApplication(), st.tiinyUrl, st.tiinyUrlAlt) }) null
                    else "this network has the Tiiny's address range but isn't remembered as home (a new router, or another Wi-Fi with the same addresses)"
            }
        }
        if (held != null) {
            ApiLog.once("unlock-held", "Unlocking automatically: held, $held. It tries again; unlock by hand if this is your Tiiny.", "Unlock")
            return
        }
        ApiLog.cleared("unlock-held")
    }
    _state.update { it.copy(unlocking = true) }
    if (automatic) log("Tiiny is locked: unlocking automatically…")
    var ok = false

    if (st.directConfigured) {
        log("Unlocking directly with the Tiiny's password…")
        val r = withContext(Dispatchers.IO) {
            // Automatic: the password itself goes only where home is proved, or through WireGuard (5.8.22); the saved key
            // goes as before. By hand it's your call.
            runCatching {
                DirectUnlock(st.tiinyUrl, store, st.tiinyPassword, passwordAllowed = !automatic || proved || unlockTunnel()).let { u ->
                    if (u.overTailscale) log("  Over Tailscale, at the Tiiny's Tailscale address" + (if (automatic) " (by itself: the saved login key only, not the password)" else "") + ".")
                    u.unlock { line -> log("  $line") }
                }
            }
        }
        r.onSuccess { ok = true }
        r.onFailure { e ->
            log("Direct unlock failed: ${e.message}")
            if (st.nasConfigured) log("Trying through the NAS instead…")
        }
    }

    if (!ok && st.nasConfigured) {
        log("Connecting to the NAS…")
        val res = withContext(Dispatchers.IO) { SshRunner.run(st, store, st.unlockCommand) }
        if (res.output.isNotBlank()) res.output.lines().filter { it.isNotBlank() }.forEach { log("  $it") }
        when {
            res.output.contains("Password:", ignoreCase = true) && res.error != null ->
                log(
                    "Unlock through the NAS failed: \"tiiny login\" asked for the Tiiny's password, which it " +
                        "can't be given over this connection. Enter the Tiiny's password in Settings to unlock directly."
                )
            res.error != null -> log("Unlock through the NAS failed: ${res.error}")
            else -> ok = true
        }
    }

    if (!ok) {
        _state.update { it.copy(unlocking = false) }
        if (automatic) {
            autoUnlockFails++
            if (autoUnlockFails == 3) log("Automatic unlocking keeps failing: it now tries less often (up to every 15 min). Check the password in Settings.")
        } else if (Background.visible) toast("Unlock failed: see the Activity page")
        return
    }
    log("Login done. Waiting for the Tiiny's services (usually up to 2 minutes)…")
    val deadline = System.currentTimeMillis() + 4 * 60_000
    var back = false
    while (System.currentTimeMillis() < deadline) {
        delay(5_000)
        refresh()
        if (_state.value.device == DeviceState.ONLINE) {
            back = true
            break
        }
        if (_state.value.device == DeviceState.RESTART_DUE) break // unlocked; only the restart brings its services back (5.9.7)
    }
    val now = _state.value.device
    if (now.awake) {
        autoUnlockFails = 0
        log("The Tiiny is unlocked. ${_state.value.deviceMessage}")
        _state.update { it.copy(unlocking = false) }
        if (Background.visible) toast(deviceTitle(now))
        return
    }
    if (back) autoUnlockFails = 0 else if (automatic) autoUnlockFails++
    // Unlocked by hand, or with the NAS agent's proof: this network counts as home from now on.
    if (back && (!automatic || proved)) withContext(Dispatchers.IO) { runCatching { Vpn.rememberHome(getApplication(), st.tiinyUrl, st.tiinyUrlAlt) } }
    log(if (back) "Tiiny is unlocked. Load a model to start chatting." else "The Tiiny still doesn't answer after 4 minutes. Try again, or open TiinyOS on a computer.")
    _state.update { it.copy(unlocking = false) }
    if (Background.visible) toast(if (back) "Tiiny unlocked" else "Tiiny still locked")
}

/** Logs in to the NAS and checks that the Tiiny CLI is there, without unlocking anything. */
fun MainViewModel.testNas() {
    val st = settings
    if (!st.nasConfigured) {
        toast("Enter the NAS address, username and password first.")
        return
    }
    viewModelScope.launch {
        log("Testing the NAS login…")
        val cmd = ". ~/.profile >/dev/null 2>&1; export PATH=\"\$HOME/.local/bin:\$PATH\"; " +
            "echo SSH login OK; command -v tiiny >/dev/null && echo Tiiny CLI found || echo Tiiny CLI NOT found"
        val res = withContext(Dispatchers.IO) { SshRunner.run(st, store, cmd, timeoutSec = 30) }
        if (res.output.isNotBlank()) res.output.lines().filter { it.isNotBlank() }.forEach { log("  $it") }
        res.error?.let { log("Test failed: $it") }
        toast(
            when {
                res.error != null -> "NAS test failed: see the Activity page"
                res.output.contains("NOT found") -> "SSH works, but the Tiiny CLI wasn't found"
                else -> "NAS login works and the Tiiny CLI is there"
            }
        )
    }
}

/** Log → "Tiiny's request statistics": what the Tiiny itself counted, as one log entry. */
fun MainViewModel.logTiinyStats() {
    viewModelScope.launch {
        try {
            val (text, failures) = withContext(Dispatchers.IO) { TiinyInfo.requestStats(settings) }
            ApiLog.add(text, "Device", isProblem = failures)
        } catch (e: Exception) {
            ApiLog.add("Couldn't read the Tiiny's request statistics: ${e.message}", "Device")
        }
    }
}

fun MainViewModel.clearLog() {
    ApiLog.clear()
}

/** Unlock and VPN steps go into the app's one log, under VPN or Unlock. */
internal fun MainViewModel.log(line: String) {
    ApiLog.add(line.trim(), if (vpnWords.containsMatchIn(line)) "VPN" else "Unlock")
}

// ---------- WireGuard VPN ----------
