package app.tiinyremote

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Answers read aloud as they are written (5.8.124, the second stage of reading answers aloud). Decided 27 Dec 2026:
 * a switch in the chat's options, one setting for all chats, off to start with; the whole answer is read; ■ Stop
 * under the answer ends the reading and not the writing, the chat's own Stop ends both; where the voice model isn't
 * loaded, or its live channel gives nothing, the answer is read after it is finished, as 🗣 Read aloud does, and a
 * line says why. What is read and whose voice it is: as [ReadAloud].
 *
 * The Tiiny speaks one text at a time (a second request is refused), so the answer goes to it in pieces, one after
 * another: whole sentences, short ones joined. Two things weren't known when this was built, and each answer's line
 * in the log measures them: how long the pause between two pieces is, and how much slower the chat model writes
 * while the Tiiny speaks.
 */
object ReadLive {
    const val SETTING = "chat.readlive"
    /** The first piece is taken as soon as a sentence of this length is whole, so the first sound comes early. */
    const val FIRST_MIN = 40
    /** Later pieces: sentences are joined to at least this, so the voice isn't choppy. */
    const val MIN = 80
    /** One piece at most: a longer one would make its first sound wait, and a stop take longer. */
    const val MOST = 500

    /** A sentence's end with the space after it (closing quotes, brackets and emphasis marks between), or a line's end. */
    private val END = Regex("[.!?…:][\"'”’)\\]*_]*\\s|\\n")
    private val LIST_NUMBER = Regex("\\d+[.)]")

    /** Where the answer's own words end: the app's error at its end isn't read. */
    fun limit(raw: String): Int = listOf(raw.indexOf("\n\n$ERROR_MARK"), if (raw.startsWith(ERROR_MARK)) 0 else -1).filter { it >= 0 }.minOrNull() ?: raw.length

    /**
     * The end (exclusive) of the next piece of [raw] to say, which starts at [from]; -1: nothing is whole yet.
     * A piece ends at a sentence's or a line's end, never inside a code block (it is named whole, as "code") or a
     * table's line, and not right after a list's number. [first]: the smallest piece of [FIRST_MIN] or more; later
     * the largest up to [MOST]. [done]: the answer is finished, so what is left is taken, in pieces of [MOST] at most.
     */
    fun next(raw: String, from: Int, first: Boolean, done: Boolean): Int {
        val limit = limit(raw)
        if (from >= limit) return -1
        // The answer is finished and what is left is one piece: all of it.
        if (done && limit - from <= MOST) return limit
        val cuts = ArrayList<Int>()
        var fences = 0 // ``` seen from [from] on: a piece ends only where they are even (the piece began outside a block)
        var seen = from
        for (m in END.findAll(raw, from)) {
            val cut = m.range.last + 1
            if (cut > limit) break
            fences += countFences(raw, seen, cut)
            seen = cut
            if (fences % 2 != 0) continue
            val lineStart = raw.lastIndexOf('\n', maxOf(from, cut - 2)).let { if (it < from) from else it + 1 }
            val line = raw.substring(lineStart, cut).trim()
            if (line.startsWith("|") || LIST_NUMBER.matches(line)) continue
            cuts += cut
        }
        val min = if (first) FIRST_MIN else MIN
        if (first) cuts.firstOrNull { it - from >= min }?.let { if (it - from <= MOST || !done) return it }
        cuts.lastOrNull { it - from <= MOST }?.takeIf { it - from >= min || done }?.let { return it }
        // A sentence (or a code block) longer than a piece: taken whole once it is complete.
        cuts.firstOrNull { it - from > MOST }?.let { return it }
        if (!done) {
            // Words that never end (no full stop, no new line): cut at a space, so the reading doesn't wait for ever.
            if (limit - from > 4 * MOST && countFences(raw, from, limit) % 2 == 0) return spaceBefore(raw, from, from + MOST)
            return -1
        }
        return if (limit - from <= MOST || countFences(raw, from, limit) % 2 != 0) limit else spaceBefore(raw, from, from + MOST)
    }

