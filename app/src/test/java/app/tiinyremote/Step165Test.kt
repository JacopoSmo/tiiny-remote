package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.165: the Science and Truth tests under their own names and with time figures of their own. */
class Step165Test {
    @Test fun `Runs on names the part it was changed in and says it is shared`() {
        assertEquals("Truth test: runs on the NAS agent from now on, with the Quality and Science tests (chosen by you)",
            runsOnSaid("Truth test", true, "the Quality and Science tests"))
        assertEquals("Science test: runs on this phone from now on, with the Quality and Truth tests (chosen by you)",
            runsOnSaid("Science test", false, "the Quality and Truth tests"))
        // A test with a choice of its own: as before.
        assertEquals("Speed test: runs on the NAS agent from now on (chosen by you)", runsOnSaid("Speed test", true))
    }

    @Test fun `a run asked again waits under its own name`() {
        assertEquals("The truth test", "The " + QualityMath.testName(QualityMath.TRUTH).lowercase())
        assertEquals("The science test", "The " + QualityMath.testName(QualityMath.SCIENCE).lowercase())
        assertEquals("The quality test", "The " + QualityMath.testName(QualityMath.REFERENCE).lowercase())
    }

    @Test fun `the Science test and Truth marking have time figures of their own`() {
        assertEquals("science", TestTime.qualityKind(QualityMath.SCIENCE))
        assertEquals("truth", TestTime.qualityKind(QualityMath.TRUTH))
        assertEquals("quality", TestTime.qualityKind("fresh123"))
        assertEquals("reference", TestTime.qualityKind(QualityMath.REFERENCE))
        assertEquals("truthgrade", TestTime.gradeKind(QualityMath.TRUTH))
        assertEquals("grade", TestTime.gradeKind(QualityMath.SCIENCE))
        assertEquals("grade", TestTime.gradeKind(QualityMath.REFERENCE))
        assertEquals("grade", TestTime.gradeKind(""))
        // Every kind has a first figure (TestTime.quality reads it with getValue).
        for (k in listOf("science", "truth", "quality", "reference", "quick", "grade", "truthgrade")) assertTrue(k, TestTime.SEED.containsKey(k))
        // A figure kept under one kind isn't read under another: "truthgrade|X" doesn't begin "grade|".
        assertFalse("truthgrade|X".startsWith("grade|"))
        assertEquals("2.9.63", NasAgent.NEWEST)
    }
}
