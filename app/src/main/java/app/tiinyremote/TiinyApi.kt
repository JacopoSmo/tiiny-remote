package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale


/** Qwen-Image's prompt enhancers ("…-PE-T2I", "…-PE-I2I"): chat models made to rewrite image prompts, never tested. */
internal fun isPromptEnhancerName(name: String) = name.contains("-PE-", ignoreCase = true)

/** [busy]: the Tiiny took the connection but didn't answer in time (a test or a long answer keeps it busy). */
class TiinyException(val kind: Kind, message: String, val busy: Boolean = false) : Exception(message) {
    enum class Kind { LOCKED, UNAUTHORIZED, UNREACHABLE, NOT_FOUND, HTTP }
}

internal val moeName = Regex("(?i)-A(\\d+(?:\\.\\d+)?)B(?![a-z])")

/** The embedding model TiinyOS's own search depends on (see ModelInfo.protected). */
const val PROTECTED_EMBEDDING = "Qwen/Qwen3-Embedding-0.6B"

data class ModelInfo(
    val id: String,
    val name: String,
    val type: String,
    val npuUsage: Double?,
    val loadTimeSec: Int?,
    /** "running", "loading" or "stopped", worked out the same way Tiiny Studio does. */
    val status: String,
    val busy: Boolean,
    /** e.g. "Text,Image" */
    val input: String = "",
    /** e.g. ["Image Editing", "Tool Use", "Voice Clone"] */
    val supported: List<String> = emptyList(),
    val desc: String = "",
    /** From the model's "thinking" object: does it reason at all, and can that be switched off? */
    val thinkingSupported: Boolean = false,
    val thinkingToggleable: Boolean = false,
    /** The name the Tiiny gives it; `name` may be your shorter one for this app. */
    val fullName: String = "",
    /** The store has a newer version of this model. */
    val needUpdate: Boolean = false,
    val versionLabel: String = "",
    val sizeBytes: Long = 0,
    /** While loading: how far (%), when the Tiiny says (5.8.21); null otherwise. */
    val loadProgress: Int? = null,
    /**
     * The model's context window in tokens, where the Tiiny's list of installed models gives one (5.8.31; the Store's
     * list does, as "context_window"). null: not said, and nothing is cut to it.
     */
    val contextWindow: Int? = null,
) {
    /** Can reason before answering ("Thinking"). */
    val thinks get() = isChat && (thinkingSupported || "Reasoning" in supported)
    /** Always reasons; only the effort changes (like gpt-oss). */
    val alwaysThinks get() = thinks && !thinkingToggleable
    /** Marked for tool use: can call the chat's tools ("Can make things"). */
    val makesThings get() = isChat && "Tool Use" in supported

    /** Short labels for what a chat model can do. */
    val abilities: List<String>
        get() = if (!isChat) emptyList() else listOfNotNull(
            when {
                alwaysThinks -> "Always thinks"
                thinks -> "Thinks"
                else -> null
            },
            if (makesThings) "Makes things" else null,
            if (seesImages) "Sees images" else null,
            if (codes) "Coding" else null,
            // The best three of Tests → Translate test; every chat model until a model has a result there (5.8.96).
            if (TranslateTop.has(id)) "Translates" else null,
        )

    /**
     * A mixture of experts: holds many parameters but uses only a few for each word ("A3B" = about 3 billion active),
     * so it writes much faster than a dense model of the same size. Known from the name only (…-A3B, gpt-oss): a
     * description can mention MoE while comparing, as Qwen3.8-27B's does, and it's dense.
     */
    val isMoE: Boolean
        get() = moeName.containsMatchIn(id) || id.contains("gpt-oss", true)

    /** "3B" for a …-35B-A3B model, when the name says how many parameters are active per word. */
    val activeParams: String?
        get() = moeName.find(id)?.groupValues?.get(1)?.let { "${it}B" } ?: if (id.contains("gpt-oss", true)) "~4B" else null

    /** A model to chat with: text or image+text in, text out. Prompt enhancers (Qwen-Image-…-PE) only rewrite image prompts. */
    val isChat get() = (type == "Text Generation" || type == "Image-Text-to-Text") && !isPromptEnhancer && !isSvg
    /** A model that redraws images as SVG (baidu/Unlimited-SVG, 5.8.95): filed with the chat models by the Tiiny, but no chat model. */
    val isSvg get() = type == "Image-Text-to-Text" && (isSvgName(id) || isSvgName(name))
    /** Qwen-Image's prompt enhancers (…-PE-T2I / -PE-I2I): chat models made to rewrite image prompts, not for tests. */
    val isPromptEnhancer get() = isPromptEnhancerName(id) || isPromptEnhancerName(name) || supported.any { "Prompt Enhance" in it }
    val seesImages get() = (type == "Image-Text-to-Text" || input.contains("Image")) && !isSvg
    val isImageGen get() = type == "Text-to-Image" || type == "Image-to-Image"
    /** Same test as Tiiny Studio: "Image Editing" listed, or images accepted as input. */
    val canEditImages get() = isImageGen && ("Image Editing" in supported || IMAGE_WORD.containsMatchIn(input))
    /** PP-DocLayoutV3 is "Image-to-Text" too, but finds page layouts and reads no text (Tiiny Studio). */
    val isOcr get() = type == "Image-to-Text" && !id.contains("DocLayout", true)
    val isSpeech get() = type == "Text-to-Speech"
    val isAsr get() = type == "ASR"
    /** The type as shown (5.8.24): what it does, with the Tiiny's own term in brackets. */
    val typeShown get() = modelType(type, id)
    /** Projects' search: finds the pieces of files by meaning (embedding) and sorts them (reranking). */
    val isEmbedder get() = type.equals("Text Embedding", true)
    val isMusic get() = type == "Music Generation"
    val isSongModel get() = isMusic && SONG_WORDS.containsMatchIn(id + desc.take(300))
    val isLoopModel get() = isMusic && !isSongModel
    val isVideo get() = type == "Text-to-Video"
    val is3d get() = type == "Image-to-3D"
    val isEmbedding get() = isEmbedder
    /**
     * The name test results are kept under: the Tiiny's own name, not one you gave it in this app, so renaming a model
     * keeps its results (unique per model like its id, and the same as the results made before).
     */
    val testKey get() = fullName.ifBlank { name }
    val isReranker get() = type == "Text Reranking"
    /**
     * TiinyOS needs this embedding model for its own file and chat search: its desktop app doesn't let it be deleted,
     * and neither does this app (found in Tiiny Manager).
     */
    val protected get() = id.equals(PROTECTED_EMBEDDING, ignoreCase = true)
    /** A d3 decision model (vllm-sr): picks one of given options, through /v1/systemone; Auto thinking uses it. */
    val isDecider get() = Decider.chosen.let { c -> if (c.isNotBlank()) id == c else id.startsWith("vllm-sr/d3") }
    val isClassifier get() = type == "Text Classification"
    val running get() = status == "running"
    /** Loaded or loading: on the NPU, or about to be. */
    val onNpu get() = running || status == "loading"
}

