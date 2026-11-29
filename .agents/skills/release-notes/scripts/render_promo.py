#!/usr/bin/env python3
"""Render the release promo picture (1920x1080 PNG) with headless Chrome.

Usage: python3 render_promo.py <promo.json> <out.png> [--device y1-black|y1-silver|y2-black|y2-silver]

The JSON fields are in references/promo-picture.md; assets/promo/example.json is a full example.
A relative "screen" path is read from the folder of the JSON file.
Exit 0: PNG written, layout OK. Exit 2: PNG written, but the layout check found problems
(listed on stderr). Exit 1: no PNG.
"""
import html
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

TEMPLATE = Path(__file__).resolve().parent.parent / "assets" / "promo" / "promo.html"
WIDTH, HEIGHT = 1920, 1080
# Time that Chrome gives the page to load the fonts (Google Fonts) and the screenshot.
VIRTUAL_TIME_MS = 6000
CHROME_TIMEOUT_S = 90


def find_chrome():
    env = os.environ.get("CHROME")
    if env:
        return env
    mac = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
    if os.path.exists(mac):
        return mac
    for name in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser"):
        path = shutil.which(name)
        if path:
            return path
    sys.exit("Chrome not found. Install Google Chrome or Chromium, or set CHROME=/path/to/chrome.")


def run_chrome(chrome, profile, *args):
    cmd = [chrome, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--no-first-run",
           f"--user-data-dir={profile}", "--force-device-scale-factor=1",
           f"--window-size={WIDTH},{HEIGHT}", f"--virtual-time-budget={VIRTUAL_TIME_MS}", *args]
    return subprocess.run(cmd, capture_output=True, text=True, timeout=CHROME_TIMEOUT_S)


def png_size(path):
    with open(path, "rb") as f:
        head = f.read(24)
    if head[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    return struct.unpack(">II", head[16:24])


def main():
    args = sys.argv[1:]
    device = None
    if "--device" in args:
        i = args.index("--device")
        if i + 1 >= len(args):
            sys.exit("--device needs a value: y1-black, y1-silver, y2-black or y2-silver.")
        device = args[i + 1]
        del args[i:i + 2]
    if len(args) != 2:
        sys.exit(__doc__)
    data_path, out = Path(args[0]).resolve(), Path(args[1]).resolve()
    try:
        data = json.loads(data_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        sys.exit(f"Cannot read {data_path}: {e}")
    if device:
        data["device"] = device
    for key in ("headline", "bullets", "screen"):
        if not data.get(key):
            sys.exit(f'{data_path}: "{key}" is missing.')
    screen = Path(data["screen"])
    if not screen.is_absolute():
        screen = data_path.parent / screen
    if not screen.exists():
        sys.exit(f"Screenshot not found: {screen}")
    data["screen"] = screen.resolve().as_uri()

    page = TEMPLATE.read_text(encoding="utf-8")
    page, n = re.subn(r"/\*PROMO_DATA\*/.*?/\*END_PROMO_DATA\*/",
                      lambda _: json.dumps(data, ensure_ascii=False).replace("</", "<\\/"), page, flags=re.S)
    if n != 1:
        sys.exit(f"{TEMPLATE}: data marker not found.")

    chrome = find_chrome()
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="classy-promo-") as tmp:
        html_path = Path(tmp) / "promo.html"
        html_path.write_text(page, encoding="utf-8")
        url = html_path.as_uri()
        profile = Path(tmp) / "profile"

        dom = run_chrome(chrome, profile, "--dump-dom", url).stdout
        match = re.search(r'data-check="([^"]*)"', dom)
        check = html.unescape(match.group(1)) if match else "the page did not finish the check (fonts or screenshot not loaded?)"

        # Headless Chrome can leave an area unpainted in one render (seen as dark blocks). A good render is the same
        # each time: render until two agree (at most three), and keep that one.
        shots = []
        for i in range(3):
            path = Path(tmp) / f"shot{i}.png"
            shot = run_chrome(chrome, profile, f"--screenshot={path}", url)
            if not path.exists():
                sys.exit(f"Chrome wrote no PNG.\n{shot.stderr[-2000:]}")
            data_png = path.read_bytes()
            if data_png in shots:
                break
            shots.append(data_png)
        else:
            sys.exit("Three renders were all different (Chrome left areas unpainted): render again.")
        out.write_bytes(data_png)

    size = png_size(out)
    if size != (WIDTH, HEIGHT):
        sys.exit(f"{out}: size is {size}, not {WIDTH}x{HEIGHT}.")
    print(f"Wrote {out} ({WIDTH}x{HEIGHT}, {data.get('device', 'y1-black')}).")
    if check != "ok":
        print("Layout problems:\n- " + check.replace("\n", "\n- "), file=sys.stderr)
        sys.exit(2)
    print("Layout check: OK. Now look at the PNG.")


if __name__ == "__main__":
    main()
