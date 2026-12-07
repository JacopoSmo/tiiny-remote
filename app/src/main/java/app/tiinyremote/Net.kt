package app.tiinyremote

import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Plain http only inside the home network or the VPN: the Tiiny's API key, a web search or anything else sent
 * unencrypted over the internet could be read on the way. https goes anywhere. Pages the chat reads from the web over
 * plain http (no key, nothing of yours) are the one exception (WebSearch, public only).
 */
object Net {
    private val known = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    /** Whether [u] may be reached over plain http (always true for https). Off the main thread (it may look the name up). */
    fun plainOk(u: URL): Boolean {
        if (!u.protocol.equals("http", true)) return true
        val host = u.host.trim('[', ']').lowercase()
        if (host.isBlank()) return false
        if (host == "localhost" || (!host.contains('.') && !host.contains(':')) ||
            listOf(".local", ".lan", ".home.arpa", ".internal").any { host.endsWith(it) }
        ) return true
        known[host]?.let { (ok, at) -> if (System.currentTimeMillis() - at < 60_000) return ok }
        val ok = try {
            InetAddress.getAllByName(host).let { a -> a.isNotEmpty() && a.all { WebSearch.isLocal(it) } }
        } catch (e: Exception) {
            return true // not found: the request fails by itself, with its own message
        }
        known[host] = ok to System.currentTimeMillis()
        return ok
    }

    /** Throws when [u] is plain http outside the home network; [what] names it ("The Tiiny's address"). */
    fun check(u: URL, what: String) {
        if (!plainOk(u)) throw MediaException(
            "$what: plain http only goes inside your home network or the VPN, and ${u.host} is outside: use https:// " +
                "(or the VPN and the home address).",
        )
    }
}
