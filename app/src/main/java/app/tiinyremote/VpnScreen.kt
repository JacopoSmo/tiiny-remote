@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tiinyremote

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * The VPN page (5.8.136): the two ways to reach the Tiiny from away, side by side. WireGuard leads into the home
 * network, so the Tiiny and the NAS keep their addresses; Tailscale reaches only what joined the Tailscale network,
 * which is the Tiiny ([Route]), not the NAS. Which of the two the one-tap button switches first is chosen here. Both
 * are switched by hand on this page, each by its name. By itself the primary is switched (5.8.140, [VpnAuto]): on away
 * from home, off again at home, with a change-over to the secondary when the primary doesn't reach the Tiiny.
 *
 * WireGuard's part came from Settings → WireGuard VPN and Tailscale's from Settings → Tiiny, both unchanged in what
 * they do.
 */
@Composable
internal fun VpnScreen(s: UiState, vm: MainViewModel) {
    val cur = s.settings
    val v = s.vpn
    val wireGuardReady = cur.vpnConfigured && v.wireguardInstalled && v.permitted
    val both = wireGuardReady && v.tailscaleReady
    val first = VpnChoice.first(cur.vpnPrimary, wireGuardReady, v.tailscaleReady)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.section),
    ) {
        // How it stands, and the one button.
        Text(VpnPage.now(v), style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(vpnWhere(s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            // Not where WireGuard's own app is missing and Tailscale isn't ready: the button would only point to this page.
            if (v.tailscaleReady || (cur.vpnConfigured && v.wireguardInstalled)) VpnButton(s, vm, onSettings = {})
        }
        // Which one first.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tailscale is the primary VPN (off: WireGuard)", modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Space.section))
            Switch(
                checked = first == VpnChoice.TAILSCALE,
                onCheckedChange = { vm.saveSettings(cur.copy(vpnPrimary = if (it) VpnChoice.TAILSCALE else VpnChoice.WIREGUARD), said = if (it) "Tailscale is the primary VPN" else "WireGuard is the primary VPN") },
                enabled = both,
                modifier = Modifier.whyOff(off(!both to VpnPage.whyNoChoice(wireGuardReady, v.tailscaleReady))),
            )
        }
        Text(VpnPage.choice(first, wireGuardReady, v.tailscaleReady), style = MaterialTheme.typography.bodySmall)
        Explain("The primary VPN is the one the VPN button switches on, and the one switched by itself. The other is the secondary. With both set up: if the primary doesn't reach the Tiiny within 30 seconds of being switched on, it is switched off and the secondary on. The primary is tried again when your network changes. The buttons by name below switch just that one.")

        // By itself (5.8.140: for the primary, whichever it is; WireGuard's only before, in its part below).
        val anyReady = wireGuardReady || v.tailscaleReady
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Switch the primary VPN on automatically when I'm away from home (or the Tiiny can't be reached)", modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Space.section))
            Switch(
                checked = cur.autoVpn,
                onCheckedChange = { vm.saveSettings(cur.copy(autoVpn = it), said = if (it) "The VPN switches on by itself when you're away" else "The VPN no longer switches by itself") },
                // Switching it off stays possible when nothing is set up any more.
                enabled = anyReady || cur.autoVpn,
                modifier = Modifier.whyOff(off((!anyReady && !cur.autoVpn) to "Set up WireGuard or Tailscale below first.")),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("…and off again when I'm back on my home network", modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Space.section))
            Switch(
                checked = cur.vpnOffAtHome,
                onCheckedChange = { vm.saveSettings(cur.copy(vpnOffAtHome = it), said = if (it) "The VPN goes off again at home" else "The VPN stays on at home") },
                enabled = cur.autoVpn,
                modifier = Modifier.whyOff(off(!cur.autoVpn to "Switch on \"Switch the primary VPN on automatically\" first.")),
            )
        }
        Explain("Home is recognised by your Wi-Fi having the Tiiny's address range (e.g. 192.168.3.x) and being the network " +
            "the app remembers as home; no location access is needed. Another Wi-Fi with the same addresses (a hotel, a café) " +
            "is asked about once (\"Is this home?\"): until you answer, nothing is sent to the Tiiny's address there and the VPN " +
            "is left as it is. Automatic switching runs while this app is open, within seconds of the Wi-Fi coming or going, and pauses for 10 minutes after " +
            "you switch a VPN yourself. At home, WireGuard and a Tailscale set up for the Tiiny here are switched off; another app's VPN is left alone.")

        // The parts, A to Z.
        Fold("vpn_tailscale", "Tailscale", VpnPage.tailscaleLine(v), open = true) {
            Text(
                if (!v.tailscaleReady && !rememberTailscaleInstalled()) "The Tailscale app isn't on this phone. It is needed here; the Tiiny has its own part below."
                else "The Tailscale app on this phone: its VPN is " + (if (v.tailscale) "on" else "off") + ".",
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.Center) {
                // A–Z by their word.
                OutlinedButton(onClick = { vm.switchByName(VpnChoice.TAILSCALE, false) }, enabled = !v.switching && v.tailscale, modifier = Modifier.whyOff(off(!v.tailscale to "The Tailscale app's VPN is off already."))) {
                    BtnLabel("Tailscale off", symbol = "⊘", note = "Ask the Tailscale app on this phone to switch its VPN off")
                }
                OutlinedButton(onClick = { vm.switchByName(VpnChoice.TAILSCALE, true) }, enabled = !v.switching && !v.tailscale, modifier = Modifier.whyOff(off(v.tailscale to "The Tailscale app's VPN is on already."))) {
                    BtnLabel("Tailscale on", symbol = "📲", note = "Ask the Tailscale app on this phone to switch its VPN on. Not while another VPN is on: switch that one off first")
                }
            }
            Text("Over Tailscale only the Tiiny is reached. The NAS agent isn't in the Tailscale network: Automate, the tests on the NAS and its alerts need WireGuard or home. A locked Tiiny doesn't answer over Tailscale: after a restart unlock it at home or through WireGuard.", style = MaterialTheme.typography.bodySmall)
            TailscaleCard(s, onAddress = { vm.updateVpnStatus() })
        }
        Fold("vpn_wireguard", "WireGuard", if (cur.wgTunnel.isBlank()) "No tunnel set" else "Tunnel ${cur.wgTunnel}" + (if (v.active) " · on" else ""), open = true) {
            WireGuardPart(s, vm)
        }
    }
}

