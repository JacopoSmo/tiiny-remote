@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.RadioButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

// The Settings page, its pictogram legend and the About dialog.

/** The legend's topic for a sign (5.8.22): the topics show A to Z. */
private fun legendTopic(sign: Any): String = when (sign) {
    Icons.Filled.PlayArrow, "■", "⇓", "⟳", "⏸", "🧭", "👍", "●", "○", "★", "☆", "▫", "⇅", "🕘", "⚡" -> "Models"
    Icons.AutoMirrored.Filled.Send, MicIcon, SaveIcon, HistoryIcon, "🔒", "🔓", "🔍", "📝", "💭", "⏳", "🎚", "📌", "♻", "🔁", "◎", "🖼",
    "⏩", "↻", "⤒", "⤓", "✎", "📄", "↓" -> "Chat"
    "⤴", "⇥", "🐙", "🧹", "📚", "📁", "🌐", "📟", "↳" -> "Code"
    "🧊", "🎬", "◩", "✦", "🗃", "👎", "🎲", "🧷", "🌀", "🎼", "↕", "💡", "🎧", "🎵", "⛶", "‹", "›", "🏷", "👂", "🎙", "📷", "🗣", "✒" -> "Create and Gallery"
    "🐞", "✍", "🔬", "⚠", "📈" -> "Activity and log"
    "▶", "🔌", "🪙", "💬", "📜", "🔑", "⊘", "🌙" -> "Automate"
    "📊", "🎓", "🔀", "🩺", "◆", "✱", "⋯", "🏆", "🎛", "⚙" -> "Tests"
    "🙈", "📦", "📥", "📅", "🔐", "🔎", "↺", "🔄", "🧰", "🔋", "👋" -> "Settings and privacy"
    PowerIcon, Icons.Filled.Lock, "🌡", "🛡", "📡" -> "Status bar and the Tiiny"
    "✨", "🎨", "🎯", "📍", "📶", "🖥", "🗂", "🙂", "🪜", "✂", "✋", "❓", "📬", "📲", "↔", "▤", "↩" -> "Welcome tour and Start"
    else -> "Everyday buttons"
}

