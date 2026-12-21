package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.84 "nothing lost without a word": the small rules, with the figures they were made for. */
class NothingLostTest {
    // A connector's secret the phone can no longer decrypt stays when the form sends an empty value for it.
    @Test fun anUnreadableSecretStaysOnlyWhenNothingNewIsTyped() {
        assertTrue(keepsStored(newEmpty = true, storedUnreadable = true))
        assertFalse(keepsStored(newEmpty = false, storedUnreadable = true)) // a new value replaces it
        assertFalse(keepsStored(newEmpty = true, storedUnreadable = false)) // cleared by you: cleared
    }

    // Backups: 210,000 rounds until 5.8.83, 600,000 from 5.8.84; both open. Outside 100,000 to 2,000,000: damaged.
    @Test fun oldAndNewBackupsOpenAndAMadeUpNumberDoesNot() {
        assertTrue(Backup.roundsOk(210_000))
        assertTrue(Backup.roundsOk(600_000))
        assertFalse(Backup.roundsOk(99_999))
        assertFalse(Backup.roundsOk(5_000_000)) // allowed until 5.8.83: minutes of work for a made-up file
        assertFalse(Backup.roundsOk(-1))
    }

    // "Done" notices started at 100 after every start of the app; the fixed ones are 1, 2 and 7501 to 7504.
    @Test fun doneNoticesStartAboveTheFixedNumbersAndDifferFromStartToStart() {
        val a = doneStart(1_797_847_200_000) // 21 Dec 2026
        val b = doneStart(1_797_847_201_000) // a second later
        assertTrue(a > 7504)
        assertTrue(b > a)
        assertTrue(doneStart(Long.MAX_VALUE) > 7504) // never negative, whatever the clock says
    }

    @Test fun theSystemTestNoticeNoLongerSharesTheAlertsNumber() {
        // 7502 and 7503 are the NPU alerts' (Alerts.kt); the system test's notice had 7502 too.
        assertEquals(5, setOf(Notifier.WORK_ID, Notifier.HEAT_ID, Notifier.SYSTEM_TEST_ID, 7502, 7503).size)
    }

    // Read text: page 3 of 5 fails after two were read.
    @Test fun aFailedPageSaysWhereTheReadingEnded() {
        assertEquals("(Only pages 1 to 2 of 5 were read: page 3 failed: The Tiiny is busy.)", pagesCutNote(2, 5, "The Tiiny is busy"))
        assertEquals("(Only page 1 of 2 was read: page 2 failed.)", pagesCutNote(1, 2, ""))
    }

    @Test fun fewerImagesThanAskedIsSaid() {
        assertEquals("2 of 4 made", madeOf(2, 4))
        assertNull(madeOf(4, 4))
        assertNull(madeOf(1, 1))
    }

    @Test fun theSlidersClock() {
        assertEquals("0:00", clock(0))
        assertEquals("0:07", clock(7_400))
        assertEquals("3:25", clock(205_000))
        assertEquals("1:02:03", clock(3_723_000))
        assertEquals("0:00", clock(-5))
    }

    @Test fun theSlidersPlace() {
        assertEquals(0.5f, seekPart(102_500, 205_000), 0.0001f)
        assertEquals(0f, seekPart(10, 0), 0f) // the length isn't known yet
        assertEquals(1f, seekPart(300_000, 205_000), 0f)
    }

    @Test fun aSoundThatWontPlaySaysSo() {
        val said = cantPlay("the file is gone")
        assertTrue("the file is gone" in said)
        assertTrue(said.split(Regex("(?<=[.!?])\\s+")).all { it.length <= 260 })
    }

    // A video's frame for its tile: 1280 × 720 and upright 720 × 1280 clips; a small one stays.
    @Test fun aFramesSizeForATile() {
        assertEquals(384 to 216, frameSize(1280, 720))
        assertEquals(216 to 384, frameSize(720, 1280))
        assertEquals(320 to 240, frameSize(320, 240))
        assertEquals(384 to 1, frameSize(4000, 2))
    }

    @Test fun aDecoderThatStandsStillFor20SecondsIsGivenUp() {
        assertFalse(decodeStalled(1_000, 21_000))
        assertTrue(decodeStalled(1_000, 21_001))
    }

