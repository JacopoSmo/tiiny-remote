"""The agent's tests: parts/automate.py."""
import json
import time
import unittest
from unittest import mock

from agent_fixture import agent, setup_app, FakeResp


class WithoutThinking(unittest.TestCase):
    def test_clean(self):
        self.assertEqual(agent.clean("<think>hm</think>Hi"), "Hi")
        self.assertEqual(agent.clean("the template opened it</think>Hi"), "Hi")
        self.assertEqual(agent.clean("<think>cut off"), "")
        self.assertEqual(agent.clean(None), "")


class Batch2944(unittest.TestCase):
    def test_hours_of_takes_the_first_number(self):
        self.assertEqual(agent.hours_of("24"), 24)
        self.assertEqual(agent.hours_of("24h"), 24)
        self.assertEqual(agent.hours_of("the last 48 hours"), 48)
        self.assertEqual(agent.hours_of(12), 12)
        self.assertEqual(agent.hours_of("a day"), 24)
        self.assertEqual(agent.hours_of(None), 24)
        self.assertEqual(agent.hours_of(""), 24)


class HelperForAutomations(unittest.TestCase):
    """2.9.12: a long page part is condensed by the helper the app's speed test recommends for this main model."""
    PART = ("A long page. " * 400) + "\n\n(Characters 0–8000 of 20000. Read on with start=8000 if you need more.)"

    def run_it(self, helpers, ready, reply="The gist: 42."):
        setup_app()
        cfg = dict(agent.configs()["normal"], **({"helpers": helpers} if helpers is not None else {}))
        asked, steps = [], []

        def chat(model, messages, tools=None, max_tokens=3000):
            asked.append(model)
            return {"content": reply}
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "ready_ids", return_value=set(ready)), \
                mock.patch.object(agent, "chat", chat):
            return agent.condensed_page("Q/Big", "find the number", self.PART, steps), asked, steps

    def test_condensed_when_recommended_and_loaded(self):
        out, asked, steps = self.run_it({"Q/Big": "Q/Small"}, {"Q/Big", "Q/Small"})
        self.assertEqual(asked, ["Q/Small"])
        self.assertIn("The gist: 42.", out)
        self.assertTrue(out.endswith("Read on with start=8000 if you need more.)"))   # where to read on is kept
        self.assertIn("helper Small", steps[0])

    def test_left_alone_otherwise(self):
        for helpers, ready in ((None, {"Q/Small"}), ({"Q/Other": "Q/Small"}, {"Q/Small"}), ({"Q/Big": "Q/Small"}, {"Q/Big"})):
            out, asked, _ = self.run_it(helpers, ready)
            self.assertEqual((out, asked), (self.PART, []))
        out, _, _ = self.run_it({"Q/Big": "Q/Small"}, {"Q/Small"}, reply="")          # an empty answer: as it came
        self.assertEqual(out, self.PART)


class NtfyPrivacy(unittest.TestCase):
    def sent(self, cfg, private):
        got = {}
        def fake(url, data=None, headers=None, **k):
            got.update(url=url, data=data.decode(), headers=headers or {})
            return 200, "", b""
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "http", side_effect=fake):
            agent.notify("Brief", "Meeting with Anna at 10", private=private)
        return got

    def test_private_run_sends_title_only(self):
        g = self.sent({"ntfy_url": "https://ntfy.sh/t"}, private=True)
        self.assertNotIn("Anna", g["data"])
        self.assertIn("title=Brief", g["url"])

    def test_full_text_only_when_allowed_and_token_sent(self):
        self.assertIn("Anna", self.sent({"ntfy_url": "https://ntfy.sh/t"}, private=False)["data"])
        g = self.sent({"ntfy_url": "https://ntfy.sh/t", "ntfy_full": False, "ntfy_token": "tk_1"}, private=False)
        self.assertNotIn("Anna", g["data"])
        self.assertEqual("Bearer tk_1", g["headers"]["Authorization"])

    def test_private_runs(self):
        self.assertTrue(agent.private_run({"source": "email"}))
        self.assertTrue(agent.private_run({"kind": "agent", "tools": ["web", "calendar"]}))
        self.assertFalse(agent.private_run({"source": "news", "tools": []}))


