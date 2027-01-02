"""The agent's tests: agent.py itself: the log, the key and its change, tokens counted, a stream's errors."""
import json
import os
import tempfile
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class LogKept(unittest.TestCase):
    def test_log_survives_a_restart(self):
        setup_app()
        agent.log("before the restart")
        agent.LOG_BUF.clear()
        agent.load_log()
        self.assertIn("before the restart", [m for _, m in agent.LOG_BUF])

    def test_a_broken_line_costs_only_itself(self):
        """2.10.2: one line cut by a power failure lost the whole log at the next start."""
        setup_app()
        with open(agent.log_file(), "w", encoding="utf-8") as f:
            f.write(json.dumps([1.0, "first"]) + "\n" + '[2.0, "cut of' + "\n" + "\x00\x00\n" + "7\n" + json.dumps([3.0, "last"]) + "\n")
        agent.LOG_BUF.clear()
        agent.load_log()
        self.assertEqual([m for _, m in agent.LOG_BUF], ["first", "last"])


class RotateTest(unittest.TestCase):
    def test_a_whole_new_key_is_put_in_place_and_half_a_one_dropped(self):
        import tempfile
        d = tempfile.mkdtemp()
        tls, nxt = os.path.join(d, "tls"), os.path.join(d, "tls", "next")
        os.makedirs(nxt)
        old = (agent.NEXT_DIR, agent.TOKEN_F)
        agent.NEXT_DIR, agent.TOKEN_F = nxt, os.path.join(d, "token")
        try:
            for n in ("cert.pem", "key.pem"):
                open(os.path.join(nxt, n), "w").write(n)
            agent.finish_rotate()  # no token yet: half a key, dropped
            self.assertFalse(os.path.exists(nxt))
            self.assertFalse(os.path.exists(agent.TOKEN_F))
            os.makedirs(nxt)
            for n in ("cert.pem", "key.pem", "token"):
                open(os.path.join(nxt, n), "w").write(n)
            agent.finish_rotate()
            self.assertEqual(open(os.path.join(tls, "cert.pem")).read(), "cert.pem")
            self.assertEqual(open(agent.TOKEN_F).read(), "token")
            self.assertFalse(os.path.exists(nxt))
        finally:
            agent.NEXT_DIR, agent.TOKEN_F = old

    def test_a_restarted_agent_says_reset(self):
        seq, kinds = agent.wait_events(10**9, "normal", timeout=0)
        self.assertEqual(kinds, ["reset"])

    def test_a_stop_part_way_through_the_move_is_finished_next_time(self):
        import tempfile
        d = tempfile.mkdtemp()
        tls, nxt = os.path.join(d, "tls"), os.path.join(d, "tls", "next")
        os.makedirs(nxt)
        old = (agent.NEXT_DIR, agent.TOKEN_F)
        agent.NEXT_DIR, agent.TOKEN_F = nxt, os.path.join(d, "token")
        try:
            open(os.path.join(tls, "cert.pem"), "w").write("new cert")  # moved before the stop
            for n, t in (("key.pem", "new key"), ("token", "new token")):
                open(os.path.join(nxt, n), "w").write(t)
            agent.finish_rotate()
            self.assertEqual(open(os.path.join(tls, "key.pem")).read(), "new key")
            self.assertEqual(open(agent.TOKEN_F).read(), "new token")
        finally:
            agent.NEXT_DIR, agent.TOKEN_F = old


class KeyAndEvents291(unittest.TestCase):
    def _dirs(self):
        d = tempfile.mkdtemp()
        old = (agent.NEXT_DIR, agent.TOKEN_F, agent.TOKEN_ENV_F)
        agent.NEXT_DIR = os.path.join(d, "tls", "next")
        agent.TOKEN_F, agent.TOKEN_ENV_F = os.path.join(d, "token"), os.path.join(d, "token.env")
        self.addCleanup(lambda: setattr(agent, "NEXT_DIR", old[0]) or setattr(agent, "TOKEN_F", old[1]) or setattr(agent, "TOKEN_ENV_F", old[2]))
        return d

    def test_a_changed_agent_token_wins_over_the_new_key(self):
        self._dirs()
        new = "n" * 20 + "0123456789abcdef"
        with mock.patch.dict(os.environ, {"AGENT_TOKEN": "first-token-0123456789"}):
            self.assertEqual(agent.read_token(), "first-token-0123456789")  # remembers AGENT_TOKEN as seen
            open(agent.TOKEN_F, "w").write(new)  # 🔑 New key
            self.assertEqual(agent.read_token(), new)
        with mock.patch.dict(os.environ, {"AGENT_TOKEN": "second-token-0123456789"}):
            self.assertEqual(agent.read_token(), "second-token-0123456789")
            self.assertFalse(os.path.exists(agent.TOKEN_F))
        self.assertNotIn("second-token", open(agent.TOKEN_ENV_F).read())  # only a fingerprint is kept

    def test_another_start_or_a_too_old_number_says_reset(self):
        agent.bump("runs", "normal")
        seq = agent.EVENTS["seq"]
        self.assertEqual(agent.wait_events(seq - 1, "normal", timeout=0, boot="other")[1], ["reset"])
        self.assertEqual(agent.wait_events(seq - 1, "normal", timeout=0, boot=agent.BOOT)[1], ["runs"])
        for _ in range(60):
            agent.bump("jobs", "exp")
        self.assertEqual(agent.wait_events(seq - 1, "normal", timeout=0, boot=agent.BOOT)[1], ["reset"])

    def test_a_reply_that_fails_drops_the_new_key(self):
        import shutil
        if not shutil.which("openssl"):
            self.skipTest("no openssl")
        self._dirs()

        class H:
            def encrypted(self):
                return True

            def reply(self, code, obj, retry_after=None):
                if code == 200:
                    raise BrokenPipeError()
                self.code = code

        agent.ROTATE["at"] = 0.0
        with self.assertRaises(BrokenPipeError):
            agent.rotate(H())
        self.assertFalse(os.path.exists(agent.NEXT_DIR))
        self.assertTrue(agent.ROTATE_LOCK.acquire(blocking=False))  # not left held
        agent.ROTATE_LOCK.release()
        self.assertEqual(agent.ROTATE["at"], 0.0)

    def test_the_five_minutes_hold_across_a_restart(self):
        self._dirs()
        open(agent.TOKEN_F, "w").write("x" * 40)  # made just now (its time), before a restart
        agent.ROTATE["at"] = 0.0

        class H:
            code = None

            def encrypted(self):
                return True

            def reply(self, code, obj, retry_after=None):
                self.code = code

        h = H()
        agent.rotate(h)
        self.assertEqual(h.code, 429)


