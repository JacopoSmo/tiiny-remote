"""The agent's tests: parts/quality.py."""
import os
import unittest
import urllib.parse
from unittest import mock

from agent_fixture import agent, FakeTiiny, setup_app, job, finished


class GradePrompt(unittest.TestCase):
    def test_same_as_the_app(self):
        # The same fixture as QualityMathTest.gradePromptShape in the app.
        g = {"intro": "INTRO\n\n", "outro": "OUTRO"}
        t = {"prompt": "P", "rubric": "R"}
        got = agent.grade_prompt(g, t, [("A", "one"), ("B", "  ")])
        self.assertEqual(got, "INTRO\n\nTASK:\nP\n\nWHAT A GOOD ANSWER DOES:\nR\n\n=== ANSWER A ===\none\n\n=== ANSWER B ===\n(no answer)\n\nOUTRO")


class GradeRoom(unittest.TestCase):
    def test_grows_with_the_answers(self):
        self.assertEqual(agent.grade_room(1), 6000)
        self.assertEqual(agent.grade_room(3), 9000)
        self.assertEqual(agent.grade_room(9), 16000)  # capped


class GradeRoomWide(unittest.TestCase):
    def test_ten_to_twelve_answers(self):
        self.assertEqual(agent.grade_room(9), 16000)                       # up to nine: as before
        self.assertEqual(agent.grade_room(10), 21000)
        self.assertEqual(agent.grade_room(12), 24000)
        self.assertEqual(agent.grade_room(12, chars=agent.LONG_GRADE_CHARS), 48000)
        self.assertEqual(agent.grade_room(20), 24000)

    def test_cut_to_the_graders_window(self):
        self.assertEqual(agent.grade_room(12, chars=30000, context=32768), 32768 - 10000 - 500)
        self.assertEqual(agent.grade_room(3, context=131072), agent.grade_room(3))   # a large window changes nothing
        self.assertEqual(agent.grade_room(12, chars=30000, context=8192), 2000)      # never less than a little


