"""The agent's tests: parts/make.py."""
import base64
import json
import os
import unittest
import urllib.parse
from unittest import mock

from agent_fixture import agent, FakeTiiny, setup_app, job, finished, FakeResp


class MakeThings(unittest.TestCase):
    def test_image_and_files(self):
        setup_app()
        j = job("image", {"model": "Q/Img", "body": {"model": "Q/Img", "prompt": "a cat"}, "count": 2, "seed": 5})
        agent.run_job(j)
        done = finished(j["id"])
        self.assertEqual(done["status"], "done")
        self.assertEqual(done["files"], ["image_1.png", "image_2.png"])
        self.assertTrue(os.path.getsize(os.path.join(agent.JOBS_DIR, j["id"], "image_1.png")) > 100)

    def test_bad_jobs_refused(self):
        setup_app()
        for bad in ({"kind": "rm -rf", "spec": {}}, {"kind": "chat", "when": "later", "spec": {}},
                    {"kind": "chat", "spec": {}, "id": "../x"}, {"kind": "chat", "spec": "x"}, [], "x"):
            with self.assertRaises(ValueError):
                agent.new_job(bad)


class MakeRoom(unittest.TestCase):
    def test_keeps_what_fits(self):
        agent.CTX.app = "normal"
        FakeTiiny.running = {"Q/Small"}
        FakeTiiny.crowded = False
        agent.make_room("r1", "Q/Big", lambda m: None)
        self.assertEqual(FakeTiiny.running, {"Q/Small", "Q/Big"})
        FakeTiiny.running = {"Q/Small"}
        FakeTiiny.crowded = True
        agent.make_room("r2", "Q/Big", lambda m: None)
        self.assertEqual(FakeTiiny.running, {"Q/Big"})
        FakeTiiny.crowded = False

    def test_hung_load_makes_room(self):
        # Fits on paper, but the load never finishes beside Q/Mid: after the patience, Q/Mid goes and it loads.
        FakeTiiny.running = {"Q/Small", "Q/Mid"}
        FakeTiiny.hang = "Q/Big"
        patience = agent.LOAD_PATIENCE_S
        agent.LOAD_PATIENCE_S = 1
        try:
            agent.make_room("r3", "Q/Big", lambda m: None)
        finally:
            agent.LOAD_PATIENCE_S = patience
            FakeTiiny.hang = None
        self.assertEqual(FakeTiiny.running, {"Q/Small", "Q/Big"})




class SongKind(unittest.TestCase):
    """2.9.27: which way a song model is made is asked of the Tiiny once it is loaded; the app's mark was a guess when
    sent with the model not loaded (21 Dec: YuE2 for Tonight, "config field preview_seconds is not supported")."""

    def test_by_the_service_name_else_by_the_models_name(self):
        self.assertTrue(agent.plain_song("YuE2", "m-a-p/YuE2-3B"))
        self.assertTrue(agent.plain_song("", "m-a-p/YuE2-3B"))
        self.assertTrue(agent.plain_song("", "ACE-Step/AceStep-XL-Turbo"))
        self.assertTrue(agent.plain_song("", "RoyalCities/Foundation-1"))
        self.assertFalse(agent.plain_song("SongGeneration", "tencent/SongGeneration-v2-large"))
        self.assertFalse(agent.plain_song("", "tencent/SongGeneration-v2-large"))

    def _run(self, model, mark, service):
        setup_app()
        spec = {"model": model, "config": {"caption": "slow beat"}, "seconds": 60, "plain": mark}
        j = dict(job("music", spec), spec=spec)
        sent = []

        def fake(method, path, body=None, timeout=600):
            if path.startswith("/v1/music/info"):
                return (200, {"service_name": service}) if service else (404, {"error": {"message": "not loaded"}})
            sent.append((path, body))
            return 200, {"audio_data": base64.b64encode(b"RIFF" + b"0" * 2000).decode()}
        with mock.patch.object(agent, "call_json", fake), mock.patch.object(agent, "make_room"):
            agent.run_music(j, lambda *_: None)
        return sent

    def test_yue2_marked_wrongly_is_made_in_one_request(self):
        sent = self._run("m-a-p/YuE2-3B", False, "YuE2")
        self.assertEqual([p for p, _ in sent], ["/v1/music/generate"])
        self.assertEqual(sent[0][1]["config"]["seconds_total"], 60)
        self.assertNotIn("preview_seconds", sent[0][1]["config"])

    def test_songgeneration_keeps_its_preview(self):
        sent = self._run("tencent/SongGeneration-v2-large", False, "SongGeneration")
        self.assertEqual([p for p, _ in sent], ["/v1/music/generate/preview"])


