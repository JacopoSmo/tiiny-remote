"""Tiiny Remote NAS agent, part: How often the Tiiny's status is asked.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- how often the Tiiny's status is asked (2.9.23) ----------
# Every status request wakes the NPU's link for some seconds (the Tiiny's log of 15 Dec). While nothing is loaded and
# nothing runs there is little to learn from it: after 11 minutes of that (longer than the longest alert time), the
# watcher, the alerts and the telemetry row together ask once in 5 minutes. With a model loaded: once a minute, and
# every 15 s while the NPU is busy, as before.
STATUS_REST_AFTER_S = 660
STATUS_REST_EVERY_S = 300
STATUS_REST = {}                # the Tiiny's address -> {"loaded": bool, "seen": when the watcher last knew, "since": idle since}
STATUS_ASKED = {}               # the Tiiny's address -> when its status was last asked


def _tiiny_url():
    return ((config().get("tiiny") or {}).get("url") or "").strip()


def status_rest_note(url, loaded, now=None):
    """The watcher's word, once a minute: is a model loaded (or loading) on this Tiiny?"""
    STATUS_REST.setdefault(url, {"since": None}).update(loaded=bool(loaded), seen=time.time() if now is None else now)


def status_rests(url, now=None):
    """True while this Tiiny has had nothing loaded and nothing running for 11 minutes. Unknown (the watcher hasn't
    said in the last 150 s) counts as not resting."""
    now = time.time() if now is None else now
    r = STATUS_REST.get(url)
    idle = (r is not None and now - r.get("seen", 0) < 150 and not r.get("loaded") and not RUN_LOCK.locked()
            and CURRENT_JOB["id"] is None and now >= TEMP_BUSY["until"])
    if not idle:
        if r is not None:
            r["since"] = None
        return False
    if r.get("since") is None:
        r["since"] = now
    return now - r["since"] >= STATUS_REST_AFTER_S


def status_due(url, now=None):
    """May the status be asked now? Always, unless the Tiiny rests and was asked in the last 5 minutes."""
    now = time.time() if now is None else now
    return not status_rests(url, now) or now - STATUS_ASKED.get(url, 0) >= STATUS_REST_EVERY_S - 5


def npu_status(timeout=8):
    """The Tiiny's status for the watcher, the alerts and the telemetry row: one short read-only request, noted so
    the three share the 5 minutes while the Tiiny rests."""
    STATUS_ASKED[_tiiny_url()] = time.time()
    return tiiny("/api/v1/npu/status", timeout=timeout, retries=False)
