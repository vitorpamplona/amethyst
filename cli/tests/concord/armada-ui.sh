#!/usr/bin/env bash
#
# armada-ui.sh — Concord interop through both REAL user interfaces: Armada's web app (its own Vite
# dev server, driven in Chromium by armada-ui-driver.mjs with Playwright) and the Amethyst desktop
# app (tools/desktop-run/run-headless.sh, driven with tools/desktop-run/Drive.java), on one geode
# relay this script starts (`amy serve`). Every identity is a fresh key; nothing reaches a public
# relay or server (see "Isolation" below).
#
# Scenarios (each line in the summary is one pass/fail with evidence; screenshots of both UIs go to
# $STATE_DIR/shots, numbered in order: read them):
#   u1  Armada creates a community in its wizard and invites the app user by npub (Invite dialog)
#   u2  the app shows the Direct Invite; accepting it in the app joins (Concord home)
#   u3  Armada's message shows in the app; the app's reply (typed in its composer) shows in Armada
#   u4  Armada reacts to and the app edits a message: each shows in the other UI
#   u5  the app creates a community (Create screen) and invites the Armada user by npub
#   u6  Armada shows the invite in its inbox (DMs › invite), accepts it; messages both ways
#   u7  moderation: the app owner bans the Armada member from its member list; Armada says so
#
# Usage:  ARMADA_DIR=/path/to/armada cli/tests/concord/armada-ui.sh [--keep] [--no-build] [--only u1,u2]
# Env:    RELAY_IP     the relay's address (default: the first routable one, else 192.0.2.2): amy and
#                      the app never dial a loopback relay named in someone else's relay list
#         RELAY_PORT   (7840)  ARMADA_PORT (7845, Vite)  UI_PORT (7846, the Playwright driver)
#         AMETHYST_DISPLAY (:94)  AMETHYST_RUN_DIR (/tmp/amethyst-armada-ui); the screen is 1600x1000
#         (the app is clicked at fixed coordinates). The desktop app runs Gradle --offline: build
#         it online once first (./gradlew :desktopApp:run, or a previous run-headless start)
#         NODE_DIR (node >= 22)  PLAYWRIGHT_MODULE (default: the global `playwright`)
#
# Isolation: Chromium resolves only the relay's name (everything else NOTFOUND), uses no proxy, and
# the driver aborts every request off the Vite origin and the relay; the desktop app runs
# `--local-only` (its proxy is a closed port; only the relay's name and address get through) with
# its JVM's names from a private hosts file; amy runs with AMY_LOCAL_ONLY and the same hosts file.
#
# Armada is AGPL-3.0: it is never copied here. ARMADA_DIR is a scratch checkout with `npm ci` done
# (tools/interop-ci/suites/concord.sh pins the commit).
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="${STATE_DIR:-$SCRIPT_DIR/state-armada-ui}"
LOG_DIR="$STATE_DIR/logs"
LOG_FILE="$LOG_DIR/run.log"
RESULTS_FILE="$STATE_DIR/results.tsv"
SHOTS="$STATE_DIR/shots"
AMY_BIN="${AMY_BIN:-$REPO_ROOT/cli/build/install/amy/bin/amy}"
RELAY_PORT="${RELAY_PORT:-7840}"
ARMADA_PORT="${ARMADA_PORT:-7845}"
UI_PORT="${UI_PORT:-7846}"
export AMETHYST_DISPLAY="${AMETHYST_DISPLAY:-:94}"
export AMETHYST_RUN_DIR="${AMETHYST_RUN_DIR:-/tmp/amethyst-armada-ui}"
export AMETHYST_SCREEN="${AMETHYST_SCREEN:-1600x1000x24}"
# The app side clicks fixed coordinates of the wide shell at this size.
[[ "$AMETHYST_SCREEN" == 1600x1000x24 ]] || { printf 'armada-ui.sh drives the app at 1600x1000x24 only\n' >&2; exit 2; }
KEEP=0
NO_BUILD=0
ONLY="u1,u2,u3,u4,u5,u6,u7"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --keep) KEEP=1 ;;
    --no-build) NO_BUILD=1 ;;
    --only) ONLY="$2"; shift ;;
    -h|--help) sed -n '3,/^set -uo/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \?//'; exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done
