package app.tiinyremote

import android.util.Base64
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream

/** What the command printed, and why it failed (null when it worked). */
data class SshResult(
    val output: String,
    val error: String?,
)

/** Runs one command on the NAS over SSH with the saved username and password. */
object SshRunner {
    private val PQ_KEX = listOf("mlkem768x25519-sha256", "sntrup761x25519-sha512", "sntrup761x25519-sha512@openssh.com")

    /** The key exchange JSch reports for the connection being made ("kex: algorithm: …"), and the last one logged. */
    @Volatile private var kexSeen: String? = null
    private var lastKex: String? = null

    init {
        JSch.setLogger(object : com.jcraft.jsch.Logger {
            override fun isEnabled(level: Int) = level == com.jcraft.jsch.Logger.INFO
            override fun log(level: Int, message: String) {
                // Only this line is kept: nothing else of JSch's goes anywhere.
                if (message.startsWith("kex: algorithm:")) kexSeen = message.substringAfter(':').substringAfter(':').trim()
                // What each side offered, and what JSch left out (no secrets in these): why a classical one was taken.
                else if (message.startsWith("server proposal: KEX") || message.startsWith("client proposal: KEX") ||
                    message.startsWith("kex: server: ") || message.startsWith("kex: client: ") || "not available" in message)
                    ApiLog.add("Encryption: SSH to the NAS: $message", "Automate", isProblem = false)
            }
        })
    }

    /** The kind of a saved host key ("ssh-ed25519", "rsa-sha2-512"…): its name is the blob's first field. */
    private fun keyType(saved: String?): String? = runCatching {
        val b = Base64.decode(saved ?: return null, Base64.NO_WRAP)
        val n = java.nio.ByteBuffer.wrap(b, 0, 4).int
        String(b, 4, n, Charsets.US_ASCII).let { if (it == "ssh-rsa") "rsa-sha2-512,rsa-sha2-256,ssh-rsa" else it }
    }.getOrNull()

    /** One SSH run at a time: JSch's log (which key exchange was used) is shared by all of them. */
    @Synchronized
    fun run(s: AppSettings, store: Store, command: String, timeoutSec: Int = 90): SshResult {
        val jsch = JSch()
        jsch.hostKeyRepository = TrustOnFirstUse(store, "${s.nasHost.trim()}:${s.nasPort}")
        var session: Session? = null
        try {
            session = jsch.getSession(s.nasUser.trim(), s.nasHost.trim(), s.nasPort)
            session.setPassword(s.nasPassword)
            session.userInfo = PasswordInfo(s.nasPassword)
            // "yes" makes JSch refuse a host key that differs from the one saved on first use.
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
            // A quantum-safe key exchange first (ML-KEM-768 or NTRU Prime with X25519, OpenSSH 9.0 / 9.9 and newer),
            // the classical ones after it for older servers. Unknown ones JSch leaves out by itself.
            session.setConfig("kex", (PQ_KEX + JSch.getConfig("kex").split(',')).distinct().joinToString(","))
            kexSeen = null
            // The host key of the kind saved before is asked for first: a newer JSch preferring another kind
            // (ed25519 over RSA, say) would otherwise look like a changed NAS.
            keyType(store.hostKey("${s.nasHost.trim()}:${s.nasPort}"))?.let { t ->
                session.setConfig("server_host_key", (listOf(t) + JSch.getConfig("server_host_key").split(',')).distinct().joinToString(","))
            }
            session.timeout = 20_000
            session.connect(15_000)
            kexSeen?.let { k ->
                if (k != lastKex) {
                    lastKex = k
                    ApiLog.add("Encryption: SSH to the NAS: key exchange $k" + if (PQ_KEX.any { k.startsWith(it.substringBefore('@')) }) " (quantum-safe)" else " (classical: the NAS's SSH offers no post-quantum key exchange)", "Automate", isProblem = false)
                }
            }

            val ch = session.openChannel("exec") as ChannelExec
            val out = ByteArrayOutputStream()
            ch.setCommand(command)
            ch.setInputStream(null)
            ch.setOutputStream(out)
            ch.setErrStream(out)
            ch.connect(10_000)

            val deadline = System.currentTimeMillis() + timeoutSec * 1000L
            while (!ch.isClosed && System.currentTimeMillis() < deadline) Thread.sleep(250)
            val timedOut = !ch.isClosed
            val exit = if (timedOut) null else ch.exitStatus
            ch.disconnect()

            val text = out.toString("UTF-8").trim()
            return SshResult(
                output = text,
                error = when {
                    timedOut -> "No answer after $timeoutSec s. If \"tiiny login\" is waiting for input " +
                        "(first login), run it once in an SSH app."
                    exit != 0 && text.contains("command not found") ->
                        "The Tiiny CLI wasn't found on the NAS. Check the unlock command in Settings."
                    exit != 0 -> "The command ended with exit code $exit."
                    else -> null
                },
            )
        } catch (e: Exception) {
            return SshResult("", friendly(e))
        } finally {
            session?.disconnect()
        }
    }

