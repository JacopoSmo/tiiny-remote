package app.tiinyremote

/** Code (5.8.22): which open files block screenshots — by name (.env, keys) or by what's in them (a token, a password). */
object SecretFiles {
    private val NAMES = Regex("(?i)(^|/)(\\.env(\\..*)?|.*\\.(pem|key|p12|pfx|jks|keystore)|id_(rsa|ed25519|ecdsa|dsa)(\\.pub)?|credentials(\\.json)?|secrets?\\.(json|ya?ml|toml|txt)|\\.netrc|\\.npmrc|\\.pypirc)$")
    private val CONTENT = Regex(
        "(?i)-----BEGIN [A-Z ]*PRIVATE KEY-----|\\bghp_[A-Za-z0-9]{20,}|\\bgithub_pat_[A-Za-z0-9_]{20,}|\\bsk-[A-Za-z0-9_-]{20,}|" +
            "\\bAKIA[0-9A-Z]{16}\\b|\\bxox[abp]-[A-Za-z0-9-]{10,}|\\btvly-[A-Za-z0-9]{10,}|" +
            // A quoted value of 8+ characters for a key, secret, token or password ("token": "…", API_KEY = "…"), or an
            // .env-style line (API_KEY=…); not code that reads one (password = input.value).
            "(api[_-]?key|secret|token|passw(or)?d)[\"']?\\s*[:=]\\s*[\"'][^\"'\\s]{8,}[\"']|" +
            "(?m)^\\s*(export\\s+)?[A-Z0-9_]*(KEY|TOKEN|SECRET|PASSWORD)=[^\\s]{8,}",
    )

    fun looksSecret(path: String, text: String): Boolean = NAMES.containsMatchIn(path.trim()) || CONTENT.containsMatchIn(text.take(200_000))
}
