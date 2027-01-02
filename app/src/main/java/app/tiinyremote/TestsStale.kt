package app.tiinyremote

// Tests: which results are out of date, and which TiinyOS service version they were measured on.

/**
 * Results kept without the TiinyOS service version ("?") get it where the version was the same before and after
 * them (5.8.103); the others keep the "?".
 */
internal fun Tests.fillOs(l: List<OsSeen.Seen>) {
    fun of(os: String, at: Long) = os.ifBlank { OsSeen.at(at, l) }
    memKept.change { k -> k.map { it.copy(os = of(it.os, it.at)) } }
    reuseKept.change { k -> k.map { it.copy(os = of(it.os, it.at)) } }
    tempKept.change { k -> k.map { it.copy(os = of(it.os, it.at)) } }
    translateKept.change { k -> k.map { it.copy(os = of(it.os, it.at)) } }
}

/** The TiinyOS service version a kind of test last ran on ("speed", "quality", "decision"). */
internal fun Tests.noteOs(kind: String) {
    val os = StateLine.tiinyOs?.takeIf { it.isNotBlank() } ?: return
    val o = json("test_os")
    if (o.optString(kind) != os) prefs.edit().putString("test_os", o.put(kind, os).toString()).apply()
}

/**
 * Why [kind]'s results are out of date, in words (empty: they stand): a TiinyOS update since the test last ran,
 * and the models updated since their result. Unlike Gaps this forgets nothing: a result stays stale until it's
 * measured again, tried by an automation or not.
 */
fun Tests.stale(kind: String, models: List<ModelInfo>): List<String> {
    val out = ArrayList<String>()
    val seen = json("result_versions")
    fun changed(key: String, now: String) = seen.has(key) && seen.optString(key) != now
    val chats = models.filter { it.isChat || it.isClassifier }
    val osNow = StateLine.tiinyOs.orEmpty()
    fun names(l: List<String>) = l.distinct().let { d -> d.take(4).joinToString(", ") + if (d.size > 4) " and ${d.size - 4} more" else "" }
    when (kind) {
        "speed" -> _speedHistory.value.map { it.big to it.small }.distinct().mapNotNull { (b, sm) ->
            val big = chats.firstOrNull { it.testKey == b } ?: return@mapNotNull null
            val small = chats.firstOrNull { it.testKey == sm } ?: return@mapNotNull null
            "${big.name} + ${small.name}".takeIf { changed("speed:$b+$sm", "${big.versionLabel}|${small.versionLabel}") }
        }.takeIf { it.isNotEmpty() }?.let { out += "Measured before a model was updated: ${names(it)}." }
        "quality" -> _qualityHistory.value.map { it.set to it.model }.distinct()
            .filter { (set, _) -> set == QualityMath.REFERENCE || set == QualityMath.QUICK || set == _sets.value.firstOrNull()?.id }
            .mapNotNull { (set, key) -> chats.firstOrNull { it.testKey == key }?.takeIf { changed("$set:$key", it.versionLabel) }?.name }
            .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
        // 5.9.1: of their own (the Science part showed the Quality test's models, the Truth part nothing). A result of an
        // older version counts as none there, so those models are asked every question again.
        "science", "truth" -> (if (kind == "truth") QualityMath.TRUTH else QualityMath.SCIENCE).let { set ->
            _qualityHistory.value.filter { it.set == set }.map { it.model }.distinct()
                .mapNotNull { key -> chats.firstOrNull { it.testKey == key }?.takeIf { changed("$set:$key", it.versionLabel) }?.name }
                .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
        }
        "memory" -> out += staleKept(_memHistory.value.map { StaleRow(it.id, it.at, it.os) }, models, osNow)
        "reuse" -> out += staleKept(_reuseHistory.value.map { StaleRow(it.id, it.at, it.os) }, models, osNow)
        "translate" -> translateOld(models).let { old -> models.filter { it.id in old }.map { it.name } }
            .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}. Until then they have no place in the table and no \"Translates\"." }
        "decision" -> _decisionHistory.value.map { it.id }.distinct()
            .mapNotNull { id -> chats.firstOrNull { it.id == id }?.takeIf { changed("decision:${it.testKey}", it.versionLabel) }?.name }
            .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
        "temperature" -> {
            val latest = _tempHistory.value.groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.at } }
            val here = latest.values.filter { r -> chats.any { it.id == r.id } }
            here.filter { r -> chats.first { it.id == r.id }.let { changed("temperature:${it.testKey}", it.versionLabel) } }.map { it.name }
                .takeIf { it.isNotEmpty() }?.let { out += "Tested before the model was updated: ${names(it)}." }
            if (osNow.isNotBlank()) here.filter { it.os.isNotBlank() && it.os != osNow }.takeIf { it.isNotEmpty() }?.let { l ->
                out += "The TiinyOS service was updated (now $osNow) since these were tested: ${names(l.map { it.name })}."
            }
        }
    }
    if (kind in setOf("speed", "quality", "decision")) {
        val was = json("test_os").optString(kind)
        if (was.isNotBlank() && osNow.isNotBlank() && was != osNow) out += "The TiinyOS service was updated ($was → $osNow) since this test last ran."
    }
    return out
}
