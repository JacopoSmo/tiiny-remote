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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    internal val store = Store(app)
    internal val _state = MutableStateFlow(UiState(store.load(), unavailable = store.unavailable()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    internal var lastAutoUnlock = 0L
    /** Automatic unlocks that failed in a row: each one doubles the wait (up to 15 min), so a wrong password doesn't retry forever. */
    internal var autoUnlockFails = 0
    internal var lastVpnSwitch = 0L
    /** After you switch the VPN yourself, automatic switching pauses for 10 minutes. */
    internal var vpnPausedUntil = 0L
    internal val app get() = getApplication<Application>()

    internal val settings get() = _state.value.settings

    /** The chat models loaded when the helper was unloaded by hand (auto-load waits until they change); null: none. */
    internal var helperPausedFor: Set<String>?
        get() = HelperPause.pausedFor
        set(v) { HelperPause.pausedFor = v }

    /** The chat model the helper didn't fit beside, said once. */
    @Volatile internal var helperNoRoomFor: String? = null

    /** The chat models the helper was last loaded beside by itself: tried once for them. */
    @Volatile internal var helperTriedFor: Set<String>? = null
    internal fun api() = TiinyApi(settings.tiinyUrl, settings.apiKey)

    // ---------- live device stats (NPU, CPU/RAM, storage, and power/temperature from the :9109 dashboard) ----------

    internal val _stats = MutableStateFlow<DeviceStats?>(null) // internal: the layout check shows sample figures
    val stats: StateFlow<DeviceStats?> = _stats.asStateFlow()

    @Volatile
    private var statsOpen = false

    /** The stats panel is open: read every 3 s instead of every 5 s. */
    fun statsPanel(open: Boolean) {
        statsOpen = open
        if (open) viewModelScope.launch { readStats() }
    }

    private suspend fun readStats() {
        val s = _state.value
        if (s.device != DeviceState.ONLINE || !s.settings.tiinyConfigured) {
            _stats.value = null // no old numbers while the Tiiny is away
            return
        }
        _stats.value = withContext(Dispatchers.IO) {
            val st = Stats.read(s.settings)
            // The Tiiny itself doesn't hand out its temperatures; the NAS agent (2.1+) reads them, once set up.
            val t = if (st.temps.isEmpty()) NasTempsCache.get(busy = (st.npuUtil ?: 0.0) >= 10) { AutoStore(app).connectors() } else null
            if (t != null && t.state == "ready" && t.temps.isNotEmpty())
                st.copy(temps = t.temps, npuTempC = st.npuTempC ?: t.temps.first().second)
            else st
        }
        HeatAlert.check(app, _stats.value?.npuTempC)
        // 🔔 The NPU's load above or below its mark (5.8.67): read here, so only while the app is open.
        if (Background.visible) Alerts.check(app, _stats.value?.npuUtil)
    }

    /** Runs while the app is on screen, beside pollLoop. */
    suspend fun statsLoop() {
        var last = 0L
        val loopStart = System.currentTimeMillis()
        // A change in the NPU's fault on the live feed is read at once, not at the next round.
        val kick = java.util.concurrent.atomic.AtomicBoolean(false)
        NpuFeed.onChange = { kick.set(true) }
        // A model loaded, unloaded or loading on the live models channel: the Tiiny is checked at once (at most every
        // 2 s, however many messages come: a chatty or hostile device can't start checks without end).
        val modelsKick = java.util.concurrent.atomic.AtomicBoolean(false)
        var modelsCheckedAt = 0L
        NpuFeed.models.onChange = { modelsKick.set(true) }
        try {
            while (true) {
                val s = _state.value
                if (s.device == DeviceState.LOCKED || s.device.awake) OsSeen.askAgain()
                if (s.device == DeviceState.ONLINE && s.settings.tiinyConfigured) {
                    if (OsSeen.due()) withContext(Dispatchers.IO) { runCatching { OsSeen.ask(DeviceClient(s.settings.tiinyUrl, s.settings.apiKey)) } }
                    val base = TiinyApi.normalize(s.settings.tiinyUrl)
                    NpuFeed.keep(base, s.settings.apiKey)
                    // The WebSocket look waits half a minute (5.8.21): the start needs only the models and the status.
                    if (System.currentTimeMillis() - loopStart > 30_000) WsProbe.once(app, base, s.settings.apiKey)
                    // The Tiiny's own model log (5.8.73): twice a day at most, the loads that failed or were pushed out.
                    if (System.currentTimeMillis() - loopStart > 60_000) ModelLogs.review(app, base, s.settings.apiKey)
                }
                if (modelsKick.get() && System.currentTimeMillis() - modelsCheckedAt >= 2_000) {
                    modelsKick.set(false)
                    modelsCheckedAt = System.currentTimeMillis()
                    // A slow Tiiny doesn't hold up the live channels; and kicks don't pile up behind a check under way.
                    // The helper is looked at right then too (5.8.29), not at the next routine check up to a minute later.
                    if (!refreshing.isLocked) viewModelScope.launch { refresh(); autoHelper() }
                }
                // The live numbers: every 3 s with the details open, 5 s otherwise, 15 s on battery saver.
                val every = if (statsOpen) 3_000L else if (Pace.saver(app)) 15_000L else 5_000L
                if (kick.getAndSet(false) || System.currentTimeMillis() - last >= every) {
                    readStats()
                    last = System.currentTimeMillis()
                }
                delay(1_000)
            }
        } finally {
            NpuFeed.onChange = null
            NpuFeed.models.onChange = null
            NpuFeed.stop()
        }
    }

    /** Runs while the app is on screen (see MainActivity): checks the Tiiny every 15 s, every 5 s while something changes. */
    suspend fun pollLoop() {
        while (true) {
            refresh()
            Tools.KeepLoaded.ids = keepIds()
            autoHelper()
            val s = _state.value
            val fast = s.device == DeviceState.LOCKED || s.device == DeviceState.UPDATING || s.device == DeviceState.STARTING || s.unlocking || s.working.isNotEmpty() || s.vpn.switching ||
                s.models.any { it.status == "loading" }
            // With the live models channel open, a change is checked the moment it happens (refreshNow): once a minute is enough.
            val live = s.settings.tiinyConfigured && NpuFeed.models.live(TiinyApi.normalize(s.settings.tiinyUrl))
            // Not reached for 2 minutes: every 30 s (the VPN or the Tiiny may take a while); battery saver: 3 times slower.
            val away = s.device == DeviceState.UNREACHABLE && System.currentTimeMillis() - lastSeen() > 120_000
            // Away longer (switched off, say): every 2 minutes after 10 minutes (5.8.21), no wasted battery or log lines.
            val longAway = away && System.currentTimeMillis() - lastSeen() > 10 * 60_000
            val base = if (live) 60_000L else if (longAway) 120_000L else if (away) 30_000L else 15_000L
            delay(if (fast) 5_000L else if (Pace.saver(app)) base * 3 else base)
        }
    }

    fun refreshNow() {
        if (!refreshing.isLocked) viewModelScope.launch { refresh() }
    }

    /** When the Tiiny last answered the routine check. */
    @Volatile private var lastOnline = 0L
    /** Since when the Tiiny has been "Starting" (unlocked, its services not up); 0: it isn't. */
    @Volatile private var startingSince = 0L
    /** Since when the Tiiny wasn't reached when it never was (polling slows down then too, 5.8.22). */
    private val since = System.currentTimeMillis()
    private fun lastSeen() = if (lastOnline > 0) lastOnline else since

    /** One check at a time (5.8.22): a slow one ending after a newer one can't turn ONLINE back to UNREACHABLE. */
    private val refreshing = kotlinx.coroutines.sync.Mutex()

    internal suspend fun refresh() = refreshing.withLock { refreshOnce() }

    private suspend fun refreshOnce() {
        updateVpnStatus()
        val st = settings
        if (!st.tiinyConfigured) {
            _state.update {
                it.copy(
                    device = DeviceState.NOT_CONFIGURED,
                    deviceMessage = "Enter the Tiiny's address and API key in Settings.",
                )
            }
            return
        }
        try {
            val cat = withContext(Dispatchers.IO) { api().catalog() }
            // A model that is running after all (loaded from TiinyOS, say) is no longer marked unavailable.
            val nowRunning = cat.models.filter { it.running }.map { it.id }.toSet()
            if (_state.value.unavailable.any { it in nowRunning }) setUnavailable(_state.value.unavailable - nowRunning)
            logOccupants(cat.models)
            noteLoads(cat.models)
            keepReady(cat.models)
            // The status widget and the VPN tile: what the app sees now.
            StatusWidget.push(app, true, cat.models.filter { it.running && it.isChat }.joinToString(", ") { it.name },
                Math.round(RealShare.taken(cat.models)).toInt(), loaded = cat.models.count { it.running })
            lastOnline = System.currentTimeMillis()
            startingSince = 0L
            _state.update {
                it.copy(
                    device = DeviceState.ONLINE,
                    deviceMessage = "",
                    models = withAliases(cat.models),
                )
            }
            // Away from home, the VPN that reaches the Tiiny is WireGuard: learn its address if it isn't known yet.
            // WireGuard's address is learnt only when the app switches it on or off itself (5.8.22): another VPN that
            // happened to reach the Tiiny's address was taken for it before, and a tunnel counts for unlocking.
            // Home is learnt here (5.8.28): the Tiiny answered with your key accepted and listed its models, with the
            // app on screen. Unlocking by itself later needs this, the NAS agent's proof, or WireGuard.
            if (Background.visible && cat.models.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { Vpn.rememberHome(app, st.tiinyUrl, st.tiinyUrlAlt) } }
            if (Background.visible) autoVpn(reachable = true) // switching opens WireGuard: only with the app on screen
            connectedNote()
            backToPreferred(st)
        } catch (e: TiinyException) {
            // Busy (connected, slow to answer, during a NAS test say): still online for up to 2 minutes, the models as
            // they were; not a reason to switch the VPN.
            if (e.busy && _state.value.device == DeviceState.ONLINE && System.currentTimeMillis() - lastOnline < 120_000) return
            // Locked or refusing the key is still the Tiiny answering: counted as seen (polling stays brisk).
            if (e.kind != TiinyException.Kind.UNREACHABLE) lastOnline = System.currentTimeMillis()
            // A 502 means locked, or unlocked with its services away for a TiinyOS update: the update service tells (5.9.7).
            val found = if (e.kind != TiinyException.Kind.LOCKED) null
                else withContext(Dispatchers.IO) { runCatching { OsUpdateSteps.behind502(DeviceClient(st.tiinyUrl, st.apiKey)) }.getOrNull() }
            // "Starting" for longer than it takes: taken for locked after all, so unlocking is tried (5.9.7). That a locked
            // Tiiny's update service gives no answer rests on one day's journal (2 Jan 2027).
            val now = System.currentTimeMillis()
            if (found?.first != DeviceState.STARTING) startingSince = 0L else if (startingSince == 0L) startingSince = now
            val behind = found.takeUnless { OsUpdateSteps.startingTooLong(startingSince, now) }
            if (found != null && behind == null && _state.value.device != DeviceState.LOCKED)
                ApiLog.add("The Tiiny's services have been starting for over ${OsUpdateSteps.STARTING_MOST_MS / 60_000} minutes: taken for locked, so unlocking is tried", "Device", isProblem = true)
            val ds = behind?.first ?: when (e.kind) {
                TiinyException.Kind.LOCKED -> DeviceState.LOCKED
                TiinyException.Kind.UNAUTHORIZED -> DeviceState.UNAUTHORIZED
                TiinyException.Kind.UNREACHABLE -> DeviceState.UNREACHABLE
                TiinyException.Kind.NOT_FOUND, TiinyException.Kind.HTTP -> DeviceState.ERROR
            }
            if (ds == DeviceState.UNREACHABLE && otherAddress(st)) return
            if (ds.awake && ds != _state.value.device) ApiLog.add("The Tiiny answers 502 but isn't locked (its update service answers): " + deviceTitle(ds), "Device")
            _state.update { it.copy(device = ds, deviceMessage = behind?.second ?: e.message ?: "") }
            StatusWidget.push(app, false, "", 0, when (ds) {
                DeviceState.LOCKED -> "locked"
                DeviceState.UPDATING -> "being updated"
                DeviceState.RESTART_DUE -> "waits for a restart"
                DeviceState.STARTING -> "starting"
                DeviceState.UNAUTHORIZED -> "refused the key"
                DeviceState.UNREACHABLE -> "not reached"
                else -> "answered with an error"
            })
            if (Background.visible) autoVpn(reachable = ds != DeviceState.UNREACHABLE)
            if (ds == DeviceState.LOCKED) maybeAutoUnlock()
            // Found here too, after the app was closed or when the install was asked from a computer.
            if (ds == DeviceState.UPDATING) OsUpdateSteps.watch(app, DeviceClient(st.tiinyUrl, st.apiKey))
            connectedNote()
        }
    }

    internal var otherTried = 0L
    private var preferTried = 0L

    private fun hostOf(url: String): String? = runCatching { java.net.URL(TiinyApi.normalize(url)).host }.getOrNull()

    /** The Tiiny is at [url]: it lists its models, or says "locked" (5.8.31: locked after a power cut is there too). */
    private suspend fun answers(url: String, key: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { TiinyApi(url, key).catalog() }.let { it.isSuccess || (it.exceptionOrNull() as? TiinyException)?.kind == TiinyException.Kind.LOCKED }
    }

    /**
     * The Tiiny didn't answer at its address (5.8.30): if a second one is set and the Tiiny answers there with the same
     * API key, the two change places and everything goes on at the one that works. Then (5.8.44), while a VPN is on and
     * this Wi-Fi holds one of the two addresses, the same over the Wi-Fi itself, past the VPN ([Direct]). Asked at most
     * every 2 minutes (away from home without the VPN nothing answers, and each try waits its 8 seconds); at once
     * again when the VPN or the network changes ([updateVpnStatus]). Unlocking keeps its own rule. True: go on.
     */
    private suspend fun otherAddress(st: AppSettings): Boolean {
        val alt = st.tiinyUrlAlt.trim().takeIf { it.isNotEmpty() && TiinyApi.normalize(it) != TiinyApi.normalize(st.tiinyUrl) }
        // Over the Wi-Fi itself and no answer any more: the usual way is tried again from the next check on.
        hostOf(st.tiinyUrl)?.let { h ->
            if (Direct.uses(h)) {
                Direct.set(h, false)
                ApiLog.add("The Tiiny stopped answering over this Wi-Fi past the VPN: asking the usual way again", "Device")
            }
        }
        val now = System.currentTimeMillis()
        if (now - otherTried < 120_000) return false
        otherTried = now
        if (alt != null && answers(alt, st.apiKey)) {
            if (settings.tiinyUrl != st.tiinyUrl) return false
            ApiLog.add("The Tiiny didn't answer at ${TiinyApi.normalize(st.tiinyUrl)}; it answers at ${TiinyApi.normalize(alt)}, its second address: using that one now (the two changed places in Settings → Tiiny)", "Device")
            saveSettings(settings.copy(tiinyUrl = alt, tiinyUrlAlt = st.tiinyUrl), said = "The Tiiny answers at its second address: using that one")
            return true
        }
        for (u in listOfNotNull(st.tiinyUrl, alt)) {
            val host = hostOf(u) ?: continue
            if (Direct.uses(host) || withContext(Dispatchers.IO) { runCatching { Direct.network(host) }.getOrNull() } == null) continue
            Direct.set(host, true)
            if (answers(u, st.apiKey) && settings.tiinyUrl == st.tiinyUrl) {
                ApiLog.add("The Tiiny didn't answer through the VPN; it answers at ${TiinyApi.normalize(u)} over this Wi-Fi itself: using that now, past the VPN, for as long as the VPN is on here", "Device")
                if (u != st.tiinyUrl) saveSettings(settings.copy(tiinyUrl = u, tiinyUrlAlt = st.tiinyUrl), said = "The Tiiny answers over this Wi-Fi, past the VPN")
                return true
            }
            Direct.set(host, false)
        }
        return false
    }

    /**
     * Back to the preferred address (5.8.44): the app is at the other one and nothing is being made. Asked every
     * 5 minutes; when the preferred one answers, the two change places again.
     */
    private suspend fun backToPreferred(st: AppSettings) {
        val want = st.tiinyPrefer.trim()
        if (want.isEmpty() || st.tiinyUrlAlt.isBlank()) return
        if (TiinyApi.normalize(want) != TiinyApi.normalize(st.tiinyUrlAlt) || _state.value.working.isNotEmpty()) return
        val now = System.currentTimeMillis()
        if (now - preferTried < 300_000) return
        preferTried = now
        if (!answers(st.tiinyUrlAlt, st.apiKey) || settings.tiinyUrl != st.tiinyUrl) return
        ApiLog.add("The Tiiny answers again at ${TiinyApi.normalize(st.tiinyUrlAlt)}, the address you prefer: back to that one (the two changed places in Settings → Tiiny)", "Device")
        saveSettings(settings.copy(tiinyUrl = st.tiinyUrlAlt, tiinyUrlAlt = st.tiinyUrl), said = "Back at the Tiiny's preferred address")
    }

    internal var readyTried = 0L
    /** The model Always ready last asked to load: once it's running, the next one follows at once (5.8.22). */
    internal var readyLastId: String? = null
    /** After Unload all: Always ready leaves the NPU alone until you load a model, or 10 minutes at most (5.8.22). */
    @Volatile internal var readyPausedUntil = 0L
    /**
     * Loads Always ready started that never finished (the model showed "loading", then was gone: 9 Dec, d3-lite was
     * started every 3 minutes for half an hour with the NPU memory nearly full). After 2 in a row it waits 30 minutes,
     * or until something is unloaded.
     */
    internal val readyFails = HashMap<String, Int>()
    internal val readyFailAt = HashMap<String, Long>()
    /** How often a model went through two failed loads in a row: after the second such round it waits until something changes. */
    internal val readyRounds = HashMap<String, Int>()
    /** A start that failed for lack of memory: when, beside which loaded models, with how much free NPU memory. */
    internal class StartFailed(val at: Long, val beside: Set<String>, val freeGb: Double?, var said: Boolean = false)
    internal val startFailed = HashMap<String, StartFailed>()
    internal var readyFailedBeside = emptySet<String>()
    /** The models "no room" was said for: once each, until there's room for it again (not every minute). */
    internal val readyNoRoom = HashSet<String>()
    @Volatile internal var readyNasWait = ""
    /** Since when the NAS hasn't answered Always ready's check (0: it answers). After [NAS_UNSURE_MAX], loading goes on. */
    @Volatile internal var nasUnsureSince = 0L
    internal val NAS_UNSURE_MAX = 15 * 60_000L

    internal var lastOccupants: String? = null
    internal var memNote: kotlinx.coroutines.Job? = null
    internal val MEM_SETTLE_MS = 6_000L
    internal val MEM_WAIT_MS = 30_000L
    internal val MEM_CONFIRM_MS = 3_000L

    internal var loadingBefore: Set<String> = emptySet()

    /** The NPU memory (used, total) as read at the last check, and when. */
    internal var memSeen: Pair<Pair<Double, Double>, Long>? = null
    /** id → free NPU memory in GB just before its load began; null when not known. */
    internal val freeBefore = HashMap<String, Double?>()
    /** id → (the registered fill with it, the measured memory, the models beside it) when its load began. */
    internal val loadStart = HashMap<String, Triple<Double, Pair<Double, Double>?, List<String>>>()
    /** Models whose dropped load has shown its window and that haven't loaded since. */
    internal val droppedShown = HashSet<String>()
    /** The two models ↻ Make room is moving right now. */
    @Volatile internal var swapIds: Set<String> = emptySet()

    /** The NPU fault the status bar blinks for, once tapped: it stops blinking (the fault stays in the panel). */
    internal val _faultSeen = MutableStateFlow<String?>(null)
    val faultSeen: StateFlow<String?> = _faultSeen.asStateFlow()

    /** Settings → "Stay connected in the background": the silent notification, with the Tiiny's state in it. */
    internal fun connectedNote() {
        val s = _state.value
        val label = if (!s.settings.stayConnected) null else when (s.device) {
            DeviceState.ONLINE -> "Connected to the Tiiny · " + s.models.count { it.running }.let { if (it == 0) "no model loaded" else "$it loaded" }
            DeviceState.LOCKED -> "Connected · the Tiiny is locked" + if (s.settings.autoUnlock) ", unlocking" else ""
            DeviceState.UPDATING -> "Connected · TiinyOS is being updated"
            DeviceState.RESTART_DUE -> "Connected · the Tiiny waits for a restart"
            DeviceState.STARTING -> "Connected · the Tiiny's services are starting"
            else -> "Connected · the Tiiny can't be reached right now"
        }
        Background.set(app, Background.CONNECTED, label)
    }

    private fun maybeAutoUnlock() {
        val s = _state.value
        val now = System.currentTimeMillis()
        // Direct unlocking is one quick request to the Tiiny: retry every 30 s. Through the NAS only, at most
        // every 5 minutes, so a wrong NAS password doesn't hammer it.
        val base = if (s.settings.directConfigured) 30_000L else 5 * 60_000L
        val gap = minOf(base shl minOf(autoUnlockFails, 5), 15 * 60_000L)
        if (s.settings.autoUnlock && canUnlock(s.settings) && !s.unlocking && now - lastAutoUnlock > gap) {
            lastAutoUnlock = now
            // Where it may go is decided in unlockSteps (one rule, said once while held).
            unlock(automatic = true)
        }
    }
    /** The unlock under way: the 15-minute background check waits for it. */
    internal var unlockJob: kotlinx.coroutines.Job? = null
    /** The running unlock is the automatic one (a tap by hand takes its place, 5.8.22). */
    @Volatile internal var unlockAuto = false

    /**
     * Where unlocking may send the login key (5.8.22: one rule for every unlock, the automatic one, the nightly test,
     * Stay connected): on the home network, or through WireGuard once its address is known (another app's VPN, or one not
     * yet told apart, doesn't count). On another Wi-Fi (a hotel, say) a device at the same address could answer "locked"
     * to get the key and the password. Returns (trusted, on the home network: true, false or unknown).
     */
    internal fun unlockPlace(): Pair<Boolean, Boolean?> {
        val s = _state.value
        val home = runCatching { Vpn.onHomeNetwork(getApplication(), s.settings.tiinyUrl, s.settings.tiinyUrlAlt) }.getOrNull()
        return (home == true || unlockTunnel()) to home
    }

    /** WireGuard itself is on: its address learnt, so no other VPN is mistaken for it. */
    internal fun unlockTunnel(): Boolean = _state.value.vpn.let { it.known && it.active && !it.other } &&
        // Not while the Tiiny is reached over the Wi-Fi itself, past the tunnel (5.8.44): then only home counts.
        !Direct.uses(runCatching { java.net.URL(TiinyApi.normalize(_state.value.settings.tiinyUrl)).host }.getOrNull())

    internal val unloadingAll = java.util.concurrent.atomic.AtomicBoolean(false)

    // ---------- unlocking: directly with the Tiiny's password, or through the NAS over SSH ----------

    internal val vpnWords = Regex("VPN|WireGuard|tunnel", RegexOption.IGNORE_CASE)

    internal val vpnPrefs = app.getSharedPreferences("vpn", android.content.Context.MODE_PRIVATE)

    /** WireGuard's own address(es), learnt when it came up at the app's request, or when it's what reaches the Tiiny away from home. */
    internal var wgAddrs: Set<String> = vpnPrefs.getStringSet("wg_addresses", null)?.toSet() ?: emptySet()

    /** Addresses of a VPN that stayed when WireGuard was asked to go off: another app's, until WireGuard's own is known. */
    internal var otherAddrs: Set<String> = vpnPrefs.getStringSet("other_addresses", null)?.toSet() ?: emptySet()

    /** A VPN that once didn't go off when asked: if it happens again, it's taken for another app's. */
    internal var stuckOnce: Set<String>? = null

    /** The network automatic switching last saw, and whether it gave up on it (so it doesn't retry every minute). */
    internal var autoNet: String? = null
    internal var autoGaveUp = false

    /** The watch over a primary VPN just switched on, and the change-over to the secondary (5.8.140, [watchPrimary]). */
    internal var changeJob: kotlinx.coroutines.Job? = null
    /** When the app itself last opened WireGuard to wake it (5.9.5): that takes the app off the screen, which must not end the change-over. */
    internal var wgOpenedAt = 0L

    @Volatile
    internal var watchDownloadsUntil = 0L

    /** Downloads you cancelled: when they leave the list, that's not "downloaded". */
    internal val cancelledDownloads = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Models being updated. The Tiiny's /update removes the installed copy first and then downloads the new one, so
     * cancelling an update leaves no copy at all: the Downloads card asks differently for these. Kept across restarts.
     */
    internal val updatePrefs by lazy { getApplication<Application>().getSharedPreferences("model_updates", 0) }
    internal val _updates = MutableStateFlow<Set<String>>(emptySet())
    val updates: StateFlow<Set<String>> = _updates
    internal val queuePrefs by lazy { getApplication<Application>().getSharedPreferences("download_queue", 0) }

    /** Started but not yet in the Tiiny's list (it shows a download a few seconds later): counted as running. */
    internal val justStarted = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** A failed download is tried again once, 5 minutes later (5.8.44): when it is due, and those already tried. */
    internal val retryAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val retried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        // Downloads waiting from before (the app was closed, or the Tiiny away): they start once it answers.
        loadQueue()
    }

    init {
        // An NPU fault seen in the status: remembered with the models on the NPU then (Activity → NPU faults).
        val app = getApplication<Application>()
        Stats.faultSeen = { at, models -> FaultLog.record(app, at, models, NasTempsCache.hottest()) }
    }

    init {
        // Load ahead (Automatic) checks once a minute; the plan goes to the NAS agent now and then (it learns daily).
        viewModelScope.launch {
            var pushed = 0L
            while (true) {
                delay(60_000)
                autoLoadAhead()
                if (settings.loadAhead == "auto" && System.currentTimeMillis() - pushed > 6 * 3_600_000L) {
                    pushed = System.currentTimeMillis()
                    pushToNas()
                }
            }
        }
    }

    init {
        // "Stay connected": while the app is away, the Tiiny is still checked every minute (status, auto-unlock).
        viewModelScope.launch {
            // Started with no screen (Android started the app again, or the 15-minute check): said, and checked at once.
            delay(3_000)
            if (!Background.visible && settings.stayConnected) {
                ApiLog.add("Stay connected: checks running with no screen open (the app was started in the background)", "Device")
                refresh()
            }
            connectedNote()
            var tick = 0
            while (true) {
                delay(60_000)
                tick++
                // With the screen off, every 5 minutes is enough; on battery saver every 15 (5.8.21). A locked Tiiny is
                // still unlocked within a minute.
                val locked = _state.value.device.let { it == DeviceState.LOCKED || it.awake }
                // Not reached for 10 minutes or more (switched off, say): every 5 minutes at most (5.8.21).
                val gone = _state.value.device == DeviceState.UNREACHABLE && System.currentTimeMillis() - lastSeen() > 10 * 60_000
                val every = if (locked) 1 else if (Pace.saver(app)) 15 else if (gone || !Pace.screenOn(app)) 5 else 1
                if (!Background.visible && settings.stayConnected && tick % every == 0) refresh()
                // 🌡 Heat alert while the app is away: the temperatures every 5 minutes.
                // Not when the NAS agent tells the alerts (5.8.67): it reads the heat itself, also with the app closed.
                // The agent is asked first (5.8.76): one that doesn't answer for 3 minutes no longer tells them, and the phone does.
                if (!Background.visible && settings.stayConnected && tick % 5 == 0 && HeatAlert.on(app)) {
                    withContext(Dispatchers.IO) { runCatching { Alerts.askAgent(app) } }
                    if (!Alerts.agentTells(app)) readStats()
                }
            }
        }
    }

    init {
        // 🔔 Whether the NAS agent tells the alerts is learnt once after the start (until then the phone tells them).
        // While the app has work on the Tiiny, the NAS agent is told so every 20 s (only when it watches the NPU's
        // load and "also for my own work" is off): its alerts leave that work alone.
        viewModelScope.launch {
            while (true) {
                delay(20_000)
                runCatching { Alerts.learnAgent(app) }
                runCatching { Alerts.sayMine(app) }
            }
        }
    }

    init {
        // With "Keep working in the background" on, downloads are still followed while the app is away (the loop
        // below runs only while it's on screen), so the finish is noticed and notified.
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                val s = _state.value
                if (!Background.visible && s.settings.keepRunning && (s.downloads.any { !it.paused && !it.failed } || s.queued.isNotEmpty() || retryAt.isNotEmpty())) readDownloads()
            }
        }
    }

    internal val aliasPrefs = app.getSharedPreferences("model_names", android.content.Context.MODE_PRIVATE)

    /**
     * The sidebar's ⏻: unloads [unload] (if any), stops the background service and its notification, then [done]
     * closes the app. Stay connected keeps its setting, so it's back the next time the app is opened.
     */
    fun quitApp(unload: List<ModelInfo>, done: () -> Unit) {
        viewModelScope.launch {
            for (m in unload) {
                try {
                    withContext(Dispatchers.IO) { api().stop(m.id) }
                    ApiLog.add("Unloaded ${m.name} before closing the app", "Models")
                } catch (e: Exception) {
                    ApiLog.add("Couldn't unload ${m.name} before closing: ${e.message}", "Models")
                }
            }
            Background.stopAll(app)
            // Closed on purpose: Stay connected doesn't start the app again by itself until it's next opened (5.8.22).
            StayConnected.quit(app)
            done()
        }
    }

    /** Stay connected's fallback check (5.8.22): with no screen open, the status read now (and unlocked if locked). */
    suspend fun backgroundCheck() {
        if (Background.visible) return
        // The start itself is logged once by the checks' own loop (init): not twice.
        refresh()
        // An unlock it started: waited for (up to 3 minutes), so Android doesn't end the app in the middle of it.
        kotlinx.coroutines.withTimeoutOrNull(180_000) { unlockJob?.join() }
        connectedNote()
    }

    internal fun toast(msg: String) {
        _state.update { it.copy(toast = msg) }
    }

    fun toastShown() {
        _state.update { it.copy(toast = null) }
    }

}

/** The models Always ready couldn't load and is waiting with (Settings → Always ready says so on their row). */
object ReadyWaiting {
    val ids = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
}
