"""The agent's tests: parts/summary.py."""
import threading
import time
import unittest
from unittest import mock

from agent_fixture import agent, FakeTiiny, setup_app


class SummaryFirst(unittest.TestCase):
    """2.9.43: a test waits while the Tiiny writes its own daily summary; read from the field names alone."""

    def setUp(self):
        setup_app()
        agent.SUMMARY.update(at=0.0, runs=False, inside=None, said="", ignore=False)
        FakeTiiny.summary, FakeTiiny.kb_hosts = None, []
        for k, v in (("PHONE_QUIET_S", 0.2), ("SUMMARY_POLL_S", 0.05), ("SUMMARY_IN_S", 0), ("SUMMARY_OUT_S", 0)):
            p = mock.patch.object(agent, k, v)
            p.start()
            self.addCleanup(p.stop)
        self.addCleanup(lambda: setattr(FakeTiiny, "summary", None))
        self.said = []
        real = agent.log
        p = mock.patch.object(agent, "log", lambda m: (self.said.append(m), real(m)))
        p.start()
        self.addCleanup(p.stop)

    def test_what_counts_as_running(self):
        runs = agent.summary_runs
        self.assertFalse(runs({}, {}))
        self.assertFalse(runs({"summary_worker": {"run_started_at": None, "in_nightly_window": True}}, {"running_models": []}))
        # 2.9.52: a model listed as running is no run (28 Dec 2026: it was the test's own model).
        self.assertFalse(runs({"summary_worker": {}}, {"running_models": ["g/gemma"]}))
        self.assertFalse(runs({"summary_worker": {"run_started_at": None, "in_nightly_window": True}}, {"running_models": [{"model_id": "Sage-A1.5-Turbo"}]}))
        self.assertTrue(runs({"summary_worker": {"run_started_at": "2026-12-28T02:30:01+01:00", "seconds_until_run_deadline": 600}}, {"running_models": ["g/gemma"]}))
        self.assertTrue(runs({"summary_worker": {"run_started_at": "2026-12-25T23:00:04+01:00", "seconds_until_run_deadline": 900.5}}, {}))
        self.assertTrue(runs({"summary_worker": {"run_started_at": "2026-12-25T23:00:04+01:00", "seconds_until_run_deadline": None}}, {}))
        self.assertFalse(runs({"summary_worker": {"run_started_at": "2026-12-25T23:00:04+01:00", "seconds_until_run_deadline": -3}}, {}))
        self.assertFalse(runs({"summary_worker": "odd"}, None))

    def test_the_log_shows_names_times_and_state_words_only(self):
        w = {"in_nightly_window": True, "run_started_at": "2026-12-25T23:00:04.5+01:00", "last_outcome": "Wrote about Anna's visit",
             "pending_day": "2026-12-23", "pending_outcome_reason": "no_qualified_model", "next_attempt_at": "tomorrow, after Anna leaves"}
        words = agent.summary_words({"summary_worker": w}, {"running_models": [{"model_id": "google/gemma-4-26B-A4B-it"}]})
        self.assertIn("inside its hours yes", words)
        self.assertIn("run started 2026-12-25T23:00:04.5+01:00", words)
        self.assertIn("reason no_qualified_model", words)
        self.assertIn("next attempt set", words)
        self.assertIn("its running models gemma-4-26B-A4B-it", words)
        self.assertNotIn("Anna", words)

    def test_a_moving_attempt_time_is_not_said_again(self):
        """2.9.45: while a summary runs the Tiiny moves "next attempt" every half minute; the line came 101 times an hour."""
        w = {"in_nightly_window": True, "run_started_at": "2026-12-26T03:30:02+01:00", "seconds_until_run_deadline": 600.0,
             "last_attempt_at": "2026-12-26T03:30:02+01:00", "next_attempt_at": "2026-12-26T03:30:17+01:00"}
        FakeTiiny.summary = dict(w)
        agent.summary_now(max_age=0)
        FakeTiiny.summary = dict(w, next_attempt_at="2026-12-26T03:30:47+01:00", last_attempt_at="2026-12-26T03:30:40+01:00")
        agent.summary_now(max_age=0)
        self.assertEqual(sum("daily summary, as the Tiiny reports it" in m for m in self.said), 1)
        FakeTiiny.summary = dict(w, pending_day="2026-12-26")
        agent.summary_now(max_age=0)
        self.assertEqual(sum("daily summary, as the Tiiny reports it" in m for m in self.said), 2)

    def test_no_such_address_means_no_pause(self):
        self.assertFalse(agent.summary_now())
        self.assertEqual(FakeTiiny.kb_hosts, ["kb.tiiny.local"])
        self.assertFalse(any("daily summary" in m for m in self.said))

    def test_a_test_waits_for_the_summary_and_goes_on_after_it(self):
        FakeTiiny.summary = {"in_nightly_window": True, "run_started_at": "2026-12-25T23:00:04+01:00", "seconds_until_run_deadline": 600.0}
        agent.CURRENT_JOB["id"] = "j1"
        self.addCleanup(lambda: agent.CURRENT_JOB.update(id=None))
        said = []
        threading.Timer(0.4, lambda: FakeTiiny.summary.update(run_started_at=None, seconds_until_run_deadline=None)).start()
        began = time.time()
        agent.summary_first("j1", said.append)
        self.assertGreaterEqual(time.time() - began, 0.55)   # the run's end, then the quiet time
        self.assertEqual(said, ["paused: the Tiiny writes its daily summary"])
        self.assertTrue(any("paused, the Tiiny writes its daily summary" in m for m in self.said))
        self.assertTrue(any("goes on after a pause" in m and "daily summary" in m for m in self.said))
        self.assertTrue(set(FakeTiiny.kb_hosts) == {"kb.tiiny.local"})

    def test_a_run_that_never_ends_costs_one_pause_only(self):
        FakeTiiny.summary = {"in_nightly_window": True, "run_started_at": "2026-12-25T23:00:04+01:00"}
        agent.CURRENT_JOB["id"] = "j1"
        self.addCleanup(lambda: agent.CURRENT_JOB.update(id=None))
        with mock.patch.object(agent, "SUMMARY_MOST_S", 0.3):
            agent.summary_first("j1", lambda m: None)
            self.assertTrue(agent.SUMMARY["ignore"])
            began = time.time()
            agent.summary_first("j1", lambda m: self.fail("paused again for the same run"))
            self.assertLess(time.time() - began, 0.25)
        FakeTiiny.summary = {"in_nightly_window": True, "run_started_at": None}
        self.assertFalse(agent.summary_now())
        self.assertFalse(agent.SUMMARY["ignore"])   # the run is over: the next one is waited for again

    def test_another_job_is_not_paused(self):
        FakeTiiny.summary = {"in_nightly_window": True, "run_started_at": "2026-12-25T23:00:04+01:00"}
        agent.CURRENT_JOB["id"] = "other"
        self.addCleanup(lambda: agent.CURRENT_JOB.update(id=None))
        agent.summary_first("j1", lambda m: self.fail("paused"))
        agent.summary_first(None, lambda m: self.fail("paused"))
