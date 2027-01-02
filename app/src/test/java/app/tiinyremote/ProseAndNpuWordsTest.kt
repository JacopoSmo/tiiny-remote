package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.110: prose in every language, the NPU's state in words, a same-named project file asks, the upload trial on a free Tiiny. */
class ProseAndNpuWordsTest {
    @Test fun theEightNewPassages() {
        val p = TranslateTexts.PROSE
        assertTrue(p.getValue("Czech").text.startsWith("Pan Rybka se najednou zastavil") && p.getValue("Czech").text.endsWith("nedotčený sníh."))
        assertTrue("ґанком" in p.getValue("Ukrainian").text)   // the page's letter, not the file's hidden text ("Ганком")
        assertTrue(p.getValue("Korean").text.endsWith("불고 있는 것이다."))
        assertTrue(p.getValue("Polish").text.startsWith("Przestała bywać u sąsiadów"))
        assertTrue(p.getValue("Russian").text.endsWith("суконною покромкой."))
        assertTrue(p.getValue("Turkish").text.startsWith("Gümüş gibi parlayan"))
        assertTrue(p.getValue("Hindi").text.endsWith("न की हो।"))
        assertTrue(p.getValue("Arabic").text.endsWith("…"))   // cut, and marked so
        for (l in listOf("Arabic", "Czech", "Hindi", "Korean", "Polish", "Russian", "Turkish", "Ukrainian")) {
            assertTrue(l, "Literary prose (" in p.getValue(l).key && "Project Gutenberg" !in p.getValue(l).source)
            assertEquals(l, TranslateTexts.MARKED + 1, TranslateTexts.TEXTS.getValue(l).size)
        }
    }

    @Test fun theNpuStateInWords() {
        assertNull(NpuState.words(null))
        assertNull(NpuState.words(""))
        assertNull(NpuState.words("ready"))
        assertNull(NpuState.words(" Ready "))
        assertNull(NpuState.words("error"))            // a fault has its own line
        assertNull(NpuState.words("reset_failed"))
        assertEquals("The NPU is restarting (the Tiiny says: resetting).", NpuState.words("resetting"))
        assertEquals("The NPU is being checked (the Tiiny says: verifying).", NpuState.words("VERIFYING"))
        assertEquals("NPU state, as the Tiiny says it: scheduled.", NpuState.words("scheduled"))
        assertEquals("NPU state, as the Tiiny says it: odd state.", NpuState.words("odd <state>"))
    }

    @Test fun aSameNamedProjectFileAsks() {
        assertEquals(emptyList<String>(), SameName.names(listOf("a.txt", "b.txt"), listOf("c.txt")))
        assertEquals(listOf("b.txt"), SameName.names(listOf("a.txt", "b.txt", "b.txt"), listOf("b.txt", "c.txt")))
        assertEquals("Replace b.txt?", SameName.title(listOf("b.txt")))
        assertEquals("Replace 3 files?", SameName.title(listOf("a", "b", "c")))
        val one = SameName.text(listOf("b.txt"), 0)
        assertTrue(one.startsWith("This project already has a file of that name. ") && one.endsWith("skips the new one."))
        assertTrue(SameName.text(listOf("b.txt"), 1).endsWith(" The other file goes in either way."))
        val many = SameName.text((1..7).map { "f$it" }, 2)
        assertTrue("f1, f2, f3, f4, f5 and 2 more. " in many && many.endsWith(" The other 2 files go in either way."))
    }

    @Test fun theUploadTrialNeedsANasThatSaysItIsFree() {
        assertTrue(AskedOnce.nasFree(set = false, jobs = null))                       // no NAS agent: nothing to wait for
        assertFalse(AskedOnce.nasFree(set = true, jobs = null))                       // not known isn't free (the fault of 25 Dec)
        assertTrue(AskedOnce.nasFree(set = true, jobs = emptyList()))
        assertTrue(AskedOnce.nasFree(set = true, jobs = listOf("done", "queued")))
        assertFalse(AskedOnce.nasFree(set = true, jobs = listOf("done", "running")))
        assertTrue(AskedOnce.UPLOAD_NAME in AskedOnce.ALL && AskedOnce.UPLOAD_NAME != "Upload once")   // asked again
        assertTrue("says nothing either way" in AskedOnce.readSaid(200, "Let me look at the image", 4172, "", cut = true))
        assertTrue("read the image right" in AskedOnce.readSaid(200, "4172", 4172, "", cut = true))
        assertEquals("2.10.3", NasAgent.NEWEST)
    }
}
