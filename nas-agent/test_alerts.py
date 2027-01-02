"""The agent's tests: parts/alerts.py."""
import os
import time
import unittest

from agent_fixture import agent, setup_app


class Agent2920Alerts(unittest.TestCase):
    """The alerts (2.9.20): the rule in npu_alert_step is the app's AlertMath.step (AlertMathTest.kt has the same cases)."""

    def steps(self, readings, above=None, below=None, for_s=60):
        st, out = {}, []
        for now, util, own in readings:
            out += [(what, since, now) for what, since, _ in agent.npu_alert_step(st, now, util, own, above, below, for_s)]
        return out

    def test_above_is_told_after_the_time_and_ends_when_back_under(self):
        got = self.steps([(0, 10, False), (15, 90, False), (30, 95, False), (60, 99, False), (75, 99, False), (90, 99, False), (105, 20, False)], above=80)
        self.assertEqual(got, [("above_start", 15, 75), ("above_end", 15, 105)])

    def test_a_break_starts_the_time_again(self):
        got = self.steps([(0, 90, False), (30, 70, False), (45, 90, False), (90, 90, False), (105, 90, False)], above=80)
        self.assertEqual(got, [("above_start", 45, 105)])

    def test_own_work_is_left_alone_and_a_strangers_told_once_it_is_not_own(self):
        own = self.steps([(0, 90, True), (60, 90, True), (120, 90, True), (135, 10, True)], above=80)
        self.assertEqual(own, [])
        mixed = self.steps([(0, 90, True), (60, 90, True), (75, 90, False), (90, 90, False)], above=80)
        self.assertEqual(mixed, [("above_start", 0, 75)])

    def test_below_only_after_it_was_busy_and_once_per_quiet_spell(self):
        idle = self.steps([(0, 0, False), (60, 0, False), (120, 0, False)], below=5)
        self.assertEqual(idle, [])
        got = self.steps([(0, 50, False), (15, 0, False), (60, 0, False), (75, 0, False), (300, 0, False), (315, 40, False), (330, 0, False), (390, 0, False)], below=5)
        self.assertEqual(got, [("below", 15, 75), ("below", 330, 390)])

    def test_below_is_not_told_when_the_work_that_ended_was_own(self):
        self.assertEqual(self.steps([(0, 50, True), (15, 0, False), (75, 0, False)], below=5), [])
        self.assertEqual(self.steps([(0, 50, True), (15, 50, False), (30, 0, False), (90, 0, False)], below=5), [("below", 30, 90)])

    def test_the_setup_is_read_and_marks_out_of_range_are_off(self):
        self.assertIsNone(agent.alert_setup({}))
        self.assertIsNone(agent.alert_setup({"alerts": {"on": False, "heat": 75}}))
        got = agent.alert_setup({"alerts": {"on": True, "heat": 75, "npu_above": 80, "npu_below": None, "for_s": 90, "own": True}})
        self.assertEqual(got, {"heat": 75.0, "above": 80.0, "below": None, "for_s": 90.0, "own": True})
        got = agent.alert_setup({"alerts": {"on": True, "heat": "hot", "npu_above": 100, "npu_below": 0}})
        self.assertEqual(got, {"heat": None, "above": None, "below": None, "for_s": 60.0, "own": False})

    def test_a_round_tells_by_ntfy_keeps_the_alarm_and_serves_it_with_the_telemetry(self):
        setup_app()
        cfg = agent.load(agent.CONFIG_F, {})
        cfg["apps"]["normal"]["alerts"] = {"on": True, "heat": 75, "npu_above": 80, "npu_below": 5, "for_s": 30, "own": False}
        agent.save(agent.CONFIG_F, cfg)
        keep = (agent.tiiny, agent.hottest, agent.notify)
        said, status, heat = [], {}, {"now": 60.0}
        agent.tiiny = lambda path, **kw: status
        agent.hottest = lambda: heat["now"]
        agent.notify = lambda title, text, **kw: said.append(title)
        agent.ALARMS["rows"] = []
        agent.ALERT.update(npu={}, heat_row=None, heat_armed=True, heat_said=0.0, above_row=None, mine_until=0.0)
        try:
            def at(t, util, apps=("somebody",), hot=60.0):
                status.clear()
                status.update(devices=[{"util_percent": util}], occupants=[{"app_id": a} for a in apps])
                heat["now"] = hot
                agent.alert_tick(now=t)
            t0 = time.time() - 600
            at(t0, 95)
            at(t0 + 15, 95)
            self.assertEqual(said, [])
            at(t0 + 30, 97, hot=78.0)
            self.assertEqual(said, ["Tiiny: heat above 75 °C", "Tiiny: NPU above 80% for 30 s"])
            at(t0 + 45, 99, hot=79.0)
            at(t0 + 60, 0, apps=(), hot=74.0)
            at(t0 + 90, 0, apps=(), hot=60.0)
            self.assertEqual(said[2:], ["Tiiny: NPU below 5% for 30 s"])
            rows = agent.public_telemetry(1)["alarms"]
            self.assertEqual([(r["kind"], round(r["t"] - t0), round(r["end"] - t0), r["peak"]) for r in rows],
                             [("heat", 30, 60, 79.0), ("npu_above", 0, 60, 99.0), ("npu_below", 60, 90, 0.0)])
            # The app's own work (every task carries its name), then the agent's: nothing is told, nothing kept.
            said.clear()
            agent.ALERT["npu"] = {}
            for i in range(4):
                at(t0 + 200 + 15 * i, 95, apps=("Tiiny Remote", "Tiiny Remote NAS"))
            agent.ALERT["mine_until"] = t0 + 400
            for i in range(4):
                at(t0 + 300 + 15 * i, 95, apps=("API",))
            self.assertEqual(said, [])
            self.assertEqual(len(agent.public_telemetry(1)["alarms"]), 3)
            # "Also for my own work": told.
            cfg["apps"]["normal"]["alerts"]["own"] = True
            agent.save(agent.CONFIG_F, cfg)
            agent.ALERT["npu"] = {}
            for i in range(4):
                at(t0 + 420 + 15 * i, 95, apps=("Tiiny Remote",))
            self.assertEqual(said, ["Tiiny: NPU above 80% for 30 s"])
        finally:
            agent.tiiny, agent.hottest, agent.notify = keep
            agent.ALARMS["rows"] = None
            agent.ALERT.update(npu={}, heat_row=None, above_row=None)
            try:
                os.remove(agent.ALARMS_F)
            except OSError:
                pass

    def test_the_readings_come_every_15_s_while_a_job_runs_or_the_npu_works(self):
        keep = dict(agent.ALERT)
        try:
            agent.TEMP_BUSY["until"] = 0
            agent.ALERT.update(util=None, util_at=0.0)
            rows = agent.TELEMETRY.get("rows")
            agent.TELEMETRY["rows"] = []
            self.assertEqual(agent.temp_pause(), 60)
            agent.ALERT.update(util=40.0, util_at=time.time())
            self.assertEqual(agent.temp_pause(), 15)
            agent.ALERT.update(util=2.0, util_at=time.time())
            self.assertEqual(agent.temp_pause(), 60)
            with agent.RUN_LOCK:
                self.assertEqual(agent.temp_pause(), 15)
            agent.TELEMETRY["rows"] = rows
        finally:
            agent.ALERT.update(keep)
