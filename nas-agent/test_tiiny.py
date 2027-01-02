"""The agent's tests: parts/tiiny.py."""
import os
import threading
import time
import unittest
import urllib.parse
from http.server import ThreadingHTTPServer
from unittest import mock

from agent_fixture import agent, PNG, FakeTiiny, TEXTS, setup_app, job, finished


class Batch2944(unittest.TestCase):
    """2.9.44: the light points of the line-by-line reading of 25 Dec 2026."""

    def test_on_npu_is_the_listed_models(self):
        setup_app()
        FakeTiiny.running = {"Q/Small", "Q/Mid"}
        self.assertEqual(agent.on_npu(), agent.listed_ids())
        self.assertEqual(agent.on_npu(), {"Q/Small", "Q/Mid"})

    def test_the_kept_figures_have_one_lock(self):
        self.assertTrue(hasattr(agent.KEPT_LOCK, "acquire"))
        self.assertEqual(agent.VERSION, "2.10.3")


class PhoneFirst(unittest.TestCase):
    """2.9.42: a test makes way for the phone, and what the phone unloaded under it comes back (24 Dec: an image broken
    off, five answers lost, two models left on the NPU)."""

    TASKS = [{"id": f"t{i}", "title": f"T{i}", "prompt": f"Do {i}", "rubric": "R", "max_tokens": 100} for i in (1, 2, 3)]

    def setUp(self):
        setup_app()
        agent.HOLD.clear()
        FakeTiiny.running = {"Q/Small"}
        for k, v in (("PHONE_QUIET_S", 0.3), ("PHONE_POLL_S", 0.05)):
            p = mock.patch.object(agent, k, v)
            p.start()
            self.addCleanup(p.stop)
        self.addCleanup(agent.HOLD.clear)
        self.said = []
        real = agent.log
        p = mock.patch.object(agent, "log", lambda m: (self.said.append(m), real(m)))
        p.start()
        self.addCleanup(p.stop)

    def spec(self):
        return {"models": [{"id": "Q/Big", "name": "Big"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "tasks": self.TASKS,
                "answer_system": "Be helpful.", "grade": {"intro": "You are grading answers.\n\n", "outro": "JSON"}, "order": {t["id"]: ["Big"] for t in self.TASKS}}

    def swap_at(self, at, times=1):
        """The phone swaps the test's model for its image model at the [at]th chat request, and draws for a moment."""
        real, n = agent.chat_streamed_retry, {"n": 0, "swaps": 0}

        def chat(*a, **k):
            n["n"] += 1
            if n["n"] >= at and n["swaps"] < times:
                n["swaps"] += 1
                FakeTiiny.running = {"Q/Image"}
                agent.HOLD["normal"] = time.time() + 0.5
            elif "Q/Image" in FakeTiiny.running:
                self.fail("asked while the phone's model was loaded")
            return real(*a, **k)
        return mock.patch.object(agent, "chat_streamed_retry", chat)

    def raw(self, j):
        return agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]

    def test_a_lost_answer_is_asked_again(self):
        j = job("quality", self.spec())
        held_when_gone = []
        real = agent.call

        def spy(method, path, *a, **k):
            if path.endswith("/stop") and "Image" in path:
                held_when_gone.append(agent.held())
            return real(method, path, *a, **k)
        with self.swap_at(2), mock.patch.object(agent, "call", spy):
            agent.run_job(j)
        self.assertEqual([(a["task"], bool(a["text"])) for a in self.raw(j)["answers"]], [("t1", True), ("t2", True), ("t3", True)])
        self.assertEqual(held_when_gone, [False])   # the phone's model goes only once the phone is done
        self.assertTrue(any("Big: unloaded from outside" in x for x in self.said))
        self.assertEqual(FakeTiiny.running, {"Q/Small"})

    def test_a_lost_grade_is_given_again(self):
        j = job("quality", self.spec())
        with self.swap_at(5):                       # 3 answers, then the second grade
            agent.run_job(j)
        self.assertEqual({k: bool(v) for k, v in self.raw(j)["verdicts"].items()}, {"t1": True, "t2": True, "t3": True})

    def test_not_for_ever(self):
        j = job("quality", self.spec())
        with self.swap_at(1, times=99), mock.patch.object(agent, "TAKEN_MOST", 2):
            agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        self.assertEqual(sum("unloaded from outside" in x for x in self.said), 2)
        self.assertNotIn(j["id"], agent.TAKEN)

    def test_a_pause_can_be_stopped(self):
        agent.HOLD["normal"] = time.time() + 60
        j = job("quality", self.spec())
        threading.Timer(0.4, lambda: agent.JOB_STOP.__setitem__(j["id"], "now")).start()
        began = time.time()
        agent.run_job(j)
        self.assertLess(time.time() - began, 10)
        self.assertEqual(finished(j["id"])["status"], "stopped")
        self.assertIn("Q/Small", FakeTiiny.running)  # nothing of the phone's was unloaded

    def test_an_npu_fault_keeps_its_own_rules(self):
        agent.CURRENT_JOB["id"] = "x1"
        try:
            with mock.patch.object(agent, "npu_fault", return_value={"at": 1, "code": "c"}):
                self.assertFalse(agent.taken_away("x1", ["Q/Big"], lambda m: None))
            self.assertFalse(agent.taken_away("x1", ["Q/Small"], lambda m: None))  # still loaded: another failure
        finally:
            agent.CURRENT_JOB["id"] = None

    def swapping_once(self, name, lost):
        """[name] of the agent fails once as if its model had been unloaded; the real one afterwards."""
        real, n = getattr(agent, name), {"n": 0}

        def fn(*a, **k):
            n["n"] += 1
            if n["n"] == 2:
                FakeTiiny.running = {"Q/Image"}
                return lost()
            return real(*a, **k)
        return mock.patch.object(agent, name, fn)

    @staticmethod
    def not_loaded():
        raise RuntimeError("Q/Big is not loaded.")

    def result(self, j):
        return agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})

    def test_decision_translate_and_reuse_ask_again(self):
        m = [{"id": "Q/Big", "name": "Big", "kind": "chat"}]
        with mock.patch.object(agent, "chat_once", lambda *a, **k: "HIGH"), self.swapping_once("chat_once", self.not_loaded):
            j = job("decision", {"models": m, "questions": [["a", "high"], ["b", "high"], ["c", "high"]]})
            agent.run_job(j)
        r = self.result(j)["results"][0]
        self.assertEqual((r["right"], r["failed"], r["misses"]), (3, 0, []))
        FakeTiiny.running = {"Q/Small"}
        mark = '{"1": {"mark": 9, "why": ""}, "2": {"mark": 9, "why": ""}}'
        with mock.patch.object(agent, "chat_once", lambda *a, **k: mark), self.swapping_once("chat_once", self.not_loaded):
            j = job("translate", {"models": m, "judge": {"id": "Q/Judge", "name": "Judge"}, "langs": ["A", "B"], "systems": {"A": "a", "B": "b"},
                                  "texts": {"A": [{"text": "x", "key": "k"}, {"text": "y", "key": "k"}], "B": [{"text": "z", "key": "k"}, {"text": "w", "key": "k"}]}})
            agent.run_job(j)
        self.assertEqual([x["marks"] for x in self.result(j)["results"]], [[9.0, 9.0], [9.0, 9.0]])
        FakeTiiny.running = {"Q/Small"}
        ok = lambda *a, **k: ({"prompt": 100, "cached": 50, "secs": 1.0}, "")
        with mock.patch.object(agent, "temp_ask", ok), self.swapping_once("temp_ask", lambda: ({"why": "HTTP 404"}, "")):
            j = job("reuse", {"models": m, "filler": "f", "q1": "1", "q2": "2"})
            agent.run_job(j)
        r = self.result(j)["results"][0]
        self.assertEqual((r.get("error"), r["cached"]), (None, 50))

    def test_temperature_and_memory_start_their_model_again(self):
        m = [{"id": "Q/Big", "name": "Big", "request": {"path": "/v1/x"}}]
        good = [{"name": "P", "one": {"right": True}}]
        for kind, fn, lost, done in (("temperature", "temp_model", [{"name": "P", "one": {"why": "HTTP 404"}}], good),
                                     ("memory", "mem_model", {"refused": "HTTP 404"}, {"loaded": 5})):
            FakeTiiny.running = {"Q/Small"}
            n = {"n": 0}

            def one(*a, **k):
                n["n"] += 1
                FakeTiiny.running = {"Q/Image"} if n["n"] == 1 else {"Q/Big"}
                return lost if n["n"] == 1 else done
            with mock.patch.object(agent, fn, one):
                j = job(kind, {"models": m})
                agent.run_job(j)
            r = self.result(j)["results"][0]
            self.assertEqual(n["n"], 2)
            self.assertNotIn("refused", r)
            self.assertEqual(r.get("phases", r.get("loaded")), good if kind == "temperature" else 5)

    def test_a_lost_speed_run_is_run_again(self):
        spec = {"runs": 2, "texts": TEXTS, "pairs": [{"big": {"id": "Q/Big", "name": "Big"}, "small": {"id": "Q/Small", "name": "Small"}}]}
        with self.swapping_once("speed_one", self.not_loaded):
            j = job("speed", spec)
            agent.run_job(j)
        raw = self.result(j)["raws"][0]
        self.assertEqual((len(raw["runs"]), raw["left"]), (2, 0))

    def test_models_still_loading_go_too(self):
        said = {"instances": {"running": [{"model_id": "Q/Small"}], "pending": [{"model_id": "Q/Big"}]}, "pending": ["Q/Mid"]}
        stops = []
        with mock.patch.object(agent, "tiiny", return_value=said), mock.patch.object(agent, "call", lambda me, p, *a, **k: stops.append(urllib.parse.unquote(p.split("/")[-2]))):
            agent.load_back(["Q/Small"])
            self.assertEqual(sorted(stops), ["Q/Big", "Q/Mid"])
            stops.clear()
            agent.only_loaded("j", ["Q/Small"], lambda m: None)
        self.assertEqual(sorted(stops), ["Q/Big", "Q/Mid"])

    def test_taken_out_keeps_nothing_and_says_so(self):
        j = job("quality", self.spec())

        def out(job_, say):
            agent.partial_keep(j["id"], {"raw": {"answers": [{"task": "t1", "model": "Big", "text": "x"}], "verdicts": {}}})
            agent.JOB_STOP[j["id"]] = "delete"
            raise agent.Stopped()
        with mock.patch.dict(agent.RUNNERS, {"quality": out}):
            agent.run_job(j)
        line = [x for x in self.said if "by you" in x]
        self.assertEqual(len(line), 1)
        self.assertIn("deleted with it", line[0])
        self.assertNotIn("kept", line[0])


