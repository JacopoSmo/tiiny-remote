"""Tiiny Remote NAS agent, part: Sources: search, web pages, email, calendar, feeds.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- sources ----------


SEARX_GAP_S = 4  # between two SearXNG searches: a review's dozen lookups in seconds got the engines to answer with CAPTCHAs
SEARX_PACE = {"last": 0.0}
SEARX_PACE_LOCK = threading.Lock()


def searx_pace():
    """Waits until SEARX_GAP_S have passed since the last SearXNG search (the engines behind it rate-limit bursts)."""
    with SEARX_PACE_LOCK:
        wait = SEARX_PACE["last"] + SEARX_GAP_S - time.time()
        if wait > 0:
            time.sleep(wait)
        SEARX_PACE["last"] = time.time()


# Engines behind SearXNG blocked (CAPTCHA, "too many requests"): after SEARX_STRIKES empty answers in a row, searches
# skip SearXNG for SEARX_REST_S and go straight to the other search; the log says so once, not on every search.
SEARX_STRIKES = 3
SEARX_REST_S = 15 * 60
SEARX_DOWN = {"strikes": 0, "until": 0.0, "said": "", "url": "", "rested": False}
SEARX_DOWN_LOCK = threading.Lock()


def searx_blocked(engines):
    """An empty SearXNG answer with engines that didn't answer: logged when the list changes; rests SearXNG after a few."""
    with SEARX_DOWN_LOCK:
        SEARX_DOWN["strikes"] += 1
        said = ", ".join(engines)
        if said != SEARX_DOWN["said"]:
            SEARX_DOWN["said"] = said
            log("SearXNG gave nothing; engines that didn't answer: " + said)
        if SEARX_DOWN["strikes"] >= SEARX_STRIKES:
            SEARX_DOWN["strikes"] = 0
            SEARX_DOWN["until"] = time.time() + SEARX_REST_S
            SEARX_DOWN["rested"] = True
            log(f"SearXNG's engines keep refusing ({said}): searches skip it for {SEARX_REST_S // 60} min (DuckDuckGo, Google News). "
                "Adding more engines in SearXNG's settings helps (e.g. Brave, Mojeek, Startpage).")


def searx_answered():
    with SEARX_DOWN_LOCK:
        SEARX_DOWN["strikes"] = 0
        SEARX_DOWN["said"] = ""
        if SEARX_DOWN["rested"]:
            SEARX_DOWN["rested"] = False
            log("SearXNG answers again.")


TODAY = {"en": "news today", "de": "Nachrichten heute", "fr": "actualités du jour", "it": "notizie di oggi",
         "es": "noticias de hoy", "pt": "notícias de hoje", "nl": "nieuws vandaag"}
LISTICLE = re.compile(r"(?i)\b(?:top|best|die besten|les meilleurs)\s+\d+\b|^\s*\d+\s+(?:best|top)\b")
HUB = re.compile(r"(?i)^\s*(?:top[- ]?news|latest news|breaking news|news today|today'?s news|aktuelle nachrichten|nachrichten(?: heute)?|"
                 r"schlagzeilen|news|actualités|notizie)\b\s*(?:[-–|:]\s*(?:\S+\s*){1,2})?$")
HUB_PATH = re.compile(r"(?i)/(?:news|nachrichten|aktuell|top-?news|schlagzeilen)$")


def edition():
    """The phone's language and country for headlines ("de", "CH"), as the app sends them (app 5.8.28); none: English, the world."""
    m = re.fullmatch(r"([a-z]{2})-([A-Z]{2})", str(config().get("locale") or ""))
    return (m.group(1), m.group(2)) if m else ("en", "")


def headlines(hits):
    """Headlines only, as the app's WebSearch.headlines: no lists ("Top 10 news sites"), no front pages and portals.
    When that leaves fewer than three, the list as it came."""
    kept = []
    for h in hits:
        path = urllib.parse.urlparse(h[1]).path.rstrip("/")
        if path and not HUB_PATH.search(path) and not LISTICLE.search(h[0]) and not HUB.fullmatch(h[0]):
            kept.append(h)
    return kept if len(kept) >= 3 else hits


def google_link(link):
    """A Google News link as the article's own address where the link carries it (the older form: base64 inside);
    else as it came. Nothing is looked up."""
    m = re.search(r"news\.google\.com/(?:rss/)?articles/([A-Za-z0-9_-]{20,})", link)
    if not m:
        return link
    try:
        raw = base64.urlsafe_b64decode(m.group(1) + "=" * (-len(m.group(1)) % 4)).decode("latin-1")
    except (ValueError, TypeError):
        return link
    u = re.search(r"https?://[\x21-\x7e]+", raw)
    return u.group(0) if u and "." in (urllib.parse.urlparse(u.group(0)).hostname or "") else link


