"""The agent's tests: parts/load_ahead.py."""
import unittest
from unittest import mock

from agent_fixture import agent


class Agent296(unittest.TestCase):
    def test_load_ahead_busy_not_marked(self):
        agent.PRELOADED.clear()
        soon = agent.dt.datetime.now(agent.zone()) + agent.dt.timedelta(minutes=10)
        cfgs = {"normal": {"preload": {"on": True, "plan": [{"model": "Q/M", "dow": soon.isoweekday(), "hour": soon.hour}]}}}
        with mock.patch.object(agent, "configs", return_value=cfgs), mock.patch.object(agent, "jobs_all", return_value=[{"status": "running"}]), \
                mock.patch.object(agent, "held", return_value=False), mock.patch.object(agent, "call") as called:
            agent.preload_tick()
        self.assertEqual(agent.PRELOADED, set())  # tried again at the next tick
        called.assert_not_called()
