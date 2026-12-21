package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL

/**
 * Controls the official WireGuard app's tunnels through the intents it offers to other apps
 * (SET_TUNNEL_UP / SET_TUNNEL_DOWN with the tunnel's name). WireGuard only obeys when
 * "Allow remote control apps" is on in its settings, and it gives no answer, so callers check
 * afterwards whether a VPN came up or went down.
 */
object Vpn {
    const val PACKAGE = "com.wireguard.android"
    const val PERMISSION = "com.wireguard.android.permission.CONTROL_TUNNELS"

    fun installed(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun permitted(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun setTunnel(ctx: Context, tunnel: String, up: Boolean) {
        val action = if (up) "com.wireguard.android.action.SET_TUNNEL_UP" else "com.wireguard.android.action.SET_TUNNEL_DOWN"
        val intent = Intent(action)
            .setPackage(PACKAGE)
            .putExtra("tunnel", tunnel.trim())
            // Deliver promptly even when Android has put WireGuard to sleep in the background.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        ctx.sendBroadcast(intent)
    }

    fun openApp(ctx: Context) {
        ctx.packageManager.getLaunchIntentForPackage(PACKAGE)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(it)
        }
    }

    /**
     * The addresses of every VPN on the phone right now ("10.8.0.3"…). Android runs one VPN at a time, so this tells
     * WireGuard from another app's VPN (DuckDuckGo's App Tracking Protection, say) once WireGuard's address is known.
     */
    @Suppress("DEPRECATION")
    fun addresses(ctx: Context): Set<String> {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return emptySet()
        return cm.allNetworks.filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
            .flatMap { n -> cm.getLinkProperties(n)?.linkAddresses.orEmpty().mapNotNull { it.address?.hostAddress?.substringBefore('%') } }
            .toSet()
    }

    /**
     * Is WireGuard on: a VPN with WireGuard's address ([own]); while that isn't known yet, any VPN except one already
     * found not to be WireGuard ([others]: it stayed when WireGuard was asked to go off).
     */
    fun wireGuardOn(ctx: Context, own: Set<String>, others: Set<String> = emptySet()): Boolean {
        val now = addresses(ctx)
        return if (own.isNotEmpty()) now.any { it in own } else now.isNotEmpty() && !now.all { it in others } || (now.isEmpty() && active(ctx))
    }

    /** Is any VPN active on the phone right now (WireGuard's or another one)? */
    @Suppress("DEPRECATION")
    fun active(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    /**
     * Is the phone on the Tiiny's home network? True when a Wi-Fi (or Ethernet) network the phone is on has the
     * Tiiny's address in its range (e.g. phone 192.168.3.140/24, Tiiny 192.168.3.143). Works with the VPN on and
     * needs no location permission. Null when it can't tell (the Tiiny address is a name, not an IP).
     */
    fun onHomeNetwork(ctx: Context, tiinyUrl: String, alt: String = ""): Boolean? = when (homeSeen(ctx, tiinyUrl, alt)) {
        HomeSeen.KNOWN -> true
        HomeSeen.NOT_THERE, HomeSeen.DENIED -> false
        // A Wi-Fi with home's addresses that isn't known (5.8.31): not taken as home until you say so, so the VPN is
        // left as it is meanwhile.
        HomeSeen.ASK, HomeSeen.CANT_TELL -> null
    }

    /** What the Wi-Fi the phone is on is, seen from the Tiiny's address. */
    enum class HomeSeen { NOT_THERE, KNOWN, ASK, DENIED, CANT_TELL }

    /**
     * The address range alone doesn't make a Wi-Fi home (5.8.31): a hotel's or a café's can have the same one, and
     * there the app switched WireGuard off ("VPN off at home") and sent the Tiiny's key to whatever device had the
     * Tiiny's address. Once a home network is remembered ([rememberHome]), another network with the same range is
     * asked about once (ASK), and until you answer nothing is sent there. No network remembered yet (a fresh setup):
     * the range decides, as before, and the first answer from the Tiiny remembers the network.
     */
    fun homeSeen(ctx: Context, tiinyUrl: String, alt: String = ""): HomeSeen {
        val link = homeLink(ctx, tiinyUrl, alt) ?: return HomeSeen.CANT_TELL
        val lp = link.orElse(null) ?: return HomeSeen.NOT_THERE
        val p = marks(ctx)
        val known = p.getStringSet("marks", emptySet())!!
        if (known.isEmpty()) return HomeSeen.KNOWN
        val mark = markOf(lp)
        return when {
            mark in known -> HomeSeen.KNOWN
            mark in p.getStringSet("not_home", emptySet())!! -> HomeSeen.DENIED
            else -> HomeSeen.ASK
        }
    }

    /** Your answer to "Is this home?" for the Wi-Fi the phone is on now: remembered either way, so it's asked once. */
    fun answerHome(ctx: Context, tiinyUrl: String, home: Boolean) {
        val lp = runCatching { homeLink(ctx, tiinyUrl)?.orElse(null) }.getOrNull() ?: return
        val mark = markOf(lp)
        val p = marks(ctx)
        if (home) {
            // Your word, so also with a VPN on (rememberHome, which learns by itself, never does then).
            val next = (p.getString("order", "").orEmpty().split(',').filter { it.isNotBlank() } - mark + mark).takeLast(4)
            p.edit().putString("order", next.joinToString(",")).putStringSet("marks", next.toSet())
                .putStringSet("not_home", p.getStringSet("not_home", emptySet())!! - mark).apply()
            ApiLog.add("This Wi-Fi is now remembered as home (you said so)", "VPN")
        } else {
            // The newest twelve, by an order kept beside the set (5.8.84): a set has none, so which twelve stayed was chance.
            val next = keepNewest(p.getString("not_home_order", "").orEmpty().split(',').filter { it.isNotBlank() }, p.getStringSet("not_home", emptySet())!!, mark, 12)
            p.edit().putStringSet("not_home", next.toSet()).putString("not_home_order", next.joinToString(",")).apply()
            ApiLog.add("This Wi-Fi has your home's addresses but isn't home (you said so): nothing is sent to the Tiiny's address here", "VPN")
        }
    }

    /**
     * The Wi-Fi or Ethernet network with the Tiiny's address in its range: there, not there, or null (can't tell).
     * [alt]: the Tiiny's second address (5.8.38). A home where Wi-Fi and cable are two networks (a Wi-Fi router of
     * its own behind the firewall) has the phone on the Wi-Fi's range and the Tiiny's first address on the cable's:
     * the app said "Away" at home. A network with either address in its range is looked at; whether it is home is
     * still decided by its mark and your answer, as for the first address.
     */
    @Suppress("DEPRECATION")
    private fun homeLink(ctx: Context, tiinyUrl: String, alt: String = ""): java.util.Optional<android.net.LinkProperties>? {
        val targets = listOf(tiinyUrl, alt).filter { it.isNotBlank() }.mapNotNull { u ->
            val host = try {
                URL(TiinyApi.normalize(u)).host
            } catch (e: Exception) {
                return@mapNotNull null
            }
            // A number of either kind (5.8.85: an IPv6 address was never looked at, so the look-alike Wi-Fi question was
            // skipped for a Tiiny reached by one). A name is no target here: HomeGuard looks it up first.
            val h = host.trim('[', ']').substringBefore('%')
            if (Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(h) || (':' in h && Regex("[0-9A-Fa-f:.]+").matches(h))) runCatching { InetAddress.getByName(h) }.getOrNull() else null
        }
        if (targets.isEmpty()) return null
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            ) continue
            val lp = cm.getLinkProperties(n) ?: continue
            for (la in lp.linkAddresses) {
                if (targets.any { samePrefix(la.address.address, it.address, la.prefixLength) }) return java.util.Optional.of(lp)
            }
        }
        return java.util.Optional.empty()
    }