def search(query, news=False, count=8):
    # Headlines without a topic (2.9.9): today's news in the phone's language, from a headline feed where there is one,
    # with lists and front pages left out. (2.9.8 searched for the words "top news", which found pages with those words.)
    top = news and not query.strip()
    # 2.9.60: how long a query is, never its words (as the app's log since 5.8.159): to judge the 200-character limit.
    if not top:
        log(f"web search: a query of {len(query)} characters")
    hl, gl = edition()
    if top:
        query = TODAY.get(hl, TODAY["en"])
        want, count = count, count + 6
    cfg = config()
    # "Only SearXNG" on the phone holds here for every search (2.9.28): until then only headlines kept to it, and a web
    # search or a topic's news still went to Google News and DuckDuckGo when SearXNG had nothing.
    only = cfg.get("search_mode") == "searx"
    # The headline feed first, unless the phone is set to "Only SearXNG" (the app sends its choice from 5.8.28).
    if top and not only:
        try:
            hits = google_news("", want, hl, gl) or (google_news("", want) if gl else [])
            if hits:
                return hits, "Google News"
        except Exception as e:
            log(f"Google News failed ({e})")
    searx = (cfg.get("searx_url") or "").rstrip("/")
    few = []
    with SEARX_DOWN_LOCK:
        if searx != SEARX_DOWN["url"]:
            # Another SearXNG (the app's setting changed): its rest, if any, doesn't carry over.
            SEARX_DOWN.update(url=searx, until=0.0, strikes=0, said="", rested=False)
        if searx and time.time() < SEARX_DOWN["until"]:
            if only:
                # Said (2.9.28): with "Only SearXNG" nothing else is asked, so this search comes back empty.
                log("SearXNG is resting after blocked engines, and \"Only SearXNG\" is set: this search finds nothing")
            searx = ""
    try:
        searx_ok = not searx or plain_ok(searx)
    except RuntimeError:
        searx_ok = True  # not found: the search below fails and falls back by itself
    if searx and not searx_ok:
        log(f"SearXNG skipped: plain http to {urllib.parse.urlparse(searx).hostname}, not a private address (use https://)")
        searx = ""
    if searx:
        try:
            # News: of the day, else of the week; a handful only (2 stray items, say) goes on to Google News.
            for extra in (["&categories=news&time_range=day", "&categories=news&time_range=week"] if news else [""]):
                searx_pace()
                lang = f"&language={hl}-{gl}" if top and gl else ""
                _, _, raw = http(f"{searx}/search?q={urllib.parse.quote(query)}&format=json{extra}{lang}", timeout=15)
                got = json.loads(raw)
                hits = [(r.get("title", ""), r.get("url", ""), r.get("content", "")) for r in got.get("results", [])]
                if not hits and isinstance(got.get("unresponsive_engines"), list) and got["unresponsive_engines"]:
                    names = [" ".join(str(x) for x in e) if isinstance(e, (list, tuple)) else str(e)
                             for e in got["unresponsive_engines"][:6]]
                    searx_blocked(names)
                    break  # one strike per search: the week's news isn't asked of blocked engines too
                elif hits:
                    searx_answered()
                hits = [h for h in hits if h[1].startswith(("http://", "https://"))][:count]
                if top:
                    hits = headlines(hits)[:want]
                if hits and (not news or len(hits) >= 4):
                    return hits, "SearXNG"
                if len(hits) > len(few):
                    few = hits
        except Exception as e:
            log(f"SearXNG failed ({e}); " + ("no other search is asked (\"Only SearXNG\")" if only else "using another search"))
    # A topic's news: Google News next. Headlines were asked of it first above (or not at all: "Only SearXNG").
    if news and not top and not only:
        try:
            hits = google_news(query, count, hl, gl)
            if gl and len(hits) < 3:
                # Fewer than three in the phone's edition: the world's (English) is asked as well, the region's first.
                seen = {h[0].strip().lower() for h in hits} | {h[1] for h in hits}
                hits += [h for h in google_news(query, count) if h[0].strip().lower() not in seen and h[1] not in seen]
                hits = hits[:count]
            if hits:
                return hits, "Google News"
        except Exception as e:
            log(f"Google News failed ({e})")
    if only or (news and few):
        return few, "SearXNG"  # the handful it had; with "Only SearXNG", nothing goes anywhere else (even when it had none)
    q = query + (" news" if news else "")
    _, _, raw = http("https://lite.duckduckgo.com/lite/", urllib.parse.urlencode({"q": q}).encode(), timeout=20)
    page = raw.decode("utf-8", "replace")
    hits = []
    for m in re.finditer(r'<a[^>]+href="([^"]+)"[^>]*class=.result-link.[^>]*>(.*?)</a>', page, re.S):
        href = html.unescape(m.group(1))
        u = re.search(r"[?&]uddg=([^&]+)", href)
        if u:
            href = urllib.parse.unquote(u.group(1))
        if href.startswith(("http://", "https://")):
            hits.append((strip_html(m.group(2)), href, ""))
        if len(hits) >= count:
            break
    return (headlines(hits)[:want] if top else hits), "DuckDuckGo"


