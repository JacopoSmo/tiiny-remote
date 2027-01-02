"""Tiiny Remote NAS agent, part: Jobs: the queue, the night shift, holds, and talking to the Tiiny without retries.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- jobs: tests and the night shift (2.0) ----------
#
# The app sends jobs: a speed or quality test, or something to make (image, video, music, speech, a chat answer).
# "now" jobs start at once; "night" jobs wait for the night shift's hours (the app's Settings → Background efficiency
# tools). One job at a time, and never beside an automation (they share RUN_LOCK). Tests send back the raw
# measurements; the app turns them into results exactly as it does for tests on the phone. Made files wait here
# until the app has fetched them.

JOBS_F = os.path.join(DATA, "jobs.json")
JOBS_DIR = os.path.join(DATA, "jobs")
NIGHT_F = os.path.join(DATA, "night.json")
JOB_ID = re.compile(r"[A-Za-z0-9_-]{1,40}")
# Every kind a runner exists for (RUNNERS). "memory" was missing in 2.9.31: the agent refused the memory test as an
# "unknown kind of job" (22 Dec 2026); a test now holds the two lists together.
JOB_KINDS = ("temperature", "decision", "speed", "quality", "image", "video", "music", "speech", "chat", "memory", "reuse", "translate")
JOB_WAKE = threading.Event()
JOB_STOP = {}            # job id → "step" (after the current step) or "now"
JOB_CONNS = set()        # the running job's open connections to the Tiiny (Stop now closes them)
JOB_KEEP_S = 14 * 86400  # finished jobs the app never fetched are cleared after two weeks


class Stopped(Exception):
    pass


class NightOver(Exception):
    """The night window closed while a night job ran: it stops between steps and waits for the next night."""


NIGHT_JOBS = {}  # running night jobs: id -> app (their window is checked between steps)


def jobs_all():
    with LOCK:
        return load(JOBS_F, [])


# A running job's progress line lives here, not in jobs.json (agent 2.7.0): rewriting the whole file (with every
# queued job) on each line, every few seconds while a model writes, wore the NAS's disk and held the lock.
PROGRESS = {}


def job_update(jid, **kw):
    if set(kw) == {"progress"}:
        PROGRESS[jid] = kw["progress"]
        return
    PROGRESS.pop(jid, None) if "status" in kw else None
    app = None
    with LOCK:
        lst = load(JOBS_F, [])
        for j in lst:
            if j.get("id") == jid:
                j.update(kw)
                app = j.get("app", "normal")
        save(JOBS_F, lst)
    if "status" in kw:
        bump("jobs", app)


def job_dir(jid):
    d = os.path.join(JOBS_DIR, jid)
    os.makedirs(d, exist_ok=True)
    return d


# What a running test has so far (2.9.12): each finished model, pair or task is kept as it comes, on disk too. A stop
# or a failure hands back what is there instead of nothing; a job cut off by the night's end, or queued again, goes on
# from it.
PARTIAL = {}  # job id -> its result so far


def partial_keep(jid, data):
    """Keeps [data] as the job's result so far. A full disk costs only the copy on disk."""
    PARTIAL[jid] = data
    try:
        save(os.path.join(job_dir(jid), "partial.json"), data)
    except OSError:
        pass


def partial_of(jid):
    """The job's result so far (from an earlier start too), or {}."""
    got = PARTIAL.get(jid)
    if got is None:
        got = load(os.path.join(JOBS_DIR, jid, "partial.json"), {})
    return got if isinstance(got, dict) else {}


def partial_drop(jid):
    PARTIAL.pop(jid, None)
    try:
        os.remove(os.path.join(JOBS_DIR, jid, "partial.json"))
    except OSError:
        pass


def kept_words(kind, partial):
    """What a stopped or failed test keeps, in words ("" when nothing): for its summary and the log."""
    if kind == "speed":
        n, what = len(partial.get("raws") or []), "pair"
    elif kind in ("decision", "temperature"):
        n, what = len(partial.get("results") or []), "model"
    elif kind == "translate":
        n, what = len(partial.get("results") or []), "graded direction"
    elif kind == "quality":
        raw = partial.get("raw") or {}
        a = sum(1 for x in raw.get("answers") or [] if x.get("text"))
        g = sum(1 for v in (raw.get("verdicts") or {}).values() if v)
        return f"{a} answer{'s' if a != 1 else ''} and {g} grade{'s' if g != 1 else ''} are kept" if a or g else ""
    else:
        return ""
    return f"{n} finished {what}{'s' if n != 1 else ''} kept" if n else ""


def in_window(hour, minute, frm, to):
    """Whether hh:mm lies in the night window [frm, to) o'clock; it can run over midnight (22 → 6). frm == to: never."""
    t = hour + minute / 60
    if frm == to:
        return False
    return frm <= t < to if frm < to else (t >= frm or t < to)


# A night job starts only with this much of the night left: one queued (or left) near its end waits for the next night
# rather than running into the morning, when the phone wants the Tiiny.
NIGHT_START_LEFT_MIN = 45


