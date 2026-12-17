package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityMathTest {
    @Test fun labelsAndOrder() {
        assertEquals(listOf("A", "B", "C"), QualityMath.labels(3))
        val models = listOf("m1", "m2", "m3", "m4")
        val o1 = QualityMath.order(models, "summary", 42L)
        // A shuffle of the same models, the same for the same seed and task.
        assertEquals(models.toSet(), o1.toSet())
        assertEquals(o1, QualityMath.order(models, "summary", 42L))
    }

    @Test fun parsesJsonAfterThinking() {
        val reply = "<think>A is better because…{not json}</think>Here you go:\n{\"A\": {\"score\": 8, \"why\": \"right answer\"}, \"B\": {\"score\": 12}, \"C\": 3}"
        val v = QualityMath.parseVerdict(reply, listOf("A", "B", "C"))
        assertEquals(8.0, v.getValue("A").first, 0.0)
        assertEquals("right answer", v.getValue("A").second)
        assertEquals(10.0, v.getValue("B").first, 0.0) // clamped
        assertEquals(3.0, v.getValue("C").first, 0.0)
    }

    @Test fun parsesPlainLines() {
        val v = QualityMath.parseVerdict("Answer A: 7\nB - 4\n**C**: 9.5", listOf("A", "B", "C"))
        assertEquals(7.0, v.getValue("A").first, 0.0)
        assertEquals(4.0, v.getValue("B").first, 0.0)
        assertEquals(9.5, v.getValue("C").first, 0.0)
    }

    @Test fun ignoresUnknownLabels() {
        val v = QualityMath.parseVerdict("{\"A\": 5, \"Z\": 9}", listOf("A", "B"))
        assertEquals(setOf("A"), v.keys)
    }

    private fun raw(): QualityRaw {
        val tasks = QualityMath.TASKS.map { it.id }
        val answers = tasks.flatMap { t -> listOf(QualityAnswer(t, "Big", "answer", 10.0), QualityAnswer(t, "Small", if (t == "code") "" else "answer", 4.0)) }
        // Shown as Small (A), Big (B) everywhere; Big gets 8, Small 6.
        val order = tasks.associateWith { listOf("Small", "Big") }
        val verdicts = tasks.associateWith { "{\"A\": {\"score\": 6}, \"B\": {\"score\": 8}}" }
        return QualityRaw("Big", answers, order, verdicts)
    }

    @Test fun analyzeMapsLabelsBackToModels() {
        val scores = QualityMath.analyze(raw())
        assertEquals("Big", scores[0].model)
        assertEquals(8.0, scores[0].average, 1e-9)
        // Small: 6 everywhere but code, where it gave no answer: not answered, so no grade there (5.8.31; it counted as 1).
        val small = scores.first { it.model == "Small" }
        assertTrue(small.perTask.getValue("code").isNaN())
        assertEquals(6.0, small.average, 1e-9)
        assertEquals(4.0, small.secs, 1e-9)
    }

    @Test fun secondGraderGradesTheGradersOwnAnswers() {
        val r = raw()
        assertTrue(QualityMath.selfGraded(r, QualityMath.TASKS))
        // Small graded Big's answers: Big gets 5 instead of the 8 it gave itself.
        val two = r.copy(judge2Name = "Small", verdicts2 = QualityMath.TASKS.associate { it.id to "{\"A\": {\"score\": 7}, \"B\": {\"score\": 5}}" })
        assertTrue(!QualityMath.selfGraded(two, QualityMath.TASKS))
        val g = QualityMath.graded(two)
        val big = g.first { it.first.model == "Big" }
        assertEquals("Small", big.second)
        assertEquals(5.0, big.first.average, 1e-9)
        // Everyone else keeps the first grader's grades.
        assertEquals("Big", g.first { it.first.model == "Small" }.second)
        assertTrue(QualityMath.summary(two).contains("its own answers by Small"))
        // Kept through the json the NAS agent hands back.
        val back = QualityMath.raw(QualityMath.rawJson(two))
        assertEquals("Small", back.judge2Name)
        assertEquals(two.verdicts2, back.verdicts2)
    }

    @Test fun summaryWarnsWhenTheGraderGradedItself() {
        assertTrue(QualityMath.summary(raw()).contains("graded its own answers too"))
    }

    @Test fun rawAndRecordsSurviveTheTrip() {
        val r = raw()
        assertEquals(r, QualityMath.raw(QualityMath.rawJson(r)))
        val rec = QualityMath.records(r, 7L, "nas").first()
        assertEquals(rec, QualityRecord.from(rec.json()))
    }

    @Test fun everyTaskHasARubricAndAUniqueId() {
        val ids = QualityMath.TASKS.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(QualityMath.TASKS.all { it.rubric.length > 40 && it.prompt.length > 40 })
    }

    @Test fun gradePromptShape() {
        // The same example as the NAS agent's GradePrompt test: both must build exactly this.
        val got = QualityMath.gradePrompt(QualityTask("t", "T", "P", "R"), listOf("A" to "one", "B" to "  "), "INTRO\n\n", "OUTRO")
        assertEquals("INTRO\n\nTASK:\nP\n\nWHAT A GOOD ANSWER DOES:\nR\n\n=== ANSWER A ===\none\n\n=== ANSWER B ===\n(no answer)\n\nOUTRO", got)
    }

    @Test fun measuredSummaryForTheReview() {
        assertEquals("", Measured.summary(emptyList(), emptyList()))
        val speed = listOf(SpeedRecord(1, "Qwen3.8-27B", "Qwen3-4B", 3, 9.5, 17.0, 18.0, 1.0, 0, 19.5, 30.0))
        val quality = listOf(QualityRecord(2, "Qwen3.8-27B", "Judge", 8.25, 40.0, emptyMap()))
        val chats = listOf(StudioViewModel.ChatSpeed(3, "Q/gpt-oss-20b", 21.0, true))
        val s = Measured.summary(speed, quality, chats)
        assertTrue(s, s.contains("Qwen3-4B: writes 17.0 tok/s alone, helper job 19.5 s"))
        assertTrue(s, s.contains("Qwen3.8-27B: writes 9.5 tok/s alone, helper job 30.0 s, Reference quality 8.3/10 (graded by Judge)"))
        // Per set of tasks, and a model's grade of itself marked.
        val two = Measured.summary(emptyList(), listOf(
            QualityRecord(2, "A", "A", 9.0, 40.0, emptyMap()),
            QualityRecord(3, "A", "B", 7.0, 40.0, emptyMap(), set = "fresh-1"),
            QualityRecord(4, "A", CHECKED_BY, 10.0, 5.0, emptyMap(), set = QualityMath.QUICK),
        ))
        assertTrue(two, two.contains("A: Reference quality 9.0/10 (graded by itself, read with care), current harder Quality set quality 7.0/10 (graded by B)"))
        assertTrue(two, !two.contains("10.0"))
        assertTrue(s, s.contains("gpt-oss-20b: writes 21.0 tok/s alone"))
    }

    @Test fun freshSetIsReadAndChecked() {
        val reply = "<think>planning</think>Here: [" +
            "{\"id\": \"summary\", \"title\": \"Summary\", \"prompt\": \"Summarise this text in two sentences: a long text\", \"rubric\": \"two sentences, the key facts\", \"max_tokens\": 99999}," +
            "{\"id\": \"Sum mary!\", \"title\": \"\", \"prompt\": \"Another task that is long enough here\", \"rubric\": \"a rubric here\"}," +
            "{\"id\": \"bad\", \"prompt\": \"short\", \"rubric\": \"x\"}" +
            (3..8).joinToString("") { ",{\"id\": \"t$it\", \"title\": \"T$it\", \"prompt\": \"A task number $it that is long enough\", \"rubric\": \"the rubric $it\"}" } + "]"
        val t = QualityMath.parseFresh(reply)!!
        assertEquals(8, t.size)                       // the too-short one is dropped
        assertEquals(4000, t[0].maxTokens)            // clamped
        assertEquals("summaryx", t[1].id)             // made safe and unique
        assertEquals("Summaryx", t[1].title)
        assertEquals(null, QualityMath.parseFresh("no list here"))
        assertEquals(null, QualityMath.parseFresh("[{\"id\": \"a\", \"prompt\": \"only one task, long enough\", \"rubric\": \"a rubric\"}]"))
        val set = QualitySet("fresh1", "Fresh, 1 Dec 2026", 1L, "Judge", t)
        assertEquals(set, QualityMath.setFrom(QualityMath.setJson(set)))
    }

    @Test fun tooEasyAndSets() {
        fun r(m: String, a: Double) = QualityRecord(1, m, "J", a, 1.0, emptyMap())
        assertEquals(false, QualityMath.tooEasy(listOf(r("a", 9.5), r("b", 9.2))))        // two say little
        assertEquals(true, QualityMath.tooEasy(listOf(r("a", 9.5), r("b", 9.2), r("c", 9.0), r("d", 7.0))))
        assertEquals(false, QualityMath.tooEasy(listOf(r("a", 9.5), r("b", 8.2), r("c", 9.0), r("d", 7.0))))
        val rec = QualityRecord(1, "m", "J", 8.0, 2.0, mapOf("summary" to 8.0), set = "fresh1", note = "NPU fault")
        assertEquals(rec, QualityRecord.from(rec.json()))
        assertEquals(QualityMath.REFERENCE_1, QualityRecord.from(org.json.JSONObject("{\"model\":\"m\"}")).set) // kept before sets were named: the first Reference
        val raw = QualityRaw("J", emptyList(), emptyMap(), emptyMap(), "fresh1")
        assertEquals("fresh1", QualityMath.raw(QualityMath.rawJson(raw)).set)
    }

    @Test fun whatIsMissing() {
        val tasks = listOf(QualityTask("t1", "T1", "p", "r"), QualityTask("t2", "T2", "p", "r"))
        val raw = QualityRaw("J", listOf(
            QualityAnswer("t1", "A", "yes", 1.0), QualityAnswer("t2", "A", "", 0.0),
            QualityAnswer("t1", "B", "yes", 1.0), QualityAnswer("t2", "B", "yes", 1.0),
        ), mapOf("t1" to listOf("A", "B"), "t2" to listOf("B", "A")), mapOf("t1" to "{\"A\": {\"score\": 7, \"why\": \"ok\"}, \"B\": {\"score\": 5, \"why\": \"meh\"}}", "t2" to ""))
        val (answers, grades) = QualityMath.missing(raw, tasks)
        assertEquals(listOf("A" to "t2"), answers)
        assertEquals(listOf("t2"), grades)
        // A grade cut off (not every answer in it) counts as missing too.
        val cut = raw.copy(verdicts = mapOf("t1" to "{\"A\": {\"score\": 7, \"why\": \"ok\"}", "t2" to "x"))
        assertEquals(listOf("t1", "t2"), QualityMath.missing(cut, tasks).second)
    }

    @Test fun gradesWithUnescapedQuotes() {
        // As the grader wrote for the German letter: a reason quoting the answer, so the JSON doesn't parse.
        val reply = "{\"A\": {\"score\": 8, \"why\": \"nutzt \"Sie\" korrekt, aber 95 Wörter\"}, \"B\": {\"score\": 6.5, \"why\": \"\"Grüezi\" ist kein Hochdeutsch\"}}"
        val v = QualityMath.parseVerdict(reply, listOf("A", "B"))
        assertEquals(8.0, v.getValue("A").first, 1e-9)
        assertEquals(6.5, v.getValue("B").first, 1e-9)
        assertTrue(v.getValue("A").second.startsWith("nutzt"))
    }

    @Test fun graderRoomGrowsWithTheAnswers() {
        assertEquals(6000, gradeRoom(1))
        assertEquals(9000, gradeRoom(3))
        assertEquals(16000, gradeRoom(9))
    }

    /** 5.8.31, as the NAS agent's grade_room (2.9.12): ten to twelve answers, and the cut to the grader's window. */
    @Test fun gradeRoomForTwelveAndTheWindow() {
        assertEquals(21000, gradeRoom(10))
        assertEquals(24000, gradeRoom(12))
        assertEquals(48000, gradeRoom(12, long = true))
        assertEquals(24000, gradeRoom(20))
        assertEquals(32768 - 10000 - 500, gradeRoom(12, long = true, context = 32768, chars = 30000))
        assertEquals(gradeRoom(3), gradeRoom(3, context = 131072))
        assertEquals(2000, gradeRoom(12, long = true, context = 8192, chars = 30000))
        assertEquals(48000, mostGradeRoom(12))
        assertEquals(32000, mostGradeRoom(9))
    }

    @Test fun theGraderIsToldWhenAnAnswerIsCut() {
        val got = QualityMath.gradePrompt(QualityTask("t", "T", "P", "R"), listOf("A" to "x".repeat(7000), "B" to "short"), "", "")
        assertEquals(1, got.split("only its first 6,000 characters").size - 1)
    }

    @Test fun eachTaskByItsOwnGrader() {
        // "summary" is graded by Small (the best at it); Small's own summary answer by Big (verdicts2): 3 instead of 6.
        val t = QualityMath.TASKS.first { it.check.isBlank() }.id
        val r = raw().copy(judges = mapOf(t to "Small"), judges2 = mapOf(t to "Big"),
            verdicts2 = mapOf(t to "{\"A\": {\"score\": 3}, \"B\": {\"score\": 8}}"))
        val g = QualityMath.graded(r)
        val small = g.first { it.first.model == "Small" }
        assertEquals(3.0, small.first.perTask.getValue(t), 0.0)
        assertEquals("Big", small.second) // its summary by Big as second grader, the rest by Big too
        // Big's grades all come from the first verdicts: its summary by Small, the rest by itself.
        assertEquals(8.0, g.first { it.first.model == "Big" }.first.perTask.getValue(t), 0.0)
        assertTrue(QualityMath.summary(r).contains("Graded per task by the model best at it"))
        val back = QualityMath.raw(QualityMath.rawJson(r))
        assertEquals(r.judges, back.judges)
        assertEquals(r.judges2, back.judges2)
    }

    /** 5.8.60: an answer that stopped at the task's length limit keeps its mark through the trip, in answers and records. */
    @Test fun aCutAnswerKeepsItsMark() {
        val raw = QualityRaw("J", listOf(
            QualityAnswer("summary", "A", "half an ans", 3.0, cut = true),
            QualityAnswer("logic", "A", "whole", 3.0),
            QualityAnswer("summary", "B", "", 3.0, cut = true),
        ), emptyMap(), emptyMap())
        val back = QualityMath.raw(QualityMath.rawJson(raw))
        assertEquals(raw.answers, back.answers)
        assertEquals(setOf("summary"), QualityMath.cutTasks(back, "A"))
        assertTrue(QualityMath.cutTasks(back, "B").isEmpty())   // no answer: nothing to mark
        val rec = QualityRecord(1, "A", "J", 5.0, 3.0, mapOf("summary" to 5.0), cut = setOf("summary"))
        assertEquals(rec.cut, QualityRecord.from(rec.json()).cut)
        assertTrue(QualityRecord.from(QualityRecord(1, "A", "J", 5.0, 3.0, emptyMap()).json()).cut.isEmpty())
    }
}
