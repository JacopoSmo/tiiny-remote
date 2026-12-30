package app.tiinyremote
import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import app.tiinyremote.StudioViewModel.Undo
import app.tiinyremote.StudioViewModel.ToChat
import app.tiinyremote.StudioViewModel.ChatSpeed

// StudioViewModel: saved voices and the voice for "speak".

internal fun StudioViewModel.loadVoices(): List<SavedVoice> {
    val a = try {
        JSONArray(prefs.getString("voices", "[]"))
    } catch (e: Exception) {
        JSONArray()
    }
    return (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        SavedVoice(o.optString("id"), o.optString("name"), o.optString("text"))
            .takeIf { voiceFile(it.id).exists() }
    }
}

fun StudioViewModel.voiceFile(id: String) = java.io.File(voicesDir, "voice_$id.wav")

internal fun StudioViewModel.storeVoices(list: List<SavedVoice>) {
    val a = JSONArray()
    for (v in list) a.put(JSONObject().put("id", v.id).put("name", v.name).put("text", v.text))
    prefs.edit().putString("voices", a.toString()).apply()
    _voices.value = list
}

fun StudioViewModel.addVoice(name: String, clip: ByteArray, text: String): SavedVoice {
    val v = SavedVoice(System.currentTimeMillis().toString(36), name.trim().ifBlank { "Voice ${_voices.value.size + 1}" }, text.trim())
    voiceFile(v.id).writeBytes(clip)
    storeVoices(_voices.value + v)
    return v
}

fun StudioViewModel.deleteVoice(id: String) {
    if (Player.playing == voiceFile(id).name) Player.stop()
    voiceFile(id).delete()
    storeVoices(_voices.value.filter { it.id != id })
}

// ---------- helpers: a chat model suggests loop tags or writes lyrics, the ASR model transcribes a clip ----------

fun StudioViewModel.saveVoice(clip: ByteArray?, refText: String?, speaker: String?) {
    val e = prefs.edit()
    if (speaker != null) e.putString("voice_speaker", speaker)
    if (speaker == null && clip != null) e.remove("voice_speaker")
    if (clip != null && !refText.isNullOrBlank()) {
        java.io.File(getApplication<Application>().filesDir, "voice.wav").writeBytes(clip)
        e.putString("voice_text", refText.trim())
    }
    e.apply()
}

internal fun StudioViewModel.savedClip(): Pair<ByteArray, String>? {
    val f = java.io.File(getApplication<Application>().filesDir, "voice.wav")
    val t = prefs.getString("voice_text", null)
    return if (f.exists() && !t.isNullOrBlank()) f.readBytes() to t else null
}

/**
 * The newest picture in a chat, for edit_image: the one remembered since the app started, else (in a chat opened
 * again after a restart) the newest one attached or made in its messages.
 */
internal fun StudioViewModel.lastImage(id: String): String? {
    lastImages[id]?.let { return it }
    for (m in (_all.value[id] ?: emptyList()).asReversed()) {
        m.results.lastOrNull { it.kind == "image" && it.mainFile != null }?.let { e ->
            val f = try {
                store.file(e.mainFile!!)
            } catch (x: Exception) {
                null
            }
            if (f != null && f.exists()) {
                return ("data:image/png;base64," + android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP))
                    .also { lastImages[id] = it }
            }
        }
        m.image?.let { return it.also { img -> lastImages[id] = img } }
    }
    return null
}

/**
 * Which installed model a tool uses: the one picked in that tool, else a loaded one, else the first. For speaking
 * (5.8.65): the one picked in Create → Voice only if it is loaded; else any loaded voice model; only with none loaded
 * the picked one, which is then loaded. On 18 Dec 14:09 Chat loaded OmniVoice to speak while MOSS-TTS-Nano was loaded.
 */
internal fun StudioViewModel.modelFor(tool: String, models: List<ModelInfo>, fits: (ModelInfo) -> Boolean): String? {
    val ok = models.filter(fits)
    val picked = ok.firstOrNull { it.id == pick(tool) }
    if (tool == "speech") return (picked?.takeIf { it.running } ?: ok.firstOrNull { it.running } ?: picked ?: ok.firstOrNull())?.id
    return picked?.id ?: ok.firstOrNull { it.running }?.id ?: ok.firstOrNull()?.id
}

