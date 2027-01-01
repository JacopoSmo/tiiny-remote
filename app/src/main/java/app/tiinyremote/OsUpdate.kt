package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * A newer TiinyOS on offer (5.8.131): looked for once a day and when Settings → Tiiny or About opens, told once per
 * version (a notice and a log line), with Tiiny's release notes when the version list holds a text for it. Nothing is
 * downloaded or installed here; since 5.8.145 that is done by three buttons in Settings → Tiiny ([OsUpdateSteps]).
 *
 * Both requests are on the Tiiny's usual port and only read. /services/hardware-upgrade/status (update_available,
 * available_version) is what About and the System test went by since 5.8.21; /upgrade/api/v2/versions answered on
 * 25 Dec 2026 with data.versions, each entry with an "info" part whose field names weren't kept. So the entry is
 * found by a value equal to the version, its notes by a text field with a telling name, and the entry's shape (names
 * only, AskedOnce.shape) is logged once per offered version. The documented port 5555 gave no answer on 28 Dec 2026.
 *
 * 5.8.143 looked at what the three buttons need, once per TiinyOS version ([AskedOnce.UPDATE_STEPS]).
 */
object OsUpdate {
    /** [version] is on offer while the Tiiny has [have]; [notes]: Tiiny's text for it, or empty. */
    data class Offer(val version: String, val have: String, val notes: String)

    const val STATUS = "/services/hardware-upgrade/status"
    const val VERSIONS = "/upgrade/api/v2/versions"
    const val NOTES_MOST = 600
    const val WHERE = "Download and install it in Settings → Tiiny, or from the TiinyOS app on your computer."
    private const val DAY_MS = 24 * 3_600_000L
    private val NOTE_KEY = Regex("note|desc|change|content|summary|detail|text|what", RegexOption.IGNORE_CASE)

    /** The offer found last; null: none, or not asked yet. */
    val offer = MutableStateFlow<Offer?>(null)

    private fun prefs() = HomeGuard.app?.getSharedPreferences("tiiny_os_update", Context.MODE_PRIVATE)

    /** The version the status answer offers; null: none, or the one the Tiiny has already. */
    internal fun offered(status: JSONObject?, have: String?): String? = status?.optJSONObject("data")
        ?.takeIf { it.optBoolean("update_available") }?.optString("available_version")
        ?.takeIf { it.isNotBlank() && it != "null" && it != have }

    /**
     * The version list's entry for [version]: the one with a value equal to it, in the entry or in its "info" part.
     * 5.8.135: "info" is looked into as well. The tiiny-control-panel's firmware.py (read 28 Dec 2026) takes the
     * version from info.version and the notes from info.description, so 5.8.131 would have found no entry and shown no
     * notes. Still not seen on a Tiiny: no update has been on offer.
     */
    internal fun entryOf(versions: JSONObject?, version: String): JSONObject? {
        val a = versions?.optJSONObject("data")?.optJSONArray("versions") ?: return null
        fun has(o: JSONObject?) = o != null && o.keys().asSequence().any { k -> o.opt(k) == version }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { e -> has(e) || has(e.optJSONObject("info")) }
    }

    private fun textIn(o: JSONObject): String = o.keys().asSequence().filter { NOTE_KEY.containsMatchIn(it) }
        .mapNotNull { k -> (o.opt(k) as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "null" } }.maxByOrNull { it.length }.orEmpty()

    /** Tiiny's notes in an entry: its "info" when that is a text, else the longest text field with a telling name there or in the entry. */
    internal fun notesOf(entry: JSONObject?): String {
        entry ?: return ""
        val raw = when (val info = entry.opt("info")) {
            is String -> info.trim().takeIf { it != "null" }.orEmpty()
            is JSONObject -> textIn(info)
            else -> ""
        }.ifEmpty { textIn(entry) }
        val tidy = raw.replace("\r", "").replace(Regex("\n{3,}"), "\n\n").trim()
        return if (tidy.length > NOTES_MOST) tidy.take(NOTES_MOST).trimEnd() + "…" else tidy
    }

    /** What is said of an offer: in the log, in Settings and in the notice. */
    fun said(o: Offer): String = offered(o) + " $WHERE"

    /** The offer alone, for Settings → Tiiny, where the buttons stand below it. */
    fun offered(o: Offer): String = "TiinyOS ${o.version} is offered" + (if (o.have.isNotBlank()) " (your Tiiny has ${o.have})" else "") + "."

    internal fun due(now: Long, last: Long): Boolean = now - last >= DAY_MS

    /** The daily look, from the round that asks the Tiiny its version; a day counts from the last look that got an answer. */
    fun daily(c: DeviceClient, have: String?) {
        val p = prefs() ?: return
        if (due(System.currentTimeMillis(), p.getLong("looked", 0L))) check(c, have)
    }

    /**
     * Asks the Tiiny (off the main thread). Null: nothing on offer; without an answer, what was known. A new version is
     * told once: one look at a time, so the daily one and an opened Settings can't both tell it.
     */
    @Synchronized
    fun check(c: DeviceClient, have: String? = OsSeen.now): Offer? {
        val status = runCatching { c.request("GET", STATUS, null, 8, log = false).takeIf { it.ok }?.json() }.getOrNull() ?: return offer.value
        val p = prefs()
        p?.edit()?.putLong("looked", System.currentTimeMillis())?.apply()
        val version = offered(status, have)
        if (version == null) {
            offer.value = null
            // Downloaded, and the status names no offer (5.9.1): its answer in names only, once, so the reason can be read.
            val got = OsUpdateSteps.downloaded()
            if (p != null && got != null && !have.isNullOrBlank() && OsUpdateSteps.older(have, got) && p.getString("no_offer_told", "") != got) {
                p.edit().putString("no_offer_told", got).apply()
                ApiLog.add("TiinyOS $got is downloaded, and the Tiiny's status names no offer any more. Its answer, names only: " + AskedOnce.shape(status).take(800), "Device")
            }
            return null
        }
        val entry = runCatching { entryOf(c.request("GET", VERSIONS, null, 10, log = false).takeIf { it.ok }?.json(), version) }.getOrNull()
        val found = Offer(version, have.orEmpty(), notesOf(entry))
        offer.value = found
        if (p != null && p.getString("told", "") != version) {
            p.edit().putString("told", version).apply()
            ApiLog.add(said(found) + (if (found.notes.isEmpty()) " The Tiiny's version list holds no notes the app can read for it." else ""), "Device")
            // Names only, once per offered version: so the notes can be read rightly if they sit under another name.
            ApiLog.add("TiinyOS version list, the entry of the offered version: " + (entry?.let { AskedOnce.shape(it).take(600) } ?: "none found"), "Device")
            HomeGuard.app?.let { Notifier.osUpdate(it, found) }
        }
        return found
    }
}
