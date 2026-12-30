@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import android.Manifest
import android.content.pm.PackageManager
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

// Picking images and audio for Create's tools.

/**
 * Choosing images, the same everywhere (5.8.24), A–Z: 📷 Camera, [file] (Read text's 📄 File), Gallery (the app's own
 * images), 🖼 Photos (the phone's); then, with [recent], the newest images from the Gallery to tap. The heading above
 * says what the image is for.
 */
@Composable
internal fun ImagePickerRow(
    images: List<PickedImage>, max: Int, st: StudioViewModel, recent: Boolean = true,
    file: (@Composable () -> Unit)? = null, onPicked: (List<PickedImage>) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val add: (List<PickedImage>) -> Unit = { got -> onPicked(if (max > 1) (images + got).take(max) else got.take(1)) }
    var fromGallery by remember { mutableStateOf(false) }
    if (fromGallery) GalleryImagePicker(st, onClose = { fromGallery = false }) { name ->
        fromGallery = false
        scope.launch {
            val img = withContext(Dispatchers.IO) { Inputs.fromFile(st.store.file(name)) }
            if (img == null) error = "Couldn't read that image." else { error = null; add(listOf(img)) }
        }
    }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                add(listOf(withContext(Dispatchers.IO) { Inputs.image(ctx, uri) }))
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that image."
            }
        }
    }
    val multi = if (max > 1) rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(max)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            try {
                add(withContext(Dispatchers.IO) { uris.map { Inputs.image(ctx, it) } })
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that image."
            }
        }
    } else null
    val camera = rememberCamera({ error = it }) { add(listOf(it)) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            OutlinedButton(onClick = camera) { BtnLabel("Camera", symbol = "📷", note = "Take a new photo with the phone's camera") }
            file?.invoke()
            OutlinedButton(onClick = { fromGallery = true }) { BtnLabel("Gallery", symbol = SIGN_GALLERY, note = "Pick from the images made in this app") }
            OutlinedButton(onClick = {
                val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                // A picker that refuses (too many images asked for, none on the phone) is logged and falls back to
                // one image, instead of taking the app down.
                try {
                    if (multi != null) multi.launch(req) else single.launch(req)
                } catch (e: Exception) {
                    ApiLog.add("Choose image: the phone's picker refused (${e.javaClass.name}: ${e.message})\n" + e.stackTrace.take(6).joinToString("\n") { f -> "  at $f" }, "Create")
                    runCatching { single.launch(req) }.onFailure { error = "The phone's image picker didn't open: ${it.message ?: it.javaClass.simpleName}" }
                }
            }) { BtnLabel("Photos", symbol = "🖼", note = "Pick from the phone's photos") }
            if (images.isNotEmpty()) TextButton(onClick = { onPicked(emptyList()) }) { BtnLabel("Remove", androidx.compose.material.icons.Icons.Filled.Close, note = "Take the image off again") }
        }
        if (images.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                for (img in images) {
                    Image(img.preview.asImageBitmap(), null, Modifier.size(110.dp), contentScale = ContentScale.Crop)
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (recent) RecentImages(st) { add(listOf(it)) }
    }
}

/**
 * The phone's camera app, for one photo (one way for Chat, Code, Create and Translate, 5.8.24): returns what starts it.
 * The full-size photo is written to the app's cache, read, then deleted.
 */
@Composable
internal fun rememberCamera(onError: (String) -> Unit, onPhoto: (PickedImage) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The name is kept when Android builds the screen anew while the camera is open (a turn of the phone, low
    // memory): with a new name each time, the photo just taken was looked for under the wrong one and lost (5.8.28).
    val shotName = rememberSaveable { "photo-" + System.nanoTime() + ".jpg" }
    val shot = remember(shotName) { java.io.File(ctx.cacheDir, "camera").apply { mkdirs() }.let { java.io.File(it, shotName) } }
    // Made only when a photo is taken: nothing to look up while the screen is drawn.
    fun shotUri() = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", shot)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) scope.launch {
            try {
                onPhoto(withContext(Dispatchers.IO) { Inputs.image(ctx, shotUri(), 2048) })
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't read the photo.")
            } finally {
                shot.delete()
            }
        } else shot.delete()
    }
    return {
        runCatching { launcher.launch(shotUri()) }.onFailure {
            ApiLog.add("Opening another app failed: ${it.javaClass.name}: ${it.message}", "Device")
            onError("No camera app found.")
        }
    }
}

/**
 * An audio file, the app's own audio, or a recording: A–Z 📄 File, Gallery, 🎙 Record (5.8.24: "Pick a file" or
 * "Upload…", and "From your audio"). [fileKey]: where the file chooser opens (see [FileStart]).
 */
