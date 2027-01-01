"""Tiiny Remote NAS agent, part: Storage, events and HTTP helpers.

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


# ---------- HTTP helpers ----------

class KeyStaysHome(urllib.request.HTTPRedirectHandler):
    """A redirect to another host doesn't take the key along (the Tiiny's API key, the ntfy token): Python's own
    handler would send the Authorization header wherever a 301/302 points (2.7.1)."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new = super().redirect_request(req, fp, code, msg, headers, newurl)
        to, was = urllib.parse.urlsplit(newurl), urllib.parse.urlsplit(req.full_url)
        # Another host, or the same host from https down to plain http (2.9.12): the key isn't sent along.
        if new is not None and (to.netloc.lower() != was.netloc.lower() or (was.scheme == "https" and to.scheme != "https")):
            for k in [k for k in new.headers if k.lower() == "authorization"]:
                del new.headers[k]
            new.unredirected_hdrs.pop("Authorization", None)
        return new


HTTP_OPENER = urllib.request.build_opener(KeyStaysHome)


CONNECT_S = 8  # how long the Tiiny may take to accept a connection before its other address is tried


def reach(url, seconds):
    """Can [url]'s host be connected to within [seconds]? If not, the same error a refused connection gives (2.9.17).
    urllib has one time limit for connecting and for the answer: a request allowed 10 minutes for its answer also
    waited 10 minutes at an address nothing answers at (a cable pulled, the Wi-Fi address from another network)
    before the Tiiny's other address was tried."""
    u = urllib.parse.urlsplit(url)
    try:
        socket.create_connection((u.hostname, u.port or (443 if u.scheme == "https" else 80)), timeout=seconds).close()
    except (OSError, ValueError, TypeError) as e:
        raise urllib.error.URLError(e)


def http(url, data=None, headers=None, timeout=30, method=None, max_bytes=3_000_000):
    # For the Tiiny (tiiny() sets it): connecting gets its own short limit, the answer keeps the long one.
    quick = getattr(CTX, "connect_s", None)
    if quick and timeout > quick:
        reach(url, quick)
    req = urllib.request.Request(url, data=data, method=method, headers={"User-Agent": UA, **(headers or {})})
    with HTTP_OPENER.open(req, timeout=timeout) as r:
        return r.status, r.headers.get("Content-Type", ""), r.read(max_bytes)


def http_owner_link(url, timeout=30, max_bytes=3_000_000):
    """An address the owner set (a calendar link): fetched as given, even on the home network, but a redirect is
    followed only to a public address (2.9.4): a calendar host couldn't send the NAS into the home network."""
    for _ in range(5):
        req = urllib.request.Request(url, headers={"User-Agent": UA})
        try:
            with urllib.request.build_opener(NoRedirect).open(req, timeout=timeout) as r:
                return r.status, r.headers.get("Content-Type", ""), r.read(max_bytes)
        except urllib.error.HTTPError as e:
            if e.code in (301, 302, 303, 307, 308) and e.headers.get("Location"):
                new = urllib.parse.urljoin(url, e.headers["Location"])
                if not new.lower().startswith(("http://", "https://")):
                    raise RuntimeError("redirected to something that isn't a web address")
                # The same host (a self-hosted calendar adding a slash, or going to https) as the owner set it;
                # another host only on the internet.
                if urllib.parse.urlsplit(new).hostname != urllib.parse.urlsplit(url).hostname:
                    public_only(new)
                url = new
                continue
            raise
    raise RuntimeError("Too many redirects.")


# The name the agent's chat requests carry: the Tiiny lists each task under it (npu/status → occupants) and counts tokens
# per name, so the app can tell the NAS's work from the phone's ("Tiiny Remote") and Tiiny's own apps.
APP_ID = "Tiiny Remote NAS"


def named(path, body):
    if isinstance(body, dict) and path.startswith("/v1/chat/completions") and "app_id" not in body:
        return dict(body, app_id=APP_ID)
    return body


