# shellcheck shell=bash
#
# tests-pq-suite.sh — tests 120-126: the post-quantum MLS ciphersuite 0x0020
# (MLS_128_MLKEM768X25519_CHACHA20POLY1305_SHA384_MLDSA44) between amy and wn.
#
# Both sides run 0x0020 beside 0x0001 by default: amy as the app does (Context.CIPHERSUITES_ENV
# overrides it), and wn when built from an MDK with #4310 (PQ on by default), which preflight
# (setup.sh) detects. It then applies patches/mdk-wn-ciphersuites-env.patch, which lets wn/wnd read
#
#   WN_SUPPORTED_CIPHERSUITES=0x0001,0x0020 exported by preflight; tests 133/137 start a
#                                           classical wn with 0x0001 (wn-cli has no switch)
#   WN_REINIT_AUTO_UPGRADE=0                wn starts no ReInit on its own (cell H runs it on:
#                                           tests-reinit.sh)
#
# Against an MDK without 0x0020 (v0.23.0; the default pin, v0.24.0, has it) every test here skips.
# WN_PQ_SUITES=1 builds an older MDK with its PQ feature instead.
#
#   120  KeyPackages: each side's 0x0001 primary lists 0x0020, and its 0x0020
#        KeyPackage sits in the derived slot SHA-256("marmot-kp-slot-suite" ||
#        d_primary || u16_be(0x0020)) (`foundation/key-packages.md`).
#   121  amy founds a 0x0020 group and adds wn, which joins with its 0x0020
#        KeyPackage; messages cross both ways.
#   122  wn founds a group with amy: MDK picks the strongest suite both run, so
#        amy joins a 0x0020 group; messages cross both ways.
#   123  a classical group amy founds stays 0x0001 with a PQ wn in it (wn's
#        primary is the one invited); messages cross.
#   124  device group, wn W existing and amy D new: D links with its 0x0020
#        KeyPackage, so the device group is 0x0020.
#   125  device group, amy D existing and wn W2 new.
#   126  device group between two amy devices on 0x0020, then a 0x0020 chat
#        made on one reaches the other through a 0x0020 private KeyPackage.
#
# Needs the headless runner's relay, A/B identities and helpers.

PQ_SUITE="0x0020"

# derive_suite_slot <d_primary hex> <suite id hex, e.g. 0x0020>
derive_suite_slot() {
  python3 -I -c 'import hashlib,sys; p=bytes.fromhex(sys.argv[1]); cs=int(sys.argv[2],16); print(hashlib.sha256(b"marmot-kp-slot-suite"+p+cs.to_bytes(2,"big")).hexdigest())' "$1" "$2"
}

# pq_check <npub> [--ciphersuite X]: amy's view of that account's KeyPackage.
pq_check() { amy_json marmot key-package check "$@" 2>>"$LOG_FILE"; }

# The ciphersuite amy reads for one of its groups.
pq_group_suite() { amy_json marmot group show "$1" 2>/dev/null | jq -r '.ciphersuite // empty'; }

pq_enabled() {
  [[ ",${AMY_MARMOT_CIPHERSUITES:-0x0001,0x0020}," == *",$PQ_SUITE,"* && ",${WN_SUPPORTED_CIPHERSUITES:-}," == *",$PQ_SUITE,"* ]]
}

pq_slots_of() {
  local who="$1" npub="$2" primary secondary pslot sslot lists
  primary=$(pq_check "$npub") || { printf 'no %s primary KeyPackage' "$who"; return 1; }
  secondary=$(pq_check "$npub" --ciphersuite "$PQ_SUITE") || { printf 'no %s %s KeyPackage' "$who" "$PQ_SUITE"; return 1; }
  printf 'test 120 %s primary: %s\n%s secondary: %s\n' "$who" "$primary" "$who" "$secondary" >>"$LOG_FILE"
  pslot=$(printf '%s' "$primary" | jq -r '.slot')
  sslot=$(printf '%s' "$secondary" | jq -r '.slot')
  lists=$(printf '%s' "$primary" | jq -c '.leaf_ciphersuites')
  [[ "$(printf '%s' "$primary" | jq -r '.ciphersuite')" == 0x0001 ]] || { printf '%s primary is not 0x0001' "$who"; return 1; }
  printf '%s' "$lists" | jq -e --arg s "$PQ_SUITE" 'index($s) != null' >/dev/null || { printf '%s primary lists %s, not %s' "$who" "$lists" "$PQ_SUITE"; return 1; }
  [[ "$(printf '%s' "$secondary" | jq -r '.ciphersuite')" == "$PQ_SUITE" ]] || { printf '%s secondary is %s' "$who" "$(printf '%s' "$secondary" | jq -r '.ciphersuite')"; return 1; }
  [[ "$sslot" == "$(derive_suite_slot "$pslot" "$PQ_SUITE")" ]] || { printf '%s secondary slot %s is not derive_suite_slot(%s)' "$who" "$sslot" "$pslot"; return 1; }
  printf '%s primary %s.., %s in %s..' "$who" "${pslot:0:8}" "$PQ_SUITE" "${sslot:0:8}"
}

