"""Tiiny Remote NAS agent, part: The encrypted link to the app.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- encrypted link and backups ----------

TLS_DIR = os.path.join(DATA, "tls")
HTTPS_ONLY_F = os.path.join(TLS_DIR, "https-only")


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
