#!/usr/bin/env python3
"""Tiiny Remote NAS agent.

Runs the automations you mark "on the NAS" in the Tiiny Remote app around the clock, even when your phone is off.
The app sends it the automations and what they need (Tiiny address and key, search, email, calendar link, push);
it keeps the results for the app to fetch. Standard library only: nothing to install.
"""
import base64
import calendar
import collections
import copy
import datetime as dt
import email
import email.errors
import email.header
import email.utils
import hashlib
import hmac
import html
import http.client as httpclient
import imaplib
import ipaddress
import json
import math
import os
import re
import secrets
import shutil
import socket
import ssl
import subprocess
import sys
import threading
import time
import traceback
import urllib.parse
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from zoneinfo import ZoneInfo

# Versions: x.y.0 is a tested release; x.y.1, x.y.2 … are test builds of the next changes, and once they're tested
# and work, the next release is x.(y+1).0.
VERSION = "2.10.4"
DATA = os.environ.get("DATA_DIR", "/data")
# The token: a new one made by "New key for the agent" (in the app) is kept in /data/token and wins over
# AGENT_TOKEN from docker-compose.yml (2.9.0).
TOKEN_F = os.path.join(DATA, "token")
# A new key is made whole in this folder first (certificate, key, token); starting, the agent moves it into place.
# So a stop at any moment leaves either the old key or the new one, never half of each (2.9.0).
NEXT_DIR = os.path.join(DATA, "tls", "next")
# A fingerprint (SHA-256, not the token) of AGENT_TOKEN as last seen: when the owner changes AGENT_TOKEN in
# docker-compose.yml after a new key, the changed one wins again (2.9.1).
TOKEN_ENV_F = os.path.join(DATA, "token.env")
# A random number of this start: the app sees a restart even when the event numbers have caught up (2.9.1).
BOOT = secrets.token_hex(4)


def finish_rotate():
    """The token in NEXT_DIR marks a whole new key (it's written last, and moved last): with it there, whatever of the
    certificate and key is still in the folder moves (a stop part-way is finished next time); without it, the
    half-made set goes and the old key stays."""
    if not os.path.isdir(NEXT_DIR):
        return
    tok = os.path.join(NEXT_DIR, "token")
    if not os.path.exists(tok):
        shutil.rmtree(NEXT_DIR, ignore_errors=True)
        return
    tls = os.path.dirname(NEXT_DIR)
    for n in ("cert.pem", "key.pem"):
        if os.path.exists(os.path.join(NEXT_DIR, n)):
            os.replace(os.path.join(NEXT_DIR, n), os.path.join(tls, n))
    os.replace(tok, TOKEN_F)
    shutil.rmtree(NEXT_DIR, ignore_errors=True)


try:
    finish_rotate()
except OSError as e:
    print(f"The new key couldn't be put in place ({e}); the old one stays.", flush=True)


def read_token():
    """The token from 🔑 New key (/data/token), unless AGENT_TOKEN was changed since: then AGENT_TOKEN, as the owner
    meant (e.g. after a token was seen). Says which one, never the token itself."""
    env = os.environ.get("AGENT_TOKEN", "")
    seen = hashlib.sha256(env.encode()).hexdigest()
    try:
        with open(TOKEN_ENV_F, encoding="ascii") as f:
            before = f.read().strip()
    except OSError:
        before = None
    changed = before is not None and before != seen and os.path.exists(TOKEN_F)
    if changed:
        try:
            os.remove(TOKEN_F)  # first: the change is noted only once the old token is gone
        except OSError as e:
            print(f"Token: AGENT_TOKEN changed, but the one from 🔑 New key couldn't be removed ({e}).", flush=True)
            before = seen  # not noted: tried again next start
    if before != seen:
        try:
            fd = os.open(TOKEN_ENV_F + ".part", os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "w", encoding="ascii") as f:
                f.write(seen)
            os.replace(TOKEN_ENV_F + ".part", TOKEN_ENV_F)
        except OSError:
            pass
    if changed and not os.path.exists(TOKEN_F):
        print("Token: AGENT_TOKEN changed in docker-compose.yml, so it replaces the one from 🔑 New key.", flush=True)
        return env
    try:
        with open(TOKEN_F, encoding="ascii") as f:
            t = f.read().strip()
        if len(t) >= 32:
            print("Token: the one from 🔑 New key (/data/token).", flush=True)
            return t
    except OSError:
        pass
    return env


