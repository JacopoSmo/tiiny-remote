@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tiinyremote

import androidx.compose.runtime.produceState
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
import androidx.compose.foundation.border
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

// One message in the chat, and a quick result (a translation, a summary).
/** How much was thought so far: "850", then "3k" (5.8.112: under 1,000 it said "0k"). */
internal fun thoughtSize(chars: Int) = if (chars < 1000) "$chars" else "${chars / 1000}k"

@Composable
internal fun ChatBubble(
    m: ChatMsg, live: Boolean, st: StudioViewModel, question: String? = null, onTranslate: ((String) -> Unit)? = null,
    /** Attaches one of the message's images to the next message again. */
    onImage: ((String) -> Unit)? = null,
    /** 🔁 Another model: this answer's question to another model. */
    onAnother: (() -> Unit)? = null,
    /** A match of the chat's 🔍 Search: framed. */
    found: Boolean = false,
    /** The match the search is on now: framed more strongly. */
    current: Boolean = false,
    /** The chat's newest message: its error gets 🔬 Analyse (the log's last minutes fit it). */
    newest: Boolean = false,
    /** When this answer started (kept in the chat's model, so scrolling it off screen doesn't reset the timer). */
    startedAt: Long? = null,
    /** ⏩ Answer now, in the thinking line while it thinks (5.8.22). */
    onAnswerNow: (() -> Unit)? = null,
    /** ↻ Again with more room: the newest answer, cut off or answered early (5.8.22: in the answer's row). */
    onMoreRoom: (() -> Unit)? = null,
    /** Its word: "Again with more room", or "Ask again" after a broken connection. */
    moreRoomLabel: String = "Again with more room",
    /** ✎ Edit and ask again: the newest question (5.8.22). */
    onEdit: (() -> Unit)? = null,
    /** 🗣 Read aloud (5.8.119): reads this answer, or stops the reading while [reading]. */
    onRead: (() -> Unit)? = null,
    reading: Boolean = false,
    /** What to say under an answer that was read, or couldn't be. */
    readNote: String? = null,
    /** ■ Stop reading (5.8.124): this answer is read aloud as it is written; ends the reading, not the writing. */
    onStopReading: (() -> Unit)? = null,
) {
    val mine = m.role == "user"
    var showThinking by rememberSaveable { mutableStateOf(false) }
    var langs by remember { mutableStateOf(false) }
    var shareMenu by remember { mutableStateOf(false) }
    var copyMenu by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth(0.88f).then(
                if (found) Modifier.border(if (current) 3.dp else 1.dp, MaterialTheme.colorScheme.tertiary, CardDefaults.shape) else Modifier,
            ),
        ) {
            Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (m.image != null) ChatImagesRow(m, live, st, mine, onImage)
                m.fileName?.let { Text("📄 $it", style = MaterialTheme.typography.bodySmall) }
                // ⏩ Answer now is there for as long as the model works on this answer without writing it (5.8.158):
                // thinking, searching, reading a page, in any step. It was only there before the answer's first
                // word, so once an interim line stood ("I'll try the comparison pages…") only ■ Stop was left.
                // While text is arriving it is away: there is nothing to cut short then. "Arriving": within 1.5 s.
                val writing by androidx.compose.runtime.produceState(false, m.text.length, live) {
                    if (live && m.text.isNotEmpty()) { value = true; kotlinx.coroutines.delay(1500); value = false } else value = false
                }
                val canNow = live && !mine && onAnswerNow != null && !writing
                val nowNote = "No more thinking or searching: the model answers from what it has"
                if (m.reasoning.isNotBlank()) {
                    // While thinking: how long and how much so far (5.8.21), so you can tell whether waiting is worth it.
                    // The start comes from the chat (5.8.22): kept here, it began at 0:00 again after scrolling away and back.
                    val thinkingNow = live && m.text.isEmpty()
                    val fallbackStart = remember(thinkingNow) { System.currentTimeMillis() }
                    val started = startedAt ?: fallbackStart
                    val heatCtx = androidx.compose.ui.platform.LocalContext.current
                    val tick by androidx.compose.runtime.produceState(0L to Double.NaN, thinkingNow, started) {
                        while (thinkingNow) {
                            value = (System.currentTimeMillis() - started) / 1000 to NasTempsCache.hottest()
                            kotlinx.coroutines.delay(1000)
                        }
                    }
                    val secs = tick.first
                    // 🌡 Over your heat limit while it thinks (5.8.22): a long think on a hot Tiiny is worth knowing about.
                    val hot = tick.second.takeIf { !it.isNaN() && HeatAlert.on(heatCtx) && it > HeatAlert.limit(heatCtx) }
                    androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) {
                        TextButton(onClick = { showThinking = !showThinking }, modifier = Modifier.hint("Show or hide what the model thought before answering")) {
                            SignText("💭 " + if (showThinking) "Hide thinking" else if (thinkingNow)
                                "Thinking… %d:%02d · %s characters".format(secs / 60, secs % 60, thoughtSize(m.reasoning.length)) +
                                    (hot?.let { " · 🌡 ${Math.round(it)} °C" } ?: "")
                            else "Show thinking")
                        }
                        // ⏩ Answer now: beside the thinking it would cut short, with its word (5.8.22; it was by Stop).
                        // Here while nothing of the answer stands yet; after that at the bubble's end (below), where
                        // you are reading: a long answer's 💭 line is far above by then.
                        if (canNow && m.text.isEmpty() && onAnswerNow != null) TextButton(onClick = onAnswerNow) { BtnLabel("Answer now", symbol = "⏩", note = nowNote) }
                    }
                    if (showThinking) Text(m.reasoning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                m.by?.let { SignText("🔁 Answer by $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                if (m.text.isNotEmpty()) SelectionContainer { if (mine) Text(m.text) else MarkdownText(m.text) }
                else if (live && m.reasoning.isBlank() && m.status.isBlank()) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                // The app's own error (it starts the answer, or follows what came before it): the likely next step as a button.
                if (!mine && !live) appErrorOf(m.text)?.let { NextStepButtons(it, analyse = newest) }
                for (r in m.results) ResultCard(r, st, expanded = true)
                if (m.sources.isNotEmpty()) {
                    val uri = androidx.compose.ui.platform.LocalUriHandler.current
                    Text("Sources", style = MaterialTheme.typography.labelLarge)
                    for ((i, src) in m.sources.take(12).withIndex()) {
                        Text(
                            "${i + 1}. ${src.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            // Only web addresses open: a source can't launch another app through intent:// or similar.
                            modifier = Modifier.clickable {
                                if ((src.url.startsWith("https://", true) || src.url.startsWith("http://", true)) && !WebSearch.linkIntoHome(src.url)) runCatching { uri.openUri(src.url) }
                            },
                        )
                    }
                }
                // Bottom right: copy a question; share (or copy) and translate an answer. Words, signs or both, as set in Settings.
                // A to Z: ⧉ Copy, ✎ Edit (the newest question: back into the box, to change and send again).
                if (mine && m.text.isNotBlank()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { clipboard.setText(AnnotatedString(m.text.trim())) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy your message") }
                    if (onEdit != null) TextButton(onClick = onEdit) { BtnLabel("Edit", symbol = "✎", note = "Back into the box, to change and send again") }
                }
                if (mine && m.text.isBlank() && onEdit != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onEdit) { BtnLabel("Edit", symbol = "✎", note = "Back into the box, to change and send again") }
                }
                if (!mine && !live && m.text.isNotBlank()) androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    // Copy or share this answer, alone or with the question it answers.
                    val pair = if (question != null) "Question:\n${question.trim()}\n\nAnswer:\n${m.text.trim()}" else m.text.trim()
                    fun share(text: String) = runCatching {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, text)
                        ctx.startActivity(android.content.Intent.createChooser(send, "Share"))
                    }
                    // A to Z (5.8.22): ↻ Again with more room, 🔁 Another model, ⧉ Copy, 🗣 Read aloud (5.8.119), Share, Translate.
                    if (onMoreRoom != null) TextButton(onClick = onMoreRoom) { BtnLabel(moreRoomLabel, symbol = "↻", tag = "×2".takeIf { moreRoomLabel != "Ask again" }, note = "The same question once more, with twice the room to think") }
                    if (onAnother != null) TextButton(onClick = onAnother) { BtnLabel("Another model", symbol = "🔁", note = "Ask a model you pick the same question; its answer comes at the end") }
                    // Copy and Share offer the same two (5.8.26): Answer, Question and answer.
                    Box {
                        TextButton(onClick = { if (question != null) copyMenu = true else clipboard.setText(AnnotatedString(m.text.trim())) }) {
                            BtnLabel("Copy", symbol = "⧉", note = "Copy this answer, alone or with its question")
                        }
                        ScaledDropdownMenu(expanded = copyMenu, onDismissRequest = { copyMenu = false }) {
                            DropdownMenuItem(text = { Text("Answer") }, onClick = { copyMenu = false; clipboard.setText(AnnotatedString(m.text.trim())) })
                            DropdownMenuItem(text = { Text("Question and answer") }, onClick = { copyMenu = false; clipboard.setText(AnnotatedString(pair)) })
                        }
                    }
                    if (onRead != null && appErrorOf(m.text) == null) TextButton(onClick = onRead) {
                        BtnLabel(if (reading) "Stop" else "Read aloud", symbol = if (reading) "■" else "🗣",
                            note = if (reading) "Stop reading this answer" else "Hear this answer: code and tables are named, not read; with the Read aloud model chosen in Create")
                    }
                    Box {
                        TextButton(onClick = { if (question != null) shareMenu = true else share(m.text.trim()) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "This answer, alone or with its question, to another app") }
                        ScaledDropdownMenu(expanded = shareMenu, onDismissRequest = { shareMenu = false }) {
                            DropdownMenuItem(text = { Text("Answer") }, onClick = { shareMenu = false; share(m.text.trim()) })
                            if (question != null) DropdownMenuItem(text = { Text("Question and answer") }, onClick = { shareMenu = false; share(pair) })
                        }
                    }
                    if (onTranslate != null && appErrorOf(m.text) == null) Box {
                        TextButton(onClick = { langs = true }) { BtnLabel("Translate", symbol = SIGN_TRANSLATE, note = "This answer in another language") }
                        ScaledDropdownMenu(expanded = langs, onDismissRequest = { langs = false }) {
                            for (lang in TRANSLATE_LANGUAGES) {
                                DropdownMenuItem(text = { Text(lang) }, onClick = { langs = false; onTranslate(lang) })
                            }
                        }
                    }
                }
                if (!mine && !live && readNote != null) Text(readNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (live && onStopReading != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!readNote.isNullOrBlank()) Text(readNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = onStopReading) { BtnLabel("Stop reading", symbol = "■", note = "Stop reading this answer aloud; it goes on being written") }
                }
                // ⏩ Answer now at the bubble's end, beside what the model is doing: once part of the answer stands
                // (the 💭 line is far above then), and for a model that doesn't think and so has no 💭 line.
                val nowHere = canNow && onAnswerNow != null && (m.text.isNotEmpty() || (m.reasoning.isBlank() && m.status.isNotBlank()))
                if (live && (m.status.isNotBlank() || nowHere)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (m.status.isNotBlank()) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(Space.gap))
                        }
                        Text(m.status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (nowHere && onAnswerNow != null) TextButton(onClick = onAnswerNow) { BtnLabel("Answer now", symbol = "⏩", note = nowNote) }
                    }
                }
            }
            // The answer being made: a thin moving stripe along its bottom edge (5.8.159), from the first moment to the
            // last word. The small circle showed only until the first thinking or status came.
            if (live && !mine) LiveStripe()
        }
    }
}