want() { [[ ",$ONLY," == *",$1,"* ]]; }

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR" "$SHOTS"
: >"$LOG_FILE"; : >"$RESULTS_FILE"

# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"
export LC_ALL=C.UTF-8 LANG=C.UTF-8
export NO_PROXY='*' no_proxy='*'

# --- preflight ---------------------------------------------------------------
[[ -n "${ARMADA_DIR:-}" ]] || { fail_msg "set ARMADA_DIR to an Armada checkout (npm ci done)"; exit 2; }
ARMADA_DIR="$(cd -- "$ARMADA_DIR" && pwd)"
[[ -d "$ARMADA_DIR/src/concord" && -x "$ARMADA_DIR/node_modules/.bin/vite" ]] \
  || { fail_msg "$ARMADA_DIR is not an Armada checkout with node_modules (run npm ci there)"; exit 2; }
if [[ -n "${NODE_DIR:-}" ]]; then PATH="$NODE_DIR:$PATH"
elif ! node -e 'process.exit(+process.versions.node.split(".")[0] < 22 ? 1 : 0)' 2>/dev/null; then PATH="/opt/node22/bin:$PATH"; fi
PLAYWRIGHT_MODULE="${PLAYWRIGHT_MODULE:-$(npm root -g 2>/dev/null)/playwright}"
export PLAYWRIGHT_MODULE
node -e 'require(process.env.PLAYWRIGHT_MODULE)' 2>/dev/null || { fail_msg "playwright not found (set PLAYWRIGHT_MODULE)"; exit 2; }
for t in jq curl java Xvfb; do command -v "$t" >/dev/null || { fail_msg "missing $t"; exit 2; }; done
if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 || { fail_msg "gradle :cli:installDist failed"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy not built: ./gradlew :cli:installDist"; exit 2; }
ARMADA_COMMIT="$(git -C "$ARMADA_DIR" rev-parse --short HEAD 2>/dev/null || echo unknown)"
AMY_COMMIT="$(git -C "$REPO_ROOT" rev-parse --short HEAD 2>/dev/null || echo unknown)"

# --- the relay, by name ------------------------------------------------------
# As armada-interop.sh: the relay listens on a non-loopback address and every party names it by a
# dotted hostname, which the JVMs resolve through a private hosts file and Chromium through
# --host-resolver-rules.
RELAY_IP="${RELAY_IP:-$(detect_routing_host || echo 192.0.2.2)}"
RELAY_NAME="${RELAY_NAME:-relay.concord-interop.test}"
RELAY_HOST="$RELAY_IP"
RELAY_URL="ws://$RELAY_IP:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"
printf '%s %s\n127.0.0.1 localhost\n' "$RELAY_IP" "$RELAY_NAME" >"$STATE_DIR/hosts"
HOSTS_OPT="-Djdk.net.hosts.file=$STATE_DIR/hosts"
AMY_JAVA_OPTS="$(printf '%s' "${JAVA_TOOL_OPTIONS:-}" | sed -E 's/-D(https?|socks)\.(proxyHost|proxyPort|nonProxyHosts)=[^ ]*//g') $HOSTS_OPT"
NAMED_RELAY_URL="ws://$RELAY_NAME:$RELAY_PORT"
export AMY_BOOTSTRAP_RELAYS="$NAMED_RELAY_URL" AMY_LOCAL_ONLY=1
[[ "$RELAY_IP" == 127.* ]] && warn "relay on a loopback address: the app and amy will not dial it from someone else's relay list"

banner "Concord UI interop: Amethyst desktop $AMY_COMMIT vs Armada $ARMADA_COMMIT (web UI) on $NAMED_RELAY_URL ($RELAY_IP)"

VITE_PID="" UI_PID=""
cleanup() {
  if [[ "$KEEP" -eq 0 ]]; then
    ui quit >/dev/null 2>&1
    "$REPO_ROOT/tools/desktop-run/run-headless.sh" stop >/dev/null 2>&1 || true
    [[ -n "$UI_PID" ]] && kill "$UI_PID" 2>/dev/null
    [[ -n "$VITE_PID" ]] && { pkill -P "$VITE_PID" 2>/dev/null; kill "$VITE_PID" 2>/dev/null; }
    stop_local_relay
  else
    info "--keep: relay, Vite ($ARMADA_PORT), the UI driver ($UI_PORT) and the app ($AMETHYST_DISPLAY) left running; state in $STATE_DIR"
  fi
}
trap cleanup EXIT

start_local_relay
RELAY_URL="$NAMED_RELAY_URL"

# --- amy: setup and read-back for both accounts ---------------------------------
AMY_HOME="$STATE_DIR/amy"
mkdir -p "$AMY_HOME"
LAST_ERR="$STATE_DIR/last.err"
amy_as() {
  local who="$1"; shift
  local rc
  HOME="$AMY_HOME" JAVA_TOOL_OPTIONS="$AMY_JAVA_OPTS" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>"$LAST_ERR"; rc=$?
  { printf '$ amy[%s] %s (rc=%d)\n' "$who" "$*" "$rc"; grep -v '^Picked up' "$LAST_ERR"; } >>"$LOG_FILE"
  return $rc
}
amy_until() {
  local who="$1" pred="$2" tries="$3"; shift 3
  local out
  for _ in $(seq "$tries"); do
    out=$(amy_as "$who" "$@") && printf '%s' "$out" | jq -e "$pred" >/dev/null 2>&1 && { printf '%s' "$out"; return 0; }
    sleep 3
  done
  printf '%s' "$out"; return 1
}

# The Armada user: a fresh key. Its relay lists (kind 10002 + 10050 naming only the relay) are
# published as account setup, as armada-interop.sh's `publish-relay-lists` does, so the app's
# Direct Invite can find its inbox.
ARMADA_NSEC="$("$AMY_BIN" --json key generate 2>>"$LOG_FILE" | jq -r .nsec)"
umask 077
printf '%s\n' "$ARMADA_NSEC" >"$STATE_DIR/armada.nsec"
umask 022
amy_as armada init --nsec "$ARMADA_NSEC" >/dev/null
amy_as armada relay nip65 clear >/dev/null
amy_as armada relay add "$RELAY_URL" >/dev/null
amy_as armada relay publish-lists >/dev/null
ARMADA_HEX="$(amy_as armada whoami | jq -r .hex)"
ARMADA_NPUB="$(amy_as armada whoami | jq -r .npub)"
info "Armada user $ARMADA_NPUB"

# --- Armada's web app ---------------------------------------------------------
step "serving Armada ($ARMADA_COMMIT) with Vite on http://127.0.0.1:$ARMADA_PORT"
port_in_use "$ARMADA_PORT" && { fail_msg "port $ARMADA_PORT in use"; exit 1; }
( cd "$ARMADA_DIR" && exec ./node_modules/.bin/vite --host 127.0.0.1 --port "$ARMADA_PORT" --strictPort ) >"$LOG_DIR/vite.log" 2>&1 &
VITE_PID=$!
for _ in $(seq 120); do curl -s --noproxy '*' -o /dev/null "http://127.0.0.1:$ARMADA_PORT/" && break; sleep 1; done
curl -s --noproxy '*' -o /dev/null "http://127.0.0.1:$ARMADA_PORT/" || { fail_msg "Vite never answered (see $LOG_DIR/vite.log)"; exit 1; }

ARMADA_ORIGIN="http://127.0.0.1:$ARMADA_PORT" RELAY="$RELAY_URL" RELAY_IP="$RELAY_IP" UI_HOST=127.0.0.1 UI_PORT="$UI_PORT" \
  UI_LOG="$LOG_DIR/armada-ui.log" UI_READY="$STATE_DIR/ui.ready" \
  node "$SCRIPT_DIR/armada-ui-driver.mjs" >"$LOG_DIR/armada-ui.stdout" 2>&1 &
UI_PID=$!
for _ in $(seq 60); do [[ -s "$STATE_DIR/ui.ready" ]] && break; sleep 1; done
[[ -s "$STATE_DIR/ui.ready" ]] || { fail_msg "the Playwright driver never came up (see $LOG_DIR/armada-ui.stdout)"; exit 1; }

# ui CMD [JSON] → the command's JSON; rc 1 when it answered ok:false.
ui() {
  local out
  out=$(curl -s --noproxy '*' --max-time 300 -H 'content-type: application/json' --data-binary "${2:-{\}}" "http://127.0.0.1:$UI_PORT/$1")
  printf '$ armada-ui %s %s\n  -> %s\n' "$1" "${2:-}" "$(printf '%s' "$out" | head -c 1500)" >>"$LOG_FILE"
  printf '%s' "$out"
  [[ "$(printf '%s' "$out" | jq -r '.ok // false' 2>/dev/null)" == "true" ]]
}
# A: the Armada identity's argument prefix.
A="\"who\":\"armada\""
SHOT_N=0
# shot_armada NAME / shot_app NAME — numbered screenshots of each UI.
shot_armada() { SHOT_N=$((SHOT_N + 1)); ui shot "{$A,\"path\":\"$SHOTS/$(printf '%02d' $SHOT_N)-armada-$1.png\"}" >/dev/null; info "shot $(printf '%02d' $SHOT_N)-armada-$1.png"; }
shot_app() { SHOT_N=$((SHOT_N + 1)); drive shot "$SHOTS/$(printf '%02d' $SHOT_N)-app-$1.png"; info "shot $(printf '%02d' $SHOT_N)-app-$1.png"; }

ui login "{$A,\"nsec\":\"$ARMADA_NSEC\",\"pubkey\":\"$ARMADA_HEX\"}" >/dev/null || { fail_msg "Armada login failed"; exit 1; }

# --- the Amethyst desktop app ---------------------------------------------------
DRIVE="$REPO_ROOT/tools/desktop-run/Drive.java"
drive() { DISPLAY="$AMETHYST_DISPLAY" java "$DRIVE" "$@" 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS'; }
step "starting the desktop app (local only, signed up on $RELAY_URL)"
APP_LOG="$AMETHYST_RUN_DIR/app.log"
AMETHYST_LOCAL_RELAYS="$RELAY_URL" JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} $HOSTS_OPT" \
  "$REPO_ROOT/tools/desktop-run/run-headless.sh" start --fresh --local-only --signup "Amethyst Tester" >>"$LOG_FILE" 2>&1 \
  || { fail_msg "the desktop app did not start (see $APP_LOG)"; tail -20 "$LOG_FILE" >&2; exit 1; }
APP_NSEC_FILE="$AMETHYST_RUN_DIR/profile/signup.nsec"
[[ -s "$APP_NSEC_FILE" ]] || { fail_msg "no signup.nsec in $AMETHYST_RUN_DIR/profile"; exit 1; }
amy_as app init --nsec "$(tr -d '[:space:]' <"$APP_NSEC_FILE")" >/dev/null
APP_HEX="$(amy_as app whoami | jq -r .hex)"
APP_NPUB="$(amy_as app whoami | jq -r .npub)"
info "app user $APP_NPUB"

# --- results -----------------------------------------------------------------
result() {
  local id="$1" st="$2" ev="$3"
  case "$st" in
    pass) pass_msg "$id — $ev" ;;
    fail) fail_msg "$id — $ev" ;;
    gap)  skip_msg "$id — GAP: $ev" ;;
  esac
  record_result "$id" "$st" "$ev"
}
check() { if [[ $1 -eq 0 ]]; then result "$2" pass "$3"; else result "$2" fail "$4"; fi; }
# amy's error: its last JSON line, since a notice (AMY_LOCAL_ONLY: refusing …) may land after it.
err_of() { { grep '^{' "$LAST_ERR" || grep -v '^Picked up' "$LAST_ERR"; } | tail -1 | head -c 300; }