data class Catalog(val models: List<ModelInfo>)

/** A model in TiinyOS's Model Store (GET /api/v1/models/online_models). */
data class StoreModel(
    val id: String,
    val name: String,
    val type: String,
    val params: String,
    val npuUsage: Double?,
    val sizeBytes: Long,
    val desc: String,
    val input: String,
    val output: String,
    val supported: List<String>,
    val thinks: Boolean,
    val versionLabel: String,
    val contextWindow: Int?,
) {
    // As ModelInfo has them, from what the Store lists: the Models page's filters work on both lists.
    val isPromptEnhancer get() = isPromptEnhancerName(id) || isPromptEnhancerName(name) || supported.any { "Prompt Enhance" in it }
    val isChat get() = (type == "Text Generation" || type == "Image-Text-to-Text") && !isPromptEnhancer && !isSvg
    val isSvg get() = type == "Image-Text-to-Text" && (isSvgName(id) || isSvgName(name))
    val makesThings get() = isChat && "Tool Use" in supported
    val isMoE get() = moeName.containsMatchIn(id) || id.contains("gpt-oss", true)
    val seesImages get() = isChat && (type == "Image-Text-to-Text" || input.contains("Image"))
    val thinksToo get() = isChat && (thinks || "Reasoning" in supported)
}

/** States of an installed model, never a download (whatever list they appear in). */
private val INSTALLED_STATES = setOf("downloaded", "running", "loading", "unloading", "starting", "stopping", "stopped", "ready", "loaded", "idle", "busy")

/** Words in a download's state: downloading, paused, queued, pending, waiting. */
private val DOWNLOAD_STATE = Regex("download|pause|queue|pend|wait")

/** A model the Tiiny is downloading (or has paused): status as the Tiiny says it, progress in %. */
data class Download(val id: String, val name: String, val status: String, val progress: Double?) {
    /** A paused download reads "download_stop" on TiinyOS service 0.1.39 (Tiiny Studio's DEVICE-API). */
    val paused get() = status.contains("pause", true) || status.equals("download_stop", true)

    /** Stopped by a problem, e.g. the Tiiny's own Wi-Fi without internet: "Retry" starts it again. */
    val failed get() = status.equals("error", true)
}

/** What a load leaves free at least: filled to exactly 100%, the Tiiny's load hangs. */
const val NPU_MARGIN = 1.0

/**
 * What a model really takes of the NPU where that is more than it registers (5.8.49). Tiiny support measured
 * flux-3-image-klein on 16 Dec 2026: registered at 22%, about 35% (17 GB) from its first image on; the Tiiny checks
 * fit by the registered share, so a total near 97 to 100% overfills the NPU (images fail with "upload TCIM tensor
 * failed", other loads are accepted and then dropped). Their advice: count it as about 36%.
 */
object RealShare {
    private val KNOWN = mapOf("flux-3-image-klein" to 36.0)

    /**
     * The shares the Model Store lists now, by model id (5.8.86). Tiiny support, 21 Dec: an installed model keeps the
     * share recorded when it was installed (Qwen3-Embedding-0.6B 1%, the Store 2%; flux-3-image-klein 22%, the
     * Store 36%) until it is installed again. The larger of the two is reckoned with.
     */
    private val store = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** The Store's list, read (MainViewModel.loadStore). */
    fun fromStore(list: List<StoreModel>) {
        list.forEach { m -> m.npuUsage?.takeIf { it > 0 }?.let { store[m.id] = it } }
    }

    internal fun forgetStore() = store.clear()

    internal fun storeSays(id: String): Double? = store[id] ?: store.entries.firstOrNull { it.key.substringAfterLast('/') == id.substringAfterLast('/') }?.value

    /** The share to reckon with: the known real one, or the Store's newer one, if larger than [said]. */
    fun of(id: String, said: Double?): Double? {
        // What this Tiiny was seen to take (5.8.88, MemLearn): counted like the two others, where it is more.
        val more = listOfNotNull(KNOWN[id.substringAfterLast('/')], storeSays(id), MemLearn.share(id, said)).maxOrNull() ?: return said
        return maxOf(more, said ?: 0.0)
    }

    /** What the loaded ones of [models] take of the NPU together: one sum for the status bar, its panel, the Models page and the widget (5.9.5: four before). */
    fun taken(models: List<ModelInfo>): Double = models.filter { it.running }.sumOf { of(it.id, it.npuUsage) ?: 0.0 }

    /**
     * "the Store now lists 36%" for an installed model registered at less (5.8.86); null when they agree or the
     * Store isn't read. Reinstalling picks the new share up.
     */
    fun storeNote(id: String, said: Double?): String? {
        val s = storeSays(id) ?: return null
        return if (said != null && s > said + 0.5) "the Store now lists ${Math.round(s)}%" else null
    }

    /** How much more than it registers ([said]) the model takes; 0 for every model not known to take more. */
    fun extra(id: String, said: Double?): Double = ((of(id, said) ?: 0.0) - (said ?: 0.0)).coerceAtLeast(0.0)

    /** "really about 36%" for a model known to take more than the [said] it registers; null for every other (5.8.55). */
    fun note(id: String, said: Double?): String? = when {
        storeNote(id, said) != null && KNOWN[id.substringAfterLast('/')]?.let { it <= (storeSays(id) ?: 0.0) } != false -> storeNote(id, said)
        extra(id, said) > 0 -> "really about ${Math.round(of(id, said) ?: 0.0)}%"
        else -> null
    }

    /** The extra of all of [loaded] (id → registered share) together. */
    fun extra(loaded: Map<String, Double>): Double = loaded.entries.sumOf { extra(it.key, it.value) }
}

/** The decision model chosen in Tests → Decision test (set from the settings); blank: a d3 model, by its name. */
object Decider {
    @Volatile var chosen: String = ""
}

/** Answer of /api/v1/models/{id}/unload_candidate: does the model fit, and what to unload if not. */
data class Plan(
    val unloadRequired: Boolean,
    val npuRequired: Double?,
    val npuAvailable: Double?,
    val candidateId: String?,
    val candidateName: String?,
    val candidateNpu: Double?,
    /** npuAvailable already has NPU_MARGIN taken off (the Tiiny said it fits, but only to the last percent). */
    val marginTaken: Boolean = false,
    /** What the Tiiny says the model is right now ("downloaded", "loading", "running"), from the same answer. */
    val targetStatus: String? = null,
    /** What the Tiiny says its candidate to unload is right now (5.8.86: it offered one still loading). */
    val candidateStatus: String? = null,
)

