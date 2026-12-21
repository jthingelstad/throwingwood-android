#!/usr/bin/env python3
"""The calls this app's Kotlin makes into the engine against engine.json's `calls`.

Since kubb-engine 3.3.1, `engine.json` lists every method `kubbCall` answers, with the
release it arrived in (kubb-engine docs/CLIENTS.md, "diff your wrappers"). Every call the
app makes must be in each carried engine's list. An engine whose engine.json has no
`calls` (before 3.3.1) is skipped with a note. scripts/fixtures/engine-main.json, a copy
of the engine's main, keeps the check live before the app takes such a tag.

The calls are read from the main sources (FORMS): `engine.call("x")`, Engine's own
`call("x")`, Session's `aim("x")` and `begin("x")` are the session's `x`; a Pitch's
`call("x")`, `callOn(lua, "x")` and `edit("x")` (and `r.call` in the lobby's screens) are
`pitch.x`. A name chosen in place (`if (a) "stepArc" else "stepSide"`) counts each name.
A name that is a parameter must be a known forwarder, so a new one fails until this
script reads its callers.

Usage: python3 scripts/engine_calls.py [engine.json ...]   (default: every carried engine)
"""
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
MODULES = ("engine", "renderer", "pitch", "ui", "app", "desktop", "input")
MAIN = re.compile(r"/src/(main|shared|commonMain|androidMain|desktopMain)/")
ASSETS = ROOT / "engine/src/main/assets"
ENGINE = "engine/src/shared/kotlin/com/throwingwood/engine/Engine.kt"
SESSION = "renderer/src/shared/kotlin/com/throwingwood/renderer/Session.kt"
PITCH = "pitch/src/shared/kotlin/com/throwingwood/pitch/Pitch.kt"
# Every way a name reaches the engine: (pattern before the argument list, the files it
# applies in (None: all), the argument that names the method, the namespace).
# A receiver group of `r` (a Pitch in the lobby's screens) reads as the pitch's call.
FORMS = [
    (re.compile(r'(?P<receiver>[A-Za-z_?!)\]]+)\.call\('), None, 0, ""),
    (re.compile(r'(?<![.\w])call\('), {ENGINE}, 0, ""),
    (re.compile(r'(?<![.\w])call\('), {PITCH}, 0, "pitch."),
    (re.compile(r'(?<![.\w])callOn\('), {PITCH}, 1, "pitch."),
    (re.compile(r'\.aim\('), None, 0, ""),
    (re.compile(r'(?<![.\w])begin\('), {SESSION}, 0, ""),
    (re.compile(r'(?<!prefs)\.edit\('), None, 0, "pitch."),
]
# The calls whose name is a parameter: each forwards its callers' names, read above.
FORWARDERS = {
    (SESSION, "method"), (PITCH, "method"), (PITCH, '"pitch.$method"'),
}
NAME = re.compile(r'"([A-Za-z][A-Za-z.]*)"')


def sources(root=ROOT):
    for module in MODULES:
        for path in sorted((root / module).rglob("*.kt")):
            rel = path.relative_to(root).as_posix()
            if MAIN.search("/" + rel):
                yield rel, path.read_text()


def arguments(text, start):
    """The top-level arguments of the call whose list opens at text[start]."""
    args, depth, quote, current = [], 0, False, ""
    for i in range(start, len(text)):
        c = text[i]
        if quote:
            current += c
            if c == '"' and text[i - 1] != "\\":
                quote = False
            continue
        if c == '"':
            quote = True
        elif c in "([{":
            depth += 1
            if depth == 1:
                continue
        elif c in ")]}":
            depth -= 1
            if depth == 0:
                return [a.strip() for a in args + [current]]
        elif c == "," and depth == 1:
            args.append(current)
            current = ""
            continue
        current += c
    return []


def called(files):
    """Each engine call the sources make, with the files that make it."""
    found = {}
    for rel, text in files:
        for pattern, where, index, namespace in FORMS:
            if where is not None and rel not in where:
                continue
            for m in pattern.finditer(text):
                if text[:m.start()].rstrip().endswith("fun"):
                    continue
                args = arguments(text, m.end() - 1)
                if len(args) <= index or not args[index]:
                    continue
                arg = args[index]
                prefix = "pitch." if m.groupdict().get("receiver") == "r" else namespace
                names = NAME.findall(arg)
                literal = NAME.fullmatch(arg) is not None
                if not names or (not literal and "$" in arg):
                    if (rel, arg) not in FORWARDERS:
                        line = text[:m.start()].count("\n") + 1
                        raise ValueError(f"{rel}:{line}: an engine call with a computed name ({arg}); "
                                         "teach scripts/engine_calls.py its names")
                    continue
                for name in names:
                    found.setdefault(prefix + name, set()).add(rel)
    return found


def listed(manifest):
    calls = manifest.get("calls")
    return None if calls is None else {c["name"] for c in calls}


def carried():
    yield ASSETS / "Engine/engine.json"
    yield from sorted((ASSETS / "Engines").glob("*/engine.json"))


def check(paths):
    used = called(sources())
    problems, notes = [], []
    for path in paths:
        manifest = json.loads(Path(path).read_text())
        calls = listed(manifest)
        where = Path(path).relative_to(ROOT) if Path(path).is_relative_to(ROOT) else path
        if calls is None:
            notes.append(f"note: engine {manifest['version']} ({where}) lists no calls (before 3.3.1): skipped")
            continue
        missing = sorted(set(used) - calls)
        for name in missing:
            problems.append(f"engine {manifest['version']} ({where}) has no call {name}, made in {', '.join(sorted(used[name]))}")
        if not missing:
            notes.append(f"engine {manifest['version']} ({where}): all {len(used)} calls listed")
    return problems, notes


if __name__ == "__main__":
    targets = sys.argv[1:] or [*carried(), ROOT / "scripts/fixtures/engine-main.json"]
    problems, notes = check(targets)
    print("\n".join(notes))
    if problems:
        sys.exit("\n".join(problems))
