#!/usr/bin/env python3
"""Make a receipt for one tested release input. Never signs, uploads or publishes."""
import hashlib
from engine_inventory import inspect
import json
from pathlib import Path
import re
import subprocess
import sys

def receipt(channel, path):
    if channel not in ("preview", "play", "steam-linux", "steam-macos", "steam-windows"):
        sys.exit("Unknown channel")
    expected = {"play": ".aab", "preview": ".apk"}.get(channel, ".tar.gz")
    if not path.is_file() or not path.name.endswith(expected) or not path.stat().st_size:
        sys.exit("Expected a nonempty " + expected)
    if channel.startswith("steam-") and path.name != "throwing-wood-" + channel[6:] + ".tar.gz":
        sys.exit("Depot name disagrees with channel")
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"]):
        sys.exit("Tracked files changed during packaging")
    app = Path("app/build.gradle.kts").read_text()
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1024*1024), b""):
            h.update(block)
    return dict(schema=1, engines=inspect(path), channel=channel, file=path.name, sha256=h.hexdigest(),
                commit=subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
                version=re.search(r'versionName = "([^"]+)"', app)[1],
                versionCode=int(re.search(r'versionCode = (\d+)', app)[1]) if not channel.startswith("steam") else None,
                engine=json.loads(Path("scripts/vendor.json").read_text())["engine"])


def goldens(path, info):
    """The arm64 goldens from scripts/device-goldens, for this commit and passed."""
    result = json.loads(Path(path).read_text())
    if result.get("commit") != info["commit"]:
        sys.exit("The goldens ran on another commit")
    if result.get("abi") != "arm64-v8a" or not result.get("passed") or not result.get("tests"):
        sys.exit("The arm64 goldens did not pass")
    if result.get("engines") != [e["tag"] for e in info["engines"]]:
        sys.exit("The goldens played other engines")
    return {k: result[k] for k in ("abi", "kind", "sdk", "engines", "tests", "failures", "skipped")}


if __name__ == "__main__":
    args = sys.argv[1:]
    proof = None
    if "--goldens" in args:
        i = args.index("--goldens")
        proof = args[i+1]
        del args[i:i+2]
    channel, artifact = args
    info = receipt(channel, Path(artifact))
    if proof:
        if channel != "play":
            sys.exit("Only the Play receipt records the arm64 goldens")
        info["goldens"] = goldens(proof, info)
    Path(artifact + ".manifest.json").write_text(json.dumps(info, indent=2) + "\n")
    print(info["sha256"], info["file"])
