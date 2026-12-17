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

    /** 5.8.52: a job is listed for its whole run, with what for and how far; its requests aren't listed again. */
    @Test fun jobListedForItsRun() {
        val seen = Work.job("x/video-model", "Video: a cat") {
            Work.step("rendering, 50%")
            // A request inside the job belongs to it.
            Work.track("/v1/videos", org.json.JSONObject().put("model", "x/video-model")) { Work.now("x/video-model") }
        }
        assertEquals(1, seen.size)
        assertEquals("Video: a cat", seen[0].what)
        assertEquals("rendering, 50%", seen[0].step)
        assertEquals("This app: Video: a cat · rendering, 50% · for 5 s", WorkText.own(seen[0], " · for 5 s"))
        assertEquals(false, Work.busy("x/video-model")) // over: nothing left
    }

    @Test fun jobLearnsItsModel() {
        Work.job("", "Image: a cat") {
            assertEquals(false, Work.busy("org/image-model"))
            Work.model("org/image-model")
            assertEquals(true, Work.busy("org/image-model"))
            assertEquals(true, Work.busy("image-model"))
        }
    }

    @Test fun tiinysFillerIsNotAKind() {
        assertEquals(null, WorkText.kindSaid(Work.Task("API", "API", null, 0)))
        assertEquals(null, WorkText.kindSaid(Work.Task(Work.IMAGE_APP_ID, "tiinyremote", null, 0)))
        assertEquals(null, WorkText.kindSaid(Work.Task("API", "work", null, 0)))
        assertEquals("video", WorkText.kindSaid(Work.Task("API", "video", null, 0)))
        assertEquals(true, WorkText.unnamed(Work.Task("API", "x", null, 0)))
        assertEquals(false, WorkText.unnamed(Work.Task(Work.NAS_APP_ID, "x", null, 0)))
    }

    @Test fun titles() {
        assertEquals("Image", workTitle("Image", "  "))
        assertEquals("Image: a cat", workTitle("Image", " a  cat "))
        assertEquals("Video: " + "a".repeat(40) + "…", workTitle("Video", "a".repeat(60)))
    }

    /** 3D: the export stage's model is never the texture stage's material. */
    @Test fun modelKinds() {
        assertEquals(true, modelKind("shape"))
        assertEquals(true, modelKind("geometry"))
        assertEquals(false, modelKind("material"))
        assertEquals(false, modelKind("mesh_preview"))
        assertEquals(false, modelKind(""))
    }

    /** 5.8.53: an automation on the phone is held across threads and shows by kind and name. */
    @Test fun automationHeld() {
        val id = Work.hold("Agent", "Morning briefing is running", "automations")
        try {
            // Its unlabelled requests belong to it and tell it the model.
            val seen = Work.track("/v1/chat/completions", JSONObject().put("model", "org/chat-model")) { Work.now("org/chat-model") }
            assertEquals(1, seen.size)
            Work.stepOf(id, "Searching the web")
            val line = Work.now("org/chat-model").single()
            assertEquals("Agent: Morning briefing is running · Searching the web · for 3 s", WorkText.own(line, " · for 3 s"))
            assertEquals("automations", WorkText.goOf(line))
            assertEquals(true, Work.busy("org/chat-model"))
        } finally {
            Work.release(id)
        }
        assertEquals(false, Work.busy("org/chat-model"))
    }

    @Test fun whereAJobRuns() {
        assertEquals("chat", WorkText.goOf(Work.Running("m", "Chat: holiday plans", 0)))
        assertEquals("code", WorkText.goOf(Work.Running("m", "Code: working on a project", 0)))
        assertEquals("test", WorkText.goOf(Work.Running("m", "Quality test: grading Code", 0)))
        assertEquals("create", WorkText.goOf(Work.Running("m", "Video: a cat", 0, go = "create")))
        assertEquals("", WorkText.goOf(Work.Running("m", "an image", 0)))
    }

    @Test fun namesWrapAtHyphens() {
        assertEquals("Qwen-\u200BImage-\u200B2.\u200B1-\u200BUncensored", WorkText.breakable("Qwen-Image-2.1-Uncensored"))
        assertEquals("d3-\u200Blite", WorkText.breakable("d3-lite"))
    }

    /** 5.8.54: the model the NAS's running job names is marked; a NAS automation is listed by kind and name. */
    @Test fun nasWork() {
        assertEquals(true, Work.nasUses("RadixArk/DaisyRose-27B-Turbo", "Gaps · renewed: Summary DaisyRose-27B-Turbo grades task 1 of 1"))
        assertEquals(false, Work.nasUses("Qwen/Qwen3.8-27B", "Gaps · renewed: Summary DaisyRose-27B-Turbo grades task 1 of 1"))
        assertEquals(false, Work.nasUses("org/d3", "d3-lite answers")) // too short a name to go by
        val id = Work.note("NAS agent", "Agent: New agent is running", "automations", "org/chat-model")
        try {
            val line = Work.now("org/chat-model").single()
            assertEquals("NAS agent: Agent: New agent is running · for 2 s", WorkText.own(line, " · for 2 s"))
            assertEquals(true, Work.busy("org/chat-model"))
            // It claims none of the app's own requests.
            assertEquals(2, Work.track("/v1/chat/completions", JSONObject().put("model", "org/chat-model")) { Work.now("org/chat-model").size })
        } finally {
            Work.release(id)
        }
    }
}
