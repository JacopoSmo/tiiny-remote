"""Tiiny Remote NAS agent, part: Temperatures over SSH, the encrypted link and backups.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- encrypted link and backups ----------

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


TLS_DIR = os.path.join(DATA, "tls")
HTTPS_ONLY_F = os.path.join(TLS_DIR, "https-only")
BACKUP_NAME = re.compile(r"[A-Za-z0-9._-]{1,80}")
BACKUP_MAX = 20 * 1024 ** 3   # 20 GB
BACKUP_KEEP = 5               # per app, the newest


# Quantum-safe key exchange (agent 2.7.0): X25519MLKEM768 (ML-KEM-768 with X25519), which OpenSSL 3.5 and newer offer
# and prefer by themselves. Python 3.12 can't say which key exchange a connection used, so a probe connects with
# ML-KEM alone allowed (an OpenSSL setting, in its own process): it only gets through when the other side speaks it.
PQ_GROUP = "X25519MLKEM768"
PQ_PROBE = r"""
import imaplib, socket, ssl, sys
host, port, mode = sys.argv[1], int(sys.argv[2]), sys.argv[3]
# OpenSSL before 3.5 doesn't know the ML-KEM group and ignores the whole setting: then this test would prove nothing.
if ssl.OPENSSL_VERSION_INFO < (3, 5):
    print("old", ssl.OPENSSL_VERSION)
    sys.exit(0)
ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE  # only the key exchange is tested here; nothing is sent
try:
    if mode == "imap":
        m = imaplib.IMAP4(host, port, timeout=10)
        m.starttls(ssl_context=ctx)
        v = m.sock.version()
    elif mode == "imaps":
        m = imaplib.IMAP4_SSL(host, port, ssl_context=ctx, timeout=10)
        v = m.sock.version()
    else:
        with socket.create_connection((host, port), timeout=10) as s, ctx.wrap_socket(s, server_hostname=host) as t:
            v = t.version()
    print("ok", v)
except ssl.SSLError as e:
    print("tls", e)
except Exception as e:
    print("err", e)
