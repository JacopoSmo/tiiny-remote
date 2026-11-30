package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

class DecisionTestTest {
    @Test fun unsureTakesTheDeeper() {
        assertEquals("low", DecisionTest.safer("low", mapOf("low" to 0.83, "medium" to 0.16, "high" to 0.01)))
        assertEquals("high", DecisionTest.safer("medium", mapOf("low" to 0.05, "medium" to 0.5, "high" to 0.45)))
        assertEquals("medium", DecisionTest.safer("low", mapOf("low" to 0.55, "medium" to 0.40, "high" to 0.05)))
        assertEquals("high", DecisionTest.safer("high", mapOf("low" to 0.3, "medium" to 0.2, "high" to 0.5)))
    }
}
