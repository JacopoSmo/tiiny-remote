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

// Tools: music (songs and loops) and the chat model writing tags or lyrics.

fun Tools.loop(
    c: DeviceClient, store: ResultStore, model: String, prompt: String, seconds: Double,
    steps: Int, cfg: Double, seed: Long, p: Progress,
): ResultEntry {
    p.update("Generating the loop", null)
    val config = JSONObject().put("seconds_total", seconds).put("steps", steps).put("cfg_scale", cfg).put("seed", seed)
    val r = c.request("POST", "/v1/music/generate/wav", JSONObject().put("model", model).put("prompt", prompt).put("config", config), 3600)
    if (!r.ok || r.bytes.size < 12 || String(r.bytes, 0, 4) != "RIFF") throw MediaException(r.error())
    val id = store.newId()
    val file = store.saveFile(id, "loop.wav", r.bytes)
    return ResultEntry(id, "loop", "Loop: ${prompt.take(60)}", listOf(file), prompt, model, System.currentTimeMillis())
}

/** A song model made in one request (AceStep, YuE2 and the others), not SongGeneration's preview and resume. [svc]: the Tiiny's service name, empty when it didn't answer. */
internal fun plainSong(svc: String, model: String) = if (svc.isNotEmpty()) !svc.startsWith("SongGeneration") else !model.contains("SongGeneration", ignoreCase = true)

fun Tools.songInfo(c: DeviceClient, model: String): SongInfo {
    // Asked each time a song model is picked in Create: a failure (most often "not loaded") is logged once per model
    // and answer, not on every pick.
    val path = "/v1/music/info?model=${c.quote(model)}"
    fun once(what: String) {
        val text = "GET $path -> $what"
        if (LogKeep.changed("music_info:$model", what.hashCode(), "GET $path ")) ApiLog.add(text)
    }
    val r = try {
        c.request("GET", path, null, 15, log = false, quiet = true).also { if (!it.ok) once("HTTP ${it.code}: ${it.text.take(400)}") }
    } catch (e: Exception) {
        once("${e.javaClass.simpleName}: ${e.message}")
        null
    }
    val o = if (r?.ok == true) r.json() else JSONObject()
    val svc = o.optString("service_name")
    val d = o.optJSONObject("default_config") ?: JSONObject()
    val mi = o.optJSONObject("model_info")?.optJSONObject("model") ?: JSONObject()
    fun num(k: String) = if (d.has(k) && !d.isNull(k)) d.optDouble(k).takeIf { !it.isNaN() } else null
    // Without an answer (most often: not loaded), only a SongGeneration model counts as one with preview and resume
    // (5.8.83). The rule was "plain only if AceStep", so a YuE2 song for 🌙 Tonight went the preview way and failed
    // (21 Dec: "config field preview_seconds is not supported by task text2music").
    val plain = plainSong(svc, model)
    val dur = mi.optInt("codec_llm_duration", 0)
    return SongInfo(
        known = svc.isNotEmpty(),
        plain = plain,
        ace = svc.startsWith("AceStep") || (svc.isEmpty() && plain),
        yue = if (svc.isNotEmpty()) svc.startsWith("YuE") else model.contains("YuE", true),
        steps = num("steps"), temperature = num("temperature"), topK = num("top_k"), topP = num("top_p"),
        maxSteps = mi.optInt("max_decoder_steps", 0).takeIf { it > 0 },
        maxSeconds = if (dur > 0) dur else 270,
        secsPerSec = when {
            svc.startsWith("YuE") -> 10.5
            svc.startsWith("AceStep") -> 1.5
            else -> null
        },
        styleRef = mi.optJSONArray("supported_prompt_sources")?.let { a -> (0 until a.length()).any { a.optString(it) == "reference_audio_base64" } } == true,
    )
}

/**
 * A song, as Tiiny Studio composes it over the gateway: plain models (AceStep, YuE2) through /v1/music/generate;
 * SongGeneration as an 8-second preview, a preview of the asked length, preview + resume for full length (4 min
 * and more), or the resume of an earlier preview. `config` holds caption, generation_type, lyrics, seed and any
 * of steps, temperature, top_k, top_p and ace_step.
 */