    // Undo in Automate: only what the change touched is queued again.
    @Test fun undoQueuesOnlyTheChangedAutomations() {
        val news = Automation("a1", "Morning news", time = "07:00")
        val mail = Automation("a2", "Mail digest", time = "18:30")
        val gone = Automation("a3", "Calendar", time = "06:45")
        // Before: three. Now: the mail one moved to 19:00, the calendar one deleted, the news one untouched.
        assertEquals(listOf(mail, gone), changedBy(listOf(news, mail, gone), listOf(news, mail.copy(time = "19:00"))))
        assertEquals(emptyList<Automation>(), changedBy(listOf(news), listOf(news)))
    }

    @Test fun aLateNasRunIsSaidInOneShortSentenceEach() {
        val said = nasRunLate("Morning news")
        assertTrue("Morning news" in said && "16 minutes" in said)
        assertTrue(said.split(Regex("(?<=[.!?])\\s+")).all { it.length <= 260 })
        assertTrue("unnamed" in nasRunLate(""))
    }

    // A song's progress: the NAS's song was at 80% before this one began; this one is at 10%.
    @Test fun anotherSongsProgressIsNotShownAsThisOnes() {
        val sessions = listOf(Triple("nas-1", "running", 0.8), Triple("mine", "running", 0.1), Triple("old", "completed", 1.0))
        assertEquals(0.1, songProgress(sessions, before = setOf("nas-1", "old")), 0.0)
        // Until 5.8.83 (nothing left out): the other song's 80%.
        assertEquals(0.8, songProgress(sessions, before = emptySet()), 0.0)
        // A Tiiny that names no sessions: as before.
        assertEquals(0.4, songProgress(listOf(Triple("", "running", 0.4)), setOf("x")), 0.0)
        assertEquals(0.0, songProgress(emptyList(), emptySet()), 0.0)
    }

    @Test fun aSessionsName() {
        assertEquals("s1", sessionId(JSONObject().put("session_id", "s1").put("id", "x")))
        assertEquals("x", sessionId(JSONObject().put("id", "x")))
        assertEquals("", sessionId(JSONObject()))
    }

    // Project search vectors: kept under the model and its version.
    @Test fun vectorsOfAnotherVersionAreMadeAgain() {
        val m = "Qwen/Qwen3-Embedding-0.6B"
        assertEquals("$m@1.2.0", vecTag(m, "1.2.0"))
        assertEquals(m, vecTag(m, ""))
        assertTrue(vecTagFits("$m@1.2.0", m, "1.2.0"))
        assertTrue(vecTagFits(m, m, "1.2.0")) // kept before 5.8.84: taken as this version's
        assertFalse(vecTagFits("$m@1.1.0", m, "1.2.0")) // the model was updated since
        assertFalse(vecTagFits("BAAI/bge-m3", m, "1.2.0"))
    }

    // "Not home" Wi-Fis: the newest twelve stay, the oldest goes.
    @Test fun theOldestGoesWhenTheListIsFull() {
        val order = (1..12).map { "wifi$it" }
        val next = keepNewest(order, order.toSet(), "wifi13", 12)
        assertEquals((2..13).map { "wifi$it" }, next)
        // Named again: it moves to the end, nothing goes.
        assertEquals(listOf("b", "c", "a"), keepNewest(listOf("a", "b", "c"), setOf("a", "b", "c"), "a", 12))
        // Kept before there was an order: those count as oldest.
        assertEquals(listOf("y", "z", "new"), keepNewest(emptyList(), setOf("x", "y", "z"), "new", 3))
    }

    // A chat answered on the NAS: under Text with its own chip, not under Image → Describe.
    @Test fun aNasAnswerIsFiledUnderText() {
        val e = ResultEntry("r1", "answer", "Answer: Compare the two offers", emptyList(), "…", "", 0L)
        assertEquals(ANSWER, toolOf(e))
        assertEquals("text", categoryOf(toolOf(e)).id)
        assertEquals("describe", toolOf(e.copy(kind = "description")))
        val text = CATEGORIES.first { it.id == "text" }
        assertEquals(listOf("classify", "embed", "rerank", ANSWER), galleryTools(text, hasAnswers = true))
        assertEquals(listOf("classify", "embed", "rerank"), galleryTools(text, hasAnswers = false))
        assertEquals(CATEGORIES.first { it.id == "image" }.tools, galleryTools(CATEGORIES.first { it.id == "image" }, true))
        assertTrue(ANSWER in CHOICES)
    }