class TokenCount292(unittest.TestCase):
    def test_counts_only_inside_a_run_and_falls_back_to_parts(self):
        agent.CTX.__dict__.pop("tokens", None)
        agent.count_tokens({"usage": {"total_tokens": 50}})  # no run: nothing to add to, no error
        self.assertFalse(hasattr(agent.CTX, "tokens"))
        agent.CTX.tokens = 0
        try:
            agent.count_tokens({"usage": {"total_tokens": 50}})
            agent.count_tokens({"usage": {"total_tokens": 0, "prompt_tokens": 7, "completion_tokens": 3}})
            agent.count_tokens({"usage": {"total_tokens": "many"}})
            agent.count_tokens({"choices": []})
            self.assertEqual(agent.CTX.tokens, 60)
        finally:
            agent.CTX.__dict__.pop("tokens", None)


class Agent299(unittest.TestCase):
    """2.9.9: slow headers are cut off; a long email list says where it ends; a calendar that failed isn't ticked."""

    def test_no_url_password_in_the_log(self):
        agent.log("Couldn't read https://anna:s3cretpw@cal.example/x.ics today")
        with agent.LOG_LOCK:
            last = agent.LOG_BUF[-1][1]
        self.assertNotIn("s3cretpw", last)
        self.assertIn("https://anna:…@cal.example/x.ics", last)

    def test_a_port_is_not_taken_for_a_password(self):
        self.assertTrue(agent.URL_PASSWORD.sub(r"\1:…@", "see http://host:8080/path") == "see http://host:8080/path")


class Agent2923ReuseLine(unittest.TestCase):
    """2.9.23: the log says how much of a long prompt the Tiiny reused (the app's ReuseLineTest has the same cases)."""

    def test_the_line(self):
        self.assertIsNone(agent.reuse_line(3999, 3000))
        self.assertEqual(agent.reuse_line(12345, 2100), "Prompt of 12,345 tokens: the Tiiny reused 2,100 of them (17%) from the request before.")
        self.assertEqual(agent.reuse_line(4000, None), "Prompt of 4,000 tokens: the Tiiny reused 0 of them (0%) from the request before.")
        self.assertEqual(agent.reuse_line(5000, 9000), "Prompt of 5,000 tokens: the Tiiny reused 5,000 of them (100%) from the request before.")
        self.assertIsNone(agent.reuse_line("many", 1))

    def test_a_chat_answer_is_logged_once(self):
        said = []
        keep = agent.log
        agent.log = lambda line: said.append(line)
        try:
            agent.CTX.reuse_said = None
            o = {"usage": {"prompt_tokens": 8000, "completion_tokens": 10, "prompt_tokens_details": {"cached_tokens": 6000}}}
            agent.count_tokens(o)
            agent.count_tokens(o)
            agent.count_tokens({"usage": {"prompt_tokens": 100, "completion_tokens": 10}})
            self.assertEqual(said, ["Prompt of 8,000 tokens: the Tiiny reused 6,000 of them (75%) from the request before."])
        finally:
            agent.log = keep


class Agent2924StreamError(unittest.TestCase):
    """2.9.24: an error frame in a chat stream isn't skipped. The frame is the one in Tiiny's developer pages."""

    def test_the_frame_is_read(self):
        frame = json.loads('{"error": {"message": "Interrupted by user", "type": "interrupted", "code": 499}}')
        self.assertEqual(agent.stream_error(frame), "Interrupted by user")
        self.assertEqual(agent.stream_error({"error": "model crashed"}), "model crashed")
        self.assertEqual(agent.stream_error({"choices": [{"delta": {"content": "error"}}]}), "")
        self.assertEqual(agent.stream_error({"choices": [{"delta": {}}], "error": None}), "")
        self.assertEqual(agent.stream_error({"usage": {"prompt_tokens": 3}}), "")
        self.assertEqual(agent.stream_error("text"), "")