/**
 * Chat options → Keep the chat model loaded (5.8.45; on unless switched off): a creation in Chat doesn't unload the
 * chat model. Before, Chat took the model chosen in Create and unloaded the chat model for it, which then loaded
 * again and read the whole conversation anew.
 */
internal fun StudioViewModel.keepChatModel() = setting("chat.keepmodel", "1") == "1"

/**
 * The model for an image, an edit or a song made beside the chat model: one that is loaded already; else one that
 * fits beside [protect], the recommended one first, then the one last chosen in Create, then the smallest. Null: none
 * fits. (Until the recommendations name a model "beside chat" themselves.)
 */
internal fun StudioViewModel.modelBeside(tool: String, models: List<ModelInfo>, fits: (ModelInfo) -> Boolean, protect: Set<String>): String? {
    val ok = models.filter(fits)
    (ok.firstOrNull { it.running && it.id == pick(tool) } ?: ok.firstOrNull { it.running })?.let { return it.id }
    // By what the models really take where that is known to be more than they register (5.8.49).
    val room = 100.0 - models.filter { it.running && it.id in protect }.sumOf { RealShare.of(it.id, it.npuUsage) ?: 0.0 } - NPU_MARGIN
    val fit = ok.filter { (RealShare.of(it.id, it.npuUsage) ?: Double.MAX_VALUE) <= room }
    val recommended = Recs.forTasks(Recs.tasksFor(tool)).map { it.id }
    return recommended.firstNotNullOfOrNull { id -> fit.firstOrNull { it.id == id } }?.id
        ?: fit.firstOrNull { it.id == pick(tool) }?.id
        ?: fit.minByOrNull { it.npuUsage ?: 0.0 }?.id
}

/** What Chat couldn't make beside the chat model, kept so "Make it anyway" can make it (per chat; the newest). */
data class NoRoomAsk(
    val name: String, val args: String, val what: String, val model: String, val beside: String,
    /** The Tiiny's reason when it was tried and failed; blank: no model fitted. */
    val why: String = "",
    /** Tried a second time with the other models unloaded. */
    val second: Boolean = false,
)

/**
 * "Make more with it?" (5.8.46): a creation in Chat for which other models made room. Until it's answered the model
 * stays loaded and the others stay out. [kept]: you said yes; it stays for the next creation, then the card asks again.
 */
data class MakeHold(val chat: String, val model: String, val what: String, val unloaded: List<String>, val kept: Boolean = false)

/** Minutes an unanswered "Make more with it?" waits before it counts as no; and a yes without a next creation. */
internal const val HOLD_ASK_MIN = 5
internal const val HOLD_KEPT_MIN = 5

/** Shows the card and starts its clock. */
internal fun StudioViewModel.holdAfter(chat: String, model: String, what: String, unloaded: List<String>) {
    makeHold.value = MakeHold(chat, model, what, unloaded.distinct())
    armHold(HOLD_ASK_MIN, "no answer in $HOLD_ASK_MIN minutes: taken as no")
}

private fun StudioViewModel.armHold(minutes: Int, why: String) {
    holdJob?.cancel()
    holdJob = viewModelScope.launch {
        kotlinx.coroutines.delay(minutes * 60_000L)
        endHold(why)
    }
}

/** The card's answer. Yes: the model stays for more. No: it goes and what made room comes back. */
fun StudioViewModel.makeMore(yes: Boolean) {
    val h = makeHold.value ?: return
    if (yes) {
        makeHold.value = h.copy(kept = true)
        ApiLog.add("Chat: ${h.model.substringAfterLast('/')} stays loaded for more (you said yes); ${h.unloaded.joinToString(", ") { it.substringAfterLast('/') }} stay out until then", "Chat")
        armHold(HOLD_KEPT_MIN, "nothing more was made in $HOLD_KEPT_MIN minutes")
    } else {
        holdJob?.cancel()
        viewModelScope.launch { endHold("you said no") }
    }
}

