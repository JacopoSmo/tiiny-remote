@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.Intent
import java.util.Locale

// The status bar and its VPN button.
@Composable
internal fun StatusCard(s: UiState, vm: MainViewModel, onUnlock: () -> Unit, onSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val green = Color(0xFF2E7D32)
    val orange = Color(0xFFE65100)
    val red = Color(0xFFC62828)
    val anyRunning = s.models.any { it.running }
    // The whole field is coloured: green = online, orange = a model is loaded and running, red = offline or blocked.
    val (title, color) = when (s.device) {
        DeviceState.ONLINE -> if (anyRunning) "Tiiny running" to orange else "Tiiny online" to green
        DeviceState.CHECKING -> "Checking the Tiiny…" to cs.surfaceVariant
        DeviceState.NOT_CONFIGURED -> "Not set up yet" to cs.surfaceVariant
        DeviceState.LOCKED -> "Tiiny locked after a restart" to red
        DeviceState.UNAUTHORIZED -> "API key rejected" to red
        DeviceState.UNREACHABLE -> "Tiiny offline" to red
        DeviceState.ERROR -> "Unexpected answer from the Tiiny" to red
    }
    val strong = color == green || color == orange || color == red
    Card(
        colors = CardDefaults.cardColors(containerColor = color, contentColor = if (strong) Color.White else cs.onSurface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (s.device == DeviceState.ONLINE) {
                val loaded = s.models.count { it.running }
                Text("NPU in use: ${pct(s.npuUsed)} · ${count(loaded, "model")} loaded")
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
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(Space.section))
                            Text("Unlocking…")
                        }
                    } else {
                        Button(onClick = onUnlock) { BtnLabel("Unlock now", androidx.compose.material.icons.Icons.Filled.Lock, note = "Unlock the Tiiny after its restart, as set under Settings → Unlocking") }
                    }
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
        v.switching -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        wireGuard && !v.wireguardInstalled -> TextButton(onClick = onSettings) { BtnLabel("Set up VPN", symbol = "🛡", note = "Opens the VPN page", link = true) }
        wireGuard && !v.permitted -> TextButton(onClick = { launcher.launch(Vpn.PERMISSION) }) { BtnLabel("Allow VPN", symbol = "🛡", note = "Android asks once: lets this app switch WireGuard tunnels") }
        v.anyOn -> TextButton(onClick = { vm.toggleVpn() }) { BtnLabel("Turn VPN off", symbol = "🛡", note = "Switch the VPN that is on off (WireGuard's tunnel or the Tailscale app's); automatic switching pauses for 10 minutes") }
        else -> TextButton(onClick = { vm.toggleVpn() }) { BtnLabel("Turn VPN on", symbol = "🛡", note = "Switch your primary VPN on (VPN page), to reach the Tiiny from away. With both set up, the secondary takes over if it doesn't reach the Tiiny in 30 seconds") }
    }
}
