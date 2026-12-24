#!/usr/bin/env python3
"""Classify both sides of renames. Unrecognised inputs and manual runs get every job."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

FULL = {"android", "desktop", "golden", "package", "distribution", "emulator", "native"}
# The JVM goldens' shards by runner, sized for CI's five minutes (Windows is the slowest).
SHARDS = {"ubuntu-latest": 3, "macos-latest": 2, "windows-latest": 3}
DEVICE_SHARDS = 6
MAC = "macos-latest"
# GitHub gives the account five Macs at a time, for every repository. A pull request waits for
# them only for a file that may build differently there: the native libraries, a module's build,
# the app image's checks and anything unknown. The files below get every other job, and the
# push that merges them runs the Macs (after_pr), as it does for the files plan() knows.
NO_MAC = re.compile(r"(engine|renderer)/src/(main|androidTest)/assets/|gradle/wrapper/|\.github/|"
                    r"scripts/(?!check-app-image$|check-desktop-native$|stage-desktop-natives$)")
# What the emulator's instrumented tests exercise: the app, its screens and their input.
UI = re.compile(r"app/src/(main|androidTest)/|(ui|renderer)/src/(androidMain|shared|main)/|input/src/(androidMain|commonMain)/")


def plan(files):
    jobs = set()
    for path in files:
        if re.fullmatch(r"(?:[^/]+|docs/.+)\.md", path) or path.startswith("docs/desktop/"):
            continue
        if UI.match(path):
            jobs.add("emulator")
        if re.match(r"engine/src/(shared|golden|androidMain|androidInstrumentedTest|desktopMain|desktopTest)/kotlin/", path):
            # the engine's Kotlin side: the goldens on Linux, Windows and the emulator, not
            # the macOS run, which is for the native library and the engines' own files
            jobs.update(("android", "desktop", "golden", "emulator"))
            continue
        if path.startswith("desktop/src/test/") or re.match(r"(pitch|input|renderer|ui)/src/desktopTest/", path):
            jobs.add("desktop")
        elif path.startswith(("desktop/src/main/", "desktop/steam/")) or re.match(
                r"(pitch|input|renderer|ui)/src/desktopMain/", path):
            jobs.update(("desktop", "package"))
        elif path.startswith(("app/src/main/res/", "app/src/main/assets/")):
            # ui also reads the app's resources. Vendor checks always run.
            jobs.update(("android", "desktop", "package", "distribution"))
        elif path.startswith(("app/src/main/AndroidManifest", "app/src/preview/", "app/src/selfBuilt/", "app/src/release/")):
            jobs.update(("android", "distribution"))
        elif path.startswith("pitch/src/androidUnitTest/resources/"):
            # the web's contract files: the desktop and input tests read them too
            jobs.update(("android", "desktop"))
        elif path.startswith(("app/src/main/kotlin/", "app/src/androidTest/", "app/src/test/")) or re.match(
                r"(pitch|input|renderer|ui)/src/android(Main|UnitTest|InstrumentedTest)/", path):
            jobs.add("android")
        elif re.match(r"(pitch|input|renderer|ui)/src/(shared|commonMain|commonTest)/", path):
            jobs.update(("android", "desktop"))
        else:
            return FULL.copy()
    return jobs if files else FULL.copy()


def needs_macs(files):
    """Whether a pull request with these files waits for the Macs."""
    return not files or any("/cpp/" in path or plan([path]) == FULL and not NO_MAC.match(path) for path in files)


def outputs(selected, macs):
    """The workflow's flags and its matrices: [selected] for Linux, Windows and the emulator,
    [macs] for the Mac jobs. A Mac plays the goldens only when the engines' own files change."""
    goldens = [dict(os=os, shard=f"{k}/{n}") for os, n in SHARDS.items()
               if ("golden" in selected if os != MAC else {"golden", "native"} <= macs) for k in range(n)]
    engine = (["ubuntu-latest"] if "desktop" in selected else []) + ([MAC] if "desktop" in macs else [])
    package = (["ubuntu-latest", "windows-latest"] if "package" in selected else []) + ([MAC] if "package" in macs else [])
    device = (["ui"] if "emulator" in selected else []) + \
        ([f"golden {k}/{DEVICE_SHARDS}" for k in range(DEVICE_SHARDS)] if "golden" in selected else [])
    flags = {**{key: key in selected for key in FULL - {"native", "emulator"}},
             "golden": goldens, "engine": engine, "package": package, "phone": device}
    return {**{key: str(bool(value)).lower() for key, value in sorted(flags.items())},
            "engines": json.dumps(engine or ["none"]),
            "packages": json.dumps(package or ["none"]),
            "goldens": json.dumps(dict(include=goldens) if goldens else dict(include=[dict(os="none", shard="none")])),
            "device": json.dumps(device or ["none"])}


