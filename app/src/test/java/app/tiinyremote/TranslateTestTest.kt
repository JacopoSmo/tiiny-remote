package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.96: the Translate test, and a model's kept figures starting afresh when it was updated. */
class TranslateTestTest {
    @Test fun everyLanguageOfTranslateHasItsFourTexts() {
        val page = (TRANSLATE_LANGUAGES + listOf("Arabic", "Greek", "Hindi", "Korean", "Russian", "Swedish", "Turkish", "Ukrainian")).sorted()
        assertEquals(page, TranslateTexts.LANGUAGES)
        assertEquals(19, TranslateTexts.LANGUAGES.size)
        for ((l, texts) in TranslateTexts.TEXTS) {
            // Four levels everywhere; a fifth, literary prose, where a passage could be checked against its e-book.
            assertEquals(l, TranslateTexts.MARKED + if (l in TranslateTexts.PROSE) 1 else 0, texts.size)
            assertTrue(l, texts.take(TranslateTexts.MARKED).all { it.text.isNotBlank() && it.key.isNotBlank() && it.text.length < 200 && it.source.isBlank() })
            texts.getOrNull(TranslateTexts.MARKED)?.let { p -> assertTrue(l, p.text.length in 60..420 && p.source.length > 20) }
            // The plain and the everyday text are never "unreviewed": only the idiom and the hard case can be.
            assertTrue(l, texts[0].reviewed && texts[1].reviewed)
            // The plain text's facts are the same everywhere: 8.15 and platform 3.
            assertTrue(l, "8" in texts[0].text && "15" in texts[0].text && ("3" in texts[0].text || "třetího" in texts[0].text || "третьей" in texts[0].text || "третьої" in texts[0].text))
        }
    }

    @Test fun everyLanguageHasAPassageOfProse() {
        assertEquals(TranslateTexts.LANGUAGES.sorted(), TranslateTexts.PROSE.keys.sorted())
        // The first eleven are from Project Gutenberg and checked against it; of the eight of 5.8.110, three are unreviewed.
        assertEquals(11, TranslateTexts.PROSE.values.count { "Project Gutenberg e-book" in it.source && it.reviewed })
        assertEquals(listOf("Arabic", "Hindi", "Turkish"), TranslateTexts.PROSE.filterValues { !it.reviewed }.keys.sorted())
        assertEquals(5, TranslateTexts.LEVELS.size)
        // The capital Du and Dir are still the informal you, and English says whom it is written to (5.8.97).
        assertTrue("Könntest Du" in TranslateTexts.TEXTS.getValue("German")[1].text && "informal you" in TranslateTexts.TEXTS.getValue("German")[1].key)
        assertTrue(TranslateTexts.TEXTS.getValue("English")[1].text.startsWith("Hey Tom, "))
    }

    // 22 Dec 2026: DaisyRose graded its own two directions (9.9) and led the table.
    @Test fun aDirectionAModelGradedItselfDoesntCount() {
        val self = rec("Q/Judge", "German", "English", listOf(10.0, 10.0, 10.0, 10.0)).copy(judgeId = "Q/Judge")
        val other = rec("Q/A", "German", "English", listOf(8.0, 8.0, 8.0, 8.0)).copy(judgeId = "Q/Judge")
        assertTrue(self.own && !other.own)
        val t = TranslateTest.table(listOf(self, other))
        assertEquals(listOf("Q/A", "Q/Judge"), t.map { it.id })                 // without a mark that counts: last
        assertTrue(t[1].mark.isNaN() && t[1].counted == 0 && t[1].directions == 1)
        assertEquals(setOf("Q/A"), TranslateTest.top(listOf(self, other)))
        assertNull(TranslateTest.top(listOf(self)))                              // nothing counts: every chat model, as before
        // Kept before the grader's id was: told by the name.
        assertTrue(rec("Q/Judge", "German", "English", listOf(1.0)).copy(judge = "Judge").own)
    }

    @Test fun proseStaysOutOfTheMark() {
        val r = rec("Q/A", "German", "English", listOf(8.0, 8.0, 8.0, 8.0, 2.0))
        assertEquals(8.0, r.mark, 1e-9)
        val m = TranslateTest.table(listOf(r)).single()
        assertEquals(8.0, m.mark, 1e-9)
        assertEquals(2.0, m.levels[4], 1e-9)
        // A language without a passage: its fifth level has no mark.
        assertTrue(TranslateTest.table(listOf(rec("Q/B", "Czech", "English", listOf(8.0, 8.0, 8.0, 8.0)))).single().levels[4].isNaN())
    }

    @Test fun fiveLanguagesAreTwentyDirections() {
        assertEquals(20, TranslateTest.pairs(listOf("Czech", "English", "French", "German", "Italian")).size)
        assertEquals(listOf("English" to "German", "German" to "English"), TranslateTest.pairs(listOf("English", "German")))
        assertTrue(TranslateTest.pairs(listOf("English")).isEmpty())
    }

