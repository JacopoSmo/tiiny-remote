package app.tiinyremote
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import app.tiinyremote.Tools.LoopWatch
import app.tiinyremote.Tools.VoiceCaps
import app.tiinyremote.Tools.SongInfo
import app.tiinyremote.Tools.SongOut
import app.tiinyremote.Tools.Question
import app.tiinyremote.Tools.VideoInfo
import app.tiinyremote.Tools.Artifact
import app.tiinyremote.Tools.MeshCaps
import app.tiinyremote.Tools.MeshOptions

// Tools: voices and speech.

/** What a loaded voice model offers (its /v1/capabilities). */
fun Tools.voiceCaps(c: DeviceClient, model: String): VoiceCaps? {
    val r = c.request("GET", "/v1/capabilities?model=${c.quote(model)}", null, 15)
    if (!r.ok) return null
    val o = r.json().let { it.optJSONObject("data") ?: it }
    fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    return VoiceCaps(
        clone = o.optBoolean("support_voice_clone", true),
        speakers = if (o.optBoolean("support_custom_voice", false)) list("supported_speakers") else emptyList(),
        design = o.optBoolean("support_voice_design", false),
        instruct = o.optBoolean("support_instruct", false),
        languages = list("supported_languages"),
    )
}

/** Splits long text at sentence ends into pieces the voice models take (Tiiny Studio: 320 characters). */
internal fun Tools.chunks(text: String, max: Int = 320): List<String> {
    val out = ArrayList<String>()
    val sentences = Regex("(?<=[.!?。！？])\\s+|\\n+").split(text.trim()).filter { it.isNotBlank() }
    val cur = StringBuilder()
    for (s in sentences) {
        if (cur.isNotEmpty() && cur.length + s.length + 1 > max) {
            out.add(cur.toString())
            cur.clear()
        }
        var rest = s
        while (rest.length > max) {
            val cut = rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
            out.add(rest.substring(0, cut))
            rest = rest.substring(cut).trim()
        }
        if (cur.isNotEmpty()) cur.append(' ')
        cur.append(rest)
    }
    if (cur.isNotEmpty()) out.add(cur.toString())
    return out
}

/**
 * A loaded voice model's own port, if this connection reaches it (2 s check), and the name the model knows itself
 * by (Supertonic wants its own, not the store id); else null.
 */
internal fun Tools.speechDirect(c: DeviceClient, model: String): Pair<DeviceClient, String>? = try {
    val run = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
    val a = run.optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
    val port = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        .firstOrNull { it.optString("model_id") == model }?.optInt("port", 0)?.takeIf { it > 0 }
    val host = android.net.Uri.parse(c.base).host?.let { Route.host(it) }
    if (port == null || host == null || !Net.plainOk(java.net.URL("http", host, port, "/"))) null
    else {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 2000) }
        val d = DeviceClient("http://$host:$port", "") // the model's own port takes no key
        val info = d.request("GET", "/v1/models", null, 15, log = false).json()
        val own = info.optJSONObject("model_config")?.optString("id")?.takeIf { it.isNotBlank() && it != "null" }
        d to (own ?: model.substringAfterLast('/'))
    }
} catch (e: Exception) {
    null
}

/**
 * TiinyOS service 0.1.60 or newer: its upgrade service v2 answers (404 before). It fixed the voice models' gateway; asked
 * once per Tiiny address.
 */
fun Tools.newTiinyOs(c: DeviceClient): Boolean = newOs.getOrPut(c.base) {
    try {
        c.request("GET", "/upgrade/api/v2/device", null, 10, log = false).ok
    } catch (e: Exception) {
        false
    }
}

/** A loaded model's own port, if this connection reaches it (2 s check); else null. The port takes no key. */
internal fun Tools.ownPort(c: DeviceClient, model: String): DeviceClient? = try {
    val run = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
    val a = run.optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
    val port = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        .firstOrNull { it.optString("model_id") == model }?.optInt("port", 0)?.takeIf { it > 0 }
    val host = android.net.Uri.parse(c.base).host?.let { Route.host(it) }
    if (port == null || host == null || !Net.plainOk(java.net.URL("http", host, port, "/"))) null
    else {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 2000) }
        DeviceClient("http://$host:$port", "")
    }
} catch (e: Exception) {
    null
}

