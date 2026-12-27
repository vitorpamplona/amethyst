#!/usr/bin/env bash
# Runs a built amy the way a user does: keys, signing, verifying, the event store, and publishing to and
# fetching from a relay of its own. A build can compile and still not start, or lack a native library
# its platform needs. It uses a temporary HOME and never leaves this machine.
#
# Usage: amy-smoke-test.sh <amy launcher>    (bin/amy.bat on Windows, bin/amy or /usr/bin/amy elsewhere)
#        PORT=8640 amy-smoke-test.sh …       to pick the relay's port
set -euo pipefail

[[ $# -eq 1 && -f "$1" ]] || { echo "usage: $0 <amy launcher>" >&2; exit 1; }
amy="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
port="${PORT:-17448}"
relay="ws://127.0.0.1:$port/"
windows=false
[[ "$amy" == *.bat ]] && windows=true

work="$(mktemp -d)"
server=""
cleanup() {
    if [[ -n "$server" ]]; then
        kill "$server" 2> /dev/null || true
        wait "$server" 2> /dev/null || true
    fi
    # On Windows the relay's java outlives the .bat and holds its files.
    rm -rf "${work:?}" 2> /dev/null || true
}
trap cleanup EXIT
mkdir "$work/home"
export HOME="$work/home" AMY_LOCAL_ONLY=1
unset AMY_STORE JAVA_TOOL_OPTIONS _JAVA_OPTIONS JDK_JAVA_OPTIONS

fail() {
    echo "::error::amy smoke test ($amy): $1"
    [[ $# -lt 2 ]] || printf '%s\n' "$2"
    exit 1
}
has() { grep -qF -- "$2" <<< "$1" || fail "$3" "$1"; }

echo "== keys"
has "$("$amy" --json key generate)" '"nsec"' "key generate printed no key"
"$amy" --json --account smoke --secret-backend plaintext init > /dev/null

echo "== sign and verify"
text='pão 🍕'
event="$("$amy" --jsonl event --kind 1 --content "$text")"
if ! grep -qF "\"content\":\"$text\"" <<< "$event"; then
    # Java reads a Windows command line in the system's own code page, so this is a known bug there.
    if $windows; then echo "::warning::amy on Windows signed damaged text: $event"; else fail "signed damaged text" "$event"; fi
fi
has "$("$amy" --json verify <<< "$event")" '"valid":true' "its own event does not verify"

echo "== stderr of a failure is one JSON object"
# A publish checks the signature first, so secp256k1 is loaded; nothing listens on port 1.
status=0
"$amy" --json publish --relay ws://127.0.0.1:1/ --timeout 3 <<< "$event" > /dev/null 2> "$work/stderr" || status=$?
[[ $status -ne 0 ]] || fail "publishing to no relay succeeded"
if [[ "$(grep -c '' "$work/stderr")" != 1 ]] || ! grep -q '^{"error":' "$work/stderr"; then
    fail "stderr holds more than amy's own error" "$(cat "$work/stderr")"
fi

echo "== event store"
has "$("$amy" --json store stat)" '"events"' "store stat failed"

echo "== publish to and fetch from its own relay"
"$amy" serve --port "$port" > "$work/serve.log" 2>&1 &
server=$!
for _ in $(seq 1 60); do
    grep -q "relay up at" "$work/serve.log" && break
    kill -0 "$server" 2> /dev/null || break
    sleep 0.5
done
grep -q "relay up at" "$work/serve.log" || fail "serve did not start" "$(cat "$work/serve.log")"
"$amy" --json publish --relay "$relay" <<< "$event" > /dev/null
id="$(sed -E 's/.*"id":"([0-9a-f]{64})".*/\1/' <<< "$event")"
has "$("$amy" --jsonl fetch --relay "$relay" --kind 1)" "$id" "the relay did not return the published event"

if ! $windows; then
    echo "== through two symlinks, in a C locale and in none"
    mkdir "$work/bin" "$work/links"
    ln -s "$amy" "$work/links/amy-current"
    ln -s ../links/amy-current "$work/bin/amy"
    for locale in "LC_ALL=C" "LANG=C" "LC_ALL=xx_XX.UTF-8" ""; do
        # shellcheck disable=SC2086 # empty when no locale is set
        event="$(env -u LC_ALL -u LC_CTYPE -u LANG $locale "$work/bin/amy" --jsonl event --kind 1 --content "$text" 2>&1)" ||
            fail "did not run through a symlink with locale '$locale'" "$event"
        has "$event" "\"content\":\"$text\"" "signed damaged text with locale '$locale'"
    done
fi
echo "OK: $amy"
