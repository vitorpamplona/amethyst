# shellcheck shell=bash
#
# tests-matrix.sh — tests 142-146: the device links and chats the spec forbids between a
# post-quantum and a classical side (marmot-spec #565, MDK #4237), per cell of the matrix that
# marmot-matrix.sh runs, and the way out each refusal names. A refusal is the expected result: it
# passes with a note that starts "expected refusal", it is never a gap. Each test makes its own
# account and its own wn daemons, so it runs in any order.
#
# amy's side is the account's post-quantum setting (`amy marmot pq-suite on|off`, the app's
# switch), set to the cell's: off when AMY_MARMOT_CIPHERSUITES leaves 0x0020 out, else on. wn's is
# what it runs (WN_SUPPORTED_CIPHERSUITES, set by setup.sh's patch on an MDK that has 0x0020).
#
#   142  amy new device, wn existing, the two sides differ (A, D): amy ends update_other_device (A)
#        or other_device_needs_post_quantum (D); amy turns its setting to wn's and links.
#   143  wn new device, amy existing, the two sides differ (A, D): amy refuses before the code,
#        new_device_classical (A) or update_this_device (D, and wn ends update_other_device);
#        amy turns its setting to wn's and links.
#   144  two amy devices in a 0x0020 device group (amy on): `pq-suite off` is refused
#        (post_quantum_device_group) and a classical wn sign-in ends update_new_device (A; B with
#        a classical wn from the patch).
#   145  two amy devices in a 0x0001 device group (amy off), a post-quantum wn (D): the sign-in
#        ends classical_device_group, which the setting cannot change: `pq-suite on` is allowed,
#        the device group stays 0x0001 and the sign-in ends the same way.
#   146  amy founds a 0x0020 chat and adds a classical wn (A): lacks_chat_suite, nothing sent.
#
# The mirror of 146, cell D: a chat wn founds without amy runs 0x0020, so wn cannot add the
# classical amy to it. Tests 05, 71, 73, 93 and 100 (wn adds amy to its chat) expect that refusal
# there (mx_wn_add_refused); 14 and 15, and 73 for 74-76, found the chat with amy in it instead,
# which wn founds on 0x0001.

mx_amy_pq() { if [[ ",${AMY_MARMOT_CIPHERSUITES:-0x0001,0x0020}," == *",0x0020,"* ]]; then echo on; else echo off; fi; }
mx_flip() { if [[ "$1" == on ]]; then echo off; else echo on; fi; }
mx_wn_patched() { [[ -n "${WN_SUPPORTED_CIPHERSUITES:-}" ]]; }

# The tests that apply to this cell, in run order.
matrix_tests() {
  local amy wn; amy=$(mx_amy_pq); wn=$(devices_pq)
  if [[ "$amy" != "$wn" ]]; then echo test_142_mx_link_amy_new test_143_mx_link_wn_new; fi
  if [[ "$amy" == on ]] && { [[ "$wn" == off ]] || mx_wn_patched; }; then echo test_144_mx_pq_device_group_refuses_classical; fi
  if [[ "$amy" == off && "$wn" == on ]]; then echo test_145_mx_classical_device_group_refuses_pq; fi
  if [[ "$amy" == on && "$wn" == off ]]; then echo test_146_mx_pq_chat_lacks_classical_invitee; fi
}

# Cell D: a chat wn founds without amy is 0x0020, and amy runs 0x0001 alone.
mx_wn_chat_excludes_amy() { [[ "$(mx_amy_pq)" == off && "$(devices_pq)" == on ]]; }

# mx_wn_add_refused WN AMY NPUB GID NAME [FLAGS…]: wn (the function WN) adds the amy account NPUB
# (run by the function AMY) to its 0x0020 chat GID, named NAME. wn must report that member's
# outcome as incompatible_key_package, and amy must get no Welcome. Returns 0 with MX_NOTE set to
# the pass note, else 1 with MX_NOTE the failure.
MX_NOTE=""
mx_wn_add_refused() {
  local wn="$1" amy="$2" npub="$3" gid="$4" name="$5"; shift 5
  local out status
  out=$("$wn" --json groups add-members "$gid" "$npub" "$@" 2>>"$LOG_FILE")
  printf 'add-members %s to %s: %s\n' "$npub" "$name" "$out" >>"$LOG_FILE"
  status=$(jq -r '(.result // .) | [.member_outcomes[]? | .status][0] // empty' <<<"$out" 2>/dev/null)
  if "$amy" marmot await group --name "$name" --timeout 20 >/dev/null 2>&1; then
    MX_NOTE="amy joined $name although wn's chat runs 0x0020 and amy runs 0x0001 (wn said '${status:-nothing}')"; return 1
  fi
  [[ "$status" == incompatible_key_package ]] || { MX_NOTE="wn's outcome for amy reads '${status:-none}', not incompatible_key_package"; return 1; }
  MX_NOTE="expected refusal: wn's add-members reads incompatible_key_package for amy (wn founded the chat on 0x0020 without amy, amy runs 0x0001), nothing sent"
}

