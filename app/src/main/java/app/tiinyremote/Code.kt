package app.tiinyremote

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

private val CODE_MODES = listOf(
    Triple("ask", "💬", "Ask"),
    Triple("build", "🛠", "Build"),
    Triple("learn", "🎓", "Learn"),
)

/** Each mode's long-press note (5.8.76: Learn showed Ask's). */
private val MODE_NOTES = mapOf(
    "ask" to "Ask: questions and snippets; the model changes no file",
    "build" to "Build: the model writes and changes the project's files itself",
    "learn" to "Learn: the model teaches step by step; it changes no file",
)

private val MODE_HINTS = mapOf(
    "ask" to "Ask: questions about code or your project, snippets to copy. The model may read the project's files; it changes none.",
    "build" to "Build: the model writes and changes the project's files itself (watch the ✎ lines). Try a web page first: " +
        "\"make a simple to-do list as a web page\", then $SIGN_PLAY Preview at the top.",
    "learn" to "Learn: step by step, one idea at a time, with small examples and a question to check. Good to start coding.",
)

/**
 * Code: a coding model on the Tiiny works with you on projects kept on the phone. Ask (answers), Build (it changes the
 * files) and Learn (it teaches); Files to look at or edit them yourself; ⋮ for projects, Preview of a web page, sharing
 * as .zip and GitHub. Everything stays at home unless you push it to GitHub.
 */
