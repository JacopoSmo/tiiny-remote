package app.tiinyremote

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Share
import android.Manifest
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The set-up guides of Automate → Connectors.
/**
 * The Tiiny's temperatures through the NAS agent (2.1+). The steps show at once, also offline: the agent's key line from
 * its last answer is kept on the phone (a public key, nothing secret). Meanwhile the agent is asked how far it is: what
 * it reads, or what's wrong, shows on top when it answers.
 */
@Composable
internal fun TempsGuide(c: Connectors, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("connectors", android.content.Context.MODE_PRIVATE) }
    var answer by remember { mutableStateOf<Result<NasTemps?>?>(null) }
    LaunchedEffect(Unit) {
        if (!c.nasReady) return@LaunchedEffect
        answer = withContext(Dispatchers.IO) { runCatching { NasAgent.temps(c, log = true) } }
        answer?.getOrNull()?.takeIf { it.line.isNotBlank() }?.let {
            prefs.edit().putString("temps_line", it.line).putString("temps_host", it.host).putInt("temps_port", it.port).apply()
        }
        if (answer?.isSuccess == true) NasTempsCache.forget() // the status panel asks afresh (not while the agent is away)
    }
    val a = answer
    val t = a?.getOrNull()
    val line = t?.line?.takeIf { it.isNotBlank() } ?: prefs.getString("temps_line", "") ?: ""
    val host = t?.host?.takeIf { it.isNotBlank() } ?: prefs.getString("temps_host", null)?.takeIf { it.isNotBlank() }
        ?: Store(ctx).load().tiinyUrl.substringAfter("://").substringBefore('/').substringBefore(':').ifBlank { "<Tiiny address>" }
    val port = t?.port ?: prefs.getInt("temps_port", 3588)
    val now: String = when {
        !c.nasReady -> "This needs the NAS agent: set it up first (Set up NAS), then the steps below."
        a == null -> "Asking the NAS agent… (the steps below work meanwhile)"
        a.isFailure -> "The NAS agent didn't answer right now (${a.exceptionOrNull()?.message ?: "no reason given"}). The steps " +
            "below still work; the NAS starts reading once it's back."
        t == null -> "This needs NAS agent 2.1 or newer: update it first (Set up NAS, step 5), then open this again."
        t.state == "ready" && t.temps.isNotEmpty() ->
            "✓ Set up: the NAS reads ${t.temps.size} sensors on the Tiiny (every 15 seconds while the NPU works with agent 2.9.20, every 20 before; once a minute when it idles). Hottest now: " +
                "${t.temps.first().first.replace('_', ' ')}, ${Math.round(t.temps.first().second)} °C. They show in the status panel " +
                "(tap the status bar at the top)."
        t.state == "error" && t.why.isNotBlank() -> "Not set up yet. Right now: ${t.why}"
        else -> "Not set up yet."
    }
    val key = { win: Boolean -> if (line.isBlank()) "" else NasTemps.addCommand(line, host, port, windows = win) }
    val steps = listOf(
        now to "",
        "## What this does" to "",
        "The Tiiny doesn't hand out its temperatures over the network, but anyone logged in to it can read them. The NAS " +
            "agent has made its own key for this; you add it to the Tiiny once. There, the key may only print the " +
            "temperatures: no shell, nothing else. The AI module's own sensor isn't read (that could upset a stuck NPU)." to "",
        "It goes by Tiiny's own SSH, which you switch on once from your computer. Tiiny's terms for SSH apply; read them " +
            "before you enable it (the Tiiny CLI shows them in step 3). Your own key stays on your computer: the phone and " +
            "the NAS never get it." to "",
        "## You need" to "",
        "A computer in the same network as the Tiiny, the newest Tiiny CLI on it, and the Tiiny's device password. " +
            "Windows: type the commands in PowerShell. Mac and Linux: in Terminal." to "",
        "## 1. Your own key (once per computer)" to "",
        "Run this. Asked where to save the key: press Enter and type nothing (a name typed there puts the key somewhere " +
            "else, and the steps below won't find it). Asked for a passphrase: Enter twice leaves it empty." to "ssh-keygen -t ed25519",
        "Check: this must list id_ed25519 and id_ed25519.pub. Windows:" to "dir \$HOME\\.ssh",
        "Mac and Linux:" to "ls ~/.ssh",
        "Not there? Make the key again at the right place. Windows:" to
            "mkdir -Force \$HOME\\.ssh; ssh-keygen -t ed25519 -f \"\$HOME\\.ssh\\id_ed25519\"",
        "Mac and Linux:" to "mkdir -p ~/.ssh && ssh-keygen -t ed25519 -f ~/.ssh/id_ed25519",
        "## 2. Connect the Tiiny CLI" to "",
        "Find the Tiiny, connect to it and log in:" to "tiiny scan\ntiiny connect $host\ntiiny login",
        "## 3. Switch SSH on" to "",
        "Read the SSH access agreement it shows and type y if you accept it; type the device password; then press Enter " +
            "for the key from step 1. It ends by printing the login command." to "tiiny ssh enable",
        "## 4. Add the NAS agent's key" to "",
    ) + (if (line.isBlank()) listOf(
        "The command holds the NAS agent's own key, which the app gets from the agent once: open this guide again when the " +
            "agent answers (at home, or with WireGuard on)." to "",
    ) else listOf(
        "One long line; Share sends it to your computer. Windows (PowerShell):" to key(true),
        "Mac and Linux:" to key(false),
    )) + listOf(
        "Asked \"Are you sure you want to continue connecting\"? Type yes. It ends with: Added. Within a minute the NAS " +
            "reads the temperatures. Running it twice adds the key only once." to "",
        "## Logging in again" to "",
        "To look at the Tiiny yourself later. Windows (PowerShell):" to NasTemps.loginCommand(host, port, windows = true),
        "Mac and Linux:" to NasTemps.loginCommand(host, port, windows = false),
        "The prompt changes to tiiny@tiinyhost; exit ends it. Whether SSH is on, from your computer:" to "tiiny ssh status",
    )
    TerminalGuide(
        "Set up temperatures", steps,
        "Close and open this guide again to check. To stop it later: on the Tiiny, delete the line ending in " +
            "tiiny-remote-nas-temperatures from ~/.ssh/authorized_keys. SSH stays on after a Tiiny update as long as " +
            "the Tiiny keeps that file.",
        share = true,
        onClose = onClose,
    )
}