amy_x() { local acct="$1"; shift; HOME="$STATE_DIR" AMY_MARMOT_CIPHERSUITES="" "$AMY_BIN" --account "$acct" --secret-backend plaintext --json "$@"; }
mx_sock() { short_socket_path "$STATE_DIR/$1/wnd.sock"; }
mx_wn() { local name="$1"; shift; "$WN_BIN" --socket "$(mx_sock "$name")" "$@"; }

MX_NSEC=""
MX_NPUB=""
mx_key() {
  local key; key=$("$AMY_BIN" --json key generate) || return 1
  MX_NSEC=$(printf '%s' "$key" | jq -r '.nsec')
  MX_NPUB=$(printf '%s' "$key" | jq -r '.npub')
}

# mx_wn_start NAME [SUITES]: a wn daemon signed in as MX_NSEC (SUITES needs the patched wn).
mx_wn_start() {
  local name="$1" suites="${2:-}" dir="$STATE_DIR/$1"
  mkdir -p "$dir/logs"
  if [[ -n "$suites" ]]; then WN_SUPPORTED_CIPHERSUITES="$suites" start_daemon "$name" "$dir" "$(mx_sock "$name")" || return 1
  else start_daemon "$name" "$dir" "$(mx_sock "$name")" || return 1; fi
  printf '%s\n' "$MX_NSEC" | mx_wn "$name" login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || return 1
  local t; for t in nip65 inbox key_package; do mx_wn "$name" relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  mx_wn "$name" keys publish >>"$LOG_FILE" 2>&1 || true
}
mx_wn_stop() {
  local pid; pid=$(cat "$STATE_DIR/$1/pid" 2>/dev/null)
  [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 1; kill -9 "$pid" 2>/dev/null || true; }
  return 0
}

# mx_amy_init ACCOUNT on|off: an amy device of MX_NSEC with that post-quantum setting.
mx_amy_init() {
  amy_x "$1" init --nsec "$MX_NSEC" >>"$LOG_FILE" 2>&1 || return 1
  amy_x "$1" relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  amy_x "$1" marmot pq-suite "$2" >>"$LOG_FILE" 2>&1 || return 1
  amy_x "$1" marmot devices enable >>"$LOG_FILE" 2>&1 || return 1
}

# mx_refusal_of TEXT: the reason of amy's first JSON error in TEXT (a link's end reason, which
# `link_ended` carries as its detail, else the error code), a tab, then its explanation.
mx_refusal_of() {
  printf '%s\n' "$1" | jq -rRn '[inputs | fromjson? | objects | select(.error != null)][0] // {}
    | "\(if .error == "link_ended" then (.detail // "") else (.error // "") end)\t\(.explanation // .detail // "")"' 2>/dev/null
}

