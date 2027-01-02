"""Tiiny Remote NAS agent, part: Storage, and the events the app waits for.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- storage ----------

def load(path, default):
    """The default when the file isn't there. A damaged one (cut short by a power cut, say) is moved aside as .bad
    first, with a note in the log: the next save starts afresh, but what was in it is still there to recover (2.9.4;
    before, the next save wrote over it)."""
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        return default
    except Exception as e:
        bad = path + ".bad"
        if os.path.exists(bad):
            bad = path + time.strftime(".%Y%m%d-%H%M%S.bad")
        try:
            os.replace(path, bad)
        except OSError:
            pass
        log(f"{os.path.basename(path)} couldn't be read ({type(e).__name__}): moved aside as {os.path.basename(bad)}, starting afresh")
        return default


def save(path, data):
    """Written beside it (readable only by this service: it holds keys and passwords), on the disk, then swapped in:
    a power cut can't leave a half-written file."""
    tmp = path + ".tmp"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    os.fchmod(fd, 0o600)  # also when a .tmp left from before was there with other rights
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(data, f)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, path)
    try:
        d = os.open(os.path.dirname(path) or ".", os.O_RDONLY)
        try:
            os.fsync(d)
        finally:
            os.close(d)
    except OSError:
        pass


def configs():
    """Each app's own setup: the normal app and the experimental one ("exp") share the NAS without overwriting each
    other. A setup saved by agents before 1.5 (one for everybody) counts as the normal app's."""
    # Read from disk only when the file changed (2.7.2): it was read whole on every request to the Tiiny.
    try:
        stamp = os.stat(CONFIG_F).st_mtime_ns
    except OSError:
        stamp = None
    with LOCK:
        if CONFIG_CACHE.get("stamp") != stamp or stamp is None or CONFIG_CACHE.get("path") != CONFIG_F:
            CONFIG_CACHE.update(stamp=stamp, path=CONFIG_F, raw=load(CONFIG_F, {}))
        raw = copy.deepcopy(CONFIG_CACHE["raw"])  # a caller changing what it got can't change the cache
    apps = raw["apps"] if isinstance(raw.get("apps"), dict) else ({"normal": raw} if raw else {})
    # The Tiiny answers at its second address (2.9.11, see other_address): everything that reads the setup gets the two
    # exchanged, until the app sends its setup again.
    for app in list(ALT_ACTIVE):
        t = (apps.get(app) or {}).get("tiiny")
        if isinstance(t, dict) and str(t.get("url_alt") or "").strip():
            t["url"], t["url_alt"] = t["url_alt"], t.get("url", "")
    return apps


def app_order(cs):
    """The apps of a setup, the normal one first: whose Tiiny the agent's own readings are of."""
    return sorted(cs, key=lambda a: (a != "normal", a))


def first_app(cs):
    """The first of them with a Tiiny's address, or None."""
    return next((a for a in app_order(cs) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)


CONFIG_CACHE = {}
# The apps whose Tiiny is reached at its second address right now (kept in memory: a restart starts with the first).
ALT_ACTIVE = set()


def other_address(failed=""):
    """The Tiiny didn't answer at its address: if the app sent a second one (a Tiiny on Wi-Fi and on a cable has two)
    and something listens there, the two change places. True: try again. The API key only ever goes to an address the
    app sent, and tiiny() still refuses a public one over plain http."""
    app = getattr(CTX, "app", "normal")
    was = app in ALT_ACTIVE
    t = config().get("tiiny") or {}
    alt, now = str(t.get("url_alt") or "").strip(), str(t.get("url") or "").strip()
    if not alt or alt == now:
        return False
    # [failed], the address the caller was at: another thread has changed over meanwhile (2.9.12), so this one only
    # tries again. Two that failed together used to change twice, back to the address that doesn't answer.
    if failed and failed.strip() != now:
        return True
    u = urllib.parse.urlsplit(alt if "://" in alt else "http://" + alt)
    try:
        socket.create_connection((u.hostname, u.port or (443 if u.scheme == "https" else 80)), timeout=4).close()
    except (OSError, ValueError, TypeError):
        return False
    with LOCK:
        if (app in ALT_ACTIVE) != was:
            return True  # changed over while this thread was probing
        (ALT_ACTIVE.discard if was else ALT_ACTIVE.add)(app)
    log(f"The Tiiny didn't answer at {host_of(now)}; it answers at {host_of(alt)}, its other address: using that one now")
    return True


def host_of(url):
    try:
        return urllib.parse.urlsplit(url if "://" in url else "http://" + url).hostname or url
    except ValueError:
        return url


def app_of(value):
    return value if isinstance(value, str) and APP_RE.fullmatch(value) else "normal"


def config():
    """The setup of the app this thread works for (a request's app, or the app of the automation being run)."""
    return configs().get(getattr(CTX, "app", "normal"), {})


# ---------- Events: the app waits for them instead of asking again and again (2.9.0) ----------

EVENT_CV = threading.Condition()
EVENTS = {"seq": 0, "log": []}  # the last changes: (number, kind, app)


def bump(kind, app=None):
    """Something changed that the app shows (a result, a job): an app waiting on /wait hears it at once."""
    with EVENT_CV:
        EVENTS["seq"] += 1
        EVENTS["log"] = (EVENTS["log"] + [(EVENTS["seq"], kind, app or getattr(CTX, "app", "normal"))])[-50:]
        EVENT_CV.notify_all()


WAITERS = {}  # per app, how many wait now (at most 8 per app and 16 in all: a client can't tie up every thread)


def wait_events(since, app, timeout=25, boot=None):
    """The kinds changed for [app] after event number [since], waiting up to [timeout] s for one; "reset" when the
    agent started again since ([boot] differs) or more changed than the log keeps (the app then reads everything
    anew)."""
    def mine():
        return [k for n, k, a in EVENTS["log"] if n > since and a == app]
    with EVENT_CV:
        log_ = EVENTS["log"]
        if (boot and boot != BOOT) or since > EVENTS["seq"] or (log_ and since < log_[0][0] - 1):
            return EVENTS["seq"], ["reset"]
        EVENT_CV.wait_for(lambda: mine() or EVENTS["seq"] < since, timeout=timeout)
        return EVENTS["seq"], sorted(set(mine()))


RUNS_KEEP_S = 90 * 86400  # results older than 90 days go (2.9.5): the file stays small and quick to load


def add_run(run):
    cutoff = (time.time() - RUNS_KEEP_S) * 1000
    with LOCK:
        runs = [run] + [r for r in load(RUNS_F, []) if (r.get("at") or 0) > cutoff]
        save(RUNS_F, runs[:100])
    bump("runs", run.get("app"))
