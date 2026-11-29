#!/usr/bin/env python3
"""
Drives the Android app on an emulator over adb for a hand-run or agent-run test: find a node by its
text, tap it, type, screenshot, and mark the step in the device's log.

    python3 tools/device-run/ui.py dump  <device> [name]         dump the screen, print its text nodes
    python3 tools/device-run/ui.py has   <device> <text>...      for each text: is a node with it on screen
    python3 tools/device-run/ui.py tap   <device> <text> [n]     tap the n-th (0-based) node with the text
    python3 tools/device-run/ui.py tapxy <device> <x> <y>
    python3 tools/device-run/ui.py swipe <device> <x1> <y1> <x2> <y2> [ms]   scroll; 300 ms by default
    python3 tools/device-run/ui.py wait  <device> <text> [present|absent] [seconds]
    python3 tools/device-run/ui.py type  <device> <text>         into the focused field
    python3 tools/device-run/ui.py key   <device> <keycode>      e.g. KEYCODE_BACK
    python3 tools/device-run/ui.py shot  <device> <name>         screenshot to <out>/<name>.png
    python3 tools/device-run/ui.py mark  <device> <text>         write a step mark to the device's log
    python3 tools/device-run/ui.py home  <device>                back to the app's Home tab, never leaving the app

<device> is an adb serial (emulator-5554) or an alias from DEVICE_RUN_DEVICES, which defaults to
"A=emulator-5554,B=emulator-5556". A text matches a node whose text or content description contains
it, ignoring case; "=Text" matches the whole label. Add --dry-run to tap to print the target only.

Environment: DEVICE_RUN_OUT (dumps and screenshots, default /tmp/amethyst-device-run),
DEVICE_RUN_MARK_TAG (default DEVRUN), DEVICE_RUN_PACKAGE (default com.vitorpamplona.amethyst.debug).

The screen is read from `uiautomator dump`, parsed as XML: attribute order varies between dumps, so
a regular expression misses nodes. The old dump is deleted first, or a failed dump would be read as
the current screen. Every adb call names its device: a real phone may be attached too.
"""
import os
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

OUT = os.environ.get("DEVICE_RUN_OUT", "/tmp/amethyst-device-run")
MARK_TAG = os.environ.get("DEVICE_RUN_MARK_TAG", "DEVRUN")
PACKAGE = os.environ.get("DEVICE_RUN_PACKAGE", "com.vitorpamplona.amethyst.debug")
DEVICES = dict(pair.split("=", 1) for pair in os.environ.get("DEVICE_RUN_DEVICES", "A=emulator-5554,B=emulator-5556").split(",") if "=" in pair)
REMOTE_DUMP = "/sdcard/ui.xml"


def serial(device):
    return DEVICES.get(device, device)


def adb(device, *args, check=True):
    return subprocess.run(["adb", "-s", serial(device), *args], capture_output=True, text=True, check=check)


def dump(device, name="dump"):
    """The screen's node tree, and the local file it was saved to."""
    result = None
    for _ in range(4):
        adb(device, "shell", "rm", "-f", REMOTE_DUMP, check=False)
        result = adb(device, "shell", "uiautomator", "dump", REMOTE_DUMP, check=False)
        if "dumped" in result.stdout + result.stderr:
            break
        time.sleep(1.5)  # the screen was animating: uiautomator needs it idle
    else:
        sys.exit(f"dump failed on {serial(device)}: {result.stdout} {result.stderr}")
    folder = os.path.join(OUT, "dumps")
    os.makedirs(folder, exist_ok=True)
    path = os.path.join(folder, f"{device}-{time.strftime('%H%M%S')}-{name}.xml")
    adb(device, "pull", REMOTE_DUMP, path)
    return ET.parse(path).getroot(), path


def bounds(node):
    x1, y1, x2, y2 = map(int, node.get("bounds", "[0,0][0,0]").replace("][", ",").strip("[]").split(","))
    return x1, y1, x2, y2


def label(node):
    return node.get("text") or "", node.get("content-desc") or ""


def labelled(root):
    for node in root.iter("node"):
        if any(label(node)):
            yield node


def matches(root, text):
    """The nodes whose text or content description contains [text]; with a leading "=", equals it."""
    exact = text.startswith("=")
    wanted = (text[1:] if exact else text).lower()
    found = []
    for node in labelled(root):
        labels = [part.lower() for part in label(node)]
        if any(part == wanted for part in labels) if exact else any(wanted in part for part in labels):
            found.append(node)
    return found


