@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// The status bar and its VPN button.
@Composable
internal fun StatusCard(s: UiState, vm: MainViewModel, onUnlock: () -> Unit, onSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val anyRunning = s.models.any { it.running }
    // The whole field is coloured: green = online, orange = a model is loaded and running, red = offline or blocked.
    val running = s.device == DeviceState.ONLINE && anyRunning
    val title = if (running) "Tiiny running" else deviceTitle(s.device)
    val tone = if (running) Tone.WORK else deviceTone(s.device)
    val strong = tone != Tone.WAIT // being checked, or not set up yet: no colour
    val color = if (strong) StatusColours.FILL.of(tone) else cs.surfaceVariant
    Card(
        colors = CardDefaults.cardColors(containerColor = color, contentColor = if (strong) Color.White else cs.onSurface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (s.device == DeviceState.ONLINE) {
                val loaded = s.models.count { it.running }
                Text("NPU in use: ${pct(RealShare.taken(s.models))} · ${count(loaded, "model")} loaded")
            }
            if (s.deviceMessage.isNotBlank()) Text(s.deviceMessage, style = MaterialTheme.typography.bodyMedium)
            // Offline with the VPN off and not at home: the fix offered right here.
            if (s.device == DeviceState.UNREACHABLE && s.vpnSetUp && !s.vpn.anyOn && s.vpn.onHome != true) {
                Text("The VPN is off (${vpnWhere(s).replaceFirstChar { it.lowercase() }}): switch it on to reach the Tiiny.", style = MaterialTheme.typography.bodyMedium)
                VpnButton(s, vm) { Nav.request.value = "vpn" }
                if (s.vpn.other) Text(
                    "Another app's VPN is on; Android runs one at a time, so switching yours on stops the other one.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            when (s.device) {
                DeviceState.LOCKED ->
                    if (s.unlocking) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Ring(big = true)
                            Spacer(Modifier.width(Space.section))
                            Text("Unlocking…")
                        }
                    } else {
                        Button(onClick = onUnlock) { BtnLabel("Unlock now", androidx.compose.material.icons.Icons.Filled.Lock, note = "Unlock the Tiiny after its restart, as set under Settings → Unlocking after a restart") }
                    }
                DeviceState.RESTART_DUE ->
                    Button(onClick = { Nav.request.value = "osupdate" }) { BtnLabel("Restart to finish", symbol = "🔄", note = "Opens Settings → Tiiny at the TiinyOS update, where the restart is asked for", link = true) }
                DeviceState.NOT_CONFIGURED, DeviceState.UNAUTHORIZED ->
                    Button(onClick = onSettings) { BtnLabel("Open Settings", androidx.compose.material.icons.Icons.Filled.Settings, note = "Opens Settings, to set this right", link = true) }
                else -> {}
            }
        }
    }
}

/** Where the phone is and whether the VPN switches by itself: "On your home network · automatic". */
internal fun vpnWhere(s: UiState): String = when (s.vpn.onHome) {
    true -> "On your home network"
    false -> "Away from your home network"
    null -> "Network: can't tell"
} + if (s.settings.autoVpn) " · automatic" else ""

/**
 * The VPN's one button, wherever it's offered (the status panel, the Tiiny offline): Set up, Allow (asked once),
 * Turn on or Turn off, a spinner while it switches.
 */
@Composable
internal fun VpnButton(s: UiState, vm: MainViewModel, onSettings: () -> Unit) {
    val v = s.vpn
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.permissionResult(granted)
    }
    // 5.8.136: the VPN that is on goes off, whichever it is; else the primary one comes on (VPN page). What WireGuard
    // still needs (its app, the permission) is asked for only when WireGuard is the one to switch.
    val wireGuard = !v.tailscale && (v.active || VpnChoice.first(s.settings.vpnPrimary, s.settings.vpnConfigured && v.wireguardInstalled && v.permitted, v.tailscaleReady) == VpnChoice.WIREGUARD)
    when {
        v.switching -> Ring(big = true)
        wireGuard && !v.wireguardInstalled -> TextButton(onClick = onSettings) { BtnLabel("Set up VPN", symbol = "🛡", note = "Opens the VPN page", link = true) }
        wireGuard && !v.permitted -> TextButton(onClick = { launcher.launch(Vpn.PERMISSION) }) { BtnLabel("Allow VPN", symbol = "🛡", note = "Android asks once: lets this app switch WireGuard tunnels") }
        v.anyOn -> TextButton(onClick = { vm.toggleVpn() }) { BtnLabel("Turn VPN off", symbol = "🛡", note = "Switch the VPN that is on off (WireGuard's tunnel or the Tailscale app's); automatic switching pauses for 10 minutes") }
        else -> TextButton(onClick = { vm.toggleVpn() }) { BtnLabel("Turn VPN on", symbol = "🛡", note = "Switch your primary VPN on (VPN page), to reach the Tiiny from away. With both set up, the secondary takes over if it doesn't reach the Tiiny in 30 seconds") }
    }
}