def night_left_min(hour, minute, to):
    """Minutes from hh:mm to the window's end at [to] o'clock (over midnight too)."""
    return (to * 60 - (hour * 60 + minute)) % (24 * 60)


def night_open(cfg, starting=False):
    n = cfg.get("night") or {}
    if not n.get("on"):
        return False
    now = dt.datetime.now(zone())
    to = int(n.get("to", 6))
    if not in_window(now.hour, now.minute, int(n.get("from", 1)), to):
        return False
    return not starting or night_left_min(now.hour, now.minute, to) >= NIGHT_START_LEFT_MIN


# The phone is using the Tiiny (a chat answer, something made in Create, a test on the phone): it says so every half
# minute (POST /hold), and no job starts meanwhile, so a job never takes the NPU room out from under it.
STATUS_SEEN = {}  # each app's last /status error: logged only when it changes
HOLD = {}  # each app's hold: until when (epoch seconds); one app's release doesn't lift the other's
HOLD_MAX_S = 600
HOLD_SEEN = {"at": 0.0}  # when the phone last said it was using the Tiiny
BUSY_UTIL = 30  # NPU busy at least this much (%), twice 3 s apart: someone else uses the Tiiny (Tiiny Studio, say)
BUSY_SEEN = {"at": 0.0}


def held():
    return time.time() < max(HOLD.values(), default=0.0)


def tiiny_busy():
    """The NPU is working for someone else right now (two readings, 3 s apart, both busy)."""
    def util():
        st = tiiny("/api/v1/npu/status", timeout=10)
        return max([float(d.get("util_percent") or 0) for d in st.get("devices") or []] or [0])
    try:
        if util() < BUSY_UTIL:
            return False
        time.sleep(3)
        return util() >= BUSY_UTIL
    except Exception:
        return False


def next_job():
    """The next job to run: "now" jobs first (oldest first), then night jobs of an app whose night shift is open.
    None while the phone holds the Tiiny, or while the NPU works for someone else."""
    lst = [j for j in jobs_all() if j.get("status") == "queued"]
    if not lst:
        return None
    if held():
        return None
    # Which job could run first, and only then whether the NPU is busy (2.9.4): a night job queued in the morning
    # had the Tiiny asked twice a minute, all day, though nothing could run before the night.
    pick = None
    for j in sorted(lst, key=lambda j: j.get("created", 0)):
        if j.get("when") == "now":
            pick = j
            break
    if pick is None:
        open_apps = {}
        for j in sorted(lst, key=lambda j: j.get("created", 0)):
            app = j.get("app", "normal")
            if app not in open_apps:
                CTX.app = app
                open_apps[app] = night_open(config(), starting=True)
            if open_apps[app]:
                pick = j
                break
    if pick is None:
        return None
    # The busy check reads the Tiiny of the job's own app.
    CTX.app = pick.get("app", "normal")
    if tiiny_busy():
        if time.time() - BUSY_SEEN["at"] > 600:
            log("A job waits: the Tiiny's NPU is busy with something else")
        BUSY_SEEN["at"] = time.time()
        return None
    return pick


def check_stop(jid, step_ok=True):
    """Raises Stopped when the job was asked to stop: at once for "now", between steps for "step"."""
    if jid is None:
        auto_check()  # an automation making room or loading (2.9.29): its ■ Stop ends the wait
    s = JOB_STOP.get(jid)
    if s in ("now", "delete") or (s == "step" and step_ok):
        raise Stopped()
    # A night job past the window's end: morning automations get the Tiiny (2.7.2); it goes on the next night.
    if step_ok and jid in NIGHT_JOBS:
        try:
            closed = not night_open(configs().get(NIGHT_JOBS[jid]) or {})
        except Exception:
            closed = False
        if closed:
            raise NightOver()


# --- talking to the Tiiny without the automations' retries (tests must time each request) ---

def tiiny_target():
    t = config().get("tiiny", {})
    url = t.get("url", "").strip().rstrip("/")
    if not url:
        raise RuntimeError("The app hasn't sent the Tiiny's address yet.")
    if url.endswith("/v1"):
        url = url[:-3].rstrip("/")
    if not url.startswith(("http://", "https://")):
        url = "http://" + url
    # The API key goes with every call: over plain http only to a private address (2.9.6), as tiiny() does.
    if url.startswith("http://"):
        need_plain_ok(url, "The Tiiny's address")
    u = urllib.parse.urlsplit(url)
    return u, {"Authorization": "Bearer " + t.get("api_key", ""), "Content-Type": "application/json"}


class Lost(RuntimeError):
    """The connection to the Tiiny broke (the Tiiny restarting, the network, or Stop now)."""


AT_WORK = {}  # an open request to a model (its connection) -> the model's id (2.9.31): what mem_learn reads memory against


def at_work_note(conn, method, path, body):
    """Notes that [conn] has a model at work (a POST to /v1/… that names one). Closed connections leave the list
    here and in mem_learn, so it never grows: a stream is closed by its reader, not by call()."""
    model = body.get("model") if isinstance(body, dict) and method == "POST" and path.startswith("/v1/") else None
    with LOCK:
        for c in [c for c in AT_WORK if c.sock is None]:
            AT_WORK.pop(c, None)
        if isinstance(model, str) and model:
            AT_WORK[conn] = model


