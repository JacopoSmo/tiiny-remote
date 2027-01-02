package app.tiinyremote

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.LaunchedEffect

/** One of Create's five kinds, with its choices (tool ids), in Tiiny Studio's order. */
data class Category(val id: String, val label: String, val icon: String, val tools: List<String>)

/** The Gallery's filter value for the Code projects (5.8.122): not a kind of result, so not one of the [CATEGORIES]. */
internal const val GALLERY_CODE = "code-projects"

/** The Code projects as the Gallery lists them. */
object GalleryCode {
    const val BUSY = "Code is writing an answer in another project: wait until it is finished, or stop it there."

    /** Those whose name holds the search words, the one changed last first. */
    fun shown(cards: List<CodeViewModel.ProjectCard>, query: String): List<CodeViewModel.ProjectCard> =
        cards.filter { Find.matches(it.name, query) }.sortedByDescending { it.changed }

    fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    /** The line under a project's name. */
    fun line(p: CodeViewModel.ProjectCard, changed: String): String =
        if (p.files == 0) "No files yet" else "${count(p.files, "file")} · ${size(p.bytes)} · changed $changed" + if (p.page) " · has a web page" else ""
}

internal val CATEGORIES = listOf(
    Category("3d", "3D", "🧊", listOf("mesh")),
    Category("audio", "Audio", "🎧", listOf("transcribe", "loop", "song", "speech")),
    Category("image", "Image", "🖼", listOf("image", "describe", "edit", "ocr", "vectorise")),
    Category("text", "Text", "📝", listOf("classify", "embed", "rerank")),
    Category("video", "Video", "🎬", listOf("video")),
)

/** The choices' names and pictograms (the same as Models → Types). */
internal val CHOICES = mapOf(
    "image" to ("✦" to "Create"), "describe" to ("👁" to "Describe"), "edit" to ("✎" to "Edit"), "ocr" to (SIGN_OCR to "OCR"),
    "speech" to ("🗣" to "Voice"), "loop" to ("➰" to "Loop"), "song" to ("🎵" to "Song"), "transcribe" to ("👂" to "ASR"),
    "classify" to ("🏷" to "Classification"), "embed" to ("🔗" to "Embedding"), "rerank" to ("🥇" to "Reranking"),
    "mesh" to ("🧊" to "3D model"), "video" to ("🎬" to "Video"), "vectorise" to ("✒" to "Vectorise"),
    // Not a Create choice: a chat answered on the NAS, as the Gallery files it (5.8.84).
    ANSWER to (SIGN_CHAT to "Answer"),
    // Nor this (5.9.2): a file imported or shared into the Gallery, kept as its text.
    DOCUMENT to ("📄" to "File"),
)

/** A chat answer made on the NAS: filed in the Gallery under Text, with its own chip (5.8.84; under Image → Describe before). */
internal const val ANSWER = "answer"

/** A file's text in the Gallery (5.9.2): imported there, or shared with the app; filed under Text with its own chip. */
internal const val DOCUMENT = "document"

internal fun categoryOf(tool: String) = CATEGORIES.firstOrNull { tool in it.tools } ?: if (tool == ANSWER || tool == DOCUMENT) CATEGORIES[3] else CATEGORIES[2]

/** The Gallery's chips under a kind: its Create choices, and under Text also Answer and File once there is one (A to Z). */
internal fun galleryTools(c: Category, hasAnswers: Boolean, hasFiles: Boolean = false): List<String> =
    if (c.id != "text") c.tools else c.tools + listOfNotNull(ANSWER.takeIf { hasAnswers }, DOCUMENT.takeIf { hasFiles })

/** A label as words, pictogram or both (Settings → Labels); without a pictogram, always the word. */
@Composable
internal fun choiceLabel(icon: String, word: String): String {
    if (icon.isEmpty()) return word
    return when (LocalUi.current.labels) {
        "words" -> word
        "icons" -> icon
        else -> "$icon $word"
    }
}

/** Which Create choice made a result: its place in the Gallery, and where "Create more" goes. */
internal fun toolOf(e: ResultEntry): String = when (e.kind) {
    "image" -> if (e.title.startsWith("Edited")) "edit" else if (e.title == VECTORISED) "vectorise" else "image"
    "description" -> "describe"
    "answer" -> ANSWER
    "document" -> DOCUMENT
    "ocr" -> "ocr"
    "speech" -> "speech"
    "loop" -> "loop"
    "song" -> "song"
    "transcript" -> "transcribe"
    "classification" -> "classify"
    "embedding" -> "embed"
    "rerank" -> "rerank"
    "mesh" -> "mesh"
    "video" -> "video"
    else -> "image"
}

