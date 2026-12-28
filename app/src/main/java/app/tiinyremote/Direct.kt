package app.tiinyremote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.ConcurrentHashMap

/**
 * The Tiiny over the Wi-Fi itself, past a VPN (5.8.44). At home with WireGuard still on, the Tiiny's Wi-Fi address
 * can lie behind a router of its own that the tunnel doesn't reach (15 Dec: its cable was out, the app tried the
 * Wi-Fi address five times in an hour through the tunnel and timed out each time; the PC beside it got through).
 * Android lets an app send over a chosen network. Used only for an address that didn't answer the usual way and
 * does answer this way ([MainViewModel.otherWay]); every other request goes as before. The look-alike Wi-Fi check
 * ([HomeGuard]) stays in front of it, and unlocking through "WireGuard" doesn't count while this is in use.
 */
object Direct {
    @Volatile var app: Context? = null

    private val hosts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun uses(host: String?): Boolean = host != null && host in hosts

    fun set(host: String, on: Boolean) { if (on) hosts += host else hosts -= host }

    fun clear() = hosts.clear()

    /** The Wi-Fi or cable network (not a VPN) with [host] in its range, while a VPN is on; else null. */
    fun network(host: String): Network? {
        val ctx = app ?: return null
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)) return null
        val target = runCatching { InetAddress.getByName(host) as? Inet4Address }.getOrNull() ?: return null
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val all = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
        if (all.none { it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }) return null
        for ((n, caps) in all) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            if (lp.linkAddresses.any { la -> (la.address as? Inet4Address)?.let { sameRange(it, target, la.prefixLength) } == true }) return n
        }
        return null
    }

    /** Pure, so it can be tested: the first [prefix] bits of both addresses are the same. */
    fun sameRange(a: Inet4Address, b: Inet4Address, prefix: Int): Boolean {
        if (prefix !in 1..32) return false
        val x = a.address
        val y = b.address
        var bits = prefix
        for (i in 0 until 4) {
            if (bits <= 0) break
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((x[i].toInt() and mask) != (y[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }

    /**
     * A connection to [u]: over the Wi-Fi itself when its address is marked so and that Wi-Fi is there, else as usual.
     * While the Tiiny is reached over Tailscale ([Route], 5.8.136) its address is exchanged for its Tailscale one first.
     */
    fun open(u: URL): URLConnection = Route.url(u).let { r -> (if (uses(r.host)) network(r.host) else null)?.openConnection(r) ?: r.openConnection() }

    /** The same for a plain socket, before it connects. */
    fun bind(s: Socket, host: String) {
        if (uses(host)) network(host)?.bindSocket(s)
    }
}