def call(method, path, body=None, timeout=600, stream=False, _other=False, pool=None):
    """One request, no retries. Returns (status, bytes); with stream=True (status, response) to read line by line
    (the caller closes it). Lost on a broken connection.

    Connecting has its own short limit (2.9.17, as tiiny() has): an image request allowed an hour for its answer also
    waited an hour at an address nothing answers at. An address that doesn't take the connection is tried once at the
    Tiiny's other address, if the app gave one; nothing has been sent by then, so nothing is made twice.

    [pool] (2.9.29): the set the connection is kept in for Stop; a job's Stop now closes JOB_CONNS, an automation's
    Stop its own."""
    if pool is None:
        pool = JOB_CONNS
    u, headers = tiiny_target()
    cls = httpclient.HTTPSConnection if u.scheme == "https" else httpclient.HTTPConnection
    conn = cls(u.hostname, u.port or (443 if u.scheme == "https" else 80), timeout=min(timeout, CONNECT_S))
    with LOCK:
        pool.add(conn)
    try:
        try:
            conn.connect()
        except OSError as e:
            with LOCK:
                pool.discard(conn)
            conn.close()
            if not _other and not_reached(u) and other_address((config().get("tiiny") or {}).get("url", "")):
                return call(method, path, body, timeout, stream, _other=True, pool=pool)
            raise Lost(f"Lost the connection to the Tiiny ({e}).")
        if conn.sock is not None:
            conn.sock.settimeout(timeout)  # the answer keeps the long limit
        data = json.dumps(named(path, body)).encode() if body is not None else None
        at_work_note(conn, method, path, body)
        conn.request(method, (u.path.rstrip("/") or "") + path, body=data, headers={"User-Agent": UA, **headers})
        r = conn.getresponse()
        if stream:
            r.tr_conn = conn  # closed by the reader (first_word)
            return r.status, r
        return r.status, r.read(200_000_000)
    except (OSError, httpclient.HTTPException) as e:
        # Any break of the connection (a garbled answer too), so it's always closed and said the same way.
        with LOCK:
            pool.discard(conn)
        conn.close()
        raise Lost(f"Lost the connection to the Tiiny ({e}).")
    finally:
        if not stream:
            with LOCK:
                pool.discard(conn)
            conn.close()


def not_reached(u):
    """Is the address really not taking connections? Asked once more before the Tiiny's other address is tried: a
    connection that Stop now closed from outside failed as well, and must not make the two addresses change places."""
    try:
        socket.create_connection((u.hostname, u.port or (443 if u.scheme == "https" else 80)), timeout=4).close()
        return False
    except (OSError, ValueError, TypeError):
        return True


def call_json(method, path, body=None, timeout=600):
    code, raw = call(method, path, body, timeout)
    try:
        o = json.loads(raw.decode("utf-8", "replace") or "{}")
        if path.startswith("/v1/chat/completions"):
            count_tokens(o)
        return code, o
    except ValueError:
        return code, {"error": raw.decode("utf-8", "replace")[:300]}


NAME_REFUSED = set()  # routes on which the Tiiny refused the agent's name (app_id): sent without it from then on


def call_named(method, path, body=None, timeout=600):
    """call_json with the agent's name (app_id) in the body, so the Tiiny lists the work as the NAS agent's (2.9.17:
    image and video requests carried none, and the app's ⏳ window read "a program that doesn't give its name").
    Chat requests have carried it since 2.4. Whether the Tiiny takes the field on these routes isn't written down
    anywhere: a 400 or 422 to the named request is asked once more without the name, and if that goes through, the
    route goes unnamed from then on. Such a refusal comes before any work, so nothing is made twice."""
    route = path.split("?")[0]
    if not isinstance(body, dict) or "app_id" in body or route in NAME_REFUSED:
        return call_json(method, path, body, timeout)
    code, o = call_json(method, path, dict(body, app_id=APP_ID), timeout)
    if code not in (400, 422):
        return code, o
    code2, o2 = call_json(method, path, body, timeout)
    if code2 < 300:
        NAME_REFUSED.add(route)
        log(f"The Tiiny refused the agent's name on {route} ({error_text(o)[:120]}): sent without it from now on")
    return code2, o2


def error_text(o):
    e = o.get("error") if isinstance(o, dict) else None
    if isinstance(e, dict):
        return str(e.get("message") or e)[:300]
    return str(e or o)[:300]


THINKING = {}


def thinking_mode(model):
    """How a model thinks, as the app decides it: "switch" (can be turned off), "always" (gpt-oss), "none"."""
    if model in THINKING:
        return THINKING[model]
    t = None
    try:
        for item in tiiny("/v1/models", timeout=15).get("data", []):
            if item.get("id") == model:
                t = item.get("thinking")
    except Exception:
        pass
    # As the app (Tools.thinkingMode): only gpt-oss truly can't stop; a model reported as thinking but not switchable
    # (Ornith-1.5) switches off with enable_thinking all the same.
    if "gpt-oss" in model:
        mode = "always"
    elif not isinstance(t, dict):
        mode = "switch"
    elif not t.get("supported"):
        mode = "none"
    else:
        mode = "switch"
    if isinstance(t, dict):
        THINKING[model] = mode
    return mode