/**
 * [this] plan reckoned with what the models really take beyond what they register ([more], see [RealShare]; 5.8.55:
 * loading by hand went by the registered shares alone, and let Qwen-Image load beside flux-3-image-klein into an NPU
 * about 111% full). Always with NPU_MARGIN to spare, as [TiinyApi.plan].
 */
fun Plan.withReal(more: Double): Plan {
    val need = npuRequired
    val had = npuAvailable
    if (more <= 0 || need == null || had == null) return this
    val free = had - more
    val short = if (marginTaken) free < need else free - need < NPU_MARGIN
    if (!short) return copy(npuAvailable = free)
    return copy(unloadRequired = true, npuAvailable = if (marginTaken) free else free - NPU_MARGIN, marginTaken = true)
}

/**
 * Room is being made for a load (5.8.55): nothing loads by itself meanwhile. Between the unloading and the load the
 * NPU looks free, and Always ready put d3-lite back into the room just made for another model (17 Dec: the model
 * asked for then didn't load, and had to be loaded a second time).
 */
object RoomHold {
    @Volatile private var until = 0L

    /** Hold for [ms] from now (the load shows as "loading" well within that; it then holds by itself). */
    fun hold(ms: Long = 45_000L) { until = System.currentTimeMillis() + ms }

    fun on(now: Long = System.currentTimeMillis()) = making || now < until

    /**
     * A piece of work with several loads in a row is under way (a new Quality set: its writer, then its checker):
     * nothing loads by itself until it is over. On 24 Dec 2026 the helper loaded itself between the two, twice, and
     * the checker's start broke off both times (16:35 and 22:33); the tasks went unchecked.
     */
    @Volatile var making = false

    /** The load is through: the room is no longer held. */
    fun release() { until = 0L }

    /**
     * ↻ Make room is rearranging models (5.8.58): no other page loads one meanwhile. On 17 Dec Translate's Automatic
     * started its model in the very second the swap loaded DaisyRose back, and the Tiiny dropped DaisyRose again.
     */
    @Volatile var swapping = false
    private val own = ThreadLocal<Boolean>()

    /** Runs the swap's own loads: they pass [awaitSwap]. */
    fun <T> asSwap(block: () -> T): T {
        own.set(true)
        try { return block() } finally { own.set(false) }
    }

    /** Called before a load: waits (at most 15 minutes) while a swap is under way, unless this is the swap itself. */
    fun awaitSwap() {
        if (!swapping || own.get() == true) return
        val until = System.currentTimeMillis() + 15 * 60_000L
        while (swapping && System.currentTimeMillis() < until) Thread.sleep(500)
    }
}

/**
 * One line of the unified log: when, which kind (see ApiLog.TYPES), the text, and whether it reports a problem. [id] is
 * unique: two identical lines can arrive in the same millisecond (parallel web searches).
 */
data class LogEntry(val ms: Long, val type: String, val text: String, val error: Boolean, val time: String, val id: Long = 0)

/** The app's one log: device API calls, models, unlocking, VPN, chat, web search and the creation tools. */
object ApiLog {
    /** The kinds of entries, in the order the Activity page shows its filter buttons (alphabetical). */
    val TYPES = listOf("Automate", "Chat", "Code", "Create", "Device", "Models", "Search", "Test", "Unlock", "VPN")

    /** A kind as it is shown (5.8.139): the tests' kind reads "Tests", like their page; kept entries and filters keep "Test". */
    fun shown(type: String): String = if (type == "Test") "Tests" else type

    private val _entries = kotlinx.coroutines.flow.MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: kotlinx.coroutines.flow.StateFlow<List<LogEntry>> = _entries