/** Whether the Tailscale app is on this phone; looked up once per showing. */
@Composable
private fun rememberTailscaleInstalled(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember { TailscaleApp.installed(ctx) }
}

/** The page's lines in words. Pure, so they can be tested. */
internal object VpnPage {
    fun now(v: VpnStatus): String = when {
        v.active -> "On now: WireGuard. The Tiiny and the NAS are reached at their usual addresses."
        v.tailscale && v.overTailscale -> "On now: Tailscale. The Tiiny is reached at its Tailscale address; the NAS isn't reached this way."
        v.tailscale && v.onHome == true -> "On now: Tailscale. At home the Tiiny is reached at its usual address all the same."
        v.tailscale -> "On now: Tailscale, but the app doesn't know the Tiiny's Tailscale address yet: see Tailscale below."
        v.other -> "Neither of yours is on; another app's VPN is."
        else -> "No VPN is on."
    }

    fun whyNoChoice(wireGuardReady: Boolean, tailscaleReady: Boolean): String = when {
        !wireGuardReady && !tailscaleReady -> "Neither is set up yet: see the two parts below."
        !tailscaleReady -> "Only WireGuard is set up. Tailscale needs its app on this phone and the Tiiny signed in with remote access on."
        else -> "Only Tailscale is set up. WireGuard needs its tunnel's name and the permission below."
    }

    fun choice(first: String, wireGuardReady: Boolean, tailscaleReady: Boolean): String = when {
        wireGuardReady && tailscaleReady -> if (first == VpnChoice.TAILSCALE) "Primary: Tailscale. Secondary: WireGuard." else "Primary: WireGuard. Secondary: Tailscale."
        tailscaleReady -> "Only Tailscale is set up: it is the one the VPN button switches."
        wireGuardReady -> "Only WireGuard is set up: it is the one the VPN button switches."
        else -> "No VPN is set up yet."
    }

    fun tailscaleLine(v: VpnStatus): String = when {
        v.overTailscale -> "On · the Tiiny reached over it"
        v.tailscale -> "On"
        v.tailscaleReady -> "Set up · off"
        else -> "Not set up"
    }
}

