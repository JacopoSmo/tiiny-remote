"""Tiiny Remote NAS agent, part: Alerts: heat, and the NPU's load above or below a mark.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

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