/** The ⓘ beside Labels: what each pictogram means. */
@Composable
internal fun PictogramLegend(onClose: () -> Unit) {
    // A Material icon or a text symbol, as the buttons use them.
    val signs = listOf<Pair<Any, String>>(
        Icons.Filled.Menu to "Sidebar: all pages",
        Icons.AutoMirrored.Filled.ArrowBack to "Back to where you were",
        Icons.AutoMirrored.Filled.ArrowForward to "Next: forward again, after going back",
        "?" to "Help for this page; amber, before a model in Test's model lists: not tested yet",
        Icons.Filled.PlayArrow to "Load a model, resume or try a download again, use a model, run a night job now, preview a web page (Code), keep going (a download, a test)",
        "■" to "Unload a model; Stop (it asks first); Interrupt on the Tiiny (a stopped answer it still writes, tap twice)",
        "⇓" to "Download, save to the phone; Pull from GitHub (Code); copy a repository here. Drawn as a cloud with an arrow; where nothing can be drawn (the shared log), the arrow ⇓ stands for it",
        "⟳" to "Update a model; Reinstall (About this model)",
        "⏸" to "Pause a download; pause a result's video; a speed test stops after this step",
        Icons.Filled.Close to "Cancel, remove, close; in a prompt's corner clear the text, beside a kept test forget it (tap twice, red the first time); in the NAS queue it asks first",
        Icons.Filled.Edit to "Edit, rename; in the chat: improve your message",
        Icons.Filled.Check to "Save; green, before a model in Test's model lists: tested already",
        Icons.Filled.Share to "Share",
        "⧉" to "Copy",
        Icons.AutoMirrored.Filled.Send to "Send",
        Icons.Filled.Search to "Search (🔍): this chat and History, Code, Automate, the log; ↑ ↓ through the matches; ✕ or Back closes it",
        Icons.Filled.MoreVert to "More actions (Code: the project's)",
        Icons.Filled.Info to "About this, what it can do; a model learnt to take 1 image: 🖼 Allow 3 images again",
        PowerIcon to "Power off the Tiiny; in the sidebar: shut the app down; ⏻ Close in its dialog: unloading the models, or keeping them loaded",
        Icons.Filled.Refresh to "Try again, check again, reload, reset to the original",
        Icons.Filled.Lock to "Unlock the Tiiny",
        Icons.Filled.Settings to "Open Settings; on Start: Start settings (order, learning from use, colours)",
        "▶" to "Run an automation now; play a sound or a result's video; start: make it (Create), run a test (Test), Next (the tour); Load anyway (fault warning)",
        "🔌" to "Test a connection (email, NAS agent)",
        Icons.Filled.Delete to "Delete",
        "📈" to "Telemetry: the Tiiny's heat and load over time, read by the NAS agent (Activity)",
        "📊" to "Statistics: decision, speed and quality tests with chat speeds and waits (Test), load ahead (Settings), the Tiiny's own request counts (Activity), a model's own statistics (Models, beside ✎)",
        "🎓" to "Test: the quality test (and Student mode in Chat)",
        "⚡" to "The fast helper model (Test), switched on or off in the chat's options",
        "🔀" to "The decision test and the decision model (Test → Decision test); Easy questions to the helper",
        "🩺" to "The system test: every connection and setting checked at once (Test → System test; also offered after an error)",
        "◆" to "A quality grade answered only with twice the room to think",
        "✱" to "A quality grade answered without thinking (its thinking ran out of room twice)",
        "⋯" to "A quality grade for an answer that stopped at the task's length limit and was graded as it was",
        "🌙" to "Tonight: into the NAS's night queue (Settings → Night shift); greyed without the NAS agent or the night shift, a tap says which. With a number in the status bar (shown while the NAS agent is set up, also 🌙 0): jobs on the NAS (tap for the queue, the agent and the night shift)",
        "🛡" to "The VPN: in the status bar it's on (tap to switch it off); set it up, allow it, turn it on or off",
        "🕘" to "Load ahead: the model you usually use around now",
        "⚠" to "A problem, or an NPU fault (Activity → NPU faults); Test: warn again for every pair; a red button's second tap (Really …?)",
        HistoryIcon to "History: earlier chats, past speed tests",
        Icons.Filled.Add to "New chat; Create a project, add an account; beside the message (Chat, Code): attach an image or a file",
        MicIcon to "Dictate a message (needs a Transcribe (ASR) model)",
        SaveIcon to "Chat: green, chats are saved; red, incognito",
        "🧭" to "Models: help me choose a model (asks the chat)",
        "👍" to "Recommended model (Models → 👍 at the top: the whole set, and why; beside a model: for what it's recommended; the 👍 chip: only the recommended); Good: your mark under something made",
        "👎" to "Not good: your mark under something made; counted for its model, like 👍 Good",
        "🧊" to "A 3D model: opens in the app's 3D viewer",
        "🎬" to "A video",
        "🔒" to "An encrypted chat (Chat options → Encrypt)",
        "🔓" to "Open an encrypted chat (after unlocking)",
        "🧷" to "Create: the seed is kept, so the same settings give the same result. Deleting a chat: Keep all, so what it made stays in the Gallery",
        "🌀" to "Create: a new seed each time",
        "🔍" to "Search (Chat options), Find a project (Code), Look for what can go from the Tiiny's disk (Settings → Tiiny)",
        "📝" to "Summarise (Chat options)",
        "💭" to "Thinking: a model that thinks first (Show thinking shows it)",
        "🗣" to "Said aloud: Read aloud under an answer in Chat, Read answers aloud in the chat's options, Translate's Speaking model (the line under a translation that wasn't said), Create → Voice",
        "⇄" to "Swap the languages (Translate)",
        "⇅" to "Unload & load (Models): one model out, another in",
        "⇥" to "Pull request (Code → GitHub): a branch's changes into the main branch, on github.com",
        "⏳" to "Waiting: the message goes once the Tiiny answers again, or once the test, job or answer that's running is done; Send after (Chat, Code); Keep waiting (the question before ⏩ starts something beside a running job)",
        "🔑" to "New key for the NAS agent (Automate → Connectors): a new token and certificate. Sign in: the Tiiny into your Tailscale network (Settings → Tiiny)",
        "🔋" to "Battery saver: the app checks less often",
        "👆" to "Greyed out? Tap it: it says why",
        "↗" to "Out of the app or into it: Open GitHub (Bug reporter, in the browser); shared from another app (Share → Tiiny Remote)",
        "→" to "A link: the button opens another page of the app (Open the queue, Go to job, Set up, Continue in chat)",
        "↕" to "Order: A to Z (What's new); newest or oldest first (Gallery)",
        "🎚" to "Mode (Chat options): how the chat answers",
        "📌" to "Keep chat model (Chat options): what the chat makes doesn't unload the chat model",
        "♻" to "Make more with it? (Chat): keep the image, edit or song model loaded for the next one, before the unloaded models come back",
        "🧰" to "What you have besides the Tiiny (Settings, at the top): a NAS, a VPN",
        "🐞" to "Bug reporter (Activity): a GitHub issue, opened pre-filled in your browser",
        "🪙" to "Tokens the automations used, today and in 7 days (Automate → Results)",
        "✍" to "Note (Activity, entries chosen): what you know about them, taken into account by Analyse",
        "🎼" to "Write lyrics (Create → Song)",
        "🔬" to "Analyse (Activity): your Tiiny explains the log shown, in a new chat of the project Log analysis",
        "✗" to "Fails (System test and other checks)",
        "—" to "Skipped (System test and other checks)",
        "⬆" to "Works, and an update is out (System test: the app, TiinyOS)",
        "●" to "Loaded (models)",
        "○" to "Not loaded (models)",
        "★" to "A favourite model (tap to switch); ★ first sorts them first; Keep this size (Extend the image)",
        "☆" to "Not a favourite (tap to make it one)",
        "☑" to "On (in menus); ☑ All marks every one",
        "☐" to "Off (in menus)",
        "▸" to "Folded (tap the title); in a menu: more inside; after a word in a line of text, a button (\"helper off ▸\" loads the helper)",
        "▾" to "Unfolded (tap the title); a panel closed (tap to open it)",
        "▴" to "A panel open (tap to close it), e.g. the statistics",
        "▼" to "A table sorted by this column, falling (tap the column title to switch)",
        "▲" to "A table sorted by this column, rising",
        "◂" to "Back (in a menu: to the menu before)",
        "◩" to "Transparent background (Create: an image without one)",
        "▫" to "A model of a kind without its own sign",
        "🙈" to "Hide in recent apps (Settings → Privacy and backup)",
        "🔁" to "Another model: an answer's question asked of a model you pick (its answer comes at the end, named)",
        "↺" to "Back to the standard: Settings' sections A–Z again (after you dragged them; long-press a title to drag it); a Sampling value back to the long-task one (Models → ⓘ)",
        "🔄" to "Restart the Tiiny (Settings → Tiiny)",
        "📥" to "Bring in: Import images from the phone (Gallery), Restore a backup (Settings → Privacy and backup)",
        "◎" to "Full size: a chat image kept as it is (the others shrink to ${ChatImages.SMALL} px once you send the next message)",
        "🖼" to "Photos: images from the phone; a message's images (tap one to attach it again)",
        "✨" to "Start: what you can do, as tasks",
        "🏆" to "Statistics: the best of a column (fastest, quickest, best grade); Recommended models: the pick your own tests put first",
        "✦" to "The Tiiny's AI writes it anew: improve a prompt, review the recommendations, a new Quality set",
        "🔎" to "Find (Settings: the Tiiny on your Wi-Fi)",
        "📦" to "Back up now (Settings → Privacy and backup)",
        "🔐" to "Settings → Privacy and backup: a new backup password, for the weekly backup",
        "📜" to "A set-up guide, with what it sets up beside it (Automate → Connectors: IMAP, Proton, iCal, NAS, ntfy, temperatures; Settings: SearXNG)",
        "⊘" to "Revoke or forget: the calendar access, a pinned certificate (Automate → Connectors); a site allowed for chats or previews (Settings → Privacy and backup); what Start learnt from use (Start settings); unload the other model first (fault warning). Phone: Tailscale off: a trial, asks the Tailscale app on this phone to switch its VPN off (Settings → Tiiny)",
        "∞" to "Always: allow a site for every chat (the 🌐 question; ✓ This chat allows it for that chat only)",
        "🌐" to "Code → Preview: open the page in Chrome; a chat asks before reading a site outside its results (Settings → Privacy and backup: the sites allowed)",
        "🎛" to "Temperature test: Apply temperature settings; in its model list, a model the split works for",
        "🌡" to "The Tiiny's hottest sensor (status bar; read by the NAS agent, Connectors → Set up temperatures)",
        "🔔" to "Alerts: heat above its mark, the NPU above or below its own for a set time (Settings → In the background); in 📈 Telemetry, the time each lasted",
        "🗃" to "Copies the Tiiny keeps of texts and chats (Chat's history, Create, Gallery)",
        "↩" to "Back (the tour)",
        "✎" to "Change an image (Create, Start); Edit and ask again (the newest question, Chat and Code)",
        "✒" to "Vectorise: an image redrawn as an editable drawing, SVG (Create, Gallery, Start)",
        "💬" to "A chat model (model lists and menus); Continue in chat (Automate's results). The Chat page and Send have the paper plane",
        "🎲" to "Roll: a new random seed or example",
        "💡" to "An example to start from",
        "🎧" to "Audio (Create)",
        "🔇" to "A result's video plays silent: tap for its sound",
        "🔊" to "A result's video plays with sound: tap to silence it",
        "🎵" to "Continue a song to its full length",
        "⛶" to "Full view of a result",
        "⤴" to "Push to GitHub (Code)",
        "🧹" to "Clear this conversation (Code; asks first), what you drew (Edit a part of an image), or the preview's console (Code); Clean up the Tiiny's disk (Models, beside the free space; asks first)",
        "📟" to "Console (Code's preview): what the page's JavaScript wrote, errors with file and line",
        "↳" to "To the request (Code's preview): the console's errors into the request box",
        "📷" to "Camera: take a photo (Chat, Code, Create, Translate)",
        "👁" to "Show or hide (a password, a token)",
        "👋" to "The welcome tour again (Settings, at the bottom). Sign out: the Tiiny out of your Tailscale network (Settings → Tiiny)",
        "📡" to "Switch on: remote access to the Tiiny over Tailscale (Settings → Tiiny)",
        "‹" to "Previous (in the full view)",
        "›" to "Next (in the full view)",
        "✓" to "OK, Done, Works (checks); Don't warn again for this pair (fault warning)",
        "🏷" to "Suggest tags (Create → Song); Classification",
        "👂" to "Auto-transcribe a voice recording (Create → Voice); Transcribe",
        "🎙" to "A voice you saved (Create → Voice)",
        "📄" to "File(s): attach (Chat, Code), read or translate (Create, Translate), a new file (Code), a document on Start",
        "⚙" to "Keep it loaded (Test → Decision test); settings of a part",
        // The welcome tour's and What's new's topics, one sign each (5.8.22: all in one row stacked into a tall column).
        "🎨" to "Tour: your look (Settings → Display)",
        "🎯" to "Tour: Always ready (Settings → In the background)",
        "🐙" to "GitHub (Code): copy a repository, ⇓ Pull, ⤴ Push",
        "📍" to "Tour: where to find it",
        "📶" to "Tour: Stay connected and In the background (Settings). Try over Tailscale: ask the Tiiny once at its Tailscale address (Settings → Tiiny)",
        "🖥" to "Tour: Display (Settings)",
        "🗂" to "Tour: choose what (Create), filter and search (Gallery), what to translate",
        "🙂" to "Tour: characters (Create → Image)",
        "🪜" to "Tour: the quality test's three levels",
        "✂" to "Tour: quick edits (Create → Image → Edit)",
        "✋" to "Tour: your order (Start: long-press and drag)",
        "❓" to "Help on every page (the ? beside the title)",
        "📬" to "Tour: results (Automate)",
        "📲" to "Tour: quick ways in (app icon, widgets, sharing). Phone: Tailscale on: a trial, asks the Tailscale app on this phone to switch its VPN on (Settings → Tiiny)",
        "↔" to "Tour: open and browse (Gallery)",
        "▤" to "Tour: the status bar",
        "↑" to "Move up; sort direction; the previous search match",
        "↓" to "Move down; sort direction; the next search match",
        "⏩" to "Answer now, beside the thinking: the thinking stops and the model answers from it (Chat, Code, a chat job on the NAS); Send now, Start now, Translate now: don't wait for what's running (asks first: it may time out, and slows that work)",
        "↻" to "Again with more room: a cut-off or early answer once more, with twice the room (Chat, Code). With pictograms only it shows as ↻ ×2, and Ask again as plain ↻. Make room: a model the Tiiny dropped on a nearly full NPU is let in first; another makes way and is loaded back (the window that says so)",
        "⤒" to "Up a long page: one message, entry or result; twice quickly, to the top (bottom right in Chat, Code, the log, Translate, results, Automate, the models; in Translate in the text box until there is a translation)",
        "⤓" to "Down a long page: one message, entry or result; twice quickly, to the end (bottom right, beside ⤒)",
        "↶" to "Undo: a delete (the bar at the bottom), a Code round (Build or ⇓ Pull), a changed or deleted automation, a removed project file, an edited question",
        "📚" to "A big file (Code): the model reads it in parts",
        "📁" to "Code's projects; a chat's project (its name above the message); a folder in the Gallery",
        "💻" to "Your Code projects, in the Gallery",
        "📅" to "Back up weekly by itself (Settings → Privacy and backup)",
    )
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("What the pictograms mean") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                val meaning = mapOf(
                    "Chat" to "Chat model",
                    "Thinks" to "Can think before answering (can be switched off); in the chat: thinking on (how deep: the Thinking slider)",
                    "Always thinks" to "Always thinks before answering",
                    "Makes things" to "Can use the chat's tools (images, speech, songs…); in the chat: tools on",
                    "Sees images" to "Understands images you attach",
                    "MoE" to "Mixture of experts: writes much faster than its size suggests",
                    "Main chat model" to "The chat's main model (when a helper is loaded)",
                    "Helper" to "The fast helper model",
                    "working" to "Working on something right now (tap: what, for whom, how long)",
                    "Web search" to "Web search: in the chat (on), and for agents",
                    "Suggestions" to "Chat: follow-up suggestions on",
                    "Decision" to "Decision model (d3-lite): with Thinking on Auto, how deeply to think; easy questions to the helper",
                    "Socratic" to "Chat: Socratic mode (guides with questions)",
                    "Student" to "Chat: Student mode (teaches step by step)",
                    "Translates" to "Translates well: the best three of Test → Translate test (every chat model until it has run); also the Translate page",
                    "Coding" to "Good at code (made for it, or 20B parameters or more); also Models → Types → Coding",
                    "Automate" to "Automate: agents and processes",
                )
                // Grouped by topic, the topics A to Z (5.8.22: one long list of every sign was hard to find anything in).
                @Composable fun Heading(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
                @Composable fun SignRow(sign: Any, what: String) = Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(36.dp)) {
                        if (sign is androidx.compose.ui.graphics.vector.ImageVector) Icon(sign, null, Modifier.size(18.dp)) else Text(sign.toString(), maxLines = 1, softWrap = false)
                    }
                    Text(what, style = MaterialTheme.typography.bodyMedium)
                }
                val byTopic = signs.groupBy { (sign, _) -> legendTopic(sign) }
                val topics = (byTopic.keys + listOf("Create and Gallery", "Model types", "Models", "Pages")).distinct().sorted()
                for (t in topics) {
                    Heading(t)
                    when (t) {
                        "Models" -> for ((word, what) in meaning) Row(verticalAlignment = Alignment.CenterVertically) {
                            SignText(TAG_ICONS[word] ?: "", modifier = Modifier.width(36.dp))
                            Text(what, style = MaterialTheme.typography.bodyMedium)
                        }
                        "Create and Gallery" -> for (c in CATEGORIES) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.icon, modifier = Modifier.width(36.dp))
                            SignText(c.label + ": " + galleryTools(c, true).joinToString(", ") { tt -> CHOICES[tt]?.let { (i, w) -> if (i.isEmpty()) w else "$i $w" } ?: tt },
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        "Model types" -> for (ty in listOf("ASR", "Image-Text-to-Text", "Image-to-3D", "Image-to-Image", "Image-to-Text", "Image-to-Video", "Music Generation",
                            "Text Classification", "Text Embedding", "Text Generation", "Text Reranking", "Text-to-3D", "Text-to-Image", "Text-to-Speech",
                            "Text-to-Video", "Translation").sortedBy { modelType(it).lowercase() }) Row(verticalAlignment = Alignment.CenterVertically) {
                            SignText(typeIcon(ty), modifier = Modifier.width(36.dp))
                            Text(modelType(ty), style = MaterialTheme.typography.bodyMedium)
                        }
                        "Pages" -> for ((icon, what) in listOf(GalleryIcon to "Gallery: everything made; pick from it (Chat, Code, Create, Translate)", TranslateIcon to "Translate: text, photos, speech",
                            AutomationIcon to "Automate: $SIGN_AGENT agents, $SIGN_PROCESS processes", CodeIcon to "Code: 💬 ask, 🛠 build, 🎓 learn")) Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(36.dp)) { Icon(icon, null, Modifier.size(18.dp)) }
                            SignText(what, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    for ((sign, what) in byTopic[t].orEmpty()) SignRow(sign, what)
                }
            }
        },
        confirmButton = {},
    )
}