# mx_amy_new_attempt ACCOUNT WN: amy ACCOUNT asks to join as a new device and wn WN approves
# any prompt with matching codes. 0 when linked; MX_OUT holds amy's output either way.
MX_OUT=""
mx_amy_new_attempt() {
  local acct="$1" wn="$2"
  local fifo="$STATE_DIR/mx-$acct.fifo" codef="$STATE_DIR/mx-$acct-code.json" out="$STATE_DIR/mx-$acct-link.json" rcf="$STATE_DIR/mx-$acct-link.rc"
  rm -f "$fifo" "$codef" "$out" "$rcf"; mkfifo "$fifo"
  local started; started=$(date +%s)
  ( amy_x "$acct" marmot devices link --new --confirm stdin --code-file "$codef" --timeout 240 --settle 30 <"$fifo" >"$out" 2>&1; echo $? >"$rcf" ) &
  exec 6>"$fifo"
  local deadline=$(( started + 200 )) status prompt="" wncode=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(mx_wn "$wn" --json devices link status 2>>"$LOG_FILE" | wn_result)
    prompt=$(printf '%s' "$status" | jq -r '[.prompts[]? | select(.state == "comparing")][0].prompt_id // empty')
    wncode=$(printf '%s' "$status" | jq -c '[.prompts[]? | select(.state == "comparing")][0].code // empty')
    [[ -n "$prompt" && -s "$codef" ]] && break
    [[ -s "$rcf" ]] && break
    sleep 2
  done
  printf 'matrix %s new -> %s: wn status %s\n' "$acct" "$wn" "$status" >>"$LOG_FILE"
  if [[ -n "$prompt" && -s "$codef" ]] && compare_codes "$codef" "$wncode"; then
    (printf 'yes\n' >&6) 2>/dev/null || true
    mx_wn "$wn" devices link approve --label "$acct" "$prompt" >>"$LOG_FILE" 2>&1 || true
  else
    (printf 'no\n' >&6) 2>/dev/null || true
  fi
  exec 6>&-
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 300 )) ]]; do sleep 2; done
  MX_OUT=$(cat "$out" 2>/dev/null)
  printf 'matrix %s new: rc %s %s\n' "$acct" "$(cat "$rcf" 2>/dev/null)" "$MX_OUT" >>"$LOG_FILE"
  [[ "$(cat "$rcf" 2>/dev/null)" == 0 ]]
}

# mx_amy_existing_attempt ACCOUNT WN: amy ACCOUNT answers wn WN's sign-in; both confirm matching
# codes. 0 when linked; MX_OUT holds amy's output, MX_WN_END wn's end state.
MX_WN_END=""
mx_amy_existing_attempt() {
  local acct="$1" wn="$2"
  local fifo="$STATE_DIR/mx-$acct-e.fifo" codef="$STATE_DIR/mx-$acct-e-code.json" out="$STATE_DIR/mx-$acct-e-link.json" rcf="$STATE_DIR/mx-$acct-e-link.rc"
  rm -f "$fifo" "$codef" "$out" "$rcf"; mkfifo "$fifo"
  local started; started=$(date +%s)
  ( amy_x "$acct" marmot devices link --existing --label "$wn" --confirm stdin --code-file "$codef" --timeout 240 --settle 30 <"$fifo" >"$out" 2>&1; echo $? >"$rcf" ) &
  exec 6>"$fifo"
  sleep 3
  mx_wn "$wn" devices link start >>"$LOG_FILE" 2>&1 || true
  local deadline=$(( started + 200 )) status wncode="" st=""
  MX_WN_END=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(mx_wn "$wn" --json devices link status 2>>"$LOG_FILE" | wn_result)
    wncode=$(printf '%s' "$status" | jq -c 'select(.new_device.state == "comparing") | .new_device.code // empty')
    st=$(printf '%s' "$status" | jq -r '.new_device | (.reason // .state) // empty')
    [[ -n "$wncode" && -s "$codef" ]] && break
    [[ "$st" == *update_other_device* || "$st" == ended* ]] && { MX_WN_END="$st"; break; }
    if [[ -s "$rcf" ]]; then
      # amy ended first; give wn a moment to show its own end
      sleep 6
      MX_WN_END=$(mx_wn "$wn" --json devices link status 2>>"$LOG_FILE" | wn_result | jq -r '.new_device | (.reason // .state) // empty')
      break
    fi
    sleep 2
  done
  printf 'matrix %s existing <- %s: wn status %s\n' "$acct" "$wn" "$status" >>"$LOG_FILE"
  if [[ -n "$wncode" && -s "$codef" ]] && compare_codes "$codef" "$wncode"; then
    mx_wn "$wn" devices link confirm-match >>"$LOG_FILE" 2>&1 || true
    (printf 'yes\n' >&6) 2>/dev/null || true
  else
    (printf 'no\n' >&6) 2>/dev/null || true
  fi
  exec 6>&-
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 300 )) ]]; do sleep 2; done
  MX_OUT=$(cat "$out" 2>/dev/null)
  printf 'matrix %s existing: rc %s %s; wn end %s\n' "$acct" "$(cat "$rcf" 2>/dev/null)" "$MX_OUT" "$MX_WN_END" >>"$LOG_FILE"
  [[ "$(cat "$rcf" 2>/dev/null)" == 0 ]]
}

