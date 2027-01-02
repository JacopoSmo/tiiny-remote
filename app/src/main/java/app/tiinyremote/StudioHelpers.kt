package app.tiinyremote
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import app.tiinyremote.StudioViewModel.ToChat

// StudioViewModel: helpers (tags, lyrics, transcription, translation), "Edit this" and continuing songs.

/**
 * Translate's own models, which make room last while one of its steps lets a model in (5.8.64, 5.8.65): the one that
 * translates (chosen under Translate if it is loaded, else the largest loaded chat model that isn't the helper), and
 * the reading and listening models chosen there, used a moment ago or about to be. They go only when the helper, the
 * decision model and everything else aren't enough. On 18 Dec 10:05 a reading model that needed 6% of the NPU unloaded
 * DaisyRose, 56%, which translated 70 seconds later and had to be loaded again.
 */
internal fun StudioViewModel.translateStays(models: List<ModelInfo>): Set<String> {
    val chosen = setting("translate.model", "")
    val helper = Tools.KeepLoaded.helper
    val translator = models.firstOrNull { it.id == chosen && it.running }
        ?: models.filter { it.isChat && it.running && it.id != helper }.maxByOrNull { it.npuUsage ?: 0.0 }
        ?: models.filter { it.isChat && it.running }.maxByOrNull { it.npuUsage ?: 0.0 }
    val steps = listOf(setting("translate.reader", ""), setting("translate.listener", "")).filter { id -> models.any { it.id == id && it.running } }
    return setOfNotNull(translator?.id) + steps
}

/**
 * Runs a helper with a model of the given kind: a loaded one if there is one, else the one picked for that tool,
 * loaded for the job (making room) with your models put back afterwards, like Tiiny Studio does.
 */