def google_news(query, count=8, hl="en", gl=""):
    """Google News' feed for a search, last day; without a query its top stories, in the phone's edition ([hl], [gl])
    or the world's in English. The links are Google's redirects (the article's own address where the link carries it),
    the source is in the title."""
    ed = {"hl": f"{hl}-{gl}", "gl": gl, "ceid": f"{gl}:{hl}"} if gl else {"hl": "en-US", "gl": "US", "ceid": "US:en"}
    if query:
        # A topic's news in the phone's edition too (2.9.12): it was always asked of the US one.
        url = "https://news.google.com/rss/search?" + urllib.parse.urlencode({"q": f"{query} when:1d", **ed})
    else:
        url = "https://news.google.com/rss" + ("" if gl else "/headlines/section/topic/WORLD") + "?" + urllib.parse.urlencode(ed)
    _, _, raw = http(url, timeout=20, max_bytes=2_000_000)
    xml = raw.decode("utf-8", "replace")
    hits = []
    for item in re.findall(r"<item>(.*?)</item>", xml, re.S)[:count]:
        def tag(name):
            m = re.search(rf"<{name}(?:\s[^>]*)?>(.*?)</{name}>", item, re.S)
            return html.unescape(re.sub(r"^\s*<!\[CDATA\[|]]>\s*$", "", m.group(1)).strip()) if m else ""
        title, link = strip_html(tag("title")), google_link(tag("link"))
        if title and link.startswith(("http://", "https://")):
            hits.append((title, link, tag("pubDate")))
    return hits


def hits_text(hits):
    return "\n".join(f"{i + 1}. {t} — {u}\n   {s}" for i, (t, u, s) in enumerate(hits)) or "Nothing found."


def text_of(raw, charset):
    """Bytes as text in the charset an email names; an unknown name (charset=x-bogus) falls back to UTF-8 instead of
    failing the whole run (one stranger's email could otherwise stop every email summary)."""
    try:
        return raw.decode(charset or "utf-8", "replace")
    except LookupError:
        return raw.decode("utf-8", "replace")


def decode(h):
    """A header's text. One whose encoding is broken stays as it was sent (2.10.2); before, it ended the whole summary."""
    out = []
    try:
        for part, enc in email.header.decode_header(h or ""):
            out.append(text_of(part, enc) if isinstance(part, bytes) else part)
    except (email.errors.HeaderParseError, ValueError):
        return str(h)
    return "".join(out)


def mail_text(msg):
    if msg.is_multipart():
        plain = html_part = None
        for p in msg.walk():
            if p.get_content_maintype() == "multipart" or str(p.get("Content-Disposition", "")).startswith("attachment"):
                continue
            if p.get_content_type() == "text/plain" and plain is None:
                plain = p
            elif p.get_content_type() == "text/html" and html_part is None:
                html_part = p
        msg = plain or html_part
        if msg is None:
            return ""
    payload = msg.get_payload(decode=True) or b""
    text = text_of(payload, msg.get_content_charset())
    return strip_html(text) if msg.get_content_type() == "text/html" else text


def mailboxes():
    """Every email account the app sent ("imaps", app 5.5+), else the one of older apps ("imap")."""
    boxes = config().get("imaps")
    if not isinstance(boxes, list):
        boxes = [config().get("imap", {})]
    return [b for b in boxes if isinstance(b, dict) and b.get("host") and b.get("user") and b.get("password")]


MAIL_PINS = os.path.join(DATA, "mail_pins.json")


MAIL_PIN_LOCK = threading.Lock()


