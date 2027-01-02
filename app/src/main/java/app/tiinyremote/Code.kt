package app.tiinyremote

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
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
                    if (i in hits) Modifier.border(if (hits.getOrNull(hitAt) == i) 3.dp else 1.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(12.dp)) else Modifier,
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
        if (model != null && !model.makesThings && mode == "build") Text(
            "${model.name} isn't marked for tool use, so it can't change the files itself: it writes them out for you to copy (Files).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        if (input.isNotBlank() && current == null) Text(
            "To send, start a project first: ＋ New project (or pick one under 📁).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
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
                modifier = Modifier.weight(1f).heightIn(max = 160.dp).onPreviewKeyEvent { k ->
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
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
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
            confirmButton = { TextButton(onClick = { if (cv.newProject(name)) newProject = false }) { BtnLabel("Make it", symbol = SIGN_ADD, note = "Make the project with this name") } },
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
    val clipboard = LocalClipboardManager.current
    // The bubble, and inside it the padded content; between the two, at the bubble's bottom edge, the stripe (5.8.159).
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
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
                if (live && !writing && onAnswerNow != null) TextButton(onClick = onAnswerNow) { BtnLabel("Answer now", symbol = "⏩", note = "End the thinking: the model goes on from what it has thought") }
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
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp)).padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(lang.ifBlank { "code" }, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy this code") }
                    }
                    SelectionContainer {
                        // ⤶ Wrap (5.8.160): in the next line, or whole and scrolling sideways.
                        Text(codeColoured(code, CodeColours.langOf(lang)), fontFamily = FontFamily.Monospace, fontSize = 12.sp, softWrap = wrap, modifier = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))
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