# --- the app's screen, by coordinates ------------------------------------------------------
# Drive.java clicks screen pixels, read off screenshots of the wide shell (drawer + tabs) at
# 1600x1000; another AMETHYST_SCREEN moves every target. Each tap names what it hits.
tap() { local what="$1"; shift; printf '$ app tap %s (%s)\n' "$what" "$*" >>"$LOG_FILE"; drive "$@" >>"$LOG_FILE"; }
app_type() { printf '$ app type %s\n' "$1" >>"$LOG_FILE"; drive type "$1" >>"$LOG_FILE"; }
# The relay's dotted name is not local (RelayUrlNormalizer.isLocalHost), so the app's default
# Tor policy routes the account's own relays through its internal Tor, which `--local-only`
# leaves no way out: switch Tor off in Privacy options (the onion under the drawer).
# With no OS keyring the app keeps the new account's post-quantum seed in the NIP-49 password
# file and first asks for a password, in a dialog over the Import screen (marmot-ui-pqid.sh
# answers the same one, at the same coordinates).
for _ in $(seq 1 20); do
  grep -aq "No OS keyring; keys go to the password file" "$APP_LOG" 2>/dev/null && break
  sleep 1
done
if grep -aq "No OS keyring; keys go to the password file" "$APP_LOG" 2>/dev/null; then
  drive sleep 2000 >>"$LOG_FILE"
  tap "key password" click 800 490 ";" type "armada-ui-key-password" ";" \
    click 800 570 ";" type "armada-ui-key-password" ";" click 800 640 ";" sleep 3000