/** The five kinds on top, the open kind's choices below them, and a link to what was made with it. */
@Composable
internal fun CreateHeader(current: String, setTool: (String) -> Unit, openGallery: (String) -> Unit) {
    val cat = categoryOf(current)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        // Colours by type elsewhere (Start settings): each kind in its shade of Create's colour.
        val look by StartLook.look.collectAsState()
        for (c in CATEGORIES) {
            val shade = if (look.colourElse) StartLook.colour("Create", c.label) else null
            FilterChip(
                selected = c.id == cat.id,
                // A kind opens on its first choice (Image → Create); Back returns to where you were.
                onClick = { if (c.id != cat.id) setTool(c.tools.first()) }, modifier = Modifier.hint("${c.label}: its tools show in the row below"),
                label = { SignText(choiceLabel(c.icon, c.label), color = shade ?: androidx.compose.ui.graphics.Color.Unspecified) },
                colors = if (shade != null) androidx.compose.material3.FilterChipDefaults.filterChipColors(selectedContainerColor = shade.copy(alpha = 0.22f))
                else androidx.compose.material3.FilterChipDefaults.filterChipColors(),
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (cat.tools.size > 1) Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            for (t in cat.tools) {
                val (icon, word) = CHOICES[t] ?: ("" to t)
                FilterChip(selected = t == current, onClick = { if (t != current) setTool(t) }, label = { SignText(choiceLabel(icon, word)) }, modifier = Modifier.hint(TOOLS.firstOrNull { it.id == t }?.what ?: word))
            }
        } else Spacer(Modifier.weight(1f))
        TextButton(onClick = { openGallery(current) }) { BtnLabel("Gallery", symbol = SIGN_GALLERY, note = "Everything made with this tool", link = true) }
    }
}

// Made per use, so a change of the phone's language is followed (5.8.78: they were English whatever the phone's).
private val dayFmt get() = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", SCREEN)
private val monthFmt get() = DateTimeFormatter.ofPattern("MMMM yyyy", SCREEN)
private val yearFmt get() = DateTimeFormatter.ofPattern("yyyy", SCREEN)

/**
 * Gallery: everything made, by kind (3D, Audio, Image, Text, Video) and choice, searchable, newest or oldest first,
 * grouped by day, month or year. Pictures and video stills show as a grid; the rest as cards. "Create more" goes back
 * to the matching place in Create.
 */