def after_pr(files):
    """A push the PR's run already checked: the emulator and the Macs, if the PR left them out."""
    selected = plan(files)
    return ({"emulator"} if "android" in selected and "emulator" not in selected else set(),
            set() if needs_macs(files) else selected)


def tests():
    assert plan([]) == plan(["new-file"]) == plan(["app/build.gradle.kts"]) == FULL
    assert plan(["docs/PORTING.md"]) == set()
    assert plan(["desktop/src/test/Window.kt"]) == {"desktop"}
    assert plan(["desktop/steam/game_actions.vdf"]) == {"desktop", "package"}
    assert plan(["app/src/main/kotlin/A.kt"]) == {"android", "emulator"}
    assert plan(["app/src/test/A.kt"]) == {"android"}
    assert plan(["pitch/src/shared/kotlin/Pitch.kt"]) == {"android", "desktop"}
    assert plan(["pitch/src/androidMain/kotlin/A.kt"]) == {"android"}
    assert plan(["ui/src/shared/kotlin/Home.kt"]) == {"android", "desktop", "emulator"}
    assert plan(["engine/src/main/cpp/A.c", "README.md"]) == FULL
    assert plan(["engine/src/shared/kotlin/Engine.kt"]) == {"android", "desktop", "golden", "emulator"}
    assert plan(["input/src/androidMain/a.kt", "ui/src/desktopMain/b.kt"]) == {"android", "desktop", "package", "emulator"}
    full = outputs(FULL, FULL)
    assert len(json.loads(full["goldens"])["include"]) == 8 and json.loads(full["device"]) == ["ui", *(f"golden {k}/6" for k in range(6))]
    kotlin = plan(["engine/src/shared/kotlin/Engine.kt"])
    assert {g["os"] for g in json.loads(outputs(kotlin, kotlin)["goldens"])["include"]} == {"ubuntu-latest", "windows-latest"}
    desktop = outputs({"desktop"}, set())
    assert desktop["device"] == '["none"]' and "none" in desktop["goldens"] and desktop["golden"] == desktop["phone"] == "false"
    # a pull request leaves the Macs out, unless it changes what they build
    assert MAC in full["goldens"] and MAC in full["engines"] and MAC in full["packages"]
    assert MAC not in "".join(outputs(FULL, set()).values())
    for path in ("engine/src/main/cpp/A.c", "engine/src/main/cpp/lua/lvm.c", "input/src/desktopMain/cpp/pads.c",
                 "engine/build.gradle.kts", "scripts/check-app-image", "desktop/build.gradle.kts", "new-file"):
        assert needs_macs([path]), path
    for path in ("engine/src/main/assets/Engine/session/api.lua", "ui/src/shared/kotlin/Home.kt",
                 "gradle/wrapper/gradle-wrapper.properties", ".github/workflows/check.yml", "scripts/vendor.json", "docs/PORTING.md"):
        assert not needs_macs([path]), path
    # and the push that merges it runs them, with nothing the pull request already ran
    rest, macs = after_pr(["engine/src/main/assets/Engine/session/api.lua"])
    merged = outputs(rest, macs)
    assert (rest, macs) == (set(), FULL)
    assert merged["engines"] == merged["packages"] == json.dumps([MAC])
    assert {g["os"] for g in json.loads(merged["goldens"])["include"]} == {MAC}
    assert merged["android"] == merged["desktop"] == merged["phone"] == "false"
    assert after_pr(["engine/src/main/cpp/A.c"]) == (set(), set()) and after_pr(["docs/PORTING.md"]) == (set(), set())
    assert after_pr(["pitch/src/shared/kotlin/Pitch.kt"]) == ({"emulator"}, {"android", "desktop"})
    assert plan(["pitch/src/androidUnitTest/resources/platforms.json"]) == {"android", "desktop"}


if __name__ == "__main__":
    tests()
    if sys.argv[1:] == ["--test"]:
        print("selection tests passed")
        sys.exit()
    if sys.argv[1:] == ["--skip"]:
        selected, macs = set(), set()
    elif sys.argv[1:2] == ["--after-pr"]:
        paths = subprocess.check_output(["git", "diff", "--name-only", "--no-renames", "-z", *sys.argv[2:]])
        selected, macs = after_pr([p for p in paths.decode().split("\0") if p])
    elif sys.argv[1:] == ["--full"]:
        selected = macs = FULL
    else:
        paths = subprocess.check_output(["git", "diff", "--name-only", "--no-renames", "-z", *sys.argv[1:]])
        files = [p for p in paths.decode().split("\0") if p]
        selected = plan(files)
        macs = selected if needs_macs(files) else set()
    print(json.dumps(dict(selected=sorted(selected), macs=sorted(macs))))
    if "GITHUB_OUTPUT" in os.environ:
        with Path(os.environ["GITHUB_OUTPUT"]).open("a") as out:
            for key, value in outputs(selected, macs).items():
                print(f"{key}={value}", file=out)
