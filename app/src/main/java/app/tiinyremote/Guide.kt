package app.tiinyremote

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One step of a guide: what it's about, where on the screen it is, and what it does. */
data class GuideStep(val icon: String, val title: String, val text: String, val where: String = "")

/** Asks AppRoot to show a guide: -1 the welcome tour, else a page's (its section number). */
object Guides {
    val request = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
}

/** The welcome tour, shown once at the first start (Settings → 👋 Welcome tour shows it again). */
val WELCOME_TOUR = listOf(
    GuideStep("👋", "Welcome to Tiiny Remote", "Use your Tiiny AI at home from this phone: chat, create images, sound and video, translate, code and automate. Everything runs on your own Tiiny; nothing goes to a cloud."),
    GuideStep(SIGN_SETTINGS, "First: connect your Tiiny", "In Settings → Tiiny, 🔎 \"Find on my Wi-Fi\" fills in your Tiiny's address; add its API key (TiinyOS → Settings → API Key). For use away from home, add your WireGuard tunnel: the app switches it on and off by itself. Settings' parts fold: tap a title to open it; each shows a line of where it stands.", "Sidebar → Settings"),
    GuideStep(SIGN_MENU, "The sidebar", "The $SIGN_MENU top left opens it. Start (tasks to pick from) is on top, then the things you do, in alphabetical order: Automate, Chat, Code, Create, Gallery, Test, Translate. Below the second line, the ones that look after the Tiiny: Activity, Models, Settings. Its $SIGN_SETTINGS sets the start screen and the order of the middle part; the red $SIGN_POWER at its bottom shuts the app down completely. Beside $SIGN_MENU, ← goes back to where you were and → (after going back) forward again.", "Top left"),
    GuideStep("✨", "Start", "Tasks to pick from (\"Translate\", \"Make a song\"…): each opens the right page and tool. Long-press a card and drag it to put it where you like.", "Sidebar → Start"),
    GuideStep("▤", "The status bar", "Under the title: Online (green), Checking (amber), Offline or Locked (red), how many models are loaded, how busy the NPU and CPU are, and 🌡 the hottest sensor once the NAS reads the temperatures. Tap it for the details: each loaded model's share of the NPU, ■ Unload all (tap twice), and on a model marked ⏳ working, a tap shows what it's doing: who asked (this app, the NAS agent, Tiiny's own apps), what for, and for how long, with ■ Interrupt (tap twice) for a stuck answer. It pulses red when the NPU reports a new fault (Activity → NPU faults keeps them per pair of models). 🌙 and a number: jobs on the NAS; tap it for the queue, the agent's version and the night shift's hours.", "Below the title"),
    GuideStep(SIGN_MODELS, "Models first", "A model must be loaded on the Tiiny before it can work. In Models (or straight from the model button in Chat, Create…), tap $SIGN_PLAY to load and ■ to unload. Several can be loaded side by side as long as they fit together on the NPU.", "Sidebar → Models"),
    GuideStep(SIGN_CHAT, "Then chat", "Pick a model, type or dictate ($SIGN_MIC), add an image or a file with $SIGN_ADD. Earlier chats and projects (files the chat searches) are under $SIGN_HISTORY; $SIGN_SAVE green means chats are saved, red means incognito.", "Sidebar → Chat"),
    GuideStep("■", "Stop", "Everything that makes something (an answer, an image, music, code, a test, a download) has the same red ■ Stop. It asks first and says what stays and what is lost.", "Beside the progress"),
    GuideStep("👍", "Recommended models", "Not sure which model to get? 👍 marks the recommended one in every model menu, and a missing one can be downloaded right there; Chat and Code open with theirs (one already loaded first; a conversation under way keeps its model). Models → 👍 shows the whole set and why; the Tiiny's own AI can review it anew, with your measurements and what the web's benchmark sites and model cards say (in 4 rounds by kind of task; tap ⏳ on the model to see which round), now or 🌙 tonight on the NAS, with what's measured by then.", "Model menus, Models → 👍"),
    GuideStep("🥇", "How picks are made", "Tasks marked \"kept loaded\" (the helper, OCR, speech to text, project search, the tiny voice) are for models that stay in the background: a small NPU share counts most there (but a useless one is skipped, and one needing 1–2% more wins if clearly better or faster); the rest is ranked by quality, then speed; for chat and code speed is a close second, and of two of comparable quality the faster one is the second pick. Always ready loads the kept-loaded pick when it's on the Tiiny.", "Model menus, Models → 👍"),
    GuideStep("🎓", "Test", "Which model is quick, which answers best, and whether a helper beside it pays off: the speed and quality tests measure it on your Tiiny. With the NAS agent they run there, also at night (Settings → Night shift), and the results come into the app. The parts fold (tap a title): each shows a line of where it stands.", "Sidebar → Test"),
    GuideStep("🎨", "Your look", "Settings → Display: colours from your wallpaper or a designed style (A, B, C), colourful emoji or line icons, typefaces, and a quiet status bar.", "Settings → Display"),
    GuideStep(SIGN_LOCK, "Private and safe", "Settings → Privacy and backup: an app lock (fingerprint, face or screen lock), no preview in recent apps, and encrypted backups to your NAS. Single chats can be encrypted on the phone (Chat options: 🔒).", "Settings"),
    GuideStep("📲", "Quick ways in", "Long-press the app's icon, add a widget (quick ways in, or the Tiiny's status), the Quick Settings tiles \"Ask Tiiny\" and \"Translate copied\", or share something to Tiiny Remote from another app.", "Home screen"),
    GuideStep("🔍", "Find things", "🔍 Search where lists get long: this chat and History, Code (conversation, files, projects), Automate and the log. After an update, What's new shows only what changed.", "Chat · Code · Automate · Activity"),
    GuideStep("❓", "Help on every page", "The ? next to each page's title walks you through that page. Settings → Display → Labels → $SIGN_INFO explains every pictogram. A greyed-out button, chip or switch says why when you tap it.", "Next to the title"),
)