@Composable
internal fun AudioInput(
    audio: PickedAudio?, mimes: Array<String> = arrayOf("audio/*"), fileKey: String,
    st: StudioViewModel? = null, wavOnly: Boolean = false, onAudio: (PickedAudio?) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The app's own audio (voice clips, songs, loops) as well as the phone's files.
    var fromResults by remember { mutableStateOf(false) }
    if (fromResults && st != null) AudioResultPicker(st, wavOnly, onClose = { fromResults = false }) { name ->
        fromResults = false
        scope.launch {
            val f = st.store.file(name)
            // A file deleted meanwhile ended the app here (5.8.44).
            val bytes = runCatching { withContext(Dispatchers.IO) { f.readBytes() } }.getOrElse {
                ApiLog.add("Couldn't read ${f.name} from the Gallery (${it.message ?: it.javaClass.simpleName})", "Create", isProblem = true)
                return@launch
            }
            val wav = bytes.size > 44 && String(bytes, 0, 4) == "RIFF"
            // 5.8.156: by the file's ending (a .flac or .ogg went out as "audio/mpeg").
            val type = if (wav) "audio/wav" else when (f.extension.lowercase()) { "flac" -> "audio/flac"; "ogg", "oga", "opus" -> "audio/ogg"; "m4a", "mp4", "aac" -> "audio/mp4"; else -> "audio/mpeg" }
            onAudio(PickedAudio(bytes, type, f.name, if (wav) wavSeconds(bytes) else null))
        }
    }
    val recorder = remember { WavRecorder() }
    var recording by remember { mutableStateOf(false) }
    // Leaving the screen mid-recording switches the microphone off (it would otherwise keep listening).
    androidx.compose.runtime.DisposableEffect(recorder) {
        onDispose { if (recorder.recording) recorder.stop() }
    }
    var seconds by remember { mutableStateOf(0.0) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recording) {
        while (recording) {
            seconds = recorder.seconds
            // 20 minutes is the most it keeps (5.8.44: it went on "recording" with the seconds standing still).
            if (recorder.full) {
                val wav = recorder.stop()
                recording = false
                onAudio(PickedAudio(wav, "audio/wav", "recording.wav", wav.size / 32000.0))
                error = "The recording stopped at 20 minutes, the longest one can be here; what was recorded is kept."
                break
            }
            delay(250)
        }
    }
    val startRecording: () -> Unit = {
        try {
            recorder.start()
            recording = true
            error = null
        } catch (e: Exception) {
            error = "Couldn't start recording: ${e.message}"
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startRecording()
        if (!ok) error = "Recording needs microphone access."
    }
    val chooser = remember { OpenDocumentAt() }
    val pick = rememberLauncherForActivityResult(chooser) { uri ->
        if (uri != null) scope.launch {
            FileStart.picked(ctx, fileKey, uri)
            try {
                onAudio(withContext(Dispatchers.IO) { Inputs.audio(ctx, uri) })
                error = null
            } catch (e: Exception) {
                error = e.message
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            if (recording) {
                // The same red ■ Stop as everything else that runs.
                StopButton(onClick = {
                    val wav = recorder.stop()
                    recording = false
                    onAudio(PickedAudio(wav, "audio/wav", "recording.wav", wav.size / 32000.0))
                }, text = "Stop (${recClock(seconds)})", note = "Stop recording and use what was recorded", tag = recClock(seconds)) // the time shows with pictograms only too (5.8.61)
                Explain("A recording can be 20 minutes long; it stops by itself there.")
            } else {
                // A–Z: File, Gallery, Record.
                OutlinedButton(onClick = {
                    chooser.start = FileStart.at(ctx, fileKey)
                    runCatching { pick.launch(mimes) }.onFailure { error = "No file picker found." }
                }) { BtnLabel("File", symbol = "📄", note = "Pick an audio or video file from the phone") }
                if (st != null) {
                    Spacer(Modifier.width(Space.gap))
                    OutlinedButton(onClick = { fromResults = true }) { BtnLabel("Gallery", symbol = SIGN_GALLERY, note = "Pick from the audio made in this app") }
                }
                Spacer(Modifier.width(Space.gap))
                OutlinedButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                    else perm.launch(Manifest.permission.RECORD_AUDIO)
                }) { BtnLabel("Record", symbol = SIGN_MIC, note = "Record with the phone's microphone; 20 minutes at most") }
            }
        }
        audio?.let { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    a.name + (a.seconds?.let { " · %.0f s".format(java.util.Locale.ENGLISH, it) } ?: "") + " · ${a.bytes.size / 1024} KB",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onAudio(null) }) { BtnLabel("Remove", androidx.compose.material.icons.Icons.Filled.Close, note = "Take the audio off again") }
            }
            a.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

/** A WAV's length from its header (bytes per second at offset 28). */
internal fun wavSeconds(b: ByteArray): Double? {
    if (b.size < 44) return null
    val rate = (b[28].toInt() and 0xff) or ((b[29].toInt() and 0xff) shl 8) or ((b[30].toInt() and 0xff) shl 16) or ((b[31].toInt() and 0xff) shl 24)
    return if (rate > 0) (b.size - 44).toDouble() / rate else null
}

/** The app's own audio results (newest first), to pick one file. */
@Composable
internal fun AudioResultPicker(st: StudioViewModel, wavOnly: Boolean, onClose: () -> Unit, onPick: (String) -> Unit) {
    val results by st.results.collectAsState()
    fun audio(n: String) = n.endsWith(".wav", true) || (!wavOnly && (n.endsWith(".mp3", true) || n.endsWith(".flac", true) || n.endsWith(".ogg", true)))
    // Your folders here too (5.8.137), as in the image picker.
    val withAudio = results.filter { e -> e.files.any { audio(it) } }
    val (folder, setFolder) = rememberPickerFolder(st)
    val files = withAudio.filter { GalleryFolders.shows(folder, it.folder) }.sortedByDescending { it.created }.flatMap { e -> e.files.filter { audio(it) }.map { e to it } }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Your audio") } },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                PickerFolderChips(st, withAudio.map { it.folder }, folder, setFolder)
                if (files.isEmpty()) Text(if (withAudio.isNotEmpty()) "No audio in this folder." else if (wavOnly) "No WAV made yet." else "No audio made yet.")
                for ((e, name) in files) TextButton(onClick = { onPick(name) }, modifier = Modifier.fillMaxWidth().hint("Use this one")) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            dateFmt.format(java.util.Date(e.created)) + (if (e.files.size > 1) " · " + name.substringAfterLast('/') else ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {},
    )
}
