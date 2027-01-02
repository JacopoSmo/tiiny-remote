"""The agent's tests: parts/temperature.py."""
import os
import unittest
from unittest import mock

from agent_fixture import agent, FakeTiiny, setup_app, job


class Agent299(unittest.TestCase):
    def test_temperature_measures_and_sends_them_back(self):
        """2.9.9: the temperature test's four requests per conversation; the measurements go back for the app's report."""
        setup_app()
        real_ask, real_only = agent.temp_ask, agent.only_loaded
        asked = []

        def temp_ask(jid, model, messages, temp, think, stop_at_think=False, more=None, right=""):
            asked.append((temp, think, stop_at_think, bool(more), messages[-1]["content"][:12]))
            return {"secs": 2.0, "right": True, "prompt": 50, "cached": 40, "thought": think and not more, "reasoned": think}, "steps"
        agent.temp_ask, agent.only_loaded = temp_ask, (lambda jid, models, say: None)
        try:
            spec = {"models": [{"id": "Q/Big", "name": "Big", "think": 0.9, "answer": 0.5}], "question": "How much?", "right": "19[.,]52",
                    "filler": "notes", "phases": ["Short question", "Long conversation"]}
            j = job("temperature", spec)
            agent.run_job(j)
        finally:
            agent.temp_ask, agent.only_loaded = real_ask, real_only
        r = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})["results"][0]
        self.assertEqual([p["name"] for p in r["phases"]], ["Short question", "Long conversation"])
        self.assertEqual(sorted(k for k in r["phases"][0] if k != "name"), ["a", "b", "h", "one"])
        # One request and the thinking at the thinking temperature; the continued and the handed-over answer at the answer's.
        self.assertEqual([(t, th, st, mo) for t, th, st, mo, _ in asked[:4]],
                         [(0.9, True, False, False), (0.9, True, True, False), (0.5, True, False, True), (0.5, False, False, False)])
        self.assertTrue(asked[2][4].startswith("<think>"))

    def test_temperature_request_reads_a_stream(self):
        setup_app()
        FakeTiiny.running.add("Q/Big")
        out, thinking = agent.temp_ask("", "Q/Big", [{"role": "user", "content": "How much?"}], 0.9, True, right="word")
        self.assertTrue(out["right"])
        self.assertFalse(out["reasoned"])
        self.assertNotIn("why", out)
        out, _ = agent.temp_ask("", "Q/Big", [{"role": "user", "content": "How much?"}], 0.9, True, stop_at_think=True)
        self.assertEqual(out.get("why"), "wrote on")


class Agent2929(unittest.TestCase):
    def test_the_temperature_test_asks_the_tasks_the_app_sends(self):
        setup_app()
        asked = []

        def fake(jid, model, messages, temp, think, stop_at_think=False, more=None, right=""):
            asked.append((messages[0]["content"], right))
            return {"secs": 1.0, "right": True, "prompt": 0, "cached": 0, "thought": False, "reasoned": True}, "thinking"
        s = {"question": "old?", "right": "1", "filler": "FILL", "phases": ["Short", "Long"],
             "tasks": [{"name": "Short", "long": False, "question": "sum?", "right": "19[.,]52"},
                       {"name": "Long", "long": True, "question": "sum?", "right": "19[.,]52"},
                       {"name": "Longer task", "long": False, "question": "workshop?", "right": "230"}]}
        with mock.patch.object(agent, "temp_ask", fake):
            phases = agent.temp_model("j", {"id": "Q/M"}, s, lambda m: None)
            self.assertEqual([p["name"] for p in phases], ["Short", "Long", "Longer task"])
            self.assertEqual(asked[0], ("sum?", "19[.,]52"))
            self.assertTrue(asked[4][0].startswith("FILL\n\nsum?"))
            self.assertEqual(asked[8], ("workshop?", "230"))
            self.assertTrue(all(set(p) == {"name", "one", "a", "b", "h"} for p in phases))
            # An app before 5.8.101 sends no tasks: the two conversations of before.
            del asked[:]
            old = agent.temp_model("j", {"id": "Q/M"}, {k: v for k, v in s.items() if k != "tasks"}, lambda m: None)
            self.assertEqual([p["name"] for p in old], ["Short", "Long"])
            self.assertEqual(asked[0], ("old?", "1"))
        # The longer task's right answer, as the app sends it, read here as the app reads it.
        right2 = r"(?<![\d.,'’])230(?![\d'’]|[.,]\d)"
        self.assertTrue(agent.re.search(right2, "profit: 230 francs"))
        self.assertFalse(agent.re.search(right2, "1,230"))
