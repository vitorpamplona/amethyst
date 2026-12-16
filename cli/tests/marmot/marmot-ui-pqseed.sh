# shellcheck shell=bash
#
# marmot-ui-pqseed.sh — scenarios ui_40-ui_46 for marmot-ui.sh: the account's post-quantum key
# travelling between its devices (kind 478, `account-identity-proof-v3.md` "Account seed transfer")
# through the desktop app's real UI, against wn daemons logged in with the app's own key. Sourced
# by marmot-ui.sh; it needs the post-quantum suite on both sides (the app runs it by default; wn
# when built from an MDK with #4310, see setup.sh), else every scenario records `skip`.
#
#   ui_40_link_app_new_takes_key  the app links itself to wn AW (AW founds the 0x0020 device group);
#                                 the identity screen reads "Shared by <AW>", and the app's
#                                 KeyPackages (an amy reader's `key-package check --all`) prove AW's key
#   ui_41_waiting_for_key         AW frozen right after the link: the screen shows the waiting line
#                                 (`gap` when AW's seed arrived before it could be frozen)
#   ui_42_app_links_wn            the app, now holding the key, links wn AW2 and sends it the key;
#                                 Devices shows AW2 with the post-quantum line
#   ui_43_peer_sees_one_key       an amy reader founds a 0x0020 chat with the app's account: every
#                                 device of it joins, and the reader reads one key on all its leaves
#   ui_48_app_founds_pq_chat      the app (AW linked) founds a chat in the UI and adds wn B and the
#                                 amy reader: the chat is on 0x0020 and B's message reaches the reader
#   ui_46_restart_keeps_key       the app restarts: still "Shared by", the KeyPackage key unchanged
#
# Not built here: a classical device group (ui_44), the update prompts (ui_45) and a lost seed
# (ui_47). The headless suite covers each (tests-pq-seed.sh 133, 137, 134-136).

PQS_AW_DIR="$STATE_DIR/AW"
PQS_AW2_DIR="$STATE_DIR/AW2"
PQS_AW_SOCKET="$PQS_AW_DIR/wnd.sock"
PQS_AW2_SOCKET="$PQS_AW2_DIR/wnd.sock"
PQS_HASH=""          # the account key's hash once the app took it (ui_40)
PQS_LINKED=0         # ui_40 linked the app to AW
PQS_ADOPTED_EARLY=0  # the app took AW's key before ui_41 could freeze AW
wn_aw() { "$WN_BIN" --socket "$PQS_AW_SOCKET" "$@"; }
wn_aw2() { "$WN_BIN" --socket "$PQS_AW2_SOCKET" "$@"; }

pqs_enabled() {
  [[ ",${AMETHYST_MARMOT_CIPHERSUITES:-0x0001,0x0020}," == *",0x0020,"* && ",${WN_SUPPORTED_CIPHERSUITES:-}," == *",0x0020,"* ]]
}

# The amy reader (marmot-ui-pqid.sh's pq_reader), on the post-quantum suite too.
pqs_reader() { AMY_MARMOT_CIPHERSUITES="${AMETHYST_MARMOT_CIPHERSUITES:-}" pq_reader "$@"; }
# The 0x8011 hashes the app account's KeyPackages prove, sorted and unique.
pqs_app_kp_hashes() { pqs_reader marmot key-package check "$APP_HEX" --all 2>>"$LOG_FILE" | jq -r '.pq_pubkey_hashes[]?' | sort -u; }

# A wn daemon NAME logged in with the app's own key.
pqs_start_wn() {
  local name="$1" dir="$2" socket="$3" t
  mkdir -p "$dir/logs"
  start_daemon "$name" "$dir" "$socket" || return 1
  "$WN_BIN" --socket "$socket" login --nsec-stdin --relay "$RELAY_URL" <"$APP_RUN_DIR/profile/signup.nsec" >>"$LOG_FILE" 2>&1 || return 1
  for t in nip65 inbox key_package; do "$WN_BIN" --socket "$socket" relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  "$WN_BIN" --socket "$socket" keys publish >>"$LOG_FILE" 2>&1 || true
}

# Coordinates (1600x1000, wide shell), read off screenshots. Settings' "Linked devices" row; on the
# Devices screen of an unlinked device, "Link this device to an existing one", then the new
# device's compare screen's "They match"; on the Devices screen of a device in a group of two,
# "Link a new device", then the existing device's compare screen's "They match" (below the name
# field).
UI_PQS_DEVICES_X=607; UI_PQS_DEVICES_Y=852
UI_PQS_LINK_THIS_X=700; UI_PQS_LINK_THIS_Y=528
UI_PQS_MATCH_X=839; UI_PQS_MATCH_Y=443
UI_PQS_LINK_NEW_X=750; UI_PQS_LINK_NEW_Y=543
UI_PQS_EXISTING_MATCH_X=839; UI_PQS_EXISTING_MATCH_Y=527