    private fun countFences(raw: String, from: Int, to: Int): Int {
        var n = 0
        var i = raw.indexOf("```", from)
        while (i >= 0 && i + 3 <= to) { n++; i = raw.indexOf("```", i + 3) }
        return n
    }

    private fun spaceBefore(raw: String, from: Int, to: Int): Int =
        (minOf(to, raw.length) downTo from + 1).firstOrNull { raw[it - 1].isWhitespace() } ?: minOf(to, raw.length)

    /** A piece as words to say (blank: only code marks, an address or the like; nothing is asked for it). */
    fun say(piece: String): String = ReadAloud.plain(piece)

    /** Why this answer is read only when it is finished; null: it can be read as it is written. */
    fun whyLater(name: String, loaded: Boolean, liveChannel: Boolean, savedVoiceIsAClip: Boolean): String? = when {
        !liveChannel -> "this TiinyOS doesn't speak while it is asked (service 0.1.61 or newer does)"
        !loaded -> "$name isn't loaded"
        savedVoiceIsAClip -> "your saved voice is a recording, which $name can't speak live"
        else -> null
    }

    /** The log's line for one answer read this way: the two things that weren't known, measured. */
    fun line(name: String, chars: Int, pieces: Int, firstSoundMs: Long?, longestPauseMs: Long, spoke: Rate, quiet: Rate, ended: String): String =
        "Chat: answer read aloud as it was written by $name (${"%,d".format(java.util.Locale.UK, chars)} characters in ${count(pieces, "piece")}$ended): " +
            listOfNotNull(
                firstSoundMs?.let { "first sound ${n1(it / 1000.0)} s after the first written word" },
                if (pieces > 1) "longest pause between two pieces ${n1(longestPauseMs / 1000.0)} s" else null,
                spoke.said()?.let { "written at $it characters a second while the Tiiny spoke" + (quiet.said()?.let { q -> ", $q while it didn't" } ?: "") },
            ).joinToString(", ").ifBlank { "nothing measured" }

    /** Characters written in a time: the chat model's speed, as the phone saw the answer grow. */
    class Rate {
        var chars = 0L
        var ms = 0L
        fun add(c: Int, t: Long) { if (c >= 0 && t > 0) { chars += c; ms += t } }
        /** Null under three seconds: too short to say anything. */
        fun said(): String? = if (ms < 3_000) null else "%.0f".format(java.util.Locale.UK, chars * 1000.0 / ms)
    }

    /** The pauses of one reading: when sound was first written, and the longest gap before a piece's first sound. */
    class Clock {
        var firstSoundAt = 0L
        var longestPauseMs = 0L
        /** When what was written so far will have played out. */
        var playEnd = 0L
        private var pieceStarts = false
        fun piece() { pieceStarts = true }
        /** [ms] of audio written at [now]. */
        fun wrote(now: Long, ms: Long) {
            if (firstSoundAt == 0L) firstSoundAt = now
            if (pieceStarts) {
                if (playEnd in 1 until now) longestPauseMs = maxOf(longestPauseMs, now - playEnd)
                pieceStarts = false
            }
            playEnd = maxOf(now, playEnd) + ms
        }
    }
}

/** The phone's side of a reading in pieces: one player for all of them, so nothing clicks between two. */
class LiveSink(val clock: ReadLive.Clock = ReadLive.Clock()) {
    private var track: android.media.AudioTrack? = null
    private var rate = 0
    private var channels = 0

    fun write(samples: ByteArray, rate: Int, channels: Int) {
        if (track == null || rate != this.rate || channels != this.channels) {
            track?.let { runCatching { it.stop() }; it.release() }
            track = StreamSpeech.track(rate, channels)
            this.rate = rate; this.channels = channels
        }
        clock.wrote(System.currentTimeMillis(), samples.size * 1000L / (maxOf(1, rate) * maxOf(1, channels) * 2))
        track?.write(samples, 0, samples.size)
    }

