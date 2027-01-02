"""Tiiny Remote NAS agent, part: Jobs: what is kept of them, the night shift, holds.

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
