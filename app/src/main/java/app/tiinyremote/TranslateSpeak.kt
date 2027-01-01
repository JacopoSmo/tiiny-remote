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
    fun automatic(models: List<ModelInfo>, small: List<String>, large: List<String>): ModelInfo? = automaticOrder(models, small, large).firstOrNull()

    /**
     * Automatic's order through all the speaking models (5.8.71): the loaded ones first (the recommended small ones
     * ahead), then the recommended small, the recommended large, and the rest by name. The first is Automatic's pick;
     * the next ones are tried when the pick turns out not to speak the language.
     */
    fun automaticOrder(models: List<ModelInfo>, small: List<String>, large: List<String>): List<ModelInfo> {
        val all = models.filter { it.isSpeech }
        val loaded = all.filter { it.running }
        return (small.mapNotNull { id -> loaded.firstOrNull { it.id == id } } + loaded +
            small.mapNotNull { id -> all.firstOrNull { it.id == id } } + large.mapNotNull { id -> all.firstOrNull { it.id == id } } +
            all.sortedBy { it.name.lowercase() }).distinctBy { it.id }
    }

    /** The models of [order] not known to lack [language]; [silent]: model id to the languages it was found not to speak. */
    fun mayYetSpeak(order: List<ModelInfo>, language: String, silent: (String) -> Set<String>): List<ModelInfo> =
        order.filter { language !in silent(it.id) }

    /** The remembered list of languages a model doesn't speak, as kept in the settings, and back. */
    fun silentFrom(kept: String): Set<String> = kept.split('|').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    fun silentTo(languages: Set<String>): String = languages.sorted().joinToString("|")

    /**
     * What a model's "doesn't speak these languages" was learnt under (5.8.77): its version and the TiinyOS service's.
     * Before, it was kept for good, and an updated model that had learnt the language was still passed over.
     */
    fun stamp(version: String, os: String?) = version.trim() + "@" + os.orEmpty().trim()
    /** True when what was learnt under [kept] no longer holds: nothing noted, another model version, or another TiinyOS service (where both are known). */
    fun stale(kept: String, version: String, os: String?): Boolean {
        if (kept.isBlank()) return true
        val v = kept.substringBefore('@')
        val o = kept.substringAfter('@', "")
        return v != version.trim() || (o.isNotBlank() && !os.isNullOrBlank() && o != os.trim())
    }
    /** How many more models Automatic tries after its pick turned out not to speak the language. */
    const val MORE_TRIES = 2

    /**
     * What came of it: the file to play ([live]: it was already heard as it was spoken), or [why] nothing was said.
     * [note]: something to say beside a spoken translation (the model's own voice instead of the saved one).
     */
    data class Said(val file: String = "", val live: Boolean = false, val why: String = "", val note: String = "",
        /** Nothing was said because this model doesn't speak the language (5.8.71): Automatic tries the next one. */
        val silent: Boolean = false)

    internal fun pack(s: Said): String = org.json.JSONObject().put("file", s.file).put("live", s.live).put("why", s.why).put("note", s.note).put("silent", s.silent).toString()
    internal fun unpack(s: String): Said = runCatching { org.json.JSONObject(s) }.getOrNull()
        ?.let { Said(it.optString("file"), it.optBoolean("live"), it.optString("why"), it.optString("note"), it.optBoolean("silent")) } ?: Said(why = "Not said aloud.")

}

/**
 * Speaks [text] in the voice saved in Create → Voice where the model takes it, else in the model's own (5.8.62).
 * [speaker]: a built-in voice to use (then nothing else is tried). A model that says it clones but refuses the saved
 * recording (MOSS-TTS-Nano) speaks in its own voice instead, and that is remembered for it. The second value: true
 * when the saved voice was wanted and the model's own was used.
 */
