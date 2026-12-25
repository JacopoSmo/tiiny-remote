package app.tiinyremote

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * What you have (asked once after the welcome tour; Settings → What you have): a NAS for the NAS agent, a WireGuard
 * VPN, email and a calendar for automations (5.8.44: the last two; the set-up checklist lists each only if you have
 * it). What you don't have is hidden (the NAS agent in Automate → Connectors, the night shift, the VPN settings),
 * unless it's set up already. Someone who used the app before this question existed keeps everything shown.
 */
object Have {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("have", Context.MODE_PRIVATE)
    fun nas(ctx: Context) = prefs(ctx).getBoolean("nas", true)
    fun vpn(ctx: Context) = prefs(ctx).getBoolean("vpn", true)
    /** Email for automations: listed in the checklist before this question existed, so it stays until you say no. */
    fun email(ctx: Context) = prefs(ctx).getBoolean("email", true)
    /** A calendar for automations: new in 5.8.44, so on for someone asked now, off for someone asked before. */
    fun calendar(ctx: Context) = prefs(ctx).getBoolean("calendar", !asked(ctx))
    fun set(ctx: Context, nas: Boolean, vpn: Boolean, email: Boolean, calendar: Boolean) = prefs(ctx).edit()
        .putBoolean("nas", nas).putBoolean("vpn", vpn).putBoolean("email", email).putBoolean("calendar", calendar).putBoolean("asked", true).apply()
    fun asked(ctx: Context) = prefs(ctx).getBoolean("asked", false)
    /** Not to be asked: used before (the tour seen), so nothing that was there disappears. */
    fun skip(ctx: Context) = prefs(ctx).edit().putBoolean("asked", true).apply()
    fun summary(ctx: Context) = listOf("Tiiny", "Calendar".takeIf { calendar(ctx) }, "Email".takeIf { email(ctx) }, "NAS".takeIf { nas(ctx) }, "VPN".takeIf { vpn(ctx) })
        .filterNotNull().joinToString(" · ")
}

@Composable
fun HaveDialog(
    /** Opened from Settings to look or change (5.8.112): it can be left with ✕, nothing saved. After the tour it is answered once. */
    canLeave: Boolean = false,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    var nas by remember { mutableStateOf(Have.nas(ctx)) }
    var vpn by remember { mutableStateOf(Have.vpn(ctx)) }
    var email by remember { mutableStateOf(Have.email(ctx)) }
    var calendar by remember { mutableStateOf(Have.calendar(ctx)) }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = { if (canLeave) onClose() },
        title = { if (canLeave) ClosableTitle(onClose) { Text("What do you have?") } else Text("What do you have?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.section)) {
                Explain("Besides the Tiiny. What you don't have is hidden or left out of Start's set-up checklist, so it doesn't sit there greyed out. Change it any time: Settings → What you have.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("A calendar for automations", style = MaterialTheme.typography.bodyLarge)
                        Explain("The phone's calendar, read by automations; with a NAS, an iCal link too.")
                    }
                    Spacer(Modifier.width(Space.gap))
                    Switch(checked = calendar, onCheckedChange = { calendar = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Email for automations", style = MaterialTheme.typography.bodyLarge)
                        Explain("A mailbox automations may read (Automate → Connectors).")
                    }
                    Spacer(Modifier.width(Space.gap))
                    Switch(checked = email, onCheckedChange = { email = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("A NAS (Docker)", style = MaterialTheme.typography.bodyLarge)
                        Explain("For the NAS agent: automations and the night shift while the phone sleeps, backups, temperatures.")
                    }
                    Spacer(Modifier.width(Space.gap))
                    Switch(checked = nas, onCheckedChange = { nas = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("A WireGuard VPN", style = MaterialTheme.typography.bodyLarge)
                        Explain("To use the Tiiny away from home.")
                    }
                    Spacer(Modifier.width(Space.gap))
                    Switch(checked = vpn, onCheckedChange = { vpn = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { Have.set(ctx, nas, vpn, email, calendar); onClose() }) { BtnLabel("Save", symbol = "✓", note = "Keep it; what you don't have is hidden") } },
    )
}
