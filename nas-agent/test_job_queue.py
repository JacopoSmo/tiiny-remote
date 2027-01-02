"""The agent's tests: parts/job_queue.py."""
import os
import tempfile
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class JobAbout(unittest.TestCase):
    def test_about_kept_and_listed(self):
        setup_app()
        j = agent.new_job({"kind": "chat", "when": "night", "title": "T", "about": "Model: X", "spec": {"model": "X", "prompt": "hi"}})
        self.assertEqual(agent.public_job(j)["about"], "Model: X")
        self.assertNotIn("spec", agent.public_job(j))


class Hardening2912(unittest.TestCase):
    def test_a_numeric_job_id_is_refused(self):
        setup_app()
        with self.assertRaises(ValueError):
            agent.new_job({"kind": "chat", "when": "now", "spec": {}, "title": "x", "id": 12345})


class LeftOverJobs(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.p = mock.patch.object(agent, "JOBS_F", os.path.join(self.d, "jobs.json"))
        self.p.start()
        agent.save(agent.JOBS_F, [{"id": "a", "status": "running", "kind": "quality", "app": "normal", "when": "night"},
                                  {"id": "b", "status": "queued", "kind": "speed", "app": "normal", "when": "night"}])

    def tearDown(self):
        self.p.stop()

    def test_running_after_restart_is_queued_again(self):
        agent.requeue_interrupted()
        self.assertEqual("queued", next(j for j in agent.load(agent.JOBS_F, []) if j["id"] == "a")["status"])

    def test_a_left_over_running_job_stops_at_once(self):
        agent.CTX.app = "normal"
        self.assertTrue(agent.stop_job("a", False))
        self.assertEqual("stopped", next(j for j in agent.load(agent.JOBS_F, []) if j["id"] == "a")["status"])

    def test_interrupted_three_times_fails(self):
        for _ in range(3):
            agent.requeue_interrupted()
            jobs = agent.load(agent.JOBS_F, [])
            for j in jobs:
                if j["id"] == "a" and j["status"] == "queued":
                    j["status"] = "running"
            agent.save(agent.JOBS_F, jobs)
        agent.requeue_interrupted()
        self.assertEqual("failed", next(j for j in agent.load(agent.JOBS_F, []) if j["id"] == "a")["status"])

    def test_deleting_a_left_over_running_job_removes_it(self):
        agent.CTX.app = "normal"
        with mock.patch.object(agent, "JOBS_DIR", self.d):
            self.assertTrue(agent.delete_job("a"))
        self.assertNotIn("a", [j["id"] for j in agent.load(agent.JOBS_F, [])])
        self.assertNotIn("a", agent.JOB_STOP)

    def test_a_job_stopped_while_waiting_doesnt_run(self):
        jobs = agent.load(agent.JOBS_F, [])
        next(j for j in jobs if j["id"] == "b")["status"] = "stopped"
        agent.save(agent.JOBS_F, jobs)
        ran = []
        with mock.patch.dict(agent.RUNNERS, {"speed": lambda j, say: ran.append(1) or ({}, "x")}):
            agent.run_job({"id": "b", "kind": "speed", "app": "normal", "when": "now"})
        self.assertEqual([], ran)
        self.assertEqual("stopped", next(j for j in agent.load(agent.JOBS_F, []) if j["id"] == "b")["status"])

    def test_run_now(self):
        agent.CTX.app = "normal"
        self.assertTrue(agent.run_now("b"))
        self.assertEqual("now", next(j for j in agent.load(agent.JOBS_F, []) if j["id"] == "b")["when"])
        self.assertFalse(agent.run_now("a"))


class JobFiles(unittest.TestCase):
    def test_spec_in_its_own_file_and_progress_in_memory(self):
        d = tempfile.mkdtemp()
        with mock.patch.object(agent, "JOBS_F", os.path.join(d, "jobs.json")), mock.patch.object(agent, "JOBS_DIR", d):
            agent.CTX.app = "normal"
            j = agent.new_job({"kind": "chat", "spec": {"model": "m", "prompt": "p" * 1000}, "title": "t"})
            self.assertNotIn("spec", agent.load(agent.JOBS_F, [])[0])
            self.assertEqual("m", agent.load_spec(j)["model"])
            before = os.path.getmtime(agent.JOBS_F)
            agent.job_update(j["id"], progress="writing 3k")
            self.assertEqual(before, os.path.getmtime(agent.JOBS_F))
            self.assertEqual("writing 3k", agent.public_job(agent.jobs_all()[0])["progress"])
            # An older agent's job, spec inline: moved out once.
            lst = agent.load(agent.JOBS_F, [])
            lst.append({"id": "old1", "status": "queued", "kind": "chat", "spec": {"model": "x"}})
            agent.save(agent.JOBS_F, lst)
            agent.move_specs()
            self.assertNotIn("spec", agent.load(agent.JOBS_F, [])[-1])
            self.assertEqual("x", agent.load_spec({"id": "old1"})["model"])
