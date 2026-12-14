package app.tiinyremote

import org.json.JSONObject

/** The Tiiny's token statistics (/api/v1/statistics/) as one readable log entry. */
object TokenText {
    private fun k(n: Long) = when {
        n >= 1_000_000 -> String.format(java.util.Locale.ROOT, "%.1fM", n / 1e6)
        n >= 10_000 -> "${n / 1000}k"
        else -> n.toString()
    }

    /** Who asked, in words: the app's own names, and the Tiiny's names for requests without one. */
    fun who(app: String): String = when (app) {
        Work.APP_ID -> "This app"
        Work.NAS_APP_ID -> "NAS agent"
        Work.IMAGE_APP_ID -> "This app (images with live preview)" // it showed as a stranger named "tiinyremote"
        "default" -> "No name given (OpenAI-style API: older versions of this app, other programs)"
        "anthropic" -> "No name given (Anthropic-style API)"
        "ollama" -> "No name given (Ollama-style API)"
        else -> app
    }

    private fun apps(o: JSONObject?): List<String> {
        if (o == null) return emptyList()
        val rows = o.keys().asSequence().mapNotNull { app ->
            val v = o.optJSONObject(app) ?: return@mapNotNull null
            val models = v.optJSONObject("models")
            val total = v.optLong("total_tokens", models?.let { m -> m.keys().asSequence().sumOf { m.optLong(it) } } ?: 0L)
            Triple(app, total, models)
        }.filter { it.second > 0 }.sortedByDescending { it.second }.toList()
        return rows.map { (app, total, models) ->
            "• ${who(app)}: ${k(total)} tokens" + (models?.let { m ->
                val top = m.keys().asSequence().map { it to m.optLong(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(3).toList()
                if (top.isEmpty()) "" else " (" + top.joinToString(", ") { "${it.first.substringAfterLast('/')} ${k(it.second)}" } + ")"
            } ?: "")
        }
    }

    fun of(today: JSONObject, week: JSONObject?, total: JSONObject?): String = buildString {
        append("Tokens the Tiiny counted itself (chat requests only, whoever asked):")
        val models = today.keys().asSequence().mapNotNull { m ->
            val c = today.optJSONObject(m) ?: return@mapNotNull null
            Triple(m, c, c.optLong("total_tokens"))
        }.filter { it.third > 0 || it.second.optLong("request_count") > 0 }.sortedByDescending { it.third }.toList()
        append("\nToday, per model:")
        if (models.isEmpty()) append(" nothing yet.")
        for ((m, c, t) in models) append("\n• ${m.substringAfterLast('/')}: ${c.optLong("request_count")} request${if (c.optLong("request_count") == 1L) "" else "s"} · ${k(c.optLong("prompt_tokens"))} read · ${k(c.optLong("completion_tokens"))} written (${k(t)} in all)")
        val w = apps(week)
        if (w.isNotEmpty()) append("\nThe last 7 days, by who asked:\n").append(w.joinToString("\n"))
        val a = apps(total)
        if (a.isNotEmpty()) append("\nIn all, by who asked:\n").append(a.joinToString("\n"))
    }
}