# Settings, then its "Linked devices" row (the drawer scrolled back as ui_pq_open_identity_screen does).
ui_pqs_open_devices() {
  drive scroll "$UI_PQ_DRAWER_X" 800 "$UI_PQ_DRAWER_SCROLL" ";" sleep 800 ";" \
    click "$UI_PQ_SETTINGS_X" "$UI_PQ_SETTINGS_Y" ";" sleep 2000 ";" \
    click "$UI_PQS_DEVICES_X" "$UI_PQS_DEVICES_Y" ";" sleep 2500 ";" \
    scroll "$UI_PQ_DRAWER_X" 500 "-$UI_PQ_DRAWER_SCROLL" ";" sleep 500
}

# The comparing prompt of wn daemon $1 (a wn function), as "prompt_id code-json".
pqs_wn_comparing() {
  "$1" --json devices link status 2>>"$LOG_FILE" | jq -r '(.result // .) | [.prompts[]? | select(.state == "comparing")][0] | if . == null then empty else "\(.prompt_id) \(.code | tojson)" end'
}

ui_40_link_app_new_takes_key() {
  RESULT_DIRECTION="wn->app"
  local id=ui_40_link_app_new_takes_key
  step "ui_40: the app links to wn AW and takes the account's key"
  pqs_enabled || { record_result "$id" skip "wn does not run 0x0020"; record_result ui_41_waiting_for_key skip "wn does not run 0x0020"; return; }
  pq_reader_init || { record_result "$id" fail "could not set up the amy reader"; return; }
  pqs_start_wn AW "$PQS_AW_DIR" "$PQS_AW_SOCKET" || { record_result "$id" fail "AW did not start or log in"; return; }
  # No profile update on AW: it is the app's own account, so a name set there renames the app's user.
  local before mark p prompt
  before=$(pqs_app_kp_hashes | head -1)
  mark=$(app_log_lines)
  ui_pqs_open_devices
  shot ui40-devices-before
  drive click "$UI_PQS_LINK_THIS_X" "$UI_PQS_LINK_THIS_Y" ";" sleep 4000
  local deadline=$(( $(date +%s) + 180 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    p=$(pqs_wn_comparing wn_aw); [[ -n "$p" ]] && break
    sleep 3
  done
  [[ -n "$p" ]] || { shot ui40-no-prompt; record_result "$id" fail "AW never showed the app's link request"; return; }
  prompt=${p%% *}
  shot ui40-compare
  printf 'ui40: AW compares %s\n' "${p#* }" >>"$LOG_FILE"
  drive click "$UI_PQS_MATCH_X" "$UI_PQS_MATCH_Y" ";" sleep 1000
  wn_aw devices link approve --label "Amethyst desktop" "$prompt" >>"$LOG_FILE" 2>&1 || warn "AW approve returned nonzero"
  if ! wait_app_log "Device-group welcome|joined the device group|device group .*joined|NewDeviceLinkState.Linked|link: linked" "$mark" 120; then
    shot ui40-no-link
  fi
  # ui_41: freeze AW right away, before its seed lands, if it has not already.
  local aw_pid; aw_pid=$(cat "$PQS_AW_DIR/pid" 2>/dev/null)
  if app_log_since "took the account's post-quantum key" "$mark"; then
    PQS_ADOPTED_EARLY=1
  else
    [[ -n "$aw_pid" ]] && kill -STOP "$aw_pid" 2>/dev/null
    ui_pq_open_identity_screen
    shot ui41-waiting
    [[ -n "$aw_pid" ]] && kill -CONT "$aw_pid" 2>/dev/null
  fi
  if ! wait_app_log "took the account's post-quantum key" "$mark" 240; then
    shot ui40-no-key; record_result "$id" fail "the app never took AW's key"; return
  fi
  PQS_LINKED=1
  drive sleep 4000
  ui_pq_open_identity_screen
  shot ui40-shared
  local hashes="" i
  for i in $(seq 1 20); do
    hashes=$(pqs_app_kp_hashes)
    [[ -n "$hashes" && "$(printf '%s\n' "$hashes" | wc -l)" == 1 && "$hashes" != "$before" ]] && break
    sleep 5
  done
  PQS_HASH="$hashes"
  printf 'ui40: KeyPackage keys before %s, after %s\n' "$before" "$(printf '%s' "$hashes" | tr '\n' ' ')" >>"$LOG_FILE"
  [[ "$(printf '%s\n' "$hashes" | grep -c .)" == 1 && "$hashes" != "$before" ]] \
    || { record_result "$id" fail "the account's KeyPackages prove '$(printf '%s' "$hashes" | tr '\n' ' ')' (before: ${before:-none})"; return; }
  record_result "$id" pass "the app took AW's key ${PQS_HASH:0:16}…; every KeyPackage of the account proves it; read ui40-shared for the 'Shared by' line naming the linking device"
}

ui_41_waiting_for_key() {
  RESULT_DIRECTION="app"
  local id=ui_41_waiting_for_key
  pqs_enabled || return 0
  [[ "$PQS_LINKED" == 1 ]] || { record_result "$id" skip "ui_40 did not link"; return; }
  if [[ "$PQS_ADOPTED_EARLY" == 1 ]]; then
    record_result "$id" gap "AW's seed reached the app before AW could be frozen, so the waiting line was not observable here"
  else
    record_result "$id" pass "read ui41-waiting for the line that waits for the linking device to share the account key"
  fi
}

ui_42_app_links_wn() {
  RESULT_DIRECTION="app->wn"
  local id=ui_42_app_links_wn
  step "ui_42: the app links wn AW2 and sends it the account's key"
  pqs_enabled || { record_result "$id" skip "wn does not run 0x0020"; return; }
  [[ "$PQS_LINKED" == 1 ]] || { record_result "$id" skip "ui_40 did not link"; return; }
  pqs_start_wn AW2 "$PQS_AW2_DIR" "$PQS_AW2_SOCKET" || { record_result "$id" fail "AW2 did not start or log in"; return; }
  local mark; mark=$(app_log_lines)
  # AW, the account's other existing device, would answer AW2's request first: freeze it.
  local aw_pid; aw_pid=$(cat "$PQS_AW_DIR/pid" 2>/dev/null)
  [[ -n "$aw_pid" ]] && kill -STOP "$aw_pid" 2>/dev/null
  wn_aw2 devices link start >>"$LOG_FILE" 2>&1 || { [[ -n "$aw_pid" ]] && kill -CONT "$aw_pid"; record_result "$id" fail "AW2 devices link start failed"; return; }
  drive sleep 6000
  ui_pqs_open_devices
  shot ui42-devices-before
  drive click "$UI_PQS_LINK_NEW_X" "$UI_PQS_LINK_NEW_Y" ";" sleep 3000
  local deadline=$(( $(date +%s) + 120 )) st=""
  while [[ $(date +%s) -lt $deadline ]]; do
    st=$(wn_aw2 --json devices link status 2>>"$LOG_FILE" | jq -r '(.result // .) | .new_device.state // .state // empty')
    [[ "$st" == comparing ]] && break
    sleep 3
  done
  shot ui42-compare
  drive click "$UI_PQS_EXISTING_MATCH_X" "$UI_PQS_EXISTING_MATCH_Y" ";" sleep 1500
  wn_aw2 devices link confirm-match >>"$LOG_FILE" 2>&1 || warn "AW2 confirm-match returned nonzero"
  # The app sends only once its own device-group leaf carries the key it took in ui_40, and it
  # refreshes that leaf at a random point of MarmotManager.PQ_KEY_CHANGE_REFRESH_WINDOW_SECS (15
  # minutes, as MDK): the wait covers the window.
  if ! wait_app_log "sent the account's post-quantum key to" "$mark" 1020; then
    [[ -n "$aw_pid" ]] && kill -CONT "$aw_pid"
    shot ui42-no-send; record_result "$id" fail "the app never sent AW2 the key (AW2 state: ${st:-unknown})"; return
  fi
  [[ -n "$aw_pid" ]] && kill -CONT "$aw_pid"
  drive sleep 5000
  ui_pqs_open_devices
  shot ui42-devices
  local n; n=$(wn_aw2 --json devices list 2>>"$LOG_FILE" | jq '(.result // .) | .devices | length')
  [[ "$n" == 3 ]] || { record_result "$id" fail "AW2 lists ${n:-no} devices, want 3"; return; }
  record_result "$id" pass "AW2 linked by the app (3 devices) and sent the key; read ui42-devices for AW2's post-quantum line"
}

ui_43_peer_sees_one_key() {
  RESULT_DIRECTION="app"
  local id=ui_43_peer_sees_one_key
  step "ui_43: an amy reader's 0x0020 chat with the app's account sees one key"
  pqs_enabled || { record_result "$id" skip "wn does not run 0x0020"; return; }
  [[ -n "$PQS_HASH" ]] || { record_result "$id" skip "no account key from ui_40"; return; }
  local out gid status hashes n mark
  mark=$(app_log_lines)
  out=$(pqs_reader marmot group create --name "PQ seed UI" --ciphersuite 0x0020 2>>"$LOG_FILE") || { record_result "$id" fail "the reader could not create a chat"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  pqs_reader marmot group add "$gid" "$APP_HEX" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "the reader could not add the app's account"; return; }
  wait_app_log "syncMetadataTo: .* name=PQ seed UI" "$mark" 120 || { record_result "$id" fail "the app never joined the reader's chat"; return; }
  drive sleep 5000
  status=$(pqs_reader marmot group pq-status "$gid" 2>>"$LOG_FILE")
  printf 'ui43 pq-status: %s\n' "$status" >>"$LOG_FILE"
  n=$(printf '%s' "$status" | jq -r --arg p "$APP_HEX" '[.members[]? | select(.pubkey == $p)] | length')
  hashes=$(printf '%s' "$status" | jq -r --arg p "$APP_HEX" '[.members[]? | select(.pubkey == $p) | .pq_pubkey_hash] | unique | length')
  ui_open_first_chat
  shot ui43-chat
  [[ "$n" -ge 2 ]] || { record_result "$id" fail "only $n of the account's devices are in the reader's chat"; return; }
  [[ "$hashes" == 1 ]] || { record_result "$id" fail "the reader reads $hashes keys on the account's $n leaves"; return; }
  record_result "$id" pass "$n devices of the account in the chat, one key on all of them; read ui43-chat (no key-change banner)"
}

ui_48_app_founds_pq_chat() {
  RESULT_DIRECTION="app->wn"
  local id=ui_48_app_founds_pq_chat
  step "ui_48: the app founds a chat with its linked wn device in it, adds wn B and an amy reader: 0x0020"
  pqs_enabled || { record_result "$id" skip "wn does not run 0x0020"; return; }
  [[ "$PQS_LINKED" == 1 ]] || { record_result "$id" skip "the app is not linked to AW (ui_40)"; return; }
  local b_ignore mark reader_npub out gid suite mls
  pqs_reader marmot key-package publish >>"$LOG_FILE" 2>&1 || true
  reader_npub=$(pqs_reader whoami 2>>"$LOG_FILE" | jq -r '.npub // empty')
  [[ -n "$reader_npub" ]] || { record_result "$id" fail "no npub for the amy reader"; return; }
  b_ignore=$(snapshot_invites B)
  mark=$(app_log_lines)
  ui_open_messages
  drive click 634 903 ";" sleep 1500 ";" click 750 275 ";" sleep 1500 ";" click 750 467 ";" sleep 1500
  drive click 800 440 ";" type "PQ app chat" ";" sleep 500
  drive click 1153 166 ";" sleep 6000
  shot ui48-created
  if app_log_since "Failed to create group" "$mark"; then
    record_result "$id" fail "the app: $(tail -n "+$((mark + 1))" "$APP_LOG" | grep -m1 -o 'Failed to create group.*')"; return
  fi
  local blobs_before; blobs_before=$(find "$STATE_DIR/blossom/blobs" -type f 2>/dev/null | wc -l)
  drive click 1030 122 ";" sleep 2000
  drive click 750 914 ";" type "$B_NPUB" ";" sleep 3000 ";" click 1023 832 ";" sleep 5000
  drive click 750 914 ";" type "$reader_npub" ";" sleep 3000 ";" click 1023 832 ";" sleep 5000
  shot ui48-members-added
  if ! mls=$(wait_for_invite B 90 "$b_ignore"); then
    local blobs_after; blobs_after=$(find "$STATE_DIR/blossom/blobs" -type f 2>/dev/null | wc -l)
    if [[ "$blobs_after" -gt "$blobs_before" ]]; then
      # The binding sends a tree inline below 1 MiB of the wrapped event (MDK's
      # RATCHET_TREE_INLINE_THRESHOLD_BYTES; it was 64 KiB, which sent 0x0020 chats of a few members
      # by reference), so a blob here means a tree past that or AMY_MARMOT_TREE_REFERENCE=always:
      # MDK since #4301 fetches an invite's tree only from its deployment's Blossom.
      record_result "$id" fail "B got no invite: the app sent the tree by reference ($blobs_before -> $blobs_after blobs on the loopback Blossom, never fetched); wn fetches trees only from its deployment's servers (mdk#4301) and holds the invite for consent (mdk#4325), which its CLI cannot give"
    else
      record_result "$id" fail "B got no invite (shot ui48-members-added)"
    fi
    return
  fi
  wn_b groups accept "$mls" >>"$LOG_FILE" 2>&1 || true
  out=$(pqs_reader marmot await group --name "PQ app chat" --timeout 120 2>>"$LOG_FILE") || { record_result "$id" fail "the amy reader never joined the app's chat"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  suite=$(pqs_reader marmot group show "$gid" 2>>"$LOG_FILE" | jq -r '.ciphersuite // empty')
  wn_b messages send "$mls" "B on the app's post-quantum chat" >>"$LOG_FILE" 2>&1 || true
  pqs_reader marmot await message "$gid" --match "B on the app's post-quantum chat" --timeout 90 >/dev/null 2>>"$LOG_FILE" ||
    { record_result "$id" fail "the reader never read B's message (chat on $suite)"; return; }
  ui_open_first_chat
  shot ui48-chat
  [[ "$suite" == 0x0020 ]] || { record_result "$id" fail "the app founded the chat on $suite"; return; }
  record_result "$id" pass "the app founded the chat on 0x0020 with AW in it; wn B and the amy reader joined, B's message reached the reader; read ui48-chat"
}

ui_46_restart_keeps_key() {
  RESULT_DIRECTION="app"
  local id=ui_46_restart_keeps_key
  step "ui_46: the app restarts and keeps the shared key"
  pqs_enabled || { record_result "$id" skip "wn does not run 0x0020"; return; }
  [[ -n "$PQS_HASH" ]] || { record_result "$id" skip "no account key from ui_40"; return; }
  # The account's KeyPackages before the restart: the wn devices' too, which may still be on a key
  # of their own. A restart that lost the app's key would add a key to this set.
  local before; before=$(pqs_app_kp_hashes)
  "$HEADLESS" stop >>"$LOG_FILE" 2>&1 || true
  AMETHYST_LOCAL_RELAYS="$RELAY_URL" "$HEADLESS" start --local-only --login-file "$APP_RUN_DIR/profile/signup.nsec" 2>&1 | tee -a "$LOG_FILE" | tail -2 >&2
  drive sleep 6000
  if [[ "$PQ_UNLOCK_ON_START" == 1 ]]; then pq_answer_unlock; fi
  shot ui46-after-restart
  # A link request from ui_42 still inside its ten minutes opens "Link a new device?": close it.
  drive key escape ";" sleep 1000
  ui_pq_open_identity_screen
  shot ui46-identity-after-restart
  local now h; now=$(pqs_app_kp_hashes)
  printf 'ui46: KeyPackage keys before the restart %s, after %s\n' "$(printf '%s' "$before" | tr '\n' ' ')" "$(printf '%s' "$now" | tr '\n' ' ')" >>"$LOG_FILE"
  printf '%s\n' "$now" | grep -qx "$PQS_HASH" || { record_result "$id" fail "no KeyPackage of the account proves ${PQS_HASH:0:16}… after the restart: '$(printf '%s' "$now" | tr '\n' ' ')'"; return; }
  while read -r h; do
    [[ -z "$h" ]] && continue
    printf '%s\n' "$before" | grep -qx "$h" || { record_result "$id" fail "a key ${h:0:16}… appeared on the account's KeyPackages after the restart"; return; }
  done <<<"$now"
  record_result "$id" pass "the same key after the restart; read ui46-identity-after-restart for \"Shared by\", not \"Created on this device\""
}

PQSEED_SCENARIOS=(ui_40_link_app_new_takes_key ui_41_waiting_for_key ui_42_app_links_wn ui_43_peer_sees_one_key
                  ui_48_app_founds_pq_chat ui_46_restart_keeps_key)

stop_pqseed_daemons() {
  local d pid
  for d in "$PQS_AW_DIR" "$PQS_AW2_DIR"; do
    [[ -f "$d/pid" ]] || continue
    pid=$(cat "$d/pid" 2>/dev/null); [[ -n "$pid" ]] || continue
    kill -CONT "$pid" 2>/dev/null || continue
    kill "$pid" 2>/dev/null
    local _; for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.25; done
    kill -0 "$pid" 2>/dev/null && kill -9 "$pid" 2>/dev/null
  done
  return 0
}