@Composable
internal fun SettingsScreen(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    // Display changes save at once; they shouldn't reset what is being typed in the other fields.
    val formKey = cur.copy(layout = "", uiScale = "", textScale = "", enterSends = true, keepRunning = false, notifyDone = false, labels = "", helperModel = "", dailyUpdateCheck = false, speedRuns = 1, autoAsksHelper = false, easyToHelper = false, helperOn = true, autoHelper = false, decisionModel = "", keepPicks = emptyMap(), nightShift = false, nightFrom = 1, nightTo = 6, loadAhead = "", stayConnected = false, keepAsr = false, keepOcr = false, keepEmbed = false, keepRerank = false, keepTts = false, keepDecide = false, startScreen = "", navOrder = "", theme = "", style = "", lineIcons = false, lineColour = false, designedFonts = false, oneFace = false, quietStatus = false, explanations = true, showRecs = true, appLock = false, lockAfter = 0, hideRecents = false)
    var url by rememberDraft(formKey, "settings.url") { cur.tiinyUrl }
    var urlAlt by rememberDraft(formKey, "settings.urlAlt") { cur.tiinyUrlAlt }
    var prefer by rememberDraft(formKey, "settings.prefer") { cur.tiinyPrefer }
    var key by rememberDraft(formKey, "settings.key") { cur.apiKey }
    var host by rememberDraft(formKey, "settings.host") { cur.nasHost }
    var port by rememberDraft(formKey, "settings.port") { cur.nasPort.toString() }
    var user by rememberDraft(formKey, "settings.user") { cur.nasUser }
    var pw by rememberDraft(formKey, "settings.pw") { cur.nasPassword }
    var auto by rememberDraft(formKey, "settings.auto") { cur.autoUnlock }
    var cmd by rememberDraft(formKey, "settings.cmd") { cur.unlockCommand }
    var tpw by rememberDraft(formKey, "settings.tpw") { cur.tiinyPassword }
    var tunnel by rememberDraft(formKey, "settings.tunnel") { cur.wgTunnel }
    var autoVpn by rememberDraft(formKey, "settings.autoVpn") { cur.autoVpn }
    var offHome by rememberDraft(formKey, "settings.offHome") { cur.vpnOffAtHome }
    var searx by rememberDraft(formKey, "settings.searx") { cur.searxUrl }
    var searxTest by remember { mutableStateOf<String?>(null) }
    var searchMode by rememberDraft(formKey, "settings.searchMode") { cur.searchMode }
    var tavily by rememberDraft(formKey, "settings.tavily") { cur.tavilyKey }
    val scope = rememberCoroutineScope()

    // From the saved settings: fields this form doesn't show (speed test runs, helper options…) are kept as they are.
    fun current() = cur.copy(
        tiinyUrl = url.trim(),
        tiinyUrlAlt = urlAlt.trim(),
        // The preference names one of the two addresses: one that was typed over since is no preference any more.
        tiinyPrefer = prefer.trim().takeIf { p -> p.isNotEmpty() && listOf(url, urlAlt).any { it.isNotBlank() && TiinyApi.normalize(it) == TiinyApi.normalize(p) } }.orEmpty(),
        apiKey = key.trim(),
        nasHost = host.trim(),
        nasPort = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: 22,
        nasUser = user.trim(),
        nasPassword = pw,
        unlockCommand = cmd.ifBlank { DEFAULT_UNLOCK_COMMAND },
        autoUnlock = auto,
        tiinyPassword = tpw,
        wgTunnel = tunnel.trim(),
        autoVpn = autoVpn,
        vpnOffAtHome = offHome,
        searxUrl = searx.trim(),
        searchMode = searchMode,
        tavilyKey = tavily.trim(),
        helperModel = cur.helperModel,
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.section),
    ) {
        // Each part folds, with a line of where it stands, so the page can be scanned (open or folded is kept).
        // Hoisted from between the sections (they can be put in any order now).
        val bgCtx = LocalContext.current
        // Android 13+ (here, for both In the background and App updates) asks before an app may show notifications: asked when you turn either option on.
        val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        fun askIfNeeded() {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(bgCtx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val keptN = listOf(cur.keepAsr, cur.keepOcr, cur.keepEmbed, cur.keepRerank, cur.keepTts, cur.keepDecide).count { it }
        // "Keep it loaded" in Test → Decision test opens and scrolls here.
        val readyAt = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
        val readyFocus by Nav.focus.collectAsState()
        LaunchedEffect(readyFocus) {
            if (readyFocus == "ready") {
                kotlinx.coroutines.delay(350)
                readyAt.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 100_000f))
                Nav.focus.value = null
            }
        }
        // The VPN tile, when the VPN isn't set up yet, opens here.
        val vpnAt = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
        var vpnOpen by remember { mutableStateOf(false) }
        LaunchedEffect(readyFocus) {
            if (readyFocus == "vpn") {
                vpnOpen = true
                kotlinx.coroutines.delay(350)
                vpnAt.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 100_000f))
                Nav.focus.value = null
            }
        }
        // "Open the queue →" (after 🌙 Tonight) scrolls here.
        val nightAt = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
        val focus by Nav.focus.collectAsState()
        LaunchedEffect(focus) {
            if (focus == "night") {
                kotlinx.coroutines.delay(350)
                // A rect taller than the screen, starting at the heading: the page scrolls until the heading is at the top
                // (as far as the page goes), so the queue under it shows too.
                nightAt.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 100_000f))
                Nav.focus.value = null
            }
        }
        val ctx = LocalContext.current
        val version = remember { AppUpdate.installed(ctx) }
        val secDisplay: @Composable () -> Unit = {
            Fold("set_display", "Display", listOf(LAYOUTS.firstOrNull { it.first == cur.layout }?.second, Look.STYLES.firstOrNull { it.first == cur.style }?.second, "text " + (TEXT_SCALES.firstOrNull { it.first == cur.textScale }?.second ?: "normal")).filterNotNull().joinToString(" · "), open = false) {
            // A–Z by name (a hint stays under its setting).
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Enter key sends messages in Chat and Code (Shift+Enter for a new line), for the hardware keyboard", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Space.section))
                Switch(checked = cur.enterSends, onCheckedChange = { vm.setDisplay(cur.copy(enterSends = it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Explanations: the grey lines that explain a screen (off: only \"?\" explains; warnings stay)", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Space.section))
                Switch(checked = cur.explanations, onCheckedChange = { vm.setDisplay(cur.copy(explanations = it)) })
            }
            var legend by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SettingDropdown("Labels", LABEL_STYLES, cur.labels) { vm.setDisplay(cur.copy(labels = it)) }
                }
                IconButton(onClick = { legend = true }, modifier = Modifier.hint("What the pictograms mean")) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the pictograms mean", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (legend) PictogramLegend { legend = false }
            SettingDropdown("Layout", LAYOUTS, cur.layout) { vm.setDisplay(cur.copy(layout = it)) }
            Explain("Square: sections in the ☰ sidebar, a slim top bar and the chat options on one line: more room for content.")
            SettingDropdown("Mode", THEMES, cur.theme) { vm.setDisplay(cur.copy(theme = it)) }
            SettingDropdown(
                "Pictograms",
                listOf("emoji" to "Emoji", "lines_colour" to "Lines, coloured", "lines_style" to "Lines, plain"),
                if (!cur.lineIcons) "emoji" else if (cur.lineColour) "lines_colour" else "lines_style",
            ) { vm.setDisplay(cur.copy(lineIcons = it != "emoji", lineColour = it == "lines_colour")) }
            SettingDropdown("Recommended models", listOf("hidden" to "Hidden", "shown" to "Shown 👍"), if (cur.showRecs) "shown" else "hidden") {
                vm.setDisplay(cur.copy(showRecs = it == "shown"))
            }
            SettingDropdown("Size of everything", UI_SCALES, cur.uiScale) { vm.setDisplay(cur.copy(uiScale = it)) }
            SettingDropdown("Status bar", listOf("quiet" to "Quiet", "standard" to "Standard"), if (cur.quietStatus) "quiet" else "standard") {
                vm.setDisplay(cur.copy(quietStatus = it == "quiet"))
            }
            SettingDropdown("Style", Look.STYLES, cur.style) { vm.setDisplay(cur.copy(style = it)) }
            SettingDropdown("Text size", TEXT_SCALES, cur.textScale) { vm.setDisplay(cur.copy(textScale = it)) }
            SettingDropdown("Typefaces", Look.TYPEFACES, if (!cur.designedFonts) "system" else if (cur.oneFace) "one" else "pair") {
                vm.setDisplay(cur.copy(designedFonts = it != "system", oneFace = it == "one"))
            }

            }
        }
        val secTiiny: @Composable () -> Unit = {
            Fold("set_tiiny", "Tiiny", cur.tiinyUrl.ifBlank { "No address yet" } + if (cur.apiKey.isBlank()) " · no API key" else "", open = false) {
            // Find the Tiiny on the home Wi-Fi (🔎, left of the address) instead of typing its address.
            val findCtx = LocalContext.current
            val findScope = rememberCoroutineScope()
            var finding by remember { mutableStateOf<Float?>(null) }
            var found by remember { mutableStateOf<List<String>?>(null) }
            var findNote by remember { mutableStateOf<String?>(null) }
            var findSecond by remember { mutableStateOf(false) }
            // One search for both fields: the first takes what answers; the second only an address that isn't the first.
            fun look(second: Boolean) {
                findNote = null; found = null; finding = 0f; findSecond = second
                findScope.launch {
                    try {
                        val first = url.trim().takeIf { it.isNotEmpty() }?.let { TiinyApi.normalize(it) }
                        fun mine(l: List<String>) = if (second) l.filter { TiinyApi.normalize(it) != first } else l
                        val hits = mine(Discover.find(findCtx) { finding = it })
                        val maybe = mine(Discover.maybe)
                        found = hits.ifEmpty { maybe }
                        fun fill(a: String) { if (second) urlAlt = a else url = a }
                        when (hits.size) {
                            0 -> findNote = when (maybe.size) {
                                0 -> if (second) "On this Wi-Fi the Tiiny shows at no other address than the first. Its second one is in another network (its cable's, or another Wi-Fi): type it in, or look again with the phone in that network."
                                else "No Tiiny answered on this Wi-Fi. Is it on, and on the same network?"
                                1 -> { fill(maybe[0]); "Maybe the Tiiny: ${maybe[0]} (it wants the API key; filled in, Save to try it)." }
                                else -> "These may be the Tiiny (they want the API key): pick one, then Save to try it."
                            }
                            1 -> { fill(hits[0]); findNote = "Found: ${hits[0]} (filled in; Save to keep it)." }
                            else -> findNote = "Several found: pick one."
                        }
                    } catch (e: Exception) {
                        findNote = e.message
                    } finally {
                        finding = null
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = finding == null, onClick = { look(false) }, modifier = Modifier.whyOff(off((finding != null) to "Looking already…")).hint("Find the Tiiny on my Wi-Fi")) { Text("🔎", fontSize = 20.sp, modifier = Modifier.semantics { contentDescription = "Find the Tiiny on my Wi-Fi" }) }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Tiiny address") },
                    placeholder = { Text("http://192.168.x.x") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = finding == null, onClick = { look(true) }, modifier = Modifier.whyOff(off((finding != null) to "Looking already…")).hint("Find the Tiiny's second address on my Wi-Fi: one that isn't the first")) { Text("🔎", fontSize = 20.sp, modifier = Modifier.semantics { contentDescription = "Find the Tiiny's second address on my Wi-Fi" }) }
                OutlinedTextField(
                    value = urlAlt,
                    onValueChange = { urlAlt = it },
                    label = { Text("Second address (optional)") },
                    placeholder = { Text("http://192.168.x.x") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            finding?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            findNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            found?.takeIf { it.size > 1 }?.let { hits -> Row { for (h in hits) TextButton(onClick = { if (findSecond) urlAlt = h else url = h }, modifier = Modifier.hint("Use this address for the Tiiny")) { Text(h.removePrefix("http://")) } } }
            // Both set: which one to go back to when it answers again (5.8.44). The app can't tell cable from Wi-Fi.
            if (url.isNotBlank() && urlAlt.isNotBlank() && TiinyApi.normalize(url) != TiinyApi.normalize(urlAlt)) {
                Text("Prefer", style = MaterialTheme.typography.labelMedium)
                val chosen = listOf(url, urlAlt).firstOrNull { prefer.isNotBlank() && TiinyApi.normalize(it) == TiinyApi.normalize(prefer) }.orEmpty()
                Chips(listOf("" to "Whichever answers", url to Moved.hostOf(url), urlAlt to Moved.hostOf(urlAlt)), chosen) { prefer = it }
                Explain("Prefer: with one of the two chosen (the cable's, say), the app goes back to it as soon as it answers again; it asks every 5 minutes and not while something is being made. \"Whichever answers\" stays where it is until that one fails.")
            }
            // The Tiiny is being moved to another network and the second address is still in the old one.
            Moved.altInNewNet(url, urlAlt, cur.tiinyUrl)?.let { moved ->
                Text("The second address is still in the network the first one had.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { urlAlt = moved }) { BtnLabel("Move it: ${Moved.hostOf(moved)}", symbol = SIGN_REFRESH, tag = Moved.hostOf(moved), note = "Put the second address into the first one's network, with the same last number; check it against the Tiiny's own before you save") }
            }
            Explain("Second address: a Tiiny on Wi-Fi and on a network cable has two addresses. They may be in two different networks (a Wi-Fi router of its own behind the firewall); a Wi-Fi with either address counts as home. When the first doesn't answer and the second does, with the same API key, the app (and the NAS agent) uses the second and exchanges the two here. At home with a VPN still on, an address in this Wi-Fi's own range that the VPN doesn't reach is asked over the Wi-Fi itself, past the VPN. 🔎 beside it looks for an address on this Wi-Fi that isn't the first.")
            SecretField(key, { key = it }, "API key (TiinyOS → Settings → API Key)")
            // A newer TiinyOS on offer (5.8.131): looked for when this section opens, and once a day by itself.
            val osOffer by OsUpdate.offer.collectAsState()
            LaunchedEffect(cur.tiinyUrl, cur.apiKey) {
                if (cur.tiinyConfigured) withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { OsUpdate.check(DeviceClient(cur.tiinyUrl, cur.apiKey)) } }
            }
            osOffer?.let { o ->
                Text(OsUpdate.said(o), style = MaterialTheme.typography.bodySmall)
                if (o.notes.isNotEmpty()) Text(o.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Restart and power off: in the Tiiny's own section, beside its address and key.
            var powerAsk by remember { mutableStateOf<Boolean?>(null) } // true: restart, false: power off
            val tiinyOn = s.device == DeviceState.ONLINE
            Row(verticalAlignment = Alignment.CenterVertically) {
                // A–Z: Power off, Restart.
                OutlinedButton(
                    onClick = { powerAsk = false },
                    enabled = tiinyOn, modifier = Modifier.whyOff(off(!tiinyOn to WhyOff.TIINY)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { BtnLabel("Power off", PowerIcon, note = "Shut the Tiiny down; its power button starts it again. Asks first") }
                Spacer(Modifier.width(Space.gap))
                OutlinedButton(onClick = { powerAsk = true }, enabled = tiinyOn, modifier = Modifier.whyOff(off(!tiinyOn to WhyOff.TIINY))) { BtnLabel("Restart", symbol = "🔄", note = "Restart the Tiiny; its models are unloaded. Asks first") }
            }
            Explain("Both unload the models and stop what's running. After a restart it's locked until unlocked (by the app itself where Unlocking after a restart is set up for it); after power off, its power button starts it again.")
            TailscaleCard(s)
            powerAsk?.let { restart ->
                val running = s.models.any { it.busy } || s.downloads.isNotEmpty()
                ScaledAlertDialog(
                    onDismissRequest = { powerAsk = null },
                    title = { Text(if (restart) "Restart the Tiiny?" else "Power off the Tiiny?") },
                    text = {
                        Text(
                            (if (running) "Something is still running on it (a model at work or a download): it will be stopped. " else "") +
                                if (restart) "The loaded models are unloaded. It's back in a few minutes, locked until unlocked" +
                                    (if (cur.autoUnlock && vm.canUnlock(cur)) " (the app does that by itself, as set under Unlocking after a restart)." else ": unlock it on the Activity page.")
                                else "The loaded models are unloaded and it switches off in about 10 seconds. " +
                                    "To switch it on again, press the power button on the Tiiny.",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { vm.power(restart); powerAsk = null }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            // buttons A–Z: one button, with one of two words.
                            if (restart) BtnLabel("Restart", symbol = "🔄", note = "Restart it now") else BtnLabel("Power off", PowerIcon, note = "Shut it down now")
                        }
                    },
                    dismissButton = { TextButton(onClick = { powerAsk = null }) { BtnLabel("Keep it on", symbol = "✕", note = "Nothing happens to the Tiiny") } },
                )
            }

            // Everything about reaching the Tiiny together: its address and power, unlocking it, WireGuard from away.
            // A Save in every section with fields (5.8.22: only "Unlocking after a restart" had one; edits elsewhere were lost).
            if (current() != cur) Button(onClick = { vm.saveSettings(current()) }, modifier = Modifier.fillMaxWidth()) { BtnLabel("Save", symbol = "✓", note = "Keep what you changed in this section") }
            }
        }
        val secUnlock: @Composable () -> Unit = {
            Fold("set_unlock", "Unlocking after a restart", (if (cur.tiinyPassword.isNotBlank()) "Tiiny password saved" else "No Tiiny password") + (if (cur.nasHost.isNotBlank()) " · NAS fallback ${cur.nasHost}" else ""), open = false) {
            SecretField(tpw, { tpw = it }, "Tiiny password (the one tiiny login asks for)")
            Explain("Used to unlock the Tiiny directly. It goes only to the Tiiny and is stored encrypted on this phone.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unlock automatically when the Tiiny is locked (at home or through WireGuard)", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Space.section))
                Switch(checked = auto, onCheckedChange = { auto = it })
            }
            DangerButton("Forget saved Tiiny login key", onClick = { vm.forgetTiinyLogin() }, twice = true, note = "The next unlock logs in with the password again; tap twice")
            // The NAS fallback belongs to unlocking: right under it.
            Text("NAS, as a fallback for unlocking", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("NAS address") },
                placeholder = { Text("192.168.x.x") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                value = port,
                onValueChange = { v -> port = v.filter { it.isDigit() }.take(5) },
                label = { Text("SSH port") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text("NAS username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SecretField(pw, { pw = it }, "NAS password")
            OutlinedTextField(
                value = cmd,
                onValueChange = { cmd = it },
                label = { Text("Unlock command") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            TextButton(onClick = { cmd = DEFAULT_UNLOCK_COMMAND }) { BtnLabel("Reset unlock command", symbol = SIGN_REFRESH, note = "Put the standard command back") }

            if (current() != cur) Button(onClick = { vm.saveSettings(current()) }, modifier = Modifier.fillMaxWidth()) { BtnLabel("Save", symbol = "✓", note = "Keep what you changed in this section") }
            OutlinedButton(
                onClick = {
                    vm.saveSettings(current())
                    vm.testNas()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { BtnLabel("Save and test", symbol = "🔌", note = "Save, then log in to the NAS and look for the Tiiny CLI") }
            DangerButton("Forget saved NAS key", onClick = { vm.forgetHostKey() }, twice = true, note = "Only after setting the NAS up anew: the next login trusts its new key; tap twice")

            }
        }
        val secVpn: @Composable () -> Unit = {
            Fold("set_vpn", "WireGuard VPN", if (cur.wgTunnel.isBlank()) "No tunnel set" else "Tunnel ${cur.wgTunnel}" + (if (cur.autoVpn) " · switches by itself" else ""), open = false,
                modifier = Modifier.bringIntoViewRequester(vpnAt), openNow = vpnOpen) {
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
                DangerButton("Forget the learnt address", onClick = { vm.forgetWireGuard("you asked") }, twice = true, symbol = "⌫",
                    note = "Forget which VPN address is WireGuard's; learnt again when the app next switches the VPN on away from home. Tap twice")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Switch the VPN on automatically when I'm away from home (or the Tiiny can't be reached)", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Space.section))
                Switch(checked = autoVpn, onCheckedChange = { autoVpn = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("…and off again when I'm back on my home network", modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Space.section))
                Switch(checked = offHome, onCheckedChange = { offHome = it }, enabled = autoVpn, modifier = Modifier.whyOff(off(!autoVpn to "Switch on \"Switch the VPN on automatically\" first.")))
            }
            Explain("Home is recognised by your Wi-Fi having the Tiiny's address range (e.g. 192.168.3.x) and being the network " +
                    "the app remembers as home; no location access is needed. Another Wi-Fi with the same addresses (a hotel, a café) " +
                    "is asked about once (\"Is this home?\"): until you answer, nothing is sent to the Tiiny's address there and the VPN " +
                    "is left as it is. Automatic switching runs while this app is open, within seconds of the Wi-Fi coming or going, and pauses for 10 minutes after " +
                    "you switch the VPN yourself.")
            // A "No" to "Is this home?" can be taken back here: the question then comes again on that Wi-Fi.
            val homeCtx = androidx.compose.ui.platform.LocalContext.current
            var deniedHere by remember { mutableStateOf(runCatching { Vpn.homeSeen(homeCtx, cur.tiinyUrl, cur.tiinyUrlAlt) == Vpn.HomeSeen.DENIED }.getOrDefault(false)) }
            if (deniedHere) TextButton(onClick = { Vpn.forgetNotHome(homeCtx); deniedHere = false; vm.refreshNow() }) {
                BtnLabel("Ask again: is this home?", symbol = SIGN_REFRESH, note = "You said this Wi-Fi isn't home; this takes that back, and the question comes again")
            }

            // A Save in every section with fields (5.8.22: only "Unlocking after a restart" had one; edits elsewhere were lost).
            if (current() != cur) Button(onClick = { vm.saveSettings(current()) }, modifier = Modifier.fillMaxWidth()) { BtnLabel("Save", symbol = "✓", note = "Keep what you changed in this section") }
            }
        }
        val secSearch: @Composable () -> Unit = {
            Fold("set_search", "Web search", if (cur.searxUrl.isNotBlank()) "SearXNG ${cur.searxUrl}" else "No SearXNG: other search engines from the phone", open = false) {
            OutlinedTextField(
                value = searx,
                onValueChange = { searx = it; searxTest = null },
                label = { Text("SearXNG address") },
                placeholder = { Text("http://192.168.x.x:8888") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Explain("Lets chat models search the web and read pages (\"Web search\" on the Chat page). Pages are always opened by this phone.")
            var searxGuide by remember { mutableStateOf(false) }
            TextButton(onClick = { searxGuide = true }) { BtnLabel("Set up SearXNG", symbol = "📜", tag = "SearXNG", note = "Step by step: your own search service on the NAS") }
            if (searxGuide) TerminalGuide(
                "SearXNG from the terminal", SEARX_STEPS,
                "Keep port 8888 on your home network (don't forward it on the router); away from home the app reaches it through WireGuard.",
            ) { searxGuide = false }
            Text("Search with", style = MaterialTheme.typography.labelLarge)
            for ((v, label) in listOf(
                // A to Z (5.8.112).
                "searx" to "Only SearXNG",
                "phone" to "Only the phone",
                "auto" to "SearXNG, else phone",
            )) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    RadioButton(selected = searchMode == v, onClick = { searchMode = v; searxTest = null })
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (searchMode != "searx") {
                SecretField(tavily, { tavily = it; searxTest = null }, "Tavily API key (optional)")
                Explain("With a Tavily key (from tavily.com) the phone searches there; without, Bing, DuckDuckGo, then Wikipedia. News: Google News and Bing News. The log shows which one answered.")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    searxTest = "Searching…"
                    val cfg = current()
                    scope.launch {
                        searxTest = try {
                            val found = withContext(Dispatchers.IO) { WebSearch.search(cfg, "Tiiny AI", 3) }
                            if (found.hits.isEmpty()) "Reachable, but no results came back." else "Works via ${found.via}: ${found.hits.size} results, e.g. ${found.hits.first().title}" +
                                // On Auto, a SearXNG that gave nothing is said, not hidden behind the phone's search.
                                (found.skipped.firstOrNull { it.startsWith("SearXNG") }?.let { "\n(Not via $it)" } ?: "")
                        } catch (e: Exception) {
                            e.message ?: e.toString()
                        }
                    }
                }) { BtnLabel("Test search", symbol = "🔍", note = "Run one search with these settings and say where it came from") }
            }
            searxTest?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            // A Save in every section with fields (5.8.22: only "Unlocking after a restart" had one; edits elsewhere were lost).
            if (current() != cur) Button(onClick = { vm.saveSettings(current()) }, modifier = Modifier.fillMaxWidth()) { BtnLabel("Save", symbol = "✓", note = "Keep what you changed in this section") }
            }
        }
        val secBackground: @Composable () -> Unit = {
            Fold("set_background", "In the background", listOfNotNull(
                "connected".takeIf { cur.stayConnected }, "keeps working".takeIf { cur.keepRunning }, "notifies".takeIf { cur.notifyDone },
                "load ahead: ${cur.loadAhead}".takeIf { cur.loadAhead.isNotBlank() && cur.loadAhead != "off" },
            ).joinToString(" · ").ifBlank { "All off" }, open = false) {
            // A–Z by name (the alerts' marks stay under their switch).
            // 🔔 Alerts (5.8.67; "Heat alert" before): one switch, three marks at the same height, one time for the two
            // NPU ones. A mark at its "off" end is off.
            var alerts by remember { mutableStateOf(Alerts.setup(ctx)) }
            val agentTells = remember(alerts.on) { Alerts.agentTells(ctx) }
            fun keep(a: Alerts.Setup) {
                alerts = a
                Alerts.set(ctx, a)
            }
            // The NAS agent gets the marks once they have rested for 3 s after a slider is let go or a switch flipped.
            fun send() = Alerts.sendSoon(ctx)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SignText("🔔 Alerts", style = MaterialTheme.typography.bodyLarge)
                    Explain("A notification when the Tiiny's hottest sensor goes above its mark (needs its temperatures: the NAS agent reads them), " +
                            "or when the NPU has been above or below its mark for the time set. Create warns of heat before a long job too. " + Alerts.whoWatches(agentTells))
                }
                Switch(checked = alerts.on, onCheckedChange = { keep(alerts.copy(on = it)); send(); if (it) askIfNeeded() })
            }
            if (alerts.on) {
                // No tick marks (36 of them were a row of dots): the ends say the range, the line above the value.
                @Composable
                fun Mark(title: String, low: String, high: String, value: Float, range: ClosedFloatingPointRange<Float>, onValue: (Float) -> Unit) {
                    Text(title, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(low, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.material3.Slider(
                            value = value, onValueChange = { onValue(Math.round(it).toFloat()) }, valueRange = range,
                            onValueChangeFinished = { Alerts.set(ctx, alerts); send() },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(high, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Mark("Alert: heat above ${alerts.heat} °C", "60 °C", "95 °C", alerts.heat.toFloat(), 60f..95f) { alerts = alerts.copy(heat = it.toInt()) }
                // "Above 100 %" can't happen, so the top end is off; "below 0 %" neither, so the bottom end is.
                Mark(alerts.above?.let { "Alert: NPU above $it %" } ?: "Alert: NPU above: off", "0 %", "off", (alerts.above ?: 100).toFloat(), 0f..100f) {
                    alerts = alerts.copy(above = it.toInt().takeIf { v -> v < 100 })
                }
                Mark(alerts.below?.let { "Alert: NPU below $it %" } ?: "Alert: NPU below: off", "off", "50 %", (alerts.below ?: 0).toFloat(), 0f..50f) {
                    alerts = alerts.copy(below = it.toInt().takeIf { v -> v > 0 })
                }
                if (alerts.above != null || alerts.below != null) {
                    Mark("…for ${alerts.forS} s without a break", "15 s", "600 s", alerts.forS.toFloat(), 15f..600f) {
                        // In steps of 15 s.
                        alerts = alerts.copy(forS = (Math.round(it / 15f) * 15).coerceIn(15, 600))
                    }
                    Explain("Above: told once the NPU has been over its mark that long, for work that has started. Below: told once it has been under its mark that long after it was at or over it, for work that has ended (an idle Tiiny says nothing).")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Also for my own work", style = MaterialTheme.typography.bodyMedium)
                            Explain("Off: no NPU alert for work this app or the NAS agent started, only for other programs' (Tiiny's own apps, other clients). Telemetry draws the load either way.")
                        }
                        Switch(checked = alerts.own, onCheckedChange = { keep(alerts.copy(own = it)); send() })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep working in the background", style = MaterialTheme.typography.bodyLarge)
                    Explain("Jobs, answers, tests and downloads go on when you switch away or lock the phone (quiet notification until done).")
                }
                Switch(checked = cur.keepRunning, onCheckedChange = {
                    vm.setDisplay(cur.copy(keepRunning = it))
                    if (it) askIfNeeded()
                    Background.refresh(bgCtx)
                })
            }
            LoadAheadSettings(s, vm)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notify when a job is done", style = MaterialTheme.typography.bodyLarge)
                    Explain("A notification when a creation, chat answer, speed test or model download finishes while the app " +
                            "isn't on screen.")
                }
                Switch(checked = cur.notifyDone, onCheckedChange = {
                    vm.setDisplay(cur.copy(notifyDone = it))
                    if (it) askIfNeeded()
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Stay connected in the background", style = MaterialTheme.typography.bodyLarge)
                    Explain("A silent notification keeps the app checking the Tiiny every minute (every 5 minutes with the screen off, 15 on battery saver; a locked Tiiny still every minute), so it unlocks it after a restart, also with the app closed or swiped away. A little battery.")
                }
                Switch(checked = cur.stayConnected, onCheckedChange = {
                    vm.setStayConnected(it)
                    if (it) askIfNeeded()
                })
            }
            // 🩺 Nightly System test
            var nightOn by remember { mutableStateOf(NightCheck.on(ctx)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("🩺 System test each night", style = MaterialTheme.typography.bodyLarge)
                    Explain("From 3:00, once a day: in the background, or in the morning once the phone is online again (flight mode at night is fine). The NAS agent checks its side at 03:40 (agent 2.9.5). A notification only when something fails (a newer app version doesn't count); tapping it opens 🔬 Analyse.")
                }
                Switch(checked = nightOn, onCheckedChange = { nightOn = it; NightCheck.set(ctx, it); if (it) askIfNeeded() })
            }

            }
        }
        val secReady: @Composable () -> Unit = {
            Fold("set_ready", "Always ready", if (keptN == 0) "None kept loaded" else "${count(keptN, "small model")} kept loaded", open = false,
                modifier = Modifier.bringIntoViewRequester(readyAt), openNow = readyFocus == "ready") {
            Explain("Small models kept loaded whenever there's room on the NPU, so they start at once instead of loading first. " +
                    "Nothing is unloaded for them; they come back by themselves once there's room again, the largest first. Unloading a kept one yourself " +
                    "switches it off here; another of the same kind (loaded for one job) doesn't.")
            Explain("Tap a model's name to choose another: the 👍 ones are recommended (the first for the smallest NPU share, the " +
                    "second often better). The careful chat models need room beside all of them.")
            // In the alphabetical order of their names; the slot's recommendation task picks its 👍 models.
            data class Slot(val label: String, val on: Boolean, val task: String, val kind: (ModelInfo) -> Boolean)
            for (slot in listOf(
                Slot("🔀 Decision model (chosen in Test → Decision test; with Thinking on Auto: how deeply to think, easy questions to the helper)", cur.keepDecide, "decide") { it.isDecider },
                Slot("🔗 Embedding (searches projects' files by meaning)", cur.keepEmbed, "embed") { it.isEmbedder },
                Slot("🗣 Read aloud (Read a text, the chat's speak)", cur.keepTts, "speechfast") { it.isSpeech },
                Slot("$SIGN_OCR Read text (OCR): text from photos", cur.keepOcr, "ocr") { it.isOcr },
                Slot("🥇 Reranker (sorts what projects' search found)", cur.keepRerank, "rerank") { it.isReranker },
                Slot("👂 Transcribe (ASR): dictation, Translate speech", cur.keepAsr, "transcribe") { it.isAsr },
            )) {
                // As Always ready sees them: a model that keeps failing to load isn't offered.
                val mine = s.models.filter { slot.kind(it) && it.id !in s.unavailable }
                val m = keptModel(slot.task, mine, cur.keepPicks)
                val recIds = Recs.forTasks(listOf(slot.task)).map { it.id }
                var menu by remember { mutableStateOf(false) }
                val waiting by ReadyWaiting.ids.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SignText(slot.label, style = MaterialTheme.typography.bodyLarge)
                        Box {
                            Text(
                                m?.let {
                                    (if (it.id in recIds) "👍 " else "") + "${it.name} · ${Math.round(it.npuUsage ?: 0.0)}% of the NPU" +
                                        (if (it.running) " · loaded" else if (slot.on && it.id in waiting) " · couldn't load; waiting for free room" else "") +
                                        if (mine.size > 1) " ▾" else ""
                                } ?: "No such model on the Tiiny (Models → Store).",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (m != null && mine.size > 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (mine.size > 1) Modifier.clickable { menu = true } else Modifier,
                            )
                            ScaledDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                // Recommended first (in their order), then the rest alphabetically.
                                for (o in mine.sortedWith(compareBy({ recIds.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.name.lowercase() }))) {
                                    WideMenuItem(
                                        text = { Text((if (o.id in recIds) "👍 " else "") + "${o.name} · ${Math.round(o.npuUsage ?: 0.0)}%" + if (o.id == m?.id) " ✓" else "", maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                        onClick = {
                                            menu = false
                                            // Choosing the first 👍 one again goes back to following the recommendations.
                                            val picks = if (o.id == keptModel(slot.task, mine, emptyMap())?.id) cur.keepPicks - slot.task
                                            else cur.keepPicks + (slot.task to o.id)
                                            vm.setDisplay(cur.copy(keepPicks = picks))
                                        },
                                    )
                                }
                            }
                        }
                    }
                    // Not loaded: loaded with one tap now (makes room as a load from Models does), without waiting.
                    if (m != null && !m.running) TextButton(onClick = { vm.load(m) }) { BtnLabel("Load", symbol = SIGN_PLAY, note = "Load this model onto the Tiiny now") }
                    Switch(checked = slot.on, enabled = m != null || slot.on, modifier = Modifier.whyOff(off((m == null && !slot.on) to "No model for this is installed: Models → Store.")), onCheckedChange = {
                        vm.setDisplay(when (slot.task) {
                            "decide" -> cur.copy(keepDecide = it)
                            "transcribe" -> cur.copy(keepAsr = it)
                            "ocr" -> cur.copy(keepOcr = it)
                            "embed" -> cur.copy(keepEmbed = it)
                            "speechfast" -> cur.copy(keepTts = it)
                            else -> cur.copy(keepRerank = it)
                        })
                    })
                }
            }

            }
        }
        val secNight: @Composable () -> Unit = {
            Fold(
                "set_night", "Night shift", if (cur.nightShift) "On, %02d:00 to %02d:00".format(cur.nightFrom, cur.nightTo) else "Off",
                open = false, modifier = Modifier.bringIntoViewRequester(nightAt), openNow = focus == "night",
            ) {
                NightShiftSettings(s, vm, st)
            }
        }
        val secPrivacy: @Composable () -> Unit = {
            Fold("set_privacy", "Privacy and backup", if (cur.appLock) "App lock on" else "App lock off", open = false) {
                PrivacySection(vm, cur)
            }
        }
        val secUpdates: @Composable () -> Unit = {
            Fold("set_updates", "App updates", "$version" + if (cur.dailyUpdateCheck) " · checked daily" else "", open = false) {
            val updScope = rememberCoroutineScope()
            var release by remember { mutableStateOf<AppRelease?>(null) }
            var updBusy by remember { mutableStateOf<String?>(null) }
            var updNote by remember {
                mutableStateOf(AppUpdate.known(ctx)?.let { "${AppUpdate.appName(ctx)} $it is out (found by the daily check)." })
            }
            fun checkNow(then: ((AppRelease) -> Unit)? = null) {
                updBusy = "Checking…"
                updScope.launch {
                    val r = withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { AppUpdate.check(ctx) } }
                    updBusy = null
                    r.onSuccess {
                        release = it
                        updNote = if (it == null) "${AppUpdate.appName(ctx)} $version is the newest." else "${AppUpdate.appName(ctx)} ${it.version} is out."
                        if (it != null) then?.invoke(it)
                    }.onFailure { updNote = "Couldn't check for updates: ${it.message}" }
                }
            }
            fun updateNow(r: AppRelease) {
                updNote = "Your browser downloads Tiiny Remote ${r.version}: open the downloaded file to install it. Your settings stay."
                try {
                    AppUpdate.openDownload(ctx, r)
                } catch (e: Exception) {
                    updNote = "Couldn't open the browser: ${e.message}"
                }
            }
            // A–Z (Beta, then the daily check); the buttons last.
            // Beta: new versions a day early, in this same app.
            if (!AppUpdate.experimental(ctx)) {
                var beta by remember { mutableStateOf(AppUpdate.beta(ctx)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Beta: new versions a day early", style = MaterialTheme.typography.bodyLarge)
                        Explain("Each new version as soon as it's built; everyone else gets it a day later. The same app, updated as now. " +
                                "Switched off, you keep your version until the normal one catches up (Android can't go back to an older one).")
                    }
                    Switch(checked = beta, onCheckedChange = { beta = it; AppUpdate.setBeta(ctx, it); release = null; updNote = null })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Check for updates once a day", style = MaterialTheme.typography.bodyLarge)
                    Explain("Looks for a newer ${if (AppUpdate.experimental(ctx)) "experimental version" else "version"} on GitHub " +
                            "and sends a notification when there is one. Updating is always your tap.")
                }
                Switch(checked = cur.dailyUpdateCheck, onCheckedChange = {
                    vm.setDisplay(cur.copy(dailyUpdateCheck = it))
                    AppUpdate.schedule(ctx, it)
                    if (it) askIfNeeded()
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { checkNow() }, enabled = updBusy == null, modifier = Modifier.whyOff(off((updBusy != null) to WhyOff.WORKING))) { BtnLabel("Check for updates", Icons.Filled.Refresh, tag = "Check now", note = "Look on GitHub for a newer version of the app") }
                Spacer(Modifier.width(Space.gap))
                if (release != null || AppUpdate.known(ctx) != null) {
                    Button(onClick = { release?.let { updateNow(it) } ?: checkNow { updateNow(it) } }, enabled = updBusy == null, modifier = Modifier.whyOff(off((updBusy != null) to WhyOff.WORKING))) {
                        BtnLabel("Update app", symbol = "⇓", note = "Download the newer version; Android then asks to install it")
                    }
                }
            }
            (updBusy ?: updNote)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        // The sections in your order: long-press a title and drag it (SettingsOrder); ↺ A–Z puts them back.
        // What you have: sections for what you don't have are left out (unless set up already).
        var haveAsk by remember { mutableStateOf(false) }
        var haveTick by remember { mutableStateOf(0) }
        if (haveAsk) HaveDialog(canLeave = true) { haveAsk = false; haveTick++ }
        val hasNas = remember(haveTick) { Have.nas(ctx) || AutoStore(ctx).connectors().nasReady } || cur.nightShift
        val hasVpn = remember(haveTick) { Have.vpn(ctx) } || cur.wgTunnel.isNotBlank()
        Row(verticalAlignment = Alignment.CenterVertically) {
            SignText("🧰 What you have: " + remember(haveTick) { Have.summary(ctx) }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { haveAsk = true }) { BtnLabel("Change", Icons.Filled.Edit, note = "Say again what you have: a calendar, email, a NAS, WireGuard") }
        }
        SettingsSections(
            listOfNotNull(
                "set_display" to secDisplay, "set_tiiny" to secTiiny, "set_unlock" to secUnlock, ("set_vpn" to secVpn).takeIf { hasVpn },
                "set_search" to secSearch, "set_background" to secBackground, "set_ready" to secReady, ("set_night" to secNight).takeIf { hasNas },
                "set_privacy" to secPrivacy, "set_updates" to secUpdates,
            ),
        )
        var about by remember { mutableStateOf(false) }
        TextWithButtons(text = {
            Text(
                "${AppUpdate.appName(ctx)} $version · secrets are stored encrypted on this phone",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }) {
            TextButton(onClick = { Guides.request.value = -1 }) { BtnLabel("Welcome tour", symbol = "👋", note = "The tour from the first start, once more") }
            IconButton(onClick = { about = true }, modifier = Modifier.hint("About this app")) {
                Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "About this app", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (about) AboutDialog(version, cur) { about = false }
    }
}

internal const val REPO = "https://github.com/JacopoSmo/tiiny-remote"

/** The ⓘ beside the version: what the app is, where it lives, what it sends where, and what it's built with. */
@Composable
internal fun AboutDialog(version: String, settings: AppSettings, onClose: () -> Unit) {
    val ctx = LocalContext.current
    // What the Tiiny says about itself: TiinyOS and TiinyOS service versions, hardware (asked when About opens).
    var tiiny by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(Unit) { tiiny = withContext(kotlinx.coroutines.Dispatchers.IO) { TiinyInfo.about(settings) } }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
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
                TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(info)) }) {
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
                AboutBody("• Talks to your Tiiny and, if you set them up, your NAS (the NAS agent; SSH for unlocking), your email servers (IMAP, read-only) and GitHub (Code), over your Wi-Fi or your WireGuard tunnel. Push messages go from the NAS agent to your ntfy. No account, no ads, no tracking, no analytics.\n" +
                    "• Web search, when you turn it on, goes from the phone to the search service you chose (SearXNG, Tavily, Bing, DuckDuckGo or Wikipedia); news comes from Google News and Bing News unless you chose Only SearXNG. The pages the model opens are fetched by the phone.\n" +
                    "• Calendar links are fetched from your calendar provider by the NAS agent and by the System test. The recommendation review reads model pages on Hugging Face. A project previewed in Code loads from, and connects to, only the sites you allowed.\n" +
                    "• The update check asks GitHub for the newest version; nothing about you is sent.\n" +
                    "• Passwords and keys are stored encrypted on this phone. Chats and results stay on the phone; the log hides keys, email addresses and device IDs.\n" +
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

/** A pictogram for each kind of model the Tiiny lists, the same as Create's; in Models → Types always with the name. */
internal fun typeIcon(type: String): String = when (type.lowercase()) {
    "asr", "automatic-speech-recognition", "speech-to-text" -> "👂"
    "image-text-to-text" -> "👁"
    "image-to-3d", "text-to-3d" -> "🧊"
    "image-to-text" -> SIGN_OCR
    "image-to-image" -> "🖌"
    "image-to-video" -> "🎞"
    "music generation", "text-to-audio", "audio generation" -> "🎵"
    "text classification" -> "🏷"
    "text embedding" -> "🔗"
    "text generation" -> "💬"
    "text reranking" -> "🥇"
    "text-to-image" -> "🖼"
    "text-to-speech" -> "🗣"
    "text-to-video" -> "🎬"
    "translation" -> SIGN_TRANSLATE
    else -> "▫"
}

@Composable
internal fun AboutBody(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun AboutLink(label: String, onClick: () -> Unit) = Text(
    label,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.clickable(onClick = onClick).padding(vertical = 2.dp),
)

internal val historyTime get() = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", SCREEN)
