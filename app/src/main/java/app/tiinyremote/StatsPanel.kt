package app.tiinyremote

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import java.util.Locale

private fun fmt(v: Double?, unit: String, digits: Int = 0): String =
    if (v == null) "—" else String.format(Locale.ROOT, "%.${digits}f", v) + unit

/**
 * The colour of the n-th loaded model in the NPU memory bar and before its name. Twelve that tell apart on the dark
 * panel (5.8.58): with six, the seventh model started over, and with eight loaded two were blue and two purple.
 */
internal val MODEL_COLORS = listOf(
    Color(0xFF42A5F5), Color(0xFFAB47BC), Color(0xFF26A69A), Color(0xFFFFCA28), Color(0xFFEC407A), Color(0xFF8D6E63),
    Color(0xFF9CCC65), Color(0xFFFF7043), Color(0xFF5C6BC0), Color(0xFF26C6DA), Color(0xFFBDBDBD), Color(0xFFD4E157),
)

private fun modelColor(n: Int): Color = MODEL_COLORS[n % MODEL_COLORS.size]

/** Utilisation colours: up to 50 % green, 51–75 % orange, 76 % and more red. */
@Composable
fun loadColor(v: Double?): Color = when {
    v == null -> MaterialTheme.colorScheme.onSurfaceVariant
    v >= 76 -> Color(0xFFE53935)
    v >= 51 -> Color(0xFFFB8C00)
    else -> Color(0xFF43A047)
}

/**
 * Which loaded chat model is the main one and which the fast helper (Tests): the helper is the chosen one when it's
 * loaded beside another chat model; the main one is the chat's pick, else the other loaded chat model.
 */
internal fun chatRoles(s: UiState, studio: StudioViewModel): Pair<ModelInfo?, ModelInfo?> {
    val chats = s.models.filter { it.running && it.isChat }
    val helper = chats.firstOrNull { it.id == s.settings.activeHelper }
    val main = chats.firstOrNull { it.id == studio.pick("chat") && it != helper } ?: chats.firstOrNull { it != helper }
    return if (main == null) helper to null else main to helper
}

/**
 * The status bar under the top bar with the live numbers: NPU and CPU load (colour-coded), board power and the hottest
 * temperature. Tap it for the full panel.
 */
