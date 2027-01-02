package app.tiinyremote

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * After an update: only what's new since the version used before (not the whole tour again), each with a button to
 * where it is. Not after the first install (the welcome tour shows everything then).
 */
object WhatsNew {
    data class Item(val sign: String, val title: String, val text: String, val go: String? = null, val label: String = "")

    /** How many versions the window shows in full; the older ones behind "Show older". */
    const val NEWEST = 3

    /** Newest first. Each version's own changes. */
    private val BY_VERSION: List<Pair<String, List<Item>>> = listOf(
        "5.9.7" to listOf(
            Item("⬆", "A TiinyOS update, to its end", "While it installs the status bar says Updating; when it waits for the restart, Restart due with the button Restart to finish, and a notification comes when the app isn't open. Before, the app took the Tiiny for locked and tried to unlock it.", "osupdate", "TiinyOS update"),
            Item("🏠", "One oldest NAS agent for tests", "Tests and the night queue need NAS agent ${NasAgent.LOWEST} or newer and say so. Before, each kind of test had a lowest version of its own. Automations, results, temperatures and alerts go on with an older agent.", "automations", "Automate"),
            Item("📊", "Statistics look after themselves", "Results that can't be read are kept aside for every test, not only for the Quality test, the others stay, and the log says so.", "test", "Tests"),
            Item("↗", "Share says when it can't", "When Android refuses to share a text, the app says so. Before, nothing happened."),
        ),
        "5.9.5" to listOf(
            Item("🖼", "The Gallery writes in the background", "Its list is kept in memory and saved off the screen's thread. A text over 4,000 characters has a file of its own; 🔍 still finds words anywhere in it.", "gallery", "Gallery"),
            Item("🌡", "Strong red for what matters most", "A load from 91%, 80 °C and more, the Tiiny offline, an NPU fault, less than 20 GB of storage. A load of 76 to 90% stays light red."),
            Item("▤", "One figure for the NPU", "The status bar, its panel, the Models page and the widget add up the loaded models the same way: by what each really takes, where that is known.", "models", "Models"),
            Item("❓", "Shorter steps in ?", "The long steps are split by subject, and the text uses the height of the screen."),
            Item("⚙", "Explanations off hides all of them", "Also in Tests, Create, the downloads and Start's settings. What is open, what something needs and what it costs always shows.", "settings", "Settings"),
            Item("👍", "The review judges everyday chat by chat", "Recommended models' review no longer asks for coding benchmarks for \"Chat, fast\"; code has a line of its own.", "models", "Models"),
            Item("🛡", "Tailscale when WireGuard sleeps", "Away from home, when WireGuard didn't come on, the change to the secondary VPN ended without a word. It is made now, and when it isn't, the log says why.", "vpn", "VPN"),
            Item("🧹", "Small things", "Times and dates written one way, error lines of one size, one ✕ per window in the Gallery's pickers and Disk clean-up."),
        ),
        "5.9.4" to listOf(
            Item("⏳", "Waiting, and for what", "A question sent while the Tiiny is at work waits for any test, the recommendation review and a helper that loads its model, and says which it is. Before, some of them weren't waited for.", "chat", "Chat"),
            Item("⏩", "Answer now in Code", "Pressed while a file is being written, the step is dropped and the model says what is done. Before, it was asked to send the file again, so the press did nothing.", "code", "Code"),
            Item("📄", "More kinds of documents", "OpenDocument, EPUB, RTF and web pages are read wherever a document goes in: Chat, projects, Gallery, Translate. Before, only Read text knew them.", "chat", "Chat"),
            Item("↗", "Share up to 10 at once", "Several documents can be shared to the app in one go, as several images could; the window says when some were left out."),
            Item("🗣", "Read answers aloud, on wide screens", "The switch now stands among the chips of a tall or wide layout too. It was only in the Chat options menu."),
            Item("✅", "A test says when it is finished", "Decision, Memory, Reuse, Temperature and Translate test end with a notification too, as Speed and Quality do.", "test", "Tests"),
            Item("👍", "Recommended models follow at once", "Clear history takes its figures out of 👍 in the same moment. The model that draws SVG is now recommended in Vectorise and looked at by the review.", "models", "Models"),
            Item("📅", "Birthdays in the NAS's calendar", "Monthly and yearly events are repeated, and a rule the NAS can't work out is said. An odd email no longer ends the whole summary. Needs NAS agent 2.10.2.", "automations", "Automate"),
            Item("🔒", "The log names nothing of yours", "Your files are named by their kind at most, and a question or an image sent to the NAS by its number, on the phone and on the NAS."),
        ),
        "5.9.3" to listOf(
            Item("📄", "Mends to 5.9.2's additions", "A file's card in the Gallery shows its first 4,000 characters (⛶ Full shows all). Several files added at once each keep their message, and so do images and files shared together."),
            Item("🗣", "Read aloud where it fits", "Not offered on a Compare, Rank or Classify result, which is a list of scores. In the full view its note now shows as well."),
            Item("⏱", "Context rounded", "The context line's percentage is rounded, not cut: 18.9% reads 19%."),
            Item("🔒", "No file name in the log", "A file that couldn't be imported into the Gallery is logged without its name; the reason stands on screen."),
        ),
        "5.9.2" to listOf(
            Item("⏱", "When, how much, how fast", "Under each message in Chat and Code stands its time; under an answer also its tokens and speed. Above the message box: how much of the model's context the chat fills.", "chat", "Chat"),
            Item("🎤", "Dictate in more places", "The microphone now also stands at Create's longer fields, in Code's message box and at an automation's goal."),
            Item("📄", "Text tools take files and images", "Classify, Compare and Rank add text from Camera, Files, Gallery and Photos: two files, or two photographed pages, can be compared."),
            Item("📄", "Files in the Gallery", "Import file, or Share → Tiiny Remote → Gallery, keeps a file's text under Text → File. From there it goes to Chat and into the Text tools.", "gallery", "Gallery"),
            Item("🎓", "Next Quality set", "Writer, Whole set, New Quality set and Tonight now stand together in a part of their own at the bottom of the Quality test.", "test", "Tests"),
            Item("🗣", "Read aloud in the Gallery", "A text result there (read text, a description, a transcript, a file) can be read aloud, as an answer in Chat."),
            Item("✦", "Improve prompt for video", "As for an image: a chat model rewrites the clip's description, with what moves and how the camera moves."),
        ),
        "5.9.1" to listOf(
            Item("▤", "The Tiiny's state by its name", "The status panel said \"Tiiny offline\" also while checking, or with a rejected key. Now it and the status bar say which it is."),
            Item("⚠", "Out of date, in every test", "Memory test, Reuse check, Science and Truth test say at their top which results are older than an update."),
            Item("🔬", "Science: right of counted", "In a model's 📊 and under 👍 the Science test stands as \"45 right of 50 counted\", no longer as a mark of 10."),
            Item("📁", "Project files: close the window", "Files added to a chat project go on being read when its window is closed."),
            Item("🎨", "Status colours you can read", "Green, orange, amber and red have a shade for dark and one for light pages."),
            Item("⬆", "Install after a download", "After the download of TiinyOS 0.1.65 the card said nothing newer was offered, and Install stayed grey. A downloaded version newer than the installed one can now be installed."),
            Item("🎓", "A test from Start comes to the top", "A test tile on Start opened its test on the Tests page, but often below the screen's edge. The page now scrolls to it."),
            Item("🛡", "VPN, not only WireGuard", "The tour and the texts say VPN where Tailscale works too. Unlocking and the NAS still need WireGuard or home."),
            Item("🛡", "Long pages checked at once", "A page or file with very long lines could hold up the check for hidden instructions. It no longer does, here and on the NAS (agent 2.10.1)."),
        ),
        "5.9.0" to listOf(
            Item("🔬", "Science test: its own name", "A Science run is called \"Science test\" in its status and log lines, on the phone and on the NAS."),
            Item("🎓", "Quality, Science, Truth: each its own line", "Each part shows only its own test's progress and result, and keeps its own line for tonight's queue."),
            Item("📊", "Newest results stay", "A model's newest result of each set is kept, whatever came since."),
            Item("⏱", "Estimates: Science and Truth apart", "The Science test and the marking of Truth answers have time figures of their own, apart from the Quality sets'."),
        ),
        "5.8.164" to listOf(
            Item("👍", "Recommended models: the Truth test", "A pick shows its Truth result. For Chat, careful it breaks a tie between models level in quality."),
            Item("⚖", "Truth test: marks and names", "The log says where a mark was neither 10 nor 1. A Truth run is called \"Truth test\" in its lines."),
        ),
        "5.8.163" to listOf(
            Item("⚖", "Truth test by itself", "Tests → Test automations → Truth: one model without a Truth result a night. Off until you switch it on."),
            Item("✱", "Truth test: quicker", "A model whose thinking runs out of room is asked once without thinking (✱). A grader testing itself is marked by the second best alone."),
        ),
        "5.8.162" to listOf(
            Item("✎", "Chat: code in colours", "Code in an answer is coloured as in Code. In Code, ⤶ Wrap is on at first: long lines go on in the next line."),
        ),
        "5.8.161" to listOf(
            Item("⚖", "Truth test", "Tests → Truth test, with a tile on Start: 40 mixed questions. Does a model make things up, correct a false claim, and still know what is real?"),
        ),
        "5.8.160" to listOf(
            Item("👁", "Code: see what a step changed", "👁 Changes beside \"✎ edited\": lines gone in red, new ones in green, with line numbers. Compare with GitHub looks the same."),
            Item("✎", "Code in colours", "The language's words, quoted texts, comments and numbers each in their colour, in answers, Changes and Compare."),
            Item("⤶", "Code: wrap long lines", "A chip in Code's row: long lines of code go on in the next line, or stay whole and scroll sideways."),
        ),
        "5.8.159" to listOf(
            Item("▁", "A stripe that shows it is working", "A thin moving stripe along the bottom of the answer being made in Chat and Code, and under Translate's status line."),
        ),
        "5.8.158" to listOf(
            Item("⏩", "Answer now, the whole time", "While the model thinks, searches or reads pages: no more tools, and it answers from what it has found. It was gone after the first line."),
            Item("⤓", "Scrolling while an answer is written", "The chat follows only at its very end; scrolling up a little no longer jumps back down."),
            Item("📄", "Read text: a PDF two ways", "A PDF with text of its own is read by that text, whole and without the model; scans page by page as images. Two chips change the pick."),
        ),
        "5.8.157" to listOf(
            Item("🌐", "Search queries are checked", "A query over 200 characters, or one that looks as if it holds a key or a password, isn't sent. In Chat, Code and automations."),
            Item("🌐", "Hidden page text is left out", "Text a page or an email hides from its reader no longer reaches the model (NAS agent 2.9.59 does the same)."),
            Item("🌐", "Pages that give instructions are named", "A page, a result or an email that seems to instruct the model gets a line in Activity; it still counts as data only."),
            Item("🧩", "Code: after a secret file, no web", "Once a file that looks secret was read, the web isn't used for the rest of that answer."),
            Item("📄", "Excel, EPUB and RTF read better", "Excel sheets by their names and tab order; EPUB chapters in the book's order; RTF with the right letters, dashes and quotes."),
            Item("🖼", "Smaller things", "NAS-made results keep their model; a zoomed image stops at its edges; a search of a large network says which part it asked."),
            Item("✦", "Two small mends in Create → Image", "Strokes in Mark what to change follow a resized image; the characters' note says whose seed is used."),
        ),
        "5.8.156" to listOf(
            Item("✦", "A check that comes back empty", "New Quality set on the NAS: the checker is asked once more without thinking (agent 2.9.58), and the app names it if it still can't."),
            Item("📄", "Text files with ä ö ü", "A CSV or note from Excel or Notepad no longer shows � for umlauts and accents; UTF-16 files are read too."),
            Item("🗣", "A dialogue line without a name", "It goes on in the voice that spoke last, not in the newest one."),
            Item("✦", "New Quality set names its writer rightly", "Tonight's line named the grader, not the writer you chose. The right model wrote all along."),
            Item("✦", "Rules sweep, round 4", "Share in Chat lists As PDF before As text; one long log line became two sentences."),
        ),
        "5.8.155" to listOf(
            Item("📊", "Marks you can read", "Writer and \"graded by\" menus show a model's marks as 9.8 / 9.2 and never cut them; a long name is cut instead."),
            Item("✦", "One way to write a percentage", "\"80%\" everywhere, the alerts too. The NAS agent's alerts follow with agent 2.9.57."),
            Item("✦", "Classify keeps its questions", "Create → Classify text: the questions stay when you leave the page."),
            Item("✦", "Small mends from the rules sweep", "Improve prompt and a song's track buttons follow Labels; Resolution chips scroll; a result's buttons wrap on a narrow screen."),
        ),
        "5.8.154" to listOf(
            Item("🔬", "Science results in one place", "The Quality statistics no longer show the Science table. Clear history there leaves the Science results alone."),
            Item("✦", "Code: room to type", "With the Files list open, the keyboard no longer squeezes the box you type in: the list keeps to two rows while you type."),
            Item("✦", "Power has its own heading", "Settings → Tiiny: Power off and Restart stand under \"Power\", above the TiinyOS update."),
        ),
        "5.8.153" to listOf(
            Item("🔬", "Science test: a part of its own", "Tests → Science test, with a tile on Start, statistics of its own and a switch in Test automations. It is no longer under the Quality test's Tasks.", "test", "Science test"),
            Item("🔬", "15 harder science questions", "Three in each field, 50 in all. A model with a result answers only its open questions; its other answers stay."),
            Item("👍", "Scientific work follows the Science test", "3 right answers or more is a clear gap. Below that two models are tied and the clearly quicker one goes first."),
        ),
        "5.8.152" to listOf(
            Item("✦", "Quality set: the writer's unusable reply is kept", "When a writer's reply holds no tasks, Activity now shows how it began and ended. The writer is also told more plainly that the current tasks are examples, not work to do.", "test", "Quality test"),
            Item("✦", "A lost kind comes back", "A kind of task that a Quality set lost is named under Writer and asked for again in the next whole new set."),
            Item("👍", "Scientific work: new picks", "Qwen3.8-27B first, DaisyRose-27B-Turbo second, both with 34 of 35 right in the Science test. Sage-A1.5-Turbo (31) is no pick any more."),
        ),
        "5.8.151" to listOf(
            Item("🔓", "Unlock over Tailscale", "Unlocking goes to the Tiiny's Tailscale address while the app reaches it that way. By itself only the saved login key is sent, never the password. Not tried on a locked Tiiny yet."),
            Item("👍", "Recommended models: A to Z", "Inside each chapter the functions now stand A to Z. Translate's second pick is DaisyRose. A fast pick no longer changes because one test puts it a hair behind."),
            Item("📡", "Quieter live channels", "One line for both channels, connected said once, and a loss that is over in ten seconds isn't said at all."),
            Item("🧠", "Memory test: loaded only", "A model measured without its work no longer reads \"0% at most\": the line says it wasn't measured at work."),
            Item("⚠", "A tool call left as text is said", "When a tool call stays on screen as text, Activity now has a line for it."),
        ),
        "5.8.150" to listOf(
            Item("🔬", "Science test: out of room is not solved", "An answer that reaches the length limit without a result now counts as wrong, not as unanswered. A formatting slip in an answer that ended by itself stays uncounted."),
            Item("🔬", "Science test: a lone number counts", "An answer that is one number and nothing else counts without ANSWER: in front."),
        ),
        "5.8.149" to listOf(
            Item("🔬", "Science test: only the unreadable answers again", "An answer without a readable ANSWER line now counts as missing. Under the tests still to finish, Ask only these again asks just those questions; the rest of the run stays. A wrong answer isn't asked again."),
            Item("✓", "Tests checked by the app can be asked again", "A Quick check or Science test with missing answers said \"No grader: pick one first\" and could never be completed. Now it can; Gaps completes a Quick check by itself too."),
        ),
        "5.8.148" to listOf(
            Item("🔬", "Science test: what a model wrote", "For every wrong or unreadable answer the log now holds the number expected, what the app read and the model's ANSWER line. A run kept as still to finish says it once at the next start."),
        ),
        "5.8.147" to listOf(
            Item("🪜", "The NAS keeps its tools to the last step too", "NAS agent 2.9.56: the recommendation review and automations with tools no longer send their last request without tools. A call past the limit isn't carried out and can't pass for the answer."),
        ),
        "5.8.146" to listOf(
            Item("🪜", "No more raw tool calls at the step limit", "Code and Chat keep their tools to the last step. At the limit the model is told to sum up; a call that still comes isn't carried out, and the answer says so. Found by Tiiny support."),
            Item("📄", "What Code did with the files", "An earlier turn's file steps now reach the model as an app note in your next message, no longer as a sentence in its own answer. It used to repeat that sentence without doing anything."),
            Item("✦", "The tasks before are checked too", "When a new Quality set is checked, the second model also reads the tasks in use before (NAS agent 2.9.55). A whole new set goes without a kind whose new and old task both have a fault."),
            Item("⬆", "TiinyOS update: a heading of its own", "Settings → Tiiny always shows TiinyOS update with its three buttons. Greyed, each says why when tapped."),
        ),
        "5.8.145" to listOf(
            Item("⬆", "TiinyOS update by three buttons", "When a newer TiinyOS is offered, Settings → Tiiny has Download, Install and Restart to finish. Each is your tap; Install and Restart ask first. Nothing happens by itself. Not tried on a Tiiny yet: no update was on offer."),
        ),
        "5.8.144" to listOf(
            Item("✦", "A new Quality set: your stop ends it", "Stop writing the set now shows during the check too. Interrupt, or unloading the model yourself, also ends the making. Before, the app took that for a failed check and asked the next model.", "test", "Tests"),
            Item("✦", "No check of a reply without tasks", "A writer's reply no tasks can be read from is no longer checked by the second model (NAS agent 2.9.54), and the app says why it was unusable: no list, a list cut off, or too few tasks.", "test", "Tests"),
        ),
        "5.8.143" to listOf(
            Item("🔌", "TiinyOS update: a first look", "Once per TiinyOS version the app asks the Tiiny whether it is ready for an update and which update job runs, and writes the answers' field names into Activity. Only read: nothing is downloaded or installed. The three buttons come on what it answers."),
        ),
        "5.8.142" to listOf(
            Item("🎓", "Science test (pilot)", "In the Quality test, Tasks: Science asks 35 questions with one right number each, in five fields and five harder ones beside. The app checks every answer; no grader. Slow with thinking models: use 🌙 Tonight.", "test", "Tests"),
        ),
        "5.8.141" to listOf(
            Item("✨", "Seven more tiles on Start", "Memory test, Reuse check, Temperature test and Translate test, and Create's text tools: Classify text, Compare texts, Rank documents. In an order of your own they come at the end.", "start", "Start"),
            Item("👍", "Scientific work has its models", "Sage-A1.5-Turbo first, made for science; Qwen3.8-27B second, with the best published science score in the Store and good with long documents. By public benchmarks: no test of this app ranks science yet.", "models", "Models"),
            Item("🎬", "Video: a second pick", "MiniMax-H3-Turbo stays first, now with its place on the open models' board as the reason; Pika-H3-Flex-Turbo is the second pick."),
        ),
        "5.8.140" to listOf(
            Item("🛡", "The primary VPN switches by itself", "The two switches (on away from home, off again at home) moved to the top of the VPN page and apply to your primary VPN, Tailscale as well as WireGuard.", "vpn", "VPN"),
            Item("⇄", "Change to the secondary", "With both set up: a primary that doesn't reach the Tiiny within 30 seconds of being switched on is switched off and the secondary on. The primary is tried again when your network changes.", "vpn", "VPN"),
            Item("🛡", "WireGuard on and off by name", "Two buttons in WireGuard's part, like Tailscale's. A button by name switches just that VPN, with no change to the secondary.", "vpn", "VPN"),
        ),
        "5.8.139" to listOf(
            Item("🎓", "Test is called Tests", "The page with the tests is named Tests: in the menu, its guide and wherever the app points to it. The Activity chip says Tests too. A tile on Start is still one Test. NAS agent 2.9.53 says it the same way.", "test", "Tests"),
        ),
        "5.8.138" to listOf(
            Item("📡", "Live channels after a VPN change", "The live NPU status and live models come back at once when a VPN comes or goes or you leave home. After switching from Tailscale to WireGuard they stood off for an hour."),
        ),
        "5.8.137" to listOf(
            Item("🌐", "Web search in Code", "A Web search chip in Code: switched on, the model may search the web and read pages from its own results, for the documentation of a library or an API it doesn't know. Off at first.", "code"),
            Item("📁", "Folders in the pickers", "Picking an image or audio from the Gallery now shows your folders as chips, as the Gallery does, and remembers the one you chose."),
            Item("☰", "Test and VPN below Settings", "Both moved to the menu's last part: Activity, Models, Settings, Test, VPN."),
        ),
        "5.8.136" to listOf(
            Item("🛡", "A VPN page", "WireGuard and Tailscale now have a page of their own in the menu. A switch says which is the primary VPN, the one Turn VPN on switches; it is grey until both are set up. Both can be switched by hand there.", "vpn"),
            Item("📲", "The Tiiny over Tailscale", "While the Tailscale app's VPN is on away from home, the app reaches the Tiiny at its Tailscale address. The NAS isn't reached that way, so Automate and the tests on the NAS need WireGuard or home."),
        ),
        "5.8.135" to listOf(
            Item("📲", "Trial: switching the Tailscale app", "Two buttons in the Tailscale card ask the Tailscale app on this phone to switch its VPN on or off, and say which way of asking worked. Nothing switches by itself."),
        ),
        "5.8.134" to listOf(
            Item("🧹", "Disk clean-up on the Models page", "It moved from Settings → Tiiny to the installed models, beside the free space on the Tiiny. The steps are the same."),
            Item("📶", "Try over Tailscale", "A trial button in Settings → Tiiny: with the Tailscale app on on your phone it asks the Tiiny once at its Tailscale address and says whether it answers there."),
        ),
        "5.8.133" to listOf(
            Item("📡", "Tailscale: a change under way", "While the Tiiny is still switching on or off, the card says so and its ✕ button reads Cancel, not Cancel the sign-in."),
        ),
        "5.8.132" to listOf(
            Item("📡", "Tailscale on the Tiiny", "Settings → Tiiny shows how the Tiiny's own Tailscale stands and lets you sign it in, switch remote access on and off, and sign out. You sign in on Tailscale's own page. First build: tried on no Tiiny yet beyond the status."),
        ),
        "5.8.131" to listOf(
            Item("🔌", "A notice for a newer TiinyOS", "The app looks once a day, and when Settings → Tiiny or About opens. A new version is told once, with Tiiny's notes when it gives any. Installing stays with the TiinyOS app on your PC."),
        ),
        "5.8.130" to listOf(
            Item("🏠", "NAS agent 2.9.52", "A test no longer pauses for the Tiiny's daily summary because its own model is running; only when the Tiiny says a summary run has started."),
            Item("🏠", "Update check at home", "With a Tiiny on Wi-Fi and cable, the one-time TiinyOS update check held the home Wi-Fi for not home and was never asked. It now looks at both addresses."),
        ),
        "5.8.129" to listOf(
            Item("🌐", "The Translate test chooses for the translation task", "With Writer on Automatic, a Quality set's translation task is written, checked and graded by the best models in the Translate test, not by that task's own marks."),
        ),
        "5.8.128" to listOf(
            Item("✦", "Any model can write a Quality set", "The Writer menu lists every chat model on your Tiiny, by result, with its grade and Translate mark. Until now only the top two or three could be chosen.", "test", "Tests"),
            Item("📊", "Clear one table", "In the Quality statistics, Clear this table deletes one set's results and leaves the others."),
        ),
        "5.8.127" to listOf(
            Item("🎓", "No dialect in the Translation task", "A Quality set's translation task asked for Zurich dialect and graded by spellings. Writers are now told: a standard written language only. Renew the task once.", "test", "Tests"),
            Item("📊", "Why a mark is what it is", "In the Quality statistics, tap a mark to read the grader's reason. Kept for tests from this version on."),
            Item("🏆", "The tests' mark on confirmed picks", "A recommended model your tests measured and left first now carries the 🏆 and today's figures, under By your tests."),
            Item("🗣", "Read another answer", "🗣 on another answer stops the running reading and starts that one."),
            Item("🏠", "NAS agent 2.9.51", "A Decision-test question that gets no answer is written to the log with its reason."),
        ),
        "5.8.126" to listOf(
            Item("🔬", "Scientific work", "A new function in Recommended models. It has no pick to start with: ✦ Update with the Tiiny's AI looks for the best science model in the Store.", "models", "Models"),
            Item("👍", "Every model is a candidate", "The review now offers and may pick models with abliterated, heretic or uncensored in the name too. The next review looks at every function again."),
            Item("🏠", "NAS agent 2.9.50", "Looks up benchmark numbers for those models as well."),
        ),
        "5.8.125" to listOf(
            Item("🗣", "Live speech stays on", "One error of the Tiiny in the middle of a speech no longer switches live speech off until the app restarts; the next text is tried live again."),
            Item("🖼", "First frame, kept across pages", "Extending a video's first frame goes on when you leave the Video page; back there, the result is the first frame."),
            Item("💻", "Gallery, Code projects", "Closing a project's preview goes back to the Gallery it was opened from. Under the Code chip, Import and the folder buttons are no longer shown."),
        ),
        "5.8.124" to listOf(
            Item("🗣", "Answers read as they are written", "Chat options → 🗣 Read answers aloud: an answer is spoken sentence by sentence while it is written. ■ Stop reading ends the voice, not the answer. Off to start with.", "chat", "Chat"),
            Item("📊", "Measured in the log", "Each answer read this way gets a line: how soon the first sound came, the longest pause, and how fast the model wrote meanwhile."),
        ),
        "5.8.123" to listOf(
            Item("🖼", "A video's first frame, fitted", "When your image has another shape than the clip, Video says so and offers to extend it to the clip's shape; the result becomes the first frame.", "create", "Create"),
            Item("★", "Sizes you keep in Extend", "★ Keep this size keeps a width and height as a chip. The two sizes of a 480p video's first frame are offered beside your own."),
            Item("■", "A stop is a stop", "The ■ Stop in the status line while something is read aloud was logged as a failure. Fixed, for Translate too."),
            Item("🏠", "NAS agent 2.9.49", "An answer the Tiiny cuts off with an error of its own is asked once more, so a test's task no longer stays empty for it."),
        ),
        "5.8.122" to listOf(
            Item("📁", "Folders in the Gallery", "Groups of your own: New folder, then mark items and Move to folder. An item is in one folder or none; removing a folder never removes what is in it.", "gallery", "Gallery"),
            Item("💻", "Code projects in the Gallery", "The 💻 Code chip lists your projects with Delete, Edit (opens it in Code) and Preview for a web page.", "gallery", "Gallery"),
            Item("👍", "Recommended models in three chapters", "By your tests; from the set where your tests agree or haven't measured; from the set where no test ranks. The long note after every title is gone."),
            Item("🌐", "Translating model, best first", "Translate's model menu is ordered by your Translate test, by the direction you chose where it was tested. The mark stands after the name.", "translate", "Translate"),
            Item("💭", "Temperature test for all models", "The limit of 12 is gone; the page says how long the chosen models take.", "test", "Tests"),
            Item("🗣", "A voice with a silent live channel", "After one wait for nothing (MOSS-TTS-Nano), the app asks for the whole file at once until it is started anew."),
        ),
        "5.8.121" to listOf(
            Item("📥", "Import images into the Gallery", "📥 Import adds images from the phone, up to ten at once. They stay there as references for edits, such as a character for several scenes.", "gallery", "Gallery"),
            Item("🖼", "Extend to an exact size", "Extend the image takes a width and height in pixels, up to 1,024 a side in steps of 16. Your image stands in the middle; the rest is painted.", "create", "Create"),
            Item("🗣", "Read aloud waits for a slow voice", "A voice model that prepares first (MOSS-TTS-Nano took 35 seconds) is waited for, and the line under the answer says so. ■ Stop acts at once, and a second try no longer fails on a busy Tiiny."),
        ),
        "5.8.120" to listOf(
            Item("🗣", "Speech you hear from the first piece", "Read aloud stayed silent and gave a blip at Stop: the first audio waited in the phone's buffer. It now plays as it comes, in Chat, Translate and Create. If no audio comes in 20 seconds, the whole file is fetched instead.", "chat", "Chat"),
        ),
        "5.8.119" to listOf(
            Item("🗣", "Read an answer aloud", "Under a finished answer in Chat: 🗣 Read aloud, and ■ Stop while it speaks. Code and tables are named, not read. It uses the Read aloud model chosen in Create and your saved voice where the model takes it.", "chat", "Chat"),
            Item("🧭", "\"Web and files\" in the wording d3-lite understands", "The trial found it: all needed searches kept, none needless. The set now has 30 messages, twelve of them new; run the Decision test once more, then the switch can be turned on if it passes.", "test", "Tests"),
        ),
        "5.8.118" to listOf(
            Item("🧭", "A trial for \"web and files\"", "d3-lite missed the files messages of that set. The Decision test now also asks the set in three wordings and says for each what the app would have searched. Nothing changes in your chats.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.48", "The Decision test on the NAS asks the trial's requests and hands the answers to the app."),
        ),
        "5.8.117" to listOf(
            Item("🔀", "Which ones the decision model missed", "The Decision test's Statistics now list the missed pairs and messages of the two new sets too, each with the likelihoods the model gave.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.47", "The Decision test on the NAS notes the missed ones as well."),
        ),
        "5.8.116" to listOf(
            Item("📁", "Project search can leave out what doesn't help", "A new switch in Tests → Decision test: the decision model reads each passage found for your question and leaves out one with a clear no. Off to start with.", "test", "Tests"),
            Item("🧭", "Web and files only when a message needs them", "A second new switch there: the decision model says what your message needs. \"Shorter please\" doesn't search a project's files, and with Web search on a chat starts without it until a message needs the web.", "test", "Tests"),
            Item("🔀", "The Decision test asks two more sets", "A decision model is also asked 16 pairs of a question and a passage, and 18 messages that need the web, the files or neither. Each new switch can be turned on once its set is passed."),
            Item("📊", "Graders by result", "\"Graded by\" in the Translate test and \"Reference graded by\" list the models best first, each with its Quality grade and its Translate mark; the untested follow A to Z."),
            Item("👍", "Recommended models, wider", "The window and the one behind a 👍 use the broad form, so the reasons wrap far less."),
            Item("🏠", "NAS agent 2.9.46", "The Decision test on the NAS asks both new sets too, so its result counts for the new switches."),
            Item("❓", "The Guide, checked against the app", "Every step of the Guide was read against the app's own code: its numbers, names, places and orders. What was out of date went right in 5.8.114 and 5.8.115; nothing more was wrong."),
        ),
        "5.8.115" to listOf(
            Item("✦", "The review proposes, you decide", "Update with the Tiiny's AI no longer writes a new set. Up to three models review in turn; a change two agree on, with its evidence, waits in 👍 for Accept or Keep as it is.", "models", "Models"),
            Item("👍", "Only what is new", "After the first review, only functions are looked at where the Store, your tests or your own marks have something new. With nothing new the review says so and asks nothing."),
            Item("🏆", "A new set no longer shifts the picks", "With a new Quality set that no model had run yet, your tests' picks fell back to the Reference test. Now the set before counts until the new one has results."),
            Item("💭", "Temperature test: three runs", "A model may think in one run and not in the next. \"Didn't think\" now settles it only after three such runs; until then it is asked again."),
            Item("🧊", "A large 3D shape arrives", "A 3D model made without Simplify was too large for the phone's memory and failed. Its result now goes straight into a file, and the log names its size."),
        ),
        "5.8.114" to listOf(
            Item("💭", "Temperature test: \"didn't think\" is a result", "A model that doesn't think in the test was left open as \"didn't get far enough\" and asked for again. Now it is settled until the TiinyOS changes."),
            Item("🌙", "Buttons side by side", "In Recommended models and in the tests, Download, Tonight and Statistics stand in one row. When they don't fit beside each other, they go below each other."),
            Item("✦", "A new Quality set is run first", "While no model has run the newest Quality set, New Quality set is greyed out: a tap wrote another whole set and dropped the unrun one. Whole set still does it on purpose."),
            Item("👍", "Your tests rank every model", "Recommendations by your tests now count every model you tested, also those with abliterated, heretic or uncensored in the name. The built-in set leaves them out as before."),
            Item("🏠", "NAS agent 2.9.45", "The line on the Tiiny's daily summary comes only when something changed; while a summary ran it came every half minute."),
            Item("🔒", "Small mends", "An encrypted chat never opens without the unlock. The Types menu is A to Z by its words. The Quality test's line names who grades. A Reference grader gap can't stay hidden."),
        ),
        "5.8.113" to listOf(
            Item("👍", "Recommendations follow your tests", "For chat, code, translating, tools, long documents, the helper and the decision model, a tested model that clearly beats the set's pick stands first, marked 🏆. Models → 👍 says where each pick is from."),
            Item("👍", "32 functions, a new built-in set", "Code, Translate, Describe an image, Uses tools, Long documents and more are functions of their own. The chat picks name what your Tiiny measured on 25 Dec."),
            Item("👎", "Your own mark on what was made", "👍 Good or 👎 Not good under a result, counted per model (a model's 📊 shows it): your figure for images, speech, music, video and 3D."),
            Item("🎓", "Harder checked tasks", "Five kinds every model got right are harder in the next Quality set: two-leg journeys, a leaking tank, a correction taken back, near-miss tool requests, more tempting years.", "test", "Tests"),
        ),
        "5.8.112" to listOf(
            Item("✕", "One order for every row of buttons", "A to Z on pages and cards too, the button that leaves things as they are last: Activity, Gallery, Results, Connectors, the chat's cards. In a Stop question, Keep going stands last."),
            Item("📄", "Several files share the room", "Attached together, the start of each goes along (two long ones: half each). Before, the first could fill the 60,000 characters alone.", "chat", "Chat"),
            Item(SIGN_AUTOMATE, "An automation isn't started beside itself", "Run now says so when its schedule has just started it; a scheduled start during a Run now is skipped and logged.", "automations", "Automate"),
            Item("🔎", "The whole code, read line by line", "Some forty small faults mended, among them: the update check without Beta, a 3D result named by what was made, Telemetry's shared summary with the phone's faults too. Release notes list them all."),
            Item("🏠", "NAS agent 2.9.44", "Small faults mended there too; a streamed image that breaks off is asked for once more the plain way. Update the agent: Automate → Connectors.", "automations", "Automate"),
        ),
        "5.8.111" to listOf(
            Item("✕", "Dialogs fit the screen", "No dialog is taller than the screen: its text scrolls and the buttons stay on it. Buttons stand side by side, A to Z, with Cancel always last."),
            Item("🌙", "New models: a seventh switch", "A model without a result gets the Memory, Reuse, Translate and Speed tests, all queued for tonight at once.", "test", "Tests"),
            Item("🧩", "Gaps counts missing prose marks", "Translate results from the eight languages that got a passage in 5.8.110 are run again once.", "test", "Tests"),
        ),
        "5.8.110" to listOf(
            Item(SIGN_TRANSLATE, "Literary prose in all 19 languages", "Eight more passages for the Translate test: Arabic, Czech, Hindi, Korean, Polish, Russian, Turkish and Ukrainian.", "test", "Tests"),
            Item("🌙", "A night test waits for the Tiiny's daily summary", "With NAS agent 2.9.43: it pauses while the Tiiny reports its own summary as running, for an hour at most.", "automations", "Automate"),
            Item("📁", "Same name? The project asks", "Adding a file whose name a project already has asks first: Replace, or Keep the old."),
            Item("🩺", "The NPU's state in words", "The status panel and the log say when the NPU is restarting or being checked."),
        ),
        "5.8.109" to listOf(
            Item("🧹", "Disk clean-up", "Settings → Tiiny: the Tiiny says what is left over on its disk; you tick the kinds and it removes them after asking.", "settings", "Settings"),
        ),
        "5.8.108" to listOf(
            Item("📊", "All gaps: sent in full", "Leaving the page no longer stops the sending after a few blocks.", "test", "Tests"),
        ),
        "5.8.107" to listOf(
            Item(SIGN_ACTIVITY, "Five questions to the Tiiny, asked once", "For the planned clean-up, update notice and upload: the log gets the form of each answer, never names, addresses or keys.", "activity", "Activity"),
            Item("📊", "Gaps: no count without a job", "Translate gaps no longer show as open while no grader for Translate is known.", "test", "Tests"),
        ),
        "5.8.106" to listOf(
            Item("🎓", "A new Quality set is checked, or not kept", "Nothing loads by itself while a set is made; a checker that fails is asked again, then the next best. Unchecked tasks aren't used.", "test", "Tests"),
        ),
        "5.8.105" to listOf(
            Item("📊", "Gaps: every kind of test", "A model updated since its result is run again in the Decision, Memory, Reuse, Temperature and Translate tests too.", "test", "Tests"),
        ),
        "5.8.104" to listOf(
            Item("🌙", "A NAS test makes way for the phone", "While you use the Tiiny, a running test pauses, and goes on 5 minutes after you're done. A model you unloaded under it is loaded again and the lost question asked once more.", "automations", "Automate"),
            Item("⇅", "Unload & load names the NAS's job", "\"Not enough NPU room\" says when a job is running on the NAS, and what unloading means for it.", "models", "Models"),
            Item("🎓", "Quality sets: an image of their own", "A new Quality set gets a task with an image the app draws afresh, checked by the app. Models that don't see images aren't asked.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.42", "Also clears models that were still loading when a test was stopped. Update the agent: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.103" to listOf(
            Item("🔀", "Decision test: the missed questions", "Statistics and log name each question a model got wrong, with the depth expected and the one given.", "test", "Tests"),
            Item("🎓", "Choosing a tool, marked fairly", "Arguments in a block of their own are right too. Marks from before carry a ° until the model is tested again.", "test", "Tests"),
            Item("📊", "Statistics know the TiinyOS version", "The Service column said \"?\": the app now remembers the version, and fills it in for earlier results where it is certain.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.41", "Sends the missed questions and the version each test ran on. Update the agent: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.102" to listOf(
            Item("🎓", "The best two of the hardest test", "Writer, checker and graders come from the hardest test with results for two models. A result from before a model's update doesn't count.", "test", "Tests"),
            Item("🎓", "Quality sets: four more kinds", "Choosing a tool, no tool fits, staying on task, not in the text: made fresh by the app for every set.", "test", "Tests"),
            Item("📊", "Menus keep to the left", "The tests' model lists no longer cover the screen: at most as wide as the model menu in Create.", "test", "Tests"),
        ),
        "5.8.101" to listOf(
            Item("🎓", "Quality: an image to read", "A new checked task for models that see images; the others aren't asked it. A new Quality set is checked by a second model first.", "test", "Tests"),
            Item("💭", "Temperature: a longer task", "Four steps and an explained answer, asked the same three ways; the report counts the right answers.", "test", "Tests"),
            Item("📊", "Speed: long prompts", "Statistics now show the wait after a long prompt and how fast it is read.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.40", "A second test for now waits on the NAS behind the running one. Update the agent: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.100" to listOf(
            Item("🧠", "Memory results count", "A model measured alone and at work now counts for the room reckoning; last night's results are taken at once. Loaded only doesn't count.", "test", "Tests"),
            Item(SIGN_TRANSLATE, "Translate test", "The grader gets a mark that counts, a translation without a mark is asked again, and the Spanish hard case names its person.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.39", "No loading back between two jobs that follow at once. Update it: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.99" to listOf(
            Item("🎓", "Four new Quality tasks", "A long document, choosing a tool, no tool fits, and a conversation whose facts change: all checked by the app. Models with older results are tested again.", "test", "Tests"),
            Item("🎓", "A new prompt for Quality sets", "Each task in two steps: what a good model gets right, and one demand only the best meet.", "test", "Tests"),
        ),
        "5.8.98" to listOf(
            Item(SIGN_ACTIVITY, "A longer log", "The newest 3,000 entries are kept, also after a restart; the page shows and shares the newest 1,500. A kind or a search reaches the rest.", "activity", "Activity"),
        ),
        "5.8.97" to listOf(
            Item(SIGN_TRANSLATE, "Translate test: fairer and repeatable", "Each model alone on the phone too, a fixed seed, and a direction a model graded itself doesn't count. Its statistics start afresh once.", "test", "Tests"),
            Item(SIGN_TRANSLATE, "Literary prose", "A fifth level in 11 languages: a passage by an author long out of copyright. Its own column, outside the mark.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.38", "Needed for the Translate test's fixed seed. Update it: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.96" to listOf(
            Item(SIGN_TRANSLATE, "Translate test", "Which models really translate well: short texts of four rising levels, every direction between your languages, graded 0 to 10. The best three carry \"Translates\".", "test", "Tests"),
            Item("⏱", "Measurements follow a model's updates", "When a model was updated, its timings, memory figures and estimates start afresh. Once, with this version, all of them do.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.37", "It runs the Translate test and starts an updated model's figures afresh. Update it: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.95" to listOf(
            Item("✒", "Vectorise", "A new tool: an image redrawn as an editable drawing (SVG). Needs the SVG model from the Store.", "create", "Create"),
        ),
        "5.8.94" to listOf(
            Item("🖼", "Image sizes as the Tiiny lists them", "Sizes, default steps and the number of reference images come from the Tiiny, not from the model's description.", "create", "Create"),
            Item("💬", "Why a chat answer failed", "The Tiiny's own warnings and errors for that request go into the log (cut short, never into a bug report).", "chat", "Chat"),
        ),
        "5.8.93" to listOf(
            Item("🧊", "3D with TRELLIS.2 works again", "Its texture stage failed on every run: the app handed it a folder where it takes an edited model.", "create", "Create"),
            Item("🧠", "Memory test", "The reading after a load is taken as soon as two readings agree.", "test", "Tests"),
        ),
        "5.8.92" to listOf(
            Item("🧠", "Memory test: the reading after a load", "Read until two readings agree; 3 s after a load the figure could still be missing.", "test", "Tests"),
            Item("💬", "Your question goes first", "Follow-up ideas and a long file's summary give way to your next question when they run on the chat model itself.", "chat", "Chat"),
            Item("🧊", "3D and full queues", "The app asks whether the Tiiny is free before a 3D upload, and says a full queue with how long to wait.", "create", "Create"),
        ),
        "5.8.91" to listOf(
            Item("🧠", "The memory test measures", "The Tiiny reports no memory for an empty NPU, and the test waited for it. It now loads the model alone and reads then.", "test", "Tests"),
            Item("⏱", "No false alarm for small models", "A load counts as slow only if it is also 5 s over the model's middle.", "test", "Tests"),
        ),
        "5.8.90" to listOf(
            Item("🎓", "Runs on, in every test", "Each test can run on the NAS agent or on this phone; the choice is remembered per test.", "test", "Tests"),
            Item("🧠", "Memory test", "Its first reading is asked again for up to 30 s, and it says what the Tiiny answered when no figure comes.", "test", "Tests"),
            Item("⏱", "Times on Create's buttons", "With pictograms only the time stands beside the pictogram; it was dropped with the word.", "create", "Create"),
        ),
        "5.8.89" to listOf(
            Item("♻", "Reuse check", "How much of a long prompt the Tiiny doesn't read again: what keeps long chats and projects quick. Two short requests a model.", "test", "Tests"),
            Item("⏱", "Timings", "Loading, reading, chat and image times are kept per model; estimates rest on them, and a clearly slow run is noted.", "test", "Tests"),
            Item("🌙", "Does tonight fit?", "The NAS queue says how long tonight's jobs take together, and warns when the night is too short.", "automations", "Automate"),
            Item("⇅", "Room among equals", "Among models of the same NPU share the one quickest to load again makes room first.", "models", "Models"),
        ),
        "5.8.88" to listOf(
            Item("🧠", "Memory test", "What a model really takes of the NPU's memory: alone on the NPU, read empty, loaded, at work and after. What is found counts from then on.", "test", "Tests"),
            Item("⏳", "Test times are measured", "Every estimate is the sum over the models you ticked, from what their tests really took, and says how many are measured.", "test", "Tests"),
            Item("▶", "One start for every test", "The wide ▶ with 📊 and ⓘ beside it, 🌙 Tonight under it; the Decision test's button follows Labels.", "test", "Tests"),
            Item("🔒", "The VPN isn't asked for at home", "The app looks again whether you're home before it asks WireGuard once more.", "settings", "Settings"),
        ),
        "5.8.87" to listOf(
            Item("🎓", "The Tests page tidied", "No fixed model names or old figures in \"Which model for what?\", start buttons that follow Labels, one time estimate, one dash.", "test", "Tests"),
            Item("✦", "New Quality set says what it will write", "With no results yet the button stayed lit and nothing said what a tap would do.", "test", "Tests"),
            Item("🔍", "Reading model: OCR first", "Translate → Photo lists the reading models first, then the chat models that see images under their own heading.", "translate", "Translate"),
            Item("🖼", "The NAS says which route made an image", "Its log names the streamed or the plain route. Needs NAS agent 2.9.30.", "automations", "Automate"),
        ),
        "5.8.86" to listOf(
            Item("■", "Stop for automations on the NAS", "A run on the NAS has ■ Stop now, as on the phone: nothing is kept, models come back. Needs NAS agent 2.9.29.", "automations", "Automate"),
            Item("⏳", "Load waits for a load under way", "▶ Load and \"Not enough NPU room\" no longer unload a model that is still loading: ⏳ Wait lets it finish, then asks again.", "models", "Models"),
            Item("🖼", "Stop ends an image on the Tiiny", "Create's ■ Stop unloads the image model, which is the only way to end an image there, and loads it again.", "create", "Create"),
            Item("🔍", "Unlimited-Ocr reads tall images in parts", "A screenshot more than twice as tall as wide is cut at gaps between lines and read part by part. Whole, it was refused.", "create", "Create"),
            Item("⚠", "An old NPU fault is said as old", "The Tiiny keeps its last fault until it restarts. The statistics panel now says so, in grey.", "settings", "Settings"),
            Item("%", "The Store's newer shares count", "A model registered at less than the Store lists now is reckoned with the larger share; its card says so.", "models", "Models"),
            Item("✎", "Interrupt says what it does", "It ends chat answers only; images, video, OCR and 3D go on. A bare \"Request failed\" on a full NPU says so too.", "models", "Models"),
        ),
        "5.8.85" to listOf(
            Item("📅", "Days in the log", "Activity → Log shows a heading where the day changes, and keeps the day of the top entry at the top right. A shared, copied or analysed log carries a line per day.", "activity", "Activity"),
            Item("■", "Your own Stop is no \"dropped\" load", "A job stopped while its model was loading made the log say the Tiiny had stopped loading it. The app now knows its own unloads, a job's too.", "models", "Models"),
            Item("⏳", "Room is made after a load under way", "A job that needs room now waits for a model that is still loading (up to 4 minutes in all), then decides. Before, smaller models went out beside a helper that was loading.", "models", "Models"),
            Item("⇅", "Unload & load is said in the log", "Agreeing to unload a model for another in \"Not enough NPU room\" writes a line: which model went, for which, and that you chose it.", "activity", "Activity"),
            Item("🛡", "Tighter at the edges", "A previewed page connects live only to sites you allowed. The look-alike Wi-Fi check knows IPv6. Save to phone removes an image's hidden details. The release notes list the rest.", "code", "Code"),
            Item("🔑", "A secret the phone can't open can be forgotten", "Connectors names a stored secret this phone can no longer open and offers to forget it. Emptying its field kept it since 5.8.84.", "automations", "Automate"),
            Item("✎", "What the app says about your data", "Welcome, Connectors, Code and About now say where data goes: the web search you chose, your mail and calendar providers, ntfy, GitHub and Hugging Face.", "settings", "Settings"),
        ),
        "5.8.84" to listOf(
            Item("🗑", "Deleting a chat asks about what it made", "A chat whose answers made images, songs or videos shows them as tiles, all marked: delete all, delete the marked ones, or keep all. Undo brings back the chat and what went with it.", "chat", "Chat"),
            Item("▶", "A slider for songs and videos", "While a song, a voice or a video plays, a slider moves with it. Drag it to move through it.", "gallery", "Gallery"),
            Item("🎬", "A video's first frame as its tile", "Where the phone gives no frame for a video, it is taken the first time the video plays here. An older video gets its tile once you have opened it.", "gallery", "Gallery"),
            Item("■", "Stop in reach", "In Translate ⤒ sits in the text box until there is a translation, so it no longer covers ■ Stop. In Create the line with ■ Stop stands right under the button that started the step.", "translate", "Translate"),
            Item("🔒", "Nothing lost without a word", "Connector secrets survive a lost key, backups use 600,000 rounds, notices keep their own numbers, and failures that were silent are said. The release notes list them all.", "automations", "Automate"),
            Item("📦", "Fits learnt from failed starts", "A model whose start failed for lack of NPU memory is remembered with the free memory it had. A job that loads it at that level again makes room first.", "models", "Models"),
            Item("🔌", "NAS agent 2.9.28", "Update it with this version: \"Only SearXNG\" holds for every search on the NAS, and automations ask at low priority. Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.83" to listOf(
            Item("■", "Stop where there was none", "A translation, the helper steps in Create and Chat (tags, lyrics, Improve, a clip's text), Make it anyway and a run on the phone in Automate have the red ■ Stop.", "translate", "Translate"),
            Item("⏳", "Stop while the Tiiny is busy", "A stopped Create job waited out the Tiiny's \"busy\" answer (up to 35 s) and was then sent all the same. Stop now ends that wait.", "create", "Create"),
            Item("📦", "Making room puts back", "When a second model refuses to unload, the first one comes back. The decision model no longer goes while a smaller helper stays.", "models", "Models"),
            Item("🎵", "A song for Tonight", "A YuE2 song planned while YuE2 wasn't loaded failed at night. The NAS now asks the Tiiny how the model is made. Needs NAS agent 2.9.27: Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.82" to listOf(
            Item("📊", "The Quality set before stays in sight", "A test queued before a new Quality set came answers the old tasks. Quality statistics now keep a table for that set, with its time when both share a day.", "test", "Tests"),
            Item("🔌", "NAS agent 2.9.26", "Update it with this version: the night's report and its push count every job that finished, also those the phone has brought in already. Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.81" to listOf(
            Item("🖥", "A gap under the top row", "In Chat and Code the list no longer starts right under the model menu: the same small gap as elsewhere.", "chat", "Chat"),
            Item("🔒", "The ntfy address is kept encrypted", "Its topic is all that guards your pushes on a public server. A backup carries it to a new phone as it does the other secrets.", "automations", "Automate"),
            Item("📊", "Repeated start with a longer text", "About 4,800 tokens (1,600 before), over the 4,000 from which some models keep a chat. Each result says its size; old ones aren't comparable.", "test", "Tests"),
            Item("🖼", "Buttons that say what they do", "Each quick edit has its own long-press note, and the project window's Add files is a button like the others.", "create", "Create"),
        ),
        "5.8.80" to listOf(
            Item("🖥", "One word for one thing", "System test each night (also in its notification and report), 🔔 Alerts (also in Telemetry), Stop (not cancel), page (not tab), and Medium for the thinking depth in every sentence."),
            Item("💭", "Speeds as measured", "About 10 to 15 tokens a second on a 27B model, so 128k of thinking room can take 2 to 4 hours. The repeated-start text is about 1,600 tokens, not 10,000.", "test", "Tests"),
            Item("📈", "NPU memory: no old figure as new", "The log's memory line takes only a figure measured after the models changed; if none comes, it says so. Decisions use a figure of the last minute only.", "activity", "Activity"),
            Item("🌙", "Queue titles without a number", "A part of a new Quality set no longer shows \"for fresh17…\" in its title.", "nightqueue", "The queue"),
        ),
        "5.8.79" to listOf(
            Item("🖥", "Less empty space", "Rows of chips stand closer: no empty band between them any more. The same around switches, ticks and text buttons. Margins and gaps are the same on every page, a step tighter in the square layout."),
            Item("🔎", "Extra small", "A new step under Small in Settings → Display → Size of everything.", "settings", "Settings"),
            Item("📜", "The log fills the screen", "On Activity the buttons and chips scroll away with the log. ⤒ twice brings them back. While entries are chosen, their bar stays in place.", "activity", "Activity"),
        ),
        "5.8.78" to listOf(
            Item("→", "Links carry an arrow", "A button that opens another page of the app has → in front: Open the queue, Go to job, Set up, Continue in chat. ↗ is for what leaves the app."),
            Item("📄", "Excel dates and times", "A date comes as 2026-09-01 and a duration as 3:30, not as Excel's own numbers (46266, 0.1458…). In Chat, Read text, Translate and projects.", "chat", "Chat"),
            Item("🔄", "A sign of its own", "Restart 🔄, Restore 📥, Unload & load ⇅, Pull request ⇥, Write lyrics 🎼, and the seed kept 🧷 or new each time 🌀 no longer share a sign with something else.", "settings", "Settings"),
            Item("↕", "Orders", "A result's buttons A to Z, as in its full view. Tasks: Quick check, Reference, Quality set. Runs on: NAS agent, This phone.", "gallery", "Gallery"),
            Item("🕘", "Dates in your language", "The Gallery's headings, the tests' and statistics' times and the Telemetry graph follow the phone's language. The log stays English."),
            Item("🩺", "An older NAS agent isn't a ✗", "The System test shows ⬆, as for a newer app or TiinyOS.", "systemtest", "Tests"),
        ),
        "5.8.77" to listOf(
            Item("⟳", "Update asks first", "As a download does: the versions, what the new one needs and what is free by the Tiiny's own check, and that the model can't be used meanwhile. Update all asks once for the list.", "models", "Models"),
            Item("⚠", "The second tap says what it does", "With Pictograms only, a two-tap button (Interrupt, Unload all, Clear) showed a bare ⚠ after the first tap. It shows its question in words now."),
            Item("■", "A stop is a stop", "A job you stopped in Create is said as stopped, not shown in red as an error with Try again.", "create", "Create"),
            Item("🔒", "Safer", "The look-alike Wi-Fi check also covers a Tiiny address typed as a name. Switching App lock off always asks the phone's unlock where it can be asked.", "settings", "Settings"),
            Item("📄", "Read text: .xlsm, .docm, .ppsx", "Read like .xlsx, .docx and .pptx: an .xlsm with its numbers, a .docm with its footnotes.", "create", "Create"),
            Item("🗣", "Said aloud: a model is tried again", "A voice model noted as not speaking a language is tried again once it or TiinyOS is updated.", "translate", "Translate"),
        ),
        "5.8.76" to listOf(
            Item("🔌", "NAS agent 2.9.25", "Update it with this version: after a load that hung, the agent now unloads the helper first for the second try, as the app does. Connectors → Set up NAS, step 5.", "automations", "Automate"),
            Item("🏷", "Every chip says what it is", "A long press on a chip names it: the six filters in Models, Learn in Code (it showed Ask's note), Photo, Speech and Text in Translate, the tools in the Gallery, and the switches in Chat.", "models", "Models"),
            Item("🌙", "Tonight says why it is off", "Greyed because nothing is ticked or filled in? A tap says so, in seven places. With Pictograms only it no longer shows its word just while it is off."),
            Item(SIGN_PLAY, "A load that failed: the right second try", "Only when room can help (the start failed for lack of NPU memory, or the load hung), and what is unloaded for it is the helper first, as everywhere, not the biggest model. A job whose model is loading already waits for it.", "models", "Models"),
            Item("🔒", "The look-alike Wi-Fi check, everywhere", "The live NPU feed, streamed speech and Unlock now wait for your answer too before the key is sent.", "settings", "Settings"),
            Item("🔔", "Alerts when the NAS agent is silent", "If the agent doesn't answer for 3 minutes, this phone tells the alerts until it does.", "settings", "Settings"),
            Item("📈", "Telemetry follows", "The open graph reads again by itself, and the status bar's temperature comes every 15 s while the NPU works (20 before).", "activity", "Activity"),
            Item(SIGN_ACTIVITY, "A to Z, and narrow screens", "In Models, Types stands at the right edge, apart from Installed and Store: it narrows both. Voices, music kinds, draft actions, languages and Code's project menu are in A to Z order. The Console's buttons, the Gallery picker's and the backups' go on the next line when they don't fit."),
        ),
        "5.8.75" to listOf(
            Item(SIGN_PLAY, "A second tap on Load", "A model that is already loaded or still loading says so; no second load is sent.", "models", "Models"),
            Item("🎯", "Always ready waits after a failed start", "When a model's start failed for lack of free NPU memory, Always ready doesn't load it again until a model is unloaded or more memory is free. It had tried 30 s later and failed again.", "models", "Models"),
            Item(SIGN_ACTIVITY, "The Tiiny's model log: this load only", "After an app restart an old failed load was written to the log again. Now only the load that just failed is.", "activity", "Activity"),
        ),
        "5.8.74" to listOf(
            Item(SIGN_PLAY, "A failed start, said as it is", "When a model fails to start on a nearly full NPU, the app says so in one line. It no longer adds that another load pushed it out: your test on 19 Dec showed d3-lite failing to start, not being pushed out. Load small models before the big ones.", "models", "Models"),
            Item(SIGN_ACTIVITY, "The Tiiny's model log, once per drop", "Each dropped load gets its lines once it has ended; a second drop in a row no longer goes without.", "activity", "Activity"),
            Item("🌙", "Off looks off", "A switched-off button's pictogram is grey, also when it has a colour of its own. The 🌙 beside a greyed ✦ New Quality set looked active."),
        ),
        "5.8.73" to listOf(
            Item(SIGN_PLAY, "A refused load says why", "The load stream is now read as Tiiny's developer pages describe it. A load the Tiiny refuses is said at once with its reason; in 5.8.72 it stayed silent until the wait ran out. A dropped load says whether another load pushed it out.", "models", "Models"),
            Item(SIGN_ACTIVITY, "The Tiiny's own model log", "After a dropped load, the app reads the Tiiny's model log and writes the stop reason and its last lines to the log. Twice a day at most, it lists the loads of the last 7 days that failed to start or were pushed out.", "activity", "Activity"),
            Item("💬", "A cut answer is no longer taken as whole", "When the Tiiny breaks off an answer with an error in the stream, Chat, Code and the tools now treat it as cut.", "chat", "Chat"),
            Item("🩺", "TiinyOS service", "The version the Tiiny reports (0.1.62) is the TiinyOS service version, as Tiiny calls it; TiinyOS on your computer has its own. The app's texts say so now.", "systemtest", "Tests"),
            Item("🏠", "NAS agent 2.9.24", "Its chat and research jobs run at low priority: your own chat breaks them off and they ask again. It also treats an answer the Tiiny breaks off as cut, and gives the decision model 60 s. Update: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.72" to listOf(
            Item(SIGN_PLAY, "Why the Tiiny dropped a load", "Models are loaded by the Tiiny's streaming route. When it drops a load, the app says the Tiiny's own reason where it gives one, and a job no longer waits minutes for a load that has failed.", "models", "Models"),
            Item(SIGN_ACTIVITY, "A longer log", "The newest 1,000 entries stay after a restart (500 before), enough for a busy day.", "activity", "Activity"),
            Item("🩺", "The load stream look is gone", "Tests → Load stream look did its job on 19 Dec and is removed."),
        ),
        "5.8.71" to listOf(
            Item("🗣", "Automatic finds a model that speaks the language", "When Translate's Automatic speaking model doesn't speak the language, it tries your next Read aloud model, and remembers which model doesn't speak what.", "translate", "Translate"),
            Item("📟", "Code's preview: the title on its own line", "On a narrow phone the title was squeezed beside the buttons.", "code", "Code"),
            Item("📡", "Load stream look", "Tests → Load stream look loads one model by the Tiiny's streaming route and writes what it sends to the log. For finding out; the app doesn't use the route yet.", "test", "Tests"),
            Item("🏠", "NAS agent 2.9.23", "It asks the Tiiny's status every 5 minutes while nothing is loaded, no longer trusts the Tiiny's clock for NPU faults, and logs how much of a long prompt was reused. Update: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.70" to listOf(
            Item("🏠", "A lighter NAS agent", "Agent 2.9.22 asks the Tiiny for its status once per round, not two or three times in a second, and asks for the model list without a detour. Update: Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
            Item("▤", "Notes in the status panel", "A long press on a button in the status panel shows its note at the top of the panel."),
            Item("🪙", "How much of a long prompt was reused", "For a prompt of 4,000 tokens or more the log says how many the Tiiny reused from the request before.", "activity", "Activity"),
        ),
        "5.8.69" to listOf(
            Item("📈", "Telemetry at the pace of the load", "While the NPU is busy the NAS agent keeps a reading every 15 seconds for every curve, not one a minute. Needs agent 2.9.21.", "activity", "Activity"),
            Item("⛶", "Notes in front of the full view", "A long press on a button in the full view of a result, the 3D view, Edit a part of an image or Code's preview shows its note there, not behind the window."),
            Item("🏠", "Update the NAS agent to 2.9.21", "Automate → Connectors → Set up NAS, step 5, has the command."),
        ),
        "5.8.68" to listOf(
            Item("📟", "A console for Code's preview", "📟 Console in the preview shows what the page's JavaScript wrote: console.log, warnings, errors and uncaught exceptions with file and line. ↳ puts the errors into the request box.", "code", "Code"),
            Item("⤓", "⤒ ⤓ for long pages, a cloud for Download", "Down a long page is now ⤓, the mirror of ⤒. Download, save to the phone and Pull show a cloud with an arrow: ⇓.", "activity", "Activity"),
            Item("❓", "The ? pages read more easily", "The models they name stand in bold, and the long sentences are split into shorter ones."),
        ),
        "5.8.67" to listOf(
            Item("🔔", "Alerts for the NPU", "Beside heat: a notification when the NPU has been above a mark, or below one, for a time you set. Both start off. Your own work is left out unless you want it.", "settings", "Settings"),
            Item("🏠", "The NAS agent watches", "With agent 2.9.20 and ntfy, alerts come with the app closed, and 📈 Telemetry marks each alarm on its graph.", "activity", "Activity"),
            Item("⤒", "Up and down long pages", "⤒ and ⤓ at the bottom right of Chat, Code, the log, Translate, results, Automate and the models: one press moves one message or entry, two quick presses go to the top or the end.", "activity", "Activity"),
            Item("🔍", "Memory for two reading models", "GLM-OCR wants 13 GB of NPU memory free when it is loaded, MiniCPM-OCR-1.0 about 4.5 GB. Translate's ? page says what was measured.", "translate", "Translate"),
            Item("📅", "NAS calendar: cancelled and declined", "The agent leaves cancelled events out and marks the ones you declined, as the phone does."),
            Item("🏠", "Update the NAS agent to 2.9.20", "Automate → Connectors → Set up NAS, step 5, has the command."),
        ),
        "5.8.66" to listOf(
            Item("🔍", "Unlimited-Ocr reads only short texts", "The Tiiny ends a read after about 97 seconds; Unlimited-Ocr needed 43 to 62 for about 100 characters. A failed read now says how long it took. Memory wasn't the cause, as 5.8.65 said.", "translate", "Translate"),
            Item("⏳", "\"Loading …\" goes when the model is loaded", "What a model is doing no longer says Loading for the whole job."),
            Item("🔀", "The helper waits for a running job", "It isn't loaded by itself in the middle of a Translate or Create step, and the log no longer says it wasn't loaded while it was loading."),
        ),
        "5.8.65" to listOf(
            Item("⇅", "One order for making room", "The helper first, the decision model after it, the other small ones the largest first, the main chat model last. Loaded back: small ones, main, helper last. Everywhere, with NAS agent 2.9.19 too.", "models", "Models"),
            Item("🗣", "Chat speaks with the loaded voice model", "And a model without voices of its own to name speaks in its own voice, as in Translate.", "chat", "Chat"),
            Item("🔍", "A failed read says what is known", "The Tiiny's answer and the memory measured just then. The chat try of 5.8.64 is gone."),
            Item("🏠", "Update the NAS agent to 2.9.19", "Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.64" to listOf(
            Item("▤", "Registered and measured, each by its name", "The status panel says \"NPU, registered\" for the models' shares, with the measured memory under the bar. Some Create models take memory only while they work."),
            Item("↻", "A dropped load, said as it is known", "No cause is claimed any more: the Tiiny gives none. The two figures are named (registered with the model, measured before its load)."),
            Item("🗣", "The translating model stays", "While a reading, listening or speaking model is let in for Translate, the model that translates next isn't unloaded for it.", "translate", "Translate"),
            Item("🔍", "A reading model that fails on /v1/ocr", "The chat route is tried once; the log says which one read."),
        ),
        "5.8.63" to listOf(
            Item("🗣", "The refused voice, repaired", "In 5.8.62 the model's own voice never took over: the app looked for \"HTTP 400\" in the Tiiny's words, which don't hold it. It now goes by the answer's status.", "translate", "Translate"),
            Item("▤", "One row under a translation", "Copy, ▶ Play again, 🗣 Say aloud and Share stand in one row, A to Z."),
        ),
        "5.8.62" to listOf(
            Item("🗣", "Say aloud, whenever you like", "Under every translation: says the one that is there, without translating again. With Speaking model on Off it speaks as Automatic does.", "translate", "Translate"),
            Item("🗣", "A refused voice no longer stops it", "A model that doesn't take your saved voice (MOSS-TTS-Nano) speaks in its own; a line says so. In Translate and in the chat's speak."),
            Item("🎧", "Heard while it's spoken", "The live speech channel is now read as TiinyOS service 0.1.62 sends it; before, its audio was never played and the wait was lost."),
        ),
        "5.8.61" to listOf(
            Item("■", "The recording time shows everywhere", "\"■ 0:12\" while recording, in Chat, Translate and Create, with pictograms only too."),
            Item("🏷", "Signs that say which", "With pictograms only, six buttons now show what their word carried: how many updates or downloads, which branch, address or page, and ↻ ×2 for twice the room."),
            Item("🗣", "Translate says it aloud", "A third step, Speaking model: Off, Automatic or one of your Read aloud models. For Photo, Speech and Text; ▶ Play again repeats it.", "translate", "Translate"),
        ),
        "5.8.60" to listOf(
            Item("🧩", "The NAS reads a tool call that comes as text", "With NAS agent 2.9.18 an agent's or Chat job's tool call that arrives as words is carried out; unreadable arguments are said to the model.", "automations", "Automate"),
            Item("⋯", "A mark for answers that stopped at the length limit", "In the Quality results, on phone and NAS: graded as it was, and now marked, so half an answer can be told from a poor one.", "test", "Tests"),
            Item("✉", "Emails on the NAS: name against address", "The NAS's agents and processes say where a sender's name and address don't fit, as the phone's do."),
            Item("🏠", "Update the NAS agent to 2.9.18", "Automate → Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.59" to listOf(
            Item("👁", "Read text: PP-OCRv6-Medium recommended", "It read right beside loaded chat models where GLM-OCR returned nonsense; 1% of the NPU. Install it from the Store.", "models", "Models"),
        ),
        "5.8.58" to listOf(
            Item("↻", "Make room: a tidy window", "A short text and two buttons (the button was called Make room and load). No other page loads meanwhile, and a failed swap isn't offered again.", "models", "Models"),
            Item("🌐", "Nonsense isn't translated", "A reading that is the same few syllables over and over is said as that, with what helps: Unload all, then translate again.", "translate", "Translate"),
            Item("👁", "Read text: the right route at once", "Noted the moment the Tiiny names it, and asked only once."),
            Item("📊", "A colour for every loaded model", "Twelve colours in the NPU memory bar, so no two loaded models look alike."),
            Item("🌙", "The NAS waits for readings too", "A translation or a reading counts as using the Tiiny: the NAS starts no job under it."),
        ),
        "5.8.57" to listOf(
            Item(SIGN_AGENT, "May unload other models, on the NAS", "With NAS agent 2.9.17 the switch works for automations on the NAS too; update the agent (Set up NAS, step 5).", "automations", "Automate"),
            Item("⏳", "NAS images and videos by name", "The agent names its image and video requests, so ⏳ shows them as the NAS agent's (if the Tiiny takes the name)."),
            Item("↻", "Make room and load", "When the Tiiny drops a load on a nearly full NPU, a window offers it in one tap: the helper (else the largest model) makes way and comes back after it.", "models", "Models"),
            Item("🎯", "Always ready: largest first", "Its models load from the largest down to the smallest; loaded last, the mid-sized ones were the ones dropped.", "settings", "Settings"),
            Item("👁", "Fewer refused requests", "Read text remembers which route a model wants, and the image preview keeps a model's step count across starts."),
        ),
        "5.8.56" to listOf(
            Item("🎛", "Temperature test: one row", "Apply temperature settings and 🌙 Tonight stand side by side, A to Z.", "test", "Tests"),
        ),
        "5.8.55" to listOf(
            Item(SIGN_MODELS, "Loading reckons with the real share", "Also by hand: a model that takes more than it registers shows \"really about …\", and nothing loads by itself into room being made.", "models", "Models"),
            Item("■", "A full NPU is said", "A dropped load on a nearly full NPU tells you to Unload all and load again; the log sets the measured memory beside the registered fill.", "models", "Models"),
            Item("⏩", "Now asks first", "Translate waits behind a running job again; ⏩ Send, Start or Translate now asks before it starts beside one (it may time out).", "translate", "Translate"),
            Item("✦", "Quality set buttons", "✦ and 🌙 are greyed out while nothing would be written; a long press says why.", "test", "Tests"),
        ),
        "5.8.54" to listOf(
            Item("🌐", "Translate keeps its result", "Also after a look at another page. Automatic uses loaded models, ● marks them, and a translation runs beside another job when its models are loaded.", "translate", "Translate"),
            Item(SIGN_AGENT, "May unload other models", "A switch on each agent and process: it makes room for its model and loads yours back. On the NAS from agent 2.9.17.", "automations", "Automate"),
            Item("⏳", "NAS work shows better", "⏳ on the model the NAS is using; a NAS automation by kind and name; Go to job closes the status menu.", "models", "Models"),
        ),
        "5.8.53" to listOf(
            Item("↗", "Go to job", "Under each job in the ⏳ window: opens the page it runs on.", "models", "Models"),
            Item("🌐", "Translate: choose the models", "A model each for translating, reading a photo and listening; Automatic stays as before.", "translate", "Translate"),
            Item("⏳", "Agents and processes by name", "One running on the phone shows in the ⏳ window as \"Agent: name is running\" or \"Process: …\"."),
        ),
        "5.8.52" to listOf(
            Item("⏳", "Working: on what", "A tap on ⏳ now says what the app's own jobs are for and how far they are (image, video, 3D, speech, Translate), and shows a NAS job with its progress.", "models", "Models"),
            Item("🧊", "3D: Hunyuan3D-2.1's export gets the model", "5.8.51 handed it the texture stage's material by mistake."),
        ),
        "5.8.51" to listOf(
            Item("🧊", "3D: a face limit no longer stops Hunyuan3D-2.1", "Its simplify stage got no model to work on; the app now hands it on, and the log says what each stage passes to the next.", "create", "Create"),
        ),
        "5.8.50" to listOf(
            Item("🎬", "Videos show their image", "MiniMax-H3-Turbo's clips played black with sound. The app has its own player now: tap a video to pause or play it.", "gallery", "Gallery"),
            Item("🎬", "Video: Format, Resolution, Length", "Choose Square, Tall or Wide, then 480p or 768p; Length shows seconds and frames.", "create", "Create"),
            Item("⇓", "Save to phone in the Gallery", "In a result's full view, and for several marked ones at once.", "gallery", "Gallery"),
        ),
        "5.8.49" to listOf(
            Item("🎬", "Video length in frames", "MiniMax-H3-Turbo counts a clip in frames; Length offers the counts it lists, and the app finds out how the Tiiny wants them named.", "create", "Create"),
            Item("📌", "flux-3-image-klein counted at 36%", "It takes more of the NPU than it registers; the app now makes enough room before the first try."),
        ),
        "5.8.48" to listOf(
            Item("🎬", "Video lengths the model takes", "MiniMax-H3-Turbo refused every length the app offered; Length now shows what a model takes at the chosen size.", "create", "Create"),
        ),
        "5.8.47" to listOf(
            Item("🖼", "Chat images in the model's own sizes", "Landscape, portrait and wide are asked for in the sizes Create offers for the model; one model returned noise for 1024 × 768.", "chat", "Chat"),
            Item("✦", "A renewed Quality task rests", "Written anew, a task isn't rewritten again until the automatic renewal; the line under Writer names it.", "test", "Tests"),
            Item("♻", "Make more: 5 minutes after Yes too", "Kept for more, the model swaps back after 5 minutes without a next creation."),
        ),
        "5.8.46" to listOf(
            Item("♻", "Make more with it?", "After an image, an edit or a song for which models were unloaded, Chat asks before they swap back. No answer in 5 minutes counts as No.", "chat", "Chat"),
            Item("📌", "A second try with more room", "Beside the chat model, a failed image is tried once more with the other models unloaded; the card gives the Tiiny's reason."),
            Item("✦", "What a new Quality set would write", "A line under Writer says who would rewrite which tasks now.", "test", "Tests"),
        ),
        "5.8.45" to listOf(
            Item("📌", "Chat keeps its model loaded", "An image, an edit or a song made in a chat no longer unloads the chat model; if nothing fits, the chat says so.", "chat", "Chat"),
            Item("🎛", "Apply temperature settings", "One button sets the tested values for every ticked model the split works for, with Undo.", "test", "Tests"),
            Item("✕", "The tests' model lists stay open", "Clear no longer closes them; ✕ at the top right does."),
        ),
        "5.8.44" to listOf(
            Item("🔌", "The Tiiny's second address, sooner", "Tried at once when the VPN or the network changes; at home with a VPN on, over the Wi-Fi itself; 🔎 finds it, and you can prefer one.", "settings", "Settings"),
            Item("🐞", "A bug report you can edit", "It shows exactly what is posted: tap a log line to leave it out; home-network addresses are replaced.", "activity", "Activity"),
            Item("🔇", "Videos start silent", "🔇 switches a video's sound on; only the one opened last plays.", "gallery", "Gallery"),
            Item("⇓", "One rule for downloads", "Too big: not started. Under 5 GB left after it: a warning. A failed one is tried again once.", "models", "Models"),
            Item("🧰", "Calendar and email in What you have", "The set-up checklist lists only what you have; Start settings shows it again.", "settings", "Settings"),
            Item("🔒", "More is sealed, more is checked", "Automations' results with App lock on; a preview address per project; a sender's name with its address."),
            Item("✕", "One ✕ per window", "Where a window had a ✕ at the top and one at the bottom, the bottom one stays."),
            Item("📊", "What the marks mean", "Under each statistics table and in the tests' model lists, also with the grey explanations off.", "test", "Tests"),
            Item("🎓", "A fault isn't the model's", "The phone's Quality test asks again what an NPU fault cost, as the NAS does.", "test", "Tests"),
        ),
        "5.8.43" to listOf(
            Item("💻", "Code carries out every tool call", "Also one the Tiiny passes on as text: the edit is made, not shown as raw text.", "code", "Code"),
        ),
        "5.8.42" to listOf(
            Item("📊", "A status bar that fits", "With 🌡 and 🌙 showing, the NPU and CPU meters go on a second line instead of breaking into slivers."),
        ),
        "5.8.41" to listOf(
            Item("⚠", "A load the Tiiny gives up is said", "The log and a short note say when the Tiiny drops a model it was loading, instead of nothing."),
            Item("🛡", "A quicker VPN after a change of network", "15 seconds, not a minute, before the next switch by itself."),
            Item("💬", "The keyboard stays open", "In Chat and Code it closed at the first character you typed.", "chat", "Chat"),
            Item("🔍", "Count lines on narrow phones", "\"3 of 114 models\" no longer breaks letter by letter beside its buttons.", "models", "Models"),
            Item("🖼", "Share sends the file alone", "An image's prompt no longer goes along as text; ⧉ Copy under a result copies it.", "gallery", "Gallery"),
            Item("📊", "Excel columns stay in place", "A row with empty cells no longer slides left under the wrong heading.", "chat", "Chat"),
            Item("🧹", "Results aren't lost", "An edit, cut-out or song is kept when a model can't be loaded back afterwards; the note says which."),
            Item("⏻", "Shut down looks at the NAS", "With a job running there, Unload and close is greyed and says why."),
            Item("✕", "✕ in every question", "Delete …? and Stop …? close with ✕ in the title, like the other windows."),
        ),
        "5.8.40" to listOf(
            Item("🛡", "Leaving home is seen within seconds", "The VPN switches as soon as the Wi-Fi comes or goes, not at the next check up to minutes later.", "settings", "Settings"),
        ),
        "5.8.39" to listOf(
            Item("🛡", "WireGuard is learnt only with proof", "Another app's VPN (a tracker protection) can no longer be taken for WireGuard; a repair of 5.8.37.", "settings", "Settings"),
        ),
        "5.8.38" to listOf(
            Item("🏠", "At home on a Wi-Fi with other numbers", "A Wi-Fi that holds the Tiiny's first or second address counts as home (Wi-Fi and cable as two networks).", "settings", "Settings"),
        ),
        "5.8.37" to listOf(
            Item("🌡", "A livelier temperature", "Read every 20 seconds while the NPU works, once a minute when it idles (NAS agent 2.9.16)."),
        ),
        "5.8.36" to listOf(
            Item("⚠", "NPU faults in the Telemetry graph", "A ⚠ on the time scale where the NPU faulted; tap it for the values then, the fault's name and the models loaded (NAS agent 2.9.15)."),
            Item("🔬", "A fault isn't the model's failure", "Quality test on the NAS: answers lost to an NPU fault are asked once more.", "test", "Tests"),
            Item("🌡", "Heat colours, one scale", "Orange from 70 °C, red from 80 °C, in the status bar and the panel alike."),
        ),
        "5.8.35" to listOf(
            Item("📈", "Telemetry: touch the graph", "Hold a finger on it for the values at that moment. Thinner curves, a grid with times, hidden curves stay faint."),
            Item("💬", "Notes in front of every window", "Ten windows showed a long-press note behind themselves; they also got a ✕ in the title."),
            Item("🛡", "WireGuard after a new profile", "Settings → WireGuard VPN → Forget the learnt address, when the app calls your tunnel another VPN.", "settings", "Settings"),
            Item("🩺", "An old NPU fault isn't a ✗", "The NAS night check says an earlier fault with its time instead of failing on it (NAS agent 2.9.14).", "systemtest", "Tests"),
        ),
        "5.8.34" to listOf(
            Item("🌡", "Temperatures by Tiiny's own SSH", "Set up temperatures now goes by tiiny ssh enable on your computer; your own key stays there. Already set up: nothing to do.", "automations", "Automate"),
            Item("🩺", "An update isn't a failure", "System test: a newer app or TiinyOS shows as ⬆, not ✗.", "systemtest", "Tests"),
            Item("🎯", "Always ready gives up quietly", "A model that won't load waits for free room instead of trying every 30 minutes; its row says so."),
            Item("↶", "Undo copies", "Code → ↶ Undo a round says how much room the rounds take; Forget all rounds frees it."),
        ),
        "5.8.33" to listOf(
            Item("🔌", "Has the NAS moved?", "Change the NAS agent's address and the app offers to move SearXNG, ntfy, the NAS login and a mail bridge with it. Ports stay.", "automations", "Automate"),
            Item("🔎", "Find the NAS", "Connectors → NAS agent: searches your Wi-Fi for the agent's address. Nothing is sent to it.", "automations", "Automate"),
        ),
        "5.8.32" to listOf(
            Item("🔌", "NAS agent 2.9.13", "Repairs 2.9.12: the first model of a test could be taken for \"dropped\" while it was loading. Update: Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.31" to listOf(
            Item("🔌", "NAS agent 2.9.12", "Update it with this version: kept test results and grading twelve models need it. Connectors → Set up NAS, step 5.", "automations", "Automate"),
            Item("🎓", "Twelve models, nothing lost", "Quality, Speed and Temperature take 12 models. A stop keeps what is finished; a night job goes on where it stopped.", "systemtest", "Tests"),
            Item("🎓", "Fairer grades", "A missing answer has no grade (it counted as 1), and a time said again in hours and minutes is right. Compare tests run after the update."),
            Item("🏠", "Is this home?", "A Wi-Fi with your home's addresses that isn't known is asked about once; until then nothing is sent to the Tiiny's address there."),
            Item("💬", "Notes you can read", "A long press shows its note in the app's own bubble, as long as it needs. Every input has a ✕: two taps clear it."),
            Item("📈", "Telemetry in one graph", "A chip per curve, the whole time asked for, and two ways to share.", "activity", "Activity"),
            Item("↶", "Undo that can be undone", "Code: ↶ Undo a round takes two taps and keeps the project as it was before.", "code", "Code"),
        ),
        "5.8.30" to listOf(
            Item("📊", "Speed: last three tests", "Speed statistics list the latest tests one by one, as Quality and Decision do.", "systemtest", "Tests"),
            Item("🔌", "A second Tiiny address", "On Wi-Fi and a cable the Tiiny has two addresses: set both in Settings → Tiiny, and the one that answers is used. NAS agent 2.9.11.", "settings", "Settings"),
            Item("📈", "Telemetry", "Activity → 📈 Telemetry: the Tiiny's heat and load over an hour, a day or a week, read by the NAS agent once a minute.", "activity", "Activity"),
            Item("🩺", "System test: Stop", "■ Stop ends the system test at once; the checks done stay."),
            Item("⤒", "Up, out of the way", "The ⤒ button sits bottom right in a chat and no longer covers the last line."),
        ),
        "5.8.29" to listOf(
            Item("🔌", "NAS agent 2.9.10", "Ends the \"timeout\"s: 2.9.9 left connections open after its answers. Update: Connectors → Set up NAS, step 5.", "automations", "Automate"),
            Item("⚡", "Helper, said aloud", "The chat says when the helper loads or waits for the NAS; a silent NAS is asked after 3, 5 and 8 minutes, then taken as off.", "chat", "Chat"),
            Item("📊", "Speed test", "A test that falls back from the NAS to the phone loads its pair itself. Statistics show each pair's last test; sort by Newest.", "systemtest", "Tests"),
            Item("🩺", "System test", "The day's first test writes the models installed and the Store to the log.", "systemtest", "Tests"),
            Item("🎙", "Long FLAC and Ogg", "A file too long for the phone goes on with its first minutes, and a note says so under it and before its transcript."),
            Item("🧭", "The tour", "Its card keeps clear of the three-button bar at the bottom."),
        ),
        "5.8.28" to listOf(
            Item("⏳", "The waiting line", "Send while a test, a NAS job or another answer has the Tiiny: the message waits above the box and goes out after. ⏩ Send now sends it anyway.", "chat", "Chat"),
            Item("🔀", "Decision test, asked anew", "Chat models rate the quoted question instead of answering it; ■ Stop and ⓘ are new. Run it again: earlier results stand apart.", "systemtest", "Tests"),
            Item("💭", "Temperature test, grown", "Up to 9 models, on the NAS or tonight, with statistics per model and TiinyOS service version.", "systemtest", "Tests"),
            Item("🎓", "Quality test", "Quick check in Tasks ▾; = marks the same answer as last time; a failed request is \"not answered\", not a 1.", "systemtest", "Tests"),
            Item("⚠", "Out of date", "Each test says at its top when a model or TiinyOS was updated since its results.", "systemtest", "Tests"),
            Item("💭", "Thinking loops", "Only thinking that truly repeats is stopped: quoting the same code a few times is no loop.", "code", "Code"),
            Item("↺", "Sampling", "Your own values keep their slot; ↺ sets a box back to the long-task value.", "models", "Models"),
            Item("📰", "Headlines", "News without a topic: the top stories of your language and country, without lists and front pages.", "chat", "Chat"),
            Item(SIGN_LOCK, "Unlocking by itself", "Needs WireGuard, the NAS agent's proof or a network remembered as home. On a new router, unlock by hand once."),
            Item("🔌", "NAS agent 2.9.9", "Needed for the decision and temperature test on the NAS. Update: Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.27" to listOf(
            Item("💭", "Sampling per model", "Models → ⓘ → Sampling: a temperature for thinking and one for the answer; a profile for long tasks.", "models", "Models"),
            Item("💭", "Temperature test", "Test: can your Tiiny split thinking and answer, and what does it cost?", "systemtest", "Tests"),
            Item("🎓", "A new Reference", "Quality test: 13 tasks, 9 checked by the app (code, a tool call, a long text…). Every model owes it once.", "systemtest", "Tests"),
            Item("⇓", "Code: files from the phone", "⋮ → Add files, and ⋮ → Project from a .zip (the opposite of Share as .zip).", "code", "Code"),
            Item("📰", "NAS agent 2.9.8", "News without a topic works in agent automations on the NAS too. Update: Connectors → Set up NAS, step 5.", "automations", "Automate"),
        ),
        "5.8.26" to listOf(
            Item("✕", "One sign per word", "Cancel, Undo, Save, Edit, Load and others show the same sign on every page."),
            Item("👆", "Hold any button", "Every button in the app says what it does while you hold it, without doing it."),
            Item("⧉", "Copy and Share alike", "Under an answer both offer: Answer, Question and answer.", "chat", "Chat"),
            Item("📰", "Headlines with Only SearXNG", "Today's news without a topic works with Web search on Only SearXNG."),
            Item("🎨", "Own title faces", "Late Sunset has a soft, warm one, Pine Forest a brush-like one (Typefaces: Designed pair).", "settings", "Settings"),
            Item("🧹", "Fewer grey lines", "Lines that only repeated \"?\" or the long-press notes are gone."),
        ),
        "5.8.25" to listOf(
            Item("🎨", "Two new styles", "Late Sunset and Pine Forest; the styles are A to Z now, without letters.", "settings", "Settings"),
            Item("🔘", "Switches on the right", "Every switch stands after its text, as on most phones."),
            Item("👁", "Compare before you choose", "Code → GitHub: a Pull conflict shows both versions line by line; several files are decided at once.", "code", "Code"),
            Item("👆", "Hold a button", "It says what it does, without doing it: on Automate and Activity so far, page by page.", "automations", "Automate"),
        ),
        "5.8.24" to listOf(
            Item("📷", "Camera, Gallery, Photos", "The same three, A to Z, wherever an image is the source; Read text adds File.", "create", "Create"),
            Item("📄", "Translate a document", "Translate → Text → File; a long one is translated in parts until it's all done.", "translate", "Translate"),
            Item("📂", "Files open where you were", "Each chat, project and Create tool remembers its last folder; new ones start on the main storage."),
            Item("💬", "Explanations on or off", "Settings → Display → Explanations: off hides the grey lines that explain a screen; \"?\" still explains.", "settings", "Settings"),
            Item("👂", "Transcribe (ASR), Read text (OCR)", "Named by what they do, everywhere; in Create the buttons are just ASR and OCR."),
            Item("👆", "Long press explains sooner", "A sign-only button's note comes while you still hold it, after about half a second."),
        ),
        "5.8.23" to listOf(
            Item("🔒", "Locked, said once", "After a restart the System test and the night checks say \"locked after a restart\" once, not a ✗ for everything it stops.", "systemtest", "Tests"),
        ),
        "5.8.22" to listOf(
            Item("↻", "The answer's row", "A to Z under the newest answer: ↻ Again with more room, 🔁 Another model, ⧉ Copy, Share, Translate. ✎ Edit your newest question and ask again."),
            Item("⤒", "Step up", "⤒ goes to the start of the message you're in, then message by message to the top, also in a long thinking."),
            Item("⏩", "Answer now in the 💭 line", "Beside the thinking it cuts short, with its word; the timer keeps counting when you scroll away."),
            Item("📶", "Stay connected", "Starts again when Android ends the app; a check every 15 minutes at least.", "settings", "Settings"),
            Item("🐙", "⇓ Pull from GitHub", "What changed on GitHub comes into the project; a file changed on both sides is yours to choose. Big files are written in parts."),
            Item("📄", "Long files, faster", "Reading on without thinking, straight to the part asked about, with \"part 4 of 12\"."),
            Item("🌐", "Sites allowed", "Settings → Privacy and backup lists them, each with ⊘ Revoke.", "settings", "Settings"),
            Item("🖼", "Several images at once", "From the phone, or long-press in the Gallery: up to 3."),
            Item("↕", "The legend in topics", "Settings → Display → Labels → ⓘ: the pictograms grouped by topic, A to Z.", "settings", "Settings"),
            Item("👆", "Long press explains", "Every button showing only its sign says what it does on a long press."),
            Item("✓", "Save in every section", "Settings' Tiiny, WireGuard VPN and Web search keep what you type with their own Save.", "settings", "Settings"),
            Item("📦", "Backups, safer", "The date shown when restoring comes from inside the backup; the remembered password is used, not shown.", "settings", "Settings"),
        ),
        "5.8.21" to listOf(
            Item("🩺", "Night check", "The NAS checks its side at 03:40; a phone offline at night runs its part in the morning. One notice when something fails.", "systemtest", "Tests"),
            Item("📅", "Weekly backup", "By itself to the NAS at night, while charging, at home; encrypted chats and Code files open on a new phone.", "settings", "Settings"),
            Item("⏩", "Answer now, ↻ more room", "Stop the thinking and get the answer; a cut-off answer once more with twice the room. Chat and Code."),
            Item("↶", "Undo", "Every Code Build round (the last 10), changed or deleted automations, removed project files."),
            Item("🛡", "Safer", "Screenshots blocked only while a key shows, in encrypted chats and Code; copied keys cleared after 60 s; 👁 Show asks the lock."),
            Item("🧭", "Asked once per site", "Code's preview and the chat's open_page load a new site only after you allow it."),
            Item("⚡", "Faster", "Long chats draw only what's on screen, answers paragraph by paragraph, settings from memory."),
            Item("✅", "Set-up checklist", "Start shows what's set up and a button for what isn't.", "start", "Start"),
        ),
        "5.8.20" to listOf(
            Item("🛡", "Safer away from home", "The Tiiny is unlocked by itself only at home or through WireGuard; pages and emails count as data."),
            Item("💬", "Messages stay in their chat", "Switching chats while it thinks no longer moves your question; attachments stay too."),
            Item("🧰", "Android 16, smaller and smoother", "Targets Android 16, R8 makes the app smaller, and slow work left the screen's thread."),
        ),
        "5.8.19" to listOf(
            Item("📲", "Widget with status", "Below Chat, Dictate and Translate: a green or red dot, the models loaded and the NPU."),
        ),
        "5.8.18" to listOf(
            Item("🧰", "Under the hood", "Current Android libraries, the NAS agent in parts (2.9.3, optional), and screen tests that check menu orders."),
        ),
        "5.8.17" to listOf(
            Item("↕", "Chat options in groups", "On/off switches first (A to Z), then Mode and Thinking, then the actions (A to Z)."),
            Item("＋", "Attach A to Z", "Chat and Code: File, Image from the Gallery, Image from the phone, Take a photo."),
        ),
        "5.8.16" to listOf(
            Item("↕", "A to Z", "Settings, Chat options, Test automations, Translate and the NPU list in alphabetical order; Chat options say just Encrypt, Search, Share, Summarise."),
            Item("📊", "Model statistics, clearer", "Speed with its average; quality per set (Quick check, Reference, Quality), places among installed models."),
            Item("🐞", "Bug reporter", "Now at the top of Activity, beside ⚠ NPU faults.", "activity", "Activity"),
            Item("🧹", "A quieter log", "Routine reads of the NAS and the lists at each start go to the log only when something changed or failed."),
        ),
        "5.8.15" to listOf(
            Item("📊", "A model's statistics", "Models: 📊 beside ✎ shows how a model did here: chats, tests, NPU faults, use.", "models", "Models"),
            Item("🐞", "Bug reporter", "Activity: a GitHub issue for the developer, filled in with your text and the log's issues.", "activity", "Activity"),
            Item("⇓", "Beta", "Settings → App updates: new versions a day early, in this same app.", "settings", "Settings"),
            Item("🧰", "What you have", "Settings, at the top: no NAS or VPN? Their settings stay out of the way."),
        ),
        "5.8.14" to listOf(
            Item(SIGN_ACTIVITY, "The log stays", "The newest 500 entries stay after a restart or a crash, encrypted on the phone (Settings → Privacy and backup).", "activity", "Activity"),
            Item("🔬", "Analyse where it went wrong", "Errors and a failed System test have 🔬 Analyse: the last 15 minutes of the log, explained in a new chat."),
            Item("✍", "Notes for Analyse", "Activity: long-press entries, ✍ Note what you know about them; Analyse takes it into account.", "activity", "Activity"),
            Item("🌡", "Heat alert", "A notification when the Tiiny goes above 75 °C (your limit: Settings → In the background).", "settings", "Settings"),
            Item("🩺", "System test each night", "Off to start with (Settings → In the background): a notification only when something fails.", "settings", "Settings"),
            Item("🪙", "Tokens per automation", "Automate → Results: what each automation used today and in 7 days (NAS: agent 2.9.2).", "automations", "Automate"),
            Item(SIGN_SHARE, "Share a whole chat", "Chat options → Share this chat: as text or as a PDF."),
            Item("✕", "Clear more fields", "Chat, Code, Translate, Automate's task, the negative prompt, a character and the loop prompt: ✕ clears (tap twice)."),
        ),
        "5.8.13" to listOf(
            Item("🔬", "Analyse the log", "Activity → 🔬 Analyse: your Tiiny explains what's shown, in a new chat of the project Log analysis.", "activity", "Activity"),
            Item("✨", "Start in a new order", "Asking first, then making things, then the tests; Original order under the tiles brings it back."),
        ),
        "5.8.12" to listOf(
            Item("📬", "Results after a restart too", "After the NAS agent starts again, the first result shows at once, and the agent's own reason shows when it refuses."),
            Item("🔑", "Safer new key", "Agent 2.9.1: no new key while a job runs, the old key stays if the answer is lost, and a changed AGENT_TOKEN wins again.", "automations", "Automate"),
        ),
        "5.8.11" to listOf(
            Item("🕘", "Dates in your language", "Dates follow the phone's language after a change, without restarting the app."),
        ),
        "5.8.10" to listOf(
            Item("🔑", "New key for the agent", "Automate → Connectors → NAS agent: a new token and certificate in one step (agent 2.9.0).", "automations", "Automate"),
            Item("📬", "Results at once", "With agent 2.9.0 a finished result or a job change shows the moment it's there."),
            Item("🔋", "Fewer checks", "On battery saver and with the screen off, the Tiiny is checked less often."),
        ),
        "5.8.9" to listOf(
            Item("👆", "Greyed out? Tap it", "A greyed-out button, chip or switch says why when you tap it, with the fix where there is one."),
        ),
        "5.8.7" to listOf(
            Item("⇄", "Branches and pull requests", "Code → GitHub: a new branch is made from the main one; after a push, ⇄ Pull request opens on github.com."),
            Item("↗", "Share to the app", "Share → Tiiny Remote in another app: text, images or a document, to Chat or Translate."),
            Item("⏳", "Queued messages", "Sent while the Tiiny can't be reached: the message goes once it answers again.", "chat", "Chat"),
            Item("📲", "Status widget", "A home-screen widget shows whether the Tiiny answers, the chat model and the NPU."),
        ),
        "5.8.5" to listOf(
            Item("🩺", "System test kept", "The last check stays, with its date, also after a restart, until the next replaces it.", "systemtest", "System test"),
            Item("⊘", "Forget learning", "Start settings: below Learn from use, ⊘ Forget learning clears what was learnt (it asks first)."),
            Item("🏷", "Test in the log", "The tests now log as their own kind, Test, with their own chip in Activity.", "activity", "Activity"),
        ),
        "5.8.4" to listOf(
            Item("🔍", "Search", "🔍 Search in Chat (this chat, and History), Code (the conversation and files, and the projects), Automate (automations and results) and Activity (the log).", "chat", "Chat"),
            Item(SIGN_AUTOMATE, "Sorting in Automate", "Automations: newest first, A–Z, by type, last run or next run. Results: also by type, and From: one automation.", "automations", "Automate"),
            Item(SIGN_SETTINGS, "Settings in your order", "Settings start A–Z now. Long-press a section's title and drag it elsewhere; ↺ A–Z sorts them again.", "settings", "Settings"),
            Item("🔁", "Ask another model", "Under an answer, 🔁 Another model asks a model you pick the same question, with the chat up to it; its answer comes at the end, named.", "chat", "Chat"),
            Item("🩺", "Next steps after an error", "An error now offers the likely fix as a button: the System test, Settings, Models or Activity."),
        ),
        "5.8.3" to listOf(
            Item("🔒", "Encrypted chats", "Chat options → 🔒 Encrypt this chat: its file is encrypted with a key that never leaves the phone.", "chat", "Chat"),
            Item("🙈", "Hide in recent apps", "Its own switch in Settings → Privacy and backup.", "settings", "Settings"),
            Item(SIGN_SETTINGS, "Plain http only to private addresses", "The Tiiny, SearXNG and ntfy use plain http only on your home network or the VPN; anything else needs https."),
        ),
        "5.8.2" to listOf(
            Item("🖼", "Lighter image chats", "Older images shrink to 1024 px when you send the next message, unless marked ◎ Full size. Tap an image in a chat to attach it again.", "chat", "Chat"),
        ),
    )

    /** Whether [a] is newer than [b] ("5.8.4" vs "5.8.3"). */
    fun newer(a: String, b: String): Boolean = Versions.compare(a, b) > 0

    /** What's new for someone who used [seen] before and has [now] (each version newer than [seen], up to [now]). */
    fun since(seen: String, now: String): List<Pair<String, List<Item>>> =
        BY_VERSION.filter { (v, _) -> newer(v, seen) && !newer(v, now) }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

    /** The versions to show now, or empty; the first start only notes the version (the tour shows everything). */
    fun due(ctx: Context): List<Pair<String, List<Item>>> {
        val now = AppUpdate.installed(ctx).ifBlank { return emptyList() }
        val seen = prefs(ctx).getString("seen", null)
        if (seen == null) {
            // Installed before this existed (5.8.4): what came since 5.8.3; a new install: nothing.
            val tourSeen = ctx.getSharedPreferences("nav", Context.MODE_PRIVATE).getBoolean("tour_seen", false)
            if (!tourSeen) { done(ctx); return emptyList() }
            return since("5.8.3", now)
        }
        return if (newer(now, seen)) since(seen, now) else emptyList()
    }

    fun done(ctx: Context) = prefs(ctx).edit().putString("seen", AppUpdate.installed(ctx)).apply()
}

@Composable
fun WhatsNewDialog(items: List<Pair<String, List<WhatsNew.Item>>>, onClose: () -> Unit) {
    // The three newest versions in full (5.8.44); after a long time without an update the list was pages long.
    var older by remember { mutableStateOf(false) }
    val shown = if (older) items else items.take(WhatsNew.NEWEST)
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("What's new") } },
        text = {
            Column(Modifier.heightIn(max = Most.window).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                for ((v, list) in shown) {
                    Text(v, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    for (i in list) {
                        SignText("${i.sign} ${i.title}", style = MaterialTheme.typography.titleSmall)
                        SignText(i.text, style = MaterialTheme.typography.bodySmall)
                        i.go?.let { g -> TextButton(onClick = { Nav.request.value = g; onClose() }) { BtnLabel("Open ${i.label}", tag = i.label, note = "Go to the page where this is", link = true) } }
                    }
                    HorizontalDivider()
                }
                if (!older && items.size > WhatsNew.NEWEST) {
                    val n = items.size - WhatsNew.NEWEST
                    Text("${count(n, "older version")} since your last one ${if (n == 1) "has" else "have"} changes too.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { older = true }) { BtnLabel("Show older", symbol = "▾", note = "The changes of the versions before these three") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { BtnLabel("OK", symbol = "✓") } },
    )
}
