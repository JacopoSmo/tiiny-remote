"""One way to copy (5.9.4): every copy goes through Clip (SecureScreen.kt), which counts them, so a key copied before is
cleared after 60 seconds and nothing copied since goes with it. Fails the build when another file copies by itself."""
import pathlib
import re
import sys

bad = []
for f in sorted(pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main").rglob("*.kt")):
    if f.name == "SecureScreen.kt":
        continue
    for n, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
        if re.search(r"LocalClipboard(Manager)?\b|setPrimaryClip|ClipboardManager::class", line):
            bad.append(f"{f}:{n}: {line.strip()[:160]}")
for b in bad:
    print(b)
print(f"{len(bad)} copy(ies) to the clipboard past Clip")
sys.exit(1 if bad else 0)