class LoadsPending(unittest.TestCase):
    """2.9.13: a model just started sits in the Tiiny's "pending" list; that isn't "dropped"."""

    def test_a_pending_model_is_waited_for(self):
        setup_app()
        asked = {"n": 0}

        def tiiny(path, *a, **k):
            asked["n"] += 1
            if asked["n"] < 40:   # well past the old 15 s rule: named in "pending" only, no running instance yet
                return {"running": [], "pending": ["Q/Big"], "instances": {"running": [], "pending": []}}
            return {"running": ["Q/Big"], "pending": [], "instances": {"running": [{"model_id": "Q/Big", "status": "running", "progress": 100}], "pending": []}}
        clock = {"t": 1000.0}
        with mock.patch.object(agent, "tiiny", tiiny), mock.patch.object(agent.time, "sleep", lambda s: clock.__setitem__("t", clock["t"] + s)), \
                mock.patch.object(agent.time, "time", lambda: clock["t"]):
            agent.wait_loaded("j", "Q/Big")                      # returns: no "dropped it from its list"

    def test_one_gone_for_a_minute_is_dropped(self):
        setup_app()
        clock = {"t": 1000.0}
        with mock.patch.object(agent, "tiiny", lambda *a, **k: {"running": [], "pending": [], "instances": {"running": [], "pending": []}}), \
                mock.patch.object(agent.time, "sleep", lambda s: clock.__setitem__("t", clock["t"] + s)), \
                mock.patch.object(agent.time, "time", lambda: clock["t"]), mock.patch.object(agent, "npu_memory_words", lambda: ""):
            with self.assertRaises(agent.LoadHung) as e:
                agent.wait_loaded("j", "Q/Big")
        self.assertIn("dropped it from its list", str(e.exception))
        self.assertGreaterEqual(clock["t"] - 1000.0, 90)            # not before a minute and a half


