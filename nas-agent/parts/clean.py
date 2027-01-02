"""Tiiny Remote NAS agent, part: Cleaning and safety: a page's text, what it hides, queries that look secret.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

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
