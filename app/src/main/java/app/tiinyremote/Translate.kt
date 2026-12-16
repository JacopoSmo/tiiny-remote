package app.tiinyremote

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Languages for Translate (named in English for the model), the chat's list and a few more. */
private val LANGUAGES = (TRANSLATE_LANGUAGES + listOf("Arabic", "Greek", "Hindi", "Korean", "Russian", "Swedish", "Turkish", "Ukrainian"))
    .distinct().sorted()

/**
 * Translate: typed text, the text in a photo (a menu, a sign), or speech. Text needs a loaded chat model; a photo is
 * read by a chat model that sees images, or an OCR model; speech by the ASR model. Models that must load for it are
 * loaded and your models put back afterwards.
 */
/** A document up to this long goes into the box to check or shorten; a longer one is kept whole beside it. */
private const val DOC_IN_BOX = 20_000

@Composable
fun TranslateScreen(s: UiState, st: StudioViewModel) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val busy by st.helper.collectAsState()
    var mode by rememberSaveable { mutableStateOf(st.setting("translate.mode", "text")) }
    var from by rememberSaveable { mutableStateOf(st.setting("translate.from", "")) }
    val phone = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH)
    var to by rememberSaveable { mutableStateOf(st.setting("translate.to", if (phone in LANGUAGES) phone else "English")) }
    // Long texts stay out of Android's saved state (longTextSaver): it crashed the app in the background.
    var inputKept by rememberSaveable(saver = longTextSaver("translate.input")) { mutableStateOf<String?>("") }
    val input = inputKept.orEmpty()
    var photo by remember { mutableStateOf<PickedImage?>(null) }
    var audio by remember { mutableStateOf<PickedAudio?>(null) }
    // A document for Text (5.8.24): a short one goes into the box; a long one is kept here whole and translated in parts.
    var doc by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reading by remember { mutableStateOf(false) }
    var result by rememberSaveable(saver = longTextSaver("translate.result")) { mutableStateOf<String?>(null) }
    var detected by rememberSaveable { mutableStateOf("") }
    // The language the shown result is in (5.8.44: its heading followed the To menu, also after you changed it).
    var into by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val done: (Pair<String, String>) -> Unit = { (src, text) -> detected = src; result = text }
    // Asked from outside (Quick Settings tile, widget, shortcut): the copied text goes in, ready to translate.
    // Text shared from another app (Shared): in the box.
    val sharedText by Nav.translateText.collectAsState()
    LaunchedEffect(sharedText) { sharedText?.let { t -> Nav.translateText.value = null; mode = "text"; inputKept = t; doc = null; result = null; error = null } }
    val clip by Nav.translateClip.collectAsState()
    LaunchedEffect(clip) {
        if (clip) {
            Nav.translateClip.value = false
            val t = clipboard.getText()?.text.orEmpty()
            mode = "text"
            if (t.isNotBlank()) { inputKept = t; doc = null; result = null; error = null } else error = "Nothing copied yet: copy a text, then try again."
        }
    }

    val chooser = remember { OpenDocumentAt() }
    val pickDoc = rememberLauncherForActivityResult(chooser) { uri ->
        if (uri != null) scope.launch {
            FileStart.picked(ctx, FileStart.tool("translate"), uri)
            reading = true
            error = null
            try {
                val f = withContext(Dispatchers.IO) { Docs.read(ctx, uri) }
                val whole = (f.full ?: f.text).trim()
                when {
                    whole.isBlank() -> error = "No text in ${f.name}: a scanned page is an image, so use 📷 Photo (or Create → Read text) for it."
                    whole.length <= DOC_IN_BOX -> { inputKept = whole; doc = null }
                    else -> { doc = f.name to whole; inputKept = "" }
                }
                result = null
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that file."
            } finally {
                reading = false
            }
        }
    }

    // Translate's own model choices ("" = automatic).
    var translator by remember { mutableStateOf(st.setting("translate.model", "")) }
    var reader by remember { mutableStateOf(st.setting("translate.reader", "")) }
    var listener by remember { mutableStateOf(st.setting("translate.listener", "")) }
    val chatReady = s.models.any { it.isChat && (it.running || it.id == translator) }
    val visionReady = s.models.any { it.isChat && it.seesImages && (it.running || it.id == reader) }
    val hasOcr = s.models.any { it.isOcr }
    val hasAsr = s.models.any { it.isAsr }
    val needs = when {
        !chatReady -> "Load a chat model first (Models): it does the translating."
        mode == "photo" && !visionReady && !hasOcr -> "For photos, load a chat model that sees images, or install a Read text (OCR) model."
        mode == "voice" && !hasAsr -> "For speech, install a Transcribe (ASR) model, e.g. Qwen3-ASR."
        else -> null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chips(
            listOf("photo" to choiceLabel("📷", "Photo"), "voice" to choiceLabel("👂", "Speech"), "text" to choiceLabel("Aa", "Text")),
            mode,
        ) { mode = it; st.setSetting("translate.mode", it); result = null; error = null }
        // The models this translation uses (5.8.53), fitting the source; "Automatic" is how it chose before.
        // A model that isn't loaded is loaded for the job, and your models go back afterwards.
        fun menu(of: List<ModelInfo>) = listOf("" to "Automatic") + of.filter { it.id !in s.unavailable }.sortedBy { it.name.lowercase() }
            .map { it.id to it.name.substringAfterLast('/') + if (it.running) " · loaded" else "" }
        if (mode == "photo") SettingDropdown("Reading model", menu(s.models.filter { it.isOcr || (it.isChat && it.seesImages) }), reader) { reader = it; st.setSetting("translate.reader", it) }
        if (mode == "voice") SettingDropdown("Listening model", menu(s.models.filter { it.isAsr }), listener) { listener = it; st.setSetting("translate.listener", it) }
        SettingDropdown("Translating model", menu(s.models.filter { it.isChat }), translator) { translator = it; st.setSetting("translate.model", it) }
        Explain("Automatic: a loaded chat model translates" + (if (mode == "photo") ", and a loaded chat model that sees images reads the photo, else a Read text (OCR) model" else if (mode == "voice") ", and a Transcribe (ASR) model listens" else "") + ". A model chosen here that isn't loaded is loaded for the job; your models go back afterwards.")
        // From → To, with a swap.
        // Side by side where both fit; on a narrow phone or with big text, From (with ⇄) above To (5.8.41: each was
        // left 71 dp and read "From: Det…").
        val fromBox: @Composable () -> Unit = {
            SettingDropdown("From", listOf("" to "Detect") + LANGUAGES.map { it to it }, from) { from = it; st.setSetting("translate.from", it) }
        }
        val toBox: @Composable () -> Unit = {
            SettingDropdown("To", LANGUAGES.map { it to it }, to) { to = it; st.setSetting("translate.to", it) }
        }
        val swap: @Composable () -> Unit = {
            TextButton(
                onClick = {
                    val f = from
                    from = to; to = f
                    st.setSetting("translate.from", from); st.setSetting("translate.to", to)
                    // The result becomes the text to translate back; a loaded document steps aside for it (5.8.44: it
                    // stayed, hid the box and was what got translated again).
                    result?.let { r -> inputKept = r; doc = null; result = null }
                },
                enabled = from.isNotBlank() && mode == "text", modifier = Modifier.hint("Swap the languages").then(Modifier.whyOff(off(from.isBlank() to "Pick the language to translate from first.", (mode != "text") to "Only for text."))),
            ) { Text("⇄") }
        }
        androidx.compose.foundation.layout.BoxWithConstraints {
            val narrow = maxWidth < (380 * androidx.compose.ui.platform.LocalDensity.current.fontScale).dp
            if (narrow) Column {
                Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { fromBox() }; swap() }
                toBox()
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { fromBox() }
                swap()
                Box(Modifier.weight(1f)) { toBox() }
            }
        }
        when (mode) {
            "photo" -> {
                Text("A menu, a sign, a letter: take a photo or choose one.", style = MaterialTheme.typography.bodySmall)
                // Camera, Gallery, Photos as on every image screen (5.8.24); no strip of recent images here.
                ImagePickerRow(listOfNotNull(photo), 1, st, recent = false) { photo = it.firstOrNull() }
            }
            "voice" -> {
                Text("Record someone speaking, or pick an audio file.", style = MaterialTheme.typography.bodySmall)
                AudioInput(audio, fileKey = FileStart.tool("translate")) { audio = it }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // 📄 File (5.8.24): PDF (its text), Word, Excel, PowerPoint, text.
                OutlinedButton(onClick = {
                    chooser.start = FileStart.at(ctx, FileStart.tool("translate"))
                    runCatching { pickDoc.launch(Docs.MIMES) }.onFailure { error = "No file picker found." }
                }, enabled = !reading) { BtnLabel(if (reading) "Reading…" else "File", symbol = "📄", note = "Pick a document (PDF, Office, text) to translate") }
                val d = doc
                if (d != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📄 ${d.first} · ${"%,d".format(java.util.Locale.ENGLISH, d.second.length)} characters, translated in parts of about 6,000",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { doc = null }) { BtnLabel("Remove", androidx.compose.material.icons.Icons.Filled.Close, note = "Take the document off again") }
                } else Box {
                    OutlinedTextField(
                        input, { inputKept = it }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Text to translate") }, clear = false
                    )
                    ClearX(input.isNotEmpty(), { inputKept = "" }, Modifier.align(Alignment.BottomEnd))
                }
            }
        }
        needs?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        val ready = needs == null && busy == null && when (mode) {
            "photo" -> photo != null
            "voice" -> audio != null
            else -> doc != null || input.isNotBlank()
        }
        // As in Chat (5.8.28): while a test, a job or an answer has the Tiiny, the translation waits by default.
        val waitWhy = waitReason(st)
        var waitQueued by remember { mutableStateOf(false) }
        fun go() {
            result = null
            error = null
            into = to
            when (mode) {
                "photo" -> photo?.let { st.translatePhoto(it.dataUri, to, s.models, done) }
                "voice" -> audio?.let { st.translateSpeech(it, to, s.models, done) }
                else -> st.translateFull(doc?.second ?: input, from, to, s.models, done)
            }
        }
        LaunchedEffect(waitQueued, waitWhy, busy) {
            if (waitQueued && waitWhy == null && busy == null) {
                kotlinx.coroutines.delay(1_500)
                waitQueued = false
                if (ready) go()
            }
        }
        LaunchedEffect(ready, busy) { if (!ready && busy == null) waitQueued = false }
        if (waitQueued) WaitingLine(waitWhy ?: "the work under way", what = "It's translated", nowText = "Translate now", onNow = { waitQueued = false; go() }, onCancel = { waitQueued = false })
        Button(
            onClick = { if (waitWhy != null) waitQueued = true else go() },
            enabled = ready && !waitQueued,
            modifier = Modifier.whyOff(off(waitQueued to "It's waiting already.", (busy != null) to WhyOff.WORKING, (needs != null) to (needs ?: ""), !ready to "Type or pick something to translate first.")).fillMaxWidth().hint("Translate it with a chat model on the Tiiny"),
        ) { SignText(choiceLabel(SIGN_TRANSLATE, "Translate into $to")) }
        busy?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        (if (detected.isNotBlank()) "$detected → " else "") + into.ifBlank { to },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    SelectionContainer { MarkdownText(r) }
                    Row {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(r)) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy the translation") }
                        TextButton(onClick = {
                            runCatching {
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_TEXT, r)
                                ctx.startActivity(android.content.Intent.createChooser(send, "Share"))
                            }
                        }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send the translation to another app") }
                    }
                }
            }
        }
    }
}