    // Deleting a chat: only what is still in the Gallery is asked about, each once.
    @Test fun aChatsResultsStillInTheGallery() {
        fun r(id: String) = ResultEntry(id, "image", "Image: $id", listOf("$id-image.png"), "", "", 0L)
        val made = listOf(r("a"), r("b"), r("a"), r("c"))
        assertEquals(listOf("a", "c"), stillInGallery(made, setOf("a", "c", "zz")).map { it.id })
        assertEquals(emptyList<ResultEntry>(), stillInGallery(made, emptySet()))
    }

    @Test fun whatTheUndoLineSays() {
        assertEquals("\"Holiday plans\" deleted.", chatDeletedSaid("Holiday plans", 0))
        assertEquals("\"Holiday plans\" deleted, with 1 result.", chatDeletedSaid("Holiday plans", 1))
        assertEquals("\"Holiday plans\" deleted, with 3 results.", chatDeletedSaid("Holiday plans", 3))
    }

    // Fits learnt. 19 Dec 2026: d3-lite's start failed three times with 6.4 GB of NPU memory free.
    @Test fun aFailedStartIsRememberedByItsFreeMemory() {
        assertEquals(6.4, FitsLearnt.afterFail(null, 6.4), 0.0)
        assertEquals(6.4, FitsLearnt.afterFail(6.4, 5.3), 0.0) // the largest stays
        assertEquals(7.1, FitsLearnt.afterFail(6.4, 7.1), 0.0)
    }

    @Test fun roomIsMadeFirstAtThatLevelOrLower() {
        assertTrue(FitsLearnt.roomFirst(6.4, 6.4))
        assertTrue(FitsLearnt.roomFirst(6.4, 5.3))
        assertFalse(FitsLearnt.roomFirst(6.4, 9.5)) // with the helper out there was room
        assertFalse(FitsLearnt.roomFirst(null, 5.3)) // nothing learnt
        assertFalse(FitsLearnt.roomFirst(6.4, null)) // the Tiiny doesn't say how much is free
    }

    @Test fun aStartThatWorksAtThatLevelClearsIt() {
        assertNull(FitsLearnt.afterLoad(6.4, 6.0))
        assertEquals(6.4, FitsLearnt.afterLoad(6.4, 9.5)!!, 0.0) // it worked with more free: says nothing about 6.4
        assertEquals(6.4, FitsLearnt.afterLoad(6.4, null)!!, 0.0)
        assertNull(FitsLearnt.afterLoad(null, 3.0))
    }

    @Test fun theStoreForgetsAndRemembersWithoutAPhone() {
        val m = "vllm-sr/d3-lite-test"
        FitsLearnt.failed(m, 6.4)
        FitsLearnt.failed(m, 5.3)
        assertEquals(6.4, FitsLearnt.of(m)!!, 0.0)
        assertFalse(FitsLearnt.loaded(m, 9.5))
        assertTrue(FitsLearnt.loaded(m, 6.0))
        assertNull(FitsLearnt.of(m))
        FitsLearnt.failed(m, null) // not measured: nothing learnt
        assertNull(FitsLearnt.of(m))
    }

    // The free memory is asked of the Tiiny at the moment of the load: 41.5 of 47.9 GB used leaves 6.4 GB.
    @Test fun freeMemoryFromTheTiinysStatus() {
        val o = JSONObject("""{"devices":[{"mem_used_mb":42496,"mem_total_mb":49050,"util_percent":3}]}""")
        assertEquals(6.4, Tools.freeFromStatus(o)!!, 0.001)
        assertNull(Tools.freeFromStatus(JSONObject("""{"devices":[{"util_percent":3}]}""")))
        assertNull(Tools.freeFromStatus(JSONObject("{}")))
    }

    // A job's own load is left to the job: Models' watch neither learns nor clears for it.
    @Test fun aJobsLoadIsItsOwnForTenMinutes() {
        val m = "vllm-sr/d3-lite-job"
        assertFalse(FitsLearnt.byJob(m, 1_000_000))
        FitsLearnt.jobLoads(m, 1_000_000)
        assertTrue(FitsLearnt.byJob(m, 1_000_000 + 35_000))
        assertTrue(FitsLearnt.byJob(m, 1_000_000 + 600_000))
        assertFalse(FitsLearnt.byJob(m, 1_000_000 + 600_001))
    }
}
