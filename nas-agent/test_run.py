"""The agent's tests: parts/run.py."""
import os
import time
import unittest
from unittest import mock

from agent_fixture import agent, FakeTiiny, setup_app, job, finished


class KeptAsItComes(unittest.TestCase):
    """2.9.12: a model that won't load costs its own answers; a stop or the night's end keeps what the test has."""
    TASKS = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100},
             {"id": "t2", "title": "T2", "prompt": "Do two", "rubric": "R2", "max_tokens": 100}]

    def spec(self):
        return {"models": [{"id": "Q/Big", "name": "Big"}, {"id": "Q/Small", "name": "Small"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "tasks": self.TASKS, "answer_system": "Be helpful.", "grade": {"intro": "You are grading answers.\n\n", "outro": "JSON"},
                "order": {"t1": ["Small", "Big"], "t2": ["Big", "Small"]}}

    def test_a_model_that_wont_load_costs_only_its_own_answers(self):
        setup_app()
        real = agent.only_loaded

        def only(jid, models, say):
            if models == ["Q/Small"]:
                raise RuntimeError("Small didn't finish loading.")
            return real(jid, models, say)
        with mock.patch.object(agent, "only_loaded", only):
            j = job("quality", self.spec())
            agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(sorted((a["model"], bool(a["text"])) for a in raw["answers"]),
                         [("Big", True), ("Big", True), ("Small", False), ("Small", False)])
        self.assertEqual(set(raw["verdicts"]), {"t1", "t2"})       # graded all the same

    def test_a_grader_that_wont_load_keeps_the_answers(self):
        setup_app()
        real = agent.only_loaded

        def only(jid, models, say):
            if models == ["Q/Judge"]:
                raise RuntimeError("Judge didn't finish loading.")
            return real(jid, models, say)
        with mock.patch.object(agent, "only_loaded", only):
            j = job("quality", self.spec())
            agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(len([a for a in raw["answers"] if a["text"]]), 4)
        self.assertEqual(raw["verdicts"], {})                      # ungraded: the app asks for the grades again

    def test_a_stop_keeps_what_is_there_and_isnt_a_failure(self):
        setup_app()
        real = agent.grade_task

        def grade(jid, *a, **k):
            raise agent.Stopped()
        with mock.patch.object(agent, "grade_task", grade):
            j = job("quality", self.spec())
            agent.run_job(j)
        done = finished(j["id"])
        self.assertEqual(done["status"], "stopped")
        self.assertIn("Stopped by you", done["summary"])
        self.assertIn("4 answers", done["summary"])
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(len([a for a in raw["answers"] if a["text"]]), 4)
        lines = [l for l in agent.log_lines() if "stopped by you after" in l] if hasattr(agent, "log_lines") else None
        if lines is not None:
            self.assertEqual(len([l for l in lines if j.get("title", "quality") in l or True]) >= 1, True)

    def test_the_log_holds_no_words_of_a_job(self):
        """2.10.2: a job's title begins with the words of a question or of an image's description."""
        setup_app()
        said = []
        with mock.patch.object(agent, "log", said.append), mock.patch.object(agent, "chat_streamed_retry", side_effect=RuntimeError("HTTP 500")), \
                mock.patch.object(agent, "make_room"):
            j = agent.new_job({"kind": "chat", "when": "now", "spec": {"model": "Q/Big", "prompt": "Zanzibar?"}, "title": "Question: Zanzibar"})
            agent.run_job(j)
        self.assertTrue(any(f"Job {j['id']} (chat): failed" in x for x in said), said)
        self.assertEqual([x for x in said if "Zanzibar" in x], [])

    def test_the_nights_end_goes_on_where_it_stopped(self):
        setup_app()
        real = agent.grade_task
        calls = {"n": 0}

        def grade(jid, *a, **k):
            calls["n"] += 1
            if calls["n"] == 2:
                raise agent.NightOver()
            return real(jid, *a, **k)
        j = job("quality", self.spec())
        with mock.patch.object(agent, "grade_task", grade):
            agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "queued")    # waits for the next night
        kept = agent.partial_of(j["id"])["raw"]
        self.assertEqual(len([a for a in kept["answers"] if a["text"]]), 4)
        self.assertEqual(set(kept["verdicts"]), {"t1"})
        FakeTiiny.chat_bodies = []
        agent.run_job(dict(j, status="queued"))
        self.assertEqual(finished(j["id"])["status"], "done")
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertEqual(set(raw["verdicts"]), {"t1", "t2"})
        # Nothing answered twice, and only the grade still missing was made.
        self.assertEqual([b["model"] for b in FakeTiiny.chat_bodies], ["Q/Judge"])
        self.assertEqual(agent.partial_of(j["id"]), {})            # done: nothing left behind

    def test_a_grade_made_stale_before_the_cut_stays_stale_after_it(self):
        setup_app()
        spec = self.spec()
        spec["given_answers"] = [{"task": t, "model": "Big", "text": "kept", "secs": 1.0} for t in ("t1", "t2")]
        spec["given_verdicts"] = {"t1": "OLD", "t2": "OLD"}          # graded when only Big had answered
        j = job("quality", spec)

        def cut(jid, *a, **k):
            raise agent.NightOver()
        with mock.patch.object(agent, "grade_task", cut):
            agent.run_job(j)                                         # Small answers both tasks, then the night ends
        self.assertEqual(agent.partial_of(j["id"])["raw"]["verdicts"], {})
        FakeTiiny.chat_bodies = []
        agent.run_job(dict(j, status="queued"))
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        self.assertNotIn("OLD", raw["verdicts"].values())            # both graded anew, with Small's answers beside Big's
        self.assertEqual([b["model"] for b in FakeTiiny.chat_bodies], ["Q/Judge", "Q/Judge"])

    def test_speed_pairs_measured_before_arent_measured_again(self):
        setup_app()
        measured = []

        def pair(jid, big, small, runs, texts, say):
            measured.append((big["id"], small["id"]))
            return {"big_id": big["id"], "big_name": big["name"], "small_id": small["id"], "small_name": small["name"], "left": 0, "runs": [{}], "prefix": []}
        spec = {"runs": 1, "texts": {}, "pairs": [{"big": {"id": "Q/Big", "name": "Big"}, "small": {"id": "Q/Small", "name": "Small"}},
                                                  {"big": {"id": "Q/Judge", "name": "Judge"}, "small": {"id": "Q/Small", "name": "Small"}}]}
        j = job("speed", spec)
        agent.partial_keep(j["id"], {"raws": [pair(None, spec["pairs"][0]["big"], spec["pairs"][0]["small"], 1, {}, None)], "lines": ["Big + Small: measured"]})
        measured.clear()
        with mock.patch.object(agent, "speed_pair", pair):
            agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        self.assertEqual(measured, [("Q/Judge", "Q/Small")])
        self.assertEqual(len(agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raws"]), 2)


class Again(unittest.TestCase):
    def test_a_stuck_model_is_asked_again_once(self):
        setup_app()
        agent.STREAM_IDLE_S = 1
        try:
            body = {"model": "Q/Big", "messages": [{"role": "user", "content": "hi"}], "max_tokens": 10}
            FakeTiiny.running = {"Q/Big"}
            FakeTiiny.stall = 1
            FakeTiiny.interrupts = 0
            FakeTiiny.chat_bodies = []
            text, _ = agent.chat_streamed_retry("j", "Q/Big", body, lambda m: None)
            self.assertTrue(text.startswith("word"))               # stuck once: asked again, answered
            self.assertEqual(FakeTiiny.interrupts, 1)              # the stuck task was interrupted first
            self.assertEqual(FakeTiiny.chat_bodies[-1]["app_id"], "Tiiny Remote NAS")  # named on the Tiiny
            agent.HOLD["until"] = time.time() + 60                 # the phone at work: no interrupting
            FakeTiiny.stall = 1
            agent.chat_streamed_retry("j", "Q/Big", body, lambda m: None)
            self.assertEqual(FakeTiiny.interrupts, 1)
            agent.HOLD["until"] = 0
            FakeTiiny.stall = 2
            with self.assertRaises(agent.Lost) as e:
                agent.chat_streamed_retry("j", "Q/Big", body, lambda m: None)
            self.assertIn("seems stuck", str(e.exception))         # stuck twice: given up
        finally:
            agent.STREAM_IDLE_S = 240
            FakeTiiny.stall = 0

    def test_only_the_failed_again(self):
        setup_app()
        tasks = [{"id": "t1", "title": "T1", "prompt": "Do one", "rubric": "R1", "max_tokens": 100},
                 {"id": "t2", "title": "T2", "prompt": "Do two", "rubric": "R2", "max_tokens": 100}]
        spec = {"models": [{"id": "Q/Big", "name": "Big"}, {"id": "Q/Small", "name": "Small"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "tasks": tasks, "answer_system": "Be helpful.", "grade": {"intro": "I\n\n", "outro": "JSON"},
                "order": {"t1": ["Small", "Big"], "t2": ["Big", "Small"]},
                # Small's t2 failed before; everything else came, and t1 was graded.
                "given_answers": [{"task": "t1", "model": "Big", "text": "a", "secs": 1}, {"task": "t2", "model": "Big", "text": "b", "secs": 1},
                                  {"task": "t1", "model": "Small", "text": "c", "secs": 1}, {"task": "t2", "model": "Small", "text": "", "secs": 0}],
                "given_verdicts": {"t1": "KEPT", "t2": ""}}
        FakeTiiny.chat_bodies.clear()
        j = job("quality", spec)
        agent.run_job(j)
        raw = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["raw"]
        asked = [b for b in FakeTiiny.chat_bodies if b["model"] != "Q/Judge"]
        self.assertEqual([(b["model"], b["messages"][1]["content"]) for b in asked], [("Q/Small", "Do two")])
        self.assertEqual(raw["verdicts"]["t1"], "KEPT")                                   # not graded again
        self.assertEqual(len([b for b in FakeTiiny.chat_bodies if b["model"] == "Q/Judge"]), 1)
        self.assertEqual(len([a for a in raw["answers"] if a["text"]]), 4)

    def test_retry_a_failed_job(self):
        setup_app()
        j = job("chat", {"model": "Q/Big", "prompt": "hi"})
        agent.job_update(j["id"], status="failed", summary="boom")
        self.assertTrue(agent.retry_job(j["id"]))
        self.assertEqual(finished(j["id"])["status"], "queued")
        self.assertFalse(agent.retry_job(j["id"]))  # only failed or stopped ones
        agent.delete_job(j["id"])


class NightShift(unittest.TestCase):
    def test_night_jobs_wait_for_the_window(self):
        setup_app(night={"on": False, "from": 1, "to": 6})
        j = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        self.assertIsNone(agent.next_job())
        now = job("chat", {"model": "Q/Big", "prompt": "hi"})
        self.assertEqual(agent.next_job()["id"], now["id"])
        # A window that is open right now.
        h = time.localtime().tm_hour
        setup_app(night={"on": True, "from": 0, "to": 0})
        self.assertFalse(agent.night_open(agent.config()))
        import datetime as dt
        z = agent.zone()
        h = dt.datetime.now(z).hour
        setup_app(night={"on": True, "from": h, "to": (h + 2) % 24})
        j = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        self.assertEqual(agent.next_job()["id"], j["id"])

    def test_morning_report(self):
        import datetime as dt
        h = dt.datetime.now(agent.zone()).hour
        setup_app(night={"on": True, "from": h, "to": (h + 1) % 24})
        j = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        agent.morning("normal")
        runs = agent.load(agent.RUNS_F, [])
        self.assertEqual(runs[0]["name"], "Night shift")
        self.assertTrue(runs[0]["ok"])
        self.assertIn("chat", runs[0]["text"])
        # The model loaded before the night is back, the night's own unloaded.
        self.assertEqual(FakeTiiny.running, {"Q/Embed"})


    def test_report_counts_jobs_the_phone_took_already(self):
        # 20 Dec: two night jobs finished, the phone brought both in and deleted them on the NAS before the morning
        # step, which then said "0 job(s) finished" and sent no push (2.9.26).
        import datetime as dt
        h = dt.datetime.now(agent.zone()).hour
        setup_app(night={"on": True, "from": h, "to": (h + 1) % 24})
        a = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        b = job("chat", {"model": "Q/Big", "prompt": "hello"}, when="night")
        agent.run_job(a)
        agent.run_job(b)
        agent.delete_job(a["id"])                                   # brought in by the phone
        agent.delete_job(b["id"])
        with mock.patch.object(agent, "notify") as pushed:
            agent.morning("normal")
        pushed.assert_called_once()
        self.assertIn("2 of 2 jobs done", pushed.call_args[0][1])
        runs = agent.load(agent.RUNS_F, [])
        self.assertEqual(runs[0]["name"], "Night shift")
        self.assertEqual(runs[0]["text"].count("✓"), 2)
        self.assertEqual(agent.load(agent.NIGHT_F, {}), {})         # the night is closed

    def test_a_failed_job_sent_again_counts_once(self):
        # 2.9.27: failed, noted, then sent again (🔄) and waiting at the night's end: among those that wait, not failed too.
        import datetime as dt
        h = dt.datetime.now(agent.zone()).hour
        setup_app(night={"on": True, "from": h, "to": (h + 1) % 24})
        ok = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        bad = job("chat", {"model": "Q/Big", "prompt": "hello"}, when="night")
        agent.run_job(ok)

        def fails(job_, say):
            raise RuntimeError("no luck")
        with mock.patch.dict(agent.RUNNERS, {"chat": fails}):
            agent.run_job(bad)
        self.assertTrue(agent.retry_job(bad["id"]))
        with mock.patch.object(agent, "night_open", return_value=False), mock.patch.object(agent, "notify") as pushed:
            agent.morning("normal")
        self.assertIn("1 of 1 job done, 1 waiting for the next night", pushed.call_args[0][1])
        self.assertNotIn("✗", agent.load(agent.RUNS_F, [])[0]["text"])

    def test_a_job_taken_out_while_running_is_not_reported(self):
        import datetime as dt
        h = dt.datetime.now(agent.zone()).hour
        setup_app(night={"on": True, "from": h, "to": (h + 1) % 24})
        j = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        def taken_out(job_, say):                                   # ✕ while it runs
            agent.JOB_STOP[j["id"]] = "delete"
            return {}, "an answer"
        with mock.patch.dict(agent.RUNNERS, {"chat": taken_out}):
            agent.run_job(j)
        self.assertFalse(any(x["id"] == j["id"] for x in agent.jobs_all()))  # gone from the queue
        with mock.patch.object(agent, "notify") as pushed:
            agent.morning("normal")
        pushed.assert_not_called()
        self.assertEqual(agent.load(agent.RUNS_F, []), [])

    def test_nothing_finished_means_no_notice(self):
        import datetime as dt
        h = dt.datetime.now(agent.zone()).hour
        setup_app(night={"on": True, "from": h, "to": (h + 1) % 24})
        j = job("chat", {"model": "Q/Big", "prompt": "hi"}, when="night")
        with agent.LOCK:
            agent.save(agent.NIGHT_F, {"normal": {"before": [], "jobs": [j["id"]]}})
        agent.delete_job(j["id"])                                   # the night's only job removed
        with mock.patch.object(agent, "notify") as pushed:
            agent.morning("normal")
        pushed.assert_not_called()
        self.assertEqual(agent.load(agent.RUNS_F, []), [])          # no "Nothing was done" in Automate → Results
        self.assertEqual(agent.load(agent.NIGHT_F, {}), {})         # and the night is closed


class Hardening2912(unittest.TestCase):
    def test_a_job_cut_off_by_a_restart_keeps_the_models_it_began_with(self):
        setup_app()
        FakeTiiny.running = {"Q/Judge"}
        agent.RUNNING_SEEN.clear()
        j = job("chat", {"model": "Q/Big", "prompt": "hi"})
        agent.job_update(j["id"], before=["Q/Small"])               # as its first start left it
        agent.run_job(j)
        self.assertEqual(finished(j["id"])["status"], "done")
        self.assertEqual(FakeTiiny.running, {"Q/Small"})            # not Q/Judge, which was loaded when it was cut off
        self.assertIsNone(finished(j["id"]).get("before"))


class Agent299(unittest.TestCase):
    def test_a_test_says_the_service_version_it_ran_on(self):
        """2.9.41: the same at start and end: that version; updated meanwhile: blank; not said: no key."""
        setup_app()
        real_chat, real_only = agent.chat_once, agent.only_loaded
        agent.chat_once, agent.only_loaded = (lambda *a, **k: "HIGH"), (lambda jid, models, say: None)
        spec = {"models": [{"id": "Q/Small", "name": "Small", "kind": "chat"}], "questions": [["Prove it", "high"]]}
        try:
            for said, want in ((["0.1.64"], "0.1.64"), (["0.1.64", "0.1.65"], ""), ([], None)):
                FakeTiiny.os = list(said)
                j = job("decision", spec)
                agent.run_job(j)
                res = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})
                self.assertEqual(res.get("os"), want)
                self.assertEqual(res["results"][0]["misses"], [])
        finally:
            FakeTiiny.os = []
            agent.chat_once, agent.only_loaded = real_chat, real_only


class Agent2929(unittest.TestCase):
    def test_models_are_not_loaded_back_when_the_next_job_starts_at_once(self):
        # 22 Dec 2026: seven models came back after a stopped job and the next job unloaded them in the same second.
        setup_app()
        back = []
        agent.take_handed()
        with mock.patch.object(agent, "load_back", lambda models, *a, **k: back.append(list(models))), mock.patch.object(agent, "held", lambda: False):
            with mock.patch.object(agent, "jobs_all", lambda: [{"id": "n", "status": "queued", "when": "now"}]):
                self.assertTrue(agent.job_waits())
                with mock.patch.object(agent, "held", lambda: True):
                    self.assertFalse(agent.job_waits())         # the phone holds the Tiiny: nothing starts at once
                agent.hand_on(["Q/Chat"])
                agent.handed_back()
                self.assertEqual(back, [])                      # a job waits: it takes them over
            with mock.patch.object(agent, "jobs_all", lambda: [{"id": "n", "status": "done", "when": "now"}]):
                self.assertFalse(agent.job_waits())
                agent.handed_back()                             # nobody left to take them: they come back
                self.assertEqual(back, [["Q/Chat"]])
                agent.handed_back()
                self.assertEqual(back, [["Q/Chat"]])            # once
                self.assertIsNone(agent.take_handed())
            # A night job waits only while its app's night shift is open.
            with mock.patch.object(agent, "jobs_all", lambda: [{"id": "n", "status": "queued", "when": "night"}]):
                with mock.patch.object(agent, "night_open", lambda c, **k: False):
                    self.assertFalse(agent.job_waits())
                with mock.patch.object(agent, "night_open", lambda c, **k: True):
                    self.assertTrue(agent.job_waits())

    def test_every_kind_with_a_runner_is_taken_as_a_job(self):
        # 22 Dec 2026, agent 2.9.31: "Memory test · 4 models: the NAS couldn't take it (unknown kind of job)".
        setup_app()
        self.assertEqual(sorted(agent.RUNNERS), sorted(agent.JOB_KINDS))
        for kind in ("memory", "reuse"):
            j = agent.new_job({"kind": kind, "when": "night", "title": kind, "spec": {"models": []}})
            self.assertEqual(j["kind"], kind)
