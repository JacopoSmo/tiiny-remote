package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.111: the New models switch, Gaps' missing prose marks, the dialogs' height. */
class NewModelsTest {
    private fun m(id: String, type: String = "Image-Text-to-Text", npu: Double = 20.0, version: String = "v1") =
        ModelInfo(id = id, name = id.substringAfterLast('/'), type = type, npuUsage = npu, loadTimeSec = null, status = "stopped", busy = false, versionLabel = version)

    private fun facts(tried: Set<String> = emptySet(), helper: ModelInfo? = null, memory: Set<String> = emptySet(), reuse: Set<String> = emptySet(),
                      translate: Set<String> = emptySet(), speed: Set<String> = emptySet()) =
        NewFacts(memory, reuse, translate, speed, { it in tried }, helper)

    @Test fun aModelWithoutAResultIsNew() {
        val gemma = m("g/gemma", npu = 37.0)
        val daisy = m("r/Daisy", npu = 56.0)
        val big = m("q/Big", npu = 90.0)
        val image = m("q/Image", type = "Text-to-Image")
        val helper = m("q/Helper", npu = 24.0)
        val all = listOf(gemma, daisy, big, image, helper)
        val open = newModels(all, facts(helper = helper, memory = setOf("r/Daisy", "q/Helper", "q/Image"), reuse = setOf("r/Daisy", "q/Helper"),
            translate = setOf("r/Daisy"), speed = setOf(daisy.testKey, helper.testKey)))
        // Memory: every kind of model; here the two never measured.
        assertEquals(listOf("q/Big", "g/gemma"), open.getValue("memory").map { it.id })
        // Reuse and Translate: chat models only (the image model is never asked).
        assertEquals(listOf("q/Big", "g/gemma"), open.getValue("reuse").map { it.id })
        assertEquals(listOf("q/Big", "g/gemma", "q/Helper"), open.getValue("translate").map { it.id })
        // Speed: with the helper, where the two fit together (90 + 24 doesn't); never the helper with itself.
        assertEquals(listOf("g/gemma"), open.getValue("speed").map { it.id })
    }

    @Test fun triedOncePerVersionAndNoSpeedWithoutAHelper() {
        val gemma = m("g/gemma", npu = 37.0)
        assertEquals(setOf("memory", "reuse", "translate"), newModels(listOf(gemma), facts()).keys)
        val tried = setOf(newKey("memory", gemma), newKey("reuse", gemma), newKey("translate", gemma))
        assertTrue(newModels(listOf(gemma), facts(tried)).isEmpty())
        // Another version of the model: new again.
        assertEquals(setOf("memory", "reuse", "translate"), newModels(listOf(gemma.copy(versionLabel = "v2")), facts(tried)).keys)
        assertEquals("new:memory:${gemma.testKey}:${gemma.versionLabel}", newKey("memory", gemma))
    }

    @Test fun theSwitchSaysWhatIsOpen() {
        val gemma = m("g/gemma")
        assertEquals("Nothing open.", newModelsSaid(emptyMap(), helper = true, grader = true))
        assertEquals("Open: Memory 1, Translate 1. Speed needs a helper (Settings). Translate needs a grader first.",
            newModelsSaid(mapOf("translate" to listOf(gemma), "memory" to listOf(gemma)), helper = false, grader = false))
        assertEquals("Nothing open. Speed needs a helper (Settings).", newModelsSaid(emptyMap(), helper = false, grader = false))
        assertEquals("New models · Memory test, 3 models", newTitle("memory", 3))
        assertEquals("New models · Reuse check, 1 model", newTitle("reuse", 1))
        assertEquals("New models · Speed test, 2 pairs", newTitle("speed", 2))
        assertEquals("New models · Translate test, 4 models", newTitle("translate", 4))
        assertEquals(listOf("memory", "reuse", "speed", "translate"), NEW_KINDS)
    }

    private fun rec(id: String, from: String, to: String, at: Long, marks: List<Double>) =
        TranslateRecord(at = at, id = id, name = id, os = "0.1.64", by = "NAS", from = from, to = to, marks = marks, judge = "J")

    @Test fun aTranslateResultWithoutItsProseMarkIsAGap() {
        val langs = setOf("Czech", "English")
        val four = listOf(9.0, 8.0, 7.0, 6.0)
        // Czech got its passage later: a result with four marks lacks the fifth. German has none: nothing is missing.
        assertEquals(setOf("a"), noProse(listOf(rec("a", "Czech", "English", 1, four), rec("b", "German", "English", 1, four)), langs, 4))
        // Run again since, with the mark: no gap. An ungraded prose mark (NaN) is one.
        assertTrue(noProse(listOf(rec("a", "Czech", "English", 1, four), rec("a", "Czech", "English", 2, four + 5.0)), langs, 4).isEmpty())
        assertEquals(setOf("a"), noProse(listOf(rec("a", "English", "Czech", 3, four + Double.NaN)), langs, 4))
        // Only the newest result of a direction counts, each direction by itself.
        assertEquals(setOf("a"), noProse(listOf(rec("a", "Czech", "English", 2, four + 5.0), rec("a", "English", "Czech", 1, four)), langs, 4))
        assertEquals("prose:translate:${m("g/gemma").testKey}", proseKey(m("g/gemma")))
    }

    @Test fun aDialogLeavesRoomAroundIt() {
        assertTrue(DIALOG_MAX_HEIGHT in 0.7f..0.9f)
    }
}