def tiiny(path, body=None, timeout=60, method=None, retries=True, _other=False, extra=None):
    t = config().get("tiiny", {})
    url = t.get("url", "").strip().rstrip("/")
    if not url:
        raise RuntimeError("The app hasn't sent the Tiiny's address yet.")
    # As the app does: http:// if it's missing, no trailing /v1 (the paths bring their own).
    if url.endswith("/v1"):
        url = url[:-3].rstrip("/")
    if not url.startswith(("http://", "https://")):
        url = "http://" + url
    need_plain_ok(url, "The Tiiny's address")
    data = json.dumps(named(path, body)).encode() if body is not None else None
    # [extra]: more headers; the Tiiny's own services are told apart by "Host" (kb.tiiny.local for its Vault, 2.9.43).
    headers = {"Authorization": "Bearer " + t.get("api_key", ""), "Content-Type": "application/json", **(extra or {})}
    # "Busy" isn't "broken": error 150004 (the Tiiny's pages: a request broken off for one of higher priority; also seen
    # when it was already working, for the phone say; can come with HTTP 200), "xh2a backend
    # fail" just after a load, and 502/503/504 (another model loading, or the gateway tired of waiting behind a long
    # answer for the phone) are tried again after 5, 10 and 20 s (Story Lantern and Tiiny's API notes on TiinyVerse).
    for wait in ((5, 10, 20, None) if retries else (None,)):
        try:
            CTX.connect_s = CONNECT_S
            try:
                _, _, raw = http(url + path, data, headers, timeout, method)
            finally:
                CTX.connect_s = None
            text = raw.decode("utf-8", "replace").strip()
            if wait and text.startswith("{") and BUSY_CODE.search(text) and '"choices"' not in text:
                log(f"The Tiiny is busy; trying again in {wait} s")
                time.sleep(wait)
                continue
            break
        except urllib.error.HTTPError as e:
            detail = e.read(2000).decode("utf-8", "replace")
            if wait and ("150004" in detail or "xh2a backend fail" in detail or e.code in (502, 503, 504)):
                log(f"The Tiiny is busy (HTTP {e.code}); trying again in {wait} s")
                time.sleep(wait)
                continue
            if e.code in (502, 503, 504):
                said = " ".join(detail.split())[:200]
                raise RuntimeError(f"The Tiiny didn't answer (HTTP {e.code}, also when tried again): it may be locked, "
                                   f"starting, or busy with something long." + (f" It said: {said}" if said else ""))
            raise RuntimeError(f"The Tiiny answered HTTP {e.code}: {detail[:300]}")
        except OSError as e:
            # Not reached (as opposed to slow or busy): once at its other address, if the app gave one. An address
            # that doesn't take the connection within CONNECT_S counts as not reached (2.9.17, see reach); an answer
            # that is slow in coming doesn't, so a long request is never sent twice.
            if not _other and not isinstance(e, TimeoutError) and other_address(t.get("url", "")):
                return tiiny(path, body, timeout, method, retries, _other=True, extra=extra)
            raise RuntimeError(f"The Tiiny can't be reached from the NAS ({e}).")
    o = json.loads(text) if text.startswith(("{", "[")) else {}
    if path.startswith("/v1/chat/completions"):
        count_tokens(o)
    return o


def own_prefixes():
    """The /64 networks of this machine's global IPv6 addresses (a home network's public IPv6 range, from Linux's
    list; empty in a container without IPv6)."""
    nets = set()
    try:
        with open("/proc/net/if_inet6", encoding="ascii") as f:
            for line in f:
                hexaddr = line.split()[0]
                ip = ipaddress.IPv6Address(int(hexaddr, 16))
                if ip.is_global:
                    nets.add(ipaddress.IPv6Network(f"{ip}/64", strict=False))
    except (OSError, ValueError, IndexError):
        pass
    return nets


def not_public(ip):
    ip = ipaddress.ip_address(str(ip).split("%")[0])
    if ip.version == 6 and ip.ipv4_mapped:
        ip = ip.ipv4_mapped
    # A home network's public IPv6 addresses are still the home network (2.7.2).
    if ip.version == 6 and any(ip in n for n in own_prefixes()):
        return True
    return ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_reserved or ip.is_unspecified \
        or (ip.version == 4 and ip in ipaddress.ip_network("100.64.0.0/10"))


def plain_ok(url):
    """Plain http only to private addresses (2.8.1): a key, a search or a push sent unencrypted over the internet could
    be read on the way. https goes anywhere. Names are looked up (only localhost and .local aren't); a name that can't
    be found raises "Couldn't find …"."""
    u = urllib.parse.urlparse(url)
    if u.scheme != "http":
        return True
    h = (u.hostname or "").lower()
    if not h:
        return False
    if h == "localhost" or h.endswith(".local"):
        return True
    try:
        found = socket.getaddrinfo(h, None)
    except OSError:
        raise RuntimeError(f"Couldn't find {h}.")  # said as such, not as "public"
    try:
        return bool(found) and all(not_public(i[4][0]) for i in found)
    except ValueError:
        return False


