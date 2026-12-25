#!/usr/bin/env bash
#
# concord-ui.sh — a Concord community between amy and the desktop app, on a relay this script
# starts itself (`amy serve`). Nothing reaches public relays: the app signs up a fresh account
# with --local-only, whose every relay list names only the local relay.
#
#   concord-ui.sh setup   start the relay; Pat (amy, the owner) creates "UI Hall" with
#                         #announcements and #lounge filed under a "Notices" Category, a
#                         Moderator and a Keeper (MANAGE_METADATA) role, Quinn (amy) joins by link
#                         and both post; the app signs up and Pat sends it a Direct Invite.
#                         In the app first set Tor to Off (the onion icon at the bottom of the
#                         drawer: its relay is a dotted name, so DM and untrusted relays would
#                         wait for a Tor that never starts here), then accept the invite in
#                         Concord Channels and chat with the bots.
#   concord-ui.sh amy WHO ARGS...      run `amy ARGS` as P (Pat) or Q (Quinn), e.g.
#                         concord-ui.sh amy P concord send '$C' general "hi"   ($C, $APP expand)
#   concord-ui.sh expect WHO CHANNEL TEXT [--edited|--gone|--reaction EMOJI]
#                         exit 0 when WHO reads TEXT in CHANNEL (edited / gone / with that
#                         reaction): how the app's writes are checked from the second party
#   concord-ui.sh id WHO CHANNEL TEXT  print the rumor id of the message reading TEXT
#   concord-ui.sh stop    stop the relay and the app.
#
# Options: --no-build  --port N (7831)  --screen WxHxD
# Env: AMETHYST_DISPLAY (:99) and AMETHYST_RUN_DIR (/tmp/amethyst-desktop-run) pick the app's
# display and profile, as for tools/desktop-run/run-headless.sh, which runs it. Drive it with
# tools/desktop-run/Drive.java on that DISPLAY. The app is built with AMETHYST_RUN_ARGS, so a
# local library checkout goes there (AMETHYST_RUN_ARGS=-PquartzDir=../quartz).

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="${STATE_DIR:-$SCRIPT_DIR/state-concord-ui}"
LOG_DIR="$STATE_DIR/logs"
LOG_FILE="$LOG_DIR/run.log"
RESULTS_FILE="$STATE_DIR/results.tsv"
AMY_BIN="${AMY_BIN:-$REPO_ROOT/apps/cli/build/install/amy/bin/amy}"
RUN_HEADLESS="$REPO_ROOT/tools/desktop-run/run-headless.sh"
APP_RUN_DIR="${AMETHYST_RUN_DIR:-/tmp/amethyst-desktop-run}"

