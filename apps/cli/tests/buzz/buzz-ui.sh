#!/usr/bin/env bash
#
# buzz-ui.sh — the Amethyst desktop app and amy on a REAL block/buzz relay (upstream's
# buzz-relay on Postgres + Redis + MinIO, started by buzz-relay-interop.sh --serve-only).
# Nothing reaches public relays: the app runs --local-only with a fresh --signup account
# whose only relay is the local buzz-relay, and Chrome (the web leg) may reach 127.0.0.1 only.
#
#   buzz-ui.sh start   start the relay, seed a workspace with amy (an open chat channel with a
#                      message, an admin-only-adds channel, a group), mint an invite, open
#                      the app. The app's own invite screen claims it: its Continue opens the
#                      link in the app's browser, or, without one, the system browser, which
#                      here is an xdg-open shim that runs Buzz's web invite page (--web-dir)
#                      in headless Chrome with the app's key behind NIP-07 (Playwright), or
#                      else claims over HTTP with the app's key.
#   buzz-ui.sh drive   click through the app (1600x1000 screen): with the workspace members-only,
#                      the app's key is refused until its invite; paste the invite link in
#                      search, Continue, Open workspace; the channel list shows the groups and
#                      the unlisted channel, and a private channel appears and goes as amy adds
#                      and removes the app; open the chat channel, join, post; the admin-only
#                      channel; a mention in Notifications; the reports screen resolves two
#                      reports. Screenshots in STATE_DIR/shots; amy checks each step on the relay.
#   buzz-ui.sh check   amy reads the chat channel: did the app's message arrive? It answers
#                      with a reply the app should show.
#   buzz-ui.sh run     start, drive, stop; prints the results table (exit 1 on a failure).
#   buzz-ui.sh stop    stop the app, the relay and its containers.
#
# Options (start/run): --relay-bin PATH (buzz-relay binary)  --buzz-src DIR (its checkout)
#   --web-dir DIR (Buzz's built web/dist)  --cli-bin PATH (upstream's buzz CLI: B posts a
#   picture with it)  --port N (7850; health N+1, metrics N+2,
#   Postgres N+3, Redis N+4, MinIO N+5)  --screen WxHxD (passed to the app)
#
# Environment: AMETHYST_DISPLAY / AMETHYST_RUN_DIR (as run-headless.sh), AMY_BIN,
# BUZZ_PW_MODULES (node_modules with playwright-core + nostr-tools, for --web-dir), CHROME.
#
# The app runs headless through tools/desktop-run/run-headless.sh; drive it yourself with
# tools/desktop-run/Drive.java on the DISPLAY it prints, or let `drive` do it.

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../../.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-buzz-ui"
LOG_DIR="$STATE_DIR/logs"
LOG_FILE="$LOG_DIR/run.log"
RESULTS_FILE="$STATE_DIR/results.tsv"
SHOTS="$STATE_DIR/shots"
RELAY_STATE="$STATE_DIR/relay"
AMY_BIN="${AMY_BIN:-$REPO_ROOT/apps/cli/build/install/amy/bin/amy}"
HEADLESS="$REPO_ROOT/tools/desktop-run/run-headless.sh"
export AMETHYST_DISPLAY="${AMETHYST_DISPLAY:-:99}"
export AMETHYST_RUN_DIR="${AMETHYST_RUN_DIR:-/tmp/amethyst-desktop-run}"
PROJECT=buzz-ui

MODE="${1:-}"
[[ $# -gt 0 ]] && shift
RELAY_BIN=""; BUZZ_SRC=""; WEB_DIR=""; CLI_ARG=""; PORT=7850; SCREEN="${AMETHYST_SCREEN:-}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --relay-bin) RELAY_BIN="$2"; shift ;;
    --buzz-src) BUZZ_SRC="$2"; shift ;;
    --web-dir) WEB_DIR="$2"; shift ;;
    --cli-bin) CLI_ARG="$2"; shift ;;
    --port) PORT="$2"; shift ;;
    --screen) SCREEN="$2"; shift ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

# The browser shim runs `claim-url` while the run is going: keep its rows out of the run's
# results.jsonl (lib.sh empties that file when sourced); summary merges them in.
[[ "$MODE" == claim-url ]] && export RESULTS_JSONL="$STATE_DIR/results-claim.jsonl"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

