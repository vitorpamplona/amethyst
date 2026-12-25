#!/usr/bin/env bash
#
# marmot-ui-latest.sh — the Amethyst DESKTOP APP, driven through its real UI,
# against MDK master's wn/wnd, on what MDK added after the pinned release: a
# Welcome whose ratchet tree travels by reference (`0xf2e1`,
# `features/ratchet-tree-reference.md`), sealed as a kind 442 post-quantum
# Welcome to the app KeyPackage's `0x8014` wrap key. Nothing reaches public relays: two
# `amy serve` relays, a loopback Blossom store and the app run --local-only.
#
#   marmot-ui-latest.sh start   relays, Blossom, wnd B, the app's account and the
#                               app (logged in); prints what to drive next
#   marmot-ui-latest.sh invite  B creates a group, sets its blob endpoint, invites
#                               the app (by reference, kind 442) and sends a message
#   marmot-ui-latest.sh reply TEXT   drive the app: open Messages, the group, type
#                               TEXT, send, screenshot; then require B to get it
#   marmot-ui-latest.sh check TEXT   whether B has received a message containing TEXT
#   marmot-ui-latest.sh stop    stop the app, wnd, Blossom and the relays
#
# Options: --no-build   skip `:cli:installDist` (use the amy already built)
#          --port N     first of five ports (default 7813): relay, small relay,
#                       Blossom
#
# Why two relays: MDK sends a tree by reference when the inline Welcome would not
# fit the invitee's inbox relay as its NIP-11 document states it. The app's DM
# inbox (kind 10050) is therefore only the second relay, which advertises a small
# max_message_length; its other lists stay on the first.
#
# Env: WN_REPO (MDK checkout, built like the headless harness builds it),
#      AMETHYST_DISPLAY / AMETHYST_RUN_DIR (passed to tools/desktop-run).
# Drive the app with tools/desktop-run/Drive.java; read every screenshot.

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="${MARMOT_UI_STATE_DIR:-$SCRIPT_DIR/state-ui-latest}"
LOG_DIR="$STATE_DIR/logs"
RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

B_DIR="$STATE_DIR/B"
C_DIR="$STATE_DIR/C"
B_SOCKET="$B_DIR/wnd.sock"
C_SOCKET="$C_DIR/wnd.sock"
WN_REPO="${WN_REPO:-$SCRIPT_DIR/state/mdk}"
WN_BIN="$WN_REPO/target/release/wn"
WND_BIN="$WN_REPO/target/release/wnd"
AMY_BIN="$REPO_ROOT/apps/cli/build/install/amy/bin/amy"

MODE="${1:-}"
[[ $# -gt 0 ]] && shift
NO_BUILD=0
BASE_PORT=7813
ARG=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --port) BASE_PORT="$2"; shift ;;
    *) ARG="$1" ;;
  esac
  shift
done

RELAY_HOST=127.0.0.2
RELAY_PORT=$BASE_PORT
RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"
TREE_REF_RELAY_HOST=127.0.0.3
TREE_REF_RELAY_PORT=$(( BASE_PORT + 1 ))
TREE_REF_RELAY_URL="ws://$TREE_REF_RELAY_HOST:$TREE_REF_RELAY_PORT"
TREE_REF_RELAY_MAX="${TREE_REF_RELAY_MAX:-16384}"
BLOSSOM_HOST=127.0.0.1
BLOSSOM_PORT=$(( BASE_PORT + 2 ))
BLOSSOM_URL="http://$BLOSSOM_HOST:$BLOSSOM_PORT"
BLOSSOM_PID=""

export WN_ALLOW_LOOPBACK_RELAYS=1
export WN_ALLOW_LOOPBACK_BLOB_ENDPOINTS=1
HEADLESS="$REPO_ROOT/tools/desktop-run/run-headless.sh"

case "$MODE" in
  start|invite|reply|check|stop) ;;
  *) sed -n '3,30p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 2 ;;
esac

mkdir -p "$LOG_DIR" "$B_DIR/logs" "$C_DIR/logs"
: >"$LOG_FILE"
: >"$RESULTS_FILE"
INTEROP_SUITE=marmot-ui-latest
# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"
# shellcheck source=setup.sh
source "$SCRIPT_DIR/setup.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"
# shellcheck source=tests-tree-reference.sh
source "$SCRIPT_DIR/tests-tree-reference.sh"
B_SOCKET="$(short_socket_path "$B_SOCKET")"
C_SOCKET="$(short_socket_path "$C_SOCKET")"

