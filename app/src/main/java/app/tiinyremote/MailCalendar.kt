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

// The phone's calendar and email over IMAP (read-only), for automations and Connectors.
/** The phone's own calendar (every account synced to it), read-only, with the user's permission. */
object PhoneCalendar {
    fun allowed(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** today, tomorrow or week (the next 7 days), one line per event. */
    fun events(ctx: Context, range: String): String {
        if (!allowed(ctx)) throw MediaException("Calendar access isn't allowed: Automate → Connectors → Calendar.")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val (from, to) = when (range) {
            "tomorrow" -> today.plusDays(1) to today.plusDays(2)
            "week" -> today to today.plusDays(7)
            else -> today to today.plusDays(1)
        }
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.TITLE,
            CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.STATUS, CalendarContract.Instances.SELF_ATTENDEE_STATUS, CalendarContract.Instances.VISIBLE,
        )
        val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        val hm = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
        val lines = ArrayList<String>()
        var more = false
        ctx.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext()) {
                // As the phone's calendar app shows it (5.8.44): no cancelled events, none from a calendar switched off
                // there; one you declined is marked.
                if (c.getInt(6) == CalendarContract.Instances.STATUS_CANCELED || (!c.isNull(8) && c.getInt(8) == 0)) continue
                if (lines.size >= 80) { more = true; break }
                val declined = if (c.getInt(7) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) " (declined by the user)" else ""
                val allDay = c.getInt(4) == 1
                // All-day events are stored in UTC midnight-to-midnight: one that starts before the range's first day
                // (yesterday's, which the local window still touches east of UTC) is left out.
                // One over several days that began earlier and still runs is kept (5.8.28: a holiday begun on Monday was
                // missing from Tuesday on); its end is the first day after it.
                var since = ""
                if (allDay) {
                    val d = Instant.ofEpochMilli(c.getLong(0)).atZone(ZoneId.of("UTC")).toLocalDate()
                    val end = Instant.ofEpochMilli(c.getLong(1)).atZone(ZoneId.of("UTC")).toLocalDate()
                    if (!d.isBefore(to) || !end.isAfter(from)) continue
                    if (d < from) since = " (since ${day.format(d)}, until ${day.format(end.minusDays(1))})"
                }
                val z = if (allDay) ZoneId.of("UTC") else zone
                val b = Instant.ofEpochMilli(c.getLong(0)).atZone(z)
                val e = Instant.ofEpochMilli(c.getLong(1)).atZone(z)
                val time = if (allDay) "all day$since" else "${hm.format(b)}–${hm.format(e)}"
                val where = c.getString(3)?.takeIf { it.isNotBlank() }?.let { " @ $it" } ?: ""
                lines += "${if (since.isNotEmpty()) day.format(from) else day.format(b)} $time: ${c.getString(2) ?: "(no title)"}$declined$where [${c.getString(5) ?: ""}]"
            }
        }
        val label = mapOf("today" to "today", "tomorrow" to "tomorrow", "week" to "the next 7 days")[range] ?: "today"
        return if (lines.isEmpty()) "No events $label." else "Events $label:\n" + lines.joinToString("\n") +
            (if (more) "\n(There are more: only the first 80 are listed.)" else "")
    }
}

/** Reads recent mail over IMAP, read-only: nothing is marked as read, moved or deleted. */
object Mail {
    /** Every set-up account, newest first; with more than one, each email says which account it came to. */
    fun read(c: Connectors, hours: Int, unreadOnly: Boolean, max: Int = 25): String {
        if (!c.emailReady) throw MediaException("Email isn't set up: Automate → Connectors → Email.")
        val boxes = c.mailboxes
        val found = mutableListOf<Pair<Long, String>>()
        val failed = mutableListOf<String>()
        for (b in boxes) {
            try {
                found += fetch(b, hours, unreadOnly, max, if (boxes.size > 1) b.user else null)
            } catch (e: Exception) {
                // One account that fails (password changed, server down) doesn't stop the others; why, in the log.
                if (boxes.size == 1) throw e
                failed += b.user
                ApiLog.once("mail:${b.user}", "Email ${b.user}: couldn't read it (${e.message ?: e.javaClass.simpleName})", "Automate", isProblem = true)
            }
        }
        if (failed.size == boxes.size) throw MediaException("None of the email accounts answered: ${failed.joinToString()}.")
        val note = if (failed.isEmpty()) "" else "\n\n(Couldn't read ${failed.joinToString()}.)"
        val list = found.sortedByDescending { it.first }.take(max)
        if (list.isEmpty()) return "No ${if (unreadOnly) "unread " else ""}emails in the last $hours hours.$note"
        return "${list.size} email${if (list.size == 1) "" else "s"} from the last $hours hours (newest first):\n\n" +
            list.joinToString("\n\n---\n\n") { it.second } + note
    }

