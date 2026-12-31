package app.tiinyremote

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Start's own settings (the ⚙ beside "What would you like to do?"): the tiles' order (yours, A–Z by tile, A–Z by
 * type), "Learn from use" within it, and colour coding by type, on Start and elsewhere (the bottom bar, Create's
 * kinds, the page titles). Kept on this phone; the colours apply at once wherever they show.
 */
object StartLook {
    data class Look(
        /** "own" (dragged by hand), "az" (by tile), "type" (by type, A–Z inside). */
        val order: String = "own",
        val learn: Boolean = false,
        val colourStart: Boolean = false,
        val colourElse: Boolean = false,
    )

    private val _look = MutableStateFlow(Look())
    val look: StateFlow<Look> = _look.asStateFlow()
    @Volatile private var loaded = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("start", 0)

    fun load(ctx: Context): Look {
        if (!loaded) {
            val p = prefs(ctx)
            _look.value = Look(
                p.getString("order_mode", "own") ?: "own", p.getBoolean("learn", false),
                p.getBoolean("colour_start", false), p.getBoolean("colour_else", false),
            )
            loaded = true
        }
        return _look.value
    }

    fun set(ctx: Context, l: Look) {
        prefs(ctx).edit().putString("order_mode", l.order).putBoolean("learn", l.learn)
            .putBoolean("colour_start", l.colourStart).putBoolean("colour_else", l.colourElse).apply()
        _look.value = l
        loaded = true
    }

    // ---------- types ----------

    /** The types, in alphabetical order; Create's own kinds in theirs. */
    val TYPES = listOf("Automate", "Chat", "Code", "Create", "Test", "Translate")
    val CREATE_KINDS = listOf("3D", "Audio", "Image", "Text", "Video")

    /** A tile's type and, for Create, its kind (by the tile's key). */
    fun typeOf(key: String): Pair<String, String?> = when (key) {
        "chat", "dictate", "document", "choose" -> "Chat" to null
        "code" -> "Code" to null
        "translate" -> "Translate" to null
        "automate" -> "Automate" to null
        "decisiontest", "memorytest", "qualitytest", "reusetest", "sciencetest", "speedtest", "systemtest", "temperaturetest", "translatetest", "truthtest" -> "Test" to null
        "gallery" -> "Create" to null
        else -> "Create" to categoryOf(key).label
    }

    /** A page's type, for the colours elsewhere (by the app's tab number); null: no type (Models, Settings…). */
    fun typeOfTab(tab: Int): String? = when (tab) {
        2 -> "Chat"; 8 -> "Code"; 1, 6 -> "Create"; 10 -> "Test"; 7 -> "Translate"; 5 -> "Automate"; else -> null
    }

    /**
     * A type's colour (and Create's kinds as shades of Create's), from the Okabe-Ito palette: told apart with the
     * common kinds of colour blindness too. Lighter in dark mode. The pictograms stay, so colour is never the only cue.
     */
    @Composable
    fun colour(type: String, kind: String? = null): Color {
        // By the page as the app draws it (Settings → Display → Mode), not the phone's own mode (5.8.44: the app set
        // to Light on a dark phone got the pale shades on a light page, and the reverse).
        val dark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
        val base = when (type) {
            "Chat" -> if (dark) Color(0xFF5AA9E6) else Color(0xFF0072B2)
            "Code" -> if (dark) Color(0xFF3CC9A0) else Color(0xFF009E73)
            "Create" -> if (dark) Color(0xFFE0A3C8) else Color(0xFFB0578F)
            "Test" -> if (dark) Color(0xFFF2B84B) else Color(0xFFB07800)
            "Translate" -> if (dark) Color(0xFFF08A4B) else Color(0xFFD55E00)
            // Grey, not a second blue: told apart from Chat by lightness too.
            "Automate" -> if (dark) Color(0xFFB5B5B5) else Color(0xFF666666)
            else -> return Color.Unspecified
        }
        if (type != "Create" || kind == null) return base
        // Five shades of Create's colour, darkest (3D) to lightest (Video).
        val i = CREATE_KINDS.indexOf(kind).coerceAtLeast(0)
        val t = (i - 2) * 0.16f
        return if (t < 0) lerp(base, Color.Black, -t) else lerp(base, Color.White, t)
    }