@Composable
fun StatsStrip(s: UiState, vm: MainViewModel, studio: StudioViewModel) {
    val stats by vm.stats.collectAsState()
    var open by remember { mutableStateOf(false) }
    val st = stats
    val online = s.device == DeviceState.ONLINE
    val loaded = s.models.count { it.running }
    // Light green while the Tiiny is online, amber while it's being checked, light red when it isn't reachable.
    val hue = when (s.device) {
        DeviceState.ONLINE -> Color(0xFF43A047)
        DeviceState.CHECKING -> Color(0xFFFFA000)
        else -> Color(0xFFE53935)
    }
    var barHeight by remember { mutableStateOf(0) }
    // A new NPU fault: the status bar pulses red until it's tapped (the fault itself stays in the panel).
    val seen by vm.faultSeen.collectAsState()
    val fault = st?.npuFaultNew?.takeIf { it != seen }
    val pulse = if (fault != null) {
        androidx.compose.animation.core.rememberInfiniteTransition(label = "fault").animateFloat(
            0.15f, 0.75f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "fault",
        ).value
    } else 0f
    val back = if (fault != null) Color(0xFFE53935).copy(alpha = pulse) else hue.copy(alpha = 0.22f)
    Box(Modifier.fillMaxWidth()) {
        // Settings → Display → Status bar "Quiet": one thin line between hairlines (a dot, the state, the model, a
        // slim NPU bar) instead of the coloured block; a tap opens the same panel.
        if (s.settings.quietStatus) Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { barHeight = it.height }
                .clickable { open = true; vm.statsPanel(true); if (fault != null) vm.sawFault(fault) }
                .padding(horizontal = 16.dp),
        ) {
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.gap),
            ) {
                Box(Modifier.size(7.dp).background(if (fault != null) Color(0xFFE53935).copy(alpha = 0.25f + pulse) else hue, androidx.compose.foundation.shape.CircleShape))
                Text(
                    when (s.device) {
                        DeviceState.ONLINE -> "Online"
                        DeviceState.LOCKED -> "Locked"
                        DeviceState.CHECKING -> "Checking"
                        else -> "Offline"
                    },
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium,
                )
                val (main, _) = chatRoles(s, studio)
                Text(
                    when {
                        fault != null -> "NPU fault: tap"
                        !online -> if (s.device == DeviceState.CHECKING) "One moment…" else "Tap for details"
                        main != null -> main.name + if (loaded > 1) " +${loaded - 1}" else ""
                        else -> "$loaded loaded"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (fault != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                // 🛡 and 🌙 as in the standard bar (5.8.28: the quiet one lacked both, though the legend names them).
                if (s.vpn.anyOn) Text("🛡", style = MaterialTheme.typography.labelMedium, modifier = Modifier.hint("The VPN is on: tap to switch it off").clickable(onClickLabel = "Switch the VPN off") { vm.toggleVpn() })
                val quietQueue by studio.nasQueue.collectAsState()
                var quietNas by remember { mutableStateOf(false) }
                // Shown whenever the NAS agent is set up, "🌙 0" with an empty queue (5.8.31): the way to the queue was
                // gone whenever nothing waited.
                val quietCtx = androidx.compose.ui.platform.LocalContext.current
                val quietSet = remember(s.settings) { NightShift.ready(quietCtx) }
                if (quietQueue.isNotEmpty() || quietSet) Text(
                    "🌙 ${quietQueue.size}", style = MaterialTheme.typography.labelMedium,
                    color = if (quietQueue.any { it.status == "failed" }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.hint("The NAS's queue: what runs there and what waits").clickable(onClickLabel = "The NAS's queue") { quietNas = true },
                )
                if (quietNas) NasDialog(s, studio) { quietNas = false }
                if (online) {
                    val npu = (st?.npuUtil ?: 0.0).coerceIn(0.0, 100.0)
                    Text("NPU ${Math.round(npu)}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.width(48.dp).height(3.dp).background(MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth((npu / 100).toFloat()).height(3.dp).background(if (npu < 51) MaterialTheme.colorScheme.primary else loadColor(npu), androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
                    }
                }
            }
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The two meters' figures, worked out once for the bar's one line or its second.
            val mu = st?.npuMemUsedMb
            val mt = st?.npuMemTotalMb
            // TiinyOS service 0.1.39 doesn't report the NPU's own memory: then show the share the loaded models take.
            val budget = s.models.filter { it.running }.sumOf { it.npuUsage ?: 0.0 }
            val memText = "Mem " + if (mu != null && mt != null) "${gbText(mu / 1024)} / ${gbText(mt / 1024)} GB" else "48 GB · ${fmt(budget, "%")} registered"
            val ru = st?.ramUsedGb
            val rt = st?.ramTotalGb
            // The CPU's own memory (32 GB, the system and the apps); the models live in the NPU's 48 GB.
            val ramText = "RAM " + if (ru != null && rt != null) "${gbText(ru)} / ${gbText(rt)} GB" else "—"
            // Two lines when one can't hold it all (5.8.42): the meters took "the rest" of the row, and with 🌡 and 🌙
            // both showing that was so little that "74%" stood as three lines and the memory figures were gone. The
            // widths are measured from the texts themselves, so it follows the text size and the screen.
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            val medium = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
            val small = MaterialTheme.typography.labelSmall
            val density = androidx.compose.ui.platform.LocalDensity.current
            val barQueue by studio.nasQueue.collectAsState()
            val barCtx = androidx.compose.ui.platform.LocalContext.current
            val barNas = remember(s.settings) { NightShift.ready(barCtx) }
            val twoLines = online && run {
                fun w(t: String, st: androidx.compose.ui.text.TextStyle) = measurer.measure(t, st, maxLines = 1).size.width
                val gap = with(density) { 12.dp.roundToPx() }
                val first = maxOf(w("Online 🛡", medium), w("$loaded loaded · helper off ▸", small))
                val meter = { sub: String -> maxOf(w("NPU 100% ", medium) + with(density) { 30.dp.roundToPx() }, w(sub, small)) }
                val extras = listOfNotNull(
                    st?.npuPowerW?.let { w("⚡ " + fmt(it, " W", 1), medium) },
                    st?.npuTempC?.let { w("🌡 " + fmt(it, "°C"), medium) },
                    if (barQueue.isNotEmpty() || barNas) w("🌙 ${barQueue.size}", medium) + with(density) { 8.dp.roundToPx() } else null,
                    w("▾", medium),
                )
                first + meter(memText) + meter(ramText) + extras.sum() + gap * (2 + extras.size) + with(density) { 24.dp.roundToPx() } > constraints.maxWidth
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { barHeight = it.height }
                    .background(back.compositeOver(MaterialTheme.colorScheme.surface))
                    .clickable { open = true; vm.statsPanel(true); if (fault != null) vm.sawFault(fault) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.section),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (s.device) {
                            DeviceState.ONLINE -> "Online"
                            DeviceState.LOCKED -> "Locked"
                            DeviceState.CHECKING -> "Checking"
                            else -> "Offline"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = hue,
                    )
                    // 🛡 while the VPN is on: tap to switch it off (at home it switches by itself, so nothing shows there).
                    if (s.vpn.anyOn) Text(
                        " 🛡",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.hint("The VPN is on: tap to switch it off").clickable(onClickLabel = "Switch the VPN off") { vm.toggleVpn() },
                    )
                }
                if (online) {
                    // With a helper chosen in Settings: whether it's at work beside a main model.
                    val helperState = if (s.settings.helperModel.isBlank()) "" else if (chatRoles(s, studio).second != null) " · helper on" else " · helper off"
                    if (fault != null) Text("⚠ NPU fault: tap", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, maxLines = 1)
                    else Row {
                        Text("$loaded loaded" + if (helperState == " · helper on") helperState else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        // "helper off" is a button (5.8.21): one tap turns the helper on and loads it.
                        val helperModel = s.models.firstOrNull { it.id == s.settings.helperModel }
                        if (helperState == " · helper off" && helperModel != null) Text(
                            " · helper off ▸", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                            modifier = Modifier.hint("The fast helper isn't loaded: tap to load it").clickable(onClickLabel = "Load the helper") {
                                if (!s.settings.helperOn) vm.setDisplay(s.settings.copy(helperOn = true))
                                HelperPause.pausedFor = null // a tap is a wish: not "unloaded by you" any more
                                if (!helperModel.running && helperModel.status != "loading") vm.load(helperModel)
                            },
                        )
                    }
                }
            }
            if (!online) {
                // Offline away from home with the VPN off: the fix right here (switched at once when allowed already).
                val v = s.vpn
                if (s.device == DeviceState.UNREACHABLE && s.vpnSetUp && !v.anyOn && v.onHome != true) Text(
                    if (v.switching) "Switching the VPN on…" else "🛡 VPN off: tap to turn it on",
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).clickable { if (v.tailscaleReady || (v.wireguardInstalled && v.permitted)) vm.toggleVpn() else { open = true; vm.statsPanel(true) } },
                )
                // Offline says why, as far as the phone can tell (5.8.21); a tap opens the details and the System test.
                else Text(
                    when {
                        s.device == DeviceState.CHECKING -> "One moment…"
                        s.device == DeviceState.UNREACHABLE && v.onHome == true -> "Not reached at home: is the Tiiny on? Tap"
                        s.device == DeviceState.UNREACHABLE && v.active -> "Not reached through WireGuard: tap for the System test"
                        s.device == DeviceState.UNREACHABLE && v.onHome == false && !s.settings.vpnConfigured -> "Away from home without a VPN: tap"
                        else -> "Tap for details"
                    },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
            } else {
                if (twoLines) Spacer(Modifier.weight(1f)) // the meters have the second line
                else {
                    Meter("NPU", st?.npuUtil, Modifier.weight(1f), memText)
                    Meter("CPU", st?.cpuPct, Modifier.weight(1f), ramText)
                }
                // Power and temperature only when the Tiiny reports them (TiinyOS service 0.1.39 doesn't).
                if (st?.npuPowerW != null) Text(
                    "⚡ " + fmt(st.npuPowerW, " W", 1),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                st?.npuTempC?.let { t ->
                    Text(
                        "🌡 " + fmt(t, "°C"),
                        style = MaterialTheme.typography.labelMedium,
                        color = heatColour(t) ?: MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            // 🌙 and the number of jobs on the NAS: tap for the queue, the agent and the night shift in one place.
            val queue by studio.nasQueue.collectAsState()
            var nasOpen by remember { mutableStateOf(false) }
            val nasCtx = androidx.compose.ui.platform.LocalContext.current
            val nasSet = remember(s.settings) { NightShift.ready(nasCtx) }
            if (queue.isNotEmpty() || nasSet) Text(
                "🌙 ${queue.size}",
                style = MaterialTheme.typography.labelMedium,
                color = if (queue.any { it.status == "failed" }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.hint("The NAS's queue: what runs there and what waits").clickable { nasOpen = true }.padding(4.dp),
            )
            if (nasOpen) NasDialog(s, studio) { nasOpen = false }
            Text(if (open) "▴" else "▾", style = MaterialTheme.typography.labelMedium)
        }
                if (twoLines) Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(Space.section)) {
                    Meter("NPU", st?.npuUtil, Modifier.weight(1f), memText)
                    Meter("CPU", st?.cpuPct, Modifier.weight(1f), ramText)
                }
            }
        }
        // Opened: the NAS's queue is read again at once (5.8.28), so the 🌙 count in it is the one of this moment.
        LaunchedEffect(open) { if (open) studio.refreshQueue() }
        // The overlay under the status bar, as before, a bit wider (60% of the screen, 330–560 dp). Its own layout, not a
        // drop-down menu: the header stays in place and only the body scrolls, so nothing gets cut at the top.
        if (open) {
            val close = { open = false; vm.statsPanel(false) }
            val conf = androidx.compose.ui.platform.LocalConfiguration.current
            val width = (conf.screenWidthDp * 0.6f).coerceIn(330f, 560f).dp
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopStart,
                offset = androidx.compose.ui.unit.IntOffset(0, barHeight),
                onDismissRequest = close,
                properties = androidx.compose.ui.window.PopupProperties(focusable = true),
            ) {
                androidx.compose.material3.Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shadowElevation = 8.dp,
                    modifier = Modifier.width(width).heightIn(max = (conf.screenHeightDp * 0.85f).dp),
                ) {
                    // A long press's note inside the panel (5.8.70): the page's own could lie under it.
                    AppScale { androidx.compose.foundation.layout.Column { NoteInPanel(); StatsPanel(s, vm, st, studio, close) } }
                }
            }
        }
    }
}

private fun gbText(v: Double) = if (v < 10) String.format(Locale.ROOT, "%.1f", v) else Math.round(v).toString()

/** A label, a coloured percentage and a thin bar, with the memory in GB underneath. */
@Composable
private fun Meter(label: String, v: Double?, modifier: Modifier, sub: String) {
    val c = loadColor(v)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$label ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmt(v, "%"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = c)
            Spacer(Modifier.width(Space.gap))
            LinearProgressIndicator(
                progress = { ((v ?: 0.0) / 100).toFloat().coerceIn(0f, 1f) },
                color = c,
                modifier = Modifier.weight(1f).height(4.dp),
            )
        }
        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** The full panel: NPU memory per loaded model, live activity, temperatures and storage. */
@Composable
private fun StatsPanel(s: UiState, vm: MainViewModel, st: DeviceStats?, studio: StudioViewModel, onClose: () -> Unit) {
    val running = s.models.withOwnWork().filter { it.running }.sortedBy { it.name.lowercase() } // A–Z
    // By what the models really take where that is known to be more than they register (5.8.55): with
    // flux-3-image-klein loaded the panel said "85% used · 15% free" while about 1% was free.
    fun real(m: ModelInfo) = RealShare.of(m.id, m.npuUsage) ?: 0.0
    val used = running.sumOf { real(it) }
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        val on = s.device == DeviceState.ONLINE
        val loadedN = running.size
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (on) "Tiiny online" else if (s.device == DeviceState.LOCKED) "Tiiny locked" else "Tiiny offline") +
                    if (s.vpnSetUp) " · VPN " + (if (s.vpn.active) "on" else if (s.vpn.tailscale) "on (Tailscale)" else if (s.vpn.other) "off (another VPN is on)" else "off") else "",
                style = MaterialTheme.typography.titleSmall,
                color = if (on) Color(0xFF2E7D32) else Color(0xFFC62828),
                modifier = Modifier.weight(1f),
            )
            if (on) Text("${count(loadedN, "model")} loaded", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.hint("Close").then(Modifier.size(36.dp))) {
                Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close")
            }
        }
        // Under it: where the phone is and whether the VPN switches by itself, with its button.
        if (s.vpnSetUp) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(vpnWhere(s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            VpnButton(s, vm, onSettings = { onClose(); Nav.request.value = "vpn" })
        }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(Space.section),
            ) {
                if (!on) {
                    Text(
                        s.deviceMessage.ifBlank { "The Tiiny can't be reached, so there are no live numbers." },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                // NPU memory budget: what the loaded models take.
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Named for what it is (5.8.64): the models' registered shares, which the Tiiny goes by when it lets
                            // a model load. As "NPU memory … used" it stood against the measured memory: 96% beside 6.2 of 48 GB
                            // on 18 Dec, with Qwen-Image-2.1 and MiniMax-H3-Turbo loaded and idle.
                            Text("NPU, registered", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text("${fmt(used, "%")} registered · ${fmt((100 - used).coerceAtLeast(0.0), "%")} left", style = MaterialTheme.typography.labelLarge)
                        }
                        // One bar, split per loaded model in its own colour (the dot before each name below), the rest free.
                        val track = MaterialTheme.colorScheme.surfaceVariant
                        Row(
                            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(track),
                            horizontalArrangement = Arrangement.spacedBy(Space.tight),
                        ) {
                            val total = used.coerceAtLeast(100.0)
                            for ((i, m) in running.withIndex()) {
                                val part = real(m)
                                if (part > 0) Box(Modifier.weight((part / total).toFloat()).fillMaxHeight().background(modelColor(i)))
                            }
                            val free = (1 - used / total).toFloat()
                            if (free > 0.001f) Spacer(Modifier.weight(free))
                        }
                        if (running.isEmpty()) Text("Nothing loaded", style = MaterialTheme.typography.bodySmall)
                        // The measured memory beside it, and why the two can differ.
                        NpuRoom.measured(st?.npuMemUsedMb?.let { u -> st.npuMemTotalMb?.let { t -> u to t } })?.let { Text("Measured memory: $it used", style = MaterialTheme.typography.bodySmall) }
                        Explain("Registered: the share of the NPU each loaded model claims; the Tiiny goes by it when it lets a model load, so \"left\" is what still fits. " +
                            "Measured: the memory in use right now (the status bar's Mem). Some Create models (Qwen-Image-2.1, MiniMax-H3-Turbo) take their memory only while they work, " +
                            "so the measured memory can be far below the registered share.")
                        val (main, helper) = chatRoles(s, studio)
                        // ⏳ → what the model is doing (who asked, what for, how long).
                        var workOf by remember { mutableStateOf<ModelInfo?>(null) }
                        workOf?.let { m -> WorkDialog(m, s.settings, onInterrupt = { vm.interruptAll() }, onGo = onClose) { workOf = null } }
                        for ((idx, m) in running.withIndex()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).background(modelColor(idx), CircleShape))
                                Spacer(Modifier.width(Space.gap))
                                Column(Modifier.weight(1f).let { if (m.busy) it.clickable { workOf = m } else it }) {
                                    // The short name on one line: "org/" alone used to fill the row.
                                    Text(m.name.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val role = when (m) {
                                        helper -> "Helper"
                                        main -> if (helper != null) "Main chat model" else null
                                        else -> null
                                    }
                                    val labels = listOfNotNull(role, if (m.isMoE) "MoE" else null)
                                    if (labels.isNotEmpty() || m.busy) Row {
                                        if (labels.isNotEmpty()) SignText(tags(labels), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                        // As on the Models page: the model is answering or making something right now.
                                        if (m.busy) Text(
                                            (if (labels.isNotEmpty()) "  ·  " else "") + tag("working"),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFE65100),
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmt(m.npuUsage, "%", 1), style = MaterialTheme.typography.labelMedium)
                                    // What it registers, and under it what it really takes (counted in the total and the bar).
                                    RealShare.note(m.id, m.npuUsage)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFFE65100), maxLines = 1) }
                                }
                                TextButton(onClick = { vm.unload(m) }, enabled = m.id !in s.working, modifier = Modifier.whyOff(off((m.id in s.working) to WhyOff.WORKING))) { BtnLabel("Unload", symbol = "■", note = "Take this model off the NPU; it stays installed") }
                            }
                        }
                        // Said where it shows (5.8.55): what "really about" under a share means.
                        if (running.any { RealShare.note(it.id, it.npuUsage) != null }) Text(
                            "\"really about …\" or \"the Store now lists …\": this model takes more of the NPU than it registered. Tiiny support measured it, the Store lists a newer share, or this Tiiny was seen to take more (Tests → Memory test). The total and the bar above count the larger one. " +
                                // Not for the protected embedding model alone: the app offers no delete for it (5.8.87).
                                (if (running.any { !it.protected && RealShare.note(it.id, it.npuUsage) != null }) "Deleting it and installing it again from the Store makes the Tiiny register the new share." else ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Several loaded: all off in one go (TiinyOS's "unload all"); "Always ready" ones wait until you load one, or 10 minutes.
                        if (running.size > 1) {
                            DangerButton("Unload all", onClick = { vm.unloadAll() }, enabled = s.working.isEmpty(), modifier = Modifier.whyOff(off(s.working.isNotEmpty() to WhyOff.WORKING)), symbol = "■", twice = true, note = "Take every model off the NPU; tap twice",
                                asks = "Tap again: unload all ${running.size}")
                        }
                        val chosen = s.settings.helperModel
                        val helperLine = when {
                            chosen.isNotBlank() && !s.settings.helperOn -> "Helper switched off in the chat's options (⚡): the chat model does everything."
                            helper != null -> "Helper active: ${helper.name.substringAfterLast('/')} names chats, suggests follow-ups, condenses long chats (and web pages when it's at least 25% faster)."
                            chosen.isNotBlank() && running.any { it.id == chosen } -> "Helper loaded, but no other chat model: it works as the main model."
                            chosen.isNotBlank() -> "Helper not active: ${s.models.firstOrNull { it.id == chosen }?.name?.substringAfterLast('/') ?: "it"} isn't loaded, so the chat model does everything."
                            running.count { it.isChat } > 1 -> "Two chat models loaded, but no helper chosen (Tests → Fast helper model)."
                            else -> null
                        }
                        if (helperLine != null) Text(helperLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Live activity
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Device activity", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text("${fmt(st?.npuUtil, "%")} NPU busy", style = MaterialTheme.typography.labelLarge, color = loadColor(st?.npuUtil))
                        }
                        LinearProgressIndicator(progress = { ((st?.npuUtil ?: 0.0) / 100).toFloat().coerceIn(0f, 1f) }, color = loadColor(st?.npuUtil), modifier = Modifier.fillMaxWidth())
                        val mu = st?.npuMemUsedMb
                        val mt = st?.npuMemTotalMb
                        val memGb = if (mu != null && mt != null) "${gbText(mu / 1024)} / ${gbText(mt / 1024)} GB" else "—"
                        // Short values in pairs, so nothing wraps or gets cut; power and temperature only when reported.
                        Row {
                            Stat("NPU memory", memGb, Modifier.weight(1f))
                            Stat("CPU", fmt(st?.cpuPct, "%"), Modifier.weight(1f))
                        }
                        val df = st?.diskFreeGb
                        val dt = st?.diskTotalGb
                        Row {
                            Stat("CPU RAM", st?.ramUsedGb?.let { u -> st?.ramTotalGb?.let { t -> "${gbText(u)} / ${gbText(t)} GB" } } ?: fmt(st?.memPct, "%"), Modifier.weight(1f))
                            // Beside it, the Tiiny's storage: what's free of all (under 20 GB free in red, as in Models and the Store: 5.8.112).
                            if (df != null && dt != null) Stat("Storage free", "${Math.round(df)} / ${Math.round(dt)} GB", Modifier.weight(1f), heat = if (df < 20) Color(0xFFE53935) else null)
                            else Spacer(Modifier.weight(1f))
                        }
                        if (st?.npuTempC != null || st?.npuPowerW != null) Row {
                            if (st?.npuTempC != null) Stat("Hottest sensor", fmt(st.npuTempC, " °C"), Modifier.weight(1f), heat = heatColour(st.npuTempC))
                            else Spacer(Modifier.weight(1f))
                            if (st?.npuPowerW != null) Stat("NPU power", fmt(st.npuPowerW, " W", 1), Modifier.weight(1f))
                            else Spacer(Modifier.weight(1f))
                        }
                        val temps = st?.temps.orEmpty()
                        if (temps.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Temperatures", style = MaterialTheme.typography.labelLarge)
                            for ((name, t) in temps.take(8)) {
                                Row {
                                    Text(name.replace('_', ' '), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                                    Text(
                                        fmt(t, " °C", 1),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = heatColour(t) ?: MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                        if (temps.isEmpty()) Explain("Temperatures: the NAS agent can read them (Automate → Connectors → Set up temperatures).")
                        Explain("The Tiiny's 80 GB are two parts: 48 GB on the NPU, where the models run, and 32 GB beside the CPU " +
                                "for TiinyOS and its services (shown as CPU RAM, about 33 GB as the system counts it).")
                        st?.npuState?.let { Explain(it) }
                        st?.npuIssue?.let { issue ->
                            // An earlier one is kept in the Tiiny's status until it restarts (5.8.86): said as such, not in red.
                            if (st.npuIssueOld) Explain("An earlier NPU fault, kept in the Tiiny's status until it restarts; nothing is wrong now: $issue.")
                            else Text(
                                "⚠ The NPU reported a fault: $issue. If it keeps happening, tell Tiiny support.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Text(
                            when {
                                st == null -> "Reading…"
                                st.dashboard -> "Live from the on-device dashboard (port 9109) · every 3 s"
                                // Temperatures may come from the NAS agent: then only power is missing.
                                temps.isNotEmpty() -> "This TiinyOS doesn't report power, so it's hidden; the temperatures come through the NAS agent. NPU memory shows while a model is loaded."
                                else -> "This TiinyOS doesn't report power or temperature, so they're hidden. NPU memory shows while a model is loaded."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Explain("Models load into the NPU's memory; each model's card says roughly how long its load takes. The device can only hold what fits in 100% NPU.")
            }
    }
}

/**
 * One scale for a temperature everywhere (5.8.36: the status bar had orange from 70 and red from 85, the panel red
 * above 80 and no orange): orange from 70 °C, red from [SpeedRecord.HOT_C] (80 °C, where the tests count a run as
 * "hot"). Null: no colour of its own. The heat alert keeps your own limit.
 */
fun heatColour(t: Double): Color? = when {
    t >= SpeedRecord.HOT_C -> Color(0xFFE53935)
    t >= 70 -> Color(0xFFFB8C00)
    else -> null
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, heat: Color? = null) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = heat ?: MaterialTheme.colorScheme.onSurface,
        )
    }
}


/** 🌙 in the status bar: the NAS in one place: the agent (version, update), the night shift's hours, the queue. */
@Composable
private fun NasDialog(s: UiState, studio: StudioViewModel, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var agent by remember { mutableStateOf("NAS agent: asking…") }
    LaunchedEffect(Unit) {
        agent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val v = NasAgent.version(NightShift.connectors(ctx))
            when {
                v.isBlank() -> "NAS agent: didn't answer."
                NasAgent.outdated(v) -> NasAgent.updateLine(v)
                else -> "NAS agent $v: up to date, it answers."
            }
        }
    }
    val c = s.settings
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("On the NAS") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(agent, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (c.nightShift) "Night shift: %02d:00 to %02d:00 (Settings → Night shift).".format(c.nightFrom, c.nightTo)
                    else "Night shift: off (Settings → Night shift); jobs for tonight wait until it's on.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NightQueue(studio)
            }
        },
        confirmButton = {},
    )
}
