#!/usr/bin/env bash
#
# relaygroup-headless.sh — end-to-end check of `amy relaygroup` (NIP-29) against
# an embedded relay (`amy serve`, which boots :geode). No external relay binary.
#
# What it proves:
#   1. relaygroup create publishes 9007 + 9002 and returns a group_id.
#   2. relaygroup message publishes a kind-9 chat scoped to the group.
#   3. relaygroup join publishes 9021 AND adds the group to the kind:10009 list.
#   4. relaygroup list reads that list back (private NIP-44 item decrypts).
#   5. relaygroup browse emits well-formed JSON.
#   6. A mention in a group message (`nostr:npub…`) carries the person's `p` tag.
#   7. Group content stays in the group: the kind 9, a reaction to it, a repost of it
#      and the kind 5s deleting them all carry the group's `h` and reach the group's
#      relay only, never the account's outbox (a second embedded relay).
#   8. Kind 10009 never stores a device-local host (loopback here) when the list already
#      names a host other devices reach for the same group; with none, loopback stays.
#
# A fresh local-only account bootstrapping from the reachable relays is the app's
# LocalOnlyNetwork path, which amy (AMY_LOCAL_ONLY) doesn't share: it is covered by
# commons' DefaultRelaysLocalOnlyTest, not here.
#
# geode is not a NIP-29 relay (it does not sign 39000-39003), so browse/info
# return empty — that's a relay capability, not a client bug, and is out of
# scope here. We assert the client's publish + list-maintenance round-trip.
#
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-relaygroup-headless"
LOG_DIR="$STATE_DIR/logs"
LOG_FILE="$LOG_DIR/run.log"
RESULTS_FILE="$STATE_DIR/results"
AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
PORT="${PORT:-7466}"
OUTBOX_PORT="${OUTBOX_PORT:-7467}"
NO_BUILD=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port)     PORT="$2"; OUTBOX_PORT=$((PORT + 1)); shift ;;
    --no-build) NO_BUILD=1 ;;
    -h|--help)  sed -n '3,28p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR"
: >"$LOG_FILE"
: >"$RESULTS_FILE"

# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"

amy_a() { HOME="$STATE_DIR" "$AMY_BIN" --account A --secret-backend plaintext --json "$@"; }
amy_b() { HOME="$STATE_DIR" "$AMY_BIN" --account B --secret-backend plaintext --json "$@"; }
check() { # check ID COND-EXIT-STATUS PASS-DETAIL FAIL-DETAIL
  if [[ "$2" -eq 0 ]]; then pass_msg "$1: $3"; record_result "$1" pass "$3"; else fail_msg "$1: $4"; record_result "$1" fail "$4"; fi
}
# fetch_on RELAY KIND [TAG] → the events of KIND (optionally matching TAG, e.g. h=GID) on RELAY.
fetch_on() {
  local relay="$1" kind="$2" tag="${3:-}"
  if [[ -n "$tag" ]]; then
    amy_a fetch --relay "$relay" --kind "$kind" --tag "$tag" --timeout 4 2>>"$LOG_FILE"
  else
    amy_a fetch --relay "$relay" --kind "$kind" --timeout 4 2>>"$LOG_FILE"
  fi
}
# count_id JSON ID → how many of the fetched events have id ID.
count_id() { printf '%s' "$1" | jq --arg i "$2" '[.events[] | select(.id == $i)] | length' 2>/dev/null || echo 0; }
# has_h EVENT-JSON GID → 0 when the event carries ["h", GID].
has_h() { printf '%s' "$1" | jq -e --arg g "$2" 'any(.tags[]; .[0] == "h" and .[1] == $g)' >/dev/null 2>&1; }
# in_group_only CHECK-ID ID KIND WHAT → the event is on the group's relay, with the group's `h`, and
# not on the outbox relay.
in_group_only() {
  local id="$1" ev="$2" kind="$3" what="$4" on_group on_outbox
  on_group=$(fetch_on "$RELAY" "$kind" "h=$GID")
  on_outbox=$(fetch_on "$OUTBOX" "$kind")
  if [[ -n "$ev" && "$(count_id "$on_group" "$ev")" -ge 1 && "$(count_id "$on_outbox" "$ev")" -eq 0 ]]; then
    check "$id" 0 "$what $ev carries h=$GID and is on the group relay only"
  else
    check "$id" 1 "" "$what ${ev:-<none>}: on group relay (h=$GID) $(count_id "$on_group" "$ev"), on outbox $(count_id "$on_outbox" "$ev")"
  fi
}

SERVE_PID=""
OUTBOX_PID=""
cleanup() {
  [[ -n "$SERVE_PID" ]] && kill "$SERVE_PID" 2>/dev/null
  [[ -n "$OUTBOX_PID" ]] && kill "$OUTBOX_PID" 2>/dev/null
  wait "$SERVE_PID" "$OUTBOX_PID" 2>/dev/null
}
trap cleanup EXIT