/** IMAP for laymen: what it is, where the app password comes from, and each big service's settings. */
internal val IMAP_STEPS = listOf(
    "IMAP is the standard way for an app to read a mailbox. The app needs three things per account: the server's address, " +
        "your email address, and a password. Most services don't accept your normal password here but an \"app password\": a " +
        "second password made only for this app, which you can delete at any time without changing your real one." to "",
    "## Gmail" to "",
    "1. 2-Step Verification must be on: myaccount.google.com → Security." to "",
    "2. Open myaccount.google.com/apppasswords, type a name (e.g. Tiiny Remote) → Create. Copy the 16 letters (spaces don't matter)." to "",
    "3. Here: server imap.gmail.com, port 993, SSL/TLS on, user your Gmail address, the app password." to "",
    "## GMX (gmx.ch, gmx.net…)" to "",
    "1. In GMX's webmail: Settings (⚙) → POP3 & IMAP → allow access via POP3 and IMAP → Save." to "",
    "2. Server imap.gmx.net, port 993, SSL/TLS on, user your GMX address, your GMX password (or an app password if you use two-factor sign-in)." to "",
    "## Bluewin (Swisscom)" to "",
    "Server imaps.bluewin.ch, port 993, SSL/TLS on, user your full bluewin address, your email password." to "",
    "## iCloud" to "",
    "1. account.apple.com → Sign-In and Security → App-Specific Passwords → ＋, a name → Create, copy it." to "",
    "2. Server imap.mail.me.com, port 993, SSL/TLS on, user your iCloud address, the app-specific password." to "",
    "## Yahoo" to "",
    "Account security → Generate app password. Server imap.mail.yahoo.com, port 993, SSL/TLS on." to "",
    "## Outlook.com, Hotmail, Microsoft 365" to "",
    "Microsoft no longer lets apps sign in with a password over IMAP, app passwords included. Way round: in Outlook's settings, " +
        "forward your mail to an account that works here (e.g. Gmail or GMX) and add that one. Proton Mail: through Proton's " +
        "Bridge on your NAS, see Set up Proton." to "",
    "## Then" to "",
    "Save, then Test. Once the test works, the account folds to one line with its address. ＋ New adds another, up to ${Mailbox.MAX}. " +
        "Automations that read email read all accounts and say which one each email came to." to "",
    "## If Test fails" to "",
    "\"Refused the user or password\": usually the normal password instead of an app password, or IMAP isn't allowed in the " +
        "service's settings. \"No answer\": check the server's address and port (993 with SSL/TLS, 143 with STARTTLS)." to "",
)