test_120_pq_keypackage_slots() {
  banner "Test 120 — 0x0020 KeyPackages in derived secondary slots, both ways"
  local id="120 0x0020 KeyPackage slots"
  pq_enabled || { record_result "$id" skip "wn does not run 0x0020: use an MDK with #4310 (MDK_PIN) or WN_PQ_SUITES=1"; return; }
  wn_b keys publish >>"$LOG_FILE" 2>&1 || true
  sleep 3
  local a b
  a=$(pq_slots_of amy "$A_NPUB") || { record_result "$id" fail "$a"; return; }
  b=$(pq_slots_of wn "$B_NPUB") || { record_result "$id" fail "$b"; return; }
  record_result "$id" pass "$a; $b"
}

test_121_pq_group_amy_to_wn() {
  banner "Test 121 — amy founds a 0x0020 group, wn joins, messages cross"
  local id="121 0x0020 group amy->wn"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local out gid mls b_ignore b_gid suite
  b_ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "PQ-121" --ciphersuite "$PQ_SUITE") || { record_result "$id" fail "amy create --ciphersuite failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id'); mls=$(printf '%s' "$out" | jq -r '.mls_group_id')
  [[ "$(printf '%s' "$out" | jq -r '.ciphersuite')" == "$PQ_SUITE" ]] || { record_result "$id" fail "the group is $(printf '%s' "$out" | jq -r '.ciphersuite')"; return; }
  amy_json marmot group add "$gid" "$B_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy group add failed (no 0x0020 KeyPackage of wn?)"; return; }
  b_gid=$(wait_for_invite B 90 "$b_ignore") || { record_result "$id" fail "wn never received the invite"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "pq hello from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls" "pq hello from amy" 90 || { record_result "$id" fail "wn did not read amy's message"; return; }
  wn_b messages send "$mls" "pq hello from wn" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$gid" --match "pq hello from wn" --timeout 60 >/dev/null || { record_result "$id" fail "amy did not read wn's message"; return; }
  suite=$(pq_group_suite "$gid")
  [[ "$suite" == "$PQ_SUITE" ]] || { record_result "$id" fail "amy reads the group as $suite"; return; }
  save_state GROUP_121 "$gid"; save_state GROUP_121_MLS "$mls"
  record_result "$id" pass "group $suite, both ways"
}

test_122_pq_group_wn_to_amy() {
  banner "Test 122 — wn founds a group with amy: 0x0020, messages cross"
  local id="122 0x0020 group wn->amy"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local out mls a_out gid suite
  out=$(wn_b --json groups create "PQ-122" "$A_NPUB" 2>>"$LOG_FILE") || { record_result "$id" fail "wn groups create failed"; return; }
  mls=$(printf '%s' "$out" | jq_group_id)
  a_out=$(amy_json marmot await group --name "PQ-122" --timeout 90) || { record_result "$id" fail "amy never joined wn's group"; return; }
  gid=$(printf '%s' "$a_out" | jq -r '.group_id')
  suite=$(pq_group_suite "$gid")
  wn_b messages send "$mls" "pq ping from wn" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$gid" --match "pq ping from wn" --timeout 60 >/dev/null || { record_result "$id" fail "amy did not read wn's message (group $suite)"; return; }
  amy_json marmot message send "$gid" "pq pong from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls" "pq pong from amy" 90 || { record_result "$id" fail "wn did not read amy's reply (group $suite)"; return; }
  [[ "$suite" == "$PQ_SUITE" ]] || { record_result "$id" fail "wn founded the group on $suite, not $PQ_SUITE (messages crossed)"; return; }
  record_result "$id" pass "wn founded $suite; both ways"
}