@Composable
fun CreationsScreen(st: StudioViewModel, start: String?, openCode: () -> Unit = {}, openTool: (String) -> Unit) {
    val results by st.results.collectAsState()
    // Code projects (5.8.122): a section of their own, shown by the 💻 Code chip. They live in Code; here they are
    // found, previewed, opened for editing and deleted.
    val cv: CodeViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val projectNames by cv.projects.collectAsState()
    var projectCards by remember { mutableStateOf(emptyList<CodeViewModel.ProjectCard>()) }
    androidx.compose.runtime.LaunchedEffect(projectNames) { projectCards = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cv.projectCards() } }
    var deletingProject by remember { mutableStateOf<CodeViewModel.ProjectCard?>(null) }
    // start: a tool id (from Create's link) or a kind's id; null = everything.
    var cat by rememberSaveable(start) { mutableStateOf(start?.let { s -> if (s == GALLERY_CODE) s else CATEGORIES.firstOrNull { it.id == s }?.id ?: categoryOf(s).id }) }
    var sub by rememberSaveable(start) { mutableStateOf(start?.takeIf { s -> s != GALLERY_CODE && CATEGORIES.none { it.id == s } }) }
    var query by rememberSaveable { mutableStateOf("") }
    var newest by rememberSaveable { mutableStateOf(true) }
    var group by rememberSaveable { mutableStateOf("day") }
    // Kept by id, so the full view and the 3D viewer stay open when the screen is rebuilt (a tablet turned).
    var fullId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var viewingId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val full = fullId?.let { id -> results.firstOrNull { it.id == id } }
    val viewing = viewingId?.let { id -> results.firstOrNull { it.id == id } }
    var viewed by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Long-press marks results; then a tap marks or unmarks, and the bar on top shares or deletes them.
    var selected by remember { mutableStateOf(setOf<String>()) }
    // Folders (5.8.122): null shows every folder, GalleryFolders.NONE what is in none, else that folder.
    val folders by st.folders.collectAsState()
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(folders) { if (folder != null && folder != GalleryFolders.NONE && folder !in folders) folder = null }
    // The folder's name is asked for: a new one (null), or a new name for this one; [moveAfter]: the marked ones go into it.
    var naming by remember { mutableStateOf<Pair<String?, Boolean>?>(null) }
    var moveMenu by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    fun toggle(e: ResultEntry) { selected = if (e.id in selected) selected - e.id else selected + e.id }
    // The Answer chip goes with the last NAS answer: it no longer filters then (it left an empty list behind).
    androidx.compose.runtime.LaunchedEffect(results.size) { if ((sub == ANSWER && results.none { it.kind == "answer" }) || (sub == DOCUMENT && results.none { it.kind == DOCUMENT })) sub = null }
    // In a long text the list holds only the start of (5.9.5), 🔍 looks in its file, off the screen's thread: the search
    // it was done for, and the results it found there.
    val inFiles by androidx.compose.runtime.produceState("" to emptySet<String>(), query, results) {
        if (query.isBlank() || results.none { it.cut }) return@produceState
        kotlinx.coroutines.delay(150) // while typing, not for every letter
        value = query to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            results.filter { it.cut && Find.matchesAny(query, it.title, st.store.whole(it), it.model) }.map { it.id }.toSet()
        }
    }
    val shown = results
        .filter { e ->
            val t = toolOf(e)
            (cat == null || categoryOf(t).id == cat) && (sub == null || t == sub) && GalleryFolders.shows(folder, e.folder) &&
                (query.isBlank() || Find.matchesAny(query, e.title, e.text, e.model) || (inFiles.first == query && e.id in inFiles.second))
        }
        .sortedBy { if (newest) -it.created else it.created }
    val fmt = when (group) {
        "month" -> monthFmt
        "year" -> yearFmt
        "none" -> null
        else -> dayFmt
    }
    val sections = if (fmt == null) listOf("" to shown)
    else shown.groupBy { fmt.format(Instant.ofEpochMilli(it.created).atZone(ZoneId.systemDefault())) }.toList()

    val marked = results.filter { it.id in selected }
    deletingProject?.let { p ->
        ScaledAlertDialog(
            onDismissRequest = { deletingProject = null },
            title = { Text("Delete the project \"${p.name}\"?") },
            text = { Text("Its ${count(p.files, "file")} and its conversation are deleted from the phone for good; there is no Undo. A copy pushed to GitHub stays there.") },
            confirmButton = { TextButton(onClick = { cv.deleteProject(p.name); deletingProject = null }) { BtnLabel("Delete", symbol = "✓", note = "Delete the project from the phone for good") } },
            dismissButton = { TextButton(onClick = { deletingProject = null }) { BtnLabel("Keep", symbol = "✕", note = "Keep the project") } },
        )
    }
    removing?.let { f ->
        val inside = results.count { it.folder == f }
        ScaledAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove the folder \"$f\"?") },
            text = { Text(if (inside == 0) "It is empty." else "Its ${count(inside, "item")} ${if (inside == 1) "stays" else "stay"} in the Gallery, in no folder. Nothing is deleted.") },
            confirmButton = { TextButton(onClick = { st.removeFolder(f); if (folder == f) folder = null; removing = null }) { BtnLabel("Remove", symbol = "✓", note = "Remove the folder; what is in it stays in the Gallery") } },
            dismissButton = { TextButton(onClick = { removing = null }) { BtnLabel("Keep", symbol = "✕", note = "Keep the folder as it is") } },
        )
    }
    naming?.let { (old, moveAfter) ->
        FolderNameDialog(old, folders, onClose = { naming = null }) { typed ->
            val name = if (old == null) st.newFolder(typed) else st.renameFolder(old, typed)
            if (name != null) {
                if (old != null && folder == old) folder = name
                if (moveAfter) { st.moveToFolder(marked, name); selected = emptySet() }
            }
            naming = null
        }
    }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(GalleryImport.MOST),
    ) { uris -> st.importImages(uris) }
    val fileImporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> st.importFiles(uris) }
    // Back leaves marking first.
    androidx.activity.compose.BackHandler(enabled = marked.isNotEmpty()) { selected = emptySet() }
    Column(Modifier.fillMaxSize()) {
    if (marked.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp),
        ) {
        Text("${marked.size} marked", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { selected = shown.map { it.id }.toSet() }) { BtnLabel("All", symbol = "☑", note = "Mark everything shown") }
        // Deleted at once; the Undo bar brings them back.
        TextButton(onClick = { st.deleteMany(marked); selected = emptySet() }) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete, note = "Delete the marked ones (Undo brings them back)") }
        // Move to folder (5.8.122): the folders A to Z, then out of any folder, then a new one.
        Box {
            TextButton(onClick = { moveMenu = true }) { BtnLabel("Move to folder", symbol = "📁", note = "Put the marked ones into a folder of the Gallery, or take them out of theirs") }
            ScaledDropdownMenu(expanded = moveMenu, onDismissRequest = { moveMenu = false }) {
                MenuTop("Move ${marked.size} to") { moveMenu = false }
                for (f in folders) WideMenuItem(text = { Text(f, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = { moveMenu = false; st.moveToFolder(marked, f); selected = emptySet() })
                WideMenuItem(text = { Text("No folder") }, onClick = { moveMenu = false; st.moveToFolder(marked, ""); selected = emptySet() }, enabled = marked.any { it.folder.isNotBlank() })
                WideMenuItem(text = { Text("New folder…") }, onClick = { moveMenu = false; naming = null to true })
            }
        }
        if (marked.any { it.files.isNotEmpty() }) TextButton(onClick = { st.saveManyToPhone(marked) }) { BtnLabel("Save to phone", symbol = "⇓", note = "Save copies of the marked ones where the phone's own apps find them") }
        TextButton(onClick = { st.shareMany(marked) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send the marked ones to another app") }
        TextButton(onClick = { selected = emptySet() }) { BtnLabel("Done", symbol = "✕", note = "Done choosing: nothing stays marked") }
    }
    val resultList = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.weight(1f).fillMaxWidth()) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.page), state = resultList, verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap), modifier = Modifier.padding(top = 8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    FilterChip(selected = cat == null, onClick = { cat = null; sub = null }, label = { Text("All ${results.size}") }, modifier = Modifier.hint("Everything made, of every kind"))
                    for (c in CATEGORIES) {
                        val n = results.count { categoryOf(toolOf(it)).id == c.id }
                        FilterChip(selected = cat == c.id, onClick = { cat = c.id; sub = null }, label = { SignText(choiceLabel(c.icon, c.label) + " $n") }, modifier = Modifier.hint("Only ${c.label}"))
                    }
                    // After the kinds of things made: the Code projects (they aren't counted in "All").
                    FilterChip(selected = cat == GALLERY_CODE, onClick = { cat = GALLERY_CODE; sub = null }, label = { SignText(choiceLabel("💻", "Code") + " ${projectNames.size}") }, modifier = Modifier.hint("Your Code projects: preview, edit in Code, delete"))
                }
                // Your folders (5.8.122), when there is one: All, the folders A to Z with what each holds, then what is in none.
                if (cat != GALLERY_CODE) PickerFolderChips(st, results.map { it.folder }, folder) { folder = it }
                val c = CATEGORIES.firstOrNull { it.id == cat }
                if (c != null && c.tools.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    FilterChip(selected = sub == null, onClick = { sub = null }, label = { Text("All") }, modifier = Modifier.hint("Every tool of this kind"))
                    for (t in galleryTools(c, results.any { it.kind == "answer" }, results.any { it.kind == DOCUMENT })) {
                        val (icon, word) = CHOICES[t] ?: ("" to t)
                        val n = results.count { toolOf(it) == t }
                        FilterChip(selected = sub == t, onClick = { sub = t }, label = { SignText(choiceLabel(icon, word) + " $n") }, modifier = Modifier.hint(if (t == ANSWER) "Only chat answers made on the NAS" else if (t == DOCUMENT) "Only files imported or shared into the Gallery" else (TOOLS.firstOrNull { it.id == t }?.title ?: word) + ": only what this tool made"))
                    }
                }
                OutlinedTextField(
                    query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (cat == GALLERY_CODE) "Search project names" else "Search titles, texts and models") },
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = newest, onClick = { newest = !newest }, label = { Text(if (newest) "Newest first ↓" else "Oldest first ↑") }, modifier = Modifier.hint("Turn the order round"))
                    // Not under 💻 Code (5.8.125): projects are one list, without date headings.
                    if (cat != GALLERY_CODE) for ((k, l) in listOf("day" to "By day", "month" to "By month", "year" to "By year", "none" to "No groups")) {
                        FilterChip( /* value chip */ selected = group == k, onClick = { group = k }, label = { Text(l) })
                    }
                }
                TextWithButtons(text = {
                    Text(
                        (if (cat == GALLERY_CODE) count(GalleryCode.shown(projectCards, query).size, "project") else "${shown.size} shown") + searchNote(query),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }) {
                    ClearSearch(query) { query = "" }
                    // 📥 Import (5.8.121): images from the phone into the Gallery, at hand as references for edits.
                    // Not under 💻 Code (5.8.125): it takes images only, and folders don't hold projects.
                    if (cat != GALLERY_CODE) TextButton(onClick = { importer.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        BtnLabel("Import", symbol = "📥", note = "Add images from the phone to the Gallery, to have them at hand for edits (up to ${GalleryImport.MOST} at once)")
                    }
                    // 📄 Import file (5.9.2): a file's text, to use it in Chat and in the Text tools.
                    if (cat != GALLERY_CODE) TextButton(onClick = { runCatching { fileImporter.launch(Docs.MIMES) }.onFailure { st.note("The phone's file picker didn't open: ${it.message}") } }) {
                        BtnLabel("Import file", symbol = "📄", note = "Add the text of files on the phone to the Gallery (${Docs.KINDS}; up to ${GalleryImport.MOST} at once)")
                    }
                    // 📁 New folder, and for the folder shown its own two: Remove folder, Rename folder (A to Z).
                    if (cat != GALLERY_CODE) TextButton(onClick = { naming = null to false }) { BtnLabel("New folder", symbol = "📁", note = "A folder of your own to sort the Gallery by; mark items and Move to folder puts them in") }
                    folder?.takeIf { it != GalleryFolders.NONE && cat != GALLERY_CODE }?.let { f ->
                        TextButton(onClick = { removing = f }) { BtnLabel("Remove folder", androidx.compose.material.icons.Icons.Filled.Delete, note = "Remove this folder; what is in it stays in the Gallery, in no folder") }
                        TextButton(onClick = { naming = f to false }) { BtnLabel("Rename folder", symbol = SIGN_EDIT, note = "Give this folder another name") }
                    }
                    // Back to Create, at the place that makes this kind of thing.
                    val target = (sub ?: c?.tools?.first()).takeIf { it != ANSWER && it != DOCUMENT } // an answer is made in Chat, a file comes from outside
                    if (target != null) TextButton(onClick = { openTool(target) }, modifier = Modifier.hint("Back to Create, at the tool that makes this kind")) { SignText("$SIGN_LINK " + choiceLabel("✦", "Create more")) }
                }
                if (cat == GALLERY_CODE) {
                    if (projectNames.isEmpty()) Text("No Code project yet: they are made in Code.", style = MaterialTheme.typography.bodyMedium)
                    else if (GalleryCode.shown(projectCards, query).isEmpty() && projectCards.isNotEmpty()) Text("Nothing matches.", style = MaterialTheme.typography.bodyMedium)
                } else if (results.isEmpty()) Text("Nothing made yet: what you create appears here.", style = MaterialTheme.typography.bodyMedium)
                else if (shown.isEmpty()) Text("Nothing matches.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        // The Code projects, newest change first: one card each, with what Code's own menu does for it.
        if (cat == GALLERY_CODE) items(GalleryCode.shown(projectCards, query).let { l -> if (newest) l else l.reversed() }, key = { "code-" + it.name }) { p ->
            androidx.compose.material3.Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Space.card)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(GalleryCode.line(p, dayFmt.format(Instant.ofEpochMilli(p.changed).atZone(ZoneId.systemDefault()))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        // A to Z: Delete, Edit, Preview.
                        TextButton(onClick = { deletingProject = p }) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete, note = "Delete this project and its files from the phone") }
                        TextButton(onClick = { if (cv.openFromGallery(p.name, preview = false)) openCode() else st.note(GalleryCode.BUSY) }) { BtnLabel("Edit", symbol = SIGN_EDIT, note = "Open this project in Code") }
                        if (p.page) TextButton(onClick = { if (cv.openFromGallery(p.name, preview = true)) openCode() else st.note(GalleryCode.BUSY) }) { BtnLabel("Preview", symbol = SIGN_PLAY, note = "Show the project's web page (in Code)") }
                    }
                }
            }
        }
        for ((title, list) in sections) {
            if (title.isNotEmpty()) item(key = "h-$title") {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
            }
            // Images, videos and 3D models as a grid of three; everything else as cards.
            val pics = list.filter { it.kind in TILE_KINDS && it.mainFile != null }
            for (row in pics.chunked(3)) item(key = "g-" + row.joinToString("-") { it.id }) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    for (e in row) androidx.compose.runtime.key(e.id, viewed) {
                        Thumb(e, st, Modifier.weight(1f), e.id in selected, onLongPress = { toggle(e) }) {
                            if (marked.isNotEmpty()) toggle(e) else if (e.kind == "mesh") viewingId = e.id else fullId = e.id
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            items(list.filter { it !in pics }, key = { it.id }) { e ->
                ResultCard(e, st, marked = e.id in selected, selecting = marked.isNotEmpty(), onMark = { toggle(e) }, onFull = { fullId = e.id })
            }
        }
        item {
            Spacer(Modifier.padding(Space.gap))
        }
    }
    JumpButtons(resultList, "result") // ⤒ ⤓ (5.8.67): one result up or down; twice quickly, top or end
    }
    }
    // The full view swipes through the results in the order they're shown here (tiles first in each group).
    full?.let { e ->
        val browse = sections.flatMap { (_, l) -> l.filter { it.kind in TILE_KINDS && it.mainFile != null } + l.filter { !(it.kind in TILE_KINDS && it.mainFile != null) } }
            .filter(::browsable)
        FullView(browse, browse.indexOfFirst { it.id == e.id }.coerceAtLeast(0), st) { fullId = null }
    }
    viewing?.let { e ->
        e.mainFile?.let { MeshViewer(e.title, st.store.file(it), st.store.renderOf(e)) { viewingId = null; viewed++ } }
    }
}