/** Proton Mail through Proton's Bridge in Docker on the NAS (dancwilliams/protonmail-bridge, a maintained fork of shenxn's), beside the agent. */
internal val PROTON_STEPS = listOf(
    "Proton's Bridge needs a paid Proton plan. It runs in Docker on your NAS, logs in to Proton once, and then offers your " +
        "mailbox over IMAP on your home network, decrypted on the NAS. The app and the NAS agent read it like any other account. " +
        "Open a terminal on the NAS (Ugreen: Control Panel → Terminal → SSH on, then ssh from your computer)." to "",
    "## On the NAS" to "",
    "1. A clean start: remove an old Bridge container and its data (\"No such container/volume\" is fine)." to
        "sudo docker rm -f protonmail-bridge; sudo docker volume rm protonmail",
    "2. Get the Bridge (a maintained image; the older shenxn one breaks once the Bridge updates itself)." to
        "sudo docker pull dancwilliams/protonmail-bridge",
    "3. Start the one-time set-up and wait for the Bridge's >>> prompt (the first start prints some gpg lines and warnings: normal)." to
        "sudo docker run --rm -it -v protonmail:/root dancwilliams/protonmail-bridge init",
    "4. At the >>> prompt: log in with your Proton address, password and two-factor code; wait until the account is added." to "login",
    "5. Still at >>>: info shows the IMAP settings with the Bridge's own username and password (not your Proton password). Note both." to "info",
    "6. Leave the set-up (Ctrl+C if it hangs); you're back at the NAS's own prompt." to "exit",
    "7. Start the Bridge for good, with IMAP on the NAS's port 1143 (home network only: don't forward this port on the router)." to
        "sudo docker run -d --name=protonmail-bridge -v protonmail:/root -p 1143:143/tcp --restart=unless-stopped dancwilliams/protonmail-bridge",
    "8. After about 30 seconds: it should say Up, and its log shouldn't show FATA or \"Failed to launch\"." to
        "sudo docker ps --filter name=protonmail-bridge; sudo docker logs --tail 15 protonmail-bridge",
    "## Here" to "",
    "9. Tap ＋ Add Proton (or edit your Proton account): server = your NAS's address, port 1143, SSL/TLS off, " +
        "\"Own certificate\" on; user and Bridge password from info." to "",
    "10. Save, then Test: the first test pins the Bridge's certificate. Tested before with another Bridge? Tap Forget certificate first." to "",
    "## If Test fails" to "",
    "\"Connection dropped\" or \"No answer\": the Bridge isn't running: step 8 shows why. \"Certificate differs\": the Bridge " +
        "was set up anew: Forget certificate, then Test. \"Refused the user or password\": use the password from info. " +
        "\"libfido2.so.1\" or \"another instance is running\" in its log: start again at step 1." to "",
    "## Updating" to "",
    "Now and then, for Proton's latest Bridge (your login stays in the protonmail volume):" to
        "sudo docker pull dancwilliams/protonmail-bridge && sudo docker rm -f protonmail-bridge && sudo docker run -d --name=protonmail-bridge -v protonmail:/root -p 1143:143/tcp --restart=unless-stopped dancwilliams/protonmail-bridge",
)

