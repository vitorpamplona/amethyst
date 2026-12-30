#!/usr/bin/env bash
#
# armada-interop.sh — live Concord interop: amy (quartz + commons, the code the
# Amethyst app runs) against Armada (soapbox.pub's web client), both on one
# loopback geode relay, with fresh keys for every identity on every run.
#
# Armada is driven headlessly by armada-driver.test.tsx: Armada's own React
# hooks and src/concord modules mounted with @testing-library in vitest's jsdom
# environment (how Armada's own hook tests mount them), plus the account-wide
# services its App mounts (WireSync, ControlPlaneSync, CommunityDuties, the
# resume hooks). Only the relay pool, the signed-in user, the app config and
# toasts are seams. Each Armada identity is one driver process answering JSON
# commands on a local port (see armadaCommands.tsx for the command table).
#
# Armada is AGPL-3.0: it is NEVER vendored here. Point ARMADA_DIR at a scratch
# checkout with `npm ci` done; the harness copies the two driver files into
# $ARMADA_DIR/src/__interop__/ (so `@/…` imports resolve) and runs vitest there.
#
# Identities:  X = Armada (owns community A, Roles v2)   Y = Armada
#              P = amy    (owns community B, legacy)    Q, R, S = amy
#              W = Armada (h only)   Z = amy and Armada on one key (h only)
#
# Scenarios (each line in the summary is one pass/fail/gap with evidence):
#   a  Armada creates → Direct Invite + link → amy accepts / joins → same channels+metadata
#   b  messages both ways; edits, reactions and deletes both ways, read through each fold
#   c  amy creates → Direct Invite + link → Armada accepts / joins → messages both ways
#   d  roles: Armada (v2) role+grant read by amy; amy (legacy) role+grant read by Armada;
#      authority exercised across clients
#   e  moderation: kicks and bans from each side, Refounding, removed member cut off
#   f  private channels, pins, disappearing timer, late joiner after a Refounding,
#      recover, dissolve
#   g  channel conversions (CORD-03 §2) in a fresh Armada community: Public → Private,
#      back to Public, and Private again off a root the members hold (Armada v0.69.19)
#   h  inline and thread replies, invite-link revocation, a plain member's kick/hide ignored
#      both ways, amy moderating in Armada's community (kick, hide, pin, unpin) and Armada's
#      owner hide + unreact read by amy, leaving, one account on both clients, a Locked
#      channel, a 45 s disappearing timer and the expiry (fresh Armada community)
#   i  encrypted media both ways (a throwaway Blossom on the loopback net), community, channel
#      and category edits both ways with unknown fields kept, role edits with Tenure and role
#      deletes both ways, wrap-owner scrubs (one key on both clients), Guestbook snapshots on a
#      Refounding both ways, the role-revoke cut and sealed pins/unpins (fresh communities)
#   j  one community on three relays: both clients write every relay, and talk on with one down
#   k  NIP-17 DMs between Armada and amy (not Concord, the same two clients): both ways, Armada's
#      no-inbox note for an amy account without a kind 10050 and its end once that account
#      answers, amy refusing an inboxless account's send before any wrap goes out, and inbox
#      relays (slow-ok-relay.mjs) whose OK comes late: relay4 after Armada's send window and its
#      retry, so the row's inbox-miss notice shows, then clears (Armada 6a62142c, 6eb2cd1d);
#      relay5 inside amy's 15 s wait, so amy's send to an Armada inbox there counts the late OK
#   l  Timeouts and nicknames both ways (CORD-04 §8, §10): a running Timeout silences its target's
#      own nickname and refuses its posts and self-naming, and both come back at expiry with no new
#      event; an early lift; a moderator's nickname; forum titles (CORD-03 §3) both ways and the
#      256-byte limit refusing the send (fresh communities)
#
# Usage:
#   ARMADA_DIR=/path/to/armada cli/tests/concord/armada-interop.sh [--port N] [--keep]
#            [--only a,b,c,g,h,i,j,k,l]
# Env:  NODE_DIR (dir holding node ≥ 22; default: node on PATH, else /opt/node22/bin)
#       ARMADA_EXPECT_VECTORS / ARMADA_VECTOR_COMMIT (set by tools/interop-ci/suites/concord.sh on
#       the pinned channel: fail unless quartz's Armada vectors come from the pinned commit)
#       AMY_BIN (default: cli/build/install/amy/bin/amy)
#       STATE_DIR (default: $TMPDIR/amy-armada-interop, wiped each run)
#
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="${STATE_DIR:-${TMPDIR:-/tmp}/amy-armada-interop}"
LOG_DIR="$STATE_DIR/logs"
LOG_FILE="$LOG_DIR/run.log"
RESULTS_FILE="$STATE_DIR/results"
EVIDENCE_FILE="$STATE_DIR/evidence.tsv"
AMY_BIN="${AMY_BIN:-$REPO_ROOT/cli/build/install/amy/bin/amy}"
RELAY_PORT="${RELAY_PORT:-7781}"
DRIVER_BASE_PORT="${DRIVER_BASE_PORT:-7790}"
KEEP=0
ONLY="a,b,c,d,e,f,g,h,i,j,k,l"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port) RELAY_PORT="$2"; shift ;;
    --keep) KEEP=1 ;;
    --only) ONLY="$2"; shift ;;
    -h|--help) sed -n '3,/^set -uo/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \?//'; exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done
want() { [[ ",$ONLY," == *",$1,"* ]]; }

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR"
: >"$LOG_FILE"; : >"$RESULTS_FILE"; : >"$EVIDENCE_FILE"

# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"

export LC_ALL=C.UTF-8
export NO_PROXY='*' no_proxy='*'

# --- preflight ---------------------------------------------------------------
[[ -n "${ARMADA_DIR:-}" ]] || { fail_msg "set ARMADA_DIR to an Armada checkout (npm ci done)"; exit 2; }
ARMADA_DIR="$(cd -- "$ARMADA_DIR" && pwd)"
[[ -d "$ARMADA_DIR/src/concord" && -d "$ARMADA_DIR/node_modules/vitest" ]] \
  || { fail_msg "$ARMADA_DIR is not an Armada checkout with node_modules (run npm ci there)"; exit 2; }
if [[ -n "${NODE_DIR:-}" ]]; then PATH="$NODE_DIR:$PATH"
elif ! node -e 'process.exit(+process.versions.node.split(".")[0] < 22 ? 1 : 0)' 2>/dev/null; then PATH="/opt/node22/bin:$PATH"; fi
node -e 'process.exit(+process.versions.node.split(".")[0] < 22 ? 1 : 0)' || { fail_msg "need node >= 22 (set NODE_DIR)"; exit 2; }
for t in jq curl; do command -v "$t" >/dev/null || { fail_msg "missing $t"; exit 2; }; done
[[ -x "$AMY_BIN" ]] || { fail_msg "amy not built: ./gradlew :cli:installDist"; exit 2; }

ARMADA_COMMIT="$(git -C "$ARMADA_DIR" rev-parse --short HEAD 2>/dev/null || cat "$ARMADA_DIR/.armada-commit" 2>/dev/null || echo unknown)"
AMY_COMMIT="$(git -C "$REPO_ROOT" rev-parse --short HEAD 2>/dev/null || echo unknown)"

# The relay's address. Direct Invites resolve the recipient's kind 10050 / NIP-65 relays, and
# amy (quartz's RelayUrlNormalizer.isDialableFromOthers + SurgeDns) refuses to dial a relay from
# someone else's list that is a private/loopback/documentation IP or resolves to loopback. So the
# relay listens on a non-loopback address and everyone NAMES it by a dotted hostname that amy's
# JVM resolves through a private hosts file (-Djdk.net.hosts.file; nothing else resolves, so amy
# cannot reach any public relay either). Armada's driver opens every socket at the address.
RELAY_IP="${RELAY_IP:-$(detect_routing_host || echo 127.0.0.2)}"
RELAY_NAME="${RELAY_NAME:-relay.concord-interop.test}"
RELAY_HOST="$RELAY_IP"
RELAY_URL="ws://$RELAY_IP:$RELAY_PORT"
RELAY_SOCKET="$RELAY_URL"
RELAY_DATA="$STATE_DIR/relay"
DRIVER_HOST="$RELAY_IP"
printf '%s %s\n' "$RELAY_IP" "$RELAY_NAME" >"$STATE_DIR/hosts"
AMY_JAVA_OPTS="$(printf '%s' "${JAVA_TOOL_OPTIONS:-}" | sed -E 's/-D(https?|socks)\.(proxyHost|proxyPort|nonProxyHosts)=[^ ]*//g') -Djdk.net.hosts.file=$STATE_DIR/hosts"
# amy's seed set for looking up other people's relay lists: only our relay, never the public defaults.
NAMED_RELAY_URL="ws://$RELAY_NAME:$RELAY_PORT"
export AMY_BOOTSTRAP_RELAYS="$NAMED_RELAY_URL"
[[ "$RELAY_IP" == 127.* ]] && warn "no non-loopback address on this host: amy→Armada Direct Invites cannot be delivered (amy never dials a loopback relay from someone else's list)"

banner "Concord interop: amy $AMY_COMMIT vs Armada $ARMADA_COMMIT on $NAMED_RELAY_URL ($RELAY_IP)"

# tools/interop-ci/suites/concord.sh (pinned): quartz's ConcordAppEventVectorTest golden files
# must come from the same Armada commit this run pins, or the two test different Armadas.
if [[ -n "${ARMADA_EXPECT_VECTORS:-}" ]]; then
  if [[ -n "${ARMADA_VECTOR_COMMIT:-}" && "$ARMADA_EXPECT_VECTORS" == "$ARMADA_VECTOR_COMMIT"* ]]; then
    record_result harness-vectors-at-pin pass "quartz's Armada vectors come from ${ARMADA_VECTOR_COMMIT:0:12}, the pin"
  else
    fail_msg "quartz's ConcordAppEventVectorTest vectors come from Armada '${ARMADA_VECTOR_COMMIT:-unreadable}', not the pin ${ARMADA_EXPECT_VECTORS:0:12}: regenerate them (quartz/tools/concord-vector-gen) or move the pin"
    record_result harness-vectors-at-pin fail "vectors from Armada '${ARMADA_VECTOR_COMMIT:-unreadable}', pin ${ARMADA_EXPECT_VECTORS:0:12}"
  fi
fi

PIDS=()
declare -A DRIVER_PORT
declare -A HEX
cleanup() {
  if [[ "$KEEP" -eq 0 ]]; then
    for who in "${!DRIVER_PORT[@]}"; do arm_raw "$who" quit >/dev/null 2>&1; done
    sleep 1
    for p in "${PIDS[@]}"; do kill "$p" 2>/dev/null; done
    stop_local_relay
    stop_extra_relay 2; stop_extra_relay 3
  else
    info "--keep: relay and drivers left running (state in $STATE_DIR)"
  fi
}
trap cleanup EXIT

start_local_relay
# From here on every party names the relay by its hostname.
RELAY_URL="$NAMED_RELAY_URL"

# i: a throwaway Blossom server (cli/tests/marmot/blossom-server.py) on the relay's address.
BLOSSOM_PORT="${BLOSSOM_PORT:-$((RELAY_PORT + 4))}"
BLOSSOM_URL="http://$RELAY_IP:$BLOSSOM_PORT"
if want i; then
  # amy's AMY_LOCAL_ONLY (lib.sh) passes private and loopback hosts; the relay's address may be a
  # documentation one (192.0.2.x), so it is named.
  export AMY_ALLOW_HOSTS="${AMY_ALLOW_HOSTS:+$AMY_ALLOW_HOSTS,}$RELAY_IP"
  mkdir -p "$STATE_DIR/blobs"
  python3 "$TESTS_DIR/marmot/blossom-server.py" --host "$RELAY_IP" --port "$BLOSSOM_PORT" --dir "$STATE_DIR/blobs" >>"$LOG_DIR/blossom.log" 2>&1 &
  PIDS+=("$!")
  for _ in $(seq 40); do curl -s --noproxy '*' -o /dev/null "$BLOSSOM_URL/" && break; sleep 0.25; done
fi
# j: two more relays, each named by its own hostname on the same address.
RELAY2_PORT=$((RELAY_PORT + 5)); RELAY3_PORT=$((RELAY_PORT + 6))
RELAY2_URL="ws://relay2.concord-interop.test:$RELAY2_PORT"; RELAY3_URL="ws://relay3.concord-interop.test:$RELAY3_PORT"
RELAY_MAP=""
start_extra_relay() { local RELAY_PORT="$2" RELAY_DATA="$STATE_DIR/relay$1"; start_local_relay; }
stop_extra_relay() { local RELAY_DATA="$STATE_DIR/relay$1"; stop_local_relay; }
if want j; then
  printf '%s relay2.concord-interop.test\n%s relay3.concord-interop.test\n' "$RELAY_IP" "$RELAY_IP" >>"$STATE_DIR/hosts"
  # AMY_LOCAL_ONLY passes the bootstrap relay by name; the other two are named here.
  export AMY_ALLOW_HOSTS="${AMY_ALLOW_HOSTS:+$AMY_ALLOW_HOSTS,}relay2.concord-interop.test,relay3.concord-interop.test"
  start_extra_relay 2 "$RELAY2_PORT"
  start_extra_relay 3 "$RELAY3_PORT"
  RELAY_MAP="$RELAY2_URL=ws://$RELAY_IP:$RELAY2_PORT $RELAY3_URL=ws://$RELAY_IP:$RELAY3_PORT"
fi
# k: fronts for the relay that hold their OK to a DM wrap (kind 1059). relay4 answers past all of
# Armada's waiting for a silent inbox (the 8 s send window, then a 60 s retry: useDm17
# WRAP_PUBLISH_MS, AUTH_WAIT_MS), and inside its 120 s late-OK listen (WRAP_LATE_OK_MS); relay5
# answers past Armada's 8 s but inside amy's 15 s (Context.publish).
RELAY4_PORT=$((RELAY_PORT + 7)); RELAY4_URL="ws://relay4.concord-interop.test:$RELAY4_PORT"
RELAY5_PORT=$((RELAY_PORT + 8)); RELAY5_URL="ws://relay5.concord-interop.test:$RELAY5_PORT"
SLOW_OK_MS="${SLOW_OK_MS:-95000}"
AMY_SLOW_OK_MS="${AMY_SLOW_OK_MS:-12000}"
start_slow_front() { # N PORT DELAY_MS
  printf '%s relay%s.concord-interop.test\n' "$RELAY_IP" "$1" >>"$STATE_DIR/hosts"
  export AMY_ALLOW_HOSTS="${AMY_ALLOW_HOSTS:+$AMY_ALLOW_HOSTS,}relay$1.concord-interop.test"
  WS_FROM="$ARMADA_DIR/package.json" node "$SCRIPT_DIR/slow-ok-relay.mjs" --listen "$RELAY_IP:$2" \
    --upstream "$RELAY_SOCKET" --delay-ms "$3" --kinds 1059 >>"$LOG_DIR/slow-ok-relay$1.log" 2>&1 &
  PIDS+=("$!")
  for _ in $(seq 40); do (exec 3<>"/dev/tcp/$RELAY_IP/$2") 2>/dev/null && break; sleep 0.25; done
  RELAY_MAP="${RELAY_MAP:+$RELAY_MAP }ws://relay$1.concord-interop.test:$2=ws://$RELAY_IP:$2"
}
if want k; then
  start_slow_front 4 "$RELAY4_PORT" "$SLOW_OK_MS"
  start_slow_front 5 "$RELAY5_PORT" "$AMY_SLOW_OK_MS"
fi

# --- amy identities ----------------------------------------------------------
AMY_HOME="$STATE_DIR/amy"
mkdir -p "$AMY_HOME"
LAST_ERR="$STATE_DIR/last.err"
# amy_as WHO args… → stdout JSON; stderr kept in $LAST_ERR and the log.
amy_as() {
  local who="$1"; shift
  local rc
  HOME="$AMY_HOME" JAVA_TOOL_OPTIONS="$AMY_JAVA_OPTS" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>"$LAST_ERR"; rc=$?
  { printf '$ amy[%s] %s (rc=%d)\n' "$who" "$*" "$rc"; grep -v '^Picked up' "$LAST_ERR"; } >>"$LOG_FILE"
  return $rc
}
for who in P Q R S; do
  HEX[$who]=$(amy_as "$who" init | jq -r .hex)
  amy_as "$who" relay add "$RELAY_URL" >/dev/null
  amy_as "$who" relay publish-lists >/dev/null
  info "amy $who = ${HEX[$who]}"
done

# --- Armada identities (one driver process each) -----------------------------
INTEROP_DIR="$ARMADA_DIR/src/__interop__"
mkdir -p "$INTEROP_DIR"
cp "$SCRIPT_DIR/armada-driver.test.tsx" "$SCRIPT_DIR/armadaCommands.tsx" "$INTEROP_DIR/"
start_armada() {
  local who="$1" port="$2" sk="${3:-}"
  [[ -n "$sk" ]] || sk=$(node -e 'console.log(require("crypto").randomBytes(32).toString("hex"))')
  DRIVER_PORT[$who]="$port"
  ( cd "$ARMADA_DIR" && ARMADA_SK="$sk" RELAY="$RELAY_URL" RELAY_SOCKET="$RELAY_SOCKET" RELAY_MAP="$RELAY_MAP" DRIVER_HOST="$DRIVER_HOST" DRIVER_PORT="$port" \
      DRIVER_LOG="$LOG_DIR/armada-$who.log" DRIVER_READY="$STATE_DIR/armada-$who.ready" \
      ARMADA_TEST_WORKERS=1 VITE_CONFIG_NATIVE_IGNORE_WARNING=true \
      exec npx vitest run src/__interop__/armada-driver.test.tsx --reporter=dot ) \
      >"$LOG_DIR/armada-$who.vitest.log" 2>&1 &
  PIDS+=("$!")
}
start_armada X "$DRIVER_BASE_PORT"
start_armada Y "$((DRIVER_BASE_PORT + 1))"
ARMADAS="X Y"
if want h; then
  # W: a third Armada member. Z: Armada signed in with amy Z's own key (one account, two clients).
  start_armada W "$((DRIVER_BASE_PORT + 2))"
  ZKEY=$(amy_as Z key generate)
  amy_as Z init --nsec "$(printf '%s' "$ZKEY" | jq -r .nsec)" >/dev/null
  amy_as Z relay add "$RELAY_URL" >/dev/null
  amy_as Z relay publish-lists >/dev/null
  HEX[Z]=$(printf '%s' "$ZKEY" | jq -r .pubkey)
  start_armada Z "$((DRIVER_BASE_PORT + 3))" "$(printf '%s' "$ZKEY" | jq -r .private_key)"
  ARMADAS="X Y W Z"
fi
for who in $ARMADAS; do
  for _ in $(seq 120); do [[ -s "$STATE_DIR/armada-$who.ready" ]] && break; sleep 1; done
  [[ -s "$STATE_DIR/armada-$who.ready" ]] || { fail_msg "Armada driver $who never came up (see $LOG_DIR/armada-$who.vitest.log)"; tail -30 "$LOG_DIR/armada-$who.vitest.log" >&2; exit 1; }
  HEX[$who]=$(head -1 "$STATE_DIR/armada-$who.ready")
  info "Armada $who = ${HEX[$who]}"
done

# arm WHO CMD [JSON] → the command's JSON; rc 1 when it answered ok:false.
arm_raw() { curl -s --noproxy '*' --max-time 240 -H 'content-type: application/json' --data-binary "${3:-{\}}" "http://$DRIVER_HOST:${DRIVER_PORT[$1]}/$2"; }
arm() {
  local out; out=$(arm_raw "$@")
  printf '$ armada[%s] %s %s\n  -> %s\n' "$1" "$2" "${3:-}" "$(printf '%s' "$out" | head -c 2000)" >>"$LOG_FILE"
  printf '%s' "$out"
  # An Armada read that showed the messages only after reopening the channel (armadaCommands.tsx
  # `read`): an Armada-side stall worth seeing, not a failure.
  [[ "$(printf '%s' "$out" | jq -r '.reopened // false' 2>/dev/null)" == "true" ]] && warn "Armada $1 showed ${3:0:80} only after reopening the channel" >&2
  [[ "$(printf '%s' "$out" | jq -r '.ok // false' 2>/dev/null)" == "true" ]]
}
for who in $ARMADAS; do [[ "$who" == Z ]] || arm "$who" publish-relay-lists >/dev/null; done
if want h && [[ "${HEX[Z]}" != "$(printf '%s' "$ZKEY" | jq -r .pubkey)" ]]; then fail_msg "Armada Z signed in as ${HEX[Z]}, not amy Z's key"; exit 1; fi

# --- results -----------------------------------------------------------------
# result ID pass|fail|gap "evidence"
result() {
  local id="$1" st="$2" ev="$3"
  case "$st" in
    pass) pass_msg "$id — $ev" ;;
    fail) fail_msg "$id — $ev" ;;
    gap)  skip_msg "$id — GAP: $ev" ;;
  esac
  record_result "$id" "$st" "$ev"
  printf '%s\t%s\t%s\n' "$id" "$st" "$ev" >>"$EVIDENCE_FILE"
}
# check ID "evidence on pass" "evidence on fail" — reads the test's exit status.
check() { if [[ $1 -eq 0 ]]; then result "$2" pass "$3"; else result "$2" fail "$4"; fi; }
# amy's error: its last JSON line, since a notice (AMY_LOCAL_ONLY: refusing …) may land after it.
err_of() { { grep '^{' "$LAST_ERR" || grep -v '^Picked up' "$LAST_ERR"; } | tail -1 | head -c 300; }
# Poll an amy read until a jq predicate holds (amy reads are one-shot).
amy_until() {
  local who="$1" pred="$2" tries="$3"; shift 3
  local out
  for _ in $(seq "$tries"); do
    out=$(amy_as "$who" "$@") && printf '%s' "$out" | jq -e "$pred" >/dev/null 2>&1 && { printf '%s' "$out"; return 0; }
    sleep 2
  done
  printf '%s' "$out"; return 1
}
general_of() { printf '%s' "$1" | jq -r '.channels[] | select(.name=="general") | .id'; }
msg_id() { printf '%s' "$1" | jq -r --arg t "$2" '[.messages[] | select(.content==$t) | .id // .event_id][0] // empty'; }

A="" B="" H="" BCH=general