/** Shown as tiles in the Gallery (the rest as cards). */
private val TILE_KINDS = setOf("image", "mesh", "video")

/**
 * A video's first frame, for its tile. 5.8.84: kept beside the video ([kept]) once there is one, and where the
 * phone's reader gives none for a format (the log then says so, once per video), the frame is taken the first time
 * the video plays in the app (ResultVideo). Before, such a video's tile stayed without a picture for good.
 */
@Composable
private fun rememberVideoFrame(file: java.io.File, kept: java.io.File): android.graphics.Bitmap? =
    androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, file.path, kept.lastModified()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (kept.exists()) runCatching { android.graphics.BitmapFactory.decodeFile(kept.absolutePath) }.getOrNull()?.let { return@withContext it }
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(file.absolutePath)
                val b = (r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.frameAtTime)
                if (b == null && VideoSeen.add("frame:" + file.name)) ApiLog.add("Gallery: the phone's reader gave no frame of ${file.name}; its tile gets one when the video has played here once", "Create")
                b?.let { VideoFrames.keep(it, kept) }
            } catch (e: Exception) {
                if (VideoSeen.add("frame:" + file.name)) ApiLog.add("Gallery: no frame of ${file.name} from the phone's reader (${e.message ?: e.javaClass.simpleName}); its tile gets one when the video has played here once", "Create")
                null
            } finally {
                runCatching { r.release() }
            }
        }
    }.value

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Thumb(e: ResultEntry, st: StudioViewModel, modifier: Modifier, marked: Boolean, onLongPress: () -> Unit, onOpen: () -> Unit) {
    // A 3D model shows its picture (or the image it came from) with 🧊 in the corner; a video a frame from it with 🎬.
    val main = st.store.file(e.mainFile ?: return)
    val bmp = when (e.kind) {
        "mesh" -> st.store.pictureOf(e)?.let { rememberThumbnail(it, 384) }
        "video" -> rememberVideoFrame(main, st.store.frameOf(e))
        else -> rememberThumbnail(main, 384)
    }
    Box(
        modifier.aspectRatio(1f).clip(Corner.item)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
            .then(if (marked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, Corner.item) else Modifier),
    ) {
        if (bmp != null) Image(bmp.asImageBitmap(), e.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(e.title, style = MaterialTheme.typography.labelSmall, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(6.dp))
        if (e.kind == "mesh" || e.kind == "video") Text(
            if (e.kind == "mesh") "🧊 3D" else "🎬 Video", style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f), Corner.item).padding(horizontal = 5.dp, vertical = 1.dp),
            color = androidx.compose.ui.graphics.Color.White,
        )
        if (marked) Text(
            "✓", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(MaterialTheme.colorScheme.primary, Corner.pill).padding(horizontal = 6.dp),
        )
    }
}