/** A summary or translation from the helper, to read, copy or share. */
@Composable
internal fun QuickResult(title: String, text: String, onClose: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text(title) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer { MarkdownText(text) }
            }
        },
        confirmButton = {
            run {
                TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy this text") }
                TextButton(onClick = {
                    runCatching {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, text)
                        ctx.startActivity(android.content.Intent.createChooser(send, title))
                    }
                }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send this text to another app") }
            }
        },
    )
}

/**
 * A message's images as thumbnails: a tap attaches one again; under each (in your messages), ◎ Full size keeps it at
 * full size when the chat goes on (shown while it can still be kept, or once kept).
 */
@Composable
private fun ChatImagesRow(m: ChatMsg, live: Boolean, st: StudioViewModel, mine: Boolean, onImage: ((String) -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        m.images.forEachIndexed { i, u ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bmp by produceState<android.graphics.Bitmap?>(null, u) {
                    value = withContext(Dispatchers.IO) { ChatImages.thumb(u) }
                }
                val shape = RoundedCornerShape(6.dp)
                bmp?.let {
                    Image(
                        it.asImageBitmap(), "Image ${i + 1}" + if (onImage != null) ": tap to attach it again" else "",
                        Modifier.size(64.dp).clip(shape).clickable(enabled = onImage != null && !live) { onImage?.invoke(u) },
                        contentScale = ContentScale.Crop,
                    )
                } ?: Box(Modifier.size(64.dp))
                if (mine && (!m.imagesSmall || i in m.fullImages)) FilterChip(
                    selected = i in m.fullImages, enabled = !live, modifier = Modifier.whyOff(off(live to "Wait for the answer first.")).hint("Keep this image at full size when older images shrink"),
                    onClick = { st.markFull(m, i, i !in m.fullImages) },
                    label = { Text("◎ Full size", style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }
    Text(
        "🖼 " + (if (m.images.size == 1) "1 image" else "${m.images.size} images") +
            (if (m.fullImages.isNotEmpty()) " (${m.fullImages.size} full size)" else "") +
            (if (onImage != null) " · tap one to attach it again" else ""),
        style = MaterialTheme.typography.bodySmall,
    )
}

/**
 * 📌 Keep the chat model loaded (5.8.45): what the chat was asked to make didn't fit beside the chat model, so it
 * wasn't made. Said here whatever the model writes; "Make it anyway" makes it with Create's choice, the chat model
 * unloaded for it and loaded back afterwards.
 */
@Composable
internal fun NoRoomCard(ask: NoRoomAsk, busy: Boolean, onMake: () -> Unit, onDrop: () -> Unit) {
    val chat = ask.beside.substringAfterLast('/')
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SignText(
                (if (ask.why.isBlank()) "📌 The ${ask.what} wasn't made: no model for it fits beside $chat, which stays loaded (Chat options → Keep chat model). "
                else "📌 The ${ask.what} wasn't made beside $chat" + (if (ask.second) ", also on the second try with the other models unloaded" else "") +
                    ". The Tiiny's reason: ${ask.why}. ") +
                    "Make it anyway uses ${ask.model.substringAfterLast('/')}: $chat is unloaded for it and loaded back afterwards, and reads the conversation again.",
                style = MaterialTheme.typography.bodySmall,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                OutlinedButton(onClick = onMake, enabled = !busy, modifier = Modifier.whyOff(off(busy to "Wait for the answer first."))) {
                    BtnLabel("Make it anyway", symbol = "🛠", note = "Make it with Create's model; the chat model makes room and is loaded back afterwards")
                }
                TextButton(onClick = onDrop) { BtnLabel("Not now", symbol = "✕", note = "Leave it; the chat model stays loaded") }
            }
        }
    }
}

/**
 * ♻ Make more with it? (5.8.46): models were unloaded for what the chat just made. Asked before they swap back, so a
 * second image doesn't load everything twice. Yes: the model stays for the next one, then this asks again. No, or no
 * answer in five minutes: it is unloaded and the others are loaded back.
 */
@Composable
internal fun MakeMoreCard(hold: MakeHold, onYes: () -> Unit, onNo: () -> Unit) {
    val name = hold.model.substringAfterLast('/')
    val out = hold.unloaded.joinToString(", ") { it.substringAfterLast('/') }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            SignText(
                if (hold.kept) "♻ $name stays loaded for more. Unloaded meanwhile: $out. Ask for the next one; without one for $HOLD_KEPT_MIN minutes it all swaps back."
                else "♻ Make more with $name? Unloaded for it: $out. Yes keeps it loaded for the next one; No unloads it and loads those back. " +
                    "No answer in $HOLD_ASK_MIN minutes counts as No.",
                style = MaterialTheme.typography.bodySmall,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // The ✕ button last, as everywhere (5.8.112).
                if (!hold.kept) OutlinedButton(onClick = onYes) {
                    BtnLabel("Yes", symbol = "♻", note = "Keep $name loaded for the next one; the others stay unloaded until then")
                }
                OutlinedButton(onClick = onNo) {
                    BtnLabel(if (hold.kept) "Done" else "No", symbol = "✕", note = "Unload $name and load the others back")
                }
            }
        }
    }
}