class ModelsBack(unittest.TestCase):
    """One after the other (2.9.12), in the one load order (2.9.19: the small ones the largest first, then the main models,
    the helper last); one that doesn't come is said plainly and not tried for ever."""

    # The fake Tiiny names no kinds, so a model of 20% or more counts as a main one: the small one first, then the
    # main ones, the largest first.
    ORDER = ["Q/Small", "Q/Big", "Q/Mid"]

    def setUp(self):
        setup_app()
        FakeTiiny.running, FakeTiiny.launched, FakeTiiny.never = set(), [], None
        agent.BACK_STUCK.clear()
        agent.RUNNING_SEEN.clear()

    def tearDown(self):
        FakeTiiny.never = None

    def test_the_one_load_order(self):
        said = []
        agent.load_back(["Q/Big", "Q/Small", "Q/Mid"], said.append)
        self.assertEqual(FakeTiiny.launched, self.ORDER)
        self.assertEqual(said, [f"Loading back {i + 1} of 3: {m.split('/')[-1]}" for i, m in enumerate(self.ORDER)])

    def test_only_loaded_takes_the_same_order(self):
        agent.only_loaded("j", ["Q/Big", "Q/Small"], lambda m: None)
        self.assertEqual(FakeTiiny.launched, [m for m in self.ORDER if m != "Q/Mid"])

    def test_one_that_never_loads_is_skipped_and_not_tried_for_ever(self):
        FakeTiiny.never = "Q/Mid"
        lines = []
        with mock.patch.object(agent, "LOAD_BACK_WAIT_S", 0), mock.patch.object(agent, "log", lines.append):
            agent.load_back(["Q/Big", "Q/Small", "Q/Mid"])
            self.assertEqual(FakeTiiny.launched, self.ORDER)                         # the stuck one didn't hold the others up
            text = "\n".join(lines)
            self.assertIn("Mid didn't load (not ready after", text)
            self.assertIn("the Tiiny reports status loading, 40%", text)
            self.assertIn("NPU memory 21.4 of 24.0 GB in use", text)
            self.assertIn("2 of 3 loaded (Small, Big); not loaded: Mid. Not tried again until something changes", text)
            FakeTiiny.running.discard("Q/Mid")
            agent.RUNNING_SEEN.clear()
            lines.clear()
            agent.load_back(["Q/Big", "Q/Small", "Q/Mid"])
            self.assertEqual(FakeTiiny.launched.count("Q/Mid"), 1)                    # nothing changed: left alone
            self.assertIn("nothing has changed since: not tried again", lines[0])
            FakeTiiny.running.discard("Q/Big")                                        # something changed: tried again
            FakeTiiny.never = None
            agent.load_back(["Q/Big", "Q/Small", "Q/Mid"])
            self.assertEqual(FakeTiiny.running, {"Q/Big", "Q/Small", "Q/Mid"})

    def test_load_ahead_one_a_tick_smallest_first(self):
        agent.PRELOADED.clear()
        agent.PRELOAD_SLOW.clear()
        soon = agent.dt.datetime.now(agent.zone()) + agent.dt.timedelta(minutes=10)
        plan = [{"model": m, "dow": soon.isoweekday(), "hour": soon.hour} for m in ("Q/Big", "Q/Small")]
        cfg = dict(agent.configs()["normal"], preload={"on": True, "plan": plan})
        with mock.patch.object(agent, "configs", return_value={"normal": cfg}), mock.patch.object(agent, "held", return_value=False), \
                mock.patch.object(agent, "jobs_all", return_value=[]):
            agent.preload_tick()
            self.assertEqual(FakeTiiny.launched, ["Q/Small"])
            FakeTiiny.never = "Q/Small"                                               # still loading: the next one waits
            agent.preload_tick()
            self.assertEqual(FakeTiiny.launched, ["Q/Small"])
            FakeTiiny.never = None
            agent.preload_tick()
            self.assertEqual(FakeTiiny.launched, ["Q/Small", "Q/Big"])
            agent.preload_tick()
            self.assertEqual(FakeTiiny.launched, ["Q/Small", "Q/Big"])               # each once


