package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The review's web research keeps only benchmark rows with numbers, and leaves models without safety training out. */
class ResearchTest {
    @Test
    fun cardRowsKeepOnlyBenchmarksWithNumbers() {
        val card = "---\nlicense: mit\n---\n# X\nIntro: a great benchmark score.\n| Benchmark | X-27B |\n|---|---|\n" +
            "| GPQA | 71.2 |\n| Params | 27B |\n| AIME25 | 85.0 |\n- MMLU-Pro: 78.1\nLicense: apache"
        assertEquals(listOf("Benchmark | X-27B", "GPQA | 71.2", "AIME25 | 85.0", "MMLU-Pro: 78.1"), Recs.cardRows(card))
    }

    @Test
    fun tablesWithBenchmarksAsColumns() {
        val card = "| Model | WER | SIM |\n|---|---|---|\n" + (0 until 9).joinToString("") { "| Other$it | $it.1 | 0.6 |\n" } +
            "| OmniVoice | 1.2 | 0.7 |\n| Note | n/a | n/a |"
        val rows = Recs.cardRows(card, Recs.namePattern("k2-fsa/OmniVoice"))
        assertEquals("Model | WER | SIM", rows[0])
        assertTrue("OmniVoice | 1.2 | 0.7" in rows)
        assertTrue("Other5 | 5.1 | 0.6" in rows)
        assertFalse("Other6 | 6.1 | 0.6" in rows)
        assertFalse("Note | n/a | n/a" in rows)
    }

    @Test
    fun proseIsNoFinding() {
        assertTrue(Recs.cardRows("Most models score well on this benchmark; the power of it is certain.").isEmpty())
    }

    @Test
    fun uncensoredModelsAreNoCandidates() {
        assertTrue(Recs.uncensored("huihui-ai/Huihui-Ornith-1.5-35B-A3B-abliterated-Turbo"))
        assertTrue(Recs.uncensored("trohrbaugh/Qwen3.8-27B-heretic-ara-Turbo"))
        assertTrue(Recs.uncensored("abenzerps/Qwen-Image-2.1-Uncensored-Quantized"))
        assertFalse(Recs.uncensored("NousResearch/Arete-27B-Turbo"))
    }
}