/**
 * The text a voice model gets for one piece: ending with sentence punctuation, then a space. Through the gateway
 * several voice models fail more often without it ("How are you." fails, "How are you. " often works); harmless
 * for every model (Tiiny Studio's tts_text).
 */
internal fun Tools.ttsText(piece: String): String {
    var t = piece.trimEnd()
    if (t.isBlank()) return piece
    val core = t.trimEnd('"', '\'', '\u201d', '\u2019', ')', ']', '\u00bb', '\u300d', '\u300f')
    if (core.isNotEmpty() && core.last() !in ".!?\u2026\u3002\uff01\uff1f") {
        val ch = core.last()
        val cjk = ch in '\u3040'..'\u30ff' || ch in '\u3400'..'\u9fff' || ch in '\uac00'..'\ud7af' || ch in '\uf900'..'\ufaff'
        t += if (cjk) "\u3002" else "."
    }
    return "$t "
}

fun Tools.speech(
    c: DeviceClient, store: ResultStore, model: String, text: String,
    speaker: String?, design: String?, refAudio: ByteArray?, refText: String?,
    language: String, instruct: String, p: Progress,
): ResultEntry {
    val body = JSONObject().put("model", model).put("response_format", "wav")
    when {
        !speaker.isNullOrBlank() -> body.put("voice", speaker)
        !design.isNullOrBlank() -> body.put("instruct", design)
        refAudio != null -> {
            if (refText.isNullOrBlank()) throw MediaException("Type what's said in the reference clip: cloning needs both.")
            body.put("ref_audio", b64(refAudio)).put("ref_text", refText.trim())
            if (instruct.isNotBlank()) body.put("instruct", instruct.trim())
        }
        // Nothing chosen: the model's own voice (VoxCPM2, say, has no built-in speakers and speaks without one).
    }
    val noVoice = speaker.isNullOrBlank() && design.isNullOrBlank() && refAudio == null
    if (language.isNotBlank()) body.put("language", language)
    // TiinyOS service 0.1.61: streamed through the live speech channel, heard while it's spoken (a built-in voice or the
    // model's own; a clone or a designed voice the usual way). Anything that doesn't fit: the usual way below.
    if (refAudio == null && design.isNullOrBlank() && newTiinyOs(c)) {
        StreamSpeech.speak(c, c.apiKey, model, text, speaker, language, p)?.let { wav ->
            val id = store.newId()
            val file = store.saveFile(id, "speech.wav", wav)
            return ResultEntry(id, "speech", "Voice: ${text.take(60)}", listOf(file), text, model, System.currentTimeMillis())
        }
    }
    val parts = chunks(text)
    val wavs = ArrayList<ByteArray>()
    // Up to TiinyOS service 0.1.39, the voice model's own port first, where this connection reaches it (home Wi-Fi or the
    // VPN): through the gateway, MOSS-TTS-Nano, OmniVoice, VoxCPM2, Qwen3-TTS CustomVoice and VibeVoice-Realtime
    // answered 500 for many texts, and for others a WAV missing its last sentence (found by Tiiny Studio). Once the
    // own port fails, the gateway takes the rest. TiinyOS service 0.1.60 fixed the gateway: it's used alone there.
    val gatewayFixed = newTiinyOs(c)
    var direct = if (gatewayFixed) null else speechDirect(c, model)
    for ((i, part) in parts.withIndex()) {
        check(p)
        p.update(
            if (parts.size == 1) "Speaking" else "Speaking part ${i + 1} of ${parts.size}",
            if (parts.size > 1) i * 100 / parts.size else null,
        )
        body.put("input", ttsText(part))
        val own = direct
        if (own != null) {
            val r = try {
                own.first.request("POST", "/v1/audio/speech", JSONObject(body.toString()).put("model", own.second), 3600)
            } catch (e: Exception) {
                null
            }
            if (r != null && r.ok && r.bytes.size > 12 && String(r.bytes, 0, 4) == "RIFF") {
                wavs.add(r.bytes)
                continue
            }
            ApiLog.add("${short(model)}'s own port didn't answer: the rest goes through the gateway", "Create")
            direct = null
        }
        var r = c.request("POST", "/v1/audio/speech", body, 3600)
        // The Tiiny speaks one text at a time (5.8.121): right after a live reading was given up or stopped it is still
        // busy with that one and answers "concurrency limit" (26 Dec 2026: the reading failed on it). Asked again
        // every 3 s for up to a minute; ■ Stop is heard in between.
        var waited = 0
        while (!r.ok && busySpeaking(r.error()) && waited < 20) {
            if (waited++ == 0) ApiLog.add("${short(model)} is still busy with the speech before this one: waiting for it (up to a minute)", "Create")
            p.update("Waiting for the Tiiny to finish the speech before this one", null)
            repeat(6) { check(p); Thread.sleep(500) }
            r = c.request("POST", "/v1/audio/speech", body, 3600)
        }
        if (r.ok && r.bytes.size > 12 && String(r.bytes, 0, 4) == "RIFF") {
            wavs.add(r.bytes)
            continue
        }
        val e = r.error()
        if (e.contains("upstream TTS model failed") && !gatewayFixed) {
            throw MediaException(
                "${short(model)} failed on the device. Through TiinyOS's gateway several voice models fail on many texts " +
                    "(MOSS-TTS-Nano, OmniVoice, VoxCPM2, Qwen3-TTS CustomVoice, VibeVoice-Realtime). Kokoro-82M and " +
                    "Supertonic-3 work there; or try again on the home Wi-Fi, where the app uses the model's own port.",
            )
        }
        val said = if (noVoice) "$e (No voice was chosen: if this model has no voice of its own, give it a speaker, a voice description or a clip.)" else e
        // A refusal of the request itself keeps its status (5.8.63): a caller with another voice to offer goes by it.
        throw if (RefusedRequest.isOne(r.code)) RefusedRequest(r.code, said) else MediaException(said)
    }
    val id = store.newId()
    val file = store.saveFile(id, "speech.wav", Wav.join(wavs))
    return ResultEntry(id, "speech", "Voice: ${text.take(60)}", listOf(file), text, model, System.currentTimeMillis())
}

