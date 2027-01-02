"""The agent's tests: parts/jobs.py."""
import unittest
from unittest import mock

from agent_fixture import agent


class NightWindow(unittest.TestCase):
    def test_window(self):
        self.assertTrue(agent.in_window(2, 0, 1, 6))
        self.assertFalse(agent.in_window(6, 0, 1, 6))
        self.assertTrue(agent.in_window(23, 30, 22, 6))   # over midnight
        self.assertTrue(agent.in_window(5, 59, 22, 6))
        self.assertFalse(agent.in_window(12, 0, 22, 6))
        self.assertFalse(agent.in_window(3, 0, 4, 4))     # an empty window


class NightLeft(unittest.TestCase):
    def test_minutes_left(self):
        self.assertEqual(agent.night_left_min(6, 41, 7), 19)
        self.assertEqual(agent.night_left_min(23, 0, 6), 420)
        self.assertEqual(agent.night_left_min(5, 15, 6), 45)


class Hardening(unittest.TestCase):
    def test_holds_per_app(self):
        agent.HOLD.clear()
        agent.HOLD["exp"] = agent.time.time() + 60
        agent.HOLD.pop("normal", None)
        self.assertTrue(agent.held())
        agent.HOLD.clear()
        self.assertFalse(agent.held())


class NightAndCache(unittest.TestCase):
    def test_night_job_stops_after_the_window(self):
        agent.NIGHT_JOBS["n1"] = "normal"
        try:
            with mock.patch.object(agent, "configs", return_value={"normal": {"night": {"on": False}}}):
                with self.assertRaises(agent.NightOver):
                    agent.check_stop("n1", step_ok=True)
                agent.check_stop("n1", step_ok=False)  # not in the middle of a step
        finally:
            agent.NIGHT_JOBS.pop("n1", None)
