# shellcheck shell=bash
#
# marmot-ui-matrix.sh — linking the desktop app to wn across the suites of marmot-spec #565, in the
# cells of marmot-matrix.sh. Sourced by marmot-ui.sh, which adds each scenario only in its cells.
# In cells C and D the app runs classical through its own setting, as a user would turn it off
# (UI_MX_APP_PQ=off: the switch is turned right after sign-up), not through
# AMETHYST_MARMOT_CIPHERSUITES, which would lock the switch.
#
#   ui_49_link_refused_offers_setting  cell A, a post-quantum app and a classical wn MW: wn reads
#                                      the request as cannot_link, the link screen explains it and
#                                      offers "Post-quantum settings"; the button opens the
#                                      setting, the user turns it off, links again, and MW lists
#                                      the app. Read ui49-refused and ui49-setting.
#   ui_50_classical_app_links          cells C and D, a classical app: with a classical wn MW (C) it
#                                      links at once; with a post-quantum one (D) MW refuses, the
#                                      screen explains it and offers the setting, the user turns it
#                                      on, links again on 0x0020. Read ui50-refused, ui50-linked.

UI_MX_MW_DIR="$STATE_DIR/MW"
UI_MX_MW_SOCKET="$UI_MX_MW_DIR/wnd.sock"
wn_mw() { "$WN_BIN" --socket "$UI_MX_MW_SOCKET" "$@"; }

# Coordinates (1600x1000, wide shell), read off ui49-refused and ui49-setting: the refused link
# screen's "Post-quantum settings" button, the switch on the identity screen it opens, and the
# refused screen's "Try again".
UI_MX_PQ_SETTINGS_X=750; UI_MX_PQ_SETTINGS_Y=357
UI_MX_SWITCH_X=991; UI_MX_SWITCH_Y=260
UI_MX_TRY_AGAIN_X=702; UI_MX_TRY_AGAIN_Y=425
# Right after sign-up, the close button of the identity screen's tab (read off pq-setting-off),
# then of the Settings tab left active.
UI_MX_IDENTITY_TAB_CLOSE_X=883; UI_MX_IDENTITY_TAB_CLOSE_Y=69
UI_MX_SETTINGS_TAB_CLOSE_X=661; UI_MX_SETTINGS_TAB_CLOSE_Y=69

# The suites the app runs: 0x0001 alone once its setting is off (cells C and D), else
# AMETHYST_MARMOT_CIPHERSUITES or both.
ui_app_suites() { if [[ "${UI_MX_APP_PQ:-}" == off ]]; then echo 0x0001; else echo "${AMETHYST_MARMOT_CIPHERSUITES:-0x0001,0x0020}"; fi; }
ui_app_pq() { [[ ",$(ui_app_suites)," == *",0x0020,"* ]]; }
ui_wn_pq() { [[ ",${WN_SUPPORTED_CIPHERSUITES:-}," == *",0x0020,"* ]]; }

ui_mx_enabled() { ui_app_pq && ! ui_wn_pq; }
ui_mx_classical_enabled() { ! ui_app_pq; }

# The app account's setting marker (present while post-quantum is off).
ui_mx_marker() { find "$APP_RUN_DIR/profile" -name marmot_post_quantum.off 2>/dev/null | head -1; }

# Cells C and D: turn the new account's post-quantum setting off in the UI, before any chat. The
# app deletes its 0x0020 KeyPackage slot (NIP-09) and keeps the primary one.
ui_mx_app_setting_off() {
  [[ "${UI_MX_APP_PQ:-}" == off ]] || return 0
  step "the app's post-quantum setting goes off in the UI (cells C and D)"
  ui_pq_open_identity_screen
  shot pq-setting-on
  drive click "$UI_MX_SWITCH_X" "$UI_MX_SWITCH_Y" ";" sleep 3000
  shot pq-setting-off
  [[ -n "$(ui_mx_marker)" ]] || { fail_msg "the switch did not turn the setting off (no marker file); read pq-setting-off"; return 1; }
  info "post-quantum off: the app links and founds on 0x0001 only"
  # Close the identity screen's tab, then Settings': the later scenarios' clicks assume the tab
  # bar a fresh sign-up has (Home alone).
  drive click "$UI_MX_IDENTITY_TAB_CLOSE_X" "$UI_MX_IDENTITY_TAB_CLOSE_Y" ";" sleep 1000 ";" \
    click "$UI_MX_SETTINGS_TAB_CLOSE_X" "$UI_MX_SETTINGS_TAB_CLOSE_Y" ";" sleep 1000
  shot pq-setting-tab-closed
  # The slot deletion and the republished primary KeyPackage reach the relay.
  drive sleep 5000
}