stop_all() {
  "$HEADLESS" stop >/dev/null 2>&1 || true
  if [[ -f "$RELAY_STATE/serve.env" ]]; then
    # shellcheck disable=SC1091
    ( source "$RELAY_STATE/serve.env"
      kill "$RELAY_PID" 2>/dev/null; sleep 1; kill -9 "$RELAY_PID" 2>/dev/null
      docker compose -p "$PROJECT" -f "$COMPOSE_FILE" down -v >/dev/null 2>&1 )
  fi
}

load_env() {
  [[ -f "$RELAY_STATE/serve.env" ]] || { fail_msg "not started: no $RELAY_STATE/serve.env"; exit 1; }
  # shellcheck disable=SC1091
  source "$RELAY_STATE/serve.env"
  # shellcheck disable=SC1091
  source "$STATE_DIR/ui.env"
}

OUT=""; RC=0
amy_as() { # who args… (who = A, B, or APP)
  local who="$1"; shift
  local home; [[ "$who" == APP ]] && home="$STATE_DIR/home-app" || home="$RELAY_STATE/home-$who"
  OUT=$(HOME="$home" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>>"$LOG_DIR/amy.err"); RC=$?
  { printf '[%s rc=%s] amy %s\n' "$who" "$RC" "$*"; printf '%s\n' "$OUT"; } >>"$LOG_FILE"
}
j() { printf '%s' "$OUT" | jq -r "$1" 2>/dev/null; }

nip98() { # who method url body: a base64 NIP-98 event signed by amy as WHO
  local tags="[[\"u\",\"$3\"],[\"method\",\"$2\"]"
  [[ -n "$4" ]] && tags="$tags,[\"payload\",\"$(printf '%s' "$4" | sha256sum | cut -d' ' -f1)\"]"
  amy_as "$1" event --kind 27235 --tags "$tags]"
  printf '%s' "$OUT" | jq -c .event | base64 -w0
}

pass() { pass_msg "$1 — $2"; record_result "$1" pass "$2"; }
fail() { fail_msg "$1 — $2"; record_result "$1" fail "$2"; }

