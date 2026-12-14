package app.tiinyremote

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * "The NAS has moved" (5.8.33): when the NAS agent's address changes to another host, everything else the app reaches
 * at the old host can move with it in one step: SearXNG, ntfy, the NAS login for unlocking, and a mailbox that runs
 * on the NAS (a mail bridge). Only the host is exchanged; scheme, port and path stay as they are. Only an entry at
 * exactly the old host is offered: a mailbox at imap.gmail.com, or a SearXNG on another machine, is never touched.
 */
object Moved {
    /** One entry that can move: [key] says which ("searx", "nasHost", "ntfy", "mail:<index>"). */
    class Entry(val key: String, val label: String, val old: String, val new: String)

    /** The host of an address as typed: "http://192.168.3.194:8888/x" and "192.168.3.194:22" both give 192.168.3.194. */
    fun hostOf(value: String): String =
        value.trim().substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').let { h ->
            if (h.startsWith("[")) h.substringBefore(']') + "]" else h.substringBefore(':')
        }.lowercase()

    /** [value] with its host exchanged, everything around it kept; unchanged when its host isn't [old]. */
    fun swapHost(value: String, old: String, new: String): String {
        if (old.isBlank() || new.isBlank() || hostOf(value) != old.lowercase()) return value
        val scheme = if ("://" in value) value.substringBefore("://") + "://" else ""
        val rest = value.trim().removePrefix(scheme)
        val at = rest.substringBefore('/').lastIndexOf('@').let { if (it >= 0) it + 1 else 0 }
        return scheme + rest.substring(0, at) + new + rest.substring(at + old.length)
    }

    /** What can move from [oldHost] to [newHost]; empty when nothing else lives at the old host. */
    fun plan(oldHost: String, newHost: String, s: AppSettings, c: Connectors): List<Entry> {
        val old = oldHost.lowercase()
        if (old.isBlank() || newHost.isBlank() || old == newHost.lowercase()) return emptyList()
        fun entry(key: String, label: String, value: String) =
            if (value.isNotBlank() && hostOf(value) == old) Entry(key, label, value.trim(), swapHost(value.trim(), old, newHost)) else null
        return listOfNotNull(
            entry("searx", "SearXNG (web search)", s.searxUrl),
            entry("nasHost", "NAS login (unlocking)", s.nasHost),
            entry("ntfy", "ntfy (notices)", c.ntfyUrl),
        ) + c.mail.mapIndexedNotNull { i, m -> entry("mail:$i", "Email ${m.user.substringAfter('@').ifBlank { "account ${i + 1}" }} (on the NAS)", m.host) }
    }

    fun connectors(c: Connectors, chosen: List<Entry>): Connectors = c.copy(
        ntfyUrl = chosen.firstOrNull { it.key == "ntfy" }?.new ?: c.ntfyUrl,
        mail = c.mail.mapIndexed { i, m -> chosen.firstOrNull { it.key == "mail:$i" }?.let { m.copy(host = it.new, ok = false) } ?: m },
    )

    fun settings(s: AppSettings, chosen: List<Entry>): AppSettings = s.copy(
        searxUrl = chosen.firstOrNull { it.key == "searx" }?.new ?: s.searxUrl,
        nasHost = chosen.firstOrNull { it.key == "nasHost" }?.new ?: s.nasHost,
    )

    /** A change to the app's settings asked for from a page that doesn't hold them: the app's root applies it. */
    val settingsAsk = MutableStateFlow<((AppSettings) -> AppSettings)?>(null)

    /**
     * The Tiiny's second address in the first one's network (the same last number), or null when that isn't called for.
     * Only right after a move (5.8.38): the first address is being changed to another network than the saved one
     * ([was]) and the second still sits in that old network. Two addresses in two networks are otherwise as they
     * should be (Wi-Fi and cable behind two routers): 5.8.33 offered to "move" such a second address every time.
     */
    fun altInNewNet(url: String, alt: String, was: String): String? {
        val a = hostOf(url).split('.')
        val b = hostOf(alt).split('.')
        val w = hostOf(was).split('.')
        if (a.size != 4 || b.size != 4 || w.size != 4 || (a + b + w).any { it.toIntOrNull() == null }) return null
        if (a.take(3) == b.take(3)) return null
        if (w.take(3) == a.take(3) || w.take(3) != b.take(3)) return null
        val moved = (a.take(3) + b[3]).joinToString(".")
        return if (moved == hostOf(url)) null else swapHost(alt, hostOf(alt), moved)
    }
}