    /** At the end: what was written plays out, unless [stopped]. */
    fun finish(stopped: () -> Boolean) {
        val t = track ?: return
        track = null
        runCatching { t.stop() } // in stream mode: plays what is buffered, then stops
        while (!stopped() && System.currentTimeMillis() < clock.playEnd) Thread.sleep(100)
        if (stopped()) runCatching { t.pause(); t.flush() }
        t.release()
    }
}

/** One reading as it is written: its chat and its own stop. */
internal class LiveRead(val chatId: String) {
    val stop = AtomicBoolean(false)
}

/**
 * Chat options → 🗣 Read answers aloud, switched on: the voice model is loaded beside what is loaded, if there is
 * room (nothing is unloaded for it), and a line says how it went.
 */
fun StudioViewModel.readLiveSwitched(on: Boolean, models: List<ModelInfo>) {
    setSetting(ReadLive.SETTING, if (on) "1" else "0")
    if (!on) { liveRead?.stop?.set(true); return }
    val id = modelFor("speech", models) { it.isSpeech }
    val m = models.firstOrNull { it.id == id }
    if (m == null) { note("No Read aloud model is installed (Models → Store, e.g. ${Recs.voiceExample()}): answers can't be read aloud yet."); return }
    if (m.running) return
    viewModelScope.launch(Dispatchers.IO) {
        val ok = runCatching { loadFirst(client(), settingsStore.load(), m, "reading answers aloud") }.getOrDefault(false)
        note(if (ok) "${m.name} is loaded: answers are read as they are written." else "${m.name} couldn't be loaded beside your models just now: answers are read once they are finished.")
    }
}

/**
 * Reads the answer now being written in chat [id] aloud, piece by piece, until it is finished ([chatStop]: the
 * chat's own Stop, which ends this too). Does nothing with the switch off. Runs on a thread of its own: the answer's
 * writing never waits for it.
 */