class QwenSampling(unittest.TestCase):
    def test_qwen_only_and_never_over_a_set_temperature(self):
        self.assertEqual(0.6, agent.qwen_sampling({}, "Qwen/Qwen3.8-27B")["temperature"])
        self.assertEqual(0.8, agent.qwen_sampling({}, "Qwen/Qwen3.8-27B", thinking=False)["top_p"])
        self.assertEqual({}, agent.qwen_sampling({}, "openai/gpt-oss-20b"))
        self.assertEqual(0.0, agent.qwen_sampling({"temperature": 0.0}, "Qwen/Qwen3.8-27B")["temperature"])


class Agent298Sampling(unittest.TestCase):
    """2.9.8: a model's own sampling values from the app replace the temperature, by round."""

    def test_own_values_by_round(self):
        cfg = {"sampling": {"Qwen/Q": {"think": 0.93, "answer": 0.7}, "Other/M": {"think": 1.0, "answer": 0.5}}}
        with mock.patch.object(agent, "config", return_value=cfg):
            self.assertEqual(agent.qwen_sampling({}, "Qwen/Q", True), {"temperature": 0.93, "top_p": 0.95})
            self.assertEqual(agent.qwen_sampling({}, "Qwen/Q", False), {"temperature": 0.7, "top_p": 0.8})
            self.assertEqual(agent.qwen_sampling({}, "Other/M", False), {"temperature": 0.5})
            self.assertEqual(agent.qwen_sampling({}, "Qwen/Plain", True), {"temperature": 0.6, "top_p": 0.95})
            self.assertEqual(agent.qwen_sampling({}, "Other/Plain", True), {})
            self.assertEqual(agent.qwen_sampling({"temperature": 0.0}, "Qwen/Q", True), {"temperature": 0.0})  # grading stays at 0

    def test_bad_values_are_left_out(self):
        with mock.patch.object(agent, "config", return_value={"sampling": {"Other/M": {"think": "hot"}}}):
            self.assertEqual(agent.qwen_sampling({}, "Other/M", True), {})