class QualityTest(unittest.TestCase):
    def test_answers_and_grades(self):
        setup_app()
        tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100},
                 {"id": "t2", "title": "T2", "prompt": "Do two", "rubric": "R2", "max_tokens": 100}]
        spec = {"models": [{"id": "Q/Big", "name": "Big"}, {"id": "Q/Small", "name": "Small"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "tasks": tasks, "answer_system": "Be helpful.", "grade": {"intro": "You are grading answers.\n\n", "outro": "JSON"},
                "order": {"t1": ["Small", "Big"], "t2": ["Big", "Small"]}}
        j = job("quality", spec)
        agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(len(raw["answers"]), 4)
        self.assertEqual(set(raw["verdicts"]), {"t1", "t2"})
        self.assertIn("score", raw["verdicts"]["t1"])
        # The grader saw the answers in the order the app chose.
        graded = [b for b in FakeTiiny.chat_bodies if b["model"] == "Q/Judge"]
        self.assertEqual(len(graded), 2)

    def test_thinking_out_of_room_asked_again_without(self):
        setup_app()
        real_chat, real_mode = agent.chat_streamed_retry, agent.thinking_mode
        bodies = []

        def chat(jid, model, body, say, *a, **k):
            bodies.append(body)
            if model == "Q/Judge":
                return real_chat(jid, model, body, say, *a, **k)
            off = (body.get("chat_template_kwargs") or {}).get("enable_thinking") is False
            return ("an answer" if off else ""), 1.0

        agent.chat_streamed_retry, agent.thinking_mode = chat, lambda m: "switch"
        try:
            tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
            spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "tasks": tasks,
                    "answer_system": "Be helpful.", "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big"]}}
            j = job("quality", spec)
            agent.run_job(j)
        finally:
            agent.chat_streamed_retry, agent.thinking_mode = real_chat, real_mode
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        a = raw["answers"][0]
        self.assertEqual(a["text"], "an answer")
        self.assertTrue(a["no_think"])
        self.assertNotIn("double_room", a)
        self.assertEqual(bodies[1]["max_tokens"], 100 + 2 * agent.THINK_ROOM)   # first twice the room (2.7.9)
        self.assertEqual(bodies[2]["max_tokens"], 100)   # then without the thinking room

    def test_a_truth_job_is_called_the_truth_test_in_the_log(self):
        # 2.9.62: the job says what it is called; only "Truth test" is taken, anything else stays "Quality test".
        self.assertEqual(agent.says({"says": "Truth test"}), "Truth test")
        self.assertEqual(agent.says({}), "Quality test")
        self.assertEqual(agent.says({"says": "Science test"}), "Science test")  # 2.10.0
        self.assertEqual(agent.says({"says": ["Truth test"]}), "Quality test")
        self.assertEqual(agent.says({"says": "Anything else: with a colon"}), "Quality test")
        setup_app()
        real_chat, real_mode, real_log = agent.chat_streamed_retry, agent.thinking_mode, agent.log
        said = []

        def chat(jid, model, body, say, *a, **k):
            if model == "Q/Judge":
                return real_chat(jid, model, body, say, *a, **k)
            off = (body.get("chat_template_kwargs") or {}).get("enable_thinking") is False
            return ("an answer" if off else ""), 1.0

        agent.chat_streamed_retry, agent.thinking_mode = chat, lambda m: "switch"
        agent.log = lambda line: (said.append(line), real_log(line))[1]
        try:
            tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
            spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "tasks": tasks, "one_try": True, "says": "Truth test",
                    "answer_system": "Be helpful.", "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big"]}}
            agent.run_job(job("quality", spec))
        finally:
            agent.chat_streamed_retry, agent.thinking_mode, agent.log = real_chat, real_mode, real_log
        self.assertTrue(any(l.startswith("Truth test: Big, T1: the thinking used up all its room") for l in said), said)
        self.assertTrue(any(l.startswith("Truth test: grading T1") for l in said), said)
        self.assertFalse(any(l.startswith("Quality test:") for l in said), said)

    def test_one_try_goes_straight_to_without_thinking(self):
        # 2.9.61: a job with "one_try" (the Truth test) skips the try with twice the room.
        setup_app()
        real_chat, real_mode = agent.chat_streamed_retry, agent.thinking_mode
        bodies = []

        def chat(jid, model, body, say, *a, **k):
            if model == "Q/Judge":
                return real_chat(jid, model, body, say, *a, **k)
            bodies.append(body)
            off = (body.get("chat_template_kwargs") or {}).get("enable_thinking") is False
            return ("an answer" if off else ""), 1.0

        agent.chat_streamed_retry, agent.thinking_mode = chat, lambda m: "switch"
        try:
            tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
            spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "tasks": tasks, "one_try": True,
                    "answer_system": "Be helpful.", "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big"]}}
            j = job("quality", spec)
            agent.run_job(j)
        finally:
            agent.chat_streamed_retry, agent.thinking_mode = real_chat, real_mode
        a = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]["answers"][0]
        self.assertEqual(a["text"], "an answer")
        self.assertTrue(a["no_think"])
        self.assertNotIn("double_room", a)
        self.assertEqual(len(bodies), 2)                                        # the try with thinking, then the one without
        self.assertEqual(bodies[0]["max_tokens"], 100 + agent.THINK_ROOM)
        self.assertEqual(bodies[1]["max_tokens"], 100)

    def test_out_of_room_answers_with_twice_the_room(self):
        setup_app()
        real_chat, real_mode = agent.chat_streamed_retry, agent.thinking_mode
        bodies = []

        def chat(jid, model, body, say, *a, info=None, **k):
            bodies.append(body)
            if model == "Q/Judge":
                return real_chat(jid, model, body, say, *a, info=info, **k)
            # Cut off at the cap with the usual room; a whole answer with twice the room.
            if body["max_tokens"] < 100 + 2 * agent.THINK_ROOM:
                if info is not None:
                    info["finish"] = "length"
                return "half an ans", 1.0
            return "a whole answer", 2.0

        agent.chat_streamed_retry, agent.thinking_mode = chat, lambda m: "switch"
        try:
            tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
            spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "tasks": tasks,
                    "answer_system": "Be helpful.", "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big"]}}
            j = job("quality", spec)
            agent.run_job(j)
        finally:
            agent.chat_streamed_retry, agent.thinking_mode = real_chat, real_mode
        a = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]["answers"][0]
        self.assertEqual(a["text"], "a whole answer")
        self.assertTrue(a["double_room"])
        self.assertNotIn("no_think", a)

    def test_long_answers_get_more_grading_room(self):
        self.assertEqual(agent.grade_room(1, {"id": "x", "title": "Summary"}), agent.GRADE_ROOM)
        self.assertEqual(agent.grade_room(1, {"id": "x", "title": "Summary"}, agent.LONG_GRADE_CHARS), 16000)
        self.assertEqual(agent.grade_room(9, {"id": "x", "title": "Code"}, 50000), agent.MAX_GRADE_ROOM)

    def test_grader_among_the_models_gets_a_second_grader(self):
        setup_app()
        FakeTiiny.chat_bodies = []
        tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
        spec = {"models": [{"id": "Q/Judge", "name": "Judge"}, {"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "judge2": {"id": "Q/Second", "name": "Second"}, "tasks": tasks, "answer_system": "Be helpful.",
                "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big", "Judge"]}}
        j = job("quality", spec)
        agent.run_job(j)
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(raw["judge2"], "Second")
        self.assertIn("t1", raw["verdicts2"])
        self.assertEqual(len([b for b in FakeTiiny.chat_bodies if b["model"] == "Q/Second"]), 1)

    def test_grader_own_answers_graded_afterwards_without_asking(self):
        setup_app()
        FakeTiiny.chat_bodies = []
        tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
        spec = {"models": [], "judge": {"id": "Q/Judge", "name": "Judge"}, "judge2": {"id": "Q/Second", "name": "Second"},
                "tasks": tasks, "answer_system": "Be helpful.", "grade": {"intro": "x\n\n", "outro": "JSON"},
                "order": {"t1": ["Big", "Judge"]},
                "given_answers": [{"task": "t1", "model": "Big", "text": "a", "secs": 1.0}, {"task": "t1", "model": "Judge", "text": "b", "secs": 1.0}],
                "given_verdicts": {"t1": '{"A": 7, "B": 9}'}}
        j = job("quality", spec)
        agent.run_job(j)
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(raw["verdicts"]["t1"], '{"A": 7, "B": 9}')       # kept, not graded again
        self.assertIn("t1", raw["verdicts2"])
        self.assertEqual([b["model"] for b in FakeTiiny.chat_bodies], ["Q/Second"])   # nothing asked, only graded

    def test_no_second_grader_when_the_grader_isnt_tested(self):
        setup_app()
        tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
        spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "judge2": {"id": "Q/Second", "name": "Second"}, "tasks": tasks, "answer_system": "Be helpful.",
                "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big"]}}
        j = job("quality", spec)
        agent.run_job(j)
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertNotIn("judge2", raw)

    def test_clean_slate_and_back(self):
        """Everything else unloaded for a quality test (2.7.5), as for a speed test; all of it back afterwards."""
        setup_app()
        FakeTiiny.running = {"Q/Helper", "vllm-sr/d3-lite", "Q/Small"}
        stops = []
        real = agent.call
        def spy(method, path, *a, **k):
            if path.endswith("/stop"):
                stops.append(urllib.parse.unquote(path.split("/")[-2]))
            return real(method, path, *a, **k)
        agent.call = spy
        try:
            tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100}]
            spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "tasks": tasks,
                    "answer_system": "Be helpful.", "grade": {"intro": "x\n\n", "outro": "JSON"}, "order": {"t1": ["Big"]}}
            agent.run_job(job("quality", spec))
        finally:
            agent.call = real
        self.assertEqual({"Q/Helper", "vllm-sr/d3-lite", "Q/Small"}, set(stops[:3]))  # all three, before the first answer
        self.assertIn("Q/Big", stops)                                                 # the tested one, before grading
        self.assertEqual({"Q/Helper", "vllm-sr/d3-lite", "Q/Small"}, FakeTiiny.running)  # back afterwards

    def test_checked_tasks_skip_the_grader(self):
        setup_app()
        FakeTiiny.chat_bodies = []
        tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100},
                 {"id": "math", "title": "Arithmetic", "prompt": "Sum?", "rubric": "153", "max_tokens": 100, "check": "math153"}]
        spec = {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "tasks": tasks, "answer_system": "Be helpful.", "grade": {"intro": "You are grading answers.\n\n", "outro": "JSON"},
                "order": {"t1": ["Big"], "math": ["Big"]}}
        j = job("quality", spec)
        agent.run_job(j)
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(set(raw["verdicts"]), {"t1"})                 # the app checks "math" itself
        self.assertEqual(len(raw["answers"]), 2)                        # but it was answered
        self.assertEqual(len([b for b in FakeTiiny.chat_bodies if b["model"] == "Q/Judge"]), 1)


