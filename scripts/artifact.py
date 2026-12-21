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


if __name__ == "__main__":
    channel, artifact = sys.argv[1:]
    info = receipt(channel, Path(artifact))
    Path(artifact + ".manifest.json").write_text(json.dumps(info, indent=2) + "\n")
    print(info["sha256"], info["file"])
