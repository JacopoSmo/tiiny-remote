package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Asked once per website (5.8.21): Code's preview loads nothing from a site you haven't allowed (a page a model wrote
 * could call anywhere), and the chat reads a page outside its search results only after you allow that site. Kept per
 * use ("preview", "chat"), so allowing a CDN for previews doesn't let the chat read it unasked.
 */
object SiteConsent {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("site_consent", Context.MODE_PRIVATE)

    fun host(url: String): String = runCatching { java.net.URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull().orEmpty()

    fun allowed(ctx: Context, use: String, host: String): Boolean =
        host.isNotBlank() && prefs(ctx).getStringSet(use, emptySet())!!.contains(host.lowercase().removePrefix("www."))

    fun allow(ctx: Context, use: String, hosts: Collection<String>) {
        val p = prefs(ctx)
        p.edit().putStringSet(use, p.getStringSet(use, emptySet())!! + hosts.map { it.lowercase().removePrefix("www.") }).apply()
        ApiLog.add("Allowed for ${if (use == "chat") "the chat" else "previews"}: ${hosts.joinToString(", ")}", "Settings")
    }

    fun all(ctx: Context, use: String): Set<String> = prefs(ctx).getStringSet(use, emptySet())!!.toSortedSet()

    /** ⊘ Revoke (Settings → Privacy and backup, 5.8.22): the site is asked about again next time. */
    fun forget(ctx: Context, use: String, host: String) {
        val p = prefs(ctx)
        p.edit().putStringSet(use, p.getStringSet(use, emptySet())!! - host).apply()
        ApiLog.add("Revoked for ${if (use == "chat") "the chat" else "previews"}: $host", "Settings")
    }

    // ---------- the preview: sites a page tried to load from, waiting for your OK ----------

    private val _waiting = MutableStateFlow<Set<String>>(emptySet())
    val waiting: StateFlow<Set<String>> = _waiting.asStateFlow()

    fun asked(host: String) = _waiting.update { it + host }
    fun clearWaiting() { _waiting.value = emptySet() }

    // ---------- the chat: one site at a time, the model's tool waiting for the answer ----------

    data class Ask(val chat: String, val host: String, val url: String)

    private val _ask = MutableStateFlow<Ask?>(null)
    val ask: StateFlow<Ask?> = _ask.asStateFlow()
    private var answer: java.util.concurrent.CompletableFuture<Boolean>? = null

    /** Sites allowed for one chat only (kept while the app runs). */
    private val perChat = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    private fun inChat(chat: String, host: String) = perChat[chat]?.contains(host) == true

    /** Blocks the tool (not the screen) until you answer, at most 2 minutes; true when you allowed the site. */
    /** One question at a time (5.8.22): pages read side by side ask in turn, instead of one answering the other "no". */
    private val asking = java.util.concurrent.Semaphore(1, true)

    fun askChat(ctx: Context, chat: String, url: String, cancelled: () -> Boolean = { false }): Boolean {
        val h = host(url)
        if (h.isBlank()) return false
        if (allowed(ctx, "chat", h) || inChat(chat, h)) return true
        // Waiting for an earlier question in short steps: ■ Stop ends this wait too.
        while (!asking.tryAcquire(500, java.util.concurrent.TimeUnit.MILLISECONDS)) if (cancelled()) return false
        try {
            if (allowed(ctx, "chat", h) || inChat(chat, h)) return true // allowed while this one waited its turn
            if (cancelled()) return false
            val f = java.util.concurrent.CompletableFuture<Boolean>()
            synchronized(this) {
                answer = f
                _ask.value = Ask(chat, h, url)
            }
            ApiLog.add("🌐 Asked you whether the chat may read $h", "Search")
            // In short steps: ■ Stop ends the wait at once (it held the chat for up to 2 minutes before).
            var ok: Boolean? = null
            var waited = 0
            while (ok == null && waited < 120_000 && !cancelled()) {
                ok = runCatching { f.get(500, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull()
                waited += 500
            }
            synchronized(this) { if (answer === f) { answer = null; _ask.value = null } }
            if (ok != true) ApiLog.add(when {
                ok == false -> "🌐 Not allowed by you: $h"
                cancelled() -> "🌐 Stopped before you answered: $h not read"
                else -> "🌐 No answer in 2 minutes: $h not read"
            }, "Search")
            return ok == true
        } finally {
            asking.release()
        }
    }

    /** The answer to the request that was shown ([a]); a newer request meanwhile isn't answered by it. */
    /**
     * [always] false (5.8.28): the site is allowed for the chat that asked, until the app closes. Before, one OK held for
     * every chat for good, so a page read months later in another chat could send that chat's text to the same site unasked.
     */
    fun answer(ctx: Context, a: Ask, allow: Boolean, always: Boolean = false) {
        synchronized(this) {
            if (_ask.value !== a) return
            if (allow && always) allow(ctx, "chat", listOf(a.host))
            else if (allow) {
                perChat.getOrPut(a.chat) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(a.host)
                ApiLog.add("Allowed for this chat only: ${a.host}", "Search")
            }
            answer?.complete(allow); answer = null; _ask.value = null
        }
    }
}

/**
 * The model wants to read a page outside its search results (5.8.21): asked once per site, the whole address shown.
 * Drawn over every page (5.8.28: only Chat drew it, so on any other page the answer waited two minutes for nothing).
 */
@androidx.compose.runtime.Composable
internal fun SiteAskDialog(st: StudioViewModel) {
    val siteAsk by SiteConsent.ask.collectAsState()
    val askCtx = androidx.compose.ui.platform.LocalContext.current
    siteAsk?.let { a ->
            ScaledAlertDialog(
                scrollText = false,
                onDismissRequest = { SiteConsent.answer(askCtx, a, false) },
                title = { Text("🌐 Read ${a.host}?") },
                text = {
                    // The whole address, scrolling when long (5.8.22: cut at 300 characters, what followed was hidden),
                    // and which chat asks (another chat's answer may be the one waiting).
                    val chatName = st.chatList.value.firstOrNull { it.id == a.chat }?.title?.takeIf { it.isNotBlank() }
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        Text((if (chatName != null) "In the chat \"$chatName\", the" else "The") +
                            " model wants to read a page that isn't from that chat's search results:\n\n${a.url}\n\n" +
                            "A page could have asked the model to open an address carrying parts of the chat, so allow only what " +
                            "you expect. \"This chat\": for this chat, until the app closes. \"Always\": for every chat; Settings → " +
                            "Privacy and backup lists those sites, and ⊘ takes one back.", style = MaterialTheme.typography.bodySmall)
                    }
                },
                // A–Z: Always, No, This chat.
                confirmButton = {
                    run { // A–Z, the ✕ button last (5.8.111)
                        TextButton(onClick = { SiteConsent.answer(askCtx, a, true, always = true) }) { BtnLabel("Always", symbol = "∞", note = "Allow this site for every chat; it isn't asked again") }
                        TextButton(onClick = { SiteConsent.answer(askCtx, a, true) }) { BtnLabel("This chat", symbol = "✓", note = "Allow this site for this chat only, until the app closes") }
                        TextButton(onClick = { SiteConsent.answer(askCtx, a, false) }) { BtnLabel("No", symbol = "✕", note = "The page isn't read") }
                    }
                },
            )
        }
}
