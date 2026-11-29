package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkTest {
    @Test fun tasksFromTheOccupants() {
        val npu = JSONObject("""{"occupants":[
            {"app_id":"Tiiny Remote NAS","activate_model":[{"model_name":"Qwen/Qwen3.8-27B","active_request_count":3,
              "active_tasks":[{"modality":"chat","display_type":"Chat","started_at":1795960000}]}]},
            {"app_id":"API","activate_model":[{"model_name":"Qwen/Other","active_request_count":1,"active_tasks":[]}]}]}""")
        val t = Work.tasksOf(npu, "Qwen/Qwen3.8-27B")
        assertEquals(1, t.size)
        assertEquals("Tiiny Remote NAS", t[0].app)
        assertEquals("Chat", t[0].kind)
        assertEquals(1795960000000L, t[0].since)
        assertEquals(2, t[0].waiting)
        val o = Work.tasksOf(npu, "Qwen/Other")
        assertEquals(listOf(Work.Task("API", "work", null, 0)), o)
    }

    @Test fun namedAndLabelled() {
        val body = JSONObject().put("model", "m")
        Work.name(body)
        assertEquals("Tiiny Remote", body.getString("app_id"))
        val seen = Work.labelled("Quality test: grading Code") { Work.track("/v1/chat/completions", body) { Work.now("m").single().what } }
        assertEquals("Quality test: grading Code", seen)
        assertTrue(Work.now("m").isEmpty())
        assertEquals("an image", Work.track("/v1/images/generations", null) { Work.now().single().what })
    }

    @Test fun tokenText() {
        val today = JSONObject("""{"Qwen/Qwen3.8-27B":{"prompt_tokens":12000,"completion_tokens":3000,"total_tokens":15000,"request_count":4},"x/Idle":{"total_tokens":0,"request_count":0}}""")
        val week = JSONObject("""{"Tiiny Remote":{"total_tokens":50000,"models":{"Qwen/Qwen3.8-27B":40000,"Q/Small":10000}},"default":{"total_tokens":2000,"models":{}}}""")
        val t = TokenText.of(today, week, null)
        assertTrue(t, "• Qwen3.8-27B: 4 requests · 12k read · 3000 written (15k in all)" in t)
        assertTrue(t, "• This app: 50k tokens (Qwen3.8-27B 40k, Small 10k)" in t)
        assertTrue(t, "No name given (OpenAI-style API" in t)
        assertTrue(t, "Idle" !in t)
    }
}