class ChatRounds(unittest.TestCase):
    def test_rounds_answered_and_a_listless_one_asked_without_thinking(self):
        calls = []

        def fake(jid, model, body, say, *a, **k):
            think = "chat_template_kwargs" not in body
            calls.append((body["messages"][1]["content"], think))
            if body["messages"][1]["content"] == "B" and think:
                return "I thought and thought", 5
            return '{"recs": []}', 3

        spec = {"model": "m", "system": "S", "rounds": [{"label": "one", "prompt": "A"}, {"label": "two", "prompt": "B"}]}
        with mock.patch.object(agent, "make_room"), mock.patch.object(agent, "chat_streamed_retry", side_effect=fake), \
                mock.patch.object(agent, "thinking_mode", return_value="switch"):
            out, summary = agent.run_chat({"id": "j1", "spec": spec}, lambda *_: None)
        self.assertEqual(['{"recs": []}', '{"recs": []}'], out["texts"])
        self.assertEqual([("A", True), ("B", True), ("B", False)], calls)
        self.assertIn("2 of 2", summary)


class FullToTheLastPercent(unittest.TestCase):
    def test_exactly_full_frees_the_smallest_first(self):
        answers = [(200, {"unload_required": False, "npu_required": 56, "npu_available": 56}),
                   (200, {"unload_required": False, "npu_required": 56, "npu_available": 57})]
        stopped = []
        with mock.patch.object(agent, "running_ids", return_value=set()), \
                mock.patch.object(agent, "call_json", side_effect=answers + [(200, {})]), \
                mock.patch.object(agent, "shares_other", return_value={"a/Big": 24.0, "a/Tiny": 1.0, "a/Zero": 0.0}), \
                mock.patch.object(agent, "call", side_effect=lambda m, path, *a, **k: stopped.append(path)), \
                mock.patch.object(agent, "wait_loaded"):
            agent.make_room("j", "N/Arete", lambda *_: None)
        self.assertEqual(["/api/v1/models/a%2FTiny/stop"], stopped)


