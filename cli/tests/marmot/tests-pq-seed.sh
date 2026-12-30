# shellcheck shell=bash
#
# tests-pq-seed.sh — tests 127-141: the account's post-quantum key travels to the devices it
# links (kind 478, `app-components/account-identity-proof-v3.md` "Account seed transfer"), in a
# 0x0020 device group only, and MDK's #4237 link refusals. Needs the post-quantum suite on both
# sides (an MDK with #4310, see tests-pq-suite.sh) and the device group tests 124-125 built: wn PW
# founded P's device group, linked amy PD, and PD linked wn PW2.
#
#   127  PW sends PD the account seed: PD's key becomes PW's, its KeyPackages and its leaf follow.
#   128  PD, now holding the account key, sends it to PW2: PW2's leaf carries it, PD's repeats stop.
#   129  every leaf of the device group and every KeyPackage slot of P proves one key.
#   130  a third-party amy A in a chat with P sees one key for P and raises no alert; messages cross.
#   131  every roster entry names an X-Wing history key (1,216 bytes), wn's and amy's.
#   132  the hold: a new amy device PE linked by a frozen PW issues no private KeyPackage while it
#        waits; once PW runs again it takes the key and the hold ends.
#   133  a classical device group (both sides on 0x0001 only) carries no seed: keys stay apart.
#   134  amy PD loses its seed: its new key shows on its leaf, PW resends, PD is back on the account key.
#   135  wn PW2 loses its seed: PD resends and PW2 is back on the account key.
#   136  the founder PW loses its seed (destructive, last): the new key goes down the chain; A's pin
#        raises one key change for P, and `pq-key confirm` clears it.
#   137  #4237: a post-quantum amy refuses a classical-only wn sign-in (update_new_device), and a
#        classical amy refuses a post-quantum wn sign-in, which ends update_other_device on wn.
#   138  gap: no client sends a crafted kind 478 (malformed, wrong key, wrong sender, to a founder):
#        marmot-kmp's DeviceGroupAccountPqSeedTest covers those.
#   139  wn's own view (`wn devices status`, MDK #4304): its device group is 0x0020, every device and
#        both its KeyPackage slots carry the account key, as amy reads them (a gap before #4304).
#   140  gap: wn has no `devices remove`: the linker-leaves-before-sharing case is untestable.
#   141  gap: wn has no sign-ins list (mdk#4241 `other_pq_key`).
#
# Everything wn-side is read through amy, a member of the same device group: amy verifies each
# leaf's 0x8011 key (`devices list` .devices[].pq_pubkey_hash); test 139 checks wn's own view too.

# PD's view of its device group, and the hash of its own key.
seed_list() { amy_p "${1:-PD}" marmot devices list 2>/dev/null; }
seed_own_hash() { amy_p "${1:-PD}" marmot pq-key show 2>/dev/null | jq -r '.pq_pubkey_hash // empty'; }
seed_own_slot() { seed_list "$1" | jq -r '.this_slot // empty'; }
# seed_wn_diag WN_FN: what wn itself holds (wn devices status, MDK #4304), for a failure message:
# its account key, and the key each roster device carries. Empty where wn has no such verb.
seed_wn_diag() {
  "$WN_BIN" devices --help 2>/dev/null | grep -qE '^ +status' || return 0
  "$1" --json devices status 2>>"$LOG_FILE" | jq -c '(.result // .) | {wn_account_key: ((.account_pq_key_hash_hex // "") | .[0:12]), roster: [.device_group.devices[]? | ((.account_pq_key_hash_hex // "none") | .[0:12])]}' 2>/dev/null
}
# Every 0x8011 hash on the device group's leaves, one per line, sorted and unique.
seed_leaf_hashes() { seed_list "$1" | jq -r '[.devices[]? | .pq_pubkey_hash // "none"] | unique | .[]'; }

# seed_sync ACCOUNT ROUNDS: amy's device-group passes; wnd runs its own.
seed_sync() {
  local r
  for r in $(seq 1 "${2:-1}"); do amy_p "$1" marmot devices sync --timeout 4 >/dev/null 2>>"$LOG_FILE"; done
}

# SEED_WAIT_SCALE=N stretches every wait of tests 127-139 N times.
seed_secs() { printf '%s' $(( $1 * ${SEED_WAIT_SCALE:-1} )); }

# How long a shipped wn may take to put a new key on its device-group leaf. MDK v0.24.0 queues the
# self-update only when its runtime next rechecks the group's leaf (COMPONENT_MIGRATION_RECHECK,
# 10 minutes), gives it a random 0-15 minute jitter that no timing knob shortens ("Periodic
# rotations keep their own wide spread", marmot-session runtime.rs), then waits out 60 s of quiet
# (MAINTENANCE_QUIET_SECS). 600 + 900 + 60, plus a minute of slack. A wait for a wn leaf ends as
# soon as the leaf moves, so the bound costs time only when wn never moves it. The old 240 s
# passed on some runs (PW2 moved in 197 s once) and failed 128, then 129-139 behind it, on others.
SEED_WN_LEAF_SECS=1620

# seed_wait SECONDS CMD...: polls CMD (after a PD sync) until it succeeds.
seed_wait() {
  local secs; secs=$(seed_secs "$1"); shift
  local deadline=$(( $(date +%s) + secs ))
  while [[ $(date +%s) -lt $deadline ]]; do
    seed_sync PD 1
    "$@" && return 0
    sleep 2
  done
  return 1
}

seed_ready() {
  pq_enabled || { printf 'post-quantum not turned on'; return 1; }
  [[ -n "$P_HEX" ]] || { printf 'tests 124-125 did not set up account P'; return 1; }
  [[ "$(pq_device_group_suite PD)" == "$PQ_SUITE" ]] || { printf 'PD is in no 0x0020 device group'; return 1; }
}