internal fun StudioViewModel.readAsWritten(id: String, models: List<ModelInfo>, chatStop: AtomicBoolean) {
    if (setting(ReadLive.SETTING, "0") != "1") return
    // One reading at a time (the Tiiny speaks one text at a time): an answer of another chat isn't read meanwhile.
    if (liveRead != null) { ApiLog.add("Chat: this answer isn't read aloud, another one is being read", "Chat"); return }
    val read = LiveRead(id)
    liveRead = read
    _liveReading.value = id
    _liveReadSaid.value = ""
    Thread {
        val sink = LiveSink()
        var name = ""
        var pieces = 0
        var chars = 0
        var firstWordAt = 0L
        var ended = ""
        var later: String? = null
        var noModel = false
        val spoke = ReadLive.Rate()
        val quiet = ReadLive.Rate()
        fun answer() = _all.value[id]?.lastOrNull()?.takeIf { it.role == "assistant" }?.text.orEmpty()
        fun busy() = id in _busyChats.value
        fun stopped() = read.stop.get() || chatStop.get()
        var taken = 0
        var said = ""
        try {
            val c = client()
            val voiceId = modelFor("speech", models) { it.isSpeech }
            if (voiceId == null) {
                // No voice model at all: said under the answer once it is finished (its line is kept by its text).
                noModel = true
                while (busy() && !stopped()) Thread.sleep(300)
                return@Thread
            }
            name = voiceId.substringAfterLast('/')
            // Loaded or not as the Tiiny says now (the list the chat was sent with can be minutes old).
            val now = runCatching { settingsStore.load().let { TiinyApi(it.tiinyUrl, it.apiKey).catalog().models } }.getOrNull() ?: models
            val loaded = now.any { it.id == voiceId && it.running }
            val caps = if (loaded) runCatching { Tools.voiceCaps(c, voiceId) }.getOrNull() else null
            // The voice, as the chat's "speak" tool and 🗣 Read aloud choose it: the one picked in Create → Voice if this
            // model has it; a saved recording where the model takes one (not live: then after the answer); else its own.
            val savedSpeaker = prefs.getString("voice_speaker", null)?.takeIf { caps != null && it in caps.speakers }
            val clip = savedSpeaker == null && savedClip() != null && (caps == null || caps.clone) && !Learnt.noClone(voiceId)
            val voice = savedSpeaker ?: caps?.speakers?.firstOrNull()
            later = ReadLive.whyLater(name, loaded, Tools.newTiinyOs(c), clip)
            if (later == null) _liveReadSaid.value = "🗣 Read aloud as it is written ($name)"
            else _liveReadSaid.value = "🗣 Read aloud when it is finished: $later."
            var last = System.currentTimeMillis()
            var lastLen = 0
            while (!stopped()) {
                val text = answer()
                val writing = busy()
                val t = System.currentTimeMillis()
                if (firstWordAt == 0L && text.isNotBlank()) { firstWordAt = t; last = t; lastLen = text.length }
                // The answer was changed under the reading (cleared and begun again): what follows isn't read live.
                if (!text.startsWith(said)) { later = "the answer was begun again while it was read"; taken = 0; said = ""; continue }
                if (firstWordAt > 0 && writing) { quiet.add(text.length - lastLen, t - last) }
                last = t; lastLen = text.length
                if (later != null) { if (!writing) break; Thread.sleep(200); continue }
                val end = ReadLive.next(text, taken, pieces == 0, !writing)
                if (end < 0) { if (!writing) break; Thread.sleep(150); continue }
                val piece = text.substring(taken, end)
                val say = ReadLive.say(piece)
                if (say.isBlank()) { taken = end; said = text.substring(0, taken); continue }
                sink.clock.piece()
                val p = Progress(update = { _, _ -> }, cancelled = { stopped() })
                val wav = try {
                    StreamSpeech.speak(c, c.apiKey, voiceId, say, voice, "", p, sink)
                } catch (e: MediaException) {
                    if (stopped()) break
                    throw e
                }
                val t2 = System.currentTimeMillis()
                val len2 = answer().length
                // The chat model's speed while the Tiiny spoke: only if it was still writing at the piece's end.
                if (busy()) spoke.add(len2 - lastLen, t2 - last)
                last = t2; lastLen = len2
                if (wav == null) {
                    // The live channel gave nothing (its reason is in the log): the rest when the answer is finished.
                    later = if (pieces == 0) "$name's live channel gave nothing" else "$name's live channel broke off"
                    _liveReadSaid.value = "🗣 The rest is read when the answer is finished: $later."
                    continue
                }
                pieces++
                chars += say.length
                taken = end
                said = text.substring(0, taken)
            }
            if (stopped()) ended = ", stopped by you"
        } catch (e: Exception) {
            ApiLog.add("Chat: reading the answer aloud as it is written failed (${e.message?.take(120)})", "Chat")
            if (later == null) later = "reading it live failed"
        } finally {
            sink.finish { stopped() }
            val text = answer()
            if (!noModel && (pieces > 0 || later == null)) ApiLog.add(ReadLive.line(name, chars, pieces,
                (sink.clock.firstSoundAt - firstWordAt).takeIf { sink.clock.firstSoundAt > 0 && firstWordAt > 0 }, sink.clock.longestPauseMs, spoke, quiet, ended), "Chat")
            val why = later
            val rest = if (why != null && !stopped() && appErrorOf(text) == null) text.substring(minOf(taken, text.length)) else ""
            viewModelScope.launch(Dispatchers.Main) {
                if (noModel && text.isNotBlank()) readNotes[ReadAloud.key(id, text)] = "Not read aloud: no Read aloud model is installed (Models → Store, e.g. ${Recs.voiceExample()})."
                liveRead = null
                _liveReading.value = null
                _liveReadSaid.value = ""
                // Read after the answer is finished, as 🗣 Read aloud does, with a line that says why.
                if (rest.isNotBlank() && why != null) {
                    ApiLog.add("Chat: the answer is read aloud now that it is finished ($why)", "Chat")
                    readAloud(id, text, models, rest = rest, why = why)
                }
            }
        }
    }.also { it.isDaemon = true; it.name = "read-as-written" }.start()
}

/** ■ Stop under an answer that is read as it is written: the reading ends, the writing goes on. */
fun StudioViewModel.stopReadLive() { liveRead?.stop?.set(true) }
