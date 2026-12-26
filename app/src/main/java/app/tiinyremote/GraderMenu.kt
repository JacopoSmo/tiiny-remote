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
    const val KEY = "Marks:  ☑ chosen   ·   ● loaded   ·   after the name: its grade, and its Translate mark"

    class Row(val id: String, val name: String, val running: Boolean = false)

    /** One line of the menu: ☑ the chosen one, ● loaded, the name, then its grade and its Translate mark. */
    fun label(r: Row, chosen: Boolean, grade: Double?, translate: Double?): String =
        (if (chosen) "☑ " else "☐ ") + (if (r.running) "● " else "") + r.name +
            (grade?.let { " · ${n1(it)}" } ?: "") + (translate?.let { " · translates ${n1(it)}" } ?: "")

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
