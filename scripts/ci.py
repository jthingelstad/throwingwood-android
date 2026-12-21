#!/usr/bin/env python3
"""Classify both sides of renames. Unrecognised inputs and manual runs get every job."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

FULL = {"android", "desktop", "golden", "package", "distribution"}


def plan(files):
    jobs = set()
    for path in files:
        if re.fullmatch(r"(?:[^/]+|docs/.+)\.md", path) or path.startswith("docs/desktop/"):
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


def tests():
    assert plan([]) == plan(["new-file"]) == plan(["app/build.gradle.kts"]) == FULL
    assert plan(["docs/PORTING.md"]) == set()
    assert plan(["desktop/src/test/Window.kt"]) == {"desktop"}
    assert plan(["desktop/steam/game_actions.vdf"]) == {"desktop", "package"}
    assert plan(["app/src/main/kotlin/A.kt"]) == {"android"}
    assert plan(["pitch/src/shared/kotlin/Pitch.kt"]) == {"android", "desktop"}
    assert plan(["engine/src/main/cpp/A.c", "README.md"]) == FULL
    assert plan(["input/src/androidMain/a.kt", "ui/src/desktopMain/b.kt"]) == {"android", "desktop", "package"}
    assert plan(["pitch/src/androidUnitTest/resources/platforms.json"]) == {"android", "desktop"}


if __name__ == "__main__":
    tests()
    if sys.argv[1:] == ["--test"]:
        print("selection tests passed")
        sys.exit()
    if sys.argv[1:] == ["--skip"]:
        selected = set()
    elif sys.argv[1:] == ["--full"]:
        selected = FULL
    else:
        paths = subprocess.check_output(["git", "diff", "--name-only", "--no-renames", "-z", *sys.argv[1:]])
        selected = plan([p for p in paths.decode().split("\0") if p])
    print(json.dumps(sorted(selected)))
    if "GITHUB_OUTPUT" in os.environ:
        with Path(os.environ["GITHUB_OUTPUT"]).open("a") as out:
            for key in sorted(FULL):
                print(f"{key}={str(key in selected).lower()}", file=out)
            print('windows=' + json.dumps(["desktop", "engine"] if "golden" in selected else ["desktop"]), file=out)