class Batch2944(unittest.TestCase):
    def test_finished_line_names_who_really_graded(self):
        g = agent.graded_by_words
        self.assertEqual(g([]), "checked by the app")
        self.assertEqual(g(["DaisyRose", "DaisyRose", "DaisyRose"]), "graded by DaisyRose")
        self.assertEqual(g(["DaisyRose", "Sage"]), "graded per task by the model best at it")
        self.assertEqual(g(["Sage"]), "graded by Sage")


class Hardening2912(unittest.TestCase):
    def test_the_grader_is_told_when_an_answer_is_cut(self):
        p = agent.grade_prompt({"intro": "", "outro": ""}, {"prompt": "p", "rubric": "r"}, [("A", "x" * 7000), ("B", "short")])
        self.assertEqual(p.count("only its first 6,000 characters"), 1)



class GradeRoomForReasoning(unittest.TestCase):
    def test_reasoning_gets_up_to_32k(self):
        self.assertEqual(agent.grade_room(9), 16000)
        self.assertEqual(agent.grade_room(9, {"id": "reason", "title": "Reasoning"}), 32000)
        self.assertEqual(agent.grade_room(1, {"id": "x", "title": "Reasoning"}), 16000)
        self.assertEqual(agent.grade_room(1, {"id": "code", "title": "Code"}), 6000)


