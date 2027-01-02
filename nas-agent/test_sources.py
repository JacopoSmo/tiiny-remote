"""The agent's tests: parts/sources.py."""
import base64
import json
import os
import tempfile
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class Batch2944(unittest.TestCase):
    def test_a_page_with_an_unknown_charset_is_read_as_utf8(self):
        self.assertEqual(agent.text_of("Grüße".encode("utf-8"), "x-nobody-knows"), "Grüße")


class Hardening2912(unittest.TestCase):
    def test_a_moved_meeting_shows_once_and_tab_folds_join(self):
        import datetime as dt
        z = agent.ZoneInfo("Europe/Zurich") if hasattr(agent, "ZoneInfo") else __import__("zoneinfo").ZoneInfo("Europe/Zurich")
        ics = ("BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:a\nDTSTART;TZID=Europe/Zurich:20261207T100000\n"
               "DTEND;TZID=Europe/Zurich:20261207T110000\nRRULE:FREQ=WEEKLY;BYDAY=MO\nSUMMARY:Weekly\nEND:VEVENT\n"
               "BEGIN:VEVENT\nUID:a\nRECURRENCE-ID;TZID=Europe/Zurich:20261214T100000\nDTSTART;TZID=Europe/Zurich:20261214T150000\n"
               "DTEND;TZID=Europe/Zurich:20261214T160000\nSUMMARY:Weekly (moved)\nEND:VEVENT\n"
               "BEGIN:VEVENT\nDTSTART;TZID=Europe/Zurich:20261214T180000\nSUMMARY:Long tit\n\tle\\; with a sign\\, and more\nEND:VEVENT\n"
               "END:VCALENDAR\n").replace("\n", "\r\n").encode()
        s = dt.datetime(2026, 12, 14, tzinfo=z)
        _, ev = agent.parse_ics(ics, s, s + dt.timedelta(days=1), z)
        self.assertEqual(sorted((f"{b:%H:%M}", t) for b, _, _, t, _ in ev),
                         [("15:00", "Weekly (moved)"), ("18:00", "Long title; with a sign, and more")])
        # The week after, the series is back at its usual time.
        s2 = dt.datetime(2026, 12, 21, tzinfo=z)
        self.assertEqual([(f"{b:%H:%M}", t) for b, _, _, t, _ in agent.parse_ics(ics, s2, s2 + dt.timedelta(days=1), z)[1]], [("10:00", "Weekly")])

    def test_cancelled_events_are_left_out_and_declined_ones_marked(self):
        import datetime as dt
        z = __import__("zoneinfo").ZoneInfo("Europe/Zurich")
        def ev(uid, hour, title, extra=""):
            return (f"BEGIN:VEVENT\nUID:{uid}\nDTSTART;TZID=Europe/Zurich:20261214T{hour:02d}0000\n"
                    f"DTEND;TZID=Europe/Zurich:20261214T{hour + 1:02d}0000\nSUMMARY:{title}\n{extra}END:VEVENT\n")
        ics = ("BEGIN:VCALENDAR\nX-WR-CALNAME:Me@Example.org\n"
               + ev("a", 8, "Gone", "STATUS:CANCELLED\n")
               + ev("b", 9, "Kept", "STATUS:CONFIRMED\n")
               + ev("c", 10, "Said no", "ATTENDEE;CUTYPE=INDIVIDUAL;PARTSTAT=DECLINED;CN=Me:mailto:me@example.org\n")
               + ev("d", 11, "Another said no", "ATTENDEE;PARTSTAT=DECLINED:mailto:other@example.org\nATTENDEE;PARTSTAT=ACCEPTED:mailto:me@example.org\n")
               + ev("e", 12, "By my other address", "ATTENDEE;PARTSTAT=DECLINED;X-NUM-GUESTS=0:MAILTO:second@example.org\n")
               # A weekly series, this week's meeting cancelled: neither the cancelled one nor the series' time shows.
               + "BEGIN:VEVENT\nUID:w\nDTSTART;TZID=Europe/Zurich:20261207T150000\nDTEND;TZID=Europe/Zurich:20261207T160000\nRRULE:FREQ=WEEKLY;BYDAY=MO\nSUMMARY:Weekly\nEND:VEVENT\n"
               + "BEGIN:VEVENT\nUID:w\nRECURRENCE-ID;TZID=Europe/Zurich:20261214T150000\nDTSTART;TZID=Europe/Zurich:20261214T150000\nSTATUS:CANCELLED\nSUMMARY:Weekly\nEND:VEVENT\n"
               + "END:VCALENDAR\n").replace("\n", "\r\n").encode()
        s = dt.datetime(2026, 12, 14, tzinfo=z)
        _, got = agent.parse_ics(ics, s, s + dt.timedelta(days=1), z, ["second@example.org"])
        self.assertEqual([(f"{b:%H}", t) for b, _, _, t, _ in sorted(got)],
                         [("09", "Kept"), ("10", "Said no (declined by the user)"), ("11", "Another said no"), ("12", "By my other address (declined by the user)")])
        # Without the user's addresses nothing can be told apart, so nothing is marked (the calendar has no name here).
        _, bare = agent.parse_ics(ics.replace(b"X-WR-CALNAME:Me@Example.org\r\n", b""), s, s + dt.timedelta(days=1), z)
        self.assertEqual([t for _, _, _, t, _ in sorted(bare)], ["Kept", "Said no", "Another said no", "By my other address"])
        # The week after, the series is back.
        s2 = dt.datetime(2026, 12, 21, tzinfo=z)
        self.assertEqual([t for _, _, _, t, _ in agent.parse_ics(ics, s2, s2 + dt.timedelta(days=1), z)[1]], ["Weekly"])

    def test_a_topics_news_comes_from_the_phones_edition(self):
        setup_app()
        cfg = dict(agent.configs()["normal"], locale="de-CH", search_mode="auto")
        asked = []

        def fake_http(url, *a, **k):
            asked.append(url)
            n = 1 if "ceid=CH" in url else 4
            items = "".join(f"<item><title>T{i} {'CH' if n == 1 else 'World'}</title><link>https://example.org/{n}/{i}</link><pubDate>x</pubDate></item>" for i in range(n))
            return 200, "application/xml", f"<rss>{items}</rss>".encode()
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "http", fake_http):
            hits, where = agent.search("Bundesrat", news=True)
        self.assertEqual(where, "Google News")
        self.assertIn("ceid=CH%3Ade", asked[0])                     # the Swiss edition first
        self.assertEqual(hits[0][0], "T0 CH")                       # its item first,
        self.assertEqual(len(hits), 5)                              # and with fewer than three, the world's as well