/** The page guide behind each title's ?. */
fun pageGuide(tab: Int): Pair<String, List<GuideStep>> = when (tab) {
    0 -> "Models" to listOf(
        GuideStep(SIGN_MODELS, "Your models", "Everything installed on your Tiiny. Loaded ones show \"Loaded\" in orange; each one takes a share of the NPU (\"59% NPU\"). \"Loaded · ⏳ working ›\": tap it to see what the model is doing, who asked and for how long."),
        GuideStep(SIGN_PLAY, "Load and unload", "$SIGN_PLAY loads a model (the card says roughly how long it takes), ■ unloads it. If it doesn't fit beside the loaded ones, the app offers to swap: the smallest model that frees enough room goes (else the biggest first), and the helper and the d3 decision model only if nothing else frees enough.", "Right on each card"),
        GuideStep("★", "Favourites, names, info", "★ keeps a model at the top, $SIGN_EDIT gives it a shorter name in this app, $SIGN_INFO tells what it can do, $SIGN_DELETE deletes it from the Tiiny (asks first).", "On each card"),
        GuideStep(SIGN_SHARE, "Share a list", "$SIGN_SHARE above the installed models or the Store sends the list as shown: the filters, types, search and sort chosen, then each model with its type, NPU share, size and abilities.", "Above each list"),
        GuideStep("🔎", "Find the right one", "Installed / Store switches between your models and the Model Store. Types filters by kind (👂 ASR, $SIGN_OCR OCR, 🧊 3D, 🎬 video… and 💻 Coding). The chips (💬 Chat, 🛠 Makes things, Mixture of experts, 👁 Sees images, 💭 Thinks, Translates) filter by ability, 👍 shows only the recommended ones; the orange $SIGN_PLAY puts loaded models first; Sort orders them by name, NPU load, recommended (👍) first, or type (the Store also by Newest). Both lists look the same: search (\"Search installed models\", \"Search the Store\"), the space free on the Tiiny, the chips, then the count with Share and Sort; each remembers its sort.", "Top of the list"),
        GuideStep("⟳", "Update models", "With updates waiting, ⟳ (with their number) appears beside the orange $SIGN_PLAY: all of them in one list, each with its state (available, waiting its turn, updating with %, paused, updated ✓); update one, all, pause or resume. Each card's \"Update available\" does the same for one. Updates count among the 3 downloads at a time; the rest wait their turn. The Tiiny removes the old copy first, so the model is unavailable until the update finishes; ■ Stop on an update offers Pause, since stopping leaves no copy.", "Top of the list"),
        GuideStep("⤓", "The Store", "Download new models; free space on the Tiiny is shown. Search by name, maker, type or ability (\"tts\", \"ocr\", \"image editing\", \"0.6B\"); every word must fit. Downloads continue in the background, at most 3 at a time: the rest wait their turn (Models, at the top: ✕ takes one out of the line).", "Store"),
        GuideStep("👍", "Recommended models", "👍 beside a model's name marks a recommended one: tap it to see why: for which task, the reason given and by whom, what your tests measured, how it fits, and the other pick with its numbers. 👍 (top right) shows the recommended model for each task, why (tap a pick for the details), and ✓ on your Tiiny or ⤓ to download (asked once, with the size and the free space); Download all missing gets the rest.", "Top right"),
        GuideStep("✦", "Update the recommendations", "✦ Update with the Tiiny's AI: the recommended chat model (if it's on your Tiiny, else the largest one that thinks) reads the Store's list with the benchmark numbers and comparisons found on the web, looks things up itself where it decides (up to 10 times a round) and decides anew, in 4 rounds, in the background; at night on the NAS. $SIGN_INFO beside it shows what it is asked, word for word; your own test results count first. In every model menu (and for the fast helper in Test), the first line \"👍 Recommended · ⓘ why these\" opens this table, 👍 marks the recommended models and a missing one is offered with ⤓ (Settings → Display → Recommended models hides them).", "Top right"),
        GuideStep(SIGN_INFO, "About a model", "$SIGN_INFO beside a name: what the model is, its size, NPU share and version. ⟳ Reinstall (tap twice) deletes a model that keeps failing to load and downloads it again. Qwen3-Embedding-0.6B has no bin: TiinyOS needs it for its own file and chat search.", "Each model's name row"),
        GuideStep("🧭", "Help me choose", "Not sure which model? 🧭 opens Chat with a question; add what you want to do (\"make short videos from my photos\"). The chat model looks through your Tiiny and the Store and suggests one or two: why, whether it's installed, how much of the NPU it takes. Needs 🛠 on and a model that uses tools.", "Top right"),
        GuideStep("🛡", "VPN", "The app switches WireGuard by itself (on away from home, off at home). 🛡 beside Online in the status bar: it's on (tap to switch it off). The status panel says VPN on or off and where you are, with Turn VPN on / off. Offline away from home with the VPN off, the strip and the Models page offer to turn it on.", "Status strip"),
    )
    1 -> "Create" to listOf(
        GuideStep(SIGN_CREATE, "Make something", "Images, speech, music, video, 3D models, text from photos and more, each with a model made for it."),
        GuideStep("🗂", "Choose what", "The first row picks the kind (3D, Audio, Image, Text, Video), the second the task (Create, Edit, Voice, Song…).", "Top"),
        GuideStep("🧠", "The model", "The model button shows which one is used (👍 recommended, ● loaded). $SIGN_PLAY Load loads it, swapping others out if needed.", "Under the choices"),
        GuideStep("✍", "Describe and start", "Fill in what it asks for (a description, a photo, a text) and start. What you write stays while you're on other pages, the main prompts even after the app closes; ✕ in a text's lower right corner clears it (it turns red: tap again). Long jobs keep running in the background; you get a notice when they're done. If one fails, $SIGN_REFRESH Try again under the message runs it once more with what's filled in.", "Middle"),
        GuideStep("🌙", "Tonight", "Greyed without the NAS agent or with the night shift off (a tap says which). With the night shift on (Settings → Night shift), 🌙 Tonight under the start button puts an image, an edit, a video or a song in the NAS's night queue: it's in the Gallery in the morning. Plan it any time: the model needn't be loaded and the Tiiny may be busy, the NAS loads it at night. \"Open the queue →\" shows what waits.", "Under the start button"),
        GuideStep("🙂", "Characters (Image)", "Describe someone once; tick them and they look the same in every image.", "Image → Characters"),
        GuideStep("👁", "Live preview (Image)", "Watch the image form. Switch it on or off beforehand (Image → Advanced) or while the image is being made: the Preview switch beside ■ Stop on the progress card.", "Image → Advanced, progress card"),
        GuideStep("✦", "Improve prompt (Image)", "✦ rewrites your description or edit instruction. With Qwen-Image's prompt enhancer on the Tiiny (Qwen-Image-2.1-PE-T2I for creating, -PE-I2I for editing; Store), that one does it, loaded for it if needed. With Qwen-Image chosen and no enhancer yet, ✦ offers to download it (or to use the chat model this time).", "Image → under the description"),
        GuideStep("✂", "Quick edits (Image → Edit)", "One tap each, with a FLUX.2-klein model made for the job (Store; ⤓ = not on the Tiiny yet): Extend the image (it's painted further), Remove an object or Zoom into a part (paint over it in red first), Remove the background. A missing model is offered for download right there.", "Image → Edit, under the image"),
        GuideStep("🗣", "Heard while it's spoken", "With TiinyOS 0.1.61 and a built-in voice (or the model's own), Voice speaks through the Tiiny's live speech channel: playback starts with the first piece, and Stop ends the Tiiny's speaking too. If the channel can't (another audio format, a refusal), the whole file comes the usual way and the log says why.", "Audio → Voice"),
        GuideStep("🗣", "Dialogue and voice change (Audio → Voice)", "Models that can (VibeVoice-1.5B) speak a dialogue: one line per turn, \"Anna: …\", up to 4 people, each with their own voice. CosyVoice changes a recording's voice into one of your saved voices.", "Audio → Voice, top"),
        GuideStep("👂", "Who said what (Audio → Transcribe)", "With MOSS-Transcribe-Diarize the transcript says who speaks when: \"Speaker 1 (0:12): …\".", "Audio → Transcribe"),
        GuideStep("🎵", "Songs", "A song is exactly as long as chosen; with Separate tracks, vocals and backing come as extra files. If the song model's own port can't be reached, a shorter song is the opening of a full-length one.", "Audio → Song"),
        GuideStep("🖼", "Results", "Everything made lands in the Gallery. Under a result: Send to chat, Edit (images), $SIGN_SHARE Share, $SIGN_DELETE Delete (Undo at the bottom brings it back). 🧊 3D models open in the app's own viewer (turn with a finger, pinch to zoom); \"Other app\" hands the file on."),
        GuideStep("🗃", "Copies on the Tiiny", "The Tiiny keeps the texts sent from here (Describe, OCR, Improve prompt, lyrics) like chats, by day. 🗃 at the top shows and deletes them (whole days).", "Top right"),
    )
    2 -> "Chat" to listOf(
        GuideStep("🧠", "The model", "A new chat opens with the recommended chat model (👍; one already loaded first); the button on top picks another (● = loaded), $SIGN_PLAY loads it; Send also loads it first, then sends. A3B models answer fast, 27B ones more carefully.", "Top"),
        GuideStep("💭", "Options", "The signs beside it open the chat's options: thinking depth (💭), tools (🛠: make and edit images, speak, make music, and find models for you), web search ($SIGN_WEB), follow-up ideas (💡), the fast helper (⚡: on, it's used and loaded if needed; off, it isn't used even when loaded), and Socratic (🤔) or Student (🎓) mode. Thinking that goes round in circles is stopped and tried once more with a penalty on repeating.", "Right of the model"),
        GuideStep("💭", "Thinking depth and room", "Depths: Off, Auto, Low, Medium, High, Very high, Max, Manual (thinks like Medium, with the room you type in the menu, 1k to 256k; learning still applies). The thinking menu shows the model's room per depth: fixed at first (4k · 8k · 16k · 24k · 48k), then learnt from its own answers (after 10 at a depth: what 9 of 10 needed, plus half, never below half the fixed room; an answer cut off asks for twice its room at once, up to Max), with Reset. Room is time: about 15 tokens a second on Qwen3.8-27B.", "Right of the model"),
        GuideStep(SIGN_ADD, "Attach", "$SIGN_ADD adds up to 3 images (from the phone, the Gallery or a new photo, for models that see images; a model that refuses more takes one from then on, the message going again with the first) or files (up to five at once): PDF, Word, Excel, PowerPoint, text. ✕ beside a name takes it off again.", "Left of the message"),
        GuideStep("🔒", "Encrypted chats", "Chat options → 🔒 Encrypt this chat (the 🔒 Encrypted chip on wide screens): its file is kept encrypted with a key that never leaves this phone, so a backup or a copy of the app's files can't be read elsewhere. In the app it opens after an unlock (🔓 Open: App lock, or the phone's screen lock) and closes when App lock locks the app (else when the app is closed); in History it's \"🔒 Encrypted chat\". Older backups still hold it as it was. ⚠ If the phone's key is lost (some resets of its security, or a backup restored onto another phone), the chat can't be read any more. What the Tiiny keeps of it (🗃) isn't encrypted.", "Chat options"),
        GuideStep("🖼", "Images in a chat", "An image goes to the model at the size attached (up to 2048 px). Once you send the next message, older images shrink to ${ChatImages.SMALL} px (smaller chats, quicker answers), except those marked ◎ Full size: under an image before sending, or under it in the chat until it shrinks. A chat from before says so at the top. Tap an image in the chat to attach it again. Images go out without metadata (location, camera details, a generator's prompt), also when shared from the Gallery. A model learnt to take 1 image: Models → ⓘ → Allow 3 images again (a TiinyOS update does it by itself).", "In the chat"),
        GuideStep(SIGN_MIC, "Dictate", "With the message box empty, $SIGN_MIC records you; the Tiiny's speech-to-text (👂 ASR) writes it out into the box. $SIGN_EDIT improves your message before sending.", "Right of the message"),
        GuideStep(SIGN_HISTORY, "Chats", "$SIGN_HISTORY earlier chats: tap one to open it, $SIGN_EDIT renames, $SIGN_DELETE deletes (Undo brings it back: at the bottom, or in the list itself while it's open). $SIGN_SAVE green = saved / red = incognito, $SIGN_ADD new chat, 🗃 the copies the Tiiny keeps of every chat, by day (delete whole days there), $SIGN_REFRESH try the last answer again.", "Top right"),
        GuideStep("📁", "Projects", "In $SIGN_HISTORY: ＋ New project, then add its files (up to 50). Every question in a project's chats gets the pieces of its files that match it: by meaning with an embedding model on the Tiiny (the one Always ready keeps: your choice in Settings, else the 👍 one, else the smallest; loaded if it fits; a reranker chosen the same way sorts them if it fits too), otherwise by words. The files stay on the phone (and in the backup). The 📁 line above the message opens the project; ✕ takes the chat out of it.", "$SIGN_HISTORY top right"),
        GuideStep("⧉", "Answers", "Copy (⧉) or $SIGN_SHARE share an answer, or $SIGN_TRANSLATE translate it; when you've scrolled up, ↓ jumps back to the newest message.", "Under each answer"),
        GuideStep("🔁", "Another model", "Under an answer, 🔁 Another model asks a model you pick the same question, with the chat up to it (loaded first if needed); its answer comes at the end, named \"🔁 Answer by …, to: …\". The chat keeps its own model.", "Under each answer"),
        GuideStep("🔍", "Search", "Chat options → 🔍 Search this chat (🔍 Search on wide screens) frames every message with all your words; ↑ ↓ steps through them (newest first). In $SIGN_HISTORY, 🔍 Search finds chats by title and messages (encrypted ones only while open).", "Chat options · History"),
        GuideStep("⏳", "Queued", "Sent while the Tiiny can't be reached (the VPN dozing, say): the message waits as ⏳ Queued and goes once the Tiiny answers again, while Chat is open; ✕ Cancel keeps it in the box.", "Above the message"),
        GuideStep("🩺", "After an error", "An error offers the likely next step as a button: the System test, Settings, Models or Activity.", "Under the error"),
        GuideStep("🔎", "Web search", "Where the chat, automations and reviews search: your SearXNG when it answers (Auto), only SearXNG, or the phone (Tavily with a key, else Bing, DuckDuckGo, Wikipedia). Test search shows which answered. If SearXNG answers but finds nothing, it's asked once more in all categories and languages; then Test names its engines that didn't answer (often blocked or rate-limited), and on Auto the phone searches instead.", "Web search"),
        GuideStep("🕘", "Load ahead", "With load ahead on Suggest (Settings → In the background), a line under the status bar offers the model you usually use around now: $SIGN_PLAY Load, or ✕ for not now.", "Under the status bar"),
    )
    3 -> "Activity" to listOf(
        GuideStep(SIGN_ACTIVITY, "Logs", "Everything the app did and what the Tiiny answered, newest first (the last 1200 entries; an app restart starts anew). Problems are red with ⚠."),
        GuideStep("🔍", "Search", "🔍 Search finds log entries with every word, within the kinds chosen; Share then sends what's shown.", "Logs"),
        GuideStep("🏷", "Filters", "The chips show only the kinds chosen (Device, Models, Test, VPN, Chat…); ⚠ Issues shows only the problems.", "Top"),
        GuideStep("⚠", "NPU faults", "Each time the Tiiny reports an NPU fault (it then restarts the NPU), the models on it are noted per pair, with the hottest temperature then (with the NAS reading temperatures); faults during the NAS's tests too. Kept across restarts, unlike the log. From two faults on, loading that pair asks first: unload one first, load anyway, or don't warn again. Forget the faults (tap twice) starts the list anew.", "Top, beside Unlock"),
        GuideStep(SIGN_LOCK, "Unlock", "$SIGN_LOCK unlocks the Tiiny's system pages, when it asks for that.", "Top right"),
        GuideStep("📊", "Tiiny stats", "📊 adds what the Tiiny itself counted: tokens per model today, and per app (this app, the NAS agent, others) over 7 days and in all.", "Above the list"),
        GuideStep("🔬", "Analyse", "🔬 Analyse sends what's shown (or the entries you chose) to a new chat in the project Log analysis, with a prompt asking your Tiiny what went wrong, what's normal and what to do next; tap Send there. A new chat each time, so an old log can't mislead; the oldest part of a very long log is left out.", "Above the list"),
        GuideStep(SIGN_SHARE, "Share", "$SIGN_SHARE sends what's shown, without keys, passwords or email addresses. Long-press entries to choose just some. Clear empties the log (tap twice).", "Above the list"),
    )
    4 -> "Settings" to listOf(
        GuideStep("↺", "Your order", "Settings start A–Z. Long-press a section's title and drag it elsewhere (all fold while you drag); ↺ A–Z sorts them again.", "Top"),
        GuideStep("🔌", "Tiiny", "Its address (🔎 Find on my Wi-Fi fills it in; a device that wants the API key is only offered, the key goes nowhere until you Save it as the address) and API key, Restart and Power off.", "Settings → Tiiny"),
        GuideStep(SIGN_LOCK, "Unlocking after a restart", "The Tiiny's password unlocks it directly; the NAS (SSH with its login, running the Tiiny's command there) is the fallback. 🔌 Save and test NAS login checks the NAS part without unlocking; the NAS's key is saved at the first connection, and the log shows the key exchange used.", "Settings → Unlocking after a restart"),
        GuideStep("🛡", "WireGuard VPN", "The tunnel for away from home: the app switches it by itself (on away from home, off at home) once you allow it to control WireGuard.", "Settings → WireGuard VPN"),
        GuideStep("🖥", "Display", "Style: colours from your wallpaper or a designed look (A · Ink & Paper, B · Graphite & Brass, C · Alpine Slate), light or dark. Pictograms: colourful emoji, line icons in colour, or line icons in the style's colour (with line icons, every pictogram in the app is drawn in the same thin line). Recommended models (👍 in the model menus, or hidden), Typefaces (the phone's font, the designed pair, or Inter everywhere; one size scale either way), the quiet one-line status bar, sizes, and labels with words, pictograms or both ($SIGN_INFO beside Labels explains every pictogram)."),
        GuideStep("📶", "In the background", "Keeps the app connected (a silent notification), for results and automations on time; keeps jobs going when you switch away; notifies when something is done.", "In the background"),
        GuideStep("🕘", "Load ahead", "Under In the background: learns when you use which model and loads it shortly before. Suggest offers it in a line, Automatic just does it (never unloading a model in use). 📊 Statistics shows what it has learnt.", "In the background"),
        GuideStep("🎯", "Always ready", "Keeps a decision model (🔀, d3-lite: with Thinking on Auto, picks how deeply to think and, if switched on, sends easy questions to the helper), the embedding model (🔗) and the reranker (🥇) that search projects' files, OCR ($SIGN_OCR), a voice for reading aloud (🗣) and speech-to-text (👂) loaded whenever there's room, so they start at once. Nothing is unloaded for them. Unloading a kept one yourself switches its slot off; another model of the same kind (Qwen3-ASR for one careful transcription, say) doesn't. Not while the NAS runs a test; a NAS that doesn't answer for 15 minutes no longer holds it back. Tap a model's name to choose another of its kind: 👍 marks the recommended ones. $SIGN_PLAY Load beside a slot loads its model now, when it isn't loaded.", "Always ready"),
        GuideStep("🌙", "Night shift", "The NAS agent works through the night queue (🌙 Tonight beside a start button, and the tests) in the hours you set (a job starts only with at least 45 minutes of the night left), loading what each job needs; results come into the app, with a report in the morning. The queue is listed here; tap a job for what it will do (which models, for what, with which prompt) and about how long it takes (learnt from the jobs that finished), ✕ takes it out (asks first), and $SIGN_REFRESH queues one that failed again, as it was. While you use the Tiiny from the phone, the NAS waits. What the NAS did at night comes into the log (Activity) the next time the app connects. In the queue, $SIGN_PLAY beside ✕ runs a night job now instead of tonight (NAS agent 2.6.9).", "Middle"),
        GuideStep(SIGN_LOCK, "Privacy and backup", "App lock: fingerprint, face or the screen lock to open the app. Backup: everything of the app's, encrypted on the phone with your backup password (Show lets you see it while typing), kept by the NAS agent (the newest five); $SIGN_REFRESH Reload reloads the list. Restore checks the backup first, then puts it in place and closes the app; also onto a new phone. 🙈 Hide in recent apps: no preview of the app there (on Android 12 and older it also blocks screenshots). Plain http only goes to private addresses (your home network, the VPN); anything else needs https.", "Privacy and backup"),
        GuideStep(SIGN_INFO, "About", "$SIGN_INFO at the bottom: the app's version, your Tiiny's system versions and the link to the code. 👋 Welcome tour beside it shows the first-start tour again.", "Bottom"),
    )
    5 -> "Automate" to listOf(
        GuideStep(SIGN_AUTOMATE, "Let the Tiiny work on its own", "Jobs that run at a set time: a morning briefing, a news digest, a look at your calendar or mail."),
        GuideStep(SIGN_AGENT, "Agent or process", "$SIGN_AGENT An agent decides itself what to look up (web, news, calendar, mail) before it writes. $SIGN_PROCESS A process follows fixed steps.", "When you make one"),
        GuideStep(SIGN_ADD, "Make one", "Start from a template or from scratch: name, time, days, model, what it should do, which tools it may use.", "Automate"),
        GuideStep("📬", "Results", "Results lists what came out, from the phone and the NAS (the night shift's report too); Sort orders them (newest, oldest, by automation, by type, problems first). Tap one to read it; \"Continue in chat\" takes it into a chat.", "Results"),
        GuideStep("🔍", "Find and sort", "Automations: Sort (newest first, A–Z, by type, last run, next run) and 🔍 Search (names and instructions). Results: Sort (also by type), From: one automation's results, and 🔍 Search in names and text.", "Automate · Results"),
        GuideStep("☑", "Several at once", "Long-press a result to mark it, tap more, then All, $SIGN_SHARE Share or $SIGN_DELETE Delete (on the NAS too; Undo brings them back for a few seconds); ✕ ends marking.", "Results"),
        GuideStep("🔗", "Connectors", "Your calendar (⊘ Revoke gives the access back, as the app next closes) and up to 5 email accounts, read-only over IMAP. 📜 Set up IMAP explains app passwords; 📜 Set up Proton and ＋ Add Proton read Proton Mail through Proton's Bridge on your NAS (its certificate pinned on the phone and the NAS). Test tries the accounts one after another, a slow answer twice; a tested account folds to one line with its address. Each connector folds, with a line of where it stands. Connectors sits at the right of Automate's top row (Automate and Results on the left).", "Automate → Connectors"),
        GuideStep("🔌", "NAS agent", "Optional: your NAS runs automations even with the phone off. The link is encrypted; Test shows its certificate (the agent's log shows the same characters), each encrypted link and whether its key exchange is quantum-safe (ML-KEM: the phone's link to the agent, and the agent's to ntfy, SearXNG, email, the web and the Tiiny), and when the agent is older than this app expects. Set the agent up anew? ⊘ Forget certificate. 🔑 New key (agent 2.9.0): a new token and certificate, e.g. after a phone was lost; another app using the agent then needs the new token; not while a job or automation runs on the agent, and at most one every 5 minutes. Changing AGENT_TOKEN on the NAS (agent 2.9.1) replaces it again. With agent 2.9.0 the app hears at once when a result or a job changes. 📜 Set up temperatures: the NAS reads the Tiiny's temperatures every minute for the status panel. All set-up guides open offline too.", "Automate → Connectors → NAS agent"),
    )
    6 -> "Gallery" to listOf(
        GuideStep(SIGN_GALLERY, "Everything you made", "Images, sound, video, 3D and texts from Create, newest first. Images, videos (🎬) and 3D models (🧊) show as tiles: tap one to see it big, play it or turn it. Deleted by mistake? Undo at the bottom brings it back for a few seconds."),
        GuideStep("🗂", "Filter and search", "The chips filter by kind and task; search finds words in descriptions.", "Top"),
        GuideStep("📅", "Order", "Newest or oldest first, grouped by day, month, year or not at all.", "Top"),
        GuideStep("↔", "Open and browse", "Tap an item to open it big; swipe left or right for the next or previous one. There: $SIGN_DELETE delete, send to chat, $SIGN_EDIT edit (images), $SIGN_SHARE share.", "Each item"),
        GuideStep("☑", "Several at once", "Long-press to mark items, tap more, then share or delete them together (Undo brings them back).", "Each item"),
        GuideStep("🗃", "Copies on the Tiiny", "Texts sent to the Tiiny (descriptions, OCR, prompts) stay there by day, like chats: 🗃 at the top deletes them. Images, sound and videos it doesn't keep.", "Top right"),
    )
    7 -> "Translate" to listOf(
        GuideStep(SIGN_TRANSLATE, "Translate", "Text, a photo (a sign, a menu, a letter) or speech, with the models on your Tiiny."),
        GuideStep("🗂", "What to translate", "Text (Aa), Photo (📷) or Speech (👂) at the top. A photo can come from the camera or the phone.", "Top"),
        GuideStep("⇄", "Languages", "From (Detect finds it by itself) and To; ⇄ swaps them.", "Below"),
        GuideStep(SIGN_TRANSLATE, "Go", "\"$SIGN_TRANSLATE Translate into …\" starts it; the result can be copied or shared.", "Bottom"),
    )
    8 -> "Code" to listOf(
        GuideStep(SIGN_CODE, "Code with your Tiiny", "A coding model works with you on projects kept on this phone. Nothing leaves home unless you push it to GitHub."),
        GuideStep("🧠", "The model", "With nothing asked yet, Code opens with the recommended model for code (👍; one already loaded first); the button picks another (● = loaded), $SIGN_PLAY loads it; Send also loads it first, then sends.", "Top"),
        GuideStep("📁", "Projects", "The 📁 button picks a project or makes a new one; $SIGN_MORE beside it has more (new file, preview, share as .zip, GitHub, clear, delete).", "Top"),
        GuideStep("🔍", "Search", "🔍 Search finds the conversation's messages (↑ ↓ through them) and the project's files with every word (tap one to open it). With more than 5 projects, the 📁 menu has 🔍 Find a project.", "Top"),
        GuideStep("💬", "Ask · Build · Learn", "💬 Ask: questions and code to copy. 🛠 Build: the model writes and changes the files itself (✎ lines). 🎓 Learn: step by step, with a question at the end.", "Top"),
        GuideStep("💭", "Thinking", "💭 sets how deeply the model thinks first, as in Chat: Off, Auto (the decision model picks per request when loaded, else the helper when Auto thinking asks the helper, else the app's rule; never less than Medium here), Low, Medium, High, Very high, Max, Manual (thinks like Medium, with the room you type in the menu for Ask/Learn and for Build, 1k to 256k; learning still applies). Room per depth: Ask and Learn 8k · 16k · 24k · 32k · 64k, Build 16k · 32k · 48k · 64k · 128k; then learnt from the model's own requests (what 9 of 10 needed, plus half, never below half the fixed room; a request cut off asks for twice its room at once, up to Max). The 💭 menu shows it per depth, with Reset.", "Top"),
        GuideStep("⏳", "Thinking: room and loops", "Room is time: about 15 tokens a second on Qwen3.8-27B, so 128k can take over 2 hours. Above the answer, Show thinking follows it live. If the thinking goes round in circles, the app stops it, tries once more with a penalty on repeating, then without thinking, and says so. A model whose memory is too small for the room gets half as much, then half again.", "Top"),
        GuideStep("📄", "Files", "Files shows the project's files; tap one to read or edit it yourself.", "Top"),
        GuideStep(SIGN_ADD, "Attach", "$SIGN_ADD beside the message, as in Chat: up to 3 images (for a model that sees images, 👁; 1 for a model that refused more) or up to 5 files (PDF, Office, text), read on the phone and sent with that message.", "Beside the message"),
        GuideStep(SIGN_PLAY, "Preview", "Code can't run on the phone, but a web page can: $SIGN_PLAY Preview at the top shows index.html. A good first try: Build \"a simple to-do list as a web page\". The page may load libraries from the web but can't reach your home network (the Tiiny, the NAS); it can load from the web but not send to it (a form or upload there doesn't work in the preview); a link to the web opens in your browser; picking a file works. 🌐 Open in Chrome shows it in Chrome with everything a browser offers (the camera, the microphone): served only to this phone, read-only, and still kept from your home network (only encrypted addresses besides its own files); it stops 30 minutes after the last use.", "Top row"),
        GuideStep("🐙", "GitHub", "Copy a repository into a new project, push a project in one commit, or make a new private repository. A branch that isn't there yet is made from the main branch; after pushing to it, ⇄ Pull request opens on github.com to see the changes and merge them. Needs a GitHub token (the dialog links to where you make one; for pull requests it needs Pull requests: read and write).", "$SIGN_MORE → GitHub"),
    )
    9 -> "Start" to listOf(
        GuideStep("✨", "What would you like to do?", "Tasks instead of models: tap one and the right page opens with the right tool; the model is picked there. Back returns here."),
        GuideStep("✋", "Your order", "Long-press a card, then drag it where you want it (near the edge, the page scrolls). \"Original order\" at the bottom undoes it. Dragged while another order or Learn from use is on: your order from then on (learning off), starting from what you see."),
        GuideStep("⚙", "Start settings", "⚙ at the right of the title: the order (yours, A–Z by tile, A–Z by type: Automate, Chat, Code, Create with its kinds, Test, Translate), Learn from use (a tile counts once you tap it 3 times within 12 hours, so a stray tap moves nothing; the most used first, recent use counting more; within each type when sorted by type; it changes only when you come back to Start; ⊘ Forget learning below it clears what was learnt, after asking), and colours by type, on Start and elsewhere (the bottom bar, Create's kinds, the page titles; told apart with colour blindness too).", "Beside the title"),
        GuideStep("📲", "From outside the app", "Long-press the app's icon (Dictate, Chat, Translate copied text, Gallery). Widgets (pictograms only): \"Tiiny Remote\" (Chat, Dictate, Translate) and \"Tiiny status\" (whether the Tiiny answers, the chat model and the NPU, as the app last saw them; Chat). Quick Settings tiles (pull down twice, then edit the tiles): \"Ask Tiiny\" and \"Translate copied\"."),
        GuideStep("↗", "Share to the app", "In another app, Share → Tiiny Remote: text or a link, up to 3 images, or a document. You choose Chat (attached, ready to ask about; nothing goes until you send) or, for text, Translate."),
        GuideStep("📊", "Tests", "Decision test, Quality test, Speed test and System test open their part of the Test page; each card shows the latest result.", "Among the cards"),
        GuideStep(SIGN_MENU, "Open on it", "The sidebar's $SIGN_SETTINGS → Start with: Start.", "Sidebar"),
        GuideStep(SIGN_MENU, "The sidebar's order", "Start stays on top and Activity, Models and Settings at the bottom; the pages between start alphabetical. $SIGN_SETTINGS → Order (↑ ↓) puts them as you like.", "Sidebar"),
    )
    10 -> "Test" to listOf(
        GuideStep("🎓", "Test your models", "Measure on your own Tiiny which model decides best how deeply to think, which answers best, which is quick and whether a helper beside it pays off, and check every connection at once. The parts, alphabetical: Decision test, Quality test, Speed test, System test, Test automations. With the NAS agent set up, tests run there (the phone can sleep; Stop reaches them), else on the phone."),
        GuideStep("🩺", "System test", "One tap checks what the app's own Test buttons check: the Tiiny (key, TiinyOS, unlocked), unlocking after a restart, the token count, the Model Store, the live channels, each email account and calendar, the NAS agent (version, night shift, temperatures), web search, SearXNG, app updates and the VPN. It only reads: nothing is sent, downloaded, installed or loaded, and the Tiiny is unlocked only if it's locked. ✓ works, ✗ with why and → what to do, — skipped or not set up; the list also goes to the log.", "Test → System test"),
        GuideStep("📊", "Speed test", "Each model alone, the main model writing code (the Tiiny's speculative decoding guesses code better than prose, so it's often faster: the speed for Code), both at once, the helper twice at once, a real helper job (seconds until a chat is condensed), and the repeated start (does the Tiiny reuse what it has read?). Prompt enhancer models aren't offered here or in the quality test: they rewrite prompts instead of answering them. Models: \"Only the loaded pair · clear the lists\", or up to 3 helpers × 9 main models, each pair loaded and tested in turn; your models come back at the end. In the list, a green ✓ marks a model tested already in that role (helper or main model), an amber ? one not tested yet. Test runs: how often each pair is tested.", "Top"),
        GuideStep("🏆", "Statistics", "📊 Statistics: tables you sort with the chips above them (your chats; each pair: Best together, Fastest main, Fastest at code, Quickest helper; the main model's own writing speed where the Tiiny reports it, its wait for the first word and its draft gain for code; and whether the helper condenses pages), 🏆 marking the best of a column; the quality test's 📊 shows each level the same way. $SIGN_INFO shows what the test sends, word for word.", "Top"),
        GuideStep("📊", "Statistics", "📊 Statistics under each test: tables of the results; Installed on Tiiny beside the title shows only the models on the Tiiny now (ranks counted among them; the others stay stored); Quality shows its last three tests. Tap a column's heading to sort by it (numbers best first, text A–Z; tap again for the other way, ▼/▲); long headings take two lines. 🏆 marks the best in a column.", "Under each test"),
        GuideStep("⚡", "Fast helper model", "Under Speed test, as the test is about it: a small second chat model for side jobs (naming chats, follow-up ideas, condensing). Pick one that fits beside your main model and answers without thinking first; never your chat model itself. 👍 marks the recommended ones, and any model the speed tests found about as quick at a helper's job. $SIGN_PLAY beside the menu loads it, ■ unloads it. In the chat's options, ⚡ Helper switches it on or off. Load automatically when useful: loads it beside a chat model it's at least 25% faster than (speed test), only if it fits (nothing is unloaded for it) and never during a test, on the phone or the NAS; unloaded by you, it waits until other chat models load.", "Speed test"),
        GuideStep("🔀", "Decision test", "Which model decides how deeply to think (Thinking on Auto) and which questions go to the helper. Models ▾: chat models and classification models (like d3), by default those at most 9% of the NPU (a decision model stays loaded beside the chat model); each answers the same 12 questions with a known depth. A classification model only picks an option (quick), a chat model writes a word. Ranked: fitting first, then right answers, time and size; 📊 Statistics, 🌙 Tonight on the NAS. When a classification model is unsure (under 60% for its first choice), it takes the deeper of its first two.", "Test → Decision test"),
        GuideStep("🔀", "Decision model", "Chosen here as the helper is in Speed test: Automatic (a d3 model, by its name) or any classification model, with its NPU share and latest result; a warning when it's too big or leaves your biggest chat model no room. $SIGN_PLAY loads it, ■ unloads it; Keep it loaded opens Settings → Always ready. 🔀 Easy questions to the helper: with Thinking on Auto and the decision model and the helper loaded, a question it rates easy, in a chat up to about two pages with nothing attached and no web search, is answered by the faster helper; the chat keeps its model.", "Test → Decision test"),
        GuideStep("🎓", "Quality test", "Models: choose up to 9 (a green ✓ marks one graded already on the chosen tasks, an amber ? one not yet); each answers the same tasks, then the best model by quality so far (before any results: the recommended chat model, else the largest that thinks) grades each task's answers side by side, blind (A, B, C… shuffled); when that grader is among the tested models, the second best grades its answers too, so no model grades itself (for an older test, Grade them by … does it afterwards, from the answers kept).", "Quality test"),
        GuideStep("✓", "Checked, kept, compared", "Tasks with one right answer are checked by the app's code instead. $SIGN_INFO shows every task and prompt word for word. While a test runs on the NAS, you can choose the next models (speed or quality) and put them in 🌙 Tonight. The Reference keeps its grader (Reference graded by, under Tasks), so its results compare over months; another one chosen there grades them again with Gaps.", "Quality test"),
        GuideStep("🪜", "Three levels", "Quick check, the floor (3 tasks with one right answer, no grader); Reference (those 3 and 5 graded, never changed, so grades compare over months: strong or weak); Quality (the best model by quality writes 5 harder graded tasks and the app adds 3 harder ones it checks: the best among the strong).", "Quality test → Tasks"),
        GuideStep("✦", "Quality sets", "Tasks: Reference or the current Quality set; ✦ New Quality set (or 🌙 Tonight; once a month by itself with the night shift on): the first is written whole by the best model; after that task by task: a task is written anew by the model best at it and graded by it for all others (its own answer by the second best at that task); a task whose writer is still the best (or tied) stays as it is. A renewed task in a set with results becomes a gap: the set and all other grades stay, the old grade of that task leaves every result, and Gaps (tonight) asks each model only the new task, graded by its writer. When three in four models (at least 3) score 9 or more, it says the tasks have become too easy. Writer ▾: Automatic (task by task), or a model at 1st or 2nd place by quality (ties all listed; 3rd place too when 1st and 2nd are one model each and it's at most 0.3 behind), installed only; with Whole set it writes every task of the next set (and grades them, its own answers by the second best), else only where there's no clear best (ties, the first set).", "Quality test → Tasks"),
        GuideStep("🌙", "Test automations", "Four switches in Test → Test automations, and below Gaps: ⟳ Check for gaps (counts every open gap afresh, by kind, with about how long), ▶ All gaps now and 🌙 All gaps tonight (every gap at once, in blocks: 8 Reference models or speed pairs, 4 Quality, renewed or more-room models, one kept test; asked first). Quick check: every chat model once, and again after an update, whenever the Tiiny is free (it waits while you use it). Reference and Quality: the models without results, in a night shift with nothing else queued, one level a night (up to 8 models for the Reference, 4 for Quality), the recommended ones first, graded by the best model by quality. For clean timing, every test starts from a clean slate: only the model being tested (or grading) is loaded, on the phone and on the NAS (agent 2.7.5); the others come back afterwards (Always ready waits meanwhile).", "Test → Test automations"),
        GuideStep("🧩", "Gaps", "When there's nothing new to test, what's out of date or incomplete is tested again in the empty night shift, one kind a night, the recommended models first. First renewed Quality-set tasks: each model with a result in that set answers only them (up to 4 a night), graded by their writer, and its result is whole again once graded. Then the kept tests: their missing answers, and a grader's own answers graded by the second. Then tasks answered without thinking (✱): asked again with twice the room to think from the start, the task most models share, up to 4 a night. Then Reference results of models updated since or graded by another grader than today's, Quality results of updated models, speed pairs with \"—\" columns or an updated model; each gap is tried once. A Gaps job taken out of the queue (✕) gives its gaps back.", "Test → Test automations"),
        GuideStep("🌙", "Tonight", "Greyed without the NAS agent or with the night shift off (a tap says which). With the night shift on (Settings → Night shift), 🌙 Tonight puts a test in the NAS's night queue instead: the results are here in the morning. \"Open the queue →\" shows what waits. When the Tiiny is hot (80 °C or more), the NAS waits for it to cool first; a test with an NPU fault or a hot Tiiny is marked ⚠ in 📊 Statistics.", "Under each test"),
        GuideStep("■", "Stop", "The red ■ Stop asks first: after this step (nothing half-measured is kept), or now.", "While a test runs"),
        GuideStep(SIGN_REFRESH, "Only what failed, again", "When pairs of a speed test don't finish, or a quality test is missing answers or grades, the page lists them: $SIGN_REFRESH tests only those again (or 🌙 Tonight). Quality tests: the last five that miss something (or whose grader graded its own answers) are listed, each with a chip per model (mark the ones to ask; ✕ forgets the test: tap twice, red the first time). It keeps the answers and grades that came and asks only the rest; the completed grades replace the incomplete ones.", "Under each test"),
        GuideStep(SIGN_REFRESH, "Graded again", "Only the tasks with a new answer are graded again (their answers are graded side by side, so all of that task's answers), the others keep their grades. A model whose thinking runs out of room (no answer, or one cut off) is asked again with twice the room (◆ marks that grade), then, if it runs out again, once more with thinking off (✱). A grader that thinks to its cap without grading gets the most room (32k) once more; long answers (as the reasoning task's) get it from the start. Every statistics window has Share, Clear history (tap twice) and ✕.", "Under each test"),
    )
    else -> "This page" to emptyList()
}

