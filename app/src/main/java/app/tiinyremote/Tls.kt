package app.tiinyremote

import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory

/**
 * Encrypted links with a quantum-safe key exchange (X25519MLKEM768: ML-KEM-768 together with X25519, safe as long as
 * either holds). Android's own TLS doesn't offer it yet, so the app brings Conscrypt (Google's TLS library, the same
 * one Android uses) in a newer version and uses it for its own connections: the NAS agent, email, the web. The
 * certificates are still checked by Android's trust store (or the pinned certificate); only the key exchange changes.
 * A server that doesn't know ML-KEM gets X25519 as before. If the library can't load, Android's own TLS is used.
 */
object Tls {
    /** An address written out (IPv4 or IPv6), which isn't sent as the server's name. */
    private val LITERAL = Regex("^[0-9.]+$|:")

    /** Set at the start when the last one ended while the library loaded: this start does without it everywhere. */
    @Volatile var skip = false

    private val provider: java.security.Provider? by lazy {
        if (skip) null else runCatching { org.conscrypt.Conscrypt.newProvider() }
            .onFailure { ApiLog.add("Encryption: the quantum-safe TLS library didn't load (${it.message}); Android's own TLS is used", "Automate", isProblem = true) }
            .getOrNull()
    }

    /** Android's trust managers: its certificate store and the app's network security config, as before. */
    private fun systemTrust(): Array<TrustManager> =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }.trustManagers

    /** A TLS context with [trust] (null: Android's trust store), quantum-safe where the library loaded. */
    fun context(trust: Array<TrustManager>? = null): SSLContext {
        val p = provider
        val ctx = if (p != null) SSLContext.getInstance("TLS", p) else SSLContext.getInstance("TLS")
        ctx.init(null, trust ?: systemTrust(), null)
        return ctx
    }

    /** A socket factory from [context] that asks for ML-KEM first and notes which key exchange each server took. */
    fun factory(trust: Array<TrustManager>? = null, label: String? = null): SSLSocketFactory =
        Recording(context(trust).socketFactory, provider != null, label)

    /** The same factory again for the same pinned key ([key]): one TLS context, so sessions are resumed. */
    private val cached = java.util.concurrent.ConcurrentHashMap<String, SSLSocketFactory>()

    fun factoryFor(key: String, trust: TrustManager, label: String): SSLSocketFactory =
        cached.getOrPut(key) { factory(arrayOf(trust), label) }

    /**
     * A pin forgotten: its context goes, and with it the sessions it could resume; the HTTP client keeps pooled
     * connections per socket factory, so the next contact makes a new connection and a full handshake (and pins).
     */
    fun forget(key: String) {
        cached.remove(key)
    }

    /** Once at start: the app's https connections (web, GitHub, SearXNG over https) use it too. */
    fun install() {
        runCatching { HttpsURLConnection.setDefaultSSLSocketFactory(factory()) }
            .onFailure { ApiLog.add("Encryption: couldn't set the quantum-safe TLS as default (${it.message})", "Automate", isProblem = true) }
    }

    /** Which key exchange each server took last ("X25519MLKEM768", "X25519"…), by host. */
    private val seen = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun groupOf(host: String, port: Int): String? = seen["${host.lowercase()}:$port"]

    /** "quantum-safe (X25519MLKEM768)" or "classical (X25519): the other side doesn't offer ML-KEM yet". */
    fun describe(group: String?): String = when {
        group == null -> "key exchange not known"
        group.contains("MLKEM", true) -> "quantum-safe ($group)"
        else -> "classical ($group): the other side doesn't offer ML-KEM yet"
    }

    private fun note(host: String, group: String?, label: String?) {
        val g = group ?: return
        val before = seen.put(host.lowercase(), g)
        // Once, and again only when it changes or has left the log (not at every app start).
        val line = "Encryption: ${label ?: host}: key exchange "
        if (before != g && LogKeep.changed("tls:${host.lowercase()}", g.hashCode(), line)) ApiLog.add(line + describe(g), tagFor(host, label), isProblem = false)
    }

    /** The log's tag (5.8.22): web pages under Search, GitHub under Code, the NAS, email and calendars under Automate. */
    private fun tagFor(host: String, label: String?): String {
        val h = host.lowercase().substringBefore(':')
        return when {
            label != null -> "Automate"
            h.endsWith("github.com") || h.endsWith("githubusercontent.com") -> "Code"
            h.startsWith("calendar.") || h.contains("imap") || h.contains("smtp") -> "Automate"
            else -> "Search"
        }
    }

    private class Recording(val base: SSLSocketFactory, val conscrypt: Boolean, val label: String?) : SSLSocketFactory() {
        private fun prep(s: Socket, host: String?): Socket {
            val ssl = s as? SSLSocket ?: return s
            if (conscrypt && org.conscrypt.Conscrypt.isConscrypt(ssl)) {
                // ML-KEM comes first by itself (Conscrypt 2.7 on). The server's name (SNI) set as well, never an address
                // (harmless where the library already has it).
                if (host != null && !LITERAL.containsMatchIn(host)) runCatching { org.conscrypt.Conscrypt.setHostname(ssl, host) }
                // By address and port, worked out once connected (email makes its socket before it connects): Proton's
                // Bridge and the agent share the NAS's address.
                ssl.addHandshakeCompletedListener { ev ->
                    val h = (host ?: ev.session?.peerHost ?: ev.socket.inetAddress?.hostAddress ?: "?") + ":" + ev.socket.port
                    note(h, runCatching { org.conscrypt.Conscrypt.getGroupName(ev.socket) }.getOrNull(), label)
                }
            }
            return ssl
        }

        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket = prep(base.createSocket(s, host, port, autoClose), host)
        override fun createSocket(host: String, port: Int): Socket = prep(base.createSocket(host, port), host)
        override fun createSocket(host: String, port: Int, la: InetAddress, lp: Int): Socket = prep(base.createSocket(host, port, la, lp), host)
        override fun createSocket(a: InetAddress, port: Int): Socket = prep(base.createSocket(a, port), a.hostAddress)
        override fun createSocket(a: InetAddress, port: Int, la: InetAddress, lp: Int): Socket = prep(base.createSocket(a, port, la, lp), a.hostAddress)
        override fun createSocket(): Socket = prep(base.createSocket(), null)
        override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
    }
}