# The founder's row in PD's list (linked_by null).
seed_founder_hash() { seed_list "${1:-PD}" | jq -r '[.devices[]? | select(.linked_by == null)][0].pq_pubkey_hash // empty'; }

test_127_seed_wn_to_amy() {
  banner "Test 127 — wn PW sends amy PD the account seed (kind 478); PD takes the key"
  local id="127 account seed wn->amy"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  # The key PD had before the link (pq_devices_setup): wn sends the seed right after the link, so
  # PD may have taken it during 124-126 already.
  local before="${PD_PQ_BEFORE:-}"
  [[ -n "$before" ]] || { record_result "$id" skip "no pre-link key of PD recorded (run 124 in the same run)"; return; }
  # PD reads the 478 in a sync and replaces its KeyPackages and leaves in the same run.
  seed_wait 180 seed_pd_on_founder || { record_result "$id" fail "PD's key ${before:0:12}.. never became PW's $(seed_founder_hash PD | cut -c1-12)..; list: $(seed_list PD | jq -c '{pq_seed, devices: [.devices[]? | {label, pq_pubkey_hash, account_key}]}')"; return; }
  local own kps pd_slot pd_pq_slot
  own=$(seed_own_hash PD)
  [[ "$before" != "$own" ]] || { record_result "$id" fail "PD's key did not change (${own:0:12}..)"; return; }
  [[ "$(seed_list PD | jq -r '.pq_seed.shared_by_linker')" == true ]] || { record_result "$id" fail "PD does not read its key as its linker's"; return; }
  [[ "$(amy_p PD marmot pq-key show 2>/dev/null | jq -r '.shared_by // empty')" == "$(seed_list PD | jq -r '.pq_seed.linker')" ]] || { record_result "$id" fail "pq-key show names no shared_by linker"; return; }
  # PD's own slots, its 0x0001 primary and its derived 0x0020 secondary, prove the account key now.
  pd_slot=$(seed_own_slot PD); pd_pq_slot=$(derive_suite_slot "$pd_slot" "$PQ_SUITE")
  kps=$(amy_json marmot key-package check "$P_HEX" --all 2>>"$LOG_FILE")
  printf 'test 127 PD key %s (was %s); P KeyPackages: %s\n' "$own" "$before" "$kps" >>"$LOG_FILE"
  local s h
  for s in "$pd_slot" "$pd_pq_slot"; do
    h=$(printf '%s' "$kps" | jq -r --arg s "$s" '[.key_packages[]? | select(.slot == $s)][0].pq_pubkey_hash // empty')
    [[ "$h" == "$own" ]] || { record_result "$id" fail "PD's KeyPackage in slot ${s:0:8} proves ${h:-nothing}, not the account key ${own:0:12}.."; return; }
  done
  record_result "$id" pass "PD took PW's key ${own:0:12}..; its leaf and both its KeyPackage slots prove it"
}

seed_pd_on_founder_poking_pw() { seed_pd_on_founder && return 0; wn_pw groups run-maintenance >>"$LOG_FILE" 2>&1 || true; return 1; }

seed_pd_on_founder() {
  local own founder_hash mine
  own=$(seed_own_hash PD); founder_hash=$(seed_founder_hash PD)
  mine=$(seed_list PD | jq -r '[.devices[]? | select(.is_this_device)][0].pq_pubkey_hash // empty')
  [[ -n "$own" && "$own" == "$founder_hash" && "$mine" == "$own" ]]
}

# wn puts a new key on its leaf with a self-update that its maintenance runs on its own schedule.
# wn's `groups schedule-self-update` does not reach a device group ("unknown local group"), so the
# harness can only run wn's maintenance while it waits; a wait is as long as wn takes.
seed_wn_refresh() { "$1" groups run-maintenance >>"$LOG_FILE" 2>&1 || true; }
seed_pw2_refresh() { seed_wn_refresh wn_pw2; }
seed_pw2_on_account_refreshing() { seed_pw2_on_account && return 0; seed_pw2_refresh; return 1; }

seed_pw2_on_account() {
  local own pw2
  own=$(seed_own_hash PD)
  pw2=$(seed_list PD | jq -r --arg me "$(seed_own_slot PD)" '[.devices[]? | select(.linked_by == $me)][0].pq_pubkey_hash // empty')
  [[ -n "$own" && "$own" == "$pw2" ]]
}

test_128_seed_amy_to_wn() {
  banner "Test 128 — amy PD, holding the account key, sends it on to wn PW2"
  local id="128 account seed amy->wn"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  seed_pd_on_founder || { record_result "$id" skip "PD does not hold the account key (test 127)"; return; }
  [[ "$(seed_list PD | jq -r '.pq_seed.holds_account_key')" == true ]] || { record_result "$id" fail "PD holds the founder's key but does not count as holding the account key"; return; }
  seed_wait "$SEED_WN_LEAF_SECS" seed_pw2_on_account_refreshing || { record_result "$id" fail "PW2's leaf never carried the account key: $(seed_list PD | jq -c '{pq_seed, devices: [.devices[]? | {label, linked_by: (.linked_by // "" | .[0:8]), pq_pubkey_hash: (.pq_pubkey_hash // "" | .[0:12])}]}'); PW2 itself: $(seed_wn_diag wn_pw2)"; return; }
  local pending; pending=$(seed_list PD | jq -r '.pq_seed.pending_sends | length')
  [[ "$pending" == 0 ]] || { seed_sync PD 2; pending=$(seed_list PD | jq -r '.pq_seed.pending_sends | length'); }
  [[ "$pending" == 0 ]] || { record_result "$id" fail "PW2 carries the key but PD still repeats to $pending device(s)"; return; }
  record_result "$id" pass "PW2's leaf carries the account key; PD's repeats stopped"
}

