#!/usr/bin/env bash
#
# marmot-ui.sh — Marmot group chat between the Amethyst DESKTOP APP, driven
# through its real UI, and MDK's wn/wnd (the engine the White Noise apps
# embed, at MDK_PIN), on a relay this script starts itself (`amy serve`).
# Nothing reaches public relays: the app runs --local-only and signs up a fresh
# account whose every relay list names only the local relay.
#
#   marmot-ui.sh run     run the scenarios; screenshots land in state-ui/shots/
#   marmot-ui.sh start   set everything up and leave it running for a human:
#                        the app (logged in), the relay, wnd B and C
#   marmot-ui.sh stop    stop the app, wnd and the relay
#
# Options: --no-build          use the existing amy, wn/wnd and desktop build
#          --port N            relay port (7820); Blossom is not needed here
#          --scenarios "a b"   run a subset, in that order (names below)
#          --keep              leave the app, relay and daemons up after `run`
#
# Env: WN_REPO (MDK checkout, default state/mdk like the headless harness),
#      AMETHYST_DISPLAY / AMETHYST_RUN_DIR (passed to tools/desktop-run), and
#      AMETHYST_SCREEN, which must stay 1600x1000x24: clicks are coordinates.
#
# Scenarios (B and C are wn identities; "app" is the desktop account):
#   ui_01_wn_invites_app   B creates a group with the app; the app joins it with no accept
#                          step (Marmot has none) and shows B's message
#   ui_02_app_replies      the app types a message; B receives it
#   ui_03_reactions        B reacts to the app's message (visible in the app); the app reacts
#                          from the bubble's action sheet (B sees the emoji)
#   ui_04_reply            the app replies to B's message (B sees reply_to_message_id); B
#                          replies back (the app shows the quote)
#   ui_05_edit_delete      the app edits, then deletes its own message (B sees edit_count and
#                          deleted); B deletes its own message (the app shows it gone)
#   ui_06_app_creates      the app creates a group in the UI and adds B and C by npub in Group
#                          Info; both accept, and both receive the app's typed message
#   ui_07_remove_member    the app removes C in Group Info; C reads itself removed, B no longer
#                          lists C
#   ui_08_wn_leaves        B leaves the app's group; the app (the admin) commits it
#   ui_09_app_retention    the app creates a group with 1-day disappearing messages (wn reads
#                          86400), then changes it to 1 week in Group Info (wn reads 604800)
#   ui_10_app_disbands     the app disbands that group from Group Info; wn's disband-status
#                          reads disbanded
#   ui_11_app_leaves       the app leaves B's group from Group Info; B no longer lists it
#   ui_20 … ui_29          the account's post-quantum identity: the identity screen, a group's
#                          requirement, key-change alerts, held invites and a restart
#                          (marmot-ui-pqid.sh lists them)
#   ui_40 … ui_46          the account's post-quantum key between its devices (kind 478): the app
#                          links to wn daemons on its own key (marmot-ui-pqseed.sh lists them);
#                          only when wn runs 0x0020 (an MDK with #4310, see setup.sh)
#   ui_48_app_founds_pq_chat with wn AW linked, the app founds a chat and adds wn B: the app, AW and
#                          B all hold it on 0x0020 (same file)
#   ui_49_link_refused_offers_setting  a post-quantum app and a classical wn (marmot-matrix.sh cell
#                          A): the link is refused, explained, and the setting offered; off, it
#                          links (marmot-ui-matrix.sh)
#   ui_50_classical_app_links  a classical app (cells C and D): links to a classical wn at once; a
#                          post-quantum wn refuses, the setting is offered, on, it links (same file)
#
# Every scenario records pass/fail from the wn side (what B/C actually got)
# and saves a screenshot of what the app showed; read them. For what wn sends,
# the app side is checked twice: its log shows it decrypted the event, and the
# chat column of a screenshot taken before differs from one taken after (no
# OCR: a decrypted event that draws nothing fails, a wrong drawing does not).

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="${MARMOT_UI_STATE_DIR:-$SCRIPT_DIR/state-ui}"  # marmot-matrix.sh: one per cell
LOG_DIR="$STATE_DIR/logs"
SHOTS="$STATE_DIR/shots"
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
# setup.sh's PQ patch, applied when wn runs 0x0020, as in the headless harness.
WN_PQ_PATCH="$SCRIPT_DIR/patches/mdk-wn-ciphersuites-env.patch"
AMY_BIN="$REPO_ROOT/apps/cli/build/install/amy/bin/amy"

# 127.0.0.2, as in the headless harness: wnd takes ws:// only for loopback, and
# the app's --local-only lets the relay's host through its proxy.
RELAY_HOST="${RELAY_HOST:-127.0.0.2}"
RELAY_PORT=7820
RELAY_DATA="$STATE_DIR/relay"
# The loopback Blossom store for ui_16/ui_17. 127.0.0.1, which --local-only
# lets through like the relay's host.
BLOSSOM_HOST=127.0.0.1
BLOSSOM_PID=""

MODE="${1:-}"
[[ $# -gt 0 ]] && shift
NO_BUILD=0
KEEP=0
ONLY=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --port) RELAY_PORT="$2"; shift ;;
    --scenarios) ONLY="$2"; shift ;;
    --keep) KEEP=1 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done
RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
BLOSSOM_PORT=$(( RELAY_PORT + 3 ))
BLOSSOM_URL="http://$BLOSSOM_HOST:$BLOSSOM_PORT"
export WN_ALLOW_LOOPBACK_BLOB_ENDPOINTS=1

export WN_ALLOW_LOOPBACK_RELAYS=1
# The app runs the post-quantum suite 0x0020 beside 0x0001 by default (AMETHYST_MARMOT_CIPHERSUITES
# overrides it); wn does when preflight (setup.sh) finds an MDK with #4310, which ui_40-ui_48
# (marmot-ui-pqseed.sh) need. WN_PQ_SUITES=1 builds an older MDK with its PQ feature instead.
if [[ "${WN_PQ_SUITES:-0}" == 1 ]]; then
  export MDK_PIN="${MDK_PIN:-073d7a32d339da9728af47c6c1059fd097a41af0}"
fi
export AMETHYST_SCREEN="${AMETHYST_SCREEN:-1600x1000x24}"
DISPLAY_NUM="${AMETHYST_DISPLAY:-:99}"
APP_RUN_DIR="${AMETHYST_RUN_DIR:-/tmp/amethyst-desktop-run}"
export AMETHYST_DISPLAY="$DISPLAY_NUM" AMETHYST_RUN_DIR="$APP_RUN_DIR"
HEADLESS="$REPO_ROOT/tools/desktop-run/run-headless.sh"
DRIVE="$REPO_ROOT/tools/desktop-run/Drive.java"

case "$MODE" in
  run|start|stop) ;;
  *) awk 'NR > 2 && /^#/ { sub(/^# ?/, ""); print; next } NR > 2 { exit }' "${BASH_SOURCE[0]}"; exit 2 ;;
esac

