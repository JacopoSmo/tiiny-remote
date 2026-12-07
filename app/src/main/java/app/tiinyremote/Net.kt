package app.tiinyremote

import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Plain http only to private addresses (your home network, the VPN, or the network you're on): the Tiiny's API key, a
 * web search or anything else of yours sent unencrypted over the internet could be read on the way. https goes
 * anywhere. Pages the chat reads from the web over plain http (no key, nothing of yours) are the one exception
 * (WebSearch, public only). Names are looked up (a hostile network's DNS can't pass a public address off as
 * "tiiny.lan"); only "localhost" and .local (mDNS) names aren't.
 */
object Net {
    private val known = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    /** Whether [u] may be reached over plain http (always true for https). Off the main thread (it looks names up). */
    fun plainOk(u: URL): Boolean {
        if (!u.protocol.equals("http", true)) return true
        val host = u.host.trim('[', ']').lowercase()
        if (host.isBlank()) return false
        if (host == "localhost" || host.endsWith(".local")) return true
        known[host]?.let { (ok, at) -> if (System.currentTimeMillis() - at < 30_000) return ok }
        val addrs = try {
            InetAddress.getAllByName(host)
        } catch (e: Exception) {
            // Not found (VPN down, no network): nothing goes out; said as such (check), and not remembered.
            throw MediaException("Couldn't find ${u.host}: is the VPN on, or are you at home?")
        }
        val ok = addrs.isNotEmpty() && addrs.all { WebSearch.isLocal(it) }
        known[host] = ok to System.currentTimeMillis()
        return ok
    }

    /** Throws when [u] is plain http to a public address (or can't be found); [what] names it ("The Tiiny's address"). */
    fun check(u: URL, what: String) {
        if (!plainOk(u)) throw MediaException(
            "$what: plain http only goes to private addresses (your home network, the VPN), and ${u.host} isn't one: " +
                "use https://, or the VPN and the home address.",
        )
    }
}