test_129_seed_chain_converges() {
  banner "Test 129 — every leaf and every KeyPackage slot of P proves the founder's key"
  local id="129 one account key on every device"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  local hashes founder kps distinct deadline=$(( $(date +%s) + $(seed_secs 120) ))
  founder=$(seed_founder_hash PD)
  while :; do
    hashes=$(seed_leaf_hashes PD | tr '\n' ' ')
    kps=$(amy_json marmot key-package check "$P_HEX" --all 2>>"$LOG_FILE")
    distinct=$(printf '%s' "$kps" | jq -r '.pq_pubkey_hashes | length')
    [[ "$hashes" == "$founder " && "$distinct" == 1 ]] && break
    [[ $(date +%s) -ge $deadline ]] && break
    seed_sync PD 1; sleep 3
  done
  printf 'test 129 leaves %s; KeyPackages %s\n' "$hashes" "$kps" >>"$LOG_FILE"
  [[ "$hashes" == "$founder " ]] || { record_result "$id" fail "the leaves carry $hashes, not only the founder's ${founder:0:12}.."; return; }
  [[ "$distinct" == 1 ]] || { record_result "$id" fail "P's KeyPackages prove $distinct keys: $(printf '%s' "$kps" | jq -c '[.key_packages[]? | {slot: .slot[0:8], ciphersuite, h: (.pq_pubkey_hash // "" | .[0:12])}]')"; return; }
  [[ "$(printf '%s' "$kps" | jq -r '.pq_pubkey_hashes[0]')" == "$founder" ]] || { record_result "$id" fail "P's KeyPackages prove another key than the founder's leaf"; return; }
  record_result "$id" pass "$(seed_list PD | jq '.devices | length') leaves and $(printf '%s' "$kps" | jq '.key_packages | length') KeyPackages on ${founder:0:12}.."
}

test_130_seed_peer_sees_one_key() {
  banner "Test 130 — a third-party amy A in a chat with P sees one key for P and no alert"
  local id="130 peers see one key for P"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  local out gid mls status hashes alerts
  out=$(amy_json marmot group create --name "PQ-130" --ciphersuite "$PQ_SUITE") || { record_result "$id" fail "A create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id'); mls=$(printf '%s' "$out" | jq -r '.mls_group_id')
  amy_json marmot group add "$gid" "$P_HEX" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "A could not add P (no 0x0020 KeyPackage?)"; return; }
  save_state GROUP_130 "$gid"
  # PD joins through its Welcome; the wn devices through theirs.
  local deadline=$(( $(date +%s) + 120 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    seed_sync PD 1
    amy_p PD marmot group list 2>/dev/null | jq -e --arg g "$gid" '[.groups[]?.group_id] | index($g) != null' >/dev/null && break
    sleep 3
  done
  status=$(amy_json marmot group pq-status "$gid") || { record_result "$id" fail "pq-status failed"; return; }
  printf 'test 130 pq-status: %s\n' "$status" >>"$LOG_FILE"
  hashes=$(printf '%s' "$status" | jq -r --arg p "$P_HEX" '[.members[]? | select(.pubkey == $p) | .pq_pubkey_hash] | unique | length')
  alerts=$(amy_json marmot pq-key alerts 2>/dev/null | jq -r --arg p "$P_HEX" '[.alerts[]? | select(.pubkey == $p)] | length')
  [[ "$(printf '%s' "$status" | jq -r --arg p "$P_HEX" '[.members[]? | select(.pubkey == $p)] | length')" -ge 2 ]] || { record_result "$id" fail "fewer than two of P's devices are in A's chat"; return; }
  [[ "$hashes" == 1 ]] || { record_result "$id" fail "A reads $hashes keys on P's leaves"; return; }
  [[ "$alerts" == 0 ]] || { record_result "$id" fail "A raised $alerts alert(s) for P"; return; }
  amy_p PD marmot message send "$gid" "one key from PD" >/dev/null 2>>"$LOG_FILE" || { record_result "$id" fail "PD could not send"; return; }
  amy_json marmot await message "$gid" --match "one key from PD" --timeout 60 >/dev/null || { record_result "$id" fail "A did not read PD's message"; return; }
  record_result "$id" pass "one key on P's $(printf '%s' "$status" | jq -r --arg p "$P_HEX" '[.members[]? | select(.pubkey == $p)] | length') leaves; no alert; PD -> A crossed"
}

test_131_seed_history_keys_xwing() {
  banner "Test 131 — every roster entry of the 0x0020 device group names an X-Wing history key"
  local id="131 0x0020 history keys are X-Wing"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  local sizes; sizes=$(seed_list PD | jq -c '[.devices[]? | {label, history_key_bytes}]')
  printf 'test 131 history keys: %s\n' "$sizes" >>"$LOG_FILE"
  printf '%s' "$sizes" | jq -e 'length >= 3 and all(.[]; .history_key_bytes == 1216)' >/dev/null \
    || { record_result "$id" fail "history keys: $sizes (want 1216 bytes, the X-Wing public key, on every entry)"; return; }
  record_result "$id" pass "$(printf '%s' "$sizes" | jq length) entries, 1216 bytes each (wn's and amy's)"
}

# seed_link_new_amy_with_pw ACCOUNT LABEL: links amy ACCOUNT as a new device of P, PW approving.
# Freezes PW the moment its approval returns, so its kind 478 cannot go out before the check.
seed_link_new_amy_with_pw() {
  local acct="$1" label="$2"
  local fifo="$STATE_DIR/$acct-confirm.fifo" codef="$STATE_DIR/$acct-code.json" out="$STATE_DIR/$acct-link.json" rcf="$STATE_DIR/$acct-link.rc"
  rm -f "$fifo" "$codef" "$out" "$rcf"; mkfifo "$fifo"
  local started; started=$(date +%s)
  # PW2, the account's other wn device, would answer the request before PW: freeze it meanwhile.
  local pw2_pid; pw2_pid=$(cat "$PW2_DIR/pid" 2>/dev/null)
  [[ -n "$pw2_pid" ]] && kill -STOP "$pw2_pid" 2>/dev/null
  seed_link_new_amy_with_pw_inner "$acct" "$label" "$fifo" "$codef" "$out" "$rcf" "$started"
  local rc=$?
  [[ -n "$pw2_pid" ]] && kill -CONT "$pw2_pid" 2>/dev/null
  return $rc
}

seed_link_new_amy_with_pw_inner() {
  local acct="$1" label="$2" fifo="$3" codef="$4" out="$5" rcf="$6" started="$7"
  # --settle 0: the run ends at the link, before PW's seed can be read, so PW can be frozen then.
  ( amy_p "$acct" marmot devices link --new --confirm stdin --code-file "$codef" --timeout 300 --settle 0 <"$fifo" >"$out" 2>>"$LOG_FILE"; echo $? >"$rcf" ) &
  exec 8>"$fifo"
  local deadline=$(( started + 240 )) status prompt="" wncode=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(wn_pw --json devices link status 2>>"$LOG_FILE" | jq -c '.result // .')
    prompt=$(printf '%s' "$status" | jq -r '[.prompts[]? | select(.state == "comparing")][0].prompt_id // empty')
    wncode=$(printf '%s' "$status" | jq -c '[.prompts[]? | select(.state == "comparing")][0].code // empty')
    [[ -n "$prompt" && -s "$codef" ]] && break
    sleep 2
  done
  if [[ -z "$prompt" || ! -s "$codef" ]] || ! compare_codes "$codef" "$wncode"; then
    pq_tell no; exec 8>&-; printf 'no matching codes'; return 1
  fi
  pq_tell yes
  wn_pw devices link approve --label "$label" "$prompt" >>"$LOG_FILE" 2>&1 || warn "wn approve returned nonzero"
  exec 8>&-
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 330 )) ]]; do sleep 2; done
  [[ "$(cat "$rcf" 2>/dev/null)" == 0 ]] || { printf 'amy link exited %s: %s' "$(cat "$rcf" 2>/dev/null)" "$(tail -c 200 "$out")"; return 1; }
  # Freeze PW (its Welcome is out: the link completed). Its seed may already be on the relay.
  local pw_pid; pw_pid=$(cat "$PW_DIR/pid" 2>/dev/null)
  [[ -n "$pw_pid" ]] && kill -STOP "$pw_pid" 2>/dev/null
  return 0
}