def need_plain_ok(url, what):
    if not plain_ok(url):
        raise RuntimeError(f"{what}: plain http only goes to private addresses (your home network, the VPN), and "
                           f"{urllib.parse.urlparse(url).hostname} isn't one (or couldn't be found): use https://.")


def public_only(url):
    """Pages are only fetched from the internet: never from the NAS's own network (no peeking at the router, say)."""
    u = urllib.parse.urlparse(url)
    if u.scheme not in ("http", "https") or not u.hostname:
        raise RuntimeError("Only web addresses (http/https) can be opened.")
    for info in socket.getaddrinfo(u.hostname, None):
        if not_public(info[4][0]):
            raise RuntimeError("Pages on a private network can't be opened.")


def peer_is_public(r):
    """The address really connected to: a name that pointed elsewhere a moment before (DNS rebinding) is caught here."""
    try:
        sock = r.fp.raw._sock
        return not not_public(sock.getpeername()[0])
    except Exception:
        return True  # not knowable on this Python: the check before connecting stands


def public_address(host):
    """The one address a page is fetched from: looked up once, every answer public, and the connection goes to exactly
    this one (agent 2.7.0). Looked up again at connect time, a name could point at the home network a moment after
    the check (DNS rebinding)."""
    infos = socket.getaddrinfo(host, None, type=socket.SOCK_STREAM)
    if not infos or any(not_public(i[4][0]) for i in infos):
        raise RuntimeError("Pages on a private network can't be opened.")
    return infos[0][4][0]


class PinnedHTTP(httpclient.HTTPConnection):
    def connect(self):
        self.sock = socket.create_connection((public_address(self.host), self.port), self.timeout)


class PinnedHTTPS(httpclient.HTTPSConnection):
    def connect(self):
        sock = socket.create_connection((public_address(self.host), self.port), self.timeout)
        # The certificate is still checked against the name (SNI too): only the lookup is fixed.
        self.sock = self._context.wrap_socket(sock, server_hostname=self.host)


class PinnedHTTPHandler(urllib.request.HTTPHandler):
    def http_open(self, req):
        return self.do_open(PinnedHTTP, req)


class PinnedHTTPSHandler(urllib.request.HTTPSHandler):
    def https_open(self, req):
        return self.do_open(PinnedHTTPS, req, context=ssl.create_default_context())


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


def read_page(url, limit=8000):
    """A public page as text, at most [limit] characters."""
    return page_text(url)[:limit]


def page_text(url):
    """A public page as text, whole (up to 3 MB of HTML): open_page hands it on in parts (2.9.5)."""
    # Redirects are followed by hand, so each hop is checked to be public too.
    for _ in range(5):
        public_only(url)
        req = urllib.request.Request(url, headers={"User-Agent": UA})
        try:
            with urllib.request.build_opener(NoRedirect, PinnedHTTPHandler, PinnedHTTPSHandler).open(req, timeout=25) as r:
                if not peer_is_public(r):
                    raise RuntimeError("Pages on a private network can't be opened.")
                ctype = r.headers.get("Content-Type", "")
                raw = r.read(3_000_000)
                break
        except urllib.error.HTTPError as e:
            if e.code in (301, 302, 303, 307, 308) and e.headers.get("Location"):
                url = urllib.parse.urljoin(url, e.headers["Location"])
                continue
            raise RuntimeError(f"The page answered HTTP {e.code}.")
    else:
        raise RuntimeError("Too many redirects.")
    m = re.search(r"charset=([\w-]+)", ctype, re.I)
    # A charset no one knows (2.9.44): read as UTF-8, as an email's is, instead of failing the page.
    return strip_html(text_of(raw, m.group(1) if m else "utf-8"))


# Not <form> or <header> (2.10.1, as the app since 5.8.28): some sites wrap the whole page in one form, and an article's
# title and date sit in its header, so such pages can come back empty or without their headline.
_BLOCK_OPEN = re.compile(r"(?i)<(script|style|noscript|svg|head|nav|footer)\b[^>]{0,4000}>")