if [[ "$NO_BUILD" -eq 0 ]]; then
  step "building :cli:installDist"
  ( cd "$REPO_ROOT" && ./gradlew -q :cli:installDist ) >>"$LOG_FILE" 2>&1 \
    || { fail_msg "installDist failed (see $LOG_FILE)"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary missing at $AMY_BIN"; exit 1; }

banner "relaygroup headless (group relay on port $PORT, outbox relay on $OUTBOX_PORT)"

step "init accounts A and B"
amy_a init >>"$LOG_FILE" 2>&1 || { fail_msg "init failed"; exit 1; }
B_INIT=$(amy_b init 2>>"$LOG_FILE") || { fail_msg "init B failed"; exit 1; }
B_HEX=$(printf '%s' "$B_INIT" | jq -r '.hex // empty')
B_NPUB=$(printf '%s' "$B_INIT" | jq -r '.npub // empty')

step "boot embedded relay (amy serve)"
HOME="$STATE_DIR" "$AMY_BIN" --account A --secret-backend plaintext serve --port "$PORT" >"$LOG_DIR/serve.log" 2>&1 &
SERVE_PID=$!
for _ in $(seq 1 30); do grep -q "listening" "$LOG_DIR/serve.log" 2>/dev/null && break; sleep 0.5; done
grep -q "listening" "$LOG_DIR/serve.log" || { fail_msg "relay did not start"; exit 1; }
RELAY="ws://127.0.0.1:$PORT"

# A second relay is the account's outbox (and the only relay in its lists): the group's relay is
# NOT in them, so whatever reaches the outbox left the group.
HOME="$STATE_DIR" "$AMY_BIN" --account A --secret-backend plaintext serve --port "$OUTBOX_PORT" >"$LOG_DIR/serve-outbox.log" 2>&1 &
OUTBOX_PID=$!
for _ in $(seq 1 30); do grep -q "listening" "$LOG_DIR/serve-outbox.log" 2>/dev/null && break; sleep 0.5; done
grep -q "listening" "$LOG_DIR/serve-outbox.log" || { fail_msg "outbox relay did not start"; exit 1; }
OUTBOX="ws://127.0.0.1:$OUTBOX_PORT"

amy_a relay add "$OUTBOX" >>"$LOG_FILE" 2>&1 || { fail_msg "relay add failed"; exit 1; }
amy_b relay add "$OUTBOX" >>"$LOG_FILE" 2>&1 || { fail_msg "relay add (B) failed"; exit 1; }

# 1. create
step "relaygroup create"
CREATE=$(amy_a relaygroup create "$RELAY" --name "Headless Group" --about "hi" --closed 2>>"$LOG_FILE")
printf '%s\n' "$CREATE" >>"$LOG_FILE"
GID=$(printf '%s' "$CREATE" | jq -r '.group_id // empty')
if [[ -n "$GID" && "$(printf '%s' "$CREATE" | jq -r '.published')" == "true" ]]; then
  pass_msg "create → $GID"; record_result create pass
else
  fail_msg "create did not publish"; record_result create fail
fi

# 2. message
step "relaygroup message"
MSG=$(amy_a relaygroup message "$RELAY" "$GID" "gm from the harness" 2>>"$LOG_FILE")
if [[ "$(printf '%s' "$MSG" | jq -r '.published')" == "true" && "$(printf '%s' "$MSG" | jq -r '.kind')" == "9" ]]; then
  pass_msg "message → kind 9 published"; record_result message pass
else
  fail_msg "message did not publish"; record_result message fail
fi

# 3. join (updates kind:10009)
step "relaygroup join"
JOIN=$(amy_a relaygroup join "$RELAY" "$GID" 2>>"$LOG_FILE")
if [[ "$(printf '%s' "$JOIN" | jq -r '.published')" == "true" && "$(printf '%s' "$JOIN" | jq -r '.listed')" == "true" ]]; then
  pass_msg "join → published + listed"; record_result join pass
else
  fail_msg "join did not publish/list"; record_result join fail
fi

# 4. list (reads kind:10009 back, decrypting the private item)
step "relaygroup list"
LIST=$(amy_a relaygroup list 2>>"$LOG_FILE")
if printf '%s' "$LIST" | jq -e --arg g "$GID" '.groups[] | select(.group_id == $g)' >/dev/null 2>&1; then
  pass_msg "list contains the joined group"; record_result list pass
else
  fail_msg "list missing the joined group: $LIST"; record_result list fail
fi

# 5. browse emits well-formed JSON (empty against geode)
step "relaygroup browse"
BROWSE=$(amy_a relaygroup browse "$RELAY" --timeout 3 2>>"$LOG_FILE")
if printf '%s' "$BROWSE" | jq -e '.count != null' >/dev/null 2>&1; then
  pass_msg "browse emitted well-formed JSON"; record_result browse pass
else
  fail_msg "browse JSON malformed: $BROWSE"; record_result browse fail
fi

# 6. a mention carries the p tag
step "mention in a group message"
MENTION=$(amy_a relaygroup message "$RELAY" "$GID" "hi nostr:$B_NPUB from the harness" 2>>"$LOG_FILE")
printf '%s\n' "$MENTION" >>"$LOG_FILE"
MENTION_ID=$(printf '%s' "$MENTION" | jq -r '.event_id // empty')
MENTION_EV=$(fetch_on "$RELAY" 9 "h=$GID" | jq -c --arg i "$MENTION_ID" '.events[] | select(.id == $i)' 2>/dev/null)
printf '%s' "$MENTION_EV" | jq -e --arg p "$B_HEX" 'any(.tags[]; .[0] == "p" and .[1] == $p)' >/dev/null 2>&1
check mention-p $? "the kind 9 names B in a p tag" "kind 9 ${MENTION_ID:-<none>} has no [p, $B_HEX]: $MENTION_EV"

# 7. group content goes only to the group relay, with the group's h
step "group content stays in the group"
MSG_ID=$(printf '%s' "$MSG" | jq -r '.event_id // empty')
in_group_only route-message "$MSG_ID" 9 "the kind 9"

REACT=$(amy_a notes react "$MSG_ID" --content "🚀" --relay "$RELAY" 2>>"$LOG_FILE")
printf '%s\n' "$REACT" >>"$LOG_FILE"
REACT_ID=$(printf '%s' "$REACT" | jq -r '.event_id // empty')
in_group_only route-reaction "$REACT_ID" 7 "the reaction"

REPOST=$(amy_a notes repost "$MSG_ID" --relay "$RELAY" 2>>"$LOG_FILE")
printf '%s\n' "$REPOST" >>"$LOG_FILE"
REPOST_ID=$(printf '%s' "$REPOST" | jq -r '.event_id // empty')
REPOST_KIND=$(printf '%s' "$REPOST" | jq -r '.kind // 16')
in_group_only route-repost "$REPOST_ID" "$REPOST_KIND" "the repost"

for target in "$REACT_ID:reaction" "$REPOST_ID:repost" "$MSG_ID:message"; do
  tid="${target%%:*}"; what="${target#*:}"
  DEL=$(amy_a delete "$tid" --relay "$RELAY" 2>>"$LOG_FILE")
  printf '%s\n' "$DEL" >>"$LOG_FILE"
  DEL_ID=$(printf '%s' "$DEL" | jq -r '.deletions[0].event_id // empty')
  in_group_only "route-delete-$what" "$DEL_ID" 5 "the kind 5 deleting the $what"
done

# 8. kind 10009 keeps the reachable host
step "kind 10009 host"
# The list already names group G2 on a host other devices reach (another device's join, written
# here as a raw list). `.invalid` never resolves, and nothing dials a list entry.
REACHABLE="wss://groups.harness.invalid/"
G2=$(amy_a relaygroup create "$RELAY" --name "Listed Elsewhere" 2>>"$LOG_FILE" | jq -r '.group_id // empty')
G3=$(amy_a relaygroup create "$RELAY" --name "Only Here" 2>>"$LOG_FILE" | jq -r '.group_id // empty')
CUR=$(fetch_on "$OUTBOX" 10009 | jq -c '[.events | max_by(.created_at) | .tags[]? | select(.[0] == "group")]' 2>/dev/null)
# `relaygroup create` listed G2 on loopback; the other device's list names it on $REACHABLE instead.
TAGS=$(jq -cn --argjson cur "${CUR:-[]}" --arg g "$G2" --arg r "$REACHABLE" '[$cur[] | select(.[1] != $g)] + [["group", $g, $r]]')
amy_a event --kind 10009 --tags "$TAGS" --relay "$OUTBOX" >>"$LOG_FILE" 2>&1
sleep 1
amy_a relaygroup join "$RELAY" "$G2" >>"$LOG_FILE" 2>&1
amy_a relaygroup join "$RELAY" "$G3" >>"$LOG_FILE" 2>&1
LIST_EV=$(fetch_on "$OUTBOX" 10009 | jq -c '.events | max_by(.created_at)' 2>/dev/null)
printf '10009: %s\n' "$LIST_EV" >>"$LOG_FILE"
G2_HOSTS=$(printf '%s' "$LIST_EV" | jq -r --arg g "$G2" '[.tags[] | select(.[0] == "group" and .[1] == $g) | .[2]] | unique | join(",")' 2>/dev/null)
G3_HOSTS=$(printf '%s' "$LIST_EV" | jq -r --arg g "$G3" '[.tags[] | select(.[0] == "group" and .[1] == $g) | .[2]] | unique | join(",")' 2>/dev/null)
[[ -n "$G2" && "$G2_HOSTS" == "$REACHABLE" ]]
check list-reachable-host $? "joining G2 through loopback kept $REACHABLE, no 127.0.0.1 entry" "G2 entries name: ${G2_HOSTS:-<none>}"
[[ -n "$G3" && "$G3_HOSTS" == "$RELAY/" || "$G3_HOSTS" == "$RELAY" ]]
check list-local-host-kept $? "G3 (no other host known) stays listed on $RELAY" "G3 entries name: ${G3_HOSTS:-<none>}"

print_summary
# results are "<id>\t<pass|fail|skip>"; any fail row → nonzero exit.
awk -F'\t' '$2=="fail"{f=1} END{exit f}' "$RESULTS_FILE" && exit 0 || exit 1