fi
tap "skip Import Follow List" click 974 909 ";" sleep 1500
tap "dismiss key backup banner" click 818 272 ";" sleep 500
tap "drawer to its end" scroll 260 800 40 ";" sleep 800
tap "Tor onion › Privacy options" click 258 935 ";" sleep 1500
tap "Active Tor Engine: Off" click 615 214 ";" sleep 4000
shot_app tor-off
# With Tor off the app reaches the relay and publishes the sign-up's lists; Armada's invite
# needs its kind 10050.
out=$(amy_until app '.count > 0' 30 fetch --kind 10050 --author "$APP_HEX" --relay "$RELAY_URL") \
  || { fail_msg "the app never published its DM inbox list (kind 10050) on $RELAY_URL: $(err_of)"; exit 1; }

APP_CID="" ARMADA_CID=""
# u1: Armada's wizard creates a community; its Invite dialog sends the app user a Direct Invite.
if want u1 || want u2 || want u3 || want u4; then
  banner "u1-u4: Armada's community, the app joins"
  ui goto "{$A,\"path\":\"/create\"}" >/dev/null
  ui fill "{$A,\"label\":\"Community name\",\"value\":\"Armada UI Harbor\"}" >/dev/null
  for _ in 1 2 3; do ui click "{$A,\"role\":\"button\",\"name\":\"Continue\",\"exact\":true}" >/dev/null; done
  ui click "{$A,\"role\":\"button\",\"name\":\"Create encrypted community\"}" >/dev/null
  ui wait "{$A,\"css\":\"main textarea\",\"ms\":60000}" >/dev/null
  ARMADA_CID=$(ui url "{$A}" | jq -r '.url' | sed -nE 's#.*/c/([0-9a-f]{64}).*#\1#p')
  ui click "{$A,\"role\":\"button\",\"name\":\"Community menu\"}" >/dev/null
  ui click "{$A,\"text\":\"Invite people\",\"exact\":true}" >/dev/null
  ui fill "{$A,\"label\":\"Search people\",\"value\":\"$APP_NPUB\"}" >/dev/null
  ui click "{$A,\"role\":\"button\",\"name\":\"npub1\",\"re\":true}" >/dev/null
  out=$(ui wait-text "{$A,\"all\":[\"Invite sent\"],\"ms\":30000}"); rc=$?
  shot_armada invite-sent
  check $rc u1-armada-creates-and-invites "Armada UI Harbor ${ARMADA_CID:0:12}, Direct Invite sent to the app user" "$(printf '%s' "$out" | head -c 300)"
  # Close the invite dialog (Escape first clears its search field), then post from the composer.
  ui press "{$A,\"key\":\"Escape\"}" >/dev/null
  ui press "{$A,\"key\":\"Escape\"}" >/dev/null
  [[ "$(ui count "{$A,\"role\":\"dialog\"}" | jq -r '.value.count // .count // 0')" == 0 ]] \
    || ui click "{$A,\"role\":\"button\",\"name\":\"Close\",\"ms\":5000}" >/dev/null
  ui type "{$A,\"css\":\"main textarea\",\"value\":\"hello from the Armada UI\"}" >/dev/null
  ui press "{$A,\"css\":\"main textarea\",\"key\":\"Enter\"}" >/dev/null
  ui wait-text "{$A,\"css\":\"main\",\"all\":[\"hello from the Armada UI\"],\"ms\":20000}" >/dev/null || warn "Armada's own message is not on its screen"

  # u2: Concord Channels lists the invite; Accept joins and opens the community.
  tap "drawer › Concord Channels" click 238 400 ";" sleep 4000
  shot_app invite-card
  tap "invite card › Accept" click 977 271 ";" sleep 6000
  shot_app joined
  amy_as app concord import >/dev/null
  out=$(amy_until app "[..|strings]|index(\"$ARMADA_CID\")" 10 concord list); rc=$?
  check $rc u2-app-accepts-direct-invite "the app's Community List holds ${ARMADA_CID:0:12}" "$(printf '%s' "$out" | head -c 300) $(err_of)"

  # u3: Armada's message in the app; the app's reply in Armada.
  tap "channel #general" click 520 170 ";" sleep 3000
  shot_app armada-message
  tap "composer" click 880 916
  app_type "hello from the Amethyst app"
  tap "send" key enter ";" sleep 3000
  out=$(ui wait-text "{$A,\"css\":\"main\",\"all\":[\"hello from the Armada UI\",\"hello from the Amethyst app\"],\"ms\":60000}"); rc=$?
  shot_armada app-reply
  check $rc u3-messages-both-ways "Armada shows the app's reply under its own message (the app side: see the app-armada-message shot)" "$(printf '%s' "$out" | head -c 300)"

  # u4: Armada reacts to the app's message; the app edits it and reacts to Armada's.
  ui hover "{$A,\"text\":\"hello from the Amethyst app\",\"exact\":true}" >/dev/null
  ui click "{$A,\"role\":\"button\",\"name\":\"React with ❤️\"}" >/dev/null
  drive sleep 3000 >/dev/null
  shot_app armada-reaction
  # The tally is keyed by the reaction's content: "❤️" (Armada writes "+" only for 👍).
  out=$(amy_until app '[.messages[]?.reactions // {} | keys[]] | map(select(contains("❤"))) | length > 0' 10 concord read "$ARMADA_CID" general); rc=$?
  check $rc u4a-armada-reaction-to-app "the app account tallies Armada's ❤️ on its message; the app draws it (see the app-armada-reaction shot)" "amy tallies $(printf '%s' "$out" | jq -c '[.messages[]? | {content, reactions}]' 2>/dev/null | head -c 300) $(err_of)"
  tap "own message › menu" rclick 975 797 ";" sleep 1000
  tap "menu › Edit" click 532 835 ";" sleep 1200
  tap "composer" click 900 916 ";" key ctrl+a
  app_type "hello from the Amethyst app (edited)"
  tap "save edit" key enter ";" sleep 3000
  out=$(ui wait-text "{$A,\"css\":\"main\",\"all\":[\"hello from the Amethyst app (edited)\"],\"ms\":60000}"); rc=$?
  check $rc u4b-app-edit-to-armada "Armada shows the app's edit" "$(printf '%s' "$out" | head -c 300)"
  tap "Armada's message › menu" rclick 820 715 ";" sleep 1000
  tap "menu › 😂" click 677 707 ";" sleep 3000
  shot_app edit-and-reaction
  rc=1
  for _ in $(seq 20); do
    out=$(ui eval "{$A,\"fn\":\"return [...document.querySelectorAll('main [aria-label]')].map(b => b.getAttribute('aria-label')).filter(t => /reaction/.test(t))\"}")
    printf '%s' "$out" | jq -e '.value|index("😂, 1 reaction")' >/dev/null 2>&1 && { rc=0; break; }
    sleep 2
  done
  shot_armada edit-and-reaction
  check $rc u4c-app-reaction-to-armada "Armada shows the app's 😂 on its message" "$(printf '%s' "$out" | head -c 300)"
fi

# u5: the app creates a community and invites the Armada user by npub.
if want u5 || want u6 || want u7; then
  banner "u5-u7: the app's community, Armada joins, the app bans"
  tap "tab Concord Channels" click 740 70 ";" sleep 1500
  tap "new community (+)" click 1005 876 ";" sleep 2000
  tap "Name" click 800 393
  app_type "Amethyst UI Harbor"
  tap "Create" click 1153 166 ";" sleep 5000
  tap "community menu" click 662 116 ";" sleep 1000
  tap "Invite by npub…" click 758 264 ";" sleep 1200
  tap "Name, npub or NIP-05" click 800 509
  app_type "$ARMADA_NPUB"
  drive sleep 2500 >/dev/null
  tap "pick the match" click 800 541 ";" sleep 800
  tap "Send invite" click 907 586 ";" sleep 4000
  shot_app invited-armada
  tap "Done" click 885 600 ";" sleep 800
  amy_as app concord import >/dev/null
  out=$(amy_until app '[..|strings]|index("Amethyst UI Harbor")' 10 concord list); rc=$?
  check $rc u5-app-creates-and-invites "the app's Community List holds Amethyst UI Harbor" "$(printf '%s' "$out" | head -c 300) $(err_of)"

  # u6: Armada's message requests hold the invite; Accept joins; messages both ways.
  ui goto "{$A,\"path\":\"/dm\"}" >/dev/null
  ui click "{$A,\"text\":\"Message requests\"}" >/dev/null
  ui click "{$A,\"text\":\"Amethyst UI Harbor\"}" >/dev/null
  shot_armada invite-request
  ui click "{$A,\"role\":\"button\",\"name\":\"Accept invite\"}" >/dev/null
  out=$(ui wait "{$A,\"css\":\"main textarea\",\"ms\":90000}"); rc=$?
  APP_CID=$(ui url "{$A}" | jq -r '.url' | sed -nE 's#.*/c/([0-9a-f]{64}).*#\1#p')
  ui type "{$A,\"css\":\"main textarea\",\"value\":\"Armada joined the app community\"}" >/dev/null
  ui press "{$A,\"css\":\"main textarea\",\"key\":\"Enter\"}" >/dev/null
  tap "channel #general" click 470 170 ";" sleep 3000
  tap "composer" click 880 916
  app_type "welcome, Armada"
  tap "send" key enter ";" sleep 3000
  shot_app armada-joined
  out=$(ui wait-text "{$A,\"css\":\"main\",\"all\":[\"welcome, Armada\"],\"ms\":60000}"); rc2=$?
  shot_armada app-community
  [[ $rc -eq 0 && -n "$APP_CID" ]]; check $? u6-armada-accepts-app-invite "Armada joined ${APP_CID:0:12} from its message requests" "$(printf '%s' "$out" | head -c 300)"
  out=$(amy_until app '[..|strings]|index("Armada joined the app community")' 10 concord read "$APP_CID" general); rc=$?
  [[ $rc -eq 0 && $rc2 -eq 0 ]]; check $? u6b-messages-both-ways "Armada shows the app's welcome; the app account reads Armada's message (see app-armada-joined)" "$(printf '%s' "$out" | head -c 300) $(err_of)"

  # u7: the owner bans the Armada member from Members; Armada drops the community.
  tap "community menu" click 662 116 ";" sleep 800
  tap "Members" click 737 168 ";" sleep 2500
  tap "Armada member ⋮" click 1017 238 ";" sleep 800
  tap "Ban" click 1038 434 ";" sleep 1500
  shot_app ban-confirm
  tap "confirm Ban" click 1026 572 ";" sleep 1000
  rc=1
  for _ in $(seq 45); do
    out=$(ui eval "{$A,\"fn\":\"return { gone: !document.querySelector('a[href^=\\\"/c/$APP_CID\\\"]'), text: document.body.innerText.includes('Removed from community') }\"}")
    printf '%s' "$out" | jq -e '.value.gone or .value.text' >/dev/null 2>&1 && { rc=0; break; }
    sleep 2
  done
  shot_armada banned
  shot_app banned
  check $rc u7-app-ban-to-armada "Armada dropped ${APP_CID:0:12} after the app's ban" "$(printf '%s' "$out" | head -c 300)"
fi

print_summary
FAILS=$(awk -F'\t' '$2=="fail"' "$RESULTS_FILE" | wc -l)
printf '  screenshots: %s\n  Armada %s, Amethyst %s\n\n' "$SHOTS" "$ARMADA_COMMIT" "$AMY_COMMIT"
[[ "$FAILS" -eq 0 ]]