@Composable
fun CodeScreen(s: UiState, vm: MainViewModel, st: StudioViewModel, toGallery: () -> Unit = {}) {
    val cv: CodeViewModel = viewModel()
    val ctx = LocalContext.current
    val ui = LocalUi.current
    val projects by cv.projects.collectAsState()
    val current by cv.current.collectAsState()
    val files by cv.files.collectAsState()
    val msgs by cv.msgs.collectAsState()
    val busy by cv.busy.collectAsState()
    val answering by cv.answering.collectAsState()
    val note by cv.note.collectAsState()
    var mode by rememberSaveable { mutableStateOf(st.setting("code.mode", "ask")) }
    // How deeply to think, as in Chat (Off … Max); from the old on/off switch: on became Auto.
    var depth by rememberSaveable { mutableStateOf(st.setting("code.depth", "off")) }
    var depthOpen by remember { mutableStateOf(false) }
    // Kept when the first project is made (a question typed before it isn't lost); cleared when switching projects.
    var input by rememberSaveable { mutableStateOf("") }
    var inputFor by rememberSaveable { mutableStateOf(current) }
    // Switching projects clears it, after the frame (not while drawing it).
    LaunchedEffect(current) {
        if (inputFor != current) {
            if (inputFor != null) input = ""
            inputFor = current
        }
    }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    // Web search for the model (5.8.137): off until switched on, then kept.
    var web by rememberSaveable { mutableStateOf(st.setting("code.web", "") == "on") }
    // ⤶ Wrap (5.8.160): long lines of code go on in the next line, or stay whole and scroll sideways.
    // Here in Code, where the code is, not in Settings; kept for next time. On unless switched off (5.8.162, his word
    // of 31 Dec 2026): until then "off" and "never chosen" were kept alike, so whoever hadn't switched it on gets it on once.
    var wrap by rememberSaveable { mutableStateOf(wrapOn(st.setting("code.wrap", ""))) }
    // 👁 Changes (5.8.160): the step whose change to a file is shown (the name it is kept under, and the step's line).
    var changes by remember { mutableStateOf<Pair<String, String>?>(null) }
    changes?.let { (id, step) ->
        val shown by androidx.compose.runtime.produceState<Pair<String, List<EditDiff.Line>>?>(null, id) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cv.editShown(id) ?: ("" to emptyList()) }
        }
        ScaledAlertDialog(
            scrollText = false,
            onDismissRequest = { changes = null },
            title = { ClosableTitle({ changes = null }) { Text(step, maxLines = 2) } },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    val l = shown?.second
                    when {
                        l == null -> Text("…")
                        l.isEmpty() -> Text("What this step changed isn't kept any more (the newest 300 changes of a project are).", style = MaterialTheme.typography.bodySmall)
                        else -> {
                            Text(EditDiff.count(l) + " lines. Red −: gone. Green +: new. The numbers are the lines' places in the file.", style = MaterialTheme.typography.bodySmall)
                            DiffLines(l, wrap, CodeColours.langOf(shown?.first.orEmpty()))
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
    var menu by remember { mutableStateOf(false) }
    var projMenu by remember { mutableStateOf(false) }
    var newProject by remember { mutableStateOf(false) }
    // Files from the phone (5.8.27): single files into the project, or a whole project from a .zip.
    val pickFiles = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) cv.importFiles(uris)
    }
    val pickZip = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cv.importZip(uri)
    }
    var github by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Screenshots are blocked only while a file that looks secret is open (5.8.22; in 5.8.21 always in Code): FileEditor.
    var confirmClear by remember { mutableStateOf(false) }
    var undoOpen by remember { mutableStateOf(false) }
    // ↶ Undo a round (5.8.21; ⇓ Pull rounds too, 5.8.22): the project as it was before it; later rounds are undone with it.
    if (undoOpen) {
        val rounds by androidx.compose.runtime.produceState(emptyList<Triple<String, Long, String>>()) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cv.undoRounds() }
        }
        val roundsBytes by androidx.compose.runtime.produceState(0L) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cv.undoBytes() }
        }
        val fmt = remember { java.text.SimpleDateFormat(DAY_TIME, SCREEN) }
        ScaledAlertDialog(
            scrollText = false,
            onDismissRequest = { undoOpen = false },
            title = { ClosableTitle({ undoOpen = false }) { Text("↶ Undo a round") } },
            text = {
                Column(Modifier.heightIn(max = Most.list).verticalScroll(rememberScrollState())) {
                    Text("Puts the project's files back as they were before that round (a Build or a ⇓ Pull). Rounds after it are undone too. What you undo isn't lost: the project as it is now becomes a round of its own. The last 10 rounds are kept." +
                        if (rounds.isEmpty()) "\n\nNo round to undo yet." else "", style = MaterialTheme.typography.bodySmall)
                    for ((name, at, req) in rounds) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fmt.format(java.util.Date(at)), style = MaterialTheme.typography.bodyMedium)
                            if (req.isNotBlank()) Text(req, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        // Two taps (5.8.31; one before). The project as it is now is kept as a round, so the undo can be taken back.
                        DangerButton("Undo", onClick = { undoOpen = false; cv.undo(name) }, twice = true, icon = null, symbol = "↶", asks = "Undo: tap again",
                            note = "Put the files back as they were before this round; later rounds go too. The project as it is now is kept as a round of its own")
                    }
                    // What the copies cost, and a way to drop them (each round is a copy of the whole project).
                    if (rounds.isNotEmpty()) {
                        Text("${count(rounds.size, "round")} kept: " + (if (roundsBytes < 1_000_000) "under 1 MB" else "${roundsBytes / 1_000_000} MB") + " on the phone.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        DangerButton("Forget all rounds", onClick = { undoOpen = false; cv.forgetRounds() }, twice = true, asks = "Forget: tap again",
                            note = "Delete the kept copies to free room; the project's files stay, and ↶ Undo has nothing to go back to until the next Build")
                    }
                }
            },
            confirmButton = {},
        )
    }
    var editing by remember { mutableStateOf<String?>(null) } // a file's path ("" = a new file)
    var preview by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    // 🔍 Search: the conversation (↑ ↓ through the matches) and the project's files (tap one to open it).
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hitAt by remember { mutableStateOf(0) }
    var fileHits by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    val msgTop = remember { androidx.compose.runtime.mutableStateMapOf<Int, Int>() }
    var projQuery by remember { mutableStateOf("") }
    val searchScope = rememberCoroutineScope()
    LaunchedEffect(query, files) {
        fileHits = emptyList()
        if (query.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        fileHits = withContext(kotlinx.coroutines.Dispatchers.IO) { cv.searchFiles(query) }
    }
    // ⤒ was pressed (5.8.67): the page stays where you are while an answer streams, until you're back at the end or a
    // new message comes (before, every new word pulled it down again).
    var held by remember { mutableStateOf(false) }
    var heldCount by remember { mutableStateOf(0) }
    LaunchedEffect(scroll.value, scroll.maxValue) { if (scroll.value >= scroll.maxValue - JumpMath.SLACK) held = false }
    LaunchedEffect(msgs.size, msgs.lastOrNull()?.text?.length, msgs.lastOrNull()?.steps?.size) {
        if (msgs.size != heldCount) { heldCount = msgs.size; held = false }
        if (!held) scroll.animateScrollTo(scroll.maxValue)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = Space.page)) {
        Spacer(Modifier.height(Space.tight))
        PickRecommendedOnOpen("code", { it.codes }, s, st, fresh = msgs.isEmpty())
        val model = ModelPicker("code", { it.codes }, s, vm, st)
        // Project, mode, files and the ⋮ menu on one line (it scrolls sideways when narrow).
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    OutlinedButton(onClick = { projMenu = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp), modifier = Modifier.hint("Pick another project, or make a new one")) {
                        Text("📁 " + (current ?: "No project") + " ▾", maxLines = 1)
                    }
                    ScaledDropdownMenu(expanded = projMenu, onDismissRequest = { projMenu = false; projQuery = "" }) {
                        // 🔍 Find a project by name (from 6 projects).
                        if (projects.size > 5) OutlinedTextField(
                            projQuery, { projQuery = it }, singleLine = true, placeholder = { SignText("🔍 Find a project") },
                            modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 280.dp),
                        )
                        for (p in projects.filter { Find.matches(it, projQuery) }) DropdownMenuItem(
                            text = { Text((if (p == current) "● " else "○ ") + p) },
                            onClick = { cv.open(p); projMenu = false },
                        )
                        if (projects.isNotEmpty()) HorizontalDivider()
                        // A–Z (5.8.76).
                        DropdownMenuItem(text = { Text("⇓ From GitHub…") }, onClick = { github = true; projMenu = false })
                        DropdownMenuItem(text = { Text("＋ New project") }, onClick = { newProject = true; projMenu = false })
                    }
                }
                // The project's actions: in the row (at its right edge, taps on the ⋮ button got lost).
                AssistChip(onClick = { menu = true }, label = { Icon(Icons.Filled.MoreVert, contentDescription = "Project actions", modifier = Modifier.size(18.dp)) }, modifier = Modifier.hint("Project actions: GitHub, new file, preview, share, undo"))
                if (cv.previewFile() != null) AssistChip(onClick = { preview = true }, label = { SignText("$SIGN_PLAY Preview") }, modifier = Modifier.hint("Show the project's web page (index.html) here"))
                for ((key, icon, word) in CODE_MODES) FilterChip(
                    selected = mode == key,
                    onClick = { mode = key; st.setSetting("code.mode", key) },
                    label = { Text(choiceLabel(icon, word)) },
                    modifier = Modifier.hint(MODE_NOTES[key] ?: word),
                )
                if (model?.thinks == true) Box {
                    val always = model?.alwaysThinks == true
                    val shown = if (always && depth == "off") "low" else depth
                    FilterChip(
                        selected = shown != "off",
                        onClick = { depthOpen = true },
                        label = { Text(sign("Thinking") + " " + DEPTH_LABELS[shown] + " ▾") },
                        modifier = Modifier.hint("How deeply the model thinks before answering, and its room per depth"),
                    )
                    ScaledDropdownMenu(expanded = depthOpen, onDismissRequest = { depthOpen = false }) {
                        DepthSlider(depth, always, model?.id, listOf("ask", "build")) { depth = it; st.setSetting("code.depth", it) }
                    }
                }
                FilterChip(selected = showFiles, onClick = { showFiles = !showFiles }, label = { Text("Files ${files.size}") }, modifier = Modifier.hint("Show the project's files; tap one to read or edit it"))
                FilterChip(
                    selected = web,
                    onClick = { web = !web; st.setSetting("code.web", if (web) "on" else "") },
                    label = { SignText(choiceLabel("🌐", "Web search")) },
                    modifier = Modifier.hint("On: the model may search the web and read pages from its own results, for the documentation of a library or an API. Off: nothing is searched"),
                )
                FilterChip(
                    selected = wrap,
                    onClick = { wrap = !wrap; st.setSetting("code.wrap", if (wrap) "on" else "off") },
                    label = { SignText(choiceLabel("⤶", "Wrap")) },
                    modifier = Modifier.hint("On: a long line of code goes on in the next line, so nothing is off the screen. Off: lines stay whole and the code scrolls sideways"),
                )
                if (current != null) SearchButton("Find words in this project's chat") { searching = true }
            }
            Box {
                // The project's actions in a small window: in a drop-down menu here, taps on its items got lost.
                if (menu) ScaledAlertDialog(
                    onDismissRequest = { menu = false },
                    title = { ClosableTitle({ menu = false }) { Text(current ?: "Project") } },
                    text = {
                        Column {
                            @Composable
                            fun Act(label: String, enabled: Boolean = true, note: String, onClick: () -> Unit) =
                                TextButton(onClick = { menu = false; onClick() }, enabled = enabled, modifier = Modifier.fillMaxWidth().hint(note)) {
                                    SignText(label, modifier = Modifier.fillMaxWidth())
                                }
                            // A to Z (5.8.22) with two named exceptions (his choice A of 30 Dec 2026): Clear this conversation near the end and
                            // Delete last, as both throw something away. Add files, GitHub, New file, New project, Preview, Project from a .zip, Share, Undo, Clear.
                            Act("$SIGN_ADD Add files", current != null && busy == null, note = "Copy files from the phone into this project; nothing is overwritten") { pickFiles.launch(arrayOf("*/*")) }
                            Act("🐙 GitHub…", note = "Copy a repository, pull, push, or make a pull request") { github = true }
                            Act("📄 New file", current != null, note = "Write a file into this project yourself") { editing = "" }
                            Act("$SIGN_ADD New project", note = "An empty project with its own files and chat") { newProject = true }
                            Act("$SIGN_PLAY Preview (web page)", cv.previewFile() != null, note = "Show the project's web page (index.html) here") { preview = true }
                            Act("⇓ Project from a .zip", busy == null, note = "A new project from a .zip on the phone (the opposite of Share as .zip)") {
                                pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                            }
                            Act("$SIGN_SHARE Share as .zip", files.isNotEmpty() && busy == null, note = "Pack the project's files and send them to another app") {
                                // Packed off the screen's thread (a big project takes a while), then shared.
                                searchScope.launch {
                                    val z = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cv.zip() } ?: return@launch
                                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", z)
                                    ctx.startActivity(Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                        "Share the project",
                                    ))
                                }
                            }
                            Act("↶ Undo a round", busy == null, note = "Put the files back as they were before a Build round or a Pull") { undoOpen = true }
                            Act("🧹 Clear this conversation", msgs.isNotEmpty() && busy == null, note = "Empty the project's chat; its files stay") { confirmClear = true }
                            Act("$SIGN_DELETE Delete project", current != null && busy == null, note = "Delete the project with its files and chat; asks first") { confirmDelete = true }
                        }
                    },
                    confirmButton = {},
                )
            }
        }
        // 5.8.154: while the keyboard is open the lists above the conversation keep to two rows or so. They are measured
        // before the box you type in, and with the keyboard up they took the room it needs: it shrank to a line
        // (a user's report with a screenshot, 30 Dec 2026). Read in the code, not reproduced on a phone here.
        val typing = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        if (showFiles) {
            Column(Modifier.fillMaxWidth().heightIn(max = if (typing) 88.dp else 220.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                if (files.isEmpty()) Text("No files yet. Build makes them, or ⋮ → New file.", style = MaterialTheme.typography.bodySmall)
                for (f in files) Row(Modifier.fillMaxWidth().clickable { editing = f.path }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.path, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // A big file (over 60k characters) is read by the model in parts: marked, so a cut-off read isn't a surprise.
                    Text((if (f.size > 60_000) "📚 " else "") + if (f.size < 1024) "${f.size} B" else "${f.size / 1024} KB", style = MaterialTheme.typography.bodySmall,
                        color = if (f.size > 60_000) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider()
        }
        val hits = if (searching && query.isNotBlank()) msgs.indices.filter { Find.matchesAny(query, msgs[it].text, msgs[it].steps.joinToString("\n")) } else emptyList()
        if (searching) {
            fun jump(to: Int) {
                hitAt = to
                hits.getOrNull(to)?.let { i -> msgTop[i]?.let { y -> searchScope.launch { scroll.animateScrollTo(y) } } }
            }
            LaunchedEffect(query) { if (hits.isNotEmpty()) jump(hits.size - 1) }
            SearchField(query, { query = it }, onClose = { searching = false; query = "" }, hint = "Conversation and files") {
                if (query.isNotBlank()) MatchStepper(hits.size, hitAt.coerceAtMost((hits.size - 1).coerceAtLeast(0))) { jump(it) }
            }
            if (query.isNotBlank() && fileHits.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = if (typing) 88.dp else 160.dp).verticalScroll(rememberScrollState())) {
                for ((path, line) in fileHits) Column(Modifier.fillMaxWidth().clickable { editing = path }.padding(vertical = 4.dp)) {
                    Text("📄 $path", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // The table's small gap between the top rows and the list (5.8.81): the first message stood right under the model menu.
        Spacer(Modifier.height(Space.tight))
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            if (msgs.isEmpty()) {
                SignText(
                    (MODE_HINTS[mode] ?: "") + "\n\nYour projects stay on this phone and the model runs on your Tiiny. A project leaves home only when you push it to GitHub. " +
                        "A previewed page loads from the web, and connects to it, only at sites you allowed. Code can't be run here, but a web page can be previewed ($SIGN_PLAY Preview at the top).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                if (current == null) Button(onClick = { newProject = true }) { BtnLabel("New project", symbol = SIGN_ADD, note = "An empty project with its own files and chat") }
            }
            for ((i, m) in msgs.withIndex()) Box(
                Modifier.onGloballyPositioned { msgTop[i] = it.positionInParent().y.toInt() }.then(
                    if (i in hits) Modifier.border(if (hits.getOrNull(hitAt) == i) 3.dp else 1.dp, MaterialTheme.colorScheme.tertiary, Corner.card) else Modifier,
                ),
            ) {
                CodeBubble(m, live = answering && i == msgs.lastIndex, wrap = wrap, onChanges = { id, step -> changes = id to step }, onAnswerNow = { cv.answerNow() })
            }
        }
        // ⤒ ⤓ (5.8.67): message by message; twice quickly, to the top or the end. After ⤒ a streaming answer no longer
        // pulls the page down (held), until you are back at the end.
        JumpButtons(scroll, "message", marks = { msgTop.filterKeys { it < msgs.size }.values.sorted() }, onMoved = { up -> if (up) held = true })
        }
        busy?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        // Under the newest answer, A to Z (5.8.22): ↻ Again with more room (cut off, out of room, or answered early) and
        // ✎ Edit (the newest request back into the box; ↶ Undo puts it back while nothing new went).
        val lastCode = msgs.lastOrNull()
        val early by cv.answeredEarly.collectAsState()
        val codeEditUndo by cv.editUndo.collectAsState()
        val moreRoomFits = lastCode != null && lastCode.role == "assistant" && model?.running == true &&
            (early || listOf(CUT_NOTE, NO_ROOM_NOTE, STOPPED_SENDING_NOTE).any { it in lastCode.text })
        if (busy == null && (moreRoomFits || msgs.any { it.role == "user" } || codeEditUndo != null)) androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (moreRoomFits) TextButton(onClick = { cv.againWithMoreRoom()?.let { q -> input = q } }) { BtnLabel("Again with more room", symbol = "↻", note = "The same request once more, with twice the room to think") }
            if (msgs.any { it.role == "user" }) TextButton(onClick = { cv.editLast()?.let { q -> input = q } }) { BtnLabel("Edit", symbol = "✎", note = "Your newest request back into the box, to change and send again") }
            if (codeEditUndo != null) TextButton(onClick = { cv.undoEdit(); input = "" }) { BtnLabel("Undo the edit", symbol = "↶", note = "Put the request and its answer back as they were") }
        }
        if (model != null && !model.makesThings && mode == "build") ErrorLine(
            "${model.name} isn't marked for tool use, so it can't change the files itself: it writes them out for you to copy (Files).",
        )
        if (input.isNotBlank() && current == null) ErrorLine(
            "To send, start a project first: ＋ New project (or pick one under 📁).",
        )
        var shiftEnter by remember { mutableStateOf(false) }
        // Attached to the next message, as in Chat: an image (for a model that sees images) and up to 5 files.
        var image by remember { mutableStateOf<List<PickedImage>>(emptyList()) }
        var attached by remember { mutableStateOf<List<PickedFile>>(emptyList()) }
        var attachError by remember { mutableStateOf<String?>(null) }
        val canSend = model != null && (input.isNotBlank() || image.isNotEmpty() || attached.isNotEmpty()) && current != null && busy == null &&
            !(image.isNotEmpty() && model.seesImages == false)
        // As in Chat: with the model not loaded yet, Send loads it first and sends once it is.
        var sendWhenLoaded by remember { mutableStateOf<String?>(null) }
        val loadingIt = model != null && (model.id in s.working || model.status == "loading")
        // As in Chat (5.8.28): while a test, a job or an answer has the Tiiny, the request waits by default.
        val waitWhy = waitReason(st, code = true)
        var waitQueued by remember(current) { mutableStateOf(false) }
        // As in Chat (5.8.84): while the Tiiny can't be reached (the VPN dozing, say), the request waits and goes out
        // once it answers again. Until now Code sent it into the failure, or tried to load the model.
        var queued by remember(current) { mutableStateOf(false) }
        fun doSend(now: Boolean = false) {
            val m = model ?: return
            if (!canSend) return // as in Chat (5.8.112): "Send now" on the waiting line skipped this check
            if (s.device == DeviceState.UNREACHABLE && canSend) { queued = true; return }
            if (!now && waitWhy != null && canSend) { waitQueued = true; return }
            if (m.running) {
                val decider = s.models.firstOrNull { it.isDecider && it.running }?.id
                // The helper picks the depth on Auto when allowed (Speed test → Auto thinking asks the helper) and loaded.
                val helperId = s.settings.activeHelper.takeIf { h -> s.settings.autoAsksHelper && h != m.id && s.models.any { it.id == h && it.running && it.isChat } }
                cv.send(m.id, mode, if (m.thinks) depth else "off", input, m.makesThings, decider, image.firstOrNull()?.dataUri, attached, helperId,
                    image.drop(1).take(MultiImage.max(ctx, m.id) - 1).map { it.dataUri }, web = web)
                input = ""; image = emptyList(); attached = emptyList(); attachError = null
            }
            else { sendWhenLoaded = m.id; if (!loadingIt) vm.load(m) }
        }
        val typedNow = input.isNotBlank() || image.isNotEmpty() || attached.isNotEmpty()
        LaunchedEffect(waitQueued, waitWhy, busy) {
            if (waitQueued && waitWhy == null && busy == null) {
                kotlinx.coroutines.delay(1_500)
                waitQueued = false
                if (canSend) doSend()
            }
        }
        LaunchedEffect(typedNow) { if (!typedNow) { waitQueued = false; queued = false } }
        LaunchedEffect(queued, s.device) {
            if (queued && s.device == DeviceState.ONLINE) { queued = false; if (canSend) doSend() }
        }
        if (queued) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(
                "⏳ Queued: goes out once the Tiiny answers again (while Code is open).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { queued = false }) { BtnLabel("Cancel", symbol = "✕") }
        }
        if (waitQueued) WaitingLine(waitWhy ?: "the work under way", canNow = busy == null, onNow = { waitQueued = false; doSend(now = true) }, onCancel = { waitQueued = false })
        val swapAsked = sendWhenLoaded != null && s.swap?.targetId == sendWhenLoaded // as in Chat: the question is open
        LaunchedEffect(sendWhenLoaded, model?.id, model?.running, loadingIt, swapAsked) {
            when {
                sendWhenLoaded == null -> {}
                model == null || model.id != sendWhenLoaded -> sendWhenLoaded = null
                model.running -> { sendWhenLoaded = null; if (canSend) doSend() }
                !loadingIt && !swapAsked -> { kotlinx.coroutines.delay(3000); sendWhenLoaded = null }
            }
        }
        // What the conversation fills of the model's context, by the last answer's count (5.9.2); nothing before the first answer.
        MsgFacts.context(msgs.lastOrNull { it.role == "assistant" && it.context > 0 }?.context ?: 0, model?.contextWindow)
            ?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        AttachedLine(image, attached, model?.seesImages == false,
            attachError ?: if (image.size > MultiImage.max(ctx, model?.id)) "This model takes 1 image per message: only the first goes." else null, onDropImage = { p -> image = image - p }, onDropFile = { f -> attached = attached - f })
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Space.tight)) {
            AttachButton(
                st = st,
                seesImages = model?.seesImages == true,
                fileKey = FileStart.code(current),
                source = true, // a web page as its code, not as its text
                // Up to 3 images a message (1 for a model that refused more before), as in Chat.
                onImage = { p ->
                    val most = MultiImage.max(ctx, model?.id)
                    if (image.size < most) { image = image + p; attachError = null }
                    else attachError = if (most == 1) "This model takes 1 image per message (learnt; Models → ⓘ → Allow 3 images again)." else "Up to $most images per message."
                },
                onFile = { f ->
                    attachError = if (attached.size >= Docs.MAX_FILES) "Up to ${Docs.MAX_FILES} files per message." else null
                    if (attached.size < Docs.MAX_FILES && attached.none { it.name == f.name }) attached = attached + f
                },
                onError = { attachError = it },
            )
            OutlinedTextField(
                value = input,
                // As in Chat: with "Enter sends" on, Enter sends and Shift+Enter makes a new line, also through keyboard
                // apps that turn a hardware Enter into a typed line break.
                onValueChange = { v ->
                    if (ui.enterSends && !shiftEnter && v.length == input.length + 1 && v.endsWith("\n") && v.dropLast(1) == input) {
                        if (canSend && sendWhenLoaded == null && !waitQueued) doSend()
                    } else input = v
                    shiftEnter = false
                },
                modifier = Modifier.weight(1f).heightIn(max = Most.box).onPreviewKeyEvent { k ->
                    if ((k.key == Key.Enter || k.key == Key.NumPadEnter) && k.isShiftPressed) shiftEnter = true
                    if (ui.enterSends && (k.key == Key.Enter || k.key == Key.NumPadEnter) && !k.isShiftPressed) {
                        if (k.type == KeyEventType.KeyDown && canSend && sendWhenLoaded == null && !waitQueued) doSend()
                        true
                    } else false
                },
                // Send needs a project and a loaded model: the placeholder says what's missing instead of a silent grey button.
                placeholder = {
                    Text(
                        when {
                            current == null -> "Start a project first (＋ New project)"
                            mode == "build" -> "What should it build or change?"
                            else -> "Your question"
                        },
                    )
                },
                // No ✕ handed in here (5.8.41): see Chat's message box; the app's own input adds the same ✕.
            )
            Spacer(Modifier.width(Space.gap))
            if (busy != null) {
                // ⏩ Answer now is in the 💭 thinking line since 5.8.22.
                StopAsking(
                    "the coding work", "Files already changed stay as they are; the step under way is left unfinished.",
                    onStop = { cv.stopNow() },
                )
                if (typedNow && !waitQueued && model != null && current != null) TextButton(onClick = { waitQueued = true }) { BtnLabel("Send after", symbol = "⏳", note = "Send this once the work under way is done") }
            } else if (waitQueued) {
                Text("Waiting", style = MaterialTheme.typography.bodySmall)
            } else if (sendWhenLoaded != null) {
                Ring()
                Spacer(Modifier.width(Space.gap))
                Text("Loading, then sending", style = MaterialTheme.typography.bodySmall)
            } else if (input.isBlank() && image.isEmpty() && attached.isEmpty()) {
                // Nothing typed or attached yet: the microphone, as in Chat (5.9.2).
                DictateButton(enabled = st.helper.collectAsState().value == null, models = s.models, st = st, outside = false) { said -> input = (input + " " + said).trim() }
            } else {
                Button(
                    onClick = { doSend() },
                    enabled = canSend, modifier = Modifier.whyOff(off((model == null) to "Pick a model first.", (current == null) to "Pick or make a project first.", (busy != null) to WhyOff.WORKING, (image.isNotEmpty() && model?.seesImages == false) to "This model doesn't see images.", (input.isBlank() && image.isEmpty() && attached.isEmpty()) to "Type something first.")),
                ) { BtnLabel("Send", Icons.AutoMirrored.Filled.Send, note = "Send the request; the model is loaded first if needed") }
            }
        }
    }

    note?.let { n ->
        ScaledAlertDialog(onDismissRequest = { cv.noteShown() }, text = { Text(n) }, confirmButton = { TextButton(onClick = { cv.noteShown() }) { BtnLabel("OK", symbol = "✓") } })
    }
    if (newProject) {
        var name by remember { mutableStateOf("") }
        ScaledAlertDialog(
            onDismissRequest = { newProject = false },
            title = { Text("New project") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
                    Text("Letters, digits, - and _ (the same name works for a GitHub repository).", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { if (cv.newProject(name)) newProject = false }) { BtnLabel("Create", symbol = SIGN_ADD, note = "Create the project with this name") } },
            dismissButton = { TextButton(onClick = { newProject = false }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
    if (confirmClear) ConfirmDelete(
        "Clear this conversation?", "The project's files stay; the conversation about them goes for good.",
        onDelete = { cv.clearChat(); confirmClear = false }, onCancel = { confirmClear = false }, deleteText = "Clear",
    )
    if (confirmDelete) current?.let { p ->
        ConfirmDelete(
            "Delete $p?", "Its files and conversation are deleted from this phone. A copy on GitHub stays.",
            onDelete = { cv.deleteProject(p); confirmDelete = false }, onCancel = { confirmDelete = false },
        )
    }
    editing?.let { path -> FileEditor(cv, path) { editing = null } }
    // The Gallery's ▶ Preview on a project (5.8.122): shown once the project is open here.
    val previewAsked by cv.previewAsked.collectAsState()
    // Closed, such a preview goes back to the Gallery it came from (5.8.125); what is sent to the box stays here, in Code.
    var previewFromGallery by remember { mutableStateOf(false) }
    LaunchedEffect(previewAsked, current) { if (previewAsked) { cv.previewShown(); if (cv.previewFile() != null) { preview = true; previewFromGallery = true } } }
    if (preview) cv.previewFile()?.let { f ->
        WebPreview(f, onToBox = { t -> if (t.isNotEmpty()) input = t + input; preview = false; previewFromGallery = false }) {
            preview = false
            if (previewFromGallery) { previewFromGallery = false; toGallery() }
        }
    }
    if (github) GitHubDialog(cv, current, wrap) { github = false }
}

/** A message: text with Markdown, code blocks in monospace with a Copy button, and what was done with the files. */
@Composable
private fun CodeBubble(m: CodeMsg, live: Boolean, wrap: Boolean = false, onChanges: ((String, String) -> Unit)? = null, onAnswerNow: (() -> Unit)? = null) {
    val mine = m.role == "user"
    val toClipboard = copier()
    // The bubble, and inside it the padded content; between the two, at the bubble's bottom edge, the stripe (5.8.159).
    Column(
        Modifier.fillMaxWidth()
            .clip(Corner.card)
            .background(if (mine) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
    ) {
    Column(Modifier.fillMaxWidth().padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        // The thinking, folded as in Chat: open it to follow along (a loop shows at once).
        val writing by androidx.compose.runtime.produceState(false, m.text.length, live) {
            if (live && m.text.isNotEmpty()) { value = true; kotlinx.coroutines.delay(1500); value = false } else value = false
        }
        if (m.reasoning.isNotBlank()) {
            var open by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.FlowRow {
                TextButton(onClick = { open = !open }, modifier = Modifier.hint("Show or hide what the model thought before answering")) {
                    SignText("💭 " + if (open) "Hide thinking" else if (live && m.text.isEmpty()) "Thinking… (show)" else "Show thinking")
                }
                // ⏩ Answer now beside the thinking it cuts short, with its word (5.8.22; it was by Stop).
                // 5.8.158: in every step, not only before the first word (see ChatBubble); away while text arrives.
                if (live && !writing && onAnswerNow != null) TextButton(onClick = onAnswerNow) { BtnLabel("Answer now", symbol = "⏩", note = "End the thinking: the model goes on from what it has thought. While it writes a file, that step is dropped and the model says what is done") }
            }
            if (open) SelectionContainer {
                Text(m.reasoning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for ((i, step) in m.steps.withIndex()) {
            // 👁 Changes (5.8.160): what this step did to the file, beside the step that says it did.
            val edit = m.edits.getOrNull(i).orEmpty()
            if (edit.isEmpty() || onChanges == null) Text(step, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = { onChanges(edit, step) }) { BtnLabel("Changes", symbol = "👁", note = "Show what this step changed in the file: lines gone in red, new lines in green, with their numbers") }
            }
        }
        if (m.text.isEmpty() && m.reasoning.isEmpty() && live) Text("…")
        // Fenced code blocks shown apart, each with its own Copy.
        val parts = remember(m.text) { m.text.split(Regex("(?m)^```")).mapIndexed { i, t -> (i % 2 == 1) to t } }
        for ((isCode, t) in parts) {
            if (isCode) {
                val code = t.substringAfter('\n', "").trimEnd()
                val lang = t.substringBefore('\n').trim()
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, Corner.item).padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lang.ifBlank { "code" }, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { toClipboard(code) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy this code") }
                    }
                    SelectionContainer {
                        // ⤶ Wrap (5.8.160): in the next line, or whole and scrolling sideways.
                        Text(codeColoured(code, CodeColours.langOf(lang)), style = MaterialTheme.typography.fixed, softWrap = wrap, modifier = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                    }
                }
            } else if (t.isNotBlank()) {
                SelectionContainer { if (mine) Text(t.trim()) else MarkdownText(t.trim()) }
            }
        }
        // As in Chat (5.9.2): when, and for an answer how many tokens and how fast.
        if (!live) MsgFacts.line(m.at, !mine, m.tokens, m.secs)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    // The work under way: a thin moving stripe along the bubble's bottom edge, as in Chat.
    if (live && !mine) LiveStripe()
    }
}
