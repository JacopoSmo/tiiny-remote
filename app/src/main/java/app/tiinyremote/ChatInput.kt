@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material3.SmallFloatingActionButton

// Attaching, picking from the Gallery and dictating.

/**
 * What's attached to the next message (Chat and Code), only when something is: a line per file (a long name cut with
 * …, so its ✕ stays on screen), the image as a thumbnail, and a problem with either.
 */
@Composable
internal fun AttachedLine(
    images: List<PickedImage>, files: List<PickedFile>, blindModel: Boolean, error: String?,
    onDropImage: (PickedImage) -> Unit, onDropFile: (PickedFile) -> Unit,
    /** Chat: the images marked ◎ Full size (kept at full size when the chat goes on), and the mark's switch. */
    full: Set<PickedImage> = emptySet(), onFull: ((PickedImage) -> Unit)? = null,
) {
    if (images.isEmpty() && files.isEmpty() && error == null) return
    for (f in files) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "📄 ${f.name}" + when {
                !f.cut -> ""
                f.full != null -> " (first ${f.text.length / 1000}k characters go along; the model reads on when it needs more)"
                else -> " (the newest ${f.text.length / 1000}k characters go along; the rest is left out)"
            },
            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onDropFile(f) }, modifier = Modifier.hint("Remove this file")) { Text("✕") }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
        // Up to 3 images, each with its ✕.
        for ((i, p) in images.withIndex()) {
            Image(p.preview.asImageBitmap(), "Attached image ${i + 1}", Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
            onFull?.let { f ->
                androidx.compose.material3.FilterChip(
                    selected = p in full, onClick = { f(p) },
                    label = { Text("◎ Full size", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.padding(start = 4.dp).hint("Keep this image at full size when older images shrink"),
                )
            }
            TextButton(onClick = { onDropImage(p) }, modifier = Modifier.hint("Remove this image")) { Text("✕") }
        }
        if (images.isNotEmpty()) {
            if (blindModel) Text(
                "This model can't see images: pick one with 👁 above.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
/**
 * The ＋ beside the message: an image (from the phone, or a new photo; only for models that see images) or a file
 * (PDF, Word, Excel, PowerPoint, text), whose text is read on the phone and sent along.
 */
@Composable
internal fun AttachButton(seesImages: Boolean, st: StudioViewModel, fileKey: String?, onImage: (PickedImage) -> Unit, onFile: (PickedFile) -> Unit, onError: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var fromGallery by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    fun load(block: suspend () -> Unit) = scope.launch {
        try {
            block()
        } catch (e: Exception) {
            onError(e.message ?: "Couldn't read it.")
        }
    }
    // Up to 3 at once (5.8.22): a long press in the Gallery starts choosing several; the phone's picker takes several too.
    if (fromGallery) GalleryImagePicker(st, onClose = { fromGallery = false }, most = MultiImage.MAX, onPickMany = { names ->
        fromGallery = false
        load {
            for (name in names) {
                val img = withContext(kotlinx.coroutines.Dispatchers.IO) { Inputs.fromFile(st.store.file(name)) }
                if (img != null) onImage(img) else onError("Couldn't read that image.")
            }
        }
    }) { name ->
        fromGallery = false
        load {
            val img = withContext(kotlinx.coroutines.Dispatchers.IO) { Inputs.fromFile(st.store.file(name)) }
            if (img != null) onImage(img) else onError("Couldn't read that image.")
        }
    }
    val pickImage = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(MultiImage.MAX)) { uris ->
        if (uris.isNotEmpty()) load {
            // Each on its own, as the files below (5.8.112): one that can't be read no longer stops the others.
            for (u in uris.take(MultiImage.MAX)) try {
                onImage(withContext(kotlinx.coroutines.Dispatchers.IO) { Inputs.image(ctx, u, 2048) })
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't read one of the images.")
            }
        }
    }
    val camera = rememberCamera(onError, onImage)
    // Several files at once (up to five per message); each read on its own, so one that can't be read doesn't stop the rest.
    // The chooser opens where this chat's or project's last file was (5.8.24), else on the main storage.
    val chooser = remember { OpenDocumentsAt() }
    val pickFile = rememberLauncherForActivityResult(chooser) { uris ->
        uris.firstOrNull()?.let { FileStart.picked(ctx, fileKey, it) }
        if (uris.isNotEmpty()) load {
            for (u in uris.take(Docs.MAX_FILES)) try {
                onFile(withContext(kotlinx.coroutines.Dispatchers.IO) { Docs.read(ctx, u) })
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't read one of the files.")
            }
        }
    }
    // Start → "Ask about a document": the file chooser opens right away (5.8.28: the tile only opened Chat).
    val attachAsked by Nav.attachFile.collectAsState()
    LaunchedEffect(attachAsked) {
        if (attachAsked > 0) {
            val fresh = System.currentTimeMillis() - attachAsked < 15_000
            Nav.attachFile.value = 0L
            if (fresh) {
                chooser.start = FileStart.at(ctx, fileKey)
                runCatching { pickFile.launch(Docs.MIMES) }.onFailure { otherAppFailed(it); onError("No file picker found.") }
            }
        }
    }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.hint("Attach an image or a file")) { Icon(androidx.compose.material.icons.Icons.Filled.Add, contentDescription = "Attach an image or a file") }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
            // A–Z: Camera, Files, Gallery, Photos (5.8.24: short; "?" explains them).
            val noImages = off(!seesImages to "This model doesn't see images: pick one with 👁.")
            if (!seesImages) Text(
                "Images: pick a model that sees them (👁)",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            DropdownMenuItem(
                text = { Text("📷 Camera") },
                enabled = seesImages, modifier = Modifier.whyOff(noImages),
                contentPadding = pad,
                onClick = { open = false; camera() },
            )
            DropdownMenuItem(
                text = { Text("📄 Files") },
                contentPadding = pad,
                onClick = {
                    open = false
                    chooser.start = FileStart.at(ctx, fileKey)
                    runCatching { pickFile.launch(Docs.MIMES) }.onFailure { otherAppFailed(it); onError("No file picker found.") }
                },
            )
            DropdownMenuItem(
                text = { SignText("$SIGN_GALLERY Gallery") },
                enabled = seesImages, modifier = Modifier.whyOff(noImages),
                contentPadding = pad,
                onClick = { open = false; fromGallery = true },
            )
            DropdownMenuItem(
                text = { Text("🖼 Photos") },
                enabled = seesImages, modifier = Modifier.whyOff(noImages),
                contentPadding = pad,
                onClick = {
                    open = false
                    runCatching { pickImage.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        .onFailure { otherAppFailed(it); onError("The phone's image picker didn't open.") }
                },
            )
        }
    }
}

/**
 * The app's own pictures (Create's results), newest first: a tap picks one; with [onPickMany], a long press starts
 * choosing up to [most] (5.8.22), and ✓ Add takes them.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun GalleryImagePicker(
    st: StudioViewModel, onClose: () -> Unit, most: Int = 1, onPickMany: ((List<String>) -> Unit)? = null, onPick: (String) -> Unit,
) {
    val results by st.results.collectAsState()
    // Your folders here too (5.8.137): the picker listed every image, whichever folder was meant.
    val images = results.filter { it.kind == "image" }
    val (folder, setFolder) = rememberPickerFolder(st)
    val pics = images.filter { GalleryFolders.shows(folder, it.folder) }.sortedByDescending { it.created }.flatMap { e -> e.files.map { e to it } }
    var chosen by remember { mutableStateOf<List<String>>(emptyList()) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        // Never taller than the screen (5.8.111, as the app's dialogs): the grid takes what is left and scrolls.
        Card(Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * DIALOG_MAX_HEIGHT).dp)) {
            Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                NoteInline()
                // The title keeps its width; the buttons go on the next line when they don't fit beside it (5.8.76).
                TextWithButtons(text = {
                    Text(if (chosen.isEmpty()) "Pick an image from the Gallery" else "${chosen.size} of up to $most chosen", style = MaterialTheme.typography.titleSmall)
                }) {
                    if (chosen.isNotEmpty() && onPickMany != null) TextButton(onClick = { onPickMany(chosen) }) { BtnLabel("Add", symbol = "✓", note = "Attach the chosen images") }
                    TextButton(onClick = onClose) { BtnLabel("Close", symbol = "✕", note = "Close this menu") }
                }
                if (onPickMany != null && most > 1 && pics.size > 1 && chosen.isEmpty()) Text("Tap one to add it; long-press to choose up to $most.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PickerFolderChips(st, images.map { it.folder }, folder, setFolder)
                if (pics.isEmpty()) Text(if (images.isEmpty()) "No images made yet: Create → Make an image, or ask in Chat with Can make things on." else "No images in this folder.", style = MaterialTheme.typography.bodyMedium)
                // Only the rows on screen are drawn (and their images read): hundreds of images no longer fill the memory.
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 480.dp),
                    horizontalArrangement = Arrangement.spacedBy(Space.gap),
                    verticalArrangement = Arrangement.spacedBy(Space.gap),
                ) {
                    items(pics.size, key = { "$it:" + pics[it].second }) { i ->
                        val (e, name) = pics[i]
                        val bmp = rememberThumbnail(st.store.file(name), 256)
                        val on = name in chosen
                        fun toggle() { chosen = if (on) chosen - name else if (chosen.size < most) chosen + name else chosen }
                        Box(
                            Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                                .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)
                                .combinedClickable(
                                    onClick = { if (chosen.isEmpty()) onPick(name) else toggle() },
                                    onLongClick = if (onPickMany != null && most > 1) { { toggle() } } else null,
                                ),
                        ) {
                            if (bmp != null) Image(bmp.asImageBitmap(), e.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (on) Text("✓ ${chosen.indexOf(name) + 1}", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * The folder a picker shows (5.8.137): null every folder, [GalleryFolders.NONE] what is in none. Kept between
 * openings, for the image and the audio picker alike; a folder that is gone since counts as every folder.
 */
@Composable
internal fun rememberPickerFolder(st: StudioViewModel): Pair<String?, (String?) -> Unit> {
    val folders by st.folders.collectAsState()
    var kept by remember { mutableStateOf(st.setting("picker.folder", "")) }
    val folder = GalleryFolders.picked(kept, folders)
    return folder to { f: String? -> kept = f.orEmpty(); st.setSetting("picker.folder", f.orEmpty()) }
}

/** A picker's folder chips, as in the Gallery: All folders, each folder with what it holds of [inFolders] (the folder of each thing offered), No folder. Nothing while there is no folder. */
@Composable
internal fun PickerFolderChips(st: StudioViewModel, inFolders: List<String>, folder: String?, onFolder: (String?) -> Unit) {
    val folders by st.folders.collectAsState()
    if (folders.isEmpty()) return
    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        androidx.compose.material3.FilterChip(selected = folder == null, onClick = { onFolder(null) }, label = { SignText(choiceLabel("📁", "All folders")) }, modifier = Modifier.hint("Everything, whichever folder it is in"))
        for (f in folders) androidx.compose.material3.FilterChip(selected = folder == f, onClick = { onFolder(f) }, label = { Text("$f ${inFolders.count { it == f }}") }, modifier = Modifier.hint("Only what is in this folder"))
        androidx.compose.material3.FilterChip(selected = folder == GalleryFolders.NONE, onClick = { onFolder(GalleryFolders.NONE) }, label = { Text("No folder ${inFolders.count { it.isBlank() }}") }, modifier = Modifier.hint("Only what is in no folder"))
    }
}

/**
 * The microphone for dictating a message: tap to start, tap again to stop; the Tiiny's speech-to-text model writes it
 * out (nothing goes to Google or anywhere else) and it lands in the message box to check before sending.
 */
@Composable
internal fun DictateButton(enabled: Boolean, models: List<ModelInfo>, st: StudioViewModel, onText: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rec = remember { WavRecorder() }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0) }
    LaunchedEffect(recording) {
        while (recording) {
            kotlinx.coroutines.delay(500)
            seconds = rec.seconds.toInt()
            // 20 minutes is the most the recorder keeps (5.8.84, as Create's since 5.8.44): here it went on showing a
            // recording with the time standing still. Now it stops, says so, and what was said is written out.
            if (rec.full) {
                recording = false
                val wav = rec.stop()
                WhyOff.say(ctx, "The recording stopped at 20 minutes, the longest one can be here; what was said is written out.")
                if (wav.size > 16_000) st.dictate(wav, models, onText)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { if (rec.recording) rec.stop() } }
    fun start() {
        seconds = 0
        // The microphone can be busy (a call, another app): said, not thrown (5.8.28: it ended the app).
        try {
            rec.start()
            recording = true
        } catch (e: Exception) {
            WhyOff.say(ctx, "Couldn't start recording: ${e.message ?: "the microphone isn't free"}")
        }
    }
    val ask = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        // Refused: said (5.8.84, as Create does). Nothing happened and nothing said why.
        if (ok) start() else WhyOff.say(ctx, "Dictating needs microphone access.")
    }
    val hasAsr = models.any { it.isAsr }
    // Asked from outside (Quick Settings tile, widget, shortcut): start recording right away.
    val quick by Nav.dictate.collectAsState()
    LaunchedEffect(quick, hasAsr) {
        if (quick > 0 && System.currentTimeMillis() - quick > 15_000) Nav.dictate.value = 0L
        // As the button itself (5.8.112): not while it is switched off (the helper still at work); said, not started.
        else if (quick > 0 && hasAsr && !recording && !enabled) { Nav.dictate.value = 0L; WhyOff.say(ctx, "Dictating waits: ${WhyOff.HELPER} Tap the microphone when it's done.") }
        else if (quick > 0 && hasAsr && !recording) {
            Nav.dictate.value = 0L
            if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) start() else ask.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
    if (recording) {
        Button(
            onClick = {
                recording = false
                val wav = rec.stop()
                if (wav.size > 16_000) st.dictate(wav, models, onText) // under half a second: nothing said
            },
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.hint("Stop recording; what you said is written into the box"),
        ) { Text("■ ${recClock(seconds.toDouble())}") }
    } else {
        IconButton(
            onClick = {
                if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) start() else ask.launch(android.Manifest.permission.RECORD_AUDIO)
            },
            enabled = enabled && hasAsr, modifier = Modifier.hint("Dictate").whyOff(off(!hasAsr to "Dictating needs a Transcribe (ASR) model on the Tiiny.", !enabled to WhyOff.HELPER)),
        ) { Icon(MicIcon, contentDescription = if (hasAsr) "Dictate" else "Dictating needs a Transcribe (ASR) model on the Tiiny") }
    }
}


/** Another app (camera, file picker, image picker) didn't open: why, in the log. */
internal fun otherAppFailed(e: Throwable) =
    ApiLog.add("Opening another app failed: ${e.javaClass.name}: ${e.message}\n" + e.stackTrace.take(6).joinToString("\n") { f -> "  at $f" }, "Device")