    /** Email addresses; not SSH algorithm names (sntrup761x25519-sha512@openssh.com), which only look like one. */
    private val email = Regex("[A-Za-z0-9._%+-]+@(?!(?:openssh\\.com|libssh\\.org)(?![A-Za-z0-9.-]))[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    /**
     * Fields whose values never reach the log: login keys, tokens, passwords, the account's name, and what identifies
     * the device (serial number, device ID, its name, the phone's name, MAC address). The closing quote is optional: callers cut long answers before logging them, and a value cut
     * in the middle must still be hidden.
     */
    private val secretFields = Regex(
        "(?i)(\"(?:auth_key|authKey|attestation|token|access_token|refresh_token|id_token|password|api_key|apiKey|secret|sn|serial|serial_number|user_name|username|device_id|deviceId|device_name|pc_name|uuid|mac|key|private_key|ntfy_token|[a-z_]*(?:token|secret|password|passwd)[a-z_]*)\"\\s*:\\s*\")(?:\\\\.|[^\"\\\\])*\"?",
    )
    /**
     * The same names with a value that isn't text (a number, an object): the value goes, up to the next , or }.
     * Every { and } outside […] is escaped: Android's regex engine (ICU) refuses a bare one, where the JVM's accepts it.
     */
    private val secretValues = Regex(
        "(?i)(\"(?:auth_key|authKey|attestation|token|password|api_key|apiKey|secret|sn|serial|serial_number|device_id|deviceId|private_key)\"\\s*:\\s*)(?!\")(\\{[^}]*\\}|[^,}\\s]+)",
    )
    /** Basic logins in a header, and private keys (PEM). */
    private val basic = Regex("(?i)(Basic\\s+)[A-Za-z0-9+/=]{6,}")
    private val pem = Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z ]*PRIVATE KEY-----|$)")
    private val tailscaleAddress = Regex("(?<![\\d.])100\\.(?:6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.\\d{1,3}\\.\\d{1,3}(?![\\d.])|(?i)fd7a:115c:a1e0:[0-9a-f:]*")
    private val bearer = Regex("(?i)(Bearer[\\s,]+)[A-Za-z0-9._~+/=-]{1,}")
    /** The HTTP library quotes a bad header whole, line breaks included ("…in header value: Bearer …"): all of it goes. */
    private val headerValue = Regex("(in header value:\\s*)[\\s\\S]*")
    /** The same in plain text, as a command line prints it ("token: …", "password=…"), and any JWT-shaped token. */
    private val plainSecret = Regex("(?i)\\b([a-z_]*(?:auth[-_ ]?key|token|password|passwd|api[-_ ]?key|secret))(\\s*[:=]\\s*)(?:\"[^\"]*\"|[^\\s\",}]+)")
    private val jwt = Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]*")
    /** GitHub tokens (Code → GitHub), by their own prefixes; and other services' keys by theirs (Tavily, sk-…, 5.8.21). */
    private val githubToken = Regex("\\b(?:gh[pousr]_|github_pat_)[A-Za-z0-9_]{10,}|\\b(?:tvly|sk)-[A-Za-z0-9_-]{16,}")
    /** A key in an address's query (?auth=…, &access_token=…; ntfy takes ?auth=). */
    private val queryKey = Regex("(?i)([?&](?:auth|key|apikey|access_token|sig|signature)=)[^&\\s\"]+")
    /** A login written into an address (http://user:password@host). */
    private val urlLogin = Regex("(?i)(https?://)[^/\\s:@]+:[^/\\s@]+@")
    /** File paths from a computer (C:\\Users\\…, /C$/Users/…, /home/…, /Users/…): they name people and folders. */
    private val localPath = Regex("(?i)(?:[A-Z]:|/[A-Z]\\$)?[\\\\/](?:Users|home)[\\\\/][^\"\\s,}]*")
    private val clock = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    private val problem = Regex("-> HTTP [45]\\d\\d|Exception|failed|didn't|refused|not reachable|not reached|can't be reached|error|\\bfault", RegexOption.IGNORE_CASE) // \\b: "default" isn't a fault (5.8.26)

    private val phoneAddress = Regex("from /[0-9A-Fa-f.:%a-z]+ \\(port \\d+\\)")

    /** Email addresses, login keys and device attestations never reach the log, so a shared log stays private. */
    fun redact(text: String): String {
        var t = email.replace(text, "***@***")
        t = pem.replace(t, "[private key]")
        t = secretFields.replace(t, "$1***\"")
        t = secretValues.replace(t, "$1***")
        t = basic.replace(t, "$1***")
        t = headerValue.replace(t, "$1***")
        t = bearer.replace(t, "$1***")
        t = plainSecret.replace(t, "$1$2***")
        t = jwt.replace(t, "***")
        t = githubToken.replace(t, "***")
        t = queryKey.replace(t, "$1***")
        t = urlLogin.replace(t, "$1***@")
        // "failed to connect to … from /<this phone's address> (port …)": on mobile data that can be a public address.
        t = phoneAddress.replace(t, "from this phone")
        // An address in Tailscale's range (5.8.138): a failed request over Tailscale named the Tiiny's address there.
        t = tailscaleAddress.replace(t, "[an address in Tailscale's range]")
        return localPath.replace(t, "[local file path]")
    }

    /** Which kind an entry is, from what it says (when the caller doesn't name it). */
    private fun classify(line: String): String = when {
        line.contains("chat/completions") -> "Chat"
        line.startsWith("web search") || line.startsWith("news via") -> "Search"
        line.contains("auth.api.tiiny") || line.startsWith("Logged in") || line.contains("unlock", true) -> "Unlock"
        line.contains("/api/v1/models") || line.contains("/v1/models ") || line.startsWith("Loading ") || line.startsWith("Unloading ") ||
            line.startsWith("Model list") || line.startsWith("unload_candidate") -> "Models"
        CREATE_CALL.containsMatchIn(line) || line.contains(" failed: ") -> "Create"
        else -> "Device"
    }

    private val nextId = java.util.concurrent.atomic.AtomicLong()

    /** Entries kept (in memory, newest first; the newest LogKeep.KEEP also across a restart, unless turned off). 1,200 until 5.8.97. */
    const val MAX = 3000

    /**
     * How many the Logs page shows and Share sends at once (5.8.98): the newest of what the filters and the search
     * leave, so a search still reaches all [MAX]. A full day of tests ran past the 1,000 kept until then.
     */
    const val SHOWN = 1500

    /**
     * One rule for everything that repeats (5.8.21): a line under [key] is written only when it differs from the last
     * one written under that key (the same failure every few minutes is said once, and again when it changes).
     */
    private val lastSaid = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun once(key: String, line: String, type: String? = null, isProblem: Boolean? = null) {
        if (lastSaid.put(key, line) == line) return
        add(line, type, isProblem)
    }

    /** What [once] said under [key] is over (the problem cleared): the next time it's said again. */
    fun cleared(key: String) { lastSaid.remove(key) }

    /** [isProblem] decides the ⚠ when the caller knows better than the wording (e.g. "0 errors" isn't one). */
    fun add(line: String, type: String? = null, isProblem: Boolean? = null) {
        val text = redact(line)
        val e = LogEntry(System.currentTimeMillis(), type ?: classify(text), text, isProblem ?: problem.containsMatchIn(text), clock.format(java.time.LocalTime.now()), nextId.incrementAndGet())
        synchronized(this) { _entries.value = (listOf(e) + _entries.value).take(MAX) }
        LogKeep.changed()
    }

    /** At the start: the entries kept from before (LogKeep), behind any already logged. */
    fun restore(kept: List<LogEntry>) {
        synchronized(this) { _entries.value = (_entries.value + kept.map { it.copy(id = nextId.incrementAndGet()) }).take(MAX) }
    }

    fun clear() {
        synchronized(this) { _entries.value = emptyList() }
        LogKeep.clearNow()
    }

    /** Newest first, as text: "08:55:07  [VPN] …". */
    fun all(): List<String> = _entries.value.map { "${it.time}  [${it.type}] ${it.text}" }
}

/**
 * The Tiiny's own HTTP API on port 80, called the same way Tiiny Studio calls it
 * (Bearer key; 502 on every route means the device is locked after a restart).
 */
class TiinyApi(private val url: String, private val key: String) {
    private val base = normalize(url)