test_123_classical_group_with_pq_wn() {
  banner "Test 123 — a classical amy group with a post-quantum wn stays 0x0001"
  local id="123 0x0001 group with PQ peers"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local out gid mls b_ignore b_gid suite
  b_ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "PQ-123") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id'); mls=$(printf '%s' "$out" | jq -r '.mls_group_id')
  amy_json marmot group add "$gid" "$B_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy group add failed"; return; }
  b_gid=$(wait_for_invite B 90 "$b_ignore") || { record_result "$id" fail "wn never received the invite"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "classic from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls" "classic from amy" 90 || { record_result "$id" fail "wn did not read amy's message"; return; }
  wn_b messages send "$mls" "classic from wn" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$gid" --match "classic from wn" --timeout 60 >/dev/null || { record_result "$id" fail "amy did not read wn's message"; return; }
  suite=$(pq_group_suite "$gid")
  [[ "$suite" == 0x0001 ]] || { record_result "$id" fail "amy reads the group as $suite"; return; }
  record_result "$id" pass "group stays 0x0001 with PQ members"
}

# --- device groups on 0x0020 --------------------------------------------------
# A fresh account P on wn PW (and later PW2) and amy PD, apart from the K of tests 40-54.
PW_DIR="$STATE_DIR/PW"
PW2_DIR="$STATE_DIR/PW2"
PW_SOCKET="$(short_socket_path "$PW_DIR/wnd.sock")"
PW2_SOCKET="$(short_socket_path "$PW2_DIR/wnd.sock")"
P_NSEC=""
P_HEX=""
PD_PQ_BEFORE=""     # PD's own key before any link (test 127)
wn_pw() { "$WN_BIN" --socket "$PW_SOCKET" "$@"; }
wn_pw2() { "$WN_BIN" --socket "$PW2_SOCKET" "$@"; }
amy_p() { local acct="$1"; shift; HOME="$STATE_DIR" "$AMY_BIN" --account "$acct" --secret-backend plaintext --json ${AMY_P_VERBOSE:+--verbose} "$@"; }

pq_devices_setup() {
  [[ -n "$P_HEX" ]] && return 0
  local key
  key=$("$AMY_BIN" --json key generate) || return 1
  P_NSEC=$(printf '%s' "$key" | jq -r '.nsec')
  P_HEX=$(printf '%s' "$key" | jq -r '.pubkey')
  mkdir -p "$PW_DIR/logs" "$PW2_DIR/logs"
  start_daemon PW "$PW_DIR" "$PW_SOCKET" || return 1
  printf '%s\n' "$P_NSEC" | wn_pw login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || return 1
  local t
  for t in nip65 inbox key_package; do wn_pw relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  wn_pw keys publish >>"$LOG_FILE" 2>&1 || true
  amy_p PD init --nsec "$P_NSEC" >>"$LOG_FILE" 2>&1 || return 1
  amy_p PD relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  amy_p PD marmot devices enable >>"$LOG_FILE" 2>&1 || return 1
  # PD's own post-quantum key before any link: test 127 checks it became the founder's.
  PD_PQ_BEFORE=$(amy_p PD marmot pq-key show 2>/dev/null | jq -r '.pq_pubkey_hash // empty')
  save_state PD_PQ_BEFORE "$PD_PQ_BEFORE"
  sleep 2
}

stop_pq_daemons() {
  local d pid
  # QW, RW and SW are the seed tests' own wn daemons (tests-pq-seed.sh): left running, a later
  # run finds them "already running" on the last run's accounts.
  for d in "$PW_DIR" "$PW2_DIR" "$STATE_DIR/QW" "$STATE_DIR/RW" "$STATE_DIR/SW"; do
    [[ -f "$d/pid" ]] || continue
    pid=$(cat "$d/pid" 2>/dev/null); [[ -n "$pid" ]] || continue
    kill -CONT "$pid" 2>/dev/null || continue
    kill "$pid" 2>/dev/null
    local _; for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.25; done
    kill -0 "$pid" 2>/dev/null && kill -9 "$pid" 2>/dev/null
  done
  return 0
}

