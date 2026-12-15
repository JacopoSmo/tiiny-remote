#!/usr/bin/env python3
"""Numbers are written the English way everywhere ("15.6 GB", "1,234"), whatever the phone's language (5.8.44: some
sizes read "15,6 GB" on a German phone, and one such number went into a request). A "%.1f" or "%,d" format names
its Locale. Fails the build for one that doesn't.
Usage: number_formats.py <source dir>"""
import glob, os, re, sys

LIT = r'"(?:[^"\\\n]|\\.)*%[-+ 0#]*,?\d*(?:\.\d+)?[fed](?:[^"\\\n]|\\.)*"'
PAT = re.compile('(' + LIT + r')\.format\((?!java\.util\.Locale|Locale\.)')
NEEDS = re.compile(r'%[-+ 0#]*,?\d*\.\d+[fe]|%[-+ 0#]*,\d*d|%[-+ 0#]*\d*[fe]')
bad = 0
for f in sorted(glob.glob(os.path.join(sys.argv[1], '**', '*.kt'), recursive=True)):
    for n, line in enumerate(open(f, encoding='utf-8'), 1):
        for m in PAT.finditer(line):
            if NEEDS.search(m.group(1)):
                bad += 1
                print(f"{f}:{n}: a number format without a Locale: {m.group(1)[:60]}")
        if re.search(r'String\.format\(\s*"', line) and NEEDS.search(line):
            bad += 1
            print(f"{f}:{n}: String.format without a Locale")
print(f"{bad} number format(s) without a Locale")
sys.exit(1 if bad else 0)