class SearxRest(unittest.TestCase):
    """Blocked engines: one log line per change, then SearXNG rests and searches go to DuckDuckGo directly."""

    def setUp(self):
        agent.SEARX_DOWN.update(strikes=0, until=0.0, said="", rested=False)
        self.lines = []
        self._log = agent.log
        agent.log = self.lines.append

    def tearDown(self):
        agent.log = self._log
        agent.SEARX_DOWN.update(strikes=0, until=0.0, said="")

    def test_rests_after_strikes_and_logs_once(self):
        for _ in range(agent.SEARX_STRIKES - 1):
            agent.searx_blocked(["duckduckgo CAPTCHA"])
        self.assertEqual(len(self.lines), 1)
        self.assertEqual(agent.SEARX_DOWN["until"], 0.0)
        agent.searx_blocked(["duckduckgo CAPTCHA"])
        self.assertGreater(agent.SEARX_DOWN["until"], agent.time.time())
        self.assertEqual(len(self.lines), 2)
        self.assertIn("skip it", self.lines[-1])

    def test_an_answer_resets(self):
        agent.searx_blocked(["a"])
        agent.searx_answered()
        agent.searx_blocked(["a"])
        self.assertEqual(agent.SEARX_DOWN["strikes"], 1)
        self.assertEqual(len(self.lines), 2)



