package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "?" pages' texts (5.8.68): named models in bold, and no sentence that runs on. */
class GuideTextTest {
    private val steps = WELCOME_TOUR + (0..11).flatMap { pageGuide(it).second }

    @Test fun everyModelOnTheListStandsInAPage() {
        for (name in GUIDE_MODELS) assertTrue("$name is on the list but in no page", steps.any { boldRanges(it.text, GUIDE_MODELS).any { r -> it.text.substring(r.first, r.last + 1) == name } })
    }

    @Test fun noSentenceRunsPast260Characters() {
        val long = steps.flatMap { s -> s.text.split(Regex("(?<=[.!?])\\s+")).filter { it.length > 260 }.map { s.title + ": " + it.take(60) } }
        assertEquals(emptyList<String>(), long)
    }

    /** A step is one subject (5.9.5): a longer text is two steps. */
    @Test fun noStepRunsPast1200Characters() {
        assertEquals(emptyList<String>(), steps.filter { it.text.length > 1_200 }.map { it.title + ": " + it.text.length })
    }

    @Test fun aNameIsMarkedWholeAndTheLongestWins() {
        val names = listOf("Qwen-Image", "Qwen-Image-2.1-PE-T2I", "MOSS-TTS-Nano", "GLM-OCR")
        fun marked(text: String) = boldRanges(text, names).map { text.substring(it.first, it.last + 1) }
        assertEquals(listOf("Qwen-Image", "Qwen-Image-2.1-PE-T2I"), marked("With Qwen-Image's enhancer (Qwen-Image-2.1-PE-T2I) on."))
        assertEquals(listOf("GLM-OCR", "GLM-OCR"), marked("GLM-OCR: load it first. Then GLM-OCR."))
        assertEquals(emptyList<String>(), marked("MOSS-TTS-Nano-100M and xGLM-OCR are other words."))
        assertEquals(emptyList<String>(), boldRanges("Nothing named here.", names))
    }

    @Test fun downloadsSignIsDrawnAndNotTheJumpSign() {
        assertTrue(SIGN_DOWNLOAD in LINE_ICONS)
        assertTrue("⤓" in LINE_ICONS && "⤒" in LINE_ICONS)
        assertEquals(setOf(SIGN_DOWNLOAD), ALWAYS_DRAWN.keys)
    }
}
