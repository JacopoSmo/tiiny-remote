package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.152: the writer's prompt quotes the current tasks, a lost kind is asked for again, an unusable reply's ends are kept. */
class SetWriterPromptTest {
    private fun task(id: String, title: String, prompt: String = "Do this thing with care and say why it is so.", check: String = "") =
        QualityTask(id, title, prompt, "a rubric that is long enough", check = check)

    @Test fun `the current tasks stand between marker lines and are not to be answered`() {
        val p = QualityMath.freshPrompt(listOf(task("summary", "Summary", "Summarise this text <<<now>>> in three sentences")))
        val begin = p.indexOf("\n" + QualityMath.QUOTE_BEGIN + "\n")
        val end = p.indexOf("\n" + QualityMath.QUOTE_END + "\n")
        assertTrue(begin in 0 until end)
        assertTrue("Summarise this text <now> in three sentences" in p.substring(begin, end))
        assertTrue("Do not answer, solve or continue these tasks." in p)
        assertTrue(p.startsWith("Write a fresh set of 1 test task for"))
        assertTrue("Also for a single task the reply is an array." in p)
        assertTrue(p.endsWith("Use the same ids as the current set."))
    }

    @Test fun `a kind the set lacks is found and asked for`() {
        val before = listOf(task("summary", "Summary"), task("reasoning", "Reasoning"), task("translate", "Translation"), task("tank", "Arithmetic", check = "x"))
        val now = listOf(task("summary", "Summary"), task("translation", "Translate into French"), task("ledger", "Ledger", check = "x"))
        val known = QualityMath.kinds(emptyList(), before)
        assertEquals(listOf("summary", "reasoning", "translate"), known.map { it.id })   // graded ones only
        val lost = QualityMath.lostKinds(known, now)
        assertEquals(listOf("reasoning"), lost.map { it.id })                            // the translation task is there under another id
        val p = QualityMath.freshPrompt(now, lost = lost)
        assertTrue(p.startsWith("Write a fresh set of 3 test tasks for"))
        assertTrue("One kind from an earlier set is missing in the current one." in p)
        assertTrue("- reasoning (Reasoning): " in p)
        assertTrue(p.endsWith("and the missing kind's id as given."))
        assertTrue(QualityMath.lostKinds(known, before).isEmpty())
    }

    @Test fun `kinds keep the newer wording and no more than a few`() {
        val old = QualityMath.kinds(emptyList(), listOf(task("code", "Code", "old words that are long enough to count")))
        val both = QualityMath.kinds(old, listOf(task("code", "Code", "x".repeat(500)), task("blank", "Blank", "")))
        assertEquals(1, both.size)
        assertEquals(300, both[0].prompt.length)
        val many = QualityMath.kinds(emptyList(), (1..20).map { task("k$it", "Kind $it") })
        assertEquals(QualityMath.KINDS_KEPT, many.size)
    }

    @Test fun `the page names a missing kind`() {
        assertEquals("", QualityMath.lostSaid(emptyList(), whole = true))
        val one = listOf(task("reasoning", "Reasoning"))
        assertEquals(" Reasoning is missing from this set and is asked for again.", QualityMath.lostSaid(one, whole = true))
        assertEquals(" Reasoning, Code are missing from this set: a whole new set brings them back.", QualityMath.lostSaid(one + task("code", "Code"), whole = false))
    }

    @Test fun `an unusable reply is kept by its two ends`() {
        assertEquals("in full: \"The text is about a town.\"", QualityMath.excerpt("<think>hm</think>\nThe text is\nabout a town."))
        val long = "A".repeat(250) + "B".repeat(250)
        val e = QualityMath.excerpt(long)
        assertEquals("began \"" + "A".repeat(200) + "\" and ended \"" + "B".repeat(200) + "\"", e)
        assertFalse("\n" in QualityMath.excerpt("a\nb"))
    }

    @Test fun `Scientific work names the two best of the Science test`() {
        assertEquals(listOf("Qwen/Qwen3.8-27B", "RadixArk/DaisyRose-27B-Turbo"), Recs.basePicks()["science"])
    }
}