# mx_tail TEXT: the end of amy's output on one line, without the relay and JVM noise.
mx_tail() { printf '%s\n' "$1" | grep -v '^\[cli\]\|^Picked up\|^WARNING\|^$' | tr '\n' ' ' | tail -c 240; }

mx_device_group_suite() { amy_x "$1" marmot pq-suite show 2>/dev/null | jq -r '.device_group_ciphersuite // empty'; }
mx_wn_device_count() { mx_wn "$1" --json devices list 2>/dev/null | wn_result | jq '.devices | length' 2>/dev/null; }

test_142_mx_link_amy_new() {
  local amy; amy=$(mx_amy_pq)
  local want="update_other_device"; [[ "$amy" == off ]] && want="other_device_needs_post_quantum"
  banner "Test 142 — matrix: amy new device (post-quantum $amy), wn existing: $want, then the way out"
  local id="142 matrix amy new -> wn existing, suites differ"
  wn_devices_gap "$id" && return
  mx_key || { record_result "$id" fail "key generate failed"; return; }
  mx_wn_start MXW1 || { record_result "$id" fail "wn MXW1 did not start"; return; }
  mx_amy_init MX1 "$amy" || { record_result "$id" fail "amy MX1 setup failed"; mx_wn_stop MXW1; return; }
  if mx_amy_new_attempt MX1 MXW1; then mx_wn_stop MXW1; record_result "$id" fail "amy (post-quantum $amy) linked into wn's device group; marmot#565 forbids it"; return; fi
  local code expl; IFS=$'\t' read -r code expl <<<"$(mx_refusal_of "$MX_OUT")"
  if [[ "$code" != "$want" || -z "$expl" || "$MX_OUT" != *post_quantum_setting_helps* ]]; then
    mx_wn_stop MXW1
    # The existing device refuses a new device of the other suite from MDK 0.23 (mdk#4106); an
    # older wn neither links nor refuses, so amy waits out its timeout.
    if (( $(wn_minor) < 23 )); then
      record_result "$id" gap "wn $(wn_version) predates the pairing ciphersuite check (mdk#4106, MDK 0.23): it never answers, amy ended '${code:-no error}'"; return
    fi
    record_result "$id" fail "amy ended '${code:-no error}', not $want with an explanation and the setting: $(mx_tail "$MX_OUT")"; return
  fi
  # The way out the refusal names: this account's setting to wn's side, then link again.
  local flip; flip=$(mx_flip "$amy")
  amy_x MX1 marmot pq-suite "$flip" >>"$LOG_FILE" 2>&1 || { mx_wn_stop MXW1; record_result "$id" fail "expected refusal $code, but pq-suite $flip failed"; return; }
  if ! mx_amy_new_attempt MX1 MXW1; then mx_wn_stop MXW1; record_result "$id" fail "expected refusal $code; after pq-suite $flip the link failed: $(mx_tail "$MX_OUT")"; return; fi
  local n; n=$(mx_wn_device_count MXW1)
  mx_wn_stop MXW1
  [[ "$n" == 2 ]] || { record_result "$id" fail "expected refusal $code; after pq-suite $flip wn lists ${n:-no} devices"; return; }
  record_result "$id" pass "expected refusal: $code (\"$expl\"); after pq-suite $flip amy linked, device group $(mx_device_group_suite MX1)"
}

