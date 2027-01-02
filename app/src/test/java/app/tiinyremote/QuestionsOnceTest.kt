package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.107: five more questions asked once (clean-up with the Tiiny's id, the update check, the daily summary, an upload). */
class QuestionsOnceTest {
    @Test fun whatIsShownOfTheNewAnswers() {
        // The daily summary: its hours are numbers, its model an id; both say nothing about a person.
        assertEquals("{nightly_end_hour: 10, nightly_start_hour: 2}", AskedOnce.shape(JSONObject("{\"nightly_start_hour\":2,\"nightly_end_hour\":10}")))
        assertEquals("{model_id: \"Qwen/Qwen3.8-27B\"}", AskedOnce.shape(JSONObject("{\"model_id\":\"Qwen/Qwen3.8-27B\"}")))
        assertEquals("{model_id: text}", AskedOnce.shape(JSONObject("{\"model_id\":\"a model, by someone\"}")))
        assertEquals("{schedule_time: \"02:00\"}", AskedOnce.shape(JSONObject("{\"schedule_time\":\"02:00\"}")))
        // A number under a field that names a device, a place or a person isn't shown (a serial number, a port).
        assertEquals("{device_id: number, host_port: number, sn: number, used_bytes: 5}",
            AskedOnce.shape(JSONObject("{\"sn\":123456789,\"device_id\":42,\"host_port\":9095,\"used_bytes\":5}")))
        // The real answers of 25 Dec 2026 keep their form.
        assertEquals("{error: {code: \"INVALID_DEVICE_TARGET\", message: text}}",
            AskedOnce.shape(JSONObject("{\"error\":{\"code\":\"INVALID_DEVICE_TARGET\",\"message\":\"X-Device-Id is required\"}}")))
    }

    @Test fun theTiinysIdForTheCleanUp() {
        assertEquals("TNY1234ABCD", AskedOnce.idOf(JSONObject("{\"sn\":\"TNY1234ABCD\",\"cpu\":\"x\"}")))
        assertEquals("TNY1234ABCD", AskedOnce.idOf(JSONObject("{\"data\":{\"sn\":\"TNY1234ABCD\"}}")))
        assertNull(AskedOnce.idOf(JSONObject("{\"cpu\":\"x\"}")))
        assertNull(AskedOnce.idOf(JSONObject("{\"sn\":\"two words\\r\\nX-Other: 1\"}")))   // nothing that would break a header
    }

    @Test fun anUploadedFilesAddressWithoutWhatNamesIt() {
        assertEquals("http://<host>/v1/files/media_…/content", AskedOnce.addressForm("http://192.168.45.47/v1/files/media_0a1B2c3D4e/content"))
        assertEquals("http://<host>/v1/files/media_…/content?…", AskedOnce.addressForm("http://127.0.0.1:8080/v1/files/media_abc/content?token=secret"))
        val said = AskedOnce.addressForm("https://tiiny.lan/v1/files/media_abc/content")
        assertFalse("tiiny.lan" in said)
    }

    @Test fun whatTheModelMadeOfTheImage() {
        assertTrue("read the image right" in AskedOnce.readSaid(200, "The number is 4,172.", 4172, ""))
        assertTrue("image not read" in AskedOnce.readSaid(200, "I can't see an image.", 4172, ""))
        assertEquals("HTTP 400 (image_url must be a data URL)", AskedOnce.readSaid(400, "", 4172, "image_url must be\n a data URL"))
    }

    @Test fun eachQuestionOncePerVersion() {
        // 5.8.105 kept "all three answered" as the version alone: its two questions that stay count as asked.
        assertEquals(setOf("TiinyOS versions", "Tailscale"), AskedOnce.done("0.1.64", "0.1.64", ""))
        assertEquals(emptySet<String>(), AskedOnce.done("0.1.65", "0.1.64", ""))
        val kept = "{\"os\":\"0.1.64\",\"done\":[\"Upload once\"]}"
        assertEquals(setOf("TiinyOS versions", "Tailscale", "Upload once"), AskedOnce.done("0.1.64", "0.1.64", kept))
        assertEquals(emptySet<String>(), AskedOnce.done("0.1.65", "", kept))   // a new TiinyOS: all asked again
        // The clean-up is asked again with the id; the update check comes last (its port may not answer).
        assertTrue(AskedOnce.CLEANUP_NAME !in AskedOnce.done("0.1.64", "0.1.64", ""))
        assertEquals(AskedOnce.UPDATE_NAME, AskedOnce.ALL[6])
        assertEquals(9, AskedOnce.ALL.size)   // seven until 5.8.143, which added the two looks for the TiinyOS update
    }
}
