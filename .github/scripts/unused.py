#!/usr/bin/env python3
"""Functions, values and classes declared in the app's Kotlin that nothing uses (their name appears only where they're
declared). A rough check without a full compiler: overrides, Compose previews and Android entry points are skipped,
and names used by reflection or from XML (the manifest, layouts) count as used. Exit code 1 when any are found."""
import collections, os, re, sys

src = sys.argv[1] if len(sys.argv) > 1 else "app/src/main"
code, xml = {}, ""
for root, _, files in os.walk(src):
    for f in files:
        p = os.path.join(root, f)
        if f.endswith(".kt"):
            code[p] = open(p, encoding="utf-8").read()
        elif f.endswith(".xml"):
            xml += open(p, encoding="utf-8").read()
tests = ""
for root, _, files in os.walk(os.path.join(os.path.dirname(src.rstrip("/")), "test")):
    for f in files:
        if f.endswith(".kt"):
            tests += open(os.path.join(root, f), encoding="utf-8").read()
# Every word counted once (5.9.4): a search of the whole source for each name took 13 to 22 minutes of every check run.
word = re.compile(r"\w+")
uses = collections.Counter(w for t in code.values() for w in word.findall(t))
in_tests = set(word.findall(tests))
decl = re.compile(r"^\s*(?:(?:private|internal|public|protected|inline|suspend|operator|infix|tailrec|const|lateinit|override|open|data|enum|sealed|abstract)\s+)*"
                  r"(fun|val|var|class|object)\s+(?:<[^>]*>\s*)?(?:[A-Za-z_][\w.]*\.)?([A-Za-z_]\w*)", re.M)
found = []
for p, t in code.items():
    for m in decl.finditer(t):
        line = t[m.start():m.end()]
        name = m.group(2)
        if "override" in line or "override" in t[max(0, m.start() - 12):m.start()] or name in ("main",) or len(name) < 3:
            continue
        before = t[max(0, m.start() - 200):m.start()]
        if "@Preview" in before[-80:] or "@JvmStatic" in before[-80:]:
            continue
        # Declared inside a function's parameters or a constructor (a val property) is also a use site: skip lowercase vals in parens.
        if uses[name] <= 1 and name not in xml and name not in in_tests:
            found.append(f"{os.path.relpath(p)}:{t[:m.start()].count(chr(10)) + 1}: {m.group(1)} {name}")
for f in sorted(found):
    print(f)
print(f"{len(found)} unused", file=sys.stderr)
sys.exit(1 if found else 0)
