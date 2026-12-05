package app.tiinyremote

import com.jcraft.jsch.JSch
import org.junit.Assert.assertTrue
import org.junit.Test

/** The quantum-safe SSH key exchanges have what they need (Bouncy Castle's ML-KEM and NTRU Prime) for the SSH unlock. */
class SshKexTest {
    @Test
    fun postQuantumKemsLoad() {
        for (k in listOf("mlkem768", "sntrup761")) {
            val cls = JSch.getConfig(k)
            assertTrue("$k ($cls) doesn't load", runCatching { Class.forName(cls).getDeclaredConstructor().newInstance() }.isSuccess)
        }
        assertTrue(JSch.getConfig("CheckKexes").contains("sntrup761x25519-sha512@openssh.com"))
    }
}