    companion object {
        /** The answer of GET …/update read into an [UpdateCheck] (also when it comes wrapped in "data"). */
        internal fun updateCheckOf(answer: JSONObject): UpdateCheck {
            val o = answer.optJSONObject("data") ?: answer
            fun s(k: String) = if (o.isNull(k)) "" else o.optString(k)
            fun n(k: String) = if (o.has(k) && !o.isNull(k)) o.optLong(k).takeIf { it > 0 } else null
            return UpdateCheck(o.optBoolean("need_update", false), s("local_version"), s("cloud_version"),
                if (o.has("disk_ok") && !o.isNull("disk_ok")) o.optBoolean("disk_ok") else null, n("required_bytes"), n("available_bytes"))
        }

        /** The model list as last read, per Tiiny (and key): its time and the answer (5.8.21). */
        private val shared = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Catalog>>()

        /** A model was loaded or unloaded: the next list is asked anew. */
        fun invalidate() = shared.clear()

        /** The full model list is written to the log once per app start, to help debugging. */
        @Volatile
        private var catalogLogged = false
        /** The Store list last written to the log: written again only when it changes. */
        @Volatile private var storeLogged = 0

        /**
         * The last failure of the checks made every few seconds. The same failure again isn't logged: while the Tiiny
         * is offline or locked for hours it would push everything else out of the log.
         */
        @Volatile
        private var lastRoutineProblem: String? = null
        private val routineSaid = java.util.concurrent.ConcurrentHashMap<String, Long>()

        fun normalize(url: String): String {
            var u = url.trim().trimEnd('/')
            if (u.endsWith("/v1")) u = u.removeSuffix("/v1").trimEnd('/')
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
            return u
        }

        /** Same encoding as Tiiny Studio: everything but letters, digits and _.-~ becomes %XX (per UTF-8 byte). */
        fun quote(id: String): String {
            val sb = StringBuilder()
            for (b in id.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                val ch = c.toChar()
                if (c < 128 && (ch.isLetterOrDigit() || ch in "_.-~")) sb.append(ch)
                else sb.append('%').append(String.format(Locale.ROOT, "%02X", c))
            }
            return sb.toString()
        }
    }

