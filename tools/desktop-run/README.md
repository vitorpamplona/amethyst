# desktop-run: launch and drive the desktop app headless

The desktop app renders the same shared UI (`AmethystApp`, `commonsUI`) as Android: the same screens,
navigation shell and feeds. A UI change that works on desktop has passed the shared code path, so
running the JVM build is the cheapest way to check a change for real when no Android device is
attached, for example in a cloud agent container. Compiling and unit tests do not catch a screen
that crashes on open, a missing string, or a layout that collapses.

Two pieces, both pure JDK plus Xvfb. No xdotool and no window manager needed:

- `run-headless.sh` starts Xvfb on `:99`, builds and runs `./gradlew :desktopApp:run` on a separate
  profile, waits for the first paint and takes a screenshot. It fails with the log's errors when
  the build fails, the JVM dies or nothing paints.
- `Drive.java` is a `java.awt.Robot` driver that takes screenshots, clicks, types, presses keys and
  scrolls. Run it as a single-file program (`java Drive.java ...`) against the same `DISPLAY`.

## Loop

```bash
tools/desktop-run/run-headless.sh start --fresh   # first build: many minutes; warm restart ~20 s
# look at /tmp/amethyst-desktop-run/shot.png (an agent: open it with its image-reading tool)

D="java tools/desktop-run/Drive.java"
export DISPLAY=:99
$D click 800 422 ";" type npub1sg6plzptd64u62a878hep2kev88swjh3tw00gjsfl8f237lmu63q0uf63m   # see below
$D click 800 595 ";" sleep 8000 ";" shot /tmp/amethyst-desktop-run/feed.png

# or skip the login screen: open already logged in, or sign up a new account (see Accounts)
tools/desktop-run/run-headless.sh start --login npub1sg6plzptd64u62a878hep2kev88swjh3tw00gjsfl8f237lmu63q0uf63m
tools/desktop-run/run-headless.sh start --signup "Test Run"

tools/desktop-run/run-headless.sh logs   # running?, exceptions first, then the tail
tools/desktop-run/run-headless.sh stop   # ALWAYS before rebuilding (see Traps)
```

`start` without `--fresh` keeps the profile in `/tmp/amethyst-desktop-run/profile`, including the
logged-in account, so a restart after a code change lands directly on the feed.

## macOS

There is no Xvfb on a Mac, so `run-headless.sh` opens the app on the real screen. It places the
window at `AMETHYST_MAC_BOUNDS` (default `80 80 1380 900`: x, y, width and height in screen points),
and `start` and `shot` capture only that region, because the rest of the screen is the user's. Click
at window coordinates plus x and y. Raise the window first if another one covers it:
`osascript -e 'tell application "System Events" to set frontmost of (first process whose unix id is <pid>) to true'`.

Screenshots need the Screen Recording permission. Clicks and typing need the Accessibility
permission, granted to the program that runs `java Drive.java`. Without it, macOS drops the
synthetic events and nothing happens, with no error. On every platform the app's coding-agent
workstreams go to `$RUN_DIR/agents` (`-Damethyst.agentsDir`), never the user's `~/.amethyst/agents`.

## Drive.java commands

Join steps with a quoted `";"` to run them in one JVM (each JVM start costs about 1 s):

| Command | Does |
|---|---|
| `shot <file.png> [x y w h]` | Screenshot of the whole screen, or a region (zoom in on a detail) |
| `click x y`, `dclick x y`, `rclick x y`, `move x y` | Mouse, in screen pixels (= window pixels: no WM, so the window is undecorated) |
| `down x y`, `up x y` | Press and hold the left button, release it: a drag is `down`, a few `move`s, `up` |
| `type <text...>` | Pastes the text through the clipboard + Ctrl+V. Works for any character and layout |
| `key <chord...>` | `enter`, `tab`, `escape`, `ctrl+k`, `ctrl+shift+n`, `f5`, `down`, `pagedown`, ... |
| `scroll x y n` | Mouse wheel at (x, y); positive `n` scrolls down |
| `sleep ms`, `waitpaint [ms]` | Wait; wait until the screen shows something drawn |
| `size` | Prints the screen size |

Read coordinates off the last screenshot. The screen is 1600x1000 by default. The window fills up
to 90% of it (at most 1380x920 dp), centred and undecorated, so screenshot pixels are the click
pixels. The screen size picks the `ScreenLayoutSpec` tier, so one run per size shows each shell. Use
a new display number, because a running Xvfb keeps its size:

```bash
tools/desktop-run/run-headless.sh start                                          # wide: drawer + docked notifications
AMETHYST_DISPLAY=:98 AMETHYST_SCREEN=480x900x24 tools/desktop-run/run-headless.sh start   # phone: bottom bar, as on Android
```

`start` drops the saved window bounds each time, so the window always fits the current screen.

## Accounts

`start` can skip the login screen, so the first screenshot is already the logged-in app:

| Option | Opens |
|---|---|
| `--login <key>` | Logged in with a public key: `npub`, `nprofile` or `name@domain` (read-only, never its NIP-46 signer) |
| `--login-file <path>` | Logged in with the key in that file, an `nsec` included |
| `--signup "<name>"` | A new account, signed up as the Sign Up button does (below) |

Pass at most one. `--login` refuses an `nsec`, an `ncryptsec`, a 64-character hex key (the app
reads that as a private key) and a seed phrase: arguments show in `ps` and in the shell history, so
a private key goes in a file. `--login-file` is read before `--fresh` clears the profile, so
`start --fresh --login-file /tmp/amethyst-desktop-run/profile/signup.nsec` works.

The login is transient: the key goes to no keyring, password file or account list, so no key prompt
appears and the profile's saved accounts are left as they were; the next `start` without an option
opens the saved account, or the login screen. A key that does not parse logs
`Could not log in with the startup key` and falls back the same way.

The options only set `AMETHYST_LOGIN` / `AMETHYST_SIGNUP`, which the app reads itself, so the same
variables work on a plain `./gradlew :desktopApp:run` (from the environment: `-Damethyst.login=`
also works there, but shows in `ps`, so keep it to public keys).