def show(root):
    """One line per labelled node: C clickable, K checked, E disabled, then y and x ranges and the label."""
    for node in labelled(root):
        text, description = label(node)
        x1, y1, x2, y2 = bounds(node)
        flags = ("C" if node.get("clickable") == "true" else " ") + ("K" if node.get("checked") == "true" else " ") + ("E" if node.get("enabled") == "false" else " ")
        line = text.replace("\n", " / ")
        if description and description != text:
            line += f"  [desc: {description.replace(chr(10), ' / ')}]"
        print(f"{flags} {y1:5d}-{y2:<5d} x{x1}-{x2}  {line}")


def tap(device, text, index=0, dry_run=False):
    root, _ = dump(device, "tap")
    found = matches(root, text)
    if len(found) <= index:
        show(root)
        sys.exit(f"no node #{index} with {text!r} (found {len(found)})")
    x1, y1, x2, y2 = bounds(found[index])
    x, y = (x1 + x2) // 2, (y1 + y2) // 2
    if not dry_run:
        adb(device, "shell", "input", "tap", str(x), str(y))
    print(f"{'would tap' if dry_run else 'tapped'} {label(found[index])} at {x},{y}")


def wait(device, text, want_present=True, seconds=90):
    """Watches the screen as it is, without scrolling, until [text] is there (or gone)."""
    started = time.time()
    while time.time() - started < seconds:
        root, _ = dump(device, "wait")
        if bool(matches(root, text)) == want_present:
            print(f"{text!r} {'present' if want_present else 'absent'} after {time.time() - started:.0f}s ({time.strftime('%H:%M:%S')})")
            return
        time.sleep(2)
    sys.exit(f"{text!r} still not {'present' if want_present else 'absent'} after {seconds}s")


def home(device):
    """Back, one screen at a time, until the bottom bar shows, then its Home tab. Starts the app if it is not in front."""
    for _ in range(6):
        front = adb(device, "shell", "dumpsys", "activity", "activities", check=False).stdout
        if not any("topResumedActivity" in line and PACKAGE in line for line in front.splitlines()):
            adb(device, "shell", "monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1", check=False)
            time.sleep(3)
        root, _ = dump(device, "home")
        if matches(root, "=Home") and matches(root, "=Messages"):
            tap(device, "=Home")
            return
        adb(device, "shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1)
    sys.exit("not at Home")


def main():
    args = [arg for arg in sys.argv[1:] if arg != "--dry-run"]
    dry_run = "--dry-run" in sys.argv
    if len(args) < 2:
        sys.exit(__doc__)
    command, device, rest = args[0], args[1], args[2:]
    if command == "dump":
        root, path = dump(device, rest[0] if rest else "dump")
        print(path)
        show(root)
    elif command == "has":
        root, path = dump(device, "has")
        print(path)
        for text in rest:
            found = matches(root, text)
            print(f"{'YES' if found else 'no '} {text!r} x{len(found)}" + (f" at y={bounds(found[0])[1]}" if found else ""))
    elif command == "tap":
        tap(device, rest[0], int(rest[1]) if len(rest) > 1 else 0, dry_run)
    elif command == "tapxy":
        adb(device, "shell", "input", "tap", rest[0], rest[1])
    elif command == "swipe":
        # Slow enough not to fling. A swipe that ends on a note can be read as a long press.
        adb(device, "shell", "input", "swipe", *rest[:4], rest[4] if len(rest) > 4 else "300")
    elif command == "wait":
        wait(device, rest[0], (rest[1] if len(rest) > 1 else "present") == "present", int(rest[2]) if len(rest) > 2 else 90)
    elif command == "type":
        # `input text` takes %s for a space. It drops characters when the keyboard shows a first-use
        # sheet or a handwriting toolbar: check the field afterwards with `has`.
        adb(device, "shell", "input", "text", " ".join(rest).replace(" ", "%s"))
    elif command == "key":
        adb(device, "shell", "input", "keyevent", rest[0])
    elif command == "shot":
        os.makedirs(OUT, exist_ok=True)
        path = os.path.join(OUT, rest[0] + ".png")
        with open(path, "wb") as file:
            subprocess.run(["adb", "-s", serial(device), "exec-out", "screencap", "-p"], stdout=file, check=True)
        print(path)
    elif command == "mark":
        adb(device, "shell", "log", "-t", MARK_TAG, " ".join(rest).replace(" ", "_"))
        print(time.strftime("%H:%M:%S"), device, "mark", " ".join(rest))
    elif command == "home":
        home(device)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
