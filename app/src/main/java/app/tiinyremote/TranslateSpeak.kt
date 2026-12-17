package app.tiinyremote

/**
 * Translate's third step (5.8.61): the translation said aloud by a Read aloud model on the Tiiny, in all three of
 * Photo, Speech and Text. Off by default; Automatic takes a loaded speaking model, else the recommended small one.
 */
object TranslateSpeak {
    const val OFF = "off"
    /** A translation up to this long is said aloud: a whole document would speak for an hour. */
    const val MOST = 3_000

    /** How the voice models name a language: some by code ("en", "zh", "pt"), some by word ("german", "french"). */
    private val NAMES = mapOf(
        "Arabic" to setOf("ar", "ara", "arabic"), "Chinese" to setOf("zh", "cmn", "chinese", "mandarin"), "Czech" to setOf("cs", "cz", "ces", "czech"),
        "Dutch" to setOf("nl", "nld", "dutch"), "English" to setOf("en", "eng", "english"), "French" to setOf("fr", "fra", "fre", "french"),
        "German" to setOf("de", "deu", "ger", "german"), "Greek" to setOf("el", "ell", "gre", "greek"), "Hindi" to setOf("hi", "hin", "hindi"),
        "Italian" to setOf("it", "ita", "italian"), "Japanese" to setOf("ja", "jp", "jpn", "japanese"), "Korean" to setOf("ko", "kor", "korean"),
        "Polish" to setOf("pl", "pol", "polish"), "Portuguese" to setOf("pt", "por", "portuguese"), "Russian" to setOf("ru", "rus", "russian"),
        "Spanish" to setOf("es", "spa", "spanish"), "Swedish" to setOf("sv", "swe", "swedish"), "Turkish" to setOf("tr", "tur", "turkish"),
        "Ukrainian" to setOf("uk", "ukr", "ukrainian"),
    )

    private fun names(language: String) = NAMES[language] ?: setOf(language.lowercase())
    private fun head(code: String) = code.trim().lowercase().split('-', '_').first()

    /**
     * The model's own name for [language] out of the languages it reports: "" when it reports none (unknown: it is
     * asked without a language), null when it reports languages and this one isn't among them.
     */
    fun langCode(language: String, supported: List<String>): String? {
        val real = supported.filter { it.isNotBlank() && it.lowercase() !in setOf("auto", "na") }
        if (real.isEmpty()) return ""
        val n = names(language)
        return real.firstOrNull { it.trim().lowercase() in n } ?: real.firstOrNull { head(it) in n }
    }

    /**
     * The built-in voice to speak [language] with. Voices named by language ("de-…", "en-…"): the saved one if it
     * is of that language, else the first of that language, null when there is none. Other voices: the saved one.
     * The second value: false when the model's voices are named by language and none speaks this one.
     */
    fun speaker(language: String, speakers: List<String>, saved: String?): Pair<String?, Boolean> {
        val byLanguage = speakers.filter { Regex("^[A-Za-z]{2}[-_].+").matches(it) }
        if (byLanguage.size < speakers.size || speakers.isEmpty()) return saved?.takeIf { it in speakers } to true
        val n = names(language)
        val fit = speakers.filter { head(it) in n }
        return (saved?.takeIf { it in fit } ?: fit.firstOrNull()) to fit.isNotEmpty()
    }

    /** The translation as words to say: Markdown's marks, table bars and link addresses left out. */
    fun plain(text: String): String = text
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
        .replace(Regex("(?m)^\\s*\\|?[\\s:|-]{3,}\\|?\\s*$"), "")
        .replace(Regex("[*_`~|]+"), " ")
        .replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()

    /** Automatic: a loaded speaking model (the recommended small one first), else the recommended small one, else any. */
    fun automatic(models: List<ModelInfo>, small: List<String>, large: List<String>): ModelInfo? {
        val all = models.filter { it.isSpeech }
        val loaded = all.filter { it.running }
        return small.firstNotNullOfOrNull { id -> loaded.firstOrNull { it.id == id } } ?: loaded.firstOrNull()
            ?: small.firstNotNullOfOrNull { id -> all.firstOrNull { it.id == id } }
            ?: large.firstNotNullOfOrNull { id -> all.firstOrNull { it.id == id } } ?: all.minByOrNull { it.name.lowercase() }
    }

    /** What came of it: the file to play ([live]: it was already heard as it was spoken), or why nothing was said. */
    data class Said(val file: String = "", val live: Boolean = false, val why: String = "")