test_132_seed_hold() {
  banner "Test 132 — a new amy device waits for the account key before issuing private KeyPackages"
  local id="132 hold until the account key arrives"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  amy_p PE init --nsec "$P_NSEC" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init PE failed"; return; }
  amy_p PE relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  amy_p PE marmot devices enable >>"$LOG_FILE" 2>&1
  local err; err=$(seed_link_new_amy_with_pw PE "amy-PE") || { record_result "$id" fail "link: $err"; return; }
  local pw_pid; pw_pid=$(cat "$PW_DIR/pid" 2>/dev/null)
  local held founder own
  held=$(seed_list PE | jq -r '.pq_seed.hold_until // empty')
  founder=$(seed_founder_hash PE); own=$(seed_own_hash PE)
  printf 'test 132 PE while PW frozen: hold %s founder %s own %s\n' "$held" "$founder" "$own" >>"$LOG_FILE"
  if [[ -z "$held" ]]; then
    [[ -n "$pw_pid" ]] && kill -CONT "$pw_pid"
    [[ "$own" == "$founder" ]] && { record_result "$id" gap "PW's seed reached PE before PW could be frozen, so the hold was not observable here (marmot-kmp DeviceGroupAccountPqSeedTest covers it); PE runs the account key"; return; }
    record_result "$id" fail "PE runs another key than PW's and shows no hold"; return
  fi
  seed_sync PE 2
  [[ -n "$(seed_list PE | jq -r '.pq_seed.hold_until // empty')" ]] || { kill -CONT "$pw_pid" 2>/dev/null; record_result "$id" fail "the hold ended while PW was frozen"; return; }
  [[ -n "$pw_pid" ]] && kill -CONT "$pw_pid"
  local deadline=$(( $(date +%s) + 180 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    seed_sync PE 1
    own=$(seed_own_hash PE)
    [[ "$own" == "$founder" && -z "$(seed_list PE | jq -r '.pq_seed.hold_until // empty')" ]] && break
    sleep 3
  done
  [[ "$own" == "$founder" ]] || { record_result "$id" fail "PE never took PW's key after PW resumed"; return; }
  [[ -z "$(seed_list PE | jq -r '.pq_seed.hold_until // empty')" ]] || { record_result "$id" fail "PE took the key but still holds"; return; }
  record_result "$id" pass "PE held until $(date -u -d "@$held" +%H:%M:%S 2>/dev/null || echo "$held") while PW was frozen, then took the key"
}

test_133_seed_classical_device_group() {
  banner "Test 133 — a classical device group carries no seed: each device keeps its key"
  local id="133 classical device group, no seed"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local key q_nsec q_hex
  key=$("$AMY_BIN" --json key generate) || { record_result "$id" fail "key generate failed"; return; }
  q_nsec=$(printf '%s' "$key" | jq -r '.nsec'); q_hex=$(printf '%s' "$key" | jq -r '.pubkey')
  local qdir="$STATE_DIR/QW" qsock; qsock="$(short_socket_path "$STATE_DIR/QW/wnd.sock")"
  mkdir -p "$qdir/logs"
  WN_SUPPORTED_CIPHERSUITES=0x0001 start_daemon QW "$qdir" "$qsock" || { record_result "$id" fail "QW did not start"; return; }
  wn_qw() { "$WN_BIN" --socket "$qsock" "$@"; }
  printf '%s\n' "$q_nsec" | wn_qw login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn login on QW failed"; return; }
  local t; for t in nip65 inbox key_package; do wn_qw relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  wn_qw keys publish >>"$LOG_FILE" 2>&1 || true
  AMY_MARMOT_CIPHERSUITES=0x0001 amy_p QD init --nsec "$q_nsec" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init QD failed"; return; }
  q_nsec=""
  AMY_MARMOT_CIPHERSUITES=0x0001 amy_p QD relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  AMY_MARMOT_CIPHERSUITES=0x0001 amy_p QD marmot devices enable >>"$LOG_FILE" 2>&1
  local fifo="$STATE_DIR/qd-confirm.fifo" codef="$STATE_DIR/qd-code.json" out="$STATE_DIR/qd-link.json" rcf="$STATE_DIR/qd-link.rc"
  rm -f "$fifo" "$codef" "$out" "$rcf"; mkfifo "$fifo"
  local started; started=$(date +%s)
  ( AMY_MARMOT_CIPHERSUITES=0x0001 amy_p QD marmot devices link --new --confirm stdin --code-file "$codef" --timeout 300 --settle 20 <"$fifo" >"$out" 2>>"$LOG_FILE"; echo $? >"$rcf" ) &
  exec 8>"$fifo"
  local deadline=$(( started + 240 )) status prompt="" wncode=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(wn_qw --json devices link status 2>>"$LOG_FILE" | jq -c '.result // .')
    prompt=$(printf '%s' "$status" | jq -r '[.prompts[]? | select(.state == "comparing")][0].prompt_id // empty')
    wncode=$(printf '%s' "$status" | jq -c '[.prompts[]? | select(.state == "comparing")][0].code // empty')
    [[ -n "$prompt" && -s "$codef" ]] && break
    sleep 2
  done
  if [[ -z "$prompt" || ! -s "$codef" ]] || ! compare_codes "$codef" "$wncode"; then
    pq_tell no; exec 8>&-; record_result "$id" fail "no matching codes; wn: $(printf '%s' "$status" | jq -c '[.prompts[]? | .state]' 2>/dev/null)"; return
  fi
  pq_tell yes
  wn_qw devices link approve --label "amy-QD" "$prompt" >>"$LOG_FILE" 2>&1 || warn "wn approve returned nonzero"
  exec 8>&-
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 330 )) ]]; do sleep 2; done
  [[ "$(cat "$rcf" 2>/dev/null)" == 0 ]] || { record_result "$id" fail "amy link exited $(cat "$rcf" 2>/dev/null): $(tail -c 200 "$out")"; return; }
  local r; for r in 1 2 3; do AMY_MARMOT_CIPHERSUITES=0x0001 amy_p QD marmot devices sync --timeout 4 >/dev/null 2>>"$LOG_FILE"; sleep 2; done
  local list kps suite pq
  list=$(AMY_MARMOT_CIPHERSUITES=0x0001 amy_p QD marmot devices list 2>/dev/null)
  suite=$(printf '%s' "$list" | jq -r '.device_group_ciphersuite // empty')
  pq=$(printf '%s' "$list" | jq -r '.pq_seed.post_quantum')
  kps=$(amy_json marmot key-package check "$q_hex" --all 2>>"$LOG_FILE")
  printf 'test 133 QD list %s; KeyPackages %s\n' "$list" "$kps" >>"$LOG_FILE"
  [[ "$suite" == 0x0001 ]] || { record_result "$id" fail "the device group is ${suite:-unknown}"; return; }
  [[ "$pq" == false ]] || { record_result "$id" fail "QD reads pq_seed.post_quantum=$pq"; return; }
  [[ "$(printf '%s' "$kps" | jq -r '.pq_pubkey_hashes | length')" == 2 ]] || { record_result "$id" fail "Q's KeyPackages prove $(printf '%s' "$kps" | jq -r '.pq_pubkey_hashes | length') key(s), want each device's own (2)"; return; }
  record_result "$id" pass "0x0001 device group; QW and QD keep their own keys after 3 rounds"
}