class Agent2960(unittest.TestCase):
    """2.9.60: a web search says in the log how long its query is, never its words."""

    def test_a_search_logs_the_length_only(self):
        said = []
        keep = agent.log
        agent.log = said.append
        try:
            def fake_http(method, url, headers=None, body=None, timeout=20):
                return 200, {}, b"<rss></rss>"
            with mock.patch.object(agent, "config", return_value={"locale": "en-GB"}), mock.patch.object(agent, "http", fake_http):
                try:
                    agent.search("my secret holiday plans", news=True)
                except Exception:
                    pass                                   # what the search finds isn't the point here
                agent.search("", news=True)                # headlines: no query of the user's or the model's
        finally:
            agent.log = keep
        lines = [l for l in said if l.startswith("web search:")]
        self.assertEqual(lines, ["web search: a query of 23 characters"])
        self.assertFalse(any("holiday" in l for l in said))


class Mailboxes(unittest.TestCase):
    """Up to five accounts from app 5.5 ("imaps"); the one account of older apps ("imap") still works."""

    def test_list_and_fallback(self):
        box = {"host": "imap.example.org", "user": "a@example.org", "password": "x"}
        with mock.patch.object(agent, "config", return_value={"imaps": [box, {"host": "", "user": "b", "password": ""}]}):
            self.assertEqual(agent.mailboxes(), [box])
        with mock.patch.object(agent, "config", return_value={"imap": box}):
            self.assertEqual(agent.mailboxes(), [box])
        with mock.patch.object(agent, "config", return_value={}):
            self.assertEqual(agent.mailboxes(), [])


class OddEmails(unittest.TestCase):
    """2.10.2: an email with a broken header ended the whole summary (found by reading the code, tried with these three)."""

    SUBJECT = b"Subject: =?utf-8?b?QUJDR?=\r\nFrom: a@b.example\r\n\r\nbroken subject"
    DATE = "Subject: odd date\r\nFrom: a@b.example\r\nDate: Fr, 1 J\u00e4n 2027\r\n\r\nodd date".encode("latin-1")
    FILE = ("Subject: odd file\r\nFrom: a@b.example\r\nContent-Type: multipart/mixed; boundary=b\r\n\r\n--b\r\nContent-Type: text/plain\r\n"
            "Content-Disposition: attachment; filename=\"Gr\u00fc\u00dfe.txt\"\r\n\r\nthe file\r\n--b\r\nContent-Type: text/plain\r\n\r\nthe body\r\n--b--\r\n").encode("latin-1")
    GOOD = b"Subject: =?utf-8?b?R3LDvMOfZQ==?=\r\nFrom: a@b.example\r\nDate: Fri, 01 Jan 2027 10:00:00 +0100\r\n\r\nhello"

    def read(self, raws, keep=None):
        class Box:
            def search(self, _, *crit): return "OK", [b" ".join(str(i).encode() for i in range(len(raws)))]
            def fetch(self, i, what): return "OK", [(b"x", raws[int(i)])]
            def logout(self): pass
        # As if it were the evening of 1 January 2027.
        now = agent.dt.datetime(2027, 1, 1, 20, 0, tzinfo=agent.dt.timezone.utc)

        class Clock(agent.dt.datetime):
            @classmethod
            def now(cls, tz=None): return now.astimezone(tz)
        box = {"host": "imap.example", "user": "me@b.example", "password": "x"}
        with mock.patch.object(agent, "mailboxes", return_value=[box]), mock.patch.object(agent, "mail_connect", return_value=Box()), \
                mock.patch.object(agent.dt, "datetime", Clock):
            return agent.read_email(24, keep=keep)

    def test_each_alone(self):
        self.assertIn("=?utf-8?b?QUJDR?=", self.read([self.SUBJECT]))  # as it was sent
        self.assertIn("broken subject", self.read([self.SUBJECT]))
        self.assertIn("Subject: odd date", self.read([self.DATE]))
        got = self.read([self.FILE])
        self.assertIn("the body", got)
        self.assertNotIn("the file", got)

    def test_among_good_ones(self):
        got = self.read([self.GOOD, self.SUBJECT, self.DATE, self.FILE, self.GOOD])
        self.assertTrue(got.startswith("5 emails from the last 24 hours"), got[:80])
        self.assertEqual(got.count("Subject: Gr\u00fc\u00dfe"), 2)
        self.assertNotIn("couldn't be read", got)

    def test_one_that_cannot_be_read_is_counted(self):
        real, keep = agent.mail_text, []
        with mock.patch.object(agent, "mail_text", lambda m: 1 / 0 if "odd" in str(m.get("Subject")) else real(m)):
            got = self.read([self.GOOD, self.DATE, self.GOOD], keep)
        self.assertTrue(got.startswith("2 emails"), got[:80])
        self.assertIn("(1 email couldn't be read.)", got)
        # email_text's numbers stay without a gap.
        self.assertEqual(len(keep), 2)
        self.assertIn("#2 From", got)