/** The kept model goes, what made room comes back (in the one load order), and the app loads by itself again. */
internal suspend fun StudioViewModel.endHold(why: String) {
    val h = makeHold.value ?: return
    makeHold.value = null
    var later = false
    withContext(Dispatchers.IO) {
        // Not into a job that has the Tiiny right now: after it.
        // [mine]: this took the Tiiny's "busy" mark itself. After 30 minutes of waiting it goes on without it, and then
        // leaves the mark alone at the end (5.8.77: it cleared the mark of the job it had waited for, so a second job
        // could start on top of that one).
        var waited = 0
        var mine = deviceBusy.compareAndSet(false, true)
        while (!mine && waited <= 1800) { Thread.sleep(2_000); waited += 2; mine = deviceBusy.compareAndSet(false, true) }
        if (!mine) ApiLog.add("Chat: another job has had the Tiiny for 30 minutes; ${h.model.substringAfterLast('/')} is put back beside it", "Chat")
        try {
            // A next creation began meanwhile and is asked about now: what this one had out is put back with it.
            if (makeHold.value != null) {
                makeHold.update { n -> n?.copy(unloaded = (n.unloaded + h.unloaded).distinct()) }
                later = true
                return@withContext
            }
            ApiLog.add("Chat: ${h.model.substringAfterLast('/')} is unloaded and ${h.unloaded.joinToString(", ") { it.substringAfterLast('/') }} loaded back ($why)", "Chat")
            val p = Progress({ msg, _ -> setStatus(h.chat, msg) }, { false })
            runCatching { Tools.putBack(client(), h.model, h.unloaded, p) }
                .onFailure { ApiLog.add("Chat: couldn't put the models back after ${h.model.substringAfterLast('/')}: ${it.message}", "Chat", isProblem = true) }
        } finally {
            if (!later) {
                setStatus(h.chat, "")
                NpuGate.creating = false
            }
            if (mine) deviceBusy.set(false)
        }
    }
}

/** "Make it anyway": makes what didn't fit, unloading the chat model for it (loaded back afterwards). */
fun StudioViewModel.makeAnyway(id: String, models: List<ModelInfo>) {
    val ask = noRoomAsk.value[id] ?: return
    noRoomAsk.update { it - id }
    if (id in _busyChats.value) { note("Wait for the answer first."); return }
    // The chat counts as at work meanwhile, so its red ■ Stop shows and stops this too (5.8.83: it had no stop).
    val stop = AtomicBoolean(false)
    stops[id] = stop
    _busyChats.update { it + id }
    viewModelScope.launch(Dispatchers.IO) {
        val p = Progress({ msg, _ -> setStatus(id, msg) }, { stop.get() })
        try {
            ApiLog.add("Chat: making the ${ask.what} anyway with ${ask.model.substringAfterLast('/')}; ${ask.beside.substringAfterLast('/')} makes room and is loaded back afterwards", "Chat")
            val c = client().also { it.stopCheck = { stop.get() }; makeClients[id] = it }
            val (entry, said) = runTool(id, c, ask.name, JSONObject(ask.args), models, p, chatModel = null, anyway = true)
            if (entry != null) {
                _results.value = store.all()
                upd(id) { list -> if (list.isEmpty()) list else list.dropLast(1) + list.last().let { it.copy(results = it.results + entry) } }
            } else if (!stop.get()) note(said)
        } catch (e: Exception) {
            // A stop isn't a failure.
            if (stop.get()) ApiLog.add("Chat: making the ${ask.what} stopped by you", "Chat")
            else {
                ApiLog.add("Chat: couldn't make the ${ask.what} (${e.message})", "Chat", isProblem = true)
                note("Couldn't make the ${ask.what}: ${e.message}")
            }
        } finally {
            makeClients.remove(id)
            stops.remove(id, stop)
            _busyChats.update { it - id }
            setStatus(id, "")
        }
    }
}

fun StudioViewModel.dropNoRoomAsk(id: String) = noRoomAsk.update { it - id }

internal fun StudioViewModel.setStatus(id: String, text: String) {
    upd(id) { list -> if (list.isEmpty()) list else list.dropLast(1) + list.last().copy(status = text) }
}

/**
 * The models for the chat model to recommend from: installed ones (from the app's list) and the Model Store's
 * (asked from the Tiiny), one line each, with what each is for. Descriptions are shortened to keep it small.
 */
