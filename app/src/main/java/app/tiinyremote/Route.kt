package app.tiinyremote

import java.net.URL

/**
 * The Tiiny over Tailscale (5.8.136). Through WireGuard the phone is inside the home network and the Tiiny keeps its
 * address; through Tailscale the Tiiny is reached at its Tailscale address only (proved on 28 Dec 2026: it answers
 * there with its usual API, plain http, the usual port). The saved addresses stay as they are: they are also what the
 * NAS is told and what makes a Wi-Fi "home". So while the route is on, a request to one of the Tiiny's saved addresses
 * is sent to its Tailscale address instead, here, in the one place every connection to the Tiiny is opened
 * ([Direct.open]) and where the live channels name their host.
 *
 * On only while the Tailscale app's VPN is on on the phone, the phone isn't on the home network, WireGuard isn't the
 * VPN that is on, and the Tiiny has told its Tailscale address ([MainViewModel.updateVpnStatus]). The NAS agent isn't
 * in the Tailscale network and is not routed.
 */
object Route {
    /** The Tiiny's saved hosts and its Tailscale address; null: the route is off. */
    @Volatile private var over: Pair<Set<String>, String>? = null

    val on: Boolean get() = over != null

    /** Sets or clears the route. True when that changed something. Only an address in Tailscale's own range is taken. */
    fun set(homeHosts: Set<String>, address: String?): Boolean {
        val next = address?.takeIf { Tailscale.ownRange(it) && homeHosts.isNotEmpty() }?.let { homeHosts.map { h -> h.trim('[', ']').lowercase() }.toSet() to it }
        val changed = next != over
        over = next
        return changed
    }

    /** The host to connect to for [host]: the Tiiny's Tailscale address while the route is on and [host] is the Tiiny's. */
    fun host(host: String): String = over?.takeIf { host.trim('[', ']').lowercase() in it.first }?.second ?: host

    /** The same for a whole address; the port and the path stay. */
    fun url(u: URL): URL = host(u.host).let { h -> if (h == u.host) u else URL(u.protocol, h, u.port, u.file) }
}