class MailPin(unittest.TestCase):
    def test_pinned_first_then_must_match(self):
        with mock.patch.object(agent, "MAIL_PINS", os.path.join(tempfile.mkdtemp(), "pins.json")):
            agent.check_mail_pin("nas:1143", b"cert-one")
            agent.check_mail_pin("nas:1143", b"cert-one")
            with self.assertRaises(RuntimeError):
                agent.check_mail_pin("nas:1143", b"cert-two")
            with self.assertRaises(RuntimeError):
                agent.check_mail_pin("nas:1143", b"")


class Hardening(unittest.TestCase):
    def test_unknown_charset_falls_back(self):
        self.assertEqual("abc", agent.text_of(b"abc", "x-bogus"))


class Hardening294(unittest.TestCase):
    """2.9.4: hostile pages, damaged files, the summer-time gap and repeating calendar events."""

    def test_repeats(self):
        z = agent.ZoneInfo("Europe/Zurich")
        b = agent.dt.datetime(2026, 11, 2, 9, 0, tzinfo=z)  # a Monday
        s, e = agent.dt.datetime(2026, 12, 7, tzinfo=z), agent.dt.datetime(2026, 12, 14, tzinfo=z)
        h = agent.dt.timedelta(hours=1)
        days = lambda rule, ex=(): [t.day for t in agent.repeats(b, h, rule, list(ex), s, e, z)]  # noqa: E731
        self.assertEqual(days("FREQ=WEEKLY;BYDAY=MO,WE,FR"), [7, 9, 11])
        self.assertEqual(days("FREQ=WEEKLY;INTERVAL=2"), [])          # Nov 2, 16, 30, Dec 14
        self.assertEqual(days("FREQ=WEEKLY;INTERVAL=5"), [7])         # Nov 2, Dec 7
        self.assertEqual(days("FREQ=WEEKLY;COUNT=3"), [])
        self.assertEqual(days("FREQ=DAILY", [agent.dt.datetime(2026, 12, 9, 9, 0, tzinfo=z)]), [7, 8, 10, 11, 12, 13])

    def days(self, first, rule, rng, ex=(), zone="Europe/Zurich"):
        """The dates (and hours) an hour's event from [first] on shows in the range."""
        z, h = agent.ZoneInfo(zone), agent.dt.timedelta(hours=1)
        at = lambda d: agent.dt.datetime(*d, tzinfo=z)  # noqa: E731
        return [f"{t:%y-%m-%d}" for t in agent.repeats(at(first), h, rule, [at(x) for x in ex], at(rng[0]), at(rng[1]), z)]

    def test_monthly_and_yearly_repeats(self):
        """2.10.2: they showed their first date only, so a birthday came once, in the year it was entered."""
        year = ((2027, 1, 1), (2028, 1, 1))
        self.assertEqual(self.days((1980, 3, 14, 9), "FREQ=YEARLY", year), ["27-03-14"])
        self.assertEqual(self.days((1980, 3, 14, 9), "FREQ=YEARLY;INTERVAL=5", year), [])
        self.assertEqual(self.days((2024, 2, 29, 9), "FREQ=YEARLY", year), [])  # no such day in 2027
        self.assertEqual(self.days((2024, 2, 29, 9), "FREQ=YEARLY", ((2028, 1, 1), (2029, 1, 1))), ["28-02-29"])
        # Every second month on the 15th.
        self.assertEqual(self.days((2026, 11, 15, 9), "FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=15", ((2027, 1, 1), (2027, 6, 1))), ["27-01-15", "27-03-15", "27-05-15"])
        # The last Friday, the second Tuesday, the last day of the month.
        self.assertEqual(self.days((2026, 10, 30, 9), "FREQ=MONTHLY;BYDAY=-1FR", ((2027, 1, 1), (2027, 4, 1))), ["27-01-29", "27-02-26", "27-03-26"])
        self.assertEqual(self.days((2026, 10, 13, 9), "FREQ=MONTHLY;BYDAY=2TU", ((2027, 1, 1), (2027, 3, 1))), ["27-01-12", "27-02-09"])
        self.assertEqual(self.days((2026, 10, 31, 9), "FREQ=MONTHLY;BYMONTHDAY=-1", ((2027, 1, 1), (2027, 3, 1))), ["27-01-31", "27-02-28"])
        # The 31st: February and April haven't one.
        self.assertEqual(self.days((2026, 12, 31, 9), "FREQ=MONTHLY", ((2027, 1, 1), (2027, 6, 1))), ["27-01-31", "27-03-31", "27-05-31"])
        # The first Monday of September; the 20th Monday of the year.
        self.assertEqual(self.days((2020, 9, 7, 9), "FREQ=YEARLY;BYMONTH=9;BYDAY=1MO", year), ["27-09-06"])
        self.assertEqual(self.days((2020, 5, 18, 9), "FREQ=YEARLY;BYDAY=20MO", year), ["27-05-17"])

    def test_how_repeats_end(self):
        q = ((2027, 1, 1), (2027, 7, 1))
        self.assertEqual(self.days((2026, 11, 15, 9), "FREQ=MONTHLY;COUNT=4", q), ["27-01-15", "27-02-15"])
        self.assertEqual(self.days((2026, 11, 15, 9), "FREQ=MONTHLY;UNTIL=20270215", q), ["27-01-15", "27-02-15"])
        # To the moment: 07:59 UTC is before the hour's start (09:00 in winter is 08:00 UTC).
        self.assertEqual(self.days((2026, 11, 15, 9), "FREQ=MONTHLY;UNTIL=20270215T080000Z", q), ["27-01-15", "27-02-15"])
        self.assertEqual(self.days((2026, 11, 15, 9), "FREQ=MONTHLY;UNTIL=20270215T075900Z", q), ["27-01-15"])
        self.assertEqual(self.days((2026, 11, 15, 9), "FREQ=MONTHLY;COUNT=5", q, [(2027, 2, 15, 9)]), ["27-01-15", "27-03-15"])
        # Weekdays only.
        self.assertEqual(self.days((2026, 11, 2, 9), "FREQ=DAILY;BYDAY=MO,TU,WE,TH,FR", ((2027, 1, 1), (2027, 1, 6))), ["27-01-01", "27-01-04", "27-01-05"])

    def test_a_repeat_goes_by_its_own_time_zone(self):
        """A Friday evening in San Francisco is a Saturday morning here: counted by the days there."""
        ics = (b"BEGIN:VEVENT\r\nDTSTART;TZID=America/Los_Angeles:20261127T180000\r\nDTEND;TZID=America/Los_Angeles:20261127T190000\r\n"
               b"RRULE:FREQ=MONTHLY;BYDAY=-1FR\r\nSUMMARY:All hands\r\nEND:VEVENT\r\n")
        z = agent.ZoneInfo("Europe/Zurich")
        s = agent.dt.datetime(2027, 1, 30, tzinfo=z)
        _, got = agent.parse_ics(ics, s, s + agent.dt.timedelta(days=1), z)
        self.assertEqual([f"{b:%y-%m-%d %H:%M}–{e:%H:%M} {t}" for b, e, _, t, _ in got], ["27-01-30 03:00–04:00 All hands"])

    def test_a_rule_that_cannot_be_worked_out_is_said(self):
        event = ("BEGIN:VEVENT\r\nUID:{0}\r\nDTSTART:20260105T090000Z\r\nRRULE:{1}\r\nSUMMARY:S{0}\r\nEND:VEVENT\r\n")
        z = agent.ZoneInfo("Europe/Zurich")
        s = agent.dt.datetime(2027, 1, 4, tzinfo=z)
        odd = []
        rules = ["FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=-1", "FREQ=HOURLY", "FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1;UNTIL=20261201", "FREQ=YEARLY"]
        agent.parse_ics("".join(event.format(i, r) for i, r in enumerate(rules)).encode(), s, s + agent.dt.timedelta(days=1), z, (), odd)
        self.assertEqual(odd, ["0", "1"])  # the third is over, the fourth is worked out
        for bad in ("FREQ=MONTHLY;BYMONTHDAY=40", "FREQ=YEARLY;BYMONTH=13", "FREQ=WEEKLY;INTERVAL=x", "FREQ=WEEKLY;BYWEEKNO=3", "nonsense", ""):
            self.assertIsNone(agent.rule_of(bad), bad)
        with mock.patch.object(agent, "config", return_value={"ics_urls": ["https://c.example/a.ics"]}), \
                mock.patch.object(agent, "http_owner_link", return_value=(200, {}, event.format(0, "FREQ=HOURLY").encode())):
            self.assertIn("1 event repeats by a rule the agent can't work out", agent.read_calendar("today"))

    def test_weekday_before_start_weekday(self):
        z = agent.ZoneInfo("Europe/Zurich")
        b = agent.dt.datetime(2026, 11, 4, 9, 0, tzinfo=z)  # a Wednesday
        s, e = agent.dt.datetime(2026, 12, 7, tzinfo=z), agent.dt.datetime(2026, 12, 8, tzinfo=z)  # Monday only
        self.assertEqual([t.day for t in agent.repeats(b, agent.dt.timedelta(hours=1), "FREQ=WEEKLY;BYDAY=MO,WE", [], s, e, z)], [7])


