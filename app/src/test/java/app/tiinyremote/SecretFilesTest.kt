package app.tiinyremote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Code blocks screenshots only for files that look secret (5.8.22). */
class SecretFilesTest {
    @Test
    fun byName() {
        assertTrue(SecretFiles.looksSecret(".env", ""))
        assertTrue(SecretFiles.looksSecret("config/.env.local", ""))
        assertTrue(SecretFiles.looksSecret("keys/server.pem", ""))
        assertTrue(SecretFiles.looksSecret("id_ed25519", ""))
        assertFalse(SecretFiles.looksSecret("index.html", "<h1>Hello</h1>"))
        assertFalse(SecretFiles.looksSecret("keyboard.js", "const keys = []"))
    }

    @Test
    fun byContent() {
        assertTrue(SecretFiles.looksSecret("app.py", "API_KEY = \"abcd1234efgh5678\""))
        assertTrue(SecretFiles.looksSecret("a.txt", "-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertTrue(SecretFiles.looksSecret("a.txt", "ghp_" + "a".repeat(36)))
        assertFalse(SecretFiles.looksSecret("a.js", "const password = input.value;"))
        assertFalse(SecretFiles.looksSecret("README.md", "Set your token in Settings."))
    }
}