def check_mail_pin(key, der):
    """A mail server's certificate ([der]) pinned on first contact; afterwards it must stay the same."""
    if not der:
        raise RuntimeError("the server showed no certificate")
    fp = hashlib.sha256(der).hexdigest()
    # Read, changed and written in one step (2.9.12): two mailboxes pinned at the same moment lost one pin.
    with MAIL_PIN_LOCK:
        try:
            with open(MAIL_PINS) as f:
                pins = json.load(f)
        except (OSError, ValueError):
            pins = {}
        if key not in pins:
            pins[key] = fp
            save(MAIL_PINS, pins)
            log(f"Email: certificate of {key} pinned ({fp[:16]}…)")
            return
    if pins[key] != fp:
        raise RuntimeError(f"the certificate of {key} differs from the pinned one (set up anew? Forget certificate in the app)")


def mail_connect(c):
    """A logged-in, read-only connection to one account's inbox (its certificate checked or pinned first)."""
    if c.get("ssl", True):
        m = imaplib.IMAP4_SSL(c["host"], int(c.get("port", 993)), ssl_context=ssl.create_default_context(), timeout=30)
    elif c.get("pin"):
        # Its own certificate (Proton's Bridge, agent 2.6.7): STARTTLS without the usual check, then the certificate
        # pinned the first time and required to stay the same, before the password is sent.
        m = imaplib.IMAP4(c["host"], int(c.get("port", 143)), timeout=30)
        ctx = ssl.create_default_context()
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        m.starttls(ssl_context=ctx)
        try:
            # A new pin after "Forget certificate" in the app (agent 2.6.7): its count is part of the key.
            check_mail_pin(f"{c['host'].strip().lower()}:{c.get('port', 143)}#{int(c.get('pin_reset', 0))}",
                           m.sock.getpeercert(binary_form=True))
        except Exception:
            m.shutdown()
            raise
    else:
        m = imaplib.IMAP4(c["host"], int(c.get("port", 143)), timeout=30)
        m.starttls(ssl_context=ssl.create_default_context())  # never a password in plain text
    try:
        m.login(c["user"], c["password"])
        m.select("INBOX", readonly=True)  # read-only: nothing is marked as read
    except Exception:
        try:
            m.logout()
        except Exception:
            pass
        raise
    return m


def mail_check(c):
    """The night check (2.9.5): the account logs in and its inbox opens; nothing is read."""
    m = mail_connect(c)
    try:
        m.logout()
    except Exception:
        pass


def fetch_mail(c, since, unread_only, limit):
    """One account's mail since [since]: [(when, msg)], newest first."""
    m = mail_connect(c)
    found = []
    try:
        crit = ["SINCE", (since - dt.timedelta(days=1)).strftime("%d-%b-%Y")] + (["UNSEEN"] if unread_only else [])
        _, data = m.search(None, *crit)
        ids = data[0].split()[-120:]
        for i in reversed(ids):
            # One odd message (no body in the answer, a date that doesn't parse) is skipped or dated "unknown",
            # never the end of the whole summary.
            # The first 256 KB of each message: enough for its text; a huge one (attachments, a hostile one) isn't
            # fetched whole (2.9.4).
            _, parts = m.fetch(i, "(BODY.PEEK[]<0.262144>)")
            raw = parts[0][1] if parts and isinstance(parts[0], tuple) and len(parts[0]) > 1 else None
            if not isinstance(raw, (bytes, bytearray)):
                continue
            msg = email.message_from_bytes(raw)
            try:
                # As text: a header with bytes outside ASCII isn't one (2.10.2).
                when = email.utils.parsedate_to_datetime(str(msg.get("Date"))) if msg.get("Date") else None
            except (TypeError, ValueError, IndexError, AttributeError):
                when = None
            if when and when.tzinfo and when < since:
                continue
            found.append((when, msg))
            if len(found) >= limit:
                break
    finally:
        try:
            m.logout()
        except Exception:
            pass
    return found


PART_CHARS = 8000  # a page or an email's whole text comes in parts of this size, each saying where to read on (2.9.5)


def part_of(text, start, what):
    """[text] from [start], at most PART_CHARS, with a note where to read on when there's more."""
    try:
        start = max(0, int(start or 0))
    except (TypeError, ValueError):
        start = 0
    if start >= len(text) > 0:
        return f"(The {what} has only {len(text)} characters: nothing from {start} on.)"
    piece = text[start:start + PART_CHARS]
    end = start + len(piece)
    if end < len(text):
        piece += f"\n\n(Characters {start}–{end} of {len(text)}. Read on with start={end} if you need more.)"
    return piece


