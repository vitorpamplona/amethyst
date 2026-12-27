#!/usr/bin/env bash
#
# lab.sh — start, stop and check a local Amethyst interop lab: one relay every app shares, a
# hosts file that gives it a dotted name, and desktop apps (local-only, optionally off screen).
# The lab's own state (keys, profiles, logs, the other apps' checkouts) lives OUTSIDE the repo,
# in $AMETHYST_LAB_DIR (default ~/amethyst-interop-lab). Runbook: README.md next to this file.
#
#   lab.sh start [component...]    hosts relay cordn wnd armada desktop   (default: all, in that order)
#   lab.sh stop  [component...]    (default: all, reverse order)
#   lab.sh status
#
# Env:
#   AMETHYST_LAB_DIR    the lab directory (default ~/amethyst-interop-lab)
#   AMETHYST_REPO       the checkout whose amy and desktop app run (default: this one)
#   LAB_ACCOUNTS="A1 A2"   which desktop profiles ($LAB/desktop/<A>) to start/stop
#   LAB_OFFSCREEN=1     draw the desktops off screen (drive them with offscreen.sh or the device panel)
#   LAB_BOUNDS="x y w h"   window bounds; off screen this is the frame size, so make it tall
#                       ("40 60 1380 5200"): an off-screen window cannot scroll
#   LAB_SIGNUP="Name"   a profile with no key yet signs up (local-only); its nsec lands in
#                       $LAB/desktop/<A>/profile/signup.nsec
#   LAB_EXTRA_RELAYS    more local relays the desktops may reach (e.g. ws://buzz.interop-lab.test:7890)
#   LAB_HOST_NAMES      more names the hosts file maps to the LAN IP (e.g. buzz.interop-lab.test)
#   LAB_RELAY_PORT      relay port (default 7777)
#   LAB_CORDN_IMAGE     the cordn coordinator image (see "cordn" below; never pulled for you)
#   ORG_GRADLE_PROJECT_<name>Dir   a local quartz / marmot-kmp / cordn-kmp for the desktop build;
#                       check $LAB/desktop/<A>/app.log for the included build's compile task
#
# The relay is geode (`amy serve`) on 0.0.0.0:$LAB_RELAY_PORT, SQLite store in $LAB/data/relay.
# It has two names, both the same relay:
#   ws://relay.interop-lab.test:7777  JVMs (this hosts file) and Chromium (--host-resolver-rules) map
#                                     it to the Mac's LAN IP: Quartz drops loopback and RFC 1918 IP
#                                     literals from other people's relay lists; a dotted name survives.
#   ws://127.0.0.1:7777               MDK's wn/wnd (it admits ws:// only for loopback), coordinators.
# Nothing may reach a public host: amy runs AMY_LOCAL_ONLY=1, every desktop --local-only.
set -uo pipefail

SELF_DIR="$(cd "$(dirname "$0")" && pwd)"
LAB="${AMETHYST_LAB_DIR:-$HOME/amethyst-interop-lab}"
export LAB AMETHYST_LAB_DIR="$LAB"
REPO="${AMETHYST_REPO:-$(cd "$SELF_DIR/../../.." && pwd)}"
AMY="$REPO/cli/build/install/amy/bin/amy"
RUN_HEADLESS="$REPO/tools/desktop-run/run-headless.sh"
PORT="${LAB_RELAY_PORT:-7777}"
RELAY_NAME=relay.interop-lab.test
LOCAL_RELAYS="ws://$RELAY_NAME:$PORT,ws://127.0.0.1:$PORT${LAB_EXTRA_RELAYS:+,$LAB_EXTRA_RELAYS}"
R="$LAB/data/relay"
LOGS="$LAB/logs"
mkdir -p "$LOGS" "$R"

say() { printf '\033[1m[lab]\033[0m %s\n' "$*"; }
lan_ip() { ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || hostname -I 2>/dev/null | awk '{print $1}' || echo 127.0.0.1; }
relay_pid() { pgrep -f "^[^ ]*java .*amy.*serve --host 0.0.0.0 --port $PORT --db $R/relay.db" | head -1; }
relay_up() { curl -sf --noproxy '*' -m 2 -H 'Accept: application/nostr+json' "http://127.0.0.1:$PORT/" >/dev/null; }