def qwen_sampling(body, model, thinking=True):
    """Qwen's own sampling for its models (model card), as the app does since 5.6.5: thinking temperature 0.6 and
    top_p 0.95, without 0.7 and 0.8. Qwen warns that greedy decoding makes thinking repeat endlessly (agent 2.6.7). Other
    models and a temperature already set (grading at 0) are left as they are."""
    if "temperature" in body:
        return body
    if "qwen" in model.lower():
        # top_k left out: the Tiiny is known to pass temperature and top_p through (device notes); top_k isn't.
        body.update({"temperature": 0.6 if thinking else 0.7, "top_p": 0.95 if thinking else 0.8})
    # The model's own values from the app (Models → ⓘ → Sampling, agent 2.9.8): the thinking temperature for a round
    # with thinking, the answer one for a round without. Everything the NAS runs is a long task, so "long tasks only"
    # applies here too.
    own = (config().get("sampling") or {}).get(model)
    if isinstance(own, dict):
        try:
            body["temperature"] = min(2.0, max(0.05, float(own["think" if thinking else "answer"])))
        except (KeyError, TypeError, ValueError):
            pass
    return body


def thinking_off(body, model):
    """As the app's Tools.thinking(on = false): gpt-oss by its effort, every other model by enable_thinking, "none"
    too (a model that reports it can't think may reason anyway, like Qwen-Image's prompt enhancers)."""
    if thinking_mode(model) == "always":
        body["reasoning_effort"] = "low"
    else:
        body["chat_template_kwargs"] = {"enable_thinking": False}


def ready_ids():
    """The models that are loaded and ready: a loading model is in the running list already, but answers "not loaded"
    until its instance says status running and progress 100 (Tiiny Studio's device notes)."""
    r = tiiny("/api/v1/models/running", timeout=30)
    out = set()
    for m in (r.get("instances") or {}).get("running") or []:
        if not isinstance(m, dict) or not m.get("model_id"):
            continue
        status, progress = str(m.get("status") or "running").lower(), m.get("progress")
        if status == "running" and (not isinstance(progress, (int, float)) or progress >= 100):
            out.add(m["model_id"])
    return out


def listed_ids():
    """Every model the Tiiny lists as loaded, loading or about to load: its "running" and "pending" lists, by name and
    by instance. A model that has just been started sits in "pending" first, not among the running instances."""
    r = tiiny("/api/v1/models/running", timeout=30)
    ids = set()
    inst = r.get("instances") if isinstance(r.get("instances"), dict) else {}
    for part in (r.get("running"), r.get("pending"), inst.get("running"), inst.get("pending")):
        for m in part if isinstance(part, list) else []:
            if isinstance(m, str) and m:
                ids.add(m)
            elif isinstance(m, dict) and (m.get("model_id") or m.get("fullname")):
                ids.add(m.get("model_id") or m.get("fullname"))
    return ids


class LoadHung(RuntimeError):
    """A started load that didn't get ready in time, or that the Tiiny dropped (not a network blip). [dropped]: the
    Tiiny took it off its list, which is how a failed start shows here."""
    dropped = False


def wait_loaded(jid, model, limit=12 * 60):
    """Waits for a started load. One the Tiiny has dropped from its lists (gone for a full minute, and not in the first
    90 s) fails with what is known, instead of being waited for all 12 minutes. 2.9.13: 2.9.12 looked only at the
    running instances and gave up after 15 s, but a model just started sits in the "pending" list first, so the first
    model of a test was taken for dropped while it was loading (13 Dec: Qwen3.8-27B-heretic-ara-Turbo, DaisyRose). A
    question the Tiiny doesn't answer is asked again in 5 s: a blip isn't a failed load."""
    started, gone = time.time(), 0
    while time.time() - started < limit:
        check_stop(jid, step_ok=False)
        try:
            if model in ready_ids():
                return
            gone = 0 if model in listed_ids() else gone + 1
        except (Stopped, NightOver):
            raise
        except Exception:
            gone = 0
        if gone >= 12 and time.time() - started > 90:
            mem = npu_memory_words()
            e = LoadHung(f"{model.split('/')[-1]} didn't load: the Tiiny dropped it from its list" + (f" ({mem})." if mem else "."))
            e.dropped = True
            raise e
        time.sleep(load_poll(time.time() - started))
    words = "; ".join(w for w in (instance_words(model), npu_memory_words()) if w)
    raise LoadHung(f"{model.split('/')[-1]} didn't finish loading" + (f" ({words})." if words else "."))


AUTO_WAITING = {}  # automation id -> its name, while it waits for the Tiiny (RUN_LOCK)
JOB_BEFORE = {}    # job id -> the models loaded before it began (what a pause for an automation puts back)
GIVE_WAY_S = 30 * 60


