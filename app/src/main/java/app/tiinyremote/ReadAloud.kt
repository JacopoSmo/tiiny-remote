package app.tiinyremote

import androidx.compose.runtime.collectAsState
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 🗣 Read aloud under a finished answer in Chat (5.8.119, the first stage of reading answers aloud). Decided 26 Dec
 * 2026: code blocks and whole tables are left out and named in one word, web addresses are left out and a link's
 * words are read, the thinking is never read (it isn't part of the answer's text); the voice is the one the chat's
 * "speak" tool uses: Create's Read aloud model, your saved voice where that model takes it, else its own.
 * As in Translate, up to [MOST] characters are spoken; of a longer answer the start, to the end of a sentence.
 */
object ReadAloud {
    const val MOST = TranslateSpeak.MOST

    /** The answer as words to say. */
    fun plain(text: String): String = TranslateSpeak.plain(
        appNotesOut(text)
            // A code block: named, not read.
            .replace(Regex("```[\\s\\S]*?```"), "\n\ncode.\n\n")
            // A table (two or more lines that begin and end with a bar): named, not read.
            .replace(Regex("(?m)(?:^[ \\t]*\\|.*\\|[ \\t]*$\\n?){2,}"), "\ntable.\n\n")
            // A link's words stay (an image's too); its address goes, as does an address standing by itself.
            .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(Regex("<?https?://[^\\s<>)\\]]+>?"), " "),
    ).replace(Regex("[ \\t]+([.,;:!?])"), "$1")

    /** At most [most] characters, ended at a sentence where there is one in the last third; true when something was cut. */
    fun cut(say: String, most: Int = MOST): Pair<String, Boolean> {
        if (say.length <= most) return say to false
        val head = say.take(most)
        val end = Regex("[.!?…]\\s").findAll(head).lastOrNull()?.range?.first
        return (if (end != null && end > most * 2 / 3) head.take(end + 1) else head).trim() to true
    }

    /** A text of the Gallery, not an answer of a chat (5.9.4: a Gallery text was spoken of as an answer in Chat). */
    fun ofGallery(where: String) = where.startsWith("gallery:")

    /** The note under what was read: what was cut, and whose voice it was; blank: nothing to say. [gallery]: a text there. */
    fun note(cut: Boolean, ownVoice: Boolean, name: String, gallery: Boolean = false): String = listOfNotNull(
        "Read to here: the first ${"%,d".format(java.util.Locale.UK, MOST)} characters of this ${if (gallery) "text" else "answer"}.".takeIf { cut },
        "In $name's own voice: it doesn't take your saved voice.".takeIf { ownVoice },
    ).joinToString(" ")

    /** One answer's key for what is being read and the note under it. */
    fun key(chatId: String, text: String) = chatId + "|" + text.hashCode()
}

internal const val READ_ALOUD_FILE = "read-aloud.wav"

/** Where the answer that was read is kept (one temporary file of the app; the next reading replaces it). */
internal fun StudioViewModel.readAloudFile() = java.io.File(getApplication<android.app.Application>().cacheDir, READ_ALOUD_FILE)

/**
 * Reads [text], an answer of chat [chatId] (or a text of the Gallery, [ReadAloudButton]), aloud: by the model the chat's "speak" tool would take (loaded for it if
 * needed, your models put back), heard as it is spoken where the Tiiny's live channel works, else played when done.
 */