TOKEN = read_token()
# What this agent can do beyond the basics, for the app to know without guessing from the version (2.9.0).
# "partial" (2.9.12): a test's results are kept as they come (served while it runs, kept by a stop, gone on from after
# the night's end); "helpers": the helper the app recommends for a main model condenses long pages in automations.
# "alerts" (2.9.20): the agent watches heat and the NPU's load and tells by ntfy; the app then doesn't notify itself.
FEATURES = ["wait", "rotate", "check", "answer", "parts", "telemetry", "address2", "partial", "helpers", "alerts", "stop_run", "memory", "reuse", "loads", "translate", "pause"]
PORT = int(os.environ.get("PORT", "8765"))
LOCK = threading.Lock()
RUN_LOCK = threading.Lock()  # one automation at a time on the Tiiny (two at once share its speed; a load during writing can upset the NPU)
RUNNING = set()  # "app:automation id" running right now
CTX = threading.local()  # which app's setup the current thread works with (CTX.app); CTX.tokens while a run counts


def many(n, word):
    """"1 job", "3 jobs" (2.10.1: the log and the night's push said "job(s)")."""
    return f"{n} {word}" + ("" if n == 1 else "s")


def count_tokens(o):
    """Adds a chat answer's tokens (prompt and answer, as the Tiiny counted them) to the run under way (2.9.2: the
    token budget in Automate)."""
    u = o.get("usage") if isinstance(o, dict) else None
    if isinstance(u, dict) and hasattr(CTX, "tokens"):
        n = u.get("total_tokens") or (u.get("prompt_tokens") or 0) + (u.get("completion_tokens") or 0)
        try:
            CTX.tokens += int(n)
        except (TypeError, ValueError):
            pass
    # How much of a long prompt the Tiiny reused (2.9.23, as the app's log since 5.8.70): the measurement a later
    # change to the order of the prompts goes by. A stream may carry its usage in more than one piece: said once.
    if isinstance(u, dict):
        line = reuse_line(u.get("prompt_tokens"), (u.get("prompt_tokens_details") or {}).get("cached_tokens") if isinstance(u.get("prompt_tokens_details"), dict) else 0)
        if line and getattr(CTX, "reuse_said", None) != line:
            CTX.reuse_said = line
            log(line)


def stream_error(o):
    """The words of an error frame in a chat stream ({"error": {"message", "type", "code"}} without choices), or "".
    Tiiny's developer pages: after a stream has begun, a failure (an interruption too: "Interrupted by user", code
    499) arrives as such a frame, followed by [DONE]."""
    if not isinstance(o, dict) or o.get("choices"):
        return ""
    e = o.get("error")
    if isinstance(e, dict):
        return str(e.get("message") or e.get("type") or e.get("code") or "error")[:300]
    return str(e)[:300] if e else ""


class Interrupted(RuntimeError):
    """The Tiiny broke a chat answer off: a request of ordinary priority came while this one ran at low priority, or
    someone called an interrupt endpoint. The connection is fine; the answer can be asked for again."""


def stream_interrupted(o):
    """Is this the frame of an interrupted chat stream? Tiiny's developer pages give it as
    {"error": {"message": "Interrupted by user", "type": "interrupted", "code": 499}}."""
    e = o.get("error") if isinstance(o, dict) and not o.get("choices") else None
    return isinstance(e, dict) and (e.get("type") == "interrupted" or e.get("code") == 499 or e.get("message") == "Interrupted by user")


# Background answers (chat and research jobs) run at low priority (2.9.24): by Tiiny's developer pages any chat request
# of ordinary priority on the device, on any model, then breaks them off at once (not queued), and they are asked
# again. The tests keep ordinary priority: a measurement shouldn't be broken off.
LOW_PRIORITY = "low"
INTERRUPTED_TRIES = 10


REUSE_LOGGED_FROM = 4000


def reuse_line(prompt, cached):
    """The log's line on a prompt of 4,000 tokens or more: how many of them the Tiiny reused, by its own count."""
    try:
        prompt, cached = int(prompt or 0), int(cached or 0)
    except (TypeError, ValueError):
        return None
    if prompt < REUSE_LOGGED_FROM:
        return None
    c = max(0, min(cached, prompt))
    return f"Prompt of {prompt:,} tokens: the Tiiny reused {c:,} of them ({c * 100 // prompt}%) from the request before."
APP_RE = re.compile(r"[a-z]{1,16}")
CONFIG_F = os.path.join(DATA, "config.json")
RUNS_F = os.path.join(DATA, "runs.json")
DONE_F = os.path.join(DATA, "done.json")
UA = "Mozilla/5.0 (X11; Linux x86_64) TiinyRemoteNasAgent/" + VERSION
DEADLINE_S = 15 * 60
BUSY_CODE = re.compile(r'"(?:code|error_code|err_code)"\s*:\s*"?150004')  # as the app recognises it


def zone():
    """The phone's time zone (the app sends it), else TZ from the setup file, else UTC; never a guess for everyone."""
    for name in (config().get("time_zone"), os.environ.get("TZ")):
        if name:
            try:
                return ZoneInfo(name)
            except Exception:
                pass
    return ZoneInfo("UTC")


LOG_BUF = []          # the newest lines, for the app (GET /log): [(epoch seconds, text)]
LOG_KEEP = 3000