def give_way(jid, say):
    """Between a test's models (2.9.9): an automation that waits for the Tiiny runs now, with the models that were
    loaded before the test; then the test goes on (its next model is loaded onto a clean slate anyway). Before, the
    automation waited 15 minutes behind a long test and then gave up."""
    with LOCK:
        waiting = list(AUTO_WAITING.values())
    if not waiting or CURRENT_JOB["id"] != jid or not RUN_LOCK.locked():
        return
    names = ", ".join(f'"{n}"' for n in waiting[:2]) + (" and more" if len(waiting) > 2 else "")
    say(f"paused for the automation {names}")
    log(f"Job {jid}: paused between two models for the automation {names}")
    before = JOB_BEFORE.get(jid)
    if before:
        load_back(before, say, jid)
        for m in before:
            try:
                wait_loaded(jid, m, limit=10)  # load_back has waited for each already
            except (Stopped, NightOver):
                raise
            except Exception as e:  # noqa: BLE001 - the automation says what it lacks
                log(f"Job {jid}: {m.split('/')[-1]} didn't come back for the automation ({e})")
    RUN_LOCK.release()
    try:
        until = time.time() + GIVE_WAY_S
        time.sleep(2)  # the automation takes the Tiiny
        while time.time() < until:
            with LOCK:
                if not AUTO_WAITING and not RUNNING:
                    break
                asked = JOB_STOP.get(jid)
            if asked in ("now", "delete", "step"):
                break  # stopped meanwhile (2.9.12): not waited out; check_stop below ends the job
            time.sleep(3)
    finally:
        RUN_LOCK.acquire()
    check_stop(jid)
    say("going on after the automation")
    log(f"Job {jid}: going on")


def npu_sizes():
    """Each model's share of the NPU as the Tiiny lists it; {} when it can't be asked."""
    try:
        return {x.get("id") or x.get("model_id"): float(x.get("npu_usage") or 0)
                for x in tiiny("/api/v1/models/", timeout=30).get("data") or [] if isinstance(x, dict)}
    except Exception:
        return {}


def npu_memory_words():
    """"NPU memory 21.4 of 24.0 GB in use", or "" when the Tiiny doesn't say."""
    try:
        s = tiiny("/api/v1/npu/status", timeout=10, retries=False)
        dev = s["devices"][0] if isinstance(s.get("devices"), list) and s.get("devices") else {}
        used, total = dev.get("mem_used_mb"), dev.get("mem_total_mb")
        if isinstance(used, (int, float)) and isinstance(total, (int, float)) and total:
            return f"NPU memory {used / 1024:.1f} of {total / 1024:.1f} GB in use"
    except Exception:
        pass
    return ""


def instance_words(model):
    """What the Tiiny reports about a model that should be loading: its status, progress and error, as given."""
    try:
        r = tiiny("/api/v1/models/running", timeout=30)
        lists = r.get("instances") or {}
        for kind in ("running", "pending"):
            for m in lists.get(kind) or []:
                if isinstance(m, dict) and m.get("model_id") == model:
                    words = [f"status {m.get('status') or kind}"]
                    if isinstance(m.get("progress"), (int, float)):
                        words.append(f"{m['progress']:.0f}%")
                    for k in ("error", "message", "reason"):
                        if m.get(k):
                            words.append(str(m[k])[:200])
                    return "the Tiiny reports " + ", ".join(words)
        return "the Tiiny doesn't list it as loading"
    except Exception as e:
        return f"the Tiiny didn't answer ({e})"


def load_poll(waited):
    """How long to sleep before asking again whether a model has loaded: a second at first, so a small model's 2 s
    aren't kept as 5 (2.9.33: the times are kept and shown), then 5 s as before."""
    return 1 if waited < 20 else 5


PHONE_QUIET_S = 300    # the phone's work counts as done once it has asked for nothing this long (another image, say);
                       # 60 s until 2.9.42: a short look at an image brought "not enough room" back
PHONE_POLL_S = 3
TAKEN = {}             # job id -> how often its models were taken off the NPU from outside
TAKEN_MOST = 5         # after this many the test goes on without the lost answers, as before


def on_npu():
    """Every model on the NPU, those still loading or about to load too (2.9.42): running_ids holds the running
    instances only, so a test stopped while its model loaded left that model behind (24 Dec: DaisyRose and Qwen3-4B)."""
    return listed_ids()  # one reading of the Tiiny's lists for both (2.9.44)


# ---------- the Tiiny's own daily summary (2.9.43) ----------
# TiinyOS writes a daily summary by itself in hours of its own (GET /kb/memory/schedule and /kb/memory/model with
# "Host: kb.tiiny.local"; Tiiny's developer pages, Vault). A test pauses while that summary runs, as it does for the phone.
# What "runs" looks like is read from the field names alone (25 Dec 2026: no run seen yet): a run has started whose
# deadline is still ahead (until 2.9.52 also: a model listed as running; that was the test's own model). Every change of those fields is logged, so the first
# night shows whether that reading holds.
KB_HOST = {"Host": "kb.tiiny.local"}
SUMMARY_IN_S = 120      # asked at most this often inside the Tiiny's summary hours
SUMMARY_OUT_S = 1800    # and this often outside them (the Tiiny says itself whether it is inside: no clocks compared)
SUMMARY_POLL_S = 30
SUMMARY_MOST_S = 3600   # one pause lasts at most this long: a field read wrongly must not cost the night
SUMMARY = {"at": 0.0, "runs": False, "inside": None, "said": "", "ignore": False}
_STATE_WORD = re.compile(r"[a-z][a-z0-9_]{0,39}")
_TIME_WORD = re.compile(r"\d{4}-\d{2}-\d{2}([T ][0-9:.]{5,15}(Z|[+-]\d{2}:?\d{2})?)?")