"""


def pq_conf():
    """The OpenSSL setting that allows ML-KEM alone, written whole before any probe reads it."""
    path = os.path.join(TLS_DIR, "pq-only.cnf")
    want = "openssl_conf = c\n[c]\nssl_conf = s\n[s]\nsystem_default = d\n[d]\nGroups = %s\n" % PQ_GROUP
    try:
        with open(path, encoding="utf-8") as f:
            if f.read() == want:
                return path
    except OSError:
        pass
    os.makedirs(TLS_DIR, exist_ok=True)
    tmp = path + ".%d.tmp" % threading.get_ident()
    with open(tmp, "w", encoding="utf-8") as f:
        f.write(want)
    os.replace(tmp, path)
    return path


def pq_probe(host, port, mode="tls"):
    """'quantum-safe', 'classical' (encrypted, without ML-KEM) or 'unreachable: …', for one server."""
    def run(pq):
        env = dict(os.environ, OPENSSL_CONF=pq_conf()) if pq else {k: v for k, v in os.environ.items() if k != "OPENSSL_CONF"}
        try:
            r = subprocess.run([sys.executable, "-I", "-c", PQ_PROBE, host, str(port), mode], capture_output=True,
                               text=True, timeout=15, env=env)
            return (r.stdout.strip() or r.stderr.strip()[-200:] or "err no answer").split(" ", 1) + [""]
        except Exception as e:
            return ["err", str(e)]
    first = run(True)
    if first[0] == "old":
        return f"not testable here ({first[1].strip()}; the quantum-safe exchange needs OpenSSL 3.5 or newer: update the agent's image)"
    if first[0] == "ok":
        return f"quantum-safe ({PQ_GROUP}, {first[1].strip()})"
    plain = run(False)
    if plain[0] == "ok":
        return f"classical ({plain[1].strip()}): the other side doesn't offer ML-KEM yet"
    return "unreachable: " + (plain[1] or first[1]).strip()[:160]


def tls_report():
    """Each encrypted link of this agent and its key exchange, for the app's Test (GET /tls) and the log."""
    from concurrent.futures import ThreadPoolExecutor, TimeoutError as Late
    # Every probe side by side (each at most 2 × 15 s); what isn't back after 70 s is said so (the app waits 90 s).
    pool = ThreadPoolExecutor(max_workers=12)
    links = [("App ↔ agent (this agent's encrypted link)", pool.submit(pq_probe, "127.0.0.1", PORT))]
    cfg = config()
    for name, url in (("ntfy", cfg.get("ntfy_url", "")), ("SearXNG", cfg.get("searx_url", "")),
                      ("Tiiny API", (cfg.get("tiiny") or {}).get("url", ""))):
        u = urllib.parse.urlparse(str(url or "").strip())
        if not u.hostname:
            continue
        if u.scheme != "https":
            links.append((name, "not encrypted (http): stays on your home network or in the VPN"))
        else:
            links.append((name, pool.submit(pq_probe, u.hostname, u.port or 443)))
    # Two accounts on one server are one link (2.9.12): it was tested and listed twice under the same name.
    servers = {}
    for b in mailboxes():
        try:
            port = int(b.get("port", 993))
        except (TypeError, ValueError):
            links.append((f"Email {b.get('host')}", "not tested: the port isn't a number"))
            continue
        key = (b["host"], port, "imaps" if b.get("ssl", True) else "imap")
        servers[key] = servers.get(key, 0) + 1
    for (host, port, how), n in servers.items():
        links.append((f"Email {host}:{port}" + (f" ({n} accounts)" if n > 1 else ""), pool.submit(pq_probe, host, port, how)))
    links.append(("Web (DuckDuckGo, as the web search uses)", pool.submit(pq_probe, "lite.duckduckgo.com", 443)))
    links.append(("Tiiny over SSH (temperatures)", SSH_KEX.get("kex") and (
        ("quantum-safe (%s)" if "mlkem" in SSH_KEX["kex"] or "sntrup" in SSH_KEX["kex"] else
         "classical (%s): the Tiiny's SSH doesn't offer a post-quantum key exchange") % SSH_KEX["kex"])
        or "not known yet (no temperature read since the start)"))
    deadline = time.time() + 70
    out = []
    try:
        for n, r in links:
            if hasattr(r, "result"):
                try:
                    r = r.result(timeout=max(0.1, deadline - time.time()))
                except Late:
                    r = "not tested: no answer in time"
                except Exception as e:
                    r = f"not tested: {e}"
            out.append({"name": n, "result": r})
    finally:
        pool.shutdown(wait=False)
    # Logged only what changed since the last report: a Test doesn't add ten lines each time.
    for o in out:
        if TLS_SEEN.get(o["name"]) != o["result"]:
            log(f"Encryption: {o['name']}: {o['result']}")
        TLS_SEEN[o["name"]] = o["result"]
    return {"openssl": ssl.OPENSSL_VERSION, "links": out}


TLS_SEEN = {}


def tls_startup_check():
    """Once at start: the OpenSSL version and whether this agent's own link is quantum-safe, in the log."""
    time.sleep(3)
    try:
        log(f"Encryption: {ssl.OPENSSL_VERSION}; the app's link to this agent: {pq_probe('127.0.0.1', PORT)}")
    except Exception as e:
        log(f"Encryption: couldn't test the link ({e})")


def tls_context():
    """The agent's own certificate (made once, kept in /data/tls): the app pins it the first time it connects, so the
    token and the settings (an email password, say) travel encrypted on the home network. None without openssl."""
    os.makedirs(TLS_DIR, exist_ok=True)
    cert, key = os.path.join(TLS_DIR, "cert.pem"), os.path.join(TLS_DIR, "key.pem")
    if not (os.path.exists(cert) and os.path.exists(key)):
        try:
            subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes",
                            "-days", "7300", "-subj", "/CN=Tiiny Remote NAS agent", "-keyout", key, "-out", cert],
                           check=True, capture_output=True, timeout=60)
            os.chmod(key, 0o600)
            log("Made the agent's certificate for the encrypted link (kept in /data/tls).")
        except Exception as e:
            log(f"No encrypted link: the certificate couldn't be made ({e}). Plain HTTP only.")
            return None
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(cert, key)
    # The fingerprint as the app's Test shows it: the same here means the app pinned this agent, not an impostor.
    with open(cert, encoding="ascii") as f:
        fp = hashlib.sha256(ssl.PEM_cert_to_DER_cert(f.read())).hexdigest()
    log("Certificate fingerprint (compare with the app's Test): " + ":".join(fp[i:i + 2] for i in range(0, 16, 2)).upper())
    return ctx


