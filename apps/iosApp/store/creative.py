#!/usr/bin/env python3
"""Renders the App Store product page header and search results images (iOS 27 creative assets).

    python3 apps/iosApp/store/creative.py --bezel "/Volumes/Bezel-iPhone-18/PNG/iPhone 18 Pro Max/iPhone 18 Pro Max - Black - Portrait.png" \
        --screen path/to/screenshot-1320x2868.png [--debug]

Writes apps/iosApp/store/screenshots/creative/appstore_{universal,header,search}.png at the sizes App Store
Connect asks for, without an alpha channel. --debug also writes *_debug.png with the safe area drawn.

The device is Apple's own product bezel, used as Apple's App Store marketing guidelines require: unmodified
(only scaled), upright, whole, inside the safe area so no placement crops it, with no added shadow or
reflection, and with copy beside it, not on it. The bezel is not in the repository: the Apple Design
Resources license does not allow redistributing it. Download "iPhone 18" from
https://developer.apple.com/design/resources/#product-bezels and pass its PNG.

The screen should be a 1320 x 2868 simulator screenshot (iPhone 17/18 Pro Max) showing only fictional
accounts, a full battery that is not charging, and the latest iOS (screenshots.sh sets the status bar).

Needs macOS (sips) and Google Chrome.
"""
import argparse
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
DEFAULT_ICON = os.path.join(REPO, "apps/iosApp/xcode/Amethyst/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png")

# App Store Connect creative assets: canvas and art safe area (x, y, w, h).
SPECS = {
    "universal": dict(w=5244, h=2950, safe=(1921, 660, 1402, 962)),
    "header": dict(w=3840, h=1646, safe=(1097, 493, 1646, 661)),
    "search": dict(w=3840, h=2560, safe=(836, 765, 2168, 1030)),
}

# iPhone 18 Pro Max portrait bezel: image size and its transparent screen opening, measured.
BEZEL_W, BEZEL_H = 1470, 3000
SCREEN_X, SCREEN_Y, SCREEN_W, SCREEN_H = 75, 66, 1320, 2868
# Corner radius for the screenshot: small enough that the bezel's frame covers its corners from inside,
# large enough that they stay within the phone's outer edge (a larger one shows the background between
# screen and frame, a square one pokes out past the rounded body).
SCREEN_RADIUS = 150

TAGLINE = ("Your keys.", "Your relays.", "Your feed.")


def size_of(path):
    out = subprocess.run(["sips", "-g", "pixelWidth", "-g", "pixelHeight", path], capture_output=True, text=True, check=True).stdout
    vals = [int(line.split()[-1]) for line in out.splitlines() if "pixel" in line]
    return vals[0], vals[1]


