package app.tiinyremote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * The grader menus (5.8.116: "Graded by" in the Translate test, "Reference graded by" in the Quality test). Before,
 * every chat model stood there in the Tiiny's own order, without a word on which grades well. Now by result: the
 * models with a grade in the hardest Quality set with results, best first, each with its grade and, where it has
 * one, its Translate mark; under them the models without a grade, A to Z. A ranked menu, so not A to Z as others.
 */
object GraderList {
    const val UNTESTED = "Not tested yet, A to Z"
    const val KEY = "Marks:  ☑ chosen   ·   ● loaded   ·   after the name: its grade / its Translate mark (— none)"

    class Row(val id: String, val name: String, val running: Boolean = false)

    /**
     * One line of the menu: ☑ the chosen one, ● loaded, the name, then its marks as "9.8 / 9.2" (its grade / its
     * Translate mark). The marks stand after [MENU_TAIL]: a long name is cut, they never are (5.8.155; until then the
     * line read "· 9.8 · translates 9.2" and was cut at the end, where the marks stood: his screenshots of 30 Dec 2026).
     */
    fun label(r: Row, chosen: Boolean, grade: Double?, translate: Double?): String =
        (if (chosen) "☑ " else "☐ ") + (if (r.running) "● " else "") + r.name + when {
            grade != null && translate != null -> "$MENU_TAIL · ${n1(grade)} / ${n1(translate)}"
            grade != null -> "$MENU_TAIL · ${n1(grade)}"
            translate != null -> "$MENU_TAIL · — / ${n1(translate)}"
            else -> ""
        }

    /**
     * The menu's options ([MENU_HEADING] rows are headings). [graded]: best first, with their grades, from [where]
     * (in words: "the newest Quality set"); [rest]: every other grader; [translate]: Translate marks by model id.
     */
    fun options(graded: List<Pair<Row, Double>>, where: String, rest: List<Row>, translate: Map<String, Double>, chosen: String): List<Pair<String, String>> {
        val top = graded.map { (r, g) -> r.id to label(r, r.id == chosen, g, translate[r.id]) }
        val below = rest.filter { r -> graded.none { it.first.id == r.id } }.sortedBy { it.name.lowercase() }
            .map { r -> r.id to label(r, r.id == chosen, null, translate[r.id]) }
        return (if (top.isEmpty()) emptyList() else listOf(MENU_HEADING to "By $where, best first") + top) +
            (if (top.isEmpty() || below.isEmpty()) emptyList() else listOf(MENU_HEADING to UNTESTED)) + below + (MENU_HEADING to KEY)
    }
}

/** The options for [models] as graders, by this Tiiny's results (only results that still count, as everywhere). */
internal fun Tests.graderOptions(models: List<ModelInfo>, chosen: String): List<Pair<String, String>> {
    fun row(m: ModelInfo) = GraderList.Row(m.id, m.name, m.running)
    val hard = hardestGraded(models)
    val where = when (hard?.first) {
        null -> ""
        QualityMath.REFERENCE -> "the Reference test"
        _sets.value.firstOrNull()?.id -> "the newest Quality set"
        else -> "the Quality set before the newest"
    }
    val old = translateOld(models)
    val translate = TranslateTest.table(TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) })
        .filter { !it.mark.isNaN() && it.id !in old }.associate { it.id to it.mark }
    return GraderList.options(hard?.second.orEmpty().map { row(it.first) to it.second }, where, testable(models).map(::row), translate, chosen)
}

/** A grader menu: the button says the chosen model's name alone; the menu says the results. */
@Composable
internal fun GraderMenu(label: String, t: Tests, models: List<ModelInfo>, chosen: ModelInfo, tick: Int, onSelect: (ModelInfo) -> Unit) {
    val options = remember(models, chosen.id, tick) { t.graderOptions(models, chosen.id) }
    SettingDropdown(label, options, chosen.id, shown = { chosen.name }) { id -> models.firstOrNull { it.id == id }?.let(onSelect) }
}

/**
 * Translate's "Translating model" menu (5.8.122): by your Translate test, best first, where before every chat model
 * stood A to Z. A model is ranked by its mark for the direction chosen above (English → Czech, say) when it has one
 * that counts, else by its mark over all its directions (said so); under them the models without a result, A to Z.
 */
object TranslatorList {
    const val TESTED = "By your Translate test, best first"

    /**
     * The menu's options after "Automatic" ([MENU_HEADING] rows are headings). [direction]: marks for the chosen
     * direction by model id; [overall]: marks over all directions; [way]: the direction in words, or null when none is chosen.
     */
    fun options(models: List<GraderList.Row>, direction: Map<String, Double>, overall: Map<String, Double>, way: String?): List<Pair<String, String>> {
        fun mark(r: GraderList.Row) = direction[r.id] ?: overall[r.id]
        fun label(r: GraderList.Row) = (if (r.running) "● " else "○ ") + r.name + when {
            // After [MENU_TAIL], as in the grader menus (5.9.1): a long name is cut, its mark never is.
            direction[r.id] != null -> "$MENU_TAIL · ${n1(direction.getValue(r.id))}"
            overall[r.id] != null -> "$MENU_TAIL · ${n1(overall.getValue(r.id))}" + if (way != null) " over all directions" else ""
            else -> ""
        }
        val top = models.filter { mark(it) != null }.sortedWith(compareByDescending<GraderList.Row> { mark(it) }.thenBy { it.name.lowercase() })
        val below = models.filter { mark(it) == null }.sortedBy { it.name.lowercase() }
        if (top.isEmpty()) return below.map { it.id to label(it) }
        return listOf(MENU_HEADING to TESTED + (if (way != null && top.any { direction[it.id] != null }) " ($way)" else "")) + top.map { it.id to label(it) } +
            (if (below.isEmpty()) emptyList() else listOf(MENU_HEADING to GraderList.UNTESTED)) + below.map { it.id to label(it) }
    }
}

/** The Translating model menu for [models] by this Tiiny's results that still count; [from] and [to] as chosen in Translate (blank: none). */
internal fun Tests.translatorOptions(models: List<ModelInfo>, from: String, to: String): List<Pair<String, String>> {
    val old = translateOld(models)
    val counting = TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) }.filter { it.id !in old }
    val overall = TranslateTest.table(counting).filter { !it.mark.isNaN() }.associate { it.id to it.mark }
    val direction = if (from.isBlank() || to.isBlank()) emptyMap() else counting.filter { it.from == from && it.to == to && !it.own && !it.mark.isNaN() }
        .groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.at }.mark }
    return TranslatorList.options(models.map { GraderList.Row(it.id, it.name.substringAfterLast('/'), it.running) }, direction, overall,
        "$from → $to".takeIf { from.isNotBlank() && to.isNotBlank() })
}
