"""Tiiny Remote NAS agent, part: The Tiiny's temperatures over SSH.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# --- The Tiiny's temperatures (agent 2.1): read over SSH with the agent's own key, which the Tiiny only lets print them ---
# The Tiiny's web services don't hand out its temperature sensors, but any user on it can read them. The agent makes its own
# key once; you add it to the Tiiny once (Automate → Connectors → Set up temperatures), limited there to one command that
# prints the sensors: the key can't open a shell, forward ports or run anything else. The AI module's own sensor isn't read:
# its vendor library is what the Tiiny uses to reset a stuck NPU, so polling it could make things worse.
SSH_DIR = os.path.join(DATA, "ssh")
SSH_KEY = os.path.join(SSH_DIR, "id_ed25519")
SSH_HOSTS = os.path.join(SSH_DIR, "known_hosts")
SSH_PORT = 3588
TEMP_EVERY_S = 60
# While the NPU works, the temperature moves within seconds: read every 15 s then (2.9.20; 20 s since 2.9.16), a
# minute when idle. The NPU's load for the alerts is read at the same pace (alert_tick).
TEMP_BUSY_S = 15
TEMP_BUSY = {"until": 0.0}  # the app said the NPU is busy (GET /temps?busy=1): fast until then


def temp_pause():
    """Seconds until the next reading: 15 while the NPU is busy (the app said so in the last 90 s, a job of the agent's
    runs, or the agent's own last status reading of the last two minutes shows 10% or more), else 60."""
    now = time.time()
    if now < TEMP_BUSY["until"] or RUN_LOCK.locked():
        return TEMP_BUSY_S
    try:
        if now - ALERT["util_at"] < 120 and ALERT["util"] is not None and ALERT["util"] >= 10:
            return TEMP_BUSY_S
    except Exception:  # noqa: BLE001
        pass
    try:
        rows = TELEMETRY.get("rows") or []
        last = rows[-1] if rows else None
        if last and now - last[0] < 120 and isinstance(last[2], (int, float)) and last[2] >= 10:
            return TEMP_BUSY_S
    except Exception:  # noqa: BLE001
        pass
    return TEMP_EVERY_S


TEMP_KEEP_S = 24 * 3600
# What the key may do on the Tiiny: one line per sensor, "chip device label millidegrees".
TEMP_COMMAND = ("for f in /sys/class/hwmon/hwmon*/temp*_input; do d=${f%/*}; printf '%s %s %s %s\\n' "
                "$(cat $d/name) $(basename $(readlink -f $d/device)) "
                "$(cat ${f%_input}_label 2>/dev/null || echo ${f##*/}) $(cat $f); done")
# The board's two lm75 sensors have no label of their own; these are the names the Tiiny's own sensors tool gives them.
LM75 = {"5-0049": "Board", "5-0048": "CPU_board"}
TEMPS = {"state": "starting", "why": "", "now": {}, "at": 0, "hist": []}  # hist: [time, hottest], every 5 minutes
HOT_C = 80    # from here a job waits before it starts (the Tiiny slows itself down when hot, and faults seem likelier)
COOL_C = 72   # ... until the hottest sensor is back under this
COOL_MAX_S = 20 * 60
COOL_POLL_S = 30
JOB_HEAT = {"max": None}  # the hottest reading while a job runs (None: no job, or no reading)


def hottest():
    """The hottest sensor now (°C), or None without a fresh reading."""
    if TEMPS["state"] != "ready" or not TEMPS["now"] or time.time() - TEMPS["at"] > 3 * TEMP_EVERY_S:
        return None
    return max(TEMPS["now"].values())


def cool_down(jid, say):
    """Before a job: when the Tiiny is hot, waits until it has cooled (at most 20 minutes). Returns the seconds waited."""
    t = hottest()
    if t is None or t < HOT_C:
        return 0
    start = time.time()
    log(f"Job {jid}: the Tiiny is at {t:.0f} °C, waiting for it to cool below {COOL_C} °C")
    while time.time() - start < COOL_MAX_S:
        check_stop(jid, step_ok=False)
        now = hottest()
        if now is None or now < COOL_C:
            break
        say(f"the Tiiny is hot ({now:.0f} °C): waiting for it to cool")
        time.sleep(COOL_POLL_S)
    return int(time.time() - start)


def ssh_key():
    """The agent's public key, made on first use (kept in /data/ssh; the private part never leaves the NAS)."""
    os.makedirs(SSH_DIR, mode=0o700, exist_ok=True)
    if not os.path.exists(SSH_KEY):
        subprocess.run(["ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-C", "tiiny-remote-nas-temperatures", "-f", SSH_KEY],
                       check=True, capture_output=True, timeout=30)
        log("Made the agent's own key for reading the Tiiny's temperatures.")
    with open(SSH_KEY + ".pub") as f:
        return f.read().strip()


def temp_line():
    """The line for the Tiiny's ~/.ssh/authorized_keys: the key, allowed only the sensor command."""
    return 'command="%s",restrict %s' % (TEMP_COMMAND.replace('"', '\\"'), ssh_key())


def tiiny_host():
    """The Tiiny's address as the app sent it (the normal app's setup first)."""
    cs = configs()
    for app in sorted(cs, key=lambda a: (a != "normal", a)):
        url = ((cs[app] or {}).get("tiiny", {}) or {}).get("url", "").strip()
        if url:
            host = urllib.parse.urlsplit(url if "://" in url else "http://" + url).hostname
            if host:
                return host
    return ""


def parse_temps(text):
    """{name: °C} from the sensor command's lines; sensors that aren't wired (0 °C) and odd lines are left out."""
    out = {}
    for line in text.splitlines():
        parts = line.split()
        if len(parts) < 4:
            continue
        chip, dev, value = parts[0], parts[1], parts[-1]
        label = "_".join(parts[2:-1])
        try:
            c = int(value) / 1000
        except ValueError:
            continue
        if not -40 < c < 150 or c == 0:
            continue
        if chip == "lm75":
            label = LM75.get(dev, "Board_" + dev)
        elif re.fullmatch(r"temp\d+(_input)?", label):
            label = chip + "_" + label.replace("_input", "")
        name = re.sub(r"[^A-Za-z0-9_+-]", "", label)[:24] or "sensor"
        while name in out:
            name += "+"
        out[name] = round(c, 1)
    return out


SSH_KEX = {}  # the key exchange the Tiiny's SSH agreed to, read once (agent 2.7.0)

# One SSH connection kept open (2.7.6): each minute's reading is a new channel on it, not a new login, so the Tiiny's
# journal no longer gets a login every minute (787 in 13 hours on 6 Dec). The connection runs nothing itself (-N); a
# reading still runs only the one command the key is allowed. In the container, not on /data (a NAS share may not
# take sockets). If it's gone (the Tiiny restarted), the next reading opens it again; if that fails, a plain login.
SSH_MUX = "/tmp/tiiny-ssh-mux"
SSH_MASTER = {"proc": None, "host": "", "at": 0.0}
# At most an hour on one connection: a key taken off the Tiiny stops the readings within the hour (an open connection
# outlives it), and the Tiiny's journal gets one login an hour instead of one a minute.
SSH_MASTER_MAX_S = 3600
SSH_MASTER_LOCK = threading.Lock()


def ssh_base(host, log_level="ERROR"):
    return ["ssh", "-p", str(SSH_PORT), "-i", SSH_KEY, "-o", "IdentitiesOnly=yes", "-o", "BatchMode=yes",
            "-o", "ConnectTimeout=6", "-o", "StrictHostKeyChecking=accept-new", "-o", "UserKnownHostsFile=" + SSH_HOSTS,
            "-o", "LogLevel=" + log_level]


def ssh_master_stop():
    p = SSH_MASTER["proc"]
    if p is not None:
        if p.poll() is None:
            p.terminate()
            try:
                p.wait(5)
            except subprocess.TimeoutExpired:
                p.kill()
                p.wait(5)
    SSH_MASTER.update(proc=None, host="", at=0.0)
    try:
        os.remove(SSH_MUX)
    except OSError:
        pass


def ssh_master(host):
    """The kept-open connection to [host], opened if needed; False if it can't be (the reading logs in plainly)."""
    with SSH_MASTER_LOCK:
        p = SSH_MASTER["proc"]
        if p is not None and p.poll() is None and SSH_MASTER["host"] == host and os.path.exists(SSH_MUX) \
                and time.time() - SSH_MASTER["at"] < SSH_MASTER_MAX_S:
            return True
        ssh_master_stop()
        p = subprocess.Popen(ssh_base(host) + ["-M", "-N", "-o", "ControlPath=" + SSH_MUX, "-o", "ControlPersist=no",
                                               "-o", "ServerAliveInterval=30", "-o", "ServerAliveCountMax=3", "tiiny@" + host],
                             stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        SSH_MASTER.update(proc=p, host=host, at=time.time())
        until = time.time() + 10
        while time.time() < until and p.poll() is None and not os.path.exists(SSH_MUX):
            time.sleep(0.2)
        if p.poll() is None and os.path.exists(SSH_MUX):
            return True
        ssh_master_stop()
        return False


def read_temps():
    """One reading; raises RuntimeError with a plain reason."""
    host = tiiny_host()
    if not host:
        raise RuntimeError("The app hasn't sent the Tiiny's address yet.")
    ssh_key()
    # The first reading logs in plainly, with the key exchange noted; then over the kept-open connection.
    # Not while the key isn't allowed yet or the Tiiny's identity changed: that would be two refused logins a minute.
    mux = bool(SSH_KEX) and TEMPS["state"] not in ("needs-key",) and "identity changed" not in TEMPS.get("why", "") \
        and ssh_master(host)
    cmd = ssh_base(host, "ERROR" if SSH_KEX else "DEBUG1") + \
        (["-o", "ControlMaster=no", "-o", "ControlPath=" + SSH_MUX] if mux else []) + ["-T", "tiiny@" + host]
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=20, stdin=subprocess.DEVNULL)
    except subprocess.TimeoutExpired:
        if mux:
            # The kept-open connection hangs (the Tiiny switched off without closing it): closed, opened again next time.
            with SSH_MASTER_LOCK:
                ssh_master_stop()
        raise RuntimeError("The Tiiny didn't answer in time.")
    except FileNotFoundError:
        raise RuntimeError("This agent image has no SSH: update it (Set up NAS, step 5).")
    lines = (r.stderr or "").splitlines()
    if not SSH_KEX:
        kex = next((l.split("kex: algorithm:", 1)[1].strip() for l in lines if "kex: algorithm:" in l), "")
        if kex:
            SSH_KEX["kex"] = kex
            log(f"Encryption: the Tiiny's SSH (temperatures) uses the key exchange {kex}"
                + (" (quantum-safe)" if "mlkem" in kex or "sntrup" in kex else " (classical)"))
    err = "\n".join(l for l in lines if not l.startswith("debug")).strip()
    if "Permission denied" in err:
        raise RuntimeError("needs-key")
    if "REMOTE HOST IDENTIFICATION HAS CHANGED" in err:
        raise RuntimeError("The Tiiny's identity changed (a reset or update?). If that's expected, delete "
                           "/data/ssh/known_hosts on the NAS and restart the agent.")
    if r.returncode != 0 and not r.stdout:
        if mux:
            # The kept-open connection broke (the Tiiny restarted, say): closed; the next minute opens it again.
            with SSH_MASTER_LOCK:
                ssh_master_stop()
        raise RuntimeError("The Tiiny can't be reached for this (port %d): %s" % (SSH_PORT, err[:200] or "no answer"))
    temps = parse_temps(r.stdout)
    if not temps:
        # Said with its likely cause (2.9.12): the limited key line runs the sensor command whatever is asked; a key
        # added without that limit logs in to a plain shell, which lists nothing, and could do anything on the Tiiny.
        raise RuntimeError("The Tiiny let the agent's key in but listed no temperatures. Check the key's line on the Tiiny: it must "
                           "begin with command=\"…\",restrict (the line the app shares). If it was added without that, remove it "
                           "and add the app's line: without the limit this key isn't confined to reading temperatures.")
    return temps


def temps_tick():
    try:
        now = read_temps()
    except RuntimeError as e:
        why = str(e)
        state = "needs-key" if why == "needs-key" else "error"
        # A busy Tiiny misses the odd minute (4 Dec: "not reachable" and "reading 17 sensors" in turn all evening):
        # only three misses in a row count, and are logged; the readings so far stay until they're 5 minutes old.
        TEMPS["fails"] = TEMPS.get("fails", 0) + 1
        if state == "error" and TEMPS["state"] == "ready" and TEMPS["fails"] < 3:
            return
        if TEMPS["state"] != state or TEMPS["why"] != why:
            log("Temperatures: " + ("the Tiiny doesn't know the agent's key yet." if state == "needs-key" else why))
        TEMPS.update(state=state, why="" if state == "needs-key" else why)
        return
    except Exception as e:  # noqa: BLE001 (logged; tried again next minute)
        TEMPS.update(state="error", why=str(e)[:200])
        return
    t = int(time.time())
    TEMPS["fails"] = 0
    if TEMPS["state"] != "ready":
        log(f"Temperatures: reading {len(now)} sensors on the Tiiny.")
    if JOB_HEAT["max"] is not None or RUN_LOCK.locked():
        JOB_HEAT["max"] = max(JOB_HEAT["max"] or 0, max(now.values()))
    hist = [h for h in TEMPS["hist"] if h[0] > t - TEMP_KEEP_S]
    if not hist or t - hist[-1][0] >= 300:
        hist.append([t, max(now.values())])
    TEMPS.update(state="ready", why="", now=now, at=t, hist=hist)


def temps_loop():
    while True:
        # A failure is logged and the next round tries again: the loop must never die.
        try:
            if tiiny_host():
                temps_tick()
            else:
                # No Tiiny any more: the kept-open connection is closed (and its process reaped).
                with SSH_MASTER_LOCK:
                    if SSH_MASTER["proc"] is not None:
                        ssh_master_stop()
        except Exception as e:
            log(f"Temperatures: {e}")
        # The alerts (2.9.20), at the same pace: heat from the reading just made, the NPU's load from its status.
        seen = None
        try:
            seen = alert_tick()
        except Exception as e:  # noqa: BLE001 (said once per kind of failure; the next round tries again)
            if ALERT.get("why") != str(e)[:120]:
                ALERT["why"] = str(e)[:120]
                log(f"Alerts: {str(e)[:200]}")
        # The graph's row at the same pace (2.9.21): every 15 s while the NPU is busy, once a minute otherwise.
        try:
            telemetry_round(status=seen)
        except Exception as e:  # noqa: BLE001 (the watcher's loop asks again within the minute)
            log(f"Telemetry: {e}")
        # In steps of 5 s, so a Tiiny that starts working is read sooner than the minute just begun.
        waited = 0
        while waited < temp_pause():
            time.sleep(5)
            waited += 5


def public_temps():
    out = {"state": TEMPS["state"], "why": TEMPS["why"], "temps": TEMPS["now"], "at": TEMPS["at"],
           "port": SSH_PORT, "host": tiiny_host()}
    if TEMPS["state"] != "ready" or time.time() - TEMPS["at"] > 5 * TEMP_EVERY_S:
        out["temps"] = {}
    try:
        out["line"] = temp_line()
    except Exception as e:  # noqa: BLE001
        out["line"] = ""
        out["why"] = out["why"] or "The agent couldn't make its key: " + str(e)[:200]
    return out