class Server(ThreadingHTTPServer):
    """One port for both: a connection that starts with a TLS greeting is encrypted, any other is plain HTTP (older
    apps, /health). Worked out in the connection's own thread, so a silent client never holds up the others."""
    daemon_threads = True
    tls = None
    # Connections waiting to be taken (2.9.10). Python's default is 5: with a dozen opened at once, the ones beyond it
    # are dropped by the network stack without a word and sent again after 1, 3, 7… seconds (measured: a second's
    # stall with 12 at once). Not what caused the app's "timeout"s (see finish_request), but the same kind of trap.
    request_queue_size = 128
    # At most 64 connections at once (2.9.4): a device on the network opening thousands couldn't use up the NAS's
    # threads and memory any more; beyond that, a new one is closed at once.
    # And at most 16 from one address, so one device can't take all 64 (the app and the health check keep theirs).
    slots = threading.BoundedSemaphore(64)
    per_ip, per_ip_lock, PER_IP = {}, threading.Lock(), 16

    def _take(self, ip):
        with self.per_ip_lock:
            if self.per_ip.get(ip, 0) >= self.PER_IP:
                return False
            if not self.slots.acquire(blocking=False):
                return False
            self.per_ip[ip] = self.per_ip.get(ip, 0) + 1
            return True

    def _give(self, ip):
        with self.per_ip_lock:
            n = self.per_ip.get(ip, 1) - 1
            if n <= 0:
                self.per_ip.pop(ip, None)
            else:
                self.per_ip[ip] = n
        self.slots.release()

    def process_request(self, request, client_address):
        if not self._take(client_address[0]):
            # Said, at most once a minute (2.9.10): a connection turned away looked like a fault of the network.
            if time.time() - getattr(Server, "_refused_said", 0) > 60:
                Server._refused_said = time.time()
                log(f"Too many connections at once ({self.per_ip.get(client_address[0], 0)} from {client_address[0]}): a new one was turned away")
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except Exception:
            self._give(client_address[0])
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self._give(client_address[0])

    def finish_request(self, request, client_address):
        request.settimeout(10)  # the first byte within 10 s: a silent connection holds a slot only briefly
        try:
            first = request.recv(1, socket.MSG_PEEK)
        except OSError:
            return
        request.settimeout(30)
        if first == b"\x16" and self.tls is not None:
            try:
                wrapped = self.tls.wrap_socket(request, server_side=True)
            except Exception:
                return  # not a real TLS greeting, or the client gave up
            # The encrypted connection is closed here, when the answer is out (2.9.10). The server only closes the
            # plain socket it was handed, which the wrapping has emptied; the encrypted one stayed open until Python
            # tidied up, which since 2.9.9 (the timer for slow headers held on to it) could take minutes. The app took
            # the open connection for one it could use again, sent its next request into it, and waited 15 s for an
            # answer nobody was going to give: "timeout", most of all for a request right after another.
            try:
                super().finish_request(wrapped, client_address)
            finally:
                try:
                    wrapped.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
                wrapped.close()
            return
        super().finish_request(request, client_address)

    def handle_error(self, request, client_address):
        # A client that hung up mid-way (the quantum-safe probe closes right after the handshake; a phone that lost
        # Wi-Fi): not worth a traceback in the container's log. Anything else still prints one.
        e = sys.exc_info()[1]
        if isinstance(e, (ConnectionError, ssl.SSLError, socket.timeout, TimeoutError)):
            return
        super().handle_error(request, client_address)


def backup_dir():
    d = os.path.join(DATA, "backups", CTX.app)
    os.makedirs(d, exist_ok=True)
    return d


def backups():
    d = backup_dir()
    out = []
    for n in os.listdir(d):
        if n.endswith(".part"):  # an upload cut off (the agent restarted mid-way): gone after an hour
            try:
                if time.time() - os.stat(os.path.join(d, n)).st_mtime > 3600:
                    os.remove(os.path.join(d, n))
            except OSError:
                pass
        elif n.endswith(".trb"):
            st = os.stat(os.path.join(d, n))
            out.append({"name": n[:-4], "size": st.st_size, "time": int(st.st_mtime)})
    return sorted(out, key=lambda b: b["time"], reverse=True)
