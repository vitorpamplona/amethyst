#!/usr/bin/env bash
#
# catallax-interop.sh — Catallax contract work between Amethyst (amy) and the other Catallax
# apps, over the embedded `amy serve` relay (geode). amy builds its events with the same commons
# code as the app's Bounties screen; the other apps' own code (the reference client's parser and
# grantless's builders, catallax-apps.ts) reads and writes on the same relay. We assert:
#
#   1. An Amethyst bounty as the reference client and grantless read it: a patron, an arbiter
#      service, a bid, the patron assigning the worker, and the worker marking it submitted
#      under the patron's d with its own key. Both apps see it submitted by that worker, and so
#      does amy, which refuses a stranger's move.
#   2. The arbiter's conclusion cites the payout first and the task version second, the order
#      the reference client reads by position.
#   3. A crowdfunded bounty links its NIP-75 goal both ways; a task without an arbiter keeps
#      its worker out of the arbiter's slot.
#   4. grantless's moves read by amy: the arbiter marks the task funded and concludes it with
#      grantless's builders; amy sees funded, then concluded.
#
# Usage: cli/tests/catallax/catallax-interop.sh [--no-build] [--port N]
#   REF_DIR       checkout of github.com/vcavallo/catallax-reference-client
#   GRANTLESS_DIR checkout of github.com/vcavallo/grantless
# Needs bun and jq. Local only: amy refuses every host but this machine (AMY_LOCAL_ONLY).

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-catallax-interop"
LOG_DIR="$STATE_DIR/logs"

RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
NO_BUILD=0
RELAY_HOST=127.0.0.1
RELAY_PORT=7798

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --port) RELAY_PORT="$2"; shift ;;
    -h|--help)
      sed -n '3,22p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'
      exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

: "${REF_DIR:?set REF_DIR to a checkout of github.com/vcavallo/catallax-reference-client}"
: "${GRANTLESS_DIR:?set GRANTLESS_DIR to a checkout of github.com/vcavallo/grantless}"
export REF_DIR GRANTLESS_DIR

RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR"
for who in patron arbiter worker stranger; do mkdir -p "$STATE_DIR/$who"; done
: >"$LOG_FILE"
: >"$RESULTS_FILE"

source "$SCRIPT_DIR/../lib.sh"
source "$SCRIPT_DIR/../headless/helpers.sh"

command -v jq >/dev/null || { fail_msg "jq is required"; exit 1; }
command -v bun >/dev/null || { fail_msg "bun is required"; exit 1; }

