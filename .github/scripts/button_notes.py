"""Every button says what it does on a long press (5.8.25): BtnLabel(…, note = "…"), DangerButton/StopButton(…, note =
"…"), or Modifier.hint("…") on the button or chip. Done page by page: the files in DONE are checked, the rest follow.
Cancel, Close and OK need none. Fails the build for a button without one in a checked file."""
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from sign_hints import call_span  # noqa: E402

# Page by page: Automate (with Connectors) and Activity first, then Chat (with its bubbles, input, projects, thinking), then Code.
DONE = ["AutomationsScreen.kt", "ConnectorsCard.kt", "ActivityScreen.kt",
        "ChatScreen.kt", "ChatBubble.kt", "ChatInput.kt", "ProjectScreens.kt", "ThinkingControls.kt", "Code.kt",
        "Layout.kt", "MediaInputs.kt", "NextStep.kt", "Scaling.kt",
        "ImageTools.kt", "QuickEdits.kt", "ResultCard.kt", "ResultViewer.kt", "CreateNav.kt", "CreateCommon.kt",
        "AudioTools.kt", "TextTools.kt", "VideoMeshTools.kt",
        "ModelsScreen.kt", "StoreScreens.kt", "RecsUi.kt"]
PLAIN = {"Cancel", "Close", "OK"}
BUTTONS = r"\b(TextButton|Button|OutlinedButton|FilterChip|AssistChip)\("


def main():
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main")
    bad = []
    for name in DONE:
        f = next(root.rglob(name))
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(BUTTONS, src):
            before = src[max(0, m.start() - 12):m.start()]
            if "fun " in before or "import" in src[src.rfind("\n", 0, m.start()):m.start()]:
                continue
            args, body = call_span(src, m.start())
            whole = args + body
            if "hint(" in args or "note =" in whole or "/* value chip */" in args:
                continue  # a value chip only picks one value of its labelled row (a size, a tag): the row says what it is
            word = re.search(r'BtnLabel\(\s*"([^"]*)"', whole)
            if word and word.group(1) in PLAIN:
                continue
            # A chip's label is in its arguments, a button's in its content.
            if m.group(1) == "FilterChip" and "dayNames" in args:
                continue  # Mon … Sun: the day is its own note
            line = src.count("\n", 0, m.start()) + 1
            bad.append(f"{f}:{line}: {m.group(1)} {(body or args).strip()[:70]}")
        for m in re.finditer(r"\b(DangerButton|StopButton|SearchButton)\(", src):
            args, _ = call_span(src, m.start())
            if "note" not in args and not (m.group(1) == "SearchButton" and '"' in args):
                bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: {m.group(1)} without a note")
        for m in re.finditer(r"\bSearchButton \{", src):
            bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: SearchButton without its own note")
    # A note added to a button that already had a modifier must be chained onto it: two "modifier =" don't compile
    # (5.8.26: found by CI only after the push). Checked in every file.
    for f in sorted(root.rglob("*.kt")):
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(r"\b(TextButton|Button|OutlinedButton|FilterChip|AssistChip|IconButton|DangerButton|StopButton)\(", src):
            args, _ = call_span(src, m.start())
            depth, top = 0, []
            for ch in args[1:-1]:
                if ch in "({[":
                    depth += 1
                elif ch in ")}]":
                    depth -= 1
                top.append(ch if depth == 0 else " ")
            if len(re.findall(r"\bmodifier\s*=", "".join(top))) > 1:
                bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: {m.group(1)} with two modifiers")
    for b in bad:
        print(b)
    print(f"{len(bad)} button(s) without a long-press note in {len(DONE)} checked file(s)")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