do_start() {
  stop_all
  rm -rf "$STATE_DIR"
  mkdir -p "$LOG_DIR" "$SHOTS" "$STATE_DIR/home-app"
  : >"$LOG_FILE"; : >"$RESULTS_FILE"
  command -v jq >/dev/null || { fail_msg "jq is required"; exit 1; }
  [[ -x "$AMY_BIN" ]] || { fail_msg "amy missing at $AMY_BIN (./gradlew :cli:installDist)"; exit 1; }

  step "starting buzz-relay on :$PORT"
  local args=(--serve-only --port "$PORT")
  [[ -n "$RELAY_BIN" ]] && args+=(--relay-bin "$RELAY_BIN")
  [[ -n "$BUZZ_SRC" ]] && args+=(--buzz-src "$BUZZ_SRC")
  [[ -n "$WEB_DIR" ]] && args+=(--web-dir "$WEB_DIR")
  [[ -n "$CLI_ARG" ]] && args+=(--cli-bin "$CLI_ARG")
  BUZZ_STATE_DIR="$RELAY_STATE" BUZZ_COMPOSE_PROJECT="$PROJECT" AMY_BIN="$AMY_BIN" \
    BUZZ_PG_PORT=$((PORT + 3)) BUZZ_REDIS_PORT=$((PORT + 4)) BUZZ_MINIO_PORT=$((PORT + 5)) \
    "$SCRIPT_DIR/buzz-relay-interop.sh" "${args[@]}" >>"$LOG_FILE" 2>&1 \
    || { fail_msg "relay did not start (see $LOG_FILE)"; tail -n 20 "$LOG_FILE" >&2; exit 1; }
  # shellcheck disable=SC1091
  source "$RELAY_STATE/serve.env"
  info "relay $RELAY (pid $RELAY_PID)"

  step "seeding the workspace with amy"
  local tag=$RANDOM
  CHAT_NAME="ui-chat-$tag"; ADMIN_NAME="ui-admin-adds-$tag"; GROUP_NAME="ui-group-$tag"
  amy_as A relaygroup create "$RELAY" --name "$CHAT_NAME" --about "chat between amy and the app"
  CHAT=$(j '.group_id // empty')
  amy_as A relaygroup create "$RELAY" --name "$ADMIN_NAME" --about "only owners and admins add people" --admin-adds
  ADMIN=$(j '.group_id // empty')
  amy_as A relaygroup create "$RELAY" --name "$GROUP_NAME" --group
  GROUP=$(j '.group_id // empty')
  [[ -n "$CHAT" && -n "$ADMIN" ]] || { fail_msg "could not create the channels (see $LOG_FILE)"; exit 1; }
  amy_as A buzz post "$RELAY" "$CHAT" "hello from amy A"
  amy_as B relaygroup join "$RELAY" "$CHAT"
  amy_as B buzz post "$RELAY" "$CHAT" "and hello from amy B"
  amy_as A buzz post "$RELAY" "$ADMIN" "announcement in the admin-only channel"
  # A picture from Buzz's own client (an imeta attachment in its Blossom store, behind Blossom
  # read auth): the app has to sign its image loads to show it.
  if [[ -n "${CLI_BIN:-}" && -x "${CLI_BIN:-}" ]]; then
    python3 -I -c 'import sys,zlib,struct
w=h=48
raw=b"".join(b"\x00"+b"".join(bytes([200,(x*5)%256,(y*5)%256]) for x in range(w)) for y in range(h))
c=lambda t,d: struct.pack(">I",len(d))+t+d+struct.pack(">I",zlib.crc32(t+d)&0xffffffff)
open(sys.argv[1],"wb").write(b"\x89PNG\r\n\x1a\n"+c(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+c(b"IDAT",zlib.compress(raw))+c(b"IEND",b""))' "$STATE_DIR/picture.png"
    BUZZ_PRIVATE_KEY="$NSEC_B" BUZZ_RELAY_URL="$HTTP" "$CLI_BIN" messages send --channel "$CHAT" \
      --content "a picture from buzz-cli" --file "$STATE_DIR/picture.png" >>"$LOG_FILE" 2>&1 \
      && info "buzz-cli (B) posted a picture" || info "buzz-cli picture post failed (see $LOG_FILE)"
  fi

  local body='{}'
  local mint
  mint=$(curl -s -X POST "$HTTP/api/invites" -H 'Content-Type: application/json' \
    -H "Authorization: Nostr $(nip98 A POST "$HTTP/api/invites" "$body")" -d "$body")
  INVITE=$(jq -r '.url // empty' <<<"$mint")
  [[ -n "$INVITE" ]] || { fail_msg "invite mint failed: $mint"; exit 1; }
  info "invite $INVITE"

  # The app's invite screen hands the link to the system browser when it has no in-app one
  # (DesktopBrowser falls back to xdg-open on Linux). This xdg-open, first on the app's PATH,
  # plays that browser: `claim-url` below. It must not reach the real one, which could open
  # anything on the machine.
  mkdir -p "$STATE_DIR/bin"
  cat >"$STATE_DIR/bin/xdg-open" <<SHIM
#!/usr/bin/env bash
printf '%s\\n' "\$1" >>"$STATE_DIR/opened-urls.txt"
CLAIM_URL="\$1" AMETHYST_RUN_DIR="$AMETHYST_RUN_DIR" AMY_BIN="$AMY_BIN" BUZZ_PW_MODULES="\${BUZZ_PW_MODULES:-${BUZZ_PW_MODULES:-}}" \\
  "$SCRIPT_DIR/buzz-ui.sh" claim-url >>"$LOG_DIR/claim.log" 2>&1 &
SHIM
  chmod +x "$STATE_DIR/bin/xdg-open"

  step "starting the desktop app (--local-only --signup) on $RELAY"
  [[ -n "$SCREEN" ]] && export AMETHYST_SCREEN="$SCREEN"
  PATH="$STATE_DIR/bin:$PATH" AMETHYST_LOCAL_RELAYS="$RELAY" "$HEADLESS" start --fresh --local-only --signup "Buzz UI" >>"$LOG_FILE" 2>&1 \
    || { fail_msg "the app did not start (see $LOG_FILE)"; tail -n 20 "$LOG_FILE" >&2; exit 1; }
  local nsec_file="$AMETHYST_RUN_DIR/profile/signup.nsec"
  for _ in $(seq 1 30); do [[ -s "$nsec_file" ]] && break; sleep 1; done
  [[ -s "$nsec_file" ]] || { fail_msg "no $nsec_file after sign-up"; exit 1; }
  local app_nsec; app_nsec=$(tr -d '[:space:]' <"$nsec_file")
  amy_as APP key public "$app_nsec"
  APP_HEX=$(j .pubkey)
  amy_as APP init --nsec "$app_nsec"
  amy_as APP relay add "$RELAY"
  info "app account $APP_HEX"

  # An unlisted channel the app's account is in (hidden from Browse, listed for its members, with
  # an "Unlisted" marker), and a private one the drive adds the app to and removes it from live.
  UNL_NAME="ui-unlisted-$tag"; LIVE_NAME="ui-live-$tag"
  amy_as A relaygroup create "$RELAY" --name "$UNL_NAME" --about "unlisted: members only see it" --unlisted
  UNL=$(j '.group_id // empty')
  [[ -n "$UNL" ]] && amy_as A relaygroup put-user "$RELAY" "$UNL" "$APP_HEX"
  amy_as A relaygroup create "$RELAY" --name "$LIVE_NAME" --about "the drive adds and removes the app" --private
  LIVE=$(j '.group_id // empty')
  # An open channel the app never opens: a mention there reaches it only through NIP-LM.
  MENT_NAME="ui-mention-$tag"
  amy_as A relaygroup create "$RELAY" --name "$MENT_NAME" --about "the app never opens this one"
  MENT=$(j '.group_id // empty')
  [[ -n "$MENT" ]] && amy_as B relaygroup join "$RELAY" "$MENT"

  {
    printf 'CHAT=%q\nADMIN=%q\nGROUP=%q\nCHAT_NAME=%q\nADMIN_NAME=%q\nGROUP_NAME=%q\nINVITE=%q\nAPP_HEX=%q\nWEB_DIR=%q\n' \
      "$CHAT" "$ADMIN" "$GROUP" "$CHAT_NAME" "$ADMIN_NAME" "$GROUP_NAME" "$INVITE" "$APP_HEX" "$WEB_DIR"
    printf 'UNL=%q\nUNL_NAME=%q\nLIVE=%q\nLIVE_NAME=%q\nMENT=%q\nMENT_NAME=%q\n' "$UNL" "$UNL_NAME" "$LIVE" "$LIVE_NAME" "$MENT" "$MENT_NAME"
  } >"$STATE_DIR/ui.env"

  cat <<EOF

  relay      $RELAY  (owner A = ${HEX_A})
  invite     $INVITE
  channels   $CHAT_NAME ($CHAT), $ADMIN_NAME ($ADMIN, admin-only adds), $GROUP_NAME (${GROUP:-none}, group)
  app        $APP_HEX on DISPLAY=$AMETHYST_DISPLAY (run dir $AMETHYST_RUN_DIR)

  Paste the invite link in the app's search, Continue, Open workspace, open $CHAT_NAME.
  Drive it:         $0 drive
  Check the chat:   $0 check
  Stop everything:  $0 stop
EOF
}

# The browser step of the app's invite screen. The app opens the invite link in the system
# browser (DesktopBrowser → xdg-open); start puts a shim first on the app's PATH that hands the
# link here. With --web-dir, Buzz's own invite page redeems it in headless Chrome with the app's
# key behind a NIP-07 provider (buzz-web-invite.mjs), as a browser with a signer extension
# would; without it the claim goes over HTTP, signed with the app's key.
do_claim() { # url
  load_env
  local url="$1" app_nsec; app_nsec=$(tr -d '[:space:]' <"$AMETHYST_RUN_DIR/profile/signup.nsec")
  printf 'xdg-open %s\n' "$url" >>"$LOG_FILE"
  case "$url" in */invite/*) ;; *) return 0 ;; esac
  if [[ -n "${WEB_DIR:-}" ]]; then
    local web
    web=$(CHROME="${CHROME:-$(command -v google-chrome || command -v chromium || command -v chromium-browser)}" \
      BUZZ_PW_MODULES="${BUZZ_PW_MODULES:-}" node "$SCRIPT_DIR/buzz-web-invite.mjs" "$url" "$app_nsec" "$SHOTS" "$HTTP/open/channel/$CHAT" 2>>"$LOG_FILE")
    printf 'web: %s\n' "$web" >>"$LOG_FILE"
    if [[ "$(jq -r .claimed <<<"$web" 2>/dev/null)" == true && "$(jq -r .pubkey <<<"$web" 2>/dev/null)" == "$APP_HEX" ]]; then
      pass app-invite-web-claim "the app's Continue opened Buzz's invite page, which claimed it with the app's key (shots/invite.png, joined.png)"
    else
      fail app-invite-web-claim "web claim: $web"
    fi
    local href; href=$(jq -r '.open_href // empty' <<<"$web" 2>/dev/null)
    [[ "$href" == "buzz://channel/$CHAT" ]] && pass web-open-link "the relay's /open/channel/<id> page hands off $href (shots/open.png)" \
      || fail web-open-link "open page href '$href'"
  else
    local claim_body claim; claim_body=$(jq -nc --arg c "${url##*/invite/}" '{code:$c}')
    claim=$(curl -s -X POST "$HTTP/api/invites/claim" -H 'Content-Type: application/json' \
      -H "Authorization: Nostr $(nip98 APP POST "$HTTP/api/invites/claim" "$claim_body")" -d "$claim_body")
    printf 'claim: %s\n' "$claim" >>"$LOG_FILE"
    [[ -n "$(jq -r '.status // empty' <<<"$claim" 2>/dev/null)" ]] && pass app-invite-http-claim "the app's Continue handed the link on; claimed over HTTP with the app's key" \
      || fail app-invite-http-claim "claim answered: $claim"
  fi
}

