#!/usr/bin/env bash
#
# Runs the desktop app (the same shared UI Android renders) on a virtual X display, so an agent in a
# headless container can launch it, look at it and click through it. See README.md next to this file.
# On macOS there is no Xvfb: the app opens on the real screen, and shots and clicks go there (Java
# needs the Screen Recording and Accessibility permissions of whatever runs this script).
#
#   tools/desktop-run/run-headless.sh start [options]   # build + launch, wait for the first paint
#   tools/desktop-run/run-headless.sh shot [file.png]   # screenshot (default: $RUN_DIR/shot.png)
#   tools/desktop-run/run-headless.sh logs              # tail of the app log, errors first
#   tools/desktop-run/run-headless.sh stop              # stop the app (Xvfb keeps running)
#
# start options (the login is transient: no key prompt, nothing saved; one of the three at most):
#   --fresh             start from an empty profile
#   --login <npub>      open logged in with a public key (npub, nprofile, name@domain)
#   --login-file <path> open logged in with the key in that file (an nsec stays out of `ps`), e.g.
#                       $RUN_DIR/profile/signup.nsec, read before --fresh clears the profile
#   --signup "<name>"   sign up a new account as the Sign Up button does; it publishes to public
#                       relays, and its nsec goes to $RUN_DIR/profile/signup.nsec
#   --local-only        the app reaches 127.0.0.1 and the hosts of AMETHYST_LOCAL_RELAYS and
#                       AMETHYST_REACHABLE_RELAYS (reached, never added to the account), nothing
#                       else (its proxy points at a closed port, and AMETHYST_LOCAL_ONLY=1 makes the
#                       app dial only those relays and keep its built-in Tor off), so a test account
#                       can't publish elsewhere; with --signup the new account's relay lists name only
#                       AMETHYST_LOCAL_RELAYS (which it then requires) instead of the public defaults
#
# Env: AMETHYST_DISPLAY (default :99), AMETHYST_SCREEN (default 1600x1000x24),
#      AMETHYST_RUN_DIR (default /tmp/amethyst-desktop-run: log, profile, agent workstreams, screenshots),
#      AMETHYST_START_TIMEOUT seconds (default 900: a cold Gradle build is slow),
#      AMETHYST_RUN_ARGS extra Gradle arguments, e.g. "-Damethyst.update.devCheck=true",
#      AMETHYST_LOGIN / AMETHYST_SIGNUP, which the app reads itself: what --login and --signup set.

set -uo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DRIVE="$REPO_ROOT/tools/desktop-run/Drive.java"
DISPLAY_NUM="${AMETHYST_DISPLAY:-:99}"
SCREEN="${AMETHYST_SCREEN:-1600x1000x24}"
RUN_DIR="${AMETHYST_RUN_DIR:-/tmp/amethyst-desktop-run}"
TIMEOUT="${AMETHYST_START_TIMEOUT:-900}"
LOG="$RUN_DIR/app.log"
DATA_DIR="$RUN_DIR/profile"
# The coding-agent workstreams too: never the user's own (~/.amethyst/agents), which their app runs.
AGENTS_DIR="$RUN_DIR/agents"
PID_FILE="$RUN_DIR/gradle.pid"
MAC=false
[ "$(uname -s)" = "Darwin" ] && MAC=true
# On macOS the window goes where this says (x y width height, in screen points), and shots show only
# it: the rest of the real screen is the user's. Click at window coordinates + x, y.
MAC_BOUNDS="${AMETHYST_MAC_BOUNDS:-80 80 1380 900}"
SHOT_REGION=""
$MAC && SHOT_REGION="$MAC_BOUNDS"

mkdir -p "$RUN_DIR"
if ! $MAC; then
  export DISPLAY="$DISPLAY_NUM"
  # Xvfb has no GL: start on the software renderer instead of failing over from OpenGL.
  export SKIKO_RENDER_API="${SKIKO_RENDER_API:-SOFTWARE}"
fi
# Anchored on the java binary so pgrep/pkill never match a shell whose command line mentions the class,
# and on this run's profile so `stop` and `start` leave alone an app another run dir started (two
# agents, or a benchmark beside a manual session, each on its own AMETHYST_DISPLAY/AMETHYST_RUN_DIR).
APP_PATTERN="^[^ ]*java .*-Damethyst\\.dataDir=$DATA_DIR .*AmethystDesktopKt"

