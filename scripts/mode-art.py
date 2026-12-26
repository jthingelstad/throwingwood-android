"""Draw the web's mode pictures for the apps: Android and Compose open no SVG from assets.

scripts/vendor.py sync installs the web's SVGs in art/modes (SOURCES there). This draws each
one with Chrome at the size a screen needs into app/src/main/assets/modes, and writes which
SVG each picture was drawn from; `vendor.py check` fails when one has changed since.

    uv run --with pillow python scripts/mode-art.py
"""
import hashlib, json, os, subprocess, tempfile
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
FROM = ROOT/"art/modes"
TO = ROOT/"app/src/main/assets/modes"
CHROME = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")

def draw(svg, out, width, height, **save):
    with tempfile.TemporaryDirectory() as tmp:
        page = Path(tmp)/"page.html"
        page.write_text(f'<style>*{{margin:0}}svg{{display:block;width:{width}px;height:{height}px}}</style>'
                        + svg.read_text())
        shot = Path(tmp)/"shot.png"
        subprocess.run([CHROME, "--headless=new", "--hide-scrollbars", "--force-device-scale-factor=1",
                        "--default-background-color=00000000", f"--window-size={width},{height}",
                        f"--user-data-dir={tmp}/chrome", f"--screenshot={shot}", page.as_uri()],
                       check=True, capture_output=True, timeout=60)
        with Image.open(shot) as picture:
            assert picture.size == (width, height), picture.size
            picture.save(out, "WEBP", **save)

drawn = {}
for svg in sorted(FROM.glob("*.svg")):
    out = TO/(svg.stem+".webp")
    if svg.stem.endswith("-home"):
        draw(svg, out, 1500, 1000, quality=90, method=6)
    else:
        draw(svg, out, 600, 450, lossless=True, method=6)
    drawn[svg.name] = hashlib.sha256(svg.read_bytes()).hexdigest()
    print(out.name, out.stat().st_size)
(FROM/"drawn.json").write_text(json.dumps(drawn, indent=2, sort_keys=True)+"\n")