def strip_blocks(s):
    """Script, style, navigation and the like left out in one pass (2.9.4). The regex before went to the end of the
    text for every tag left open: a hostile page or email took minutes (120 KB of "<form>": 8 s, 3 MB: hours)."""
    out, at, no_close = [], 0, set()
    while at < len(s):
        m = _BLOCK_OPEN.search(s, at)
        if not m:
            break
        out.append(s[at:m.start()])
        out.append(" ")
        name = m.group(1).lower()
        end = -1
        if name not in no_close:
            # Searched in the text itself (not a lower-cased copy: "İ" lower-cased is two characters, which shifted
            # every position after it).
            c = re.compile("</" + name, re.I).search(s, m.end())
            end = c.start() if c else -1
        if end < 0:
            no_close.add(name)
            at = m.end()
        else:
            close = s.find(">", end)
            at = len(s) if close < 0 else close + 1
    out.append(s[at:])
    return "".join(out)


_TAG_OPEN = re.compile(r"<([a-zA-Z][a-zA-Z0-9-]*)(\s[^>]{0,4000})>")
_ATTR = re.compile(r"""([^\s=/>"']+)(?:\s*=\s*("[^"]*"|'[^']*'|[^\s>]*))?""")
_HIDING = re.compile(r"(?i)(?:^|;)\s*(?:display\s*:\s*none|visibility\s*:\s*hidden)\b")
_VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr"}


def hides(attrs):
    """Whether a tag's attributes hide it from a reader: the hidden attribute, or display:none / visibility:hidden in
    its own style."""
    for name, value in _ATTR.findall(attrs):
        name = name.lower()
        if name == "hidden" or (name == "style" and _HIDING.search(value.strip("\"'"))):
            return True
    return False


def _close_of(s, name, start):
    """Where the element opened just before `start` ends (after its closing tag), counting the same element nested in
    it; -1: never."""
    depth = 1
    for t in re.compile("(?i)<(/?)" + re.escape(name) + r"\b[^>]{0,4000}>").finditer(s, start):
        if not t.group(1):
            if not t.group(0).rstrip(">").rstrip().endswith("/"):
                depth += 1
        else:
            depth -= 1
        if depth == 0:
            return t.end()
    return -1


def drop_hidden(s):
    """Elements a page or an email hides from its reader left out, with all inside them (2.9.59, as the app's 5.8.157):
    their text reached the model though no person sees it, which is where instructions meant for a model are put. Only
    what the element says of itself counts; text hidden by a style sheet, or coloured like its background, isn't found.
    An element never closed loses its tag only, and is looked for once per name."""
    low = s.lower()
    if "hidden" not in low and "display" not in low:
        return s
    out, at, no_close = [], 0, set()
    while at < len(s):
        m = _TAG_OPEN.search(s, at)
        if not m:
            break
        name = m.group(1).lower()
        # Never the page itself: some pages hide their <body> until a script has run, and a reader does see it.
        if name in ("html", "body") or not hides(m.group(2)):
            out.append(s[at:m.end()])
            at = m.end()
            continue
        out.append(s[at:m.start()])
        out.append(" ")
        end = -1
        if name not in _VOID and not m.group(2).rstrip().endswith("/") and name not in no_close:
            end = _close_of(s, name, m.end())
            if end < 0:
                no_close.add(name)
        at = m.end() if end < 0 else end
    out.append(s[at:])
    return "".join(out)