/** The Tiiny's refusal while it still speaks another text ("The TTS generation concurrency limit has been reached", type concurrency_limit). */
internal fun busySpeaking(error: String) = error.contains("concurrency limit", true) || error.contains("concurrency_limit", true)

/** A model that writes who said what ([S01], [S02] …), like MOSS-Transcribe-Diarize. */
fun Tools.diarizes(model: String) = model.contains("Diarize", true)

/**
 * A diarized transcript as lines: "Speaker 1 (0:12): …", a new line at each change of speaker. From the answer's
 * segments when it has them (verbose_json), else from the model's own "[0.11] [S01] text [1.03]" marks.
 */
fun Tools.speakerLines(o: JSONObject, text: String): String {
    fun clock(s: Double) = "%d:%02d".format(java.util.Locale.ROOT, (s / 60).toInt(), (s % 60).toInt())
    val turns = ArrayList<Triple<String, Double, StringBuilder>>()
    fun add(spk: String, at: Double, t: String) {
        if (t.isBlank()) return
        val last = turns.lastOrNull()
        if (last != null && last.first == spk) last.third.append(' ').append(t.trim()) else turns.add(Triple(spk, at, StringBuilder(t.trim())))
    }
    val segs = o.optJSONArray("segments")
    if (segs != null && (0 until segs.length()).any { segs.optJSONObject(it)?.has("speaker") == true }) {
        for (i in 0 until segs.length()) {
            val g = segs.optJSONObject(i) ?: continue
            add(g.optString("speaker").ifBlank { "?" }, g.optDouble("start", 0.0), g.optString("text"))
        }
    } else {
        val mark = Regex("""(?:\[(\d+(?:\.\d+)?)\]\s*)?\[S(\d+)\]\s*([^\[]*)""")
        for (m in mark.findAll(text)) add(m.groupValues[2], m.groupValues[1].toDoubleOrNull() ?: 0.0, m.groupValues[3])
    }
    if (turns.isEmpty()) return text.trim()
    // S01 → Speaker 1, in the order they first speak.
    val names = LinkedHashMap<String, Int>()
    return turns.joinToString("\n\n") { (spk, at, t) ->
        val n = names.getOrPut(spk) { names.size + 1 }
        "Speaker $n (${clock(at)}): $t"
    }
}

