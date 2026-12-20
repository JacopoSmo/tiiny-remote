package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The one order in which models make room and are loaded back (5.8.65, the user's rule of 18 Dec 2026). Before, three
 * orders answered the same question (helper and d3 last; helper and d3 first; the smallest that frees enough), and
 * loading back went the smallest first while Always ready loaded the largest first.
 */
class PickRoomTest {
    /** The models and shares of 18 Dec 2026 10:05, from the app's log. */
    private val daisy = "RadixArk/DaisyRose-27B-Turbo"
    private val helper = "Qwen/Qwen3.5-9B-Turbo"
    private val d3 = "vllm-sr/d3-lite"
    private val parakeet = "nvidia/Parakeet-TDT-0.6B-V3"
    private val loaded = mapOf(
        daisy to 56.0, "OpenMOSS-Team/MOSS-TTS-Nano-100M" to 0.0, "k2-fsa/OmniVoice" to 2.0, "PaddlePaddle/PP-OCRv6-Medium" to 1.0,
        parakeet to 5.0, "Qwen/Qwen3-Embedding-0.6B" to 1.0, "Qwen/Qwen3-Reranker-0.6B" to 2.0, helper to 24.0, d3 to 7.0,
    )
    private val roles = Tools.Roles(helper, setOf(d3), setOf(daisy, helper))
    private val noHelper = Tools.Roles(null, setOf(d3), setOf(daisy, helper))

    @Test fun theHelperGoesFirst() {
        // Unlimited-Ocr needed 6%: the helper, not DaisyRose (5.8.63) and not the decision model (5.8.64).
        assertEquals(listOf(helper), Tools.roomOrder(loaded, 6.0, roles))
        assertEquals(listOf(helper), Tools.roomOrder(loaded, 24.0, roles))
    }

    @Test fun theDecisionModelOnlyAfterTheHelper() {
        assertEquals(listOf(helper, d3), Tools.roomOrder(loaded, 30.0, roles))
        // More than both: the other small ones, the largest first; what isn't needed after all stays.
        assertEquals(listOf(helper, d3, parakeet), Tools.roomOrder(loaded, 33.0, roles))
    }

    @Test fun withoutAHelperTheDecisionModelComesAfterTheSmallOnes() {
        val now = loaded - helper
        assertEquals(listOf(parakeet), Tools.roomOrder(now, 5.0, noHelper))
        assertEquals(listOf(parakeet, "Qwen/Qwen3-Reranker-0.6B"), Tools.roomOrder(now, 6.0, noHelper))
        // All the small ones together free 11%: for 13% the decision model has to go too. Then not all the small ones
        // are needed, and the smallest stay loaded.
        assertEquals(setOf(parakeet, "k2-fsa/OmniVoice", d3), Tools.roomOrder(now, 13.0, noHelper).toSet())
        assertEquals(false, d3 in Tools.roomOrder(now, 11.0, noHelper))
    }

    @Test fun theMainModelLastAndThenWithoutTheSmallOnes() {
        // 60% is more than helper, d3 and the small ones free (42%): the main model has to go, and with it the helper
        // is enough, so the decision model and the small ones stay.
        assertEquals(listOf(helper, daisy), Tools.roomOrder(loaded, 60.0, roles))
        assertEquals(emptyList<String>(), Tools.roomOrder(loaded, 120.0, roles))
        assertEquals(emptyList<String>(), Tools.roomOrder(loaded, 0.0, roles))
    }

    @Test fun whatTheJobNeedsGoesOnlyWhenNothingElseIsEnough() {
        val stay = setOf(daisy, "PaddlePaddle/PP-OCRv6-Medium")
        assertEquals(listOf(helper), Tools.roomOrder(loaded, 6.0, roles, stay = stay))
        // helper 24 + d3 7 + small ones 10 (PP-OCR stays) = 41%: at 41 all of those, the job's own models still loaded.
        assertEquals(false, Tools.roomOrder(loaded, 41.0, roles, stay = stay).any { it in stay })
        // At 45% they aren't enough: the translating model goes, as a last resort.
        assertEquals(true, daisy in Tools.roomOrder(loaded, 45.0, roles, stay = stay))
    }

    @Test fun neverMeansNever() {
        // Chat options → Keep the chat model loaded: it doesn't go, whatever is needed.
        assertEquals(listOf(helper), Tools.roomOrder(loaded, 20.0, roles, never = setOf(daisy)))
        assertEquals(emptyList<String>(), Tools.roomOrder(loaded, 45.0, roles, never = setOf(daisy)))
    }

    @Test fun theHelperStaysWhenTheJobNeedsIt() {
        val got = Tools.roomOrder(loaded, 6.0, roles, stay = setOf(helper))
        // Then the small ones, the largest first; the decision model behind them (no helper goes out before it).
        assertEquals(listOf(parakeet, "Qwen/Qwen3-Reranker-0.6B"), got)
    }

    @Test fun loadedBackTheSmallOnesLargestFirstThenTheMainThenTheHelper() {
        val ids = listOf(helper, "Qwen/Qwen3-Embedding-0.6B", daisy, d3, parakeet, "unknown/size")
        assertEquals(listOf(d3, parakeet, "Qwen/Qwen3-Embedding-0.6B", "unknown/size", daisy, helper), Tools.backOrder(ids, loaded, roles))
        // The decision model before the helper: 7 of 7 such reloads held on 17 and 18 Dec; beside the loaded helper 0 of 3.
        assertEquals(listOf(d3, helper), Tools.backOrder(listOf(helper, d3), loaded, roles))
    }

    @Test fun aFailedLoadIsTriedAgainOnlyWhereRoomHelps() {
        // 19 Dec 2026, d3-lite: the start failed for lack of NPU memory.
        assertEquals(true, Tools.worthRetry("d3-lite wasn't loaded: it failed to start: the Tiiny couldn't load it into NPU memory (\"Failed to load model from memory\").", shortOfMemory = true))
        // It hung until the wait ran out.
        assertEquals(true, Tools.worthRetry("d3-lite ${Tools.NOT_FINISHED}", shortOfMemory = false))
        // Unloaded by hand while it loaded, refused for another reason, or the connection lost: no model is unloaded for it.
        assertEquals(false, Tools.worthRetry("d3-lite wasn't loaded: it was unloaded while it was loading.", shortOfMemory = false))
        assertEquals(false, Tools.worthRetry("d3-lite wasn't loaded: the model is not downloaded.", shortOfMemory = false))
        assertEquals(false, Tools.worthRetry("The Tiiny can't be reached right now.", shortOfMemory = false))
        assertEquals(false, Tools.worthRetry(null, shortOfMemory = false))
    }

    @Test fun whatGoesForTheRetryIsTheFirstInTheRoomOrder() {
        // The helper, not DaisyRose (the biggest): d3-lite loaded on 19 Dec once the helper was out.
        assertEquals(helper, Tools.firstToGo(loaded, d3, roles))
        // No helper to go: the small ones come first in the order, but a model of a few percent frees too little
        // for a load that hung, so the main model goes. The model being loaded is never the one.
        assertEquals(daisy, Tools.firstToGo(loaded - helper, d3, noHelper))
        // A model that must stay (Keep chat model) is passed over.
        assertEquals(helper, Tools.firstToGo(loaded, d3, roles, never = setOf(daisy)))
        assertEquals(parakeet, Tools.firstToGo(loaded - helper, d3, noHelper, never = setOf(daisy)))   // only small ones left: the largest
        // Nothing else loaded: nothing goes.
        assertEquals(null, Tools.firstToGo(mapOf(d3 to 7.0), d3, roles))
    }

    @Test fun loadedLoadingOrNotListed() {
        // The Tiiny's running list as the app reads it: instances.running with a status and a progress, and the pending lists.
        val run = org.json.JSONObject(
            """{"running":["$daisy"],"pending":["$parakeet"],"instances":{"running":[
               {"model_id":"$daisy","status":"running","progress":100,"npu_usage":56},
               {"model_id":"$d3","status":"loading","progress":40,"npu_usage":7}],"pending":[{"model_id":"$helper"}]}}""",
        )
        assertEquals("loaded", Tools.stateOf(run, daisy))
        assertEquals("loading", Tools.stateOf(run, d3))        // listed, not there yet
        assertEquals("loading", Tools.stateOf(run, helper))    // pending, as an object
        assertEquals("loading", Tools.stateOf(run, parakeet))  // pending, as a name
        assertEquals(null, Tools.stateOf(run, "Qwen/Qwen3-Embedding-0.6B"))
        assertEquals(null, Tools.stateOf(org.json.JSONObject("{}"), daisy))
    }
}