/**
 * Create: the five kinds on top (3D, Audio, Image, Text, Video), the open kind's choices below, and the chosen tool.
 * It opens on Image → Create; Back goes through what you had open before.
 */
@Composable
fun CreateScreen(s: UiState, vm: MainViewModel, st: StudioViewModel, toolId: String?, setTool: (String?) -> Unit, openGallery: (String) -> Unit) {
    // The open tool lives in AppRoot, so its ← back button and Android's back gesture can go back through it.
    val openTool by st.openTool.collectAsState()
    LaunchedEffect(openTool) {
        openTool?.let {
            setTool(it)
            st.toolOpened()
        }
    }
    val current = toolId?.takeIf { id -> TOOLS.any { it.id == id } } ?: "image"
    // Each tool keeps its prompt and choices while another one is open.
    val tools = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    tools.SaveableStateProvider(current) { ToolScreen(TOOLS.first { it.id == current }, s, vm, st, setTool, openGallery) }
}

@Composable
internal fun ToolScreen(tool: Tool, s: UiState, vm: MainViewModel, st: StudioViewModel, switchTo: (String) -> Unit, openGallery: (String) -> Unit) {
    val scroll = rememberScrollState()
    val job by st.job.collectAsState()
    val mine = job?.takeIf { it.tool == tool.id }
    // When this tool's job finishes while you watch, scroll down to the result (5.8.24: opening the tool later, with an
    // earlier result there, scrolled down too; now it stays at the top).
    var sawRunning by remember { mutableStateOf(false) }
    LaunchedEffect(mine?.running, mine?.result?.id, mine?.error) {
        if (mine?.running == true) sawRunning = true
        else if (mine != null && sawRunning) { sawRunning = false; scroll.animateScrollTo(scroll.maxValue) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        if (s.device != DeviceState.ONLINE) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                Text("The Tiiny isn't online: see the Models page.", Modifier.padding(Space.card))
            }
        }
        CreateHeader(tool.id, switchTo, openGallery)
        // Another tool still working: a tap goes back to it.
        job?.takeIf { it.running && it.tool != tool.id }?.let { j ->
            Card(onClick = { switchTo(j.tool) }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Working: ${TOOLS.firstOrNull { it.id == j.tool }?.title ?: j.tool} · ${j.message} · tap to open",
                    Modifier.padding(Space.card),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        PickRecommendedOnOpen(tool.id, tool.fits, s, st, fresh = true, oncePerSet = true)
        val model = ModelPicker(tool.id, tool.fits, s, vm, st)
        val notReady = when {
            model == null -> "No model to use."
            !model.running -> "Load the model first."
            else -> null
        }
        when (tool.id) {
            "image" -> ImageTool(model, notReady, st, s.models, edit = false)
            "edit" -> ImageTool(model, notReady, st, s.models, edit = true)
            "ocr" -> TextTool(model, notReady, st)
            "vectorise" -> VectoriseTool(model, notReady, st)
            "describe" -> ReadTool(model, notReady, st, ocr = false)
            "speech" -> SpeechTool(model, notReady, st, s.models)
            "transcribe" -> TranscribeTool(model, notReady, st)
            "loop" -> LoopTool(model, notReady, st, s.models)
            "song" -> SongTool(model, notReady, st, s.models)
            "video" -> VideoTool(model, notReady, st, s.models)
            "embed" -> EmbedTool(model, notReady, st)
            "rerank" -> RerankTool(model, notReady, st)
            "classify" -> ClassifyTool(model, notReady, st)
            "mesh" -> MeshTool(model, notReady, st, s.models)
        }
    }
}