amy_app() { HOME="$STATE_DIR/app" "$AMY_BIN" --account app --secret-backend plaintext --json "$@" 2>>"$LOG_FILE"; }
load_npub() { B_NPUB=$(cat "$STATE_DIR/b.npub" 2>/dev/null || true); APP_NPUB=$(cat "$STATE_DIR/app.npub" 2>/dev/null || true); }

stop_all() {
  "$HEADLESS" stop >/dev/null 2>&1 || true
  stop_daemons
  [[ -f "$STATE_DIR/blossom.pid" ]] && kill "$(cat "$STATE_DIR/blossom.pid")" 2>/dev/null
  rm -f "$STATE_DIR/blossom.pid"
  stop_tree_ref_relay
  stop_local_relay
}

case "$MODE" in
  stop)
    stop_all; echo stopped; exit 0 ;;
  reply)
    # Coordinates of the default run-headless window (wide shell, drawer open):
    # drawer "Messages", the first chat row, the composer, its send button.
    # Enter in the composer adds a newline, so the send button is clicked.
    load_npub
    [[ -n "$ARG" ]] || { fail_msg "reply needs TEXT"; exit 2; }
    gid=$(cat "$STATE_DIR/group.mls" 2>/dev/null || true)
    run_dir="${AMETHYST_RUN_DIR:-/tmp/amethyst-desktop-run}"
    DISPLAY="${AMETHYST_DISPLAY:-:99}" java "$REPO_ROOT/tools/desktop-run/Drive.java" \
      click 209 411 \; sleep 1500 \; click 560 178 \; sleep 2500 \; \
      shot "$run_dir/ui-latest-chat.png" \; click 880 916 \; sleep 500 \; type "$ARG" \; \
      sleep 500 \; click 1055 916 \; sleep 3000 \; shot "$run_dir/ui-latest-sent.png" >>"$LOG_FILE" 2>&1 \
      || { fail_msg "Drive.java failed (see $LOG_FILE)"; exit 1; }
    echo "screenshots: $run_dir/ui-latest-chat.png $run_dir/ui-latest-sent.png (read both)"
    if wait_for_message B "$gid" "$ARG" 60; then echo "B has it"; exit 0; fi
    echo "B does not have it"; exit 1 ;;
  check)
    load_npub
    gid=$(cat "$STATE_DIR/group.mls" 2>/dev/null || true)
    if wait_for_message B "$gid" "$ARG" 60; then echo "B has it"; exit 0; fi
    echo "B does not have it"; exit 1 ;;
  invite)
    load_npub
    before=$(tree_ref_blob_count)
    app_hex=$(npub_to_hex "$APP_NPUB")
    wraps_before=$(mktemp)
    amy_app fetch --relay "$TREE_REF_RELAY_URL" --kind 1059 --tag "p=$app_hex" --limit 0 --timeout 8 \
      | jq -r '(.events // [])[] | .id' | sort -u >"$wraps_before"
    out=$(wn_b --json groups create "MDK master by reference" 2>>"$LOG_FILE") || { fail_msg "wn groups create failed"; exit 1; }
    gid=$(printf '%s' "$out" | jq_group_id)
    printf '%s\n' "$gid" >"$STATE_DIR/group.mls"
    wn_b media set-endpoints "$gid" "$BLOSSOM_URL" >>"$LOG_FILE" 2>&1 || { fail_msg "set-endpoints failed"; exit 1; }
    wn_b groups add-members "$gid" "$APP_NPUB" >>"$LOG_FILE" 2>&1 || { fail_msg "add-members failed (see $LOG_FILE)"; exit 1; }
    after=$(tree_ref_blob_count)
    info "tree blobs on Blossom: $before -> $after"
    # wn sent the tree by reference only if it stored a blob; otherwise this run
    # would show an inline join and prove nothing new.
    if (( after <= before )); then fail_msg "wn stored no tree blob ($before -> $after): the Welcome went inline"; exit 1; fi
    # The app's KeyPackage carries a 0x8014 wrap key, so MDK master must seal the Welcome as a
    # kind 442 post-quantum Welcome (`transports/nostr.md`); amy holds the app's key and unwraps it.
    kinds=$(amy_app fetch --relay "$TREE_REF_RELAY_URL" --kind 1059 --tag "p=$app_hex" --limit 0 --timeout 8 \
      | jq -c '(.events // [])[]' | while IFS= read -r wrap; do
          grep -qx "$(printf '%s' "$wrap" | jq -r '.id')" "$wraps_before" && continue
          amy_app gift unwrap "$wrap" | jq -r '.event.kind // empty'
        done | sort -u | paste -sd, -)
    rm -f "$wraps_before"
    info "Welcome rumor kinds to the app: ${kinds:-none}"
    [[ ",$kinds," == *,442,* ]] || { fail_msg "wn's Welcome to the app was not kind 442 (kinds: '${kinds:-none}')"; exit 1; }
    wn_b messages send "$gid" "hello from MDK master, tree by reference" >>"$LOG_FILE" 2>&1 || { fail_msg "wn send failed"; exit 1; }
    echo "group $gid; blobs $before -> $after; Welcome kinds $kinds"
    exit 0 ;;
