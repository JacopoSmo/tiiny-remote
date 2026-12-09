package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    /** ⊘ Revoke (Settings → Privacy, 5.8.22): the site is asked about again next time. */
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

    /** Blocks the tool (not the screen) until you answer, at most 2 minutes; true when you allowed the site. */
    fun askChat(ctx: Context, chat: String, url: String): Boolean {
        val h = host(url)
        if (h.isBlank()) return false
        if (allowed(ctx, "chat", h)) return true
        val f = java.util.concurrent.CompletableFuture<Boolean>()
        synchronized(this) {
            answer?.complete(false)
            answer = f
            _ask.value = Ask(chat, h, url)
        }
        ApiLog.add("🌐 Asked you whether the chat may read $h", "Search")
        val answered = runCatching { f.get(120, java.util.concurrent.TimeUnit.SECONDS) }
        val ok = answered.getOrDefault(false)
        if (!ok) ApiLog.add(if (answered.isSuccess) "🌐 Not allowed by you: $h" else "🌐 No answer in 2 minutes: $h not read", "Search")
        synchronized(this) { if (answer === f) { answer = null; _ask.value = null } }
        return ok
    }

    /** The answer to the request that was shown ([a]); a newer request meanwhile isn't answered by it. */
    fun answer(ctx: Context, a: Ask, allow: Boolean) {
        synchronized(this) {
            if (_ask.value !== a) return
            if (allow) allow(ctx, "chat", listOf(a.host))
            answer?.complete(allow); answer = null; _ask.value = null
        }
    }
}