class Agent299(unittest.TestCase):
    def test_a_test_gives_way_to_a_waiting_automation(self):
        """2.9.9: between two models a running test lets a waiting automation have the Tiiny, then goes on."""
        said, events = [], []
        agent.RUN_LOCK.acquire()
        agent.CURRENT_JOB["id"] = "job1"
        agent.JOB_BEFORE["job1"] = []
        with agent.LOCK:
            agent.AUTO_WAITING["normal:a1"] = "Morning news"

        def automation():
            got = agent.RUN_LOCK.acquire(timeout=10)
            with agent.LOCK:
                agent.AUTO_WAITING.pop("normal:a1", None)
            events.append("automation ran" if got else "automation gave up")
            if got:
                agent.RUN_LOCK.release()
        th = threading.Thread(target=automation)
        th.start()
        try:
            with mock.patch.object(agent, "check_stop", lambda *a, **k: None):
                agent.give_way("job1", said.append)
            events.append("test goes on")
            th.join(5)
            self.assertEqual(events, ["automation ran", "test goes on"])
            self.assertTrue(agent.RUN_LOCK.locked())  # the test has the Tiiny again
            self.assertIn('paused for the automation "Morning news"', said[0])
        finally:
            agent.CURRENT_JOB["id"] = None
            agent.JOB_BEFORE.pop("job1", None)
            if agent.RUN_LOCK.locked():
                agent.RUN_LOCK.release()