D() { DISPLAY="$AMETHYST_DISPLAY" java "$REPO_ROOT/tools/desktop-run/Drive.java" "$@" >>"$LOG_FILE" 2>&1; }
shot() { D shot "$SHOTS/$1.png"; info "screenshot $SHOTS/$1.png"; }

# Did WHO's read of CHANNEL show a message with this content (and, optionally, this author)?
seen() { # who channel content [author]
  amy_as "$1" buzz read "$RELAY" "$2" --limit 50
  local author="${4:-}"
  [[ "$(j "[.messages[]? | select(.content == \"$3\") | select(\"$author\" == \"\" or .author == \"$author\")] | length")" -ge 1 ]] 2>/dev/null
}

do_check() {
  load_env
  if seen A "$CHAT" "hi from the Amethyst app" "$APP_HEX"; then
    pass app-post-reaches-amy "amy A reads the app's message in $CHAT_NAME"
  else
    fail app-post-reaches-amy "amy A does not see the app's message in $CHAT_NAME"
  fi
  amy_as B buzz post "$RELAY" "$CHAT" "amy B answers the app"
  [[ $RC -eq 0 ]] && info "amy B answered in $CHAT_NAME"
}

summary() {
  local p f
  [[ -s "$STATE_DIR/results-claim.jsonl" && -n "${RESULTS_JSONL:-}" ]] && cat "$STATE_DIR/results-claim.jsonl" >>"$RESULTS_JSONL"
  p=$(awk -F'\t' '$2=="pass"' "$RESULTS_FILE" | wc -l); f=$(awk -F'\t' '$2=="fail"' "$RESULTS_FILE" | wc -l)
  printf '\n%s pass, %s fail (results %s, screenshots %s)\n' "$p" "$f" "$RESULTS_FILE" "$SHOTS"
  [[ $f -eq 0 ]]
}

case "$MODE" in
  start) do_start ;;
  check) do_check ;;
  claim-url) do_claim "${CLAIM_URL:-}" ;;
  drive) load_env; source "$SCRIPT_DIR/buzz-ui-drive.sh" ;;
  run) do_start; load_env; source "$SCRIPT_DIR/buzz-ui-drive.sh"; stop_all; summary; exit $? ;;
  stop) stop_all; echo stopped ;;
  *) sed -n '3,30p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 2 ;;
esac