fun StudioViewModel.speakSaved(c: DeviceClient, model: String, text: String, caps: Tools.VoiceCaps?, speaker: String?, lang: String, p: Progress): Pair<ResultEntry, Boolean> {
    if (speaker != null) return Tools.speech(c, store, model, text, speaker, null, null, null, lang, "", p) to false
    val clip = savedClip()
    val wanted = clip != null && (caps == null || caps.clone)
    if (clip != null && wanted && !Learnt.noClone(model)) {
        try {
            return Tools.speech(c, store, model, text, null, null, clip.first, clip.second, lang, "", p) to false
        } catch (e: RefusedRequest) {
            // By the status the request itself got (400 or 422), not by the error's wording: until 5.8.63 this looked for
            // "HTTP 400" in the message, which the Tiiny's own words never hold, so the fallback never ran.
            Learnt.setNoClone(model, true)
            ApiLog.add("${model.substringAfterLast('/')} refused the saved voice (HTTP ${e.code}: ${e.message?.take(160)}): it speaks in its own voice, now and from here on", "Create")
        }
    }
    // The model's own voice: its first built-in one, or none named (some speak without).
    val own = caps?.speakers?.firstOrNull()
    return Tools.speech(c, store, model, text, own, null, null, null, lang, "", p) to wanted
}

/**
 * Says a translation aloud: the model chosen under Translate (loaded for it if needed, your models put back), in the
 * voice saved in the Voice tool where the model takes it, else the model's own. Nothing is said, and [onDone] gets
 * the reason, when the model doesn't speak [to] or the text is too long. The spoken file is kept out of the results
 * (the Gallery): one per [slot] (Photo, Speech, Text) among the app's temporary files, replaced by the next.
 */