# pq_tell <answer>: the line amy's --confirm stdin reads. A subshell, so a link that already
# ended (amy exited and the fifo has no reader) costs a SIGPIPE there, not the harness.
pq_tell() { (printf '%s\n' "$1" >&8) 2>/dev/null || true; }

# The ciphersuite of amy account $1's device group.
pq_device_group_suite() { amy_p "$1" marmot devices list 2>/dev/null | jq -r '.device_group_ciphersuite // empty'; }

test_124_pq_link_wn_existing_amy_new() {
  banner "Test 124 — device group on 0x0020: wn PW existing, amy PD new"
  local id="124 0x0020 device link wn existing -> amy new"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  pq_devices_setup || { record_result "$id" fail "setup failed"; return; }
  local fifo="$STATE_DIR/pd-confirm.fifo" codef="$STATE_DIR/pd-code.json" out="$STATE_DIR/pd-link.json" rcf="$STATE_DIR/pd-link.rc"
  rm -f "$fifo" "$codef" "$out" "$rcf"; mkfifo "$fifo"
  local started=$(date +%s)
  ( amy_p PD marmot devices link --new --confirm stdin --code-file "$codef" --timeout 300 --settle 40 <"$fifo" >"$out" 2>>"$LOG_FILE"; echo $? >"$rcf" ) &
  exec 8>"$fifo"
  local deadline=$(( started + 240 )) status prompt="" wncode=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(wn_pw --json devices link status 2>>"$LOG_FILE" | jq -c '.result // .')
    prompt=$(printf '%s' "$status" | jq -r '[.prompts[]? | select(.state == "comparing")][0].prompt_id // empty')
    wncode=$(printf '%s' "$status" | jq -c '[.prompts[]? | select(.state == "comparing")][0].code // empty')
    [[ -n "$prompt" && -s "$codef" ]] && break
    # MDK refuses a sign-in it cannot found a post-quantum device group with before comparing.
    printf '%s' "$status" | jq -e '[.prompts[]? | .state] | any(. == "update_new_device" or . == "update_this_device" or . == "ended")' >/dev/null 2>&1 && break
    sleep 2
  done
  printf 'test 124 wn link status: %s\n' "$status" >>"$LOG_FILE"
  if [[ -z "$prompt" || ! -s "$codef" ]]; then
    pq_tell no; exec 8>&-
    record_result "$id" fail "no codes to compare; wn prompt: $(printf '%s' "$status" | jq -c '[.prompts[]? | {state, reason: (.reason // .missing // null)}]' 2>/dev/null)"; return
  fi
  if ! compare_codes "$codef" "$wncode"; then pq_tell no; exec 8>&-; record_result "$id" fail "the seven emoji differ"; return; fi
  pq_tell yes
  wn_pw devices link approve --label "amy" "$prompt" >>"$LOG_FILE" 2>&1 || warn "wn approve returned nonzero"
  exec 8>&-
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 330 )) ]]; do sleep 2; done
  local rc; rc=$(cat "$rcf" 2>/dev/null)
  [[ "$rc" == 0 ]] || { record_result "$id" fail "amy devices link exited ${rc:-<none>}: $(tail -c 300 "$out")"; return; }
  local suite wn_n
  suite=$(pq_device_group_suite PD)
  wn_n=$(wn_pw --json devices list 2>/dev/null | jq -c '.result // .' | jq '.devices | length')
  [[ "$wn_n" == 2 ]] || { record_result "$id" fail "wn lists $wn_n devices"; return; }
  [[ "$suite" == "$PQ_SUITE" ]] || { record_result "$id" fail "the device group is ${suite:-unknown}"; return; }
  record_result "$id" pass "linked; device group $suite"
}