/**
 * ■ Stopped, but the Tiiny still writes the stopped answer (5.8.22): said under the chat; after a minute, ■ Interrupt
 * on the Tiiny (tap twice) ends every chat answer there. The models stay loaded.
 */
@Composable
internal fun StoppedButStill(chat: String) {
    val still by StopCheck.still.collectAsState()
    val s = still?.takeIf { it.chat == chat } ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val secs by androidx.compose.runtime.produceState(0L, s) {
        while (true) { value = (System.currentTimeMillis() - s.since) / 1000; kotlinx.coroutines.delay(1000) }
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            // A NAS job runs (5.8.44): the model may be busy with that, not with the stopped answer. Read with the clock.
            val nasJob = remember(secs / 5) { NasNow.running }
            var askNas by remember { mutableStateOf(false) }
            Text(
                "⏳ The Tiiny is still finishing the stopped answer (${s.name}, %d:%02d). It stops by itself at the answer's length limit.".format(secs / 60, secs % 60) +
                    (nasJob?.let { " The NAS is running a job ($it); the model may be busy with that." } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            if (askNas) ScaledAlertDialog(
                onDismissRequest = { askNas = false },
                title = { Text("Interrupt on the Tiiny?") },
                text = { Text("The NAS is running \"${nasJob ?: "a job"}\". Interrupting ends every chat answer on the Tiiny, that job's current answer too; the job goes on with its next step, and the models stay loaded. Images, video, OCR and 3D go on.") },
                confirmButton = { StopButton(onClick = { askNas = false; StopCheck.interrupt(ctx) }, text = "Interrupt", note = "End every chat answer on the Tiiny now, the NAS job's current answer too") },
                dismissButton = { TextButton(onClick = { askNas = false }) { BtnLabel("Cancel", symbol = "✕", note = "Leave the Tiiny as it is") } },
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (secs >= 60 && nasJob != null) DangerButton("Interrupt on the Tiiny", onClick = { askNas = true }, symbol = "■",
                    note = "Stop it on the Tiiny now; asks first, as the NAS is running a job there")
                else if (secs >= 60) DangerButton("Interrupt on the Tiiny", onClick = { StopCheck.interrupt(ctx) }, symbol = "■", twice = true,
                    asks = "Tap again: ends every chat answer on the Tiiny", note = "Stop it on the Tiiny now; ends every chat answer running there")
                TextButton(onClick = { StopCheck.dismiss() }) { BtnLabel("Hide", symbol = "✕", note = "Hide this line; the Tiiny finishes by itself") }
            }
        }
    }
}
