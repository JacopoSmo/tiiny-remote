#!/usr/bin/env python3
"""Settings are saved from the settings as they are now (5.8.44), never from a copy kept from earlier: a save from
an old copy writes every field and undoes what changed meanwhile (the Tiiny's two addresses changing places, say).
Every saveSettings(…) call starts from the current settings: settings.copy(…), s.settings.copy(…), cur.copy(…),
current() or a change applied to vm.state.value.settings. Fails the build for another form.
Usage: settings_saves.py <source dir>"""
import glob, os, re, sys

OK = re.compile(r'saveSettings\(\s*(settings\.copy\(|s\.settings\.copy\(|cur\.copy\(|current\(\)|change\(vm\.state\.value\.settings\)|vm\.state\.value\.settings\.copy\(|_state\.value\.settings\.copy\()')
bad = 0
for f in sorted(glob.glob(os.path.join(sys.argv[1], '**', '*.kt'), recursive=True)):
    for n, line in enumerate(open(f, encoding='utf-8'), 1):
        if 'saveSettings(' not in line or 'fun saveSettings' in line or line.lstrip().startswith(('//', '*')):
            continue
        for m in re.finditer(r'saveSettings\(', line):
            if not OK.match(line, m.start()):
                bad += 1
                print(f"{f}:{n}: saved from something else than the current settings: {line.strip()[:120]}")
print(f"{bad} save(s) of settings not from the current ones")
sys.exit(1 if bad else 0)
