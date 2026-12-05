package app.tiinyremote

import com.jcraft.jsch.JSch
import org.junit.Test

/** What JSch can offer for the key exchange with Bouncy Castle on board (the app's SSH unlock). */
class SshKexTest {
    @Test
    fun postQuantumKexAvailable() {
        val out = StringBuilder()
        fun println(x: String) { out.append(x).append(" || ") }
        println("JSCH kex default: " + JSch.getConfig("kex"))
        println("JSCH CheckKexes: " + JSch.getConfig("CheckKexes"))
        for (k in listOf("mlkem768x25519-sha256", "sntrup761x25519-sha512", "sntrup761x25519-sha512@openssh.com", "mlkem768", "sntrup761", "xdh", "curve25519-sha256")) {
            val cls = JSch.getConfig(k)
            val ok = runCatching { Class.forName(cls).getDeclaredConstructor().newInstance() }
            println("JSCH $k -> $cls : " + (ok.exceptionOrNull()?.toString() ?: "loads"))
        }
        throw AssertionError("REPORT " + out)
    }
}