test_134_seed_amy_lost_seed() {
  banner "Test 134 — amy PD loses its seed; PW resends and PD is back on the account key"
  local id="134 amy linked device recovers a lost seed"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  local account seedf new
  account=$(seed_founder_hash PD)
  seedf=$(find "$STATE_DIR" -path "*PD*" -name pq-seed.json 2>/dev/null | head -1)
  [[ -n "$seedf" ]] || { record_result "$id" fail "PD's pq-seed.json not found under $STATE_DIR"; return; }
  rm -f "$seedf"
  amy_p PD marmot pq-key refresh >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "pq-key refresh failed"; return; }
  new=$(seed_own_hash PD)
  [[ -n "$new" && "$new" != "$account" ]] || { record_result "$id" fail "PD did not mint a new key (${new:0:12}..)"; return; }
  SEED_LOST_KEYS+=" ${new:0:12}"
  # PW sees PD's leaf on another key and sends the seed again (its repeat restarts at once).
  # wn sends from its maintenance pass, once it has read PD's refreshed leaf: run it while waiting.
  seed_wait 240 seed_pd_on_founder_poking_pw || {
    { printf 'test 134 PD devices list: '; seed_list PD; printf '\ntest 134 PW devices status: '; wn_pw --json devices status 2>&1
      printf '\ntest 134 PW2 devices status: '; wn_pw2 --json devices status 2>&1; printf '\n'; } >>"$LOG_FILE"
    record_result "$id" fail "PD stayed on ${new:0:12}..; PD's own leaf $(seed_list PD | jq -r '[.devices[]? | select(.is_this_device)][0].pq_pubkey_hash // "none"' | cut -c1-12)..; PW's ${account:0:12}..; PW itself: $(seed_wn_diag wn_pw)"; return; }
  record_result "$id" pass "PD minted ${new:0:12}.., then PW's seed brought it back to ${account:0:12}.. (the harness ran wn's maintenance while waiting)"
}