`AMETHYST_LOCAL_RELAYS=ws://127.0.0.1:7798[,…]` adds relays to the startup account's local relays,
which count as its outbox, inbox and Global, so a run reads and writes on a relay you started
(`amy serve`). That alone does not keep a fresh account off public relays: until the app reads the
account's relay list, its outbox is the default set, and it publishes a Marmot key package there at
login. Add `start --local-only` for a run that must stay on this machine: the app's proxy points at a
closed port, so only `127.0.0.1` and the hosts named in `AMETHYST_LOCAL_RELAYS` (and
`AMETHYST_REACHABLE_RELAYS`, below) answer, and
`AMETHYST_LOCAL_ONLY=1` (which the option sets) makes the app keep to them itself: it dials no other
relay, refuses HTTP to any other host, and keeps its built-in Tor off (Arti's sockets skip the JVM
proxy, so before this a local-only run's Tor reached public relays). With
`--signup` too, the new account's relay lists (NIP-65, DM, key package, search, indexer, favorites)
name only `AMETHYST_LOCAL_RELAYS` instead of Amethyst's defaults, and it publishes only there
(`AMETHYST_SIGNUP_RELAYS`, which the script sets; `--local-only --signup` refuses to start without
`AMETHYST_LOCAL_RELAYS`). `cli/tests/chess/chess-ui.sh` sets this up for chess, and
`AMETHYST_REACHABLE_RELAYS=ws://…[,…]` names more relays a local-only run may reach (the gate and
the proxy let them through) without adding them to any account's local relays, so the app does not
copy every event it publishes or receives to them: an account's outbox relay or a NIP-29 group
relay in an interop lab. It changes nothing without `--local-only`.
`cli/tests/git/git-grasp-e2e.sh --keep` leaves a local GRASP server and its repositories running for
the app (log in with `--login-file cli/tests/git/state-git-grasp/m.nsec`).

`./gradlew :desktopApp:run -Damethyst.debug=true -Damethyst.videoTimeline=true` logs each video's
start step by step, stamped with the milliseconds since its card came on screen: the held open, the
play path, the index prefetch, every relay request (disk or network, the host's time to answer), the
size known and the first frame. `grep VideoTimeline` the log; `grep 'first frame'` for start times.

- **Read-only, preferred:** log in with any public `npub` (the one above is jack's). That loads real
  feeds, profiles and notifications and cannot sign or publish anything.
- **Flows that sign** (posting, reacting, settings that publish lists): use a throwaway account from
  the app's Sign Up, never a real key. They publish to real public relays, so do it only when the
  human asked for that flow to be tested.
- **Sign up without the screen:** `start --signup "<display name>"` does what the Sign Up button
  does with that name: a new key, Amethyst's default relays and lists published to public relays,
  and the Import Follow List screen to start on. The account is transient like `--login` (no
  password prompt), so its nsec is written to `profile/signup.nsec` (owner-only, replacing the last
  sign-up's) and the log names the npub; reopen the same account later with
  `start --login-file /tmp/amethyst-desktop-run/profile/signup.nsec`. It publishes, so the rule
  above applies, unless it runs with `--local-only` and `AMETHYST_LOCAL_RELAYS`: then it starts on,
  and publishes to, only those relays.
- The container has no OS keyring, so a key that is remembered goes to the NIP-49 password file.
  The login screen says so, and that is expected here.

## Android and iOS (debug builds)

The same options start a debug Android or iOS build on a test run's relays, through the shared
`StartupAccountOptions` / `StartupAccountRunner` / `LocalOnlyNetwork`
(`commons/…/account/startup/`). Each option has the name the desktop reads as a property:

| Option | Env (desktop, iOS) | Name (Android extra, iOS argument) |
|---|---|---|
| Local relays, comma-separated | `AMETHYST_LOCAL_RELAYS` | `amethyst.localRelays` |
| More relays local-only may reach, not added to the account | `AMETHYST_REACHABLE_RELAYS` | `amethyst.reachableRelays` |
| Reach nothing else, Tor off | `AMETHYST_LOCAL_ONLY=1` | `amethyst.localOnly` |
| Sign up a new account | `AMETHYST_SIGNUP` | `amethyst.signup` |
| Log in with the key in a file | `AMETHYST_LOGIN_FILE` | `amethyst.loginFile` |
| Log in with a public key | `AMETHYST_LOGIN` | `amethyst.login` |
| Sign-up relays (default with local-only: the local relays) | `AMETHYST_SIGNUP_RELAYS` | `amethyst.signupRelays` |
| The relay The Observer reads its desks from, in place of Brainstorm's (this launch only) | `AMETHYST_PRESS_RELAY` | `amethyst.pressRelay` |

With local-only, a sign-up's relay lists (NIP-65, DM, key package, search, indexer, favorites) name
only the local relays, and it publishes only there. Unlike the desktop's transient login, the
account is saved like any login, so the next launch opens it. The local and reachable relays and
the local-only flag are kept too (Android: `files/debug-startup.properties`; iOS: the user defaults), so a later
launch without options, a launcher tap included, stays on them; pass an empty relay list and
`localOnly` false to clear them. Release builds ignore all of it.

**Android** reads launch-intent extras (`MainActivity`, `DebugStartup.kt`):

```bash
adb -s <serial> shell am start -n com.vitorpamplona.amethyst.debug/com.vitorpamplona.amethyst.ui.MainActivity \
  --es amethyst.localRelays ws://127.0.0.1:7777 --ez amethyst.localOnly true --es amethyst.signup 'Lab'
# a private key: into the app's own folder, never on the am command line (it shows in ps)
adb -s <serial> shell run-as com.vitorpamplona.amethyst.debug sh -c 'cat > files/startup.nsec' < key.nsec
adb -s <serial> shell am start -n … --es amethyst.loginFile startup.nsec   # deleted once read
```

A startup sign-up leaves its nsec in the app's `files/signup.nsec`, as the desktop leaves it in the
profile, so a harness can keep it (`run-as <package> cat files/signup.nsec > key.nsec`) and log the
same account in on a fresh emulator.

The extras reach the activity after the process has started, so the very first launch with them
should be on cleared data (`pm clear`): a saved account could dial its relays before they arrive.
From then on the saved flag is in force before anything connects. In-app, local-only gates the
relay sockets, OkHttp (an interceptor) and Tor; the emulator is best isolated as well (`adb reverse
tcp:7777 tcp:7777`, then `svc wifi disable; svc data disable`).

**iOS** reads the launch environment and arguments (`IosDebugStartup.kt`; a debug framework only,
`Platform.isDebugBinary`):

```bash
SIMCTL_CHILD_AMETHYST_LOCAL_RELAYS=ws://127.0.0.1:7777 SIMCTL_CHILD_AMETHYST_LOCAL_ONLY=1 \
SIMCTL_CHILD_AMETHYST_SIGNUP='Lab' xcrun simctl launch <udid> com.vitorpamplona.amethyst.ios.debug
xcrun simctl launch <udid> com.vitorpamplona.amethyst.ios.debug -amethyst.localRelays ws://127.0.0.1:7777 -amethyst.localOnly 1
```

The simulator shares the Mac's network, so the app's own gate is what holds there: the relay
sockets, every Ktor client (`LocalOnlyKtorPlugin`) and Tor. Check it with
`lsof -nP -i -a -p <app pid>`: only the local relays' connections should show.

## Off-screen windows and interop runs

`AMETHYST_OFFSCREEN=1` (or `-Damethyst.offscreen=true`) draws every window off screen, so several
desktops run side by side without taking the user's screen. Each window registers in
`$AMETHYST_RUN_DIR/agents/offscreen/<pid>-….json` (`port`, `token`; the protocol is
`codingAgents/…/devices/desktop/OffscreenProtocol.kt`) and answers on `127.0.0.1:<port>` with the
header `X-Amethyst-Token: <token>`: `GET /frame` (PNG), `GET /size`, `POST /pointer?action=down|move|up&x=&y=`,
`POST /key?name=<key>` and `POST /type`. `cli/tests/lab/offscreen.sh` wraps them for any window.

- **There is no wheel event.** Nothing scrolls an off-screen window, so make it tall instead:
  the off-screen window takes the window's saved size, so on a Mac start it with
  `AMETHYST_MAC_BOUNDS="40 60 1380 5200"` (the lab's `LAB_BOUNDS`). A 5200-pixel-tall window shows a
  whole chat at once, and crops of the frame stand in for scrolled screenshots.
- `/type` takes its text as the **POST body** (`curl --data-binary @-`), not a query parameter, so any
  character, newline or emoji goes through unchanged.
- Taps use **full-resolution coordinates**: the pixels of the PNG `/frame` returns, not a scaled-down
  copy. Read x/y off the full frame (or a crop plus its offset), never off a thumbnail.
- **Local library checkouts.** A desktop started by a script can't take `-P` flags, so pass a local
  quartz / marmot-kmp / cordn-kmp as `ORG_GRADLE_PROJECT_<name>Dir=<absolute path>` (e.g.
  `ORG_GRADLE_PROJECT_marmotKmpDir=$PWD/../marmot-kmp`), and confirm in the app's log that the included
  build ran (`> Task :marmot-kmp:marmot:compileKotlinJvm`). No such line: the run used the published
  library.
- **macOS keychain prompt.** On a Mac the first Marmot group creation (and the KeyPackage refresh at
  startup) reads the post-quantum seed with `security find-generic-password -s amethyst-desktop -a
  marmot-pq:<pubkey>`. If the keychain asks for permission or is locked, that call waits for a human,
  and group creation hangs behind it with nothing in the log (`jstack` shows
  `SecureAccountPqSeedStore.load`). Someone at the Mac has to answer the dialog; an agent can't.
- **Links open the system browser.** Tapping a link in a desktop note hands the URL to the OS
  browser, which `--local-only` does not cover: it can reach any host. Don't tap links in an
  interop run; copy the URL out of the note text instead.
- **Interop runs stay local-only.** Start every desktop with `--local-only` (`cli/tests/lab/lab.sh
  start desktop` always does), never log in with a public `npub` there, and never `--signup` without
  `--local-only`. Extra local relays the run may reach go in `AMETHYST_REACHABLE_RELAYS` (the lab's
  `LAB_EXTRA_RELAYS`), not in an account's lists. See `cli/tests/README.md` "Interop runs stay local".

**iOS simulator builds** for such runs need ad-hoc signing: build with `CODE_SIGN_IDENTITY="-"`. A
`CODE_SIGNING_ALLOWED=NO` build has no keychain entitlement, so every keychain read fails with
`-34018` (`errSecMissingEntitlement`) and the app can't keep a key.

## Expected noise (not your bug)

- `Can't play this video ... Failed to create native player`: no native media engine in the
  container.
- `[MediaHttp] ... error=...` / relay `stalled` lines: the network, not the UI.
- `No OS keyring; keys go to the password file`: see above.
- A screenshot taken while the UI is moving (a feed filling, a bar sliding in) can show overlapping
  text for one frame. Take another before calling it a rendering bug.

## Traps

- **Stop before rebuilding shared modules.** A Gradle build rewrites the jars the running app
  loaded, and it dies with `NoClassDefFoundError`. `stop`, build or edit, `start`.
- **Never `pkill -f AmethystDesktopKt` from an agent shell.** The pattern also matches the shell
  whose own command line contains it, and kills your tool call (exit 144). `run-headless.sh stop`
  anchors the match on the java binary.
- **Tor never starts in a sandboxed container, and by default DM and untrusted relays wait for
  it.** Tor needs direct TCP to its guard relays; a container that only lets traffic out through
  an HTTPS proxy never gets a SOCKS port, so every Tor-routed relay is held back with nothing in
  the log. For an account whose outbox is also its DM relay, its own lists (follows, emoji, mutes)
  then never load and its publishes never leave, while clearnet relays work and hide the problem.
  The tell is the drawer's `Relays 1/11`. Before testing a signing account, open the onion icon
  next to the version at the bottom of the drawer and set the Tor engine to **Off**; the choice is
  saved in the run's profile, so it survives `stop`/`start`.
- A dependency resolution `429 Too Many Requests` from Maven Central is a rate limit. Re-run
  `start`.
- `start` gives up after `AMETHYST_START_TIMEOUT` seconds (default 900). Raise it for a first cold
  build on a slow machine.
- `AMETHYST_RUN_ARGS` passes extra Gradle arguments to the run, e.g. the updater's development
  switches: `AMETHYST_RUN_ARGS="-Damethyst.update.devCheck=true -Damethyst.update.pretendVersion=1.0.0"`
  checks for updates five seconds after start, as if version 1.0.0 were running.

## Scroll benchmark

`scroll-bench.sh` measures how smoothly the home feed scrolls. Each boot opens the app logged in
(`--login`, default Vitor's npub), waits 30 s for the feed, then scrolls it three times with the
mouse wheel at a fixed pace, 250 notches 16 ms apart: `down` into posts it has not drawn yet, `up`
back over them, `down-again` with everything warm. It records every frame and exits. The script
runs one warm-up boot and three measured ones, then prints each pass's median across the boots:

```bash
tools/desktop-run/scroll-bench.sh --out /tmp/bench-before       # ~7 min
# change something, then
tools/desktop-run/scroll-bench.sh --out /tmp/bench-after
python3 tools/desktop-run/scroll_bench_summary.py /tmp/bench-before /tmp/bench-after
```

| Column | Means |
|---|---|
| `fps` | Frames drawn per second while scrolling |
| `interval_p50/p90/p99` | Gap between frame starts, ms. 16.7 is a 60 Hz frame |
| `jank_pct`, `hitch_pct` | Frames whose gap passed 25 ms (missed a vsync) and 50 ms (a visible hitch) |
| `in_160hz` | Share of frames whose UI thread work fits 6.25 ms, a 160 Hz frame. A packaged app with the default renderer is held near 60 fps on Xvfb, so there `fps` can't show it |
| `busy_p50/p90/p99` | UI thread work in each gap, ms: Compose's composition, layout and draw, and input |
| `work_p99` | `busy_p99` without the cards composed ahead of the scroll, which may fill the time a frame leaves |
| `ui_busy_pct` | Share of the pass the UI thread was busy. Near 100 means it is the bottleneck |
| `gc_ms`, `jit_ms` | Garbage collection and JIT compilation during the pass. JIT runs on other threads but takes their cores |
| `img_mem_pct`, `img_disk`, `img_net` | Where the pass's images came from: the memory cache (drawn at once), the disk cache, the network |
| `img_load_p50/p90` | Time to load an image that was not in memory, ms: how late it appears on screen |

Images load and decode off the UI thread, so a cache miss shows up as an image appearing late
(the `img_*` columns), not as a slow frame.

`--app <image>` benchmarks a packaged image instead of the dev `run`, through its own launcher:
`desktopApp/build/compose/binaries/main-release/app/Amethyst` after `createReleaseDistributable`
(and `trainReleaseAotCache` for its AOT cache). Arguments after `--` then reach its JVM through
`_JAVA_OPTIONS`; `-- -XX:AOTMode=on` makes a boot fail rather than run without the image's AOT
cache. Each report's `startup_cache` line names the archive or cache the JVM started with
(`default CDS archive` when no flag chose one).

`-Damethyst.scrollBench.measure=false` scrolls the same three passes with none of the measuring
(no timing event queue, image listener, frame recorder or screenshots) and writes only `done.txt`.
The release's AOT training scrolls this way, so the shipped cache profiles the app as users run it.

`-Damethyst.scrollBench.screen=<NavBarItem>` (e.g. `PICTURES`, `DISCOVER`, `NOTIFICATIONS`) opens
that drawer entry first, the way its drawer row does, then waits and scrolls it instead of the home
feed; each report's `screen` line names it. A screen with nothing to scroll for the login (an
`npub` has no DMs or drafts) still reports frames: check the `after-*.png` screenshots moved.

`tools/desktop-run/screen-survey.sh [--profile] [--runs N] [SCREEN ...]` runs that on many screens in
a row (every drawer feed screen when none is named) and prints a table per screen: warm fps, UI work
a frame, images, whether the content moved, and with `--profile` (JDK 25's `jcmd` and `jfr` on
`PATH`) how the UI thread's CPU time splits between Skia's rasterizing, composition, layout, recording
the draw and input, then each screen's heaviest app frames. `screen_survey_report.py <dir>` prints it
again from the folder. Single boots swing by a few fps with a live feed: confirm with `--runs 2`.

Each boot's folder holds `summary.tsv`, every frame in `frames.tsv`, every image load in
`images.tsv` (pass, source, decoded size, bytes, cache key, requested size, requester), the memory
cache's fill after each pass in `memory-cache.tsv`, and `after-<pass>.png`: look at
those to check that each pass moved the feed and did not run out of posts. The feed comes from live
relays, so its posts differ from boot to boot: compare medians of several boots, and run before and
after on the same machine close together. Under Xvfb, Skia draws in software, so absolute numbers
are far from a GPU desktop's; the changes between builds are what this measures. The app itself
runs the scroll (`ScrollBenchmark` in `desktopApp/.../service/bench/`), so it also works on a real
display: `./gradlew :desktopApp:run -Damethyst.scrollBench=/tmp/bench` (macOS asks for screen
recording permission for the screenshots, and the report is written without them).

### One card at a time, repeatably

The live feed's posts differ from boot to boot, by more than most changes gain. `CardScrollBenchmark`
(`desktopApp/src/jvmTest/.../service/bench/`) scrolls the real home feed over a fixed set of notes in
an off-screen scene, 60 notes with the code cold and 250 more with it warm, and writes each frame's UI
work, the prefetch in it, the time the list took (`list_ms`: composing and measuring what scrolled in)
and what the UI thread allocated (`alloc_kb`). Its log gives the KB allocated a note and the collections
of each pass, steadier than the times (within 3% between runs), so use them for a change that is about
garbage:

```bash
amy --json fetch --kind 1,6 --author <hex,...> --limit 450 --relay wss://nos.lol | jq -c '.events[]' > /tmp/notes.jsonl
AMETHYST_CARD_BENCH=/tmp/notes.jsonl AMETHYST_CARD_BENCH_OUT=/tmp/cards AMETHYST_CARD_BENCH_HZ=160 \
  ./gradlew :desktopApp:test --tests '*CardScrollBenchmark' --rerun
```

Add the kind 0 of the authors and the notes quoted, or the cards show less than the app's. Run a
build against itself first. With five runs of one build against five more of it, the medians of the
first pass differed by 15% (p90) and 87% (p99) at 60 Hz, and by 5% and 3% at 160 Hz.

To see who allocates, add `-XX:StartFlightRecording` with `jdk.ObjectAllocationSample` on and
`-XX:TLABSize=16k -XX:-ResizeTLAB`, plus `-XX:-StackTraceInThrowable`: the test's `Dispatchers.Main`
makes a Throwable each time it is read, which was a fifth of the first profile. The app's doesn't.

## Automated alternative

For a check that should keep passing, write a Compose UI test instead
(`createComposeRule()`, see `desktopApp/src/jvmTest/.../desktop/ui/BlockInteractionsUiTest.kt`) and
run `xvfb-run --auto-servernum ./gradlew :desktopApp:test`, which is what
`.github/workflows/smoke-test-desktop.yml` does in CI.
