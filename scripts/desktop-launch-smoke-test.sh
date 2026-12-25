#!/usr/bin/env bash
# Starts a packaged Amethyst on a throwaway profile and fails if it exits early or its log shows a
# crash. Staying alive is not enough: when the window's UI throws, Amethyst's crash window takes its
# place and the process lives on. Every start of v1.22.0 did that, on a runtime without
# java.net.http (#5052), and a check that only watched the process passed it.
#
# Usage: desktop-launch-smoke-test.sh <command that starts the app> [args...]
#   e.g. xvfb-run --auto-servernum scripts/desktop-launch-smoke-test.sh /opt/amethyst/bin/Amethyst
#        scripts/desktop-launch-smoke-test.sh apps/desktopApp/build/compose/binaries/main/app/Amethyst.app/Contents/MacOS/Amethyst
# WAIT_SECS (default 20) is how long it must run clean.
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "usage: $0 <app command> [args...]" >&2
  exit 2
fi

WAIT_SECS="${WAIT_SECS:-20}"
# What the log shows when the UI or a library fails while the process keeps running: the crash
# window's own line, Compose's line for a throw while composing, and a class or native library the
# package lacks.
FATAL='\[CrashWindow\]|Error was captured in composition|NoClassDefFoundError|UnsatisfiedLinkError'

WORK="$(mktemp -d)"
APP_PID=""
cleanup() {
  [[ -n "$APP_PID" ]] && kill "$APP_PID" 2>/dev/null || true
  wait 2>/dev/null || true
  rm -rf "$WORK"
}
trap cleanup EXIT

# A throwaway profile, so the run neither reads nor writes a real one. A jpackage launcher hands its
# arguments to the app, not the JVM, so the property goes through JAVA_TOOL_OPTIONS.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Damethyst.dataDir=$WORK/profile"
"$@" > "$WORK/app.log" 2>&1 &
APP_PID=$!
echo "Started $1 (PID $APP_PID)"

failOnCrash() {
  local crash
  if crash="$(grep -E -m 3 -A 12 "$FATAL" "$WORK/app.log")"; then
    printf "FAIL: the app's log shows a crash:\n%s\n" "$crash" >&2
    exit 1
  fi
}

deadline=$((SECONDS + WAIT_SECS))
while ((SECONDS < deadline)); do
  failOnCrash
  if ! kill -0 "$APP_PID" 2>/dev/null; then
    rc=0
    wait "$APP_PID" || rc=$?
    APP_PID=""
    echo "FAIL: the app exited with code $rc within ${WAIT_SECS}s" >&2
    tail -50 "$WORK/app.log" >&2
    exit 1
  fi
  sleep 1
done
# What it logged in the last second, too.
failOnCrash
echo "PASS: the app ran ${WAIT_SECS}s with no crash in its log"