internal fun StudioViewModel.helperRun(label: String, tool: String, models: List<ModelInfo>, fits: (ModelInfo) -> Boolean, block: (DeviceClient, String) -> String, onDone: (String) -> Unit) {
    // What the caller wished for this one run (Translate's own model menus, and where "Go to job" leads).
    val (prefer, goTo) = helperWish
    helperWish = "" to ""
    // Models that stay loaded while this one's model is let in (5.8.64): Translate's translating model, needed next.
    val stay = helperStay
    helperStay = emptySet()
    if (_helper.value != null) { note("Wait a moment: ${_helper.value}"); return }
    val fitting = models.filter(fits)
    // Writing helpers use the fast helper model when it's loaded.
    val cfgNow = settingsStore.load()
    val fast = if (tool == "chat") cfgNow.activeHelper.ifBlank { null } else null
    // Switched off in the chat menu: the helper isn't used even if it's loaded (unless it's the only model there is).
    val off = cfgNow.helperModel.takeIf { !cfgNow.helperOn && it.isNotBlank() }
    val ok = if (off != null && fitting.any { it.id != off }) fitting.filter { it.id != off } else fitting
    val model = fitting.firstOrNull { prefer.isNotBlank() && it.id == prefer } ?: ok.firstOrNull { it.running && it.id == fast } ?: ok.firstOrNull { it.running && it.id == pick(tool) } ?: ok.firstOrNull { it.running }
        ?: ok.firstOrNull { it.id == pick(tool) } ?: ok.firstOrNull()
    if (model == null) {
        note(
            when (tool) {
                "chat" -> "This needs a chat model loaded on the Tiiny."
                "ocr" -> "Reading text from an image needs a Read text (OCR) model (or a chat model that sees images) on the Tiiny."
                "describe" -> "This needs a chat model that sees images, loaded on the Tiiny."
                "speech" -> "Saying it aloud needs a Read aloud model on the Tiiny."
                else -> "This needs a Transcribe (ASR) model on the Tiiny."
            },
        )
        return
    }
    // A helper whose model is already loaded swaps nothing; one that must load its model waits for the device.
    val swaps = !model.running
    if (swaps && !deviceBusy.compareAndSet(false, true)) {
        note("Wait for the running job: the helper would have to swap models.")
        return
    }
    _helper.value = label
    helperStop.set(false)
    if (!model.running) note("Loading ${model.name} for this, then your models go back.")
    viewModelScope.launch {
        var freed = false
        fun free() {
            if (freed) return
            freed = true
            _helper.value = null
            if (swaps) deviceBusy.value = false
        }
        try {
            val out = withContext(Dispatchers.IO) {
                // ■ Stop (5.8.83): heard while a model loads, between steps and while the Tiiny is busy; a request
                // under way is broken off. The models come back all the same.
                val c = client().also { it.stopCheck = { helperStop.get() }; helperClient = it }
                val p = Progress(update = { m, _ -> Work.step(m); if (!helperStop.get()) _helper.value = m }, cancelled = { helperStop.get() })
                Work.job(model.id, label.trimEnd('…', '.', ' '), goTo) {
                    // The job's own models go only when nothing else is enough (5.8.65; 5.8.64 kept them by unloading
                    // the decision model first, whose reload the Tiiny then dropped 3 of 3 times).
                    val unloaded = Tools.makeRoom(c, model.id, p, stay = stay - model.id)
                    try {
                        // The load is over: "Loading …" no longer stands beside the job (5.8.66; on 19 Dec it read
                        // "Reading the photo · Loading Unlimited-Ocr · for 1 min 36 s" with the model long loaded).
                        Work.step("")
                        if (helperStop.get()) throw MediaException("Stopped")
                        _helper.value = label
                        block(c, model.id).also { if (helperStop.get()) throw MediaException("Stopped") }
                    } finally {
                        Tools.putBack(c.apart(), model.id, unloaded, Progress(p.update) { false })
                    }
                }
            }
            // Free before what comes next: a next step that is itself a helper (Photo → read, then translate)
            // starts right away inside onDone, and found this one still marked busy, so it never ran.
            free()
            onDone(out)
        } catch (e: Exception) {
            // A stop isn't a failure (5.8.83), whichever button it came from (5.8.123): the helper line's ■ Stop while
            // something is spoken ends only the speech (Waiting.kt), so helperStop isn't set, and the job said
            // "failed: Stopped" (26 Dec 2026, a chat answer read aloud; Translate's own speech the same).
            if (helperStop.get() || HelperEnd.stopped(e)) ApiLog.add("${label.trimEnd('…', '.', ' ')} (${model.name}): stopped by you")
            else {
                // Who failed (5.8.64): "helper failed: …" named neither the job nor the model.
                ApiLog.add("${label.trimEnd('…', '.', ' ')} (${model.name}) failed: ${e.message}")
                note(e.message ?: e.toString())
            }
        } finally {
            helperClient = null
            free()
        }
    }
}

/** How a helper job ended. */
object HelperEnd {
    /** Ended by a stop: the word every stop in the app throws ([MediaException] "Stopped"). */
    fun stopped(e: Throwable): Boolean = e is MediaException && e.message == "Stopped"
}

/** ■ Stop for a helper job (5.8.83: Translate, tags, lyrics, a clip's or photo's text, Improve): nothing of it is kept. */
fun StudioViewModel.stopHelper() {
    if (_helper.value == null) return
    helperStop.set(true)
    _helper.value = "Stopping…"
    helperClient?.abortAll()
}

fun StudioViewModel.suggestTags(description: String, vocabulary: String, models: List<ModelInfo>, onDone: (String) -> Unit) =
    helperRun("Suggesting tags…", "chat", models, { it.isChat }, { c, m ->
        Tools.chatOnce(c, m, Tools.TAGS_SYSTEM, "$vocabulary\n\nDescription: ${description.trim()}", 120)
    }, onDone)

