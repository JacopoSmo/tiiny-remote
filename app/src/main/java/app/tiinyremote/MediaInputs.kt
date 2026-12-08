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
import androidx.compose.material3.OutlinedTextField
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
@Composable
internal fun ImagePickerRow(images: List<PickedImage>, max: Int, label: String, st: StudioViewModel? = null, onPicked: (List<PickedImage>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    // The app's own images (the Gallery) too, not only the phone's photos.
    var fromGallery by remember { mutableStateOf(false) }
    if (fromGallery && st != null) GalleryImagePicker(st, onClose = { fromGallery = false }) { name ->
        fromGallery = false
        scope.launch {
            val img = withContext(Dispatchers.IO) { Inputs.fromFile(st.store.file(name)) }
            if (img == null) error = "Couldn't read that image."
            else {
                error = null
                onPicked(if (max > 1 && images.size < max) images + img else listOf(img))
            }
        }
    }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                onPicked(listOf(withContext(Dispatchers.IO) { Inputs.image(ctx, uri) }))
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that image."
            }
        }
    }
    val multi = if (max > 1) rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(max)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            try {
                onPicked(withContext(Dispatchers.IO) { uris.map { Inputs.image(ctx, it) } })
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that image."
            }
        }
    } else null
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
            }) { BtnLabel(if (images.isEmpty()) label else "Choose again", symbol = "🖼") }
            if (st != null) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { fromGallery = true }) { BtnLabel("From the Gallery", symbol = SIGN_GALLERY) }
            }
            if (images.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { onPicked(emptyList()) }) { BtnLabel("Remove", androidx.compose.material.icons.Icons.Filled.Close) }
            }
        }
        if (images.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (img in images) {
                    Image(img.preview.asImageBitmap(), null, Modifier.size(110.dp), contentScale = ContentScale.Crop)
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

/** Record from the microphone (16 kHz WAV) or pick an audio file. */
@Composable
internal fun AudioInput(
    audio: PickedAudio?, mimes: Array<String> = arrayOf("audio/*"), pickLabel: String = "Pick a file",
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
            val bytes = withContext(Dispatchers.IO) { f.readBytes() }
            val wav = bytes.size > 44 && String(bytes, 0, 4) == "RIFF"
            onAudio(PickedAudio(bytes, if (wav) "audio/wav" else "audio/mpeg", f.name, if (wav) wavSeconds(bytes) else null))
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
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                onAudio(withContext(Dispatchers.IO) { Inputs.audio(ctx, uri) })
                error = null
            } catch (e: Exception) {
                error = e.message
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (recording) {
                // The same red ■ Stop as everything else that runs.
                StopButton(onClick = {
                    val wav = recorder.stop()
                    recording = false
                    onAudio(PickedAudio(wav, "audio/wav", "recording.wav", wav.size / 32000.0))
                }, text = "Stop (%.0f s)".format(seconds))
            } else {
                OutlinedButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                    else perm.launch(Manifest.permission.RECORD_AUDIO)
                }) { BtnLabel("Record", symbol = SIGN_MIC) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { pick.launch(mimes) }) { BtnLabel(pickLabel, symbol = "📄") }
                if (st != null) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { fromResults = true }) { BtnLabel("From your audio", symbol = "🎧") }
                }
            }
        }
        audio?.let { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    a.name + (a.seconds?.let { " · %.0f s".format(it) } ?: "") + " · ${a.bytes.size / 1024} KB",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onAudio(null) }) { BtnLabel("Remove", androidx.compose.material.icons.Icons.Filled.Close) }
            }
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
    val files = results.sortedByDescending { it.created }.flatMap { e ->
        e.files.filter { n -> n.endsWith(".wav", true) || (!wavOnly && (n.endsWith(".mp3", true) || n.endsWith(".flac", true) || n.endsWith(".ogg", true))) }
            .map { e to it }
    }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Your audio") } },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (files.isEmpty()) Text(if (wavOnly) "No WAV made yet." else "No audio made yet.")
                for ((e, name) in files) TextButton(onClick = { onPick(name) }, modifier = Modifier.fillMaxWidth()) {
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
