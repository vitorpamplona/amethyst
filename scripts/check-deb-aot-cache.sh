#!/usr/bin/env bash
# Fails unless the app in a finished .deb starts from its trained AOT cache (add-deb-aot-cache.sh).
#
# Run it last, after every step that rewrites the .deb: one that changed a jar's modification time
# would cost users the cache without a word, since the JVM then loads the classes from the jars.
# -XX:AOTMode=on makes the JVM exit instead. Needs a display (xvfb-run).
#
# Usage: check-deb-aot-cache.sh <path-to-deb>
set -euo pipefail

[[ $# -eq 1 && -f "$1" ]] || { echo "usage: $0 <path-to-deb>" >&2; exit 1; }
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

dpkg-deb -x "$1" "$work/root"
launchers=("$work"/root/opt/*/bin/Amethyst)
[[ -x "${launchers[0]}" ]] || { echo "error: no launcher in $1" >&2; exit 1; }
grep -q '^java-options=-XX:AOTCache=' "$work"/root/opt/*/lib/app/Amethyst.cfg || { echo "error: the launcher in $1 names no AOT cache" >&2; exit 1; }

mkdir "$work/home"
status=0
env HOME="$work/home" SKIKO_RENDER_API=SOFTWARE \
    _JAVA_OPTIONS="-XX:AOTMode=on -Damethyst.exitAfterSeconds=5 -Damethyst.dataDir=$work/data" \
    timeout 120 "${launchers[0]}" > "$work/log" 2>&1 || status=$?
if [[ $status -ne 0 ]] || ! grep -q 'Training run done after' "$work/log"; then
    echo "error: the app in $1 did not start from its AOT cache (exit $status):" >&2
    tail -40 "$work/log" >&2
    exit 1
fi
echo "Starts from its AOT cache: $1"