    internal fun pack(s: Said) = if (s.why.isNotBlank()) "why|${s.why}" else "${if (s.live) "live" else "file"}|${s.file}"
    internal fun unpack(s: String): Said = when (s.substringBefore('|')) {
        "why" -> Said(why = s.substringAfter('|'))
        "live" -> Said(s.substringAfter('|'), live = true)
        else -> Said(s.substringAfter('|'))
    }
}

/**
 * Says a translation aloud: the model chosen under Translate (loaded for it if needed, your models put back), in the
 * voice saved in the Voice tool where the model takes it, else the model's own. Nothing is said, and [onDone] gets
 * the reason, when the model doesn't speak [to] or the text is too long. The spoken file is kept out of the results
 * (the Gallery): one per [slot] (Photo, Speech, Text) among the app's temporary files, replaced by the next.
 */
fun StudioViewModel.speakTranslation(text: String, to: String, models: List<ModelInfo>, slot: String, onDone: (TranslateSpeak.Said) -> Unit) {
    val choice = setting("translate.speaker", TranslateSpeak.OFF)
    if (choice == TranslateSpeak.OFF) return
    val say = TranslateSpeak.plain(text)
    if (say.isBlank()) return
    if (say.length > TranslateSpeak.MOST) {
        onDone(TranslateSpeak.Said(why = "Not said aloud: ${"%,d".format(java.util.Locale.UK, say.length)} characters; up to ${"%,d".format(java.util.Locale.UK, TranslateSpeak.MOST)} are spoken."))
        return
    }
    val model = models.firstOrNull { it.id == choice && it.isSpeech }
        ?: TranslateSpeak.automatic(models, Recs.forTasks(listOf("speechfast")).map { it.id }, Recs.forTasks(listOf("speech")).map { it.id })
    if (model == null) {
        onDone(TranslateSpeak.Said(why = "Not said aloud: no Read aloud model is installed (Models → Store, e.g. MOSS-TTS-Nano)."))
        return
    }
    translateSpeakStop.set(false)
    helperWish = model.id to "translate"
    helperRun("Speaking…", "speech", models, { it.id == model.id }, { c, m ->
        val name = m.substringAfterLast('/')
        val caps = Tools.voiceCaps(c, m)
        val lang = TranslateSpeak.langCode(to, caps?.languages.orEmpty())
            ?: return@helperRun TranslateSpeak.pack(TranslateSpeak.Said(why = "Not said aloud: $name doesn't speak $to. Pick another Speaking model for it."))
        val (speaker, fits) = TranslateSpeak.speaker(to, caps?.speakers.orEmpty(), prefs.getString("voice_speaker", null))
        if (!fits) return@helperRun TranslateSpeak.pack(TranslateSpeak.Said(why = "Not said aloud: $name has no voice for $to. Pick another Speaking model for it."))
        val clip = savedClip()
        val p = Progress(update = { msg, _ -> Work.step(msg); _helper.value = msg }, cancelled = { translateSpeakStop.get() })
        StreamSpeech.playedLive = false
        val e = when {
            speaker != null -> Tools.speech(c, store, m, say, speaker, null, null, null, lang, "", p)
            clip != null && (caps == null || caps.clone) -> Tools.speech(c, store, m, say, null, null, clip.first, clip.second, lang, "", p)
            caps != null && caps.speakers.isNotEmpty() -> Tools.speech(c, store, m, say, caps.speakers.first(), null, null, null, lang, "", p)
            // The model's own voice (MOSS-TTS-Nano speaks without one).
            else -> Tools.speech(c, store, m, say, null, null, null, null, lang, "", p)
        }
        ApiLog.add("Translate: said in $to by $name (${say.length} characters" + (if (StreamSpeech.playedLive) ", heard as it was spoken" else "") + ")", "Chat")
        val made = e.mainFile?.let { store.file(it) } ?: throw MediaException("The voice model sent no audio back.")
        val kept = translateSaidFile(slot)
        made.copyTo(kept, overwrite = true)
        made.delete()
        TranslateSpeak.pack(TranslateSpeak.Said(kept.name, StreamSpeech.playedLive))
    }) { out -> onDone(TranslateSpeak.unpack(out)) }
}

/** Where a slot's spoken translation is kept (a temporary file of the app). */
fun StudioViewModel.translateSaidFile(slot: String) =
    java.io.File(getApplication<android.app.Application>().cacheDir, "translate-said-${slot.filter { it.isLetterOrDigit() }}.wav")

/** Ends the speaking under way (the Tiiny's too, where it speaks live). */
fun StudioViewModel.stopTranslateSpeaking() {
    translateSpeakStop.set(true)
    Player.stop()
}