/** A file to read or edit yourself ("" = a new one, named here). */
@Composable
private fun FileEditor(cv: CodeViewModel, path: String, onClose: () -> Unit) {
    val original = remember(path) { if (path.isEmpty()) "" else cv.read(path) }
    var name by remember(path) { mutableStateOf(path) }
    var text by remember(path) { mutableStateOf(original ?: "") }
    val clipboard = LocalClipboardManager.current
    // A file that looks secret (.env, a key, a token or password in it): no screenshots while it's open (5.8.22).
    val secret = remember(name, text) { SecretFiles.looksSecret(name, text) }
    SecureWhile(secret)
    // Unsaved edits aren't dropped by a tap beside the window, ✕ or Back (5.8.31): asked first.
    var askLeave by remember { mutableStateOf(false) }
    val leave = { if (text != (original ?: "")) askLeave = true else onClose() }
    if (askLeave) ScaledAlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Close without saving?") },
        text = { Text("What you changed in this file isn't saved yet.") },
        confirmButton = { DangerButton("Discard changes", onClick = { askLeave = false; onClose() }, note = "Close the file; your changes are lost") },
        dismissButton = { TextButton(onClick = { askLeave = false }) { BtnLabel("Keep editing", symbol = "✕", note = "Back to the file, nothing is lost") } },
    )
    ScaledAlertDialog(
        onDismissRequest = leave,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
        modifier = Modifier.fillMaxWidth(0.96f),
        title = { ClosableTitle(leave) { Text(if (path.isEmpty()) "New file" else path, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (path.isEmpty()) OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Path, e.g. index.html or src/app.py") })
                if (original == null && path.isNotEmpty()) {
                    Text("This isn't a text file, so it can't be shown here.")
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 420.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        },
        confirmButton = {
            // A–Z (5.8.111): Copy, Delete, Save.
            if (path.isNotEmpty() && original != null) TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy the file's text") }
            if (path.isNotEmpty()) DangerButton("Delete", onClick = { cv.delete(path); onClose() }, twice = true, note = "Delete this file from the project; tap twice")
            if (original != null || path.isEmpty()) TextButton(
                onClick = { if (cv.write(name, text, isNew = path.isEmpty())) onClose() },
                enabled = name.isNotBlank() && (path.isEmpty() || text != original), modifier = Modifier.whyOff(off(name.isBlank() to "Give the file a name.", (path.isNotEmpty() && text == original) to "Nothing changed yet.")),
            ) { BtnLabel("Save", symbol = "✓", note = "Write the file into the project") }
        },
    )
}

/**
 * A web page of the project, shown as it would be in a browser (its CSS, JavaScript and pictures from the project
 * folder; the internet too, for libraries it loads from a CDN).
 */
@Composable
private fun WebPreview(file: java.io.File, onToBox: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    // What the page's JavaScript wrote (5.8.68): kept while the preview is open, shown under the page on 📟 Console.
    val console = remember { androidx.compose.runtime.mutableStateListOf<ConsoleLine>() }
    var consoleDropped by remember { mutableStateOf(0) }
    var consoleOpen by remember { mutableStateOf(false) }
    val ownHost = remember(file) { PreviewOrigin.host(file.parentFile!!.canonicalFile) }
    // A page's <input type="file">: the phone's picker (the page's accept types), its choice handed back to the page.
    var chooser by remember { mutableStateOf<android.webkit.ValueCallback<Array<android.net.Uri>>?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        // Several files (<input multiple>) come as a list; one as the plain result.
        val many = r.data?.clipData?.takeIf { r.resultCode == android.app.Activity.RESULT_OK }?.let { cd -> Array(cd.itemCount) { cd.getItemAt(it).uri } }
        chooser?.onReceiveValue(many ?: android.webkit.WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        chooser = null
    }
    // Closed with the picker open: the page is told nothing was picked (else its file field stays stuck).
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { chooser?.onReceiveValue(null); chooser = null } }
    // A plain full-screen window: an alert dialog measures its content in a way a web view can't answer, and showed nothing.
    FullScreenDialog(onClose) {
            Column(Modifier.fillMaxSize()) {
                // The title on a line of its own (5.8.71): beside the buttons, with their words shown on a narrow
                // phone, it was squeezed to three letters a line.
                Text("Preview: ${file.name}", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    val consoleErrors = ConsoleMath.errors(console)
                    TextButton(onClick = { consoleOpen = !consoleOpen }) {
                        BtnLabel("Console", symbol = SIGN_CONSOLE, note = "What the page's JavaScript wrote: console.log, warnings, errors and uncaught exceptions with file and line. The red number counts the errors. Tap again to hide it")
                        if (consoleErrors > 0) Text(" $consoleErrors", color = MaterialTheme.colorScheme.error, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    }
                    // Everything a browser offers (the camera, the microphone…): the page in Chrome, served only to this phone.
                    TextButton(onClick = {
                        try {
                            val url = PreviewServer.urlFor(ctx, file.parentFile!!, file)
                            val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                            // Chrome when it's there (asked directly: the app may not see other apps), else the default browser.
                            try { ctx.startActivity(android.content.Intent(view).setPackage("com.android.chrome")) }
                            catch (e: android.content.ActivityNotFoundException) { ctx.startActivity(view) }
                        } catch (e: Exception) {
                            otherAppFailed(e)
                            ApiLog.add("Code: couldn't open the page in the browser: ${e.message}", "Code", isProblem = true)
                        }
                    }) { BtnLabel("Open in Chrome", symbol = "🌐", tag = "Chrome", note = "The page in Chrome, served only to this phone: camera, microphone and the rest work there. It loads from the sites you allowed for previews, as in here") }
                    androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.hint("Close")) { Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close") }
                }
                // Sites the page tried to load from, not allowed yet: allowed here once, then the page loads again.
                val waiting by SiteConsent.waiting.collectAsState()
                var reload by remember { mutableStateOf(0) }
                DisposableEffect(Unit) { SiteConsent.clearWaiting(); onDispose { SiteConsent.clearWaiting() } }
                if (waiting.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text("This page wants to load from or connect to: ${waiting.sorted().joinToString(", ")}. Nothing is loaded from a site, and no live connection opened to it, until you allow it (once per site).",
                        style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { SiteConsent.allow(ctx, "preview", waiting); SiteConsent.clearWaiting(); console.clear(); consoleDropped = 0; reload++ }) { BtnLabel("Allow these", symbol = "✓", note = "Let the preview load from these sites; asked once per site") }
                        TextButton(onClick = { SiteConsent.clearWaiting() }) { BtnLabel("Not now", symbol = "✕", note = "Nothing is loaded from them") }
                    }
                }
                androidx.compose.runtime.key(reload) { AndroidView(
                    factory = { c ->
                        android.webkit.WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            @Suppress("DEPRECATION")
                            settings.allowFileAccess = true
                            settings.allowContentAccess = false
                            // Only this project's own files, or the web (libraries from a CDN): no other file of the phone's.
                            val folder = file.parentFile!!.canonicalPath
                            // This folder's pages come from an address of their own (5.8.44), so what a page saves
                            // in the browser stays with its project: opened as files, all projects shared one store.
                            val root = file.parentFile!!.canonicalFile
                            val own = PreviewOrigin.host(root)
                            // Plain http from an https page: fetched by the app itself below, as before.
                            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            fun inside(path: String?) = java.io.File(path ?: "").canonicalPath.let { it == folder || it.startsWith(folder + java.io.File.separator) }
                            webChromeClient = object : android.webkit.WebChromeClient() {
                                // The page's console (5.8.68): console.log and its kin, and what the browser view
                                // reports itself (an uncaught exception). Called on the main thread; true: taken here.
                                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                    // A live connection the rule refused: its site is asked about, as for a load (5.8.85).
                                    blockedLiveSite(m.message() ?: "")?.let { SiteConsent.asked(it) }
                                    consoleDropped += ConsoleMath.add(console, ConsoleLine(
                                        ConsoleMath.level(m.messageLevel()?.name ?: ""), ConsoleMath.cut(m.message() ?: ""), m.sourceId() ?: "", m.lineNumber()))
                                    return true
                                }
                                override fun onShowFileChooser(
                                    view: android.webkit.WebView, callback: android.webkit.ValueCallback<Array<android.net.Uri>>, params: FileChooserParams,
                                ): Boolean {
                                    chooser?.onReceiveValue(null)
                                    chooser = callback
                                    return try {
                                        pick.launch(params.createIntent())
                                        true
                                    } catch (e: Exception) {
                                        chooser = null
                                        callback.onReceiveValue(null)
                                        false
                                    }
                                }
                            }
                            webViewClient = object : android.webkit.WebViewClient() {
                                // Everything the page loads (images, scripts, frames), not only where it navigates: a file
                                // of the phone's outside this project is refused, so a page can't show the app's own data.
                                override fun shouldInterceptRequest(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                                    val u = request.url
                                    // The project's own address: answered from its folder, nothing from the network.
                                    if (u.host.equals(own, true)) {
                                        fun no(code: Int, why: String) = android.webkit.WebResourceResponse("text/plain", "utf-8", code, why, emptyMap(), "".byteInputStream())
                                        if (!request.method.equals("GET", true)) return no(403, "Only GET in the preview")
                                        val pf = PreviewOrigin.fileFor(root, u.encodedPath) ?: return no(403, "Not this project's")
                                        if (!pf.isFile) return no(404, "Not found")
                                        val ext = pf.extension.lowercase()
                                        val mime = if (ext in setOf("html", "htm")) "text/html" else android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                                            ?: when (ext) { "js", "mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; "wasm" -> "application/wasm"; else -> "application/octet-stream" }
                                        val text = mime.startsWith("text/") || mime in setOf("application/json", "image/svg+xml", "application/javascript")
                                        // The rule the page can't lift, as for the files before (sealed files are opened here).
                                        return runCatching {
                                            android.webkit.WebResourceResponse(mime, if (text) "utf-8" else null, 200, "OK", mapOf("Content-Security-Policy" to previewCsp(SiteConsent.all(c, "preview"))), CodeSeal.read(pf).inputStream())
                                        }.getOrElse { no(404, "Not found") }
                                    }
                                    // The web, yes (libraries from a CDN), but not the home network: a page from GitHub,
                                    // or one a model wrote, mustn't send anything to the Tiiny or the NAS. The app fetches
                                    // it itself, from the address it checked (a second DNS answer pointing home can't
                                    // redirect it); only GETs: a page posting to the web isn't previewed.
                                    if (u.scheme.equals("http", true) || u.scheme.equals("https", true)) {
                                        if (!request.method.equals("GET", true)) {
                                            return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Only GET in the preview", emptyMap(), "".byteInputStream())
                                        }
                                        // Asked once per site (5.8.21): nothing loads from a site you haven't allowed.
                                        val site = SiteConsent.host(u.toString())
                                        if (!SiteConsent.allowed(c, "preview", site)) {
                                            SiteConsent.asked(site)
                                            return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Not allowed yet", emptyMap(), "".byteInputStream())
                                        }
                                        return try {
                                            val (code, type, bytes) = WebSearch.previewGet(u.toString())
                                            val mime = type.substringBefore(';').trim().ifBlank { "application/octet-stream" }
                                            val charset = Regex("(?i)charset=([\\w-]+)").find(type)?.groupValues?.get(1)
                                            android.webkit.WebResourceResponse(mime, charset, if (code in 100..599) code else 502, if (code in 200..299) "OK" else "Error",
                                                mapOf("Access-Control-Allow-Origin" to "*"), bytes.inputStream())
                                        } catch (e: Exception) {
                                            android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Not from the web", emptyMap(), "".byteInputStream())
                                        }
                                    }
                                    // Not the app's own folders either (.tiiny: the chat, GitHub's record, undo copies), as PreviewServer.
                                    val outside = u.scheme.equals("file", true) && (!inside(u.path) || (u.path ?: "").split('/').any { it.startsWith(".") } || SecretFiles.secretName(u.path ?: "")) ||
                                        u.scheme.equals("content", true)
                                    if (outside) return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Not this project's", emptyMap(), "".byteInputStream())
                                    // The project's own pages carry a rule the page can't lift: live connections
                                    // (WebSockets) only encrypted and only to sites you allowed, frames only from the
                                    // project. A WebSocket doesn't pass through here, so an unencrypted one could have
                                    // reached the Tiiny; it only speaks unencrypted, so it's out of reach now.
                                    val f = java.io.File(u.path ?: "")
                                    if (u.scheme.equals("file", true) && f.extension.lowercase() in setOf("html", "htm") && f.isFile) {
                                        return android.webkit.WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Content-Security-Policy" to previewCsp(SiteConsent.all(c, "preview"))),
                                            runCatching { CodeSeal.read(f) }.getOrDefault(ByteArray(0)).inputStream())
                                    }
                                    // The project's other files (scripts, styles, images): opened here, as they may be
                                    // sealed (app lock on, 5.8.21).
                                    if (u.scheme.equals("file", true) && f.isFile) {
                                        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
                                            ?: when (f.extension.lowercase()) { "js", "mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; else -> "application/octet-stream" }
                                        // With the same rule as the pages (5.8.28): an .svg or .xhtml opened as a page runs script too.
                                        return runCatching { android.webkit.WebResourceResponse(mime, null, 200, "OK", mapOf("Content-Security-Policy" to previewCsp(SiteConsent.all(c, "preview"))), CodeSeal.read(f).inputStream()) }.getOrNull()
                                    }
                                    return null
                                }
                                override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                                    val u = request.url
                                    return when (u.scheme?.lowercase()) {
                                        // A link to the web opens in the phone's browser: a page from elsewhere doesn't
                                        // carry the rule above, and could reach the home network from in here.
                                        // Only a link you tapped, and never to the home network: a script on the page
                                        // can't make your browser (with its sign-ins) call your router.
                                        "http", "https" -> {
                                            // The project's own pages stay in here.
                                            if (u.host.equals(own, true)) return false
                                            if (request.hasGesture()) Thread {
                                                val ok = runCatching { WebSearch.checkPublic(java.net.URL(u.toString())) }.isSuccess
                                                if (ok) view.post { runCatching { view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u)) } }
                                            }.start()
                                            true
                                        }
                                        "about" -> false
                                        "file" -> !inside(u.path)
                                        else -> true
                                    }
                                }
                            }
                            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                            // Loaded once the view has its size: loaded at once, a page sized to the screen's height
                            // (100vh) saw almost none and was cut off at the top.
                            var loaded = false
                            addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
                                if (!loaded && bottom - top > 0) {
                                    loaded = true
                                    (v as android.webkit.WebView).loadUrl(PreviewOrigin.url(root, file))
                                }
                            }
                        }
                    },
                    // With the console open under it, the console keeps clear of the navigation bar instead.
                    modifier = Modifier.fillMaxWidth().weight(1f).then(if (consoleOpen) Modifier else Modifier.navigationBarsPadding()),
                    // Closed: the page stops (its timers, sounds and fetches), and the view is let go.
                    onRelease = { it.stopLoading(); it.destroy() },
                ) }
                if (consoleOpen) PreviewConsole(console, consoleDropped, ownHost, file.name, onToBox)
            }
    }
}