def read_email(hours=24, unread_only=False, limit=25, keep=None):
    """Every account, merged newest first; with more than one, each email says which account it came to. [keep], a
    list, gets each email's whole text, so the run can read one in full (email_text, 2.9.5)."""
    boxes = mailboxes()
    if not boxes:
        raise RuntimeError("Email isn't set up in the app (Automate → Connectors).")
    since = dt.datetime.now(dt.timezone.utc) - dt.timedelta(hours=max(1, min(int(hours), 336)))
    found, failed = [], []
    for c in boxes:
        try:
            found += [(when, msg, c["user"] if len(boxes) > 1 else None) for when, msg in fetch_mail(c, since, unread_only, limit)]
        except Exception:
            # One account that fails (password changed, server down) doesn't stop the others.
            if len(boxes) == 1:
                raise
            failed.append(c["user"])
    if len(failed) == len(boxes):
        raise RuntimeError("None of the email accounts answered: " + ", ".join(failed) + ".")
    note = f"\n\n(Couldn't read {', '.join(failed)}.)" if failed else ""
    oldest = dt.datetime.min.replace(tzinfo=dt.timezone.utc)
    found.sort(key=lambda f: f[0] if f[0] and f[0].tzinfo else oldest, reverse=True)
    found = found[:limit]
    if not found:
        return f"No {'unread ' if unread_only else ''}emails in the last {hours} hours.{note}"
    out, odd = [], 0
    for when, msg, to in found:
        # One that can't be read all the same is left out and counted, never the end of the list (2.10.2).
        try:
            whole = re.sub(r"\s+", " ", mail_text(msg)).strip()
            sender, subject = decode(msg.get("From")), decode(msg.get("Subject"))
        except Exception:
            odd += 1
            continue
        # With email_text at hand, a shorter start each, so the whole list fits in one tool answer (2.9.5).
        short = 300 if keep is not None else 1200
        body = whole[:short]
        if keep is not None:
            keep.append(whole)
            if len(whole) > short:
                body += f" … ({len(whole)} characters: email_text number={len(keep)} reads it all)"
        at = when.astimezone(zone()).strftime("%a %d %b %H:%M") if when and when.tzinfo else ""
        to_line = f"To: {to}\n" if to else ""
        num = f"#{len(keep)} " if keep is not None else ""
        out.append(f"{num}From: {sender}\n{to_line}Date: {at}\nSubject: {subject}\n{body}")
    if odd:
        note = f"\n\n({odd} email{'s' if odd > 1 else ''} couldn't be read.)" + note
    return f"{len(out)} emails from the last {hours} hours (newest first):\n\n" + "\n\n---\n\n".join(out) + note


def ics_time(value, params, ZONE):
    """A calendar's time in the time zone it is written in (its repeats go by that one, 2.10.2), and whether it is a whole day."""
    if re.fullmatch(r"\d{8}", value):
        return dt.datetime.strptime(value, "%Y%m%d").replace(tzinfo=ZONE), True
    if value.endswith("Z"):
        return dt.datetime.strptime(value, "%Y%m%dT%H%M%SZ").replace(tzinfo=dt.timezone.utc), False
    tz = ZONE
    m = re.search(r"TZID=([^;:]+)", params)
    if m:
        try:
            tz = ZoneInfo(m.group(1))
        except Exception:
            pass
    return dt.datetime.strptime(value[:15], "%Y%m%dT%H%M%S").replace(tzinfo=tz), False


CAL_MOST = 120  # events listed at most


