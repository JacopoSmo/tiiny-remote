package app.tiinyremote

import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
    .distinct().sorted() // A–Z, as every menu (5.8.76)

/** Translate → Photo's Reading model menu: [ocr] (Automatic first), then a heading and the [chat] models, if any. */
internal fun readerMenu(ocr: List<Pair<String, String>>, chat: List<Pair<String, String>>): List<Pair<String, String>> =
    if (chat.isEmpty()) ocr else ocr + (MENU_HEADING to "Chat models that see images") + chat

/** A document up to this long goes into the box to check or shorten; a longer one is kept whole beside it. */
private const val DOC_IN_BOX = 20_000

/**
 * Translate: typed text, the text in a photo (a menu, a sign), or speech. Text needs a loaded chat model; a photo is
 * read by a chat model that sees images, or an OCR model; speech by the ASR model. Models that must load for it are
 * loaded and your models put back afterwards.
 */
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
    // The result is kept for each of Photo, Speech and Text while the app runs (5.8.54: it was gone after a look at
    // another page or another of the three, and a translation that finished meanwhile was lost).
    var result by remember(mode) { mutableStateOf(TranslateKept.results[mode]?.first) }
    var detected by remember(mode) { mutableStateOf(TranslateKept.results[mode]?.second.orEmpty()) }
    // The language the shown result is in (5.8.44: its heading followed the To menu, also after you changed it).
    var into by remember(mode) { mutableStateOf(TranslateKept.results[mode]?.third.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.SideEffect { result.let { r -> if (r != null) TranslateKept.results[mode] = Triple(r, detected, into) else TranslateKept.results.remove(mode) } }
    // Kept also when this page isn't on the screen as the translation arrives.
    val startedIn = mode
    val startedInto = to
    val modelsNow = s.models
    // What came of the speaking: kept for Play again, and played here once unless it was heard as the Tiiny spoke it.
    val heard: (String, TranslateSpeak.Said) -> Unit = { slot, said ->
        TranslateKept.spoken[slot] = said
        if (said.file.isNotBlank() && !said.live) runCatching { Player.stop(); Player.toggle(st.translateSaidFile(slot)) }
    }
    val done: (Pair<String, String>) -> Unit = { (src, text) ->
        TranslateKept.results[startedIn] = Triple(text, src, startedInto); detected = src; result = text
        // The third step (5.8.61): said aloud, unless Speaking model is Off. Played here once, unless it was
        // already heard as the Tiiny spoke it.
        st.speakTranslation(text, startedInto, modelsNow, startedIn) { said -> heard(startedIn, said) }
    }
    // Asked from outside (Quick Settings tile, widget, shortcut): the copied text goes in, ready to translate.
    // Text shared from another app (Shared): in the box.
    val sharedText by Nav.translateText.collectAsState()
    LaunchedEffect(sharedText) { sharedText?.let { t -> Nav.translateText.value = null; TranslateKept.results.remove("text"); mode = "text"; inputKept = t; doc = null; result = null; error = null } }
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
    var speaker by remember { mutableStateOf(st.setting("translate.speaker", TranslateSpeak.OFF)) }
    // Automatic with no chat model loaded: one is loaded for the job (the recommended one), so any installed one will do.
    val chatReady = s.models.any { it.isChat && it.id !in s.unavailable }
    val visionReady = s.models.any { it.isChat && it.seesImages && (it.running || it.id == reader) }
    val hasOcr = s.models.any { it.isOcr }
    val hasAsr = s.models.any { it.isAsr }
    val needs = when {
        !chatReady -> "Translating needs a chat model on the Tiiny: download one in Models → Store."
        mode == "photo" && !visionReady && !hasOcr -> "For photos, load a chat model that sees images, or install a Read text (OCR) model."
        mode == "voice" && !hasAsr -> "For speech, install a Transcribe (ASR) model, e.g. Qwen3-ASR."
        else -> null
    }

    val pageScroll = rememberScrollState()
    // Where the translation starts on the page (scroll pixels), for ⤒ ⤓; -1 before there is one.
    var resultTop by remember { mutableStateOf(-1) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(Space.page), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        Chips(
            listOf("photo" to choiceLabel("📷", "Photo"), "voice" to choiceLabel("👂", "Speech"), "text" to choiceLabel("Aa", "Text")),
            mode,
            notes = mapOf(
                "photo" to "Photo: the text in an image is read and translated",
                "voice" to "Speech: a recording or an audio file is written down and translated",
                "text" to "Text: what you type, or a document's text, is translated",
            ),
        ) { mode = it; st.setSetting("translate.mode", it); result = null; error = null }
        // The models this translation uses (5.8.53), fitting the source; "Automatic" is how it chose before.
        // A model that isn't loaded is loaded for the job, and your models go back afterwards.
        // ● loaded, ○ not, as in Chat's and Code's model menus.
        fun menu(of: List<ModelInfo>) = listOf("" to "Automatic") + of.filter { it.id !in s.unavailable }.sortedBy { it.name.lowercase() }
            .map { it.id to (if (it.running) "● " else "○ ") + it.name.substringAfterLast('/') }
        // The reading models (OCR) first, as in Create → OCR, then the chat models that see images under a heading of
        // their own (5.8.87: all stood in one A–Z list, and the menu looked unlike Create's).
        if (mode == "photo") SettingDropdown("Reading model", readerMenu(
            menu(s.models.filter { it.isOcr }), menu(s.models.filter { it.isChat && it.seesImages }).drop(1),
        ), reader) { reader = it; st.setSetting("translate.reader", it) }
        if (mode == "voice") SettingDropdown("Listening model", menu(s.models.filter { it.isAsr }), listener) { listener = it; st.setSetting("translate.listener", it) }
        // By your Translate test, best first (5.8.122), for the direction chosen below where it was tested.
        val translators = remember(s.models, from, to, s.unavailable) {
            listOf("" to "Automatic") + st.tests.translatorOptions(s.models.filter { it.isChat && it.id !in s.unavailable }, from, to)
        }
        SettingDropdown("Translating model", translators, translator) { translator = it; st.setSetting("translate.model", it) }
        // The third step (5.8.61): Off first (as it was before), then Automatic and the installed speaking models.
        SettingDropdown("Speaking model", listOf(TranslateSpeak.OFF to "Off") + menu(s.models.filter { it.isSpeech }), speaker) { speaker = it; st.setSetting("translate.speaker", it) }
        if (speaker != TranslateSpeak.OFF && s.models.none { it.isSpeech && it.id !in s.unavailable })
            Text("For speaking, install a Read aloud model, e.g. ${Recs.voiceExample()} (Models → Store). Until then the translation is shown, not said.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Explain("Speaking model: the translation is said aloud after it appears (up to 3,000 characters), in the voice saved in Create → Voice where the model takes it, " +
            "else in the model's own (also when the model refuses the saved voice; a line says so). Off: not said by itself. Automatic: a loaded Read aloud model, else the recommended small one. " +
            "A model that doesn't speak the language says nothing, and a line under the translation says so. Automatic then tries your next Read aloud model, and remembers which model doesn't speak which language. 🗣 Say aloud under a translation says it whenever you like, with the model chosen here (Off: as Automatic).")
        Explain("When a model has to be let in for a step, the helper makes room first, then the decision model, then the other small ones; the models chosen here go only when nothing else is enough. All come back afterwards.")
        Explain("● loaded, ○ not. Automatic: a loaded chat model translates; if none is loaded, the recommended one is loaded for it" + (if (mode == "photo") ". A loaded Read text model reads the photo, else a loaded chat model that sees images. Unlimited-Ocr refuses a very tall image whole, so it gets a long screenshot in parts" else if (mode == "voice") ". A Transcribe model listens" else "") + ". A model that isn't loaded is loaded for the job and your models go back afterwards; While another job has the Tiiny, a translation waits its turn (⏩ Translate now starts it anyway, after asking: beside a running job it may time out, and slows that job).")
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
            else -> Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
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
                    // ⤒ sits here, above the ✕, until there is a translation (5.8.84): at the bottom right of the page
                    // it covered the ■ Stop of the line under the Translate button.
                    Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
                        if (result == null && pageScroll.canScrollBackward) Box(Modifier.padding(end = 4.dp)) {
                            JumpButton("⤒", "Up: to the top of the page", { scope.launch { pageScroll.animateScrollTo(0) } }, { scope.launch { pageScroll.animateScrollTo(0) } })
                        }
                        ClearX(input.isNotEmpty(), { inputKept = "" })
                    }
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
        // Always (5.8.55), also with its models loaded: 5.8.54 let such a translation start beside a running job, and
        // on 17 Dec one beside an image got no answer for 10 minutes while the image, 6 minutes alone, wasn't done after 17.
        val waitWhy = waitReason(st)
        var waitQueued by remember { mutableStateOf(false) }
        fun go() {
            result = null
            error = null
            into = to
            TranslateKept.spoken.remove(mode)
            Player.stop()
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
        HelperLine(st)
        // While it works (5.8.159): the stripe under the line that says what it is doing. A translation comes whole,
        // not word by word, so there is no half-written result to put it on.
        if (busy != null) LiveStripe()
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { r ->
            Card(Modifier.fillMaxWidth().onGloballyPositioned { resultTop = it.positionInParent().y.toInt() }) {
                Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    Text(
                        (if (detected.isNotBlank()) "$detected → " else "") + into.ifBlank { to },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    SelectionContainer { MarkdownText(r) }
                    // One row, A to Z (5.8.63): Copy, Play again (once something was said), Say aloud, Share; it wraps
                    // where it doesn't fit.
                    androidx.compose.foundation.layout.FlowRow {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(r)) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy the translation") }
                        TranslateKept.spoken[mode]?.takeIf { it.file.isNotBlank() }?.let { said ->
                            val playing = Player.playing == said.file
                            TextButton(onClick = { runCatching { Player.toggle(st.translateSaidFile(mode)) } }) {
                                BtnLabel(if (playing) "Stop" else "Play again", symbol = if (playing) "■" else "▶", note = "Hear what was said again, or stop it")
                            }
                        }
                        // 🗣 Say aloud (5.8.62): the translation that is here, by the Speaking model chosen now (Off: as
                        // Automatic), without translating again.
                        val intoNow = TranslateKept.results[mode]?.third ?: to
                        TextButton(
                            onClick = { Player.stop(); TranslateKept.spoken.remove(mode); st.speakTranslation(r, intoNow, s.models, mode, asked = true) { said -> heard(mode, said) } },
                            enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING)),
                        ) { BtnLabel("Say aloud", symbol = "🗣", note = "Say this translation aloud with the Speaking model chosen above (Off: as Automatic); nothing is translated again") }
                        TextButton(onClick = {
                            runCatching {
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_TEXT, r)
                                ctx.startActivity(android.content.Intent.createChooser(send, "Share"))
                            }
                        }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send the translation to another app") }
                    }
                    // Said aloud (5.8.61): why it wasn't said, or in whose voice.
                    TranslateKept.spoken[mode]?.let { said ->
                        if (said.why.isNotBlank()) Text("🗣 ${said.why}", style = MaterialTheme.typography.bodySmall)
                        else if (said.note.isNotBlank()) Text("🗣 ${said.note}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    // ⤒ ⤓ (5.8.67): between the top and the translation; twice quickly, to the top or the end of a long text.
    // Until there is a translation, ⤒ is in the text box instead (5.8.84). A photo, a recording or a document has no
    // box: there the pair stays here. While a step runs (also Speaking, after a translation) it moves up, out of the way of the line with ■ Stop.
    val inBox = result == null && mode == "text" && doc == null
    val stepRuns = st.helper.collectAsState().value != null
    if (!inBox) JumpButtons(pageScroll, "part", lift = if (stepRuns) 56.dp else 0.dp, marks = { listOfNotNull(0, resultTop.takeIf { it >= 0 && result != null }) })
    }
}

/** Translate's results while the app runs: Photo, Speech or Text → (the translation, the language found, the language it is in). */
internal object TranslateKept {
    val results = androidx.compose.runtime.mutableStateMapOf<String, Triple<String, String, String>>()
    /** What was said aloud of each (5.8.61): the file to hear again, or why nothing was said. */
    val spoken = androidx.compose.runtime.mutableStateMapOf<String, TranslateSpeak.Said>()
}

