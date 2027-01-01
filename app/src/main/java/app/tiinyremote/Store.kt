package app.tiinyremote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Runs `tiiny login` on the NAS. The PATH line covers a session that hasn't read ~/.profile. */
const val DEFAULT_UNLOCK_COMMAND =
    ". ~/.profile >/dev/null 2>&1; export PATH=\"\$HOME/.local/bin:\$PATH\"; tiiny login"

data class AppSettings(
    val tiinyUrl: String = "",
    /** The Tiiny's second address (it has two with Wi-Fi and a cable both on); blank: none. When the first doesn't
     *  answer and this one does, with the same API key, the two change places (5.8.30). */
    val tiinyUrlAlt: String = "",
    /** The address to go back to when it answers again (5.8.44): one of the two above; blank: whichever answers. */
    val tiinyPrefer: String = "",
    val apiKey: String = "",
    val nasHost: String = "",
    val nasPort: Int = 22,
    val nasUser: String = "",
    val nasPassword: String = "",
    val unlockCommand: String = DEFAULT_UNLOCK_COMMAND,
    val autoUnlock: Boolean = true,
    /** The Tiiny's own password (the one "tiiny login" asks for), used to unlock it directly. */
    val tiinyPassword: String = "",
    /** The WireGuard tunnel's name, exactly as shown in the WireGuard app. */
    val wgTunnel: String = "",
    val autoVpn: Boolean = false,
    val vpnOffAtHome: Boolean = true,
    /** The VPN the one-tap button switches first (5.8.136): "wireguard" or "tailscale"; it counts only when both are set up. */
    val vpnPrimary: String = "wireguard",
    /** The user's SearXNG (e.g. on the NAS), for the chat's web search. */
    val searxUrl: String = "",
    /** auto: SearXNG when reachable, else the phone searches; searx: only SearXNG; phone: never SearXNG. */
    val searchMode: String = "auto",
    /** Optional Tavily API key (free tier) for better searches from the phone. */
    val tavilyKey: String = "",
    /** Display: layout (auto, square, tall), overall size and text size, and whether Enter sends a chat message. */
    val layout: String = "auto",
    /** Light or dark: "auto" follows the phone, "dark" and "light" keep one. */
    val theme: String = "auto",
    val uiScale: String = "1.0",
    val textScale: String = "1.0",
    val enterSends: Boolean = true,
    /** A small, fast chat model kept loaded beside the main one: summarises pages, names and condenses chats, runs the helpers. */
    val helperModel: String = "",
    /** Keep working while the app is in the background (a foreground service while a job runs). */
    val keepRunning: Boolean = false,
    /** A notification when a job, chat answer, speed test or download finishes while the app isn't on screen. */
    val notifyDone: Boolean = false,
    /** Labels as words, pictograms or both ("words", "icons", "both"). */
    val labels: String = "both",
    /** Look for a newer Tiiny Remote once a day (GitHub Releases) and notify. */
    val dailyUpdateCheck: Boolean = false,
    /** How many times the speed test repeats its measurements (1, or 3–5 for averaging with outliers left out). */
    val speedRuns: Int = 3,
    /** Auto thinking asks the helper how deep to think (answers start a moment later) instead of the app's own rule. */
    val autoAsksHelper: Boolean = false,
    /** Easy questions to the helper: with d3 and the helper loaded, a question d3 rates easy is answered by the helper. */
    val easyToHelper: Boolean = false,
    /** Project search: the decision model leaves out passages that clearly don't help (5.8.116; off to start with). */
    val passageCheck: Boolean = false,
    /** Web and files only when a message needs them (5.8.116, [RouteCheck]): asked of the decision model before the answer. */
    val routeCheck: Boolean = false,
    /** The chat menu's Helper switch: off, the helper isn't used even when it's loaded. */
    val helperOn: Boolean = true,
    /** Loads the helper by itself beside a chat model it's useful for (the speed test's 25% rule), if it fits. */
    val autoHelper: Boolean = false,
    /** The decision model chosen in Tests → Decision test (its id); blank: a d3 model, by its name. */
    val decisionModel: String = "",
    /** Night shift: the NAS agent works through the night queue between [nightFrom] and [nightTo] o'clock. */
    val nightShift: Boolean = false,
    val nightFrom: Int = 1,
    val nightTo: Int = 6,
    /** Load ahead: "off", "suggest" (a line offers to load) or "auto" (loads by itself, never unloading a model in use). */
    val loadAhead: String = "suggest",
    /** Stay connected in the background (a silent notification): status, auto-unlock and the Tiiny checked every minute. */
    val stayConnected: Boolean = false,
    /** Always ready: speech-to-text and OCR models kept loaded whenever there's room, so dictation, Translate and OCR start at once. */
    val keepAsr: Boolean = false,
    val keepOcr: Boolean = false,
    /** Always ready: the embedding model and reranker that search projects' files. */
    val keepEmbed: Boolean = false,
    val keepRerank: Boolean = false,
    /** Always ready: a voice model for reading aloud (the smallest: Kokoro or Supertonic take almost nothing). */
    val keepTts: Boolean = false,
    /** Always ready: a d3 decision model, which picks the depth for Thinking on Auto (DecisionTest: right and quick). */
    val keepDecide: Boolean = false,
    /** Always ready: the model you chose per slot (its recommendation task → model id); none: the first 👍 one. */
    val keepPicks: Map<String, String> = emptyMap(),
    /** The screen the app opens on: "last" (where you left it) or a section's number. */
    val startScreen: String = "last",
    /** The sidebar's top part, in your order (section numbers, comma-separated); Activity, Models, Settings, Tests and VPN stay below. */
    val navOrder: String = "",
    /** Display → Style: "wallpaper" (Android's colours from the wallpaper) or a designed look "a", "b", "c", "sunset", "pine" (Look.kt). */
    val style: String = "wallpaper",
    /** Display → Pictograms: one family of line icons instead of the phone's colour emoji. */
    val lineIcons: Boolean = false,
    /** With line icons: each in its own colour (true) or all in the style's accent colour (false). */
    val lineColour: Boolean = false,
    /** Display → Typefaces: the designed pair (Inter and the style's title face) instead of the phone's font. */
    val designedFonts: Boolean = false,
    /** With designed typefaces: Inter everywhere ("Designed, one face") instead of the pair. */
    val oneFace: Boolean = false,
    /** Display → Status bar: the quiet single line instead of the coloured block. */
    val quietStatus: Boolean = false,
    /** Display → Explanations (5.8.24): the grey lines that explain a screen; off, only "?" explains. */
    val explanations: Boolean = true,
    /** 👍 on recommended models in the model menus, and the missing ones offered there. */
    val showRecs: Boolean = true,
    /** Privacy: a fingerprint, face or the screen lock to open the app, after [lockAfter] seconds away (0: at once). */
    val appLock: Boolean = false,
    val lockAfter: Int = 60,
    /** Privacy: no preview of the app in the recent-apps view (Android 12 and older: no screenshots either). */
    val hideRecents: Boolean = false,
) {
    /** The helper the chat may use: the one chosen in Settings, unless switched off in the chat menu. */
    val activeHelper: String get() = if (helperOn) helperModel else ""

    val vpnConfigured get() = wgTunnel.isNotBlank()
    val tiinyConfigured get() = tiinyUrl.isNotBlank() && apiKey.isNotBlank()
    val directConfigured get() = tiinyUrl.isNotBlank() && tiinyPassword.isNotBlank()
    val nasConfigured get() = nasHost.isNotBlank() && nasUser.isNotBlank() && nasPassword.isNotBlank()
}

