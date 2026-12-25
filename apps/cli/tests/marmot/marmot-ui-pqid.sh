# shellcheck shell=bash
#
# marmot-ui-pqid.sh — scenarios ui_20-ui_29 for marmot-ui.sh: the account's
# post-quantum identity (`account-identity-proof-v3.md`, `0x8011`) through the
# desktop app's real UI, against wn. Sourced by marmot-ui.sh, which defines
# drive/shot/app_log helpers and the identities.
#
#   ui_20_pq_identity_screen   Settings > Messages > Post-quantum identity shows the key; the
#                              app's KeyPackage proves it (read by an amy reader)
#   ui_21_pq_group_section     B founds a group with the app and C and makes the app an admin;
#                              on 0x0001 Group Info shows "Not required" and the Require button,
#                              on 0x0020 (all three run it) "Required" from the start
#   ui_22_pq_app_requires      the app requires post-quantum identities from Group Info; B and the
#                              app still talk (a gap on a 0x0020 group, which has nothing to enable)
#   ui_23_pq_key_change_banner C loses its seed and refreshes its leaf; the chat shows the
#                              key-change banner
#   ui_24_pq_review_confirm    Review opens the identity screen; the app confirms C's new key
#   ui_25_pq_held_invite       B loses its seed and invites the app: the invite is held
#   ui_26_pq_restart_keeps     the app restarts: the held invite and the app's key are still there
#   ui_27_pq_confirm_joins     confirming B's new key joins the held group; B's message shows
#   ui_28_pq_dismiss           C changes its key again in the post-quantum group; the app
#                              dismisses that commit alert and keeps the pin
#   ui_29_pq_key_unchanged     the app's KeyPackage still proves the key ui_20 read (no new seed)
#
# On a machine with no OS keyring the seed goes to the NIP-49 password file, so the first save
# asks for a new password and each start asks to unlock it: pq_answer_new_password_if_asked
# (from marmot-ui.sh, before the app mints its first KeyPackage) and pq_answer_unlock (ui_26)
# answer them.
# Against an MDK without 0x8011 (v0.23.0) the wn-side steps are recorded as gaps.

PQ_P1=""         # wn's MLS id of the {0x8009} group B founds (ui_21..ui_23, ui_28)
PQ_P2=""         # wn's MLS id of the group B invites the app to after losing its seed (ui_25..ui_27)
PQ_APP_HASH=""   # the app's post-quantum key hash, from its KeyPackage (ui_20)
PQ_PASSWORD="pq-ui-test-password"
PQ_UNLOCK_ON_START="${PQ_UNLOCK_ON_START:-1}"

# A separate amy identity that only reads (the app's KeyPackage).
pq_reader() { HOME="$STATE_DIR/pq-reader" "$AMY_BIN" --account reader --secret-backend plaintext --json "$@"; }
pq_reader_init() {
  [[ -d "$STATE_DIR/pq-reader" ]] && return 0
  mkdir -p "$STATE_DIR/pq-reader"
  pq_reader init >>"$LOG_FILE" 2>&1 && pq_reader relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
}
pq_app_kp_field() { pq_reader marmot key-package check "$APP_NPUB" 2>>"$LOG_FILE" | jq -r "$1 // empty"; }

pq_wn_has_v3() {
  [[ "$(pq_reader marmot key-package check "$B_NPUB" 2>>"$LOG_FILE" | jq -r '.account_identity_proof_v3 // empty')" == valid ]]
}

