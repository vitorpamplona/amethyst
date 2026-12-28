#!/usr/bin/env bash
# Fails unless this amy starts from its trained AOT cache (train-amy-aot-cache.sh), and loads no
# machine code from it: that code is made for the CPU it was trained on (#5069). Run it on the finished
# tarball, unpacked, or the installed package: a step that touched a jar would cost users the
# cache without a word.
#
# Usage: check-amy-aot-cache.sh <amy launcher>
set -euo pipefail

[[ $# -eq 1 && -x "$1" ]] || { echo "usage: $0 <amy launcher>" >&2; exit 1; }
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
# AOTMode=on makes the JVM exit where it would skip the cache.
if ! env -u JAVA_TOOL_OPTIONS -u JDK_JAVA_OPTIONS _JAVA_OPTIONS="-XX:AOTMode=on -Xlog:aot+codecache+init=info:stdout" \
    "$1" kind 1 > "$log" 2>&1; then
    echo "error: $1 does not start from its AOT cache:" >&2
    tail -20 "$log" >&2
    exit 1
fi
if grep -Eq 'Loaded [1-9][0-9]* AOT code entries' "$log"; then
    echo "error: the AOT cache of $1 holds machine code, which may not run on a user's CPU" >&2
    exit 1
fi
echo "Starts from its AOT cache: $1"
