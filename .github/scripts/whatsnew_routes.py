"""What's new: each entry's "Open …" button names a place the app can go to. The places are the branches of the
`when (navRequest)` in Screens.kt; an entry with another word would show a button that does nothing. Fails the build
when one is found."""
import pathlib
import re
import sys

root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main")
screens = next(root.rglob("Screens.kt")).read_text(encoding="utf-8")
block = screens[screens.index("when (navRequest) {"):]
block = block[:block.index("else -> navRequest")]
routes = set(re.findall(r'^\s*"([a-z_]+)" ->', block, re.M))
news = next(root.rglob("WhatsNew.kt")).read_text(encoding="utf-8")
bad = []
STR = r'"((?:[^"\\]|\\.)*)"'
for n, line in enumerate(news.splitlines(), 1):
    m = re.match(r'\s*Item\(' + STR + r',\s*' + STR + r',\s*' + STR + r',\s*' + STR, line)
    if m and m.group(4) not in routes:
        bad.append(f"WhatsNew.kt:{n}: \"{m.group(4)}\" is no place the app can go to ({', '.join(sorted(routes))})")
for b in bad:
    print(b)
print(f"{len(bad)} What's new button(s) to a place that doesn't exist; {len(routes)} places known")
sys.exit(1 if bad else 0)