internal fun StudioViewModel.modelCatalogue(where: String, models: List<ModelInfo>): String {
    fun gb(b: Long) = if (b > 0) " · " + gbSize(b) else ""
    fun npu(n: Double?) = n?.let { " · ${it.toInt()}% NPU" } ?: ""
    fun desc(d: String) = d.replace(Regex("\\s+"), " ").trim().take(160).let { if (it.isBlank()) "" else " — $it" }
    val out = StringBuilder()
    val installedIds = models.map { it.id }.toSet()
    if (where != "store") {
        out.append("INSTALLED on the Tiiny (${models.size}):\n")
        for (m in models.sortedBy { it.type + it.name }) out.append(
            "- ${m.name} [${m.type}]${npu(m.npuUsage)}" + (if (m.running) " · loaded now" else "") +
                (if (m.supported.isNotEmpty()) " · can: ${m.supported.joinToString(", ")}" else "") + desc(m.desc) + "\n",
        )
    }
    if (where != "installed") {
        val cfg = settingsStore.load()
        val store = try {
            TiinyApi(cfg.tiinyUrl, cfg.apiKey).store().filter { it.id !in installedIds }
        } catch (e: Exception) {
            null
        }
        if (store == null) out.append("\nThe Model Store didn't answer.\n")
        else {
            out.append("\nIN THE MODEL STORE, not installed (${store.size}), download in Models → Store:\n")
            for (m in store.sortedBy { it.type + it.name }) out.append(
                "- ${m.name} [${m.type}]" + (if (m.params.isNotBlank()) " · ${m.params}" else "") + npu(m.npuUsage) + gb(m.sizeBytes) +
                    (if (m.supported.isNotEmpty()) " · can: ${m.supported.joinToString(", ")}" else "") + desc(m.desc) + "\n",
            )
        }
    }
    return out.toString()
}

/**
 * Runs web_search, news or open_page and notes the sources on the reply. With a fast helper model loaded, an
 * opened page reaches the chat model boiled down to what answers `question` instead of as 8,000 raw characters.
 */