class Agent2918(unittest.TestCase):
    """2.9.18: a tool call that came as text is read; unreadable arguments are said; the sender rule for emails."""

    ISSUE_12 = ("I'll look that up.\n<tool_call>\n<function=web_search>\n<parameter=query>\nTiiny AI news\n</parameter>\n"
                "</function>\n</tool_call>")

    def test_a_call_in_the_models_own_notation_is_read(self):
        calls, before, after = agent.text_tool_calls(self.ISSUE_12, {"web_search"})
        self.assertEqual(calls, [{"name": "web_search", "args": json.dumps({"query": "Tiiny AI news"})}])
        self.assertEqual((before, after), ("I'll look that up.", ""))

    def test_the_json_form_and_two_calls(self):
        text = '<tool_call>{"name": "news", "arguments": {"topic": "CES"}}</tool_call>\n<tool_call>{"name": "web_search", "arguments": "{\\"query\\": \\"x\\"}"}</tool_call> done'
        calls, before, after = agent.text_tool_calls(text, {"news", "web_search"})
        self.assertEqual([c["name"] for c in calls], ["news", "web_search"])
        self.assertEqual(json.loads(calls[0]["args"]), {"topic": "CES"})
        self.assertEqual(json.loads(calls[1]["args"]), {"query": "x"})
        self.assertEqual(after, "done")

    def test_the_closing_mark_may_be_missing_at_the_end(self):
        calls, _, _ = agent.text_tool_calls("<tool_call>\n<function=news>\n<parameter=topic>\nAI\n</parameter>\n</function>", {"news"})
        self.assertEqual(json.loads(calls[0]["args"]), {"topic": "AI"})

    def test_anything_else_is_left_as_it_came(self):
        self.assertIsNone(agent.text_tool_calls(self.ISSUE_12, {"news"}))            # not a tool that was offered
        self.assertIsNone(agent.text_tool_calls(self.ISSUE_12, set()))                # no tools offered
        self.assertIsNone(agent.text_tool_calls("Write <tool_call> like this.", {"web_search"}))
        self.assertIsNone(agent.text_tool_calls('<tool_call>{"name": "news", "arguments": {broken</tool_call>', {"news"}))
        self.assertIsNone(agent.text_tool_calls("No call here.", {"news"}))

    def test_at_the_step_limit_the_tools_stay_and_a_call_is_not_carried_out(self):
        # 2.9.56: the last request keeps its tools; a call that still comes (here as text) isn't the answer.
        asked, searched = [], []

        def chat(model, messages, tools=None, max_tokens=3000):
            asked.append(tools)
            return {"content": self.ISSUE_12 if len(asked) < 3 else "Summing up. " + self.ISSUE_12}
        a = {"name": "News", "instruction": "news", "tools": ["web"], "max_steps": 2}
        steps = []
        with mock.patch.object(agent, "chat", chat), mock.patch.object(agent, "log", lambda *_: None), \
                mock.patch.object(agent, "search", side_effect=lambda *x, **k: searched.append(x) or ([("T", "https://x.example/a", "s")], "searx")):
            out = agent.agent(a, "Q/M", steps, time.time())
        self.assertEqual(3, len(asked))
        self.assertTrue(all(asked))                      # tools in all three requests, the last one too
        self.assertEqual(2, len(searched))               # the third call wasn't carried out
        self.assertNotIn("<tool_call>", out)
        self.assertTrue(out.startswith("Summing up."))
        self.assertEqual("last step: web_search asked for and not carried out", steps[-1])

        def only_calls(model, messages, tools=None, max_tokens=3000):
            return {"content": "", "tool_calls": [{"id": "c", "type": "function", "function": {"name": "web_search", "arguments": '{"query": "x"}'}}]}
        with mock.patch.object(agent, "chat", only_calls), mock.patch.object(agent, "log", lambda *_: None), \
                mock.patch.object(agent, "search", return_value=([], "searx")):
            with self.assertRaisesRegex(RuntimeError, "still asked for a tool at its last step"):
                agent.agent(a, "Q/M", [], time.time())

    def test_an_agent_carries_out_a_call_that_came_as_text(self):
        replies = [{"content": self.ISSUE_12}, {"content": "Here is the news."}]
        sent = []

        def chat(model, messages, tools=None, max_tokens=3000):
            sent.append([dict(m) for m in messages])
            return replies[len(sent) - 1]
        with mock.patch.object(agent, "chat", chat), mock.patch.object(agent, "log", lambda *_: None), \
                mock.patch.object(agent, "search", return_value=([("Title", "https://x.example/a", "snippet")], "searx")):
            out = agent.agent({"name": "News", "instruction": "news", "tools": ["web"]}, "Q/M", [], time.time())
        self.assertEqual(out, "Here is the news.")
        second = sent[1]
        self.assertEqual(second[-2]["tool_calls"][0]["function"]["name"], "web_search")
        self.assertEqual(second[-2]["content"], "I'll look that up.")
        self.assertEqual(second[-1]["role"], "tool")
        self.assertIn("https://x.example/a", second[-1]["content"])

    def test_unreadable_arguments_are_said_to_the_model(self):
        replies = [{"content": "", "tool_calls": [{"id": "c1", "type": "function", "function": {"name": "web_search", "arguments": "{query: news"}}]},
                   {"content": "Done."}]
        sent = []

        def chat(model, messages, tools=None, max_tokens=3000):
            sent.append([dict(m) for m in messages])
            return replies[len(sent) - 1]
        with mock.patch.object(agent, "chat", chat), mock.patch.object(agent, "search") as search:
            agent.agent({"name": "News", "instruction": "news", "tools": ["web"]}, "Q/M", [], time.time())
            search.assert_not_called()
        self.assertEqual(sent[1][-1]["content"], agent.BAD_ARGUMENTS)

    def test_emails_come_with_the_sender_rule(self):
        seen = []

        def chat(model, messages, tools=None, max_tokens=3000):
            seen.append(messages)
            return {"content": "Summary."}
        with mock.patch.object(agent, "chat", chat), mock.patch.object(agent, "read_email", return_value="#1 From: Bank <x@y.example>"):
            agent.process({"instruction": "Summarise", "source": "email", "source_arg": "24"}, "Q/M", [])
            agent.agent({"name": "Mail", "instruction": "mail", "tools": ["email"]}, "Q/M", [], time.time())
            agent.agent({"name": "Web", "instruction": "web", "tools": ["web"]}, "Q/M", [], time.time())
        self.assertIn(agent.SENDER_RULE, seen[0][1]["content"])
        self.assertIn(agent.SENDER_RULE, seen[1][0]["content"])
        self.assertNotIn(agent.SENDER_RULE, seen[2][0]["content"])
        self.assertIn("where a name and its address don't fit", agent.SENDER_RULE)


