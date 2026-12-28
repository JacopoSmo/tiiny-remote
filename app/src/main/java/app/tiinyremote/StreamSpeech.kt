package app.tiinyremote

import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * Streamed speech through the Tiiny's live speech channel (TiinyOS service 0.1.61, /services/tts/v1/synthesize/ws): the
 * voice model sends its audio in pieces while it speaks, so playback starts with the first piece, and Stop ends the
 * Tiiny's speaking too ("supports_mid_synthesis_stop"). The channel's message contract isn't documented (the API
 * says "defined by the service"): what it answers to the request is logged once, and whenever anything doesn't fit
 * (a refusal, an audio format the phone can't play as it comes, no audio in time) this returns null and the whole
 * file is asked for the usual way. Pieces the phone plays as they come: WAV or raw 16-bit PCM.
 */
object StreamSpeech {
    /**
     * The voice models the channel didn't work for this session: the usual way for those, until the app starts again.
     * Per model since 5.8.64: one switch for all meant a model that doesn't fit the channel took live speech away from
     * the ones that do (OmniVoice speaks live, 18 Dec 10:58).
     */
    private val failed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    @Volatile private var current = ""
    /** True after a text was played as it came (5.8.61: Translate doesn't play it a second time). Set false before asking. */
    @Volatile var playedLive = false
    private const val PATH = "/services/tts/v1/synthesize/ws"
    /**
     * So long for the first piece of audio, counted from the request (5.8.120). On 26 Dec 2026 (TiinyOS service 0.1.64) the
     * Tiiny answered with progress messages and no piece the app knew for 68 and 89 seconds; each message set the
     * wait for a first piece back to its start, so it never ended and nothing was heard. After this the whole file
     * is asked for the usual way.
     */
    private const val FIRST_PIECE_MS = 20_000L
    /**
     * While the Tiiny says it is preparing the speech, the wait for a first piece is this long instead (5.8.121):
     * MOSS-TTS-Nano sent its first audio 35 s after it was asked (26 Dec 2026), and giving up at 20 s only made the
     * Tiiny refuse the request that followed.
     */
    private const val FIRST_PIECE_PREPARING_MS = 90_000L

    /** Which wait for a first piece applies: the long one while progress messages came in the last [FIRST_PIECE_MS]. */
    internal fun firstPieceWait(sinceProgressMs: Long?): Long = if (sinceProgressMs != null && sinceProgressMs <= FIRST_PIECE_MS) FIRST_PIECE_PREPARING_MS else FIRST_PIECE_MS

    /** What a progress message says, for the line under the answer; null: it says nothing of the kind. */
    internal fun preparing(o: JSONObject): String? {
        if (!o.has("segment_count") && !o.has("stage") && !o.has("progress")) return null
        val n = o.optInt("segment_count", 0)
        return "The Tiiny is preparing the speech" + (if (n > 1) " ($n parts)" else "") + "…"
    }

    /**
     * The WAV it spoke (also played as it came), or null: use the usual way. [stopped] ends it on the Tiiny too.
     * With a [sink], the pieces are written to it and not to a player of this call's own.
     */
    fun speak(c: DeviceClient, key: String, model: String, text: String, voice: String?, language: String, p: Progress, sink: LiveSink? = null): ByteArray? {
        if (model in failed || text.isBlank()) return null
        current = model
        val u = runCatching { URI(c.base) }.getOrNull() ?: return null
        // Plain TCP only: an https address would send the key unencrypted on port 80.
        if (u.scheme != "http") return null
        val host = Route.host(u.host ?: return null) // the Tiiny's Tailscale address while it is reached that way (5.8.136)
        val port = if (u.port > 0) u.port else 80
        if (!Net.plainOk(java.net.URL("http", host, port, "/"))) return null // plain http only to a private address (5.8.28)
        if (HomeGuard.refusal(java.net.URL("http", host, port, "/")) != null) return null // the look-alike Wi-Fi: the key isn't sent (5.8.76)
        var player: android.media.AudioTrack? = null
        val pcm = java.io.ByteArrayOutputStream()
        var rate = 0
        var channels = 0
        // For the one line that says how it went (5.8.120): the pieces that came and when it was asked.
        var pieces = 0
        var askedAt = 0L
        // The watcher's part (5.8.121): why it closed the connection ("stop", "wait"), when progress last came, and the end.
        val cutBy = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val lastProgress = java.util.concurrent.atomic.AtomicLong(0)
        val over = java.util.concurrent.atomic.AtomicBoolean(false)
        var watcher: Thread? = null
        var stageSaid = ""
        var stagesLogged = 0
        ApiLog.add("Streamed speech (${model.substringAfterLast('/')}): asked for ${text.length} characters", "Create")
        try {
            Socket().use { s ->
                Direct.bind(s, host)
                s.connect(InetSocketAddress(host, port), 5_000)
                s.soTimeout = 15_000
                val out = s.getOutputStream()
                val inp = BufferedInputStream(s.getInputStream())
                NpuFeed.handshake(out, inp, host, port, key, PATH, NpuFeed.AUTH_PROTOCOL)
                // Its greeting: the audio's form and a session.
                val hello = NpuFeed.readMessage(inp, out)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return give("no greeting")
                if (hello.optString("type") == "error") return give(hello.optString("error_code").ifBlank { hello.optString("error") }, keep = true)
                rate = hello.optInt("sample_rate", 24_000)
                channels = hello.optInt("channels", 1).coerceIn(1, 2)
                val req = JSONObject().put("type", "synthesize").put("model", model).put("text", text).put("input", text)
                    .put("response_format", "pcm")
                hello.optString("session_id").takeIf { it.isNotBlank() }?.let { req.put("session_id", it) }
                voice?.takeIf { it.isNotBlank() }?.let { req.put("voice", it) }
                if (language.isNotBlank()) req.put("language", language)
                NpuFeed.sendText(out, req.toString())
                val asked = System.currentTimeMillis()
                askedAt = asked
                // ■ Stop and the wait for a first piece must act while the reading below waits inside a message: it
                // answers the Tiiny's pings there and can sit for 30 s (26 Dec 2026: the 20 s limit didn't act, and a
                // stop was heard late). A watcher closes the connection; the reading then ends with [cutBy].
                watcher = Thread {
                    while (cutBy.get() == null && !over.get()) {
                        try { Thread.sleep(300) } catch (e: InterruptedException) { break }
                        val now = System.currentTimeMillis()
                        val why = when {
                            p.cancelled() -> "stop"
                            pieces == 0 && now - asked > firstPieceWait(lastProgress.get().takeIf { it > 0 }?.let { now - it }) -> "wait"
                            else -> null
                        } ?: continue
                        if (over.get() || !cutBy.compareAndSet(null, why)) break
                        // The Tiiny stops speaking too; then the connection goes, which ends the read that waits.
                        runCatching { synchronized(out) { NpuFeed.sendText(out, JSONObject().put("type", "stop").toString()) } }
                        runCatching { s.close() }
                    }
                }.also { it.isDaemon = true; it.start() }
                // The kinds of message that came (their fields' names only), so the log shows what the channel sends.
                val kinds = LinkedHashSet<String>()
                var first = true
                var got = 0
                var done = false
                var last = System.currentTimeMillis()
                // Short waits, so Stop is heard within a second; a minute without a first piece (30 s between pieces) ends it.
                s.soTimeout = 1_000
                while (true) {
                    // Stopped, or waited long enough for a first piece: the watcher above has closed the connection.
                    cutBy.get()?.let { throw java.net.SocketException("closed by the app") }
                    // Waits only for a message's first byte in short steps (never mid-frame), then reads it whole.
                    val ready = try { inp.mark(1); inp.read().also { inp.reset() } >= 0 } catch (e: java.net.SocketTimeoutException) {
                        if (System.currentTimeMillis() - last > if (got == 0) 60_000 else 30_000) break
                        continue
                    }
                    if (!ready) { if (got > 0) done = true; break } // closed by the Tiiny after the audio: that's its end
                    s.soTimeout = 30_000
                    val m = try { NpuFeed.readAny(inp, out) } finally { s.soTimeout = 1_000 }
                    if (m == null) { if (got > 0) done = true; break }
                    last = System.currentTimeMillis()
                    val o = if (m.first) runCatching { JSONObject(m.second.toString(Charsets.UTF_8)) }.getOrNull() else null
                    if (first) {
                        first = false
                        // The fields' names and kinds only (5.8.62): with values, the spoken text and a piece of audio were in the log.
                        ApiLog.add("Streamed speech: the Tiiny answered " + (o?.let { "JSON " + WsProbe.shape(it, 0).take(500) } ?: "${m.second.size} bytes of binary"), "Create")
                    }
                    // Each further kind of message once (up to four): what the channel sends besides the first.
                    if (kinds.size < 4 && kinds.add(o?.let { WsProbe.shape(it, 0).take(300) } ?: "binary") && kinds.size > 1) {
                        ApiLog.add("Streamed speech: another kind of message: " + (o?.let { "JSON " + kinds.last() } ?: "${m.second.size} bytes of binary"), "Create")
                    }
                    // An error of the Tiiny's in the middle (27 Dec 2026: MOSS-TTS-Nano, "internal_error" after 13 s of
                    // sound): this text goes the usual way, and the next one is tried live again (5.8.125; it used to
                    // switch live speech off for the model until the app started again).
                    if (o?.optString("type") == "error") return give(o.optString("error_code").ifBlank { o.optString("error") }, keep = true)
                    // A progress message: the Tiiny is at work, said under the answer; its figures go to the log when they change.
                    if (o != null) preparing(o)?.let { said ->
                        lastProgress.set(System.currentTimeMillis())
                        if (got == 0) p.update(said, null)
                        val at = "stage ${o.optString("stage").filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(30)}, part ${o.optInt("segment_index", -1)} of ${o.optInt("segment_count", -1)}"
                        if (at != stageSaid && stagesLogged++ < 8) { stageSaid = at; ApiLog.add("Streamed speech: $at, ${(System.currentTimeMillis() - asked) / 1000} s after asking", "Create") }
                    }
                    val bytes = when {
                        !m.first -> m.second
                        o == null -> continue
                        // "audio_data" is what TiinyOS service 0.1.62 sends (seen 18 Dec 2026: {type: audio, audio_data, chunk_index, is_final,
                        // sample_rate, channels, text}); until 5.8.62 it wasn't among these, so no piece was ever played.
                        else -> listOf("audio_data", "audio", "data", "chunk", "audio_base64", "payload").firstNotNullOfOrNull { k ->
                            o.optString(k).takeIf { it.length > 16 }?.let { b -> runCatching { android.util.Base64.decode(b, android.util.Base64.DEFAULT) }.getOrNull() }
                        }
                    }
                    if (bytes == null) {
                        if (o != null && (o.optString("type") in DONE || o.optBoolean("done") || o.optBoolean("is_final"))) { done = true; break }
                        continue
                    }
                    // The pieces' form: a WAV, or raw samples whose kind the greeting or the message names.
                    val declared = formatOf(o) ?: formatOf(hello)
                    val samples = pcmOf(bytes, declared) ?: return give("audio pieces the phone can't play as they come (" +
                        (declared?.let { "said to be $it, " } ?: "no format named, ") + "keys: ${o?.keys()?.asSequence()?.take(8)?.joinToString(", ") ?: "binary"}; " +
                        "they start with " + bytes.take(4).joinToString(" ") { "%02x".format(it) } + ")")
                    // [sink] (5.8.124): one of several pieces read one after another; its player is the caller's, kept
                    // over all of them.
                    if (got == 0) wavFormat(bytes)?.let { (r, ch) -> rate = r; channels = ch }
                    if (sink != null) sink.write(samples, rate, channels)
                    else {
                        if (player == null) player = track(rate, channels)
                        player?.write(samples, 0, samples.size)
                    }
                    pcm.write(samples)
                    got++
                    pieces = got
                    p.update("Speaking (streamed, ${count(got, "piece")})", null)
                    if (o != null && (o.optBoolean("done") || o.optBoolean("is_final") || o.optString("type") in DONE)) { done = true; break }
                }
                if (pcm.size() == 0) return give("no audio came")
                // Cut off (no end said, the channel went quiet or closed): the whole file the usual way instead.
                if (!done) return give("the audio stopped without an end (${got} pieces)")
                failed.remove(model)
            }
            // Let what was written play out before the player goes (stop() in stream mode plays what's buffered).
            player?.let { t -> runCatching { t.stop(); Thread.sleep((pcm.size() * 1000L / (rate * channels * 2)).coerceAtMost(3_000)) } }
            playedLive = true
            return Wav.build(pcm.toByteArray(), rate, channels)
        } catch (e: MediaException) {
            throw e
        } catch (e: NpuFeed.FeedRefused) {
            return give("refused (${e.message})")
        } catch (e: Exception) {
            // Closed by the watcher: a stop is a stop. A wait that ran out goes the usual way, and so does this model from
            // then on until the app is started anew (5.8.122): MOSS-TTS-Nano's live channel sent one progress message
            // and nothing more (27 Dec 2026), so every reading began with 20 s of waiting for nothing.
            when (cutBy.get()) {
                "stop" -> throw MediaException("Stopped")
                "wait" -> return give("no piece of audio within ${firstPieceWait(lastProgress.get().takeIf { it > 0 }?.let { System.currentTimeMillis() - it }) / 1000} s of asking")
            }
            return give("${e.javaClass.simpleName}: ${e.message?.take(80)}")
        } finally {
            over.set(true)
            watcher?.interrupt()
            player?.let { runCatching { it.stop() }; it.release() }
            // However it ended, a stop included: how much came, so a silent reading can be told from a slow one.
            if (askedAt > 0) ApiLog.add("Streamed speech (${model.substringAfterLast('/')}): ${count(pieces, "piece")} with " +
                "${n1(pcm.size() / (maxOf(1, rate) * maxOf(1, channels) * 2.0))} s of audio came in ${(System.currentTimeMillis() - askedAt) / 1000} s", "Create")
        }
    }

    private val DONE = setOf("done", "end", "complete", "completed", "finished", "synthesis_complete", "audio_end")

    /** Falls back: said once in the log, and the usual way for this model for the rest of the session (not for "no model": [keep]). */
    private fun give(why: String, keep: Boolean = false): ByteArray? {
        ApiLog.add("Streamed speech (${current.substringAfterLast('/')}): $why; the whole file comes the usual way instead" + (if (!keep) ", for this model until the app starts again" else ""), "Create")
        if (!keep) failed.add(current)
        return null
    }

    /** A WAV piece's own sample rate and channels (16-bit PCM only); null if it isn't one. */
    private fun wavFormat(b: ByteArray): Pair<Int, Int>? {
        if (b.size < 12 || String(b, 0, 4, Charsets.ISO_8859_1) != "RIFF") return null
        val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        // Its "fmt " chunk wherever it is (a JUNK or LIST chunk may come first).
        var i = 12
        while (i + 8 <= b.size) {
            val size = bb.getInt(i + 4)
            if (String(b, i, 4, Charsets.ISO_8859_1) == "fmt " && i + 8 + 16 <= b.size) {
                if (bb.getShort(i + 8).toInt() != 1 || bb.getShort(i + 22).toInt() != 16) return null
                return bb.getInt(i + 12) to bb.getShort(i + 10).toInt().coerceIn(1, 2)
            }
            if (size < 0) return null
            i += 8 + size + (size and 1)
        }
        return null
    }

    /** The sample format a message names ("pcm_s16le", "float32"…), lower case; null if none. */
    private fun formatOf(o: JSONObject?): String? = o?.let { m ->
        listOf("format", "encoding", "audio_format", "dtype", "sample_format", "codec").firstNotNullOfOrNull { k -> m.optString(k).takeIf { it.isNotBlank() }?.lowercase() }
    }

    /**
     * 16-bit PCM from a piece: a WAV's samples; raw samples only when their kind is named (16-bit as they are, 32-bit
     * float converted). Null: can't play it as it comes (compressed, or nothing says what it is: noise otherwise).
     */
    private fun pcmOf(b: ByteArray, declared: String?): ByteArray? {
        if (b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF") {
            if (wavFormat(b) == null) return null // not 16-bit PCM: not played as it comes
            var i = 12
            val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            while (i + 8 <= b.size) {
                val id = String(b, i, 4, Charsets.ISO_8859_1)
                val size = bb.getInt(i + 4)
                if (id == "data") return b.copyOfRange(i + 8, minOf(b.size, i + 8 + maxOf(size, 0)))
                i += 8 + maxOf(size, 0) + (size and 1)
            }
            return null
        }
        val d = declared ?: return null
        return when {
            ("16" in d && ("pcm" in d || "int" in d || "s16" in d)) || d == "pcm" -> if (b.size % 2 == 0) b else null
            ("f32" in d || "float" in d) && b.size % 4 == 0 -> {
                val f = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                val out = java.nio.ByteBuffer.allocate(b.size / 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                while (f.hasRemaining()) out.putShort((f.get().coerceIn(-1f, 1f) * 32767).toInt().toShort())
                out.array()
            }
            else -> null
        }
    }

    internal fun track(rate: Int, channels: Int): android.media.AudioTrack {
        val ch = if (channels == 2) android.media.AudioFormat.CHANNEL_OUT_STEREO else android.media.AudioFormat.CHANNEL_OUT_MONO
        val min = android.media.AudioTrack.getMinBufferSize(rate, ch, android.media.AudioFormat.ENCODING_PCM_16BIT)
        return android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(rate).setChannelMask(ch)
                .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, rate * channels * 2))
            .setTransferMode(android.media.AudioTrack.MODE_STREAM)
            .build().also {
                // Heard from the first piece on (5.8.120). Android starts a streamed track only once the written audio
                // reaches its start threshold; left as it is, a short first piece waited in the buffer unheard, and
                // came out as a blip when the reading was stopped (26 Dec 2026). A tenth of a second is enough.
                if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { it.setStartThresholdInFrames(maxOf(1, rate / 10)) }
                it.play()
            }
    }
}