drive() { java "$DRIVE" "$@" 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS'; }

app_running() { pgrep -f "$APP_PATTERN" > /dev/null; }

ensure_xvfb() {
  $MAC && return
  if xdpy_alive; then return; fi
  command -v Xvfb > /dev/null || { echo "Xvfb is not installed (apt-get install xvfb)" >&2; exit 1; }
  Xvfb "$DISPLAY_NUM" -screen 0 "$SCREEN" -nolisten tcp > "$RUN_DIR/xvfb.log" 2>&1 &
  for _ in $(seq 1 50); do xdpy_alive && return; sleep 0.1; done
  echo "Xvfb did not start on $DISPLAY_NUM; see $RUN_DIR/xvfb.log" >&2
  exit 1
}

# The X socket exists once Xvfb accepts connections.
xdpy_alive() { [ -S "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] && pgrep -f "^[^ ]*Xvfb $DISPLAY_NUM" > /dev/null; }

stop_app() {
  pkill -f "$APP_PATTERN" 2> /dev/null
  [ -f "$PID_FILE" ] && kill "$(cat "$PID_FILE")" 2> /dev/null
  rm -f "$PID_FILE"
  for _ in $(seq 1 50); do app_running || return 0; sleep 0.2; done
  pkill -9 -f "$APP_PATTERN" 2> /dev/null
}

print_errors() {
  # Uncaught exceptions, crash reports and Compose errors, most useful first.
  grep -nE 'Exception|Error:|FATAL|\bE/|Caused by' "$LOG" | grep -vE 'JAVA_TOOL_OPTIONS' | head -40
}

case "${1:-}" in
  start)
    shift
    fresh=false
    local_only=false
    account_options=0
    while [ $# -gt 0 ]; do
      case "$1" in
        --fresh) fresh=true ;;
        --local-only) local_only=true ;;
        --login)
          [ $# -ge 2 ] || { echo "--login needs a key" >&2; exit 2; }
          # On the command line the key shows in `ps` and in the shell history: public keys only.
          # Any case, as the app reads keys; a bare 64-char hex key or a seed phrase is a private key.
          login_lower="$(printf '%s' "$2" | tr '[:upper:]' '[:lower:]')"
          if [[ "$login_lower" == nsec1* || "$login_lower" == ncryptsec1* || "$login_lower" =~ ^[0-9a-f]{64}$ || "$2" =~ [[:space:]] ]]; then
            echo "--login takes public keys only: a private key on the command line shows in ps. Use --login-file." >&2
            exit 2
          fi
          export AMETHYST_LOGIN="$2"
          unset AMETHYST_SIGNUP
          account_options=$((account_options + 1))
          shift
          ;;
        --login-file)
          [ $# -ge 2 ] || { echo "--login-file needs a path" >&2; exit 2; }
          [ -r "$2" ] || { echo "Cannot read the key file $2" >&2; exit 2; }
          AMETHYST_LOGIN="$(tr -d '[:space:]' < "$2")"
          [ -n "$AMETHYST_LOGIN" ] || { echo "The key file $2 is empty" >&2; exit 2; }
          export AMETHYST_LOGIN
          unset AMETHYST_SIGNUP
          account_options=$((account_options + 1))
          shift
          ;;
        --signup)
          [ $# -ge 2 ] && [ -n "$2" ] || { echo "--signup needs a display name" >&2; exit 2; }
          export AMETHYST_SIGNUP="$2"
          unset AMETHYST_LOGIN
          account_options=$((account_options + 1))
          shift
          ;;
        *)
          echo "Unknown start option: $1" >&2
          sed -n '3,23p' "$0" >&2
          exit 2
          ;;
      esac
      shift
    done
    [ "$account_options" -le 1 ] || { echo "Pass only one of --login, --login-file and --signup" >&2; exit 2; }
    # A sign-up names its relays in every list it publishes: on a local-only run, only the local ones.
    unset AMETHYST_SIGNUP_RELAYS
    # The app enforces local-only itself too (LocalOnlyNetwork): only these relays dial, HTTP to any
    # other host is refused, and the built-in Tor stays off (Arti's sockets skip the JVM proxy below).
    if $local_only; then export AMETHYST_LOCAL_ONLY=1; else unset AMETHYST_LOCAL_ONLY; fi
    if $local_only && [ -n "${AMETHYST_SIGNUP:-}" ]; then
      [ -n "${AMETHYST_LOCAL_RELAYS:-}" ] || { echo "--signup with --local-only needs AMETHYST_LOCAL_RELAYS: the relays the new account gets instead of the public defaults" >&2; exit 2; }
      export AMETHYST_SIGNUP_RELAYS="$AMETHYST_LOCAL_RELAYS"
    fi
    # After the options: --login-file may name the signup.nsec this deletes.
    $fresh && rm -rf "$DATA_DIR"
    # The window sizes itself to the screen only when no bounds were saved; keep it reproducible.
    rm -f "$DATA_DIR/window-bounds.properties"
    if $MAC; then
      read -r bx by bw bh <<< "$MAC_BOUNDS"
      mkdir -p "$DATA_DIR"
      printf 'x=%s\ny=%s\nwidth=%s\nheight=%s\nmaximized=false\n' "$bx" "$by" "$bw" "$bh" > "$DATA_DIR/window-bounds.properties"
    fi
    stop_app
    ensure_xvfb
    : > "$LOG"
    # Redirected as a whole, so no process keeps the caller's stdout open: `start | tail` returns.
    run_args="${AMETHYST_RUN_ARGS:-}"
    if $local_only; then
      # Every outbound connection here goes through the JVM's proxy, except http.nonProxyHosts.
      # Pointing the proxy at a closed port and narrowing that list to loopback (the sandbox's
      # list also lets LAN ranges through) leaves only this machine reachable.
      # The app inherits the environment from Gradle; --offline keeps Gradle off the network too.
      # The hosts of AMETHYST_LOCAL_RELAYS and AMETHYST_REACHABLE_RELAYS get through too, so a test relay on another local address
      # (named through -Djdk.net.hosts.file, which this keeps) is reachable as well.
      # Both the name and its address: the app resolves names itself, so the proxy check can see
      # either. The address comes from -Djdk.net.hosts.file when the caller passes one, else DNS.
      hosts_file="$(printf '%s' "${JAVA_TOOL_OPTIONS:-}" | sed -nE 's/.*-Djdk\.net\.hosts\.file=([^ ]*).*/\1/p')"
      local_hosts=""
      for relay in $(printf "%s" "${AMETHYST_LOCAL_RELAYS:-},${AMETHYST_REACHABLE_RELAYS:-}" | tr "," " "); do
        host="${relay#*://}"; host="${host%%/*}"; host="${host%:*}"
        [ -n "$host" ] || continue
        local_hosts="$local_hosts|$host"
        if [ -n "$hosts_file" ] && [ -r "$hosts_file" ]; then
          ip="$(awk -v h="$host" '$0 !~ /^#/ { for (i = 2; i <= NF; i++) if ($i == h) { print $1; exit } }' "$hosts_file")"
        else
          ip="$(getent hosts "$host" 2> /dev/null | awk '{ print $1; exit }')"
        fi
        [ -n "$ip" ] && [ "$ip" != "$host" ] && local_hosts="$local_hosts|$ip"
      done
      export JAVA_TOOL_OPTIONS="$(printf '%s' "${JAVA_TOOL_OPTIONS:-}" | sed -E 's/-Dhttps?\.(proxyHost|proxyPort|nonProxyHosts)=[^ ]*//g') -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=9 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=9 -Dhttp.nonProxyHosts=localhost|127.*|[::1]$local_hosts"
      run_args="$run_args --offline"
    fi
    (cd "$REPO_ROOT" && exec nohup ./gradlew :desktopApp:run --console=plain \
      "-Damethyst.dataDir=$DATA_DIR" "-Damethyst.agentsDir=$AGENTS_DIR" -Damethyst.debug=true $run_args) >> "$LOG" 2>&1 < /dev/null &
    echo $! > "$PID_FILE"
    if $MAC; then where="the screen"; else where="DISPLAY=$DISPLAY_NUM"; fi
    echo "Building and launching (log: $LOG, profile: $DATA_DIR, $where)..."
    deadline=$((SECONDS + TIMEOUT))
    until app_running; do
      if ! kill -0 "$(cat "$PID_FILE")" 2> /dev/null; then
        echo "Gradle exited before the app started:" >&2
        tail -40 "$LOG" >&2
        exit 1
      fi
      [ $SECONDS -ge $deadline ] && { echo "Timed out waiting for the app JVM" >&2; tail -20 "$LOG" >&2; exit 1; }
      sleep 2
    done
    if $MAC; then
      sleep 15 # the real screen is never blank: no paint to wait for, only the window to come up
    elif ! drive waitpaint 120000; then
      echo "The app JVM started but never painted a window:" >&2
      print_errors >&2
      exit 1
    fi
    sleep 3 # first frames settle (fonts, theme)
    if ! app_running; then
      echo "The app painted and then died:" >&2
      print_errors >&2
      exit 1
    fi
    drive shot "$RUN_DIR/shot.png" $SHOT_REGION
    if $MAC; then
      echo "Running. Look at $RUN_DIR/shot.png (the window only, at $MAC_BOUNDS); drive it with: java $DRIVE <cmd>, in screen points"
    else
      echo "Running. Look at $RUN_DIR/shot.png; drive it with: DISPLAY=$DISPLAY_NUM java $DRIVE <cmd>"
    fi
    ;;
  shot)
    drive shot "${2:-$RUN_DIR/shot.png}" $SHOT_REGION
    ;;
  logs)
    app_running && echo "app: running" || echo "app: NOT running"
    echo "--- errors ---"
    print_errors
    echo "--- tail ---"
    tail -30 "$LOG"
    ;;
  stop)
    stop_app
    echo "stopped"
    ;;
  *)
    sed -n '3,23p' "$0"
    exit 2
    ;;
esac