test_135_seed_wn_lost_seed() {
  banner "Test 135 — wn PW2 loses its seed; PD resends and PW2 is back on the account key"
  local id="135 wn linked device recovers a lost seed"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  local account pid
  account=$(seed_own_hash PD)
  pid=$(cat "$PW2_DIR/pid" 2>/dev/null || true)
  [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 2; kill -9 "$pid" 2>/dev/null || true; }
  rm -f "$PW2_DIR/pid"
  find "$PW2_DIR" -type d -name '.pq-identity-mldsa44' -prune -exec rm -rf {} + 2>/dev/null || true
  WN_KEEP_DATA=1 start_daemon PW2 "$PW2_DIR" "$PW2_SOCKET" || { record_result "$id" fail "PW2 did not restart"; return; }
  wn_pw2 keys rotate >>"$LOG_FILE" 2>&1 || true
  local deadline=$(( $(date +%s) + $(seed_secs "$SEED_WN_LEAF_SECS") )) h own lost="" changed=0 recovered=0
  while [[ $(date +%s) -lt $deadline ]]; do
    seed_pw2_refresh
    seed_sync PD 1
    h=$(seed_list PD | jq -r --arg me "$(seed_own_slot PD)" '[.devices[]? | select(.linked_by == $me and .label != "amy-PE")][0].pq_pubkey_hash // empty')
    [[ -n "$h" && "$h" != "$account" ]] && { changed=1; lost="${h:0:12}"; }
    [[ "$changed" == 1 && "$h" == "$account" ]] && break
    # wn holding the account key again is the recovery. Its leaf takes two self-updates to show it,
    # each up to SEED_WN_LEAF_SECS on wn's own schedule; 128 and 136 already wait for one.
    own=$(seed_wn_diag wn_pw2 | jq -r '.wn_account_key // empty')
    [[ -n "$own" && "$own" != "${account:0:12}" ]] && { changed=1; lost="$own"; }
    [[ "$changed" == 1 && "$own" == "${account:0:12}" ]] && { recovered=1; break; }
    sleep 3
  done
  [[ -n "$lost" ]] && SEED_LOST_KEYS+=" $lost"
  if [[ "$recovered" == 1 ]]; then
    record_result "$id" pass "PW2 lost its key and holds the account key again; its leaf follows on wn's schedule"; return
  fi
  [[ "$h" == "$account" ]] || { record_result "$id" fail "PW2's leaf is on ${h:-no key} (changed=$changed), not the account key; PW2 itself: $(seed_wn_diag wn_pw2)"; return; }
  [[ "$changed" == 1 ]] && record_result "$id" pass "PW2's leaf showed its new key, then took the account key again" \
    || record_result "$id" pass "PW2 is on the account key (its new key was replaced before amy saw a leaf with it)"
}

test_136_seed_founder_lost_seed() {
  banner "Test 136 — the founder PW loses its seed; the new key goes down the chain"
  local id="136 founder's new key reaches every device"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  local old pid new
  old=$(seed_founder_hash PD)
  pid=$(cat "$PW_DIR/pid" 2>/dev/null || true)
  [[ -n "$pid" ]] && { kill -CONT "$pid" 2>/dev/null; kill "$pid" 2>/dev/null; sleep 2; kill -9 "$pid" 2>/dev/null || true; }
  rm -f "$PW_DIR/pid"
  find "$PW_DIR" -type d -name '.pq-identity-mldsa44' -prune -exec rm -rf {} + 2>/dev/null || true
  WN_KEEP_DATA=1 start_daemon PW "$PW_DIR" "$PW_SOCKET" || { record_result "$id" fail "PW did not restart"; return; }
  wn_pw keys rotate >>"$LOG_FILE" 2>&1 || true
  local deadline=$(( $(date +%s) + $(seed_secs $(( 2 * SEED_WN_LEAF_SECS ))) ))  # two wn self-updates on the way: PW's, then PW2's
  while [[ $(date +%s) -lt $deadline ]]; do
    seed_wn_refresh wn_pw
    seed_sync PD 1
    new=$(seed_founder_hash PD)
    [[ -n "$new" && "$new" != "$old" ]] && seed_pd_on_founder && seed_pw2_on_account_refreshing && break
    sleep 3
  done
  [[ -n "$new" && "$new" != "$old" ]] || { record_result "$id" fail "PW's leaf still carries ${old:0:12}..; PW itself: $(seed_wn_diag wn_pw)"; return; }
  seed_pd_on_founder || { record_result "$id" fail "PD did not take PW's new key ${new:0:12}.."; return; }
  seed_pw2_on_account || { record_result "$id" fail "PW2 did not take the new key from PD; PW2 itself: $(seed_wn_diag wn_pw2)"; return; }
  # A, in a chat with P (130), sees the change once P's leaves there are refreshed. A read nothing
  # since 130, so it also reports the keys PD and PW2 had for a while in 134 and 135: those, no other.
  local gid; gid=$(load_state GROUP_130 2>/dev/null)
  if [[ -n "$gid" ]]; then
    local alerts deadline2=$(( $(date +%s) + $(seed_secs 120) ))
    while [[ $(date +%s) -lt $deadline2 ]]; do
      seed_sync PD 1
      alerts=$(amy_json marmot pq-key alerts 2>/dev/null | jq -c --arg p "$P_HEX" '[.alerts[]? | select(.pubkey == $p)]')
      printf '%s' "$alerts" | jq -e --arg new "$new" 'any(.[]; .observed_hash == $new)' >/dev/null && break
      sleep 3
    done
    printf 'test 136 A alerts for P: %s\n' "$alerts" >>"$LOG_FILE"
    printf '%s' "$alerts" | jq -e --arg new "$new" --arg lost "${SEED_LOST_KEYS:-}" \
      '($lost | split(" ")) as $known | any(.[]; .observed_hash == $new) and all(.[]; .observed_hash == $new or (.observed_hash[0:12] | IN($known[])))' >/dev/null \
      || { record_result "$id" fail "A's alerts for P: $alerts (want ${new:0:12}.., and at most the lost keys:${SEED_LOST_KEYS:- none})"; return; }
    amy_json marmot pq-key confirm "$P_HEX" "$new" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "A's pq-key confirm failed"; return; }
    [[ "$(amy_json marmot pq-key alerts 2>/dev/null | jq --arg p "$P_HEX" --arg new "$new" '[.alerts[]? | select(.pubkey == $p and .observed_hash == $new)] | length')" == 0 ]] || { record_result "$id" fail "the alert stayed after pq-key confirm"; return; }
  fi
  record_result "$id" pass "PW ${old:0:12}.. -> ${new:0:12}..; PD and PW2 followed${gid:+; A saw the key change and confirmed it}"
}

