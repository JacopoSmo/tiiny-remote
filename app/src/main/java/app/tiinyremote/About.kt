package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.List
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// Settings → About.

internal const val REPO = "https://github.com/JacopoSmo/tiiny-remote"

/** The ⓘ beside the version: what the app is, where it lives, what it sends where, and what it's built with. */
@Composable
internal fun AboutDialog(version: String, settings: AppSettings, onClose: () -> Unit) {
    val ctx = LocalContext.current
    // What the Tiiny says about itself: TiinyOS and TiinyOS service versions, hardware (asked when About opens).
    var tiiny by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(Unit) { tiiny = withContext(kotlinx.coroutines.Dispatchers.IO) { TiinyInfo.about(settings) } }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val toClipboard = copier()
    val exp = AppUpdate.experimental(ctx)
    val device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"
    val os = tiiny?.filter { it.first in setOf("TiinyOS", "TiinyOS service") }?.joinToString(" · ") { "${it.first} ${it.second}" }
    val info = "Tiiny Remote $version${if (exp) " (experimental)" else ""} · ${ctx.packageName} · $device" + (os?.ifBlank { null }?.let { " · $it" } ?: "")
    fun open(url: String) { runCatching { uri.openUri(url) } }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("About Tiiny Remote") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                AboutBody("Controls your Tiiny AI Pocket Lab from your phone: models, chat with tools and web search, " +
                    "images, speech, music, video and 3D, status, and unlocking after a restart.")
                AboutHead("Version")
                AboutBody("$version${if (exp) " · experimental channel (separate app, newest features first)" else ""}\n${ctx.packageName}\n$device")
                TextButton(onClick = { toClipboard(info) }) {
                    BtnLabel("Copy for a bug report", symbol = "⧉", note = "Copy the app's version, its package name and the phone's model")
                }
                AboutHead("Your Tiiny")
                AboutBody(
                    when {
                        tiiny == null -> "Asking the Tiiny…"
                        tiiny!!.isEmpty() -> "The Tiiny can't be reached right now, or doesn't say."
                        else -> tiiny!!.joinToString("\n") { "${it.first}: ${it.second}" }
                    },
                )
                AboutHead("Links")
                AboutLink("Source code on GitHub") { open(REPO) }
                AboutLink("All versions and what's new") { open("$REPO/releases") }
                AboutLink("Report a problem or suggest an idea") { open("$REPO/issues") }
                AboutLink("Licence: MIT (free to use, change and share; no warranty)") { open("$REPO/blob/main/LICENSE") }
                AboutHead("Your data")
                AboutBody("• Talks to your Tiiny and, if you set them up, your NAS (the NAS agent; SSH for unlocking), your email servers (IMAP, read-only) and GitHub (Code), over your Wi-Fi or your VPN (WireGuard; the Tiiny also over Tailscale). Push messages go from the NAS agent to your ntfy. No account, no ads, no tracking, no analytics.\n" +
                    "• Web search, when you turn it on, goes from the phone to the search service you chose (SearXNG, Tavily, Bing, DuckDuckGo or Wikipedia); news comes from Google News and Bing News unless you chose Only SearXNG. The pages the model opens are fetched by the phone.\n" +
                    "• Calendar links are fetched from your calendar provider by the NAS agent and by the System test. The recommendation review reads model pages on Hugging Face. A project previewed in Code loads from, and connects to, only the sites you allowed.\n" +
                    "• The update check asks GitHub for the newest version; nothing about you is sent.\n" +
                    "• Passwords and keys are stored encrypted on this phone. Chats and results stay on the phone, apart from the two copies below; the log hides keys, email addresses and device IDs, and names no files.\n" +
                    "• A backup, when you make one or switch on the weekly one (Settings → Privacy and backup), puts your settings, chats, Gallery, voices, Code projects and automations on your NAS, encrypted on the phone with your backup password.\n" +
                    "• The Tiiny keeps a copy of every text it answers, by day (chats, incognito ones too, descriptions, read texts, prompts, translations); images, sound and videos it doesn't keep. 🗃 at the top of Chat, Create and the Gallery shows and deletes them.\n" +
                    "• Encrypted links offer the quantum-safe key exchange (ML-KEM) where the other side does; the NAS agent's Test lists each link.")
                AboutHead("Good to know")
                AboutBody("• Not made by or affiliated with Tiiny AI. Tiiny and TiinyOS are theirs.\n" +
                    "• Installed from GitHub, not Google Play: updates come through Settings → App updates.\n" +
                    "• AI answers can be wrong. Check what matters, especially facts, figures and medical, legal or financial advice.")
                AboutHead("Built with")
                AboutBody("Kotlin and Jetpack Compose (Android), AndroidX WorkManager, Kotlin coroutines (Apache 2.0), Conscrypt (Apache 2.0) for the " +
                    "quantum-safe TLS, JSch (BSD) with Bouncy Castle (MIT) for SSH, PdfBox-Android (Apache 2.0) for PDFs, " +
                    "and JavaMail (EPL 2.0 / GPL 2.0 with Classpath Exception) for reading email. " +
                    // 5.8.112: four parts the app has carried for a while were not named here.
                    "AndroidX Media3 (Apache 2.0) plays videos, AndroidSVG (Apache 2.0) draws a vectorised image, and Google's model-viewer (Apache 2.0) shows 3D models. " +
                    "The typefaces Inter, Inter Tight, Manrope, Newsreader, Fraunces and Lora come under the SIL Open Font License. " +
                    "The NAS agent is Python's standard library only. " +
                    "The Tiiny's disk clean-up requests were learnt from tiiny-control-panel by 0xStian (MIT). " +
                    "Made by JacopoSmo, built with Claude (Anthropic), supported by his home Tiiny AI.")
            }
        },
        confirmButton = {},
    )
}

@Composable
internal fun AboutHead(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))

@Composable
internal fun AboutBody(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun AboutLink(label: String, onClick: () -> Unit) = Text(
    label,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.clickable(onClick = onClick).padding(vertical = 2.dp),
)
