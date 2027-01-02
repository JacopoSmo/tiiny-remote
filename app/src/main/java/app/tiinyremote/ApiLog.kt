package app.tiinyremote

import java.util.Locale

// The app's log: its lines, and what is taken out of them.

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
