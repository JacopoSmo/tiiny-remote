package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Every pictogram and what it means (Settings → Display → Labels).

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
    "📊", "🎓", "🔀", "🩺", "⚖", "◆", "✱", "⋯", "🏆", "🎛", "⚙" -> "Tests"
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
        "?" to "Help for this page; amber, before a model in the Tests page's model lists: not tested yet",
        Icons.Filled.PlayArrow to "Load a model, resume or try a download again, use a model, run a night job now, preview a web page (Code), keep going (a download, a test)",
        "■" to "Unload a model; Stop (it asks first); Interrupt on the Tiiny (a stopped answer it still writes, tap twice)",
        "⇓" to "Download, save to the phone; Pull from GitHub (Code); copy a repository here. Drawn as a cloud with an arrow; where nothing can be drawn (the shared log), the arrow ⇓ stands for it",
        "⟳" to "Update a model; Reinstall (About this model)",
        "⏸" to "Pause a download; pause a result's video; a speed test stops after this step",
        Icons.Filled.Close to "Cancel, remove, close; in a prompt's corner clear the text, beside a kept test forget it (tap twice, red the first time); in the NAS queue it asks first",
        Icons.Filled.Edit to "Edit, rename; in the chat: improve your message",
        Icons.Filled.Check to "Save; green, before a model in the Tests page's model lists: tested already",
        Icons.Filled.Share to "Share",
        "⧉" to "Copy",
        Icons.AutoMirrored.Filled.Send to "Send",
        Icons.Filled.Search to "Search (🔍): this chat and History, Code, Automate, the Gallery, the Models page's lists, the log; ↑ ↓ through the matches; ✕ or Back closes it",
        Icons.Filled.MoreVert to "More actions (Code: the project's)",
        Icons.Filled.Info to "About this, what it can do; a model learnt to take 1 image: 🖼 Allow 3 images again",
        PowerIcon to "Power off the Tiiny; in the sidebar: shut the app down; ⏻ Close in its window: unloading the models, or keeping them loaded",
        Icons.Filled.Refresh to "Try again, check again, reload, reset to the original",
        Icons.Filled.Lock to "Unlock the Tiiny",
        Icons.Filled.Settings to "Open Settings; on Start: Start settings (order, learning from use, colours)",
        "▶" to "Run an automation now; play a sound or a result's video; start: make it (Create), run a test (Tests), Next (the tour); Load anyway (fault warning)",
        "🔌" to "Test a connection (email, NAS agent)",
        Icons.Filled.Delete to "Delete",
        "📈" to "Telemetry: the Tiiny's heat and load over time, read by the NAS agent (Activity)",
        "📊" to "Statistics: every test's results, chat speeds and waits (Tests), load ahead (Settings), the Tiiny's own request counts (Activity), a model's own statistics (Models, beside ✎)",
        "🎓" to "Tests: the quality test (and Student mode in Chat)",
        "⚡" to "The fast helper model (Tests), switched on or off in the chat's options",
        "🔀" to "The decision test and the decision model (Tests → Decision test); Easy questions to the helper",
        "🩺" to "The system test: every connection and setting checked at once (Tests → System test; also offered after an error)",
        "⚖" to "The Truth test: does a model make things up, and does it correct a false claim (Tests → Truth test)",
        "◆" to "A quality grade answered only with twice the room to think",
        "✱" to "A test answer given without thinking, because the thinking ran out of room: in the Quality test after two tries, in the Truth test after one",
        "⋯" to "A quality grade for an answer that stopped at the task's length limit and was graded as it was",
        "🌙" to "Tonight: into the NAS's night queue (Settings → Night shift); greyed without the NAS agent or the night shift, a tap says which. With a number in the status bar (shown while the NAS agent is set up, also 🌙 0): jobs on the NAS (tap for the queue, the agent and the night shift)",
        "🛡" to "The VPN: in the status bar it's on (tap to switch it off); set it up, allow it, turn it on or off",
        "🕘" to "Load ahead: the model you usually use around now",
        "⚠" to "A problem, or an NPU fault (Activity → NPU faults); Tests: warn again for every pair; a red button's second tap (Really …?)",
        HistoryIcon to "History: earlier chats, past speed tests",
        Icons.Filled.Add to "New chat; Create a project, add an account; beside the message (Chat, Code): attach an image or a file",
        MicIcon to "Dictate: a message (Chat, Code), Create's longer fields, an automation's goal (needs a Transcribe (ASR) model)",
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
        "🔍" to "Search (the lists named at the magnifying glass), Test search (Settings), Find a project (Code), Look for what can go from the Tiiny's disk (Models, Disk clean-up)",
        "📝" to "Summarise (Chat options)",
        "💭" to "Thinking: a model that thinks first (Show thinking shows it)",
        "🗣" to "Said aloud: Read aloud under an answer in Chat, Read answers aloud in the chat's options, Translate's Speaking model (the line under a translation that wasn't said), a text in the Gallery, Create → Voice",
        "⇄" to "Swap the languages (Translate)",
        "⇅" to "Unload & load (Models): one model out, another in",
        "⇥" to "Pull request (Code → GitHub): a branch's changes into the main branch, on github.com",
        "⏳" to "Waiting: the message goes once the Tiiny answers again, or once the test, job or answer that's running is done; Send after (Chat, Code); Keep waiting (the question before ⏩ starts something beside a running job)",
        "🔑" to "New key for the NAS agent (Automate → Connectors): a new token and certificate. Sign in: the Tiiny into your Tailscale network (VPN → Tailscale)",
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
        "⬆" to "Works, and an update is out (System test: the app, TiinyOS); Install a TiinyOS update (Settings → Tiiny)",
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
        "🔄" to "Restart the Tiiny, also to finish a TiinyOS update (Settings → Tiiny)",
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
        "⊘" to "Revoke or forget: the calendar access, a pinned certificate (Automate → Connectors); a site allowed for chats or previews (Settings → Privacy and backup); what Start learnt from use (Start settings); unload the other model first (fault warning). Tailscale off: asks the Tailscale app on this phone to switch its VPN off (VPN → Tailscale); WireGuard off: your tunnel off (VPN → WireGuard)",
        "∞" to "Always: allow a site for every chat (the 🌐 question; ✓ This chat allows it for that chat only)",
        "🌐" to "Code → Preview: open the page in Chrome; a chat asks before reading a site outside its results (Settings → Privacy and backup: the sites allowed); Web search for the model in Code (its chip at the top)",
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
        "👁" to "Show or hide (a password, a token); Code: Changes (what a step did to a file) and Compare (with GitHub's version)",
        "👋" to "The welcome tour again (Settings, at the bottom). Sign out: the Tiiny out of your Tailscale network (VPN → Tailscale)",
        "📡" to "Switch on: remote access to the Tiiny over Tailscale (VPN → Tailscale)",
        "‹" to "Previous (in the full view)",
        "›" to "Next (in the full view)",
        "✓" to "OK, Done, Works (checks); Don't warn again for this pair (fault warning)",
        "🏷" to "Suggest tags (Create → Song); Classification",
        "👂" to "Auto-transcribe a voice recording (Create → Voice); Transcribe",
        "🎙" to "A voice you saved (Create → Voice)",
        "📄" to "Files: attach (Chat, Code), read or translate (Create, Translate), add a file's text (Create → Text), Import file and File (Gallery), a new file (Code), a document on Start",
        "⚙" to "Keep it loaded (Tests → Decision test); settings of a part",
        // The welcome tour's and What's new's topics, one sign each (5.8.22: all in one row stacked into a tall column).
        "🎨" to "Tour: your look (Settings → Display)",
        "🎯" to "Tour: Always ready (Settings → Always ready)",
        "🐙" to "GitHub (Code): copy a repository, ⇓ Pull, ⤴ Push",
        "📍" to "Tour: where to find it",
        "📶" to "Tour: Stay connected and In the background (Settings)",
        "🖥" to "Tour: Display (Settings)",
        "🗂" to "Tour: choose what (Create), filter and search (Gallery), what to translate",
        "🙂" to "Tour: characters (Create → Image)",
        "🪜" to "Tour: the quality test's three levels; the step limit of an answer with tools (Code)",
        "✂" to "Tour: quick edits (Create → Image → Edit)",
        "✋" to "Tour: your order (Start: long-press and drag)",
        "❓" to "Help on every page (the ? beside the title)",
        "📬" to "Tour: results (Automate)",
        "📲" to "Tour: quick ways in (app icon, widgets, sharing). Tailscale on: asks the Tailscale app on this phone to switch its VPN on (VPN → Tailscale); WireGuard on: your tunnel on (VPN → WireGuard)",
        "↔" to "Tour: open and browse (Gallery)",
        "▤" to "Tour: the status bar",
        "↑" to "Move up; sort direction; the previous search match",
        "↓" to "Move down; sort direction; the next search match",
        "⏩" to "Answer now, beside the thinking: the thinking stops and the model answers from it, in Chat also the searching (Chat, Code, a chat job on the NAS); Send now, Start now, Translate now: don't wait for what's running (asks first: it may time out, and slows that work)",
        "↻" to "Again with more room: a cut-off or early answer once more, with twice the room (Chat, Code). With pictograms only it shows as ↻ ×2, and Ask again as plain ↻. Make room: a model the Tiiny dropped on a nearly full NPU is let in first; another makes way and is loaded back (the window that says so)",
        "⤒" to "Up a long page: one message, entry or result; twice quickly, to the top (bottom right in Chat, Code, the log, Translate, results, Automate, the models; in Translate in the text box until there is a translation)",
        "⤶" to "Wrap (Code): long lines of code go on in the next line (on at first); off, they stay whole and scroll sideways",
        "⤓" to "Down a long page: one message, entry or result; twice quickly, to the end (bottom right, beside ⤒)",
        "↶" to "Undo: a delete (the bar at the bottom), a Code round (Build or ⇓ Pull), a changed or deleted automation, a removed project file, an edited question",
        "📚" to "A big file (Code): the model reads it in parts",
        "📁" to "Code's projects; a chat's project (its name above the message); a folder in the Gallery, and in the pickers that take an image or audio from it",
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
                    "Translates" to "Translates well: the best three of Tests → Translate test (every chat model until it has run); also the Translate page",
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
