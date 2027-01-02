package app.tiinyremote

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Text for Create's three Text tools from elsewhere (5.9.2; they took typed text only): a file, a photo or an image
 * whose text is read, or a text kept in the Gallery. So two files, or two photographed pages, can be compared.
 */
object AddText {
    /** The most of one added text, in characters: the Text models take little, and a whole book would only be cut by them. */
    const val MOST = 20_000

    /** So many files at once. */
    const val FILES = 5

    /** One added text as it goes in: trimmed, cut to [MOST]; and whether it was cut. */
    fun cut(text: String): Pair<String, Boolean> = text.trim().let { t -> if (t.length > MOST) t.take(MOST).trimEnd() to true else t to false }

    /** As one item of a list of texts: on one line, since the tools take a line or a paragraph as one text. */
    fun flat(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    /**
     * [added] as one more text after those in [box]. The texts then stand apart by blank lines, each on one line, so
     * lines typed before stay texts of their own.
     */
    fun item(box: String, added: String): String = (items(box) + flat(added)).filter { it.isNotEmpty() }.joinToString("\n\n")

    /** [added] after what stands in a box that holds one text. */
    fun after(box: String, added: String): String = listOf(box.trim(), added.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")

    fun said(name: String, cut: Boolean): String = "$name: only its first ${"%,d".format(java.util.Locale.UK, MOST)} characters were added."
        .takeIf { cut }.orEmpty()
}

/** "Add text from": Camera, Files, Gallery, Photos (A to Z). Each text found goes to [onText], one call a text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddTextRow(st: StudioViewModel, onText: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val models = LocalModels.current
    val give by rememberUpdatedState(onText)
    var error by remember { mutableStateOf<String?>(null) }
    var fromGallery by remember { mutableStateOf<String?>(null) } // "text" or "image"
    fun add(name: String, text: String) {
        val (t, cut) = AddText.cut(text)
        if (t.isEmpty()) { error = "$name holds no text."; return }
        error = AddText.said(name, cut).ifEmpty { null }
        give(t)
    }
    fun read(img: PickedImage) { error = null; st.readImageText(img.dataUri, models) { add("The image", it) } }
    val camera = rememberCamera({ error = it }) { read(it) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                read(withContext(Dispatchers.IO) { Inputs.image(ctx, uri) })
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that image."
            }
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            // Every file's message stays (a later file's would wipe an earlier one's).
            val said = mutableListOf<String>()
            if (uris.size > AddText.FILES) said += "Up to ${AddText.FILES} files at once: the first ${AddText.FILES} were taken."
            for (u in uris.take(AddText.FILES)) try {
                val f = withContext(Dispatchers.IO) { Docs.read(ctx, u) }
                add(f.name, f.full ?: f.text)
                error?.let { said += it }
            } catch (e: Exception) {
                said += e.message ?: "A file couldn't be read."
            }
            error = said.joinToString(" ").ifEmpty { null }
        }
    }
    when (fromGallery) {
        "text" -> GalleryTextPicker(st, onClose = { fromGallery = null }, onImages = { fromGallery = "image" }) { e -> fromGallery = null; add(e.title, e.text) }
        "image" -> GalleryImagePicker(st, onClose = { fromGallery = null }) { name ->
            fromGallery = null
            scope.launch {
                val img = withContext(Dispatchers.IO) { Inputs.fromFile(st.store.file(name)) }
                if (img == null) error = "Couldn't read that image." else read(img)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        LabelRow("Add text from")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            OutlinedButton(onClick = camera) { BtnLabel("Camera", symbol = "📷", note = "Take a photo of a text; its text is read and added") }
            OutlinedButton(onClick = { runCatching { files.launch(Docs.MIMES) }.onFailure { error = "The phone's file picker didn't open: ${it.message}" } }) {
                BtnLabel("Files", symbol = "📄", note = "Add the text of files on the phone (PDF, Word, Excel, PowerPoint, text), up to ${AddText.FILES} at once")
            }
            OutlinedButton(onClick = { fromGallery = "text" }) { BtnLabel("Gallery", symbol = SIGN_GALLERY, note = "Add a text kept in the Gallery, or the text of an image there") }
            OutlinedButton(onClick = {
                runCatching { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    .onFailure { error = "The phone's image picker didn't open: ${it.message ?: it.javaClass.simpleName}" }
            }) { BtnLabel("Photos", symbol = "🖼", note = "Pick a photo of a text; its text is read and added") }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Explain("An image's text is read by a Read text model, or a loaded chat model that sees images. Each added text is cut to ${"%,d".format(java.util.Locale.UK, AddText.MOST)} characters.")
    }
}

/** The Gallery's texts to pick one from (read texts, transcripts, descriptions, answers, imported files), newest first. */
@Composable
internal fun GalleryTextPicker(st: StudioViewModel, onClose: () -> Unit, onImages: (() -> Unit)? = null, onPick: (ResultEntry) -> Unit) {
    val results by st.results.collectAsState()
    val texts = results.filter { it.kind in TEXT_KINDS && it.text.isNotBlank() }
    val (folder, setFolder) = rememberPickerFolder(st)
    val shown = texts.filter { GalleryFolders.shows(folder, it.folder) }.sortedByDescending { it.created }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Card(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * DIALOG_MAX_HEIGHT).dp)) {
            Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                TextWithButtons(text = { Text("Pick a text from the Gallery", style = MaterialTheme.typography.titleSmall) }) {
                    if (onImages != null) TextButton(onClick = onImages) { BtnLabel("Images", symbol = "🖼", note = "Pick an image from the Gallery instead; its text is read") }
                    TextButton(onClick = onClose) { BtnLabel("Close", symbol = "✕", note = "Close this menu") }
                }
                PickerFolderChips(st, texts.map { it.folder }, folder, setFolder)
                if (shown.isEmpty()) Text(
                    if (texts.isEmpty()) "No texts in the Gallery yet: read a text (Create → Read text (OCR)), or import a file there." else "No texts in this folder.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    items(shown.size, key = { shown[it].id }) { i ->
                        val e = shown[i]
                        Column(Modifier.fillMaxWidth().clickable { onPick(e) }.hint("Add this text").padding(vertical = 4.dp)) {
                            Text(e.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                dayTime(e.created) + " · " + AddText.flat(e.text.take(200)), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
