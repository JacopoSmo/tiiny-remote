#!/usr/bin/env python3
"""Every colour emoji in the app's texts has a line icon (LineIcons.kt), so with Settings → Display → Pictograms on
"Line icons" none stays a colour emoji among them (5.8.44: six had). Font glyphs that aren't colour emoji
(☐ ★ ☆ ✱ and the like) are left alone. Fails the build for an emoji without a line icon.
Usage: line_icons.py <source dir>"""
import glob, os, re, sys, unicodedata

root = sys.argv[1]
icons = None
for f in glob.glob(os.path.join(root, '**', 'LineIcons.kt'), recursive=True):
    icons = f
keys = set(re.findall(r'"([^"\\]{1,4})" to "M', open(icons, encoding='utf-8').read()))
GLYPHS = set('☐★☆✱')
bad = {}
for f in sorted(glob.glob(os.path.join(root, '**', '*.kt'), recursive=True)):
    if f == icons:
        continue
    for lit in re.findall(r'"((?:[^"\\\n]|\\.)*)"', open(f, encoding='utf-8').read()):
        for ch in lit:
            o = ord(ch)
            emoji = o >= 0x1F000 or (0x2600 <= o <= 0x27BF and unicodedata.category(ch) == 'So')
            if emoji and ch not in keys and ch not in GLYPHS and not (0x1F3FB <= o <= 0x1F3FF) and not (0xE0000 <= o):
                bad.setdefault(ch, set()).add(os.path.basename(f))
for ch, files in bad.items():
    print(f"{ch} (U+{ord(ch):X}) has no line icon: {', '.join(sorted(files))}")
print(f"{len(bad)} emoji without a line icon")
sys.exit(1 if bad else 0)