    /** `routine` marks the status checks made every few seconds: those are logged only when they fail. */
    private fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
        timeoutSec: Int = 15,
        routine: Boolean = false,
    ): Pair<Int, String> {
        val conn = try {
            URL(base + path).also { u ->
                if (!Net.plainOk(u)) throw TiinyException(
                    TiinyException.Kind.UNREACHABLE,
                    "The Tiiny's address: plain http only goes to private addresses (your home network, the VPN), and ${u.host} isn't one: use https://, or the VPN and the home address.",
                )
                HomeGuard.refusal(u)?.let { throw TiinyException(TiinyException.Kind.UNREACHABLE, it) }
            }.let { Direct.open(it) } as HttpURLConnection
        } catch (e: TiinyException) {
            throw e
        } catch (e: MediaException) {
            throw TiinyException(TiinyException.Kind.UNREACHABLE, e.message ?: "Couldn't find the Tiiny")
        } catch (e: Exception) {
            throw TiinyException(TiinyException.Kind.UNREACHABLE, "Invalid Tiiny address: $base")
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = timeoutSec * 1000
            conn.setRequestProperty("Authorization", "Bearer $key")
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            } else if (method == "POST") {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(0)
                conn.outputStream.close()
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (routine && code in 200..299) {
                lastRoutineProblem = null
            } else if (!routine || lastRoutineProblem != "$method $path $code") {
                if (routine) lastRoutineProblem = "$method $path $code"
                val sent = if (body != null) "\n  sent: $body" else ""
                ApiLog.add("$method $base$path$sent\n  -> HTTP $code: ${text.take(1500)}")
            }
            return code to text
        } catch (e: Exception) {
            // Network errors (and anything unexpected) become one readable error instead of a crash.
            val problem = "$method $path ${e.javaClass.simpleName}"
            // A routine check (the model list, every few seconds) that times out while the Tiiny is busy: said at most
            // every 10 minutes per check, not each time between two answers that came.
            val now = System.currentTimeMillis()
            if (!routine || (lastRoutineProblem != problem && now - (routineSaid[problem] ?: 0L) > 600_000L)) {
                if (routine) { lastRoutineProblem = problem; routineSaid[problem] = now }
                ApiLog.add("$method $base$path\n  -> ${e.javaClass.simpleName}: ${e.message}" +
                    if (routine && (e is java.net.SocketTimeoutException || e is java.net.ConnectException)) "\n  (a routine check: the Tiiny was busy, restarting or slow to answer, or the phone had just left the home network)" else "")
            }
            // Connected, but no answer in time: busy, not gone (a connection that fails says "failed to connect").
            val busy = e is java.net.SocketTimeoutException && e.message?.contains("connect", ignoreCase = true) != true
            throw TiinyException(
                TiinyException.Kind.UNREACHABLE,
                if (busy) "The Tiiny is busy and didn't answer in time; it's still connected."
                else "Can't reach the Tiiny at $base (${e.message ?: e.javaClass.simpleName}). " +
                    "Check the address, and that you're on your home Wi-Fi or your VPN (WireGuard or Tailscale).",
                busy,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun json(res: Pair<Int, String>): JSONObject {
        val (code, text) = res
        when {
            code == 502 -> throw TiinyException(
                TiinyException.Kind.LOCKED,
                "The Tiiny is locked after a restart.",
            )
            code == 401 || code == 403 -> throw TiinyException(
                TiinyException.Kind.UNAUTHORIZED,
                "The Tiiny rejected the API key. Copy it again from TiinyOS → Settings → API Key.",
            )
            code == 404 -> throw TiinyException(
                TiinyException.Kind.NOT_FOUND,
                errorText(text),
            )
            code !in 200..299 -> throw TiinyException(
                TiinyException.Kind.HTTP,
                "HTTP $code: ${errorText(text)}",
            )
        }
        val t = text.trim()
        if (t.isEmpty()) return JSONObject()
        return try {
            if (t.startsWith("[")) JSONObject().put("data", JSONArray(t)) else JSONObject(t)
        } catch (e: Exception) {
            throw TiinyException(TiinyException.Kind.HTTP, "Unexpected answer (not JSON): ${t.take(120)}")
        }
    }

    private fun errorText(text: String): String {
        val t = text.trim()
        return try {
            val o = JSONObject(t)
            o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: o.optString("detail").takeIf { it.isNotBlank() }
                ?: o.optString("message").takeIf { it.isNotBlank() }
                ?: t.take(200)
        } catch (e: Exception) {
            t.take(200)
        }
    }

    /**
     * Installed models with live status: running, loading (pending) or stopped.
     * One answer shared (5.8.21): asked twice within 2 seconds (the Models page, the chat, a helper check), the
     * Tiiny is asked once. A load or unload is a few seconds at least, so nothing that waits for one misses it.
     */
    fun catalog(): Catalog {
        val k = base + "|" + key.hashCode()
        shared[k]?.let { (at, c) -> if (System.currentTimeMillis() - at < 2_000) return c }
        return catalogNow().also { shared[k] = System.currentTimeMillis() to it; ModelFresh.seen(it.models) }
    }

    private fun catalogNow(): Catalog {
        val inst = json(call("GET", "/api/v1/models/?including_downloading=false", routine = true))
        val run = json(call("GET", "/api/v1/models/running", routine = true))
        if (!catalogLogged) {
            catalogLogged = true
            // One short line per model (id, type, state, NPU share): the store texts would fill the shared log.
            val arr = inst.optJSONArray("data") ?: JSONArray()
            val lines = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { m -> "${m.optString("id")} · ${m.optString("type")} · ${m.optString("status")} · ${m.optInt("npu_usage")}% NPU" }
            }
            // Logged again only when the models themselves change (5.8.25: a model's state or NPU share changing
            // wrote all the lines again at nearly every start).
            val which = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { m -> m.optString("id") + "|" + m.optString("type") } }.sorted()
            if (LogKeep.changed("models", which.hashCode(), "Model list as the Tiiny")) ApiLog.add("Model list as the Tiiny reports it (${lines.size}):\n" + lines.joinToString("\n"))
        }

        val instances = run.optJSONObject("instances") ?: JSONObject()
        val running = instances.optJSONArray("running") ?: JSONArray()
        val runningById = HashMap<String, JSONObject>()
        for (i in 0 until running.length()) {
            val r = running.optJSONObject(i) ?: continue
            r.optString("model_id").takeIf { it.isNotEmpty() }?.let { runningById[it] = r }
        }
        val pending = HashSet<String>()
        instances.optJSONArray("pending")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.opt(i)
                if (p is JSONObject) p.optString("model_id").takeIf { it.isNotEmpty() }?.let { pending.add(it) }
                else if (p is String) pending.add(p)
            }
        }
        run.optJSONArray("pending")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { pending.add(it) }
        }

        val data = inst.optJSONArray("data") ?: JSONArray()
        val models = ArrayList<ModelInfo>()
        for (i in 0 until data.length()) {
            val m = data.optJSONObject(i) ?: continue
            val id = m.optString("id")
            if (id.isEmpty()) continue
            val r = runningById[id]
            // In the running list but not done yet (its instance still starting, progress under 100): loading (5.8.21).
            val prog = r?.optDouble("progress")?.takeIf { !it.isNaN() }
            val starting = r != null && (r.optString("status").let { it.isNotBlank() && it != "null" && !it.equals("running", true) } || (prog != null && prog < 100))
            val status = when {
                r != null && !starting -> "running"
                r != null || id in pending -> "loading"
                else -> "stopped"
            }
            // Short, without the maker: since TiinyOS 1.1.0 some display names are the full id ("empero-ai/Qwythos-…").
            val display = (m.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: id).substringAfterLast('/')
            models.add(
                ModelInfo(
                    id = id,
                    name = display,
                    type = m.optString("type").takeIf { it != "null" } ?: "",
                    npuUsage = m.optDouble("npu_usage").takeIf { !it.isNaN() },
                    loadTimeSec = m.optDouble("load_time").takeIf { !it.isNaN() }?.toInt(),
                    status = status,
                    loadProgress = prog?.toInt()?.takeIf { status == "loading" },
                    busy = r != null && r.optInt("active_request_count", 0) > 0,
                    input = m.optString("input").takeIf { it != "null" } ?: "",
                    supported = m.optJSONArray("supported")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                    desc = m.optString("desc").takeIf { it != "null" } ?: "",
                    thinkingSupported = m.optJSONObject("thinking")?.optBoolean("supported", false) ?: false,
                    thinkingToggleable = m.optJSONObject("thinking")?.optBoolean("toggleable", false) ?: false,
                    fullName = display,
                    needUpdate = m.optBoolean("need_update", false),
                    versionLabel = m.optString("version_label").takeIf { it != "null" } ?: "",
                    sizeBytes = m.optLong("total_size", m.optLong("size", 0)),
                    contextWindow = m.optInt("context_window", 0).takeIf { it > 0 },
                )
            )
        }
        return Catalog(models)
    }

    /** Calls /api/v1/models/{id}{suffix}, with the id encoded like Tiiny Studio does (Qwen/X becomes Qwen%2FX). */
    private fun modelCall(method: String, id: String, suffix: String, body: JSONObject? = null, timeoutSec: Int): JSONObject =
        json(call(method, "/api/v1/models/${quote(id)}$suffix", body, timeoutSec))

    fun plan(id: String): Plan {
        val p = try {
            modelCall("GET", id, "/unload_candidate", timeoutSec = 30)
        } catch (e: TiinyException) {
            // The room check is only a courtesy: if it fails for another reason than an unknown model, just try the load.
            if (e.kind == TiinyException.Kind.HTTP) {
                ApiLog.add("unload_candidate failed (${e.message}); loading without the room check")
                return Plan(false, null, null, null, null, null)
            }
            throw e
        }
        return parsePlan(p)
    }

    // ---------- the Model Store and downloads (the Tiiny downloads over its own Wi-Fi) ----------

    /** Answers 2xx or throws the usual readable error. */
    private fun ok(res: Pair<Int, String>): String {
        if (res.first !in 200..299) json(res)
        return res.second
    }

    fun store(): List<StoreModel> {
        val t = ok(call("GET", "/api/v1/models/online_models", timeoutSec = 30, routine = true)).trim()
        val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("model_id").ifBlank { m.optString("id") }
            if (id.isBlank()) return@mapNotNull null
            val tags = m.optJSONArray("tags")
            val tagSize = (0 until (tags?.length() ?: 0)).maxOfOrNull { tags!!.optJSONObject(it)?.optLong("size", 0) ?: 0 } ?: 0
            fun str(k: String) = m.optString(k).takeIf { it != "null" } ?: ""
            StoreModel(
                id = id,
                name = str("display_name").ifBlank { str("name") }.ifBlank { id.substringAfterLast('/') },
                type = str("type"),
                params = str("params"),
                npuUsage = m.optDouble("npu_usage").takeIf { !it.isNaN() },
                sizeBytes = maxOf(tagSize, m.optLong("total_size", 0), m.optLong("size", 0)),
                desc = str("desc"),
                input = str("input"),
                output = str("output"),
                supported = m.optJSONArray("supported")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                thinks = m.optJSONObject("thinking")?.optBoolean("supported", false) ?: false,
                versionLabel = str("version_label"),
                contextWindow = m.optInt("context_window", 0).takeIf { it > 0 },
            )
        }.also { list ->
            // The Store as the Tiiny offers it, one line per model (no descriptions: they'd fill the shared log);
            // logged when it's loaded, again only when it has changed.
            val lines = list.map { m ->
                listOfNotNull(
                    m.id, m.type.ifBlank { null }, m.params.ifBlank { null },
                    m.npuUsage?.let { "${Math.round(it)}% NPU" },
                    if (m.sizeBytes > 0) gbOf(m.sizeBytes) else null,
                    m.contextWindow?.let { "${it / 1024}k context" },
                    if (m.thinks) "thinks" else null,
                    m.supported.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    m.versionLabel.ifBlank { null },
                ).joinToString(" · ")
            }
            val key = lines.hashCode()
            if (key != storeLogged) {
                storeLogged = key
                if (LogKeep.changed("store", key, "Store as the Tiiny")) ApiLog.add("Store as the Tiiny offers it (${lines.size}):\n" + lines.joinToString("\n"), "Models")
            }
        }
    }

    /** Models being downloaded or paused, from the full list (including_downloading=true). */
    fun downloads(): List<Download> {
        val o = json(call("GET", "/api/v1/models/?including_downloading=true", timeoutSec = 15, routine = true))
        val data = o.optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).mapNotNull { i ->
            val m = data.optJSONObject(i) ?: return@mapNotNull null
            val st = m.optString("status").trim()
            val state = st.lowercase()
            // Only real downloads. An installed model has its own states here too ("running" while loaded): taking
            // those for downloads put loaded models in the list, and "Cancel" deleted them from the Tiiny.
            if (state.isBlank() || state == "null" || state in INSTALLED_STATES) return@mapNotNull null
            val progress = m.optDouble("progress").takeIf { !it.isNaN() }
            if (!DOWNLOAD_STATE.containsMatchIn(state) && (progress == null || progress >= 100)) return@mapNotNull null
            val id = m.optString("id").ifBlank { m.optString("model_id") }
            if (id.isBlank() || id == "null") return@mapNotNull null
            Download(
                id,
                m.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: id.substringAfterLast('/'),
                st,
                progress,
            )
        }
    }

    /** Starts (or resumes) downloading a model; for an installed one with an update, fetches the new version. */
    fun download(id: String) {
        ok(call("POST", "/api/v1/models/${quote(id)}/download", JSONObject(), 60)) // the device expects an empty JSON body
    }

    /** What the Tiiny says about updating a model before anything starts: versions, and its own check of the room. */
    class UpdateCheck(val needUpdate: Boolean, val local: String, val cloud: String, val diskOk: Boolean?, val required: Long?, val available: Long?)

    /**
     * GET …/update (Tiiny's developer pages, Models & Inference → Check for updates; read 20 Dec 2026): whether a newer
     * version is out and whether there is enough disk space. It reads the store list the Tiiny has and changes nothing.
     * Offline, or the model gone from the store: need_update false, the rest null.
     */
    fun updateCheck(id: String): UpdateCheck {
        return updateCheckOf(json(call("GET", "/api/v1/models/${quote(id)}/update", timeoutSec = 15)))
    }

    /** The Tiiny's own refusals of an update (its developer pages): the installed model is left in place. */
    private val UPDATE_REFUSALS = mapOf(
        "STORE_UNAVAILABLE" to "the Tiiny can't reach the Model Store right now",
        "STORE_ENTRY_NOT_FOUND" to "the model is no longer in the Model Store",
        "MODEL_NOT_AVAILABLE_ON_DEVICE" to "this Tiiny can't run the new version",
        "INSUFFICIENT_DISK_SPACE" to "not enough room on the Tiiny for the new version",
    )

    /**
     * Starts a model's update. POST …/update is the documented route (Tiiny's developer pages, read 20 Dec 2026): the
     * Tiiny checks that the update can go ahead, and only then removes the installed version and downloads the new one.
     * An older service without it (404 or 405 with none of its own refusals) gets the routes tried before; each answer
     * is logged. Returns which one started it, or throws when none did.
     */
    fun update(id: String): String {
        val q = quote(id)
        val tries = listOf(
            "POST /api/v1/models/$q/update" to JSONObject(),
            "POST /api/v1/models/$q/upgrade" to JSONObject(),
            "POST /api/v1/models/$q/download?update=true" to JSONObject().put("update", true),
            "POST /api/v1/models/$q/download?force=true" to JSONObject().put("force", true),
        )
        val answers = mutableListOf<String>()
        for ((route, body) in tries) {
            val (method, path) = route.split(' ', limit = 2)
            val res = try {
                call(method, path, body, 60)
            } catch (e: Exception) {
                // Not answered (a timeout): the Tiiny may have started it all the same, so no second route is tried
                // (that could start a second, or a forced, download). The downloads list shows what's going on.
                ApiLog.add("Update $id: no answer from ${path.substringAfter("/models/$q")} (${e.message}); not trying other routes", "Models", isProblem = true)
                throw IllegalStateException("The Tiiny didn't answer in time; the update may have started. Watch the downloads.")
            }
            val already = res.second.contains("already downloaded", true)
            answers.add("${path.substringAfter("/models/$q")}: HTTP ${res.first}${if (already) " (already downloaded)" else ""}")
            val said = runCatching { JSONObject(res.second) }.getOrNull()
            // One of the Tiiny's own refusals (5.8.77): said as it is, the model stays, and no other route is tried
            // (a 404 "no longer in the store" went on to the forced download before).
            val refusal = (said?.optJSONObject("error")?.optString("code")?.takeIf { it.isNotBlank() } ?: said?.optString("code").orEmpty()).let { UPDATE_REFUSALS[it] }
            if (res.first !in 200..299 && refusal != null) {
                ApiLog.add("Update $id: the Tiiny refused (${answers.last()}): $refusal; the installed version stays", "Models", isProblem = true)
                throw IllegalStateException("The Tiiny didn't start the update: $refusal. The installed version stays.")
            }
            // HTTP 200 with "code": 500 in the body (5.8.77, the same pages): the old version is removed but the new
            // download couldn't start. Before, this counted as started.
            if (res.first in 200..299 && said?.optInt("code", 0) == 500) {
                ApiLog.add("Update $id: the Tiiny removed the installed version but couldn't start the download (${res.second.take(200)})", "Models", isProblem = true)
                throw IllegalStateException("The Tiiny removed the installed version but couldn't start the new download. Download it again from the Store.")
            }
            if (res.first in 200..299 && !already) {
                ApiLog.add("Update $id started via ${path.substringAfter("/models/$q")} (tried: ${answers.joinToString("; ")})", "Models")
                return path
            }
            // Only a route the Tiiny doesn't have (404, 405) or "already downloaded" moves on to the next.
            if (!already && res.first != 404 && res.first != 405) break
        }
        ApiLog.add("Update $id: the Tiiny started no update (tried: ${answers.joinToString("; ")})", "Models", isProblem = true)
        // Why, by what it answered (5.8.112: every such end said "already downloaded", also after an HTTP 500 or four 404s).
        val why = if (answers.any { "already downloaded" in it }) "it says the model is already downloaded" else "its answer: ${answers.last().substringAfter(": ")}"
        throw IllegalStateException("The Tiiny didn't start the update ($why). Updating it in TiinyOS works meanwhile.")
    }

    fun pauseDownload(id: String) {
        ok(call("POST", "/api/v1/models/${quote(id)}/pause_download", JSONObject(), 30))
    }

    /** Deletes a downloaded model (or a partly downloaded one) from the Tiiny. */
    fun delete(id: String) {
        ok(call("DELETE", "/api/v1/models/${quote(id)}", null, 60))
    }

    /** Switches the Tiiny off (as the TiinyOS app's "Shut down"); it goes off about 10 s later. */
    fun shutdown() = power("shutdown")

    /** Restarts the Tiiny; afterwards it's locked until unlocked again. */
    fun reboot() = power("reboot")

    /**
     * Power off or restart. Since TiinyOS 1.1.0 (service 0.1.60) through the upgrade service's v2 routes, and only
     * when it allows it (it can refuse, during an update say); the old /api/v1/sys/… routes answer 404 there. Before
     * 1.1.0 the v2 service is missing (404) and the old route works. Found in Tiiny Studio's device notes.
     */
    private fun power(action: String) {
        val dev = call("GET", "/upgrade/api/v2/device", timeoutSec = 10)
        if (dev.first == 404) {
            ok(call("POST", "/api/v1/sys/$action/", JSONObject(), 20)) // the slash at the end is needed
            return
        }
        val allowed = runCatching { JSONObject(ok(dev)).optJSONObject("data")?.optJSONArray("allowed_actions") }.getOrNull()
        if (allowed != null && (0 until allowed.length()).none { allowed.optString(it) == action })
            throw TiinyException(TiinyException.Kind.HTTP, "The Tiiny doesn't allow ${if (action == "reboot") "a restart" else "powering off"} right now (an update may be running). Try again in a while.")
        ok(call("POST", "/upgrade/api/v2/device/$action", null, 20))
    }

    /** Starts loading; the device answers once the load is accepted and finishes in the background. */
    fun launch(id: String) {
        NpuGate.awaitQuiet(id) // not while a model is writing (see NpuGate)
        AppStops.clear(id) // loaded anew (Always ready too, 5.8.85): if the Tiiny drops it, that is said
        // By the streaming route (5.8.72): it gives the Tiiny's reason when a load fails. Refused, or not reached
        // before any event: the plain route, whose answer and errors the app knows.
        val start = runCatching { LoadStream.start(DeviceClient(url, key), id) }.getOrNull()
        // A refusal is said at once (5.8.73: 5.8.72 took the stream's first event for "accepted").
        start?.refused?.let { why -> invalidate(); throw TiinyException(TiinyException.Kind.HTTP, "${id.substringAfterLast('/')} wasn't loaded: $why.") }
        if (start?.streamed != true) modelCall("POST", id, "/launch", JSONObject().put("model_id", id), timeoutSec = 120)
        invalidate()
    }

    fun stop(id: String) {
        modelCall("POST", id, "/stop", timeoutSec = 120)
        invalidate()
    }

    /** Unloads every model in one go (TiinyOS's "unload all"). */
    fun unloadAll() {
        ok(call("POST", "/api/v1/models/unload_all", JSONObject(), 180))
        invalidate()
    }

    /** Ends every chat answer the Tiiny is writing, whoever asked; the models stay loaded (TiinyOS's "interrupt all").
     * Only chat answers: images, video, OCR, 3D and downloads go on (Tiiny support, 21 Dec 2026). */
    fun interruptAll() {
        ok(call("POST", "/api/v1/models/interrupt_all", JSONObject(), 30))
        invalidate()
    }
}

