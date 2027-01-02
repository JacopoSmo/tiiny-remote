"""Tiiny Remote NAS agent, part: Watching (2.9.5): the night check, a push after an unclean restart of the agent, and
a push when the Tiiny seems to have restarted by itself.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

import signal

RUN_MARK = os.path.join(DATA, "running")  # there while the agent runs; gone after a clean stop
CHECK_F = os.path.join(DATA, "check.json")  # each app's newest night check
CHECK_TIME = "03:40"  # when the app doesn't say: after most night jobs, before the morning automations
WATCH_EVERY_S = 60
SEARX_OLD_DAYS = 120  # a SearXNG older than this is marked outdated (its engines change often)
# Nothing new starts after this (2.9.6): what runs then may take its own 30 s, so the app's 120 s wait for
# /check?now=1 is kept.
CHECK_DEADLINE_S = 75
LOCKED_TEXT = "locked after a restart (it answers 502 until it's unlocked): Tiiny Remote unlocks it when it's next open at home"


# ---------- unclean restart ----------

def start_mark():
    """True when the agent didn't stop cleanly last time (a NAS restart, a power cut, a crash): the mark from the last
    start is still there. Then the mark is set for this run, and a stop by Docker (SIGTERM) removes it."""
    unclean = os.path.exists(RUN_MARK)
    try:
        with open(RUN_MARK, "w", encoding="ascii") as f:
            f.write(str(int(time.time())))
    except OSError:
        pass
    try:
        signal.signal(signal.SIGTERM, _on_term)
    except ValueError:
        pass  # not the main thread (the tests): nothing to catch
    return unclean


def stop_mark():
    try:
        os.remove(RUN_MARK)
    except OSError:
        pass


def _on_term(signum, frame):
    stop_mark()
    # Logged from a thread of its own and waited for a second at most (2.9.12): the signal can arrive while this very
    # thread is writing a log line, and logging here then waited for itself for good; Docker killed the agent, and the
    # next start said "NAS agent restarted" as if it had crashed.
    t = threading.Thread(target=log, args=("Stopping (asked by Docker).",), daemon=True)
    t.start()
    t.join(1.0)
    raise SystemExit(0)


def tell_all(title, text):
    """One push per ntfy topic, for every app that set one (the same topic twice gets it once)."""
    sent = set()
    for app, cfg in configs().items():
        url = (cfg.get("ntfy_url") or "").strip()
        if not url or url in sent:
            continue
        sent.add(url)
        CTX.app = app
        notify(title, text)


def tell_unclean():
    time.sleep(60)  # the network and the Tiiny first, after a power cut
    when = dt.datetime.now(zone()).strftime("%H:%M")
    log("The agent didn't stop cleanly last time (NAS restart, power cut or a fault): told by push.")
    tell_all("NAS agent restarted", f"The NAS agent stopped without shutting down properly (a NAS restart, a power cut or "
             f"a fault) and is running again since {when}. Jobs that were running are queued again.")


# ---------- the Tiiny restarting by itself ----------

TIINY_SEEN = {}  # the Tiiny's address -> {"up": answered last time, "models": loaded then, "down": since when, "fault": npu fault at}


def tiiny_watch_tick():
    """Once a minute, for each Tiiny: does it answer, which models are loaded, a new NPU fault? A Tiiny that stopped
    answering and came back with none of its models, or that reports a new NPU fault, restarted: one push."""
    seen_urls = set()
    for app, cfg in configs().items():
        url = ((cfg.get("tiiny") or {}).get("url") or "").strip()
        if not url or url in seen_urls:
            continue
        seen_urls.add(url)
        CTX.app = app
        prev = TIINY_SEEN.setdefault(url, {"up": None, "models": frozenset(), "misses": 0, "fault": None})
        st = None
        try:
            # The loaded models first (2.9.23): they say whether the status is asked at all this round.
            r = tiiny("/api/v1/models/running", timeout=15, retries=False)
            inst = r.get("instances") or {}
            # Loading counts as loaded: a model the phone is swapping in isn't a restart.
            ids = frozenset(m.get("model_id") if isinstance(m, dict) else m
                            for m in (inst.get("running") or []) + (inst.get("pending") or []) + (r.get("pending") or [])
                            if (m.get("model_id") if isinstance(m, dict) else m))
            status_rest_note(url, bool(ids))
            if status_due(url):
                st = npu_status(10)
                # Handed to the telemetry row of this same round (2.9.22), so the Tiiny isn't asked twice in a second.
                WATCH_STATUS.update(app=app, s=st, at=time.monotonic())
        except RuntimeError as e:
            # Only "can't be reached" counts as away; a busy answer (502/503/504, the phone loading a model) doesn't.
            if "can't be reached" in str(e):
                prev["misses"] += 1
                if prev["misses"] >= 2:
                    prev["up"] = False
            continue
        except Exception:
            continue
        why = ""
        npu_fault = ""  # the new fault in the Tiiny's words, when that is what was seen
        # No status this round (nothing loaded for a while, 2.9.23): what is known about faults stays as it is.
        n = (st.get("npu") or {}) if isinstance(st, dict) else {}
        reason = n.get("reason") or n.get("failure")
        try:
            at = float(n.get("started_at") or 0)
        except (TypeError, ValueError):
            at = 0.0
        # The Tiiny's stamp tells one fault from another and nothing more (2.9.23): its clock is wrong right after a
        # start (its log of 15 Dec), so "later than the last" could miss a fault, and its time isn't used as a time.
        fault = at if isinstance(reason, dict) and at else 0.0
        now = time.time()
        if st is None:
            if prev["up"] is False and prev["models"] and not ids and not RUN_LOCK.locked() and CURRENT_JOB["id"] is None:
                why = "it didn't answer for a while and came back with none of its models loaded"
        elif prev["fault"] is not None and fault and fault != prev["fault"]:
            npu_fault = " ".join(str(x) for x in (reason.get("code"), reason.get("message")) if x)
            why = "its NPU reported a fault (" + npu_fault + ")"
            fault_seen_note(fault, now)
            fault_keep(now, reason, prev["models"])
        elif prev["fault"] is None and fault:
            # The fault standing in the status when the agent starts: kept too (the models then aren't known), once.
            # When it happened isn't known (0), unless an earlier run of the agent saw it come.
            if fault_seen(fault) is None:
                fault_seen_note(fault, 0.0)
            fault_keep(fault_seen(fault) or min(fault, now), reason, None)
        # Not reached twice in a row (a minute or more apart), then back with nothing loaded. A restart quicker than the
        # watch's minute isn't seen this way.
        elif prev["up"] is False and prev["models"] and not ids and not RUN_LOCK.locked() and CURRENT_JOB["id"] is None:
            why = "it didn't answer for a while and came back with none of its models loaded"
        # The first reading only sets where things stand: a fault from before the agent started isn't news.
        if st is not None:
            prev["fault"] = fault if fault else (prev["fault"] or 0.0)
        if why:
            gone = ", ".join(sorted(m.split("/")[-1] for m in prev["models"])) or "none"
            # A fault of the NPU alone (2.9.17): the Tiiny itself kept answering, so it is said as that. Before, it read
            # "The Tiiny restarted … if it's locked now", though only the NPU had restarted and nothing was locked.
            if npu_fault and prev["up"] is not False:
                log(f"The Tiiny's NPU restarted after a fault ({npu_fault}); the Tiiny itself kept answering. Loaded before: {gone}.")
                tell_all("The Tiiny's NPU restarted", f"The Tiiny's NPU reported a fault ({npu_fault}) and restarted. The Tiiny "
                         f"itself kept answering. Loaded before: {gone}; models may have to be loaded again.")
            else:
                log(f"The Tiiny seems to have restarted: {why}. Loaded before: {gone}.")
                tell_all("The Tiiny restarted", f"The Tiiny seems to have restarted by itself: {why}. Loaded before: {gone}. "
                         "If it's locked now, Tiiny Remote unlocks it when it next connects at home.")
        prev.update(up=True, models=ids, misses=0)


# ---------- the night check ----------

def searx_age_days(url):
    """SearXNG's own version is its date (2025.3.14+…): how many days old, or None if it doesn't say."""
    try:
        o = json.loads(http(url.rstrip("/") + "/config", timeout=10, max_bytes=500_000)[2])
        m = re.match(r"(\d{4})\.(\d{1,2})\.(\d{1,2})", str(o.get("version", "")))
        if not m:
            return None, ""
        built = dt.date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
        return (dt.date.today() - built).days, str(o.get("version", ""))[:40]
    except Exception:
        return None, ""


NPU_FAULT_FRESH_S = 3600  # a fault older than this is an earlier one, still standing in the Tiiny's status

# When the agent first saw each fault, on its own clock (2.9.23): {"<the Tiiny's stamp>": seconds, 0 = it stood there
# before the agent watched}. Kept across restarts, the newest 20.
FAULT_SEEN_F = os.path.join(DATA, "npu_fault_seen.json")
FAULT_SEEN = {"map": None}
FAULT_SEEN_LOCK = threading.Lock()


def _fault_key(stamp):
    return f"{float(stamp):.3f}"


def _fault_map():
    if FAULT_SEEN["map"] is None:
        m = load(FAULT_SEEN_F, {})
        FAULT_SEEN["map"] = {str(k): float(v) for k, v in m.items() if isinstance(v, (int, float))} if isinstance(m, dict) else {}
    return FAULT_SEEN["map"]


def fault_seen(stamp):
    """When the agent first saw the fault with this stamp (its own clock); 0.0: it stood before the agent watched;
    None: never seen."""
    with FAULT_SEEN_LOCK:
        return _fault_map().get(_fault_key(stamp))


def fault_seen_note(stamp, seen):
    """Notes when a fault was first seen; one already noted keeps its time."""
    with FAULT_SEEN_LOCK:
        m = _fault_map()
        k = _fault_key(stamp)
        if k in m:
            return
        m[k] = float(seen)
        for old in list(m)[:-20]:
            del m[old]
        try:
            save(FAULT_SEEN_F, m)
        except OSError as e:
            log(f"NPU faults: couldn't keep when the fault was seen ({e}).")


def npu_check(n, now=None):
    """The night check's NPU line from the Tiiny's status: (ok, detail). TiinyOS keeps the last fault in its status
    until the NPU restarts again, so one from over an hour ago (2.9.14; it was red for good until then) is said with
    its time and counts as fine: the NPU restarted then and nothing new has happened."""
    reason = n.get("reason") or n.get("failure")
    if not isinstance(reason, dict):
        return True, "no fault reported"
    what = f"{reason.get('code', '')} {reason.get('message', '')}".strip()
    try:
        at = float(n.get("started_at") or 0)
    except (TypeError, ValueError):
        at = 0.0
    now = time.time() if now is None else now
    if at <= 0:
        return False, f"fault: {what}"

    def clock(t):
        # In the phone's time zone, as everywhere else (2.9.14 used the container's clock: an hour early in Zurich).
        return dt.datetime.fromtimestamp(t, zone()).strftime("%d %b %H:%M").lstrip("0")
    # How old it is goes by when the agent first saw it, on the agent's own clock (2.9.23): the Tiiny's stamp was
    # compared with the agent's clock, and the Tiiny's clock is wrong right after a start.
    seen = fault_seen(at)
    if not seen:
        # It stood in the status before the agent watched: not new. The Tiiny's own time for it is said as that.
        return True, f"no new fault; the last one ({what}) stood in the Tiiny's status when the agent started (the Tiiny dates it {clock(at)})"
    if now - seen > NPU_FAULT_FRESH_S:
        return True, f"no new fault; the last one ({what}) was seen on {clock(seen)}, and the NPU restarted then"
    return False, f"fault seen on {clock(seen)}: {what}"


def night_check(app):
    """What the agent can reach for this app, each with ✓ or ✗ and a short reason. Reads nothing private: email only
    logs in, the calendar only has to answer."""
    CTX.app = app
    cfg = config()
    items = []
    # One overall limit (2.9.6): nothing new starts after CHECK_DEADLINE_S, so slow mailboxes or calendars can't keep
    # the app's System test waiting for minutes; what's left is marked as not tested in time.
    deadline = time.monotonic() + CHECK_DEADLINE_S

    def item(name, ok, detail=""):
        items.append({"name": name, "ok": bool(ok), "detail": str(detail)[:200]})

    def late(name):
        if time.monotonic() < deadline:
            return False
        item(name, False, f"not tested in time (nothing new starts after {CHECK_DEADLINE_S} s)")
        return True

    locked = False
    try:
        tiiny("/v1/models", timeout=15, retries=False)
        item("Tiiny", True, "answers (unlocked)")
    except Exception as e:
        # 502 from the Tiiny's front: locked after a restart (2.9.7); said as that, and the NPU isn't asked then.
        locked = "HTTP 502" in str(e)
        item("Tiiny", False, LOCKED_TEXT if locked else e)
    if not locked:
        try:
            n = tiiny("/api/v1/npu/status", timeout=10, retries=False).get("npu") or {}
            ok, detail = npu_check(n)
            item("NPU", ok, detail)
        except Exception as e:
            item("NPU", False, e)
    if tiiny_host():
        t = hottest()
        if TEMPS["state"] == "needs-key":
            item("Temperatures", False, "the Tiiny doesn't know the agent's key yet (📜 Set up temperatures)")
        elif t is None:
            item("Temperatures", False, TEMPS.get("why") or "no fresh reading")
        else:
            item("Temperatures", t < HOT_C, f"hottest {t:.0f} °C")
    boxes = mailboxes()
    for i, c in enumerate(boxes, 1):
        name = "Email" if len(boxes) == 1 else f"Email {i}"
        if late(name):
            continue
        try:
            mail_check(c)
            item(name, True, f"logs in ({c.get('host', '')})")
        except Exception as e:
            item(name, False, f"{c.get('host', '')}: {str(e) or e.__class__.__name__}")
    if [u for u in (cfg.get("ics_urls") or [cfg.get("ics_url", "")]) if isinstance(u, str) and u.strip()] and not late("Calendar"):
        try:
            r = read_calendar("today")
            # One of several that failed is named in the answer's note ("calendar 2 couldn't be read"): not a tick
            # then (2.9.9: the words looked for never matched, so it was always ticked).
            part = bool(re.search(r"\n\(calendar \d+ couldn't be read", r))
            item("Calendar", not part, "one of the calendars didn't answer" if part else "answers")
        except Exception as e:
            item("Calendar", False, e)
    if cfg.get("searx_url") and not late("SearXNG"):
        days, version = searx_age_days(cfg["searx_url"])
        if days is None:
            item("SearXNG", False, "doesn't answer, or doesn't say its version")
        else:
            item("SearXNG", days <= SEARX_OLD_DAYS, f"{version}, {days} days old" + ("" if days <= SEARX_OLD_DAYS else ": update it"))
    try:
        free = shutil.disk_usage(DATA).free
        item("NAS disk", free > 1024 ** 3, f"{free / 1024 ** 3:.1f} GB free")
    except OSError as e:
        item("NAS disk", False, e)
    return {"at": int(time.time() * 1000), "agent": VERSION, "items": items}


CHECK_DONE = {}  # app -> the day its check last ran


def check_tick():
    for app, cfg in configs().items():
        CTX.app = app
        nc = cfg.get("night_check") if isinstance(cfg.get("night_check"), dict) else {}
        t0 = cfg.get("tiiny") if isinstance(cfg.get("tiiny"), dict) else {}
        if nc.get("on") is False or not t0.get("url"):
            continue
        now = dt.datetime.now(zone())
        h, m = clock_time(nc.get("time")) or clock_time(CHECK_TIME)
        due = now.replace(hour=h, minute=m, second=0, microsecond=0)
        day = f"{now:%Y-%m-%d}"
        if not (due.timestamp() <= now.timestamp() < due.timestamp() + 3600) or CHECK_DONE.get(app) == day:
            continue
        if RUN_LOCK.locked() or CURRENT_JOB["id"] is not None:
            continue  # a job or automation is working: the check comes when it's done, within the hour
        CHECK_DONE[app] = day
        # The app's nightly System test asked for one within the last 2 hours (2.9.6): it has the result and says what
        # failed itself, so no second check and no second notice.
        last = NIGHTLY_ASKED.get(app)
        if last and time.time() - last < 2 * 3600:
            log(f"Night check ({app}): the app's nightly test ran one at {dt.datetime.fromtimestamp(last, zone()):%H:%M}, not again")
            continue
        run_check(app, push=True)


CHECK_LOCK = threading.Lock()
CHECK_LAST = {}  # app -> (when, result) of the last check asked by the app
NIGHTLY_ASKED = {}  # app -> when the app's nightly System test last asked for one (2.9.6)


def check_now(app, nightly=False):
    """/check?now=1: one at a time, and at most once a minute per app (each run logs into every mailbox)."""
    with CHECK_LOCK:
        last = CHECK_LAST.get(app)
        if last and time.time() - last[0] < 60:
            return last[1]
        r = run_check(app)
        CHECK_LAST[app] = (time.time(), r)
        if nightly:
            NIGHTLY_ASKED[app] = time.time()
        return r


def run_check(app, push=False):
    r = night_check(app)
    with LOCK:
        all_ = load(CHECK_F, {})
        all_[app] = r
        save(CHECK_F, all_)
    bump("check", app)
    bad = [i for i in r["items"] if not i["ok"]]
    log(f"Night check ({app}): " + (f"{many(len(bad), 'problem')}: " + ", ".join(i["name"] for i in bad) if bad else "all fine"))
    if push and len(bad) == 1 and bad[0]["name"] == "Tiiny" and bad[0]["detail"] == LOCKED_TEXT:
        CTX.app = app
        notify("Tiiny locked after a restart", "The Tiiny is locked after a restart. Tiiny Remote unlocks it when it's next open at home.")
    elif push and bad:
        CTX.app = app
        # Only the names go out: a server's error text can carry a login name, and a public ntfy topic can be read by
        # anyone who guesses it. The details are in the app (Tests → System test).
        notify("Night check: " + ", ".join(i["name"] for i in bad),
               "Not working: " + ", ".join(i["name"] for i in bad) + ". Tiiny Remote → Tests shows why; 🔬 Analyse looks into it.")
    return r


# The status the watcher just read, for the telemetry row that follows it: {"app", "s", "at" (monotonic)}.
WATCH_STATUS = {"app": None, "s": None, "at": 0.0}


def watch_status_fresh():
    """The watcher's status reading of the last 5 s for the Tiiny the telemetry asks (the normal app's first), or None."""
    cs = configs()
    app = next((a for a in sorted(cs, key=lambda a: (a != "normal", a)) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)
    if app is not None and WATCH_STATUS["app"] == app and isinstance(WATCH_STATUS["s"], dict) and time.monotonic() - WATCH_STATUS["at"] < 5:
        return WATCH_STATUS["s"]
    return None


def watch_loop():
    while True:
        try:
            tiiny_watch_tick()
        except Exception as e:  # noqa: BLE001 (logged; tried again next minute)
            log(f"Watching the Tiiny: {e}")
        try:
            check_tick()
        except Exception as e:  # noqa: BLE001
            log(f"Night check: {e}")
        try:
            # Once a minute, whatever this loop's own pace (every 15 s while the NPU is busy: temps_loop asks then).
            telemetry_round(status=watch_status_fresh())
        except Exception as e:  # noqa: BLE001
            log(f"Telemetry: {e}")
        time.sleep(WATCH_EVERY_S)
