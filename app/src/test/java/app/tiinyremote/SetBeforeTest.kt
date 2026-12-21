package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 5.8.82: the Quality set before the current one shows in the statistics. 20 Dec: two night tests (12 models and 1)
 * were sent at 18:22 for the set made at 12:44; at 18:26 a newer set replaced it, and their results showed in no table.
 */
class SetBeforeTest {
    private val zone = java.time.ZoneId.systemDefault()
    private fun at(h: Int, m: Int) = java.time.LocalDateTime.of(2026, 12, 20, h, m).atZone(zone).toInstant().toEpochMilli()
    private val noon = at(12, 44)
    private val evening = at(18, 26)
    private fun task(id: String, title: String) = QualityTask(id, title, "prompt", "rubric")
    private val older = QualitySet("fresh$noon", "Quality, 20 Dec 2026", noon, "DaisyRose-27B-Turbo",
        listOf(task("summary", "Summary"), task("q_tank", "Arithmetic with times (harder)")))
    private val current = QualitySet("fresh$evening", "Quality, 20 Dec 2026", evening, "DaisyRose-27B-Turbo",
        listOf(task("summary", "Summary"), task("q_tank", "Arithmetic with times (harder)")))
    private fun rec(model: String, grade: Double, set: String, whenAt: Long) =
        QualityRecord(whenAt, model, "DaisyRose-27B-Turbo", grade, 22.0, mapOf("summary" to grade, "q_tank" to grade), "nas", set = set)

    // The night's results: Arete 8.8 (12 models, done 02:29) and Qwen3-4B 5.3 (1 model, done 02:41), on the older set.
    private val night = listOf(
        rec("Arete-27B-Turbo", 8.8, older.id, at(23, 59) + 2 * 3_600_000L + 30 * 60_000L),
        rec("Qwen3-4B-Instruct-2507", 5.3, older.id, at(23, 59) + 2 * 3_600_000L + 42 * 60_000L),
    )

    @Test fun keptSetShowsWithItsTimeWhenBothShareADay() {
        val b = beforeSet(current, older, night)!!
        assertEquals(older.id, b.id)
        assertEquals("Quality, 20 Dec 2026 12:44 (the set before)", b.title)
        assertEquals(listOf("summary", "q_tank"), b.tasks.map { it.id })
    }

    @Test fun aSetReplacedBefore5882IsRebuiltFromItsResults() {
        // Nothing kept (replaced by 5.8.81): the tasks come from the results, named as in the current set.
        val b = beforeSet(current, null, night)!!
        assertEquals(older.id, b.id)
        assertEquals("Quality, 20 Dec 2026 12:44 (the set before)", b.title)
        assertEquals(listOf("Summary", "Arithmetic with times (harder)"), b.tasks.map { it.title })
    }

    @Test fun noResultsOfTheSetBeforeNoTable() {
        assertNull(beforeSet(current, older, emptyList()))
        // Results of the current set, the Reference and the quick check never make a "set before".
        val others = listOf(rec("Arete-27B-Turbo", 8.0, current.id, evening), rec("Arete-27B-Turbo", 9.0, QualityMath.REFERENCE, evening),
            rec("Arete-27B-Turbo", 9.0, QualityMath.QUICK, evening))
        assertNull(beforeSet(current, null, others))
    }

    @Test fun onlyTheLastOneBefore() {
        // An even older set's results: only the newest set before the current one shows.
        val oldest = rec("Qwen3.5-9B-Turbo", 6.0, "fresh${at(8, 0)}", at(9, 0))
        assertEquals(older.id, beforeSet(current, null, night + oldest)!!.id)
    }

    @Test fun theNewestSetNotTheNewestResult() {
        // 5.8.83: a late result of an even older set (it arrives after the night's) doesn't make that one "the set before".
        val late = rec("Qwen3.5-9B-Turbo", 6.0, "fresh${at(8, 0)}", at(23, 59) + 5 * 3_600_000L)
        assertEquals(older.id, beforeSet(current, null, night + late)!!.id)
    }
}