/** "Language hints are not supported by the selected ASR model; use language=auto" (Parakeet, TiinyOS 1.1.0). */
internal fun Tools.refusesLanguage(error: String) = "language=auto" in error || "Language hints are not supported" in error

fun Tools.transcribe(
    c: DeviceClient, store: ResultStore, model: String, audio: ByteArray, mime: String,
    filename: String, language: String, p: Progress,
): ResultEntry {
    if (diarizes(model)) return transcribeSpeakers(c, store, model, audio, mime, filename, language, p)
    val fields = mutableListOf("model" to model, "response_format" to "json")
    if (language.isNotBlank()) fields.add("language" to language)
    // The Tiiny's speech-to-text fails on long audio (past ~90 s): a long 16 kHz WAV goes in ~60 s parts cut at
    // quiet moments, and the texts are joined (as Tiiny Studio does).
    val parts = if (mime.contains("wav")) Wav.asrParts(Wav.forAsr(audio)) else listOf(audio)
    val texts = ArrayList<String>()
    for ((i, part) in parts.withIndex()) {
        check(p)
        p.update(if (parts.size > 1) "Transcribing, part ${i + 1} of ${parts.size}" else "Transcribing", if (parts.size > 1) i * 100 / parts.size else null)
        var r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, part)), 3600)
        if (!r.ok && refusesLanguage(r.error()) && fields.removeAll { it.first == "language" }) {
            // Parakeet on TiinyOS 1.1.0 takes no language hint: detected by itself, for this and the other parts.
            fields.add("language" to "auto")
            ApiLog.add("${short(model)} takes no language hint: asked again with the language detected by itself", "Create")
            r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, part)), 3600)
        }
        val text = r.json().opt("text")
        if (!r.ok || text == null) throw MediaException(r.error())
        texts.add(text.toString().trim())
    }
    val id = store.newId()
    return ResultEntry(id, "transcript", "Transcript: ${filename}", emptyList(), texts.filter { it.isNotBlank() }.joinToString(" "), model, System.currentTimeMillis())
}

/**
 * Who said what: the whole recording in one piece (cut into parts, the speakers would be numbered anew in each),
 * with segments asked for (verbose_json) and turned into "Speaker 1 (0:12): …" lines.
 */
internal fun Tools.transcribeSpeakers(
    c: DeviceClient, store: ResultStore, model: String, audio: ByteArray, mime: String,
    filename: String, language: String, p: Progress,
): ResultEntry {
    check(p)
    p.update("Transcribing, with who said what", null)
    val fields = mutableListOf("model" to model, "response_format" to "verbose_json")
    if (language.isNotBlank()) fields.add("language" to language)
    val body = if (mime.contains("wav")) Wav.forAsr(audio) else audio
    var r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, body)), 3600)
    if (!r.ok && refusesLanguage(r.error()) && fields.removeAll { it.first == "language" }) {
        fields.add("language" to "auto")
        r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, body)), 3600)
    }
    val o = r.json()
    val text = o.opt("text")?.toString()?.trim()
    val out = if (r.ok && text != null) speakerLines(o, text) else {
        // Refused whole (the Tiiny's speech service has failed on long audio before): in ~60 s parts instead,
        // each with its own speaker numbers, marked, rather than nothing.
        if (!mime.contains("wav")) throw MediaException(r.error())
        ApiLog.add("Who said what: the whole recording was refused (${r.error()}); trying it in parts", "Create")
        val parts = Wav.asrParts(body)
        if (parts.size < 2) throw MediaException(r.error())
        parts.mapIndexed { i, part ->
            check(p)
            p.update("Transcribing, part ${i + 1} of ${parts.size}", i * 100 / parts.size)
            val rp = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, part)), 3600)
            val op = rp.json()
            val tp = op.opt("text")?.toString()?.trim()
            if (!rp.ok || tp == null) throw MediaException(rp.error())
            "— Part ${i + 1} (speakers numbered anew) —\n" + speakerLines(op, tp)
        }.joinToString("\n\n")
    }
    ApiLog.add("Transcript with speakers: ${out.lines().count { it.startsWith("Speaker ") }} turns", "Create")
    val id = store.newId()
    return ResultEntry(id, "transcript", "Who said what: $filename", emptyList(), out, model, System.currentTimeMillis())
}