def summary_runs(sched, model):
    """Do the Tiiny's two answers say its daily summary is running now? (the reading described above)"""
    w = (sched or {}).get("summary_worker")
    w = w if isinstance(w, dict) else {}
    # 2.9.52: a model listed as running is no run. On 28 Dec 2026 the Tiiny listed the test's own model (Sage, loaded
    # three minutes before) with "run started none", and the test paused for a summary nobody wrote. [model] is still
    # read for the log line.
    if not w.get("run_started_at"):
        return False
    left = w.get("seconds_until_run_deadline")
    return not isinstance(left, (int, float)) or isinstance(left, bool) or left > 0


def summary_words(sched, model):
    """The fields the pause goes by, for the log: names, times and state words only (an outcome's text is never shown)."""
    w = (sched or {}).get("summary_worker")
    w = w if isinstance(w, dict) else {}

    def shown(k, form):
        v = w.get(k)
        return v if isinstance(v, str) and form.fullmatch(v) else ("none" if v in (None, "") else "set")
    running = (model or {}).get("running_models")
    names = [m.get("model_id") if isinstance(m, dict) else m for m in (running if isinstance(running, list) else [])]
    return ("inside its hours " + ("yes" if w.get("in_nightly_window") else "no")
            + ", run started " + shown("run_started_at", _TIME_WORD) + ", run deadline " + shown("run_deadline_at", _TIME_WORD)
            + ", last attempt " + shown("last_attempt_at", _TIME_WORD) + ", next attempt " + shown("next_attempt_at", _TIME_WORD)
            + ", pending day " + shown("pending_day", _TIME_WORD) + ", reason " + shown("pending_outcome_reason", _STATE_WORD)
            + ", its running models " + (", ".join(str(n).split("/")[-1][:60] for n in names if isinstance(n, str)) or "none"))


def summary_now(max_age=None):
    """Is the Tiiny writing its daily summary now? Asked at most every [max_age] s (the last answer in between); False
    when the Tiiny doesn't say (an older TiinyOS, not reached)."""
    now = time.time()
    age = max_age if max_age is not None else (SUMMARY_OUT_S if SUMMARY["inside"] is False else SUMMARY_IN_S)
    if now - SUMMARY["at"] < age:
        return SUMMARY["runs"]
    SUMMARY["at"] = now
    try:
        sched = tiiny("/kb/memory/schedule", timeout=10, retries=False, extra=KB_HOST)
        w = sched.get("summary_worker") if isinstance(sched.get("summary_worker"), dict) else {}
        SUMMARY["inside"] = bool(w.get("in_nightly_window"))
        model = tiiny("/kb/memory/model", timeout=10, retries=False, extra=KB_HOST) if SUMMARY["inside"] or w.get("run_started_at") else {}
        SUMMARY["runs"] = summary_runs(sched, model)
        words = summary_words(sched, model)
        # Said again only when something but the two attempt times changed (2.9.45): while a summary runs the Tiiny
        # moves "next attempt" every half minute, and the line came 101 times in an hour (26 Dec 2026).
        same = re.sub(r", (last|next) attempt [^,]+", "", words)
        if same != SUMMARY["said"]:
            SUMMARY["said"] = same
            log("The Tiiny's daily summary, as the Tiiny reports it: " + words)
    except Exception:  # noqa: BLE001  (no such address on this TiinyOS, or not reached: no pause)
        SUMMARY["runs"] = False
        SUMMARY["inside"] = None
    if not SUMMARY["runs"]:
        SUMMARY["ignore"] = False
    return SUMMARY["runs"]


def job_words(jid, j=None):
    """A job as the log names it (2.10.2): its number and kind. Never its title, which holds the first words of a
    question or of an image's description; the queue in the app shows that."""
    j = j or next((x for x in jobs_all() if x.get("id") == jid), {})
    return f"Job {jid} ({j.get('kind') or 'job'})"


def summary_first(jid, say):
    """A test waits while the Tiiny writes its daily summary (2.9.43), and goes on [PHONE_QUIET_S] after the Tiiny no
    longer says so; after [SUMMARY_MOST_S] at the latest, and then not again until the Tiiny has said the run is over.
    ■ Stop and the night's end still count."""
    if jid is None or CURRENT_JOB["id"] != jid or not summary_now() or SUMMARY["ignore"]:
        return
    name = job_words(jid)
    log(f"{name}: paused, the Tiiny writes its daily summary")
    say("paused: the Tiiny writes its daily summary")
    began = time.time()
    quiet = None
    while True:
        check_stop(jid)
        now = time.time()
        if now - began >= SUMMARY_MOST_S:
            SUMMARY["ignore"] = True
            log(f"{name}: the Tiiny still reports its summary as running after {SUMMARY_MOST_S // 60} minutes; the test goes on "
                "and doesn't wait for this run again")
            break
        if summary_now(SUMMARY_POLL_S):
            quiet = None
        else:
            quiet = quiet or now
            if now - quiet >= PHONE_QUIET_S:
                break
        time.sleep(SUMMARY_POLL_S)
    log(f"{name}: goes on after a pause of {int(time.time() - began)} s for the Tiiny's daily summary")