fun StudioViewModel.writeLyrics(request: String, models: List<ModelInfo>, onDone: (String) -> Unit) =
    helperRun("Writing lyrics…", "chat", models, { it.isChat }, { c, m ->
        Tools.cleanLyrics(Tools.chatOnce(c, m, Tools.LYRICS_SYSTEM, request, 900))
    }, onDone)

fun StudioViewModel.autoTranscribe(clip: PickedAudio, models: List<ModelInfo>, onDone: (String) -> Unit) =
    helperRun("Transcribing the clip…", "transcribe", models, { it.isAsr }, { c, m ->
        clip.noted(Tools.transcribe(c, store, m, clip.bytes, clip.mime, clip.name, "", Progress({ _, _ -> }, { false })).text)
    }, onDone)

/**
 * The prompt (or edit instruction) rewritten. A Qwen-Image prompt enhancer on the Tiiny is used first (-PE-T2I for
 * prompts, -PE-I2I for edits; made for exactly this), loaded for it if needed; else the helper or a chat model.
 */
fun StudioViewModel.improvePrompt(text: String, edit: Boolean, models: List<ModelInfo>, onDone: (String) -> Unit) {
    val kind = if (edit) "-PE-I2I" else "-PE-T2I"
    val pe = models.firstOrNull { it.running && it.id.contains(kind, true) } ?: models.firstOrNull { it.id.contains(kind, true) }
    helperRun(if (edit) "Improving the instruction…" else "Improving the prompt…", "chat", models, { if (pe != null) it.id == pe.id else it.isChat }, { c, m ->
        unwrapEnhancer(Tools.chatOnce(c, m, if (edit) Tools.EDIT_SYSTEM else Tools.PROMPT_SYSTEM, text.trim(), if (edit) 160 else 200))
    }, onDone)
}

/** ✦ Improve prompt for a video (5.9.2): a chat model rewrites the description, as for an image. */
fun StudioViewModel.improveVideoPrompt(text: String, models: List<ModelInfo>, onDone: (String) -> Unit) =
    helperRun("Improving the prompt…", "chat", models, { it.isChat }, { c, m -> Tools.chatOnce(c, m, Tools.VIDEO_SYSTEM, text.trim(), 200) }, onDone)

/** PE-I2I answers an edit as a small JSON object ({"action", "description"}): only its text is kept. */
internal fun StudioViewModel.unwrapEnhancer(text: String): String = try {
    val o = JSONObject(text)
    listOf("description", "prompt", "instruction", "text").firstNotNullOfOrNull { k -> o.optString(k).trim().takeIf { it.isNotEmpty() } } ?: text
} catch (e: Exception) {
    text
}

/** The current chat summarised by the helper (or the chat model), for a dialog. */
fun StudioViewModel.summariseChat(models: List<ModelInfo>, onDone: (String) -> Unit) {
    val msgs = _all.value[_currentChat.value].orEmpty().filter { it.text.isNotBlank() }
    if (msgs.isEmpty()) return
    val transcript = msgs.joinToString("\n\n") { m ->
        (if (m.role == "user") "User: " else "Assistant: ") + m.text.take(4000) + (if (m.image != null) (if (m.moreImages.isEmpty()) " [image]" else " [${m.images.size} images]") else "")
    }.takeLast(60_000)
    helperRun("Summarising the chat…", "chat", models, { it.isChat && it.running }, { c, m ->
        Tools.chatOnce(c, m, SUMMARY_SYSTEM, transcript, 1200)
    }, onDone)
}

/** An answer translated by the helper (or the chat model). */
fun StudioViewModel.translateText(text: String, language: String, models: List<ModelInfo>, onDone: (String) -> Unit) =
    helperRun("Translating into $language…", "chat", models, { it.isChat && it.running }, { c, m ->
        Tools.chatOnce(c, m, translateSystem(language), text.take(TRANSLATE_QUICK), 6000) +
            if (text.length > TRANSLATE_QUICK) "\n\n(Only the first ${"%,d".format(java.util.Locale.UK, TRANSLATE_QUICK)} characters were translated here. For the whole text: Translate.)" else ""
    }, onDone)

