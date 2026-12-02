#!/usr/bin/env python3
"""
Reads a whole-device logcat capture (`adb -s <serial> logcat -v threadtime > file`) by the step marks
`ui.py mark` wrote into it.

    python3 tools/device-run/logs.py marks  <file>
    python3 tools/device-run/logs.py lines  <file> --tags MuteSets,OwnEventLookup [from-mark] [to-mark]
    python3 tools/device-run/logs.py bad    <file> [--tags T1,T2] [--names REGEX] [--relay REGEX] [from] [to]
    python3 tools/device-run/logs.py count  <file> <from-mark> <to-mark>
    python3 tools/device-run/logs.py grep   <file> <regex> [from-mark] [to-mark]
    python3 tools/device-run/logs.py leaks  <file> <words-file> [--tags T1,T2]

marks   every step mark, with its time.
lines   the lines of the feature's tags, with the marks and the app's start lines between them.
bad     lines that should not be in a run: a crash or an ANR of the app, an event the cache dropped
        or could not verify, a WARN or worse under --tags, a WARN or worse elsewhere whose text
        matches --names, a relay client refusal naming a relay that matches --relay, a StrictMode
        violation whose text matches --names. Counts at the end.
count   the app's lines per tag and level between two marks: the baseline, and each part against it.
grep    lines matching a regular expression, with the marks.
leaks   for each line of <words-file> (a word, a list title, a key), how many log lines contain it,
        by tag. With --tags, only under those tags: there the count must be zero.

A mark matches as a substring of its text, where spaces were written as underscores. A window runs
from the first line after <from-mark> to <to-mark>; without marks it is the whole file.

Environment: DEVICE_RUN_MARK_TAG (default DEVRUN), DEVICE_RUN_PACKAGE (default
com.vitorpamplona.amethyst.debug). Capture the whole device, not one pid: the app's pid changes at
every force-stop. This reads the file line by line; a capture runs to tens of megabytes.
"""
import collections
import os
import re
import sys

MARK_TAG = os.environ.get("DEVICE_RUN_MARK_TAG", "DEVRUN")
PACKAGE = os.environ.get("DEVICE_RUN_PACKAGE", "com.vitorpamplona.amethyst.debug")
# threadtime: "11-29 14:22:11.412  1234  5678 I Tag     : message"
LINE = re.compile(r"^(\d\d-\d\d) (\d\d:\d\d:\d\d\.\d+)\s+(\d+)\s+(\d+) ([VDIWEF]) (.*?)\s*: (.*)$")
RELAY_CLIENT_TAGS = {"RelayReqRefusals", "RateLimitGate", "AuthCoordinator", "RelayAuthenticator", "BasicRelayClient", "FilterError", "PoolRequests"}
DROPPED_EVENT_TAGS = {"Event Not Supported", "Event Verification Failed"}
Entry = collections.namedtuple("Entry", "date time pid tid level tag message raw")


def parse(path):
    with open(path, errors="replace") as file:
        for raw in file:
            raw = raw.rstrip("\n")
            found = LINE.match(raw)
            if found:
                yield Entry(*found.groups(), raw)


def window(path, start=None, end=None):
    """The entries from the mark containing [start] to the one containing [end], both marks included."""
    inside = start is None
    for entry in parse(path):
        if entry.tag == MARK_TAG:
            if start and not inside and start in entry.message:
                inside = True
            elif end and inside and end in entry.message:
                yield entry
                return
        if inside:
            yield entry


def app_pids(path):
    """Every pid the app ran under: it gets a new one at each force-stop and relaunch."""
    pids = set()
    started = re.compile(r"Start proc (\d+):" + re.escape(PACKAGE) + r"/")
    for entry in parse(path):
        found = started.search(entry.message)
        if found:
            pids.add(found.group(1))
        if entry.tag == "AmethystApp":
            pids.add(entry.pid)
    return pids