class Agent2924LowPriority(unittest.TestCase):
    """2.9.24: chat and research jobs run at low priority; an answer the Tiiny breaks off for another chat request
    is asked again. The frame is the one in Tiiny's developer pages (none has been seen on a Tiiny yet)."""

    FRAME = json.loads('{"error": {"message": "Interrupted by user", "type": "interrupted", "code": 499}}')

    def test_the_documented_frame_is_an_interruption_and_another_error_is_not(self):
        self.assertTrue(agent.stream_interrupted(self.FRAME))
        self.assertTrue(agent.stream_interrupted({"error": {"code": 499}}))
        self.assertFalse(agent.stream_interrupted({"error": {"message": "model crashed", "type": "error"}}))
        self.assertFalse(agent.stream_interrupted({"error": "Interrupted by user"}))
        self.assertFalse(agent.stream_interrupted({"choices": [{"delta": {"content": "x"}}]}))

    def _run(self, outcomes):
        calls, slept = [], []

        def fake(jid, model, body, say, info=None):
            calls.append(body)
            o = outcomes[min(len(calls), len(outcomes)) - 1]
            if isinstance(o, Exception):
                raise o
            return o
        with mock.patch.object(agent, "chat_streamed", fake), mock.patch.object(agent, "check_stop", lambda *a, **k: None), \
                mock.patch.object(agent.time, "sleep", slept.append), mock.patch.object(agent, "log", lambda *a, **k: None):
            try:
                return agent.chat_streamed_retry("j", "org/Model", {"model": "org/Model"}, lambda _m: None), calls, slept
            except RuntimeError as e:
                return e, calls, slept

    def test_a_broken_off_answer_is_asked_again(self):
        got, calls, slept = self._run([agent.Interrupted("x"), agent.Interrupted("x"), ("the answer", 3.0)])
        self.assertEqual(got, ("the answer", 3.0))
        self.assertEqual(len(calls), 3)
        self.assertEqual(slept, [15, 30])

    def test_it_gives_up_after_the_tries(self):
        got, calls, slept = self._run([agent.Interrupted("x")])
        self.assertIsInstance(got, RuntimeError)
        self.assertNotIsInstance(got, agent.Interrupted)
        self.assertIn("11 times", str(got))
        self.assertEqual(len(calls), agent.INTERRUPTED_TRIES + 1)
        self.assertEqual(max(slept), 60)

    def test_a_5xx_is_still_tried_three_times_and_another_error_not_at_all(self):
        got, calls, slept = self._run([RuntimeError("Model: HTTP 502")])
        self.assertEqual(len(calls), 3)
        self.assertEqual(slept, [10, 20])
        got, calls, _ = self._run([RuntimeError("Model: the Tiiny ended the answer")])
        self.assertEqual(len(calls), 1)

    def test_an_answer_the_tiiny_ended_early_is_asked_once_more(self):
        # 2.9.49: "Upstream chat stream failed" in the middle of an answer; the second try answers.
        early = RuntimeError("The Tiiny ended the answer of Model before its end: Upstream chat stream failed")
        got, calls, slept = self._run([early, ("the answer", 3.0)])
        self.assertEqual(got, ("the answer", 3.0))
        self.assertEqual((len(calls), slept), (2, [10]))
        # Twice in a row: given up, as before, with the Tiiny's own words.
        got, calls, slept = self._run([early])
        self.assertIsInstance(got, RuntimeError)
        self.assertIn("Upstream chat stream failed", str(got))
        self.assertEqual((len(calls), slept), (2, [10]))

    def test_the_chat_job_asks_at_low_priority(self):
        seen = {}

        def fake(jid, model, body, say, info=None):
            seen.update(body)
            return "text", 1.0
        with mock.patch.object(agent, "chat_streamed_retry", fake), mock.patch.object(agent, "make_room", lambda *a, **k: None):
            try:
                agent.run_chat({"id": "j", "spec": {"model": "org/Model", "prompt": "p", "system": "s"}}, lambda _m: None)
            except Exception:
                pass  # what the job does with the text afterwards isn't this test's matter
        self.assertEqual(seen.get("priority"), "low")


class Agent2928(unittest.TestCase):
    def test_a_job_waits_for_a_model_that_is_loading_and_for_an_unload(self):
        """2.10.2: a job took a loading model for loaded (make_room, only_loaded), and loaded right after an unload."""
        state, steps, leaving = {"Q/Big": 40}, [], {}

        def fake(path, body=None, **k):
            if path != "/api/v1/models/running":
                return {}
            for mid in list(leaving):  # an unloaded model stays listed for two more readings
                leaving[mid] -= 1
                if leaving[mid] < 0:
                    del leaving[mid], state[mid]
                    steps.append(f"{mid} is out")
            run = [{"model_id": mid, "status": "running" if p >= 100 else "loading", "progress": p} for mid, p in state.items()]
            for mid, p in state.items():
                state[mid] = min(100, p + 30)  # a loading one gets on
            return {"instances": {"running": run}}

        def call(method, path, *a, **k):
            mid, what = urllib.parse.unquote(path.split("/models/")[-1]).rsplit("/", 1)
            steps.append(f"{what} {mid}")
            if what == "stop":
                leaving[mid] = 2
            else:
                state[mid] = 100
            return 200, {}
        with mock.patch.object(agent, "tiiny", fake), mock.patch.object(agent.time, "sleep"), \
                mock.patch.object(agent, "call", call), mock.patch.object(agent, "call_json", call):
            agent.make_room(None, "Q/Big", steps.append)
            self.assertEqual(steps, ["waiting for Big to finish loading"])
            self.assertEqual(state["Q/Big"], 100)
            # Another model in the way: the new one is started only once that one has left the list.
            steps.clear()
            agent.only_loaded("j", ["Q/New"], lambda m: None)
            self.assertEqual(steps, ["stop Q/Big", "Q/Big is out", "launch Q/New"])
            # One of the wanted models is loading already: waited for, not started again.
            steps.clear()
            state["Q/New"] = 10
            agent.only_loaded("j", ["Q/New"], steps.append)
            self.assertEqual(steps, ["waiting for New to finish loading"])