LOG_LOCK = threading.Lock()


def log_file():
    return os.path.join(DATA, "log.jsonl")


URL_PASSWORD = re.compile(r"(://[^/\s:@]+):[^@\s/]+@")


def log(msg):
    """To the console and the app's log; kept on disk too (agent 2.5.7), so an update or restart doesn't lose the lines
    the app hasn't fetched yet (what happened in the night)."""
    # A password inside an address (https://user:password@host/…, a calendar link, say) never reaches the log (2.9.9).
    msg = URL_PASSWORD.sub(r"\1:…@", str(msg))
    print(dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC"), msg, flush=True)
    line = (time.time(), str(msg))
    with LOG_LOCK:
        LOG_BUF.append(line)
        if len(LOG_BUF) > LOG_KEEP:
            del LOG_BUF[:len(LOG_BUF) - LOG_KEEP]
        try:
            with open(log_file(), "a", encoding="utf-8") as f:
                f.write(json.dumps(line) + "\n")
            # Now and then cut back to the newest lines.
            if len(LOG_BUF) == LOG_KEEP and os.path.getsize(log_file()) > 4_000_000:
                with open(log_file() + ".tmp", "w", encoding="utf-8") as f:
                    f.writelines(json.dumps(x) + "\n" for x in LOG_BUF)
                os.replace(log_file() + ".tmp", log_file())
        except OSError:
            pass


def load_log():
    """The lines kept from before the start (newest LOG_KEEP). A broken one (the NAS lost its power while it was
    written) is left out alone (2.10.2); before, one such line lost the whole log."""
    lines = []
    try:
        with open(log_file(), encoding="utf-8", errors="replace") as f:
            for x in f:
                try:
                    t, m = json.loads(x)
                    lines.append((float(t), str(m)))
                except (ValueError, TypeError):
                    continue
    except OSError:
        pass
    LOG_BUF[:0] = lines[-LOG_KEEP:]


# ---------- the parts ----------
# The agent is one program in several files (2.9.3): parts/*.py, run here in this order, in this file's namespace, so
# every name is shared as when it was one file (and the tests' patches of agent.<name> still reach every part). Only
# files from the image are run: the folder beside this file, which the agent's user can't write to.
PARTS = ("store", "web", "clean", "sources", "model", "automate", "jobs", "tiiny", "summary", "speed", "quality",
         "make", "research", "decision", "temperature", "memory", "translate", "run", "load_ahead", "job_queue",
         "temperatures", "link", "backups", "watch", "status", "telemetry", "alerts", "api")
_HERE = os.path.dirname(os.path.abspath(__file__))
for _part in PARTS:
    _path = os.path.join(_HERE, "parts", _part + ".py")
    with open(_path, encoding="utf-8") as _fh:
        exec(compile(_fh.read(), _path, "exec"), globals())
del _part, _path, _fh

def tighten(top):
    """Files under [top] to 0600 and folders to 0700 (best effort: a file that can't be changed is left)."""
    for root, dirs, files in os.walk(top):
        for name, mode in [(d, 0o700) for d in dirs] + [(f, 0o600) for f in files]:
            p = os.path.join(root, name)
            try:
                if not os.path.islink(p) and (os.stat(p).st_mode & 0o077):
                    os.chmod(p, mode)
            except OSError:
                pass


def main():
    if len(TOKEN) < 16:
        raise SystemExit("Set AGENT_TOKEN to a random secret of at least 16 characters (e.g. openssl rand -hex 24).")
    # The example in docker-compose.yml is public: anyone who read it could use it (2.7.1).
    if "change-me" in TOKEN.lower() or len(set(TOKEN)) < 8:
        raise SystemExit("AGENT_TOKEN is the example or too simple: set a random secret (e.g. openssl rand -hex 24).")
    # What the agent keeps (log, results, backups) is for its own user only (2.9.9: some files were readable by
    # every user of the NAS). New files by the mask; those already there are set once at the start.
    os.umask(0o077)
    os.makedirs(DATA, exist_ok=True)
    tighten(DATA)
    load_log()
    unclean = start_mark()
    move_specs()
    requeue_interrupted()
    threading.Thread(target=scheduler, daemon=True).start()
    threading.Thread(target=worker, daemon=True).start()
    threading.Thread(target=temps_loop, daemon=True).start()
    threading.Thread(target=watch_loop, daemon=True).start()
    if unclean:
        threading.Thread(target=tell_unclean, daemon=True).start()
    log(f"Tiiny Remote NAS agent {VERSION} on port {PORT} (time zone: {zone().key}; the app sends the phone's)")
    srv = Server(("0.0.0.0", PORT), Handler)
    srv.tls = tls_context()
    if srv.tls:
        threading.Thread(target=tls_startup_check, daemon=True).start()
    srv.serve_forever()


if __name__ == "__main__":
    main()