def phone_first(jid, say, taken=False):
    """A test waits while the phone uses the Tiiny (2.9.42), and goes on once it has been quiet for [PHONE_QUIET_S]:
    on 24 Dec a test unloaded the image model while the phone's image was being drawn. [taken]: a model of the test
    was just unloaded from outside; waited for then too, as the phone says only after a moment that it is at work (and
    another program, such as Tiiny Studio, never does: the NPU's load tells). ■ Stop and the night's end still count."""
    summary_first(jid, say)
    if jid is None or CURRENT_JOB["id"] != jid or not (taken or held()):
        return
    name = job_words(jid)
    if not taken:
        log(f"{name}: paused, the phone is using the Tiiny")
    began = quiet = time.time()
    said = ""
    while True:
        check_stop(jid)
        busy = held() or (taken and tiiny_busy())
        now = time.time()
        if busy:
            quiet = now
        elif now - quiet >= PHONE_QUIET_S:
            break
        words = "paused: the phone is using the Tiiny" if held() else f"paused: goes on {PHONE_QUIET_S // 60} minutes after the phone is done"
        if words != said:
            said = words
            say(words)
        time.sleep(PHONE_POLL_S)
    log(f"{name}: goes on after a pause of {int(time.time() - began)} s")


def taken_away(jid, models, say, reload=True):
    """After a failed request of a test: was one of its [models] unloaded from outside (⇅ Unload & load in the app,
    another program)? Then it waits until the Tiiny is free, loads them again and says True: the caller asks once more.
    False: another failure (an NPU fault too, which has its own rules), or it has happened [TAKEN_MOST] times."""
    if jid is None or CURRENT_JOB["id"] != jid or TAKEN.get(jid, 0) >= TAKEN_MOST:
        return False
    try:
        gone = set(models) - on_npu()
    except Exception:  # noqa: BLE001  (the Tiiny doesn't answer: not an unload)
        return False
    began = time.time()
    if not gone or npu_fault(began - 120):
        return False
    TAKEN[jid] = TAKEN.get(jid, 0) + 1
    log(f"{', '.join(sorted(m.split('/')[-1] for m in gone))}: unloaded from outside while a test used it. The test waits until the "
        "Tiiny is free, loads it again and asks once more")
    phone_first(jid, say, taken=True)
    if npu_fault(began - 120):
        return False  # the Tiiny says so only once its NPU is up again
    if reload:
        try:
            only_loaded(jid, models, say)
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(jid, False)
            log(f"{', '.join(m.split('/')[-1] for m in models)} couldn't be loaded again ({e})")
            return False
    return True


def only_loaded(jid, models, say):
    """Only these models on the Tiiny: the others unloaded, the missing ones loaded one after the other in the one
    load order (back_order; each waited for). Not while the phone uses the Tiiny (2.9.42): waited for first."""
    phone_first(jid, say)
    give_way(jid, say)
    out = on_npu() - set(models)
    for m in out:
        say(f"unloading {m.split('/')[-1]}")
        call("POST", f"/api/v1/models/{urllib.parse.quote(m, safe='')}/stop", timeout=120)
    if out:
        wait_unloaded(out)  # 2.10.2: the loads below find the room these leave
    for m in back_order(models):
        here = running_ids()
        if m in here and m not in ready_ids():
            # Loading already (started by the phone, say): waited for (2.10.2), it was taken for loaded.
            say(f"waiting for {m.split('/')[-1]} to finish loading")
            wait_loaded(jid, m)
        elif m not in here:
            say(f"loading {m.split('/')[-1]}")
            began = time.time()
            code, o = call_json("POST", f"/api/v1/models/{urllib.parse.quote(m, safe='')}/launch", {"model_id": m}, timeout=120)
            if code >= 300:
                raise RuntimeError(f"{m.split('/')[-1]}: {error_text(o)}")
            try:
                wait_loaded(jid, m)
            except LoadHung as e:
                # Broken off by the phone's own swap while it loaded: once more when the phone is done (2.9.42).
                if e.dropped and time.time() - HOLD_SEEN["at"] < 300 and taken_away(jid, [m], say, reload=False):
                    return only_loaded(jid, models, say)
                raise
            load_took(m, time.time() - began)


LOADS_F = os.path.join(DATA, "loads.json")
# Read, changed and written in one step (2.9.44): the kept loading times and memory figures are changed by a job's
# thread and by the watcher's; two writing in the same moment lost one change.
KEPT_LOCK = threading.Lock()
LOADS_KEEP = 30