private const val TRANSLATE_QUICK = 16_000

/**
 * Translate tab: [text] into [to], from [from] or, blank, detected. onDone gets (the source language as the model
 * named it, or "", and the translation).
 */
fun StudioViewModel.translateFull(text: String, from: String, to: String, models: List<ModelInfo>, onDone: (Pair<String, String>) -> Unit) {
    val keep = " Keep the meaning, tone and layout (lines, lists, prices, Markdown); don't translate names, code or links."
    fun system(lang: String) = if (lang.isBlank())
        "Translate the user's text into $to.$keep First line: the language the text is written in, in English, in square brackets, " +
            "e.g. [German]. Then the translation only, nothing else."
    else "Translate the user's text from $lang into $to.$keep Reply with the translation only."
    // In parts, one after another (5.8.24: everything after the first 16,000 characters was dropped without a word).
    val parts = translateParts(text)
    val label = "Translating into $to…"
    // Translate's own choice (5.8.53), loaded for the job if it isn't; without one, a loaded chat model as before.
    // Automatic: a loaded chat model; with none loaded, the recommended one is loaded for it (5.8.54).
    val own = setting("translate.model", "").takeIf { id -> models.any { it.id == id && it.isChat } }.orEmpty()
    val chosen = own.ifBlank { if (models.none { it.isChat && it.running }) (bestRecommended("translate", models.filter { it.isChat }) ?: models.firstOrNull { it.isChat })?.id.orEmpty() else "" }
    helperWish = chosen to "translate"
    helperRun(label, "chat", models, { it.isChat && (it.running || it.id == chosen) }, { c, m ->
        var lang = from
        val out = StringBuilder()
        for ((i, part) in parts.withIndex()) {
            if (parts.size > 1) _helper.value = "Translating into $to: part ${i + 1} of ${parts.size}…"
            var t = Tools.chatOnce(c, m, system(lang), part, 6000)
            // The first part says the language; the rest are translated from it.
            if (lang.isBlank()) Regex("^\\s*\\[([^\\]]{2,40})]\\s*\\n?").find(t)?.let { r ->
                lang = r.groupValues[1].trim()
                t = t.substring(r.range.last + 1)
                out.insert(0, "[$lang]\n")
            }
            if (out.isNotEmpty() && !out.endsWith("\n")) out.append("\n\n")
            out.append(t.trim())
        }
        out.toString()
    }) { out ->
        val m = Regex("^\\s*\\[([^\\]]{2,40})]\\s*\\n?").find(out)
        onDone(if (from.isBlank() && m != null) m.groupValues[1].trim() to out.substring(m.range.last + 1).trim() else from to out.trim())
    }
}

/** A text in parts of at most [most] characters, cut between paragraphs, else lines, else sentences. */
internal fun translateParts(text: String, most: Int = 6_000): List<String> {
    val out = ArrayList<String>()
    var rest = text.trim()
    while (rest.length > most) {
        val head = rest.substring(0, most)
        val cut = listOf("\n\n", "\n", ". ", " ").firstNotNullOfOrNull { sep -> head.lastIndexOf(sep).takeIf { it > most / 2 }?.let { it + sep.length } } ?: most
        out += rest.substring(0, cut).trim()
        rest = rest.substring(cut).trim()
    }
    if (rest.isNotEmpty()) out += rest
    return out
}

/**
 * The text in a photo (a menu, a sign) for Translate: read by a loaded chat model that sees images, else by an OCR
 * model (loaded for it if needed, your models put back after). Then translated like any text.
 */
