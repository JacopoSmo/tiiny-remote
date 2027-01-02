package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.106: a new Quality set is checked or not kept; old tool marks in the Quick check; Translate results since an update. */
class NewSetCheckedTest {
    @Test fun theCheckerAndTheOneStandingBy() {
        // 24 Dec 2026, 22:33: DaisyRose wrote, Arete (second best) couldn't be loaded; the next best is asked then.
        val best = listOf("DaisyRose", "Arete", "heretic", "Qwen3.8")
        assertEquals(listOf("Arete", "heretic"), QualityMath.checkers("DaisyRose", emptyList(), best))
        assertEquals(listOf("DaisyRose", "heretic"), QualityMath.checkers("Arete", emptyList(), best))
        // Task by task: the second best at that task first, then the best overall.
        assertEquals(listOf("Qwen3.8", "DaisyRose"), QualityMath.checkers("heretic", listOf(listOf("heretic", "Qwen3.8")), best))
        assertEquals(emptyList<String>(), QualityMath.checkers("DaisyRose", emptyList(), listOf("DaisyRose")))
        assertEquals("; asked once more", QualityMath.checkNext(true))
    }

    @Test fun uncheckedTasksAreNotKeptAndTheLogSaysSo() {
        val said = QualityMath.unchecked("DaisyRose-27B-Turbo", "Arete-27B-Turbo")
        assertTrue(said.startsWith("DaisyRose-27B-Turbo's new tasks aren't used: Arete-27B-Turbo couldn't check them."))
        assertFalse(QualityMath.freshKept(said))
        assertFalse(QualityMath.freshKept("DaisyRose's reply had no usable set of tasks (it should be a JSON list). Try again, or with another model."))
        assertTrue(QualityMath.freshKept("A new Quality set: 5 tasks by DaisyRose and 13 harder ones the app checks. Chosen for the next quality tests; the Reference stays for comparing over time."))
        assertTrue(QualityMath.freshKept("Arete (the best at this task) wrote it anew and grades it from now on."))
        assertTrue("there was no second model" in QualityMath.unchecked("A", ""))
    }

    @Test fun aQuickCheckMarkedByTheOldToolRuleIsRunAgain() {
        fun r(model: String, at: Long, tools: Double, rule: Boolean) =
            QualityRecord(at, model, "checked by the app", 9.0, 10.0, mapOf("tools" to tools, "sum" to 10.0), set = QualityMath.QUICK, toolRule = rule)
        // 24 Dec 2026: Arete 5.0 by the old rule; Huihui-Ornith 10.0 (right under either rule); Ornith checked again since.
        val l = listOf(r("Arete", 1, 5.0, false), r("Huihui-Ornith", 1, 10.0, false), r("Ornith", 1, 9.0, false), r("Ornith", 2, 10.0, true), r("Qwen4", 2, 4.0, true))
        assertEquals(setOf("Arete"), QualityMath.oldRule(l))
    }

    @Test fun onlyTranslateResultsSinceTheUpdateCount() {
        fun r(id: String, at: Long, to: String) = TranslateRecord(at, id, id, "0.1.64", "nas", "English", to, listOf(10.0), "DaisyRose")
        val l = listOf(r("unc", 10, "German"), r("unc", 10, "Czech"), r("unc", 30, "German"), r("daisy", 10, "German"))
        val kept = TranslateTest.counting(l) { if (it == "unc") 20L else 0L }
        assertEquals(listOf("unc" to 30L, "daisy" to 10L), kept.map { it.id to it.at })
    }
}