class Agent2928(unittest.TestCase):
    def test_a_time_that_is_none(self):
        self.assertEqual(agent.clock_time("7:05"), (7, 5))
        self.assertEqual(agent.clock_time("18:30"), (18, 30))
        self.assertEqual(agent.clock_time("23:59"), (23, 59))
        self.assertIsNone(agent.clock_time("25:00"))  # passed the pattern until 2.9.27 and raised in the scheduler
        self.assertIsNone(agent.clock_time("07:60"))
        self.assertIsNone(agent.clock_time(""))
        self.assertIsNone(agent.clock_time(None))

    def test_an_automation_due_before_midnight_still_runs_after_it(self):
        z = agent.ZoneInfo("Europe/Zurich")
        at = lambda *d, **k: agent.dt.datetime(*d, tzinfo=z, **k)  # noqa: E731
        late = {"id": "a", "time": "23:50", "days": [5]}  # Fridays
        self.assertEqual(agent.due_key(late, at(2027, 1, 1, 23, 50), {}, "normal"), "normal:a@2027-01-01")
        # The NAS came back at 00:05 on Saturday: due ten minutes ago, under Friday's day.
        key = agent.due_key(late, at(2027, 1, 2, 0, 5), {}, "normal")
        self.assertEqual(key, "normal:a@2027-01-01")
        self.assertIsNone(agent.due_key(late, at(2027, 1, 2, 0, 5), {key: 1}, "normal"))  # never twice
        self.assertIsNone(agent.due_key(late, at(2027, 1, 2, 0, 20), {}, "normal"))  # 30 minutes are over
        self.assertIsNone(agent.due_key(late, at(2027, 1, 1, 0, 5), {}, "normal"))   # Thursday isn't one of its days
        self.assertIsNone(agent.due_key(dict(late, enabled=False), at(2027, 1, 1, 23, 50), {}, "normal"))
        # The night the clocks go forward (28 March 2027, 02:00 to 03:00): 02:30 is the moment 03:30.
        sun = {"id": "b", "time": "02:30", "days": [7]}
        self.assertIsNone(agent.due_key(sun, at(2027, 3, 28, 1, 59), {}, "normal"))
        self.assertEqual(agent.due_key(sun, at(2027, 3, 28, 3, 31), {}, "normal"), "normal:b@2027-03-28")
        # The night they go back (31 October 2027): 02:30 comes twice and the automation once.
        first = agent.due_key(sun, at(2027, 10, 31, 2, 30), {}, "normal")
        self.assertEqual(first, "normal:b@2027-10-31")
        self.assertIsNone(agent.due_key(sun, at(2027, 10, 31, 2, 30, fold=1), {first: 1}, "normal"))

    def test_an_automations_question_goes_at_low_priority(self):
        sent = []

        def fake_ask(model, body):
            sent.append(body)
            return {"content": "ok"}
        with mock.patch.object(agent, "ask_streamed", fake_ask), mock.patch.object(agent, "config", return_value={}):
            agent.chat("Qwen/Q", [{"role": "user", "content": "hi"}])
        self.assertEqual(sent[0]["priority"], "low")

    def test_a_broken_off_question_is_asked_again(self):
        # Twice broken off or busy (None from ask_streamed, 2.9.29), then the answer.
        answers = [None, None, {"content": "done"}]
        slept = []
        with mock.patch.object(agent, "ask_streamed", lambda m, b: answers.pop(0)), mock.patch.object(agent, "config", return_value={}), \
                mock.patch.object(agent, "auto_sleep", slept.append):
            msg = agent.chat("Qwen/Q", [{"role": "user", "content": "hi"}])
        self.assertEqual(msg["content"], "done")
        self.assertEqual(slept, [30, 30])

    def test_after_ten_minutes_it_is_given_up_and_another_error_is_passed_on(self):
        self.assertTrue(agent.reask_low(0))
        self.assertTrue(agent.reask_low(599))
        self.assertFalse(agent.reask_low(600))
        self.assertTrue(agent.broken_off({"error": {"code": 150004}}))
        self.assertFalse(agent.broken_off({"choices": []}))
        self.assertFalse(agent.broken_off({"error": {"code": 500}}))

        def fail(model, body):
            raise RuntimeError("The Tiiny answered HTTP 400: bad request")
        with mock.patch.object(agent, "ask_streamed", fail), mock.patch.object(agent, "config", return_value={}):
            with self.assertRaises(RuntimeError):
                agent.chat("Qwen/Q", [{"role": "user", "content": "hi"}])