def load_took(model, secs):
    """Keeps how long [model] took to load (2.9.32): the newest [LOADS_KEEP], each with its time. The app reads them
    (/status, "loads") for its estimates, and equal candidates make room by them (room_order)."""
    try:
        with KEPT_LOCK:
            kept = load(LOADS_F, {})
            kept[model] = ([[int(time.time() * 1000), round(float(secs), 1)]] + [x for x in kept.get(model) or [] if isinstance(x, list) and len(x) == 2])[:LOADS_KEEP]
            save(LOADS_F, kept)
    except Exception:  # noqa: BLE001  (a figure not kept must never cost a load)
        pass


def load_usual():
    """Model -> the middle of its kept loading times (seconds)."""
    out = {}
    for m, rows in (load(LOADS_F, {}) or {}).items():
        v = sorted(x[1] for x in rows or [] if isinstance(x, list) and len(x) == 2 and isinstance(x[1], (int, float)))
        if v:
            out[m] = v[len(v) // 2]
    return out


LOAD_BACK_WAIT_S = 8 * 60  # how long one model may take to come back before the next one is tried
BACK_STUCK = {}            # the Tiiny's address -> (the models that failed twice, what was loaded then)


def load_back(models, say=None, jid=None):
    """Loads [models] back (best effort): after a test, or when the night shift ends. One after the other, each waited
    for (2.9.12), in the one load order (2.9.19: the small ones the largest first, the main model, the helper last).
    One that doesn't come is logged with what the Tiiny reports and left for a second round; after that it isn't tried
    again until something has changed. While the phone holds the Tiiny (a chat right now), nothing it may be using is
    stopped: only missing models are loaded. [jid]: a job that waits for this and can be stopped meanwhile."""
    say = say or (lambda _m: None)
    try:
        now = running_ids()
        if held():
            log("Models back: the phone is using the Tiiny, so nothing is unloaded now")
        for m in (set() if held() else on_npu() - set(models)):
            call("POST", f"/api/v1/models/{urllib.parse.quote(m, safe='')}/stop", timeout=120)
        missing = back_order(set(models) - now)
        if not missing:
            return
        key = (config().get("tiiny") or {}).get("url", "")
        # The same models missing beside the same loaded ones as when they failed twice: nothing has changed.
        mark = (frozenset(missing), frozenset(now & set(models)))
        if BACK_STUCK.get(key) == mark:
            log(f"Models back: {', '.join(m.split('/')[-1] for m in missing)} failed to load twice and nothing has changed since: not tried again")
            return
        BACK_STUCK.pop(key, None)

        def one(m, i, n, again):
            name = m.split("/")[-1]
            say(f"Loading back {i} of {n}: {name}" + (" (second try)" if again else ""))
            began, sent = time.time(), False
            if m not in running_ids():
                sent = True
                code, o = call_json("POST", f"/api/v1/models/{urllib.parse.quote(m, safe='')}/launch", {"model_id": m}, timeout=120)
                if code >= 300:
                    return error_text(o)
            wait = LOAD_BACK_WAIT_S // (2 if again else 1)  # the second try gets half the patience
            until = time.time() + wait
            while True:
                if jid:
                    check_stop(jid, step_ok=False)
                if m in ready_ids():
                    if sent:
                        load_took(m, time.time() - began)  # loading back counts too (2.9.33)
                    return ""
                if time.time() >= until:
                    break
                time.sleep(load_poll(time.time() - began))
            return f"not ready after {max(1, wait // 60)} min"

        def why_words(m, why):
            return "; ".join(w for w in (why, instance_words(m), npu_memory_words()) if w)
        failed = []
        for i, m in enumerate(missing):
            why = one(m, i + 1, len(missing), False)
            if why:
                log(f"Models back: {m.split('/')[-1]} didn't load ({why_words(m, why)}); going on with the next")
                failed.append(m)
        still = []
        for i, m in enumerate(failed):
            why = one(m, i + 1, len(failed), True)
            if why:
                log(f"Models back: {m.split('/')[-1]} didn't load at the second try either ({why_words(m, why)})")
                still.append(m)
        back = [m.split("/")[-1] for m in missing if m not in still]
        if still:
            try:
                BACK_STUCK[key] = (frozenset(still), frozenset((running_ids() & set(models)) - set(still)))
            except Exception:
                pass
            log(f"Models back: {len(back)} of {len(missing)} loaded" + (f" ({', '.join(back)})" if back else "") +
                f"; not loaded: {', '.join(m.split('/')[-1] for m in still)}. Not tried again until something changes "
                "(a model unloaded, the Tiiny restarted, or loaded by hand).")
        else:
            log(f"Models back: {len(back)} of {len(missing)} loaded" + (": the small ones the largest first, then the main model, the helper last" if len(missing) > 1 else "") + f" ({', '.join(back)})")
    except (Stopped, NightOver):
        raise
    except Exception as e:
        log(f"Couldn't load the earlier models back: {e}")


def wait_back(jid, say, limit=180):
    """After a lost connection: asks every 10 s whether the Tiiny answers again, for up to 3 minutes."""
    until = time.time() + limit
    while time.time() < until:
        check_stop(jid, step_ok=False)
        say("the Tiiny doesn't answer, waiting for it")
        try:
            running_ids()
            return True
        except Exception:
            time.sleep(10)
    return False
