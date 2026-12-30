package app.tiinyremote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// Results on the whole screen: thumbnails, zoom, swiping through.
/** Decodes a result picture off the main thread, so lists don't stutter; null until it's ready (or unreadable). */
@Composable
fun rememberThumbnail(file: java.io.File, maxSide: Int = 1024): android.graphics.Bitmap? =
    androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, file.path, maxSide) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Inputs.thumbnail(file, maxSide) }
    }.value

/** How far a picture zoomed to [scale] may be moved along a side of [side] px: until its own edge reaches the screen's. */
internal fun zoomHold(at: Float, side: Int, scale: Float): Float = (side * (scale - 1f) / 2f).coerceAtLeast(0f).let { at.coerceIn(-it, it) }

/** A picture you can pinch to zoom, drag, and double-tap to reset. */
@Composable
fun ZoomImage(file: java.io.File, modifier: Modifier = Modifier, onSwipe: ((Int) -> Unit)? = null) {
    val bmp = rememberThumbnail(file, 2048)
    var scale by remember(file.path) { mutableFloatStateOf(1f) }
    var offset by remember(file.path) { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            // Not zoomed in: a swipe goes to the next or previous one (zoomed in, a drag moves the picture).
            .then(if (onSwipe != null) Modifier.swipeBetween(file.path) { if (scale == 1f) onSwipe(it) } else Modifier)
            .pointerInput(file.path) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    // Held at its edges (5.8.157): it could be dragged off the screen altogether, and then only a
                    // double tap brought it back.
                    offset = if (scale == 1f) Offset.Zero else Offset(zoomHold(offset.x + pan.x, size.width, scale), zoomHold(offset.y + pan.y, size.height, scale))
                }
            }
            .pointerInput("tap" + file.path) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else scale = 2.5f
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let {
            Image(
                it.asImageBitmap(),
                null,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/**
 * Watches a one-finger swipe across [this] without taking it from what's inside (a video's controls, a scrolling
 * text): left gives +1 (next), right -1 (previous). Mostly-vertical moves and two-finger gestures don't count.
 */
fun Modifier.swipeBetween(key: Any, onSwipe: (Int) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
        val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
        var multi = false
        var last = down.position
        while (true) {
            val ev = awaitPointerEvent(pass)
            if (ev.changes.count { it.pressed } > 1) multi = true
            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
            last = c.position
            if (!c.pressed) break
        }
        val dx = last.x - down.position.x
        val dy = last.y - down.position.y
        if (!multi && kotlin.math.abs(dx) > 80.dp.toPx() && kotlin.math.abs(dx) > 2 * kotlin.math.abs(dy)) onSwipe(if (dx < 0) 1 else -1)
    }
}

/** Results that open in the full view (sound plays in its card, so it's left out when swiping through). */
fun browsable(e: ResultEntry) = e.kind !in setOf("speech", "loop", "song") && (e.mainFile != null || e.text.isNotBlank())

/** A result on the whole screen; swipe left or right through [entries] (the Gallery's order), starting at [start]. */
@Composable
fun FullView(entries: List<ResultEntry>, start: Int, st: StudioViewModel, onClose: () -> Unit) {
    var at by remember { mutableStateOf(start.coerceIn(0, (entries.size - 1).coerceAtLeast(0))) }
    // Nothing left to show (deleted meanwhile): closed after this frame, not while drawing it.
    val e = entries.getOrNull(at) ?: run { androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }; return }
    FullView(e, st, onClose, position = if (entries.size > 1) "${at + 1} / ${entries.size}" else null) { d ->
        at = (at + d).coerceIn(0, entries.size - 1)
    }
}

/**
 * A dialog over the whole screen, drawn edge to edge, with its content kept clear of the status bar and the phone's
 * bottom buttons. (A plain full-size dialog is placed below the status bar but keeps the screen's full height, so its
 * bottom ran off the screen.)
 */
@Composable
fun FullScreenDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                content()
                // A long press's note, in front of the window's content (5.8.69).
                NoteInFullScreen()
            }
        }
    }
}

