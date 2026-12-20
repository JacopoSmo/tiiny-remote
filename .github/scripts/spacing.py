#!/usr/bin/env python3
"""The app's distances come from one table, Space.kt (5.8.79): a page's margin, a card's margin, the gap between
controls, between lines that belong together, between sections. Fails the build for a distance written as a loose
number where the table has a name for it:
  - Arrangement.spacedBy(8.dp)            -> spacedBy(Space.gap) and the like
  - Spacer(Modifier.width(8.dp))          -> Spacer(Modifier.width(Space.gap))
  - .padding(12.dp) / PaddingValues(16.dp), from 10 up, all four sides  -> Space.card or Space.page
  - if (compact) 10.dp else 16.dp         -> the table knows the layout
Fine paddings inside a control (.padding(horizontal = 8.dp, vertical = 4.dp), below 10) stay as they are: they belong
to that control's shape, not to the page. MainActivity.kt is left out: its page for a start that failed leans on
nothing of the app.
Usage: spacing.py <source dir>"""
import glob, os, re, sys

RULES = [
    (re.compile(r'spacedBy\(\s*(\d|if\b)'), 'spacedBy with a loose number'),
    (re.compile(r'Spacer\(Modifier\.(width|height|size)\(\s*\d'), 'Spacer with a loose number'),
    (re.compile(r'\.padding\(\s*[1-9]\d+\.dp\s*\)'), 'a margin of 10 or more as a loose number'),
    (re.compile(r'PaddingValues\(\s*[1-9]\d+\.dp\s*\)'), 'a margin of 10 or more as a loose number'),
    (re.compile(r'compact\)\s*\d+\.dp\s+else\s+\d+\.dp'), 'a distance chosen by layout outside the table'),
]
SKIP = {'Space.kt', 'MainActivity.kt'}
bad = []
for f in sorted(glob.glob(os.path.join(sys.argv[1], '**', '*.kt'), recursive=True)):
    if os.path.basename(f) in SKIP:
        continue
    for n, line in enumerate(open(f, encoding='utf-8').read().splitlines(), 1):
        code = line.split('//')[0]
        for rx, why in RULES:
            if rx.search(code):
                bad.append(f"{os.path.basename(f)}:{n}: {why}: {line.strip()[:90]}")
for b in bad:
    print(b)
print(f"{len(bad)} distance(s) outside the table (Space.kt)")
sys.exit(1 if bad else 0)