class Watch295(unittest.TestCase):
    def test_part_of(self):
        t = "x" * 20000
        p = agent.part_of(t, 0, "page")
        self.assertIn("start=8000", p)
        self.assertTrue(agent.part_of(t, 16000, "page").startswith("x" * 4000))
        self.assertNotIn("Read on", agent.part_of(t, 16000, "page"))
        self.assertIn("nothing from", agent.part_of("abc", 10, "email"))
        self.assertEqual(agent.part_of("abc", "bad", "email"), "abc")


class Agent298(unittest.TestCase):
    """2.9.8: news without a topic asks for the news, not for nothing (2.9.9: for today's news, with "Only SearXNG" of SearXNG alone)."""

    def test_headlines_without_a_topic(self):
        asked = []

        def fake_http(url, *a, **kw):
            asked.append(url)
            return 200, {}, json.dumps({"results": [{"title": f"T{i}", "url": f"https://x.example/{i}", "content": ""} for i in range(5)]}).encode()
        cfg = {"searx_url": "https://searx.example", "search_mode": "searx", "locale": "de-CH"}
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "http", fake_http), \
                mock.patch.object(agent, "searx_pace", lambda: None), mock.patch.object(agent, "google_news", side_effect=AssertionError("not asked")):
            hits, via = agent.search("  ", news=True)
        self.assertEqual(via, "SearXNG")
        self.assertEqual(len(hits), 5)
        self.assertIn("q=Nachrichten%20heute", asked[0])
        self.assertIn("language=de-CH", asked[0])