/**
 * The preview's rule for a project's pages: fetches to the project and the web (http, https; asked per site and
 * refused for the home network where the page loads); live connections (WebSockets) only encrypted (wss) and only to
 * [sites] you allowed for previews; frames and workers only from the project. Scripts, styles and pictures from a CDN
 * still load. 5.8.85: until then a wss connection could go to any site unasked, as it doesn't pass the app's check.
 */
internal fun previewCsp(sites: Collection<String>): String {
    val live = sites.map { it.lowercase() }.filter { Regex("[a-z0-9]([a-z0-9.-]*[a-z0-9])?").matches(it) }.sorted().joinToString("") { " wss://$it:* wss://www.$it:*" } // any port, as a load from the site
    return "connect-src 'self' file: data: blob: http: https:$live; frame-src 'self' file: blob:; worker-src 'self' file: blob:"
}

/**
 * The site of a live connection the preview's rule refused, from the browser's own console line ("Refused to connect
 * to 'wss://host/…' because it violates … Content Security Policy …"); null for any other line. It is then asked
 * about like a site the page wants to load from.
 */
internal fun blockedLiveSite(consoleLine: String): String? {
    if (!consoleLine.contains("Content Security Policy", ignoreCase = true)) return null
    // Only the address the browser names as refused, the first in quotes: the line also quotes the rule, which lists
    // the sites already allowed (a refused plain ws:// then asked about one of those, again after each Allow).
    val url = Regex("'([^']+)'").find(consoleLine)?.groupValues?.get(1)?.takeIf { it.startsWith("wss://", ignoreCase = true) } ?: return null
    return SiteConsent.host("https://" + url.substring(6)).ifBlank { null }
}