# The password-file dialogs, read off screenshots (1600x1000, wide shell). With no OS
# keyring the first seed the app keeps asks for a new password (twice, then Save key)
# and each later start asks to unlock the file (once, then Unlock).
UI_PQ_NEW_PW_X=800; UI_PQ_NEW_PW_Y=490; UI_PQ_NEW_PW2_Y=570; UI_PQ_NEW_PW_SAVE_Y=640
UI_PQ_UNLOCK_PW_X=800; UI_PQ_UNLOCK_PW_Y=503; UI_PQ_UNLOCK_Y=573
# The drawer's Settings once the drawer is scrolled to its end, and Settings' own
# "Post-quantum identity" row.
UI_PQ_DRAWER_X=260; UI_PQ_DRAWER_SCROLL=40; UI_PQ_SETTINGS_X=201; UI_PQ_SETTINGS_Y=855
UI_PQ_ENTRY_X=607; UI_PQ_ENTRY_Y=913
# Group Info's "Require post-quantum identities" and its dialog's confirm.
UI_PQ_REQUIRE_X=597; UI_PQ_REQUIRE_Y=430
UI_PQ_REQUIRE_CONFIRM_X=936; UI_PQ_REQUIRE_CONFIRM_Y=553
# The chat banner's Review.
UI_PQ_REVIEW_X=1041; UI_PQ_REVIEW_Y=857
# An alert's "Confirm new key" and "Dismiss" on the identity screen. The rows move with
# what sits above them: the key card is taller in the run that created the key (ui_24),
# and the held-invite banner pushes the alert down (ui_27, after the restart). All sit below
# the "Post-quantum chats and devices" switch section (151 px).
UI_PQ_ALERT_CONFIRM_X=550; UI_PQ_ALERT_DISMISS_X=665
UI_PQ_ALERT_Y_FRESH=757      # ui_24: new key card, no held invite
UI_PQ_ALERT_Y_HELD=830       # ui_27: restarted key card, the held-invite banner above
UI_PQ_ALERT_Y_RESTARTED=717  # ui_28: restarted key card, no held invite
# The confirm-key dialog's confirm: its y is 597 or 611 as the title takes one line or
# two (a long name), so click between them.
UI_PQ_KEY_CONFIRM_X=986; UI_PQ_KEY_CONFIRM_Y=604

# Group Info's member row $1 (read against an MDK with 0x8011), moved up 32 px when B
# carries no post-quantum key: Group Info then shows no Require button.
PQ_ROWS_SHIFT=""
ui_row_y() {
  if [[ -z "$PQ_ROWS_SHIFT" ]]; then
    pq_reader_init >/dev/null 2>&1 || true
    if pq_wn_has_v3; then PQ_ROWS_SHIFT=0; else PQ_ROWS_SHIFT=-32; fi
  fi
  echo $(( $1 + PQ_ROWS_SHIFT ))
}

# The first key kept on a machine with no keyring: answer "Set a password for your key".
pq_answer_new_password_if_asked() {
  local i
  for i in $(seq 1 20); do
    grep -aq "No OS keyring; keys go to the password file" "$APP_LOG" 2>/dev/null && break
    grep -aq "publishMarmotKeyPackage: signed" "$APP_LOG" 2>/dev/null && return 0
    sleep 1
  done
  grep -aq "No OS keyring; keys go to the password file" "$APP_LOG" 2>/dev/null || return 0
  drive sleep 2000
  shot pq-new-password-dialog
  drive click "$UI_PQ_NEW_PW_X" "$UI_PQ_NEW_PW_Y" ";" type "$PQ_PASSWORD" ";" \
    click "$UI_PQ_NEW_PW_X" "$UI_PQ_NEW_PW2_Y" ";" type "$PQ_PASSWORD" ";" \
    click "$UI_PQ_NEW_PW_X" "$UI_PQ_NEW_PW_SAVE_Y" ";" sleep 3000
}

# A restart on such a machine: answer "Unlock your keys".
pq_answer_unlock() {
  drive sleep 1500
  shot pq-unlock-dialog
  drive click "$UI_PQ_UNLOCK_PW_X" "$UI_PQ_UNLOCK_PW_Y" ";" type "$PQ_PASSWORD" ";" \
    click "$UI_PQ_UNLOCK_PW_X" "$UI_PQ_UNLOCK_Y" ";" sleep 3000
}

# Settings sits at the end of the drawer: scroll there, open Settings, then the
# Post-quantum identity row, and scroll the drawer back so Messages is where the base
# scenarios click it.
ui_pq_open_identity_screen() {
  drive scroll "$UI_PQ_DRAWER_X" 800 "$UI_PQ_DRAWER_SCROLL" ";" sleep 800 ";" \
    click "$UI_PQ_SETTINGS_X" "$UI_PQ_SETTINGS_Y" ";" sleep 2000 ";" \
    click "$UI_PQ_ENTRY_X" "$UI_PQ_ENTRY_Y" ";" sleep 2500 ";" \
    scroll "$UI_PQ_DRAWER_X" 500 "-$UI_PQ_DRAWER_SCROLL" ";" sleep 500
}