class Agent299(unittest.TestCase):
    def test_headlines_without_a_topic(self):
        """2.9.9: the headline feed in the phone's edition; lists and front pages left out; a Google link's own address."""
        asked = []

        def fake_http(url, data=None, timeout=20, max_bytes=0, **kw):
            asked.append(url)
            item = "<item><title>Bundesrat beschliesst Regeln - SRF</title><link>https://srf.example/a</link><pubDate>today</pubDate></item>"
            return 200, {}, ("<rss>" + item * 3 + "</rss>").encode()
        with mock.patch.object(agent, "config", return_value={"locale": "de-CH"}), mock.patch.object(agent, "http", fake_http):
            hits, via = agent.search("", news=True)
        self.assertEqual(via, "Google News")
        self.assertIn("ceid=CH%3Ade", asked[0])
        self.assertNotIn("/search?", asked[0])
        self.assertEqual(len(hits), 3)
        kept = agent.headlines([("Top 10 news sites", "https://x.example/top-10"), ("Top News | Times", "https://t.example/topnews/x"),
                                ("Times", "https://t.example/"), ("Storm closes Gotthard road", "https://a.example/storm"),
                                ("News today: Fed raises rates again", "https://b.example/fed"), ("Bundesrat beschliesst Regeln", "https://srf.example/news/ch/x")])
        self.assertEqual([h[0] for h in kept], ["Storm closes Gotthard road", "News today: Fed raises rates again", "Bundesrat beschliesst Regeln"])
        token = base64.urlsafe_b64encode(bytes([8, 19, 34, 40]) + b"https://www.example.org/news/a-story-1" + bytes([210, 1, 0])).decode().rstrip("=")
        self.assertEqual(agent.google_link(f"https://news.google.com/rss/articles/{token}?oc=5"), "https://www.example.org/news/a-story-1")