/** Where to find a calendar's private iCal link: it comes from the service the calendar syncs with, not from Android. */
internal val ICAL_STEPS = listOf(
    "## Google Calendar" to "",
    "1. On the phone, open calendar.google.com in Chrome, and in Chrome's ⋮ menu tick \"Desktop site\" (the mobile view hides the settings)." to "",
    "2. ⚙ Settings → on the left, under \"Settings for my calendars\", your calendar → \"Integrate calendar\"." to "",
    "3. Copy \"Secret address in iCal format\" (it ends in /basic.ics). Each calendar has its own; the same page can reset it." to "",
    "## Outlook.com / Microsoft 365" to "",
    "outlook.live.com (or outlook.office.com) in the browser → ⚙ Settings → Calendar → Shared calendars → Publish a calendar → your " +
        "calendar, \"Can view all details\" → Publish → copy the ICS link. Work accounts sometimes have publishing switched off." to "",
    "## iCloud" to "",
    "Only from an iPhone, iPad or Mac: Calendar → the calendar's ⓘ → Public Calendar on → share the link. This link is public, not secret." to "",
    "## Then here" to "",
    "Paste the link into \"Private iCal (.ics) link\" above, then Save. For more calendars, tap \"＋ Another calendar\" and paste " +
        "the next link (up to 10). The NAS reads them whenever an automation needs your calendar, merges them by time and marks " +
        "each event with its calendar's name." to "",
)

/** ntfy: push messages for NAS results, from the public ntfy.sh or from ntfy on the NAS itself. */
internal val NTFY_STEPS = listOf(
    "ntfy (\"notify\") is a free, open-source service for push messages: the NAS agent posts each result to your topic, and the " +
        "ntfy app on the phone shows it as a notification, also when Tiiny Remote isn't running." to "",
    "## Quick: the public server ntfy.sh" to "",
    "1. Install the ntfy app (Play Store or F-Droid), tap ＋ and subscribe to a topic with a long, random name, e.g. tiiny-7f3k9q2x-results " +
        "(anyone who knows the name can read it, so treat it like a password). Or make a name in the terminal:" to "echo tiiny-$(openssl rand -hex 6)",
    "2. Here, in \"Push via ntfy\" above: https://ntfy.sh/<your topic>, then Save. Results pass through ntfy.sh's server." to "",
    "## Private: ntfy on your NAS" to "",
    "1. Connect to the NAS with your SSH app, make a folder and the setup file (paste the whole block; it puts the NAS's address in):" to
        "mkdir -p ~/ntfy && cd ~/ntfy\nIP=$(hostname -I | awk '{print $1}'); echo \$IP\ncat > docker-compose.yml <<EOF\nservices:\n" +
        "  ntfy:\n    image: binwiederhier/ntfy:latest\n    container_name: ntfy\n    command: serve\n    restart: unless-stopped\n" +
        "    ports:\n      - \"8090:80\"\n    environment:\n      NTFY_BASE_URL: \"http://\$IP:8090\"\n" +
        "      NTFY_CACHE_FILE: \"/var/cache/ntfy/cache.db\"\n    volumes:\n      - ntfy-cache:/var/cache/ntfy\nvolumes:\n  ntfy-cache:\nEOF\ncat docker-compose.yml",
    "2. Start it (if \"compose\" isn't known: sudo docker-compose up -d):" to "sudo docker compose up -d",
    "3. In the ntfy app: ＋ → topic \"tiiny\" → \"Use another server\" → http://<NAS address>:8090 → Subscribe. In the subscription's " +
        "settings, turn on instant delivery (your own server has no Google push). Then send a test from the NAS terminal (the SSH app, as in step 1); it should pop up on the phone:" to
        "curl -d \"Hello from the NAS\" http://localhost:8090/tiiny",
    "4. Here, in \"Push via ntfy\" above: http://<NAS address>:8090/tiiny, then Save. Nothing leaves your home network; away from home " +
        "the phone gets the messages once WireGuard is on." to "",
    "5. Later, to update ntfy (and optionally delete the old image afterwards):" to
        "cd ~/ntfy && sudo docker compose pull && sudo docker compose up -d\nsudo docker image prune -f",
)