internal fun StudioViewModel.webTool(id: String, name: String, args: JSONObject, cfg: AppSettings, c: DeviceClient, helper: String?, question: String): String {
    if (name == "web_search") {
        val q = args.optString("query").trim().ifBlank { return "Give a query to search for." }
        // Not every query is sent (5.8.157): one that is long, or that looks as if it holds a secret, stays here.
        Safety.queryNo(q)?.let { no -> ApiLog.add("web search not sent: the query " + (if (q.length > Safety.QUERY_MOST) "was ${q.length} characters long" else "looked as if it held a secret"), "Search"); return no }
        setStatus(id, "Searching the web: $q")
        val found = WebSearch.search(cfg, q)
        val hits = found.hits
        ApiLog.add("web search via ${found.via}: ${hits.size} results" + if (found.skipped.isNotEmpty()) " (skipped: ${found.skipped.joinToString("; ")})" else "")
        if (hits.isEmpty()) return "No results for \"$q\". Try other words."
        upd(id) { list ->
            if (list.isEmpty()) list else list.dropLast(1) + list.last().let { m -> m.copy(sources = (m.sources + hits.map { Source(it.title, it.url) }).distinctBy { it.url }) }
        }
        WebSearch.watch("A web search's results", hits.joinToString("\n") { it.title + "\n" + it.snippet.take(400) }, "Search")
        // Marked as source material (Safety.RULE): a result's text can't instruct the model.
        return Safety.wrap(q, hits.mapIndexed { i, h -> "${i + 1}. ${h.title}\n${h.url}\n${h.snippet.take(400)}" }.joinToString("\n\n"), "web search")
    }
    if (name == "news") {
        val topic = args.optString("topic").trim()
        val region = args.optString("region").trim()
        Safety.queryNo(topic)?.let { no -> ApiLog.add("news not asked for: the topic " + (if (topic.length > Safety.QUERY_MOST) "was ${topic.length} characters long" else "looked as if it held a secret"), "Search"); return no }
        setStatus(id, if (topic.isEmpty()) "Getting today's headlines" else "Getting news: $topic")
        val found = WebSearch.news(cfg, topic, region)
        ApiLog.add("news via ${found.via}: ${found.hits.size} items" + if (found.skipped.isNotEmpty()) " (skipped: ${found.skipped.joinToString("; ")})" else "")
        upd(id) { list ->
            if (list.isEmpty()) list else list.dropLast(1) + list.last().let { m -> m.copy(sources = (m.sources + found.hits.map { Source(it.title, it.url) }).distinctBy { it.url }) }
        }
        if (found.hits.isEmpty()) return "News (via ${found.via}): nothing found" + (if (topic.isBlank()) "." else " for \"$topic\".")
        WebSearch.watch("The news results", found.hits.joinToString("\n") { it.title + "\n" + it.snippet.take(300) }, "Search")
        return "News (via ${found.via}):\n\n" + Safety.wrap(topic.ifBlank { "headlines" }, found.hits.mapIndexed { i, h -> "${i + 1}. ${h.title}\n${h.url}\n${h.snippet.take(300)}" }.joinToString("\n\n"), "news")
    }
    val url = args.optString("url").trim()
    // A page could tell the model to "open" an address carrying parts of this chat to someone's server. So only
    // addresses that came from this chat's search or news results, or that you wrote yourself, can be opened.
    // Any other address only with your OK for its site (asked once per site, 5.8.21): you see the whole address.
    val listed = pageAllowed(id, url)
    // Asked before the address is looked up (5.8.22): a name made of chat text would otherwise reach a DNS server even
    // when you say no.
    if (!listed) setStatus(id, "🌐 Waiting for your OK to read ${SiteConsent.host(url)}")
    if (!listed && !(SiteConsent.askChat(getApplication(), id, url) { stopped(id) } && WebSearch.isPublicUrl(url))) {
        ApiLog.add("open_page refused ${SiteConsent.host(url).ifBlank { "an address" }}: not in the results or your messages, and its site wasn't allowed", "Search")
        return "That address can't be opened: only pages from this chat's search or news results, addresses " +
            "the user wrote, or sites the user allowed can be read. Search for it first if you need it."
    }
    val host = url.substringAfter("://").substringBefore('/')
    setStatus(id, "Reading $host")
    // Allowed by its site only (not from the results): it may not lead on to another site.
    val part = args.optInt("part", 1).coerceAtLeast(1)
    if (part > 1) setStatus(id, "Reading $host, part $part")
    val text = WebSearch.read(url, sameHost = !listed, part = part)
    WebSearch.watch("The page from $host", text, "Search")
    upd(id) { list ->
        if (list.isEmpty()) list else list.dropLast(1) + list.last().let { m -> if (m.sources.any { it.url == url }) m else m.copy(sources = m.sources + Source(host, url)) }
    }
    if (helper != null && text.length > 1500) {
        // Pages are fetched at the same time, but condensed one after the other: the speed test showed the Tiiny
        // answers one model's requests in turn anyway, so queueing them here keeps the status honest.
        setStatus(id, "Waiting to condense $host")
        // Waiting in short steps: ■ Stop doesn't wait for the other pages first.
        while (!helperTurn.tryAcquire(500, java.util.concurrent.TimeUnit.MILLISECONDS)) if (stopped(id)) throw MediaException("Stopped.")
        setStatus(id, "Condensing $host with ${helper.substringAfterLast('/')}")
        val started = System.currentTimeMillis()
        try {
            val summary = Tools.chatOnce(c, helper, PAGE_SYSTEM, "Question: ${question.take(1000)}\n\nPage ($url):\n$text", 450)
            ApiLog.add("Page summarised by the helper: ${text.length} → ${summary.length} characters in ${(System.currentTimeMillis() - started) / 1000} s", "Chat")
            // Which part of a long page this was stays with the condensed text, so the model can read on.
            val partNote = text.lines().lastOrNull()?.takeIf { it.startsWith("[… part") || it.startsWith("[part") }?.let { "\n$it" } ?: ""
            return "Page $url (condensed by a helper model to what answers the question):\n\n" + Safety.wrap(url, summary, "web page") + partNote
        } catch (e: Exception) {
            ApiLog.add("The helper couldn't summarise $host (${e.message}); the chat model gets the page itself", "Chat")
        } finally {
            helperTurn.release()
        }
    }
    return "Page $url:\n\n" + Safety.wrap(url, text, "web page")
}

/** The same address, written slightly differently (no #part, no trailing /, any case in the host). */
internal fun StudioViewModel.sameUrl(u: String): String {
    val noFrag = u.trim().substringBefore('#').trimEnd('/')
    val scheme = noFrag.substringBefore("://", "")
    if (scheme.isEmpty()) return noFrag
    val rest = noFrag.substringAfter("://")
    val host = rest.substringBefore('/')
    return scheme.lowercase() + "://" + host.lowercase() + rest.removePrefix(host)
}

