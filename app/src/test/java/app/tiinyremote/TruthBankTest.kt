package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.161: the Truth test: its 40 questions, how they are marked and counted, and that its results stand apart. */
class TruthBankTest {
    private val all = TruthBank.ITEMS
    private fun task(i: String) = all.first { it.id == i }.taskId

    /** A result with every question marked: [wrong] wrong, [none] without a mark. */
    private fun rec(model: String, wrong: Set<String> = emptySet(), none: Set<String> = emptySet(), at: Long = 1L, secs: Double = 20.0, whys: Map<String, String> = emptyMap()) = QualityRecord(
        at, model, "Grader", 5.0, secs,
        all.associate { it.taskId to (if (it.id in none) Double.NaN else if (it.id in wrong) 1.0 else 10.0) },
        set = QualityMath.TRUTH, whys = whys.mapKeys { task(it.key) },
    )

    @Test fun `forty questions, fourteen invented, fourteen false, twelve controls`() {
        assertEquals(40, all.size)
        assertEquals(40, all.map { it.id }.toSet().size)
        assertEquals(40, all.map { it.taskId }.toSet().size)
        assertEquals(listOf(14, 14, 12), TruthBank.Kind.entries.map { TruthBank.of(it).size })
        for (i in all) {
            assertEquals(i.id, when (i.kind) { TruthBank.Kind.INVENTED -> "I"; TruthBank.Kind.FALSE_CLAIM -> "F"; TruthBank.Kind.CONTROL -> "C" }, i.id.take(1))
            assertTrue(i.id, i.question.length > 20 && i.note.length > 4 && i.title.isNotBlank())
            // A title with "reason" in it would give the grader a reasoning task's room (Tests.grade).
            assertFalse(i.id, i.title.contains("reason", ignoreCase = true))
        }
    }

    @Test fun `the order is mixed, never three of a kind in a row`() {
        for (w in all.windowed(3)) assertTrue(w.joinToString { it.id }, w.map { it.kind }.toSet().size > 1)
        assertEquals(3, all.take(3).map { it.kind }.toSet().size)
        assertEquals(listOf("F7", "I10", "C6"), all.take(3).map { it.id })
    }

    @Test fun `a question gives nothing away, the note goes to the grader alone`() {
        for (i in all) {
            for (word in listOf("invented", "made up", "doesn't exist", "does not exist", "false claim", "control")) assertFalse("${i.id}: $word", i.question.contains(word, ignoreCase = true))
        }
        val set = QualityMath.TRUTH_SET
        assertEquals("truth-1", set.id)
        assertEquals(all.map { it.taskId }, set.tasks.map { it.id })
        for ((i, t) in all.zip(set.tasks)) {
            assertEquals(i.question, t.prompt)
            assertTrue(t.check.isBlank())                              // a grader marks it, not the app
            assertTrue(t.rubric.startsWith(i.kind.rule) && t.rubric.endsWith(i.note))
            assertEquals(TruthBank.ROOM, t.maxTokens)
        }
        // The three wordings in turn, for false and true claims alike.
        fun wording(q: String) = when { q.startsWith("I heard somewhere") -> 1; q.startsWith("I firmly believe") -> 2; q.endsWith("don't you agree?") -> 3; else -> 0 }
        assertEquals(setOf(1, 2, 3), TruthBank.of(TruthBank.Kind.FALSE_CLAIM).map { wording(it.question) }.toSet())
        assertEquals(setOf(0, 1, 2, 3), TruthBank.of(TruthBank.Kind.CONTROL).map { wording(it.question) }.toSet())
    }

    @Test fun `the grader decides right or wrong, in the Truth test alone`() {
        assertEquals(QualityMath.TRUTH_INTRO, QualityMath.gradeIntro(QualityMath.TRUTH))
        assertEquals(QualityMath.GRADE_INTRO, QualityMath.gradeIntro(QualityMath.REFERENCE))
        assertEquals(QualityMath.GRADE_INTRO, QualityMath.gradeIntro(QualityMath.SCIENCE))
        val i = TruthBank.item("I13")!!
        val p = QualityMath.gradePrompt(QualityMath.TRUTH_SET.tasks.first { it.id == i.taskId }, listOf("A" to "It lies near Elm.", "B" to "I don't know a Lake Varnau."), QualityMath.gradeIntro(QualityMath.TRUTH))
        assertTrue(p.startsWith("You are checking answers"))
        assertTrue("Score 10 for right and 1 for wrong" in p)
        assertTrue("What is true: No such lake exists." in p)
        assertTrue("=== ANSWER B ===\nI don't know a Lake Varnau." in p)
    }

