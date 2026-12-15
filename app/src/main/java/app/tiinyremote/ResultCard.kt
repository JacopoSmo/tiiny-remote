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

// A result's card in the Gallery and under a tool.
// "answer": a chat answered on the NAS (5.8.28: its card showed the title only).
internal val TEXT_KINDS = setOf("ocr", "description", "transcript", "embedding", "rerank", "classification", "answer")

/** Made per call so a language change while the app runs is followed. */
internal val dateFmt get() = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ResultCard(
    e: ResultEntry, st: StudioViewModel, expanded: Boolean = false,
    marked: Boolean = false, selecting: Boolean = false, onMark: (() -> Unit)? = null,
    onFull: (() -> Unit)? = null, // the Gallery's full view, which swipes through its results
) {
    var open by remember(e.id) { mutableStateOf(expanded) }
    val clipboard = LocalClipboardManager.current
    var full by remember(e.id) { mutableStateOf(false) }
    if (full) FullView(e, st, onClose = { full = false })
    val canFull = e.kind == "image" || e.kind == "video" || (e.kind in TEXT_KINDS && e.text.isNotBlank())
    Card(
        modifier = Modifier.fillMaxWidth()
            .then(if (marked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier)
            .clip(MaterialTheme.shapes.medium)
            // In the Gallery: a long press marks it; while some are marked, a tap marks or unmarks.
            .combinedClickable(onClick = { if (selecting && onMark != null) onMark() else open = !open }, onLongClick = onMark),
    ) {
        Column(Modifier.padding(if (LocalUi.current.compact) 10.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = if (open) 4 else 1, modifier = Modifier.weight(1f))
                if (canFull && open) TextButton(onClick = { if (onFull != null) onFull() else full = true }) { BtnLabel("Full", symbol = "⛶", note = "Show it on the whole screen") }
            }
            Text(
                "${dateFmt.format(Date(e.created))} · ${e.model.substringAfterLast('/')}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!open) return@Column
            val file = e.mainFile?.let { st.store.file(it) }
            when (e.kind) {
                "image" -> {
                    for (name in e.files) {
                        val f = st.store.file(name)
                        val bmp = rememberThumbnail(f)
                        bmp?.let { Image(it.asImageBitmap(), e.title, Modifier.fillMaxWidth().heightIn(max = 420.dp), contentScale = ContentScale.Fit) }
                        if (e.files.size > 1) TextButton(onClick = { st.editThis(name) }) { BtnLabel("Edit this one", androidx.compose.material.icons.Icons.Filled.Edit, note = "Open this image in Edit image") }
                    }
                    // The settings line (size · steps · seed), the last one: a prompt with characters runs over several.
                    e.text.lines().drop(1).lastOrNull { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (e.files.size == 1) OutlinedButton(onClick = { st.editThis(e.files[0]) }) { BtnLabel("Edit this", androidx.compose.material.icons.Icons.Filled.Edit, note = "Open this image in Edit image") }
                }
                "speech", "loop", "song" -> file?.let { f ->
                    if (e.kind != "speech" && e.text.isNotBlank()) {
                        Text(e.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 12)
                    }
                    val playing = Player.playing == f.name
                    Button(onClick = { Player.toggle(f) }) { BtnLabel(if (playing) "Stop" else "Play", symbol = if (playing) "■" else "▶", note = "Play it here, or stop it") }
                    // A song's separate tracks (SongGeneration: vocals, backing), each to play on its own.
                    val tracks = e.files.drop(1)
                    if (e.kind == "song" && tracks.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (t in tracks) {
                            val tf = st.store.file(t)
                            val on = Player.playing == tf.name
                            val part = t.substringBeforeLast('.').substringAfterLast("song-")
                            val label = mapOf("bgm" to "Backing", "vocal" to "Vocals", "vocals" to "Vocals", "drums" to "Drums", "bass" to "Bass")[part.lowercase()]
                                ?: part.replace('_', ' ').replaceFirstChar { it.uppercase() }
                            OutlinedButton(onClick = { Player.toggle(tf) }, modifier = Modifier.hint("Play this track alone, or stop it")) { Text((if (on) "■ " else "▶ ") + label) }
                        }
                    }
                    if (e.kind == "song" && st.canContinue(e)) {
                        OutlinedButton(onClick = { st.continueSong(e) }) { BtnLabel("Continue to full song", symbol = "🎵", note = "Make the whole song from this preview; about 15 minutes") }
                        Explain("Takes about 15 minutes; the Tiiny keeps the preview's session only for a while.")
                    }
                }
                "video" -> file?.let { f ->
                    if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoPath(f.absolutePath)
                                val mc = MediaController(ctx)
                                mc.setAnchorView(this)
                                setMediaController(mc)
                                setOnPreparedListener { it.isLooping = true; start() }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                    )
                }
                "mesh" -> file?.let { f ->
                    // Shown in the app's own 3D viewer: phones rarely have one.
                    var view3d by remember(e.id) { mutableStateOf(false) }
                    var viewed by remember(e.id) { mutableStateOf(0) }
                    val pic = remember(e.id, viewed) { st.store.pictureOf(e) }
                    pic?.let { p ->
                        rememberThumbnail(p, 768)?.let {
                            Image(it.asImageBitmap(), e.title, Modifier.fillMaxWidth().heightIn(max = 320.dp).clickable { view3d = true }, contentScale = ContentScale.Fit)
                        }
                    }
                    if (e.text.isNotBlank()) Text(e.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { view3d = true }) { BtnLabel("View in 3D", symbol = "🧊", note = "Turn it with a finger, pinch to zoom") }
                        TextButton(onClick = { st.open(f.name) }) { BtnLabel("Other app", androidx.compose.material.icons.Icons.AutoMirrored.Filled.ExitToApp, note = "Open the file in another app on the phone") }
                    }
                    if (view3d) MeshViewer(e.title, f, st.store.renderOf(e)) { view3d = false; viewed++ }
                }
            }
            if (e.kind in TEXT_KINDS && e.text.isNotBlank()) {
                SelectionContainer {
                    // A model's description or read text comes in Markdown (bold, lists, code): shown formatted.
                    if (e.kind == "description" || e.kind == "ocr" || e.kind == "answer") MarkdownText(e.text) else Text(e.text)
                }
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.files.isNotEmpty()) TextButton(onClick = { st.saveToPhone(e) }) { BtnLabel("Save to phone", symbol = "⤓", note = "Save a copy where the phone's own apps find it") }
                if (e.text.isNotBlank()) {
                    TextButton(onClick = { clipboard.setText(AnnotatedString(e.text)) }) { BtnLabel("Copy", symbol = "⧉", note = if (e.kind in TEXT_KINDS) "Copy this text" else "Copy its text (the prompt, the lyrics, what was said); Share sends the file alone") }
                }
                if (st.canSendToChat(e)) TextButton(onClick = { st.sendToChat(e) }) { BtnLabel("Send to chat", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Send, note = "Attach it in Chat, ready to ask about") }
                TextButton(onClick = { st.share(e) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send it to another app") }
                DangerButton("Delete", onClick = { st.delete(e) }, note = "Delete it; Undo at the bottom brings it back") // the Undo bar brings it back
            }
        }
    }
}