test_137_seed_link_refusals() {
  banner "Test 137 — #4237 link refusals: a classical new device / update the other device"
  local id="137 #4237 update refusals"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local key r_nsec
  key=$("$AMY_BIN" --json key generate) || { record_result "$id" fail "key generate failed"; return; }
  r_nsec=$(printf '%s' "$key" | jq -r '.nsec')
  local rdir="$STATE_DIR/RW" rsock; rsock="$(short_socket_path "$STATE_DIR/RW/wnd.sock")"
  mkdir -p "$rdir/logs"
  # A classical-only wn new device against a post-quantum amy with no device group yet.
  WN_SUPPORTED_CIPHERSUITES=0x0001 start_daemon RW "$rdir" "$rsock" || { record_result "$id" fail "RW did not start"; return; }
  wn_rw() { "$WN_BIN" --socket "$rsock" "$@"; }
  printf '%s\n' "$r_nsec" | wn_rw login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn login on RW failed"; return; }
  local t; for t in nip65 inbox key_package; do wn_rw relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  wn_rw keys publish >>"$LOG_FILE" 2>&1 || true
  amy_p RD init --nsec "$r_nsec" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init RD failed"; return; }
  amy_p RD relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  amy_p RD marmot devices enable >>"$LOG_FILE" 2>&1
  # Wait for amy by pid: in bash 5.3 a bare `wait` inside $( ) takes the daemons of the script for
  # its own jobs, and prints "pid N is not a child of this shell" without end.
  local err1
  err1=$(AMY_TEST_AUTO_CONFIRM=1 amy_p RD marmot devices link --existing --label RW --confirm yes --timeout 90 2>&1 >/dev/null &
    amy_link=$!; sleep 4; wn_rw devices link start >>"$LOG_FILE" 2>&1; wait "$amy_link")
  local wn_new; wn_new=$(wn_rw --json devices link status 2>>"$LOG_FILE" | jq -c '.result.new_device // .new_device')
  printf 'test 137a amy: %s; wn new device: %s\n' "$err1" "$wn_new" >>"$LOG_FILE"
  wn_rw devices link cancel >>"$LOG_FILE" 2>&1 || true
  # RW is out of the next half: a classical device of the same account would refuse SW too.
  local rw_pid; rw_pid=$(cat "$rdir/pid" 2>/dev/null)
  [[ -n "$rw_pid" ]] && { kill "$rw_pid" 2>/dev/null; sleep 1; kill -9 "$rw_pid" 2>/dev/null || true; }
  [[ "$err1" == *new_device_classical* && "$err1" == *post_quantum_setting_helps* ]] || { record_result "$id" fail "a post-quantum amy with no device group did not refuse a classical sign-in with new_device_classical (and the setting as the way out): $(printf '%s' "$err1" | tail -c 200)"; return; }
  # A post-quantum wn new device, a fresh daemon of the same account, against a classical amy.
  local sdir="$STATE_DIR/SW" ssock; ssock="$(short_socket_path "$STATE_DIR/SW/wnd.sock")"
  mkdir -p "$sdir/logs"
  start_daemon SW "$sdir" "$ssock" || { record_result "$id" fail "SW did not start"; return; }
  wn_sw() { "$WN_BIN" --socket "$ssock" "$@"; }
  printf '%s\n' "$r_nsec" | wn_sw login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn login on SW failed"; return; }
  for t in nip65 inbox key_package; do wn_sw relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  wn_sw keys publish >>"$LOG_FILE" 2>&1 || true
  AMY_MARMOT_CIPHERSUITES=0x0001 amy_p RC init --nsec "$r_nsec" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init RC failed"; return; }
  r_nsec=""
  AMY_MARMOT_CIPHERSUITES=0x0001 amy_p RC relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  AMY_MARMOT_CIPHERSUITES=0x0001 amy_p RC marmot devices enable >>"$LOG_FILE" 2>&1
  # RD runs only when called, so RC is the one device that answers.
  local err2
  err2=$(AMY_MARMOT_CIPHERSUITES=0x0001 AMY_TEST_AUTO_CONFIRM=1 amy_p RC marmot devices link --existing --label SW --confirm yes --timeout 90 2>&1 >/dev/null &
    amy_link=$!; sleep 4; wn_sw devices link start >>"$LOG_FILE" 2>&1; wait "$amy_link")
  local deadline=$(( $(date +%s) + 60 )) state=""
  while [[ $(date +%s) -lt $deadline ]]; do
    state=$(wn_sw --json devices link status 2>>"$LOG_FILE" | jq -r '(.result.new_device // .new_device) | (.reason // .state) // empty')
    [[ "$state" == *update_other_device* || "$state" == ended* ]] && break
    sleep 2
  done
  printf 'test 137b amy: %s; wn new device ends: %s\n' "$err2" "$state" >>"$LOG_FILE"
  [[ "$err2" == *update_this_device* ]] || { record_result "$id" fail "a classical amy did not refuse a post-quantum sign-in with update_this_device: $(printf '%s' "$err2" | tail -c 200)"; return; }
  [[ "$state" == *update_other_device* ]] || { record_result "$id" fail "wn's post-quantum sign-in ended '${state:-no state}', not update_other_device"; return; }
  record_result "$id" pass "amy: new_device_classical and update_this_device; wn: update_other_device"
}