/**
 * A guide laid over the page: the page stays visible behind a light shade, the steps in a card at the bottom with
 * Back, Next and Skip.
 */
@Composable
fun GuideOverlay(title: String, steps: List<GuideStep>, onClose: () -> Unit) {
    if (steps.isEmpty()) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }
        return
    }
    var i by remember(steps) { mutableIntStateOf(0) }
    val step = steps[i.coerceIn(steps.indices)]
    // Its own window over the page (which stays visible, shaded); taps beside the card do nothing.
    androidx.compose.ui.window.Dialog(
        // Back goes to the step before; on the first step it closes the tour. A tap outside closes it too.
        onDismissRequest = { if (i > 0) i-- else onClose() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) { AppScale {
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.BottomCenter,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp).navigationBarsPadding().padding(12.dp),
            elevation = CardDefaults.cardElevation(8.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$title · ${i + 1} of ${steps.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClose) { Text(if (i == steps.lastIndex) "Close" else "Skip") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SignText(step.icon, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 30.sp), modifier = Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(step.title, style = MaterialTheme.typography.titleMedium)
                        if (step.where.isNotBlank()) SignText("📍 ${step.where}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    SignText(step.text, style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Dots: where in the guide you are; tap one to jump there.
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (n in steps.indices) Box(
                            Modifier.size(if (n == i) 10.dp else 8.dp)
                                .background(
                                    if (n == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    CircleShape,
                                )
                                .clickable { i = n },
                        )
                    }
                    if (i > 0) TextButton(onClick = { i-- }) { Text("Back") }
                    Spacer(Modifier.size(4.dp))
                    Button(onClick = { if (i < steps.lastIndex) i++ else onClose() }) { Text(if (i < steps.lastIndex) "Next" else "Done") }
                }
            }
        }
    }
    } }
}