class Agent2928(unittest.TestCase):
    def _search(self, mode, results, **kw):
        asked = []

        def fake_http(url, *a, **k):
            asked.append(url)
            if "searx.example" in url:
                return 200, {}, json.dumps({"results": results}).encode()
            return 200, {}, b'<a href="https://ddg.example/1" class="result-link">Found elsewhere</a>'
        cfg = {"searx_url": "https://searx.example", "search_mode": mode, "locale": "de-CH"}
        news_hit = [("Elsewhere", "https://news.example/1", "")]
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "http", fake_http), \
                mock.patch.object(agent, "searx_pace", lambda: None), mock.patch.object(agent, "google_news", return_value=news_hit):
            agent.SEARX_DOWN.update(url="", until=0.0, strikes=0, said="", rested=False)
            hits, via = agent.search("Bundesrat Beschluss", **kw)
        return hits, via, asked

    def test_only_searxng_holds_for_a_web_search_with_nothing_found(self):
        hits, via, asked = self._search("searx", [])
        self.assertEqual((hits, via), ([], "SearXNG"))
        self.assertTrue(all("searx.example" in u for u in asked))  # DuckDuckGo wasn't asked

    def test_only_searxng_holds_for_a_topics_news(self):
        hits, via, asked = self._search("searx", [], news=True)
        self.assertEqual((hits, via), ([], "SearXNG"))  # Google News wasn't used
        self.assertTrue(all("searx.example" in u for u in asked))

    def test_searxng_else_another_still_falls_back(self):
        hits, via, _ = self._search("auto", [])
        self.assertEqual(via, "DuckDuckGo")
        self.assertEqual(hits[0][1], "https://ddg.example/1")
        hits, via, _ = self._search("auto", [], news=True)
        self.assertEqual(via, "Google News")

    def test_only_searxng_resting_or_failing_is_said(self):
        said = []
        cfg = {"searx_url": "https://searx.example", "search_mode": "searx"}

        def boom(url, *a, **k):
            raise OSError("refused")
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "http", boom), \
                mock.patch.object(agent, "searx_pace", lambda: None), mock.patch.object(agent, "log", said.append):
            agent.SEARX_DOWN.update(url="", until=0.0, strikes=0, said="", rested=False)
            self.assertEqual(agent.search("Bundesrat"), ([], "SearXNG"))
            agent.SEARX_DOWN.update(url="https://searx.example", until=agent.time.time() + 600)
            self.assertEqual(agent.search("Bundesrat"), ([], "SearXNG"))
        self.assertTrue(any("no other search is asked" in x for x in said))
        self.assertTrue(any("resting" in x for x in said))
        self.assertFalse(any("using another search" in x for x in said))
