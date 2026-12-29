package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.141: seven more Start tiles; built-in picks for Scientific work; Video's second pick. */
class Step141Test {
    @Test fun `the new test tiles are of the Test type and open a part the Tests page has`() {
        for (key in listOf("memorytest", "reusetest", "sciencetest", "temperaturetest", "translatetest")) assertEquals(key, "Test" to null, StartLook.typeOf(key))
        assertTrue(TEST_PARTS.containsAll(listOf("memory", "reuse", "temperature", "translate")))
    }

    @Test fun `the text tools' tiles are Create's Text kind and name tools Create has`() {
        for (key in listOf("classify", "embed", "rerank")) {
            assertEquals(key, "Create" to "Text", StartLook.typeOf(key))
            assertTrue(key, key in CATEGORIES.first { it.id == "text" }.tools)
        }
    }

    @Test fun `Scientific work and Video have their built-in picks`() {
        val picks = Recs.basePicks()
        assertEquals(listOf("Qwen/Qwen3.8-27B", "RadixArk/DaisyRose-27B-Turbo"), picks["science"])   // 5.8.152
        assertEquals(listOf("lightx2v/MiniMax-H3-Turbo", "Pika-Labs/Pika-H3-Flex-Turbo"), picks["video"])
        assertTrue(Recs.NO_BUILT_IN.isEmpty())
        // Ranked by the Science test since 5.8.153.
        assertTrue("science" in RecRank.RANKED)
    }
}