def options(args):
    """Splits --name value pairs from the positional arguments."""
    named, positional = {}, []
    index = 0
    while index < len(args):
        if args[index].startswith("--") and index + 1 < len(args):
            named[args[index][2:]] = args[index + 1]
            index += 2
        else:
            positional.append(args[index])
            index += 1
    return named, positional


def tag_set(named):
    return {tag for tag in named.get("tags", "").split(",") if tag}


def bad_checks(tags, names, relay):
    is_app_crash = lambda e: "FATAL EXCEPTION" in e.message or (e.tag == "AndroidRuntime" and e.level in "EF") or ("ANR in " + PACKAGE) in e.message
    checks = [
        ("crash", is_app_crash),
        ("event-dropped", lambda e: e.tag in DROPPED_EVENT_TAGS),
        ("feature-warn", lambda e: e.tag in tags and e.level in "WEF"),
    ]
    if names:
        checks.append(("shared-code-names-feature", lambda e: e.level in "WEF" and e.tag not in tags and "StrictMode" not in e.tag and names.search(e.message)))
        checks.append(("strictmode-feature", lambda e: "StrictMode" in e.tag and names.search(e.message)))
    if relay:
        checks.append(("relay-refusal", lambda e: e.tag in RELAY_CLIENT_TAGS and relay.search(e.message)))
    return checks


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    command, path = sys.argv[1], sys.argv[2]
    named, rest = options(sys.argv[3:])
    tags = tag_set(named)
    if command == "marks":
        for entry in parse(path):
            if entry.tag == MARK_TAG:
                print(entry.time, entry.message)
    elif command == "lines":
        for entry in window(path, *rest[:2]):
            if entry.tag in tags or entry.tag in (MARK_TAG, "AmethystApp"):
                print(f"{entry.time[:12]} {entry.pid:>6} {entry.level} {entry.tag}: {entry.message}")
    elif command == "bad":
        names = re.compile(named["names"]) if "names" in named else None
        relay = re.compile(named["relay"]) if "relay" in named else None
        checks = bad_checks(tags, names, relay)
        counts = collections.Counter()
        for entry in window(path, *rest[:2]):
            if entry.tag == MARK_TAG:
                print(f"--- {entry.time[:12]} {entry.message}")
            for name, test in checks:
                if test(entry):
                    counts[name] += 1
                    print(f"[{name}] {entry.raw[:400]}")
        print("counts:", dict(counts))
    elif command == "count":
        if len(rest) < 2:
            sys.exit("count needs a from-mark and a to-mark")
        pids = app_pids(path)
        counts = collections.Counter()
        for entry in window(path, rest[0], rest[1]):
            if entry.pid in pids:
                counts[(entry.tag, entry.level)] += 1
        for (tag, level), count in sorted(counts.items(), key=lambda item: -item[1]):
            print(f"{count:6d} {level} {tag}")
        print("total", sum(counts.values()), "pids", sorted(pids))
    elif command == "grep":
        if not rest:
            sys.exit("grep needs a regular expression")
        pattern = re.compile(rest[0])
        for entry in window(path, *rest[1:3]):
            if pattern.search(entry.raw) or entry.tag == MARK_TAG:
                print(entry.raw[:500])
    elif command == "leaks":
        if not rest:
            sys.exit("leaks needs a file with one word per line")
        with open(rest[0]) as file:
            words = [line.strip() for line in file if line.strip()]
        hits = {word: collections.Counter() for word in words}
        for entry in parse(path):
            if tags and entry.tag not in tags:
                continue
            for word in words:
                if word in entry.raw:
                    hits[word][entry.tag] += 1
        total = 0
        for word in words:
            total += sum(hits[word].values())
            print(f"{sum(hits[word].values()):6d}  {word}  {dict(hits[word]) if hits[word] else ''}")
        print("total", total)
        if tags and total:
            sys.exit(1)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
