package app.tiinyremote

/** Code (5.8.22): which open files block screenshots — by name (.env, keys) or by what's in them (a token, a password). */
object SecretFiles {
    private val NAMES = Regex(
        "(?i)(^|/)(\\.env(\\..*)?|.*\\.(pem|key|p12|pfx|jks|keystore|ovpn)|id_(rsa|ed25519|ecdsa|dsa)(\\.pub)?|credentials(\\.json)?|" +
            "secrets?\\.(json|ya?ml|toml|txt)|\\.netrc|\\.npmrc|\\.pypirc|\\.git-credentials|local\\.properties|wg[^/]*\\.conf|.*service[-_]?account[^/]*\\.json)$",
    )
    private val CONTENT = Regex(
        "(?i)-----BEGIN [A-Z ]*PRIVATE KEY-----|\\bghp_[A-Za-z0-9]{20,}|\\bgithub_pat_[A-Za-z0-9_]{20,}|\\bsk-[A-Za-z0-9_-]{20,}|" +
            "\\bAKIA[0-9A-Z]{16}\\b|\\bxox[abp]-[A-Za-z0-9-]{10,}|\\btvly-[A-Za-z0-9]{10,}|" +
            // A quoted value of 8+ characters for a key, secret, token or password ("token": "…", API_KEY = "…").
            "(api[_-]?key|secret|token|passw(or)?d)[\"']?\\s*[:=]\\s*[\"'][^\"'\\s]{8,}[\"']|" +
            // A setting line (.env, YAML, INI, WireGuard's PrivateKey = …) with an unquoted value; not code that reads one
            // (password = input.value: a value with brackets, or one that goes on, doesn't count).
            // Only blanks before it, no line ends (5.9.1): with thousands of empty lines each began a search to the last of them.
            "(?m)^[ \\t]*(export[ \\t]+)?[\\w.-]*(key|token|secret|passw(or)?d)\\s*[:=]\\s*[^\\s\"'#()\\[\\]{}]{8,}\\s*$",
    )

    /** A name that's for secrets (.env, keys, credentials): not served to a previewed page, not pushed (5.8.22). */
    fun secretName(path: String): Boolean = NAMES.containsMatchIn(path.trim())

    /** Text that holds what looks like a key, a token or a password (5.8.157: also asked of a web search's query). */
    fun secretText(text: String): Boolean = CONTENT.containsMatchIn(text.take(200_000))

    fun looksSecret(path: String, text: String): Boolean = NAMES.containsMatchIn(path.trim()) || CONTENT.containsMatchIn(text.take(200_000))
}