# =============================================================================
# a. Armada creates → invites amy → amy accepts → same channels + metadata
# =============================================================================
scenario_a() {
  banner "a. Armada creates, amy joins"
  local out rc
  out=$(arm X create '{"name":"Armada Harbor"}'); rc=$?
  A=$(printf '%s' "$out" | jq -r '.communityId // empty')
  check $rc a1-armada-create "community ${A:0:12}" "create failed: $out"
  [[ -n "$A" ]] || return
  local aview; aview=$(arm X channels "{\"cid\":\"$A\",\"wait\":[\"general\"]}")
  info "Armada view: $(printf '%s' "$aview" | jq -c '{ranked, channels: [.channels[]|{name,private}]}')"

  arm X dm-invite "{\"cid\":\"$A\",\"to\":\"${HEX[P]}\"}" >/dev/null
  out=$(amy_until P ".invites[]? | select(.community_id==\"$A\")" 10 concord invites); rc=$?
  local wrap; wrap=$(printf '%s' "$out" | jq -r ".invites[] | select(.community_id==\"$A\") | .wrap_id" 2>/dev/null | head -1)
  check $rc a2-amy-sees-direct-invite "wrap ${wrap:0:12} from Armada, name $(printf '%s' "$out" | jq -c ".invites[]|select(.community_id==\"$A\")|.name" 2>/dev/null)" "no invite in amy inbox: $(printf '%s' "$out" | head -c 300)"
  out=$(amy_as P concord accept "$wrap"); rc=$?
  check $rc a3-amy-accepts-direct-invite "$(printf '%s' "$out" | jq -c '{name,guestbook_join}' 2>/dev/null)" "accept failed: $(err_of)"

  local pview; pview=$(amy_as P concord channels "$A")
  local an pn ag pg
  an=$(printf '%s' "$aview" | jq -r .metadata.name); pn=$(printf '%s' "$pview" | jq -r .name)
  ag=$(general_of "$aview"); pg=$(general_of "$pview")
  [[ -n "$ag" && "$an" == "$pn" && "$ag" == "$pg" ]]
  check $? a4-same-metadata-and-general "name '$pn', #general ${pg:0:12} on both" "Armada name='$an' general=$ag; amy name='$pn' general=$pg"
  # The channels a keyless member can read are the same set on both sides.
  local apub ppub
  apub=$(printf '%s' "$aview" | jq -c '[.channels[]|select(.private==false)|.id]|sort')
  ppub=$(printf '%s' "$pview" | jq -c '[.channels[]|select(.readable==true)|.id]|sort')
  # Non-empty: two failed views would both read as "" and compare equal.
  [[ -n "$apub" && "$apub" == "$ppub" ]]
  check $? a5-same-readable-channels "public channels $apub" "Armada public=$apub, amy readable=$ppub"
  local apriv ppriv
  apriv=$(printf '%s' "$aview" | jq -c '[.channels[]|select(.private)|.id]|sort')
  ppriv=$(printf '%s' "$pview" | jq -c '[.channels[]|select(.private)|.id]|sort')
  [[ -n "$apriv" && "$apriv" == "$ppriv" ]]
  check $? a6-same-private-channel-ids "private (sealed to amy) $ppriv" "Armada private=$apriv, amy private=$ppriv"

  # Link path: Armada's link, amy Q joins it.
  out=$(arm X link "{\"cid\":\"$A\"}"); rc=$?
  local url; url=$(printf '%s' "$out" | jq -r '.url // empty')
  check $rc a7-armada-mints-link "${url:0:60}…" "createLink failed: $out"
  out=$(amy_as Q concord join "$url"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r .community_id)" == "$A" ]]
  check $? a8-amy-joins-armada-link "$(printf '%s' "$out" | jq -c '{community_id: .community_id[0:12], name}' 2>/dev/null)" "join failed: $(err_of) $out"
  LINK_A="$url"
  # Y (Armada) joins by link too, as an Armada observer that isn't the owner.
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join A by link"
  # Both amy members show up in the owner's member list (Guestbook Joins).
  out=$(arm X members "{\"cid\":\"$A\",\"wait\":\"${HEX[Q]}\"}" && arm X members "{\"cid\":\"$A\",\"wait\":\"${HEX[P]}\"}"); rc=$?
  check $rc a9-armada-sees-amy-joins "P and Q in Armada's member list" "missing: $(printf '%s' "$out" | tail -c 300)"
}