test_143_mx_link_wn_new() {
  local amy; amy=$(mx_amy_pq)
  local want="new_device_classical"; [[ "$amy" == off ]] && want="update_this_device"
  banner "Test 143 — matrix: wn new device, amy existing (post-quantum $amy): $want, then the way out"
  local id="143 matrix wn new -> amy existing, suites differ"
  wn_devices_gap "$id" && return
  mx_key || { record_result "$id" fail "key generate failed"; return; }
  mx_amy_init MX3 "$amy" || { record_result "$id" fail "amy MX3 setup failed"; return; }
  mx_wn_start MXW3 || { record_result "$id" fail "wn MXW3 did not start"; return; }
  if mx_amy_existing_attempt MX3 MXW3; then mx_wn_stop MXW3; record_result "$id" fail "amy (post-quantum $amy) linked wn; marmot#565 forbids it"; return; fi
  local code expl; IFS=$'\t' read -r code expl <<<"$(mx_refusal_of "$MX_OUT")"
  if [[ "$code" != "$want" || -z "$expl" || "$MX_OUT" != *post_quantum_setting_helps* ]]; then
    mx_wn_stop MXW3; record_result "$id" fail "amy ended '${code:-no error}', not $want with an explanation and the setting: $(mx_tail "$MX_OUT")"; return
  fi
  local wn_end="$MX_WN_END"
  if [[ "$amy" == off && "$wn_end" != *update_other_device* ]]; then
    mx_wn_stop MXW3; record_result "$id" fail "expected refusal $code on amy; wn's sign-in ended '${wn_end:-no state}', not update_other_device"; return
  fi
  mx_wn MXW3 devices link cancel >>"$LOG_FILE" 2>&1 || true
  local flip; flip=$(mx_flip "$amy")
  amy_x MX3 marmot pq-suite "$flip" >>"$LOG_FILE" 2>&1 || { mx_wn_stop MXW3; record_result "$id" fail "expected refusal $code, but pq-suite $flip failed"; return; }
  if ! mx_amy_existing_attempt MX3 MXW3; then mx_wn_stop MXW3; record_result "$id" fail "expected refusal $code; after pq-suite $flip the link failed: $(mx_tail "$MX_OUT")"; return; fi
  local deadline=$(( $(date +%s) + 90 )) n=""
  while [[ $(date +%s) -lt $deadline ]]; do
    n=$(mx_wn_device_count MXW3); [[ "$n" == 2 ]] && break
    amy_x MX3 marmot devices sync --timeout 3 >/dev/null 2>>"$LOG_FILE"; sleep 2
  done
  mx_wn_stop MXW3
  [[ "$n" == 2 ]] || { record_result "$id" fail "expected refusal $code; after pq-suite $flip wn lists ${n:-no} devices"; return; }
  record_result "$id" pass "expected refusal: $code (\"$expl\")${wn_end:+, wn $wn_end}; after pq-suite $flip wn linked, device group $(mx_device_group_suite MX3)"
}

test_144_mx_pq_device_group_refuses_classical() {
  banner "Test 144 — matrix: a 0x0020 device group of two amy devices refuses a classical wn"
  local id="144 matrix 0x0020 device group refuses classical wn"
  wn_devices_gap "$id" && return
  mx_key || { record_result "$id" fail "key generate failed"; return; }
  mx_amy_init MX4 on && mx_amy_init MX5 on || { record_result "$id" fail "amy MX4/MX5 setup failed"; return; }
  amy_link_pair MX4 MX5 || { record_result "$id" fail "MX4 and MX5 did not link"; return; }
  local suite; suite=$(mx_device_group_suite MX4)
  [[ "$suite" == 32 || "$suite" == 0x0020 ]] || { record_result "$id" fail "the amy device group is '${suite:-none}', not 0x0020"; return; }
  local off; off=$(amy_x MX4 marmot pq-suite off 2>&1)
  [[ "$off" == *post_quantum_device_group* ]] || { record_result "$id" fail "pq-suite off in a 0x0020 device group was not refused: $(mx_tail "$off")"; return; }
  [[ "$(amy_x MX4 marmot pq-suite show 2>/dev/null | jq -r '.post_quantum')" == true ]] || { record_result "$id" fail "the refused pq-suite off still turned the setting off"; return; }
  local classical=""; [[ "$(devices_pq)" == on ]] && classical=0x0001
  mx_wn_start MXW4 "$classical" || { record_result "$id" fail "wn MXW4 did not start"; return; }
  if mx_amy_existing_attempt MX4 MXW4; then mx_wn_stop MXW4; record_result "$id" fail "the 0x0020 device group linked a classical wn"; return; fi
  mx_wn_stop MXW4
  local code expl; IFS=$'\t' read -r code expl <<<"$(mx_refusal_of "$MX_OUT")"
  [[ "$code" == update_new_device && -n "$expl" ]] || { record_result "$id" fail "amy ended '${code:-no error}', not update_new_device: $(mx_tail "$MX_OUT")"; return; }
  record_result "$id" pass "expected refusals: pq-suite off -> post_quantum_device_group; classical wn -> $code (\"$expl\")"
}

