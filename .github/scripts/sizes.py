#!/usr/bin/env python3
"""The app's sizes come from one table, Space.kt (5.9.5), as its distances do (spacing.py): three corners and a pill,
how high a part, a list and a window may get, the turning ring in two sizes, and the sizes of signs and of fixed-width
text. Fails the build for one written as a loose number:
  - RoundedCornerShape(8.dp), RoundedCornerShape(50)   -> Corner.bar, Corner.item, Corner.card, Corner.pill
  - heightIn(max = 420.dp)                             -> heightIn(max = Most.list) and the like
  - CircularProgressIndicator(Modifier.size(18.dp)…)   -> Ring() or Ring(big = true)
  - fontSize = 12.sp                                   -> a style of the type scale, or typography.fixed, sign, signBig
Look.kt holds the type scale itself. MainActivity.kt is left out: its page for a start that failed leans on nothing of
the app.
Usage: sizes.py <source dir>"""
import glob, os, re, sys

RULES = [
    (re.compile(r'RoundedCornerShape\([^)]*\d'), 'a corner with a loose number'),
    (re.compile(r'heightIn\([^)]*max = \d'), 'a greatest height as a loose number'),
    (re.compile(r'CircularProgressIndicator\('), 'a turning ring beside Ring()'),
    (re.compile(r'fontSize = [\d.]+\.sp'), 'a text size outside the type scale'),
]
SKIP = {'Space.kt', 'Look.kt', 'MainActivity.kt'}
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
print(f"{len(bad)} size(s) outside the table (Space.kt)")
sys.exit(1 if bad else 0)