/** ⤶ Wrap as kept: on unless switched off ("off"; before 5.8.162 off was kept as "", as never chosen is). */
internal fun wrapOn(kept: String) = kept != "off"

/**
 * [code] with its parts coloured by what they are (5.8.160, [CodeColours]): the language's own words, quoted texts,
 * comments and numbers, in colours for a dark or a light page. One colour, as before, for a language not known.
 */
@Composable
internal fun codeColoured(code: String, lang: String): AnnotatedString {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return remember(code, lang, dark) {
        val spans = CodeColours.spans(code, lang)
        if (spans.isEmpty()) AnnotatedString(code) else androidx.compose.ui.text.buildAnnotatedString {
            append(code)
            for (s in spans) addStyle(androidx.compose.ui.text.SpanStyle(color = codeColour(s.kind, dark)), s.start, s.end)
        }
    }
}

/** The colour of a part of code: purple for the language's words, green for texts, grey for comments, orange for numbers. */
internal fun codeColour(kind: CodeColours.Kind, dark: Boolean): androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(
    when (kind) {
        CodeColours.Kind.KEYWORD -> if (dark) 0xFFC792EA else 0xFF7B1FA2
        CodeColours.Kind.STRING -> if (dark) 0xFFC3E88D else 0xFF2E7D32
        CodeColours.Kind.COMMENT -> if (dark) 0xFF8B949E else 0xFF6B7280
        CodeColours.Kind.NUMBER -> if (dark) 0xFFF78C6C else 0xFFC2410C
    },
)