# Waits for MW's comparing prompt, confirms on both sides, and waits for MW to list two devices.
# Sets UI_MX_WHY to a failure reason, or empty on success (not a subshell: shot counts). $1 is the
# scenario's shot prefix.
UI_MX_WHY=""
ui_mx_confirm_link() {
  local pre="$1" p="" prompt deadline n=""
  UI_MX_WHY=""
  deadline=$(( $(date +%s) + 180 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    p=$(pqs_wn_comparing wn_mw); [[ -n "$p" ]] && break
    sleep 3
  done
  [[ -n "$p" ]] || { shot "$pre-no-prompt"; UI_MX_WHY="MW never showed the app's request"; return; }
  prompt=${p%% *}
  shot "$pre-compare"
  drive click "$UI_PQS_MATCH_X" "$UI_PQS_MATCH_Y" ";" sleep 1000
  wn_mw devices link approve --label "Amethyst desktop" "$prompt" >>"$LOG_FILE" 2>&1 || warn "MW approve returned nonzero"
  deadline=$(( $(date +%s) + 120 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    n=$(wn_mw --json devices list 2>/dev/null | jq -c '.result // .' | jq '.devices | length' 2>/dev/null)
    [[ "$n" == 2 ]] && break
    sleep 3
  done
  shot "$pre-linked"
  [[ "$n" == 2 ]] || UI_MX_WHY="MW lists ${n:-no} devices after the link"
}

# Asks MW for its latest prompt until it reads a refusal (or a comparison starts); prints the state.
# A device group that exists and differs reads cannot_link; with none yet, a post-quantum wn reads
# a classical request as update_new_device (mdk#4237).
ui_mx_wait_refusal() {
  local deadline=$(( $(date +%s) + 150 )) st=""
  while [[ $(date +%s) -lt $deadline ]]; do
    st=$(ui_mx_mw_prompt_state); [[ "$st" == cannot_link || "$st" == update_new_device || "$st" == comparing ]] && break
    sleep 3
  done
  printf '%s' "$st"
}

# The state of wn MW's latest prompt.
ui_mx_mw_prompt_state() { wn_mw --json devices link status 2>>"$LOG_FILE" | jq -r '(.result // .) | (.prompts[-1]? // {}) | .state // empty'; }

ui_49_link_refused_offers_setting() {
  RESULT_DIRECTION="app->wn"
  local id=ui_49_link_refused_offers_setting
  step "ui_49: a post-quantum app links to a classical wn: refused, explained, the setting offered"
  ui_mx_enabled || { record_result "$id" skip "needs a post-quantum app and a classical wn (cell A)"; return; }
  pqs_start_wn MW "$UI_MX_MW_DIR" "$UI_MX_MW_SOCKET" || { record_result "$id" fail "MW did not start or log in"; return; }
  ui_pqs_open_devices
  shot ui49-devices-before
  drive click "$UI_PQS_LINK_THIS_X" "$UI_PQS_LINK_THIS_Y" ";" sleep 4000
  local st; st=$(ui_mx_wait_refusal)
  printf 'ui49: MW prompt %s\n' "$st" >>"$LOG_FILE"
  [[ "$st" == cannot_link ]] || { shot ui49-no-refusal; record_result "$id" fail "MW's prompt reads '${st:-none}', not cannot_link"; return; }
  drive sleep 8000
  shot ui49-refused
  # The way out the screen offers: its button opens the setting.
  drive click "$UI_MX_PQ_SETTINGS_X" "$UI_MX_PQ_SETTINGS_Y" ";" sleep 3000
  shot ui49-setting
  drive click "$UI_MX_SWITCH_X" "$UI_MX_SWITCH_Y" ";" sleep 3000
  shot ui49-setting-off
  [[ -n "$(ui_mx_marker)" ]] || { record_result "$id" fail "the switch did not turn the setting off (no marker file); read ui49-setting"; return; }
  # Link again, now classical: back on the refused link screen (the shell keeps it open), its Try
  # again sends a new request; MW shows the code, both sides confirm.
  ui_pqs_open_devices
  drive click "$UI_PQS_LINK_THIS_X" "$UI_PQS_LINK_THIS_Y" ";" sleep 2000
  shot ui49-back-on-link
  drive click "$UI_MX_TRY_AGAIN_X" "$UI_MX_TRY_AGAIN_Y" ";" sleep 4000
  ui_mx_confirm_link ui49
  [[ -z "$UI_MX_WHY" ]] || { record_result "$id" fail "after turning the setting off, $UI_MX_WHY; read ui49-refused, ui49-setting-off"; return; }
  record_result "$id" pass "expected refusal: MW cannot_link; the link screen offered the setting (read ui49-refused), off, then linked classical (2 devices on MW)"
}

ui_50_classical_app_links() {
  RESULT_DIRECTION="app->wn"
  local id=ui_50_classical_app_links
  step "ui_50: a classical app links itself to wn MW (refused and resolved when MW runs post-quantum)"
  ui_mx_classical_enabled || { record_result "$id" skip "needs a classical app (cells C and D)"; return; }
  pqs_start_wn MW "$UI_MX_MW_DIR" "$UI_MX_MW_SOCKET" || { record_result "$id" fail "MW did not start or log in"; return; }
  ui_pqs_open_devices
  shot ui50-devices-before
  drive click "$UI_PQS_LINK_THIS_X" "$UI_PQS_LINK_THIS_Y" ";" sleep 4000
  local note
  if ui_wn_pq; then
    # marmot-spec #565: a post-quantum device links only post-quantum devices.
    local st; st=$(ui_mx_wait_refusal)
    printf 'ui50: MW prompt %s\n' "$st" >>"$LOG_FILE"
    [[ "$st" == cannot_link || "$st" == update_new_device ]] || { shot ui50-no-refusal; record_result "$id" fail "MW's prompt reads '${st:-none}', not a refusal"; return; }
    drive sleep 8000
    shot ui50-refused
    drive click "$UI_MX_PQ_SETTINGS_X" "$UI_MX_PQ_SETTINGS_Y" ";" sleep 3000
    shot ui50-setting
    drive click "$UI_MX_SWITCH_X" "$UI_MX_SWITCH_Y" ";" sleep 3000
    shot ui50-setting-on
    [[ -z "$(ui_mx_marker)" ]] || { record_result "$id" fail "the switch did not turn the setting on (the marker file stays); read ui50-setting"; return; }
    ui_pqs_open_devices
    drive click "$UI_PQS_LINK_THIS_X" "$UI_PQS_LINK_THIS_Y" ";" sleep 2000
    shot ui50-back-on-link
    drive click "$UI_MX_TRY_AGAIN_X" "$UI_MX_TRY_AGAIN_Y" ";" sleep 4000
    note="expected refusal: MW $st; the link screen offered the setting (read ui50-refused), on, then linked on 0x0020 (2 devices on MW)"
  else
    note="classical app and classical wn: linked (2 devices on MW)"
  fi
  ui_mx_confirm_link ui50
  [[ -z "$UI_MX_WHY" ]] || { record_result "$id" fail "$UI_MX_WHY"; return; }
  record_result "$id" pass "$note"
}

UI_MATRIX_SCENARIOS=(ui_49_link_refused_offers_setting)
UI_MATRIX_CLASSICAL_SCENARIOS=(ui_50_classical_app_links)

stop_ui_matrix_daemons() {
  local pid; pid=$(cat "$UI_MX_MW_DIR/pid" 2>/dev/null) || return 0
  [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 1; kill -9 "$pid" 2>/dev/null || true; }
  return 0
}
