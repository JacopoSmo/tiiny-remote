"""Automated checks of the NAS agent, run on every build (a failing check stops the release). A small fake Tiiny
answers like the real one, so the night shift and the tests are checked end to end.

This file holds what the checks share; they stand in test_<part>.py, one file for each part of the agent."""
import base64
import json
import os
import sys
import tempfile
import threading
import time
import unittest
from unittest import mock
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

os.environ["DATA_DIR"] = tempfile.mkdtemp(prefix="agent-test-")
os.environ["AGENT_TOKEN"] = "test-token-0123456789abcdef"
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import agent  # noqa: E402

PNG = base64.b64encode(b"\x89PNG\r\n\x1a\n" + b"x" * 200).decode()


class FakeTiiny(BaseHTTPRequestHandler):
    running = set()
    models = [{"id": "Q/Big", "thinking": {"supported": True, "toggleable": True}},
              {"id": "Q/Small", "thinking": {"supported": False}},
              {"id": "openai/gpt-oss-20b", "thinking": {"supported": True, "toggleable": False}},
              {"id": "Q/Judge", "thinking": {"supported": True, "toggleable": True}}]
    chat_bodies = []
    interrupts = 0      # how often interrupt_all was called
    os = []             # the service versions the upgrade service says, one after the other (the last one stays)
    crowded = False     # unload_candidate says Q/Small must go
    npu = None          # (used, need) unload_candidate reports, with the shares /running gives
    hang = None         # this model stays "loading" while Q/Mid is loaded
    never = None        # this model stays "loading" for good
    launched = []       # the order models were started in
    stall = 0           # this many streamed answers stop sending after a word
    fail_next = 0       # how many chat requests answer 500
    slow = 0.0          # seconds each chat answer takes
    verdict = '{"A": {"score": 7, "why": "fine"}, "B": {"score": 4, "why": "weak"}}'
    summary = None      # the summary worker's fields (GET /kb/memory/schedule with Host kb.tiiny.local); None: no such address
    kb_hosts = []       # the Host header of each /kb/ request

    def log_message(self, *a):
        pass

    def send(self, code, obj, ctype="application/json"):
        body = obj if isinstance(obj, bytes) else json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path.startswith("/kb/memory/"):
            FakeTiiny.kb_hosts.append(self.headers.get("Host"))
            if FakeTiiny.summary is None:
                return self.send(404, {"detail": "Not Found"})
            if self.path.endswith("/schedule"):
                return self.send(200, {"nightly_start_hour": 23, "nightly_end_hour": 5, "summary_worker": FakeTiiny.summary})
            return self.send(200, {"automatic_summary_enabled": True, "model_id": "g/gemma", "running_models": []})
        if self.path == "/v1/models":
            return self.send(200, {"data": self.models})
        if self.path == "/api/v1/models/":
            sizes = {"Q/Small": 5, "Q/Mid": 40, "Q/Big": 56}
            return self.send(200, {"data": [{"id": m, "npu_usage": sizes.get(m, 50)} for m in ("Q/Big", "Q/Mid", "Q/Small", "Q/Judge")]})
        if self.path == "/api/v1/models/running":
            share = {"Q/Small": 5, "Q/Mid": 40}
            def status(m):
                return "loading" if m == FakeTiiny.never or (m == FakeTiiny.hang and "Q/Mid" in self.running) else "running"
            return self.send(200, {"instances": {"running": [{"model_id": m, "npu_usage": share.get(m, 50), "status": status(m),
                                                              "progress": 100.0 if status(m) == "running" else 40.0}
                                                             for m in sorted(self.running)]}})
        if self.path == "/upgrade/api/v2/device" and FakeTiiny.os:
            return self.send(200, {"data": {"versions": {"current": FakeTiiny.os.pop(0) if len(FakeTiiny.os) > 1 else FakeTiiny.os[0]}}})
        if self.path == "/api/v1/npu/status":
            return self.send(200, {"npu": {"status": "ready", "reason": None}, "devices": [{"mem_used_mb": 21914, "mem_total_mb": 24576}]})
        if self.path.endswith("/unload_candidate"):
            # Room for everything except when the fake is told otherwise: then Q/Small must go.
            need = FakeTiiny.crowded and "Q/Small" in FakeTiiny.running
            o = {"unload_required": need, "model_id": ["Q/Small"] if need else []}
            if FakeTiiny.npu:
                o.update(npu_used=FakeTiiny.npu[0], npu_required=FakeTiiny.npu[1])
            return self.send(200, o)
        self.send(404, {"error": "nope"})

    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0") or 0)
        body = json.loads(self.rfile.read(n) or b"{}")
        p = self.path
        if p.endswith("/launch"):
            FakeTiiny.running.add(body["model_id"])
            FakeTiiny.launched.append(body["model_id"])
            return self.send(200, {"message": "start loading"})
        if p.endswith("/stop"):
            FakeTiiny.running.discard(urllib.request.unquote(p.split("/")[-2]))
            return self.send(200, {"message": "stopped"})
        if p == "/api/v1/models/interrupt_all":
            FakeTiiny.interrupts += 1
            return self.send(200, {"message": "interrupted"})
        if p == "/v1/images/generations":
            return self.send(200, {"data": [{"b64_json": PNG}]})
        if p == "/v1/chat/completions":
            FakeTiiny.chat_bodies.append(body)
            if FakeTiiny.fail_next > 0:
                FakeTiiny.fail_next -= 1
                return self.send(500, {"error": {"message": "server error"}})
            if body["model"] not in self.running:
                return self.send(400, {"error": {"message": "model not loaded"}})
            time.sleep(FakeTiiny.slow)
            user = body["messages"][-1]["content"]
            if "grading answers" in user:
                text = FakeTiiny.verdict
            elif "Summarise this earlier part" in body["messages"][0]["content"]:
                text = "They chose Cascais over Sintra. " * 10
            else:
                text = "word " * 50
            if body.get("stream"):
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.end_headers()
                if FakeTiiny.stall > 0:  # a model that stops sending mid-answer
                    FakeTiiny.stall -= 1
                    self.wfile.write(b"data: " + json.dumps({"choices": [{"delta": {"content": "Hm"}}]}).encode() + b"\n\n")
                    self.wfile.flush()
                    time.sleep(2.5)
                    return
                for piece in (text[:len(text) // 2], text[len(text) // 2:]):
                    self.wfile.write(b"data: " + json.dumps({"choices": [{"delta": {"content": piece}}]}).encode() + b"\n\n")
                    self.wfile.flush()
                self.wfile.write(b"data: [DONE]\n\n")
                return
            return self.send(200, {"choices": [{"message": {"content": text}}], "usage": {"completion_tokens": 300}})
        self.send(404, {"error": "nope"})


class QuietServer(ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        pass  # a connection the test broke off on purpose (Stop now)


def serve(handler):
    srv = QuietServer(("127.0.0.1", 0), handler)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv


TIINY = serve(FakeTiiny)
TEXTS = {"story": "Write a story.", "code": "Write a Python function.", "job_system": "Summarise this earlier part of a conversation", "job_text": "User: hi",
         "prefix_text": "Note 1\n\n" + "x" * 2000, "q1": "Which town?", "q2": "How long?"}


def setup_app(night=None):
    cfg = {"tiiny": {"url": f"http://127.0.0.1:{TIINY.server_port}", "api_key": "k"}, "time_zone": "Europe/Zurich",
           "automations": []}
    if night:
        cfg["night"] = night
    agent.save(agent.CONFIG_F, {"apps": {"normal": cfg}})
    agent.save(agent.JOBS_F, [])
    agent.save(agent.RUNS_F, [])
    agent.save(agent.NIGHT_F, {})
    agent.CTX.app = "normal"
    agent.THINKING.clear()
    FakeTiiny.running = {"Q/Embed"}
    FakeTiiny.chat_bodies = []
    FakeTiiny.fail_next = 0
    FakeTiiny.slow = 0.0


def job(kind, spec, when="now", jid=None):
    return agent.new_job({"kind": kind, "when": when, "spec": spec, "title": kind, "id": jid or None})


def finished(jid):
    return next(j for j in agent.jobs_all() if j["id"] == jid)


class FakeResp:
    def __init__(self, lines, status=200):
        self.lines, self.status, self.closed = [x.encode() for x in lines], status, False
        self.fp = None
        self.tr_conn = mock.Mock(sock=None)

    def __iter__(self):
        return iter(self.lines)

    def read(self, n=-1):
        return b"".join(self.lines)[:n]

    def close(self):
        self.closed = True