mkdir -p "$LOG_DIR" "$SHOTS" "$B_DIR/logs" "$C_DIR/logs"
: >"$LOG_FILE"
: >"$RESULTS_FILE"
INTEROP_SUITE=marmot-ui
# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"
# shellcheck source=setup.sh
source "$SCRIPT_DIR/setup.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"
# shellcheck source=marmot-ui-pqid.sh
source "$SCRIPT_DIR/marmot-ui-pqid.sh"
# shellcheck source=marmot-ui-pqseed.sh
source "$SCRIPT_DIR/marmot-ui-pqseed.sh"
# shellcheck source=marmot-ui-matrix.sh
source "$SCRIPT_DIR/marmot-ui-matrix.sh"
B_SOCKET="$(short_socket_path "$B_SOCKET")"
C_SOCKET="$(short_socket_path "$C_SOCKET")"

stop_all() {
  "$HEADLESS" stop >/dev/null 2>&1 || true
  stop_daemons
  stop_pqseed_daemons
  stop_ui_matrix_daemons
  # A store a kept run (`start`, `--keep`) left up: its pid is in the state dir.
  [[ -z "${BLOSSOM_PID:-}" && -s "$STATE_DIR/blossom/pid" ]] && BLOSSOM_PID=$(cat "$STATE_DIR/blossom/pid")
  stop_blossom
  rm -f "$STATE_DIR/blossom/pid"
  stop_local_relay
}

if [[ "$MODE" == stop ]]; then stop_all; echo stopped; exit 0; fi

