package app.tiinyremote

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * An automation: a process (fetch something → a model works on it → you're told) or an agent (a model with a goal and
 * tools, deciding its own steps). It runs at a set time on chosen days, or only when tapped; on the phone or on the NAS.
 */
data class Automation(
    val id: String,
    val name: String,
    /** "process" or "agent". */
    val kind: String = "process",
    /** "phone" or "nas". */
    val where: String = "phone",
    val enabled: Boolean = true,
    /** "HH:mm", or blank: only when you tap Run. */
    val time: String = "07:00",
    /** 1 = Monday … 7 = Sunday. */
    val days: Set<Int> = (1..7).toSet(),
    /** Process input: none, web, news, calendar or email. */
    val source: String = "none",
    /** web/news: the search; calendar: today, tomorrow or week; email: hours back ("24"). */
    val sourceArg: String = "",
    /** Email: only unread ones. */
    val unreadOnly: Boolean = false,
    /** Agent tools: web, news, pages, calendar, email. */
    val tools: Set<String> = emptySet(),
    /** A model's id, or blank: whichever chat model is loaded. */
    val model: String = "",
    /** Load the model if it isn't (never unloads another one). */
    val loadModel: Boolean = true,
    /** May unload other models to load its own, and loads them back afterwards (5.8.54; off: it never unloads one). */
    val mayUnload: Boolean = false,
    /** What to do with the input (process), or the goal (agent). */
    val instruction: String = "",
    val notify: Boolean = true,
    val maxSteps: Int = 6,
) {
    val scheduled get() = time.isNotBlank() && days.isNotEmpty()

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("kind", kind).put("where", where).put("enabled", enabled)
        .put("time", time).put("days", JSONArray(days.sorted())).put("source", source).put("source_arg", sourceArg)
        .put("unread_only", unreadOnly).put("tools", JSONArray(tools.sorted())).put("model", model)
        .put("load_model", loadModel).put("may_unload", mayUnload).put("instruction", instruction).put("notify", notify).put("max_steps", maxSteps)

    /** "Daily 07:00", "Mon–Fri 18:30", "When you tap Run". */
    fun whenText(): String {
        if (!scheduled) return "When you tap Run"
        val d = days.sorted()
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val dayText = when (d) {
            (1..7).toList() -> "Daily"
            (1..5).toList() -> "Mon–Fri"
            listOf(6, 7) -> "Weekends"
            else -> d.joinToString(", ") { names[it - 1] }
        }
        return "$dayText $time"
    }

    companion object {
        fun from(o: JSONObject): Automation {
            fun ints(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it in 1..7 }.toSet() }
            fun strs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
            return Automation(
                id = o.optString("id"),
                name = o.optString("name", "Automation"),
                kind = o.optString("kind", "process"),
                where = o.optString("where", "phone"),
                enabled = o.optBoolean("enabled", true),
                time = o.optString("time", ""),
                days = ints("days") ?: (1..7).toSet(),
                source = o.optString("source", "none"),
                sourceArg = o.optString("source_arg", ""),
                unreadOnly = o.optBoolean("unread_only", false),
                tools = strs("tools") ?: emptySet(),
                model = o.optString("model", ""),
                loadModel = o.optBoolean("load_model", true),
                mayUnload = o.optBoolean("may_unload", false),
                instruction = o.optString("instruction", ""),
                notify = o.optBoolean("notify", true),
                maxSteps = o.optInt("max_steps", 6).coerceIn(1, 12),
            )
        }

        fun newId() = "a" + System.currentTimeMillis().toString(36) + kotlin.random.Random.nextInt(1296).toString(36)
    }
}

/** One finished run: what came out, or why it failed, and the steps an agent took. */
data class AutoRun(
    val id: String,
    val automationId: String,
    val name: String,
    val at: Long,
    val ok: Boolean,
    val text: String,
    val where: String = "phone",
    val model: String = "",
    val steps: List<String> = emptyList(),
    /** Tokens the run used (prompts and answers, as the Tiiny counted them); 0 when not counted (older runs, agent before 2.9.2). */
    val tokens: Int = 0,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("automation_id", automationId).put("name", name).put("at", at)
        .put("ok", ok).put("text", text).put("where", where).put("model", model).put("steps", JSONArray(steps)).put("tokens", tokens)

    companion object {
        fun from(o: JSONObject, where: String? = null) = AutoRun(
            id = o.optString("id"),
            automationId = o.optString("automation_id"),
            name = o.optString("name"),
            at = o.optLong("at"),
            ok = o.optBoolean("ok"),
            text = o.optString("text"),
            where = where ?: o.optString("where", "phone"),
            model = o.optString("model"),
            steps = o.optJSONArray("steps")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
            tokens = o.optInt("tokens").coerceAtLeast(0),
        )
    }
}

