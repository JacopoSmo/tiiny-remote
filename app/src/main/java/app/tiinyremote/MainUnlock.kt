package app.tiinyremote
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


// MainViewModel: unlocking the Tiiny (directly, or through the NAS over SSH).

internal fun MainViewModel.canUnlock(st: AppSettings) = st.directConfigured || st.nasConfigured

/**
 * Unlocks the Tiiny after a restart: directly with its password when one is saved (the way "tiiny login" does it),
 * otherwise, or if that fails, through the NAS over SSH. Then waits until the Tiiny answers again.
 */
fun MainViewModel.unlock(automatic: Boolean = false) {
    if (_state.value.unlocking) return
    val st = settings
    if (!canUnlock(st)) {
        toast("Enter the Tiiny's password (or the NAS login) in Settings first.")
        return
    }
    viewModelScope.launch {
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

/** "Held: not proved to be home" said once, until it's proved again (the automatic unlock retries every 30 s). */
@Volatile private var homeUnprovedSaid = false

internal suspend fun MainViewModel.unlockSteps(st: AppSettings, automatic: Boolean) {
    // Not on the home network or through WireGuard: nothing goes out unattended (one rule for every caller, 5.8.22).
    if (automatic && !unlockPlace().first) {
        log("Unlocking automatically: held, not on the home network and not through WireGuard. Unlock by hand if this is your Tiiny.")
        return
    }
    // The home network proved (5.8.22): the same address range alone could be a hotel's Wi-Fi. With the NAS agent's
    // certificate pinned, it must answer with exactly that certificate before the login key goes out (a stranger's
    // device can't; the handshake fails before the agent's token is sent). Through WireGuard nothing more is needed.
    if (automatic && !unlockTunnel()) {
        val c = AutoStore(getApplication<Application>()).connectors()
        if (c.nasReady && NasAgent.pinOf(c) != null) {
            val proved = withContext(Dispatchers.IO) { runCatching { NasAgent.status(c) }.isSuccess }
            if (!proved) {
                if (!homeUnprovedSaid) log("Unlocking automatically: held: the NAS agent didn't answer with its certificate, so this may not be your home network. It tries again; or switch WireGuard on.")
                homeUnprovedSaid = true
                return
            }
            homeUnprovedSaid = false
        }
    }
    _state.update { it.copy(unlocking = true) }
    if (automatic) log("Tiiny is locked: unlocking automatically…")
    var ok = false

    if (st.directConfigured) {
        log("Unlocking directly with the Tiiny's password…")
        val r = withContext(Dispatchers.IO) {
            // Unattended, the password itself goes only through WireGuard (5.8.22); the saved key goes as before.
            runCatching { DirectUnlock(st.tiinyUrl, store, st.tiinyPassword, passwordAllowed = !automatic || Background.visible || unlockTunnel()).unlock { line -> log("  $line") } }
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
        } else toast("Unlock failed: see the Activity tab")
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
    }
    if (back) autoUnlockFails = 0 else if (automatic) autoUnlockFails++
    log(if (back) "Tiiny is unlocked. Load a model to start chatting." else "The Tiiny still doesn't answer after 4 minutes. Try again, or open TiinyOS on a computer.")
    _state.update { it.copy(unlocking = false) }
    toast(if (back) "Tiiny unlocked" else "Tiiny still locked")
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
                res.error != null -> "NAS test failed: see the Activity tab"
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