fun StudioViewModel.translatePhoto(image: String, to: String, models: List<ModelInfo>, onDone: (Pair<String, String>) -> Unit) {
    // Translate's own reader (5.8.53): a read-text model, or a chat model that sees images.
    val reader = models.firstOrNull { it.id == setting("translate.reader", "") && (it.isOcr || (it.isChat && it.seesImages)) }
    // Automatic (5.8.54): a loaded Read text model first (it is made for this), then a loaded chat model that sees
    // images, then a Read text model loaded for it.
    val ocrLoaded = models.any { it.isOcr && it.running }
    val vision = if (reader != null) !reader.isOcr else !ocrLoaded && models.any { it.isChat && it.seesImages && it.running }
    val next: (String) -> Unit = { text ->
        // After this helper has finished: one helper runs at a time.
        viewModelScope.launch {
            ApiLog.add("Translate: the photo's reader returned ${text.trim().length} characters", "Chat")
            if (text.isBlank()) note("The model found no text in the photo. Try another Reading model, or a sharper photo.")
            // Not translated (5.8.58): the translator could only answer that it makes no sense.
            else if (looksLikeNonsense(text)) note("The reading model returned nonsense: the same few syllables over and over, not the photo's text. What helps: $READ_AGAIN_WAY.")
            else translateFull(text, "", to, models, onDone)
        }
    }
    helperWish = reader?.id.orEmpty() to "translate"
    helperStay = translateStays(models)
    readText("Reading the photo…", image, models, vision, reader?.id, next)
}

/** An image's text by a chat model that sees images ([vision]; a loaded one, or [reader]) or by a Read text model. */
private fun StudioViewModel.readText(label: String, image: String, models: List<ModelInfo>, vision: Boolean, reader: String?, next: (String) -> Unit) {
    if (vision) helperRun(label, "describe", models, { it.isChat && it.seesImages && (it.running || it.id == reader) }, { c, m ->
        Tools.describe(c, store, m, image, "Write out all the text in this image exactly as it is, line by line, keeping the layout " +
            "(e.g. a menu's dishes with their prices). Only the text, no comments.", Progress({ _, _ -> }, { false })).text
    }, next)
    else helperRun(label, "ocr", models, { it.isOcr }, { c, m ->
        Tools.ocr(c, store, m, image, Progress({ _, _ -> }, { false })).text
    }, next)
}

/**
 * The text in an image, for Create's Text tools (5.9.2): read as Translate reads a photo, by a loaded Read text model,
 * else a loaded chat model that sees images, else a Read text model loaded for it (your models put back after).
 */
fun StudioViewModel.readImageText(image: String, models: List<ModelInfo>, onDone: (String) -> Unit) {
    val vision = models.none { it.isOcr && it.running } && models.any { it.isChat && it.seesImages && it.running }
    readText("Reading the image…", image, models, vision, null) { text ->
        ApiLog.add("Create: the image's reader returned ${text.trim().length} characters", "Create")
        if (text.isBlank()) note("The model found no text in the image. Try a sharper one.")
        else if (looksLikeNonsense(text)) note("The reading model returned nonsense: the same few syllables over and over, not the image's text. What helps: $READ_AGAIN_WAY.")
        else onDone(text)
    }
}

/** Speech for Translate: transcribed by the ASR model (loaded if needed, your models put back), then translated. */
fun StudioViewModel.translateSpeech(audio: PickedAudio, to: String, models: List<ModelInfo>, onDone: (Pair<String, String>) -> Unit) {
    helperWish = setting("translate.listener", "").takeIf { id -> models.any { it.id == id && it.isAsr } }.orEmpty() to "translate"
    helperStay = translateStays(models)
    helperRun("Listening…", "transcribe", models, { it.isAsr }, { c, m ->
        audio.noted(Tools.transcribe(c, store, m, audio.bytes, audio.mime, audio.name, "", Progress({ _, _ -> }, { false })).text)
    }) { text ->
        viewModelScope.launch {
            if (text.isBlank()) note("No speech found in the recording.") else translateFull(text, "", to, models, onDone)
        }
    }
}

/**
 * Dictation for the chat's message: recorded on the phone, written out by the Tiiny's own speech-to-text (ASR)
 * model, so the voice never leaves home. The ASR model is loaded if needed and your models put back.
 */