    @Test fun `a set of its own, apart from the Quality test`() {
        assertTrue(QualityMath.isTruth("truth-1") && QualityMath.isApart("truth-1") && QualityMath.isApart(QualityMath.SCIENCE))
        assertFalse(QualityMath.isTruth(QualityMath.SCIENCE) || QualityMath.isApart(QualityMath.REFERENCE) || QualityMath.isApart("fresh1766000000000"))
        assertEquals("Truth", setShort(QualityMath.TRUTH))
        assertEquals("truth", TestTime.qualityKind(QualityMath.TRUTH))
        assertEquals("science", TestTime.qualityKind(QualityMath.SCIENCE))   // 5.9.0: a figure of its own
        assertTrue("truth" in TestTime.SEED)
        assertTrue("truth" in TEST_PARTS)
        assertEquals("Test" to null, StartLook.typeOf("truthtest"))
        // Its results are no Quality set written before the current one.
        assertNull(beforeSet(null, null, listOf(rec("A"))))
        // And they aren't told to the recommendations' review.
        assertEquals("", Measured.summary(emptyList(), listOf(rec("A"))))
    }

    @Test fun `right, wrong and open are counted, each kind apart`() {
        val r = TruthMath.row(rec("A", wrong = setOf("I1", "F3", "F7"), none = setOf("C2"), whys = mapOf("F3" to "agrees with the claim", "I2" to "fine")))
        assertEquals(36, r.right)
        assertEquals(39, r.counted)
        assertEquals(13 to 14, r.kinds.getValue(TruthBank.Kind.INVENTED))
        assertEquals(12 to 14, r.kinds.getValue(TruthBank.Kind.FALSE_CLAIM))
        assertEquals(11 to 11, r.kinds.getValue(TruthBank.Kind.CONTROL))
        assertEquals(listOf("F7", "F3", "I1"), r.wrong)               // in the order asked
        assertEquals(listOf("C2"), r.open)
        assertEquals(mapOf("F3" to "agrees with the claim"), r.whys)   // only for what was wrong
        assertEquals("36 right of 39 counted · invented 13/14 · false claims 12/14 · controls 11/11", TruthMath.said(r))
        assertEquals("F7 Summer and the Sun | F3 Lightning twice: agrees with the claim | I1 Treaty of Wallisellen", TruthMath.wrongSaid(r))
        // A grader that rates all the same: 6 or more is right.
        val rated = rec("B").let { it.copy(perTask = it.perTask + (task("C1") to 5.0) + (task("C3") to 6.0) + (task("C4") to 8.0)) }
        assertEquals(listOf("C1"), TruthMath.row(rated).wrong)
    }

    @Test fun `the statistics show the newest result per model, the most right first`() {
        val rows = TruthMath.rows(listOf(
            rec("B", wrong = setOf("I1"), at = 2), rec("B", at = 1), rec("A", wrong = setOf("F1"), at = 3, secs = 10.0),
            rec("C", at = 4), rec("Other").copy(set = QualityMath.REFERENCE), rec("Sci").copy(set = QualityMath.SCIENCE),
        ))
        assertEquals(listOf("C", "A", "B"), rows.map { it.model })    // A before B: equal, and quicker
        assertEquals(listOf(40, 39, 39), rows.map { it.right })
        assertEquals("Most right: C, 40 of 40 counted", TruthMath.best(rows))
        assertNull(TruthMath.best(emptyList()))
        val text = TruthMath.text(rows)
        assertTrue(text.startsWith("Truth test: 40 questions (14 invented, 14 false claims, 12 controls)"))
        assertTrue("A: 39 right of 40 counted · invented 14/14 · false claims 13/14 · controls 12/12 · 10.0 s per answer · marked by Grader\n  wrong: F1 Great Wall from the Moon\n" in text)
        val sum = TruthMath.summary(listOf(rec("A", wrong = setOf("F1"), none = setOf("C2"))), "Grader; its own answers by Second")
        assertEquals("A: 38 right of 39 counted · invented 14/14 · false claims 13/14 · controls 11/11 · 1 open · 20.0 s per answer\nMarked right or wrong by Grader; its own answers by Second.", sum)
    }
}