class PerTaskGraders(unittest.TestCase):
    def test_each_task_by_its_own_grader_and_its_own_answer_by_the_second(self):
        A, B, C = ({"id": f"x/{n}", "name": n} for n in "ABC")
        tasks = [{"id": "sum", "title": "Summary", "prompt": "p", "rubric": "r", "judge": B, "judge2": C},
                 {"id": "code", "title": "Code", "prompt": "p", "rubric": "r"}]
        s = {"models": [A, B], "judge": C, "tasks": tasks, "answer_system": "", "order": {"sum": ["A", "B"], "code": ["A", "B"]}}
        graded = []
        with mock.patch.object(agent, "only_loaded"), mock.patch.object(agent, "check_stop"), \
                mock.patch.object(agent, "thinking_mode", return_value="none"), mock.patch.object(agent, "call"), \
                mock.patch.object(agent, "chat_streamed_retry", return_value=("an answer", 1.0)), \
                mock.patch.object(agent, "grade_task", side_effect=lambda jid, g, s, t, *a, **k: graded.append((g["name"], t["id"], k.get("own"))) or "A: 9"):
            out, _ = agent.quality_job({"id": "j", "spec": s}, lambda m: None)
        self.assertIn(("B", "sum", None), graded)
        self.assertIn(("C", "code", None), graded)
        self.assertIn(("C", "sum", "B"), graded)  # B answered the task it grades: its own answer by C
        self.assertEqual({"sum": "B"}, out["raw"]["judges"])
        self.assertEqual({"sum": "C"}, out["raw"]["judges2"])