fun StudioViewModel.dictate(wav: ByteArray, models: List<ModelInfo>, onDone: (String) -> Unit) =
    helperRun("Writing out what you said…", "transcribe", models, { it.isAsr }, { c, m ->
        Tools.transcribe(c, store, m, wav, "audio/wav", "dictation.wav", "", Progress({ _, _ -> }, { false })).text
    }) { text -> if (text.isBlank()) note("Nothing was understood: try again a bit closer to the phone.") else onDone(text.trim()) }

/** The message being written, shortened or reworded (DRAFT_ACTIONS) by the helper (or the chat model). */
fun StudioViewModel.rewriteDraft(text: String, how: String, models: List<ModelInfo>, onDone: (String) -> Unit) {
    val instruction = DRAFT_ACTIONS.firstOrNull { it.first == how }?.second ?: return
    helperRun("$how…", "chat", models, { it.isChat && it.running }, { c, m ->
        Tools.chatOnce(c, m, "$instruction Reply with the rewritten message only: no preamble, no quotes.", text.trim().take(8000), 1500)
    }, onDone)
}

// ---------- "Edit this": a made picture goes to the Edit tool ----------

/** [use] with the whole text of [e]: at once, or read first where the list keeps only its start (5.9.5). */
internal fun StudioViewModel.withText(e: ResultEntry, use: (String) -> Unit) {
    if (!e.cut) return use(e.text)
    viewModelScope.launch { use(withContext(Dispatchers.IO) { store.whole(e) }) }
}

/** The whole text of [e] on the screen; null while it is read from its file (a moment, and only for a long one). */
@androidx.compose.runtime.Composable
internal fun wholeText(e: ResultEntry, st: StudioViewModel): String? {
    val read = androidx.compose.runtime.produceState<String?>(null, e.id, e.cut) { if (e.cut) value = withContext(Dispatchers.IO) { st.store.whole(e) } }.value
    return if (e.cut) read else e.text
}

/** Whether a result can go to the chat: a picture, or a result that is text (OCR, a transcript…). */
fun StudioViewModel.canSendToChat(e: ResultEntry) = (e.kind == "image" && e.mainFile != null) || (e.files.isEmpty() && e.text.isNotBlank()) ||
    (e.kind in setOf("ocr", "description", "transcript", "classification") && e.text.isNotBlank())

/** Sends a result (or one of its pictures) to the chat; the app switches to Chat. */
fun StudioViewModel.sendToChat(e: ResultEntry, file: String? = null) {
    viewModelScope.launch {
        val out = withContext(Dispatchers.IO) {
            val name = file ?: e.mainFile
            // Named by the result (5.8.21): the Gallery's or an automation's title.
            val source = (if (e.kind == "image") "🖼 " else "") + e.title.take(60)
            if (e.kind == "image" && name != null) Inputs.fromFile(store.file(name))?.let { ToChat(it, null, source = source) }
            else if (e.text.isNotBlank()) store.whole(e).let { t -> ToChat(null, PickedFile(e.title.take(80), t.take(60_000), t.length > 60_000, t.takeIf { it.length > 60_000 }), source = source) }
            else null
        }
        if (out == null) note("This result can't go to the chat.") else _toChat.value = out
    }
}

/** Opens Chat with a question in the message box, to finish and send (Models → Store → "Help me choose"). */
fun StudioViewModel.askInChat(draft: String) {
    _toChat.value = ToChat(null, null, draft)
}

