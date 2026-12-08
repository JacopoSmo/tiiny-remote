package app.tiinyremote

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
 * VPN. What you don't have is hidden (the NAS agent in Automate → Connectors, the night shift, the VPN settings),
 * unless it's set up already. Someone who used the app before this question existed keeps everything shown.
 */
object Have {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("have", Context.MODE_PRIVATE)
    fun nas(ctx: Context) = prefs(ctx).getBoolean("nas", true)
    fun vpn(ctx: Context) = prefs(ctx).getBoolean("vpn", true)
    fun set(ctx: Context, nas: Boolean, vpn: Boolean) = prefs(ctx).edit().putBoolean("nas", nas).putBoolean("vpn", vpn).putBoolean("asked", true).apply()
    fun asked(ctx: Context) = prefs(ctx).getBoolean("asked", false)
    /** Not to be asked: used before (the tour seen), so nothing that was there disappears. */
    fun skip(ctx: Context) = prefs(ctx).edit().putBoolean("asked", true).apply()
    fun summary(ctx: Context) = listOf("Tiiny", "NAS".takeIf { nas(ctx) }, "VPN".takeIf { vpn(ctx) }).filterNotNull().joinToString(" · ")
}

@Composable
fun HaveDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var nas by remember { mutableStateOf(Have.nas(ctx)) }
    var vpn by remember { mutableStateOf(Have.vpn(ctx)) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("What do you have?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Besides the Tiiny. What you don't have is hidden, so it doesn't sit there greyed out. Change it any time: Settings → What you have.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("A NAS (Docker)", style = MaterialTheme.typography.bodyLarge)
                        Text("For the NAS agent: automations and the night shift while the phone sleeps, backups, temperatures.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = nas, onCheckedChange = { nas = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("A WireGuard VPN", style = MaterialTheme.typography.bodyLarge)
                        Text("To use the Tiiny away from home.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = vpn, onCheckedChange = { vpn = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { Have.set(ctx, nas, vpn); onClose() }) { BtnLabel("Save", symbol = "✓") } },
    )
}