test_125_pq_link_amy_existing_wn_new() {
  banner "Test 125 — device group on 0x0020: amy PD existing, wn PW2 new"
  local id="125 0x0020 device link amy existing -> wn new"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  pq_devices_setup || { record_result "$id" fail "setup failed"; return; }
  start_daemon PW2 "$PW2_DIR" "$PW2_SOCKET" || { record_result "$id" fail "PW2 did not start"; return; }
  printf '%s\n' "$P_NSEC" | wn_pw2 login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn login on PW2 failed"; return; }
  local t
  for t in nip65 inbox key_package; do wn_pw2 relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  wn_pw2 keys publish >>"$LOG_FILE" 2>&1 || true
  local fifo="$STATE_DIR/pd2-confirm.fifo" codef="$STATE_DIR/pd2-code.json" out="$STATE_DIR/pd2-link.json" rcf="$STATE_DIR/pd2-link.rc"
  rm -f "$fifo" "$codef" "$out" "$rcf"; mkfifo "$fifo"
  local started=$(date +%s)
  ( amy_p PD marmot devices link --existing --label "wn 2" --confirm stdin --code-file "$codef" --timeout 300 --settle 30 <"$fifo" >"$out" 2>>"$LOG_FILE"; echo $? >"$rcf" ) &
  exec 8>"$fifo"
  sleep 3
  # PW would answer too; freeze it so the answer under test is amy's.
  local w_pid; w_pid=$(cat "$PW_DIR/pid" 2>/dev/null)
  [[ -n "$w_pid" ]] && kill -STOP "$w_pid" 2>/dev/null
  wn_pw2 devices link start >>"$LOG_FILE" 2>&1 || { [[ -n "$w_pid" ]] && kill -CONT "$w_pid"; pq_tell no; exec 8>&-; record_result "$id" fail "wn devices link start failed"; return; }
  local deadline=$(( started + 240 )) status wncode=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(wn_pw2 --json devices link status 2>>"$LOG_FILE" | jq -c '.result // .')
    wncode=$(printf '%s' "$status" | jq -c 'select(.new_device.state == "comparing") | .new_device.code // empty')
    [[ -n "$wncode" && -s "$codef" ]] && break
    printf '%s' "$status" | jq -e '.new_device.state | . == "ended" or . == "update_other_device"' >/dev/null 2>&1 && break
    sleep 2
  done
  printf 'test 125 wn link status: %s\n' "$status" >>"$LOG_FILE"
  if [[ -z "$wncode" || ! -s "$codef" ]]; then
    pq_tell no; exec 8>&-; [[ -n "$w_pid" ]] && kill -CONT "$w_pid" 2>/dev/null
    record_result "$id" fail "no codes to compare; wn new device: $(printf '%s' "$status" | jq -c '.new_device' 2>/dev/null); amy: $(tail -c 200 "$out")"; return
  fi
  if ! compare_codes "$codef" "$wncode"; then pq_tell no; exec 8>&-; [[ -n "$w_pid" ]] && kill -CONT "$w_pid"; record_result "$id" fail "the seven emoji differ"; return; fi
  wn_pw2 devices link confirm-match >>"$LOG_FILE" 2>&1 || warn "wn confirm-match returned nonzero"
  pq_tell yes; exec 8>&-
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 330 )) ]]; do sleep 2; done
  [[ -n "$w_pid" ]] && kill -CONT "$w_pid" 2>/dev/null
  local rc; rc=$(cat "$rcf" 2>/dev/null)
  [[ "$rc" == 0 ]] || { record_result "$id" fail "amy devices link --existing exited ${rc:-<none>}: $(tail -c 300 "$out")"; return; }
  # PD's roster: PD and PW2, plus PW when test 124 linked it.
  local want w2n="" wdeadline=$(( $(date +%s) + 120 ))
  want=$(amy_p PD marmot devices list 2>/dev/null | jq '.devices | length')
  while [[ $(date +%s) -lt $wdeadline ]]; do
    w2n=$(wn_pw2 --json devices list 2>/dev/null | jq -c '.result // .' | jq '.devices | length')
    [[ -n "$want" && "$want" -ge 2 && "$w2n" == "$want" ]] && break
    amy_p PD marmot devices sync --timeout 3 >/dev/null 2>>"$LOG_FILE"
    sleep 2
  done
  [[ -n "$want" && "$want" -ge 2 && "$w2n" == "$want" ]] || { record_result "$id" fail "PW2 lists ${w2n:-no} devices, PD ${want:-none}"; return; }
  local suite; suite=$(pq_device_group_suite PD)
  [[ "$suite" == "$PQ_SUITE" ]] || { record_result "$id" fail "the device group is ${suite:-unknown}"; return; }
  record_result "$id" pass "PW2 linked into the $suite device group ($w2n devices on both)"
}