/** One email account, read over IMAP. [ok]: its last Test worked and it hasn't changed since. */
data class Mailbox(
    val host: String = "",
    val port: Int = 993,
    val user: String = "",
    val password: String = "",
    /** On: SSL/TLS from the start (port 993). Off: STARTTLS on port 143, never plain text. */
    val ssl: Boolean = true,
    val ok: Boolean = false,
    /**
     * A server with its own (self-signed) certificate, as Proton's Bridge on the NAS: its certificate is pinned the
     * first time (on the phone and on the NAS agent, 2.6.7) and must stay the same after.
     */
    val pin: Boolean = false,
    /** Counts "Forget certificate": the NAS agent pins anew when it changes (its pin key includes it). */
    val pinReset: Int = 0,
) {
    val ready get() = host.isNotBlank() && user.isNotBlank() && password.isNotBlank()
    /** Never the password, should one ever be logged. */
    override fun toString() = "Mailbox($user on $host:$port)"
    fun same(o: Mailbox) = host == o.host && port == o.port && user == o.user && password == o.password && ssl == o.ssl && pin == o.pin && pinReset == o.pinReset
    fun json(): JSONObject = JSONObject().put("host", host).put("port", port).put("user", user).put("password", password)
        .put("ssl", ssl).put("ok", ok).put("pin", pin).put("pin_reset", pinReset)

    companion object {
        const val MAX = 5
        fun from(o: JSONObject) = Mailbox(o.optString("host"), o.optInt("port", 993), o.optString("user"), o.optString("password"),
            o.optBoolean("ssl", true), o.optBoolean("ok"), o.optBoolean("pin"), o.optInt("pin_reset"))
    }
}