    // Word for word what the NAS agent builds (its test checks the same lines).
    @Test fun theGraderSeesSourceKeyAndTranslation() {
        val p = TranslateTest.gradePrompt("German", "English", listOf(Triple("Der Zug.", "train", "The train."), Triple("Der Nagel.", "exactly right", "<Der Nagel.>")))
        assertTrue(p.startsWith("Source language: German. Target language: English.\n\n1. Source: Der Zug.\n   Must get right: train\n   Translation: The train.\n\n"))
        assertTrue("2. Source: Der Nagel.\n   Must get right: exactly right\n   Translation: <Der Nagel.>" in p)
        assertTrue(p.endsWith(TranslateTest.GRADE_SCALE.replace("{language}", "English")) && "{language}" !in p)
    }

    @Test fun marksAreReadFromWhatGradersWrite() {
        assertEquals(listOf(8.0 to "fine", null to "", null to ""), TranslateTest.parseMarks("Here: {\"1\": {\"mark\": 8, \"why\": \"fine\"}, \"2\": {\"mark\": 11}}", 3))
        assertEquals(listOf(6.0 to "", 3.0 to ""), TranslateTest.parseMarks("{\"1\": 6, \"2\": \"3\"}", 2))
        // A cut answer (no closing brace) still gives the marks it holds.
        assertEquals(10.0, TranslateTest.parseMarks("{\"1\": {\"mark\": 10, \"why\": \"good\"}, \"2\": {\"mark\": 2, \"why\": \"wro", 2)[0].first!!, 1e-9)
        assertTrue(TranslateTest.parseMarks("I can't grade this.", 2).all { it.first == null })
    }

    private fun rec(id: String, from: String, to: String, marks: List<Double>, at: Long = 1L) =
        TranslateRecord(at, id, id.substringAfter('/'), "0.1.64", "phone", from, to, marks, "Judge")

    @Test fun theBestThreeCarryTranslates() {
        val h = listOf(
            rec("Q/A", "German", "English", listOf(10.0, 9.0, 8.0, 7.0)), rec("Q/B", "German", "English", listOf(6.0, 6.0, 6.0, 6.0)),
            rec("Q/C", "German", "English", listOf(9.0, 9.0, 9.0, 9.0)), rec("Q/D", "German", "English", listOf(2.0, 2.0, 2.0, 2.0)),
            // An older, better result of D for the same direction doesn't count: the newest one does.
            rec("Q/D", "German", "English", listOf(10.0, 10.0, 10.0, 10.0), at = 0L),
        )
        assertEquals(listOf("Q/C", "Q/A", "Q/B", "Q/D"), TranslateTest.table(h).map { it.id })
        assertEquals(setOf("Q/C", "Q/A", "Q/B"), TranslateTest.top(h))
        assertEquals(8.5, TranslateTest.table(h).first { it.id == "Q/A" }.mark, 1e-9)
        assertEquals(listOf(10.0, 9.0, 8.0, 7.0), TranslateTest.table(h).first { it.id == "Q/A" }.levels.take(TranslateTexts.MARKED))
        // No result at all: every chat model carries it, as before.
        assertNull(TranslateTest.top(emptyList()))
        TranslateTop.ids = null
        assertTrue(TranslateTop.has("Q/Any"))
        TranslateTop.ids = TranslateTest.top(h)
        assertTrue(TranslateTop.has("Q/A") && !TranslateTop.has("Q/D"))
        TranslateTop.ids = null
    }

    @Test fun aRecordSurvivesBeingKept() {
        val r = rec("Q/A", "Turkish", "English", listOf(10.0, Double.NaN, 4.0, 0.0)).copy(took = 31.5, gradedS = 12.0, judgeId = "Q/J")
        val back = TranslateRecord.from(JSONObject(r.json().toString()))
        assertEquals(r.copy(texts = emptyList(), whys = emptyList()), back.copy(marks = r.marks).also { assertTrue(back.marks[1].isNaN() && back.marks[2] == 4.0) })
        assertTrue(r.unreviewed && !rec("Q/A", "German", "English", listOf(1.0)).unreviewed)
        assertEquals(14.0 / 3, r.mark, 1e-9)
        assertEquals(31.5, back.took, 1e-9)
    }

    @Test fun theSpecCarriesEverythingTheNasAsks() {
        val a = ModelInfo(id = "Q/A", name = "A", type = "Text Generation", npuUsage = 10.0, loadTimeSec = 5, status = "stopped", busy = false)
        val s = TranslateTest.spec(listOf(a), a, null, listOf("English", "German"))
        assertEquals(5, s.getJSONObject("texts").getJSONArray("German").length())   // four levels and the prose passage
        assertEquals(QUALITY_SEED, s.getInt("seed"))
        assertEquals(translateSystem("German"), s.getJSONObject("systems").getString("German"))
        assertTrue(!s.has("judge2") && s.getString("grade_scale") == TranslateTest.GRADE_SCALE)
        assertEquals("translate" to 2.0, JobTime.units("translate", s))
    }
}