# =============================================================================
# b. messages both ways; edits / reactions
# =============================================================================
scenario_b() {
  banner "b. messages both ways (community A)"
  [[ -n "$A" ]] || { result b0 fail "no community A"; return; }
  local out rc
  arm X send "{\"cid\":\"$A\",\"ch\":\"general\",\"text\":\"b1 hello from armada\"}" >/dev/null
  out=$(amy_until P '.messages | map(.content) | index("b1 hello from armada")' 10 concord read "$A" general); rc=$?
  check $rc b1-armada-to-amy "amy P reads 'b1 hello from armada' (author ${HEX[X]:0:8})" "amy read: $(printf '%s' "$out" | jq -c '[.messages[].content]' 2>/dev/null)"
  amy_as P concord send "$A" general "b2 hello from amy" >/dev/null
  out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"b2 hello from amy\"]}"); rc=$?
  local au; au=$(printf '%s' "$out" | jq -r '.messages[]? | select(.content=="b2 hello from amy") | .author' | head -1)
  [[ $rc -eq 0 && "$au" == "${HEX[P]}" ]]
  check $? b2-amy-to-armada "Armada X reads 'b2 hello from amy' by ${au:0:8}" "Armada read: $(printf '%s' "$out" | head -c 300)"
  amy_as Q concord send "$A" general "b3 link joiner speaks" >/dev/null
  out=$(arm Y read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"b3 link joiner speaks\",\"b1 hello from armada\"]}"); rc=$?
  check $rc b3-link-joiner-to-armada-member "Armada Y (non-owner) reads amy Q and Armada X" "Armada Y read: $(printf '%s' "$out" | head -c 300)"

  # Edits / reactions / deletes, both ways: each client's verbs, read through the other's fold.
  out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"b2 hello from amy\"]}")
  local target; target=$(msg_id "$out" "b2 hello from amy")
  local own; own=$(msg_id "$out" "b1 hello from armada")
  arm X react "{\"cid\":\"$A\",\"ch\":\"general\",\"target\":\"$target\",\"emoji\":\"+\"}" >/dev/null
  arm X edit "{\"cid\":\"$A\",\"ch\":\"general\",\"target\":\"$own\",\"text\":\"b1 hello from armada (edited)\"}" >/dev/null
  out=$(arm Y read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"(edited)\"]}"); rc=$?
  check $rc b4-armada-edit-armada-reader "Armada Y sees the edit (control: Armada↔Armada)" "$(printf '%s' "$out" | head -c 300)"
  out=$(amy_until P "[.messages[] | select(.event_id == \"$own\")][0] | .content == \"b1 hello from armada (edited)\" and .edited" 10 concord read "$A" general); rc=$?
  check $rc b5-armada-edit-to-amy "amy P reads $(printf '%s' "$out" | jq -c --arg own "$own" '[.messages[] | select(.event_id == $own) | {content, edited}][0]' 2>/dev/null)" "amy read: $(printf '%s' "$out" | jq -c '[.messages[] | {content, edited}]' 2>/dev/null)"
  local tally; tally=$(printf '%s' "$out" | jq -c --arg t "$target" '[.messages[] | select(.event_id == $t) | .reactions][0]' 2>/dev/null)
  [[ "$(printf '%s' "$tally" | jq -r '.["👍"] // 0')" == "1" ]]
  check $? b6-armada-reaction-to-amy "amy P tallies $tally on its own message" "amy tallies '$tally'"

  amy_as P concord edit "$A" general "$target" "b2 hello from amy (edited)" >/dev/null
  out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"b2 hello from amy (edited)\"]}"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r --arg t "$target" '[.messages[] | select(.id == $t) | .edited][0]')" == "true" ]]
  check $? b7-amy-edit-to-armada "Armada X reads amy's edit, marked edited" "$(printf '%s' "$out" | jq -c '[.messages[] | {content, edited}]' 2>/dev/null)"
  local react; react=$(amy_as P concord react "$A" general "$own" "🤙" | jq -r '.rumor_id // empty')
  out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"settleMs\":6000}")
  tally=$(printf '%s' "$out" | jq -c --arg o "$own" '[.messages[] | select(.id == $o) | .reactions][0]' 2>/dev/null)
  [[ -n "$react" && "$(printf '%s' "$tally" | jq -r '.["🤙"] // 0')" == "1" ]]
  check $? b8-amy-reaction-to-armada "Armada X tallies $tally on its message" "react ${react:-failed}: Armada tallies '$tally'"
  [[ -n "$react" && "$(printf '%s' "$tally" | jq -r '.["🤙"] // 0')" == "1" ]]
  local b8=$?
  amy_as P concord delete "$A" general "$react" >/dev/null
  out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"settleMs\":6000}"); rc=$?
  tally=$(printf '%s' "$out" | jq -c --arg o "$own" '[.messages[] | select(.id == $o) | .reactions][0] // empty' 2>/dev/null)
  # Seen first (b8 tallied it), read whole (the message is there), and only then absent.
  [[ $b8 -eq 0 && $rc -eq 0 && -n "$tally" && "$(printf '%s' "$tally" | jq -r '.["🤙"] // 0')" == "0" ]]
  check $? b9-amy-unreact-to-armada "Armada X drops the withdrawn 🤙: $tally" "b8=$b8 read rc=$rc: Armada tallies '$tally' $(printf '%s' "$out" | jq -r '.error // empty' 2>/dev/null)"
  local doomed; doomed=$(amy_as P concord send "$A" general "b10 about to delete" | jq -r '.rumor_id // empty')
  arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"b10 about to delete\"]}" >/dev/null; local seen=$?
  amy_as P concord delete "$A" general "$doomed" >/dev/null
  out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"absent\":[\"b10 about to delete\"],\"wait\":[\"b1 hello from armada\"]}"); rc=$?
  # Seen first, then a whole read (its neighbour still there) without it.
  [[ -n "$doomed" && $seen -eq 0 && $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.leaked | length')" == "0" ]]
  check $? b10-amy-delete-to-armada "Armada X saw it, then no longer shows amy's deleted message" "seen=$seen read rc=$rc: $(printf '%s' "$out" | jq -c '.leaked // .error' 2>/dev/null)"
  arm Y send "{\"cid\":\"$A\",\"ch\":\"general\",\"text\":\"b11 armada deletes this\"}" >/dev/null
  out=$(amy_until P '.messages | map(.content) | index("b11 armada deletes this")' 10 concord read "$A" general); local seen=$?
  local gone; gone=$(arm Y read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"b11 armada deletes this\"]}" | jq -r '[.messages[] | select(.content == "b11 armada deletes this") | .id][0] // empty')
  arm Y delete "{\"cid\":\"$A\",\"ch\":\"general\",\"target\":\"$gone\"}" >/dev/null
  out=$(amy_until P '(.messages | map(.content)) as $m | ($m | index("b11 armada deletes this") | not) and ($m | index("b10 about to delete") | not) and ($m | length > 0)' 10 concord read "$A" general); rc=$?
  [[ $seen -eq 0 && $rc -eq 0 ]]
  check $? b11-armada-delete-to-amy "amy P read it, then drops Armada Y's deleted message" "seen=$seen: amy reads $(printf '%s' "$out" | jq -c '[.messages[].content]' 2>/dev/null) $(err_of | head -c 100)"
}

# =============================================================================
# c. amy creates → invites Armada → Armada joins → messages both ways
# =============================================================================
scenario_c() {
  banner "c. amy creates, Armada joins"
  local out rc
  out=$(amy_as P concord create --name "Amy Hall" --about "made by amy" --relay "$RELAY_URL"); rc=$?
  B=$(printf '%s' "$out" | jq -r '.community_id // empty')
  check $rc c1-amy-create "community ${B:0:12}" "create failed: $(err_of)"
  [[ -n "$B" ]] || return
  out=$(amy_as P concord invite "$B" --to "${HEX[Y]}"); rc=$?
  local relays; relays=$(printf '%s' "$out" | jq -c '.published_to' 2>/dev/null)
  [[ $rc -eq 0 && "$relays" == *"$RELAY_NAME"* ]]
  check $? c2-amy-direct-invite-to-armada "sent to $relays (Y's 10050)" "invite: $(err_of) $out"
  out=$(arm Y invites "{\"wait\":\"$B\"}"); rc=$?
  check $rc c3-armada-sees-direct-invite "$(printf '%s' "$out" | jq -c ".invites[]|select(.community_id==\"$B\")|{name,sender:.sender[0:8]}" 2>/dev/null)" "Armada inbox: $(printf '%s' "$out" | head -c 300)"
  out=$(arm Y accept "{\"cid\":\"$B\"}"); rc=$?
  check $rc c4-armada-accepts "$(printf '%s' "$out" | jq -c '{name}' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
  local yview pview
  yview=$(arm Y channels "{\"cid\":\"$B\",\"wait\":[\"general\"]}"); rc=$?
  pview=$(amy_as P concord channels "$B")
  [[ $rc -eq 0 && "$(general_of "$yview")" == "$(general_of "$pview")" && "$(printf '%s' "$yview" | jq -r .metadata.name)" == "Amy Hall" ]]
  local c5=$?
  [[ $c5 -ne 0 ]] && info "Armada Y opens B's channel editions as: $(arm Y editions "{\"cid\":\"$B\",\"vsk\":\"2\"}" | jq -c '[.editions[]?|{vsk,content}]')"
  check $c5 c5-same-metadata-and-general "Armada Y: $(printf '%s' "$yview" | jq -c '{name: .metadata.name, description: .metadata.description, ranked, channels: [.channels[].name]}' 2>/dev/null)" "Armada: $(printf '%s' "$yview" | head -c 300) / amy: $(printf '%s' "$pview" | head -c 200)"
  # Metadata alone, without waiting on #general (c5 covers that).
  yview=$(arm Y channels "{\"cid\":\"$B\"}")
  info "Armada Y view of B: $(printf '%s' "$yview" | jq -c '{metadata, ranked, channels}' 2>/dev/null)"
  [[ "$(printf '%s' "$yview" | jq -r .metadata.description)" == "made by amy" ]]
  check $? c6-description "description 'made by amy' on Armada" "Armada description: $(printf '%s' "$yview" | jq -c .metadata.description)"

  out=$(amy_as P concord invite "$B" --base "https://armada.example/"); rc=$?
  local url; url=$(printf '%s' "$out" | jq -r '.url // .link // empty')
  check $rc c7-amy-mints-link "${url:0:60}…" "invite link: $(err_of) $out"
  LINK_B="$url"
  out=$(arm X join "{\"url\":\"$url\"}"); rc=$?
  check $rc c8-armada-joins-amy-link "$(printf '%s' "$out" | jq -c '{name, preview_name}' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
  amy_as Q concord join "$url" >/dev/null || warn "amy Q could not join B by link: $(err_of)"

  amy_as P concord send "$B" general "c9 hello from amy owner" >/dev/null
  out=$(arm Y read "{\"cid\":\"$B\",\"ch\":\"general\",\"wait\":[\"c9 hello from amy owner\"]}"); rc=$?
  check $rc c9-amy-to-armada "Armada Y reads the amy owner's message" "$(printf '%s' "$out" | head -c 300)"
  arm Y send "{\"cid\":\"$B\",\"ch\":\"general\",\"text\":\"c10 hello from armada guest\"}" >/dev/null
  arm X send "{\"cid\":\"$B\",\"ch\":\"general\",\"text\":\"c10 hello from armada link joiner\"}" >/dev/null
  out=$(amy_until P '(.messages|map(.content)) as $m | ($m|index("c10 hello from armada guest")) and ($m|index("c10 hello from armada link joiner"))' 10 concord read "$B" general); rc=$?
  check $rc c10-armada-to-amy "amy P reads both Armada members" "amy read: $(printf '%s' "$out" | jq -c '[.messages[].content]' 2>/dev/null)"
  # A moderator hide (CORD-03 §3) from amy, the owner: every reader drops the Armada member's message.
  local guest; guest=$(printf '%s' "$out" | jq -r '[.messages[] | select(.content == "c10 hello from armada guest") | .event_id][0] // empty')
  amy_as P concord hide "$B" general "$guest" >/dev/null; rc=$?
  local hrc=$rc
  out=$(arm X read "{\"cid\":\"$B\",\"ch\":\"general\",\"absent\":[\"c10 hello from armada guest\"],\"wait\":[\"c10 hello from armada link joiner\"],\"settleMs\":6000}"); rc=$?
  # amy P saw it (c10), and Armada X's read is whole (the other message is there) without it.
  [[ $hrc -eq 0 && $rc -eq 0 && -n "$guest" && "$(printf '%s' "$out" | jq -r '.leaked | length')" == "0" ]]
  check $? c10b-amy-owner-hide-to-armada "Armada X drops the hidden message, keeps the other" "hide rc=$rc ($(err_of)); Armada X still shows: $(printf '%s' "$out" | jq -c '.leaked' 2>/dev/null)"
  out=$(amy_as P concord roles "$B")
  info "amy B roster: $(printf '%s' "$out" | jq -c . | head -c 400)"

  # A Private Channel amy opens to both Armada members: its key travels by Direct Invite
  # (a catch-up bundle, CORD-05 §6), and its edition carries "private": true. Later B checks
  # run here as well as in #general.
  out=$(amy_as P concord channel create "$B" ops --private --role Ops); rc=$?
  local opsrole; opsrole=$(printf '%s' "$out" | jq -r '.access_role_id // .role_id // empty')
  check $rc c11-amy-private-channel-ops "ops ${opsrole:+role ${opsrole:0:12}}" "$(err_of)"
  amy_as P concord grant "$B" "${HEX[Y]}" "$opsrole" >/dev/null || warn "grant Ops → Y: $(err_of)"
  amy_as P concord grant "$B" "${HEX[X]}" "$opsrole" >/dev/null || warn "grant Ops → X: $(err_of)"
  local who
  for who in X Y; do
    out=$(arm "$who" invites "{\"wait\":\"$B\"}")
    info "Armada $who inbox: $(printf '%s' "$out" | jq -c '.invites' 2>/dev/null)"
    arm "$who" accept "{\"cid\":\"$B\"}" >/dev/null
  done
  out=$(arm Y channels "{\"cid\":\"$B\",\"wait\":[\"ops\"]}"); rc=$?
  check $rc c12-armada-gets-ops-key "Armada Y folds $(printf '%s' "$out" | jq -c '[.channels[]|{name,private}]' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
  amy_as P concord send "$B" ops "c13 ops from amy" >/dev/null
  out=$(arm X read "{\"cid\":\"$B\",\"ch\":\"ops\",\"wait\":[\"c13 ops from amy\"]}"); rc=$?
  check $rc c13-amy-to-armada-private "Armada X reads amy in ops" "$(printf '%s' "$out" | head -c 300)"
  arm Y send "{\"cid\":\"$B\",\"ch\":\"ops\",\"text\":\"c14 ops from armada\"}" >/dev/null
  out=$(amy_until P '.messages|map(.content)|index("c14 ops from armada")' 10 concord read "$B" ops); rc=$?
  check $rc c14-armada-to-amy-private "amy P reads Armada Y in ops" "$(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null) $(err_of)"
}

# =============================================================================
# d. roles
# =============================================================================
ROLE_MODS="" ROLE_HELP=""
scenario_d() {
  banner "d. roles (Roles v2 on A, legacy on B)"
  local out rc
  if [[ -n "$A" ]]; then
    # Armada (v2): a ranked Role with KICK+BAN+PIN (+ MANAGE_ROLES, so amy can place one under it), granted to amy P.
    out=$(arm X create-role "{\"cid\":\"$A\",\"name\":\"Mods\",\"perms\":[\"KICK\",\"BAN\",\"PIN_MESSAGES\",\"MANAGE_MESSAGES\",\"MANAGE_ROLES\"],\"grant\":\"${HEX[P]}\"}"); rc=$?
    ROLE_MODS=$(printf '%s' "$out" | jq -r '.role_id // empty')
    check $rc d1-armada-v2-role-and-grant "role Mods ${ROLE_MODS:0:12} granted to amy P" "$(printf '%s' "$out" | head -c 300)"
    local av pv
    av=$(arm X roles "{\"cid\":\"$A\",\"waitGrant\":\"${HEX[P]}\"}")
    pv=$(amy_until P ".grants[]? | select(.member==\"${HEX[P]}\")" 10 concord roles "$A"); rc=$?
    info "Armada: $(printf '%s' "$av" | jq -c '{ranked, roles, grants}' | head -c 600)"
    info "amy:    $(printf '%s' "$pv" | jq -c '{roles, grants}' | head -c 600)"
    local ap pp
    ap=$(printf '%s' "$av" | jq -r '.roles[]|select(.name=="Mods")|.bits')
    pp=$(printf '%s' "$pv" | jq -r '.roles[]|select(.name=="Mods")|.permissions|tostring')
    [[ $rc -eq 0 && -n "$ap" && "$ap" == "$pp" ]]
    check $? d2-amy-reads-v2-role "Mods permissions $pp on both" "Armada bits=$ap amy permissions=$pp"
    local pr; pr=$(printf '%s' "$pv" | jq -c "[.grants[]|select(.member==\"${HEX[P]}\")|.roles[]]")
    [[ "$pr" == '["Mods"]' ]]
    check $? d3-amy-reads-v2-grant "amy folds P holding $pr" "amy grants for P: $pr"
    # Rank order agrees: Mods is the only Role, P ranks above roleless Q on both.
    local arank prank
    arank=$(printf '%s' "$av" | jq -r "[.grants[]|select(.member==\"${HEX[P]}\")|.position][0]")
    prank=$(printf '%s' "$pv" | jq -r "[.grants[]|select(.member==\"${HEX[P]}\")|.rank][0]")
    info "P's rank: Armada position=$arank, amy rank=$prank"
    # amy defines a Roles v2 Role (vsk 13, keyed by rank under P's own Mods): Armada folds it.
    out=$(amy_as P concord role "$A" Probe 2 KICK); rc=$?
    local seen=""
    if [[ $rc -eq 0 ]]; then
      for _ in $(seq 10); do
        seen=$(arm X roles "{\"cid\":\"$A\"}" | jq -c '[.roles[] | select(.name == "Probe") | {permissions, rank}][0] // empty')
        [[ -n "$seen" ]] && break
        sleep 2
      done
    fi
    [[ $rc -eq 0 && -n "$seen" ]]
    check $? d4-amy-defines-v2-role "Armada folds amy's Probe role $seen" "amy role rc=$rc ($(err_of)); Armada roles: $(arm X roles "{\"cid\":\"$A\"}" | jq -c '[.roles[].name]' 2>/dev/null)"
    # Armada judges amy P's authority the way amy does.
    out=$(arm X authorized "{\"cid\":\"$A\",\"who\":\"${HEX[P]}\",\"perm\":\"BAN\"}")
    [[ "$(printf '%s' "$out" | jq -r .authorized)" == "true" ]]
    check $? d5-armada-judges-amy-ban-authority "Armada: P holds BAN" "$(printf '%s' "$out")"
  fi
  if [[ -n "$B" ]]; then
    # amy (legacy vsk 1): a positioned Role with KICK+PIN, granted to Armada X.
    # (amy concord grant takes one ROLE-ID and REPLACES the member's Grant, so this also
    # takes Ops from X: amy rotates ops to Y alone, which Armada Y must follow.)
    out=$(amy_as P concord role "$B" Helpers 1 KICK PIN_MESSAGES MANAGE_MESSAGES); rc=$?
    ROLE_HELP=$(printf '%s' "$out" | jq -r '.role_id // empty')
    check $rc d6-amy-legacy-role "role Helpers ${ROLE_HELP:0:12} at position 1" "$(err_of)"
    out=$(amy_as P concord grant "$B" "${HEX[X]}" "$ROLE_HELP"); rc=$?
    check $rc d7-amy-grant-to-armada "granted Helpers to Armada X" "$(err_of)"
    local yv pv
    yv=$(arm Y roles "{\"cid\":\"$B\",\"waitGrant\":\"${HEX[X]}\"}"); rc=$?
    pv=$(amy_as P concord roles "$B")
    info "Armada Y: $(printf '%s' "$yv" | jq -c '{ranked, roles, grants}' | head -c 600)"
    info "amy P:    $(printf '%s' "$pv" | jq -c '{roles, grants}' | head -c 600)"
    local yb pb
    yb=$(printf '%s' "$yv" | jq -r '.roles[]|select(.name=="Helpers")|.bits')
    pb=$(printf '%s' "$pv" | jq -r '.roles[]|select(.name=="Helpers")|.permissions|tostring')
    [[ $rc -eq 0 && -n "$yb" && "$yb" == "$pb" ]]
    local d8=$?
    [[ $d8 -ne 0 ]] && info "Armada Y opens B's Role editions as: $(arm Y editions "{\"cid\":\"$B\",\"vsk\":\"1\"}" | jq -c '[.editions[]?|{vsk,content}]')"
    check $d8 d8-armada-reads-legacy-role "Helpers permissions $pb on both" "Armada bits=$yb amy=$pb"
    local yr; yr=$(printf '%s' "$yv" | jq -c "[.grants[]|select(.member==\"${HEX[X]}\")|.roles[]]")
    [[ "$yr" == '["Helpers"]' ]]
    check $? d9-armada-reads-legacy-grant "Armada folds X holding $yr (position $(printf '%s' "$yv" | jq -r "[.grants[]|select(.member==\"${HEX[X]}\")|.position][0]"))" "Armada grants for X: $yr"
    out=$(arm Y authorized "{\"cid\":\"$B\",\"who\":\"${HEX[X]}\",\"perm\":\"KICK\"}")
    local yk; yk=$(printf '%s' "$out" | jq -r .authorized)
    out=$(arm Y authorized "{\"cid\":\"$B\",\"who\":\"${HEX[X]}\",\"perm\":\"BAN\"}")
    local yban; yban=$(printf '%s' "$out" | jq -r .authorized)
    [[ "$yk" == true && "$yban" == false ]]
    check $? d10-armada-legacy-permissions "Armada: X may KICK, may not BAN" "KICK=$yk BAN=$yban"
    # The Grant above took Ops from X, so amy rotated ops to Y alone (CORD-03/06).
    amy_as P concord send "$B" ops "d11 ops after the rotation" >/dev/null
    out=$(arm Y read "{\"cid\":\"$B\",\"ch\":\"ops\",\"wait\":[\"d11 ops after the rotation\"]}"); rc=$?
    check $rc d11-armada-follows-amy-channel-rotation "Armada Y reads ops at channel epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
    out=$(arm X read "{\"cid\":\"$B\",\"ch\":\"ops\",\"absent\":[\"d11 ops after the rotation\"],\"settleMs\":8000}"); rc=$?
    # The cut is proven one of two ways, never by a bare failure (a dead driver, a timeout
    # elsewhere): a whole read of ops without the post-rotation message, or Armada X's channel
    # list, read fine, no longer holding ops at all (it lost VIEW_CHANNEL with the Grant).
    local d12ev
    if [[ $rc -eq 0 ]]; then
      [[ "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 && "$(printf '%s' "$out" | jq -r '.messages|length')" -gt 0 ]]
      d12ev="read ops at channel epoch $(printf '%s' "$out" | jq -r .epoch): $(printf '%s' "$out" | jq -r '.messages|length') older messages, not the new one"
    else
      local xch; xch=$(arm X channels "{\"cid\":\"$B\"}")
      [[ $? -eq 0 ]] && printf '%s' "$xch" | jq -e '(.channels|length > 0) and (.channels|map(.name)|index("ops")|not)' >/dev/null
      d12ev="ops is gone from Armada X's channel list $(printf '%s' "$xch" | jq -c '[.channels[]?.name]' 2>/dev/null)"
    fi
    check $? d12-armada-cut-by-amy-channel-rotation "Armada X cut: $d12ev" "Armada X: $(printf '%s' "$out" | head -c 300) ${xch:-}"
    # A Grant of several Roles at once (CORD-04 §3 `roles` is a list): Armada folds both.
    local greet; greet=$(amy_as P concord role "$B" Greeters 2 | jq -r '.role_id // empty')
    out=$(amy_as P concord grant "$B" "${HEX[X]}" "$ROLE_HELP,$greet"); rc=$?
    local both=""
    for _ in $(seq 12); do
      both=$(arm Y roles "{\"cid\":\"$B\"}" | jq -c "[.grants[]|select(.member==\"${HEX[X]}\")|.roles[]]|sort")
      [[ "$both" == '["Greeters","Helpers"]' ]] && break
      sleep 2
    done
    [[ $rc -eq 0 && "$both" == '["Greeters","Helpers"]' ]]
    check $? d7b-amy-multi-role-grant "amy granted X Helpers+Greeters in one Grant; Armada Y folds $both" "grant rc=$rc ($(err_of)); Armada Y folds X holding $both"
  fi
}

# =============================================================================
# e. moderation
# =============================================================================
scenario_e() {
  banner "e. moderation"
  local out rc
  # B's working channel: #general when Armada folds it, else amy's private "ops" (see c5).
  BCH=general
  if [[ -n "$B" ]] && ! arm Y channels "{\"cid\":\"$B\"}" | jq -e '.channels[]?|select(.name=="general")' >/dev/null; then
    BCH=ops; warn "Armada folds no #general in amy's community (c5); B checks below run in the private channel ops"
  fi
  if [[ -n "$B" ]]; then
    # e1: Armada X (Helpers, KICK, granted by amy) kicks amy Q from amy's community.
    out=$(arm X kick "{\"cid\":\"$B\",\"target\":\"${HEX[Q]}\"}"); rc=$?
    check $rc e1-armada-kicks-in-amy-community "Armada X published the Kick" "$(printf '%s' "$out" | head -c 300)"
    if [[ $rc -eq 0 ]]; then
      out=$(amy_until Q 'false' 1 concord read "$B" general); rc=$?
      local qerr; qerr=$(err_of)
      [[ "$qerr" == *kick* ]]
      check $? e2-amy-honors-armada-kick "amy Q told: $qerr" "amy Q still reads B (rc=$rc): $(printf '%s' "$out" | head -c 200) $qerr"
      out=$(arm Y members "{\"cid\":\"$B\",\"gone\":\"${HEX[Q]}\"}"); rc=$?
      check $rc e3-armada-member-list-drops-kicked "Q gone from Armada Y's member list" "$(printf '%s' "$out" | head -c 300)"
    else
      result e2-amy-honors-armada-kick fail "blocked: no Kick was published (e1, Armada drops amy's Helpers Role, d8)"
    fi

    # e4: amy owner bans Armada X and Refounds; Armada Y must follow, X must not read on.
    # What X wrote before the ban, as amy P reads it: a ban hides what comes after, not this.
    # X and P each post before the ban: readers hide every post of a banned author, the
    # earlier ones too (Armada chat.ts "A banned author's timeline posts never render", amy's
    # hidden_banned), and keep everyone else's.
    arm X send "{\"cid\":\"$B\",\"ch\":\"$BCH\",\"text\":\"e4a armada X before the ban\"}" >/dev/null
    amy_as P concord send "$B" "$BCH" "e4b amy P before the ban" >/dev/null
    amy_until P '.messages|map(.content)|index("e4a armada X before the ban")' 10 concord read "$B" "$BCH" >/dev/null; local xseen=$?
    out=$(amy_as P concord ban "$B" "${HEX[X]}"); rc=$?
    check $rc e4-amy-bans-armada "amy P banned X" "$(err_of)"
    out=$(arm Y roles "{\"cid\":\"$B\",\"waitBanned\":\"${HEX[X]}\"}"); rc=$?
    check $rc e5-armada-honors-amy-ban "Armada Y's fold: banned $(printf '%s' "$out" | jq -c '.banned|map(.[0:8])' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
    # Ban effect before the Refounding: banned X still holds the key and posts; every reader drops it.
    out=$(arm X send "{\"cid\":\"$B\",\"ch\":\"$BCH\",\"text\":\"e5b banned armada posts\"}"); rc=$?
    local xsent=$rc
    sleep 5
    out=$(amy_as P concord read "$B" "$BCH"); rc=$?
    [[ $xseen -eq 0 && $rc -eq 0 ]] && printf '%s' "$out" | jq -e --arg x "${HEX[X]}" '(.messages|map(select(.author==$x))|length == 0) and (.messages|map(.content)|index("e4b amy P before the ban")) and (.hidden_banned >= 1)' >/dev/null
    check $? e5b-banned-armada-posts-hidden "amy P saw X's post, now hides all of X's ($(printf '%s' "$out" | jq -r .hidden_banned) hidden; X's post-ban send rc=$xsent), keeps P's" "seen=$xseen read rc=$rc: $(printf '%s' "$out" | jq -c '{hidden_banned, m: [.messages[]?|{author: .author[0:8], content}]}' 2>/dev/null | head -c 300)"
    out=$(arm Y read "{\"cid\":\"$B\",\"ch\":\"$BCH\",\"wait\":[\"e4b amy P before the ban\"],\"absent\":[\"e4a armada X before the ban\",\"e5b banned armada posts\"]}"); rc=$?
    [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 ]]
    check $? e5c-armada-hides-banned-posts "Armada Y hides X's posts before and after the ban, keeps P's" "$(printf '%s' "$out" | jq -c '.leaked // .error' 2>/dev/null | head -c 200)"
    out=$(amy_as P concord refound "$B" --remove "${HEX[X]}"); rc=$?
    check $rc e6-amy-refounds "$(printf '%s' "$out" | jq -c '{new_epoch: (.new_epoch // .epoch), recipients: (.recipients // .blobs // null)}' 2>/dev/null)" "$(err_of)"
    out=$(arm Y epoch "{\"cid\":\"$B\",\"atLeast\":1}"); rc=$?
    check $rc e7-armada-follows-amy-refounding "Armada Y now at epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
    amy_as P concord send "$B" "$BCH" "e8 after the refounding" >/dev/null
    out=$(arm Y read "{\"cid\":\"$B\",\"ch\":\"$BCH\",\"wait\":[\"e8 after the refounding\"]}"); rc=$?
    check $rc e8-armada-reads-post-refound "Armada Y reads epoch-1 message" "$(printf '%s' "$out" | head -c 300)"
    out=$(arm X read "{\"cid\":\"$B\",\"ch\":\"$BCH\",\"absent\":[\"e8 after the refounding\"],\"settleMs\":10000}"); rc=$?
    # Proven by a whole read (the pre-ban history there, the new message not), or by Armada X
    # answering, fine, that it still sits on the cut epoch 0 — never by a bare failure.
    local e9ev xep=""
    if [[ $rc -eq 0 ]]; then
      [[ "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 && "$(printf '%s' "$out" | jq -r '.messages|length')" -gt 0 ]]
      e9ev="reads $(printf '%s' "$out" | jq -r '.messages|length') pre-ban messages, not the new one"
    else
      xep=$(arm X epoch "{\"cid\":\"$B\"}")
      [[ $? -eq 0 && "$(printf '%s' "$xep" | jq -r .epoch)" == 0 ]]
      e9ev="Armada X still at root epoch $(printf '%s' "$xep" | jq -r .epoch 2>/dev/null) ($(printf '%s' "$out" | jq -r .error 2>/dev/null))"
    fi
    check $? e9-banned-armada-cut-off "Armada X (banned) cut: $e9ev" "$(printf '%s' "$out" | head -c 300) $xep"
    arm Y send "{\"cid\":\"$B\",\"ch\":\"$BCH\",\"text\":\"e10 armada at epoch 1\"}" >/dev/null
    out=$(amy_until P '.messages|map(.content)|index("e10 armada at epoch 1")' 10 concord read "$B" "$BCH"); rc=$?
    check $rc e10-amy-reads-armada-post-refound "amy P reads Armada Y at epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | jq -c '{epoch, m: [.messages[].content]}' 2>/dev/null)"
  fi
  if [[ -n "$A" ]]; then
    # e11: amy P (Mods: KICK+BAN, granted by Armada) bans Armada Y in Armada's community.
    out=$(amy_as P concord ban "$A" "${HEX[Y]}"); rc=$?
    check $rc e11-amy-bans-in-armada-community "amy P (Mods) published the ban" "$(err_of)"
    out=$(arm X roles "{\"cid\":\"$A\",\"waitBanned\":\"${HEX[Y]}\"}"); rc=$?
    check $rc e12-armada-honors-amy-moderator-ban "Armada X's fold bans Y on amy P's authority" "$(printf '%s' "$out" | head -c 300)"
    # e13: Armada owner bans amy Q: Banlist + Grant strip + Refounding (useModeration.ban).
    amy_as Q concord send "$A" general "e13a amy Q before the ban" >/dev/null
    arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"e13a amy Q before the ban\"]}" >/dev/null
    local qpre='["e13a amy Q before the ban"]'
    out=$(arm X ban "{\"cid\":\"$A\",\"target\":\"${HEX[Q]}\"}"); rc=$?
    check $rc e13-armada-bans-amy "phases $(printf '%s' "$out" | jq -c .phases 2>/dev/null), epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
    out=$(amy_until P ".banned | index(\"${HEX[Q]}\")" 10 concord roles "$A"); rc=$?
    check $rc e14-amy-honors-armada-ban "amy P's fold bans Q" "$(printf '%s' "$out" | jq -c .banned 2>/dev/null)"
    # Mirror: banned amy Q posts on the epoch it still holds; Armada X must drop it, keep the rest.
    out=$(amy_as Q concord send "$A" general "e14b banned amy posts"); rc=$?
    if [[ $rc -ne 0 ]]; then
      result e14b-banned-amy-post-dropped pass "amy Q refuses to post once banned: $(err_of | head -c 120)"
    else
      local qfirst; qfirst=$(printf '%s' "$qpre" | jq -r '.[0] // empty')
      out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[$(jq -n --arg f "$qfirst" '$f')],\"absent\":[\"e14b banned amy posts\"],\"settleMs\":8000}"); rc=$?
      [[ $rc -eq 0 && -n "$qfirst" && "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 ]]
      check $? e14b-banned-amy-post-dropped "Armada X keeps Q's earlier message, drops the post-ban one" "Q before: $qpre; Armada: $(printf '%s' "$out" | jq -c '.leaked // .error' 2>/dev/null | head -c 200)"
    fi
    local xe; xe=$(arm X epoch "{\"cid\":\"$A\"}" | jq -r .epoch)
    out=$(amy_as P concord rekey "$A"); rc=$?
    # `rekey` exits 0 whatever it found (`rekeyed:false`, `no_blob_for_us`), so the verdict is the
    # adoption itself, at the epoch Armada moved to.
    local pr pe
    pr=$(printf '%s' "$out" | jq -r ".communities[]|select(.community_id==\"$A\")|.rekeyed" 2>/dev/null)
    pe=$(printf '%s' "$out" | jq -r ".communities[]|select(.community_id==\"$A\")|.root_epoch // empty" 2>/dev/null)
    info "amy P rekey: $(printf '%s' "$out" | head -c 400)"
    out2=$(amy_as P concord channels "$A")
    [[ $rc -eq 0 && -n "$xe" && "$xe" -ge 1 && "$pr" == true && "$pe" == "$xe" ]]
    check $? e15-amy-follows-armada-refounding "Armada at epoch $xe; amy rekey: $(printf '%s' "$out" | jq -c . 2>/dev/null | head -c 200)" "Armada epoch $xe; amy rekeyed=$pr at epoch $pe, rc=$rc $(err_of) $out"
    arm X send "{\"cid\":\"$A\",\"ch\":\"general\",\"text\":\"e16 after armada refounding\"}" >/dev/null
    out=$(amy_until P '.messages|map(.content)|index("e16 after armada refounding")' 10 concord read "$A" general); rc=$?
    check $rc e16-amy-reads-post-refound "amy P reads Armada's epoch-$(printf '%s' "$out" | jq -r .epoch 2>/dev/null) message" "$(printf '%s' "$out" | jq -c '{epoch, m: [.messages[].content]}' 2>/dev/null) $(err_of)"
    amy_as Q concord rekey "$A" >/dev/null
    out=$(amy_as Q concord read "$A" general); rc=$?
    # A whole read (older history there) without the post-ban message, or amy refusing because
    # of the ban — not any failure.
    if [[ $rc -eq 0 ]]; then
      printf '%s' "$out" | jq -e '(.messages|length > 0) and (.messages|map(.content)|index("e16 after armada refounding")|not)' >/dev/null 2>&1
    else
      [[ "$(err_of)" == *ban* ]]
    fi
    check $? e17-banned-amy-cut-off "amy Q (banned) does not read it (epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null), $(err_of | head -c 100))" "amy Q read the post-ban message: $(printf '%s' "$out" | head -c 300)"
    amy_as P concord send "$A" general "e18 amy at the new epoch" >/dev/null
    out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"e18 amy at the new epoch\"]}"); rc=$?
    check $rc e18-armada-reads-amy-post-refound "Armada X reads amy P at epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
    # Unban from Armada; amy folds it.
    out=$(arm X unban "{\"cid\":\"$A\",\"target\":\"${HEX[Q]}\"}"); rc=$?
    out=$(amy_until P ".banned | index(\"${HEX[Q]}\") | not" 10 concord roles "$A"); rc2=$?
    [[ $rc -eq 0 && $rc2 -eq 0 ]]
    check $? e19-armada-unban-honored-by-amy "amy P's banlist: $(printf '%s' "$out" | jq -c '.banned|map(.[0:8])' 2>/dev/null)" "unban rc=$rc; amy banlist $(printf '%s' "$out" | jq -c .banned 2>/dev/null)"
  fi
}

# =============================================================================
# f. private channels, pins, timer, late joiner, recover, dissolve
# =============================================================================
scenario_f() {
  banner "f. private channels, pins, timer, recover, dissolve"
  local out rc
  if [[ -n "$B" ]]; then
    # amy private channel + access role granted to Armada Y: amy vends the key by Direct Invite.
    out=$(amy_as P concord channel create "$B" vault --private --role Vault); rc=$?
    local vrole; vrole=$(printf '%s' "$out" | jq -r '.role_id // .access_role_id // empty')
    check $rc f1-amy-private-channel "vault $(printf '%s' "$out" | jq -c '{channel_id: (.channel_id // .id)[0:12], role: (.role_id // .access_role_id)[0:12]}' 2>/dev/null)" "$(err_of)"
    out=$(amy_as P concord grant "$B" "${HEX[Y]}" "$vrole"); rc=$?
    info "grant Vault → Y: $(printf '%s' "$out" | jq -c . | head -c 400)"
    amy_as P concord send "$B" vault "f2 secret from amy" >/dev/null
    out=$(arm Y invites "{\"wait\":\"$B\"}")
    info "Armada Y inbox: $(printf '%s' "$out" | jq -c .invites)"
    if printf '%s' "$out" | jq -e ".invites[]|select(.community_id==\"$B\")" >/dev/null; then arm Y accept "{\"cid\":\"$B\"}" >/dev/null; fi
    out=$(arm Y read "{\"cid\":\"$B\",\"ch\":\"vault\",\"wait\":[\"f2 secret from amy\"]}"); rc=$?
    check $rc f2-armada-reads-amy-private-channel "Armada Y reads vault after the grant" "$(printf '%s' "$out" | head -c 300)"
    arm Y send "{\"cid\":\"$B\",\"ch\":\"vault\",\"text\":\"f3 secret reply from armada\"}" >/dev/null
    out=$(amy_until P '.messages|map(.content)|index("f3 secret reply from armada")' 10 concord read "$B" vault); rc=$?
    check $rc f3-amy-reads-armada-private-reply "amy P reads Armada Y in vault" "$(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null) $(err_of)"

    # Pins: amy owner pins; Armada Y sees the pin. Armada Y (Helpers has PIN_MESSAGES) pins; amy sees.
    # Pins in vault (amy's grant of Vault replaced Y's Ops, so Y now reads vault, not ops).
    local PCH=vault
    [[ "$BCH" == general ]] && PCH=general
    out=$(amy_as P concord read "$B" "$PCH")
    local mid; mid=$(printf '%s' "$out" | jq -r '[.messages[]|select(.content=="f2 secret from amy" or .content=="e8 after the refounding")|.event_id][0] // [.messages[-1].event_id][0]')
    out=$(amy_as P concord pin "$B" "$PCH" "$mid"); rc=$?
    check $rc f4-amy-pins "pinned ${mid:0:12}" "$(err_of)"
    out=$(arm Y pins "{\"cid\":\"$B\",\"ch\":\"$PCH\",\"wait\":\"$mid\"}"); rc=$?
    check $rc f5-armada-sees-amy-pin "Armada Y verifies pin $(printf '%s' "$out" | jq -c '[.pins[]?.content]' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
    # Helpers went to X, whom e4 banned, and amy's grant replaces a member's whole Grant, so
    # Y holds only Vault here. Make Y staff with Helpers (PIN_MESSAGES): amy's grant carries the
    # Control write key for a member it makes staff (CORD-04 §3), which Armada needs to pin.
    # Y loses Vault with it, so the pin goes in #general, on Y's epoch-1 message.
    if [[ -n "${ROLE_HELP:-}" ]]; then
      out=$(amy_as P concord grant "$B" "${HEX[Y]}" "$ROLE_HELP"); rc=$?
      [[ $rc -eq 0 ]] || warn "amy could not grant Helpers to Y: $(err_of)"
      printf 'grant Helpers -> Y: %s\n' "$out" >>"$LOG_FILE"
      # Wait until Armada has folded the new Grant (Y already held Vault, so waitGrant can't tell).
      local tries=0 yp=false
      while (( tries < 30 )); do
        yp=$(arm Y authorized "{\"cid\":\"$B\",\"who\":\"${HEX[Y]}\",\"perm\":\"PIN_MESSAGES\"}" | jq -r .authorized)
        [[ "$yp" == true ]] && break
        sleep 2; tries=$((tries + 1))
      done
      info "Armada judges Y PIN_MESSAGES=$yp after $((tries * 2))s"
    fi
    local YCH="$BCH" ymsg="e10 armada at epoch 1"
    out=$(arm Y read "{\"cid\":\"$B\",\"ch\":\"$YCH\",\"wait\":[\"$ymsg\"]}")
    local yid; yid=$(msg_id "$out" "$ymsg")
    # Armada adopts the Grant's control_wrap asynchronously (useStaffKeyWatch), so retry while it
    # still says it holds no write key.
    local ptries=0
    while :; do
      out=$(arm Y pin "{\"cid\":\"$B\",\"ch\":\"$YCH\",\"target\":\"$yid\"}"); rc=$?
      [[ $rc -eq 0 ]] && printf '%s' "$out" | jq -e '.ok == true' >/dev/null 2>&1 && break
      printf '%s' "$out" | grep -q "write key" || break
      (( ptries >= 15 )) && break
      sleep 2; ptries=$((ptries + 1))
    done
    check $rc f6-armada-pins-in-amy-community "Armada Y (Helpers, PIN_MESSAGES) pinned ${yid:0:12}" "$(printf '%s' "$out" | head -c 300)"
    out=$(amy_until P ".pins? // .entries? // [] | map(.rumor_id // .id // .event_id) | index(\"$yid\")" 10 concord pins "$B" "$YCH"); rc=$?
    check $rc f7-amy-sees-armada-pin "amy P's verified Pin List holds it: $(printf '%s' "$out" | jq -c '[(.pins // .entries // [])[]|(.content // .rumor_id // .id)]' 2>/dev/null | head -c 200)" "amy pins: $(printf '%s' "$out" | head -c 300) $(err_of)"

    # Timer: amy sets 1d; Armada folds it.
    out=$(amy_as P concord timer "$B" 1d); rc=$?
    out=$(arm Y channels "{\"cid\":\"$B\"}")
    local yt; yt=$(printf '%s' "$out" | jq -r .metadata.message_expiration)
    for _ in 1 2 3 4 5; do [[ "$yt" == 86400 ]] && break; sleep 3; yt=$(arm Y channels "{\"cid\":\"$B\"}" | jq -r .metadata.message_expiration); done
    [[ "$yt" == 86400 ]]
    check $? f8-amy-timer-to-armada "Armada Y reads message_expiration=$yt" "Armada Y message_expiration=$yt"
  fi
  if [[ -n "$A" ]]; then
    # Timer: Armada sets 1w; amy prints it.
    arm X timer "{\"cid\":\"$A\",\"seconds\":604800}" >/dev/null
    out=$(amy_until P '(.seconds // .message_expiration // .timer) == 604800' 10 concord timer "$A"); rc=$?
    check $rc f9-armada-timer-to-amy "amy P: $(printf '%s' "$out" | jq -c . 2>/dev/null | head -c 120)" "amy timer: $(printf '%s' "$out" | head -c 200) $(err_of)"
    # Pins: Armada owner pins amy P's message; amy reads the Pin List.
    out=$(arm X read "{\"cid\":\"$A\",\"ch\":\"general\",\"wait\":[\"e18 amy at the new epoch\"]}")
    local pid; pid=$(msg_id "$out" "e18 amy at the new epoch")
    out=$(arm X pin "{\"cid\":\"$A\",\"ch\":\"general\",\"target\":\"$pid\"}"); rc=$?
    out=$(amy_until P ".pins? // .entries? // [] | map(.rumor_id // .id // .event_id) | index(\"$pid\")" 10 concord pins "$A" general); rc2=$?
    [[ $rc -eq 0 && $rc2 -eq 0 ]]
    check $? f10-armada-pin-to-amy "amy P verifies Armada's pin of ${pid:0:12}" "pin rc=$rc; amy pins: $(printf '%s' "$out" | head -c 300) $(err_of)"
    # Private channel on Roles v2: Armada's starter #private, opened to a Role granted to amy P.
    out=$(arm X create-role "{\"cid\":\"$A\",\"name\":\"Insiders\",\"perms\":[]}"); rc=$?
    local ins; ins=$(printf '%s' "$out" | jq -r '.role_id // empty')
    arm X overwrite "{\"cid\":\"$A\",\"ch\":\"private\",\"role\":\"$ins\",\"allow\":[\"VIEW_CHANNEL\",\"SEND_MESSAGES\",\"READ_MESSAGE_HISTORY\"]}" >/dev/null || warn "overwrite failed"
    out=$(arm X grant "{\"cid\":\"$A\",\"member\":\"${HEX[P]}\",\"roleIds\":[\"$ROLE_MODS\",\"$ins\"]}"); rc=$?
    info "grant Insiders → P: $(printf '%s' "$out" | head -c 200)"
    arm X send "{\"cid\":\"$A\",\"ch\":\"private\",\"text\":\"f11 armada private\"}" >/dev/null
    # By id: the channel's name is sealed under its key (CORD-03 §2), so amy may not list it by name.
    local privid; privid=$(arm X channels "{\"cid\":\"$A\"}" | jq -r '.channels[]|select(.name=="private")|.id')
    local got=1
    for _ in $(seq 12); do
      out=$(amy_as P concord invites)
      local w; w=$(printf '%s' "$out" | jq -r ".invites[]?|select(.community_id==\"$A\")|.wrap_id" | head -1)
      [[ -n "$w" ]] && amy_as P concord accept "$w" >/dev/null
      amy_as P concord rekey "$A" >/dev/null
      out=$(amy_as P concord read "$A" "$privid") && printf '%s' "$out" | jq -e '.messages|map(.content)|index("f11 armada private")' >/dev/null && { got=0; break; }
      sleep 3
    done
    local pname; pname=$(amy_as P concord channels "$A" | jq -r ".channels[]|select(.id==\"$privid\")|.name")
    if [[ "$pname" == private ]]; then result f11b-amy-opens-sealed-channel-name pass "amy shows the sealed name 'private'"
    else result f11b-amy-opens-sealed-channel-name fail "amy lists ${privid:0:12} as '$pname', not the sealed name 'private' (the CLI folds with its channel keys, CORD-03 §2)"; fi
    check $got f11-amy-reads-armada-v2-private-channel "amy P reads #private (${privid:0:12}) after Armada's role+overwrite" "amy: $(printf '%s' "$out" | head -c 200) $(err_of); channels: $(amy_as P concord channels "$A" | jq -c '[.channels[]|{name,private,readable}]')"

    # Joiners after a ban's Refounding. Armada deliberately leaves the refounder's links on the
    # cut epoch (useRekey.ts "NOT when this rotation EXCLUDED somebody", CORD-06 §3: a stale
    # bundle "vends the superseded root, so whoever joins through it lands on a dead epoch").
    if [[ -n "${LINK_A:-}" ]]; then
      out=$(amy_as R concord join "$LINK_A"); rc=$?
      out=$(amy_as R concord read "$A" general); rc2=$?
      local repoch; repoch=$(printf '%s' "$out" | jq -r '.epoch // empty')
      [[ $rc -eq 0 && "$repoch" == 0 ]] && ! printf '%s' "$out" | jq -e '.messages|map(.content)|index("e18 amy at the new epoch")' >/dev/null
      check $? f12-old-link-after-ban-lands-on-dead-epoch "amy R via the pre-ban link sits at epoch $repoch and reads nothing new (as Armada intends)" "join rc=$rc $(err_of); read: $(printf '%s' "$out" | head -c 200)"
    fi
    out=$(arm X link "{\"cid\":\"$A\"}")
    local url2; url2=$(printf '%s' "$out" | jq -r '.url // empty')
    out=$(amy_as S concord join "$url2"); rc=$?
    out=$(amy_until S '.messages|map(.content)|index("e18 amy at the new epoch")' 5 concord read "$A" general); rc2=$?
    [[ $rc -eq 0 && $rc2 -eq 0 ]]
    check $? f12b-new-link-after-refound "amy S via a post-ban link reads epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null) history" "join rc=$rc $(err_of); read: $(printf '%s' "$out" | head -c 200)"
    # Strand S: a rotation that removes nobody but leaves the link joiner without a blob (Armada's
    # "Rotate keys" before the Guestbook showed S); Armada refreshes its links to the new epoch.
    out=$(arm X refound-without "{\"cid\":\"$A\",\"omit\":\"${HEX[S]}\"}"); rc=$?
    local se; se=$(printf '%s' "$out" | jq -r '.epoch // empty')
    check $rc f13a-armada-rotates-past-link-joiner "Armada X at epoch $se, keeping $(printf '%s' "$out" | jq -r .keep 2>/dev/null) members" "$(printf '%s' "$out" | head -c 300)"
    out=$(amy_until S ".communities[0].stranded == true" 10 concord recover "$A"); rc=$?
    [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.communities[0].link_epoch')" == "$se" ]]
    check $? f13b-amy-detects-stranded "amy S: $(printf '%s' "$out" | jq -c '.communities[0]|{stranded,reason,root_epoch,link_epoch}' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300) $(err_of)"
    out=$(amy_as S concord recover "$A" --rejoin); rc=$?
    [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.communities[0].recovered')" == true && "$(printf '%s' "$out" | jq -r '.communities[0].root_epoch')" == "$se" ]]
    check $? f13-amy-recover-after-armada-refound "amy S rejoined: $(printf '%s' "$out" | jq -c '.communities[0]|{from_epoch,root_epoch}' 2>/dev/null)" "$(printf '%s' "$out" | head -c 300) $(err_of)"
    arm X send "{\"cid\":\"$A\",\"ch\":\"general\",\"text\":\"f13 after the rotation\"}" >/dev/null
    out=$(amy_until S '.messages|map(.content)|index("f13 after the rotation")' 10 concord read "$A" general); rc=$?
    check $rc f13c-amy-reads-after-recover "amy S reads Armada's epoch-$(printf '%s' "$out" | jq -r .epoch 2>/dev/null) message" "$(printf '%s' "$out" | head -c 200) $(err_of)"
    amy_as P concord rekey "$A" >/dev/null
  fi
  if [[ -n "$B" ]]; then
    out=$(amy_as P concord dissolve "$B" --yes); rc=$?
    out2=$(arm Y dissolved "{\"cid\":\"$B\",\"wait\":true}"); rc2=$?
    [[ $rc -eq 0 && $rc2 -eq 0 ]]
    check $? f14-amy-dissolve-to-armada "Armada Y sees the tombstone at $(printf '%s' "$out2" | jq -r .dissolved_at 2>/dev/null)" "dissolve rc=$rc $(err_of); Armada: $(printf '%s' "$out2" | head -c 200)"
  fi
  if [[ -n "$A" ]]; then
    out=$(arm X dissolve "{\"cid\":\"$A\"}"); rc=$?
    out2=$(amy_until P '.dissolved == true' 10 concord channels "$A"); rc2=$?
    [[ $rc -eq 0 && $rc2 -eq 0 ]]
    check $? f15-armada-dissolve-to-amy "amy P reads dissolved=true" "dissolve: $(printf '%s' "$out" | head -c 200); amy: $(printf '%s' "$out2" | head -c 200)"
  fi
}

# =============================================================================
# g. channel conversions (CORD-03 §2), in a fresh Armada community
# =============================================================================
# amy_read_until WHO CID CHID TEXT — accept any waiting invite, rekey, read by id, until TEXT shows.
amy_read_until() {
  local who="$1" cid="$2" chid="$3" text="$4" out w
  for _ in $(seq 12); do
    out=$(amy_as "$who" concord invites)
    w=$(printf '%s' "$out" | jq -r ".invites[]?|select(.community_id==\"$cid\")|.wrap_id" | head -1)
    [[ -n "$w" ]] && amy_as "$who" concord accept "$w" >/dev/null
    amy_as "$who" concord rekey "$cid" >/dev/null
    out=$(amy_as "$who" concord read "$cid" "$chid") && printf '%s' "$out" | jq -e --arg t "$text" '.messages|map(.content)|index($t)' >/dev/null && { printf '%s' "$out"; return 0; }
    sleep 3
  done
  printf '%s' "$out"; return 1
}
scenario_g() {
  banner "g. channel conversions (Armada's community)"
  local out rc G url lounge role
  out=$(arm X create '{"name":"Armada Conversions"}'); rc=$?
  G=$(printf '%s' "$out" | jq -r '.communityId // empty')
  check $rc g1-armada-create "community ${G:0:12}" "create failed: $out"
  [[ -n "$G" ]] || return
  url=$(arm X link "{\"cid\":\"$G\"}" | jq -r '.url // empty')
  amy_as P concord join "$url" >/dev/null || warn "amy P could not join G: $(err_of)"
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join G"
  arm X members "{\"cid\":\"$G\",\"wait\":\"${HEX[P]}\"}" >/dev/null && arm X members "{\"cid\":\"$G\",\"wait\":\"${HEX[Y]}\"}" >/dev/null \
    || warn "Armada X does not list both joiners of G"
  # A public #lounge, a Role allowed into it, held by amy P and Armada Y: who a private
  # #lounge lets in (useCommunityActions privateAudience: Grant holders the Channel admits).
  out=$(arm X create-channel "{\"cid\":\"$G\",\"name\":\"lounge\"}"); rc=$?
  lounge=$(printf '%s' "$out" | jq -r '.channel_id // empty')
  check $rc g2-armada-public-channel "lounge ${lounge:0:12}" "$(printf '%s' "$out" | head -c 300)"
  [[ -n "$lounge" ]] || return
  role=$(arm X create-role "{\"cid\":\"$G\",\"name\":\"Lounge\",\"perms\":[]}" | jq -r '.role_id // empty')
  arm X overwrite "{\"cid\":\"$G\",\"ch\":\"lounge\",\"role\":\"$role\",\"allow\":[\"VIEW_CHANNEL\",\"SEND_MESSAGES\",\"READ_MESSAGE_HISTORY\"]}" >/dev/null || warn "overwrite failed"
  arm X grant "{\"cid\":\"$G\",\"member\":\"${HEX[P]}\",\"roleIds\":[\"$role\"]}" >/dev/null || warn "grant Lounge → P failed"
  arm X grant "{\"cid\":\"$G\",\"member\":\"${HEX[Y]}\",\"roleIds\":[\"$role\"]}" >/dev/null || warn "grant Lounge → Y failed"
  arm X send "{\"cid\":\"$G\",\"ch\":\"lounge\",\"text\":\"g3 lounge while public\"}" >/dev/null
  out=$(amy_until P '.messages|map(.content)|index("g3 lounge while public")' 10 concord read "$G" "$lounge"); rc=$?
  check $rc g3-amy-reads-public-lounge "amy P reads the public era" "$(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null) $(err_of)"

  # Public → Private: a fresh key at the next channel epoch, committing to the community root.
  out=$(arm X privatise "{\"cid\":\"$G\",\"ch\":\"lounge\"}"); rc=$?
  check $rc g4-armada-privatises "lounge private at channel epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
  arm X send "{\"cid\":\"$G\",\"ch\":\"lounge\",\"text\":\"g5 lounge first private era\"}" >/dev/null
  # A member holding no key for the Channel adopts the conversion's key on the Rotator's
  # authority and the blob's binding (CORD-06 §2; Armada useRekey's keyless walk; amy's
  # ConcordPrivateChannels.keylessPrivateChannels / conversion).
  out=$(amy_read_until P "$G" "$lounge" "g5 lounge first private era"); rc=$?
  check $rc g5-amy-follows-privatisation "amy P (keyless) reads the private era at channel epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "amy P never adopted the conversion: $(printf '%s' "$out" | head -c 200) $(err_of | head -c 120)"
  out=$(arm Y read "{\"cid\":\"$G\",\"ch\":\"lounge\",\"wait\":[\"g5 lounge first private era\"]}"); rc=$?
  check $rc g6-armada-follows-privatisation "Armada Y reads it (control: Armada↔Armada)" "$(printf '%s' "$out" | head -c 300)"
  amy_as P concord send "$G" "$lounge" "g7 amy in the private lounge" >/dev/null
  out=$(arm X read "{\"cid\":\"$G\",\"ch\":\"lounge\",\"wait\":[\"g7 amy in the private lounge\"]}"); rc=$?
  check $rc g7-amy-to-armada-private-lounge "Armada X reads amy P under the new key" "$(printf '%s' "$out" | head -c 300) $(err_of)"

  # Private → Public: the flag only; the private era stays readable to its holders.
  out=$(arm X publicise "{\"cid\":\"$G\",\"ch\":\"lounge\"}"); rc=$?
  check $rc g8-armada-publicises "lounge public again" "$(printf '%s' "$out" | head -c 300)"
  arm X send "{\"cid\":\"$G\",\"ch\":\"lounge\",\"text\":\"g9 lounge public again\"}" >/dev/null
  out=$(amy_until P '.messages|map(.content)|index("g9 lounge public again")' 10 concord read "$G" "$lounge"); rc=$?
  check $rc g9-amy-reads-publicised-lounge "amy P reads the second public era" "$(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null) $(err_of)"

  # Private again, off the community root, while the members hold the first private era's key
  # (Armada v0.69.19 `convertsChannel`: such a rotation extends the chain for them too).
  out=$(arm X privatise "{\"cid\":\"$G\",\"ch\":\"lounge\"}"); rc=$?
  check $rc g10-armada-privatises-again "lounge private at channel epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
  arm X send "{\"cid\":\"$G\",\"ch\":\"lounge\",\"text\":\"g11 lounge second private era\"}" >/dev/null
  out=$(arm Y read "{\"cid\":\"$G\",\"ch\":\"lounge\",\"wait\":[\"g11 lounge second private era\"]}"); rc=$?
  check $rc g11-armada-follows-reprivatisation "Armada Y reads the second private era at epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 300)"
  out=$(amy_read_until P "$G" "$lounge" "g11 lounge second private era"); rc=$?
  check $rc g12-amy-follows-reprivatisation "amy P reads the second private era at channel epoch $(printf '%s' "$out" | jq -r .epoch 2>/dev/null)" "$(printf '%s' "$out" | head -c 200) $(err_of | head -c 120)"
  printf '%s' "$out" | jq -e '.messages|map(.content)|index("g5 lounge first private era")' >/dev/null 2>&1
  check $? g13-amy-keeps-first-private-era "amy P still reads the first private era too" "amy P lost the first era: $(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null)"
  amy_as P concord send "$G" "$lounge" "g14 amy in the second private era" >/dev/null
  out=$(arm Y read "{\"cid\":\"$G\",\"ch\":\"lounge\",\"wait\":[\"g14 amy in the second private era\"]}"); rc=$?
  check $rc g14-amy-to-armada-second-private-era "Armada Y reads amy P under the newest key" "$(printf '%s' "$out" | head -c 300) $(err_of)"
}

# =============================================================================
# h. replies, invite-link revocation, leaving, one account on both clients, a Locked
#    channel, and unauthorized actions each side must ignore (fresh Armada community)
# =============================================================================
# amy_err_has TEXT — the last amy call's JSON error or stderr names TEXT.
amy_err_has() { printf '%s %s' "${out:-}" "$(err_of)" | grep -qi -- "$1"; }
scenario_h() {
  banner "h. replies, revocation, leave, same account, Locked channel, negatives"
  local out rc gen root xm pm url
  out=$(arm X create '{"name":"Armada Reef"}'); rc=$?
  H=$(printf '%s' "$out" | jq -r '.communityId // empty')
  check $rc h0-armada-create "community ${H:0:12}" "create failed: $out"
  [[ -n "$H" ]] || return
  arm X dm-invite "{\"cid\":\"$H\",\"to\":\"${HEX[P]}\"}" >/dev/null
  out=$(amy_until P ".invites[]? | select(.community_id==\"$H\")" 10 concord invites)
  amy_as P concord accept "$(printf '%s' "$out" | jq -r ".invites[]|select(.community_id==\"$H\")|.wrap_id" | head -1)" >/dev/null || warn "amy P could not accept H: $(err_of)"
  arm X dm-invite "{\"cid\":\"$H\",\"to\":\"${HEX[Y]}\"}" >/dev/null
  arm Y invites "{\"wait\":\"$H\"}" >/dev/null && arm Y accept "{\"cid\":\"$H\"}" >/dev/null || warn "Armada Y could not accept H"
  url=$(arm X link "{\"cid\":\"$H\"}" | jq -r '.url // empty')
  amy_as Q concord join "$url" >/dev/null || warn "amy Q could not join H: $(err_of)"
  gen=$(general_of "$(amy_as P concord channels "$H")")

  # --- replies (NIP-C7 inline `q`, NIP-22 kind 1111 thread replies), both directions ---
  xm=$(arm X send "{\"cid\":\"$H\",\"ch\":\"general\",\"text\":\"h1 armada root\"}" | jq -r '.id // empty')
  out=$(amy_until P '.messages|map(.content)|index("h1 armada root")' 10 concord read "$H" general)
  [[ -n "$xm" ]] || xm=$(msg_id "$out" "h1 armada root")
  amy_as P concord reply "$H" general "$xm" "h1 amy inline reply" >/dev/null
  amy_as P concord reply "$H" general "$xm" "h2 amy thread reply" --thread >/dev/null
  out=$(arm X read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h1 amy inline reply\",\"h2 amy thread reply\"]}"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r --arg x "$xm" '[.messages[]|select(.content=="h1 amy inline reply")|.kind == 9 and .quote == $x][0]')" == true ]]
  check $? h1-amy-inline-reply-to-armada "Armada X shows a kind 9 quoting ${xm:0:12}" "$(printf '%s' "$out" | jq -c '[.messages[]?|{content,kind,quote}]' 2>/dev/null | head -c 300)"
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r --arg x "$xm" '[.messages[]|select(.content=="h2 amy thread reply")|.kind == 1111 and .root == $x][0]')" == true ]]
  check $? h2-amy-thread-reply-to-armada "Armada X nests a kind 1111 under ${xm:0:12}" "$(printf '%s' "$out" | jq -c '[.messages[]?|{content,kind,root}]' 2>/dev/null | head -c 300)"
  pm=$(amy_as P concord send "$H" general "h3 amy root" | jq -r '.rumor_id // empty')
  arm Y reply "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$pm\",\"text\":\"h3 armada inline reply\"}" >/dev/null
  arm Y reply "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$pm\",\"text\":\"h4 armada thread reply\",\"thread\":true}" >/dev/null
  out=$(amy_until P '(.messages|map(.content)) as $m | ($m|index("h3 armada inline reply")) and ($m|index("h4 armada thread reply"))' 10 concord read "$H" general); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r --arg p "$pm" '[.messages[]|select(.content=="h3 armada inline reply")|.kind == 9 and .quote == $p and ((.mentions // [])|index("'"${HEX[P]}"'") != null)][0]')" == true ]]
  check $? h3-armada-inline-reply-to-amy "amy P reads a kind 9 quoting ${pm:0:12}, p-tagging P" "$(printf '%s' "$out" | jq -c '[.messages[]?|{content,kind,quote,mentions}]' 2>/dev/null | head -c 300) $(err_of)"
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r --arg p "$pm" '[.messages[]|select(.content=="h4 armada thread reply")|.kind == 1111 and .thread_root == $p][0]')" == true ]]
  check $? h4-armada-thread-reply-to-amy "amy P reads a kind 1111 rooted at ${pm:0:12}" "$(printf '%s' "$out" | jq -c '[.messages[]?|{content,kind,thread_root}]' 2>/dev/null | head -c 300)"

  # --- invite-link revocation, both directions: a revoked link admits nobody; a fresh one does ---
  local l1 l2
  l1=$(arm X link "{\"cid\":\"$H\"}" | jq -r '.url // empty')
  # Into the next second: Armada stamps the tombstone `now`, and a relay keeps the lower id when
  # it ties the bundle's created_at (NIP-01), so a same-second revoke is refused half the time.
  sleep 1.2
  out=$(arm X revoke-link "{\"cid\":\"$H\",\"url\":\"$l1\"}"); rc=$?
  check $rc h5-armada-revokes-link "Armada X revoked ${l1: -12}" "$(printf '%s' "$out" | head -c 300)"
  out=$(amy_as R concord join "$l1"); rc=$?
  [[ $rc -ne 0 ]] && amy_err_has revoked
  check $? h6-amy-refuses-armada-revoked-link "amy R: $(printf '%s' "$out" | jq -r '.error // empty' 2>/dev/null) $(err_of | head -c 120)" "amy R joined through a revoked link (rc=$rc): $(printf '%s' "$out" | head -c 200)"
  l2=$(arm X link "{\"cid\":\"$H\"}" | jq -r '.url // empty')
  out=$(amy_as R concord join "$l2"); rc=$?
  check $rc h6b-amy-joins-fresh-armada-link "control: amy R joins through a live link" "$(err_of)"
  # A link takes CREATE_INVITE (CORD-04 §3): amy refuses a plain member, then P gets the role.
  # The Mods grant further down replaces it.
  out=$(amy_as P concord invite "$H"); rc=$?
  [[ $rc -ne 0 ]] && amy_err_has forbidden
  check $? h7b-amy-refuses-invite-without-role "amy P, a plain member: $(err_of | head -c 120)" "amy P minted a link without CREATE_INVITE (rc=$rc): $(printf '%s' "$out" | head -c 200)"
  arm X create-role "{\"cid\":\"$H\",\"name\":\"Inviters\",\"perms\":[\"CREATE_INVITE\"],\"grant\":\"${HEX[P]}\"}" >/dev/null || warn "Armada X could not grant P an Inviters role"
  amy_until P ".grants[]? | select(.member==\"${HEX[P]}\")" 10 concord roles "$H" >/dev/null || warn "amy P does not fold its Inviters grant"
  out=$(amy_as P concord invite "$H"); rc=$?
  l1=$(printf '%s' "$out" | jq -r '.url // .link // empty')
  [[ -n "$l1" ]] && amy_as P concord revoke "$H" "$l1" >/dev/null; rc=$?
  check $rc h7-amy-revokes-link "amy P minted and revoked ${l1: -12}" "invite: $(printf '%s' "$out" | head -c 200) $(err_of)"
  out=$(arm W join "{\"url\":\"$l1\"}"); rc=$?
  [[ $rc -ne 0 && "$(printf '%s' "$out" | jq -r '.error // empty')" != *"timed out"* ]]
  check $? h8-armada-refuses-amy-revoked-link "Armada W: $(printf '%s' "$out" | jq -r '.error // empty' 2>/dev/null | head -c 160)" "Armada W joined through a revoked link: $(printf '%s' "$out" | head -c 200)"
  l2=$(amy_as P concord invite "$H" | jq -r '.url // .link // empty')
  out=$(arm W join "{\"url\":\"$l2\"}"); rc=$?
  check $rc h8b-armada-joins-fresh-amy-link "control: Armada W joins through amy P's live link" "$(printf '%s' "$out" | head -c 300)"

  # --- unauthorized actions: a plain member's kick and hide, each side ignores the other's ---
  # amy R (no role) kicks Armada Y and hides Armada X's root, past amy's own check (--unchecked).
  out=$(amy_as R concord kick "$H" "${HEX[Y]}" --unchecked); local krc=$?
  out=$(amy_as R concord hide "$H" general "$xm" --unchecked); local hrc=$?
  out=$(arm X members "{\"cid\":\"$H\"}")
  printf '%s' "$out" | jq -e --arg y "${HEX[Y]}" '.members|index($y)' >/dev/null
  local still=$?
  sleep 4
  out=$(arm X members "{\"cid\":\"$H\"}")
  [[ $krc -eq 0 && $still -eq 0 ]] && printf '%s' "$out" | jq -e --arg y "${HEX[Y]}" '.members|index($y)' >/dev/null
  check $? h17-armada-ignores-unauthorized-amy-kick "amy R's Kick published, Armada X still lists Y" "kick rc=$krc ($(err_of | head -c 100)); members: $(printf '%s' "$out" | head -c 200)"
  out=$(arm X read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h1 armada root\"]}"); rc=$?
  [[ $hrc -eq 0 && $rc -eq 0 ]]
  check $? h18-armada-ignores-unauthorized-amy-hide "amy R's hide published, Armada X still shows the root" "hide rc=$hrc read rc=$rc: $(printf '%s' "$out" | head -c 200)"
  # Armada Y (no role) hides amy P's root through the message menu's Delete, which Armada does
  # not gate (useMessageActions.deleteMessage cites no Grant): amy and Armada X must keep it.
  arm Y delete "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$pm\"}" >/dev/null; rc=$?
  out=$(amy_until P '.messages|map(.content)|index("h3 amy root")' 3 concord read "$H" general); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? h19-amy-ignores-unauthorized-armada-hide "Armada Y's hide published, amy P still reads its message" "delete rc=$rc read rc=$rc2: $(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null | head -c 200)"
  out=$(arm X read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h3 amy root\"]}"); rc=$?
  check $rc h19b-armada-ignores-unauthorized-armada-hide "control: Armada X keeps it too" "$(printf '%s' "$out" | head -c 200)"
  out=$(arm Y kick "{\"cid\":\"$H\",\"target\":\"${HEX[P]}\"}"); rc=$?
  if [[ $rc -ne 0 ]]; then result h20-armada-refuses-unauthorized-kick pass "Armada Y's kick refused locally: $(printf '%s' "$out" | jq -r .error 2>/dev/null | head -c 120)"
  else
    out=$(amy_as P concord read "$H" general); rc=$?
    check $rc h20-armada-refuses-unauthorized-kick "Armada Y published a Kick of P; amy P ignores it and still reads" "amy P honored an unauthorized Kick: $(err_of | head -c 160)"
  fi

  # --- one-direction moderation, the other way round: amy as a Mods holder in Armada's
  # community kicks, hides, pins and unpins; Armada's owner hides amy's message and unreacts ---
  local mods; mods=$(arm X create-role "{\"cid\":\"$H\",\"name\":\"Mods\",\"perms\":[\"KICK\",\"MANAGE_MESSAGES\",\"PIN_MESSAGES\"],\"grant\":\"${HEX[P]}\"}" | jq -r '.role_id // empty')
  amy_until P ".grants[]? | select(.member==\"${HEX[P]}\" and (.roles | index(\"Mods\")))" 10 concord roles "$H" >/dev/null || warn "amy P does not fold its Mods grant"
  out=$(arm X members "{\"cid\":\"$H\",\"wait\":\"${HEX[R]}\"}"); rc=$?
  amy_as P concord kick "$H" "${HEX[R]}" >/dev/null; local krc=$?
  out=$(arm X members "{\"cid\":\"$H\",\"gone\":\"${HEX[R]}\"}"); rc2=$?
  [[ $rc -eq 0 && $krc -eq 0 && $rc2 -eq 0 ]]
  check $? h21-amy-kick-to-armada "Armada X listed R, then honors amy P's Kick (Mods ${mods:0:8})" "seen=$rc kick=$krc ($(err_of | head -c 120)) gone=$rc2"
  local ym; ym=$(arm Y send "{\"cid\":\"$H\",\"ch\":\"general\",\"text\":\"h22 armada member says\"}" | jq -r '.id // empty')
  out=$(arm X read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h22 armada member says\"]}"); local seen=$?
  out=$(amy_until P '.messages|map(.content)|index("h22 armada member says")' 10 concord read "$H" general)
  [[ -n "$ym" ]] || ym=$(msg_id "$out" "h22 armada member says")
  amy_as P concord hide "$H" general "$ym" >/dev/null; local hrc=$?
  out=$(arm X read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h1 armada root\"],\"absent\":[\"h22 armada member says\"]}"); rc=$?
  [[ $seen -eq 0 && $hrc -eq 0 && $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 ]]
  check $? h22-amy-moderator-hide-to-armada "Armada X saw Y's message, then drops it on amy P's hide" "seen=$seen hide=$hrc ($(err_of | head -c 100)) read=$rc leaked=$(printf '%s' "$out" | jq -c .leaked 2>/dev/null)"
  amy_as P concord pin "$H" general "$xm" >/dev/null; local prc=$?
  out=$(arm X pins "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":\"$xm\"}"); rc=$?
  [[ $prc -eq 0 && $rc -eq 0 ]]
  check $? h23-amy-pin-in-armada-community "Armada X shows amy P's pin of ${xm:0:12}" "pin rc=$prc ($(err_of | head -c 120)): $(printf '%s' "$out" | head -c 200)"
  [[ $prc -eq 0 && $rc -eq 0 ]] && amy_as P concord unpin "$H" general "$xm" >/dev/null; local urc=$?
  out=$(arm X pins "{\"cid\":\"$H\",\"ch\":\"general\",\"gone\":\"$xm\"}"); rc=$?
  [[ $prc -eq 0 && $urc -eq 0 && $rc -eq 0 ]]
  check $? h24-amy-unpin-to-armada "Armada X drops the pin after amy P's unpin" "pin=$prc unpin=$urc ($(err_of | head -c 100)): $(printf '%s' "$out" | head -c 200)"
  local doomed; doomed=$(amy_as P concord send "$H" general "h25 amy writes this" | jq -r '.rumor_id // empty')
  arm X read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h25 amy writes this\"]}" >/dev/null; seen=$?
  arm X delete "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$doomed\"}" >/dev/null
  out=$(amy_until P '(.messages|map(.content)) as $m | ($m|index("h25 amy writes this")|not) and ($m|index("h1 armada root"))' 10 concord read "$H" general); rc=$?
  [[ $seen -eq 0 && $rc -eq 0 ]]
  check $? h25-armada-moderator-hide-to-amy "amy P drops its own message on Armada X's moderator hide" "seen=$seen: $(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null | head -c 200)"
  arm Y react "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$pm\",\"emoji\":\"🌊\"}" >/dev/null
  out=$(amy_until P "[.messages[]|select(.event_id==\"$pm\")|.reactions[\"🌊\"] // 0][0] == 1" 10 concord read "$H" general); seen=$?
  arm Y unreact "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$pm\",\"emoji\":\"🌊\"}" >/dev/null; rc=$?
  out=$(amy_until P "[.messages[]|select(.event_id==\"$pm\")|.reactions[\"🌊\"] // 0][0] == 0" 10 concord read "$H" general); rc2=$?
  [[ $seen -eq 0 && $rc -eq 0 && $rc2 -eq 0 ]]
  check $? h26-armada-unreact-to-amy "amy P tallied Armada Y's 🌊, then drops it" "seen=$seen unreact=$rc gone=$rc2: $(printf '%s' "$out" | jq -c "[.messages[]?|select(.event_id==\"$pm\")|.reactions][0]" 2>/dev/null)"
  # --- leaving, both directions, seen first in the other side's member list ---
  out=$(arm X members "{\"cid\":\"$H\",\"wait\":\"${HEX[Q]}\"}"); rc=$?
  amy_as Q concord leave "$H" >/dev/null; local lrc=$?
  out=$(arm X members "{\"cid\":\"$H\",\"gone\":\"${HEX[Q]}\"}"); rc2=$?
  [[ $rc -eq 0 && $lrc -eq 0 && $rc2 -eq 0 ]]
  check $? h9-amy-leave-to-armada "Armada X listed Q, then dropped Q ($(printf '%s' "$out" | jq -r '.members|length' 2>/dev/null) left)" "seen=$rc leave=$lrc gone=$rc2 $(err_of | head -c 100)"
  out=$(amy_until P ".members|index(\"${HEX[W]}\")" 10 concord members "$H"); rc=$?
  local wl; wl=$(arm W leave "{\"cid\":\"$H\"}"); lrc=$?
  if [[ $lrc -eq 0 && "$(printf '%s' "$wl" | jq -r .published)" == false ]]; then
    # Nothing for amy to read: Armada's leave tombstones the community locally first, then fires the
    # Guestbook Leave in the background (useCommunityActions.leave), and none reached the relay.
    result h10-armada-leave-to-amy gap "Armada-side: Armada W left (locally) but no Guestbook Leave reached the relay within 20 s (useCommunityActions.leave → useGuestbookPublisher after removeCommunityLocally), so amy P still lists W"
  else
    out=$(amy_until P ".members|index(\"${HEX[W]}\")|not" 10 concord members "$H"); rc2=$?
    [[ $rc -eq 0 && $lrc -eq 0 && $rc2 -eq 0 ]]
    check $? h10-armada-leave-to-amy "amy P listed W, then reads W's Leave: $(printf '%s' "$out" | jq -c "[.guestbook[]?|select(.member==\"${HEX[W]}\")|.action]" 2>/dev/null)" "seen=$rc leave=$lrc (Leave on the relay: $(printf '%s' "$wl" | jq -r .published 2>/dev/null)) gone=$rc2: amy P's Guestbook for W $(printf '%s' "$out" | jq -c "[.guestbook[]?|select(.member==\"${HEX[W]}\")|.action]" 2>/dev/null)"
  fi

  # --- one account on both clients (amy Z and Armada Z share a key) ---
  arm X dm-invite "{\"cid\":\"$H\",\"to\":\"${HEX[Z]}\"}" >/dev/null
  arm Z invites "{\"wait\":\"$H\"}" >/dev/null && arm Z accept "{\"cid\":\"$H\"}" >/dev/null; rc=$?
  check $rc h11-armada-z-accepts "Armada Z (amy Z's key) joined H" "$(arm Z invites | head -c 200)"
  out=$(amy_until Z ".imported // .communities // . | tostring | test(\"$H\")" 10 concord import); rc=$?
  amy_as Z concord list | jq -e --arg h "$H" 'tostring|test($h)' >/dev/null && [[ $rc -eq 0 ]]
  check $? h12-amy-imports-armada-community-list "amy Z imports H from the kind 33302 list Armada Z wrote" "import: $(printf '%s' "$out" | head -c 200) $(err_of)"
  out=$(amy_until Z '.messages|map(.content)|index("h1 armada root")' 6 concord read "$H" general); rc=$?
  check $rc h12b-amy-reads-through-imported-entry "amy Z reads H's history from the imported keys" "$(printf '%s' "$out" | head -c 200) $(err_of)"
  # The other way: a community amy Z made, published in amy Z's kind 33302 list, shows in Armada Z's.
  local zc; zc=$(amy_as Z concord create --name "Z Den" --relay "$RELAY_URL" | jq -r '.community_id // empty')
  out=$(amy_as Z concord publish-list); rc=$?
  local zl=""
  for _ in $(seq 12); do
    zl=$(arm Z list | jq -c '[.entries[]?.community_id]')
    [[ "$zl" == *"$zc"* && "$zl" == *"$H"* ]] && break
    sleep 3
  done
  [[ $rc -eq 0 && -n "$zc" && "$zl" == *"$zc"* && "$zl" == *"$H"* ]]
  check $? h12c-amy-writes-community-list "Armada Z lists amy Z's 'Z Den' ${zc:0:12} beside H after amy's publish-list ($(printf '%s' "$out" | jq -c '{entries}' 2>/dev/null))" "publish-list rc=$rc ($(err_of)): Armada Z lists $zl"

  # --- a Locked channel (CORD-03 §1): @everyone denied posting; the owner posts as a writer ---
  out=$(arm X create-channel "{\"cid\":\"$H\",\"name\":\"announcements\"}"); rc=$?
  local ann; ann=$(printf '%s' "$out" | jq -r '.channel_id // empty')
  out=$(arm X lock "{\"cid\":\"$H\",\"ch\":\"announcements\"}"); rc=$?
  check $rc h13-armada-locks-channel "announcements ${ann:0:12} locked for @everyone" "$(printf '%s' "$out" | head -c 300)"
  out=$(arm X send "{\"cid\":\"$H\",\"ch\":\"announcements\",\"text\":\"h14 locked announcement\"}"); rc=$?
  check $rc h14-armada-posts-locked "Armada X (owner) posts at the writer address" "$(printf '%s' "$out" | head -c 300)"
  out=$(amy_until P '.messages|map(.content)|index("h14 locked announcement")' 8 concord read "$H" "$ann"); rc=$?
  if [[ $rc -eq 0 ]]; then result h15-amy-reads-locked-channel pass "amy P reads the writer-address post"
  else result h15-amy-reads-locked-channel fail "amy P does not read the writer-address post: $(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null | head -c 200) $(err_of | head -c 100)"; fi
  # --unchecked: amy publishes anyway, so Armada's own read gate is what is tested here.
  out=$(amy_as P concord send "$H" "$ann" "h16 amy in the locked channel" --unchecked); rc=$?
  local sent=$rc
  out=$(arm Y read "{\"cid\":\"$H\",\"ch\":\"announcements\",\"wait\":[\"h14 locked announcement\"],\"absent\":[\"h16 amy in the locked channel\"]}"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 ]]
  check $? h16-amy-post-in-locked-channel-unseen "amy P's post (amy send rc=$sent) never shows on Armada Y, which shows the writer's" "$(printf '%s' "$out" | head -c 300)"
  out=$(amy_as P concord read "$H" "$ann")
  ! printf '%s' "$out" | jq -e '.messages|map(.content)|index("h16 amy in the locked channel")' >/dev/null 2>&1
  local h16c=$?
  check $h16c h16c-amy-drops-non-writer-post "amy P's own read drops its unchecked post at the read address (CORD-03 §1)" "amy P shows it: $(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null | head -c 200)"
  out=$(amy_as P concord send "$H" "$ann" "h16b amy refused"); rc=$?
  [[ $rc -ne 0 ]] && grep -q not_writer "$LAST_ERR"
  check $? h16b-amy-refuses-locked-post "amy refuses to post where it is no writer: $(err_of | head -c 120)" "amy send rc=$rc: $(printf '%s' "$out" | head -c 200) $(err_of)"


  # --- disappearing messages: a short timer, the NIP-40 tag on both sides, then the expiry ---
  arm X timer "{\"cid\":\"$H\",\"seconds\":45}" >/dev/null; rc=$?
  amy_until P '.message_expiration == 45 or .metadata.message_expiration == 45 or (tostring|test("\"message_expiration\":45"))' 10 concord channels "$H" >/dev/null || warn "amy P does not fold the 45s timer"
  local t0; t0=$(date +%s)
  arm X send "{\"cid\":\"$H\",\"ch\":\"general\",\"text\":\"h27 gone in 45s\"}" >/dev/null
  amy_as P concord send "$H" general "h27 amy gone in 45s" >/dev/null
  out=$(amy_until P '(.messages|map(.content)) as $m | ($m|index("h27 gone in 45s")) and ($m|index("h27 amy gone in 45s"))' 10 concord read "$H" general); rc=$?
  local ae; ae=$(printf '%s' "$out" | jq -r '[.messages[]|select(.content=="h27 gone in 45s")|.expires_at][0] // empty')
  local pe; pe=$(printf '%s' "$out" | jq -r '[.messages[]|select(.content=="h27 amy gone in 45s")|.expires_at][0] // empty')
  out=$(arm Y read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h27 gone in 45s\",\"h27 amy gone in 45s\"]}"); rc2=$?
  local ye; ye=$(printf '%s' "$out" | jq -r '[.messages[]|select(.content=="h27 amy gone in 45s")|.expiration][0] // empty')
  # Each side stamps created_at + 45 (a few seconds of clock between them allowed).
  [[ $rc -eq 0 && $rc2 -eq 0 && -n "$ae" && -n "$pe" && -n "$ye" ]] && (( ae >= t0 + 40 && ae <= t0 + 60 && pe >= t0 + 40 && pe <= t0 + 60 && ye == pe ))
  check $? h27-expiration-tags-both-ways "Armada's message expires at +$((ae - t0))s, amy's at +$((pe - t0))s (Armada reads $ye)" "amy read rc=$rc Armada read rc=$rc2: Armada=$ae amy=$pe Armada-sees-amy=$ye t0=$t0"
  local wait=$(( t0 + 50 - $(date +%s) )); (( wait > 0 )) && sleep "$wait"
  out=$(amy_until P '(.messages|map(.content)) as $m | ($m|index("h27 gone in 45s")|not) and ($m|index("h27 amy gone in 45s")|not) and ($m|index("h1 armada root"))' 6 concord read "$H" general); rc=$?
  check $rc h28-amy-drops-expired "amy P no longer shows either expired message" "$(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null | head -c 300)"
  # Armada re-folds a timeline on new rows (and on a held future message coming due), not on
  # an expiry: a later message is what makes the expired ones leave its screen.
  amy_as P concord send "$H" general "h29 after the expiry" >/dev/null
  out=$(arm Y read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"h29 after the expiry\"],\"absent\":[\"h27 gone in 45s\",\"h27 amy gone in 45s\"]}"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 ]]
  check $? h29-armada-drops-expired "Armada Y no longer shows either expired message (once a later one re-folds it)" "$(printf '%s' "$out" | jq -c '.leaked // .error' 2>/dev/null)"

  # --- Tenure (CORD-04 §9): banning a staffer who made a Channel keeps the Channel standing ---
  # amy owns a Roles v2 community; Armada X, a Mod, makes #x-annex; amy bans X, writing X's Tenure.
  local T U mod names
  T=$(amy_as P concord create --name "Tenure Hall" --relay "$RELAY_URL" --roles-v2 | jq -r '.community_id // empty')
  url=$(amy_as P concord invite "$T" | jq -r '.url // empty')
  arm X join "{\"url\":\"$url\"}" >/dev/null || warn "Armada X could not join T"
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join T"
  mod=$(amy_as P concord role "$T" Mod 1 MANAGE_CHANNELS MANAGE_ROLES | jq -r '.role_id // empty')
  amy_as P concord grant "$T" "${HEX[X]}" "$mod" >/dev/null || warn "grant Mod → X: $(err_of)"
  arm X roles "{\"cid\":\"$T\",\"waitGrant\":\"${HEX[X]}\"}" >/dev/null || warn "Armada X never saw its Mod grant"
  out=$(arm X create-channel "{\"cid\":\"$T\",\"name\":\"x-annex\"}"); rc=$?
  out=$(amy_until P '.channels|map(.name)|index("x-annex")' 10 concord channels "$T"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? h30-armada-mod-channel-in-amy-community "Armada X (Mod) made #x-annex; amy P lists it" "x-annex: rc=$rc, amy P lists $(printf '%s' "$out" | jq -c '[.channels[]?.name]' 2>/dev/null) $(err_of)"
  out=$(amy_as P concord ban "$T" "${HEX[X]}"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.tenure')" == true ]]
  check $? h31-amy-ban-writes-tenure "amy P banned X with X's Tenure first" "$(printf '%s' "$out" | jq -c '{banned,tenure,roles_stripped,error}' 2>/dev/null) $(err_of)"
  arm Y roles "{\"cid\":\"$T\",\"waitBanned\":\"${HEX[X]}\"}" >/dev/null || warn "Armada Y never saw X's ban"
  out=$(arm Y channels "{\"cid\":\"$T\",\"wait\":[\"x-annex\"]}"); rc=$?
  names=$(amy_as P concord channels "$T" | jq -c '[.channels[]?.name]|sort')
  [[ $rc -eq 0 && "$names" == *x-annex* ]]
  check $? h32-armada-keeps-banned-mods-channel "Armada Y and amy P still list #x-annex after X's ban (amy P: $names)" "Armada Y: $(printf '%s' "$out" | jq -c '[.channels[]?.name] // .error' 2>/dev/null); amy P: $names"
  # The mirror: Armada X owns U; amy P, a Mod, makes #p-annex; Armada X bans P.
  U=$(arm X create '{"name":"Armada Tenure"}' | jq -r '.communityId // empty')
  url=$(arm X link "{\"cid\":\"$U\"}" | jq -r '.url // empty')
  amy_as P concord join "$url" >/dev/null || warn "amy P could not join U: $(err_of)"
  amy_as Q concord join "$url" >/dev/null || warn "amy Q could not join U: $(err_of)"
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join U"
  arm X members "{\"cid\":\"$U\",\"wait\":\"${HEX[P]}\"}" >/dev/null || warn "Armada X does not list amy P in U"
  arm X create-role "{\"cid\":\"$U\",\"name\":\"Mod\",\"perms\":[\"MANAGE_CHANNELS\"],\"grant\":\"${HEX[P]}\"}" >/dev/null || warn "Armada X could not grant P a Mod role"
  out=""; rc=1
  for _ in $(seq 10); do out=$(amy_as P concord channel create "$U" p-annex) && { rc=0; break; }; sleep 3; done
  arm Y channels "{\"cid\":\"$U\",\"wait\":[\"p-annex\"]}" >/dev/null; rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? h33-amy-mod-channel-in-armada-community "amy P (Mod) made #p-annex; Armada Y lists it" "amy P create rc=$rc: $(printf '%s' "$out" | head -c 200) $(err_of); Armada Y rc=$rc2"
  out=$(arm X ban "{\"cid\":\"$U\",\"target\":\"${HEX[P]}\"}"); rc=$?
  local tenures; tenures=$(arm X editions "{\"cid\":\"$U\",\"vsk\":\"16\"}" | jq -r '.editions|length' 2>/dev/null)
  check $rc h34-armada-bans-amy-mod "phases $(printf '%s' "$out" | jq -c .phases 2>/dev/null); Armada wrote ${tenures:-?} Tenure edition(s)" "$(printf '%s' "$out" | head -c 300)"
  amy_as Q concord rekey "$U" >/dev/null
  out=$(amy_until Q ".banned | index(\"${HEX[P]}\")" 10 concord roles "$U") || warn "amy Q never folded P's ban"
  names=$(amy_as Q concord channels "$U" | jq -c '[.channels[]?.name]|sort')
  out=$(arm Y channels "{\"cid\":\"$U\",\"wait\":[\"p-annex\"]}"); rc=$?
  [[ $rc -eq 0 && "$names" == *p-annex* ]]
  check $? h35-amy-keeps-banned-mods-channel "amy Q and Armada Y still list #p-annex after P's ban (amy Q: $names)" "amy Q: $names $(err_of); Armada Y: $(printf '%s' "$out" | jq -c '[.channels[]?.name] // .error' 2>/dev/null)"

  # --- what Armada does that amy (quartz + commons) has no path for: recorded, not run ---
  # Timeouts and Nicknames themselves run both ways in scenario l; one reader rule is still amy's gap.
  result h40-timeout-collapse gap "amy's concord read shows a timed-out member's posts inside the Timeout's window (CORD-04 §8 collapses them; Armada does): amy refuses its own posts while timed out (l4) but folds no collapse into read"
  result h42-community-pause gap "Armada-only: a community pause rides vsk 12, which the spec reserves (examples.md §6: 5 and 12 are reserved), so amy writes no wire format for it; Armada collapses posts during one, amy shows them"
  result h44-polls-calendar-zaps gap "Armada-only: polls (1068/1018), calendar events (31922/31923/31925) and channel zaps on the Chat Plane are in no CORD document; amy reads them as unknown kinds"
  result h45-approval-gate gap "Armada-only: the welcome Channel approval gate (useApprovalGate) is in no CORD document"
}

# =============================================================================
# i. round-2 gaps, in fresh communities: encrypted media, metadata/channel/category edits
#    with unknown fields kept, role edits + Tenure, role deletes, the role-revoke cut,
#    sealed pins, wrap-owner scrubs, Guestbook snapshots on a Refounding
# =============================================================================
scenario_i() {
  banner "i. media, edits, categories, roles, scrubs, snapshots (fresh communities)"
  local out rc rc2 url I J
  I=$(arm X create '{"name":"Armada Isle"}' | jq -r '.communityId // empty')
  [[ -n "$I" ]] || { result i0 fail "Armada X could not create I"; return; }
  url=$(arm X link "{\"cid\":\"$I\"}" | jq -r '.url // empty')
  amy_as P concord join "$url" >/dev/null || warn "amy P could not join I: $(err_of)"
  amy_as Q concord join "$url" >/dev/null || warn "amy Q could not join I: $(err_of)"
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join I"
  arm X members "{\"cid\":\"$I\",\"wait\":\"${HEX[P]}\"}" >/dev/null || warn "Armada X does not list amy P in I"
  # amy P runs the community's structure: a Role with the bits the edits below need.
  out=$(arm X create-role "{\"cid\":\"$I\",\"name\":\"Stewards\",\"perms\":[\"MANAGE_METADATA\",\"MANAGE_CHANNELS\",\"MANAGE_ROLES\",\"KICK\",\"PIN_MESSAGES\",\"MANAGE_MESSAGES\"],\"grant\":\"${HEX[P]}\"}")
  amy_until P ".grants[]? | select(.member==\"${HEX[P]}\")" 10 concord roles "$I" >/dev/null || warn "amy P never folded its Stewards grant"

  # --- encrypted media (CORD-03 §3 / NIP-92 imeta, AES-256-GCM) both ways ---
  local blob="$STATE_DIR/i1.png" b64 got
  head -c 3000 /dev/urandom >"$blob"; b64=$(base64 -w0 "$blob")
  out=$(amy_as P concord send "$I" general "i1 amy attachment" --file "$blob" --server "$BLOSSOM_URL" --mime image/png); rc=$?
  local am; am=$(printf '%s' "$out" | jq -r '.rumor_id // empty')
  got=$(arm Y fetch-media "{\"cid\":\"$I\",\"ch\":\"general\",\"target\":\"$am\"}"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 && "$(printf '%s' "$got" | jq -r .b64)" == "$b64" ]]
  check $? i1-amy-media-to-armada "Armada Y decrypts amy P's attachment ($(printf '%s' "$got" | jq -c '{m,ox: .ox[0:12]}' 2>/dev/null)), bytes equal, ox verified" "amy send rc=$rc ($(err_of | head -c 150)) $(printf '%s' "$out" | jq -c .attachment 2>/dev/null); Armada: $(printf '%s' "$got" | head -c 300)"
  head -c 2500 /dev/urandom >"$blob.2"; b64=$(base64 -w0 "$blob.2")
  out=$(arm X send-file "{\"cid\":\"$I\",\"ch\":\"general\",\"b64\":\"$b64\",\"name\":\"i2.png\",\"mime\":\"image/png\",\"server\":\"$BLOSSOM_URL\",\"text\":\"i2 armada attachment\"}"); rc=$?
  local xm; xm=$(printf '%s' "$out" | jq -r '.id // empty')
  local pr; pr=$(amy_until P "[.messages[]|select(.event_id==\"$xm\" or .id==\"$xm\")|.attachments[]?|select(.algo==\"aes-gcm\")]|length > 0" 10 concord read "$I" general)
  out=$(amy_as P concord media "$I" general "$xm" --out "$STATE_DIR/i2.out"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]] && cmp -s "$blob.2" "$STATE_DIR/i2.out"
  check $? i2-armada-media-to-amy "amy P decrypts Armada X's attachment ($(printf '%s' "$out" | jq -c '{m,size,verified}' 2>/dev/null)), bytes equal" "Armada send-file rc=$rc; amy media rc=$rc2 ($(err_of | head -c 150)); amy sees $(printf '%s' "$pr" | jq -c "[.messages[]?|select(.event_id==\"$xm\")|.attachments][0]" 2>/dev/null)"

  # --- community metadata both ways; Armada's av_brokers survives amy's edit (CORD-02 §6) ---
  arm X metadata "{\"cid\":\"$I\",\"description\":\"isle of tests\",\"av_brokers\":[\"https://broker.concord-interop.test\"]}" >/dev/null
  amy_until P '.description == "isle of tests"' 10 concord channels "$I" >/dev/null || warn "amy P never folded Armada's description"
  out=$(amy_as P concord metadata "$I" --name "Isle Renamed" --description "renamed by amy"); rc=$?
  local seen=""
  for _ in $(seq 12); do
    seen=$(arm Y channels "{\"cid\":\"$I\"}" | jq -c '.metadata|{name,description}')
    [[ "$seen" == '{"name":"Isle Renamed","description":"renamed by amy"}' ]] && break
    sleep 2
  done
  [[ $rc -eq 0 && "$seen" == '{"name":"Isle Renamed","description":"renamed by amy"}' ]]
  check $? i3-amy-metadata-to-armada "Armada Y folds amy P's rename $seen" "amy metadata rc=$rc ($(err_of)); Armada Y: $seen"
  local kept; kept=$(arm Y editions "{\"cid\":\"$I\",\"vsk\":\"0\"}" | jq -r '[.editions[]|select(.content|test("Isle Renamed"))|.content][0] // empty')
  printf '%s' "$kept" | jq -e '.av_brokers == ["https://broker.concord-interop.test"]' >/dev/null 2>&1
  check $? i4-amy-metadata-keeps-unknown-fields "amy's edition still carries Armada's av_brokers: $(printf '%s' "$kept" | jq -c '{name,av_brokers}' 2>/dev/null)" "amy's metadata edition: ${kept:0:300}"
  arm X metadata "{\"cid\":\"$I\",\"name\":\"Isle Again\"}" >/dev/null
  out=$(amy_until P '.name == "Isle Again" and .description == "renamed by amy"' 10 concord channels "$I"); rc=$?
  check $rc i5-armada-metadata-to-amy "amy P folds Armada X's rename, keeps the description" "amy: $(printf '%s' "$out" | jq -c '{name,description}' 2>/dev/null)"

  # --- channel rename / topic kept / delete, both ways ---
  arm X create-channel "{\"cid\":\"$I\",\"name\":\"lounge\"}" >/dev/null
  arm X topic "{\"cid\":\"$I\",\"ch\":\"lounge\",\"topic\":\"tea and charts\"}" >/dev/null
  amy_until P '.channels|map(.name)|index("lounge")' 10 concord channels "$I" >/dev/null
  out=$(amy_as P concord channel rename "$I" lounge parlor); rc=$?
  out=$(arm Y channels "{\"cid\":\"$I\",\"wait\":[\"parlor\"]}"); rc2=$?
  local topic; topic=$(printf '%s' "$out" | jq -r '.channels[]|select(.name=="parlor")|.topic')
  [[ $rc -eq 0 && $rc2 -eq 0 && "$topic" == "tea and charts" ]]
  check $? i6-amy-channel-rename-to-armada "Armada Y lists #parlor, topic '$topic' kept across amy's edit" "amy rename rc=$rc ($(err_of)); Armada Y rc=$rc2 topic='$topic': $(printf '%s' "$out" | jq -c '[.channels[]?|{name,topic}]' 2>/dev/null)"
  arm X rename-channel "{\"cid\":\"$I\",\"ch\":\"parlor\",\"name\":\"salon\"}" >/dev/null
  out=$(amy_until P '.channels|map(.name)|index("salon")' 10 concord channels "$I"); rc=$?
  check $rc i7-armada-channel-rename-to-amy "amy P lists #salon" "amy: $(printf '%s' "$out" | jq -c '[.channels[]?.name]' 2>/dev/null)"

  # --- categories (CORD-03 §4), both ways: create, file, rename, delete ---
  out=$(amy_as P concord category create "$I" Voice); rc=$?
  local vc; vc=$(printf '%s' "$out" | jq -r '.category_id // empty')
  amy_as P concord channel move "$I" salon Voice >/dev/null; rc2=$?
  local filed=""
  for _ in $(seq 12); do
    out=$(arm Y channels "{\"cid\":\"$I\"}")
    filed=$(printf '%s' "$out" | jq -r --arg v "$vc" '[.channels[]|select(.name=="salon" and .category==$v)]|length')
    [[ "$filed" == 1 ]] && break
    sleep 2
  done
  [[ $rc -eq 0 && $rc2 -eq 0 && -n "$vc" && "$filed" == 1 ]] && printf '%s' "$out" | jq -e --arg v "$vc" '.categories|map(select(.id==$v and .name=="Voice"))|length == 1' >/dev/null
  check $? i8-amy-category-to-armada "Armada Y files #salon under amy's 'Voice' ${vc:0:12}" "create rc=$rc move rc=$rc2 ($(err_of)); Armada Y: $(printf '%s' "$out" | jq -c '{categories, ch: [.channels[]?|{name,category}]}' 2>/dev/null | head -c 300)"
  out=$(arm X create-category "{\"cid\":\"$I\",\"name\":\"Text\"}"); rc=$?
  local tc; tc=$(printf '%s' "$out" | jq -r '.category_id // empty')
  arm X file-channel "{\"cid\":\"$I\",\"ch\":\"general\",\"category\":\"$tc\"}" >/dev/null
  out=$(amy_until P "[.channels[]|select(.name==\"general\" and .category==\"$tc\" and .category_name==\"Text\")]|length == 1" 10 concord channels "$I"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? i9-armada-category-to-amy "amy P files #general under Armada's 'Text' ${tc:0:12} (sidebar order $(printf '%s' "$out" | jq -c '[.channels[]?|.category_name // "-"]' 2>/dev/null))" "Armada rc=$rc; amy: $(printf '%s' "$out" | jq -c '{categories, ch: [.channels[]?|{name,category}]}' 2>/dev/null | head -c 300)"
  arm X rename-category "{\"cid\":\"$I\",\"id\":\"$vc\",\"name\":\"Voices\"}" >/dev/null
  out=$(amy_until P "[.categories[]|select(.id==\"$vc\" and .name==\"Voices\")]|length == 1" 10 concord channels "$I"); rc=$?
  check $rc i10-armada-category-rename-to-amy "amy P shows amy's category renamed 'Voices' by Armada" "amy: $(printf '%s' "$out" | jq -c .categories 2>/dev/null)"
  out=$(amy_as P concord category delete "$I" Text); rc=$?
  local gone=""
  for _ in $(seq 12); do
    out=$(arm Y channels "{\"cid\":\"$I\"}")
    gone=$(printf '%s' "$out" | jq -r --arg t "$tc" '((.categories|map(.id)|index($t)) == null) and ([.channels[]|select(.name=="general")|.category][0] == null)')
    [[ "$gone" == true ]] && break
    sleep 2
  done
  [[ $rc -eq 0 && "$gone" == true ]]
  check $? i11-amy-category-delete-to-armada "Armada Y drops 'Text' and unfiles #general" "amy delete rc=$rc ($(err_of)); Armada Y: $(printf '%s' "$out" | jq -c '{categories, ch: [.channels[]?|{name,category}]}' 2>/dev/null | head -c 300)"
  out=$(amy_as P concord channel delete "$I" salon); rc=$?
  arm Y channels "{\"cid\":\"$I\",\"gone\":[\"salon\"]}" >/dev/null; rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? i12-amy-channel-delete-to-armada "Armada Y drops #salon after amy's delete" "amy rc=$rc ($(err_of)); Armada Y rc=$rc2"
  arm X create-channel "{\"cid\":\"$I\",\"name\":\"scratch\"}" >/dev/null
  amy_until P '.channels|map(.name)|index("scratch")' 10 concord channels "$I" >/dev/null
  arm X delete-channel "{\"cid\":\"$I\",\"ch\":\"scratch\"}" >/dev/null
  out=$(amy_until P '.channels|map(.name)|index("scratch")|not' 10 concord channels "$I"); rc=$?
  check $rc i13-armada-channel-delete-to-amy "amy P drops #scratch after Armada's delete" "amy: $(printf '%s' "$out" | jq -c '[.channels[]?.name]' 2>/dev/null)"

  # --- role edits with Tenure (CORD-04 §9) and role deletes, both ways ---
  # Q makes a Channel under the Role, so the edit that takes MANAGE_CHANNELS owes Q's Tenure.
  out=$(amy_as P concord role "$I" Scouts 2 MANAGE_CHANNELS KICK); rc=$?
  local scouts; scouts=$(printf '%s' "$out" | jq -r '.role_id // empty')
  amy_as P concord grant "$I" "${HEX[Q]}" "$scouts" >/dev/null || warn "grant Scouts → Q: $(err_of)"
  arm Y roles "{\"cid\":\"$I\",\"waitGrant\":\"${HEX[Q]}\"}" >/dev/null
  for _ in $(seq 8); do amy_as Q concord channel create "$I" q-post >/dev/null && break; sleep 3; done
  arm Y channels "{\"cid\":\"$I\",\"wait\":[\"q-post\"]}" >/dev/null || warn "Armada Y never listed #q-post"
  local t0; t0=$(arm Y editions "{\"cid\":\"$I\",\"vsk\":\"16\"}" | jq -r '.editions|length')
  out=$(amy_as P concord role "$I" Scouts 2 KICK --id "$scouts"); rc=$?
  local ten; ten=$(printf '%s' "$out" | jq -r '.tenures // 0')
  seen=""
  for _ in $(seq 12); do
    seen=$(arm Y roles "{\"cid\":\"$I\"}" | jq -c '[.roles[]|select(.name=="Scouts")|.permissions][0]')
    [[ "$seen" == '["KICK"]' ]] && break
    sleep 2
  done
  local t1; t1=$(arm Y editions "{\"cid\":\"$I\",\"vsk\":\"16\"}" | jq -r '.editions|length')
  local qpost; qpost=$(arm Y channels "{\"cid\":\"$I\"}" | jq -r '.channels|map(.name)|index("q-post") != null')
  [[ $rc -eq 0 && "$seen" == '["KICK"]' && "$ten" -ge 1 && "$t1" -gt "$t0" && "$qpost" == true ]]
  check $? i14-amy-role-edit-writes-tenure "amy P took MANAGE_CHANNELS from Scouts with $ten Tenure edition(s) first (Armada sees vsk-16 $t0 → $t1); Armada Y folds $seen and still lists Q's #q-post" "amy edit rc=$rc tenures=$ten ($(err_of)); Armada Y Scouts=$seen vsk16 $t0→$t1 q-post=$qpost"
  out=$(amy_as P concord role "$I" --delete "$scouts"); rc=$?
  seen=""
  for _ in $(seq 12); do
    seen=$(arm Y roles "{\"cid\":\"$I\"}" | jq -r '[.roles[]|select(.name=="Scouts")]|length')
    [[ "$seen" == 0 ]] && break
    sleep 2
  done
  [[ $rc -eq 0 && "$seen" == 0 ]]
  check $? i15-amy-role-delete-to-armada "Armada Y no longer folds Scouts" "amy delete rc=$rc ($(err_of)); Armada Y still has $seen"
  out=$(arm X create-role "{\"cid\":\"$I\",\"name\":\"Wardens\",\"perms\":[\"KICK\",\"MANAGE_CHANNELS\"],\"grant\":\"${HEX[Q]}\"}")
  local wardens; wardens=$(printf '%s' "$out" | jq -r '.role_id // empty')
  amy_until P "[.roles[]|select(.name==\"Wardens\")]|length == 1" 10 concord roles "$I" >/dev/null
  for _ in $(seq 8); do amy_as Q concord channel create "$I" w-post >/dev/null && break; sleep 3; done
  arm X channels "{\"cid\":\"$I\",\"wait\":[\"w-post\"]}" >/dev/null || warn "Armada X never listed #w-post"
  t0=$(arm X editions "{\"cid\":\"$I\",\"vsk\":\"16\"}" | jq -r '.editions|length')
  out=$(arm X edit-role "{\"cid\":\"$I\",\"role\":\"$wardens\",\"perms\":[\"KICK\"]}"); rc=$?
  local wb; wb=$(arm X roles "{\"cid\":\"$I\"}" | jq -r '.roles[]|select(.name=="Wardens")|.bits')
  out=$(amy_until P "[.roles[]|select(.name==\"Wardens\")|.permissions|tostring][0] == \"$wb\"" 10 concord roles "$I"); rc2=$?
  t1=$(arm X editions "{\"cid\":\"$I\",\"vsk\":\"16\"}" | jq -r '.editions|length')
  local wpost; wpost=$(amy_as P concord channels "$I" | jq -r '.channels|map(.name)|index("w-post") != null')
  [[ $rc -eq 0 && $rc2 -eq 0 && "$t1" -gt "$t0" && "$wpost" == true && "$(arm X roles "{\"cid\":\"$I\"}" | jq -c '[.roles[]|select(.name=="Wardens")|.permissions][0]')" == '["KICK"]' ]]
  check $? i16-armada-role-edit-to-amy "amy P folds Armada's reduced Wardens $(printf '%s' "$out" | jq -c '[.roles[]|select(.name=="Wardens")|{permissions}][0]' 2>/dev/null), Armada's Tenure editions $t0 → $t1, and still lists Q's #w-post" "Armada edit rc=$rc tenure $t0→$t1 w-post=$wpost: amy $(printf '%s' "$out" | jq -c '[.roles[]?|{name,permissions}]' 2>/dev/null | head -c 300)"
  arm X delete-role "{\"cid\":\"$I\",\"role\":\"$wardens\"}" >/dev/null; rc=$?
  out=$(amy_until P '[.roles[]|select(.name=="Wardens")]|length == 0' 10 concord roles "$I"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? i17-armada-role-delete-to-amy "amy P no longer folds Wardens" "Armada rc=$rc; amy: $(printf '%s' "$out" | jq -c '[.roles[]?.name]' 2>/dev/null)"

  # --- wrap-owner scrubs (CORD-01 Deletions): the deleter retires its own wraps on the relay ---
  out=$(amy_as P concord send "$I" general "i18 amy doomed"); local dw; dw=$(printf '%s' "$out" | jq -r '.event_id // empty'); local dr; dr=$(printf '%s' "$out" | jq -r '.rumor_id // empty')
  arm Y read "{\"cid\":\"$I\",\"ch\":\"general\",\"wait\":[\"i18 amy doomed\"]}" >/dev/null
  out=$(amy_as P concord delete "$I" general "$dr"); rc=$?
  local sc; sc=$(printf '%s' "$out" | jq -c '{wraps_scrubbed, scrubbed_by_owner, scrubbed_by_plane, delete_expiration}' 2>/dev/null)
  got=$(arm Y wraps "{\"ids\":[\"$dw\"]}")
  local rd; rd=$(arm Y read "{\"cid\":\"$I\",\"ch\":\"general\",\"wait\":[\"i2 armada attachment\"],\"absent\":[\"i18 amy doomed\"]}")
  [[ $rc -eq 0 && "$(printf '%s' "$got" | jq -r '.present|length')" == 0 && "$(printf '%s' "$rd" | jq -r '.leaked|length')" == 0 ]]
  check $? i18-amy-delete-scrubs-own-wrap "amy's wrap ${dw:0:12} is gone from the relay ($sc) and from Armada Y's channel" "amy delete rc=$rc $sc ($(err_of)); relay: $(printf '%s' "$got" | head -c 200); Armada leaked $(printf '%s' "$rd" | jq -c .leaked 2>/dev/null)"
  # One key on both clients (Z): what one client posted, the other deletes, and the wrap goes,
  # because both derive the same wrapOwnerKey and p-tag the wrap with it.
  if [[ -n "${H:-}" ]] && want h; then
    out=$(amy_as Z concord send "$H" general "i19 z amy doomed"); dw=$(printf '%s' "$out" | jq -r '.event_id // empty'); dr=$(printf '%s' "$out" | jq -r '.rumor_id // empty')
    arm Z read "{\"cid\":\"$H\",\"ch\":\"general\",\"wait\":[\"i19 z amy doomed\"]}" >/dev/null
    arm Z delete "{\"cid\":\"$H\",\"ch\":\"general\",\"target\":\"$dr\"}" >/dev/null; rc=$?
    got='{}'
    for _ in $(seq 8); do got=$(arm Y wraps "{\"ids\":[\"$dw\"]}"); [[ "$(printf '%s' "$got" | jq -r '.present|length')" == 0 ]] && break; sleep 2; done
    [[ $rc -eq 0 && "$(printf '%s' "$got" | jq -r '.present|length')" == 0 ]]
    check $? i19-armada-scrubs-amy-wrap-same-key "Armada Z's delete retired the wrap amy Z sealed (${dw:0:12}): amy p-tags its wraps with wrapOwnerKey" "Armada delete rc=$rc; relay still holds $(printf '%s' "$got" | head -c 200)"
    arm Z send "{\"cid\":\"$H\",\"ch\":\"general\",\"text\":\"i20 z armada doomed\"}" >/dev/null
    out=$(amy_until Z '.messages|map(.content)|index("i20 z armada doomed")' 10 concord read "$H" general)
    dr=$(msg_id "$out" "i20 z armada doomed")
    out=$(amy_as Z concord delete "$H" general "$dr"); rc=$?
    [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.scrubbed_by_owner')" == true ]]
    check $? i20-amy-scrubs-armada-wrap-same-key "amy Z found and retired the wrap Armada Z sealed, by its wrapOwnerKey ($(printf '%s' "$out" | jq -c '{wraps_scrubbed, scrubbed_by_owner}' 2>/dev/null))" "amy delete rc=$rc ($(err_of)): $(printf '%s' "$out" | head -c 200)"
  fi

  # --- Guestbook snapshot on a Refounding (CORD-06 §2): Armada → amy ---
  amy_until P ".members|index(\"${HEX[Q]}\")" 10 concord members "$I" >/dev/null
  arm X rotate-keys "{\"cid\":\"$I\"}" >/dev/null; rc=$?
  amy_as P concord rekey "$I" >/dev/null
  out=$(amy_until P "[.guestbook[]|select(.member==\"${HEX[Q]}\" and .snapshot==true)]|length == 1" 10 concord members "$I"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? i21-amy-reads-armada-snapshot "after Armada's Refounding amy P lists Q from the snapshot ($(printf '%s' "$out" | jq -r '.members|length' 2>/dev/null) members)" "rotate rc=$rc; amy: $(printf '%s' "$out" | jq -c '[.guestbook[]?|{member: .member[0:8], action, snapshot}]' 2>/dev/null | head -c 300)"

  # --- amy's own Roles v2 community J: snapshot amy → Armada, role-revoke cut, sealed pins ---
  # Legacy Roster: amy writes no Roles v2 Private Channel yet (it would have to seal it, CORD-03 §2).
  J=$(amy_as P concord create --name "amy Jetty" --relay "$RELAY_URL" | jq -r '.community_id // empty')
  url=$(amy_as P concord invite "$J" | jq -r '.url // empty')
  arm X join "{\"url\":\"$url\"}" >/dev/null || warn "Armada X could not join J"
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join J"
  amy_as S concord join "$url" >/dev/null || warn "amy S could not join J: $(err_of)"
  amy_until P "(.members|index(\"${HEX[S]}\")) and (.members|index(\"${HEX[X]}\")) and (.members|index(\"${HEX[Y]}\"))" 10 concord members "$J" >/dev/null || warn "amy P does not list S, X and Y in J"
  out=$(amy_as P concord channel create "$J" den --private --role Den); rc=$?
  local den denrole; den=$(printf '%s' "$out" | jq -r '.channel_id // empty'); denrole=$(printf '%s' "$out" | jq -r '.access_role_id // empty')
  amy_as P concord grant "$J" "${HEX[X]}" "$denrole" >/dev/null || warn "grant Den → X: $(err_of)"
  out=$(amy_as P concord send "$J" "$den" "i22 den before"); local dm; dm=$(printf '%s' "$out" | jq -r '.rumor_id // empty')
  out=$(arm X read "{\"cid\":\"$J\",\"ch\":\"$den\",\"wait\":[\"i22 den before\"]}"); rc=$?
  local i22=$rc
  check $rc i22-armada-reads-amy-private "Armada X reads amy's #den once granted Den" "create: $(err_of | head -c 120); Armada: $(printf '%s' "$out" | head -c 300)"
  amy_as P concord pin "$J" "$den" "$dm" >/dev/null; rc=$?
  arm X pins "{\"cid\":\"$J\",\"ch\":\"$den\",\"wait\":\"$dm\"}" >/dev/null; rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]; local i23=$?
  check $i23 i23-amy-sealed-pin-to-armada "Armada X shows amy's pin in the sealed #den" "pin rc=$rc ($(err_of)); Armada rc=$rc2"
  amy_as P concord unpin "$J" "$den" "$dm" >/dev/null; rc=$?
  arm X pins "{\"cid\":\"$J\",\"ch\":\"$den\",\"gone\":\"$dm\"}" >/dev/null; rc2=$?
  # Gone only counts once it was there.
  [[ $i23 -eq 0 && $rc -eq 0 && $rc2 -eq 0 ]]
  check $? i24-amy-sealed-unpin-to-armada "Armada X drops it live after amy's unpin" "unpin rc=$rc ($(err_of)); Armada rc=$rc2"
  # The revoke: amy takes Den from X; the Grant rotates #den to the members still entitled.
  out=$(amy_as P concord grant "$J" "${HEX[X]}" none); rc=$?
  amy_as P concord send "$J" "$den" "i25 den after revoke" >/dev/null
  out=$(arm X read "{\"cid\":\"$J\",\"ch\":\"$den\",\"absent\":[\"i25 den after revoke\"],\"settleMs\":10000}"); rc2=$?
  local cut
  if [[ $rc2 -eq 0 ]]; then
    [[ "$(printf '%s' "$out" | jq -r '.leaked|length')" == 0 ]]; cut=$?
  else
    arm X channels "{\"cid\":\"$J\"}" | jq -e --arg d "$den" '(.channels|length > 0) and (.channels|map(.id)|index($d)|not)' >/dev/null; cut=$?
  fi
  # Cut only counts for a member who read #den before the revoke.
  [[ $i22 -eq 0 && $rc -eq 0 ]] && (( cut == 0 ))
  check $? i25-amy-role-revoke-cuts-armada "Armada X does not read #den after amy revoked Den" "revoke rc=$rc ($(err_of)); Armada X: $(printf '%s' "$out" | head -c 300)"
  # Armada pins in its own sealed channel; amy pins and unpins it live.
  out=$(arm X create-channel "{\"cid\":\"$I\",\"name\":\"vault\",\"private\":true}"); local vault; vault=$(printf '%s' "$out" | jq -r '.channel_id // empty')
  out=$(arm X create-role "{\"cid\":\"$I\",\"name\":\"Vaulters\",\"perms\":[]}"); local vr; vr=$(printf '%s' "$out" | jq -r '.role_id // empty')
  arm X roles "{\"cid\":\"$I\",\"waitRole\":\"Vaulters\"}" >/dev/null
  arm X overwrite "{\"cid\":\"$I\",\"ch\":\"$vault\",\"role\":\"$vr\",\"allow\":[\"VIEW_CHANNEL\",\"SEND_MESSAGES\",\"READ_MESSAGE_HISTORY\"]}" >/dev/null
  arm X grant "{\"cid\":\"$I\",\"member\":\"${HEX[P]}\",\"roleIds\":[\"$(arm X roles "{\"cid\":\"$I\"}" | jq -r '.roles[]|select(.name=="Stewards")|.id')\",\"$vr\"]}" >/dev/null
  arm X send "{\"cid\":\"$I\",\"ch\":\"$vault\",\"text\":\"i26 vault note\"}" >/dev/null
  local vm; vm=$(msg_id "$(arm X read "{\"cid\":\"$I\",\"ch\":\"$vault\",\"wait\":[\"i26 vault note\"]}")" "i26 vault note")
  arm X pin "{\"cid\":\"$I\",\"ch\":\"$vault\",\"target\":\"$vm\"}" >/dev/null
  rc=1
  for _ in $(seq 12); do
    local w; w=$(amy_as P concord invites | jq -r ".invites[]?|select(.community_id==\"$I\")|.wrap_id" | head -1)
    [[ -n "$w" ]] && amy_as P concord accept "$w" >/dev/null
    amy_as P concord rekey "$I" >/dev/null
    out=$(amy_as P concord pins "$I" "$vault") && printf '%s' "$out" | jq -e ".pins? // .entries? // [] | map(.rumor_id // .id // .event_id) | index(\"$vm\")" >/dev/null && { rc=0; break; }
    sleep 3
  done
  local i26=$rc
  check $rc i26-armada-sealed-pin-to-amy "amy P shows Armada's pin in the sealed #vault" "amy pins: $(printf '%s' "$out" | head -c 300) $(err_of)"
  arm X unpin "{\"cid\":\"$I\",\"ch\":\"$vault\",\"target\":\"$vm\"}" >/dev/null
  out=$(amy_until P ".pins? // .entries? // [] | map(.rumor_id // .id // .event_id) | index(\"$vm\") | not" 10 concord pins "$I" "$vault"); rc=$?
  [[ $i26 -eq 0 && $rc -eq 0 ]]
  check $? i27-armada-sealed-unpin-to-amy "amy P drops it live after Armada's unpin" "amy pins: $(printf '%s' "$out" | head -c 300)"
  # amy → Armada snapshot: amy P refounds J removing Y; Armada X still lists amy S, who joined
  # on the old epoch's Guestbook, from amy's snapshot on the new one.
  local e0; e0=$(arm X epoch "{\"cid\":\"$J\"}" | jq -r '.epoch')
  out=$(amy_as P concord refound "$J" --remove "${HEX[Y]}"); rc=$?
  local sm; sm=$(printf '%s' "$out" | jq -r '.snapshot_members // 0')
  arm X epoch "{\"cid\":\"$J\",\"atLeast\":$((e0 + 1))}" >/dev/null; rc2=$?
  out=$(arm X members "{\"cid\":\"$J\",\"wait\":\"${HEX[S]}\",\"gone\":\"${HEX[Y]}\"}"); local mrc=$?
  [[ $rc -eq 0 && "$sm" -ge 2 && $rc2 -eq 0 && $mrc -eq 0 ]]
  check $? i28-armada-reads-amy-snapshot "amy's Refounding wrote a $sm-member snapshot; Armada X on the new epoch lists S, not Y" "refound rc=$rc ($(err_of)) snapshot=$sm; Armada epoch rc=$rc2 members rc=$mrc: $(printf '%s' "$out" | head -c 300)"
  amy_as S concord rekey "$J" >/dev/null
  out=$(amy_until S "[.guestbook[]|select(.member==\"${HEX[S]}\" and .snapshot==true)]|length == 1" 8 concord members "$J"); rc=$?
  check $rc i29-amy-reads-amy-snapshot "amy S, re-keyed, finds its own entry in P's snapshot" "amy S: $(printf '%s' "$out" | jq -c '[.guestbook[]?|{member: .member[0:8], action, snapshot}]' 2>/dev/null | head -c 300) $(err_of)"
}

# =============================================================================
# j. a community on three relays: Armada and amy both write to and read from all three
# =============================================================================
scenario_j() {
  banner "j. one community on three relays"
  local out rc rc2 url K
  K=$(arm X create "{\"name\":\"Armada Fleet\",\"relays\":[\"$RELAY_URL\",\"$RELAY2_URL\",\"$RELAY3_URL\"]}" | jq -r '.communityId // empty')
  [[ -n "$K" ]] || { result j0 fail "Armada X could not create K"; return; }
  url=$(arm X link "{\"cid\":\"$K\"}" | jq -r '.url // empty')
  amy_as P concord join "$url" >/dev/null; rc=$?
  out=$(amy_as P concord channels "$K")
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '.relays|length')" == 3 ]]
  check $? j1-amy-joins-three-relay-community "amy P joined; metadata names $(printf '%s' "$out" | jq -c .relays 2>/dev/null)" "join rc=$rc ($(err_of)): $(printf '%s' "$out" | head -c 300)"
  arm X send "{\"cid\":\"$K\",\"ch\":\"general\",\"text\":\"j2 armada on three\"}" >/dev/null
  out=$(amy_until P '.messages|map(.content)|index("j2 armada on three")' 10 concord read "$K" general); rc=$?
  check $rc j2-armada-to-amy "amy P reads Armada's message" "$(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null)"
  out=$(amy_as P concord send "$K" general "j3 amy on three"); local aw; aw=$(printf '%s' "$out" | jq -r '.event_id // empty')
  out=$(arm X read "{\"cid\":\"$K\",\"ch\":\"general\",\"wait\":[\"j3 amy on three\"]}"); rc=$?
  check $rc j3-amy-to-armada "Armada X reads amy's message" "$(printf '%s' "$out" | head -c 300)"
  # Each relay holds both clients' wraps at the channel's read address.
  local r held=0 ev=""
  for r in "$RELAY_URL" "$RELAY2_URL" "$RELAY3_URL"; do
    out=$(arm X relay-wraps "{\"cid\":\"$K\",\"ch\":\"general\",\"relay\":\"$r\"}")
    local n; n=$(printf '%s' "$out" | jq -r '.wraps|length')
    printf '%s' "$out" | jq -e --arg w "$aw" '.wraps|index($w)' >/dev/null && (( n >= 2 )) && held=$((held + 1))
    ev+="${r##*//}=$n(amy:$(printf '%s' "$out" | jq -r --arg w "$aw" 'if (.wraps|index($w)) then "yes" else "no" end' 2>/dev/null)) "
  done
  (( held == 3 ))
  check $? j4-both-clients-write-every-relay "each relay holds amy's wrap and Armada's: $ev" "relays holding both: $held/3 ($ev)"
  # A relay going down mid-conversation: both still talk through the other two.
  stop_extra_relay 2
  arm X send "{\"cid\":\"$K\",\"ch\":\"general\",\"text\":\"j5 armada relay2 down\"}" >/dev/null
  amy_as P concord send "$K" general "j5 amy relay2 down" >/dev/null
  out=$(amy_until P '.messages|map(.content)|index("j5 armada relay2 down")' 10 concord read "$K" general); rc=$?
  out=$(arm X read "{\"cid\":\"$K\",\"ch\":\"general\",\"wait\":[\"j5 amy relay2 down\"]}"); rc2=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]
  check $? j5-talk-with-one-relay-down "both read each other with relay 2 down" "amy rc=$rc Armada rc=$rc2: $(printf '%s' "$out" | head -c 200)"
}

# =============================================================================
# k. NIP-17 DMs: Armada's inbox-relay handling against amy's accounts and sends
# =============================================================================
scenario_k() {
  banner "k. NIP-17 DMs: Armada and amy, an inboxless amy account, a late inbox OK"
  local out rc id who
  # K: an ordinary amy account (kind 10050 on the relay). N: no kind 10050 at all, only NIP-65.
  # L: its kind 10050 names relay4, the relay front that answers a wrap's OK SLOW_OK_MS late.
  for who in K N L; do HEX[$who]=$(amy_as "$who" init | jq -r .hex); done
  amy_as K relay add "$RELAY_URL" >/dev/null
  for who in N L; do amy_as "$who" relay outbox add "$RELAY_URL" >/dev/null; amy_as "$who" relay inbox add "$RELAY_URL" >/dev/null; done
  amy_as L relay dm add "$RELAY4_URL" >/dev/null
  for who in K N L; do amy_as "$who" relay publish-lists >/dev/null; done
  out=$(amy_as N fetch --kind 10050 --author "${HEX[N]}" --relay "$RELAY_URL")
  local n_lists; n_lists=$(printf '%s' "$out" | jq -r '.count // (.events|length) // 0' 2>/dev/null)
  out=$(amy_as L fetch --kind 10050 --author "${HEX[L]}" --relay "$RELAY_URL")
  local l_inbox; l_inbox=$(printf '%s' "$out" | jq -c '[.events[0].tags[]? | select(.[0]=="relay") | .[1] | rtrimstr("/")]' 2>/dev/null)
  [[ "$n_lists" == 0 && "$l_inbox" == "[\"$RELAY4_URL\"]" ]]
  check $? k0-dm-accounts "N lists no kind 10050; L's names only $l_inbox" "N's kind 10050 count=$n_lists, L's inbox $l_inbox"

  # k1-k2: Armada Y → amy K, into K's inbox; Armada counts the inbox's OK.
  out=$(arm Y dm-send "{\"peer\":\"${HEX[K]}\",\"text\":\"k1 armada to amy\"}"); rc=$?
  id=$(printf '%s' "$out" | jq -r '.id // empty')
  out=$(amy_until K "[.messages[]? | select(.author==\"${HEX[Y]}\" and .content==\"k1 armada to amy\")] | length > 0" 15 dm list --peer "${HEX[Y]}" --since 0)
  check $? k1-armada-dm-reaches-amy "amy K reads Armada Y's kind 14 (rumor ${id:0:12}) from its inbox" "Armada send rc=$rc id=${id:-none}; amy K: $(printf '%s' "$out" | jq -c '[.messages[]?|{author:.author[0:8],content}]' 2>/dev/null | head -c 300)"
  # The miss is decided at Armada's 8 s send window; read the row after it.
  sleep 9
  out=$(arm Y dm-read "{\"peer\":\"${HEX[K]}\",\"ids\":[\"$id\"]}")
  [[ -n "$id" && "$(printf '%s' "$out" | jq -c --arg i "$id" '.misses[$i]')" == null ]]
  check $? k2-armada-counts-amy-inbox-ok "no inbox-miss notice on Armada's row: K's inbox relay took it" "notice: $(printf '%s' "$out" | jq -c --arg i "$id" '.misses[$i]' 2>/dev/null)"

  # k3: amy K → Armada Y (Y's kind 10050).
  out=$(amy_as K dm send "${HEX[Y]}" "k3 amy to armada"); rc=$?
  out=$(arm Y dm-read "{\"peer\":\"${HEX[K]}\",\"wait\":{\"text\":\"k3 amy to armada\"}}")
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '[.messages[] | select(.content=="k3 amy to armada")][0].author // empty')" == "${HEX[K]}" ]]
  check $? k3-amy-dm-reaches-armada "Armada Y's DM screen shows amy K's message under K" "amy send rc=$rc ($(err_of)); Armada: $(printf '%s' "$out" | jq -c '[.messages[]?|{author:.author[0:8],content}]' 2>/dev/null | head -c 300)"

  # k4-k6: Armada Y → amy N, who lists no inbox. The wrap goes to N's NIP-65 relays; Armada says so
  # above the composer, not as a failed delivery on the row (f4c05029), and once N has answered
  # one of Y's messages the note goes (6eb2cd1d: an answer shows N reads where it went).
  out=$(arm Y dm-send "{\"peer\":\"${HEX[N]}\",\"text\":\"k4 armada to an inboxless account\"}"); rc=$?
  id=$(printf '%s' "$out" | jq -r '.id // empty')
  out=$(arm Y dm-read "{\"peer\":\"${HEX[N]}\",\"wait\":{\"without\":true},\"ms\":20000}")
  local without_rc=$?
  sleep 9
  out=$(arm Y dm-read "{\"peer\":\"${HEX[N]}\",\"ids\":[\"$id\"]}")
  [[ $without_rc -eq 0 && -n "$id" && "$(printf '%s' "$out" | jq -c --arg i "$id" '.misses[$i]')" == null ]]
  check $? k4-armada-no-inbox-note "Armada's note names N (no inbox found) and the row carries no miss" "send rc=$rc; without_inbox=$(printf '%s' "$out" | jq -c .without_inbox 2>/dev/null), notice $(printf '%s' "$out" | jq -c --arg i "$id" '.misses[$i]' 2>/dev/null)"
  out=$(amy_until N "[.messages[]? | select(.author==\"${HEX[Y]}\" and .content==\"k4 armada to an inboxless account\")] | length > 0" 15 dm list --peer "${HEX[Y]}" --since 0)
  check $? k5-amy-reads-without-inbox "amy N reads it off its NIP-65 relays, where Armada sent it" "amy N: $(printf '%s' "$out" | jq -c '[.messages[]?|.content]' 2>/dev/null | head -c 300) ($(err_of))"
  # k5b: N has no inbox of its own for the sender's copy, so amy --strict refuses N's answer
  # outright, and sends nothing (it used to deliver Y's wrap before refusing over N's own copy).
  # Without --strict amy routes as the app does: N's copy goes to N's NIP-65 inbox (k6).
  out=$(amy_as N dm send "${HEX[Y]}" "k5b refused for want of an inbox" --strict); rc=$?
  local refused_err; refused_err=$(err_of)
  out=$(amy_as N dm send "${HEX[Y]}" "k6 the inboxless account answers" --allow-fallback); local frc=$?
  out=$(arm Y dm-read "{\"peer\":\"${HEX[N]}\",\"wait\":{\"text\":\"k6 the inboxless account answers\"},\"ms\":30000}"); local seen=$?
  [[ $rc -ne 0 && "$refused_err" == *no_dm_relays*"${HEX[N]}"* && $seen -eq 0 \
     && "$(printf '%s' "$out" | jq -r '[.messages[]? | select(.content=="k5b refused for want of an inbox")] | length' 2>/dev/null)" == 0 ]]
  check $? k5b-amy-refuses-before-sending "amy N's send with --strict is refused (no_dm_relays for N's own copy) and Armada never gets it, while the next one arrives" "rc=$rc '$refused_err'; Armada saw the fallback send: $seen, messages $(printf '%s' "$out" | jq -c '[.messages[]?|.content]' 2>/dev/null | head -c 300)"
  out=$(arm Y dm-read "{\"peer\":\"${HEX[N]}\",\"wait\":{\"text\":\"k6 the inboxless account answers\",\"without\":false},\"ms\":30000}"); local k6=$?
  [[ $k6 -eq 0 ]] || out=$(arm Y dm-read "{\"peer\":\"${HEX[N]}\"}")
  [[ $frc -eq 0 && $k6 -eq 0 ]]
  check $? k6-amy-answer-ends-no-inbox-note "Armada shows N's answer and drops N from its no-inbox note" "amy send rc=$frc ($(err_of)); Armada: without_inbox=$(printf '%s' "$out" | jq -c .without_inbox 2>/dev/null) $(printf '%s' "$out" | jq -c '[.messages[]?|.content]' 2>/dev/null | head -c 200)"

  # k7-k8: Armada Y → amy L, whose inbox relay stores the wrap but answers ${SLOW_OK_MS} ms late:
  # after Armada's send window and its retry of a silent inbox, so the row notes a miss, and
  # inside its late-OK listen, so the late OK clears it again (6a62142c).
  out=$(arm Y dm-send "{\"peer\":\"${HEX[L]}\",\"text\":\"k7 armada to a slow inbox\"}"); rc=$?
  id=$(printf '%s' "$out" | jq -r '.id // empty')
  out=$(arm Y dm-read "{\"peer\":\"${HEX[L]}\",\"wait\":{\"miss\":\"$id\",\"missShown\":true},\"ms\":$((SLOW_OK_MS + 5000))}")
  [[ -n "$id" && "$(printf '%s' "$out" | jq -r --arg i "$id" --arg r "$RELAY4_URL" '[.misses[$i].recipients[]? | .refusals[]? | select((.url|rtrimstr("/"))==$r and .reason==null)] | length')" -gt 0 ]]
  check $? k7-armada-notes-silent-inbox "past the send window Armada notes 'no answer' from $RELAY4_URL on the row" "send rc=$rc id=${id:-none}; notice: $(printf '%s' "$out" | jq -c --arg i "$id" '.misses[$i]' 2>/dev/null | head -c 300)"
  out=$(arm Y dm-read "{\"peer\":\"${HEX[L]}\",\"wait\":{\"miss\":\"$id\",\"missShown\":false},\"ms\":$((SLOW_OK_MS + 20000))}"); local cleared=$?
  [[ $cleared -eq 0 ]] || out=$(arm Y dm-read "{\"peer\":\"${HEX[L]}\",\"ids\":[\"$id\"]}")
  [[ $cleared -eq 0 ]]
  check $? k7b-late-inbox-ok-clears-notice "the inbox's late OK cleared the row's notice" "notice still: $(printf '%s' "$out" | jq -c --arg i "$id" '.misses[$i]' 2>/dev/null | head -c 300); relay front: $(tail -2 "$LOG_DIR/slow-ok-relay4.log" | tr '\n' ' ')"
  out=$(amy_until L "[.messages[]? | select(.author==\"${HEX[Y]}\" and .content==\"k7 armada to a slow inbox\")] | length > 0" 15 dm list --peer "${HEX[Y]}" --since 0)
  check $? k8-amy-reads-slow-inbox "amy L reads it off relay4" "amy L: $(printf '%s' "$out" | jq -c '[.messages[]?|.content]' 2>/dev/null | head -c 300) ($(err_of))"

  # k9: the other way, amy's NIP-17 send to an Armada inbox on relay5. amy waits 15 s for an OK
  # (Context.publish), so a ${AMY_SLOW_OK_MS} ms answer counts as delivered, and Armada reads it.
  # X runs no later scenario: moving its inbox here leaves the others alone.
  arm X publish-relay-lists "{\"dm\":[\"$RELAY5_URL\"]}" >/dev/null
  out=$(amy_as K dm send "${HEX[X]}" "k9 amy to a slow armada inbox"); rc=$?
  local sent="$out"
  out=$(arm X dm-read "{\"peer\":\"${HEX[K]}\",\"wait\":{\"text\":\"k9 amy to a slow armada inbox\"}}"); local arc=$?
  [[ $rc -eq 0 && $arc -eq 0 ]] \
    && [[ "$(printf '%s' "$sent" | jq -r --arg r "$RELAY5_URL" '[.recipients[]? | select(.pubkey=="'"${HEX[X]}"'") | .published_to[]? | select(. == $r or . == ($r + "/"))] | length')" -gt 0 ]]
  check $? k9-amy-counts-late-inbox-ok "amy's send counts relay5's late OK as delivered, and Armada X reads it" "amy rc=$rc $(printf '%s' "$sent" | jq -c '[.recipients[]?|{pubkey:.pubkey[0:8],relays_tried,published_to,rejected_by}]' 2>/dev/null | head -c 400) ($(err_of)); Armada rc=$arc"
}

# =============================================================================
# l. Timeouts, nicknames and forum titles (CORD-04 §8, §10; CORD-03 §3), fresh communities
# =============================================================================
# The app's rules are amy's here: a timed-out member may not post or name themselves, a
# running Timeout silences its target's own Nickname and it comes back when the Timeout ends
# with no new event (the refold the app's members screen and chat do on a clock), and an
# over-long title refuses the send. Armada's side is useMemberStanding and its forum composer.
scenario_l() {
  banner "l. timeouts, nicknames, forum titles"
  local out rc url L M until wait_s
  out=$(arm X create '{"name":"Armada Lantern"}'); rc=$?
  L=$(printf '%s' "$out" | jq -r '.communityId // empty')
  check $rc l0-armada-create "community ${L:0:12}" "create failed: $out"
  [[ -n "$L" ]] || return
  url=$(arm X link "{\"cid\":\"$L\"}" | jq -r '.url // empty')
  amy_as Q concord join "$url" >/dev/null || warn "amy Q could not join L: $(err_of)"

  # --- nickname folding, both ways ---
  out=$(amy_as Q concord nick "$L" "Q Nick L"); rc=$?
  out=$(arm X standing "{\"cid\":\"$L\",\"nick\":{\"${HEX[Q]}\":\"Q Nick L\"}}")
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r .holds)" == true ]]
  check $? l1-amy-nickname-to-armada "Armada X shows amy Q as 'Q Nick L'" "amy rc=$rc ($(err_of)); Armada: $(printf '%s' "$out" | jq -c .nicknames 2>/dev/null)"
  arm X nickname "{\"cid\":\"$L\",\"nick\":\"X Nick L\"}" >/dev/null
  out=$(amy_until Q ".nicknames[\"${HEX[X]}\"] == \"X Nick L\"" 10 concord members "$L"); rc=$?
  check $rc l2-armada-nickname-to-amy "amy Q reads Armada X as 'X Nick L'" "amy Q nicknames: $(printf '%s' "$out" | jq -c .nicknames 2>/dev/null) $(err_of)"

  # --- Armada times amy out: amy is silenced, refused, and comes back at expiry with no new event ---
  wait_s=45
  arm X timeout "{\"cid\":\"$L\",\"target\":\"${HEX[Q]}\",\"seconds\":$wait_s}" >/dev/null
  out=$(amy_until Q "[.timeouts[]? | select(.member==\"${HEX[Q]}\" and .running)] | length == 1" 10 concord members "$L"); rc=$?
  until=$(printf '%s' "$out" | jq -r "[.timeouts[]? | select(.member==\"${HEX[Q]}\")][0].until // 0")
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r ".nicknames[\"${HEX[Q]}\"] // \"\"")" == "" ]]
  check $? l3-armada-timeout-silences-amy "amy Q reads its Timeout until $until, its own nickname silenced" "amy Q: $(printf '%s' "$out" | jq -c '{timeouts, nicknames}' 2>/dev/null) $(err_of)"
  out=$(amy_as Q concord send "$L" general "l4 amy while timed out"); rc=$?
  [[ $rc -ne 0 ]] && amy_err_has timed_out
  check $? l4-amy-refuses-post-while-timed-out "amy Q: $(err_of | head -c 160)" "amy Q posted while timed out (rc=$rc): $(printf '%s' "$out" | head -c 200)"
  out=$(amy_as Q concord nick "$L" "Q Sneaky"); rc=$?
  [[ $rc -ne 0 ]] && amy_err_has timed_out
  check $? l5-amy-refuses-own-nickname-while-timed-out "amy Q: $(err_of | head -c 160)" "amy Q named itself while timed out (rc=$rc): $(printf '%s' "$out" | head -c 200)"
  out=$(arm X standing "{\"cid\":\"$L\",\"running\":\"${HEX[Q]}\",\"nick\":{\"${HEX[Q]}\":\"\"}}")
  [[ "$(printf '%s' "$out" | jq -r .holds)" == true ]]
  check $? l6-armada-shows-amy-timed-out "Armada X: Q timed out, nickname silenced" "Armada X: $(printf '%s' "$out" | jq -c '{timeouts, nicknames}' 2>/dev/null)"
  local left=$(( until - $(date +%s) + 2 ))
  [[ $left -gt 0 ]] && { info "waiting ${left}s for Q's Timeout to end"; sleep "$left"; }
  # Nothing new is published: the expiry alone must bring the name back and lift the refusal.
  out=$(amy_as Q concord members "$L"); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r "[.timeouts[]? | select(.member==\"${HEX[Q]}\")][0].running")" == false \
     && "$(printf '%s' "$out" | jq -r ".nicknames[\"${HEX[Q]}\"] // \"\"")" == "Q Nick L" ]]
  check $? l7-amy-timeout-expires-and-nickname-refolds "amy Q: Timeout ended, 'Q Nick L' back with no new event" "amy Q: $(printf '%s' "$out" | jq -c '{timeouts, nicknames}' 2>/dev/null) $(err_of)"
  out=$(arm X standing "{\"cid\":\"$L\",\"notRunning\":\"${HEX[Q]}\",\"nick\":{\"${HEX[Q]}\":\"Q Nick L\"}}")
  [[ "$(printf '%s' "$out" | jq -r .holds)" == true ]]
  check $? l8-armada-timeout-expires-and-nickname-refolds "Armada X: Q's Timeout ended, 'Q Nick L' back" "Armada X: $(printf '%s' "$out" | jq -c '{timeouts, nicknames}' 2>/dev/null)"
  out=$(amy_as Q concord send "$L" general "l9 amy after the timeout"); rc=$?
  local ar; ar=$(arm X read "{\"cid\":\"$L\",\"ch\":\"general\",\"wait\":[\"l9 amy after the timeout\"]}"); local arc=$?
  [[ $rc -eq 0 && $arc -eq 0 && "$(printf '%s' "$ar" | jq -r '[.messages[]|select(.content=="l9 amy after the timeout")|.silenced][0]')" == false ]]
  check $? l9-amy-posts-after-timeout "Armada X shows Q's post, not collapsed" "amy rc=$rc ($(err_of)); Armada rc=$arc $(printf '%s' "$ar" | jq -c '[.messages[]?|{content,silenced}]' 2>/dev/null | head -c 300)"
  # A moderator's (here the owner's) name for a member beats the member's own.
  arm X nickname "{\"cid\":\"$L\",\"target\":\"${HEX[Q]}\",\"nick\":\"Q ModNick\"}" >/dev/null
  out=$(amy_until Q ".nicknames[\"${HEX[Q]}\"] == \"Q ModNick\"" 10 concord members "$L"); rc=$?
  check $rc l10-armada-moderator-nickname-to-amy "amy Q reads the owner's name for it, 'Q ModNick'" "amy Q nicknames: $(printf '%s' "$out" | jq -c .nicknames 2>/dev/null) $(err_of)"

  # --- forum titles (CORD-03 §3), both ways, and the 256-byte limit ---
  out=$(amy_as Q concord send "$L" general "l11 amy titled body" --title "L amy title"); rc=$?
  ar=$(arm X read "{\"cid\":\"$L\",\"ch\":\"general\",\"wait\":[\"l11 amy titled body\"]}"); arc=$?
  [[ $rc -eq 0 && $arc -eq 0 && "$(printf '%s' "$ar" | jq -r '[.messages[]|select(.content=="l11 amy titled body")|.title][0]')" == "L amy title" ]]
  check $? l11-amy-forum-title-to-armada "Armada X reads the title 'L amy title'" "amy rc=$rc ($(err_of)); Armada: $(printf '%s' "$ar" | jq -c '[.messages[]?|{content,title}]' 2>/dev/null | head -c 300)"
  arm X send "{\"cid\":\"$L\",\"ch\":\"general\",\"text\":\"l12 armada titled body\",\"title\":\"L armada title\"}" >/dev/null
  out=$(amy_until Q '.messages|map(.content)|index("l12 armada titled body")' 10 concord read "$L" general); rc=$?
  [[ $rc -eq 0 && "$(printf '%s' "$out" | jq -r '[.messages[]|select(.content=="l12 armada titled body")|.title][0]')" == "L armada title" ]]
  check $? l12-armada-forum-title-to-amy "amy Q reads the title 'L armada title'" "amy Q: $(printf '%s' "$out" | jq -c '[.messages[]?|{content,title}]' 2>/dev/null | head -c 300)"
  # 129 × "é" is 258 UTF-8 bytes: over the limit, so nothing goes out; 128 × "é" (256 B) still fits.
  local long fits; long=$(printf 'é%.0s' $(seq 129)); fits=$(printf 'é%.0s' $(seq 128))
  out=$(amy_as Q concord send "$L" general "l13 over-long title body" --title "$long"); rc=$?
  local frc; amy_as Q concord send "$L" general "l13 fitting title body" --title "$fits" >/dev/null; frc=$?
  ar=$(arm X read "{\"cid\":\"$L\",\"ch\":\"general\",\"wait\":[\"l13 fitting title body\"],\"absent\":[\"l13 over-long title body\"]}"); arc=$?
  [[ $rc -eq 2 && $frc -eq 0 && $arc -eq 0 && "$(printf '%s' "$ar" | jq -r '.leaked|length')" == 0 ]]
  check $? l13-amy-refuses-over-long-title "amy refused 258 B (rc=$rc), sent 256 B; Armada never saw the refused body" "over-long rc=$rc ($(err_of)), fitting rc=$frc; Armada rc=$arc leaked $(printf '%s' "$ar" | jq -c .leaked 2>/dev/null)"

  # --- amy moderates Armada: a Timeout Armada enforces on itself, and an early lift ---
  out=$(amy_as P concord create --name "Amy Lantern" --relay "$RELAY_URL"); rc=$?
  M=$(printf '%s' "$out" | jq -r '.community_id // empty')
  [[ -n "$M" ]] || { result l14-amy-create fail "create failed: $(err_of)"; return; }
  # A link, not a Direct Invite: it works on a loopback-only host too (see the RELAY_IP note).
  url=$(amy_as P concord invite "$M" | jq -r '.url // .link // empty')
  arm Y join "{\"url\":\"$url\"}" >/dev/null || warn "Armada Y could not join M"
  amy_until P "(.members|index(\"${HEX[Y]}\")) != null" 15 concord members "$M" >/dev/null || warn "amy P never saw Y join M"
  out=$(amy_as P concord timeout "$M" "${HEX[Y]}" --for 600); rc=$?
  local yr; yr=$(arm Y standing "{\"cid\":\"$M\",\"running\":\"${HEX[Y]}\"}")
  [[ $rc -eq 0 && "$(printf '%s' "$yr" | jq -r .holds)" == true ]]
  check $? l14-amy-timeout-to-armada "Armada Y reads itself timed out by amy P" "amy rc=$rc ($(err_of)); Armada Y: $(printf '%s' "$yr" | jq -c .timeouts 2>/dev/null)"
  out=$(arm Y send "{\"cid\":\"$M\",\"ch\":\"general\",\"text\":\"l15 armada while timed out\"}"); rc=$?
  [[ $rc -ne 0 && "$(printf '%s' "$out" | jq -r '.error // empty')" == *"timed out"* ]]
  check $? l15-armada-refuses-post-while-timed-out "Armada Y: $(printf '%s' "$out" | jq -r '.error // empty' 2>/dev/null | head -c 120)" "Armada Y posted while timed out (rc=$rc): $(printf '%s' "$out" | head -c 200)"
  amy_as P concord timeout "$M" "${HEX[Y]}" --lift >/dev/null; rc=$?
  yr=$(arm Y standing "{\"cid\":\"$M\",\"notRunning\":\"${HEX[Y]}\"}")
  [[ $rc -eq 0 && "$(printf '%s' "$yr" | jq -r .holds)" == true ]]
  check $? l16-amy-lifts-timeout-early "Armada Y: the Timeout no longer runs" "amy rc=$rc ($(err_of)); Armada Y: $(printf '%s' "$yr" | jq -c .timeouts 2>/dev/null)"
  arm Y send "{\"cid\":\"$M\",\"ch\":\"general\",\"text\":\"l17 armada after the lift\"}" >/dev/null; arc=$?
  out=$(amy_until P '.messages|map(.content)|index("l17 armada after the lift")' 10 concord read "$M" general); rc=$?
  check $(( rc | arc )) l17-armada-posts-after-lift "amy P reads Y's post after the lift" "Armada rc=$arc; amy P: $(printf '%s' "$out" | jq -c '[.messages[]?.content]' 2>/dev/null | head -c 300)"
  amy_as P concord nick "$M" "Y Named By P" --member "${HEX[Y]}" >/dev/null; rc=$?
  yr=$(arm Y standing "{\"cid\":\"$M\",\"nick\":{\"${HEX[Y]}\":\"Y Named By P\"}}")
  [[ $rc -eq 0 && "$(printf '%s' "$yr" | jq -r .holds)" == true ]]
  check $? l18-amy-moderator-nickname-to-armada "Armada Y shows itself as 'Y Named By P'" "amy rc=$rc ($(err_of)); Armada Y: $(printf '%s' "$yr" | jq -c .nicknames 2>/dev/null)"
  # Moderation both ways: a plain member is refused, as the app refuses it.
  out=$(amy_as Q concord timeout "$L" "${HEX[X]}" --for 60); rc=$?
  [[ $rc -ne 0 ]] && amy_err_has forbidden
  check $? l19-amy-refuses-timeout-without-the-bit "amy Q: $(err_of | head -c 160)" "amy Q timed the owner out (rc=$rc)"
}

want a && scenario_a
want b && scenario_b
want c && scenario_c
want d && scenario_d
want e && scenario_e
want f && scenario_f
want g && scenario_g
want h && scenario_h
want i && scenario_i
want j && scenario_j
want k && scenario_k
want l && scenario_l

# Every Armada service stayed up (a crashed one silently stops syncing, so any later check
# could pass or fail for the wrong reason).
for who in $ARMADAS; do
  out=$(arm "$who" health)
  [[ "$(printf '%s' "$out" | jq -r '.crashes|length' 2>/dev/null)" == 0 ]]
  check $? "z-armada-$who-services-alive" "no service crashed" "$(printf '%s' "$out" | jq -c .crashes 2>/dev/null | head -c 300)"
done

print_summary
GAPS=$(awk -F'\t' '$2=="gap"' "$RESULTS_FILE" | wc -l)
FAILS=$(awk -F'\t' '$2=="fail"' "$RESULTS_FILE" | wc -l)
printf '  gaps: %d   evidence: %s\n  Armada %s, amy %s\n\n' "$GAPS" "$EVIDENCE_FILE" "$ARMADA_COMMIT" "$AMY_COMMIT"
[[ "$FAILS" -eq 0 ]]