fun StudioViewModel.speakTranslation(text: String, to: String, models: List<ModelInfo>, slot: String, asked: Boolean = false, tried: List<String> = emptyList(), done: (TranslateSpeak.Said) -> Unit) {
    // Off: not by itself. Asked for with 🗣 Say aloud, Off speaks as Automatic does (5.8.62).
    val choice = setting("translate.speaker", TranslateSpeak.OFF).let { if (it == TranslateSpeak.OFF && asked) "" else it }
    if (choice == TranslateSpeak.OFF) return
    // Why nothing was said goes to the log too (5.8.62: only the screen had it).
    val onDone: (TranslateSpeak.Said) -> Unit = { s -> if (s.why.isNotBlank()) ApiLog.add("Translate: ${s.why}", "Chat"); done(s) }
    val say = TranslateSpeak.plain(text)
    if (say.isBlank()) return
    if (say.length > TranslateSpeak.MOST) {
        onDone(TranslateSpeak.Said(why = "Not said aloud: ${"%,d".format(java.util.Locale.UK, say.length)} characters; up to ${"%,d".format(java.util.Locale.UK, TranslateSpeak.MOST)} are spoken."))
        return
    }
    val chosen = models.firstOrNull { it.id == choice && it.isSpeech }
    // Automatic (5.8.71): a model found not to speak a language is remembered and passed over for it, and when the
    // pick turns out not to speak this one, the next speaking model is tried (it stopped at "doesn't speak Dutch").
    val order = if (chosen != null) emptyList() else TranslateSpeak.mayYetSpeak(
        TranslateSpeak.automaticOrder(models, Recs.forTasks(listOf("speechfast")).map { it.id }, Recs.forTasks(listOf("speech")).map { it.id }), to,
    ) { id -> silentLanguages(models.firstOrNull { it.id == id }) }.filter { it.id !in tried }
    val model = chosen ?: order.firstOrNull()
    if (model == null) {
        val any = models.any { it.isSpeech }
        onDone(TranslateSpeak.Said(why = if (!any) "Not said aloud: no Read aloud model is installed (Models → Store, e.g. ${Recs.voiceExample()})."
            else "Not said aloud: none of your Read aloud models is known to speak $to" + (if (tried.isEmpty()) "." else " (tried now: ${tried.joinToString(", ") { it.substringAfterLast('/') }}).")))
        return
    }
    translateSpeakStop.set(false)
    helperWish = model.id to "translate"
    helperStay = translateStays(models)
    helperRun("Speaking…", "speech", models, { it.id == model.id }, { c, m ->
        val name = m.substringAfterLast('/')
        val caps = Tools.voiceCaps(c, m)
        val lang = TranslateSpeak.langCode(to, caps?.languages.orEmpty())
            ?: return@helperRun TranslateSpeak.pack(TranslateSpeak.Said(why = "Not said aloud: $name doesn't speak $to. Pick another Speaking model for it.", silent = true))
        val (speaker, fits) = TranslateSpeak.speaker(to, caps?.speakers.orEmpty(), prefs.getString("voice_speaker", null))
        if (!fits) return@helperRun TranslateSpeak.pack(TranslateSpeak.Said(why = "Not said aloud: $name has no voice for $to. Pick another Speaking model for it.", silent = true))
        val p = Progress(update = { msg, _ -> Work.step(msg); _helper.value = msg }, cancelled = { translateSpeakStop.get() })
        StreamSpeech.playedLive = false
        val (e, ownVoice) = speakSaved(c, m, say, caps, speaker, lang, p)
        ApiLog.add("Translate: said in $to by $name (${say.length} characters" + (if (StreamSpeech.playedLive) ", heard as it was spoken" else "") +
            (if (ownVoice) ", in its own voice" else "") + ")", "Chat")
        val made = e.mainFile?.let { store.file(it) } ?: throw MediaException("The voice model sent no audio back.")
        val kept = translateSaidFile(slot)
        made.copyTo(kept, overwrite = true)
        made.delete()
        TranslateSpeak.pack(TranslateSpeak.Said(kept.name, StreamSpeech.playedLive, note = if (ownVoice) "Said in $name's own voice: it doesn't take your saved voice." else ""))
    }) { out ->
        val said = TranslateSpeak.unpack(out)
        if (said.silent) {
            // Remembered for this model, whoever picked it: Automatic passes it over for this language from now on.
            val key = "translate.silent|${model.id}"
            setSetting(key, TranslateSpeak.silentTo(silentLanguages(model) + to))
            setSetting("translate.silentat|${model.id}", TranslateSpeak.stamp(model.versionLabel, StateLine.tiinyOs))
        }
        if (said.silent && chosen == null && tried.size < TranslateSpeak.MORE_TRIES && order.size > 1) {
            ApiLog.add("Translate: ${model.id.substringAfterLast('/')} doesn't speak $to; Automatic tries ${order[1].id.substringAfterLast('/')}.", "Chat")
            speakTranslation(text, to, models, slot, asked, tried + model.id, done)
        } else onDone(said)
    }
}

/**
 * The languages [m] was found not to speak, as long as that still holds: learnt under another version of the model or
 * of the TiinyOS service, it is forgotten (and said once in the log), so the model is tried again.
 */
internal fun StudioViewModel.silentLanguages(m: ModelInfo?): Set<String> {
    if (m == null) return emptySet()
    val key = "translate.silent|${m.id}"
    val kept = TranslateSpeak.silentFrom(setting(key, ""))
    if (kept.isEmpty()) return kept
    if (TranslateSpeak.stale(setting("translate.silentat|${m.id}", ""), m.versionLabel, StateLine.tiinyOs)) {
        setSetting(key, "")
        ApiLog.add("Translate: ${m.name} is tried again for ${kept.sorted().joinToString(", ")} (noted as not spoken under an earlier version of the model or of TiinyOS)", "Chat")
        return emptySet()
    }
    return kept
}

/** Where a slot's spoken translation is kept (a temporary file of the app). */
fun StudioViewModel.translateSaidFile(slot: String) =
    java.io.File(getApplication<android.app.Application>().cacheDir, "translate-said-${slot.filter { it.isLetterOrDigit() }}.wav")

/** Ends the speaking under way (the Tiiny's too, where it speaks live). */
fun StudioViewModel.stopTranslateSpeaking() {
    translateSpeakStop.set(true)
    Player.stop()
}