# Every JVM resolves the lab names through this file (-Djdk.net.hosts.file); regenerated on each
# start, since DHCP can move the IP. The name maps to the LAN IP, not 127.0.0.1: Quartz's SurgeDns
# drops a loopback answer for any name but localhost.
start_hosts() {
  local ip n; ip="$(lan_ip)"
  { printf '%s %s\n127.0.0.1 localhost\n' "$ip" "$RELAY_NAME"
    for n in ${LAB_HOST_NAMES:-}; do printf '%s %s\n' "$ip" "$n"; done; } >"$LAB/hosts"
  say "hosts: $RELAY_NAME ${LAB_HOST_NAMES:-} -> $ip ($LAB/hosts)"
  # The iOS simulator resolves through the Mac, not this file: it reaches the lab name only when
  # /etc/hosts maps it too (README, "Phones"). lab.sh never edits /etc/hosts; it only says so.
  if ! grep -Eq "^[[:space:]]*$ip[[:space:]].*\b$RELAY_NAME\b" /etc/hosts 2>/dev/null; then
    say "note: /etc/hosts doesn't map $RELAY_NAME to $ip, so the iOS simulator can't dial it (README, \"Phones\")"
  fi
}

start_relay() {
  if relay_up; then say "relay already up on :$PORT"; return; fi
  [ -x "$AMY" ] || { say "amy not built: (cd $REPO && ./gradlew :cli:installDist)"; return 1; }
  (cd "$R" && HOME="$R/home" AMY_LOCAL_ONLY=1 nohup "$AMY" --account relay --secret-backend plaintext \
     serve --host 0.0.0.0 --port "$PORT" --db "$R/relay.db" >>"$LOGS/relay.log" 2>&1 </dev/null &) >/dev/null 2>&1 </dev/null
  for _ in $(seq 60); do relay_up && break; sleep 0.5; done
  relay_up && say "relay up: ws://$RELAY_NAME:$PORT and ws://127.0.0.1:$PORT (pid $(relay_pid))" || { say "relay failed, see $LOGS/relay.log"; return 1; }
}
stop_relay() { local p; p="$(relay_pid)"; [ -n "$p" ] && kill "$p" && say "relay stopped ($p)" || say "relay not running"; }

# cordn: the reference coordinator ships with NO license (cli/tests/cordn/stack.sh). Nothing here
# pulls it: `--pull never` runs only an image you pulled yourself, having decided to.
COORD=lab-cordn
start_cordn() {
  docker info >/dev/null 2>&1 || { say "cordn: Docker is not running"; return 1; }
  if docker ps --format '{{.Names}}' | grep -qx "$COORD"; then say "cordn coordinator already running"; return; fi
  if docker ps -a --format '{{.Names}}' | grep -qx "$COORD"; then docker start "$COORD" >/dev/null
  else
    [ -n "${LAB_CORDN_IMAGE:-}" ] || { say "cordn: set LAB_CORDN_IMAGE to an image you pulled (see README)"; return 1; }
    [ -r "$LAB/data/cordn/coordinator.key" ] || { say "cordn: no $LAB/data/cordn/coordinator.key (a new hex key, 0600)"; return 1; }
    mkdir -p "$LAB/data/cordn/coordinator-db"
    docker run -d --pull never --name "$COORD" --platform linux/amd64 --add-host=host.docker.internal:host-gateway \
      -v "$LAB/data/cordn/coordinator-db:/data" -e CORDN_STORAGE_BACKEND=sqlite -e CORDN_SQLITE_PATH=/data/cordn.sqlite \
      -e CORDN_ANNOUNCED=false -e CORDN_RELAY_URLS="ws://host.docker.internal:$PORT" \
      -e CORDN_SERVER_PRIVATE_KEY="$(cat "$LAB/data/cordn/coordinator.key")" -e CORDN_SERVER_NAME=lab-cordn \
      "$LAB_CORDN_IMAGE" >/dev/null || { say "cordn: docker run failed"; return 1; }
  fi
  say "cordn coordinator started ($COORD)"
}
stop_cordn() { docker stop "$COORD" >/dev/null 2>&1 && say "cordn coordinator stopped" || say "cordn not running"; }

# The other apps' start scripts are the lab's own (their checkouts and patches live in $LAB).
start_wnd() { [ -x "$LAB/scripts/wnd.sh" ] && "$LAB/scripts/wnd.sh" start || say "no $LAB/scripts/wnd.sh"; }
stop_wnd() { [ -x "$LAB/scripts/wnd.sh" ] && "$LAB/scripts/wnd.sh" stop; }
start_armada() { [ -x "$LAB/scripts/armada.sh" ] && "$LAB/scripts/armada.sh" start || say "no $LAB/scripts/armada.sh"; }
stop_armada() { [ -x "$LAB/scripts/armada.sh" ] && "$LAB/scripts/armada.sh" stop; }