    private fun lerp(a: Color, b: Color, f: Float) = Color(a.red + (b.red - a.red) * f, a.green + (b.green - a.green) * f, a.blue + (b.blue - a.blue) * f, 1f)

    // ---------- learning from use ----------

    /** Half of a tap's weight goes in this time: a tile you stop using moves down over a few weeks. */
    private const val HALF_LIFE_MS = 14L * 24 * 3600 * 1000

    /** Taps on one tile within this time that count as using it a lot (a single tap never moves a tile). */
    private const val TAPS = 3
    private const val WINDOW_MS = 12L * 3600 * 1000

    /**
     * A tap on [key]: [TAPS] taps within 12 hours count as one use (then it starts counting again); recent uses
     * weigh more than old ones.
     */
    fun used(ctx: Context, key: String) {
        val p = prefs(ctx)
        val o = runCatching { JSONObject(p.getString("uses", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val now = System.currentTimeMillis()
        val e = o.optJSONObject(key) ?: JSONObject()
        val score = if (e.has("at")) decay(e.optDouble("s"), now - e.optLong("at")) else 0.0
        val taps = e.optJSONArray("taps")?.let { a -> (0 until a.length()).map { a.optLong(it) } }.orEmpty()
            .filter { now - it < WINDOW_MS } + now
        val counted = taps.size >= TAPS
        o.put(key, JSONObject().put("s", if (counted) score + 1 else score).put("at", now)
            .put("taps", org.json.JSONArray(if (counted) emptyList() else taps)))
        p.edit().putString("uses", o.toString()).apply()
    }

    /** Whether anything was learnt (Start settings → ⊘ Forget learning is offered then). */
    fun learnt(ctx: Context): Boolean = runCatching { JSONObject(prefs(ctx).getString("uses", "{}") ?: "{}").length() > 0 }.getOrDefault(false)

    /** Forgets every counted use (taps within 12 h too): the tiles go back to the order chosen above. */
    fun forget(ctx: Context) = prefs(ctx).edit().remove("uses").apply()

    /** Each tile's use as it stands now (decayed). */
    fun scores(ctx: Context): Map<String, Double> {
        val o = runCatching { JSONObject(prefs(ctx).getString("uses", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val now = System.currentTimeMillis()
        return o.keys().asSequence().associateWith { k -> o.optJSONObject(k)?.let { decay(it.optDouble("s"), now - it.optLong("at")) } ?: 0.0 }
    }

    private fun decay(s: Double, age: Long) = if (s.isNaN()) 0.0 else s * Math.pow(0.5, age.toDouble() / HALF_LIFE_MS)

    /** Used, for "Learn from use": at least one recent use (3 taps within 12 hours). */
    private const val USED = 0.5

    /**
     * The tiles' order: [own] (dragged by hand) or A–Z by title or by type (types A–Z, then Create's kinds, then the
     * titles); with [Look.learn], the used tiles first by use, within each type when sorted by type, and the rest
     * in the chosen order.
     */
    fun <T> order(l: Look, items: List<T>, own: List<String>, key: (T) -> String, title: (T) -> String, scores: Map<String, Double>): List<T> {
        val byKey = items.associateBy(key)
        val base = when (l.order) {
            "az" -> items.sortedBy { title(it).lowercase() }
            "type" -> items.sortedWith(compareBy<T>(
                { TYPES.indexOf(typeOf(key(it)).first) },
                { typeOf(key(it)).second?.let { k -> CREATE_KINDS.indexOf(k) } ?: -1 },
                { title(it).lowercase() },
            ))
            else -> own.mapNotNull { byKey[it] } + items.filter { key(it) !in own }
        }
        if (!l.learn) return base
        val use = { t: T -> scores[key(t)] ?: 0.0 }
        return if (l.order == "type") base.groupBy { typeOf(key(it)).first }.values.flatMap { g ->
            g.filter { use(it) >= USED }.sortedByDescending(use) + g.filter { use(it) < USED }
        } else base.filter { use(it) >= USED }.sortedByDescending(use) + base.filter { use(it) < USED }
    }
}
