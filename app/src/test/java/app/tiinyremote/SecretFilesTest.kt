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
        assertTrue(SecretFiles.looksSecret("wg0.conf", ""))
        assertTrue(SecretFiles.looksSecret("server.cfg", "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\n"))
        assertTrue(SecretFiles.looksSecret("config.yml", "db:\n  password: hunter2xyz\n"))
        assertFalse(SecretFiles.looksSecret("app.py", "password = request.form[\"pw\"]\n"))
    }
}