/** open_page only reads addresses this chat's results listed, or that the user wrote in a message. */
internal fun StudioViewModel.pageAllowed(id: String, url: String): Boolean {
    val want = sameUrl(url)
    val msgs = _all.value[id] ?: return false
    if (msgs.any { m -> m.sources.any { sameUrl(it.url) == want } }) return true
    val linkInText = Regex("""https?://[^\s<>()\[\]"']+""")
    return msgs.filter { it.role == "user" }.any { m ->
        linkInText.findAll(m.text).any { sameUrl(it.value.trimEnd('.', ',', ';', ':', '!', '?')) == want }
    }
}

/**
 * Runs one tool call for the chat model; returns (result or null, text for the model).
 * A chat's tool is one job of the app, so ⏳ says what the Tiiny makes and for what ("Chat: create image: a cat…").
 */
internal fun StudioViewModel.runTool(
    id: String, c: DeviceClient, name: String, args: JSONObject, models: List<ModelInfo>, p: Progress,
    chatModel: String? = null, anyway: Boolean = false,
): Pair<ResultEntry?, String> {
    if (name == "find_models") return runToolNow(id, c, name, args, models, p, chatModel, anyway)
    val about = listOf("prompt", "instruction", "text", "tags", "description").firstNotNullOfOrNull { k -> args.optString(k).takeIf { it.isNotBlank() } }.orEmpty()
    val said = Progress({ m, pct -> Work.step(m); p.update(m, pct) }, p.cancelled)
    return Work.job("", workTitle("Chat: ${name.replace('_', ' ')}", about), "chat") { runToolNow(id, c, name, args, models, said, chatModel, anyway) }
}