if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 \
    || { fail_msg "gradle :cli:installDist failed"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary missing at $AMY_BIN"; exit 1; }

trap stop_local_relay EXIT
start_local_relay

amy_as() { local who="$1"; shift; HOME="$STATE_DIR/$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@"; }
patron() { amy_as patron "$@" 2>>"$LOG_FILE"; }
arbiter() { amy_as arbiter "$@" 2>>"$LOG_FILE"; }
worker() { amy_as worker "$@" 2>>"$LOG_FILE"; }
stranger() { amy_as stranger "$@" 2>>"$LOG_FILE"; }

check() {
  local id="$1" json="$2" expr="$3" note="${4:-}"
  if jq -e "$expr" <<<"$json" >/dev/null 2>&1; then
    record_result "$id" pass "$note"
  else
    record_result "$id" fail "$(head -c 400 <<<"$json")"
  fi
}

refused() {
  local id="$1" code="$2" out
  shift 2
  if out="$(amy_as "$@" 2>&1)"; then
    record_result "$id" fail "accepted: $(head -c 200 <<<"$out")"
  elif grep -q "$code" <<<"$out"; then
    record_result "$id" pass "$code"
  else
    record_result "$id" fail "wrong error: $(head -c 200 <<<"$out")"
  fi
}

# What the other apps make of everything on the relay.
apps_read() {
  stranger fetch --kind 33401,3402,9041 --relay "$RELAY_URL" --limit 0 | jq -s '[.[] | if type == "array" then .[] elif .events then .events[] else . end]' >"$STATE_DIR/events.json"
  bun "$SCRIPT_DIR/catallax-apps.ts" read "$STATE_DIR/events.json" 2>>"$LOG_FILE"
}

# Signs and publishes what grantless's builder writes, as WHO.
grantless_as() {
  local who="$1" mode="$2" coord="$3" value="$4" template
  stranger fetch --kind 33401,3402 --relay "$RELAY_URL" --limit 0 | jq -s '[.[] | if type == "array" then .[] elif .events then .events[] else . end]' >"$STATE_DIR/events.json"
  template="$(bun "$SCRIPT_DIR/catallax-apps.ts" "$mode" "$STATE_DIR/events.json" "$coord" "$value" 2>>"$LOG_FILE")"
  amy_as "$who" event --template "$template" --publish --relay "$RELAY_URL" 2>>"$LOG_FILE"
}

banner "four accounts on $RELAY_URL"
for who in patron arbiter worker stranger; do
  "$who" init >>"$LOG_FILE" || { record_result "$who-init" fail; exit 1; }
  "$who" relay nip65 clear >>"$LOG_FILE"
  "$who" relay add "$RELAY_URL" >>"$LOG_FILE"
  "$who" relay publish-lists >>"$LOG_FILE"
done
PATRON="$(patron whoami | jq -r .hex)"
ARBITER="$(arbiter whoami | jq -r .hex)"
WORKER="$(worker whoami | jq -r .hex)"
record_result "setup" pass "patron=${PATRON:0:8} arbiter=${ARBITER:0:8} worker=${WORKER:0:8}"

# --- 1. an Amethyst bounty, moved by its worker -----------------------------------------
banner "1. an Amethyst bounty in the other apps"
SERVICE="$(arbiter catallax arbiter create --name "Fair Judge" --fee-type percentage --fee 0.05 | jq -r .address)"
TASK_OUT="$(patron catallax task create --title "Write the docs" --amount 21000 --arbiter "$SERVICE" --requirements "A README")"
TASK="$(jq -r .address <<<"$TASK_OUT")"
check created "$TASK_OUT" ".address == \"33401:$PATRON:\" + (.address | split(\":\")[2]) and .arbiter == \"$ARBITER\""
worker catallax bid "$TASK" --amount 20000 "I can write it" >>"$LOG_FILE"
patron catallax task move "$TASK" --status in_progress --worker "$WORKER" >>"$LOG_FILE"
check worker-submits "$(worker catallax task move "$TASK" --status submitted)" ".pubkey == \"$WORKER\" and .address == \"$TASK\" and .status == \"submitted\""
refused stranger-cannot-move forbidden stranger catallax task move "$TASK" --status concluded
check amy-reads-workers-copy "$(stranger catallax task show "$TASK")" \
  ".status == \"submitted\" and .worker == \"$WORKER\" and .signed_by_patron == false and .bid_count == 1"
READ="$(apps_read)"
check reference-reads-submitted "$READ" ".reference[\"$TASK\"] | .status == \"submitted\" and .signer == \"$WORKER\" and .patron == \"$PATRON\" and .arbiter == \"$ARBITER\" and .worker == \"$WORKER\""
check grantless-reads-submitted "$READ" ".grantless[\"$TASK\"] | .status == \"submitted\" and .worker == \"$WORKER\""

# --- 2. the arbiter's conclusion ---------------------------------------------------------
banner "2. the conclusion in the reference client's order"
VERSION="$(jq -r ".reference[\"$TASK\"].id" <<<"$READ")"
RECEIPT="$(printf 'a%.0s' {1..64})"
arbiter catallax conclude "$TASK" --resolution successful --details "Good docs" --receipt "$RECEIPT" >>"$LOG_FILE"
READ="$(apps_read)"
check reference-reads-conclusion "$READ" \
  "[.conclusions[] | select(.resolution == \"successful\" and .payout == \"$RECEIPT\" and .task_version == \"$VERSION\" and .worker == \"$WORKER\")] | length == 1"
check amy-reads-concluded "$(stranger catallax task show "$TASK")" '.status == "concluded" and .open == false and .conclusion.resolution == "successful"'

# --- 3. crowdfunding, and a task without an arbiter -------------------------------------
banner "3. a crowdfunded bounty and a patron who judges alone"
CROWD_OUT="$(patron catallax task create --title "Fund a relay" --amount 100000 --arbiter "$SERVICE" --crowdfund)"
CROWD="$(jq -r .address <<<"$CROWD_OUT")"
GOAL="$(jq -r .goal_id <<<"$CROWD_OUT")"
READ="$(apps_read)"
check reference-reads-crowdfund "$READ" ".reference[\"$CROWD\"] | .funding == \"crowdfunding\" and .goal == \"$GOAL\""
check goal-pays-the-arbiter "$(cat "$STATE_DIR/events.json")" \
  "[.[] | select(.kind == 9041 and .id == \"$GOAL\") | select(any(.tags[]; .[0] == \"zap\" and .[1] == \"$ARBITER\") and any(.tags[]; .[0] == \"a\" and .[1] == \"$CROWD\") and any(.tags[]; .[0] == \"amount\" and .[1] == \"100000000\"))] | length == 1"
SOLO="$(patron catallax task create --title "Fix a typo" --amount 1000 | jq -r .address)"
patron catallax task move "$SOLO" --status in_progress --worker "$WORKER" >>"$LOG_FILE"
READ="$(apps_read)"
check worker-not-read-as-arbiter "$READ" ".reference[\"$SOLO\"] | .arbiter == \"$PATRON\" and .worker == \"$WORKER\""

# --- 4. grantless's moves, read by amy --------------------------------------------------
banner "4. grantless's arbiter moves an Amethyst bounty"
GRANT="$(patron catallax task create --title "Translate the app" --amount 50000 --arbiter "$SERVICE" | jq -r .address)"
grantless_as arbiter mark-status "$GRANT" funded >>"$LOG_FILE"
check amy-reads-grantless-funded "$(stranger catallax task show "$GRANT")" ".status == \"funded\" and .signed_by_patron == false and .pubkey == \"$ARBITER\""
grantless_as arbiter conclude "$GRANT" cancelled >>"$LOG_FILE"
check amy-reads-grantless-conclusion "$(stranger catallax task show "$GRANT")" '.status == "concluded" and .conclusion.resolution == "cancelled"'

print_summary
! grep -q $'\tfail\t' "$RESULTS_FILE"
