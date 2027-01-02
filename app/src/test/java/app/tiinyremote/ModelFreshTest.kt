package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFreshTest {
    // 22 Dec 2026: Qwen-Image-2.1 was updated (133 s an image, before 205 s; 63% of the NPU, before 52%).
    @Test fun onlyAnUpdatedModelStartsAfresh() {
        val kept = mapOf("Qwen/Qwen-Image-2.1" to "20261101", "vllm-sr/d3-lite" to "20261029", "new/Model" to "")
        val now = mapOf("Qwen/Qwen-Image-2.1" to "20261222", "vllm-sr/d3-lite" to "20261029", "new/Model" to "20261218", "blank/Now" to "")
        assertEquals(listOf("Qwen/Qwen-Image-2.1"), ModelFresh.changed(kept, now))
        assertTrue(ModelFresh.changed(emptyMap(), now).isEmpty())   // seen for the first time: nothing to forget
    }

    @Test fun aModelsTestDurationsAreToldByIdNameAndPair() {
        val names = setOf("Qwen3.8-27B")
        assertTrue(TestTime.isOf("reuse|Qwen/Qwen3.8-27B", "Qwen/Qwen3.8-27B", names))
        assertTrue(TestTime.isOf("quality|Qwen3.8-27B", "Qwen/Qwen3.8-27B", names))
        assertTrue(TestTime.isOf("speed|Qwen3.8-27B + d3-lite", "Qwen/Qwen3.8-27B", names))
        assertTrue(!TestTime.isOf("speed|DaisyRose-27B-Turbo + d3-lite", "Qwen/Qwen3.8-27B", names))
        assertTrue(!TestTime.isOf("quality|Qwen3.8-27B-Turbo", "Qwen/Qwen3.8-27B", names))
    }
}