/** Where the connectors' details live: email (IMAP), the NAS agent, and what only the NAS needs (calendar link, push). */
data class Connectors(
    /** Up to [Mailbox.MAX] email accounts. */
    val mail: List<Mailbox> = emptyList(),
    /** For the NAS agent, which can't read the phone's calendar: private iCal (.ics) links, one per line (one per calendar). */
    val icsUrl: String = "",
    val nasUrl: String = "",
    val nasToken: String = "",
    /** Optional push for NAS results: an ntfy topic URL (ntfy app on the phone). */
    val ntfyUrl: String = "",
    /** An ntfy access token (a topic that needs a login); encrypted. */
    val ntfyToken: String = "",
    /** The whole result in the push; off: only its name. Runs that read email or calendar push only their name anyway. */
    val ntfyFull: Boolean = true,
) {
    val mailboxes get() = mail.filter { it.ready }
    val emailReady get() = mailboxes.isNotEmpty()
    val nasReady get() = nasUrl.isNotBlank() && nasToken.isNotBlank()
    // webcal:// (as Apple and Outlook offer calendars) is the same link over https.
    val icsLinks get() = icsUrl.lines().map { it.trim().replace(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://") }
        .filter { it.isNotEmpty() }.distinct()
}

/** Automations, their runs and the connectors, in the app's private storage; passwords encrypted (Android Keystore). */
/** The damaged-automations note: once per app start. */
@Volatile private var badSaid = false

class AutoStore(context: Context) {
    private val dir = context.applicationContext.filesDir
    private val prefs = context.applicationContext.getSharedPreferences("connectors", Context.MODE_PRIVATE)

    fun automations(): List<Automation> = synchronized(LOCK) {
        val f = File(dir, "automations.json")
        if (!f.exists()) return@synchronized emptyList()
        try {
            val a = JSONArray(f.readText())
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Automation.from(it) } }.filter { it.id.isNotBlank() }
        } catch (e: Exception) {
            // Unreadable (cut short): kept aside, so saving the next change doesn't make the loss final, and said.
            if (!File(dir, "automations.json.bad").exists()) runCatching { f.copyTo(File(dir, "automations.json.bad")) }
            if (!badSaid) ApiLog.add("Your automations couldn't be read (the file is damaged): a copy is kept as automations.json.bad", "Automate", isProblem = true).also { badSaid = true }
            emptyList()
        }
    }

    fun saveAutomations(list: List<Automation>) = synchronized(LOCK) {
        // The last NAS automation removed here, on purpose (5.8.21): the NAS agent may then clear its list too. An
        // empty list for another reason (a fresh install, a damaged file) leaves the NAS's automations as they are.
        val nasBefore = automations().any { it.where == "nas" }
        val nasAfter = list.any { it.where == "nas" }
        if (nasBefore != nasAfter) prefs.edit().putBoolean("nas_emptied", !nasAfter).apply()
        write(File(dir, "automations.json"), JSONArray(list.map { it.json() }).toString())
    }

    /** The last NAS automation was removed in this app (not lost): the agent may take the empty list. */
    fun nasEmptiedOnPurpose() = prefs.getBoolean("nas_emptied", false)

    fun runs(): List<AutoRun> = synchronized(LOCK) { runsOrNull() ?: emptyList() }

    /** Null: the file is there but can't be read (damaged, or sealed with a key the phone no longer has). */
    private fun runsOrNull(): List<AutoRun>? {
        val f = File(dir, CodeSeal.RUNS)
        if (!f.exists() || f.length() == 0L) return emptyList()
        return try {
            val a = JSONArray(CodeSeal.readText(f))
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { AutoRun.from(it) } }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Before the results are written anew: a file that can't be read is put aside under another name, once (5.8.84).
     * It read as "no results", and the next run wrote over it: every earlier result gone without a word.
     */
    private fun asideIfUnreadable() {
        if (runsOrNull() != null) return
        val f = File(dir, CodeSeal.RUNS)
        val aside = File(dir, CodeSeal.RUNS + ".unreadable")
        runCatching { f.copyTo(aside, overwrite = true) }
        ApiLog.add("Automate: the kept results couldn't be read (damaged, or sealed with a key this phone no longer has). They are put aside as ${aside.name}; new results start a new list.", "Automate", isProblem = true)
    }

    /** Newest first; the last 100 are kept. */
    fun addRun(r: AutoRun) = synchronized(LOCK) {
        asideIfUnreadable()
        val list = (listOf(r) + runs()).take(100)
        // Sealed with this phone's key while App lock is on (5.8.44), as Code's files are: runs hold answers and email texts.
        CodeSeal.writeText(File(dir, CodeSeal.RUNS), JSONArray(list.map { it.json() }).toString())
    }

    fun deleteRuns(ids: Set<String>) = synchronized(LOCK) {
        asideIfUnreadable()
        val list = runs().filter { it.id !in ids }
        // Sealed with this phone's key while App lock is on (5.8.44), as Code's files are: runs hold answers and email texts.
        CodeSeal.writeText(File(dir, CodeSeal.RUNS), JSONArray(list.map { it.json() }).toString())
    }

    /** The email accounts, kept as one encrypted list; before 5.5 there was one account in fields of its own. */
    private fun mailboxes(): List<Mailbox> {
        Crypto.decrypt(prefs.getString("imap_accounts", null))?.let { j ->
            return runCatching { JSONArray(j).let { a -> (0 until a.length()).map { Mailbox.from(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        }
        val old = Mailbox(
            prefs.getString("imap_host", "") ?: "", prefs.getInt("imap_port", 993), prefs.getString("imap_user", "") ?: "",
            Crypto.decrypt(prefs.getString("imap_password", null)) ?: "", prefs.getBoolean("imap_ssl", true),
        )
        return if (old.host.isBlank() && old.user.isBlank()) emptyList() else listOf(old)
    }

    /**
     * The ntfy address, encrypted since 5.8.81 (its topic is all that guards the pushes on a public server). One kept
     * in plain text by an earlier version is read as it is and encrypted then.
     */
    private fun ntfyUrl(): String {
        val stored = prefs.getString("ntfy_url", "") ?: ""
        if (plainNtfy(stored)) {
            runCatching { Crypto.encrypt(stored) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { prefs.edit().putString("ntfy_url", it).apply() }
            return stored
        }
        return Crypto.decrypt(stored) ?: ""
    }

    fun connectors() = Connectors(
        mail = mailboxes(),
        icsUrl = Crypto.decrypt(prefs.getString("ics_url", null)) ?: "",
        nasUrl = prefs.getString("nas_url", "") ?: "",
        nasToken = Crypto.decrypt(prefs.getString("nas_token", null)) ?: "",
        ntfyUrl = ntfyUrl(),
        ntfyToken = Crypto.decrypt(prefs.getString("ntfy_token", null)) ?: "",
        ntfyFull = prefs.getBoolean("ntfy_full", true),
    )

    /**
     * A connector secret as it's stored (5.8.84, as the settings do since 5.8.28). One that is kept but couldn't be
     * opened just now (the phone's key store failing for a moment) reads as empty; saving that "empty" would wipe it.
     * So an empty value never replaces a stored one that can't be opened; a new value does.
     */
    private fun unopened(key: String): Boolean {
        val stored = prefs.getString(key, null)
        return !stored.isNullOrEmpty() && !(key == "ntfy_url" && plainNtfy(stored)) && Crypto.decrypt(stored) == null
    }

    /** The connector secrets that are stored but can't be opened now, by their names on the page (5.8.85). */
    fun unopenedSecrets(): List<String> = unopenedNames { unopened(it) }

    /**
     * Forgets the stored connector secrets that can't be opened (5.8.85; asked for on the Connectors page): since
     * 5.8.84 an emptied field keeps such a secret, so one that stays unopenable could not be cleared at all.
     */
    fun forgetUnopened(): List<String> {
        val keys = CONNECTOR_SECRETS.keys.filter { unopened(it) }
        if (keys.isEmpty()) return emptyList()
        prefs.edit().apply { keys.forEach { remove(it) } }.apply()
        val names = keys.mapNotNull { CONNECTOR_SECRETS[it] }.sorted()
        ApiLog.add("Connectors: forgot what was stored for ${names.joinToString(", ")} (it couldn't be opened).", "Automate")
        return names
    }

    private fun sealed(key: String, value: String): String {
        val stored = prefs.getString(key, null)
        return if (keepsStored(value.isEmpty(), unopened(key))) {
            ApiLog.add("Connectors: the stored $key couldn't be opened just now (the phone's key store); it is kept as it is.", "Device", isProblem = true)
            stored!!
        } else Crypto.encrypt(value)
    }

    fun saveConnectors(c: Connectors) {
        prefs.edit()
            .putString("imap_accounts", if (c.mail.isEmpty()) sealed("imap_accounts", "").ifEmpty { Crypto.encrypt("[]") } else Crypto.encrypt(JSONArray(c.mail.take(Mailbox.MAX).map { it.json() }).toString()))
            .remove("imap_host").remove("imap_port").remove("imap_user").remove("imap_password").remove("imap_ssl")
            // A private calendar link is as good as a password: encrypted too.
            .putString("ics_url", sealed("ics_url", c.icsUrl.trim()))
            .putString("nas_url", c.nasUrl.trim().trimEnd('/'))
            .putString("nas_token", sealed("nas_token", c.nasToken.trim()))
            // The topic in it is as good as a password on a public ntfy server: encrypted too (5.8.81).
            .putString("ntfy_url", sealed("ntfy_url", c.ntfyUrl.trim()))
            .putString("ntfy_token", sealed("ntfy_token", c.ntfyToken.trim()))
            .putBoolean("ntfy_full", c.ntfyFull)
            .apply()
    }

    private fun write(f: File, text: String) = atomicWrite(f, text)

    private companion object {
        val LOCK = Any()
    }
}

/** Ready-made starting points for the editor, alphabetical. */
val AUTOMATION_TEMPLATES: List<Automation> = listOf(
    Automation("", "Morning news", source = "news", sourceArg = "Switzerland", time = "07:00",
        instruction = "Give me the 5 most important news items in short bullet points, each with its link."),
    Automation("", "Research agent", kind = "agent", time = "", tools = setOf("web", "pages"),
        instruction = "Find the latest news about Tiiny AI and summarise what's new, with links."),
    Automation("", "Today's emails", source = "email", sourceArg = "24", time = "18:00",
        instruction = "Summarise today's emails: what needs an answer or action from me first, then the rest in one line each."),
    Automation("", "Tomorrow's meetings", source = "calendar", sourceArg = "tomorrow", time = "20:00", days = setOf(7, 1, 2, 3, 4),
        instruction = "List tomorrow's meetings with time and place, and point out clashes or tight gaps."),
)

/** The connectors' encrypted entries, each with its name on the page. */
internal val CONNECTOR_SECRETS = mapOf(
    "ics_url" to "the calendar links", "imap_accounts" to "the email accounts", "nas_token" to "the NAS agent's token",
    "ntfy_token" to "the ntfy token", "ntfy_url" to "the ntfy address",
)

/** The names of the connector secrets [unopened] says can't be opened, A–Z. */
internal fun unopenedNames(unopened: (String) -> Boolean): List<String> = CONNECTOR_SECRETS.filterKeys(unopened).values.sorted()

/** Whether a stored secret stays as it is: only when the new value is empty and the stored one can't be opened. */
internal fun keepsStored(newEmpty: Boolean, storedUnreadable: Boolean) = newEmpty && storedUnreadable

/** An ntfy address kept in plain text (before 5.8.81): it starts as a web address; an encrypted one never does. */
internal fun plainNtfy(stored: String): Boolean = stored.startsWith("http://", true) || stored.startsWith("https://", true)