// Compiled once: these run for every model on every redraw, and for every log line.
private val IMAGE_WORD = Regex("\\bImage\\b")
private val SONG_WORDS = Regex("song|lyric", RegexOption.IGNORE_CASE)
private val CREATE_CALL = Regex("^(GET|POST|DELETE|PUT) /v1/")
private val THINK_BLOCK = Regex("(?s)<think>.*?</think>")

/**
 * An answer without the model's thinking: <think>…</think> taken out, a closing </think> without its opening one (the
 * template opened it) with all before it, and an unclosed <think> (cut off) to the end.
 */
internal fun String.withoutThinking(): String =
    replace(THINK_BLOCK, "")
        .let { t -> if ("</think>" in t) t.substringAfterLast("</think>") else t }
        .let { t -> t.indexOf("<think>").let { if (it >= 0) t.substring(0, it) else t } }

/**
 * A model type as shown (5.8.24): "ASR" is "Transcribe (ASR)", an OCR model's "Image-to-Text" is "Read text (OCR)"
 * (PP-DocLayoutV3 is "Image-to-Text" too but reads no text: it keeps that name). Other types as the Tiiny names them.
 * Without an [id], a whole type (the Types filter).
 */
fun modelType(type: String, id: String = ""): String = when {
    type == "ASR" -> "Transcribe (ASR)"
    type == "Image-to-Text" && !id.contains("DocLayout", true) -> "Read text (OCR)"
    else -> type
}

