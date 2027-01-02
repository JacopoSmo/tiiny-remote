package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.95: Create → Vectorise. */
class VectoriseTest {
    private fun o(s: String) = org.json.JSONObject(s)

    @Test fun anSvgModelIsToldByItsName() {
        assertTrue(isSvgName("baidu/Unlimited-SVG"))          // the Store's SVG model (22 Dec 2026)
        assertTrue(!isSvgName("baidu/Unlimited-Ocr"))
        assertTrue(!isSvgName("Qwen/Qwen3.5-9B-Turbo"))
        assertTrue(!isSvgName("some/Model-svgx-1"))           // "svg" as a word of its own only
    }

    // The request's fields are the ones Tiiny's developer pages name (read 22 Dec 2026).
    @Test fun theRequestAsThePagesDescribeIt() {
        val exact = svgBody("baidu/Unlimited-SVG", "data:image/png;base64,AAAA", null)
        assertEquals("json", exact.getString("response_format"))
        assertEquals("baidu/Unlimited-SVG", exact.getString("model"))
        assertTrue(!exact.has("temperature") && !exact.has("use_sampler") && !exact.has("greedy"))   // the model's own way
        val varied = svgBody("baidu/Unlimited-SVG", "data:image/png;base64,AAAA", svgTemperature("low"))
        assertTrue(varied.getBoolean("use_sampler") && !varied.getBoolean("greedy"))
        assertEquals(0.2, varied.getDouble("temperature"), 1e-9)
        assertEquals(0.7, svgTemperature("high")!!, 1e-9)
        assertNull(svgTemperature("exact"))
    }

    // The answer's form is the pages' example (a blue square).
    @Test fun theDrawingOutOfTheAnswer() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1024\" height=\"1024\" viewBox=\"0 0 1024 1024\"><path fill=\"#245fc3\" d=\"M208 208H832V832H208Z\"/></svg>"
        val whole = org.json.JSONObject().put("has_svg", true).put("model", "unlimited-svg").put("svg", svg).put("raw_text", svg)
        assertEquals(svg, svgIn(whole))
        // Cut off at the model's limit: has_svg false and an empty svg; the pages say a JSON request still answers 200.
        assertNull(svgIn(o("""{"has_svg": false, "svg": "", "raw_text": "<svg xmlns=\"http://www.w3.org/2000/svg\"><path d=\"M0 0"}""")))
        assertNull(svgIn(o("""{"error": {"message": "x"}}""")))
        assertEquals("1 KB SVG · exact", svgLine(svg, null))
        assertEquals("1 KB SVG · varied 0.7", svgLine(svg, 0.7))
    }

    @Test fun theGalleryFilesItUnderVectorise() {
        val e = ResultEntry("2026-12-22_180000-abcd", "image", VECTORISED, listOf("x-vector.png"), VECTORISED + "\n3 KB SVG · exact", "baidu/Unlimited-SVG", 0L)
        assertEquals("vectorise", toolOf(e))
        assertEquals("image", toolOf(e.copy(title = "A cabin by a lake")))
        assertEquals("edit", toolOf(e.copy(title = "Edited: greener")))
        assertTrue("vectorise" in CATEGORIES.first { it.id == "image" }.tools)
    }
}