# Restart the wn daemon NAME on its own state after removing its post-quantum seed.
pq_wn_lose_seed() {
  local name="$1" dir socket pid
  if [[ "$name" == C ]]; then dir="$C_DIR"; socket="$C_SOCKET"; else dir="$B_DIR"; socket="$B_SOCKET"; fi
  pid=$(cat "$dir/pid" 2>/dev/null || true)
  [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 2; kill -9 "$pid" 2>/dev/null || true; }
  rm -f "$dir/pid"
  find "$dir" -type d -name '.pq-identity-mldsa44' -prune -exec rm -rf {} + 2>/dev/null || true
  WN_KEEP_DATA=1 start_daemon "$name" "$dir" "$socket"
  "$WN_BIN" --socket "$socket" sync >>"$LOG_FILE" 2>&1 || true
  "$WN_BIN" --socket "$socket" keys rotate >>"$LOG_FILE" 2>&1 || true
}

# Make wn NAME commit a self-update in GROUP (its leaf with the key it now has). MDK v0.24.0 holds
# a manual self-update for 60 s of quiet (MAINTENANCE_QUIET_SECS), then a random 0-30 s jitter
# (POST_JOIN_CONTENTION_JITTER_MAX_MS), so the wait covers 90 s plus a minute of slack.
pq_wn_self_update() {
  local name="$1" group="$2" socket m deadline=$(( $(date +%s) + 150 ))
  if [[ "$name" == C ]]; then socket="$C_SOCKET"; else socket="$B_SOCKET"; fi
  "$WN_BIN" --socket "$socket" groups schedule-self-update "$group" >>"$LOG_FILE" 2>&1 || true
  while [[ $(date +%s) -lt $deadline ]]; do
    m=$("$WN_BIN" --socket "$socket" groups run-maintenance 2>&1)
    [[ "$m" =~ published=[1-9] ]] && return 0
    sleep 3
  done
  return 1
}

