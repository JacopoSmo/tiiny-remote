package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.129: who is best at a set's translation task comes from the Translate test, not from the task's own marks. */
class BestTranslatorTest {
    private val own = listOf("Ornith" to 10.0, "DaisyRose" to 2.0)
    private val translate = listOf("Arete" to 9.2, "DaisyRose" to 9.0)

    @Test fun `the translation task goes by the Translate test`() {
        assertEquals(translate, QualityMath.bestBy(true, own, translate))
    }

    @Test fun `without a Translate mark the task's own marks stay`() {
        assertEquals(own, QualityMath.bestBy(true, own, emptyList()))
    }

    @Test fun `every other task keeps its own marks`() {
        assertEquals(own, QualityMath.bestBy(false, own, translate))
    }

    @Test fun `a translation task is known by its id or its title`() {
        assertTrue(QualityMath.isTranslation("translation", "Anything"))
        assertTrue(QualityMath.isTranslation("t4", "Translate a notice"))
        assertFalse(QualityMath.isTranslation("code", "Code"))
    }
}