test_145_mx_classical_device_group_refuses_pq() {
  banner "Test 145 — matrix: a 0x0001 device group of two amy devices refuses a post-quantum wn"
  local id="145 matrix 0x0001 device group refuses post-quantum wn"
  wn_devices_gap "$id" && return
  mx_key || { record_result "$id" fail "key generate failed"; return; }
  mx_amy_init MX6 off && mx_amy_init MX7 off || { record_result "$id" fail "amy MX6/MX7 setup failed"; return; }
  amy_link_pair MX6 MX7 || { record_result "$id" fail "MX6 and MX7 did not link"; return; }
  local suite; suite=$(mx_device_group_suite MX6)
  [[ "$suite" == 1 || "$suite" == 0x0001 ]] || { record_result "$id" fail "the amy device group is '${suite:-none}', not 0x0001"; return; }
  mx_wn_start MXW5 || { record_result "$id" fail "wn MXW5 did not start"; return; }
  if mx_amy_existing_attempt MX6 MXW5; then mx_wn_stop MXW5; record_result "$id" fail "the 0x0001 device group linked a post-quantum wn"; return; fi
  local code expl; IFS=$'\t' read -r code expl <<<"$(mx_refusal_of "$MX_OUT")"
  [[ "$code" == classical_device_group && -n "$expl" && "$MX_OUT" != *post_quantum_setting_helps* ]] || { mx_wn_stop MXW5; record_result "$id" fail "amy (off) ended '${code:-no error}', not classical_device_group without the setting as a way out: $(mx_tail "$MX_OUT")"; return; }
  # Turning it on is allowed; the device group stays classical and still cannot take the PQ wn.
  mx_wn MXW5 devices link cancel >>"$LOG_FILE" 2>&1 || true
  amy_x MX6 marmot pq-suite on >>"$LOG_FILE" 2>&1 || { mx_wn_stop MXW5; record_result "$id" fail "pq-suite on was refused in a classical device group"; return; }
  if mx_amy_existing_attempt MX6 MXW5; then mx_wn_stop MXW5; record_result "$id" fail "after pq-suite on the 0x0001 device group linked a post-quantum wn"; return; fi
  mx_wn_stop MXW5
  local code2 expl2; IFS=$'\t' read -r code2 expl2 <<<"$(mx_refusal_of "$MX_OUT")"
  suite=$(mx_device_group_suite MX6)
  [[ "$code2" == classical_device_group && -n "$expl2" ]] || { record_result "$id" fail "after pq-suite on amy ended '${code2:-no error}', not classical_device_group: $(mx_tail "$MX_OUT")"; return; }
  [[ "$suite" == 1 || "$suite" == 0x0001 ]] || { record_result "$id" fail "pq-suite on changed the device group to '$suite'"; return; }
  record_result "$id" pass "expected refusals: off -> $code; on -> $code2 (\"$expl2\"); device group stays 0x0001"
}

test_146_mx_pq_chat_lacks_classical_invitee() {
  banner "Test 146 — matrix: amy founds a 0x0020 chat and adds a classical wn: lacks_chat_suite"
  local id="146 matrix 0x0020 chat, classical invitee"
  mx_key || { record_result "$id" fail "key generate failed"; return; }
  mx_wn_start MXW6 || { record_result "$id" fail "wn MXW6 did not start"; return; }
  local npub="$MX_NPUB" out gid
  sleep 3
  out=$(amy_json marmot group create --name "Matrix-146" --ciphersuite 0x0020) || { mx_wn_stop MXW6; record_result "$id" fail "amy could not found a 0x0020 chat: $out"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  out=$(amy_json marmot group add "$gid" "$npub" 2>&1)
  printf 'test 146 add: %s\n' "$out" >>"$LOG_FILE"
  local invites; invites=$(mx_wn MXW6 --json groups invites 2>/dev/null | jq_list invites | jq_group_id | wc -l)
  mx_wn_stop MXW6
  [[ "$out" == *lacks_chat_suite* ]] || { record_result "$id" fail "adding a classical wn to a 0x0020 chat did not report lacks_chat_suite: $(mx_tail "$out")"; return; }
  [[ "${invites:-0}" -eq 0 ]] || { record_result "$id" fail "wn received an invite to a chat it cannot join"; return; }
  record_result "$id" pass "expected refusal: lacks_chat_suite, no invite sent"
}
