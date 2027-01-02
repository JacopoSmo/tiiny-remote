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


# ---------- Telemetry (2.9.11): the Tiiny's load and heat, once a minute, kept 7 days ----------

TELEMETRY_F = os.path.join(DATA, "telemetry.jsonl")
TELEMETRY_KEEP_S = 7 * 24 * 3600
TELEMETRY = {"rows": None, "pruned": 0, "fails": 0, "since": 0, "pause": 0}
TELEMETRY_LOCK = threading.Lock()
# A row: [time, hottest °C, NPU %, NPU memory %, CPU %, RAM %, models loaded, NPU watts]; None where it wasn't read.
# "w" (2.9.12) is the Tiiny's own power_w: empty on today's TiinyOS, recorded from the day it is filled. The app reads
# the columns by name, so an older app isn't troubled by it.
TELEMETRY_COLS = ("t", "hot", "npu", "npu_mem", "cpu", "ram", "models", "w")


TELEMETRY_DUE_LOCK = threading.Lock()


def telemetry_round(now=None, status=None):
    """A row when one is due (2.9.21): every 15 s while the NPU is busy, once a minute when it idles. "Busy" is the rule
    the temperatures are read by (temp_pause), so every curve of the graph has the pace of the readings. Asked by the
    watcher's loop (once a minute) and the temperatures' loop (at their pace); whichever comes first writes the row.
    [status]: the Tiiny's status the caller has just read (2.9.22), used instead of asking again. True when a row was
    asked for."""
    now = time.time() if now is None else now
    need = TEMP_BUSY_S - 3 if temp_pause() <= TEMP_BUSY_S else 55
    if status is None:
        # Nothing loaded for a while (2.9.23): a row only when the status may be asked, once in 5 minutes.
        try:
            cs = configs()
            app = next((a for a in sorted(cs, key=lambda a: (a != "normal", a)) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)
            if app is not None and not status_due(((cs[app].get("tiiny") or {}).get("url") or "").strip(), now):
                return False
        except Exception:  # noqa: BLE001 (can't tell: as before)
            pass
    with TELEMETRY_DUE_LOCK:
        if now - TELEMETRY.get("last", 0) < need:
            return False
        TELEMETRY["last"] = now
    telemetry_tick(status) if status is not None else telemetry_tick()
    return True


def telemetry_rows():
    """The rows kept, read from the file once (a damaged line is skipped)."""
    with TELEMETRY_LOCK:
        if TELEMETRY["rows"] is None:
            rows, floor = [], time.time() - TELEMETRY_KEEP_S
            try:
                with open(TELEMETRY_F, encoding="utf-8") as f:
                    for line in f:
                        try:
                            r = json.loads(line)
                            # Rows written before a column was added are filled up with "not read".
                            if isinstance(r, list) and 7 <= len(r) <= len(TELEMETRY_COLS) and r[0] > floor:
                                rows.append(r + [None] * (len(TELEMETRY_COLS) - len(r)))
                        except ValueError:
                            pass
            except OSError:
                pass
            TELEMETRY["rows"] = rows
        return TELEMETRY["rows"]


MEM_F = os.path.join(DATA, "memory.json")
MEM_IDLE = {}   # the Tiiny's address -> (used MB, models loaded, when): the last reading with no model at work for this agent
MEM_NOW = {}    # the Tiiny's address -> (model, the highest rise in MB) of the work going on
MEM_KEEP = 5    # rises kept per model; the middle one is what the app is told
MEM_IDLE_S = 30 * 60


def mem_learn(used, total, loaded=None, now=None):
    """What a model takes more of the NPU's memory while it works than while it only sits loaded (2.9.31), from the
    telemetry's reading (one a minute, no request more). Tiiny support, 16 Dec 2026: flux-3-image-klein registers
    22% and takes about 35% from its first image on; 22 Dec: Qwen-Image-2.1 left the reading at 6.2 GB when it
    loaded and stood at 18.9 GB while it made an image. A rise is kept only where it can be told whose it is: one
    model at work for this agent, the same models loaded as at the last reading with none at work ([loaded]: asked
    of the Tiiny here, at most 10 s old, so a model loaded in between isn't counted to the one at work), and that
    reading no older than half an hour. What another program does on the Tiiny meanwhile isn't known here, so the middle of
    the last five rises is what counts, not one."""
    if not isinstance(used, (int, float)) or isinstance(used, bool) or not isinstance(total, (int, float)) or not total:
        return
    now = now or time.time()
    if loaded is None:
        loaded = frozenset(running_ids(max_age=10))
    with LOCK:
        for c in [c for c in AT_WORK if c.sock is None]:
            AT_WORK.pop(c, None)
        at_work = set(AT_WORK.values())
    key = _tiiny_url()
    if not at_work:
        done = MEM_NOW.pop(key, None)
        if done and done[1] > 0:
            with KEPT_LOCK:
                kept = load(MEM_F, {})
                e = kept.get(done[0]) if isinstance(kept.get(done[0]), dict) else {}
                kept[done[0]] = {"rises": ([round(done[1])] + [x for x in e.get("rises") or [] if isinstance(x, (int, float))])[:MEM_KEEP],
                                 "total": round(float(total)), "at": int(now * 1000)}
                save(MEM_F, kept)
        MEM_IDLE[key] = (float(used), loaded, now)
        return
    idle = MEM_IDLE.get(key)
    if len(at_work) != 1 or idle is None or idle[1] != loaded or now - idle[2] > MEM_IDLE_S:
        MEM_NOW.pop(key, None)  # can't be told whose it is: nothing is kept of this piece of work
        MEM_IDLE.pop(key, None)
        return
    model = next(iter(at_work))
    cur = MEM_NOW.get(key)
    rise = float(used) - idle[0]
    MEM_NOW[key] = (model, max(rise, cur[1]) if cur and cur[0] == model else rise)


def mem_learnt():
    """For the app (/status): model id -> {"rise_mb": the middle of the kept rises, "n": how many, "total_mb"}."""
    out = {}
    for m, e in (load(MEM_F, {}) or {}).items():
        rises = sorted(x for x in (e.get("rises") or []) if isinstance(x, (int, float))) if isinstance(e, dict) else []
        if rises and e.get("total"):
            out[m] = {"rise_mb": rises[len(rises) // 2], "n": len(rises), "total_mb": e["total"], "at": e.get("at", 0)}
    return out


VERSIONS_F = os.path.join(DATA, "versions.json")
VERSIONS_EVERY_S = 30 * 60
VERSIONS_SEEN = {"at": 0.0}


def versions_changed(kept, now):
    """The models whose version isn't the one kept for them (a model seen for the first time is none of them)."""
    return sorted(m for m, v in now.items() if v and kept.get(m) and kept[m] != v)


def versions_check(now=None):
    """A model's kept figures start afresh when the Tiiny lists another version of it (2.9.37): its loading times
    (loads.json) and what it takes at work (memory.json). 22 Dec 2026: the updated Qwen-Image-2.1 made an image in
    133 s where the version before took 205 s, and registers 63% of the NPU, before 52%: figures of the old version
    say nothing about the new one. Asked every half hour (the list the room reckoning reads anyway). Once, the first
    time: everything kept starts afresh, because no figure so far has a version with it."""
    now = now or time.time()
    if now - VERSIONS_SEEN["at"] < VERSIONS_EVERY_S:
        return []
    VERSIONS_SEEN["at"] = now - VERSIONS_EVERY_S + 300  # no answer: asked again in five minutes
    listed = {}
    for x in tiiny("/api/v1/models/", timeout=30).get("data") or []:
        if isinstance(x, dict) and (x.get("id") or x.get("model_id")) and isinstance(x.get("version_label"), str) and x["version_label"].strip():
            listed[x.get("id") or x.get("model_id")] = x["version_label"].strip()
    VERSIONS_SEEN["at"] = now
    if not listed:
        return []
    kept = load(VERSIONS_F, None)
    if not isinstance(kept, dict):
        with KEPT_LOCK:
            save(LOADS_F, {})
            save(MEM_F, {})
        save(VERSIONS_F, listed)
        log("Kept loading times and memory figures start afresh once (2.9.37): none of them had its model's version with it. "
            "From now on a model's figures start afresh when the Tiiny lists another version of it.")
        return []
    changed = versions_changed(kept, listed)
    if changed:
        with KEPT_LOCK:
            loads, mem = load(LOADS_F, {}) or {}, load(MEM_F, {}) or {}
            for m in changed:
                loads.pop(m, None)
                mem.pop(m, None)
            save(LOADS_F, loads)
            save(MEM_F, mem)
        for m in changed:
            log(f"{m.split('/')[-1]} was updated (version {kept[m]} → {listed[m]}): its loading times and memory figures start afresh")
    if changed or any(m not in kept for m in listed):
        save(VERSIONS_F, {**kept, **listed})
    return changed


def telemetry_sample(status=None):
    """One reading of the Tiiny's own status (read-only, one short request) with the temperatures already read.
    [status]: a reading the caller made a moment ago; the Tiiny isn't asked again then."""
    t = int(time.time())
    hot = None
    if TEMPS["state"] == "ready" and t - TEMPS["at"] < 3 * TEMP_EVERY_S and TEMPS["now"]:
        hot = max(TEMPS["now"].values())
    s = status if isinstance(status, dict) else npu_status(8)
    dev = (s.get("devices") or [{}])[0] if isinstance(s.get("devices"), list) and s.get("devices") else {}

    def num(v):
        return round(float(v), 1) if isinstance(v, (int, float)) and not isinstance(v, bool) else None
    # The Tiiny's own temperature wins over the one read over SSH, once its status carries one (2.9.12).
    if num(dev.get("temp_c")) is not None:
        hot = dev["temp_c"]
    total = dev.get("mem_total_mb")
    mem = num(100.0 * dev["mem_used_mb"] / total) if isinstance(dev.get("mem_used_mb"), (int, float)) and total else None
    # The models loaded (2.9.12), as the column says: it counted the models answering a request at that moment (the
    # status's "occupants"), so an idle Tiiny with six models loaded read 0. The watchers' answer of the last two
    # minutes is taken where there is one; only if the list can't be had, the old count.
    try:
        models = len(running_ids(max_age=120))
    except Exception:  # noqa: BLE001
        occ = s.get("occupants") if isinstance(s.get("occupants"), list) else []
        models = sum(len(o.get("activate_model") or []) for o in occ if isinstance(o, dict))
    try:
        mem_learn(dev.get("mem_used_mb"), total)
    except Exception:  # noqa: BLE001  (learning must never cost a reading)
        pass
    return [t, num(hot), num(dev.get("util_percent")), mem, num((s.get("cpu") or {}).get("total_percent")),
            num((s.get("memory") or {}).get("usage_percent")), models, num(dev.get("power_w"))]


def span_words(secs):
    """A stretch of time in words: "45 s", "3 min", "2 h 5 min"."""
    s = int(max(0, secs))
    if s < 90:
        return f"{s} s"
    m = round(s / 60)
    return f"{m} min" if m < 60 else f"{m // 60} h" + (f" {m % 60} min" if m % 60 else "")


def telemetry_tick(status=None):
    """Called when a row is due (telemetry_round). Off without a Tiiny, or when the app's setup says "telemetry": false. A miss costs that
    minute's row and nothing more (2.9.12): it rested an hour after three misses, and a Tiiny that restarted or was
    locked for three minutes left an hour's gap in the graph. One short request a minute to a Tiiny that is off is
    nothing; the gap is said once in the log, and its end too."""
    cs = configs()
    app = next((a for a in sorted(cs, key=lambda a: (a != "normal", a)) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)
    if app is None:
        return
    CTX.app = app  # this thread works for whichever app was last checked: the Tiiny asked is the normal app's first
    try:
        versions_check()
    except Exception:  # noqa: BLE001  (the Tiiny off or locked: asked again in five minutes)
        pass
    if config().get("telemetry") is False:
        return
    now = time.time()
    try:
        row = telemetry_sample(status)
    except Exception as e:  # noqa: BLE001 (the Tiiny off, locked or busy: no row for this minute)
        # The real time since the first miss (2.10.2): rows come every 15 s while the NPU works, so three misses aren't 3 minutes.
        if not TELEMETRY["fails"]:
            TELEMETRY["since"] = now
        TELEMETRY["fails"] += 1
        if TELEMETRY["fails"] == 3:
            log(f"Telemetry: the Tiiny hasn't answered for {span_words(now - TELEMETRY['since'])} ({str(e)[:120]}); no readings until it does")
        return
    if TELEMETRY["fails"] >= 3:
        log(f"Telemetry: the Tiiny answers again after {span_words(now - TELEMETRY['since'])} without readings")
    TELEMETRY["fails"] = 0
    rows = telemetry_rows()
    with TELEMETRY_LOCK:
        rows.append(row)
        floor = now - TELEMETRY_KEEP_S
        try:
            if now - TELEMETRY["pruned"] > 6 * 3600:
                # Now and then the file is written afresh without what is older than 7 days.
                rows[:] = [r for r in rows if r[0] > floor]
                tmp = TELEMETRY_F + ".tmp"
                with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
                    f.write("".join(json.dumps(r) + "\n" for r in rows))
                os.replace(tmp, TELEMETRY_F)
                TELEMETRY["pruned"] = now
            else:
                with open(os.open(TELEMETRY_F, os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o600), "a", encoding="utf-8") as f:
                    f.write(json.dumps(row) + "\n")
        except OSError as e:
            log(f"Telemetry: couldn't be written ({e})")


FAULTS_F = os.path.join(DATA, "npu_faults.jsonl")
FAULTS = {"rows": None}


def fault_rows():
    """The NPU faults of the last 7 days, oldest first: {"t", "code", "message", "models"} (models: null when unknown)."""
    with TELEMETRY_LOCK:
        if FAULTS["rows"] is None:
            rows, floor = [], time.time() - TELEMETRY_KEEP_S
            try:
                with open(FAULTS_F, encoding="utf-8") as f:
                    for line in f:
                        try:
                            r = json.loads(line)
                            if isinstance(r, dict) and isinstance(r.get("t"), (int, float)) and r["t"] > floor:
                                rows.append(r)
                        except ValueError:
                            pass
            except OSError:
                pass
            FAULTS["rows"] = rows
        return FAULTS["rows"]


def fault_keep(at, reason, models):
    """Keeps one NPU fault for the Telemetry graph (2.9.15): its time, the Tiiny's name and words for it, and the models
    loaded just before (short names). The same fault (same time) is kept once; older than 7 days is dropped."""
    rows = fault_rows()
    with TELEMETRY_LOCK:
        if any(abs(r["t"] - at) < 1 for r in rows):
            return
        row = {"t": round(float(at), 1), "code": str(reason.get("code") or "")[:80], "message": str(reason.get("message") or "")[:200],
               "models": None if models is None else sorted(str(m).split("/")[-1] for m in models)[:20]}
        rows.append(row)
        rows.sort(key=lambda r: r["t"])
        floor = time.time() - TELEMETRY_KEEP_S
        rows[:] = [r for r in rows if r["t"] > floor]
        try:
            tmp = FAULTS_F + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                for r in rows:
                    f.write(json.dumps(r) + "\n")
            os.replace(tmp, FAULTS_F)
        except OSError as e:
            log(f"Couldn't keep the NPU fault for the graph ({e}).")


def public_telemetry(hours):
    """The rows of the last [hours] (at most 7 days), thinned to at most about 720 so a week is as light as an hour:
    of each stretch the hottest and busiest reading is kept, so a short peak still shows."""
    hours = max(1, min(int(hours), TELEMETRY_KEEP_S // 3600))
    floor = time.time() - hours * 3600
    with TELEMETRY_LOCK:
        rows = [r for r in (TELEMETRY["rows"] or []) if r[0] > floor]
    # Thinned by time (2.9.21; by count before): the rows come every 15 s while the NPU is busy and once a minute
    # otherwise, and a busy hour mustn't take the place of a quiet day. Up to 720 rows are given as they are.
    span = hours * 3600 // 720
    if len(rows) <= 720:
        chunks, span = [[r] for r in rows], 0
    else:
        chunks = []
        for r in rows:
            k = int((r[0] - floor) // span)
            if chunks and chunks[-1][0] == k:
                chunks[-1][1].append(r)
            else:
                chunks.append((k, [r]))
        chunks = [c[1] for c in chunks]
    out = []
    for chunk in chunks:
        best = [chunk[-1][0]]
        for c in range(1, len(TELEMETRY_COLS)):
            vals = [r[c] for r in chunk if c < len(r) and r[c] is not None]
            best.append(max(vals) if vals else None)
        out.append(best)
    faults = [r for r in fault_rows() if r["t"] > floor]
    # The alarms that reach into the time shown (2.9.20); one still going on has "end": null.
    alarms = [dict(r) for r in alarm_rows() if r.get("end") is None or r["end"] > floor]
    # "fast_s" (2.9.21): the pace while the NPU is busy; "every_s" the pace otherwise, or of the thinned rows.
    return {"cols": list(TELEMETRY_COLS), "every_s": max(TEMP_EVERY_S, span), "fast_s": TEMP_BUSY_S, "hours": hours, "rows": out,
            "on": config().get("telemetry") is not False, "faults": faults, "alarms": alarms}


# ---------- alerts (2.9.20): heat, and the NPU's load above or below a mark for a time ----------
# The app's setup says what to watch ("alerts": {"on", "heat", "npu_above", "npu_below", "for_s", "own"}). The agent tells
# by ntfy and keeps each alarm for the Telemetry graph: {"t": start, "end": end or null, "kind": "heat" | "npu_above" |
# "npu_below", "limit", "peak"}. The same rule as the app's own watcher (AlertMath in Alerts.kt): keep the two alike.
ALARMS_F = os.path.join(DATA, "alarms.jsonl")
ALARMS = {"rows": None}
OWN_APPS = {"Tiiny Remote", "Tiiny Remote NAS", "tiinyremote"}  # the names the app's and the agent's requests carry
HEAT_AGAIN_S = 30 * 60  # a heat alert at most this often, and only after it was 5 °C cooler (as the app's)
ALERT = {"util": None, "util_at": 0.0, "mine_until": 0.0, "npu": {}, "heat_row": None, "heat_armed": True, "heat_said": 0.0,
         "above_row": None, "why": ""}


def alert_setup(cfg=None):
    """What to watch, from the app's setup, or None when alerts are off. Marks out of range count as off."""
    a = (config() if cfg is None else cfg).get("alerts")
    if not isinstance(a, dict) or not a.get("on"):
        return None

    def num(key, lo, hi):
        v = a.get(key)
        return float(v) if isinstance(v, (int, float)) and not isinstance(v, bool) and lo <= v <= hi else None
    return {"heat": num("heat", 40, 110), "above": num("npu_above", 0, 99), "below": num("npu_below", 1, 100),
            "for_s": num("for_s", 5, 3600) or 60.0, "own": a.get("own") is True}


def npu_alert_step(st, now, util, own, above, below, for_s):
    """One reading of the NPU's load (%). st is kept between readings. Returns what happened now, a list of
    ("above_start", since, util), ("above_end", since, util) and ("below", since, util).

    Above: the load has been over the mark for for_s without a break; told at the first such reading at which the work
    isn't the app's or the agent's own (own), ended when the load is back at or under the mark. Below: the load has been
    under the mark for for_s after it was at or over it (so an idle Tiiny says nothing), told once per quiet spell, and
    not when the work that ended was own."""
    out = []
    if above is not None and util > above:
        st.setdefault("hi_since", now)
        if not st.get("hi_on") and now - st["hi_since"] >= for_s and not own:
            st["hi_on"] = True
            out.append(("above_start", st["hi_since"], util))
    else:
        if st.get("hi_on"):
            out.append(("above_end", st.get("hi_since", now), util))
        st.pop("hi_since", None)
        st["hi_on"] = False
    if below is not None and util < below:
        st.setdefault("lo_since", now)
        if st.get("was_busy") and now - st["lo_since"] >= for_s:
            st["was_busy"] = False
            if not st.get("busy_own"):
                out.append(("below", st["lo_since"], util))
    else:
        st.pop("lo_since", None)
        if below is not None:
            st["was_busy"] = True
            st["busy_own"] = bool(own)
    return out


def alarm_rows():
    """The alarms of the last 7 days, oldest first. One left open by a restart is closed at its start."""
    with TELEMETRY_LOCK:
        if ALARMS["rows"] is None:
            rows, floor = [], time.time() - TELEMETRY_KEEP_S
            try:
                with open(ALARMS_F, encoding="utf-8") as f:
                    for line in f:
                        try:
                            r = json.loads(line)
                            if isinstance(r, dict) and isinstance(r.get("t"), (int, float)) and r["t"] > floor:
                                if r.get("end") is None:
                                    r["end"] = r["t"]
                                rows.append(r)
                        except ValueError:
                            pass
            except OSError:
                pass
            ALARMS["rows"] = rows
        return ALARMS["rows"]


def alarm_save():
    rows = alarm_rows()
    with TELEMETRY_LOCK:
        floor = time.time() - TELEMETRY_KEEP_S
        rows[:] = [r for r in rows if r["t"] > floor]
        try:
            tmp = ALARMS_F + ".tmp"
            with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
                f.write("".join(json.dumps(r) + "\n" for r in rows))
            os.replace(tmp, ALARMS_F)
        except OSError as e:
            log(f"Alerts: the alarm couldn't be kept for the graph ({e}).")


def alarm_open(kind, since, limit, peak, end=None):
    row = {"t": round(float(since), 1), "end": None if end is None else round(float(end), 1), "kind": kind,
           "limit": limit, "peak": None if peak is None else round(float(peak), 1)}
    alarm_rows().append(row)
    alarm_save()
    return row


def alarm_close(row, at, peak=None):
    if row is None:
        return
    row["end"] = round(float(at), 1)
    if peak is not None and (row.get("peak") is None or peak > row["peak"]):
        row["peak"] = round(float(peak), 1)
    alarm_save()


def alert_clock(t):
    return dt.datetime.fromtimestamp(t, zone()).strftime("%H:%M")


def alert_tell(title, text):
    log(f"Alert: {title}. {text}")
    notify(title, text, short="Open Tiiny Remote → the status bar → Telemetry to see it.")


def alert_tick(now=None):
    """One round: heat from the temperatures just read, the NPU's load from the Tiiny's status (one short read-only
    request, only when an NPU mark is set). Off, or no Tiiny: nothing is asked. Returns the status it read, if any,
    for the telemetry row of the same round (2.9.22)."""
    now = time.time() if now is None else now
    cs = configs()
    app = next((a for a in sorted(cs, key=lambda a: (a != "normal", a)) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)
    if app is None:
        return
    CTX.app = app
    a = alert_setup()
    if a is None:
        # Switched off: what was going on ends here, and nothing is carried into the next time it is on.
        for key in ("heat_row", "above_row"):
            alarm_close(ALERT[key], now)
            ALERT[key] = None
        ALERT["npu"] = {}
        return
    # Heat: as the app's own alert (once per crossing; again only after 5 °C cooler, at most every 30 minutes). The
    # graph gets every stretch over the mark, told or not.
    hot = hottest()
    if a["heat"] is not None and hot is not None:
        if hot <= a["heat"] - 5:
            ALERT["heat_armed"] = True
        if hot > a["heat"]:
            if ALERT["heat_row"] is None:
                ALERT["heat_row"] = alarm_open("heat", now, a["heat"], hot)
            elif hot > (ALERT["heat_row"].get("peak") or 0):
                ALERT["heat_row"]["peak"] = round(hot, 1)
            if ALERT["heat_armed"] and now - ALERT["heat_said"] > HEAT_AGAIN_S:
                ALERT["heat_armed"] = False
                ALERT["heat_said"] = now
                alert_tell(f"Tiiny: heat above {a['heat']:.0f} °C",
                           f"The hottest sensor reads {hot:.0f} °C. An NPU fault gets likelier: let it cool before a long job, or unload a model.")
        elif ALERT["heat_row"] is not None:
            alarm_close(ALERT["heat_row"], now)
            ALERT["heat_row"] = None
    elif a["heat"] is None and ALERT["heat_row"] is not None:
        alarm_close(ALERT["heat_row"], now)
        ALERT["heat_row"] = None
    # The NPU's load.
    if a["above"] is None and a["below"] is None:
        alarm_close(ALERT["above_row"], now)
        ALERT["above_row"] = None
        ALERT["npu"] = {}
        return
    # Nothing loaded for a while (2.9.23): asked once in 5 minutes, together with the watcher and the telemetry.
    if not status_due(_tiiny_url(), now):
        return None
    s = npu_status(8)
    dev = (s.get("devices") or [{}])[0] if isinstance(s.get("devices"), list) and s.get("devices") else {}
    util = dev.get("util_percent")
    if not isinstance(util, (int, float)) or isinstance(util, bool):
        return None  # no reading (the Tiiny restarting): neither busy nor quiet
    ALERT["util"], ALERT["util_at"], ALERT["why"] = float(util), now, ""
    # Whose work: the agent's own job, the app's (it said so in the last 90 s), or every task the Tiiny lists carries
    # one of their names. A task without a name (another program, or Tiiny's own apps) makes it somebody else's.
    occ = [o for o in (s.get("occupants") if isinstance(s.get("occupants"), list) else []) if isinstance(o, dict)]
    named = bool(occ) and all(str(o.get("app_id") or "") in OWN_APPS for o in occ)
    own = not a["own"] and (RUN_LOCK.locked() or now < ALERT["mine_until"] or named)
    secs = f"{a['for_s']:.0f} s"
    for what, since, value in npu_alert_step(ALERT["npu"], now, float(util), own, a["above"], a["below"], a["for_s"]):
        if what == "above_start":
            ALERT["above_row"] = alarm_open("npu_above", since, a["above"], value)
            alert_tell(f"Tiiny: NPU above {a['above']:.0f}% for {secs}",
                       f"The NPU has been above {a['above']:.0f}% since {alert_clock(since)} (now {value:.0f}%).")
        elif what == "above_end":
            alarm_close(ALERT["above_row"], now)
            ALERT["above_row"] = None
        elif what == "below":
            alarm_open("npu_below", since, a["below"], value, end=now)
            alert_tell(f"Tiiny: NPU below {a['below']:.0f}% for {secs}",
                       f"The NPU went quiet at {alert_clock(since)} (now {value:.0f}%).")
    if ALERT["above_row"] is not None and util > (ALERT["above_row"].get("peak") or 0):
        ALERT["above_row"]["peak"] = round(float(util), 1)
    return s