test_138_seed_crafted_gap() {
  banner "Test 138 — crafted kind 478s (gap)"
  record_result "138 crafted kind 478 refused" gap "neither wn nor amy sends a crafted kind 478 (malformed, wrong key, wrong sender, to the founder, in a classical group): marmot-kmp DeviceGroupAccountPqSeedTest covers each refusal"
}

# wn's own view of its device group (MDK #4304 `wn devices status`), or nothing when wn has no
# such verb.
seed_wn_security() { "$1" --json devices status 2>>"$LOG_FILE" | jq -c '.result // .' 2>/dev/null; }

test_139_seed_wn_state() {
  banner "Test 139 — wn's own view: one account key on every device and both KeyPackage slots"
  local id="139 wn account key state"
  local why; why=$(seed_ready) || { record_result "$id" skip "$why"; return; }
  if ! "$WN_BIN" devices --help 2>/dev/null | grep -qE '^ +status'; then
    record_result "$id" gap "wn's CLI shows no account post-quantum key or seed state (wn devices status is MDK #4304): every wn-side check reads wn's leaves through amy"
    return
  fi
  local key who st suite pq keys amy_keys wn_keys slots deadline=$(( $(date +%s) + $(seed_secs 240) ))
  key=$(seed_own_hash PD)
  [[ -n "$key" ]] || { record_result "$id" fail "PD shows no key of its own"; return; }
  amy_keys=$(seed_list PD | jq -c '[.devices[]? | {slot, h: (.pq_pubkey_hash // "none")}] | sort_by(.slot)')
  for who in wn_pw wn_pw2; do
    while :; do
      st=$(seed_wn_security "$who")
      wn_keys=$(printf '%s' "$st" | jq -c '[.device_group.devices[]? | {slot: .slot_id_hex, h: (.account_pq_key_hash_hex // "none")}] | sort_by(.slot)')
      slots=$(printf '%s' "$st" | jq -r --arg k "$key" '[.key_package_slots[]? | select(.published and .account_pq_key_hash_hex == $k) | .ciphersuite] | sort | map(tostring) | join(",")')
      [[ "$(printf '%s' "$st" | jq -r '.account_pq_key_hash_hex // empty')" == "$key" && "$slots" == "1,32" && "$wn_keys" == "$amy_keys" ]] && break
      [[ $(date +%s) -ge $deadline ]] && break
      seed_wn_refresh "$who"; seed_sync PD 1; sleep 3
      amy_keys=$(seed_list PD | jq -c '[.devices[]? | {slot, h: (.pq_pubkey_hash // "none")}] | sort_by(.slot)')
    done
    printf 'test 139 %s devices status: %s\n' "$who" "$st" >>"$LOG_FILE"
    suite=$(printf '%s' "$st" | jq -r '.device_group.ciphersuite // empty')
    pq=$(printf '%s' "$st" | jq -r '.device_group.post_quantum // empty')
    [[ "$suite" == 32 && "$pq" == true ]] || { record_result "$id" fail "$who reads its device group as suite $suite (post_quantum $pq)"; return; }
    [[ "$(printf '%s' "$st" | jq -r '.account_pq_key_hash_hex // empty')" == "$key" ]] ||
      { record_result "$id" fail "$who holds $(printf '%s' "$st" | jq -r '.account_pq_key_hash_hex // "none"' | cut -c1-12).., not the account key ${key:0:12}.."; return; }
    [[ "$slots" == "1,32" ]] || { record_result "$id" fail "$who's published KeyPackage slots on the account key: '$slots' (want 0x0001 and 0x0020): $(printf '%s' "$st" | jq -c '.key_package_slots')"; return; }
    keys=$(printf '%s' "$wn_keys" | jq -r '[.[].h] | unique | join(",")')
    [[ "$wn_keys" == "$amy_keys" ]] || { record_result "$id" fail "$who's roster keys $wn_keys differ from PD's view $amy_keys"; return; }
    [[ "$keys" == "$key" ]] || { record_result "$id" fail "$who reads the roster on keys $keys"; return; }
  done
  record_result "$id" pass "wn PW and PW2 (devices status): 0x0020 device group, every one of $(printf '%s' "$amy_keys" | jq length) devices and both KeyPackage slots on ${key:0:12}.., as PD reads them"
}

test_140_seed_wn_remove_gap() {
  banner "Test 140 — the linker leaves before sharing (gap)"
  record_result "140 linker gone before sharing" gap "wn has no \`devices remove\`, so a linker that leaves before its seed arrives cannot be staged against amy"
}

test_141_seed_wn_signins_gap() {
  banner "Test 141 — sign-ins with another post-quantum key (gap)"
  record_result "141 sign-in other_pq_key" gap "wn lists no sign-ins and amy defers mdk#4241's other_pq_key flag"
}