def read_calendar(rng="today"):
    """Every calendar link the app sent (one or several), merged into one list by time, each event with its calendar."""
    cfg = config()
    urls = [u for u in (cfg.get("ics_urls") or [cfg.get("ics_url", "")]) if isinstance(u, str) and u.strip()]
    if not urls:
        raise RuntimeError("No calendar link: add your calendar's private iCal link in the app (Connectors → NAS agent).")
    ZONE = zone()
    today = dt.datetime.now(ZONE).replace(hour=0, minute=0, second=0, microsecond=0)
    start, end = {"tomorrow": (today + dt.timedelta(days=1), today + dt.timedelta(days=2)),
                  "week": (today, today + dt.timedelta(days=7))}.get(rng, (today, today + dt.timedelta(days=1)))
    events, problems, odd = [], [], []
    mine = [b.get("user", "") for b in mailboxes()]
    for i, url in enumerate(urls[:10], 1):
        try:
            link = re.sub(r"^webcals?://", "https://", url.strip(), flags=re.I)  # webcal:// is the same link over https
            if not link.lower().startswith(("http://", "https://")):
                raise RuntimeError("not a web address")  # never a file on the NAS (file://…)
            _, _, raw = http_owner_link(link, timeout=30, max_bytes=8_000_000)
            name, found = parse_ics(raw, start, end, ZONE, mine, odd)
            name = name or f"Calendar {i}"
            events += [ev + (name,) for ev in found]
        except Exception as e:  # one calendar failing doesn't hide the others (the link itself isn't repeated: it's a secret)
            problems.append(f"calendar {i} couldn't be read ({e.__class__.__name__})")
    if problems and not events and len(problems) == len(urls[:10]):
        raise RuntimeError("The calendar couldn't be read: " + "; ".join(problems))
    events.sort(key=lambda x: x[0])
    label = {"tomorrow": "tomorrow", "week": "the next 7 days"}.get(rng, "today")
    note = ("\n(" + "; ".join(problems) + ")") if problems else ""
    if odd:  # said, not silently missing (2.10.2)
        note += (f"\n({len(odd)} events repeat by a rule the agent can't work out: only their first dates are known here.)" if len(odd) > 1
                 else "\n(1 event repeats by a rule the agent can't work out: only its first date is known here.)")
    if not events:
        return f"No events {label}." + note
    several = len(urls) > 1
    out = []
    for b, e, allday, title, loc, cal in events[:CAL_MOST]:
        when = "all day" if allday else f"{b:%H:%M}" if e == b else f"{b:%H:%M}–{e:%H:%M}"
        out.append(f"{b:%a %d %b} {when}: {title}" + (f" @ {loc}" if loc else "") + (f" [{cal}]" if several else ""))
    # Said when the list is cut (2.9.20; the phone says it at 80): before, events past the 120th were gone in silence.
    if len(events) > CAL_MOST:
        note = f"\n(Only the first {CAL_MOST} of {len(events)} events are listed.)" + note
    return f"Events {label}" + (" (from several calendars, each marked in brackets)" if several else "") + ":\n" + "\n".join(out) + note


