#!/usr/bin/env bash
#
# live-signals.sh — cordn's live signals (who is online, who is typing; the draft
# `spec/applications/live-signals.md`) between two amy accounts, through the REFERENCE
# coordinator, on a local relay.
#
# amy holds the same CordnLiveLeases the app's chat screen holds (`amy cordn live`), so this is
# the app's sending and receiving code against a real coordinator rather than the in-memory
# fixture the unit tests use.
#
# The coordinator decides what this can check. It reads `tools/list`:
#
#   - with `msg_post_live` (a coordinator built from Cordn-msg/cordn's `spec/live-signals`
#     branch, PR #19; not in any published image as of v0.6.4): A's online and typing reach B,
#     B's reach A, and the closing states (`offline`, `stop`) end them on the other side before
#     their leases would have run out.
#   - without it (`ghcr.io/cordn-msg/cordn:latest`, v0.6.4): nothing is posted, nothing is heard,
#     and nothing fails, which is what the app must do on such a coordinator.
#
# The coordinator is UNLICENSED: read the header of stack.sh before running this. To build one
# with live signals, in a directory of its own outside this repo:
#
#   gh api repos/Cordn-msg/cordn/tarball/<spec/live-signals head> | tar xz --strip-components=1
#   docker build -t local/cordn-live .
#   CORDN_IMAGE=local/cordn-live ./cli/tests/cordn/live-signals.sh
#
# Prereqs: what stack.sh needs (Docker, the coordinator image, `./gradlew :cli:installDist
# :geode:installDist`), python3, bash.
#
# Usage:
#   ./cli/tests/cordn/live-signals.sh                       # expects no live signals
#   CORDN_IMAGE=local/cordn-live ./cli/tests/cordn/live-signals.sh
#
# Exit 0 only if every step passed; 2 when a prerequisite is missing.

set -uo pipefail

HERE="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PORT="${PORT:-7449}"
CONTAINER="${CONTAINER:-cordn-live-signals}"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/cordn-live.XXXXXX")"
# shellcheck source=stack.sh
. "$HERE/stack.sh"

export AMY_PASSPHRASE="${AMY_PASSPHRASE:-cordn-live-signals}"

fail=0
step() { echo; echo "── $*"; }
ok() { echo "   ok: $*"; }
bad() { echo "   FAIL: $*"; fail=1; }

amy() { local who=$1; shift; HOME="$WORK/$who" "$AMY" --account "$who" --secret-backend ncryptsec "$@" 2>>"$WORK/$who.err"; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); v=d$1; print(v if isinstance(v,str) else json.dumps(v))"; }
# has FILE KEY PK — the JSON in FILE lists PK under KEY.
has() { python3 -c "import json,sys; sys.exit(0 if sys.argv[3] in json.load(open(sys.argv[1])).get(sys.argv[2],[]) else 1)" "$1" "$2" "$3"; }
empty() { python3 -c "import json,sys; sys.exit(0 if not json.load(open(sys.argv[1])).get(sys.argv[2]) else 1)" "$1" "$2"; }

trap stack_down EXIT

step "prerequisites"
stack_require
ok "run state in $WORK"

step "geode on $RELAY, and the reference coordinator ($IMAGE)"
stack_up
ok "coordinator $COORD"

step "two amy accounts in one group"
for who in a b; do
    mkdir -p "$WORK/$who"
    amy "$who" create --name "Live $who" --json >/dev/null
    amy "$who" cordn coordinator add --coordinator "$COORD" --relay "$RELAY" --json >/dev/null
    amy "$who" cordn keypackage publish --json >/dev/null
done
A_PK=$(amy a whoami --json | field "['hex']")
B_PK=$(amy b whoami --json | field "['hex']")
GID=$(amy a cordn group create --name "live signals" --json | field "['gid']")
amy a cordn invite --gid "$GID" --pubkey "$B_PK" --json >/dev/null
for _ in $(seq 10); do
    [ "$(amy b cordn join --all --json | field "['joined']")" = "[\"$GID\"]" ] && break
    sleep 2
done
amy b cordn group list --json | grep -q "$GID" && ok "a made $GID, b joined" || { bad "b never joined"; exit 1; }
amy a cordn fetch --json >/dev/null

step "does the coordinator list msg_post_live?"
LIVE=$(amy a cordn coordinator info --json | field "['live_signals']")
echo "   live_signals: $LIVE"
[ "$LIVE" = true ] || [ "$LIVE" = false ] || { bad "coordinator info has no live_signals"; exit 1; }

# speak WHO LISTENER — WHO holds online and typing for 10 s while LISTENER listens for 22 s, so
# the listener also hears the closing states and sees them end before a lease would run out
# (typing 30 s, online 90 s).
speak() {
    amy "$2" cordn live --gid "$GID" --hold 22000 --json >"$WORK/hear-$2.json" &
    local listener=$!
    sleep 4
    amy "$1" cordn live --gid "$GID" --online --typing --hold 10000 --json >"$WORK/say-$1.json"
    wait "$listener"
    echo "   $1 sent: $(field "['sent']" <"$WORK/say-$1.json")"
    echo "   $2 heard: online $(field "['online_seen']" <"$WORK/hear-$2.json"), typing $(field "['typing_seen']" <"$WORK/hear-$2.json")"
}

if [ "$LIVE" = true ]; then
    for pair in "a b $A_PK" "b a $B_PK"; do
        set -- $pair
        step "$1 is online and typing; $2 sees it, then sees it end"
        speak "$1" "$2"
        grep -q '20000:online' "$WORK/say-$1.json" && grep -q '20001:start' "$WORK/say-$1.json" && ok "$1 posted online and typing" || bad "$1 posted no online or typing"
        grep -q '20000:offline' "$WORK/say-$1.json" && grep -q '20001:stop' "$WORK/say-$1.json" && ok "and offline and stop on the way out" || bad "$1 never said offline or stop"
        has "$WORK/hear-$2.json" online_seen "$3" && ok "$2 saw $1 online" || bad "$2 never saw $1 online"
        has "$WORK/hear-$2.json" typing_seen "$3" && ok "$2 saw $1 typing" || bad "$2 never saw $1 typing"
        empty "$WORK/hear-$2.json" online_now && empty "$WORK/hear-$2.json" typing_now &&
            ok "offline and stop ended both at once, not a lease running out" || bad "$2 still shows $1 online or typing after $1 left"
    done
else
    step "a coordinator without live signals: nothing posted, nothing heard, nothing fails"
    speak a b
    empty "$WORK/say-a.json" sent && ok "a posted nothing" || bad "a posted live signals to a coordinator that has none"
    empty "$WORK/hear-b.json" online_seen && empty "$WORK/hear-b.json" typing_seen && ok "b heard nothing" || bad "b heard live signals"
    amy a cordn send --gid "$GID" --text "still works" --json >/dev/null
    amy b cordn fetch --json | grep -q "still works" && ok "messages still go" || bad "messages broke"
fi

echo
[ "$fail" = 0 ] && echo "live-signals: PASSED (live_signals=$LIVE)" || echo "live-signals: FAILED (state in $WORK)"
exit "$fail"