class Agent2917(unittest.TestCase):
    def test_images_and_videos_carry_the_agents_name(self):
        sent = []

        def call_json(method, path, body=None, timeout=600):
            sent.append((path, dict(body)))
            return 200, {"ok": True}
        agent.NAME_REFUSED.clear()
        with mock.patch.object(agent, "call_json", call_json):
            self.assertEqual(agent.call_named("POST", "/v1/videos", {"model": "V"}, 120), (200, {"ok": True}))
        self.assertEqual(sent, [("/v1/videos", {"model": "V", "app_id": agent.APP_ID})])

    def test_a_refused_name_is_left_out_from_then_on(self):
        sent = []

        def call_json(method, path, body=None, timeout=600):
            sent.append("app_id" in body)
            if "app_id" in body:
                return 422, {"error": {"message": "Extra inputs are not permitted: app_id"}}
            return 200, {"data": [{"b64_json": PNG}]}
        agent.NAME_REFUSED.clear()
        try:
            with mock.patch.object(agent, "call_json", call_json), mock.patch.object(agent, "log", lambda *_: None):
                self.assertEqual(agent.call_named("POST", "/v1/images/generations", {"model": "I"})[0], 200)
                self.assertEqual(sent, [True, False])
                agent.call_named("POST", "/v1/images/generations", {"model": "I"})
                self.assertEqual(sent, [True, False, False])
        finally:
            agent.NAME_REFUSED.clear()

    def test_a_request_that_is_wrong_anyway_keeps_its_own_error(self):
        def call_json(method, path, body=None, timeout=600):
            return 400, {"error": {"message": "size is not supported"}}
        agent.NAME_REFUSED.clear()
        with mock.patch.object(agent, "call_json", call_json):
            code, o = agent.call_named("POST", "/v1/images/generations", {"model": "I"})
        self.assertEqual((code, agent.error_text(o)), (400, "size is not supported"))
        self.assertEqual(agent.NAME_REFUSED, set())

    def test_a_job_request_finds_the_tiiny_at_its_other_address(self):
        srv = ThreadingHTTPServer(("127.0.0.1", 0), FakeTiiny)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        dead, alive = "http://127.0.0.1:9", f"http://127.0.0.1:{srv.server_port}"
        agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": dead, "url_alt": alive, "api_key": "k"}, "automations": []}}})
        agent.ALT_ACTIVE.clear()
        try:
            with mock.patch.object(agent, "log", lambda *_: None):
                code, _ = agent.call("GET", "/api/v1/models/running", timeout=3600)
                self.assertEqual(code, 200)
                self.assertEqual(agent.config()["tiiny"]["url"], alive)
            # No other address: lost at once, not after the request's hour.
            agent.ALT_ACTIVE.clear()
            agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": dead, "api_key": "k"}, "automations": []}}})
            began = time.time()
            with self.assertRaises(agent.Lost):
                agent.call("GET", "/api/v1/models/running", timeout=3600)
            self.assertLess(time.time() - began, agent.CONNECT_S + 6)
        finally:
            agent.ALT_ACTIVE.clear()
            srv.shutdown()
            srv.server_close()


class Agent2929(unittest.TestCase):
    def test_loading_times_are_kept_and_their_middle_counts(self):
        setup_app()
        agent.save(agent.LOADS_F, {})
        for secs in (22.0, 25.0, 61.0):  # DaisyRose-27B-Turbo loaded in 21 to 29 s on 21 Dec 2026; one slow load beside
            agent.load_took("RadixArk/DaisyRose-27B-Turbo", secs)
        self.assertEqual(agent.load_usual(), {"RadixArk/DaisyRose-27B-Turbo": 25.0})
        self.assertEqual(len(agent.load(agent.LOADS_F, {})["RadixArk/DaisyRose-27B-Turbo"]), 3)

    def test_a_load_is_asked_about_every_second_at_first(self):
        self.assertEqual([agent.load_poll(s) for s in (0, 2, 19.9, 20, 300)], [1, 1, 1, 5, 5])