DAYS = {"MO": 0, "TU": 1, "WE": 2, "TH": 3, "FR": 4, "SA": 5, "SU": 6}
RULE_PARTS = {"FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "WKST"}


def rule_of(rule):
    """A repeat rule (RRULE) taken apart; None: one the agent can't work out (BYSETPOS, hourly …), or none at all."""
    got = dict(p.strip().split("=", 1) for p in rule.upper().split(";") if "=" in p)
    try:
        r = {
            "freq": got["FREQ"], "interval": max(1, int(got.get("INTERVAL", "1"))),
            "count": int(got["COUNT"]) if "COUNT" in got else None, "until": got.get("UNTIL", ""),
            # A weekday with its number: 2TU the second Tuesday, -1FR the last Friday; 0: every one.
            "days": [(int(d[:-2] or 0), DAYS[d[-2:]]) for d in got["BYDAY"].split(",")] if "BYDAY" in got else [],
            "dates": [int(d) for d in got["BYMONTHDAY"].split(",")] if "BYMONTHDAY" in got else [],
            "months": [int(m) for m in got["BYMONTH"].split(",")] if "BYMONTH" in got else [],
            "wkst": DAYS[got.get("WKST", "MO")],
        }
        if r["until"]:
            dt.datetime.strptime(r["until"][:8], "%Y%m%d")
    except (KeyError, ValueError):
        return None
    known = set(got) <= RULE_PARTS and r["freq"] in ("DAILY", "WEEKLY", "MONTHLY", "YEARLY") and \
        all(1 <= m <= 12 for m in r["months"]) and all(1 <= abs(d) <= 31 for d in r["dates"])
    return r if known and not (r["freq"] == "WEEKLY" and r["dates"]) else None


def month_end(d):
    return d.replace(day=calendar.monthrange(d.year, d.month)[1])


def on_date(d, dates):
    """Is [d] one of a rule's days of the month? -1: the month's last day."""
    return d.day in dates or d.day - 1 - month_end(d).day in dates


def dates_of(first, last, r):
    """The dates from [first] to [last] (one month, or one year) that a rule's BYMONTHDAY and BYDAY name."""
    every = [first + dt.timedelta(days=i) for i in range((last - first).days + 1)]
    if r["dates"]:
        every = [d for d in every if on_date(d, r["dates"])]
    if r["days"]:
        named = set()
        for n, day in r["days"]:
            same = [first + dt.timedelta(days=i) for i in range((day - first.weekday()) % 7, (last - first).days + 1, 7)]
            named.update(same if n == 0 else same[n - 1:n] if n > 0 else same[n:][:1] if -n <= len(same) else [])
        every = [d for d in every if d in named]
    return every


def dates_in(b, k, r):
    """The dates of a rule's period number [k] (a day, a week, a month or a year), and the period's first date."""
    day, n = b.date(), k * r["interval"]
    if r["freq"] == "DAILY":
        d = first = day + dt.timedelta(days=n)
        ok = (not r["days"] or d.weekday() in [w for _, w in r["days"]]) and (not r["dates"] or on_date(d, r["dates"]))
        dates = [d] if ok else []
    elif r["freq"] == "WEEKLY":
        d = day + dt.timedelta(weeks=n)
        # A week starts on its Monday (or the day the rule says): a Monday before the start's own weekday still counts.
        first = d - dt.timedelta(days=(d.weekday() - r["wkst"]) % 7)
        dates = [first + dt.timedelta(days=i) for i in range(7) if (first.weekday() + i) % 7 in [w for _, w in r["days"]]] if r["days"] else [d]
    elif r["freq"] == "MONTHLY":
        m = day.year * 12 + day.month - 1 + n
        first = dt.date(m // 12, m % 12 + 1, 1)
        own = r if r["dates"] or r["days"] else dict(r, dates=[day.day])
        dates = dates_of(first, month_end(first), own)
    else:
        first = dt.date(day.year + n, 1, 1)
        if (r["days"] or r["dates"]) and not r["months"]:
            dates = dates_of(first, dt.date(first.year, 12, 31), r)  # 20MO: the 20th Monday of the year
        else:
            own = r if r["dates"] or r["days"] else dict(r, dates=[day.day])
            starts = [dt.date(first.year, m, 1) for m in sorted(r["months"] or [day.month])]
            dates = [d for m in starts for d in dates_of(m, month_end(m), own)]
    return [d for d in dates if not r["months"] or d.month in r["months"]], first


def repeats(b, dur, rule, exdates, start, end, ZONE):
    """The times an event happens that reach into [start, end) (2.9.4): daily, weekly, monthly and yearly repeats
    (the last two since 2.10.2: a birthday showed only in the year it was entered) with INTERVAL (every second week),
    COUNT (n times), UNTIL, BYDAY (Mon, Wed; the last Friday), BYMONTHDAY, BYMONTH and EXDATE (cancelled ones). A day a
    month hasn't (the 31st, 29 February) is left out. A rule that can't be worked out shows its first date."""
    skip = set(exdates)

    def reaches(t):
        return t < end and (t + dur > start or (not dur and t >= start))
    r = rule_of(rule)
    if r is None:
        return [b] if reaches(b) and b not in skip else []
    last = None
    if r["until"]:
        until = r["until"]
        # A moment goes by the moment (2.10.2), except for a whole day (from midnight on), which goes by the date.
        if until.endswith("Z") and len(until) == 16 and b.time() != dt.time(0):
            last = dt.datetime.strptime(until, "%Y%m%dT%H%M%SZ").replace(tzinfo=dt.timezone.utc)
        else:  # that day still counts
            last = dt.datetime.strptime(until[:8], "%Y%m%d").replace(tzinfo=b.tzinfo) + dt.timedelta(days=1, seconds=-1)
    out, n, k = [], 0, 0
    # Without COUNT, whole periods before the range are skipped at once (a daily event from 2015 isn't walked through).
    if r["count"] is None and b + dur <= start:
        k = max(0, (start - b - dur).days // {"DAILY": 1, "WEEKLY": 7, "MONTHLY": 31, "YEARLY": 366}[r["freq"]] // r["interval"] - 1)
    for k in range(k, k + 20_000):  # 55 years of days, for a rule with COUNT
        try:
            dates, first = dates_in(b, k, r)
        except (ValueError, OverflowError):  # past the year 9999
            break
        begin = dt.datetime.combine(first, b.timetz())
        if begin >= end or (last is not None and begin > last):
            break
        for d in dates:
            t = dt.datetime.combine(d, b.timetz())
            if t < b:
                continue
            if last is not None and t > last:
                return out
            n += 1
            if r["count"] is not None and n > r["count"]:
                return out
            if t not in skip and reaches(t):
                out.append(t)
                if len(out) >= 400:
                    return out
    return out


def ics_text(value):
    """A text value as written: \\, \\; \\\\ are the sign itself, \\n a line break (shown as a space)."""
    return re.sub(r"\\([\\;,nN])", lambda m: " " if m.group(1) in "nN" else m.group(1), value)


DECLINED = " (declined by the user)"  # the phone's words (MailCalendar.kt), so both calendars read alike


def parse_ics(raw, start, end, ZONE, mine=(), odd=None):
    """The calendar's own name (X-WR-CALNAME, if it has one) and its events between start and end.

    As the phone's calendar reads since app 5.8.44 (2.9.20): a cancelled event (STATUS:CANCELLED) is left out, and one
    the user declined is marked. "Declined" is only known where the link carries the user's own answer: an ATTENDEE
    line with PARTSTAT=DECLINED whose address is one of `mine` (the email accounts the app sent, and the calendar's
    name where that is an address). Without such a line nothing is marked.

    `odd`, a list, gets each event that repeats by a rule the agent can't work out and isn't over (2.10.2)."""
    # Long lines are folded with a space or a tab at the start of the next one (2.9.12: the tab wasn't joined).
    lines = re.sub(r"\r?\n[ \t]", "", raw.decode("utf-8", "replace")).splitlines()
    cal_name = next((l.split(":", 1)[1].strip() for l in lines if l.startswith("X-WR-CALNAME") and ":" in l), "")
    me = {a.strip().lower() for a in list(mine) + [cal_name] if isinstance(a, str) and "@" in a}
    found, ev = [], None
    for line in lines:
        if line == "BEGIN:VEVENT":
            ev = {}
        elif line == "END:VEVENT" and ev is not None:
            if "start" in ev:
                found.append(ev)
            ev = None
        elif ev is not None and ":" in line:
            key, value = line.split(":", 1)
            name, _, params = key.partition(";")
            # A time that doesn't parse loses that event (no start) or its end, not the whole calendar.
            if name == "DTSTART":
                try:
                    ev["start"] = ics_time(value, params, ZONE)
                except ValueError:
                    pass
            elif name == "DTEND":
                try:
                    ev["end"] = ics_time(value, params, ZONE)
                except ValueError:
                    pass
            elif name == "SUMMARY":
                ev["summary"] = ics_text(value)
            elif name == "LOCATION":
                ev["location"] = ics_text(value)
            elif name == "RRULE":
                ev["rrule"] = value
            elif name == "UID":
                ev["uid"] = value.strip()
            elif name == "STATUS":
                ev["cancelled"] = value.strip().upper() == "CANCELLED"
            elif name == "ATTENDEE":
                who = re.sub(r"^mailto:", "", value.strip(), flags=re.I).lower()
                if who in me and re.search(r"(^|;)PARTSTAT=DECLINED($|;)", params, re.I):
                    ev["declined"] = True
            elif name == "RECURRENCE-ID":
                try:
                    ev["moved"] = ics_time(value, params, ZONE)[0]
                except ValueError:
                    pass
            elif name == "EXDATE":
                for v in value.split(","):
                    try:
                        ev.setdefault("exdate", []).append(ics_time(v.strip(), params, ZONE)[0])
                    except ValueError:
                        pass
    # One meeting of a series moved or changed (2.9.12): it comes as an event of its own naming the time it replaces
    # (RECURRENCE-ID). That time is left out of the series; before, the meeting showed twice, old time and new.
    moved = {}
    for ev in found:
        if "moved" in ev and ev.get("uid"):
            moved.setdefault(ev["uid"], []).append(ev["moved"])
    events = []
    for ev in found:
        # Cancelled: not shown. One cancelled meeting of a series still takes its time out of the series (above).
        if ev.get("cancelled"):
            continue
        b, allday = ev["start"]
        # Without an end: an all-day event lasts its day, another one is a moment (both are shown).
        e = ev.get("end", (b + dt.timedelta(days=1) if allday else b, allday))[0]
        dur = e - b
        skip = list(ev.get("exdate", [])) + (moved.get(ev.get("uid"), []) if "moved" not in ev else [])
        rule = "" if "moved" in ev else ev.get("rrule", "")
        until = (re.search(r"UNTIL=(\d{8})", rule, re.I) or [None, "99999999"])[1]
        if odd is not None and rule and rule_of(rule) is None and b < end and until >= f"{start:%Y%m%d}":
            odd.append(ev.get("uid", ""))
        for t in repeats(b, dur, rule, skip, start, end, ZONE):
            events.append((t.astimezone(ZONE), (t + dur).astimezone(ZONE), allday, ev.get("summary", "(no title)") + (DECLINED if ev.get("declined") else ""), ev.get("location", "")))
    return ics_text(cal_name), events
