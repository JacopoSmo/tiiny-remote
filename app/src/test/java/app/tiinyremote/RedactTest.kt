package app.tiinyremote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared log keeps no secrets: each kind seen in the code's log lines. */
class RedactTest {
    private fun clean(s: String) = ApiLog.redact(s)

    @Test
    fun secretsLeave() {
        val cases = mapOf(
            """{"Password":"hunter2x"}""" to "hunter2x",
            """{"AUTH_KEY":"abcd1234"}""" to "abcd1234",
            """{"ntfy_token":"tk_ABCDEFG"}""" to "tk_ABCDEFG",
            """{"private_key":"zzzzqqqq"}""" to "zzzzqqqq",
            """{"sn":123456789}""" to "123456789",
            """{"attestation":{"a":"b1b2b3"}}""" to "b1b2b3",
            "Authorization: Basic dXNlcjpwYXNz" to "dXNlcjpwYXNz",
            "Authorization: Bearer abc" to "abc",
            "password=\"with space\"" to "with space",
            "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk\n-----END OPENSSH PRIVATE KEY-----" to "b3BlbnNzaC1rZXk",
            """{"token":"a\"b-secret"}""" to "b-secret",
            "mail to someone@example.com" to "someone@example.com",
        )
        for ((line, secret) in cases) assertFalse("$line -> ${clean(line)}", clean(line).contains(secret))
    }

    @Test
    fun ordinaryTextStays() {
        assertTrue(clean("Quality test: grading Code: 0 min 39 s, 2k characters, 629 tokens").contains("629 tokens"))
        assertTrue(clean("""{"max_tokens":3000}""").contains("3000"))
        // SSH algorithm names look like addresses but aren't; a real address still goes.
        val kex = clean("KEX: sntrup761x25519-sha512@openssh.com,curve25519-sha256@libssh.org, from jane.doe@openssh.com.example")
        assertTrue(kex.contains("sntrup761x25519-sha512@openssh.com") && kex.contains("curve25519-sha256@libssh.org"))
        assertTrue(!kex.contains("jane.doe"))
    }
}