/** WireGuard's part, as it stood in Settings → WireGuard VPN; its fields are kept by their own Save. */
@Composable
private fun WireGuardPart(s: UiState, vm: MainViewModel) {
    val cur = s.settings
    var tunnel by rememberSaveable(cur.wgTunnel) { mutableStateOf(cur.wgTunnel) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.permissionResult(granted)
    }
    OutlinedTextField(
        value = tunnel,
        onValueChange = { tunnel = it },
        label = { Text("Tunnel name") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Explain("In the WireGuard app, turn on Settings → \"Allow remote control apps\" so this app can switch the " +
        "tunnel. Then allow it here once.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            !s.vpn.wireguardInstalled -> Text("WireGuard app not found on this phone.", style = MaterialTheme.typography.bodyMedium)
            s.vpn.permitted -> Text("Control of WireGuard: allowed", style = MaterialTheme.typography.bodyMedium)
            else -> OutlinedButton(onClick = { permLauncher.launch(Vpn.PERMISSION) }) { BtnLabel("Allow controlling WireGuard", symbol = "🛡", note = "Android asks once: lets this app switch WireGuard tunnels") }
        }
        Spacer(Modifier.weight(1f))
        if (s.vpn.wireguardInstalled) TextButton(onClick = { vm.openWireGuard() }) { BtnLabel("Open WireGuard", androidx.compose.material.icons.Icons.AutoMirrored.Filled.ExitToApp, note = "Opens the WireGuard app, for its settings") }
    }
    // A new WireGuard profile has a new address: the one learnt before would make it "another VPN".
    if (s.vpn.known || s.vpn.other) {
        Explain((if (s.vpn.other) "A VPN is on that the app doesn't take for WireGuard. " else "") +
            "The app knows WireGuard by its tunnel's address, learnt when it switched the tunnel on away from home and the Tiiny answered through it. " +
            "After a new WireGuard profile, forget it; the app learns the new one the next time that happens.")
        DangerButton("Forget the learnt address", onClick = { vm.forgetWireGuard("you asked") }, twice = true, symbol = "⊘",
            note = "Forget which VPN address is WireGuard's; learnt again when the app next switches the VPN on away from home. Tap twice")
    }
    // By name (5.8.140), as Tailscale's two: just WireGuard, and no change-over to the secondary.
    val ready = cur.vpnConfigured && s.vpn.wireguardInstalled && s.vpn.permitted
    val notReady = "WireGuard needs its tunnel's name (saved), its app and the permission above first."
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.Center) {
        // A–Z by their word.
        OutlinedButton(onClick = { vm.switchByName(VpnChoice.WIREGUARD, false) }, enabled = ready && !s.vpn.switching && s.vpn.active,
            modifier = Modifier.whyOff(off(!ready to notReady, !s.vpn.active to "WireGuard's VPN is off already."))) {
            BtnLabel("WireGuard off", symbol = "⊘", note = "Ask the WireGuard app to switch your tunnel off")
        }
        OutlinedButton(onClick = { vm.switchByName(VpnChoice.WIREGUARD, true) }, enabled = ready && !s.vpn.switching && !s.vpn.active,
            modifier = Modifier.whyOff(off(!ready to notReady, s.vpn.active to "WireGuard's VPN is on already."))) {
            BtnLabel("WireGuard on", symbol = "📲", note = "Ask the WireGuard app to switch your tunnel on. The Tailscale app's VPN goes off then: Android runs one VPN at a time")
        }
    }
    // A "No" to "Is this home?" can be taken back here: the question then comes again on that Wi-Fi.
    val homeCtx = androidx.compose.ui.platform.LocalContext.current
    var deniedHere by remember { mutableStateOf(runCatching { Vpn.homeSeen(homeCtx, cur.tiinyUrl, cur.tiinyUrlAlt) == Vpn.HomeSeen.DENIED }.getOrDefault(false)) }
    if (deniedHere) TextButton(onClick = { Vpn.forgetNotHome(homeCtx); deniedHere = false; vm.refreshNow() }) {
        BtnLabel("Ask again: is this home?", symbol = SIGN_REFRESH, note = "You said this Wi-Fi isn't home; this takes that back, and the question comes again")
    }
    val changed = tunnel.trim() != cur.wgTunnel
    if (changed) Button(onClick = { vm.saveSettings(cur.copy(wgTunnel = tunnel.trim())) }, modifier = Modifier.fillMaxWidth()) { BtnLabel("Save", symbol = "✓", note = "Keep what you changed here") }
}
