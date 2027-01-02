package app.tiinyremote

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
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

/** The media tools, the chat and the results library. */
class StudioViewModel(app: Application) : AndroidViewModel(app) {
    val store = ResultStore(app)
    internal val settingsStore = Store(app)
    internal val prefs = app.getSharedPreferences("tiiny_remote_studio", Context.MODE_PRIVATE)

    internal val _job = MutableStateFlow<JobUi?>(null)
    val job: StateFlow<JobUi?> = _job.asStateFlow()

    internal val _results = MutableStateFlow(store.all())
    val results: StateFlow<List<ResultEntry>> = _results.asStateFlow()
    /** The Gallery's folders (5.8.122), A to Z. */
    internal val _folders = MutableStateFlow(store.folders())
    val folders: StateFlow<List<String>> = _folders.asStateFlow()

    /** A result made elsewhere (by the NAS agent's night shift): kept and shown in the Gallery. */
    fun addResult(e: ResultEntry) {
        store.add(e)
        _results.value = store.all()
    }

    // ---------- chats: several, each saved on the phone, able to run side by side ----------

    internal val chatsDir = java.io.File(app.filesDir, "chats").apply { mkdirs() }
    // The chats' titles, models and projects in one small file, so History doesn't read every chat (with its images)
    // at start. An entry counts only while its chat file is unchanged (time and size); otherwise the chat is read.
    internal val indexFile = java.io.File(app.filesDir, "chats_index.json")
    internal val chatIndex = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
    /**
     * Chats with pictures are big files: they're written, renamed, deleted and listed on this one background thread,
     * in order, so the screen doesn't stutter and a late save can't bring back a chat deleted meanwhile.
     */
    internal val chatDisk = java.util.concurrent.Executors.newSingleThreadExecutor()
    internal val _all = MutableStateFlow<Map<String, List<ChatMsg>>>(emptyMap())
    internal val _chatList = MutableStateFlow<List<ChatInfo>>(emptyList())
    /** Titles you gave chats yourself (a save keeps them instead of using the first message). */
    internal val customTitles = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** One page condensed by the helper at a time (the Tiiny takes one model's requests in turn). */
    internal val helperTurn = java.util.concurrent.Semaphore(1, true)
    /** Titles the fast helper model wrote (yours win over them). */
    internal val autoTitles = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** A long chat's older part, condensed by the helper: (how many messages it covers, the summary). */
    internal val condensed = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, String>>()
    /** Saved chats, newest first. */
    val chatList: StateFlow<List<ChatInfo>> = _chatList.asStateFlow()

    // ---------- projects: a name, files, and chats; each question gets the matching pieces of the files ----------
    val projects = Projects(app.filesDir)
    internal val chatProject = java.util.concurrent.ConcurrentHashMap<String, String>()
    internal val _projectList = MutableStateFlow(projects.list())
    val projectList: StateFlow<List<Project>> = _projectList.asStateFlow()
    /** Bumped when a project's files change, so open screens read them again. */
    internal val _projectTick = MutableStateFlow(0)
    val projectTick: StateFlow<Int> = _projectTick.asStateFlow()
    internal val _currentProjectMap = MutableStateFlow<Map<String, String>>(emptyMap())
    /** The project of the open chat, or null. */
    val currentProject: StateFlow<Project?> by lazy {
        combine(_currentChat, _currentProjectMap, _projectList) { id, map, list -> map[id]?.let { pid -> list.find { it.id == pid } } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    /** What is being read for a project just now ("Reading 2 of 5…"), by project; shown in its window, whenever it is open. */
    internal val _projectReading = MutableStateFlow<Map<String, String>>(emptyMap())
    val projectReading: StateFlow<Map<String, String>> = _projectReading.asStateFlow()

    /** Files read for a project and not added yet, as some names are there already: its window asks which stay. By project. */
    class ProjectFilesAsked(val files: List<PickedFile>, val problems: List<String>, val has: List<String>)
    internal val _projectAsked = MutableStateFlow<Map<String, ProjectFilesAsked>>(emptyMap())
    val projectAsked: StateFlow<Map<String, ProjectFilesAsked>> = _projectAsked.asStateFlow()

    /** What adding files to a project ran into (a file that couldn't be read, one too many), by project. */
    internal val _projectNote = MutableStateFlow<Map<String, String>>(emptyMap())
    val projectNote: StateFlow<Map<String, String>> = _projectNote.asStateFlow()

    /** ↶ Undo for the last removed project file (5.8.21): (project, its entry, its text). */
    internal val _projectUndo = MutableStateFlow<Triple<String, ProjectDoc, String>?>(null)
    val projectUndo: StateFlow<Triple<String, ProjectDoc, String>?> = _projectUndo.asStateFlow()
    internal val _currentChat = MutableStateFlow(
        prefs.getString("chat_current", null)?.takeIf { java.io.File(chatsDir, "$it.json").exists() } ?: newChatId(),
    )
    val currentChat: StateFlow<String> = _currentChat.asStateFlow()
    val chat: StateFlow<List<ChatMsg>> = combine(_all, _currentChat) { all, id -> all[id] ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    internal val _busyChats = MutableStateFlow<Set<String>>(emptySet())
    /** Chats that are answering right now. */
    val busyChats: StateFlow<Set<String>> = _busyChats.asStateFlow()
    val chatBusy: StateFlow<Boolean> = combine(_busyChats, _currentChat) { b, id -> id in b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    internal val stops = java.util.concurrent.ConcurrentHashMap<String, AtomicBoolean>()
    /** "Make it anyway" under way, per chat (5.8.83): the client whose waiting request ■ Stop breaks off. */
    internal val makeClients = java.util.concurrent.ConcurrentHashMap<String, DeviceClient>()
    /** ■ Stop was pressed for this chat's answer under way (a tool waiting on you or on the helper gives up then). */
    internal fun stopped(id: String) = stops[id]?.get() == true
    /** The newest picture in each chat (attached or made), for edit_image. */
    internal val lastImages = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Encrypted chats (ChatCrypt): kept encrypted on the phone; opened after unlocking (App lock, or the phone's own
    // lock), until the app locks again. A chat the phone's key can't open any more is unreadable (only to delete).
    internal val encrypted: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply {
        addAll(prefs.getStringSet("chat.encrypted", emptySet())!!)
    }
    @Volatile internal var chatsOpen = false
    /** Encrypted chats that were answering when the app locked: they close when the answer is done. */
    internal val closeAfter: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    internal val _lockedChats = MutableStateFlow<Set<String>>(emptySet())
    /** Encrypted chats not opened yet: they ask for the unlock first. */
    val lockedChats: StateFlow<Set<String>> = _lockedChats.asStateFlow()
    internal val _unreadable = MutableStateFlow<Set<String>>(emptySet())
    /** Encrypted chats the phone's key can't open (lost with a reset, or a backup from another phone). */
    val unreadable: StateFlow<Set<String>> = _unreadable.asStateFlow()
    /** The NAS agent's events reach the app (agent 2.9.0+): the 2-minute look for finished jobs isn't needed. */
    @Volatile private var waiting = false
    internal val osChecked = AtomicBoolean(false)

    private val _note = MutableStateFlow<String?>(null)
    val note: StateFlow<String?> = _note.asStateFlow()

    internal val cancelled = AtomicBoolean(false)
    /**
     * Held while something may load or unload models on the Tiiny: a tool job, a chat's tool call, or a helper that
     * has to swap models. Only one at a time, so a chat can't unload the model a video is rendering with.
     * A flow since 5.9.4: the waiting line ([waitReason]) goes by it, so no job that holds it can be forgotten there.
     */
    internal val deviceBusy = MutableStateFlow(false)
    /** Per chat: what couldn't be made beside the chat model (Keep chat model), for "Make it anyway". */
    internal val noRoomAsk = MutableStateFlow<Map<String, NoRoomAsk>>(emptyMap())
    /** "Make more with it?": the creation model kept loaded after a creation in Chat, and what made room for it. */
    internal val makeHold = MutableStateFlow<MakeHold?>(null)
    internal var holdJob: kotlinx.coroutines.Job? = null
    @Volatile
    internal var remote = RemoteJob()

    init {
        // Results deleted just before the app closed (their Undo time unused) go for good now.
        Thread { runCatching { store.emptyTrash() }; runCatching { store.dropOldList() } }.start()
        resumePendingVideo()
    }

    fun client(): DeviceClient = settingsStore.load().let { DeviceClient(it.tiinyUrl, it.apiKey) }

    fun noteShown() {
        _note.value = null
    }

    internal fun note(msg: String) {
        _note.value = msg
    }

    /** Remembers the model picked per tool. */
    fun pick(tool: String): String? = prefs.getString("pick_$tool", null)
    fun setPick(tool: String, id: String) {
        prefs.edit().putString("pick_$tool", id).apply()
        _pickVersion.update { it + 1 }
    }

    private val _pickVersion = MutableStateFlow(0)
    /** Counts model choices made from outside a picker ("use this chat's model"), so pickers show them. */
    val pickVersion: StateFlow<Int> = _pickVersion.asStateFlow()

    /** The chat model each chat last used (kept in its file). */
    internal val lastModels = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal val _resumed = MutableStateFlow<String?>(null)
    /** A chat just opened from History: the chat screen says which model it last used. */
    val resumed: StateFlow<String?> = _resumed.asStateFlow()

    // ---------- recommendations, reviewed by the Tiiny's own AI ----------
    internal val _recBusy = MutableStateFlow<String?>(null)
    /** What the review is doing right now, or null. */
    val recBusy: StateFlow<String?> = _recBusy.asStateFlow()
    internal val _recResult = MutableStateFlow<String?>(null)
    /** How the last review ended (what changed, or why it failed). */
    val recResult: StateFlow<String?> = _recResult.asStateFlow()

    /** Set by Stop in the recommendations table: the review ends where it is, nothing changes. */
    @Volatile
    internal var recStop = false
    /** Small remembered settings (e.g. the video size), like Tiiny Studio keeps them. */
    fun setting(key: String, default: String): String = prefs.getString("set_$key", null) ?: default
    fun setSetting(key: String, value: String) {
        prefs.edit().putString("set_$key", value).apply()
    }

    /** Counts up when a video model's rule was learnt: the Video page then shows the lengths it takes. */
    val videoRulesSeen = MutableStateFlow(0)

    /** What [model] takes at [size]: learnt from its own refusal, else what is known of it; null: nothing known. */
    fun videoRule(model: String, size: String): VideoRule? =
        VideoRule.of(setting("video.rule|$model|$size", "")) ?: KNOWN_VIDEO_RULES["${model.substringAfterLast('/')}|$size"]

    /** The Tiiny said which frame counts the model takes: kept, and said with the way on. */
    private fun learnVideo(model: String, size: String, e: MediaException): MediaException {
        val (rule, forSize) = VideoRule.said(e.message.orEmpty()) ?: return e
        setSetting("video.rule|$model|${forSize ?: size}", rule.text())
        videoRulesSeen.value++
        ApiLog.add("Video: ${model.substringAfterLast('/')} takes ${rule.min} to ${rule.max} frames in steps of ${rule.step} at ${forSize ?: size}; the Video page now offers those lengths", "Create")
        return MediaException("${e.message}. Length on the Video page now shows what this model takes at this size: choose one and start again.")
    }

    /**
     * [frames]: the frame count, for a model that counts its length in frames; the ways of naming it are then tried
     * one after the other until the Tiiny doesn't refuse (a refusal comes within seconds), and the one that works is
     * kept for the model.
     */
    fun video(model: String, prompt: String, size: String, seconds: String, steps: Int?, seed: Long?, image: String?, frames: Int? = null) {
        val title = "Video: " + prompt.ifBlank { "from an image" }.take(60)
        val details = "$size · ${frames?.let { "$it frames" } ?: "$seconds s"} · ${steps?.let { "$it steps" } ?: "default steps"}" + (seed?.let { " · seed $it" } ?: "")
        run("video", prompt) { c, store, p, rj ->
            val kept = setting("video.way|$model", "")
            val ways = if (frames == null) listOf("") else if (kept in VIDEO_WAYS) listOf(kept) else VIDEO_WAYS
            var last: MediaException? = null
            for ((i, way) in ways.withIndex()) {
                p.update(if (i == 0) "Sending the clip to the Tiiny" else "Refused that way; asking another way (${i + 1} of ${ways.size})", null)
                val started = System.currentTimeMillis()
                try {
                    val vid = Tools.videoStart(c, model, prompt, size, seconds, steps, seed, image, frames, way)
                    // Cancelled while it was being sent: the Tiiny already has it, so it's taken back there too.
                    if (cancelled.get()) {
                        runCatching { c.request("DELETE", "/v1/videos/${c.quote(vid)}", null, 30) }
                        throw MediaException("Cancelled.")
                    }
                    prefs.edit().putString(
                        "pending_video",
                        JSONObject().put("id", vid).put("model", model).put("title", title).put("details", details).put("started", started).toString(),
                    ).apply()
                    val made = keepPendingOnLoss { Tools.videoFinish(c, store, model, vid, title, rj, p, details, started) }
                    if (frames != null && kept != way) {
                        setSetting("video.way|$model", way)
                        ApiLog.add("Video: ${model.substringAfterLast('/')} takes its frame count as \"$way\"; kept for this model", "Create")
                    }
                    return@run made
                } catch (e: MediaException) {
                    // Refused for its length: with another way left, that one; else said with what was learnt.
                    if (cancelled.get() || VideoRule.said(e.message.orEmpty()) == null) throw e
                    ApiLog.add("Video: asked${if (way.isBlank()) "" else " as \"$way\""}, the Tiiny refused: ${e.message}", "Create", isProblem = true)
                    last = e
                }
            }
            if (frames != null && kept.isNotBlank()) setSetting("video.way|$model", "")
            throw if (frames == null) learnVideo(model, size, last!!)
            else MediaException("${last?.message}. The app asked every way it knows (${ways.joinToString(", ")}) and the Tiiny refused each; the log has its answers.")
        }
    }

    /**
     * The clip's note is kept when the Tiiny was only out of reach (away from home): it renders on and is picked up
     * at the next start, within its hour. Done, failed, cancelled or gone: the note goes.
     */
    private inline fun <T> keepPendingOnLoss(block: () -> T): T {
        var keep = false
        try {
            return block()
        } catch (e: MediaException) {
            keep = e.message?.startsWith("Lost the Tiiny") == true
            throw e
        } finally {
            if (!keep) prefs.edit().remove("pending_video").apply()
        }
    }

    /** A clip still rendering when the app was closed is picked up again (the Tiiny keeps it for an hour). */
    private fun resumePendingVideo() {
        val saved = prefs.getString("pending_video", null) ?: return
        val o = try {
            JSONObject(saved)
        } catch (e: Exception) {
            null
        } ?: return
        val vid = o.optString("id")
        // Older than the hour the Tiiny keeps a clip: nothing to pick up.
        if (vid.isBlank() || System.currentTimeMillis() - o.optLong("started", 0) > 3_600_000L) { prefs.edit().remove("pending_video").apply(); return }
        run("video") { c, store, p, rj ->
            p.update("Picking up the video that was still rendering", null)
            keepPendingOnLoss { Tools.videoFinish(c, store, o.optString("model"), vid, o.optString("title"), rj, p, o.optString("details"), o.optLong("started", 0)) }
        }
    }

    // ---------- results ----------

    /** Something just deleted that can still come back: the Undo bar shows [msg] for a few seconds. */
    class Undo(val msg: String, val undo: () -> Unit)
    internal val _undo = MutableStateFlow<Undo?>(null)
    val undo: StateFlow<Undo?> = _undo.asStateFlow()
    fun undoShown() { _undo.value = null }

    fun delete(e: ResultEntry) = deleteMany(listOf(e))

    fun saveToPhone(e: ResultEntry) {
        if (e.files.isEmpty()) {
            note("This result is text: use Share or Copy.")
            return
        }
        viewModelScope.launch {
            val where = withContext(Dispatchers.IO) { e.files.mapNotNull { store.saveToPhone(it) }.firstOrNull() }
            note(if (where != null) "Saved to $where" else "Saving needs Android 10 or newer: use Share instead.")
        }
    }

    /** The Gallery's marked results saved to the phone (5.8.50): their files; a result that is only text has none. */
    fun saveManyToPhone(list: List<ResultEntry>) {
        val names = list.flatMap { it.files }
        if (names.isEmpty()) {
            note("These results are text: use Share or Copy.")
            return
        }
        viewModelScope.launch {
            val where = withContext(Dispatchers.IO) { names.mapNotNull { store.saveToPhone(it) } }
            note(if (where.isNotEmpty()) "Saved ${where.size} of ${names.size} to ${where.distinct().joinToString(" and ")}" else "Saving needs Android 10 or newer: use Share instead.")
        }
    }

    fun share(e: ResultEntry) = store.share(e)

    fun shareMany(list: List<ResultEntry>) = store.shareMany(list)

    // ---------- the copies of chats the Tiiny keeps (TiinyOS's vault, per day, from every app) ----------

    init {
        followNas()
        // Read on the chats' own thread: a chat with images is several MB, too much for the screen's thread.
        _currentChat.value.let { id -> chatDisk.execute { loadMessages(id) } }
        chatDisk.execute { _chatList.value = loadChatList() }
        // The app locked (App lock): encrypted chats close until it's unlocked and they're opened again.
        viewModelScope.launch { AppLock.locked.collect { if (it) closeChats() } }
    }

    override fun onCleared() {
        // The screen is gone (swiped away): its work stopped with it, so the notice doesn't say it goes on.
        Background.set(getApplication(), "studio", null)
        chatDisk.shutdown() // what's queued is still written
        super.onCleared()
    }

    /** What's typed in each chat but not sent yet, kept across screens and restarts. */
    internal val drafts: MutableMap<String, String> = prefs.getString("chat.drafts", null)?.let { j ->
        runCatching { JSONObject(j).let { o -> o.keys().asSequence().associateWith { o.optString(it) }.toMutableMap() } }.getOrNull()
    } ?: mutableMapOf()
    internal var draftSave: kotlinx.coroutines.Job? = null

    /** A question given back unsent (■ Stop while d3 rated it): chat, text for the box, and what to attach again. */
    internal val _returned = MutableStateFlow<Triple<String, String, String?>?>(null)
    val returned: StateFlow<Triple<String, String, String?>?> = _returned.asStateFlow()

    /** Chat|file pairs already warned about, so the warning comes once, not with every answer. */
    internal val warned = java.util.Collections.synchronizedSet(HashSet<String>())

    internal val _saving = MutableStateFlow(prefs.getString("chat.save", "1") != "0")
    /** Chats are saved on the phone; off = incognito: nothing new is written, chats already saved stay. */
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /** History search's plain text of each chat, read once per change (ChatStore.searchChats). */
    internal val searchText = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    /** A chat's delete waiting for its answer: what it made is in the Gallery (ChatDelete.kt, 5.8.84). */
    internal val _chatDelete = MutableStateFlow<ChatDeleteAsk?>(null)
    val chatDelete: StateFlow<ChatDeleteAsk?> = _chatDelete.asStateFlow()

    /** Where long attachments' whole texts are kept, sealed (5.8.21). */
    internal val attachDir = java.io.File(app.filesDir, "attachments").apply { mkdirs() }

    /**
     * Long attachments' whole texts while incognito (5.8.31): in memory only. They were written to the phone (sealed,
     * but kept) whatever the incognito switch said, and never cleared, as an incognito chat has no file to clear with.
     * Written out when saving is switched on again ("this one too").
     */
    internal val memAttach = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** A long file's safety flags, per kept text: screened once (megabytes take a moment). */
    internal val screened = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    /** Chats in which a message needed the web ([RouteCheck]): web search stays on there. In memory: until the app is closed. */
    internal val webChats: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Where each part of a long file starts (its first line), as readPart cuts it; per file, once. */
    internal val partCache = java.util.concurrent.ConcurrentHashMap<String, List<Int>>()

    /** ↻ Again with more room (5.8.21): the cut-off answer and its question go; the question comes back to be sent again with twice the room. */
    internal val roomBoost = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** When each chat's answer under way started: the thinking timer counts from it (5.8.22). */
    internal val answerStarted = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** ✎ Edit and ask again (5.8.22): what the edit took out of each chat, for ↶ Undo until the next message goes. */
    internal val _editUndo = MutableStateFlow<Map<String, List<ChatMsg>>>(emptyMap())
    val editUndo: StateFlow<Map<String, List<ChatMsg>>> = _editUndo.asStateFlow()

    /** ⏩ Answer now (5.8.21): the thinking stops and the model answers from what it has thought so far. */
    internal val answerNows = java.util.concurrent.ConcurrentHashMap<String, AtomicBoolean>()

    // ---------- saved voices (cloned from a clip, kept in the app) ----------

    internal val voicesDir = java.io.File(app.filesDir, "voices").apply { mkdirs() }

    internal val _voices = MutableStateFlow(loadVoices())
    val voices: StateFlow<List<SavedVoice>> = _voices.asStateFlow()

    internal val _suggestions = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    /** Follow-up suggestions per chat, after its last answer (gone once something is sent). */
    val suggestions: StateFlow<Map<String, List<String>>> = _suggestions.asStateFlow()

    internal val _helper = MutableStateFlow<String?>(null) // what a helper is doing, while it runs
    /** ■ Stop for the helper job under way (5.8.83), and the client whose requests it breaks off. */
    internal val helperStop = AtomicBoolean(false)
    @Volatile internal var helperClient: DeviceClient? = null
    /** For the next helper only: the model its caller chose, and the page "Go to job" leads to. */
    internal var helperWish: Pair<String, String> = "" to ""
    /** Models that stay loaded while the next helper's model is let in; taken by that one run (5.8.64). */
    internal var helperStay: Set<String> = emptySet()
    /** Translate's speaking: set by its Stop (5.8.61). */
    internal val translateSpeakStop = java.util.concurrent.atomic.AtomicBoolean(false)
    /** The answer being read aloud ([ReadAloud.key]); null: none. */
    internal val _reading = MutableStateFlow<String?>(null)
    val reading: StateFlow<String?> = _reading.asStateFlow()
    /** The answer whose spoken file plays now (it wasn't heard as it was spoken); read while [Player.playing] is that file. */
    internal var readPlaying: String? = null
    /** A video's first frame being extended to the clip's shape (5.8.125: kept here, so leaving the Video page doesn't lose it). */
    internal val _frameFit = MutableStateFlow(FrameFit())
    val frameFit: StateFlow<FrameFit> = _frameFit.asStateFlow()
    /** The answer read aloud as it is written (5.8.124, [ReadLive]): its reading, the chat it is in, and the line under it. */
    @Volatile internal var liveRead: LiveRead? = null
    internal val _liveReading = MutableStateFlow<String?>(null)
    val liveReading: StateFlow<String?> = _liveReading.asStateFlow()
    internal val _liveReadSaid = MutableStateFlow("")
    val liveReadSaid: StateFlow<String> = _liveReadSaid.asStateFlow()
    /** What to say under an answer that was read aloud, or couldn't be ([ReadAloud.key] → the line). */
    val readNotes = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val helper: StateFlow<String?> = _helper.asStateFlow()

    internal val _openTool = MutableStateFlow<String?>(null)
    val openTool: StateFlow<String?> = _openTool.asStateFlow()
    internal val _editSource = MutableStateFlow<String?>(null) // a file in the results store
    val editSource: StateFlow<String?> = _editSource.asStateFlow()

    /** A result handed to the chat: a picture as the next message's image, a text as its attached file, or a question to finish. */
    class ToChat(
        val image: PickedImage?, val file: PickedFile?, val draft: String? = null, val moreImages: List<PickedImage> = emptyList(),
        /** Shared from another app: its text joins what's typed, and "Can make things" stays as you set it. */
        val shared: Boolean = false,
        /** Where it came from (a result's title, a shared file's name): names a new chat (5.8.21). */
        val source: String? = null,
    )

    /** A new, empty chat gets its name from where its first content came (5.8.21), not from the helper's guess. */
    fun nameFromSource(source: String) {
        val id = _currentChat.value
        if (_all.value[id].orEmpty().isNotEmpty() || customTitles[id] != null || autoTitles[id] != null) return
        customTitles[id] = source.trim().take(48)
    }

    internal val _toChat = MutableStateFlow<ToChat?>(null)
    val toChat: StateFlow<ToChat?> = _toChat.asStateFlow()

    /** The speed and quality tests (the Tests page), sharing this model's guard on the Tiiny's models. */
    val tests = Tests(
        app, viewModelScope, prefs, { client() }, deviceBusy, { note(it) }, { clearChatSpeeds() },
        importJob = { j -> NightShift.import(app, this, j) },
        onQueued = { refreshQueue() },
    )

    private val _nasQueue = MutableStateFlow<List<NasAgent.NasJob>>(emptyList())

    init {
        // What the NAS runs now, for a phone test that should wait for it and for Models' Unload (the main view model
        // doesn't see the queue).
        tests.nasRunning = { nasRunningNow()?.title }
        NasNow.ask = { nasRunningNow()?.title }
        NasNow.pauses = {
            nasRunningNow()?.kind in setOf("decision", "memory", "quality", "reuse", "speed", "temperature", "translate") &&
                NasAgent.featuresKnown(NightShift.connectors(getApplication()))?.contains("pause") == true
        }
    }
    /** When the NAS's queue was last read with success: a queue not read for a while says nothing about now. */
    @Volatile private var nasQueueAt = 0L

    /**
     * The job the NAS is running now, as far as the app knows: from the queue as last read, if that was within the last
     * 5 minutes. Away from the NAS the last list stays on screen, and a job long finished must not hold up a message.
     */
    fun nasRunningNow(): NasAgent.NasJob? =
        if (System.currentTimeMillis() - nasQueueAt > 5 * 60_000L) null else _nasQueue.value.firstOrNull { it.status == "running" }

    /** The jobs waiting or running on the NAS agent (night shift and tests), as last seen. */
    val nasQueue: StateFlow<List<NasAgent.NasJob>> = _nasQueue.asStateFlow()

    /**
     * The queue's lines read again (a running job's step), cheaply: only the job list. When a job has left it
     * (finished), the full [syncNas] brings it in.
     */
    fun refreshQueue() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!NightShift.ready(getApplication())) return@launch
            val all = try { NasAgent.jobs(NightShift.connectors(getApplication()), log = false) } catch (e: Exception) { return@launch }
            val shown = all.filter { it.active || (it.status == "failed" && it.kind in NightShift.MADE) }
            if (shown.map { it.id }.toSet() != _nasQueue.value.map { it.id }.toSet()) syncNas() else {
                nasQueueAt = System.currentTimeMillis(); _nasQueue.value = shown; tests.nasQueueChanged()
                // The agent's own log, every ten minutes at most (5.8.31): it came only when a job changed, so a problem
                // the agent wrote down (temperatures out of reach, the address changed over) showed hours late.
                if (System.currentTimeMillis() - nasLogPulledAt > 10 * 60_000L) { nasLogPulledAt = System.currentTimeMillis(); pullNasLog() }
            }
        }
    }

    @Volatile private var nasLogPulledAt = 0L

    /**
     * While the app is on screen: the NAS agent tells it when a result or a job changes (agent 2.9.0, "wait"), so the
     * queue and Automate's results update at once instead of at the next round. Older agents: nothing changes.
     */
    private fun followNas() = viewModelScope.launch(Dispatchers.IO) {
        var since = 0L
        var boot = ""
        var primed = false // the first answer only sets the starting point
        var fails = 0
        val app = getApplication<Application>()
        // Not reached (away from home, say): 15 s, then slower up to 2 minutes (5 on battery saver). Refused (token,
        // certificate): 30 s, then slower up to 5 minutes, so the log isn't filled.
        suspend fun later(e: Throwable?) {
            fails++
            val refused = e != null && generateSequence<Throwable>(e) { it.cause }.any { (it.message ?: "").let { m -> "refused the token" in m || "certificate" in m } }
            val busy = e != null && "HTTP 429" in (e.message ?: "")
            val cap = if (Pace.saver(app)) 300_000L else 120_000L
            kotlinx.coroutines.delay(
                when {
                    refused -> minOf(300_000L, 30_000L * fails)
                    busy -> 60_000L
                    else -> minOf(cap, 15_000L * fails)
                },
            )
        }
        while (true) {
            if (!Background.visible || !NightShift.ready(app)) { kotlinx.coroutines.delay(5_000); continue }
            val c = NightShift.connectors(app)
            val f = try { NasAgent.features(c) } catch (e: Exception) { later(e); continue }
            if (f == null) { later(null); continue } // not reached now
            if ("wait" !in f) { waiting = false; kotlinx.coroutines.delay(60_000); continue } // an older agent: asked again after an update
            try {
                val asked = System.currentTimeMillis()
                val (seq, kinds, b) = NasAgent.waitEvents(c, since, boot)
                if (primed && kinds.isNotEmpty()) {
                    kotlinx.coroutines.delay(1_000) // queued → running → done: once for a burst
                    if ("jobs" in kinds || "reset" in kinds) syncNas()
                    if ("runs" in kinds || "reset" in kinds) NasEvents.runs.value = System.currentTimeMillis()
                }
                // The agent started again: what it has now is read at once.
                if (primed && boot.isNotEmpty() && b != boot) syncNas()
                since = seq
                boot = b
                primed = true
                fails = 0
                waiting = true
                // An answer at once with nothing new (a proxy cutting the wait short, say): not again at once.
                if (kinds.isEmpty() && System.currentTimeMillis() - asked < 2_000) kotlinx.coroutines.delay(3_000)
            } catch (e: Exception) {
                waiting = false
                later(e)
            }
        }
    }

    private val syncing = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var syncAgain = false

    /**
     * Brings in what the NAS agent finished (the night's work, tests that ran on while the app was away).
     * One reading of the NAS at a time (5.8.29): asked for while one is under way, one more follows it, however often
     * it was asked. Before, each ask queued its own; behind a NAS slow to answer ten piled up, and each brought the
     * agent's log in again.
     */
    fun syncNas() {
        if (!syncing.compareAndSet(false, true)) { syncAgain = true; return }
        viewModelScope.launch(Dispatchers.IO) {
            var answered = false
            try {
                do {
                    syncAgain = false
                    answered = false
                    // A NAS that didn't answer leaves the queue and the "added to tonight's queue" lines as they were (5.8.28).
                    val active = NightShift.sync(getApplication(), this@StudioViewModel, skip = setOfNotNull(tests.followedJob)).second ?: break
                    nasQueueAt = System.currentTimeMillis()
                    _nasQueue.value = active
                    tests.queueSeen(active)
                    tests.nasQueueChanged()
                    pullNasLog()
                    answered = true
                } while (syncAgain)
            } finally {
                syncing.set(false)
            }
            // Asked for in the moment between the last look and the end: not lost (unless the NAS didn't answer just now).
            if (answered && syncAgain) syncNas()
        }
    }

    /**
     * The NAS agent's own log since the last time, into this app's log (one entry per batch, times as the NAS had
     * them): what happened at night, and why something failed. The first time, the last 12 hours.
     */
    private fun pullNasLog() {
        val app = getApplication<Application>()
        val c = NightShift.connectors(app)
        if (!c.nasReady) return
        val prefs = app.getSharedPreferences("studio", android.content.Context.MODE_PRIVATE)
        // In milliseconds as a Long: a Float of epoch seconds is only exact to about 2 minutes, so the same lines came
        // again and again ("The NAS agent's log (3 lines)" three times in a row).
        val since = prefs.getLong("nas_log_since_ms", 0L).takeIf { it > 0 }?.let { it / 1000.0 }
            ?: (System.currentTimeMillis() / 1000.0 - 12 * 3600)
        val page = try { NasAgent.log(c, since) } catch (e: Exception) { return }
        val (lines, now) = page.lines to page.now
        // An older agent: said once per version, as a problem (it lacks what this app expects of it).
        if (NasAgent.outdated(page.version) && prefs.getString("nas_outdated_told", "") != page.version) {
            prefs.edit().putString("nas_outdated_told", page.version).apply()
            ApiLog.add(NasAgent.updateLine(page.version), "Automate", isProblem = true)
        }
        if (lines.isEmpty()) {
            if (now > since) prefs.edit().putLong("nas_log_since_ms", (now * 1000).toLong()).apply()
            return
        }
        val fmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
        val text = lines.joinToString("\n") { (t, m) ->
            java.time.Instant.ofEpochMilli((t * 1000).toLong()).atZone(java.time.ZoneId.systemDefault()).format(fmt) + "  " + m
        }
        ApiLog.add("The NAS agent's log (${count(lines.size, "line")}):\n$text", "Automate")
        prefs.edit().putLong("nas_log_since_ms", Math.ceil(lines.last().first * 1000).toLong()).apply()
    }

    init {
        // While the phone uses the Tiiny (a chat answer, something in Create, a helper's job, a test on the phone), the NAS agent is
        // told every 15 s to hold its jobs (for 90 s, so a closed app frees it soon); when it's done, at once.
        // Not for a test running on the NAS itself: that would hold its own job.
        viewModelScope.launch(Dispatchers.IO) {
            var held = false
            while (true) {
                kotlinx.coroutines.delay(15_000) // first, so everything this view model holds is set up
                // Also while a helper works (5.8.58: a reading, a translation, a prompt being written). One with its models
                // already loaded set none of the others, and on 17 Dec the NAS began a test 19 s into a reading and
                // unloaded the reading model under it.
                val busy = (deviceBusy.value && tests.followedJob == null) || _job.value?.running == true || _busyChats.value.isNotEmpty() || _helper.value != null
                if (busy || held) {
                    val c = NightShift.connectors(getApplication())
                    if (c.nasReady) {
                        if (busy) NasAgent.hold(c, 90, "the phone is using the Tiiny") else NasAgent.release(c)
                    }
                    held = busy
                }
            }
        }
        // Now and then while the app is open (and when it opens): the NAS agent's finished jobs come in.
        viewModelScope.launch {
            while (true) {
                // Every two minutes whatever the live link says (5.8.28: after an agent restart the link said nothing
                // for half an hour and the 🌙 count stood still); with the link up, only the cheap list.
                if (Background.visible) { if (waiting) refreshQueue() else syncNas() }
                kotlinx.coroutines.delay(120_000)
            }
        }
    }

    /**
     * One chat answer as measured: its writing speed (from the Tiiny's own count, or the pieces streamed; NaN when
     * the answer was too short to say), and the wait before it: until the first piece (thinking included) and until
     * the answer itself, in seconds (0: not measured, before 4.8.0). chars: the size of what was sent.
     */
    data class ChatSpeed(
        val at: Long, val model: String, val rate: Double, val alone: Boolean,
        val wait: Double = 0.0, val answerWait: Double = 0.0, val chars: Int = 0,
        /** The prompt's tokens and how many the Tiiny reused (0: not reported). */
        val prompt: Int = 0, val cached: Int = 0,
    )

    internal val _chatSpeeds = MutableStateFlow(loadChatSpeeds())

    /** The thinking effort each chat last used with a model that always thinks: kept in long chats (see the chat's send). */
    internal val keptEffort = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Writing speeds measured in normal chats, newest first (the last 300): Speed statistics fill up without tests. */
    val chatSpeeds: StateFlow<List<ChatSpeed>> = _chatSpeeds.asStateFlow()

    private fun loadChatSpeeds(): List<ChatSpeed> = try {
        val a = JSONArray(prefs.getString("chat_speeds", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> ChatSpeed(o.optLong("at"), o.optString("model"), o.optDouble("rate"), o.optBoolean("alone"), o.optDouble("wait", 0.0), o.optDouble("answer", 0.0), o.optInt("chars", 0), o.optInt("prompt", 0), o.optInt("cached", 0)) } }
    } catch (e: Exception) {
        emptyList()
    }

    // ---------- working in the background ----------

    /** Tells Background what's going on here, so it can keep the app working while it's in the background. */
    init {
        viewModelScope.launch {
            combine(_job, _busyChats, tests.speed, _helper) { job, chats, speed, helper ->
                when {
                    job?.running == true -> "${toolTitle(job.tool)} on the Tiiny"
                    speed?.startsWith("Testing") == true -> "Speed test"
                    chats.isNotEmpty() -> "Answering in the chat"
                    helper != null -> helper
                    else -> null
                }
            }.distinctUntilChanged().collect { Background.set(getApplication(), "studio", it) }
        }
    }
}