    /**
     * What tells this network from another with the same address range (5.8.28), as far as Android says it without
     * the location permission: the router's addresses (its IPv6 one is its own, where the network has IPv6), the
     * name servers, the network's domain and the home-only IPv6 range. Addresses the provider hands out and changes
     * are left out. A hash, so nothing about the network is kept in the clear.
     *
     * It tells networks apart that share a range by chance (a hotel's 192.168.1.x). It doesn't stop someone who sets
     * a network up to look like yours on purpose: for that there is the NAS agent's pinned certificate ([MainViewModel.homeProved]).
     */
    private fun markOf(lp: android.net.LinkProperties): String {
        fun local(a: InetAddress) = a is Inet4Address || a.isLinkLocalAddress || (a.address.size == 16 && (a.address[0].toInt() and 0xFE) == 0xFC)
        val gateways = lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }.filter { !it.isAnyLocalAddress && local(it) }.map { it.hostAddress.orEmpty().substringBefore('%') }
        val dns = lp.dnsServers.filter(::local).map { it.hostAddress.orEmpty().substringBefore('%') }
        val ranges = lp.linkAddresses.filter { it.address is Inet4Address || (it.address.address.size == 16 && (it.address.address[0].toInt() and 0xFE) == 0xFC) }.map { la ->
            // The range, not the phone's own address in it (that one changes).
            val b = la.address.address
            val keep = la.prefixLength
            b.mapIndexed { i, x -> val bits = (keep - i * 8).coerceIn(0, 8); (x.toInt() and 0xFF) and (0xFF shl (8 - bits) and 0xFF) }.joinToString(".") + "/" + keep
        }
        val text = listOf("gw" to gateways, "dns" to dns, "net" to ranges, "dom" to listOf(lp.domains.orEmpty().lowercase()))
            .joinToString(";") { (k, v) -> k + "=" + v.sorted().distinct().joinToString(",") }
        return java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun marks(ctx: Context) = ctx.getSharedPreferences("home_marks", Context.MODE_PRIVATE)