# --- driving the app ---------------------------------------------------------
# Coordinates are for the 1600x1000 screen, where the window is 1380x920 at
# (110, 40) and the shell is the wide one (drawer on the left). Read them off a
# screenshot when the layout moves.
drive() { DISPLAY="$DISPLAY_NUM" java "$DRIVE" "$@" 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS' >>"$LOG_FILE"; }
SHOT_N=0
LAST_SHOT=""
shot() {
  SHOT_N=$((SHOT_N + 1))
  local f; f="$SHOTS/$(printf '%02d' "$SHOT_N")-$1.png"
  drive shot "$f"
  LAST_SHOT="$f"
  info "screenshot: $f"
}
# An unnumbered screenshot to compare against: `before` evidence.
snap() { drive shot "$STATE_DIR/before.png"; printf '%s' "$STATE_DIR/before.png"; }
# Whether the chat column (x 460-1045, y 160-885) changed between two shots by
# more than a cursor blink: the machine-checkable half of "the app rendered it",
# since a decrypted event that draws nothing would still pass a log check.
CHAT_BOX=(460 160 1045 885)
region_changed() {
  python3 -I - "$1" "$2" "${CHAT_BOX[@]}" <<'PY'
import sys
from PIL import Image, ImageChops
a, b = Image.open(sys.argv[1]).convert("RGB"), Image.open(sys.argv[2]).convert("RGB")
box = tuple(int(v) for v in sys.argv[3:7])
diff = ImageChops.difference(a.crop(box), b.crop(box)).convert("L").point(lambda v: 255 if v > 24 else 0)
changed = diff.histogram()[255]
print(changed)
sys.exit(0 if changed > 400 else 1)
PY
}

# --- setup -------------------------------------------------------------------
APP_NPUB=""
APP_HEX=""

setup_wn() {
  start_daemon B "$B_DIR" "$B_SOCKET"
  start_daemon C "$C_DIR" "$C_SOCKET"
  ensure_identity B
  ensure_identity C
  local t
  for t in nip65 inbox key_package; do
    wn_b relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true
    wn_c relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true
  done
  wn_b keys publish >>"$LOG_FILE" 2>&1 || warn "wn_b keys publish failed"
  wn_c keys publish >>"$LOG_FILE" 2>&1 || warn "wn_c keys publish failed"
  # Names, so the app shows "White Noise B" rather than a generated name.
  wn_b profile update --name "White Noise B" --display-name "White Noise B" >>"$LOG_FILE" 2>&1 || warn "wn_b profile update failed"
  wn_c profile update --name "White Noise C" --display-name "White Noise C" >>"$LOG_FILE" 2>&1 || warn "wn_c profile update failed"
}

start_app() {
  step "starting the desktop app (sign-up, local relay only) on DISPLAY=$DISPLAY_NUM"
  local args=(start --fresh --local-only --signup "Amethyst UI")
  # AWT's own file dialog, not GTK's: with no window manager the GTK chooser never
  # gets the keyboard focus, so a typed path never reaches it (ui_17).
  JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dsun.awt.disableGtkFileDialogs=true" \
    AMETHYST_LOCAL_RELAYS="$RELAY_URL" "$HEADLESS" "${args[@]}" 2>&1 | tee -a "$LOG_FILE" | tail -2 >&2
  local nsec_file="$APP_RUN_DIR/profile/signup.nsec"
  [[ -s "$nsec_file" ]] || { fail_msg "the app wrote no $nsec_file (see $APP_RUN_DIR/app.log)"; return 1; }
  APP_NPUB=$("$AMY_BIN" --json key public "$(cat "$nsec_file")" 2>>"$LOG_FILE" | jq -r '.npub')
  APP_HEX=$("$AMY_BIN" --json key public "$(cat "$nsec_file")" 2>>"$LOG_FILE" | jq -r '.pubkey')
  [[ -n "$APP_NPUB" && "$APP_NPUB" != null ]] || { fail_msg "could not read the app's npub"; return 1; }
  info "app npub: $APP_NPUB"
  save_state APP_NPUB "$APP_NPUB"
}

# The app's Blossom server list (kind 10063) names only the loopback store, so
# its uploads (ui_17) stay on this machine. Signed with the app's own key.
publish_app_blossom_list() {
  [[ -n "${BLOSSOM_PID:-}" ]] || return 0
  local home="$STATE_DIR/app-amy" nsec_file="$APP_RUN_DIR/profile/signup.nsec"
  # A fresh amy home: one a previous run left holds that run's app key, and `init` keeps it.
  rm -rf "$home"; mkdir -p "$home"
  HOME="$home" "$AMY_BIN" --account app --secret-backend plaintext --json init --nsec "$(cat "$nsec_file")" >>"$LOG_FILE" 2>&1 || true
  HOME="$home" "$AMY_BIN" --account app --secret-backend plaintext --json event --kind 10063 \
    --tags "[[\"server\",\"$BLOSSOM_URL/\"]]" --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 \
    || warn "could not publish the app's Blossom list"
}

# The app publishes its KeyPackage at login; B must find it before inviting.
wait_app_keypackage() {
  local deadline=$(( $(date +%s) + ${1:-120} )) ev
  while [[ $(date +%s) -lt $deadline ]]; do
    ev=$(wn_b --json keys check "$APP_NPUB" 2>/dev/null \
           | jq -r '.result.key_package.key_package_event_id // .result.event_id // empty' 2>/dev/null)
    [[ -n "$ev" && "$ev" != null ]] && { info "B sees the app's KeyPackage $ev"; return 0; }
    sleep 3
  done
  return 1
}

# --- app-side evidence ----------------------------------------------------------
APP_LOG="$APP_RUN_DIR/app.log"
# Whether the app's log has gained a line matching the ERE $1 since $2 lines.
app_log_since() { tail -n "+$(( $2 + 1 ))" "$APP_LOG" 2>/dev/null | grep -Eq "$1"; }
app_log_lines() { wc -l <"$APP_LOG" 2>/dev/null || echo 0; }
# Wait up to $3 s for the app log to gain a line matching $1 after line $2.
wait_app_log() {
  local deadline=$(( $(date +%s) + ${3:-60} ))
  while [[ $(date +%s) -lt $deadline ]]; do
    app_log_since "$1" "$2" && return 0
    sleep 2
  done
  return 1
}
# The app decrypted an inner event of kind $1 from $2 (hex) after log line $3.
wait_app_inner() { wait_app_log "innerKind=$1 innerId=[0-9a-f]+… author=${2:0:8}" "$3" "${4:-60}"; }

# B's timeline row (JSON) for the message whose plaintext contains $2, in group $1.
b_row() {
  wn_b --json messages timeline list "$1" --limit 50 2>/dev/null | jq_list messages \
    | jq -c --arg n "$2" 'select((.plaintext // .content // "") | contains($n))' 2>/dev/null | tail -n 1
}
# Poll b_row until the jq filter $3 holds on it (timeout $4 s). Echoes the last row.
wait_b_row() {
  local deadline=$(( $(date +%s) + ${4:-60} )) row=""
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(b_row "$1" "$2")
    if [[ -n "$row" ]] && printf '%s' "$row" | jq -e "$3" >/dev/null 2>&1; then
      printf '%s\n' "$row"; return 0
    fi
    sleep 2
  done
  printf '%s\n' "$row"
  return 1
}

# Poll B's timeline until the row with message id $2 reads deleted (timeout $3 s).
wait_b_deleted() {
  local deadline=$(( $(date +%s) + ${3:-60} ))
  [[ -n "$2" ]] || return 1
  while [[ $(date +%s) -lt $deadline ]]; do
    wn_b --json messages timeline list "$1" --limit 50 2>/dev/null | jq_list messages \
      | jq -e --arg id "$2" 'select(.message_id == $id and .deleted == true)' >/dev/null 2>&1 && return 0
    sleep 2
  done
  return 1
}

# --- UI steps --------------------------------------------------------------------
# Coordinates read off screenshots of the 1600x1000 wide shell.
ui_open_messages() { drive click 209 411 ";" sleep 2000; }
ui_open_first_chat() { ui_open_messages; drive click 537 169 ";" sleep 2500; }
ui_send() { drive click 900 916 ";" sleep 300 ";" type "$1" ";" sleep 300 ";" click 1055 916 ";" sleep 2500; }
# The action sheet of the newest bubble: own messages sit right, others' left.
ui_sheet_own() { drive rclick 1020 848 ";" sleep 1500; }
ui_sheet_other() { drive rclick 790 835 ";" sleep 1500; }
ui_more_options() { drive click 798 904 ";" sleep 1500; }

G1=""   # wn's MLS id of the group B founds (ui_01..ui_05)
G2=""   # wn's MLS id of the group the app founds (ui_06..ui_08)
G3=""   # wn's MLS id of the app's 1-day group (ui_09, ui_10)

ui_01_wn_invites_app() {
  RESULT_DIRECTION="wn->app"
  step "ui_01: B creates a group with the app in it"
  local mark out; mark=$(app_log_lines)
  out=$(wn_b --json groups create "WN Invites App" "$APP_NPUB" 2>>"$LOG_FILE") || {
    record_result ui_01_wn_invites_app fail "wn groups create failed"; return; }
  G1=$(printf '%s' "$out" | jq_group_id)
  # syncMetadataTo is logged on both Welcome paths: the classic one (444) and the
  # post-quantum one (442) MDK sends once every KeyPackage proves a key.
  if ! wait_app_log "syncMetadataTo: .* name=WN Invites App" "$mark" 90; then
    shot ui01-no-join; record_result ui_01_wn_invites_app fail "the app never joined (no Welcome processed)"; return
  fi
  ui_open_first_chat
  local before; before=$(snap)
  mark=$(app_log_lines)
  wn_b messages send "$G1" "hello from white noise" >>"$LOG_FILE" 2>&1 || {
    record_result ui_01_wn_invites_app fail "wn send failed"; return; }
  if ! wait_app_inner 9 "$B_HEX" "$mark" 60; then
    shot ui01-no-message; record_result ui_01_wn_invites_app fail "the app never decrypted B's message"; return
  fi
  drive sleep 2000
  shot ui01-wn-group-and-message
  region_changed "$before" "$LAST_SHOT" >>"$LOG_FILE" || {
    record_result ui_01_wn_invites_app fail "the app decrypted B's message but the chat did not change"; return; }
  record_result ui_01_wn_invites_app pass "joined on the Welcome with no accept step"
}

ui_02_app_replies() {
  RESULT_DIRECTION="app->wn"
  step "ui_02: the app types a message; B receives it"
  [[ -n "$G1" ]] || { record_result ui_02_app_replies skip "no group from ui_01"; return; }
  ui_send "hello from the amethyst desktop ui"
  shot ui02-app-sent
  if wait_for_message B "$G1" "hello from the amethyst desktop ui" 60; then
    record_result ui_02_app_replies pass
  else
    record_result ui_02_app_replies fail "B never received the typed message"
  fi
}

ui_03_reactions() {
  RESULT_DIRECTION="both"
  step "ui_03: reactions both ways"
  [[ -n "$G1" ]] || { record_result ui_03_reactions skip "no group from ui_01"; return; }
  local app_msg mark row
  app_msg=$(b_row "$G1" "hello from the amethyst desktop ui" | jq -r '.message_id // empty')
  [[ -n "$app_msg" ]] || { record_result ui_03_reactions fail "B has no row for the app's message"; return; }
  local before; before=$(snap)
  mark=$(app_log_lines)
  wn_b messages react "$G1" "$app_msg" "🌮" >>"$LOG_FILE" 2>&1 || true
  local inbound=pass
  wait_app_inner 7 "$B_HEX" "$mark" 60 || inbound=fail
  drive sleep 1500
  shot ui03-wn-reaction-on-app-message
  region_changed "$before" "$LAST_SHOT" >>"$LOG_FILE" || inbound=fail

  # The app reacts to a fresh message of B's (the newest bubble).
  mark=$(app_log_lines)
  wn_b messages send "$G1" "react to me please" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || true
  drive sleep 1500
  ui_sheet_other
  shot ui03-action-sheet
  drive click 521 707 ";" sleep 2500
  shot ui03-app-reacted
  if row=$(wait_b_row "$G1" "react to me please" '(.reactions.by_emoji // {}) | has("🚀")' 60); then
    [[ "$inbound" == pass ]] && record_result ui_03_reactions pass \
      || record_result ui_03_reactions fail "the app never decrypted or never drew B's reaction (the app's reached B)"
  else
    record_result ui_03_reactions fail "B shows no 🚀 on its message: ${row:-<no row>}"
  fi
}

ui_04_reply() {
  RESULT_DIRECTION="both"
  step "ui_04: the app replies to B's message; B replies back"
  [[ -n "$G1" ]] || { record_result ui_04_reply skip "no group from ui_01"; return; }
  local target row app_reply mark
  # A fresh message of B's, so the newest bubble carries no reaction chip.
  mark=$(app_log_lines)
  wn_b messages send "$G1" "reply to this one" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || true
  drive sleep 1500
  target=$(b_row "$G1" "reply to this one" | jq -r '.message_id // empty')
  ui_sheet_other
  drive click 531 832 ";" sleep 1000
  shot ui04-reply-mode
  ui_send "a reply from the amethyst ui"
  if ! row=$(wait_b_row "$G1" "a reply from the amethyst ui" '.reply_to_message_id != null' 60); then
    shot ui04-no-reply
    record_result ui_04_reply fail "B's row for the app's reply has no reply_to_message_id: ${row:-<no row>}"; return
  fi
  if [[ -n "$target" && "$(printf '%s' "$row" | jq -r '.reply_to_message_id')" != "$target" ]]; then
    record_result ui_04_reply fail "the app's reply points at $(printf '%s' "$row" | jq -r '.reply_to_message_id'), not $target"; return
  fi
  app_reply=$(printf '%s' "$row" | jq -r '.message_id')
  local before; before=$(snap)
  mark=$(app_log_lines)
  wn_b messages send --group "$G1" --reply-to "$app_reply" "wn answers the app's reply" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || { record_result ui_04_reply fail "the app never decrypted B's reply"; return; }
  drive sleep 2000
  shot ui04-wn-reply-quoted
  region_changed "$before" "$LAST_SHOT" >>"$LOG_FILE" || {
    record_result ui_04_reply fail "the app decrypted B's reply but the chat did not change"; return; }
  record_result ui_04_reply pass
}

ui_05_edit_delete() {
  RESULT_DIRECTION="both"
  step "ui_05: the app edits and deletes its message; B deletes its own"
  [[ -n "$G1" ]] || { record_result ui_05_edit_delete skip "no group from ui_01"; return; }
  local row mark ok=1 why=""
  ui_send "app message to edit frist"
  wait_for_message B "$G1" "app message to edit frist" 60 || { ok=0; why="B never got the original"; }
  ui_sheet_own
  ui_more_options
  shot ui05-more-options
  drive click 531 560 ";" sleep 1000 ";" click 900 916 ";" key ctrl+a ";" type "app message to edit first" ";" sleep 300 ";" click 1055 916 ";" sleep 2500
  shot ui05-app-edited
  if ! row=$(wait_b_row "$G1" "app message to edit first" '((.edit.edit_count // 0) >= 1)' 60); then
    ok=0; why="${why:+$why; }B shows no edit: ${row:-<no row>}"
  fi
  local app_msg; app_msg=$(printf '%s' "$row" | jq -r '.message_id // empty' 2>/dev/null)
  ui_sheet_own
  ui_more_options
  drive click 613 795 ";" sleep 1500
  shot ui05-delete-dialog
  drive click 993 562 ";" sleep 2500
  shot ui05-app-deleted
  if ! wait_b_deleted "$G1" "$app_msg" 60; then
    ok=0; why="${why:+$why; }B shows no deletion of ${app_msg:-<unknown id>}"
  fi
  mark=$(app_log_lines)
  wn_b messages send "$G1" "wn message to delete" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || true
  local target; target=$(b_row "$G1" "wn message to delete" | jq -r '.message_id // empty')
  drive sleep 1500
  local before; before=$(snap)
  mark=$(app_log_lines)
  wn_b messages delete "$G1" "$target" >>"$LOG_FILE" 2>&1 || { ok=0; why="${why:+$why; }wn delete failed"; }
  wait_app_inner 5 "$B_HEX" "$mark" 60 || { ok=0; why="${why:+$why; }the app never decrypted B's deletion"; }
  drive sleep 2000
  shot ui05-wn-deleted
  region_changed "$before" "$LAST_SHOT" >>"$LOG_FILE" || { ok=0; why="${why:+$why; }the chat did not change when B deleted its message"; }
  [[ "$ok" -eq 1 ]] && record_result ui_05_edit_delete pass || record_result ui_05_edit_delete fail "$why"
}

ui_06_app_creates() {
  RESULT_DIRECTION="app->wn"
  step "ui_06: the app creates a group in the UI and adds B and C"
  local b_ignore c_ignore mark
  b_ignore=$(snapshot_invites B); c_ignore=$(snapshot_invites C)
  mark=$(app_log_lines)
  ui_open_messages
  drive click 634 903 ";" sleep 1500 ";" click 750 275 ";" sleep 1500 ";" click 750 467 ";" sleep 1500
  drive click 800 440 ";" type "Amethyst UI Group" ";" sleep 500
  shot ui06-create-form
  drive click 1153 166 ";" sleep 4000
  shot ui06-created
  if app_log_since "Failed to create group" "$mark"; then
    record_result ui_06_app_creates fail "the app: $(tail -n "+$((mark + 1))" "$APP_LOG" | grep -m1 -o 'Failed to create group.*')"; return
  fi
  # The header's add-member icon opens Group Info with the Add member field.
  drive click 1030 122 ";" sleep 2000
  drive click 750 914 ";" type "$B_NPUB" ";" sleep 3000 ";" click 1023 832 ";" sleep 4000
  drive click 750 914 ";" type "$C_NPUB" ";" sleep 3000 ";" click 1023 832 ";" sleep 4000
  shot ui06-members-added
  local gb gc
  gb=$(wait_for_invite B 60 "$b_ignore") || { record_result ui_06_app_creates fail "B got no invite"; return; }
  gc=$(wait_for_invite C 60 "$c_ignore") || { record_result ui_06_app_creates fail "C got no invite"; return; }
  G2="$gb"
  wn_b groups accept "$gb" >>"$LOG_FILE" 2>&1 || true
  wn_c groups accept "$gc" >>"$LOG_FILE" 2>&1 || true
  mark=$(app_log_lines)
  wn_b messages send "$G2" "B in the app's group" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || { record_result ui_06_app_creates fail "the app never decrypted B's message"; return; }
  ui_open_first_chat
  ui_send "the app greets B and C"
  shot ui06-chat
  if wait_for_message B "$G2" "the app greets B and C" 60 && wait_for_message C "$G2" "the app greets B and C" 60; then
    record_result ui_06_app_creates pass
  else
    record_result ui_06_app_creates fail "B or C never received the app's message"
  fi
}

ui_07_remove_member() {
  RESULT_DIRECTION="app->wn"
  step "ui_07: the app removes C in Group Info"
  [[ -n "$G2" ]] || { record_result ui_07_remove_member skip "no group from ui_06"; return; }
  drive click "$UI_CHAT_INFO_X" "$UI_HEADER_Y" ";" sleep 2500
  shot ui07-group-info
  # Rows: the app, then B, then C, in the order they were added (UI_ROW_*_Y).
  drive click 1025 "$(ui_row_y "$UI_ROW_C_Y")" ";" sleep 1500
  shot ui07-remove-dialog
  # Remove Member's confirm is a short text button, left of the other dialogs' spot.
  drive click "$UI_REMOVE_CONFIRM_X" "$UI_REMOVE_CONFIRM_Y" ";" sleep 4000
  shot ui07-removed
  local deadline=$(( $(date +%s) + 60 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    wn_self_removed c "$G2" && break
    sleep 2
  done
  wn_lists b "$G2" members "$C_HEX"; local b_sees=$?
  if wn_self_removed c "$G2" && [[ "$b_sees" -eq 1 ]]; then
    record_result ui_07_remove_member pass
  else
    record_result ui_07_remove_member fail "C self-removed: $(wn_self_removed c "$G2" && echo yes || echo no); B still lists C: $b_sees (0 yes, 1 no, 2 no answer)"
  fi
}

ui_08_wn_leaves() {
  RESULT_DIRECTION="wn->app"
  step "ui_08: B leaves the app's group"
  [[ -n "$G2" ]] || { record_result ui_08_wn_leaves skip "no group from ui_06"; return; }
  local mark; mark=$(app_log_lines)
  wn_b groups leave "$G2" >>"$LOG_FILE" 2>&1 || { record_result ui_08_wn_leaves fail "wn groups leave failed"; return; }
  # The leave is a proposal; the app, the only admin left, commits it.
  if ! wait_app_log "ProposalStaged" "$mark" 60; then
    record_result ui_08_wn_leaves fail "the app never received B's leave proposal"; return
  fi
  drive sleep 6000
  shot ui08-group-info-after-leave
  local deadline=$(( $(date +%s) + 60 )) state=""
  while [[ $(date +%s) -lt $deadline ]]; do
    state=$(wn_b --json groups show "$G2" 2>/dev/null | jq -r '.result.group.self_membership // empty')
    [[ "$state" == removed || "$state" == left ]] && break
    sleep 2
  done
  ui_open_first_chat
  shot ui08-chat-after-leave
  if [[ "$state" == removed || "$state" == left ]]; then
    record_result ui_08_wn_leaves pass "B: self_membership=$state"
  else
    record_result ui_08_wn_leaves fail "B still reads self_membership=${state:-<none>}"
  fi
}

ui_09_app_retention() {
  RESULT_DIRECTION="app->wn"
  step "ui_09: the app makes a 1-day group, then changes it to 1 week in Group Info"
  local b_ignore mark secs gb
  b_ignore=$(snapshot_invites B)
  mark=$(app_log_lines)
  ui_open_messages
  # The New conversation tab ui_06 opened keeps Marmot Group's card expanded, and
  # a click on the card would fold it: close that tab, then open a fresh chooser.
  drive click 634 903 ";" sleep 1500 ";" click "$UI_NEW_TAB_CLOSE_X" "$UI_NEW_TAB_CLOSE_Y" ";" sleep 1000
  ui_open_messages
  drive click 634 903 ";" sleep 1500
  shot ui09-chooser
  drive click 750 275 ";" sleep 1500
  shot ui09-marmot-type
  drive click 750 467 ";" sleep 1500
  shot ui09-form
  drive click 800 440 ";" type "Retention UI Group" ";" sleep 300 ";" click 430 715 ";" sleep 500
  shot ui09-create-1-day
  drive click 1153 166 ";" sleep 4000
  if app_log_since "Failed to create group" "$mark"; then
    record_result ui_09_app_retention fail "the app could not create the group"; return
  fi
  drive click 1030 122 ";" sleep 2000
  drive click 750 914 ";" type "$B_NPUB" ";" sleep 3000 ";" click 1023 832 ";" sleep 4000
  gb=$(wait_for_invite B 60 "$b_ignore") || { record_result ui_09_app_retention fail "B got no invite"; return; }
  G3="$gb"
  wn_b groups accept "$gb" >>"$LOG_FILE" 2>&1 || true
  secs=$(wn_b --json groups retention "$gb" 2>>"$LOG_FILE" | jq -r '.result.disappearing_message_secs // empty')
  if [[ "$secs" != 86400 ]]; then
    shot ui09-group-info
    record_result ui_09_app_retention fail "wn reads ${secs:-<none>} s for the 1-day group"; return
  fi
  shot ui09-group-info
  # Group Info's "Disappearing messages" button, under the member count and the
  # "Messages disappear after 1d" line; then 1 week in the dialog, then Save.
  drive click "$UI_RETENTION_BUTTON_X" "$UI_RETENTION_BUTTON_Y" ";" sleep 1500
  shot ui09-retention-dialog
  drive click "$UI_RETENTION_WEEK_X" "$UI_RETENTION_WEEK_Y" ";" sleep 500 ";" click "$UI_RETENTION_SAVE_X" "$UI_RETENTION_SAVE_Y" ";" sleep 4000
  shot ui09-retention-changed
  local deadline=$(( $(date +%s) + 60 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    secs=$(wn_b --json groups retention "$gb" 2>>"$LOG_FILE" | jq -r '.result.disappearing_message_secs // empty')
    [[ "$secs" == 604800 ]] && break
    sleep 3
  done
  if [[ "$secs" == 604800 ]]; then
    record_result ui_09_app_retention pass
  else
    record_result ui_09_app_retention fail "wn reads ${secs:-<none>} s after the app's change to 1 week"
  fi
}
ui_10_app_disbands() {
  RESULT_DIRECTION="app->wn"
  step "ui_10: the app disbands the retention group from Group Info"
  [[ -n "$G3" ]] || { record_result ui_10_app_disbands skip "no group from ui_09"; return; }
  # Still on ui_09's Group Info: the header's disband icon, then the dialog's Disband.
  drive click "$UI_DISBAND_X" "$UI_HEADER_Y" ";" sleep 1500
  shot ui10-disband-dialog
  drive click "$UI_DIALOG_CONFIRM_X" "$UI_DIALOG_CONFIRM_Y" ";" sleep 5000
  shot ui10-disbanded
  local deadline=$(( $(date +%s) + 90 )) st=""
  while [[ $(date +%s) -lt $deadline ]]; do
    st=$(wn_b --json groups disband-status "$G3" 2>/dev/null | jq -r '.result.disbanded // empty')
    [[ "$st" == true ]] && break
    sleep 3
  done
  if [[ "$st" == true ]]; then
    record_result ui_10_app_disbands pass
  else
    record_result ui_10_app_disbands fail "wn's disband-status reads disbanded=${st:-<none>}"
  fi
}

ui_11_app_leaves() {
  RESULT_DIRECTION="app->wn"
  step "ui_11: the app leaves B's group from Group Info"
  [[ -n "$G1" ]] || { record_result ui_11_app_leaves skip "no group from ui_01"; return; }
  # B's message makes its group the newest chat, so the first row opens it.
  local mark; mark=$(app_log_lines)
  wn_b messages send "$G1" "the app is about to leave" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || true
  # Guard against a vacuous pass: B must list the app before the leave.
  wn_lists b "$G1" members "$APP_HEX" || {
    record_result ui_11_app_leaves fail "B does not list the app before the leave (cannot tell a leave apart)"; return; }
  ui_open_first_chat
  drive click "$UI_CHAT_INFO_X" "$UI_HEADER_Y" ";" sleep 2500
  shot ui11-group-info
  drive click "$UI_LEAVE_X" "$UI_HEADER_Y" ";" sleep 1500
  shot ui11-leave-dialog
  drive click "$UI_DIALOG_CONFIRM_X" "$UI_DIALOG_CONFIRM_Y" ";" sleep 5000
  shot ui11-left
  local deadline=$(( $(date +%s) + 90 )) rc=0
  while [[ $(date +%s) -lt $deadline ]]; do
    wn_lists b "$G1" members "$APP_HEX"; rc=$?
    [[ $rc -eq 1 ]] && break
    sleep 3
  done
  if [[ $rc -eq 1 ]]; then
    record_result ui_11_app_leaves pass
  else
    record_result ui_11_app_leaves fail "B still lists the app as a member, or its query failed (rc $rc)"
  fi
}
# Whether B's wn lists $2 as an admin of $1: 0 yes, 1 no, 2 no usable answer.
b_admin() {
  local out
  out=$(wn_b --json groups admins "$1" 2>/dev/null) || return 2
  printf '%s' "$out" | jq -e '.ok == true' >/dev/null 2>&1 || return 2
  printf '%s' "$out" | jq_list admins | jq_member_ids | grep -qx "$2" && return 0
  return 1
}
# Poll b_admin until it answers $3 (0 or 1), for $4 s.
wait_b_admin() {
  local deadline=$(( $(date +%s) + ${4:-60} )) rc=2
  while [[ $(date +%s) -lt $deadline ]]; do
    b_admin "$1" "$2"; rc=$?
    [[ $rc -eq $3 ]] && return 0
    sleep 3
  done
  return 1
}
b_group_name() { wn_b --json groups show "$1" 2>/dev/null | jq -r '.result.group.profile.name // .result.group.name // empty'; }

ui_12_app_promotes_b() {
  RESULT_DIRECTION="app->wn"
  step "ui_12: the app makes B an admin in Group Info"
  [[ -n "$G2" ]] || { record_result ui_12_app_promotes_b skip "no group from ui_06"; return; }
  b_admin "$G2" "$B_HEX"; local before=$?
  [[ $before -eq 1 ]] || { record_result ui_12_app_promotes_b fail "B must not be an admin before (b_admin rc $before)"; return; }
  drive click "$UI_CHAT_INFO_X" "$UI_HEADER_Y" ";" sleep 2500
  shot ui12-group-info
  # B's row: the star left of the remove icon, then the dialog's confirm.
  drive click "$UI_MEMBER_STAR_X" "$(ui_row_y "$UI_ROW_B_Y")" ";" sleep 1500
  shot ui12-grant-dialog
  drive click "$UI_DIALOG_CONFIRM_X" "$UI_DIALOG_CONFIRM_Y" ";" sleep 4000
  shot ui12-b-admin
  if wait_b_admin "$G2" "$B_HEX" 0 60; then
    record_result ui_12_app_promotes_b pass "wn lists B as an admin"
  else
    record_result ui_12_app_promotes_b fail "wn does not list B as an admin after the app's grant"
  fi
}

ui_13_wn_renames() {
  RESULT_DIRECTION="wn->app"
  step "ui_13: B, now an admin, renames the app's group; the app shows the new name"
  [[ -n "$G2" ]] || { record_result ui_13_wn_renames skip "no group from ui_06"; return; }
  local mark; mark=$(app_log_lines)
  wn_b groups rename "$G2" "Renamed by White Noise" >>"$LOG_FILE" 2>&1 || {
    record_result ui_13_wn_renames fail "wn groups rename failed (is B an admin? see ui_12)"; return; }
  if ! wait_app_log "syncMetadataTo: .* name=Renamed by White Noise members" "$mark" 60; then
    shot ui13-no-rename; record_result ui_13_wn_renames fail "the app never applied B's rename"; return
  fi
  drive sleep 2000
  shot ui13-renamed-by-wn
  record_result ui_13_wn_renames pass
}

ui_14_app_demotes_b() {
  RESULT_DIRECTION="app->wn"
  step "ui_14: the app takes B's admin back; B can no longer rename"
  [[ -n "$G2" ]] || { record_result ui_14_app_demotes_b skip "no group from ui_06"; return; }
  b_admin "$G2" "$B_HEX" || { record_result ui_14_app_demotes_b skip "B is not an admin (ui_12)"; return; }
  # Still on Group Info: B's filled star, then the revoke dialog's confirm.
  drive click "$UI_MEMBER_STAR_X" "$(ui_row_y "$UI_ROW_B_Y")" ";" sleep 1500
  shot ui14-revoke-dialog
  drive click "$UI_DIALOG_CONFIRM_X" "$UI_DIALOG_CONFIRM_Y" ";" sleep 4000
  shot ui14-b-not-admin
  if ! wait_b_admin "$G2" "$B_HEX" 1 60; then
    record_result ui_14_app_demotes_b fail "wn still lists B as an admin"; return
  fi
  if wn_b groups rename "$G2" "B may not rename" >>"$LOG_FILE" 2>&1; then
    record_result ui_14_app_demotes_b fail "wn let the demoted B rename the group"
  else
    record_result ui_14_app_demotes_b pass "wn lists B as a member only, and refuses B's rename"
  fi
}

ui_15_app_renames() {
  RESULT_DIRECTION="app->wn"
  step "ui_15: the app renames its group in Edit Group Info; B reads the new name"
  [[ -n "$G2" ]] || { record_result ui_15_app_renames skip "no group from ui_06"; return; }
  # Group Info's edit (pencil) icon, the name field (select all, type), Save.
  drive click "$UI_EDIT_X" "$UI_HEADER_Y" ";" sleep 2000
  shot ui15-edit-form
  drive click "$UI_EDIT_NAME_X" "$UI_EDIT_NAME_Y" ";" sleep 300 ";" key ctrl+a ";" type "Renamed by Amethyst" ";" sleep 500
  shot ui15-edit-typed
  drive click "$UI_EDIT_SAVE_X" "$UI_EDIT_SAVE_Y" ";" sleep 4000
  shot ui15-renamed
  local deadline=$(( $(date +%s) + 60 )) name=""
  while [[ $(date +%s) -lt $deadline ]]; do
    name=$(b_group_name "$G2")
    [[ "$name" == "Renamed by Amethyst" ]] && break
    sleep 3
  done
  # A form left open (Save missed) would take every later scenario's clicks.
  [[ "$name" == "Renamed by Amethyst" ]] || drive key escape ";" sleep 800
  ui_open_first_chat
  shot ui15-chat-after-rename
  if [[ "$name" == "Renamed by Amethyst" ]]; then
    record_result ui_15_app_renames pass
  else
    record_result ui_15_app_renames fail "B reads the name '${name:-<none>}'"
  fi
}

# A 48x48 PNG, so the image is unmistakable on a screenshot.
# make_png FILE SEED: a 96x96 PNG; a different SEED gives different bytes, so the
# app's picture (ui_17) can't be mistaken for B's (ui_16) by its hash.
make_png() {
  python3 -I -c 'import sys,zlib,struct
w=h=96; k=int(sys.argv[2])
raw=b"".join(b"\x00"+b"".join(bytes([(200+k)%256,(x*3+k)%256,(y*3)%256]) for x in range(w)) for y in range(h))
c=lambda t,d: struct.pack(">I",len(d))+t+d+struct.pack(">I",zlib.crc32(t+d)&0xffffffff)
open(sys.argv[1],"wb").write(b"\x89PNG\r\n\x1a\n"+c(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+c(b"IDAT",zlib.compress(raw))+c(b"IEND",b""))' "$1" "${2:-0}"
}

ui_16_wn_sends_media() {
  RESULT_DIRECTION="wn->app"
  step "ui_16: B sends an encrypted picture (MIP-04) to the app's group; the app shows it"
  [[ -n "$G2" ]] || { record_result ui_16_wn_sends_media skip "no group from ui_06"; return; }
  [[ -n "${BLOSSOM_PID:-}" ]] || { record_result ui_16_wn_sends_media skip "no Blossom store"; return; }
  local png="$STATE_DIR/picture-16.png" mark before
  make_png "$png"
  ui_open_first_chat
  before=$(snap)
  mark=$(app_log_lines)
  wn_b media upload "$G2" "$png" --send --message "picture from white noise" --server "$BLOSSOM_URL/" >>"$LOG_FILE" 2>&1 || {
    record_result ui_16_wn_sends_media fail "wn media upload failed"; return; }
  if ! wait_app_inner 9 "$B_HEX" "$mark" 60; then
    shot ui16-no-message; record_result ui_16_wn_sends_media fail "the app never decrypted B's picture message"; return
  fi
  drive sleep 6000
  shot ui16-wn-picture
  local fetched; fetched=$(grep -c '"GET /' "$STATE_DIR/blossom/stdout.log" 2>/dev/null || echo 0)
  region_changed "$before" "$LAST_SHOT" >>"$LOG_FILE" || {
    record_result ui_16_wn_sends_media fail "the app decrypted B's picture message but the chat did not change"; return; }
  if [[ "${fetched:-0}" -lt 1 ]]; then
    record_result ui_16_wn_sends_media fail "the app never fetched the blob from Blossom"; return
  fi
  record_result ui_16_wn_sends_media pass "the app fetched the blob ($fetched GET) and drew the message (read $LAST_SHOT)"
}

# A voice note as White Noise records one: AAC in an `isom` MP4, declared audio/mp4 (MDK sniffs the
# bytes as MP4 video; the declaration says audio). The app must draw it as a voice note, not a video.
ui_18_wn_sends_voice_note() {
  RESULT_DIRECTION="wn->app"
  step "ui_18: B sends an AAC voice note (audio/mp4) to the app's group; the app shows it as audio"
  [[ -n "$G2" ]] || { record_result ui_18_wn_sends_voice_note skip "no group from ui_06"; return; }
  [[ -n "${BLOSSOM_PID:-}" ]] || { record_result ui_18_wn_sends_voice_note skip "no Blossom store"; return; }
  command -v ffmpeg >/dev/null 2>&1 || { record_result ui_18_wn_sends_voice_note skip "no ffmpeg"; return; }
  local voice="$STATE_DIR/voice-18.m4a" mark before
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "sine=frequency=440:duration=3" \
    -c:a aac -b:a 64k -f mp4 -brand isom "$voice" </dev/null || {
    record_result ui_18_wn_sends_voice_note fail "ffmpeg could not make the voice note"; return; }
  ui_open_first_chat
  before=$(snap)
  mark=$(app_log_lines)
  wn_b media upload "$G2" "$voice" --media-type audio/mp4 --send --message "voice note from white noise" \
      --server "$BLOSSOM_URL/" >>"$LOG_FILE" 2>&1 || {
    record_result ui_18_wn_sends_voice_note fail "wn media upload failed"; return; }
  if ! wait_app_inner 9 "$B_HEX" "$mark" 60; then
    shot ui18-no-message; record_result ui_18_wn_sends_voice_note fail "the app never decrypted B's voice note"; return
  fi
  drive sleep 6000
  shot ui18-wn-voice-note
  region_changed "$before" "$LAST_SHOT" >>"$LOG_FILE" || {
    record_result ui_18_wn_sends_voice_note fail "the app decrypted B's voice note but the chat did not change"; return; }
  record_result ui_18_wn_sends_voice_note pass "the app drew B's voice note (read $LAST_SHOT: an audio player, not a video)"
}

ui_17_app_sends_media() {
  RESULT_DIRECTION="app->wn"
  step "ui_17: the app attaches a picture in the composer; B receives and decrypts it"
  [[ -n "$G2" ]] || { record_result ui_17_app_sends_media skip "no group from ui_06"; return; }
  [[ -n "${BLOSSOM_PID:-}" ]] || { record_result ui_17_app_sends_media skip "no Blossom store"; return; }
  local png="$STATE_DIR/picture-17.png"
  make_png "$png" 17
  ui_open_first_chat
  # The composer's gallery icon opens AWT's own file dialog (start_app turns GTK's
  # off). It opens in the app's working directory, apps/desktopApp/, and a typed path
  # selects no file in its multiple mode: so the picture goes into apps/desktopApp/build/
  # (ignored by git), the dialog's Folders list opens build/ (".." is row 0), the
  # Files list's first row is the picture, then OK.
  local pick_dir="$REPO_ROOT/apps/desktopApp/build" pick_name="0-marmot-ui-17.png" row
  cp "$png" "$pick_dir/$pick_name" || { record_result ui_17_app_sends_media fail "could not stage the picture in $pick_dir"; return; }
  row=$(python3 -I -c 'import os,sys; d=sys.argv[1]; l=sorted(x for x in os.listdir(d) if os.path.isdir(os.path.join(d,x))); print(l.index("build")+1)' "$REPO_ROOT/desktopApp")
  drive move 900 600 ";" sleep 300 ";" click "$UI_ATTACH_X" "$UI_COMPOSER_Y" ";" sleep 3000
  shot ui17-file-dialog
  drive dclick "$UI_AWT_FOLDER_X" $(( UI_AWT_ROW0_Y + row * UI_AWT_ROW_H )) ";" sleep 1500 ";" click "$UI_AWT_FILE_X" "$UI_AWT_ROW0_Y" ";" sleep 600
  shot ui17-file-picked
  drive click "$UI_AWT_OK_X" "$UI_AWT_OK_Y" ";" sleep 4000
  shot ui17-upload-dialog
  # Original quality, so the bytes B decrypts are the file's own; then Send.
  drive click "$UI_UPLOAD_ORIGINAL_X" "$UI_UPLOAD_ORIGINAL_Y" ";" sleep 800 ";" click "$UI_UPLOAD_SEND_X" "$UI_UPLOAD_SEND_Y" ";" sleep 8000
  shot ui17-app-sent
  rm -f "$pick_dir/$pick_name"
  # B decrypts it: by the PNG's own hash when the app sent the bytes as they
  # were, else any of B's rows from the app that carries an image attachment.
  local want out="$STATE_DIR/picture-17-at-b.bin" deadline=$(( $(date +%s) + 90 )) row=""
  want=$(sha256sum "$png" | cut -d' ' -f1)
  while [[ $(date +%s) -lt $deadline ]]; do
    if wn_b media download "$G2" "$want" --output "$out" >>"$LOG_FILE" 2>&1; then row=same-bytes; break; fi
    row=$(wn_b --json messages timeline list "$G2" --limit 20 2>/dev/null | jq_list messages \
      | jq -c --arg a "$APP_HEX" 'select((.sender // "") == $a and (tojson | test("image/(png|jpeg|webp)")))' 2>/dev/null | tail -n 1)
    [[ -n "$row" ]] && break
    sleep 4
  done
  printf 'ui17 B row: %s\n' "$row" >>"$LOG_FILE"
  if [[ "$row" == same-bytes ]]; then
    record_result ui_17_app_sends_media pass "B downloaded and decrypted the app's picture, byte for byte"
  elif [[ -n "$row" ]]; then
    record_result ui_17_app_sends_media pass "B lists the app's image message (the app re-encoded the picture)"
  else
    record_result ui_17_app_sends_media fail "B has no image from the app"
  fi
}

# Group Info's header icons (edit, disband, more, leave) and the confirm button
# of its dialogs, read off screenshots.
UI_HEADER_Y=122; UI_DISBAND_X=966; UI_LEAVE_X=1030
# The chat header's Group Info icon when the chat sits beside the Messages list
# (a chat opened in its own tab, as right after creating one, has it at 1030).
UI_CHAT_INFO_X=1069
# The right-hand (confirm) button of Group Info's dialogs.
UI_DIALOG_CONFIRM_X=1015; UI_DIALOG_CONFIRM_Y=553
UI_REMOVE_CONFIRM_X=972; UI_REMOVE_CONFIRM_Y=543
# The close (x) of the New conversation tab, the first tab after Home and Messages.
UI_NEW_TAB_CLOSE_X=656; UI_NEW_TAB_CLOSE_Y=70
# Read off a screenshot of Group Info and of the dialog (1600x1000, wide shell).
UI_RETENTION_BUTTON_X=540; UI_RETENTION_BUTTON_Y=270
UI_RETENTION_WEEK_X=623;   UI_RETENTION_WEEK_Y=544
UI_RETENTION_SAVE_X=972;   UI_RETENTION_SAVE_Y=634
# Group Info's member rows and their star (grant/revoke) icon, left of remove (1025).
# The Post-quantum identities section (its line and, for an admin, its button) sits
# above Members, so the app's row is at 541, B's at 599 and C's at 656. Against an MDK
# without 0x8011 the section has no button but a line on the members without a key,
# and the rows sit 32 higher (ui_row_y).
UI_ROW_B_Y=599; UI_ROW_C_Y=656; UI_MEMBER_STAR_X=981
# Group Info's pencil, Edit Group Info's name field and its Save.
UI_EDIT_X=934; UI_EDIT_NAME_X=800; UI_EDIT_NAME_Y=395; UI_EDIT_SAVE_X=1160; UI_EDIT_SAVE_Y=166
# The composer's gallery icon, the upload dialog's Original quality and its Send.
UI_COMPOSER_Y=916; UI_ATTACH_X=718; UI_UPLOAD_SEND_X=1246; UI_UPLOAD_SEND_Y=143
UI_UPLOAD_ORIGINAL_X=1189; UI_UPLOAD_ORIGINAL_Y=770
# AWT's file dialog at (0, 0): the Folders and Files lists' first row, their row
# height, and OK.
UI_AWT_FOLDER_X=60; UI_AWT_FILE_X=280; UI_AWT_ROW0_Y=123; UI_AWT_ROW_H=17
UI_AWT_OK_X=23; UI_AWT_OK_Y=378

ALL_SCENARIOS=(ui_01_wn_invites_app ui_02_app_replies ui_03_reactions ui_04_reply ui_05_edit_delete
               ui_06_app_creates ui_16_wn_sends_media ui_18_wn_sends_voice_note ui_17_app_sends_media ui_12_app_promotes_b
               ui_13_wn_renames ui_14_app_demotes_b ui_15_app_renames ui_07_remove_member
               ui_08_wn_leaves ui_09_app_retention ui_10_app_disbands ui_11_app_leaves
               "${PQ_SCENARIOS[@]}")

# --- main ----------------------------------------------------------------------
cleanup() {
  local rc=$?
  trap - EXIT INT TERM HUP
  if [[ "$MODE" == run && "$KEEP" -eq 0 ]]; then stop_all; fi
  [[ "$MODE" == run ]] && print_summary
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

stop_all
rm -rf "$RELAY_DATA" "$B_DIR" "$C_DIR" "$STATE_DIR/run.env" "$SHOTS"
mkdir -p "$SHOTS" "$B_DIR/logs" "$C_DIR/logs"

banner "Marmot UI interop: Amethyst desktop <-> wn ($RUN_TS)"
preflight
# preflight exports WN_SUPPORTED_CIPHERSUITES when wn runs 0x0020.
pqs_enabled && ALL_SCENARIOS+=("${PQSEED_SCENARIOS[@]}")
# marmot-matrix.sh cell A (a post-quantum app, a classical wn): the link refusal and its way out.
ui_mx_enabled && ALL_SCENARIOS+=("${UI_MATRIX_SCENARIOS[@]}")
# Cells C and D (a classical app, its setting turned off below): linking to wn either way.
ui_mx_classical_enabled && ALL_SCENARIOS+=("${UI_MATRIX_CLASSICAL_SCENARIOS[@]}")
start_local_relay
start_blossom && printf '%s\n' "$BLOSSOM_PID" >"$STATE_DIR/blossom/pid" || warn "no Blossom store: ui_16 and ui_17 will skip"
setup_wn
start_app || exit 1
# With no OS keyring the app keeps its post-quantum seed in the password file and
# asks for a new password before it mints its first KeyPackage.
pq_answer_new_password_if_asked
publish_app_blossom_list
if ! wait_app_keypackage 180; then
  fail_msg "B never found the app's KeyPackage on $RELAY_URL"; exit 1
fi
shot app-started
# A new account first sees "Import follows": skip it.
drive click 975 910 ";" sleep 1500
# Cells C and D: the account goes classical through its setting, before any chat.
ui_mx_app_setting_off || exit 1

if [[ "$MODE" == start ]]; then
  cat <<EOT

  relay      $RELAY_URL
  app        $APP_NPUB (DISPLAY=$DISPLAY_NUM, log $APP_RUN_DIR/app.log)
  B          $B_NPUB   wn: $WN_BIN --socket $B_SOCKET --account $B_NPUB
  C          $C_NPUB   wn: $WN_BIN --socket $C_SOCKET --account $C_NPUB
  drive      DISPLAY=$DISPLAY_NUM java $DRIVE shot /tmp/s.png
  stop       $0 stop
EOT
  trap - EXIT
  exit 0
fi

for t in ${ONLY:-${ALL_SCENARIOS[*]}}; do
  if ! declare -F "$t" >/dev/null; then warn "no scenario $t"; continue; fi
  "$t"
done
grep -q $'\tfail\t' "$RESULTS_FILE" && exit 1
exit 0