/** A result on the whole screen: pictures to zoom, a video, a 3D model's picture, or the text to read and copy. */
@Composable
fun FullView(e: ResultEntry, st: StudioViewModel, onClose: () -> Unit, position: String? = null, onSwipe: ((Int) -> Unit)? = null) {
    FullScreenDialog(onClose) {
            Column(Modifier.fillMaxSize()) {
                var page by remember(e.id) { mutableStateOf(0) }
                // A swipe turns the pages of a result with several images first, then goes to the next result.
                val swipe: ((Int) -> Unit)? = if (onSwipe == null && e.files.size < 2 || e.kind != "image") onSwipe else { d ->
                    val p = page + d
                    if (p in e.files.indices) page = p else onSwipe?.invoke(d)
                }
                val name = if (e.kind == "image") e.files.getOrNull(page) else null
                var view3d by remember(e.id) { mutableStateOf(false) }
                // The title and ✕ on one line; the actions below, A to Z and wrapping on a narrow phone (5.8.22).
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        if (position != null) Text("$position · swipe for more", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.hint("Close")) { Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Close") }
                }
                androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    // The text beside a file (its prompt, lyrics, what was said): Share sends the file alone (5.8.41).
                    if (e.text.isNotBlank()) TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(e.text)) }) {
                        BtnLabel("Copy", symbol = "⧉", note = "Copy its text (the prompt, the lyrics, what was said); Share sends the file alone")
                    }
                    DangerButton("Delete", onClick = { onClose(); st.delete(e) }, note = "Delete it; Undo at the bottom brings it back") // the red button, as on the card (5.8.155)
                    if (name != null) TextButton(onClick = { onClose(); st.editThis(name) }) {
                        BtnLabel("Edit", symbol = "✎", note = "Open this image in Edit image")
                    }
                    if (e.files.isNotEmpty()) TextButton(onClick = { st.saveToPhone(e) }) { BtnLabel("Save to phone", symbol = "⇓", note = "Save a copy where the phone's own apps find it") }
                    if (name != null) TextButton(onClick = { onClose(); st.sendToChat(e, name) }) {
                        BtnLabel("Send to chat", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Send, note = "Attach it in Chat, ready to ask about")
                    } else if (e.kind != "image" && st.canSendToChat(e)) TextButton(onClick = { onClose(); st.sendToChat(e) }) {
                        BtnLabel("Send to chat", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Send, note = "Attach it in Chat, ready to ask about")
                    }
                    TextButton(onClick = { st.share(e) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send it to another app") }
                    if (e.kind == "mesh") TextButton(onClick = { view3d = true }) { BtnLabel("View in 3D", symbol = "🧊", note = "Turn it with a finger, pinch to zoom") }
                }
                when (e.kind) {
                    "image" -> {
                        if (name != null) Box(Modifier.weight(1f).fillMaxWidth().then(if (e.files.size > 1) Modifier else Modifier.navigationBarsPadding())) {
                            ZoomImage(st.store.file(name), Modifier.fillMaxSize(), onSwipe = swipe)
                            ZoomHint(Modifier.align(Alignment.BottomEnd).padding(Space.card))
                        }
                        if (e.files.size > 1) Row(
                            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // row order: Previous on the left, Next on the right, as the pages turn.
                            TextButton(onClick = { page = (page - 1 + e.files.size) % e.files.size }) { BtnLabel("Previous", symbol = "‹", note = "The image before this one") }
                            Text("${page + 1} / ${e.files.size}")
                            TextButton(onClick = { page = (page + 1) % e.files.size }) { BtnLabel("Next", symbol = "›", note = "The image after this one") }
                        }
                    }
                    "video" -> e.mainFile?.let { n ->
                        val f = st.store.file(n)
                        androidx.compose.runtime.key(e.id) { ResultVideo(
                            f, "view:" + e.id,
                            Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                            frame = st.store.frameOf(e),
                            picture = if (swipe != null) Modifier.swipeBetween(e.id, swipe) else Modifier,
                        ) }
                    }
                    "mesh" -> e.mainFile?.let { n ->
                        // The 3D model's picture: tap it (or 🧊 at the top) to turn the model in the viewer.
                        Box(
                            Modifier.weight(1f).fillMaxWidth().clickable(onClick = { view3d = true })
                                .then(if (swipe != null) Modifier.swipeBetween(e.id, swipe) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            st.store.pictureOf(e)?.let { p ->
                                rememberThumbnail(p, 1024)?.let { Image(it.asImageBitmap(), e.title, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
                            }
                        }
                        if (view3d) MeshViewer(e.title, st.store.file(n), st.store.renderOf(e)) { view3d = false }
                    }
                    else -> SelectionContainer(Modifier.weight(1f).then(if (swipe != null) Modifier.swipeBetween(e.id, swipe) else Modifier)) {
                        val textScroll = rememberScrollState()
                        Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().verticalScroll(textScroll).padding(Space.card)) {
                            if (e.kind == "description" || e.kind == "ocr" || e.kind == "answer") MarkdownText(e.text) else Text(e.text)
                        }
                        JumpButtons(textScroll, "screen") // ⤒ ⤓ (5.8.67): a screen up or down; twice quickly, top or end
                        }
                    }
                }
            }
    }
}

/** A faint magnifier in the image's corner: pinch or double-tap to zoom. */
@Composable
private fun ZoomHint(modifier: Modifier) {
    val c = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f)
    androidx.compose.foundation.Canvas(
        modifier.size(36.dp).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f), androidx.compose.foundation.shape.CircleShape)
            .padding(6.dp).semantics { contentDescription = "Pinch or double-tap to zoom" },
    ) {
        val w = size.minDimension
        val r = w * 0.32f
        val cx = w * 0.4f
        val stroke = w * 0.09f
        drawCircle(c, r, androidx.compose.ui.geometry.Offset(cx, cx), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawLine(c, androidx.compose.ui.geometry.Offset(cx + r * 0.7f, cx + r * 0.7f), androidx.compose.ui.geometry.Offset(w * 0.95f, w * 0.95f), stroke * 1.3f, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(c, androidx.compose.ui.geometry.Offset(cx - r * 0.5f, cx), androidx.compose.ui.geometry.Offset(cx + r * 0.5f, cx), stroke)
        drawLine(c, androidx.compose.ui.geometry.Offset(cx, cx - r * 0.5f), androidx.compose.ui.geometry.Offset(cx, cx + r * 0.5f), stroke)
    }
}