esac

# --- start -------------------------------------------------------------------
stop_all
rm -rf "$STATE_DIR/app" "$STATE_DIR/blossom" "$B_DIR" "$C_DIR" "$RELAY_DATA" "$STATE_DIR"/*.npub "$STATE_DIR/group.mls"
mkdir -p "$LOG_DIR" "$B_DIR/logs" "$STATE_DIR/app"
if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 || { fail_msg "gradle :cli:installDist failed"; exit 1; }
fi
[[ -x "$WND_BIN" ]] || { fail_msg "no wnd at $WND_BIN: build MDK first (the headless harness does)"; exit 1; }

start_local_relay
start_tree_ref_relay || { fail_msg "the small-message relay never came up"; exit 1; }
start_blossom || { fail_msg "Blossom never came up"; exit 1; }
printf '%s\n' "$BLOSSOM_PID" >"$STATE_DIR/blossom.pid"
start_daemon B "$B_DIR" "$B_SOCKET"
ensure_identity B
for t in nip65 inbox key_package; do wn_b relays add --type "$t" "$RELAY_URL" >/dev/null 2>&1 || true; done
printf '%s\n' "$B_NPUB" >"$STATE_DIR/b.npub"
wn_b profile update --name "Bea (MDK master)" --display-name "Bea (MDK master)" >>"$LOG_FILE" 2>&1 || true

# The app's account: a fresh key whose lists amy publishes before the app starts.
APP_NSEC="$("$AMY_BIN" --json key generate 2>>"$LOG_FILE" | jq -r .nsec)"
( umask 077; printf '%s\n' "$APP_NSEC" >"$STATE_DIR/app.nsec" )
APP_NPUB=$(amy_app init --nsec "$APP_NSEC" | jq -r .npub)
APP_NSEC=""
printf '%s\n' "$APP_NPUB" >"$STATE_DIR/app.npub"
{
  amy_app relay nip65 clear
  amy_app relay add "$RELAY_URL"
  amy_app relay dm remove "$RELAY_URL"
  amy_app relay dm add "$TREE_REF_RELAY_URL"
  amy_app relay publish-lists
  amy_app profile edit --name "Desktop tester"
} >>"$LOG_FILE" 2>&1

step "starting the desktop app"
export AMETHYST_LOCAL_RELAYS="$RELAY_URL,$TREE_REF_RELAY_URL"
# --fresh: a profile an earlier run left keeps its shared settings (a collapsed
# drawer section moves every row the drive helpers click).
"$HEADLESS" start --fresh --local-only --login-file "$STATE_DIR/app.nsec" | tail -3

cat <<EOF

  relays   $RELAY_URL, $TREE_REF_RELAY_URL (DM inbox, max_message_length $TREE_REF_RELAY_MAX)
  blossom  $BLOSSOM_URL ($STATE_DIR/blossom/blobs)
  B        $B_NPUB (wnd, MDK $(cat "$WN_REPO/target/release/.harness-built-sha" 2>/dev/null | cut -c1-12))
  app      $APP_NPUB

  Next: $0 invite     (B invites the app, the tree by reference)
        $0 reply TEXT (the app sends TEXT through its UI; B must receive it)
        or drive it yourself with tools/desktop-run/Drive.java, then $0 check TEXT
        $0 stop
EOF