/** The commands to set up the NAS agent over SSH (Termius, Termux…), step by step, each with Copy. */
internal val NAS_STEPS = listOf(
    "1. Connect to the NAS with your SSH app (on Ugreen: Control Panel → Terminal → SSH on). Then make a folder and a secret token, and copy the long token it prints:" to
        "mkdir -p ~/tiiny-agent && cd ~/tiiny-agent\nTOKEN=$(openssl rand -hex 24); echo \$TOKEN",
    "2. Write the setup file (paste the whole block; it puts the token in). The last line shows it: AGENT_TOKEN must not be empty." to
        "cat > docker-compose.yml <<EOF\nservices:\n  tiiny-agent:\n    image: ghcr.io/jacoposmo/tiiny-remote-agent:${NasAgent.NEWEST}\n" +
        "    container_name: tiiny-agent\n    restart: unless-stopped\n    init: true\n    cap_drop: [ALL]\n    security_opt: [\"no-new-privileges:true\"]\n    pids_limit: 256\n    ports:\n      - \"8765:8765\"\n    environment:\n" +
        "      AGENT_TOKEN: \"\$TOKEN\"\n    volumes:\n      - tiiny-agent-data:/data\nvolumes:\n" +
        "  tiiny-agent-data:\nEOF\ncat docker-compose.yml",
    "3. Start it (if \"compose\" isn't known: sudo docker-compose up -d):" to "sudo docker compose up -d",
    "If it says denied or unauthorized while pulling the image, let the NAS build it itself instead:" to
        "sed -i 's#image: ghcr.io/jacoposmo/tiiny-remote-agent:.*#build: https://github.com/JacopoSmo/tiiny-remote.git\\#main:nas-agent#' docker-compose.yml\nsudo docker compose up -d --build",
    "4. Check it: the log says \"Tiiny Remote NAS agent … on port 8765\", the status comes back in {…}. The last line shows the NAS's address (192.168.…):" to
        "sudo docker logs tiiny-agent\ncurl -sk -H \"Authorization: Bearer \$TOKEN\" https://localhost:8765/status\nhostname -I",
    "5. Here in the app: address http://<NAS address>:8765 and the token, Save, Test. Later, to update the agent: the " +
        "setup file names a fixed version (since 2.9.5), so this sets it to ${NasAgent.NEWEST}, the one this app expects, and starts it:" to
        "cd ~/tiiny-agent && sed -i 's#tiiny-remote-agent:[A-Za-z0-9.]*\$#tiiny-remote-agent:${NasAgent.NEWEST}#' docker-compose.yml && " +
        "sudo docker compose pull && sudo docker compose up -d",
    "Built it on the NAS (the \"build:\" line above instead of the image)? Then update it by building it again:" to
        "cd ~/tiiny-agent && sudo docker compose up -d --build",
    "6. Optional, after an update: delete the old images nothing uses any more, to free space on the NAS (images of " +
        "running containers stay):" to "sudo docker image prune -f",
    "7. Optional, for an agent set up before 5.8.21: tighter Docker settings (no special rights, a process limit). It adds " +
        "them once, shows the file without the token and starts the agent again:" to
        "cd ~/tiiny-agent && (grep -q cap_drop docker-compose.yml || sed -i 's/^    restart: unless-stopped$/    restart: unless-stopped\\n" +
        "    init: true\\n    cap_drop: [ALL]\\n    security_opt: [\"no-new-privileges:true\"]\\n    pids_limit: 256/' docker-compose.yml) && " +
        "grep -v AGENT_TOKEN docker-compose.yml && sudo docker compose up -d",
    "Lost the token? The NAS still has it: the first line shows it from the setup file, the second from the running agent " +
        "(they should be the same). After 🔑 New key the agent uses its own, shown by the third line:" to
        "grep AGENT_TOKEN ~/tiiny-agent/docker-compose.yml\nsudo docker exec tiiny-agent printenv AGENT_TOKEN\nsudo docker exec tiiny-agent cat /data/token",
    "A token was seen? A new one in the setup file replaces the agent's, also one from 🔑 New key (agent 2.9.1); then " +
        "enter it here and Test:" to
        "cd ~/tiiny-agent && NEW=$(openssl rand -hex 24) && sed -i \"s#AGENT_TOKEN: .*#AGENT_TOKEN: \\\"\$NEW\\\"#\" docker-compose.yml && sudo docker compose up -d && echo \$NEW",
)
