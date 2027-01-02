package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.94: what the Tiiny says about an image model, and its own lines for a failed chat request. */
class TiinysOwnWordTest {
    private fun o(s: String) = org.json.JSONObject(s)

    // The two answers as Tiiny's developer pages show them for Qwen/Qwen-Image-2.1 (read 22 Dec 2026).
    @Test fun sizesStepsAndReferenceImagesAsTheTiinySaysThem() {
        val f = ImageFacts.parse(
            o("""{"resolutions": [{"height": 512, "width": 512}, {"height": 640, "width": 480}, {"height": 1024, "width": 1024}]}"""),
            o("""{"status": "ready", "concurrency": {"max_concurrent": 1}, "defaults": {"width": 1024, "height": 1024, "steps": 40, "guidance_scale": 1.0, "cfg_scale": 1.0}, "max_input_images": 10, "models": [{"id": "qwen_image_2"}]}"""),
        )!!
        assertEquals(listOf(512 to 512, 480 to 640, 1024 to 1024), f.sizes)   // width × height
        assertEquals(40, f.steps)
        assertEquals(10, f.refs)
        // One answer alone, and none: a model that isn't loaded may give nothing, which is no fault.
        assertEquals(ImageFacts.Facts(emptyList(), 9, null), ImageFacts.parse(null, o("""{"defaults": {"steps": 9}}""")))
        assertNull(ImageFacts.parse(null, null))
        assertNull(ImageFacts.parse(o("""{"error": {"message": "\"Qwen/Qwen-Image-2.1\" is not loaded."}}"""), o("""{"error": "x"}""")))
        assertNull(ImageFacts.parse(o("""{"resolutions": [{"height": 0, "width": 512}]}"""), null))
    }

    // The answer's form is the pages' (/services/model/log/get_log); the messages are made up for the test.
    @Test fun onlyWarningsAndErrorsCutShort() {
        val long = "x".repeat(500)
        val picked = TraceLog.pick(o("""{"log_data": [
            {"id": 3, "level": "error", "message": "upstream closed the connection\n  while streaming"},
            {"id": 2, "level": "info", "message": "request started: [REDACTED_USER_PAYLOAD]"},
            {"id": 1, "level": "WARNING", "message": "$long"},
            {"id": 0, "level": "error", "message": ""}
        ], "next_cursor": null}"""))
        assertEquals(2, picked.size)                                              // no info line, no empty one
        assertEquals("error: upstream closed the connection while streaming", picked[0])
        assertEquals(TraceLog.CUT, picked[1].length)
        assertTrue(picked[1].startsWith("warning: xxx"))
        assertTrue(TraceLog.pick(o("""{"log_data": [], "next_cursor": null}""")).isEmpty())   // an unknown id: nothing, no error
        assertTrue(TraceLog.pick(null).isEmpty())
        val many = o("{\"log_data\": [" + (1..20).joinToString(",") { "{\"level\": \"error\", \"message\": \"fault " + it + "\"}" } + "]}")
        assertEquals(TraceLog.MOST, TraceLog.pick(many).size)
    }

    @Test fun theIdIsOneTheTiinyTakes() {
        val id = TraceLog.next()!!
        assertTrue(Regex("[A-Za-z0-9_.:-]{1,128}").matches(id))   // the pages: 1 to 128 of these characters
        assertTrue(id != TraceLog.next())                          // a different one for every request
    }
}
