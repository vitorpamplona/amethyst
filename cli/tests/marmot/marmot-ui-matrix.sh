# shellcheck shell=bash
#
# marmot-ui-matrix.sh — the link refusal of marmot-spec #565 in the desktop app's UI, for the cell of
# marmot-matrix.sh where the app runs post-quantum and wn does not (cell A). Sourced by
# marmot-ui.sh; marmot-ui.sh adds the scenario only in that cell.
#
#   ui_49_link_refused_offers_setting  the app links itself to a classical wn MW: wn reads the
#                                      request as cannot_link, the link screen explains it and
#                                      offers "Post-quantum settings"; the button opens the
#                                      setting, the user turns it off, links again, and MW lists
#                                      the app. Read ui49-refused and ui49-setting.

UI_MX_MW_DIR="$STATE_DIR/MW"
UI_MX_MW_SOCKET="$UI_MX_MW_DIR/wnd.sock"
wn_mw() { "$WN_BIN" --socket "$UI_MX_MW_SOCKET" "$@"; }

# Coordinates (1600x1000, wide shell), read off ui49-refused and ui49-setting: the refused link
# screen's "Post-quantum settings" button, and the switch on the identity screen it opens.
UI_MX_PQ_SETTINGS_X=750; UI_MX_PQ_SETTINGS_Y=600
UI_MX_SWITCH_X=991; UI_MX_SWITCH_Y=260

ui_mx_enabled() {
  [[ ",${AMETHYST_MARMOT_CIPHERSUITES:-0x0001,0x0020}," == *",0x0020,"* && ",${WN_SUPPORTED_CIPHERSUITES:-}," != *",0x0020,"* ]]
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
  local deadline=$(( $(date +%s) + 150 )) st=""
  while [[ $(date +%s) -lt $deadline ]]; do
    st=$(ui_mx_mw_prompt_state); [[ "$st" == cannot_link || "$st" == comparing ]] && break
    sleep 3
  done
  printf 'ui49: MW prompt %s\n' "$st" >>"$LOG_FILE"
  [[ "$st" == cannot_link ]] || { shot ui49-no-refusal; record_result "$id" fail "MW's prompt reads '${st:-none}', not cannot_link"; return; }
  drive sleep 8000
  shot ui49-refused
  # The way out the screen offers: its button opens the setting.
  drive click "$UI_MX_PQ_SETTINGS_X" "$UI_MX_PQ_SETTINGS_Y" ";" sleep 3000
  shot ui49-setting
  drive click "$UI_MX_SWITCH_X" "$UI_MX_SWITCH_Y" ";" sleep 3000
  shot ui49-setting-off
  local marker; marker=$(find "$APP_RUN_DIR/profile" -name marmot_post_quantum.off 2>/dev/null | head -1)
  [[ -n "$marker" ]] || { record_result "$id" fail "the switch did not turn the setting off (no marker file); read ui49-setting"; return; }
  # Link again, now classical: MW shows the code, both sides confirm.
  drive key escape ";" sleep 1000 ";" key escape ";" sleep 1000
  ui_pqs_open_devices
  drive click "$UI_PQS_LINK_THIS_X" "$UI_PQS_LINK_THIS_Y" ";" sleep 4000
  local p="" prompt
  deadline=$(( $(date +%s) + 180 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    p=$(pqs_wn_comparing wn_mw); [[ -n "$p" ]] && break
    sleep 3
  done
  [[ -n "$p" ]] || { shot ui49-no-second-prompt; record_result "$id" fail "after turning the setting off MW never showed the app's request; read ui49-refused, ui49-setting-off"; return; }
  prompt=${p%% *}
  shot ui49-compare
  drive click "$UI_PQS_MATCH_X" "$UI_PQS_MATCH_Y" ";" sleep 1000
  wn_mw devices link approve --label "Amethyst desktop" "$prompt" >>"$LOG_FILE" 2>&1 || warn "MW approve returned nonzero"
  local n=""
  deadline=$(( $(date +%s) + 120 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    n=$(wn_mw --json devices list 2>/dev/null | jq -c '.result // .' | jq '.devices | length' 2>/dev/null)
    [[ "$n" == 2 ]] && break
    sleep 3
  done
  shot ui49-linked
  [[ "$n" == 2 ]] || { record_result "$id" fail "MW lists ${n:-no} devices after the second link"; return; }
  record_result "$id" pass "expected refusal: MW cannot_link; the link screen offered the setting (read ui49-refused), off, then linked classical (2 devices on MW)"
}

UI_MATRIX_SCENARIOS=(ui_49_link_refused_offers_setting)

stop_ui_matrix_daemons() {
  local pid; pid=$(cat "$UI_MX_MW_DIR/pid" 2>/dev/null) || return 0
  [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 1; kill -9 "$pid" 2>/dev/null || true; }
  return 0
}
