package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The look-alike Wi-Fi (5.8.31): before a request with the Tiiny's key goes to the Tiiny's address, the Wi-Fi the phone
 * is on is checked. One that has home's address range but isn't the network remembered as home gets nothing until you
 * have answered "Is this home?" (asked once per network, on any page). See [Vpn.homeSeen].
 */
object HomeGuard {
    @Volatile var app: Context? = null

    /** The address the open question is about; null: nothing to ask. The app's root shows the question. */
    val asking = MutableStateFlow<String?>(null)

    const val ASK = "Not sent: this Wi-Fi uses your home's addresses but isn't known as home. Answer the question on the screen (\"Is this home?\") first."
    const val DENIED = "Not sent: this Wi-Fi uses your home's addresses, and you said it isn't home. The Tiiny can't be reached from here; at home, or on another network with the VPN, it works again."

    @Volatile private var cached: Triple<String, Long, Vpn.HomeSeen>? = null

    /** null: go ahead; else why this request isn't sent. Cheap: the answer is kept for 3 seconds per address. */
    fun refusal(url: java.net.URL): String? {
        val ctx = app ?: return null
        // An address given as a name (tiiny.lan, tiiny.local) is looked up and checked by the number it stands for
        // (5.8.77: only numbers were checked, so a name went out unasked on a look-alike Wi-Fi). A name that can't be
        // looked up isn't reached either.
        val host = numberOf(url.host ?: return null) ?: return null
        val now = System.currentTimeMillis()
        val seen = cached?.takeIf { it.first == host && now - it.second < 3000 }?.third
            ?: runCatching { Vpn.homeSeen(ctx, "http://$host") }.getOrDefault(Vpn.HomeSeen.CANT_TELL).also { cached = Triple(host, now, it) }
        return when (seen) {
            Vpn.HomeSeen.ASK -> { asking.value = "http://$host"; ASK }
            Vpn.HomeSeen.DENIED -> DENIED
            else -> null
        }
    }

    private val numbers = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, Long>>()

    /** [host] as an IPv4 number: itself when it is one, else what the name stands for now (kept 30 s); null: none. */
    internal fun numberOf(host: String): String? {
        val h = host.trim('[', ']')
        if (LITERAL.matches(h)) return h
        if (h.isBlank() || ':' in h) return null
        val now = System.currentTimeMillis()
        numbers[h.lowercase()]?.let { (n, at) -> if (now - at < 30_000) return n }
        val n = runCatching { java.net.InetAddress.getAllByName(h).firstOrNull { it is java.net.Inet4Address }?.hostAddress }.getOrNull()
        numbers[h.lowercase()] = n to now
        return n
    }

    private val LITERAL = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    fun answer(home: Boolean) {
        val ctx = app ?: return
        val url = asking.value ?: return
        Vpn.answerHome(ctx, url, home)
        cached = null
        asking.value = null
    }
}