/** The prompt for 🔬 Analyse (Activity): the log explained in plain words, like a support answer. */
internal const val ANALYSE_LOG_PROMPT =
    "Explain the attached Tiiny Remote log to me in plain words, short and newest first:\n" +
        "1. What went wrong, and the likely cause of each problem.\n" +
        "2. What is normal and can be ignored.\n" +
        "3. What I should do next, step by step, naming the app's pages and buttons (e.g. Tests → System test, " +
        "Automate → Connectors → NAS agent, Settings).\n" +
        "Say when the log doesn't show enough to be sure, and don't guess beyond it.\n" +
        "How to read it: each entry is \"time [kind] text\", newest first; entries with error words are the issues. " +
        "HTTP 2xx worked; 401 or \"refused the token\" is a wrong token or key; other 4xx were refused; 5xx failed on the " +
        "other side. \"Can't be reached\", \"timed out\" or \"no route\" is the network (at home, or the VPN on?). " +
        "\"Certificate differs\" means the NAS agent's certificate changed. NPU faults come from the Tiiny itself. " +
        "Keys, passwords and email addresses were removed before. Long listings (the Store, older model lists, " +
        "WebSocket looks) were shortened for you on purpose, and a long log is sent only from its newest end: neither is a fault. If this project has notes of mine " +
        "(\"Note …\" files), they say what I know already: take them into account; if there are none, don't mention it."

/**
 * 🔬 Analyse (Activity): [report] (what Share would send) goes to a new chat in the project "Log analysis", with
 * the prompt in the message box. A new chat each time: an old log in the same chat would mislead and fill the room.
 */
fun StudioViewModel.analyseLog(report: String) {
    val pid = logProject()
    newChatIn(pid)
    // The newest System test always goes along (5.8.21), above the log: what works and what doesn't, at a glance.
    val sys = tests.system.value.takeIf { it.at > 0 && it.checks.isNotEmpty() && !it.running }?.text()
    val full = forAnalysis(report).let { f -> if (sys == null) f else f.replaceFirst("== Log", "== Newest System test ==\n${ApiLog.redact(sys)}\n\n== Log") }
    // Newest first: what's cut is the oldest end, at the start of an entry (not mid-line), and the model is told.
    // Up to 80,000 characters (about 22,000 tokens, leaving room to think at Very high; 40,000 before 5.8.21).
    val cut = full.length > ANALYSE_MAX
    val report = if (!cut) full else full.take(ANALYSE_MAX).let { t ->
        t.take(t.lastIndexOf("\n\n").takeIf { it > 0 } ?: t.length) + "\n\n(Older entries left out on purpose: only the newest part of the log is sent.)"
    }
    val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern(DAY_TIME))
    // Named by when, not by the helper (it sees only the prompt, not the log).
    customTitles[_currentChat.value] = "Log $stamp" // kept with the chat when its first message is saved
    // As shared: joins what's typed, and "Can make things" stays as set (no tools needed here).
    _toChat.value = ToChat(null, PickedFile("Tiiny Remote log, $stamp", report, cut), ANALYSE_LOG_PROMPT, shared = true)
}

/** How much of the log 🔬 Analyse sends (characters, newest first). */
internal const val ANALYSE_MAX = 80_000

/**
 * The log for 🔬 Analyse, without the bulk that says nothing about problems: each Store listing becomes one line, and
 * of the model lists and WebSocket looks only the newest stays (the others repeat it). The characters a model
 * reads then cover hours more of the log (on 9 Dec, two Store lists alone took about 20,000).
 */
internal fun forAnalysis(report: String): String {
    // An entry starts at its time; a day's line ("== Sat 19 Dec 2026 ==", 5.8.85) is a part of its own, so it stays
    // when the entry before it is left out.
    val start = Regex("""\n\n(?=\d{2}:\d{2}:\d{2}  \[|== )""")
    val parts = report.split(start)
    var seenModels = false
    var seenLook = false
    return parts.mapNotNull { p ->
        val body = p.substringAfter("] ", "")
        val head = p.substringBefore("] ", "") + "] "
        when {
            body.startsWith("Store as the Tiiny offers it") ->
                head + body.substringBefore("\n").trimEnd(':') + " (the listing is left out here)"
            body.startsWith("Model list as the Tiiny reports it") ->
                if (seenModels) null else { seenModels = true; p }
            body.startsWith("WebSocket look") ->
                if (seenLook) null else { seenLook = true; p }
            else -> p
        }
    }.joinToString("\n\n")
}

