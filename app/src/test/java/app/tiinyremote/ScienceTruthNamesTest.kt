package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.9.0: the Science and Truth tests under their own names and with time figures of their own. */
class ScienceTruthNamesTest {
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

    @Test fun `unfinished runs are kept five per test`() {
        val q = List(7) { "fresh$it" }
        val l = listOf(QualityMath.TRUTH) + q + listOf(QualityMath.SCIENCE, QualityMath.REFERENCE, QualityMath.TRUTH)
        // Reference and the Quality sets are one test: the first five of them stay, and the Truth and Science runs all do.
        assertEquals(listOf(QualityMath.TRUTH) + q.take(5) + listOf(QualityMath.SCIENCE, QualityMath.TRUTH), QualityMath.mostPerTest(l, 5) { it })
        assertEquals(emptyList<String>(), QualityMath.mostPerTest(emptyList<String>(), 5) { it })
    }

    @Test fun `a Truth result doesn't count as a test for the review`() {
        fun rec(set: String, at: Long) = QualityRecord(at, "M$at", "G", 8.0, 10.0, emptyMap(), set = set)
        val l = listOf(rec(QualityMath.TRUTH, 9), rec(QualityMath.SCIENCE, 5), rec(QualityMath.REFERENCE, 3))
        assertEquals(listOf(5L, 3L), forReview(l).map { it.at })
    }

    @Test fun `each of the three tests has a line of its own`() {
        assertEquals("truth", QualityMath.lineName(QualityMath.TRUTH))
        assertEquals("science", QualityMath.lineName(QualityMath.SCIENCE))
        for (s in listOf(QualityMath.REFERENCE, QualityMath.QUICK, "fresh123", "")) assertEquals("quality", QualityMath.lineName(s))
    }

    @Test fun `a model's newest result per set stays whatever came since`() {
        fun rec(set: String, model: String, at: Long, avg: Double = 8.0) = QualityRecord(at, model, "G", avg, 10.0, emptyMap(), set = set)
        // Newest first: five Quick checks of A, then A's only Truth result, then older Quick checks.
        val quick = (10L downTo 1L).map { rec(QualityMath.QUICK, "A", it) }
        val l = quick.take(5) + rec(QualityMath.TRUTH, "A", 0) + quick.drop(5)
        // Room for 3 older ones: the newest Quick check stays beside them, and so does the Truth result.
        assertEquals(listOf(10L, 9L, 8L, 7L, 0L), QualityMath.kept(l, 3).map { it.at })
        assertEquals(listOf(10L, 0L), QualityMath.kept(l, 0).map { it.at })
        // The plain newest 200 would have dropped it.
        assertFalse(l.take(4).any { it.set == QualityMath.TRUTH })
        // A newest result without a mark (an unfinished run): the newest with a mark stays too.
        val m = listOf(rec("fresh1", "B", 3, Double.NaN), rec("fresh1", "B", 2, Double.NaN), rec("fresh1", "B", 1))
        assertEquals(listOf(3L, 1L), QualityMath.kept(m, 0).map { it.at })
        // Under the limit nothing goes.
        assertEquals(l, QualityMath.kept(l, 200))
    }

    @Test fun `5 9 0 and 2 10 0 count as newer than what came before`() {
        // Number by number, not letter by letter: "2.10.0" is newer than "2.9.62", "5.9.0" than "5.8.164".
        assertTrue(NasAgent.older("2.9.62", "2.10.0"))
        assertFalse(NasAgent.older("2.10.0", "2.9.62"))
        assertFalse(NasAgent.outdated("2.10.3"))
        assertTrue(NasAgent.older("2.9.40", NasAgent.NEWEST))
        assertTrue(AppUpdate.newer("5.9.0", "5.8.164"))
        assertTrue(AppUpdate.newer("5.9.0", "5.8.155"))
        assertFalse(AppUpdate.newer("5.8.164", "5.9.0"))
        assertTrue(WhatsNew.newer("5.9.0", "5.8.164"))
        assertFalse(WhatsNew.newer("5.8.164", "5.9.0"))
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
        assertEquals("2.10.3", NasAgent.NEWEST)
    }
}