/**
 * A script's lines as "Speaker n: text". A line without "Name:" goes on in the voice that spoke last (5.8.156; until
 * then it went to the name that had appeared last for the first time: after Anna, Ben, Anna a line without a name was
 * given to Ben).
 */
internal fun dialogueLines(script: String): List<String> = dialogueParts(script).first

/** The lines as [dialogueLines] gives them, and the speakers' names (lower case) in the order they first appear. */
internal fun dialogueParts(script: String): Pair<List<String>, List<String>> {
    val names = LinkedHashMap<String, Int>()
    var spoke: String? = null
    val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
        val m = Regex("^([^:]{1,40}):\\s*(.+)$").find(line)
        val who = m?.groupValues?.get(1)?.trim() ?: spoke ?: "A"
        spoke = who
        val n = names.getOrPut(who.lowercase()) { names.size + 1 }
        if (n > 4) throw MediaException("Up to 4 people can speak in one dialogue ($who is the fifth).")
        "Speaker $n: ${m?.groupValues?.get(2)?.trim() ?: line}"
    }
    return lines to names.keys.toList()
}

/**
 * A dialogue read by several voices (VibeVoice): "Name: text" lines become "Speaker 1: …" in the order the names
 * first appear (up to 4), sent whole lines at a time so a turn is never split.
 */
fun Tools.dialogue(c: DeviceClient, store: ResultStore, model: String, script: String, language: String, p: Progress): ResultEntry {
    val (lines, names) = dialogueParts(script)
    if (lines.isEmpty()) throw MediaException("Write the dialogue: one line per turn, like \"Anna: Hello!\".")
    val parts = ArrayList<String>()
    val cur = StringBuilder()
    for (l in lines) {
        if (cur.isNotEmpty() && cur.length + l.length > 2000) { parts.add(cur.toString()); cur.clear() }
        if (cur.isNotEmpty()) cur.append('\n')
        cur.append(l)
    }
    if (cur.isNotEmpty()) parts.add(cur.toString())
    val wavs = ArrayList<ByteArray>()
    for ((i, part) in parts.withIndex()) {
        check(p)
        p.update(if (parts.size == 1) "Speaking the dialogue" else "Speaking part ${i + 1} of ${parts.size}", if (parts.size > 1) i * 100 / parts.size else null)
        val body = JSONObject().put("model", model).put("response_format", "wav").put("input", part)
        if (language.isNotBlank()) body.put("language", language)
        val r = c.request("POST", "/v1/audio/speech", body, 3600)
        if (!r.ok || r.bytes.size < 12 || String(r.bytes, 0, 4) != "RIFF") throw MediaException(r.error())
        wavs.add(r.bytes)
    }
    ApiLog.add("Dialogue: ${names.size} voices, ${lines.size} turns", "Create")
    val id = store.newId()
    val file = store.saveFile(id, "dialogue.wav", Wav.join(wavs))
    return ResultEntry(id, "speech", "Dialogue: ${names.joinToString(", ")}", listOf(file), script, model, System.currentTimeMillis())
}

/**
 * A recording said again in another voice (CosyVoice's voice conversion): the words and timing stay, the voice is
 * the saved one's. The Tiiny's way to ask for it isn't documented: the answer is logged whole when it refuses.
 */
fun Tools.convertVoice(c: DeviceClient, store: ResultStore, model: String, source: ByteArray, target: ByteArray, p: Progress): ResultEntry {
    check(p)
    p.update("Changing the voice", null)
    val body = JSONObject().put("model", model).put("response_format", "wav").put("task", "voice_conversion")
        .put("input", "").put("source_audio", b64(source)).put("ref_audio", b64(target))
    val r = c.request("POST", "/v1/audio/speech", body, 3600)
    if (!r.ok || r.bytes.size < 12 || String(r.bytes, 0, 4) != "RIFF") {
        ApiLog.add("Voice change: the Tiiny answered ${r.error()}", "Create", isProblem = true)
        throw MediaException("The Tiiny didn't change the voice: ${r.error()}")
    }
    val id = store.newId()
    val file = store.saveFile(id, "voice-changed.wav", r.bytes)
    return ResultEntry(id, "speech", "Voice changed", listOf(file), "", model, System.currentTimeMillis())
}

// ---------------- music ----------------
