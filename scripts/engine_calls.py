#!/usr/bin/env python3
"""The calls this app's Kotlin makes into the engine against engine.json's `calls`.

Since kubb-engine 3.3.1, `engine.json` lists every method `kubbCall` answers, with the
release it arrived in (kubb-engine docs/CLIENTS.md, "diff your wrappers"). Every call the
app makes must be in each carried engine's list. An engine whose engine.json has no
`calls` (before 3.3.1) is skipped with a note. scripts/fixtures/engine-main.json, a copy
of the engine's main, keeps the check live before the app takes such a tag.

The calls are read from the main sources: `engine.call("x")` and Session's `aim("x")` and
`begin("x")` are the session's `x`; a Pitch's `call("x")` (`r` in the lobby's screens) and
its `callOn(lua, "x")` are `pitch.x`. A call with a computed name must be a known
forwarder, so a new one fails until this script reads its names.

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
FORWARDERS = {
    "renderer/src/shared/kotlin/com/throwingwood/renderer/Session.kt": {
        "engine.call(method,args)",
        'val f = engine.call(method,args.put("slice",obj("budgetMs" to 4)))',
    },
    "pitch/src/shared/kotlin/com/throwingwood/pitch/Pitch.kt": {
        'private fun callOn(lua: Lua,method: String,args: JSONObject)=lua.call("pitch.$method",args).opt("value")',
    },
}
LITERAL = r'"([A-Za-z.]+)"'
COMPUTED = re.compile(r'\.call\((?!' + LITERAL + r')')


def sources(root=ROOT):
    for module in MODULES:
        for path in sorted((root / module).rglob("*.kt")):
            rel = path.relative_to(root).as_posix()
            if MAIN.search("/" + rel):
                yield rel, path.read_text()


def called(files):
    """Each engine call the sources make, with the files that make it."""
    found = {}
    def add(name, rel):
        found.setdefault(name, set()).add(rel)
    for rel, text in files:
        for receiver, name in re.findall(r'([A-Za-z_?!)\]]+)\.call\(' + LITERAL, text):
            add("pitch." + name if receiver == "r" else name, rel)
        if rel.endswith("/pitch/Pitch.kt"):
            for name in re.findall(r'(?<![.\w])call\(' + LITERAL, text):
                add("pitch." + name, rel)
            for name in re.findall(r'callOn\([^,]+,' + LITERAL, text):
                add("pitch." + name, rel)
        for name in re.findall(r'(?:\.aim|(?<![.\w])begin)\(' + LITERAL, text):
            add(name, rel)
        for line in text.splitlines():
            if COMPUTED.search(line) and line.strip() not in FORWARDERS.get(rel, ()):
                raise ValueError(f"{rel}: an engine call with a computed name; teach scripts/engine_calls.py its names: {line.strip()}")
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