fun Tools.song(
    c: DeviceClient, store: ResultStore, model: String, config: JSONObject, seconds: Int,
    preview: Boolean, resume: String?, p: Progress,
): SongOut {
    val q = c.quote(model)
    val plain = songInfo(c, model).plain
    val caption = config.optString("caption")
    val lyrics = config.optString("lyrics")
    // SongGeneration on its own port: a complete song of exactly the asked length, with its separate tracks.
    // Through the gateway alone (its port unreachable) it can only make the opening of a full-length arrangement.
    val direct = if (!plain && !preview && resume == null) ownPort(c, model) else null
    // Separate tracks need the model's own port; over the gateway the song comes as one mix.
    if (direct == null && config.optString("generation_type") == "separate") config.put("generation_type", "mixed")

    // Show the device's own progress while the long request runs.
    // Only of sessions that weren't there before this song began (5.8.84): the highest progress of any unfinished
    // session of the model was shown, so another song under way (the NAS's, say) showed as this one's progress.
    fun sessions() = (direct?.request("GET", "/v1/sessions", null, 5, log = false)
        ?: c.request("GET", "/v1/music/sessions?model=$q", null, 5, log = false)).json().optJSONArray("sessions")
    // A preview continued to the full song goes on in its own, earlier session: nothing is left out then.
    val before: Set<String> = if (resume != null) emptySet() else try {
        sessions()?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) }.map { sessionId(it) }.filter { it.isNotBlank() }.toSet() } ?: emptySet()
    } catch (e: Exception) {
        emptySet()
    }
    val done = java.util.concurrent.atomic.AtomicBoolean(false)
    val watcher = Thread {
        while (!done.get()) {
            try {
                Thread.sleep(3_000)
                if (done.get()) break
                val list = sessions() ?: continue
                val best = songProgress((0 until list.length()).mapNotNull { list.optJSONObject(it) }.map { Triple(sessionId(it), it.optString("status"), it.optDouble("progress", 0.0)) }, before)
                if (best > 0) p.update("Composing", minOf(99, (best * 100).toInt()))
            } catch (e: Exception) {
            }
        }
    }
    watcher.isDaemon = true
    watcher.start()
    fun post(path: String, cfg: JSONObject, session: String? = null): Reply {
        val body = JSONObject().put("model", model).put("config", cfg)
        if (session != null) body.put("session_id", session)
        return c.request("POST", "/v1/music/generate$path", body, 3600)
    }
    var previewSession: String? = null
    val r: Reply = try {
        when {
            direct != null -> {
                p.update("Composing", null)
                direct.request("POST", "/v1/generate", JSONObject().put("config", JSONObject(config.toString()).put("seconds_total", seconds)), 3600)
            }
            plain -> {
                p.update("Composing", null)
                post("", JSONObject(config.toString()).put("seconds_total", if (preview) 8 else seconds))
            }
            resume != null -> {
                p.update("Composing the full song (this takes a while)", null)
                post("/resume", config, resume)
            }
            preview -> {
                p.update("Composing an 8-second preview", null)
                post("/preview", JSONObject(config.toString()).put("preview_seconds", 8)).also { r1 ->
                    previewSession = r1.json().optString("session_id").takeIf { it.isNotBlank() && it != "null" }
                }
            }
            seconds >= 240 -> {
                p.update("Composing the opening", null)
                val r1 = post("/preview", JSONObject(config.toString()).put("preview_seconds", 8))
                val sid = r1.json().optString("session_id")
                if (!r1.ok || sid.isBlank() || sid == "null") r1
                else {
                    check(p)
                    p.update("Composing the full song (this takes a while)", null)
                    post("/resume", config, sid)
                }
            }
            else -> {
                p.update("Composing", null)
                post("/preview", JSONObject(config.toString()).put("preview_seconds", seconds))
            }
        }
    } finally {
        done.set(true)
    }
    val res = r.json()
    val audio = res.optString("audio_data")
    val bytes: ByteArray = when {
        r.ok && audio.isNotEmpty() && audio != "null" -> unb64(audio)
        r.ok && res.optString("session_id").isNotBlank() && res.optString("session_id") != "null" -> {
            val dl = c.request("GET", "/v1/music/sessions/${c.quote(res.optString("session_id"))}/download?format=mp3", null, 120)
            if (!dl.ok || dl.bytes.size < 1000) throw MediaException("The song was made but couldn't be downloaded.")
            dl.bytes
        }
        else -> throw MediaException(r.error())
    }
    val ext = if (bytes.size > 4 && String(bytes, 0, 4) == "RIFF") "wav" else "mp3"
    val id = store.newId()
    val file = store.saveFile(id, "song.$ext", bytes)
    val files = arrayListOf(file)
    if (direct != null) {
        // The separate tracks (vocals, backing), each its own file; "mixed" is the song itself.
        res.optJSONObject("audio_outputs")?.let { outs ->
            for (name in outs.keys()) {
                val data = outs.optString(name)
                if (name.lowercase() == "mixed" || data.length < 1000) continue
                try {
                    val b = unb64(data)
                    val e2 = if (b.size > 4 && String(b, 0, 4) == "RIFF") "wav" else "mp3"
                    files.add(store.saveFile(id, "song-${name.lowercase().replace(Regex("[^a-z0-9]+"), "_")}.$e2", b))
                } catch (e: Exception) {
                }
            }
        }
    }
    val kindLabel = when {
        preview && !plain -> "Song preview"
        resume != null -> "Song (full)"
        else -> "Song"
    }
    val text = buildString {
        append(caption)
        append(" · ")
        append(mapOf("bgm" to "instrumental", "vocal" to "vocals only", "separate" to "with vocals, separate tracks").getOrDefault(config.optString("generation_type"), "with vocals"))
        if (lyrics.isNotBlank()) append("\n\n").append(lyrics)
    }
    val entry = ResultEntry(id, "song", "$kindLabel: ${caption.take(60)}", files, text, model, System.currentTimeMillis())
    return SongOut(entry, if (preview && !plain) previewSession else null)
}

