"""The agent's tests: parts/temperatures.py."""
import threading
import time
import unittest
from unittest import mock

from agent_fixture import agent


class Temperatures(unittest.TestCase):
    def test_parse(self):
        out = agent.parse_temps("scmi_sensors scmi CPU_B0 44000\nscmi_sensors scmi PCB_SOC 0\n"
                                "lm75 5-0049 temp1_input 40000\nlm75 5-0048 temp1_input 42500\n"
                                "x y temp3_input 51000\nbroken line\nscmi_sensors scmi NPU notanumber\n"
                                "scmi_sensors scmi CPU_B0 45000\n")
        self.assertEqual(out, {"CPU_B0": 44.0, "Board": 40.0, "CPU_board": 42.5, "x_temp3": 51.0, "CPU_B0+": 45.0})

    def test_line_only_allows_the_command(self):
        line = agent.temp_line()
        self.assertTrue(line.startswith('command="for f in /sys/class/hwmon/'))
        self.assertIn('",restrict ssh-ed25519 ', line)
        self.assertNotIn('"', line[len('command="'):line.index('",restrict')].replace('\\"', ""))
        self.assertTrue(line.endswith("tiiny-remote-nas-temperatures"))

    def test_cool_down(self):
        agent.TEMPS.update(state="ready", now={"CPU": 70.0}, at=int(time.time()))
        self.assertEqual(agent.hottest(), 70.0)
        self.assertEqual(agent.cool_down("x", lambda m: None), 0)  # not hot: no wait
        agent.TEMPS.update(now={"CPU": 85.0})
        agent.COOL_POLL_S = 0.05
        said = []

        def cool():
            time.sleep(0.2)
            agent.TEMPS.update(now={"CPU": 60.0})
        threading.Thread(target=cool).start()
        t0 = time.time()
        agent.cool_down("x", said.append)
        self.assertLess(time.time() - t0, 5)
        self.assertTrue(any("85" in m for m in said))
        agent.TEMPS.update(at=int(time.time()) - 3600)
        self.assertIsNone(agent.hottest())  # an old reading doesn't count

    def test_endpoint(self):
        agent.TEMPS.update(state="ready", why="", now={"NPU": 43.0}, at=int(time.time()), hist=[[1, 43.0]])
        o = agent.public_temps()
        self.assertEqual(o["temps"], {"NPU": 43.0})
        self.assertIn("restrict", o["line"])
        agent.TEMPS.update(at=int(time.time()) - 3600)
        self.assertEqual(agent.public_temps()["temps"], {})  # an old reading isn't shown as now


class SshKeptOpen(unittest.TestCase):
    """Temperatures over one kept-open SSH connection (2.7.6): the first reading logs in plainly, later ones use it."""

    def setUp(self):
        self.saved = dict(agent.SSH_KEX)
        agent.SSH_KEX.clear()

    def tearDown(self):
        agent.SSH_KEX.clear()
        agent.SSH_KEX.update(self.saved)

    def run_read(self, out, rc=0):
        calls = []

        def fake(cmd, **k):
            calls.append(cmd)
            return mock.Mock(returncode=rc, stdout=out, stderr="debug1: kex: algorithm: sntrup761x25519-sha512")
        with mock.patch.object(agent, "tiiny_host", return_value="10.0.0.5"), mock.patch.object(agent, "ssh_key"), \
                mock.patch.object(agent, "ssh_master", return_value=True) as master, \
                mock.patch.object(agent, "ssh_master_stop") as stop, mock.patch.object(agent.subprocess, "run", side_effect=fake):
            try:
                agent.read_temps()
            except RuntimeError:
                pass
        return calls, master, stop

    def test_first_plain_then_kept_open(self):
        calls, master, _ = self.run_read("lm75 5-0049 temp1 41000\n")
        self.assertNotIn("ControlMaster=no", calls[0])
        master.assert_not_called()
        calls, master, _ = self.run_read("lm75 5-0049 temp1 41000\n")
        self.assertIn("ControlMaster=no", calls[0])
        self.assertIn("ControlPath=" + agent.SSH_MUX, calls[0])

    def test_broken_connection_is_closed(self):
        agent.SSH_KEX["kex"] = "x"
        _, _, stop = self.run_read("", rc=255)
        stop.assert_called_once()


class FreshInstall(unittest.TestCase):
    def test_no_config_yet_means_no_tiiny_host(self):
        with mock.patch.object(agent, "configs", return_value={}):
            self.assertEqual("", agent.tiiny_host())
        with mock.patch.object(agent, "configs", return_value={"exp": {"tiiny": {"url": "http://10.0.0.5"}}}):
            self.assertEqual("10.0.0.5", agent.tiiny_host())


class TempPause(unittest.TestCase):
    """2.9.16: every 20 s while the NPU works, a minute when it idles. 2.9.20: every 15 s."""

    def test_idle_is_a_minute(self):
        with mock.patch.dict(agent.TEMP_BUSY, {"until": 0.0}), mock.patch.dict(agent.TELEMETRY, {"rows": [[agent.time.time(), 55, 0.0]]}):
            self.assertEqual(60, agent.temp_pause())

    def test_the_app_says_busy(self):
        with mock.patch.dict(agent.TEMP_BUSY, {"until": agent.time.time() + 50}), mock.patch.dict(agent.TELEMETRY, {"rows": []}):
            self.assertEqual(15, agent.temp_pause())

    def test_the_agents_own_reading_says_busy_only_while_fresh(self):
        with mock.patch.dict(agent.TEMP_BUSY, {"until": 0.0}):
            with mock.patch.dict(agent.TELEMETRY, {"rows": [[agent.time.time() - 30, 60, 85.0]]}):
                self.assertEqual(15, agent.temp_pause())
            with mock.patch.dict(agent.TELEMETRY, {"rows": [[agent.time.time() - 600, 60, 85.0]]}):
                self.assertEqual(60, agent.temp_pause())