class Agent2929(unittest.TestCase):
    """2.9.29: Stop for automations on the NAS, streamed automation questions, images by the streamed route."""

    FakeResp = FakeResp


    def test_the_image_stream_body(self):
        b = agent.image_stream_body({"model": "Q/Img", "prompt": "a cat", "n": 1, "size": "1024x768", "response_format": "b64_json", "seed": 7})
        self.assertEqual(b, {"model": "Q/Img", "prompt": "a cat", "seed": 7, "width": 1024, "height": 768, "stream_return_steps": []})
        self.assertIsNone(agent.image_stream_body({"model": "Q/Img"}))

    def test_an_image_by_the_streamed_route_and_its_reason_when_it_fails(self):
        setup_app()
        agent.IMAGE_STREAM_MISSING.clear()
        img = "A" * 200
        ok = self.FakeResp(["event: progress", 'data: {"step": 3}', "event: completed", f'data: {{"image": "data:image/png;base64,{img}"}}'])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, ok)):
            self.assertEqual(agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"}), (img, None))
        # The reason Tiiny support said only this route gives (21 Dec): kept, never raised here.
        bad = self.FakeResp(["event: error", 'data: {"terminal": true, "error": {"message": "upload TCIM tensor failed"}}'])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, bad)):
            self.assertEqual(agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"}), (None, "upload TCIM tensor failed"))
        # Just loaded: "backend fail" goes to the plain route, which waits for the model; no reason kept.
        warm = self.FakeResp(["event: error", 'data: {"terminal": true, "error": {"message": "xh2a backend fail"}}'])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, warm)):
            self.assertEqual(agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"}), (None, None))
        with mock.patch.object(agent, "call", lambda *a, **k: (404, self.FakeResp(["no"]))):
            self.assertEqual(agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"}), (None, None))
        self.assertIn(agent.config()["tiiny"]["url"], agent.IMAGE_STREAM_MISSING)
        agent.IMAGE_STREAM_MISSING.clear()

    def test_a_streamed_image_that_breaks_off_leaves_it_to_the_plain_route(self):
        # 2.9.44: a break while sending or while reading ended the job before the plain route was asked.
        setup_app()
        agent.IMAGE_STREAM_MISSING.clear()

        def lost(*a, **k):
            raise agent.Lost("Lost the connection to the Tiiny (reset).")
        with mock.patch.object(agent, "call", lost):
            self.assertEqual(agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"}), (None, None))

        class Breaks(self.FakeResp):
            def __iter__(self):
                yield b"event: progress"
                raise ConnectionResetError("reset by peer")
        r = Breaks([])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, r)):
            self.assertEqual(agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"}), (None, None))
        self.assertTrue(r.closed)

        # A Stop still goes through.
        class Stops(self.FakeResp):
            def __iter__(self):
                raise agent.Stopped()
                yield b""
        with mock.patch.object(agent, "call", lambda *a, **k: (200, Stops([]))):
            with self.assertRaises(agent.Stopped):
                agent.image_streamed("j", {"size": "512x512", "model": "Q/Img"})
        self.assertNotIn(agent.config()["tiiny"]["url"], agent.IMAGE_STREAM_MISSING)

    def test_stop_now_of_an_image_job_unloads_its_model(self):
        setup_app()
        jid = "img-stop-1"
        sent = []

        def fake_call(method, path, *a, **k):
            sent.append(path)
            return 200, b"{}"

        def stopped(*a, **k):
            agent.JOB_STOP[jid] = "now"
            raise agent.Lost("closed by Stop")
        with mock.patch.object(agent, "make_room", lambda *a: None), mock.patch.object(agent, "make_images", stopped), \
                mock.patch.object(agent, "call", fake_call):
            with self.assertRaises(agent.Stopped):
                agent.run_image({"id": jid, "spec": {"model": "Q/Img", "body": {}}}, lambda m: None)
        agent.JOB_STOP.pop(jid, None)
        self.assertEqual(sent, ["/api/v1/models/Q%2FImg/stop"])

    def test_a_streamed_refusal_still_gets_the_image_by_the_plain_route(self):
        # The streamed request's shape isn't tested against the Tiiny: whatever it answers, the plain route is asked.
        setup_app()
        png = base64.b64encode(b"\x89PNG" + b"0" * 200).decode()
        with mock.patch.object(agent, "image_streamed", lambda j, b: (None, "stream_return_steps must not be empty")), \
                mock.patch.object(agent, "call_named", lambda *a, **k: (200, {"data": [{"b64_json": png}]})), \
                mock.patch.object(agent, "save_file", lambda j, n, d: n):
            out, said = agent.make_images("j", {"body": {"size": "512x512"}}, lambda m: None)
        self.assertEqual((out["files"], said), (["image.png"], "1 image"))
        # Both fail: the streamed route's reason is the one said.
        with mock.patch.object(agent, "image_streamed", lambda j, b: (None, "upload TCIM tensor failed")), \
                mock.patch.object(agent, "call_named", lambda *a, **k: (500, {"error": "Request failed"})):
            with self.assertRaises(RuntimeError) as e:
                agent.make_images("j", {"body": {"size": "512x512"}}, lambda m: None)
        self.assertIn("upload TCIM tensor failed. The NPU's memory was probably too full", str(e.exception))

    def test_a_second_model_checks_what_the_first_wrote(self):
        setup_app()
        loaded, bodies = [], []

        def fake_stream(jid, model, body, say, info=None):
            bodies.append(body)
            return ("[tasks]" if model == "Q/Writer" else '[{"id": "code", "ok": false}]'), 3.0
        spec = {"model": "Q/Writer", "system": "S", "prompt": "write", "thinking": "off",
                "check": {"model": "Q/Checker", "name": "Checker", "system": "CS", "head": "Check these:\n", "seed": 7}}
        with mock.patch.object(agent, "make_room", lambda jid, m, say: loaded.append(m)), \
                mock.patch.object(agent, "chat_streamed_retry", fake_stream):
            res, _ = agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual(loaded, ["Q/Writer", "Q/Checker"])
            self.assertEqual(res["text"], "[tasks]")
            self.assertEqual((res["check"], res["check_by"]), ('[{"id": "code", "ok": false}]', "Checker"))
            self.assertEqual(bodies[1]["messages"][1]["content"], "Check these:\n[tasks]")
        # 2.9.58: an empty check is asked once more without thinking; empty again, the checker is still named.
        calls = []

        def empty_first(jid, model, body, say, info=None):
            calls.append((model, body.get("chat_template_kwargs")))
            if model == "Q/Writer":
                return "[tasks]", 3.0
            return ("" if len([c for c in calls if c[0] == "Q/Checker"]) == 1 else '[{"id": "code", "ok": true}]'), 3.0
        with mock.patch.object(agent, "make_room", lambda jid, m, say: None), \
                mock.patch.object(agent, "chat_streamed_retry", empty_first):
            res, _ = agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual([c[0] for c in calls], ["Q/Writer", "Q/Checker", "Q/Checker"])
            self.assertEqual(calls[2][1], {"enable_thinking": False})
            self.assertEqual((res["check"], res["check_by"]), ('[{"id": "code", "ok": true}]', "Checker"))
        with mock.patch.object(agent, "make_room", lambda jid, m, say: None), \
                mock.patch.object(agent, "chat_streamed_retry", lambda jid, model, body, say, info=None: ("[tasks]" if model == "Q/Writer" else "", 3.0)):
            res, _ = agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertNotIn("check", res)
            self.assertEqual(res["check_by"], "Checker")
            self.assertEqual(bodies[1]["seed"], 7)
            # Without a check in the job: as before.
            res2, _ = agent.run_chat({"id": "j", "spec": {k: v for k, v in spec.items() if k != "check"}}, lambda m: None)
            self.assertEqual(set(res2), {"text", "secs"})

        # The checker failing costs the check, not the answer.
        def broken(jid, model, body, say, info=None):
            if model == "Q/Checker":
                raise RuntimeError("HTTP 400")
            return "[tasks]", 3.0
        with mock.patch.object(agent, "make_room", lambda jid, m, say: None), mock.patch.object(agent, "chat_streamed_retry", broken):
            res3, _ = agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual(res3["text"], "[tasks]")
            self.assertNotIn("check", res3)

    def test_an_answer_without_a_list_is_not_checked_where_the_check_needs_one(self):
        setup_app()
        self.assertTrue(agent.holds_list('Here: [{"id": "code", "prompt": "p"}] done'))
        self.assertTrue(agent.holds_list('<think>[1]</think>[{"id": "a"}]'))
        self.assertFalse(agent.holds_list("I can't write tasks today."))
        self.assertFalse(agent.holds_list('[{"id": "code", "prompt": "cut off'))   # cut off: no list to read
        self.assertFalse(agent.holds_list("[1, 2, 3]"))                             # a list, but of no tasks
        self.assertFalse(agent.holds_list(""))
        loaded = []
        spec = {"model": "Q/Writer", "system": "S", "prompt": "write", "thinking": "off",
                "check": {"model": "Q/Checker", "name": "Checker", "system": "CS", "head": "H\n", "needs": "list"}}

        def stream(text):
            return lambda jid, model, body, say, info=None: (text if model == "Q/Writer" else '[{"id": "code", "ok": true}]', 3.0)
        with mock.patch.object(agent, "make_room", lambda jid, m, say: loaded.append(m)), \
                mock.patch.object(agent, "chat_streamed_retry", stream("Sorry, no tasks.")):
            res, _ = agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual(loaded, ["Q/Writer"])            # the checker isn't even loaded
            self.assertEqual(res["text"], "Sorry, no tasks.")
            self.assertEqual(res["check_skipped"], "no list")
            self.assertNotIn("check", res)
            self.assertNotIn("check_by", res)
        loaded.clear()
        with mock.patch.object(agent, "make_room", lambda jid, m, say: loaded.append(m)), \
                mock.patch.object(agent, "chat_streamed_retry", stream('[{"id": "code", "prompt": "p", "rubric": "r"}]')):
            res, _ = agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual(loaded, ["Q/Writer", "Q/Checker"])
            self.assertEqual(res["check_by"], "Checker")
            self.assertNotIn("check_skipped", res)

    def test_the_check_gets_the_tail_after_the_answer(self):
        setup_app()
        asked = []
        spec = {"model": "Q/Writer", "system": "S", "prompt": "write", "thinking": "off",
                "check": {"model": "Q/Checker", "name": "Checker", "system": "CS", "head": "H\n", "needs": "list", "tail": "\n\nBEFORE: [old]"}}

        def stream(jid, model, body, say, info=None):
            asked.append((model, body["messages"][-1]["content"]))
            return ('[{"id": "code", "prompt": "p", "rubric": "r"}]' if model == "Q/Writer" else '[{"id": "code", "ok": true}]', 3.0)
        with mock.patch.object(agent, "make_room", lambda jid, m, say: None), mock.patch.object(agent, "chat_streamed_retry", stream):
            agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual(asked[1], ("Q/Checker", 'H\n[{"id": "code", "prompt": "p", "rubric": "r"}]\n\nBEFORE: [old]'))
            # Without a tail (an app before 5.8.146) the check is asked as before.
            asked.clear()
            del spec["check"]["tail"]
            agent.run_chat({"id": "j", "spec": spec}, lambda m: None)
            self.assertEqual(asked[1][1], 'H\n[{"id": "code", "prompt": "p", "rubric": "r"}]')

    def test_the_log_names_the_route_an_image_came_by(self):
        # 2.9.30: the log of 21 Dec (NAS image done in 205 s) couldn't tell which route had made it.
        setup_app()
        png = base64.b64encode(b"\x89PNG" + b"0" * 200).decode()
        lines = []
        with mock.patch.object(agent, "log", lines.append), mock.patch.object(agent, "save_file", lambda j, n, d: n):
            with mock.patch.object(agent, "image_streamed", lambda j, b: (png, None)):
                agent.make_images("j", {"body": {"size": "512x512"}}, lambda m: None)
            with mock.patch.object(agent, "image_streamed", lambda j, b: (None, "stream_return_steps must not be empty")), \
                    mock.patch.object(agent, "call_named", lambda *a, **k: (200, {"data": [{"b64_json": png}]})):
                agent.make_images("j", {"body": {"size": "512x512"}}, lambda m: None)
        self.assertEqual(lines, [
            "Image 1 of 1 came by the streamed route",
            "Image 1 of 1 came by the plain route (the streamed one said: stream_return_steps must not be empty)",
        ])

    def test_image_fail_said(self):
        self.assertIn("unload a model", agent.image_fail_said("load hmm model failed"))
        self.assertEqual(agent.image_fail_said("Request failed"), "Request failed")
