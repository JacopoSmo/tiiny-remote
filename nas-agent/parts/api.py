"""Tiiny Remote NAS agent, part: The app's interface (HTTP endpoints).

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- the app's interface ----------

# Wrong tokens (2.9.5): after FAIL_MAX within FAIL_WINDOW_S from one address, only the right token gets an answer
# from it for FAIL_LOCK_S (a wrong one: the connection just ends). A right token clears the count.
# ip -> (wrong so far, locked until, first wrong at).
# From many addresses at once (2.9.6): after FAIL_ALL wrong tokens within FAIL_WINDOW_S in all, every wrong one is
# treated as locked out until the window has passed.
FAILS = {}
FAILS_LOCK = threading.Lock()
FAIL_MAX = 10
FAIL_WINDOW_S = 15 * 60
FAIL_LOCK_S = 15 * 60
FAIL_ALL = 200
FAILS_ALL = collections.deque()  # when each recent wrong token came, from anywhere


SLOW_S = 5


class Handler(BaseHTTPRequestHandler):
    server_version = "TiinyRemoteNasAgent/" + VERSION
    timeout = 30  # a connection that sends nothing (or drip-feeds) is dropped instead of holding a thread

    def log_message(self, fmt, *args):  # no request log: it would show paths and addresses only
        pass

    # The request line and headers must be in within HEADERS_S in all (2.9.9). The 30 s above is per read, so a device
    # sending one byte every 29 s held a connection for as long as it liked, and a handful of them every slot.
    HEADERS_S = 30

    def _too_slow(self):
        try:
            self.connection.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass

    def handle_one_request(self):
        self._headers_timer = threading.Timer(self.HEADERS_S, self._too_slow)
        self._headers_timer.daemon = True
        self._headers_timer.start()
        self._parsed_at = None
        try:
            super().handle_one_request()
        finally:
            self._headers_timer.cancel()
            self._headers_timer = None  # and let go of: the timer holds this handler, and with it the connection
            # An answer that took long is written down (2.9.10): the app gives up after 15 s and says "timeout", and
            # the log here said nothing about it. Not the long wait for news (/wait), an upload or a download.
            if self._parsed_at is not None:
                took = time.monotonic() - self._parsed_at
                path = urllib.parse.urlsplit(getattr(self, "path", "")).path
                if took > SLOW_S and not path.startswith(("/wait", "/backup")) and "/files/" not in path:
                    log(f"Slow answer: {getattr(self, 'command', '?')} {path} took {took:.0f} s")

    def parse_request(self):
        try:
            return super().parse_request()
        finally:
            if self._headers_timer is not None:
                self._headers_timer.cancel()  # the headers are in: the request itself (an upload, a long wait) takes what it takes
            self._parsed_at = time.monotonic()

    def reply(self, code, obj, retry_after=None):
        body = json.dumps(obj).encode()
        self.send_response(code)
        if retry_after:
            self.send_header("Retry-After", str(max(1, math.ceil(retry_after))))
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def reply_done(self, done, why):
        """200, or a 404 that says [why] (2.10.2: it said "ok": true)."""
        self.reply(200 if done else 404, {"ok": True} if done else {"error": why})

    def encrypted(self):
        return getattr(self.connection, "cipher", None) is not None

    def authorized(self):
        # Once the app has used the encrypted link, plain HTTP is refused (except /health): the token and settings
        # can't be sent unencrypted by mistake. Deleting /data/tls/https-only allows it again.
        if not self.encrypted() and os.path.exists(HTTPS_ONLY_F):
            self.reply(426, {"error": "this agent takes only the encrypted link now (https://…:8765); in Tiiny Remote: Automate → Connectors → NAS agent → Test"})
            return False
        ip = self.client_address[0] if self.client_address else "?"
        with FAILS_LOCK:
            f = FAILS.get(ip)
            while FAILS_ALL and time.time() - FAILS_ALL[0] > FAIL_WINDOW_S:
                FAILS_ALL.popleft()
            locked = (f is not None and f[1] > time.time()) or len(FAILS_ALL) >= FAIL_ALL
        got = self.headers.get("Authorization", "")
        right = hmac.compare_digest(got.encode(), ("Bearer " + TOKEN).encode())
        if locked and not right:
            # Locked out (2.9.5): no answer to a wrong token, so guessing learns nothing; the connection just ends.
            # The right token still gets in (a shared address, or the other app with an old token, can't lock the
            # owner out); it's checked after a pause, so guessing stays slow.
            time.sleep(1)
            self.close_connection = True
            return False
        if right:
            with FAILS_LOCK:
                FAILS.pop(ip, None)
            if self.encrypted() and not os.path.exists(HTTPS_ONLY_F):
                open(HTTPS_ONLY_F, "w").close()
                log("The app now uses the encrypted link: plain HTTP is refused from here on.")
            return True
        with FAILS_LOCK:
            FAILS_ALL.append(time.time())
            if len(FAILS_ALL) == FAIL_ALL:
                log(f"{FAIL_ALL} wrong tokens within {FAIL_WINDOW_S // 60} minutes from several addresses: wrong ones get no answer for now.")
            n, _, first = FAILS.get(ip, (0, 0.0, time.time()))
            if time.time() - first > FAIL_WINDOW_S:
                n, first = 0, time.time()
            n += 1
            until = time.time() + FAIL_LOCK_S if n >= FAIL_MAX else 0.0
            FAILS[ip] = (0 if until else n, until, first)
            if len(FAILS) > 1000:  # a flood of addresses can't fill the memory; locked ones stay
                for k in sorted((k for k in FAILS if FAILS[k][1] <= time.time()), key=lambda k: FAILS[k][2])[:500]:
                    FAILS.pop(k, None)
        if until:
            log(f"{FAIL_MAX} wrong tokens from {ip}: only the right token gets an answer from it for {FAIL_LOCK_S // 60} minutes.")
        time.sleep(1)  # slows down guessing
        self.reply(401, {"error": "unauthorized"})
        return False

    def route(self):
        """The path without its query, and the app asking: header X-Tiiny-App (or ?app=), "exp" for the experimental
        one; none: the normal app."""
        u = urllib.parse.urlsplit(self.path)
        CTX.app = app_of(self.headers.get("X-Tiiny-App") or (urllib.parse.parse_qs(u.query).get("app") or [""])[0])
        return u.path

    def body(self, limit=1_000_000):
        try:
            n = int(self.headers.get("Content-Length", "0") or 0)
        except ValueError:
            raise ValueError("bad size")
        if n < 0 or n > limit:
            raise ValueError("bad size")
        return json.loads(self.rfile.read(n) or b"{}")

    def do_GET(self):
        path = self.route()
        if path == "/health":
            # "tls": this agent speaks the encrypted link (2.9.6: said only when it does), so the app never falls back to plain HTTP (with its
            # token) after a passing TLS hiccup. Nothing secret here: /health needs no token.
            return self.reply(200, {"ok": True, "tls": getattr(self.server, "tls", None) is not None})
        if not self.authorized():
            return
        if path == "/tls":
            return self.reply(200, tls_report())
        if path == "/wait":
            # Long wait: answers when a result or a job of this app changes, or after 25 s with nothing.
            q = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
            try:
                since = int((q.get("since") or ["0"])[0])
            except ValueError:
                return self.reply(400, {"error": "since: a number"})
            boot = (q.get("boot") or [""])[0][:16]
            with LOCK:
                full = WAITERS.get(CTX.app, 0) >= 8 or sum(WAITERS.values()) >= 16
                if not full:
                    WAITERS[CTX.app] = WAITERS.get(CTX.app, 0) + 1
            if full:
                return self.reply(429, {"error": "Too many waiting."}, retry_after=5)
            try:
                seq, kinds = wait_events(since, CTX.app, boot=boot)
            finally:
                with LOCK:
                    WAITERS[CTX.app] -= 1
                    if WAITERS[CTX.app] <= 0:
                        del WAITERS[CTX.app]
            return self.reply(200, {"seq": seq, "changed": kinds, "boot": BOOT})
        if path == "/status":
            err = ""
            try:
                # One try, no waits: the app gives /status 15 s, and "busy" is an answer too.
                tiiny("/v1/models", timeout=8, retries=False)
            except Exception as e:  # why, for the app's Test (no keys in it: only the address and the answer)
                err = str(e)[:300]
                if err != STATUS_SEEN.get(CTX.app):
                    log(f"Status check: the Tiiny can't be reached: {err}")
            STATUS_SEEN[CTX.app] = err
            return self.reply(200, {"version": VERSION, "features": FEATURES, "automations": len(config().get("automations", [])),
                                    "tiiny_ok": not err, "tiiny_error": err, "app": CTX.app, "encrypted": self.encrypted(),
                                    "memory": mem_learnt(), "loads": {m: (rows or [])[:10] for m, rows in (load(LOADS_F, {}) or {}).items()},
                                    "running": sorted(r.split(":", 1)[1] for r in list(RUNNING) if r.startswith(CTX.app + ":")),
                                    "jobs": sum(1 for j in jobs_all() if j.get("app", "normal") == CTX.app and j.get("status") in ("queued", "running"))})
        if path == "/backups":
            return self.reply(200, {"backups": backups()})
        if path == "/backup":
            name = (urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query).get("name") or [""])[0]
            f = os.path.join(backup_dir(), name + ".trb")
            if not BACKUP_NAME.fullmatch(name) or not os.path.exists(f):
                return self.reply(404, {"error": "no such backup"})
            self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(os.path.getsize(f)))
            self.end_headers()
            with open(f, "rb") as fh:
                while True:
                    chunk = fh.read(1 << 20)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
            return
        if path == "/runs":
            with LOCK:
                runs = load(RUNS_F, [])
            # Each app sees its own results (results from before 1.5 are the normal app's).
            # "running" (2.9.29): the automations working right now, so the app can show them and offer ■ Stop.
            return self.reply(200, {"runs": [r for r in runs if r.get("app", "normal") == CTX.app], "running": running_runs(CTX.app)})
        if path == "/telemetry":
            q = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
            try:
                hours = int((q.get("hours") or ["24"])[0])
            except ValueError:
                hours = 24
            telemetry_rows()
            return self.reply(200, public_telemetry(hours))
        if path == "/temps":
            # ?busy=1: the app sees the NPU working; the agent reads every 15 s for the next 90 s (2.9.16).
            # &mine=1 (2.9.20): the work is the app's own, so "NPU above / below" alerts leave it alone for those 90 s.
            query = urllib.parse.urlsplit(self.path).query
            if "busy=1" in query:
                TEMP_BUSY["until"] = time.time() + 90
            if "mine=1" in query:
                ALERT["mine_until"] = time.time() + 90
            return self.reply(200, public_temps())
        if path == "/check":
            # The newest night check (2.9.5); ?now=1 runs one now (the app's Tests page).
            q = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
            if (q.get("now") or [""])[0] == "1":
                # &nightly=1 (2.9.6): the app's nightly System test; its own night check after it is skipped.
                return self.reply(200, check_now(CTX.app, nightly=(q.get("nightly") or [""])[0] == "1"))
            with LOCK:
                return self.reply(200, load(CHECK_F, {}).get(CTX.app) or {})
        if path == "/log":
            # The agent's log since a time (epoch seconds), for the app's log: what happened at night.
            try:
                since = float(urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query).get("since", ["0"])[0])
            except ValueError:
                since = 0.0
            # Compared as sent (to the millisecond): else the app's "since" fell just below the line and it came again.
            with LOG_LOCK:
                buf = list(LOG_BUF)
            lines = [[round(t, 3), m] for t, m in buf if round(t, 3) > since][-1000:]
            return self.reply(200, {"lines": lines, "now": time.time(), "version": VERSION})
        if path == "/jobs":
            return self.reply(200, {"jobs": [public_job(j) for j in jobs_all() if j.get("app", "normal") == CTX.app]})
        m = re.fullmatch(r"/jobs/([A-Za-z0-9_-]{1,40})/(result|files/([A-Za-z0-9_.-]{1,80}))", path)
        if m:
            j = next((x for x in jobs_all() if x.get("id") == m.group(1) and x.get("app", "normal") == CTX.app), None)
            if not j:
                return self.reply(404, {"error": "no such job"})
            if m.group(2) == "result":
                # A job still running (or cut off by the night) has no result yet: what it has so far (2.9.12).
                if j.get("status") in ("queued", "running"):
                    return self.reply(200, dict(partial_of(j["id"]), partial=True))
                return self.reply(200, load(os.path.join(JOBS_DIR, j["id"], "result.json"), {}))
            name = m.group(3)
            f = os.path.join(JOBS_DIR, j["id"], name)
            if name not in (j.get("files") or []) or not os.path.exists(f):
                return self.reply(404, {"error": "no such file"})
            self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(os.path.getsize(f)))
            self.end_headers()
            with open(f, "rb") as fh:
                while True:
                    chunk = fh.read(1 << 20)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
            return
        self.reply(404, {"error": "not found"})

    def do_PUT(self):
        path = self.route()
        if not self.authorized():
            return
        if path == "/backup":
            return self.put_backup()
        if path != "/config":
            return self.reply(404, {"error": "not found"})
        try:
            cfg = self.body()
            if not isinstance(cfg, dict) or not isinstance(cfg.get("automations", []), list):
                raise ValueError("automations must be a list")
        except Exception as e:
            return self.reply(400, {"error": str(e)})
        app = app_of(cfg.get("app")) if "app" in cfg else CTX.app
        with LOCK:
            raw = load(CONFIG_F, {})
            apps = raw["apps"] if isinstance(raw.get("apps"), dict) else ({"normal": raw} if raw else {})
            before = apps.get(app) if isinstance(apps.get(app), dict) else {}
            had = len(before.get("automations") or []) if isinstance(before.get("automations"), list) else 0
            # An empty list over existing automations (2.9.5; 2.9.6 also over a single one) is taken only when the app says it means it: a fresh
            # install or a damaged settings file on the phone mustn't wipe the NAS's automations by accident. Apps
            # before 5.8.21 don't say (no allow_empty): theirs is taken as before.
            if had >= 1 and "allow_empty" in cfg and not cfg.get("automations") and not cfg.get("allow_empty"):
                log(f"Config from the {app} app had no automations, but the NAS has {had}: kept them (the app asks first).")
                return self.reply(409, {"error": "empty", "had": had})
            apps[app] = cfg  # only this app's setup is replaced; the other app's stays as it is
            save(CONFIG_F, {"apps": apps})
            # The app says which of the Tiiny's addresses it reaches: that one first again. Only when the addresses
            # it sends have changed (2.9.12): every upload reset it, and where phone and NAS reach the Tiiny at
            # different addresses each upload cost a failed call, a 4 s probe and a log line.
            def pair(c):
                t = c.get("tiiny") if isinstance(c.get("tiiny"), dict) else {}
                return str(t.get("url") or "").strip(), str(t.get("url_alt") or "").strip()
            if pair(cfg) != pair(before):
                ALT_ACTIVE.discard(app)
        log(f"Config received from the {app} app: {many(len(cfg.get('automations', [])), 'automation')}, "
            f"time zone {cfg.get('time_zone') or 'not sent'}")
        self.reply(200, {"ok": True})

    def put_backup(self):
        """A backup from the app: already encrypted on the phone with the user's backup password, which the NAS never
        sees. Streamed to disk; the newest five are kept."""
        name = (urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query).get("name") or [""])[0]
        try:
            n = int(self.headers.get("Content-Length", "-1"))
        except ValueError:
            n = -1
        if not BACKUP_NAME.fullmatch(name) or n < 0 or n > BACKUP_MAX:
            if 0 < n <= 1_000_000:
                self.rfile.read(n)  # read what was sent, so the answer arrives instead of a cut connection
            return self.reply(400, {"error": "bad backup name or size"})
        d = backup_dir()
        # Room for it and 1 GB to spare (2.9.4): a full disk stops the agent's jobs and settings from being saved.
        try:
            free = shutil.disk_usage(d).free
        except OSError:
            free = None
        if free is not None and n + (1 << 30) > free:
            if 0 < n <= 1_000_000:
                self.rfile.read(n)
            return self.reply(507, {"error": f"not enough room on the NAS for this backup ({free / 1073741824:.1f} GB free, "
                                             f"{n / 1073741824:.1f} GB needed plus 1 GB to spare)"})
        part = os.path.join(d, name + ".part")
        try:
            with open(part, "wb") as fh:
                left = n
                while left > 0:
                    chunk = self.rfile.read(min(left, 1 << 20))
                    if not chunk:
                        raise IOError("the upload stopped early")
                    fh.write(chunk)
                    left -= len(chunk)
            os.replace(part, os.path.join(d, name + ".trb"))
        except Exception as e:
            try:
                os.remove(part)
            except OSError:
                pass
            return self.reply(500, {"error": str(e)})
        for old in backups()[BACKUP_KEEP:]:
            try:
                os.remove(os.path.join(d, old["name"] + ".trb"))
            except OSError:
                pass
        log(f"Backup received from the {CTX.app} app: {name} ({n / 1048576:.1f} MB, encrypted on the phone).")
        self.reply(200, {"ok": True})

    def do_DELETE(self):
        path = self.route()
        if not self.authorized():
            return
        m = re.fullmatch(r"/jobs/([A-Za-z0-9_-]{1,40})", path)
        if m:
            return self.reply_done(delete_job(m.group(1)), "no such job")
        if path == "/hold":
            HOLD.pop(getattr(CTX, "app", "normal"), None)
            JOB_WAKE.set()
            return self.reply(200, {"ok": True})
        if path == "/runs":
            # Results the app deleted: gone here too (only this app's).
            ids = set((urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query).get("id") or [""])[0].split(","))
            with LOCK:
                runs = load(RUNS_F, [])
                keep = [r for r in runs if not (r.get("app", "normal") == CTX.app and r.get("id") in ids)]
                save(RUNS_F, keep)
            return self.reply(200, {"deleted": len(runs) - len(keep)})
        name = (urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query).get("name") or [""])[0]
        f = os.path.join(backup_dir(), name + ".trb")
        if path != "/backup" or not BACKUP_NAME.fullmatch(name) or not os.path.exists(f):
            return self.reply(404, {"error": "no such backup"})
        os.remove(f)
        self.reply(200, {"ok": True})

    def do_POST(self):
        path = self.route()
        if not self.authorized():
            return
        if path == "/rotate":
            # "New key for the agent": a new token and a new certificate. The answer goes over the current encrypted
            # link (so only the app that asked learns them); then the agent starts again with them.
            return rotate(self)
        if path == "/notify-test":
            try:
                notify("Tiiny Remote", "Test push from the NAS agent: results will arrive like this.", strict=True)
                return self.reply(200, {"ok": True})
            except Exception as e:
                return self.reply(200, {"ok": False, "error": str(e)})
        if path == "/hold":
            # The phone uses the Tiiny for a while: no job or load ahead starts until it ends or the time runs out.
            try:
                b = self.body(limit=10_000)
                secs = max(0, min(HOLD_MAX_S, int(b.get("seconds", 120))))
            except (ValueError, TypeError, AttributeError):
                return self.reply(400, {"error": "bad hold"})
            HOLD[getattr(CTX, "app", "normal")] = time.time() + secs
            HOLD_SEEN["at"] = time.time()
            return self.reply(200, {"ok": True})
        if path == "/jobs":
            try:
                j = new_job(self.body(limit=40_000_000))
            except ValueError as e:
                return self.reply(400, {"error": str(e)})
            return self.reply(202, public_job(j))
        m = re.fullmatch(r"/jobs/([A-Za-z0-9_-]{1,40})/retry", path)
        if m:
            return self.reply_done(retry_job(m.group(1)), "no such job, or it hasn't failed or been stopped")
        m = re.fullmatch(r"/jobs/([A-Za-z0-9_-]{1,40})/now", path)
        if m:
            return self.reply_done(run_now(m.group(1)), "no such job, or it isn't waiting")
        m = re.fullmatch(r"/jobs/([A-Za-z0-9_-]{1,40})/stop", path)
        if m:
            try:
                b = self.body()
                now, answer = bool(b.get("now")), bool(b.get("answer"))
            except Exception:
                now, answer = False, False
            done = stop_job(m.group(1), now, answer)
            if done == "not-chat":
                return self.reply(409, {"error": "Answer now works for a chat job writing one answer"})
            return self.reply_done(done, "no such job")
        m = re.fullmatch(r"/run/([\w-]{1,64})/stop", path)
        if m:
            # ■ Stop for a run on the NAS (2.9.29): nothing of it is kept, models it unloaded come back.
            return self.reply_done(stop_run(CTX.app, m.group(1)), "this automation isn't running")
        m = re.fullmatch(r"/run/([\w-]{1,64})", path)
        if not m:
            return self.reply(404, {"error": "not found"})
        a = next((x for x in config().get("automations", []) if x.get("id") == m.group(1)), None)
        if a is None:
            return self.reply(404, {"error": "no such automation on the NAS: save it in the app first"})
        if f"{CTX.app}:{a.get('id', '')}" in RUNNING:
            return self.reply(409, {"error": "this automation is running already"})
        threading.Thread(target=run, args=(a, CTX.app), daemon=True).start()
        self.reply(202, {"started": True})


def _safely(fn):
    """A safety net for every request (2.9.12): an error nobody expected is answered with a 500 and its reason, and
    logged; before, the connection just dropped and the app saw a timeout."""
    def run(self):
        try:
            return fn(self)
        except (BrokenPipeError, ConnectionResetError, TimeoutError):
            pass  # the app went away mid-answer
        except Exception as e:  # noqa: BLE001
            where = f"{self.command} {urllib.parse.urlsplit(self.path).path}"
            log(f"{where}: {e.__class__.__name__}: {str(e)[:300]}")
            log(traceback.format_exc(limit=4))
            try:
                self.reply(500, {"error": f"The NAS agent ran into an error ({e.__class__.__name__}: {str(e)[:200]}). Its log has the details."})
            except Exception:  # noqa: BLE001 - an answer already begun can't be replaced
                pass
    return run


for _m in ("do_GET", "do_PUT", "do_DELETE", "do_POST"):
    setattr(Handler, _m, _safely(getattr(Handler, _m)))


ROTATE = {"at": 0.0}
ROTATE_LOCK = threading.Lock()


def rotate(h):
    """New key: made whole in NEXT_DIR, sent to the app over the current encrypted link, then the agent starts again
    and puts it in place (finish_rotate). One at a time, at most one every 5 minutes."""
    if not h.encrypted():
        return h.reply(426, {"error": "Only over the encrypted link."})
    if not ROTATE_LOCK.acquire(blocking=False):
        return h.reply(409, {"error": "A new key is being made already."})
    # The last new key: kept across the restart it causes (the token file's time), so the limit holds.
    try:
        last = max(ROTATE["at"], os.path.getmtime(TOKEN_F))
    except OSError:
        last = ROTATE["at"]
    last = min(last, time.time())  # a clock set back doesn't block it
    wait = 300 - (time.time() - last)
    if wait > 0:
        ROTATE_LOCK.release()
        return h.reply(429, {"error": "A new key was made a moment ago: try again in 5 minutes."}, retry_after=wait)
    # Held until the agent starts again: no job or automation starts meanwhile (stopping it half-way would upset a
    # model loading on the Tiiny).
    if RUNNING or not RUN_LOCK.acquire(blocking=False):
        ROTATE_LOCK.release()
        return h.reply(409, {"error": "A job or automation is running on the agent: try again when it's done."})
    try:
        shutil.rmtree(NEXT_DIR, ignore_errors=True)
        os.makedirs(NEXT_DIR, exist_ok=True)
        c, k = os.path.join(NEXT_DIR, "cert.pem"), os.path.join(NEXT_DIR, "key.pem")
        subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes",
                        "-days", "7300", "-subj", "/CN=Tiiny Remote NAS agent", "-keyout", k, "-out", c],
                       check=True, capture_output=True, timeout=60)
        os.chmod(k, 0o600)
        with open(c, encoding="ascii") as f:
            fp = hashlib.sha256(ssl.PEM_cert_to_DER_cert(f.read())).hexdigest()
        new = secrets.token_hex(24)
        fd = os.open(os.path.join(NEXT_DIR, "token.part"), os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w", encoding="ascii") as f:
            f.write(new)
        os.replace(os.path.join(NEXT_DIR, "token.part"), os.path.join(NEXT_DIR, "token"))  # last: the set is whole
    except Exception as e:
        shutil.rmtree(NEXT_DIR, ignore_errors=True)
        RUN_LOCK.release()
        ROTATE_LOCK.release()
        return h.reply(500, {"error": f"Couldn't make the new key: {e}"})
    try:
        h.reply(200, {"token": new, "fingerprint": fp})
    except Exception:
        # The app didn't get it: the new key is dropped (never put in place on a later start) and the old one stays.
        shutil.rmtree(NEXT_DIR, ignore_errors=True)
        RUN_LOCK.release()
        ROTATE_LOCK.release()
        log("New key not sent: the app's connection closed first. The old key stays.")
        raise
    ROTATE["at"] = time.time()
    log(f"New key asked by the {CTX.app} app: a new token and certificate ({fp[:16]}…); starting again with them.")

    def restart():
        time.sleep(1.5)  # the answer reaches the app first
        # Started anew the same way (python -I agent.py); starting, it puts the new key in place.
        stop_mark()  # a restart asked for, not a fault: no "restarted unexpectedly" push
        try:
            os.execv(sys.executable, getattr(sys, "orig_argv", [sys.executable] + sys.argv))
        except Exception as e:
            # Not started anew: the process ends, Docker starts it again, and the new key goes in place then.
            log(f"Couldn't start again with the new key ({e}): stopping, so Docker starts the agent again.")
            start_mark()  # a stop that isn't clean after all
            os._exit(1)
    threading.Thread(target=restart, daemon=True).start()
    return None