def html(spec, debug):
    w, h = spec["w"], spec["h"]
    sx, sy, sw, sh = spec["safe"]
    ph = sh * 0.96
    k = ph / BEZEL_H
    pw = BEZEL_W * k
    px = sx + sw * 0.04
    py = sy + (sh - ph) / 2
    tx = px + pw + sw * 0.07
    tw = sx + sw - tx - sw * 0.02
    f = min(tw / 6.2, sh / 5.4)
    ic = f * 1.25
    gx, gy = px + pw / 2, py + ph / 2
    outline = (
        f'<div style="position:absolute;left:{sx}px;top:{sy}px;width:{sw}px;height:{sh}px;'
        f'outline:{max(4, w // 600)}px dashed #0f0"></div>'
        if debug
        else ""
    )
    lines = "<br>".join(TAGLINE[:-1]) + f'<br><span class="dim">{TAGLINE[-1]}</span>'
    return f"""<!doctype html><html><head><meta charset="utf-8"><style>
html,body{{margin:0;width:{w}px;height:{h}px;overflow:hidden;background:#0e0818}}
.bg{{position:absolute;inset:0;background:
 radial-gradient(circle {h * 0.75:.0f}px at {gx:.0f}px {gy:.0f}px, rgba(124,58,237,.38) 0%, rgba(124,58,237,0) 70%),
 radial-gradient(circle {w * 0.55:.0f}px at {w * 0.5:.0f}px {h * 1.1:.0f}px, rgba(76,29,149,.35) 0%, rgba(76,29,149,0) 70%),
 #0e0818}}
.phone{{position:absolute;left:{px:.0f}px;top:{py:.0f}px;width:{pw:.0f}px;height:{ph:.0f}px}}
.phone img{{position:absolute}}
.txt{{position:absolute;left:{tx:.0f}px;top:{sy}px;width:{tw:.0f}px;height:{sh}px;display:flex;flex-direction:column;
 justify-content:center;font-family:-apple-system,"SF Pro Display","Helvetica Neue",sans-serif;color:#f4efff}}
.brand{{display:flex;align-items:center;gap:{f * 0.4:.0f}px;margin-bottom:{f * 0.55:.0f}px}}
.brand img{{width:{ic:.0f}px;height:{ic:.0f}px;border-radius:{ic * 0.2237:.0f}px}}
.brand span{{font-size:{f * 0.9:.0f}px;font-weight:700;letter-spacing:{-f * 0.01:.1f}px}}
.tag{{font-size:{f:.0f}px;font-weight:600;line-height:1.12;letter-spacing:{-f * 0.015:.1f}px}}
.tag .dim{{color:#b9a6e8}}
</style></head><body>
<div class="bg"></div>
<div class="phone">
  <img src="screen.png" style="left:{SCREEN_X * k:.2f}px;top:{SCREEN_Y * k:.2f}px;width:{SCREEN_W * k:.2f}px;height:{SCREEN_H * k:.2f}px;border-radius:{SCREEN_RADIUS * k:.2f}px">
  <img src="bezel.png" style="left:0;top:0;width:{pw:.2f}px;height:{ph:.2f}px">
</div>
<div class="txt">
  <div class="brand"><img src="icon.png"><span>Amethyst</span></div>
  <div class="tag">{lines}</div>
</div>
{outline}
</body></html>"""


def render(work, name, w, h):
    shot = os.path.join(work, name + ".png")
    subprocess.run(
        [CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
         "--allow-file-access-from-files", f"--user-data-dir={os.path.join(work, 'chrome')}",
         f"--window-size={w},{h}", f"--screenshot={shot}", "file://" + os.path.join(work, name + ".html")],
        capture_output=True, check=True,
    )
    return shot


def without_alpha(src, dst):
    # App Store Connect rejects an alpha channel; a JPEG round trip at full quality drops it.
    tmp = dst + ".jpg"
    subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "100", src, "--out", tmp], capture_output=True, check=True)
    subprocess.run(["sips", "-s", "format", "png", tmp, "--out", dst], capture_output=True, check=True)
    os.remove(tmp)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--bezel", required=True, help="iPhone 18 Pro Max portrait PNG from Apple's product bezels")
    ap.add_argument("--screen", required=True, help="1320 x 2868 screenshot to put on the device")
    ap.add_argument("--icon", default=DEFAULT_ICON)
    ap.add_argument("--out", default=os.path.join(HERE, "screenshots", "creative"))
    ap.add_argument("--debug", action="store_true", help="also write *_debug.png with the safe area outlined")
    a = ap.parse_args()

    if not os.path.exists(CHROME):
        sys.exit(f"Google Chrome not found at {CHROME}")
    if size_of(a.bezel) != (BEZEL_W, BEZEL_H):
        sys.exit(f"{a.bezel} is not the {BEZEL_W} x {BEZEL_H} iPhone 18 Pro Max portrait bezel this layout is measured for")
    if size_of(a.screen) != (SCREEN_W, SCREEN_H):
        sys.exit(f"{a.screen} must be {SCREEN_W} x {SCREEN_H} (an iPhone 17/18 Pro Max screenshot)")

    os.makedirs(a.out, exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        shutil.copy(a.bezel, os.path.join(work, "bezel.png"))
        shutil.copy(a.screen, os.path.join(work, "screen.png"))
        shutil.copy(a.icon, os.path.join(work, "icon.png"))
        for name, spec in SPECS.items():
            for debug in ([False, True] if a.debug else [False]):
                tag = name + ("_debug" if debug else "")
                with open(os.path.join(work, tag + ".html"), "w") as f:
                    f.write(html(spec, debug))
                shot = render(work, tag, spec["w"], spec["h"])
                dst = os.path.join(a.out, f"appstore_{tag}.png")
                without_alpha(shot, dst)
                print(f"{dst}  {spec['w']} x {spec['h']}")


if __name__ == "__main__":
    main()