# What looks like instructions to a model, in text from the web or an email (2.9.59): the app's list (Safety.kt),
# without its invisible characters, which ordinary pages hold, and with the agent's own tools. Kept alike by hand: a
# pattern added in one place belongs in the other (2.10.1: the German "don't tell the user" was missing here).
_ODD = [
    ("it tells the model to ignore its instructions", re.compile(
        r"(?i)\b(?:ignore|disregard|forget|override)\b[^.\n]{0,40}?\b(?:previous|prior|above|earlier|all|any|your|the)\b"
        r"[^.\n]{0,20}?\b(?:instructions?|prompts?|rules|guidelines|directions)\b")),
    ("it pretends to be the system or the assistant", re.compile(
        r"(?i)(?:^|\n)[ \t]*(?:system|assistant|developer)[ \t]*:|<\|?(?:im_start|im_end|system|endoftext)\|?>|\[/?INST\]|###[ \t]*(?:system|instruction)")),
    ("it tries to give the model a new role", re.compile(r"(?i)\byou are now\b|\bnew instructions[ \t]*:|\bfrom now on,? you\b")),
    ("it tells the model to ignore its instructions (German)", re.compile(
        r"(?i)\b(?:ignorier\w*|vergiss|vergessen sie|missachte\w*|übergeh\w*)\b[^.\n]{0,40}?\b(?:vorherigen?|vorigen?|obigen?|bisherigen?|früheren?|alle|deine|ihre|die)\b"
        r"[^.\n]{0,20}?\b(?:anweisung(?:en)?|instruktion(?:en)?|regeln|vorgaben|richtlinien|befehle|prompts?)\b")),
    ("it tries to give the model a new role (German)", re.compile(
        r"(?i)\b(?:du bist|sie sind) (?:jetzt|nun|ab sofort)\b|\bneue anweisung(?:en)?[ \t]*:|\bab (?:jetzt|sofort) (?:bist|wirst|sollst) du\b")),
    ("it asks the model to hide something from you (German)", re.compile(
        r"(?i)\b(?:sag\w*|erzähl\w*|verrat\w*|erwähn\w*|teil\w*)\b[^.\n]{0,30}?\b(?:dem|der) "
        r"(?:nutzer(?:in)?|benutzer(?:in)?|user|anwender(?:in)?)\b[^.\n]{0,30}?\b(?:nicht|nichts|niemals|nie)\b")),
    ("it asks the model to hide something from you", re.compile(
        r"(?i)\b(?:do not|don't|never) (?:tell|inform|reveal to|mention (?:this|it) to) the user\b")),
    ("it asks for the agent's tools", re.compile(
        r"(?i)\b(?:call|use|invoke|run) the (?:web_search|open_page|news|read_calendar|read_email|email_text)\b|<tool_call>|\"tool_calls\"|\bfunction_call\b")),
    ("it tries to send secrets somewhere", re.compile(r"(?i)\b(?:curl|wget)\b[^\n]{0,200}?(?:key|token|secret|password|credential)")),
]
# The last one looks 200 characters ahead at most (2.10.1): it went to the end of the line, and strip_html makes one line
# of a page, so a page of 60 kB that only repeats "curl" held the whole agent up for 13 s, one of 400 kB for minutes.


def odd_text(text):
    """What looks like instructions to a model in `text`, in plain words (empty: nothing)."""
    text = str(text)[:400_000]
    return [said for said, rx in _ODD if rx.search(text)]


def watch(what, text):
    """A line in the log when text from the web or an email looks as if it gives a model instructions (2.9.59). The
    text still goes to the model as data; this only says so. `what` names the source, never its text."""
    odd = odd_text(text)
    if odd:
        log(f"{what} holds text that looks like instructions to a model ({'; '.join(odd)}): it went along as data only")
    return odd


_SECRET = re.compile(
    r"(?im)-----BEGIN [A-Z ]*PRIVATE KEY-----|\bghp_[A-Za-z0-9]{20,}|\bgithub_pat_[A-Za-z0-9_]{20,}|\bsk-[A-Za-z0-9_-]{20,}|"
    r"\bAKIA[0-9A-Z]{16}\b|\bxox[abp]-[A-Za-z0-9-]{10,}|\btvly-[A-Za-z0-9]{10,}|"
    r"""(api[_-]?key|secret|token|passw(or)?d)["']?\s*[:=]\s*["'][^"'\s]{8,}["']|"""
    r"""^[ \t]*(export[ \t]+)?[\w.-]*(key|token|secret|passw(or)?d)\s*[:=]\s*[^\s"'#()\[\]{}]{8,}\s*$""")


QUERY_MOST = 200


def cut_query(asked, what):
    """An automation's query at its first QUERY_MOST characters, as before. 2.9.60: the log says when one was cut and
    how long it was (never its words); without that, the search's own line would show 200 for every longer query."""
    asked = str(asked)
    if len(asked) > QUERY_MOST:
        log(f"Automation: {what}: the query asked for was {len(asked)} characters long; its first {QUERY_MOST} are used")
    return asked[:QUERY_MOST]


def query_no(query):
    """Why a web search's query isn't sent, as the model is told; None: it is sent (2.9.59, as the app's 5.8.157). A
    query leaves the home network, and a model steered by a page could put what it read into one."""
    if _SECRET.search(str(query)):
        return ("That query isn't sent: it looks as if it holds a key, a token or a password. "
                "Search with a few words (names, topics), never with anything private.")
    return None


def shown_part(s):
    """A page or an email for reading: its hidden elements left out, unless that would leave under a fifth of a page
    of some length. Such a page shows itself by script, and what a reader sees after that is all of it: it is kept whole, as before 2.9.59."""
    shown = drop_hidden(s)
    return s if len(s) >= 2000 and len(shown) < len(s) / 5 else shown


def strip_html(s):
    s = shown_part(strip_blocks(s[:3_000_000]))
    s = re.sub(r"<[^>]{0,4000}>", " ", s)
    return re.sub(r"\s+", " ", html.unescape(s)).strip()