class Agent2929(unittest.TestCase):
    FakeResp = FakeResp

    def test_stop_a_run_that_runs_and_one_that_does_not(self):
        agent.RUNNING.discard("normal:a1")
        self.assertFalse(agent.stop_run("normal", "a1"))
        agent.RUNNING.add("normal:a1")
        try:
            self.assertEqual(agent.running_runs("normal"), ["a1"])
            self.assertTrue(agent.stop_run("normal", "a1"))
            agent.CTX.aid = "normal:a1"
            with self.assertRaises(agent.AutoStopped):
                agent.auto_check()
        finally:
            agent.RUNNING.discard("normal:a1")
            agent.AUTO_STOP.discard("normal:a1")
            agent.CTX.aid = None

    def test_a_stopped_run_keeps_nothing_and_pushes_nothing(self):
        setup_app()
        a = {"id": "s1", "name": "Stopped one", "kind": "process", "source": "none", "instruction": "x", "model": "Q/M"}
        pushed, stored = [], []

        def stop_then_ask(*a_, **k):
            agent.AUTO_STOP.add(agent.CTX.aid)
            agent.auto_check()
        with mock.patch.object(agent, "pick_model", return_value="Q/M"), mock.patch.object(agent, "process", stop_then_ask), \
                mock.patch.object(agent, "notify", lambda *x, **k: pushed.append(x)), mock.patch.object(agent, "add_run", stored.append):
            agent.run(a)
        self.assertEqual((pushed, stored), ([], []))
        self.assertNotIn("normal:s1", agent.RUNNING)
        self.assertNotIn("normal:s1", agent.AUTO_STOP)

    def test_a_streamed_answer_with_a_tool_call_in_pieces(self):
        lines = ['data: {"choices":[{"delta":{"content":"Let me look."}}]}',
                 'data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"web_search","arguments":"{\\"query\\":"}}]}}]}',
                 'data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\\"Bern\\"}"}}]}}]}',
                 'data: [DONE]']
        with mock.patch.object(agent, "call", lambda *a, **k: (200, self.FakeResp(lines))):
            msg = agent.ask_streamed("Q/M", {"model": "Q/M"})
        self.assertEqual(msg["content"], "Let me look.")
        self.assertEqual(msg["tool_calls"][0]["function"], {"name": "web_search", "arguments": '{"query":"Bern"}'})

    def test_busy_or_broken_off_is_asked_again_and_an_answer_in_one_piece_is_taken(self):
        busy = self.FakeResp(['{"error": {"code": 150004, "message": "interrupted for a higher priority"}}'])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, busy)):
            self.assertIsNone(agent.ask_streamed("Q/M", {}))
        with mock.patch.object(agent, "call", lambda *a, **k: (503, self.FakeResp(["gateway"]))):
            self.assertIsNone(agent.ask_streamed("Q/M", {}))
        whole = self.FakeResp(['{"choices": [{"message": {"content": "whole"}}]}'])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, whole)):
            self.assertEqual(agent.ask_streamed("Q/M", {})["content"], "whole")
        with mock.patch.object(agent, "call", lambda *a, **k: (400, self.FakeResp(['{"error": "bad"}']))):
            with self.assertRaises(RuntimeError):
                agent.ask_streamed("Q/M", {})

    def test_backend_fail_just_after_a_load_is_asked_again(self):
        answers = [agent.Warming("xh2a backend fail"), agent.Warming("xh2a backend fail"), {"content": "ok"}]
        slept = []

        def ask(m, b):
            a = answers.pop(0)
            if isinstance(a, Exception):
                raise a
            return a
        with mock.patch.object(agent, "ask_streamed", ask), mock.patch.object(agent, "config", return_value={}), \
                mock.patch.object(agent, "auto_sleep", slept.append):
            self.assertEqual(agent.chat("Q/M", [{"role": "user", "content": "hi"}])["content"], "ok")
        self.assertEqual(slept, [5, 10])
        with mock.patch.object(agent, "call", lambda *a, **k: (500, self.FakeResp(['{"error": "xh2a backend fail"}']))):
            with self.assertRaises(agent.Warming):
                agent.ask_streamed("Q/M", {})
        frame = self.FakeResp(['data: {"error": {"message": "xh2a backend fail"}}', "data: [DONE]"])
        with mock.patch.object(agent, "call", lambda *a, **k: (200, frame)):
            with self.assertRaises(agent.Warming):
                agent.ask_streamed("Q/M", {})

    def test_stop_ends_an_automations_wait_for_its_load(self):
        agent.CTX.aid = "normal:w1"
        agent.AUTO_STOP.add("normal:w1")
        try:
            with self.assertRaises(agent.AutoStopped):
                agent.check_stop(None)
            with self.assertRaises(agent.AutoStopped):
                agent.auto_sleep(5)
        finally:
            agent.AUTO_STOP.discard("normal:w1")
            agent.CTX.aid = None
        agent.check_stop(None)  # no run of this thread: nothing