    /** The account's mail session: timeouts, STARTTLS required, the certificate checked (or pinned for Proton). */
    private fun session(b: Mailbox): javax.mail.Session {
        val proto = if (b.ssl) "imaps" else "imap"
        val props = java.util.Properties().apply {
            put("mail.store.protocol", proto)
            put("mail.$proto.connectiontimeout", "15000")
            put("mail.$proto.timeout", "30000")
            put("mail.$proto.peek", "true")
            // Without SSL, STARTTLS is required: the password never goes over the network in plain text.
            if (!b.ssl) {
                put("mail.imap.starttls.enable", "true")
                put("mail.imap.starttls.required", "true")
            }
            // Its own certificate (Proton Bridge): pinned the first time, the same one required after.
            // Else Android's certificate store, and the certificate must name the server (JavaMail doesn't check that
            // by itself). Either way the quantum-safe key exchange where the server offers it (Tls).
            if (b.pin) {
                val pin = "imap:${b.host.trim().lowercase()}:${b.port}"
                put("mail.$proto.ssl.socketFactory", Tls.factoryFor(pin, NasAgent.PinTrust(pin, "Email ${b.user}"), "Email ${b.host.trim()}"))
                put("mail.$proto.ssl.checkserveridentity", "false") // the pinned certificate is the check
            } else {
                put("mail.$proto.ssl.socketFactory", Tls.factory(label = "Email ${b.host.trim()}"))
                put("mail.$proto.ssl.checkserveridentity", "true")
            }
        }
        return javax.mail.Session.getInstance(props)
    }

    /** One account's mail: (received time, text) each; [to] names the account in each text. */
    private fun fetch(b: Mailbox, hours: Int, unreadOnly: Boolean, max: Int, to: String?): List<Pair<Long, String>> = withInbox(b) { inbox ->
                val since = System.currentTimeMillis() - hours.coerceIn(1, 24 * 14) * 3_600_000L
                // IMAP's SINCE counts whole days: ask for a day more and filter to the hour here.
                var term: javax.mail.search.SearchTerm =
                    javax.mail.search.ReceivedDateTerm(javax.mail.search.ComparisonTerm.GE, java.util.Date(since - 86_400_000L))
                if (unreadOnly) term = javax.mail.search.AndTerm(term, javax.mail.search.FlagTerm(javax.mail.Flags(javax.mail.Flags.Flag.SEEN), false))
                val hits = inbox.search(term)
                // Dates, senders and subjects of all of them in one request (one each took a round trip per message).
                inbox.fetch(hits, javax.mail.FetchProfile().apply { add(javax.mail.FetchProfile.Item.ENVELOPE) })
                val found = hits
                    .filter { (it.receivedDate?.time ?: 0L) >= since }
                    .sortedByDescending { it.receivedDate?.time ?: 0L }
                    .take(max)
                val fmt = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH)
                found.map { m ->
                        val from = m.from?.firstOrNull()?.let { a ->
                            // The name and the address (5.8.44: the name alone hid a forged sender from the model).
                            (a as? javax.mail.internet.InternetAddress)?.let { Safety.sender(it.personal, it.address) } ?: a.toString()
                        } ?: "?"
                        val at = m.receivedDate?.let { fmt.format(it.toInstant().atZone(ZoneId.systemDefault())) } ?: ""
                        val body = textOf(m).replace(Regex("\\s+"), " ").trim().take(1200)
                        (m.receivedDate?.time ?: 0L) to
                            "From: $from\n${to?.let { "To: $it\n" } ?: ""}Date: $at\nSubject: ${m.subject ?: "(no subject)"}\n$body"
                    }
    }

    /** Signed in, the inbox open read-only for [block], and everything closed again (also when it fails). */
    private fun <T> withInbox(b: Mailbox, block: (javax.mail.Folder) -> T): T {
        val store = session(b).getStore(if (b.ssl) "imaps" else "imap")
        store.connect(b.host, b.port, b.user, b.password)
        try {
            val inbox = store.getFolder("INBOX")
            inbox.open(javax.mail.Folder.READ_ONLY)
            try {
                return block(inbox)
            } finally {
                inbox.close(false)
            }
        } finally {
            store.close()
        }
    }

    /** Plain text of a message: its text part, or the HTML part without tags. */
    private fun textOf(p: javax.mail.Part): String = try {
        when {
            p.isMimeType("text/plain") -> p.content as? String ?: ""
            p.isMimeType("text/html") -> // Style sheets and scripts aren't text to read (5.8.41): left in, their code filled the start of an HTML-only email.
            android.text.Html.fromHtml((p.content as? String ?: "").replace(Regex("(?is)<(style|script)\\b.*?</\\1\\s*>"), " "), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            p.isMimeType("multipart/alternative") -> {
                val mp = p.content as javax.mail.Multipart
                val parts = (0 until mp.count).map { mp.getBodyPart(it) }
                (parts.firstOrNull { it.isMimeType("text/plain") } ?: parts.firstOrNull())?.let { textOf(it) } ?: ""
            }
            p.isMimeType("multipart/*") -> {
                val mp = p.content as javax.mail.Multipart
                (0 until mp.count).map { mp.getBodyPart(it) }
                    .filter { javax.mail.Part.ATTACHMENT != it.disposition }
                    .joinToString("\n") { textOf(it) }
            }
            else -> ""
        }
    } catch (e: Exception) {
        ""
    }

    /** Connectors' "Test" for one account: signs in and opens the inbox (no search: that's what took long). */
    fun test(b: Mailbox): String {
        val n = withInbox(b) { it.messageCount }
        return "Works: signed in to ${b.host} ($n emails in the inbox)."
    }
}
