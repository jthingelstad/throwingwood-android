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
DEVICE_SHARDS = 4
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


def outputs(selected):
    """The workflow's flags and its two matrices."""
    goldens = [dict(os=os, shard=f"{k}/{n}") for os, n in SHARDS.items()
               if "golden" in selected and (os != "macos-latest" or "native" in selected) for k in range(n)]
    device = (["ui"] if "emulator" in selected else []) + \
        ([f"golden {k}/{DEVICE_SHARDS}" for k in range(DEVICE_SHARDS)] if "golden" in selected else [])
    return {**{key: str(key in selected).lower() for key in sorted(FULL)},
            "goldens": json.dumps(dict(include=goldens) if goldens else dict(include=[dict(os="none", shard="none")])),
            "device": json.dumps(device or ["none"])}


def after_pr(selected):
    """A push the PR's run already checked: only the emulator, if the PR left it out."""
    return {"emulator"} if "android" in selected and "emulator" not in selected else set()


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
    full = outputs(FULL)
    assert len(json.loads(full["goldens"])["include"]) == 8 and json.loads(full["device"]) == ["ui", "golden 0/4", "golden 1/4", "golden 2/4", "golden 3/4"]
    kotlin = json.loads(outputs(plan(["engine/src/shared/kotlin/Engine.kt"]))["goldens"])["include"]
    assert {g["os"] for g in kotlin} == {"ubuntu-latest", "windows-latest"}
    assert outputs({"desktop"})["device"] == '["none"]' and "none" in outputs({"desktop"})["goldens"]
    assert after_pr({"android", "desktop"}) == {"emulator"} and after_pr(FULL) == after_pr({"desktop"}) == set()
    assert plan(["pitch/src/androidUnitTest/resources/platforms.json"]) == {"android", "desktop"}


if __name__ == "__main__":
    tests()
    if sys.argv[1:] == ["--test"]:
        print("selection tests passed")
        sys.exit()
    if sys.argv[1:] == ["--skip"]:
        selected = set()
    elif sys.argv[1:2] == ["--after-pr"]:
        paths = subprocess.check_output(["git", "diff", "--name-only", "--no-renames", "-z", *sys.argv[2:]])
        selected = after_pr(plan([p for p in paths.decode().split("\0") if p]))
    elif sys.argv[1:] == ["--full"]:
        selected = FULL
    else:
        paths = subprocess.check_output(["git", "diff", "--name-only", "--no-renames", "-z", *sys.argv[1:]])
        selected = plan([p for p in paths.decode().split("\0") if p])
    print(json.dumps(sorted(selected)))
    if "GITHUB_OUTPUT" in os.environ:
        with Path(os.environ["GITHUB_OUTPUT"]).open("a") as out:
            for key, value in outputs(selected).items():
                print(f"{key}={value}", file=out)
