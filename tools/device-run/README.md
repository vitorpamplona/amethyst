# device-run: drive the Android app on an emulator, and read what it logged

Three small scripts for a test run on one or more emulators, by hand or by an agent. They need
`adb` and Python 3, nothing else. The desktop counterpart is [`tools/desktop-run`](../desktop-run/README.md).

A run that used them end to end, with two emulators and a local relay:
[`core/commons/plans/2026-11-29-hidden-words-lists-integration-test.md`](../../commons/plans/2026-11-29-hidden-words-lists-integration-test.md).

| Script | What it does |
|---|---|
| `ui.py` | Finds a node on screen by its text, taps it, types, swipes, waits for a text, takes a screenshot, writes a step mark to the device's log, goes back to Home |
| `logs.py` | Reads a whole-device logcat capture by those step marks: a feature's lines, the lines that should not be there, the app's lines per tag between two marks, and whether any line names a word it must not |
| `listen.py` | Listens on a local port and prints each connection, to show whether the app dials an address |

Each prints its usage when run without arguments.

## A step, start to finish

```bash
U() { python3 tools/device-run/ui.py "$@"; }     # a function, not a variable: zsh does not split one
L() { python3 tools/device-run/logs.py "$@"; }

# Once, for the whole run: capture each device whole. The app's pid changes at every force-stop.
adb -s emulator-5554 logcat -v threadtime > /tmp/logcat-A.txt &

U mark A "1.4 start"                    # tie what follows to a step
U tap  A "Subscribe"                    # the first node whose text or description contains it
U wait A "Subscribed" present 30        # watch the screen until it is there
U shot A 1.4-subscribed                 # /tmp/amethyst-device-run/1.4-subscribed.png
U has  A "=Unsubscribe" "hiding 1 word" # YES / no for each; "=" matches the whole label
U swipe A 540 1900 540 600              # scroll, slowly enough not to fling
U home A                                # back to the Home tab without leaving the app

L lines /tmp/logcat-A.txt --tags MuteSets,OwnEventLookup 1.4 1.5
L bad   /tmp/logcat-A.txt --tags MuteSets,OwnEventLookup --names 'MuteSet|HiddenWords' --relay 'localhost:3366'
L leaks /tmp/logcat-A.txt words.txt --tags MuteSets,OwnEventLookup   # exits 1 on any hit
```

`A` and `B` are aliases for `emulator-5554` and `emulator-5556`; a serial works too, and
`DEVICE_RUN_DEVICES="A=…,B=…"` changes the aliases. Start each emulator on a fixed port
(`emulator -avd <name> -port 5556`) so its serial never moves.

## Why it works this way

- **Every adb call names its device.** A real phone is often attached as well. For the same reason
  install with `adb -s <serial> install -r <apk>`, never a Gradle `install…` task: that installs on
  every attached device.
- **The screen is read from `uiautomator dump`, parsed as XML.** Attribute order varies between
  dumps, so a regular expression misses nodes. The old dump is deleted first: a dump taken while the
  app starts fails, and the stale file would be read as the current screen.
- **Bounds come from the dump made just before the tap.** A layout moves when the keyboard closes.
- **A mark before each step.** `ui.py mark` writes to the device's own log, so app lines can be tied
  to the step that caused them, and `logs.py` can cut the capture into windows.
- **A baseline.** Leave the app idle for two minutes between two marks and run `logs.py count` on
  that window. It is the standing noise that later windows are judged against.

## Traps

- `ui.py type` uses `adb shell input text`, which drops characters when the keyboard shows a
  first-use sheet or a handwriting toolbar, and breaks on shell-special characters. Check the field
  with `has` afterwards.
- Some buttons have no label in the dump (the extended floating action buttons). `dump` lists what
  is there; tap those with `tapxy`, from the bounds of the clickable node.
- A swipe that ends on a note can be taken as a long press and open its menu.
- Scrolling a feed down collapses the top bar, so the avatar and the feed filter are not in the
  dump, and a tap aimed at them lands on a note. A scrolled feed also does not put new notes above
  the reader, and a swipe down at the very top is a pull to refresh.
- Pressing Back on Home leaves the app, and the next taps hit the launcher. `ui.py home` checks the
  front activity before each step back; do the same before navigating by taps.
- A note with a link is split into one node per word, so a match on its sentence fails. Give each
  test note a distinct prefix and match on that, with prefixes that are not inside one another.
- A signer prompt, a permission prompt or a first-use card can come up over the screen at any
  moment, and `type` then types into nothing. Dump the screen after each step that publishes.
- Matching a note by its text fails once the app has translated it: the case can change.
- A feed drops a hidden or deleted note with no row, and a note that has not loaded looks the same.
  Judge "it is gone" against a later note from the same author that is on screen.
- After a copy, Android's clipboard preview sits over the bottom-left of the screen for a few
  seconds, and a tap there opens the system share sheet.
- Never change an emulator's rotation, density or size from a script someone else is watching.