/** The Tiiny's answer of unload_candidate as a [Plan] (5.8.86: apart, so it can be tested). */
internal fun parsePlan(p: JSONObject): Plan {
    val cand = p.optJSONObject("candidate")
    var candId = cand?.optString("model_id")?.takeIf { it.isNotEmpty() }
    if (candId == null) {
        // Some answers list the models to unload as an array instead.
        val arr = p.optJSONArray("model_id")
        if (arr != null && arr.length() > 0) candId = arr.optString(0)
    }
    val required = p.optDouble("npu_required").takeIf { !it.isNaN() }
    val available = p.optDouble("npu_available").takeIf { !it.isNaN() }
    // The NPU full to the last percent: the Tiiny says it fits, but the load hangs (Arete 56% into 56% free failed
    // four times on 2 Dec; with 62% free it loaded at once). So it needs NPU_MARGIN to spare.
    val tight = !p.optBoolean("unload_required", false) && required != null && available != null && available - required < NPU_MARGIN
    return Plan(
        unloadRequired = p.optBoolean("unload_required", false) || tight,
        npuRequired = required,
        npuAvailable = if (tight) available!! - NPU_MARGIN else available,
        candidateId = candId,
        candidateName = (cand?.optString("fullname")?.takeIf { it.isNotEmpty() } ?: candId)
            ?.substringAfterLast('/'),
        candidateNpu = cand?.optDouble("npu_usage")?.takeIf { !it.isNaN() },
        marginTaken = tight,
        targetStatus = p.optJSONObject("target_model")?.optString("status")?.takeIf { it.isNotBlank() },
        candidateStatus = cand?.optString("status")?.takeIf { it.isNotBlank() },
    )
}
