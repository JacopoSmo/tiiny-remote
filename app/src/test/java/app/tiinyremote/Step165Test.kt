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

    @Test fun `clearing Science or Truth statistics is said of them`() {
        assertEquals("Science statistics: cleared by you (3 results; the other tests' results stay)", clearedSaid(QualityMath.SCIENCE, "Science", 3))
        assertEquals("Truth statistics: cleared by you (1 result; the other tests' results stay)", clearedSaid(QualityMath.TRUTH, "Truth", 1))
        assertEquals("Quality statistics: Reference cleared by you (8 results; the other tables stay)", clearedSaid(QualityMath.REFERENCE, "Reference", 8))
    }

    @Test fun `a Truth or Science job on the NAS has an average of its own`() {
        fun spec(set: String, checked: Boolean) = org.json.JSONObject().put("set", set)
            .put("models", org.json.JSONArray().put(org.json.JSONObject()).put(org.json.JSONObject()))
            .put("tasks", org.json.JSONArray().apply { repeat(3) { put(org.json.JSONObject().apply { if (checked) put("check", "x") }) } })
        assertEquals("truth" to 6.0, JobTime.units("quality", spec(QualityMath.TRUTH, false)))
        assertEquals("science" to 6.0, JobTime.units("quality", spec(QualityMath.SCIENCE, true)))
        assertEquals("quality" to 6.0, JobTime.units("quality", spec(QualityMath.REFERENCE, false)))
        assertEquals("quality-checked" to 6.0, JobTime.units("quality", spec(QualityMath.QUICK, true)))
        assertEquals("quality" to 6.0, JobTime.units("quality", spec("", false)))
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