fun StudioViewModel.readAloud(chatId: String, text: String, models: List<ModelInfo>, rest: String? = null, why: String? = null) {
    val key = ReadAloud.key(chatId, text)
    // [rest], [why] (5.8.124): an answer that couldn't be read as it was written; what of it is still to read, and why.
    val later = why?.let { "Read once the answer was finished: $it." }
    val (say, cut) = ReadAloud.cut(ReadAloud.plain(rest ?: text))
    if (say.isBlank()) { if (rest == null) readNotes[key] = "Nothing to read aloud here: it is only code, a table or addresses."; return }
    val model = modelFor("speech", models) { it.isSpeech }
    if (model == null) { readNotes[key] = "Not read aloud: no Read aloud model is installed (Models → Store, e.g. ${Recs.voiceExample()})."; return }
    // An answer being read as it is written gives way to the one asked for now (5.8.127).
    liveRead?.stop?.set(true)
    if (helper.value != null) {
        // One helper job at a time. Another answer's 🗣 while one is read (5.8.127; it was turned away with "Wait a
        // moment", 27 Dec 2026): that reading stops, and this one starts when it has ended. Any other job: said.
        if (_reading.value == null) { note("Wait a moment: ${helper.value}"); return }
        stopReadAloud()
        viewModelScope.launch {
            // Ended within a quarter of a minute (its models may be going back): else said, and nothing starts by itself.
            withTimeoutOrNull(15_000) { helper.first { it == null } } ?: run { note("The reading before is still ending: tap 🗣 again in a moment."); return@launch }
            readAloud(chatId, text, models, rest, why)
        }
        return
    }
    Player.stop()
    readNotes.remove(key)
    translateSpeakStop.set(false)
    val gallery = ReadAloud.ofGallery(chatId)
    val page = if (gallery) "Gallery" else "Chat"
    val topic = if (gallery) "Create" else "Chat" // the log's part
    helperWish = model to if (gallery) "gallery" else "chat" // where "Go to job" leads
    // The chat's model stays loaded while the voice is let in, as when the chat's own tool speaks.
    helperStay = setOfNotNull(lastModelOf(chatId)?.takeIf { id -> keepChatModel() && models.any { it.id == id && it.running } })
    _reading.value = key
    helperRun("Reading aloud…", "speech", models, { it.id == model }, { c, m ->
        val name = m.substringAfterLast('/')
        val caps = Tools.voiceCaps(c, m)
        val p = Progress(update = { msg, _ -> Work.step(msg); _helper.value = msg }, cancelled = { translateSpeakStop.get() || helperStop.get() })
        StreamSpeech.playedLive = false
        // As the chat's "speak" tool: the voice chosen in Create → Voice if this model has it, else the saved recording
        // where the model takes one, else the model's own.
        val savedSpeaker = prefs.getString("voice_speaker", null)
        val (e, ownVoice) = try {
            if (caps != null && savedSpeaker != null && savedSpeaker in caps.speakers) Tools.speech(c, store, m, say, savedSpeaker, null, null, null, "", "", p) to false
            else speakSaved(c, m, say, caps, null, "", p)
        } catch (x: MediaException) {
            // ■ Stop under the answer is no failure, whichever way it was heard (5.8.121: one was logged as "failed: Stopped").
            if (!translateSpeakStop.get()) throw x
            ApiLog.add("$page: reading aloud stopped by you ($name)", topic)
            return@helperRun TranslateSpeak.pack(TranslateSpeak.Said())
        }
        ApiLog.add("$page: ${if (gallery) "text" else "answer"} read aloud by $name (${say.length} characters" + (if (cut) ", its start" else "") +
            (if (StreamSpeech.playedLive) ", heard as it was spoken" else "") + (if (ownVoice) ", in its own voice" else "") + ")", topic)
        val made = e.mainFile?.let { store.file(it) } ?: throw MediaException("The voice model sent no audio back.")
        made.copyTo(readAloudFile(), overwrite = true)
        made.delete()
        TranslateSpeak.pack(TranslateSpeak.Said(readAloudFile().name, StreamSpeech.playedLive, note = ReadAloud.note(cut, ownVoice, name, gallery)))
    }) { out ->
        val said = TranslateSpeak.unpack(out)
        listOfNotNull(later, said.note.takeIf { it.isNotBlank() }).takeIf { it.isNotEmpty() }?.let { readNotes[key] = "🗣 " + it.joinToString(" ") }
        _reading.value = null
        // Not heard while it was spoken: played now. The button stays ■ Stop while it plays.
        if (said.file.isNotBlank() && !said.live && !translateSpeakStop.get()) {
            readPlaying = key
            runCatching { Player.toggle(readAloudFile()) }
        }
    }
    // Not started (the Tiiny is busy with a job that a model swap would disturb): nothing is being read.
    if (helper.value == null) _reading.value = null
}

/** The helper's job is over, however it ended (a failure too): nothing is being spoken any more. */
fun StudioViewModel.readingOver() { if (helper.value == null) _reading.value = null } // not a reading that began meanwhile (5.8.127)

/** ■ Stop under the answer being read: the Tiiny's speaking too, where it speaks live. */
fun StudioViewModel.stopReadAloud() {
    translateSpeakStop.set(true)
    // While it is still being spoken (or its model loads): the helper's own stop, so it ends as stopped, not as failed.
    if (_reading.value != null && helper.value != null) stopHelper()
    Player.stop()
    _reading.value = null
}

/**
 * 🗣 Read aloud, or ■ Stop while this text is read, for a text outside Chat (5.9.2: a text result in the Gallery), with
 * the note of what was read under the same key. [where] names the place and the thing, as a chat's id does.
 */
@androidx.compose.runtime.Composable
internal fun ReadAloudButton(st: StudioViewModel, where: String, text: String) {
    val key = ReadAloud.key(where, text)
    val helper = st.helper.collectAsState().value
    val readingKey = st.reading.collectAsState().value
    val now = (readingKey == key && helper != null) || (Player.playing == READ_ALOUD_FILE && st.readPlaying == key)
    val models = LocalModels.current
    androidx.compose.material3.TextButton(onClick = { if (now) st.stopReadAloud() else st.readAloud(where, text, models) }) {
        BtnLabel(if (now) "Stop" else "Read aloud", symbol = if (now) "■" else "🗣", tag = if (now) "■" else null,
            note = if (now) "Stop reading this text" else "Hear this text: code and tables are named, not read; with the Read aloud model chosen in Create")
    }
}