MODE="${1:-}"
[[ $# -gt 0 ]] && shift

# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"
export LC_ALL=C.UTF-8
export NO_PROXY='*' no_proxy='*'

load_env() {
  [[ -f "$STATE_DIR/env" ]] || { fail_msg "no setup in $STATE_DIR: run '$0 setup' first"; exit 2; }
  # shellcheck disable=SC1091
  source "$STATE_DIR/env"
}

# amy as WHO on the run's private hosts file: the relay has a dotted name only amy's (and the
# app's) JVM resolves, because neither dials a loopback or private relay it read from someone
# else's list (an invite's relays).
amy_as() {
  local who="$1"; shift
  HOME="$STATE_DIR/amy" JAVA_TOOL_OPTIONS="$AMY_JAVA_OPTS" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>>"$LOG_FILE"
}

read_channel() { amy_as "$1" concord read "$C" "$2" --limit 200; }

case "$MODE" in
  stop)
    [[ -f "$STATE_DIR/env" ]] && source "$STATE_DIR/env"
    RELAY_DATA="$STATE_DIR/relay"
    stop_local_relay 2>/dev/null
    "$RUN_HEADLESS" stop >/dev/null 2>&1 || true
    echo "stopped"
    exit 0
    ;;
  amy)
    load_env
    who="$1"; shift
    args=()
    for a in "$@"; do a="${a//\$C/$C}"; a="${a//\$APP/$APP}"; args+=("$a"); done
    amy_as "$who" "${args[@]}"
    exit $?
    ;;
  id)
    load_env
    read_channel "$1" "$2" | jq -r --arg t "$3" '[.messages[] | select(.content == $t) | .event_id][0] // empty'
    exit 0
    ;;
  expect)
    load_env
    who="$1"; channel="$2"; text="$3"; shift 3
    out="$(read_channel "$who" "$channel")"
    case "${1:-}" in
      --gone) printf '%s' "$out" | jq -e --arg t "$text" '[.messages[] | select(.content == $t)] | length == 0' >/dev/null ;;
      --edited) printf '%s' "$out" | jq -e --arg t "$text" '[.messages[] | select(.content == $t and .edited == true)] | length == 1' >/dev/null ;;
      --reaction) printf '%s' "$out" | jq -e --arg t "$text" --arg r "$2" '[.messages[] | select(.content == $t and ((.reactions[$r] // 0) > 0))] | length == 1' >/dev/null ;;
      *) printf '%s' "$out" | jq -e --arg t "$text" '[.messages[] | select(.content == $t)] | length == 1' >/dev/null ;;
    esac
    rc=$?
    if [[ $rc -eq 0 ]]; then pass_msg "$who reads '$text' in $channel ${1:-}"; else fail_msg "$who reads $(printf '%s' "$out" | jq -c '[.messages[]? | {content, edited, reactions}]')"; fi
    exit $rc
    ;;
  setup) ;;
  *) sed -n '3,25p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 2 ;;
esac

NO_BUILD=0
RELAY_PORT=7831
SCREEN="${AMETHYST_SCREEN:-}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --port) RELAY_PORT="$2"; shift ;;
    --screen) SCREEN="$2"; shift ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

"$0" stop >/dev/null 2>&1
rm -rf "$STATE_DIR"
mkdir -p "$LOG_DIR" "$STATE_DIR/amy"
: >"$LOG_FILE"; : >"$RESULTS_FILE"