// ---------------- helpers: a chat model writes tags or lyrics ----------------

/** One short answer from a chat model, with thinking off where it can be switched off. */
/**
 * [low]: the Tiiny may break this request off for any ordinary chat request (its "priority": "low"; nothing is queued
 * or slowed). Only for work nobody waits for that runs on the chat model itself (5.8.92): beside a helper it disturbs
 * nothing, and marked low it would be broken off all the same. A request broken off is asked again for 35 s (busy).
 */
fun Tools.chatOnce(
    c: DeviceClient, model: String, system: String, user: String, maxTokens: Int, timeoutSec: Int = 600, low: Boolean = false,
    /** A fixed seed and temperature (the Translate test, 5.8.97): the same request gives the same answer next time. */
    seed: Int? = null, temperature: Double? = null,
): String {
    val mode = thinkingMode(c, model)
    // A model that always thinks (gpt-oss) spends tokens on that first, from the same budget: without room for
    // it, a short answer (a chat title) came back empty.
    val budget = if (mode == "always") maxTokens + 1024 else maxTokens
    val body = JSONObject().put("model", model).put("max_tokens", budget).put("stream", false)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user)))
    thinking(body, mode, on = false)
    if (low) body.put("priority", "low")
    // Only a model with its own sampling values gets them here (the answer temperature): the others as before.
    if (Sampling.of(model, long = false) != null) sampling(body, model, thinking = false)
    if (seed != null) body.put("seed", seed)
    if (temperature != null) body.put("temperature", temperature)
    val r = c.request("POST", "/v1/chat/completions", body, timeoutSec)
    if (!r.ok) throw MediaException(r.error())
    val text = r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: ""
    val out = text.withoutThinking().trim()
        .replace(Regex("^```\\w*\\n?|\\n?```$"), "").trim()
        .trim('"', '“', '”').trim()
    if (out.isEmpty()) throw MediaException("The chat model sent an empty answer. Try again.")
    return out
}

/** Tidies a model's lyrics to [verse]/[chorus]/[bridge] sections (Tiiny Studio's clean_lyrics). */
fun Tools.cleanLyrics(text: String): String {
    val tag = Regex("(?i)^\\[?\\s*(verse|chorus|bridge|intro|outro|pre-chorus|hook)(?:\\s*\\d+)?\\s*\\]?\\s*:?$")
    val out = ArrayList<String>()
    for (raw in text.lines()) {
        val line = raw.trim().trim('*', '_', '#').trim()
        val m = tag.find(line)
        if (m != null) {
            val t = when (val k = m.groupValues[1].lowercase()) {
                "pre-chorus" -> "verse"
                "hook" -> "chorus"
                else -> k
            }
            if (out.isNotEmpty()) out.add("")
            out.add("[$t]")
        } else if (line.isNotEmpty() && out.isNotEmpty()) {
            out.add(line)
        }
    }
    val joined = out.joinToString("\n")
    if (!Regex("\\[(verse|chorus)\\]").containsMatchIn(joined)) {
        throw MediaException("The model didn't return lyrics with [verse]/[chorus] sections. Try again.")
    }
    return joined.replace(Regex("\\[(intro|outro)\\]\\n(?=\\n|$)"), "").trim()
}

/** A song session's own name as the Tiiny lists it ("session_id", else "id"); blank when it names none. */
internal fun sessionId(o: JSONObject): String = o.optString("session_id").ifBlank { o.optString("id") }

/**
 * This song's progress (0 to 1) among the model's sessions (id, status, progress): the furthest unfinished one that
 * wasn't there [before] the song began. A session without a name can't be told apart and counts, as until 5.8.83.
 */
internal fun songProgress(sessions: List<Triple<String, String, Double>>, before: Set<String>): Double =
    sessions.filter { it.second !in setOf("completed", "failed", "cancelled") && (it.first.isBlank() || it.first !in before) }
        .maxOfOrNull { it.third.takeIf { p -> !p.isNaN() } ?: 0.0 } ?: 0.0