test_126_pq_link_amy_to_amy_and_chat() {
  banner "Test 126 — two amy devices on a 0x0020 device group; a 0x0020 chat reaches both"
  local id="126 0x0020 device group amy<->amy + chat"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local key nsec
  key=$("$AMY_BIN" --json key generate) || { record_result "$id" fail "key generate failed"; return; }
  nsec=$(printf '%s' "$key" | jq -r '.nsec')
  local a
  for a in PQ1 PQ2; do
    amy_p "$a" init --nsec "$nsec" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init $a failed"; return; }
    amy_p "$a" relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
    amy_p "$a" marmot devices enable >>"$LOG_FILE" 2>&1
  done
  nsec=""
  local ce="$STATE_DIR/code-PQ1.json" cn="$STATE_DIR/code-PQ2.json" oe="$STATE_DIR/link-PQ1.json" on="$STATE_DIR/link-PQ2.json"
  rm -f "$ce" "$cn" "$oe" "$on"
  ( AMY_TEST_AUTO_CONFIRM=1 amy_p PQ1 marmot devices link --existing --label PQ2 --confirm yes --code-file "$ce" --timeout 240 --settle 25 >"$oe" 2>>"$LOG_FILE"; echo $? >"$oe.rc" ) &
  local pe=$!
  sleep 3
  ( amy_p PQ2 marmot devices link --new --confirm yes --code-file "$cn" --timeout 240 --settle 40 >"$on" 2>>"$LOG_FILE"; echo $? >"$on.rc" ) &
  local pn=$!
  wait "$pe" "$pn"
  [[ "$(cat "$oe.rc")" == 0 && "$(cat "$on.rc")" == 0 ]] || { record_result "$id" fail "link rc $(cat "$oe.rc")/$(cat "$on.rc"): $(tail -c 200 "$on")"; return; }
  local s1 s2
  s1=$(pq_device_group_suite PQ1); s2=$(pq_device_group_suite PQ2)
  [[ "$s1" == "$PQ_SUITE" && "$s2" == "$PQ_SUITE" ]] || { record_result "$id" fail "device group suites PQ1=$s1 PQ2=$s2"; return; }
  # A few sync rounds hand each device the other's private KeyPackages (kind 460), 0x0020 ones
  # included, then a 0x0020 chat on PQ1 must reach PQ2.
  local deadline r
  for r in 1 2 3; do
    amy_p PQ2 marmot devices sync --timeout 4 >/dev/null 2>>"$LOG_FILE"
    amy_p PQ1 marmot devices sync --timeout 4 >/dev/null 2>>"$LOG_FILE"
  done
  local out gid
  out=$(amy_p PQ1 marmot group create --name "PQ-126" --ciphersuite "$PQ_SUITE") || { record_result "$id" fail "PQ1 create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  [[ "$(printf '%s' "$out" | jq -r '.ciphersuite')" == "$PQ_SUITE" ]] || { record_result "$id" fail "the chat fell back to $(printf '%s' "$out" | jq -r '.ciphersuite')"; return; }
  local joined=0
  deadline=$(( $(date +%s) + 180 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    amy_p PQ1 marmot devices sync --timeout 4 >/dev/null 2>>"$LOG_FILE"
    amy_p PQ2 marmot devices sync --timeout 4 >/dev/null 2>>"$LOG_FILE"
    if amy_p PQ2 marmot group list 2>/dev/null | jq -e --arg g "$gid" '[.groups[]?.group_id] | index($g) != null' >/dev/null; then joined=1; break; fi
    sleep 3
  done
  [[ $joined -eq 1 ]] || { record_result "$id" fail "PQ2 never joined PQ1's 0x0020 chat"; return; }
  [[ "$(amy_p PQ2 marmot group show "$gid" 2>/dev/null | jq -r '.ciphersuite')" == "$PQ_SUITE" ]] || { record_result "$id" fail "PQ2 reads the chat on another suite"; return; }
  record_result "$id" pass "device group $s1 on both; the 0x0020 chat reached PQ2"
}
