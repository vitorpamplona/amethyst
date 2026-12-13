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
#
# Every scenario records pass/fail from the wn side (what B/C actually got)
# and saves a screenshot of what the app showed; read them. For what wn sends,
# the app side is checked twice: its log shows it decrypted the event, and the
# chat column of a screenshot taken before differs from one taken after (no
# OCR: a decrypted event that draws nothing fails, a wrong drawing does not).

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-ui"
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
AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"

# 127.0.0.2, as in the headless harness: wnd takes ws:// only for loopback, and
# the app's --local-only lets the relay's host through its proxy.
RELAY_HOST="${RELAY_HOST:-127.0.0.2}"
RELAY_PORT=7820
RELAY_DATA="$STATE_DIR/relay"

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

export WN_ALLOW_LOOPBACK_RELAYS=1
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
B_SOCKET="$(short_socket_path "$B_SOCKET")"
C_SOCKET="$(short_socket_path "$C_SOCKET")"

stop_all() {
  "$HEADLESS" stop >/dev/null 2>&1 || true
  stop_daemons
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
  AMETHYST_LOCAL_RELAYS="$RELAY_URL" "$HEADLESS" "${args[@]}" 2>&1 | tee -a "$LOG_FILE" | tail -2 >&2
  local nsec_file="$APP_RUN_DIR/profile/signup.nsec"
  [[ -s "$nsec_file" ]] || { fail_msg "the app wrote no $nsec_file (see $APP_RUN_DIR/app.log)"; return 1; }
  APP_NPUB=$("$AMY_BIN" --json key public "$(cat "$nsec_file")" 2>>"$LOG_FILE" | jq -r '.npub')
  APP_HEX=$("$AMY_BIN" --json key public "$(cat "$nsec_file")" 2>>"$LOG_FILE" | jq -r '.hex')
  [[ -n "$APP_NPUB" && "$APP_NPUB" != null ]] || { fail_msg "could not read the app's npub"; return 1; }
  info "app npub: $APP_NPUB"
  save_state APP_NPUB "$APP_NPUB"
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
  if ! wait_app_log "synced metadata name=WN Invites App" "$mark" 90; then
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
  # Rows: the app (417), then B (474), then C (531), in the order they were added.
  drive click 1025 531 ";" sleep 1500
  shot ui07-remove-dialog
  drive click "$UI_DIALOG_CONFIRM_X" "$UI_DIALOG_CONFIRM_Y" ";" sleep 4000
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
  drive click 634 903 ";" sleep 1500 ";" click 750 275 ";" sleep 1500 ";" click 750 467 ";" sleep 1500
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
# Group Info's header icons (edit, disband, more, leave) and the confirm button
# of its dialogs, read off screenshots.
UI_HEADER_Y=122; UI_DISBAND_X=966; UI_LEAVE_X=1030
# The chat header's Group Info icon when the chat sits beside the Messages list
# (a chat opened in its own tab, as right after creating one, has it at 1030).
UI_CHAT_INFO_X=1069
# The right-hand (confirm) button of Group Info's dialogs.
UI_DIALOG_CONFIRM_X=1015; UI_DIALOG_CONFIRM_Y=553
# Read off a screenshot of Group Info and of the dialog (1600x1000, wide shell).
UI_RETENTION_BUTTON_X=540; UI_RETENTION_BUTTON_Y=270
UI_RETENTION_WEEK_X=640;   UI_RETENTION_WEEK_Y=600
UI_RETENTION_SAVE_X=990;   UI_RETENTION_SAVE_Y=700

ALL_SCENARIOS=(ui_01_wn_invites_app ui_02_app_replies ui_03_reactions ui_04_reply ui_05_edit_delete
               ui_06_app_creates ui_07_remove_member ui_08_wn_leaves ui_09_app_retention
               ui_10_app_disbands ui_11_app_leaves)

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
start_local_relay
setup_wn
start_app || exit 1
if ! wait_app_keypackage 180; then
  fail_msg "B never found the app's KeyPackage on $RELAY_URL"; exit 1
fi
shot app-started
# A new account first sees "Import follows": skip it.
drive click 975 910 ";" sleep 1500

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
