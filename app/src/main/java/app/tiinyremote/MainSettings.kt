package app.tiinyremote

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Settings as the view model keeps them: saving, names of models, what the NAS is told.

internal fun MainViewModel.withAliases(list: List<ModelInfo>): List<ModelInfo> = list.map { m ->
    val full = m.fullName.ifBlank { m.name }
    aliasPrefs.getString(m.id, null)?.takeIf { it.isNotBlank() }?.let { m.copy(name = it, fullName = full) } ?: m.copy(fullName = full)
}

/** Gives a model a shorter name in this app; blank goes back to the Tiiny's name. */
fun MainViewModel.renameModel(id: String, name: String) {
    aliasPrefs.edit().apply { if (name.isBlank()) remove(id) else putString(id, name.trim().take(60)) }.apply()
    _state.update { st ->
        st.copy(models = withAliases(st.models.map { it.copy(name = it.fullName.ifBlank { it.name }) }))
    }
}

/** Display settings apply at once, without re-checking the Tiiny. */
fun MainViewModel.setDisplay(s: AppSettings) {
    val old = settings
    store.save(s)
    _state.update { it.copy(settings = s) }
    // The night shift's hours and load ahead are the NAS agent's to act on: it gets them at once.
    if (s.nightShift != old.nightShift || s.nightFrom != old.nightFrom || s.nightTo != old.nightTo || s.loadAhead != old.loadAhead ||
        // What a NAS job unloads last: the helper while on, the decision model kept ready.
        s.helperOn != old.helperOn || s.helperModel != old.helperModel || s.keepDecide != old.keepDecide || s.decisionModel != old.decisionModel
    ) pushToNas()
}

/** Sends the NAS agent the current setup (when it's set up); a failure is only logged. */
fun MainViewModel.pushToNas() {
    if (!AutoStore(app).connectors().nasReady) return
    viewModelScope.launch(Dispatchers.IO) {
        try {
            NasAgent.push(app)
        } catch (e: Exception) {
            ApiLog.add("Couldn't update the NAS agent: ${e.message}", "Automate")
        }
    }
}

/** Settings → "Stay connected in the background": saved, and the notification shown or removed at once. */
fun MainViewModel.setStayConnected(on: Boolean) {
    setDisplay(settings.copy(stayConnected = on))
    connectedNote()
    StayConnected.schedule(app)
}

fun MainViewModel.saveSettings(s: AppSettings, said: String? = "Saved") {
    store.save(s)
    // The NAS agent works with the Tiiny's address and key: it gets the new ones (when it's set up).
    if (AutoStore(app).connectors().nasReady) viewModelScope.launch(Dispatchers.IO) {
        try {
            NasAgent.push(app)
        } catch (e: Exception) {
            ApiLog.add("Couldn't update the NAS agent: ${e.message}", "Automate")
        }
    }
    // Only a new address or key makes the Tiiny's state unknown again; other settings keep "Online" as it is.
    val old = _state.value.settings
    // Another tunnel has another address: the learnt one would make the new tunnel "another VPN".
    if (s.wgTunnel.trim() != old.wgTunnel.trim()) forgetWireGuard("the tunnel name changed")
    val reconnect = s.tiinyUrl != old.tiinyUrl || s.apiKey != old.apiKey
    // A new address is another place until shown otherwise. The Tiiny's two addresses changing places isn't one.
    val exchanged = old.tiinyUrlAlt.isNotBlank() && TiinyApi.normalize(s.tiinyUrl) == TiinyApi.normalize(old.tiinyUrlAlt)
    if (TiinyApi.normalize(s.tiinyUrl) != TiinyApi.normalize(old.tiinyUrl) && !exchanged) Vpn.forgetHome(getApplication())
    _state.update { if (reconnect) it.copy(settings = s, device = DeviceState.CHECKING, deviceMessage = "") else it.copy(settings = s) }
    lastAutoUnlock = 0L
    autoUnlockFails = 0
    vpnPausedUntil = 0L
    said?.let { toast(it) }
    refreshNow()
}

fun MainViewModel.forgetTiinyLogin() {
    store.setAuthKey(null)
    toast("Saved Tiiny login key forgotten. The next unlock logs in with the password again.")
}

fun MainViewModel.forgetHostKey() {
    store.clearHostKeys()
    toast("Saved NAS key forgotten. The next connection saves the new one.")
}