/**
 * A change line by line (5.8.160): each line's number first ("-12" gone, "+12" new, "12" unchanged), lines gone on
 * red, new ones on green, "⋯" where unchanged lines are folded away. [lang] (a word of [CodeColours.langOf]): the
 * language whose colours the lines get; "" for none. [wrap] (the ⤶ chip): long lines go on under
 * themselves, beside the numbers; off, the whole scrolls sideways.
 */
@Composable
internal fun DiffLines(lines: List<EditDiff.Line>, wrap: Boolean, lang: String = "", modifier: Modifier = Modifier) {
    val width = remember(lines) { (lines.maxOfOrNull { EditDiff.label(it).length } ?: 1) }
    val red = MaterialTheme.colorScheme.error
    val green = StatusColours.now.good
    androidx.compose.foundation.lazy.LazyColumn(modifier.heightIn(max = 420.dp).then(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))) {
        items(lines.size) { i ->
            val l = lines[i]
            val tint = when (l.kind) { '-' -> red; '+' -> green; else -> null }
            Row((if (wrap) Modifier.fillMaxWidth() else Modifier).background(tint?.copy(alpha = 0.14f) ?: androidx.compose.ui.graphics.Color.Transparent)) {
                Text(
                    EditDiff.label(l).padStart(width) + " ", softWrap = false,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    // Coloured by what its parts are, each line by itself ([codeColoured]).
                    if (l.kind == '…') AnnotatedString("") else codeColoured(l.text, lang), softWrap = wrap, modifier = if (wrap) Modifier.weight(1f) else Modifier,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    color = if (l.kind == ' ') MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** GitHub: the token, this project's repository (or a new one), Push, and copying a repository into a new project. */
@Composable
private fun GitHubDialog(cv: CodeViewModel, project: String?, wrap: Boolean, onClose: () -> Unit) {
    val busy by cv.busy.collectAsState()
    val t = remember(project) { cv.gitTarget() }
    var token by remember { mutableStateOf(cv.githubToken()) }
    var owner by remember(project) { mutableStateOf(t?.owner ?: "") }
    var repo by remember(project) { mutableStateOf(t?.repo ?: project ?: "") }
    var branch by remember(project) { mutableStateOf(t?.branch ?: "main") }
    var message by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    // A pull request opens in the browser.
    val toOpen by cv.openUrl.collectAsState()
    LaunchedEffect(toOpen) { toOpen?.let { u -> runCatching { uri.openUri(u) }; cv.urlOpened() } }
    // After "New private repository" (or a copy), the fields show where the project now goes.
    LaunchedEffect(busy) {
        if (busy == null) cv.gitTarget()?.let { g -> owner = g.owner; repo = g.repo; branch = g.branch }
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f),
        title = { ClosableTitle(onClose) { Text("GitHub") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // As the API key in Settings (5.8.22): 👁 Show (the phone's unlock first with the app lock on), and no
                // screenshots while it's shown.
                SecretField(token, { token = it }, "Token")
                Explain("A fine-grained token with \"Contents: read and write\" (and \"Administration: write\" to make new repositories), " +
                        "only for the repositories you choose. Kept encrypted on this phone. Public repositories can be copied without one.")
                TextButton(onClick = { runCatching { uri.openUri("https://github.com/settings/personal-access-tokens/new") }.onFailure { otherAppFailed(it) } }) { BtnLabel("Make a token", symbol = SIGN_WEB, note = "Opens GitHub's page for a new fine-grained token") }
                if (token != cv.githubToken()) TextButton(onClick = { cv.setGithubToken(token) }) { BtnLabel("Save the token", symbol = "✓", note = "Keep it encrypted on this phone") }
                HorizontalDivider()
                if (project != null) {
                    Text("This project: $project", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        OutlinedTextField(value = owner, onValueChange = { owner = it }, singleLine = true, label = { Text("Owner") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repo, onValueChange = { repo = it }, singleLine = true, label = { Text("Repository") }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = branch, onValueChange = { branch = it }, singleLine = true, label = { Text("Branch") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = message, onValueChange = { message = it }, singleLine = true, label = { Text("What changed (commit message)") }, modifier = Modifier.fillMaxWidth())
                    // Push greyed out: why, in words.
                    val pushOff = when {
                        token.isBlank() -> "Push needs the GitHub token (the field at the top)."
                        owner.isBlank() || repo.isBlank() -> "Push needs the owner and the repository."
                        busy != null -> "Push waits until Code has finished: $busy"
                        else -> null
                    }
                    pushOff?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    // A to Z, wrapping on narrow screens (5.8.22): ＋ New private repository, ⇓ Pull, ⤴ Push.
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        OutlinedButton(onClick = { cv.setGithubToken(token); cv.createRepo() }, enabled = busy == null && token.isNotBlank(), modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, token.isBlank() to "Needs the GitHub token (the field at the top)."))) { BtnLabel("New private repository", symbol = SIGN_ADD, note = "Make a private repository on GitHub with this project's name") }
                        // ⇓ Pull (5.8.22): what changed on GitHub since the last import, push or pull.
                        OutlinedButton(
                            onClick = { if (token.isNotBlank()) cv.setGithubToken(token); if (cv.setGitTarget(owner, repo, branch)) cv.pull() },
                            enabled = busy == null && owner.isNotBlank() && repo.isNotBlank(),
                            modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, (owner.isBlank() || repo.isBlank()) to "Needs the owner and the repository.")),
                        ) { BtnLabel("Pull", symbol = "⇓", note = "Bring in what changed on GitHub; the project is copied aside first") }
                        Button(
                            onClick = { cv.setGithubToken(token); if (cv.setGitTarget(owner, repo, branch)) cv.push(message) },
                            enabled = busy == null && owner.isNotBlank() && repo.isNotBlank() && token.isNotBlank(), modifier = Modifier.whyOff(pushOff),
                        ) { BtnLabel("Push", symbol = "⤴", note = "Send the project's files to GitHub in one commit") }
                    }
                    // ⇓ Pull's conflicts: changed here and on GitHub. Per file: 👁 Compare, Keep mine, Take GitHub's; with
                    // several, mark some (or All) and decide them together (5.8.25).
                    val clashes by cv.conflicts.collectAsState()
                    var marked by remember { mutableStateOf(setOf<String>()) }
                    val chosen = clashes.filter { it.path in marked }
                    if (clashes.size > 1) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.Center) {
                        Text(if (chosen.isEmpty()) "${clashes.size} files in conflict" else "${chosen.size} of ${clashes.size} marked", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { marked = if (chosen.size == clashes.size) emptySet() else clashes.map { it.path }.toSet() }) {
                            BtnLabel(if (chosen.size == clashes.size) "None" else "All", symbol = "☑", note = "Mark every file in conflict, or none")
                        }
                        val none = off((busy != null) to WhyOff.WORKING, chosen.isEmpty() to "Mark files first (the boxes), or All.")
                        TextButton(onClick = { cv.resolve(chosen, theirs = false); marked = emptySet() }, enabled = none == null, modifier = Modifier.whyOff(none)) {
                            BtnLabel("Keep mine", symbol = "✓", note = "For the marked files: this project's versions stay; the next push sends them")
                        }
                        TextButton(onClick = { cv.resolve(chosen, theirs = true); marked = emptySet() }, enabled = none == null, modifier = Modifier.whyOff(none)) {
                            BtnLabel("Take GitHub's", symbol = "⇓", note = "For the marked files: GitHub's versions replace this project's (↶ Undo a round brings them back)")
                        }
                    }
                    for (c in clashes) Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (clashes.size > 1) androidx.compose.material3.Checkbox(checked = c.path in marked, onCheckedChange = { marked = if (it) marked + c.path else marked - c.path })
                            Text("⚠ ${c.path}: changed here and on GitHub" + when {
                                c.theirsGone -> " (deleted there)"
                                c.mineGone -> " (deleted here)"
                                else -> ""
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        }
                        // A to Z: Compare, Keep mine, Take GitHub's.
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                            TextButton(onClick = { cv.compare(c) }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) {
                                BtnLabel("Compare", symbol = "👁", note = "Both versions line by line, before you choose")
                            }
                            TextButton(onClick = { cv.resolve(listOf(c), theirs = false) }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) {
                                BtnLabel("Keep mine", symbol = "✓", note = "This project's version stays; the next push sends it")
                            }
                            TextButton(onClick = { cv.resolve(listOf(c), theirs = true) }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) {
                                BtnLabel("Take GitHub's", symbol = "⇓", note = "GitHub's version replaces this project's")
                            }
                        }
                    }
                    val compared by cv.compared.collectAsState()
                    compared?.let { cmp ->
                        ScaledAlertDialog(
                            scrollText = false,
                            onDismissRequest = { cv.compareSeen() },
                            title = { ClosableTitle({ cv.compareSeen() }) { Text("👁 ${cmp.path}") } },
                            text = {
                                Column {
                                    Text(cmp.note + " Red −: only here. Green +: only on GitHub. Line numbers: a − line's is yours, every other GitHub's.", style = MaterialTheme.typography.bodySmall)
                                    // Only what differs, with two lines around it; long files stay readable. With line
                                    // numbers and the look of 👁 Changes since 5.8.160 ([DiffLines]).
                                    DiffLines(remember(cmp) { EditDiff.fold(cmp.lines) }, wrap, CodeColours.langOf(cmp.path))
                                }
                            },
                            confirmButton = {},
                        )
                    }
                    // A branch other than the main one: its changes can be asked into the main branch.
                    val target = remember(project, busy) { cv.gitTarget() } // read again after a push
                    if (target != null && branch.isNotBlank() && branch.trim() == target.branch && target.default != null && branch.trim() != target.default)
                        OutlinedButton(onClick = { cv.setGithubToken(token); cv.pullRequest(message) }, enabled = busy == null && token.isNotBlank(), modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, token.isBlank() to "Needs the GitHub token (the field at the top)."))) {
                            BtnLabel("Pull request into ${target.default}", symbol = "⇥", tag = target.default, note = "Opens github.com to see this branch's changes and merge them")
                        }
                    // How Pull and Push work: in "?" (5.8.24: a long paragraph here).
                    HorizontalDivider()
                }
                Text("Copy a repository into a new project", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(value = from, onValueChange = { from = it }, singleLine = true, label = { Text("owner/repository or its link") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { if (token.isNotBlank()) cv.setGithubToken(token); cv.importRepo(from, "") }, enabled = busy == null && from.isNotBlank(), modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, from.isBlank() to "Enter owner/repository or its link first."))) { BtnLabel("Copy it here", symbol = "⇓", note = "Copy the repository's text files into a new project") }
                Explain("Text files up to 300 KB (at most 400); images and other binary files are left out.")
                busy?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        },
        confirmButton = {},
    )
}