    /** This network is remembered as home (learnt where the Tiiny answered with your key, or where you unlocked by hand). */
    fun homeKnown(ctx: Context, tiinyUrl: String, alt: String = ""): Boolean {
        val lp = homeLink(ctx, tiinyUrl, alt)?.orElse(null) ?: return false
        return marks(ctx).getStringSet("marks", emptySet())!!.contains(markOf(lp))
    }

    /** Remembers the network the phone is on now as home; the last four are kept (a new router, a second home). */
    fun rememberHome(ctx: Context, tiinyUrl: String, alt: String = "") {
        // Never with a VPN on: the Tiiny may have answered through the tunnel, and the Wi-Fi the phone is on (a hotel's
        // with the same range) would be remembered as home.
        if (active(ctx)) return
        val lp = runCatching { homeLink(ctx, tiinyUrl, alt)?.orElse(null) }.getOrNull() ?: return
        val mark = markOf(lp)
        val p = marks(ctx)
        val order = p.getString("order", "").orEmpty().split(',').filter { it.isNotBlank() }
        if (order.lastOrNull() == mark) return
        val next = (order - mark + mark).takeLast(4)
        p.edit().putString("order", next.joinToString(",")).putStringSet("marks", next.toSet()).apply()
        if (mark !in order) ApiLog.add("Unlocking by itself: this network is now remembered as home", "Unlock")
    }

    /** Takes back a "No" to "Is this home?" for every network (Settings changed, or asked again by hand). */
    fun forgetNotHome(ctx: Context) = marks(ctx).edit().remove("not_home").remove("not_home_order").apply()

    /** Settings changed to another Tiiny address: what was learnt for the old one goes. */
    fun forgetHome(ctx: Context) = marks(ctx).edit().clear().apply()

    /**
     * Do two addresses of the same kind (both IPv4, or both IPv6) share their first [prefix] bits? Pure, so it can be
     * tested. Different kinds, or a prefix of 0 or beyond the address, never match.
     */
    internal fun samePrefix(a: ByteArray, b: ByteArray, prefix: Int): Boolean {
        if (a.size != b.size || prefix !in 1..a.size * 8) return false
        var bits = prefix
        for (i in a.indices) {
            if (bits <= 0) break
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((a[i].toInt() and mask) != (b[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }

    /** Brings Tiiny Remote back to the front after WireGuard was opened to wake it. */
    fun backToApp(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        } catch (e: Exception) {
        }
    }
}

/**
 * [add] put last into a kept list of at most [max]: [order] says which came when (oldest first); what is in [had]
 * but not in the order (kept before there was one) counts as oldest. The oldest go first.
 */
internal fun keepNewest(order: List<String>, had: Set<String>, add: String, max: Int): List<String> {
    val known = order.filter { it in had }.distinct()
    return ((had - known.toSet()).sorted() + known - add + add).takeLast(max)
}
