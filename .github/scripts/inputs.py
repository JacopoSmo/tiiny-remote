"""Every input window has a ✕ that clears it in two taps: the app's own OutlinedTextField (TextInputs.kt) adds it. Fails
the build when a file uses Material's input directly (imported or by its full name), or a plain TextField, which
would come without the ✕. Left out: TextInputs.kt, the app's input itself."""
import pathlib
import re
import sys

bad = []
for f in sorted(pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main").rglob("*.kt")):
    if f.name == "TextInputs.kt":
        continue
    for n, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
        if re.match(r"\s*import androidx\.compose\.material3\.(OutlinedTextField|TextField|\*)\s*$", line) \
                or "androidx.compose.material3.OutlinedTextField(" in line or re.search(r"(?<![A-Za-z.])(Basic)?TextField\(", line):
            bad.append(f"{f}:{n}: {line.strip()[:160]}")
for b in bad:
    print(b)
print(f"{len(bad)} input(s) without the app's own ✕ (use the app's OutlinedTextField)")
sys.exit(1 if bad else 0)
