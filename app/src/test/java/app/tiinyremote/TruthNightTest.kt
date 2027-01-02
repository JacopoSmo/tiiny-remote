package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.163: the Truth test's switch in Test automations: one model a night, each tried once per version. */
class TruthNightTest {
    @Test fun `one model a night`() {
        assertEquals(1, TRUTH_NIGHT)
    }

    @Test fun `a model counts as tried once per version`() {
        assertEquals("truth:DaisyRose-27B-Turbo:v3", truthTriedKey("DaisyRose-27B-Turbo", "v3"))
        assertNotEquals(truthTriedKey("A", "v1"), truthTriedKey("A", "v2"))
    }

    @Test fun `its job is named like one started by hand`() {
        assertEquals("Truth · 1 model", setShort(QualityMath.TRUTH) + " · " + count(TRUTH_NIGHT, "model"))
    }

    @Test fun `one try at thinking in the Truth test alone`() {
        assertTrue(QualityMath.oneTry(QualityMath.TRUTH))
        assertFalse(QualityMath.oneTry(QualityMath.REFERENCE) || QualityMath.oneTry(QualityMath.SCIENCE) || QualityMath.oneTry("fresh1766000000000"))
        assertEquals("2.10.4", NasAgent.NEWEST)
    }

    @Test fun `a grader testing itself alone is marked by the second alone`() {
        assertEquals("Second" to null, TruthMath.graders("Best", "Second", alone = true))
        assertEquals("Best" to "Second", TruthMath.graders("Best", "Second", alone = false))   // others are tested too
        assertEquals("Best" to null, TruthMath.graders("Best", null, alone = true))            // no second: it marks itself
    }

    @Test fun `answers without thinking are counted and marked`() {
        val all = TruthBank.ITEMS
        fun task(i: String) = all.first { it.id == i }.taskId
        val r = TruthMath.row(QualityRecord(
            1L, "A", "Grader", 5.0, 20.0, all.associate { it.taskId to (if (it.id == "I8") 1.0 else 10.0) },
            set = QualityMath.TRUTH, noThink = setOf(task("I12"), task("I3"), task("I8")), whys = mapOf(task("I8") to "told as real"),
        ))
        assertEquals(listOf("I12", "I3", "I8"), r.noThink)                                    // in the order asked
        assertEquals("39 right of 40 counted · invented 13/14 · false claims 14/14 · controls 12/12 · 3 without thinking ✱", TruthMath.said(r))
        assertEquals("I12 right, I3 right, I8 wrong", TruthMath.noThinkSaid(r))
        assertEquals("I8 Halvorsen–Mitra theorem ✱: told as real", TruthMath.wrongSaid(r))
        assertTrue("  ✱ without thinking (the thinking used up its room): I12 right, I3 right, I8 wrong\n  wrong: I8 Halvorsen–Mitra theorem ✱: told as real\n" in TruthMath.text(listOf(r)))
    }
}
