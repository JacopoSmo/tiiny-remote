package app.tiinyremote

import kotlinx.coroutines.flow.update

// What the screens show: the device's state and the app's.
/**
 * [UPDATING], [RESTART_DUE], [STARTING] (5.9.7): the Tiiny answers 502 on its usual routes as a locked one does, but its
 * update service answers, and that one only runs once the data is unlocked ([OsUpdateSteps.behind502]).
 */
enum class DeviceState { NOT_CONFIGURED, CHECKING, ONLINE, LOCKED, UPDATING, RESTART_DUE, STARTING, UNAUTHORIZED, UNREACHABLE, ERROR }

/** Unlocked, with its services away for now: nothing to unlock. */
internal val DeviceState.awake get() = this == DeviceState.UPDATING || this == DeviceState.RESTART_DUE || this == DeviceState.STARTING

/** A load that needs room: [victims] are the models to unload (chosen by the app; empty: the Tiiny's own suggestion). */
data class PendingSwap(
    val targetId: String, val targetName: String, val plan: Plan, val victims: List<ModelInfo> = emptyList(),
    /** What the models really take beyond what they register (percent of the NPU), already off the plan's free room. */
    val real: Double = 0.0,
    /** Of what would be unloaded, the models still loading (5.8.86): unloading one breaks its load off. */
    val stillLoading: List<String> = emptyList(),
    /** What the NAS is running now, which may be using what would be unloaded (5.8.104); null: nothing. */
    val nasJob: String? = null,
)

/**
 * A load the Tiiny dropped on a nearly full NPU (5.8.57): [said] is the message, [giveWay] the model that
 * ↻ Make room would unload for it and load back after it (null: nothing else is loaded).
 */
data class DroppedLoad(
    val model: ModelInfo, val said: String, val giveWay: ModelInfo?,
    /** The registered fill with the model, and the measured memory (used, total; MB), as the load began. */
    val fill: Double = 0.0, val mem: Pair<Double, Double>? = null,
    /** The Tiiny's own reason from its load stream (5.8.72); null: it gave none. */
    val reason: String? = null,
)

/** Unload [model] (null: all of them) while the NAS runs [job], which may be using it: asked first (5.8.28). */
data class NasUnload(val model: ModelInfo?, val job: String)

/** What the NAS is running now (its job's title), as the app last saw its queue; null: nothing, or not known. */
object NasNow {
    /** Asked each time (set by the studio view model, which reads the queue and knows how old its reading is). */
    @Volatile var ask: () -> String? = { null }
    val running: String? get() = ask()?.also { seenAt = System.currentTimeMillis() }

    /** When a job was last seen running there. */
    @Volatile private var seenAt = 0L

    /**
     * A job runs on the NAS, or one did within the last [within] ms (5.8.115). A job taken out of the queue stops its
     * model's load: 7 s later the app read that as "The Tiiny stopped loading Arete without giving a reason" (26 Dec 2026).
     */
    fun recently(now: Long, within: Long = 60_000L): Boolean = running != null || now - seenAt < within

    /** Is that job a test, on an agent (2.9.42) whose tests make way for the phone and load their model again? */
    @Volatile var pauses: () -> Boolean = { false }

    /** What unloading a model means for the job (5.8.104). */
    internal fun breaks(pauses: Boolean): String =
        if (pauses) "interrupts that job. The test waits until the phone is done with the Tiiny, then loads its model again and asks the lost question once more."
        else "breaks that job (a test is then incomplete). Wait for it, or stop it in the queue (🌙) first."

    /** The window "Not enough NPU room" while the NAS works: on 24 Dec 2026 agreeing broke a test, unsaid. */
    internal fun swapWarn(job: String, pauses: Boolean): String =
        "\"${job.take(80)}\" is running on the NAS now. If it is using a model that goes, unloading " + breaks(pauses)
}

/** [model] would join [other], with which the NPU faulted [count] times (the last at [last]). */
data class FaultWarn(val model: ModelInfo, val other: ModelInfo, val count: Int, val last: Long)

data class UiState(
    val settings: AppSettings,
    val device: DeviceState = DeviceState.CHECKING,
    val deviceMessage: String = "",
    val models: List<ModelInfo> = emptyList(),
    /** Models with a load or unload request in flight. */
    val working: Set<String> = emptySet(),
    val swap: PendingSwap? = null,
    val dropped: DroppedLoad? = null,
    /** Loading this model beside one it faulted the NPU with before: asked first (FaultLog). */
    val faultWarn: FaultWarn? = null,
    val nasUnload: NasUnload? = null,
    /** Models the Tiiny lists but refuses to load ("not found"), remembered across app starts. */
    val unavailable: Set<String> = emptySet(),
    val unlocking: Boolean = false,
    val toast: String? = null,
    val vpn: VpnStatus = VpnStatus(),
    /** The Model Store (null until opened), downloads in progress, and what the store tab is busy with. */
    val store: List<StoreModel>? = null,
    val storeError: String? = null,
    val storeLoading: Boolean = false,
    val downloads: List<Download> = emptyList(),
    /** Downloads and updates waiting their turn: the app starts at most [MAX_DOWNLOADS] at a time (5.6.2). */
    val queued: List<QueuedDownload> = emptyList(),
)

/** A download (or an update, which deletes and downloads again) waiting in the app's queue. */
data class QueuedDownload(val id: String, val name: String, val update: Boolean)

/**
 * Downloads the app starts at a time. The Tiiny takes 5; with 8 started at once on 3 Dec it fetched about 20 GB in an
 * hour and then dropped off the network (Firewalla: offline; the NAS: no route to host). Fewer at a time is gentler.
 */
const val MAX_DOWNLOADS = 3

data class VpnStatus(
    val wireguardInstalled: Boolean = false,
    val permitted: Boolean = false,
    /** WireGuard's VPN is on (once its address is known; until then any VPN counts). */
    val active: Boolean = false,
    /** Another app's VPN is on instead (DuckDuckGo's App Tracking Protection, say): left alone. */
    val other: Boolean = false,
    /** WireGuard's address is known, so another VPN isn't mistaken for it. */
    val known: Boolean = false,
    /** True on the home network, false elsewhere, null when the app can't tell. */
    val onHome: Boolean? = null,
    val switching: Boolean = false,
    /** The Tailscale app's VPN is on on this phone (5.8.136). */
    val tailscale: Boolean = false,
    /** Tailscale is set up: its app is on the phone and the Tiiny has told its Tailscale address. */
    val tailscaleReady: Boolean = false,
    /** The Tiiny is reached at its Tailscale address right now ([Route]). */
    val overTailscale: Boolean = false,
) {
    /** A VPN the app switches is on: WireGuard's or the Tailscale app's. */
    val anyOn: Boolean get() = active || tailscale
}

/** A VPN is set up that the app can switch: a WireGuard tunnel is named, or Tailscale is ready (5.8.136). */
internal val UiState.vpnSetUp: Boolean get() = settings.vpnConfigured || vpn.tailscaleReady
