"""Tiiny Remote NAS agent, part: The Tiiny's own daily summary, which a test waits for.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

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