/** The project 🔬 Analyse uses, if it's there (not made here). */
internal fun StudioViewModel.logProjectId(): String? = projectList.value.firstOrNull { it.name == "Log analysis" }?.id

/** The project 🔬 Analyse uses (made the first time). */
private fun StudioViewModel.logProject(): String {
    val name = "Log analysis"
    return projectList.value.firstOrNull { it.name == name }?.id ?: createProject(name).id
}

/**
 * ✍ Note (Activity, entries chosen): what you know about them ("harmless after a restart"), kept as a file of the
 * project Log analysis, so every 🔬 Analyse takes it into account.
 */
fun StudioViewModel.addLogNote(entries: List<LogEntry>, what: String) {
    val about = entries.take(5).joinToString("\n") { "[${it.type}] ${it.text.take(300)}" }
    val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss"))
    val text = "My note on these log entries:\n${what.trim()}\n\nThe entries:\n$about"
    addProjectFiles(logProject(), listOf(PickedFile("Note $stamp", text, false))) { bad ->
        note(if (bad.isEmpty()) "Note saved in the project Log analysis: 🔬 Analyse takes it into account." else "The note couldn't be kept: ${bad.first()}")
    }
}

/** Shared from another app: images, a document and text, attached in Chat (Shared). */
fun StudioViewModel.handToChat(images: List<PickedImage>, file: PickedFile?, draft: String?) {
    _toChat.value = ToChat(images.firstOrNull(), file, draft, images.drop(1), shared = true,
        source = file?.let { "📄 ${it.name}" } ?: if (images.isNotEmpty()) "🖼 Shared image" else null)
}

fun StudioViewModel.toChatTaken() {
    _toChat.value = null
}

fun StudioViewModel.editThis(file: String) {
    _editSource.value = file
    _openTool.value = "edit"
}

fun StudioViewModel.toolOpened() {
    _openTool.value = null
}

fun StudioViewModel.editSourceTaken() {
    _editSource.value = null
}

// ---------- songs: a preview can be continued to the full song ----------

fun StudioViewModel.song(model: String, config: JSONObject, seconds: Int, preview: Boolean) {
    run("song") { c, store, p, _ ->
        val out = Tools.song(c, store, model, config, seconds, preview, null, p)
        out.session?.let { sid ->
            // Kept for "Continue to the full song", without the style reference's audio (megabytes; the session has it).
            val keep = JSONObject(config.toString()).apply { remove("reference_audio_base64") }
            prefs.edit().putString("resume_${out.entry.id}", JSONObject().put("session", sid).put("model", model).put("config", keep).toString()).apply()
        }
        out.entry
    }
}

fun StudioViewModel.canContinue(e: ResultEntry): Boolean = prefs.contains("resume_${e.id}")

fun StudioViewModel.continueSong(e: ResultEntry) {
    val o = try {
        JSONObject(prefs.getString("resume_${e.id}", null) ?: return)
    } catch (x: Exception) {
        return
    }
    if (_job.value?.running == true) {
        note("Something is already running on the Tiiny. Wait for it, or stop it.")
        return
    }
    note("Continuing to the full song: this takes about 15 minutes.")
    run("song") { c, store, p, _ ->
        val model = o.getString("model")
        val unloaded = Tools.makeRoom(c, model, p)
        val entry = try {
            Tools.song(c, store, model, o.getJSONObject("config"), 0, false, o.getString("session"), p).entry
        } finally {
            Tools.putBack(c, model, unloaded, p)
        }
        // Forgotten only once the full song is made, so a failed attempt can be tried again.
        prefs.edit().remove("resume_${e.id}").apply()
        entry
    }
}

// ---------- the saved voice for "speak" (set by the Voice tool) ----------