    private fun friendly(e: Exception): String {
        val m = e.message ?: e.toString()
        val all = m + " " + (e.cause?.toString() ?: "")
        return when {
            all.contains("HostKey has been changed", true) ->
                "The NAS's SSH key differs from the one seen at the first connection. If you reset or " +
                    "reinstalled the NAS, tap \"Forget saved NAS key\" in Settings; otherwise don't connect."
            all.contains("refused", true) ->
                "Connection refused: SSH looks switched off on the NAS. Switch it on in the NAS's own settings " +
                    "(on a Ugreen NAS: Control Panel → Terminal), or check the port."
            all.contains("Auth fail", true) || all.contains("Auth cancel", true) ->
                "Login failed: check the NAS username and password (the local NAS admin account)."
            all.contains("timeout", true) || all.contains("timed out", true) ||
                all.contains("NoRouteToHost", true) || all.contains("unreachable", true) ->
                "The NAS doesn't answer: check its IP, and that you're on your home Wi-Fi or WireGuard."
            all.contains("UnknownHost", true) -> "Unknown NAS address: $m"
            else -> m
        }
    }

    /** "Password", "Passwort", "Mot de passe", "Contraseña", "Senha", "Wachtwoord", "密码"… */
    private val PASSWORD_WORDS = Regex("(?i)pass|mot de passe|contrase|senha|wachtwoord|parol|hasło|haslo|密码|密碼|パスワード|암호|비밀번호")

    private class PasswordInfo(private val pw: String) : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String = pw
        override fun promptPassword(message: String?): Boolean = true
        override fun promptPassphrase(message: String?): Boolean = false
        override fun promptYesNo(message: String?): Boolean = false
        override fun showMessage(message: String?) {}
        override fun promptKeyboardInteractive(
            destination: String?,
            name: String?,
            instruction: String?,
            prompt: Array<String>?,
            echo: BooleanArray?,
        ): Array<String> = Array(prompt?.size ?: 0) { i ->
            // Only a prompt that asks for the password gets it (not a code or a name a strange server asks for): a hidden
            // answer (echo off) whose prompt names a password in a common language.
            val p = prompt?.getOrNull(i).orEmpty()
            val hidden = echo?.getOrNull(i) != true
            if (hidden && PASSWORD_WORDS.containsMatchIn(p)) pw else ""
        }
    }

    /** Saves the NAS's host key the first time and refuses a different one afterwards. */
    private class TrustOnFirstUse(private val store: Store, private val id: String) : HostKeyRepository {
        override fun check(host: String?, key: ByteArray?): Int {
            if (key == null) return HostKeyRepository.NOT_INCLUDED
            val seen = Base64.encodeToString(key, Base64.NO_WRAP)
            val known = store.hostKey(id)
            return when {
                known == null -> {
                    store.setHostKey(id, seen)
                    // Its fingerprint in the log, to compare with the NAS (ssh-keygen -lf /etc/ssh/ssh_host_*.pub).
                    val fp = Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(key), Base64.NO_WRAP or Base64.NO_PADDING)
                    ApiLog.add("SSH: the NAS's key saved at the first connection (SHA256:$fp)", "Unlock", isProblem = false)
                    HostKeyRepository.OK
                }
                known == seen -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "tiiny-remote"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }
}