ui_20_pq_identity_screen() {
  RESULT_DIRECTION="app"
  step "ui_20: the post-quantum identity screen and the app's KeyPackage"
  pq_reader_init || { record_result ui_20_pq_identity_screen fail "could not set up the amy reader"; return; }
  ui_pq_open_identity_screen
  shot ui20-pq-identity
  local state
  state=$(pq_app_kp_field .account_identity_proof_v3); PQ_APP_HASH=$(pq_app_kp_field .pq_pubkey_hash)
  printf 'ui20: app KeyPackage proof %s hash %s\n' "$state" "$PQ_APP_HASH" >>"$LOG_FILE"
  if [[ "$state" == valid && ${#PQ_APP_HASH} == 64 ]]; then
    record_result ui_20_pq_identity_screen pass "the app's KeyPackage proves key ${PQ_APP_HASH:0:16}…; the screen shows its fingerprint"
  else
    record_result ui_20_pq_identity_screen fail "the app's KeyPackage carries proof '$state'"
  fi
}

ui_21_pq_group_section() {
  RESULT_DIRECTION="wn->app"
  step "ui_21: B founds a {0x8009} group with the app and C and makes the app an admin"
  local out mark
  mark=$(app_log_lines)
  out=$(wn_b --json groups create "PQ UI Group" "$APP_NPUB" "$C_NPUB" 2>>"$LOG_FILE") || { record_result ui_21_pq_group_section fail "wn groups create failed"; return; }
  PQ_P1=$(printf '%s' "$out" | jq_group_id)
  local c_gid; c_gid=$(wait_for_invite C 60 "") && wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1
  wait_app_log "syncMetadataTo: .* name=PQ UI Group" "$mark" 90 || { shot ui21-no-join; record_result ui_21_pq_group_section fail "the app never joined B's group"; return; }
  wn_b groups promote "$PQ_P1" "$APP_HEX" >>"$LOG_FILE" 2>&1 || { record_result ui_21_pq_group_section fail "B could not make the app an admin"; return; }
  drive sleep 5000
  ui_open_first_chat
  drive click "$UI_CHAT_INFO_X" "$UI_HEADER_Y" ";" sleep 2500
  shot ui21-group-info-pq
  # With 0x0020 on the app, B and C, wn founds on 0x0020, which requires {0x8011} from the start:
  # Group Info shows Required and no Require button, and ui_22 has nothing to enable.
  if pqs_enabled; then
    PQ_P1_SUITE=0x0020
    record_result ui_21_pq_group_section pass "read the screenshot: B founded on 0x0020, so Required from the start, a key line per member"
    return
  fi
  PQ_P1_SUITE=0x0001
  record_result ui_21_pq_group_section pass "read the screenshot: Not required, the Require button, a key line per member"
}

ui_22_pq_app_requires() {
  RESULT_DIRECTION="app->wn"
  step "ui_22: the app requires post-quantum identities in Group Info"
  [[ -n "$PQ_P1" ]] || { record_result ui_22_pq_app_requires skip "no group from ui_21"; return; }
  if ! pq_wn_has_v3; then record_result ui_22_pq_app_requires gap "this MDK predates 0x8011: Group Info offers no Require button while B and C carry no key"; return; fi
  [[ "${PQ_P1_SUITE:-}" == 0x0020 ]] && { record_result ui_22_pq_app_requires gap "B's group is on 0x0020 and requires 0x8011 from the start: nothing to enable (cells C and D run the Require button)"; return; }
  local mark; mark=$(app_log_lines)
  drive click "$UI_PQ_REQUIRE_X" "$UI_PQ_REQUIRE_Y" ";" sleep 1500
  shot ui22-require-dialog
  drive click "$UI_PQ_REQUIRE_CONFIRM_X" "$UI_PQ_REQUIRE_CONFIRM_Y" ";" sleep 5000
  shot ui22-required
  wn_b messages send "$PQ_P1" "B after the app required pq" >>"$LOG_FILE" 2>&1 || true
  if ! wait_app_inner 9 "$B_HEX" "$mark" 90; then record_result ui_22_pq_app_requires fail "the app never decrypted B's message after the commit"; return; fi
  ui_open_first_chat
  ui_send "the app in a post-quantum group"
  shot ui22-chat
  if wait_for_message B "$PQ_P1" "the app in a post-quantum group" 60; then
    record_result ui_22_pq_app_requires pass "B applied the app's 0x8011 commit and both still talk"
  else
    record_result ui_22_pq_app_requires fail "B never received the app's message after the commit"
  fi
}

ui_23_pq_key_change_banner() {
  RESULT_DIRECTION="wn->app"
  step "ui_23: C loses its seed and refreshes its leaf; the app shows the banner"
  [[ -n "$PQ_P1" ]] || { record_result ui_23_pq_key_change_banner skip "no group from ui_21"; return; }
  pq_wn_has_v3 || { record_result ui_23_pq_key_change_banner gap "this MDK predates 0x8011: C has no key to change"; return; }
  local mark c_gid; mark=$(app_log_lines)
  c_gid=$(wn_c --json groups list 2>/dev/null | jq_list groups | jq -r 'select((.profile.name // .name // "") == "PQ UI Group") | (.mls_group_id // .group_id // .id)' | head -1)
  pq_wn_lose_seed C
  pq_wn_self_update C "${c_gid:-$PQ_P1}" || warn "C's self-update never published"
  if ! wait_app_log "pq key alert KEY_CHANGED from COMMIT for $C_HEX" "$mark" 120; then
    shot ui23-no-alert; record_result ui_23_pq_key_change_banner fail "the app raised no key-change alert for C"; return
  fi
  ui_open_first_chat
  shot ui23-banner
  record_result ui_23_pq_key_change_banner pass "the app raised KEY_CHANGED for C; read the banner screenshot"
}

ui_24_pq_review_confirm() {
  RESULT_DIRECTION="app"
  step "ui_24: Review, then confirm C's new key"
  pq_wn_has_v3 || { record_result ui_24_pq_review_confirm gap "this MDK predates 0x8011"; return; }
  local mark; mark=$(app_log_lines)
  drive click "$UI_PQ_REVIEW_X" "$UI_PQ_REVIEW_Y" ";" sleep 2500
  shot ui24-review
  drive click "$UI_PQ_ALERT_CONFIRM_X" "$UI_PQ_ALERT_Y_FRESH" ";" sleep 1500
  shot ui24-confirm-dialog
  drive click "$UI_PQ_KEY_CONFIRM_X" "$UI_PQ_KEY_CONFIRM_Y" ";" sleep 2500
  shot ui24-confirmed
  if wait_app_log "pq key confirmed for $C_HEX" "$mark" 30; then
    record_result ui_24_pq_review_confirm pass
  else
    record_result ui_24_pq_review_confirm fail "the app logged no confirmation for C"
  fi
}

ui_25_pq_held_invite() {
  RESULT_DIRECTION="wn->app"
  step "ui_25: B loses its seed and invites the app; the invite is held"
  pq_wn_has_v3 || { record_result ui_25_pq_held_invite gap "this MDK predates 0x8011"; return; }
  local mark out; mark=$(app_log_lines)
  pq_wn_lose_seed B
  out=$(wn_b --json groups create "PQ Held Group" "$APP_NPUB" 2>>"$LOG_FILE") || { record_result ui_25_pq_held_invite fail "B groups create failed"; return; }
  PQ_P2=$(printf '%s' "$out" | jq_group_id)
  if ! wait_app_log "pq key alert KEY_CHANGED from WELCOME for $B_HEX" "$mark" 120; then
    record_result ui_25_pq_held_invite fail "the app raised no Welcome alert for B's new key"; return
  fi
  ui_pq_open_identity_screen
  shot ui25-held-invite
  if app_log_since "syncMetadataTo: .* name=PQ Held Group" "$mark"; then
    record_result ui_25_pq_held_invite fail "the app joined B's group without a confirmation"
  else
    record_result ui_25_pq_held_invite pass "held; read the screenshot for the held-invite banner"
  fi
}

ui_26_pq_restart_keeps() {
  RESULT_DIRECTION="app"
  step "ui_26: the app restarts; the held invite and its key survive"
  local mark
  "$HEADLESS" stop >>"$LOG_FILE" 2>&1 || true
  AMETHYST_LOCAL_RELAYS="$RELAY_URL" "$HEADLESS" start --local-only --login-file "$APP_RUN_DIR/profile/signup.nsec" 2>&1 | tee -a "$LOG_FILE" | tail -2 >&2
  mark=0
  drive sleep 6000
  shot ui26-after-restart
  if [[ "$PQ_UNLOCK_ON_START" == 1 ]]; then pq_answer_unlock; fi
  ui_pq_open_identity_screen
  shot ui26-identity-after-restart
  if ! grep -aq 'restoreAll(): done' "$APP_LOG"; then
    record_result ui_26_pq_restart_keeps fail "the app did not restore its Marmot state"; return
  fi
  if pq_wn_has_v3 && app_log_since "syncMetadataTo: .* name=PQ Held Group" "$mark"; then
    record_result ui_26_pq_restart_keeps fail "the restarted app joined B's group without a confirmation"; return
  fi
  record_result ui_26_pq_restart_keeps pass "restarted; read the screenshot for the held invite and the key"
}

ui_27_pq_confirm_joins() {
  RESULT_DIRECTION="wn->app"
  step "ui_27: confirming B's new key joins the held group"
  pq_wn_has_v3 || { record_result ui_27_pq_confirm_joins gap "this MDK predates 0x8011"; return; }
  [[ -n "$PQ_P2" ]] || { record_result ui_27_pq_confirm_joins skip "no held group from ui_25"; return; }
  local mark; mark=$(app_log_lines)
  drive click "$UI_PQ_ALERT_CONFIRM_X" "$UI_PQ_ALERT_Y_HELD" ";" sleep 1500
  shot ui27-confirm-dialog
  drive click "$UI_PQ_KEY_CONFIRM_X" "$UI_PQ_KEY_CONFIRM_Y" ";" sleep 4000
  shot ui27-confirmed
  wait_app_log "pq key confirmed for $B_HEX" "$mark" 30 || { record_result ui_27_pq_confirm_joins fail "the app logged no confirmation for B"; return; }
  wait_app_log "syncMetadataTo: .* name=PQ Held Group" "$mark" 60 || { record_result ui_27_pq_confirm_joins fail "the app never joined the held group"; return; }
  wn_b messages send "$PQ_P2" "B in the held group" >>"$LOG_FILE" 2>&1 || true
  wait_app_inner 9 "$B_HEX" "$mark" 60 || { record_result ui_27_pq_confirm_joins fail "the app joined but never decrypted B's message"; return; }
  ui_open_first_chat
  shot ui27-chat
  record_result ui_27_pq_confirm_joins pass
}

ui_28_pq_dismiss() {
  RESULT_DIRECTION="wn->app"
  step "ui_28: C changes its key again in the post-quantum group; the app dismisses the commit alert"
  pq_wn_has_v3 || { record_result ui_28_pq_dismiss gap "this MDK predates 0x8011"; return; }
  [[ -n "$PQ_P1" ]] || { record_result ui_28_pq_dismiss skip "no group from ui_21"; return; }
  # The alert has to be live when the app dismisses it. ui_27 confirmed B's new key, which clears
  # every alert for B, so the commit alert comes from C: a second lost seed and a self-update in the
  # group that requires 0x8011 (as ui_23), a key outside the set ui_24 confirmed.
  local mark c_gid; mark=$(app_log_lines)
  c_gid=$(wn_c --json groups list 2>/dev/null | jq_list groups | jq -r 'select((.profile.name // .name // "") == "PQ UI Group") | (.mls_group_id // .group_id // .id)' | head -1)
  pq_wn_lose_seed C
  pq_wn_self_update C "${c_gid:-$PQ_P1}" || warn "C's self-update never published"
  if ! wait_app_log "pq key alert KEY_CHANGED from COMMIT for $C_HEX" "$mark" 120; then
    shot ui28-no-alert; record_result ui_28_pq_dismiss fail "the app raised no commit alert for C's second key"; return
  fi
  ui_pq_open_identity_screen
  shot ui28-before-dismiss
  drive click "$UI_PQ_ALERT_DISMISS_X" "$UI_PQ_ALERT_Y_RESTARTED" ";" sleep 2000
  shot ui28-dismissed
  if ! wait_app_log "pq key alert dismissed for $C_HEX" "$mark" 20; then
    record_result ui_28_pq_dismiss fail "the app logged no dismissal for C"; return
  fi
  # Dismissing keeps the pin: C's second key was never confirmed.
  if app_log_since "pq key confirmed for $C_HEX" "$mark"; then
    record_result ui_28_pq_dismiss fail "the dismissal confirmed C's key instead"
  else
    record_result ui_28_pq_dismiss pass "dismissed C's commit alert; the pin is unchanged"
  fi
}

ui_29_pq_key_unchanged() {
  RESULT_DIRECTION="app"
  step "ui_29: the app's key is the one ui_20 read"
  [[ -n "$PQ_APP_HASH" ]] || { record_result ui_29_pq_key_unchanged skip "no key from ui_20"; return; }
  local now; now=$(pq_app_kp_field .pq_pubkey_hash)
  if [[ "$now" == "$PQ_APP_HASH" ]]; then
    record_result ui_29_pq_key_unchanged pass "the restarted app proves the same key"
  else
    record_result ui_29_pq_key_unchanged fail "the app's KeyPackage now proves '${now:-none}', not ${PQ_APP_HASH:0:16}…"
  fi
}

PQ_SCENARIOS=(ui_20_pq_identity_screen ui_21_pq_group_section ui_22_pq_app_requires ui_23_pq_key_change_banner
              ui_24_pq_review_confirm ui_25_pq_held_invite ui_26_pq_restart_keeps ui_27_pq_confirm_joins
              ui_28_pq_dismiss ui_29_pq_key_unchanged)