internal fun StudioViewModel.runToolNow(
    id: String, c: DeviceClient, name: String, args: JSONObject, models: List<ModelInfo>, p: Progress,
    /** The model answering in this chat: it stays loaded while "Keep the chat model loaded" is on. */
    chatModel: String? = null,
    /** "Make it anyway": the chat model may make room. */
    anyway: Boolean = false,
): Pair<ResultEntry?, String> {
    if (name == "find_models") return null to modelCatalogue(args.optString("where", "both"), models)
    val (tool, fits) = when (name) {
        "create_image" -> "image" to { m: ModelInfo -> m.isImageGen }
        "edit_image" -> "edit" to { m: ModelInfo -> m.canEditImages }
        "speak" -> "speech" to { m: ModelInfo -> m.isSpeech }
        "make_loop" -> "loop" to { m: ModelInfo -> m.isLoopModel }
        "make_song" -> "song" to { m: ModelInfo -> m.isSongModel }
        else -> return null to "Unknown tool $name"
    }
    val usual = modelFor(tool, models, fits) ?: return null to "No model for ${name.replace('_', ' ')} is installed on the device."
    if (name == "edit_image" && lastImage(id) == null) {
        return null to "There's no image in the conversation to edit. Ask the user to attach one."
    }
    // Keep the chat model loaded (5.8.45): the chat model and a chosen voice that is loaded stay; the helper and the
    // decision model make room first, then the always-ready models, all loaded back afterwards.
    val keep = !anyway && chatModel != null && keepChatModel()
    val protect = if (!keep) null else setOfNotNull(chatModel, pick("speech")?.takeIf { v -> models.any { it.id == v && it.running } })
    val what = mapOf("image" to "image", "edit" to "edited image", "speech" to "audio", "loop" to "loop", "song" to "song").getValue(tool)
    /** Not made: said to the model (which tells the user) and kept for "Make it anyway" under the answer. */
    fun noRoom(why: String = "", second: Boolean = false): Pair<ResultEntry?, String> {
        val chat = chatModel.orEmpty().substringAfterLast('/')
        noRoomAsk.update { it + (id to NoRoomAsk(name, args.toString(), what, usual, chatModel.orEmpty(), why, second)) }
        // Tried and failed on the Tiiny (not merely "no model fits"): said with the Tiiny's own reason, and no more tries.
        if (why.isNotBlank()) return null to "Not made: the Tiiny failed to make it beside the chat model ($chat), which the user keeps loaded" +
            (if (second) ", also after the app unloaded the other models and tried once more" else "") + ". The Tiiny's reason: $why. " +
            "Tell the user exactly this, and that the button \"Make it anyway\" under your answer makes it with ${usual.substringAfterLast('/')} " +
            "(the chat model is unloaded for it and loaded back afterwards). Do NOT call this tool again in this answer, and don't guess at other causes."
        ApiLog.add("Chat: the $what wasn't made: no model for it fits beside $chat, which stays loaded (Chat options → Keep the chat model loaded). \"Make it anyway\" under the answer makes it with ${usual.substringAfterLast('/')}", "Chat")
        return null to "Not made: no model for this fits beside the chat model ($chat), which the user keeps loaded (Chat options → Keep the chat " +
            "model loaded). Tell the user exactly this, and that the button \"Make it anyway\" under your answer makes it with " +
            "${usual.substringAfterLast('/')} (the chat model is unloaded for it and loaded back afterwards), or that they can switch that option off. Don't try again yourself."
    }
    val model = when {
        protect == null -> usual
        // An image, an edit, a song: one that is loaded or fits beside the chat model. Speech and loops are small: the usual one.
        tool in setOf("image", "edit", "song") -> modelBeside(tool, models, fits, protect) ?: return noRoom()
        else -> usual
    }
    if (!deviceBusy.compareAndSet(false, true)) {
        return null to "The Tiiny is busy with another job right now (a tool in the app or another chat). " +
            "Tell the user to try again when it's done."
    }
    /** What this call makes, with the model chosen (may be asked twice: the second time with more room). */
    fun make(): ResultEntry? = when (name) {
        "create_image" -> {
            // As Create works it out for this model (5.8.47), not one fixed size for every model.
            val size = chatImageSize(models.firstOrNull { it.id == model }, args.optString("shape"))
            ApiLog.add("Chat: image size ${size.replace("x", " × ")} (${args.optString("shape").ifBlank { "square" }}, as Create works it out for ${model.substringAfterLast('/')})", "Chat")
            Tools.image(c, store, model, args.optString("prompt"), "", size, null, null, emptyList(), p)
        }
        "edit_image" -> Tools.image(c, store, model, args.optString("instruction"), "", "", null, null, listOf(lastImage(id) ?: throw MediaException("There's no image in this chat to edit yet.")), p)
        "speak" -> {
            val caps = Tools.voiceCaps(c, model)
            val savedSpeaker = prefs.getString("voice_speaker", null)
            val text = args.optString("text")
            when {
                caps != null && savedSpeaker != null && savedSpeaker in caps.speakers ->
                    Tools.speech(c, store, model, text, savedSpeaker, null, null, null, "", "", p)
                // The saved voice where the model takes it; refused (MOSS-TTS-Nano), the model's own instead (5.8.62).
                // A model with neither built-in voices nor cloning speaks in its own voice too (5.8.65), as it does in
                // Translate: Chat answered "no saved voice" for OmniVoice, which had just spoken there (18 Dec 14:10).
                else -> speakSaved(c, model, text, caps, null, "", p).first
            }
        }
        "make_loop" -> {
            val bpm = args.optInt("bpm", 120).let { if (it in 100..150) it else 120 }
            Tools.loop(c, store, model, "${args.optString("tags")}, 8 bars, $bpm BPM", 8 * 4 * 60.0 / bpm, 64, 6.0, kotlin.random.Random.nextLong(0, 1L shl 31), p)
        }
        else -> {
            val lyrics = args.optString("lyrics").trim()
            val cfg = JSONObject().put("caption", args.optString("caption"))
                .put("generation_type", if (lyrics.isEmpty()) "bgm" else "mixed")
                .put("seed", kotlin.random.Random.nextLong(0, 1L shl 31))
            if (lyrics.isNotEmpty()) cfg.put("lyrics", lyrics)
            Tools.song(c, store, model, cfg, 30, false, null, p).entry
        }
    }
    fun short(m: String) = m.substringAfterLast('/')
    /** The NPU as it stands, for the log: "97% (DaisyRose 56% + …)". Unknown: "?". */
    fun level(): String = runCatching { Tools.loadedNow(c) }.getOrNull()
        ?.let { l -> "${Math.round(l.values.sum())}% (${l.entries.joinToString(" + ") { "${short(it.key)} ${Math.round(it.value)}%" }})" } ?: "?"
    var keepHeld = false
    val result = try {
        // From here until this is made (or has failed for good, or you answered "Make more with it?"), the app loads
        // nothing by itself: what made room stays out (5.8.46).
        NpuGate.creating = true
        holdJob?.cancel()
        val hold = makeHold.value
        makeHold.value = null
        val unloaded = ArrayList(hold?.unloaded.orEmpty())
        // Kept for more, but this needs another model: the kept one goes; what it had pushed out stays out for now.
        if (hold != null && hold.model != model) {
            p.update("Unloading ${short(hold.model)}", null)
            runCatching { Tools.stop(c, hold.model) }
        }
        try {
            unloaded += Tools.makeRoom(c, model, p, protect).filter { it !in unloaded }
        } catch (e: Tools.NoRoomBeside) {
            if (unloaded.isNotEmpty()) Tools.loadBack(c, unloaded, "No room for ${short(model)}")
            return noRoom()
        } catch (e: Exception) {
            if (unloaded.isNotEmpty()) runCatching { Tools.loadBack(c, unloaded, "After ${short(model)}") }
            throw e
        }
        if (protect != null && model != usual) ApiLog.add("Chat: ${short(model)} makes the $what beside ${short(chatModel.orEmpty())} (Keep the chat model loaded); Create's choice is ${short(usual)}", "Chat")
        if (protect == null) {
            // Not beside a chat model ("Make it anyway", or the switch is off): as before, everything back at once.
            // Put back also after ■ Stop (5.8.83): by a client and a progress of their own, which a stop doesn't end.
            try { make() } finally { Tools.putBack(c.apart(), model, unloaded, Progress(p.update) { false }) }
        } else {
            var second = false
            // A second try only for what needs much of the NPU; a voice or a loop fails for other reasons.
            val roomy = tool in setOf("image", "edit", "song")
            val made = try {
                try {
                    make()
                } catch (e: Exception) {
                    // Failed beside the chat model: the Tiiny lets a model load into an NPU too full for it to work
                    // (flux-3-image-klein at 94% and 97%: "upload TCIM tensor failed"). Once more with the other
                    // models out as well: everything but the chat model, a chosen voice and this model.
                    if (p.cancelled() || !roomy) throw e
                    val now = Tools.loadedNow(c)
                    val more = now.keys.filter { it !in protect && it != model }
                    if (more.isEmpty()) throw e
                    ApiLog.add("Chat: the $what failed with the NPU at ${level()}: ${e.message}. Making more room (${more.joinToString(", ") { short(it) }} unloaded) and trying once more", "Chat", isProblem = true)
                    p.update("Making more room and trying once more", null)
                    for (m in more) runCatching { Tools.stop(c, m) }
                    unloaded += more.filter { it !in unloaded }
                    second = true
                    make()
                }
            } catch (e: Exception) {
                // For good (or stopped by you): the model goes and everything comes back at once.
                val at = level()
                // Not through a stopped job's progress (it would refuse to load anything): its own.
                runCatching { Tools.putBack(c, model, unloaded, Progress(p.update) { false }) }
                    .onFailure { ApiLog.add("Chat: couldn't put the models back after ${short(model)}: ${it.message}", "Chat", isProblem = true) }
                if (p.cancelled() || !roomy) throw e
                ApiLog.add("Chat: the $what wasn't made${if (second) ", also with more room" else ""} (NPU at $at): ${e.message}", "Chat", isProblem = true)
                return noRoom(e.message ?: e.javaClass.simpleName, second)
            }
            if (made != null) ApiLog.add("Chat: the $what was made by ${short(model)} with the NPU at ${level()}" + (if (second) " (the second try, with more room)" else ""), "Chat")
            // Something made room for it: asked before it all swaps back, so a second image doesn't load everything twice.
            if (unloaded.isNotEmpty() && made != null) {
                keepHeld = true
                holdAfter(id, model, what, unloaded)
            } else {
                Tools.putBack(c, model, unloaded, p)
            }
            made
        }
    } finally {
        if (!keepHeld) NpuGate.creating = false
        deviceBusy.set(false)
    }
    if (result == null) {
        return null to "No saved voice to speak with. Tell the user to clone a voice (or pick a built-in one) once in the Voice tool first."
    }
    store.add(result)
    if (result.kind == "image") result.mainFile?.let { f ->
        lastImages[id] = "data:image/png;base64," + android.util.Base64.encodeToString(store.file(f).readBytes(), android.util.Base64.NO_WRAP)
    }
    val made = mapOf("image" to "image", "speech" to "audio", "loop" to "loop", "song" to "song").getValue(result.kind)
    return result to "Done: the $made is shown to the user and saved in the app's results (made with ${model.substringAfterLast('/')})."
}

// ---------- speed and quality tests: in Tests (TestRunner.kt) ----------