bounds_for() { [ -n "${LAB_BOUNDS:-}" ] && { echo "$LAB_BOUNDS"; return; }; case "$1" in A1) echo "40 60 1380 900" ;; *) echo "1150 100 1380 900" ;; esac; }
desktop_running() { pgrep -f "^[^ ]*java .*-Damethyst\.dataDir=$LAB/desktop/$1/profile .*AmethystDesktopKt" >/dev/null; }
start_desktop() {
  local a
  for a in ${LAB_ACCOUNTS:-A1 A2}; do
    local run="$LAB/desktop/$a"
    if desktop_running "$a"; then say "desktop $a already running"; continue; fi
    local account=(--login-file "$run/profile/signup.nsec")
    if [ ! -r "$run/profile/signup.nsec" ]; then
      [ -n "${LAB_SIGNUP:-}" ] || { say "desktop $a: no key at $run/profile/signup.nsec (set LAB_SIGNUP to sign up)"; continue; }
      account=(--signup "$LAB_SIGNUP")
    fi
    # A sign-up's relay lists name only the lab relays; a login bootstraps from the reachable ones.
    local signup_relays=()
    [ "${account[0]}" = --signup ] && signup_relays=(AMETHYST_LOCAL_RELAYS="ws://$RELAY_NAME:$PORT,ws://127.0.0.1:$PORT")
    mkdir -p "$run"
    say "desktop $a: starting (log $run/app.log)"
    # Always --local-only: never a desktop that could reach a public host.
    ( cd "$REPO" && env AMETHYST_RUN_DIR="$run" AMETHYST_MAC_BOUNDS="$(bounds_for "$a")" \
        ${signup_relays[@]+"${signup_relays[@]}"} \
        AMETHYST_REACHABLE_RELAYS="$LOCAL_RELAYS" \
        JAVA_TOOL_OPTIONS="-Djdk.net.hosts.file=$LAB/hosts" \
        ${LAB_OFFSCREEN:+AMETHYST_OFFSCREEN=1} \
        "$RUN_HEADLESS" start --local-only "${account[@]}" ) 2>&1 | tail -1
    # run-headless sets -Damethyst.agentsDir=$run/agents, so an off-screen window registers there; the
    # device panel reads ~/.amethyst/agents/offscreen. Link it so the panel lists the window.
    if [ -n "${LAB_OFFSCREEN:-}" ]; then
      mkdir -p "$HOME/.amethyst/agents/offscreen"
      for f in "$run"/agents/offscreen/*.json; do [ -e "$f" ] && ln -sf "$f" "$HOME/.amethyst/agents/offscreen/lab-$a.json"; done
    fi
  done
}
stop_desktop() {
  local a
  for a in ${LAB_ACCOUNTS:-A1 A2}; do
    AMETHYST_RUN_DIR="$LAB/desktop/$a" "$RUN_HEADLESS" stop >/dev/null 2>&1
    rm -f "$HOME/.amethyst/agents/offscreen/lab-$a.json"
    say "desktop $a stopped"
  done
}

status() {
  relay_up && echo "relay     UP    ws://$RELAY_NAME:$PORT ws://127.0.0.1:$PORT  pid $(relay_pid)" || echo "relay     DOWN"
  echo "hosts     $(head -1 "$LAB/hosts" 2>/dev/null)   (LAN IP now: $(lan_ip))"
  if docker ps --format '{{.Names}} {{.Status}}' 2>/dev/null | grep "^$COORD "; then :; else echo "cordn     DOWN"; fi
  [ -x "$LAB/scripts/wnd.sh" ] && "$LAB/scripts/wnd.sh" status
  [ -x "$LAB/scripts/armada.sh" ] && "$LAB/scripts/armada.sh" status
  local d a
  for d in "$LAB"/desktop/*/; do
    [ -d "$d" ] || continue; a="$(basename "$d")"
    desktop_running "$a" && echo "desktop $a UP" || echo "desktop $a DOWN"
  done
}

ALL="hosts relay cordn wnd armada desktop"
cmd="${1:-status}"; shift || true
comps="${*:-$ALL}"
case "$cmd" in
  start) for c in $comps; do "start_$c"; done ;;
  stop)  for c in $(echo "$comps" | tr ' ' '\n' | sed -n '1!G;h;$p'); do [ "$c" = hosts ] || "stop_$c"; done ;;
  status) status ;;
  *) sed -n '3,12p' "$0"; exit 2 ;;
esac