command -v jq >/dev/null || { fail_msg "jq is required"; exit 2; }
if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist ${AMETHYST_RUN_ARGS:-}) >>"$LOG_FILE" 2>&1 || { fail_msg "gradle :cli:installDist failed (see $LOG_FILE)"; exit 2; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy not built: ./gradlew :cli:installDist"; exit 2; }

RELAY_IP="${RELAY_IP:-$(detect_routing_host || echo 127.0.0.2)}"
RELAY_NAME="relay.concord-ui.test"
RELAY_HOST="$RELAY_IP"
RELAY_URL="ws://$RELAY_IP:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"
printf '%s %s\n' "$RELAY_IP" "$RELAY_NAME" >"$STATE_DIR/hosts"
AMY_JAVA_OPTS="$(printf '%s' "${JAVA_TOOL_OPTIONS:-}" | sed -E 's/-D(https?|socks)\.(proxyHost|proxyPort|nonProxyHosts)=[^ ]*//g') -Djdk.net.hosts.file=$STATE_DIR/hosts"
NAMED_RELAY_URL="ws://$RELAY_NAME:$RELAY_PORT"
export AMY_BOOTSTRAP_RELAYS="$NAMED_RELAY_URL" AMY_LOCAL_ONLY=1

start_local_relay
RELAY_URL="$NAMED_RELAY_URL"

for who in P Q; do
  amy_as "$who" init >/dev/null
  amy_as "$who" relay add "$RELAY_URL" >/dev/null
  amy_as "$who" relay publish-lists >/dev/null
done
amy_as P profile edit --name "Pat (amy)" >/dev/null 2>&1 || true
amy_as Q profile edit --name "Quinn (amy)" >/dev/null 2>&1 || true

step "Pat creates UI Hall; Quinn joins by link"
C="$(amy_as P concord create --name "UI Hall" --relay "$RELAY_URL" | jq -r '.community_id // empty')"
[[ -n "$C" ]] || { fail_msg "concord create failed (see $LOG_FILE)"; exit 1; }
amy_as P concord channel create "$C" announcements >/dev/null
MOD_ROLE="$(amy_as P concord role "$C" Moderator 2 MANAGE_MESSAGES | jq -r '.role_id // empty')"
# A Keeper may set the disappearing timer from the app's community settings (CORD-08, MANAGE_METADATA).
KEEPER_ROLE="$(amy_as P concord role "$C" Keeper 3 MANAGE_METADATA | jq -r '.role_id // empty')"
# The sidebar groups by Category (CORD-03 §4): #announcements and #lounge under "Notices".
amy_as P concord channel create "$C" lounge >/dev/null
amy_as P concord category create "$C" Notices >/dev/null
amy_as P concord channel move "$C" announcements Notices >/dev/null
amy_as P concord channel move "$C" lounge Notices >/dev/null
link="$(amy_as P concord invite "$C" | jq -r '.url // empty')"
amy_as Q concord join "$link" >/dev/null || { fail_msg "Quinn could not join (see $LOG_FILE)"; exit 1; }
amy_as P concord send "$C" general "welcome to UI Hall" >/dev/null
amy_as Q concord send "$C" general "quinn says hi" >/dev/null

step "starting the desktop app (sign-up, local only) on $RELAY_URL"
export AMETHYST_LOCAL_RELAYS="$RELAY_URL"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Djdk.net.hosts.file=$STATE_DIR/hosts"
[[ -n "$SCREEN" ]] && export AMETHYST_SCREEN="$SCREEN"
"$RUN_HEADLESS" start --fresh --local-only --signup "UI Tester" | tail -2 || { fail_msg "the app did not start"; exit 1; }
[[ -r "$APP_RUN_DIR/profile/signup.nsec" ]] || { fail_msg "no $APP_RUN_DIR/profile/signup.nsec"; exit 1; }
APP="$("$AMY_BIN" --json key public "$(cat "$APP_RUN_DIR/profile/signup.nsec")" 2>>"$LOG_FILE" | jq -r '.pubkey // empty')"
[[ -n "$APP" ]] || { fail_msg "could not read the app's public key"; exit 1; }

step "Pat sends the app a Direct Invite"
amy_as P concord invite "$C" --to "$APP" >>"$LOG_FILE" || warn "the Direct Invite failed; join with the link instead"

cat >"$STATE_DIR/env" <<EOF
C=$C
APP=$APP
MOD_ROLE=$MOD_ROLE
KEEPER_ROLE=$KEEPER_ROLE
LINK=$link
AMY_JAVA_OPTS="$AMY_JAVA_OPTS"
AMY_BOOTSTRAP_RELAYS=$NAMED_RELAY_URL
AMY_LOCAL_ONLY=1
export AMY_BOOTSTRAP_RELAYS AMY_LOCAL_ONLY
EOF

cat <<EOF

  relay      $RELAY_URL ($RELAY_IP, named in $STATE_DIR/hosts)
  community  UI Hall  $C
  app        $APP (nsec in $APP_RUN_DIR/profile/signup.nsec)
  link       $link

  In the app: first the onion icon at the bottom of the drawer › Active Tor Engine › Off (the
  drawer's Relays count turns from 0/N to 1/N), then Concord Channels › the invite from Pat (amy)
  › Accept (or paste the link).
  Then, for example:
    $0 amy P concord send '\$C' general "hello app"
    $0 expect P general "a message typed in the app"
    $0 amy P concord grant '\$C' '\$APP' $MOD_ROLE        # the app becomes a Moderator
    $0 amy P concord grant '\$C' '\$APP' $KEEPER_ROLE     # the app may set the disappearing timer
    $0 amy P concord timer '\$C' 30                       # 30 s disappearing messages
  Stop everything:  $0 stop
EOF