/** Settings in app-private storage; the API key and NAS password are encrypted with a key kept in the Android Keystore. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("tiiny_remote", Context.MODE_PRIVATE)

    /**
     * Read from memory (5.8.21): the settings as last read, until any of them changes. Before, every load decrypted
     * the keys again, some while drawing the screen.
     */
    fun load(): AppSettings {
        cached?.let { return it }
        watch(prefs)
        val gen = generation
        return loadAll().also {
            Decider.chosen = it.decisionModel
            // 5.8.112: a read in which a stored secret couldn't be opened (the phone's key store failed for a moment) isn't
            // kept: it would have stood for "no API key" until a setting changed or the app started again.
            val whole = listOf("api_key" to it.apiKey, "nas_password" to it.nasPassword, "tiiny_password" to it.tiinyPassword, "tavily_key" to it.tavilyKey)
                .none { (k, v) -> v.isEmpty() && !prefs.getString(k, null).isNullOrEmpty() }
            // Kept only if nothing changed while it was read (else an older read could stay in memory).
            synchronized(Store) { if (whole && generation == gen) cached = it }
        }
    }

    companion object {
        @Volatile private var cached: AppSettings? = null
        /** Counts changes: a read that started before one isn't kept. */
        @Volatile private var generation = 0L
        private fun changed() = synchronized(Store) { generation++; cached = null }
        @Volatile private var watching: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

        @Synchronized private fun watch(p: android.content.SharedPreferences) {
            if (watching != null) return
            // Kept here: the preferences hold their listeners weakly.
            watching = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changed() }.also { p.registerOnSharedPreferenceChangeListener(it) }
        }
    }

    private fun loadAll(): AppSettings = AppSettings(
        tiinyUrl = prefs.getString("tiiny_url", "") ?: "",
        tiinyUrlAlt = prefs.getString("tiiny_url_alt", "") ?: "",
        tiinyPrefer = prefs.getString("tiiny_prefer", "") ?: "",
        apiKey = Crypto.decrypt(prefs.getString("api_key", null)) ?: "",
        nasHost = prefs.getString("nas_host", "") ?: "",
        nasPort = prefs.getInt("nas_port", 22),
        nasUser = prefs.getString("nas_user", "") ?: "",
        nasPassword = Crypto.decrypt(prefs.getString("nas_password", null)) ?: "",
        unlockCommand = prefs.getString("unlock_command", null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_UNLOCK_COMMAND,
        autoUnlock = prefs.getBoolean("auto_unlock", true),
        tiinyPassword = Crypto.decrypt(prefs.getString("tiiny_password", null)) ?: "",
        wgTunnel = prefs.getString("wg_tunnel", "") ?: "",
        autoVpn = prefs.getBoolean("auto_vpn", false),
        vpnOffAtHome = prefs.getBoolean("vpn_off_at_home", true),
        vpnPrimary = prefs.getString("vpn_primary", "wireguard") ?: "wireguard",
        searxUrl = prefs.getString("searx_url", "") ?: "",
        searchMode = prefs.getString("search_mode", "auto") ?: "auto",
        tavilyKey = Crypto.decrypt(prefs.getString("tavily_key", null)) ?: "",
        layout = prefs.getString("layout", "auto") ?: "auto",
        theme = prefs.getString("theme", "auto") ?: "auto",
        style = prefs.getString("style", "wallpaper") ?: "wallpaper",
        lineIcons = prefs.getBoolean("lineIcons", false),
        lineColour = prefs.getBoolean("lineColour", false),
        designedFonts = prefs.getBoolean("designedFonts", false),
        oneFace = prefs.getBoolean("oneFace", false),
        quietStatus = prefs.getBoolean("quietStatus", false),
        explanations = prefs.getBoolean("explanations", true),
        showRecs = prefs.getBoolean("showRecs", true),
        appLock = prefs.getBoolean("appLock", false),
        lockAfter = prefs.getInt("lockAfter", 60),
        // Until 5.8.3 the preview was hidden whenever App lock was on: that stays the starting point.
        hideRecents = prefs.getBoolean("hideRecents", prefs.getBoolean("appLock", false)),
        uiScale = prefs.getString("ui_scale", "1.0") ?: "1.0",
        textScale = prefs.getString("text_scale", "1.0") ?: "1.0",
        enterSends = prefs.getBoolean("enter_sends", true),
        helperModel = prefs.getString("helper_model", "") ?: "",
        keepRunning = prefs.getBoolean("keep_running", false),
        notifyDone = prefs.getBoolean("notify_done", false),
        labels = prefs.getString("labels", "both") ?: "both",
        dailyUpdateCheck = prefs.getBoolean("daily_update_check", false),
        speedRuns = prefs.getInt("speed_runs", 3).coerceIn(1, 5),
        autoAsksHelper = prefs.getBoolean("auto_asks_helper", false),
        easyToHelper = prefs.getBoolean("easy_to_helper", false),
        passageCheck = prefs.getBoolean("passage_check", false),
        routeCheck = prefs.getBoolean("route_check", false),
        helperOn = prefs.getBoolean("helper_on", true),
        autoHelper = prefs.getBoolean("auto_helper", false),
        decisionModel = prefs.getString("decision_model", "") ?: "",
        nightShift = prefs.getBoolean("night_shift", false),
        nightFrom = prefs.getInt("night_from", 1),
        nightTo = prefs.getInt("night_to", 6),
        loadAhead = prefs.getString("load_ahead", "suggest") ?: "suggest",
        stayConnected = prefs.getBoolean("stay_connected", false),
        keepAsr = prefs.getBoolean("keep_asr", false),
        keepOcr = prefs.getBoolean("keep_ocr", false),
        keepEmbed = prefs.getBoolean("keep_embed", false),
        keepRerank = prefs.getBoolean("keep_rerank", false),
        keepTts = prefs.getBoolean("keep_tts", false),
        keepDecide = prefs.getBoolean("keep_decide", false),
        keepPicks = runCatching {
            org.json.JSONObject(prefs.getString("keep_picks", "{}") ?: "{}").let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
        }.getOrDefault(emptyMap()),
        startScreen = prefs.getString("start_screen", "last") ?: "last",
        navOrder = prefs.getString("nav_order", "") ?: "",
    )

    /**
     * A secret as it's stored. One that is kept but couldn't be opened just now (the phone's key store failed for a
     * moment) reads as empty; saving that "empty" would wipe it, and with it the API key and every password at the next
     * change of any setting (5.8.28). So an empty value never replaces a stored one that can't be opened; a new value does.
     */
    private fun sealed(key: String, value: String): String {
        if (value.isNotEmpty()) return Crypto.encrypt(value)
        val stored = prefs.getString(key, null)
        if (!stored.isNullOrEmpty() && Crypto.decrypt(stored) == null) {
            ApiLog.add("Settings: the stored $key couldn't be opened just now (the phone's key store); it is kept as it is.", "Device", isProblem = true)
            return stored
        }
        return ""
    }

    fun save(s: AppSettings) {
        changed()
        Decider.chosen = s.decisionModel
        prefs.edit()
            .putString("tiiny_url", s.tiinyUrl.trim())
            .putString("tiiny_url_alt", s.tiinyUrlAlt.trim())
            .putString("tiiny_prefer", s.tiinyPrefer.trim())
            .putString("api_key", sealed("api_key", s.apiKey.trim()))
            .putString("nas_host", s.nasHost.trim())
            .putInt("nas_port", s.nasPort)
            .putString("nas_user", s.nasUser.trim())
            .putString("nas_password", sealed("nas_password", s.nasPassword))
            .putString("unlock_command", s.unlockCommand)
            .putBoolean("auto_unlock", s.autoUnlock)
            .putString("tiiny_password", sealed("tiiny_password", s.tiinyPassword))
            .putString("wg_tunnel", s.wgTunnel.trim())
            .putBoolean("auto_vpn", s.autoVpn)
            .putBoolean("vpn_off_at_home", s.vpnOffAtHome)
            .putString("vpn_primary", s.vpnPrimary)
            .putString("searx_url", s.searxUrl.trim())
            .putString("search_mode", s.searchMode)
            .putString("tavily_key", sealed("tavily_key", s.tavilyKey.trim()))
            .putString("layout", s.layout)
            .putString("theme", s.theme)
            .putString("style", s.style)
            .putBoolean("lineIcons", s.lineIcons)
            .putBoolean("lineColour", s.lineColour)
            .putBoolean("designedFonts", s.designedFonts)
            .putBoolean("oneFace", s.oneFace)
            .putBoolean("quietStatus", s.quietStatus)
            .putBoolean("explanations", s.explanations)
            .putBoolean("showRecs", s.showRecs)
            .putBoolean("appLock", s.appLock)
            .putInt("lockAfter", s.lockAfter)
            .putBoolean("hideRecents", s.hideRecents)
            .putString("ui_scale", s.uiScale)
            .putString("text_scale", s.textScale)
            .putBoolean("enter_sends", s.enterSends)
            .putString("helper_model", s.helperModel)
            .putBoolean("keep_running", s.keepRunning)
            .putBoolean("notify_done", s.notifyDone)
            .putString("labels", s.labels)
            .putBoolean("daily_update_check", s.dailyUpdateCheck)
            .putInt("speed_runs", s.speedRuns.coerceIn(1, 5))
            .putBoolean("auto_asks_helper", s.autoAsksHelper)
            .putBoolean("easy_to_helper", s.easyToHelper)
            .putBoolean("passage_check", s.passageCheck)
            .putBoolean("route_check", s.routeCheck)
            .putBoolean("helper_on", s.helperOn)
            .putBoolean("auto_helper", s.autoHelper)
            .putString("decision_model", s.decisionModel)
            .putBoolean("night_shift", s.nightShift)
            .putInt("night_from", s.nightFrom)
            .putInt("night_to", s.nightTo)
            .putString("load_ahead", s.loadAhead)
            .putBoolean("stay_connected", s.stayConnected)
            .putBoolean("keep_asr", s.keepAsr)
            .putBoolean("keep_ocr", s.keepOcr)
            .putBoolean("keep_embed", s.keepEmbed)
            .putBoolean("keep_rerank", s.keepRerank)
            .putBoolean("keep_tts", s.keepTts)
            .putBoolean("keep_decide", s.keepDecide)
            .putString("keep_picks", org.json.JSONObject(s.keepPicks).toString())
            .putString("start_screen", s.startScreen)
            .putString("nav_order", s.navOrder)
            .apply()
        changed() // a read between the first changed() and the write isn't kept either
    }

    /** The backup password, when "Remember it on this phone" was ticked (encrypted; never part of a backup). */
    fun backupPassword(): String? = Crypto.decrypt(prefs.getString("backup_password", null))?.takeIf { it.isNotEmpty() }

    fun setBackupPassword(pw: String?) {
        prefs.edit().putString("backup_password", pw?.let { Crypto.encrypt(it) }).apply()
    }

    /** The login key the Tiiny gave in exchange for its password (what "tiiny login" keeps), encrypted. */
    fun authKey(): String? = Crypto.decrypt(prefs.getString("auth_key", null))?.takeIf { it.isNotEmpty() }

    fun setAuthKey(key: String?) {
        prefs.edit().putString("auth_key", key?.let { Crypto.encrypt(it) }).apply()
    }

    /** Models the Tiiny lists but answers "not found" for when asked to load them. */
    fun unavailable(): Set<String> = prefs.getStringSet("unavailable_models", emptySet())?.toSet() ?: emptySet()

    fun setUnavailable(ids: Set<String>) {
        prefs.edit().putStringSet("unavailable_models", ids).apply()
    }

    /** The NAS's SSH host key as first seen (trust on first use), per host:port. */
    fun hostKey(id: String): String? = prefs.getString("hostkey_$id", null)

    fun setHostKey(id: String, value: String) {
        prefs.edit().putString("hostkey_$id", value).apply()
    }

    fun clearHostKeys() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("hostkey_") }.forEach { e.remove(it) }
        e.apply()
    }
}

internal object Crypto {
    private const val ALIAS = "tiiny_remote_secrets"

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                // 256 bits asked for by name (5.8.31), as the chats' and Code's keys do: left out, the phone's own default
                // applied. Only a key made from now on: one that exists stays as it is.
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return b64(c.iv) + ":" + b64(ct)
    }

    fun decrypt(stored: String?): String? {
        if (stored.isNullOrEmpty()) return null
        return try {
            val (iv, ct) = stored.split(":", limit = 2)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv)))
            String(c.doFinal(unb64(ct)), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}
