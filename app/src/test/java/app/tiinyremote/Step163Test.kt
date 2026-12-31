package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 5.8.163: the Truth test's switch in Test automations: one model a night, each tried once per version. */
class Step163Test {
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
}