class LostToNpuFault(unittest.TestCase):
    """2.9.15: an answer that failed right before an NPU fault isn't the model's: asked once more."""

    def run_job(self, replies, faults):
        A, C = {"id": "x/A", "name": "A"}, {"id": "x/C", "name": "C"}
        tasks = [{"id": "t1", "title": "One", "prompt": "p", "rubric": "r"}, {"id": "t2", "title": "Two", "prompt": "p", "rubric": "r"}]
        s = {"models": [A], "judge": C, "tasks": tasks, "answer_system": "", "order": {"t1": ["A"], "t2": ["A"]}}
        it = iter(replies)

        def chat(jid, model, body, say, timeout=1800, info=None):
            r = next(it)
            if isinstance(r, Exception):
                raise r
            return r, 1.0
        fl = iter(faults)
        with mock.patch.object(agent, "only_loaded") as loaded, mock.patch.object(agent, "check_stop"), \
                mock.patch.object(agent, "thinking_mode", return_value="none"), mock.patch.object(agent, "call"), \
                mock.patch.object(agent, "chat_streamed_retry", side_effect=chat), mock.patch.object(agent.time, "sleep"), \
                mock.patch.object(agent, "npu_fault", side_effect=lambda since: next(fl, None)), \
                mock.patch.object(agent, "grade_task", return_value="A: 9"), mock.patch.object(agent, "partial_keep"), \
                mock.patch.object(agent, "partial_of", return_value={}):
            out, _ = agent.quality_job({"id": "j", "spec": s}, lambda m: None)
        return out["raw"]["answers"], loaded.call_count

    def test_lost_answer_is_asked_again(self):
        now = agent.time.time()
        answers, loads = self.run_job(["first", RuntimeError("an empty answer"), "second"], [{"at": int(now * 1000), "code": "backend_failure"}])
        self.assertEqual({"t1": "first", "t2": "second"}, {a["task"]: a["text"] for a in answers})
        self.assertEqual(3, loads)  # at the start, again after the fault, and the grader

    def test_plain_failure_stays_no_answer(self):
        answers, loads = self.run_job(["first", RuntimeError("an empty answer")], [])
        self.assertEqual({"t1": "first", "t2": ""}, {a["task"]: a["text"] for a in answers})
        self.assertFalse(any(a.get("npu_fault") for a in answers))

    def test_second_fault_marks_the_open_tasks(self):
        now = agent.time.time()
        f = {"at": int(now * 1000), "code": "x"}
        answers, _ = self.run_job([RuntimeError("e"), RuntimeError("e")], [f, f])
        self.assertTrue(all(a["text"] == "" and a.get("npu_fault") for a in answers))
        self.assertEqual({"t1", "t2"}, {a["task"] for a in answers})


class Agent2929(unittest.TestCase):
    def test_an_image_task_goes_with_its_image_and_only_to_models_that_see(self):
        setup_app()
        bodies = []

        def fake_stream(jid, model, body, say, info=None):
            bodies.append(body)
            return "5833", 2.0
        img = "data:image/png;base64,AAAA"
        spec = {"models": [{"id": "Q/Sees", "name": "Sees", "sees_images": True}, {"id": "Q/Blind", "name": "Blind", "sees_images": False}],
                "judge": {"id": "Q/J", "name": "J"}, "set": "quick2", "answer_system": "A", "seed": 1,
                "grade": {"intro": "", "outro": ""}, "order": {"n": ["Sees", "Blind"], "image": ["Sees", "Blind"]},
                "tasks": [{"id": "n", "title": "Number", "prompt": "7?", "rubric": "7", "max_tokens": 300, "check": "number=7"},
                          {"id": "image", "title": "Reading an image", "prompt": "add", "rubric": "5833", "max_tokens": 300,
                           "check": "number=5833", "image": img, "not_asked": "(not asked: this model doesn't see images)"}]}
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: None), mock.patch.object(agent, "chat_streamed_retry", fake_stream), \
                mock.patch.object(agent, "thinking_mode", lambda m: "none"), mock.patch.object(agent, "partial_of", lambda j: {}), \
                mock.patch.object(agent, "partial_keep", lambda j, d: None), mock.patch.object(agent, "npu_fault", lambda since: None):
            res, _ = agent.quality_job({"id": "j", "spec": spec}, lambda m: None)
        got = {(a["model"], a["task"]): a["text"] for a in res["raw"]["answers"]}
        self.assertEqual(got[("Sees", "image")], "5833")
        self.assertEqual(got[("Blind", "image")], "(not asked: this model doesn't see images)")
        self.assertEqual(got[("Blind", "n")], "5833")   # asked its other task as ever
        self.assertEqual(len(bodies), 3)                # the blind model's image task never went to the Tiiny
        with_image = [b for b in bodies if isinstance(b["messages"][1]["content"], list)]
        self.assertEqual(len(with_image), 1)
        self.assertEqual(with_image[0]["messages"][1]["content"], [{"type": "image_url", "image_url": {"url": img}}, {"type": "text", "text": "add"}])
