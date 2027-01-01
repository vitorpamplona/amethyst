# shellcheck shell=bash
#
# tests-gaps.sh — tests 81..89 (and 100+), the round-2 gaps of the White Noise
# coverage review: what the suite named but never checked across the two
# implementations, or checked one way only.
#
# 81 a member who leaves reads as "left", not "removed", on amy (both who commits)
# 82 large groups: batched invites both ways
# 83 a report amy sends shows on wn's row (wn has no verb to send one)
# 84 disappearing messages expire on both sides (`wn messages sweep-expired`)
# 85 a device pairing wn cancels: amy's link ends, no roster changes
# 86 agent items (kinds 1201/1202, "Agents in chats") wn -> amy and back
# 87 push token gossip (MIP-05): what can and cannot cross
# 88 ratchet tree by reference: re-upload of a lost blob, deletion after 30 days
# 89 group image wn -> amy
#
# 149-153, the round-5 audit's live checks (M2-M6, marmot-kmp 289d684), made repeatable:
# 149 a vote changed and withdrawn (a second amy account votes): every tally follows, wn keeps reading
# 150 a closed poll: amy refuses to withdraw or vote, nothing goes out, the last vote stands
# 151 a group name removed, both ways: a group_renamed row with an empty name, no stale name
# 152 the creator's first member_added row (the founding Add), and the next one
# 153 the sender after a commit: who wrote each message after wn's and amy's commits

# amy's kind-1210 rows in group $1 as compact JSON objects {system_type, actor, subject}.
amy_system_rows() {
  amy_a marmot message list "$1" --limit 0 2>/dev/null | jq_list messages \
    | jq -c 'select(.kind == 1210) | (.content | fromjson? // {}) | {system_type, actor: (.data.actor // null), subject: (.data.subject // null)}' 2>/dev/null
}

# Poll until amy holds a 1210 row of type $2 about subject $3 in group $1 ($4 s).
wait_amy_system_row() {
  local deadline=$(( $(date +%s) + ${4:-90} ))
  while [[ $(date +%s) -lt $deadline ]]; do
    amy_system_rows "$1" | jq -e --arg t "$2" --arg s "$3" 'select(.system_type == $t and .subject == $s)' >/dev/null 2>&1 && return 0
    sleep 3
  done
  return 1
}

# Whether amy's group $1 lists member $2 (hex): 0 yes, 1 no, 2 no answer.
amy_lists_member() {
  local show
  show=$(amy_json marmot group show "$1" 2>/dev/null) || return 2
  [[ "$(printf '%s' "$show" | jq --arg p "$2" '[.members[]? | select((.pubkey // .member_id) == $p)] | length')" != "0" ]]
}

test_81_leave_reads_as_left() {
  banner "Test 81 — a member who leaves reads as left, not removed (wn and amy commit it)"
  local id="81 leave reads as left"
  local why=""

  # (a) B founds a group with A and C; C leaves and B, the admin, commits it.
  # amy applies B's Commit: it must read C's own SelfRemove out of the pool.
  local out mls_a a_gid c_gid c_ignore
  c_ignore=$(snapshot_invites C)
  out=$(wn_b --json groups create "Interop-Left-81a" "$A_NPUB" "$C_NPUB" 2>>"$LOG_FILE") || {
    record_result "$id" fail "wn create failed"; return; }
  mls_a=$(printf '%s' "$out" | jq_group_id)
  a_gid=$(amy_json marmot await group --name "Interop-Left-81a" --timeout 90 | jq -r '.group_id // empty')
  [[ -n "$a_gid" ]] || { record_result "$id" fail "amy never joined wn's group"; return; }
  c_gid=$(wait_for_invite C 60 "$c_ignore") || { record_result "$id" fail "C never got the Welcome"; return; }
  wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1 || true
  wn_b messages send "$mls_a" "before-c-leaves-81" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$a_gid" --match "before-c-leaves-81" --timeout 90 >/dev/null || true
  wn_c groups leave "$mls_a" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn C leave failed"; return; }
  # wnd commits a staged departure on its own; a message nudges its runtime.
  sleep 5
  wn_b messages send "$mls_a" "after-c-leaves-81" >>"$LOG_FILE" 2>&1 || true
  if ! wait_amy_system_row "$a_gid" member_left "$C_HEX" 120; then
    why="amy has no member_left row for C after B committed C's leave: $(amy_system_rows "$a_gid" | tr '\n' ' ')"
  elif amy_system_rows "$a_gid" | jq -e --arg s "$C_HEX" 'select(.system_type == "member_removed" and .subject == $s)' >/dev/null 2>&1; then
    why="amy wrote member_removed for C as well"
  elif ! amy_system_rows "$a_gid" | jq -e --arg s "$C_HEX" 'select(.system_type == "member_left" and .subject == $s and .actor == $s)' >/dev/null 2>&1; then
    why="amy's member_left row for C is not attributed to C"
  fi

  # (b) amy founds a group with B and C; B leaves and amy, the only admin, commits it.
  local gid mls_b b_gid b_ignore
  b_ignore=$(snapshot_invites B); c_ignore=$(snapshot_invites C)
  out=$(amy_json marmot group create --name "Interop-Left-81b") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  mls_b=$(printf '%s' "$out" | jq -r '.mls_group_id // empty')
  amy_json marmot group add "$gid" "$B_NPUB" "$C_NPUB" >>"$LOG_FILE" || { record_result "$id" fail "amy could not add B and C"; return; }
  b_gid=$(wait_for_invite B 60 "$b_ignore") || { record_result "$id" fail "B never got amy's Welcome"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  c_gid=$(wait_for_invite C 60 "$c_ignore") || { record_result "$id" fail "C never got amy's Welcome"; return; }
  wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1 || true
  wn_group_field_becomes "$mls_b" '.group.group_id // empty' "$mls_b" 90 || true
  wn_b groups leave "$mls_b" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn B leave failed"; return; }
  if ! wait_amy_system_row "$gid" member_left "$B_HEX" 120; then
    why="${why:+$why; }amy committed B's leave but has no member_left row for B: $(amy_system_rows "$gid" | tr '\n' ' ')"
  fi

  # (c) An admin removal stays a removal, attributed to the admin.
  amy_json marmot group remove "$gid" "$C_NPUB" >>"$LOG_FILE" || why="${why:+$why; }amy could not remove C"
  if ! amy_system_rows "$gid" | jq -e --arg s "$C_HEX" --arg a "$A_HEX" 'select(.system_type == "member_removed" and .subject == $s and .actor == $a)' >/dev/null 2>&1; then
    why="${why:+$why; }amy's removal of C is not a member_removed row by A: $(amy_system_rows "$gid" | tr '\n' ' ')"
  fi

  [[ -z "$why" ]] && record_result "$id" pass || record_result "$id" fail "$why"
}

test_83_report_amy_to_wn() {
  banner "Test 83 — amy reports wn's message; wn stores the kind 1984"
  local id="83 report amy->wn"
  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Report-83") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "amy never joined wn's group"; return; }
  wn_b messages send "$mls_gid" "report-me-83" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn send failed"; return; }
  amy_json marmot await message "$gid" --match "report-me-83" --timeout 90 >/dev/null || {
    record_result "$id" fail "amy never got wn's message"; return; }
  local target
  target=$(wn_message_id "$mls_gid" "report-me-83")
  [[ -n "$target" && "$target" != null ]] || { record_result "$id" fail "no wn id for the message"; return; }
  local out
  out=$(amy_json marmot message report "$gid" "$target" spam --text "interop 83") || {
    record_result "$id" fail "amy message report failed: $out"; return; }
  # amy keeps its own report and reads it back the way it reads anyone's.
  amy_a marmot message list "$gid" --limit 0 2>/dev/null | jq_list messages \
    | jq -e --arg t "$target" 'select(.kind == 1984 and .report.target == $t and .report.reason == "spam")' >/dev/null 2>&1 || {
    record_result "$id" fail "amy's own list has no kind 1984 naming $target"; return; }
  # wn keeps a report as an app message of kind 1984 (`messages list --kind`), with amy as its
  # sender and the target and reason in its e tag. Its timeline's `has_reports` flag is not in
  # wn's JSON, so the stored event is what can be read back.
  local deadline=$(( $(date +%s) + 90 )) got=""
  while [[ $(date +%s) -lt $deadline ]]; do
    got=$(wn_b --json messages list "$mls_gid" --kind 1984 --limit 20 2>/dev/null | jq_list messages \
      | jq -c --arg t "$target" --arg a "$A_HEX" --arg b "$B_HEX" \
        'select(.from == $a and ((.tags // []) | any(.[0] == "e" and .[1] == $t and .[2] == "spam")) and ((.tags // []) | any(.[0] == "p" and .[1] == $b)))' 2>/dev/null | head -n 1)
    [[ -n "$got" ]] && break
    sleep 3
  done
  if [[ -z "$got" ]]; then
    printf 'test 83 wn kind 1984 list: %s\n' "$(wn_b --json messages list "$mls_gid" --kind 1984 --limit 20 2>&1 | head -c 1500)" >>"$LOG_FILE"
    record_result "$id" fail "wn holds no kind 1984 from amy naming $target as spam"; return
  fi
  record_result "$id" pass "wn stored amy's report; wn->amy is a gap: kind 1984 is MDK-reserved and wn has no report verb"
}

test_85_link_cancelled_by_wn() {
  banner "Test 85 — a new wn device cancels the link: amy's approval ends, no roster changes"
  local id="85 device link cancelled by wn"
  wn_devices_gap "$id" && return
  [[ -n "${K_HEX:-}" ]] || { record_result "$id" skip "no device-group account (tests 40-54 did not run)"; return; }
  local nsec="${K_NSEC:-}"
  [[ "$nsec" == nsec1* ]] || { record_result "$id" skip "K's nsec is not in this run's memory"; return; }
  local W3_DIR="$STATE_DIR/W3" W3_SOCKET
  W3_SOCKET="$(short_socket_path "$W3_DIR/wnd.sock")"
  wn_w3() { "$WN_BIN" --socket "$W3_SOCKET" "$@"; }
  mkdir -p "$W3_DIR/logs"
  start_daemon W3 "$W3_DIR" "$W3_SOCKET"
  printf '%s\n' "$nsec" | wn_w3 login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn login on W3 failed"; _stop_w3; return; }
  nsec=""
  local t
  for t in nip65 inbox key_package; do wn_w3 relays add --type "$t" "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true; done
  wn_w3 keys publish >>"$LOG_FILE" 2>&1 || warn "wn keys publish on W3 failed"

  # A live link Request from an earlier test (54's M4) makes an existing device answer neither.
  local quiet=$(( ${LAST_PAIRING_AT:-0} + 610 - $(date +%s) ))
  if (( quiet > 0 )); then info "waiting ${quiet}s for earlier link requests to expire"; sleep "$quiet"; fi
  LAST_PAIRING_AT=$(date +%s)

  local before_d before_w
  # D may not have read the device group's latest Commit (54's M4) yet: the link would.
  amy_d marmot devices sync --timeout 5 >/dev/null 2>>"$LOG_FILE" || true
  before_d=$(amy_d marmot devices list 2>/dev/null | jq -c '[.devices[]?.slot] | sort')
  before_w=$(wn_w --json devices list 2>>"$LOG_FILE" | wn_result | jq -c '[.devices[]?.slot_id_hex] | sort')

  local fifo="$STATE_DIR/d3-confirm.fifo" codef="$STATE_DIR/d3-code.json" out="$STATE_DIR/d3-link.json" rcf="$STATE_DIR/d3-link.rc" err="$STATE_DIR/d3-link.err"
  rm -f "$fifo" "$codef" "$out" "$rcf" "$err"; mkfifo "$fifo"
  local started=$(date +%s)
  ( amy_d marmot devices link --existing --label "White Noise 3" --confirm stdin --code-file "$codef" --timeout 240 --settle 10 <"$fifo" >"$out" 2>"$err"; echo $? >"$rcf" ) &
  exec 7>"$fifo"
  sleep 3
  # As in test 42: W, and W2 from test 42, would answer W3 too, and the answer
  # under test is amy's. Freeze both while W3 links.
  local w_pid; w_pid=$(cat "$W_DIR/pid" "$W2_DIR/pid" 2>/dev/null | tr '\n' ' ')
  [[ -n "${w_pid// }" ]] && kill -STOP $w_pid 2>/dev/null
  wn_w3 devices link start >>"$LOG_FILE" 2>&1 || { [[ -n "${w_pid// }" ]] && kill -CONT $w_pid; fifo_say no; exec 7>&-; record_result "$id" fail "wn devices link start failed"; _stop_w3; return; }
  local deadline=$(( started + 180 )) wncode=""
  while [[ $(date +%s) -lt $deadline ]]; do
    wncode=$(wn_w3 --json devices link status 2>>"$LOG_FILE" | wn_result | jq -c 'select(.new_device.state == "comparing") | .new_device.code // empty')
    [[ -n "$wncode" && -s "$codef" ]] && break
    sleep 2
  done
  if [[ -z "$wncode" || ! -s "$codef" ]]; then
    fifo_say no; exec 7>&-; [[ -n "${w_pid// }" ]] && kill -CONT $w_pid 2>/dev/null
    record_result "$id" fail "the two never reached the comparison (wn $( [[ -n $wncode ]] && echo comparing || echo not-comparing ), amy code $( [[ -s $codef ]] && echo present || echo missing ))"; _stop_w3; return
  fi
  # The person on the new White Noise device says no.
  wn_w3 devices link cancel >>"$LOG_FILE" 2>&1 || warn "wn devices link cancel returned nonzero"
  local cancelled_at=$(( $(date +%s) - started ))
  # amy is still waiting for its own person's answer; it must end on wn's cancel without one.
  while [[ ! -s "$rcf" && $(date +%s) -lt $(( started + 260 )) ]]; do sleep 2; done
  exec 7>&-
  [[ -n "${w_pid// }" ]] && kill -CONT $w_pid 2>/dev/null
  local rc; rc=$(cat "$rcf" 2>/dev/null)
  local said; said="$(cat "$out" 2>/dev/null)$(grep '^{"error"' "$err" 2>/dev/null | tail -n 1)"
  cat "$err" >>"$LOG_FILE" 2>/dev/null
  printf 'test 85 amy link --existing (rc %s): %s\n' "$rc" "$said" >>"$LOG_FILE"
  if [[ -z "$rc" ]]; then record_result "$id" fail "amy was still waiting $(( $(date +%s) - started ))s after wn cancelled at ${cancelled_at}s"; _stop_w3; return; fi
  if [[ "$rc" == 0 ]]; then record_result "$id" fail "amy linked although wn cancelled"; _stop_w3; return; fi
  if [[ "$rc" == 124 ]]; then record_result "$id" fail "amy did not end on wn's cancel: it waited out its timeout ($said)"; _stop_w3; return; fi
  local after_d after_w
  after_d=$(amy_d marmot devices list 2>/dev/null | jq -c '[.devices[]?.slot] | sort')
  after_w=$(wn_w --json devices list 2>>"$LOG_FILE" | wn_result | jq -c '[.devices[]?.slot_id_hex] | sort')
  _stop_w3
  [[ "$before_d" == "$after_d" ]] || { record_result "$id" fail "amy's roster changed: $before_d -> $after_d"; return; }
  [[ "$before_w" == "$after_w" ]] || { record_result "$id" fail "W's roster changed: $before_w -> $after_w"; return; }
  record_result "$id" pass "wn cancelled at ${cancelled_at}s, amy ended (rc $rc): $(jq -r '.error // empty' <<<"$said" 2>/dev/null | head -c 80)"
}

_stop_w3() {
  local pid; pid=$(cat "$STATE_DIR/W3/pid" 2>/dev/null || true)
  [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 1; kill -9 "$pid" 2>/dev/null; }
  rm -f "$STATE_DIR/W3/pid"
}

# Whether B's timeline for group $1 has a row whose plaintext contains $2: 0 yes, 1 no, 2 no answer.
wn_b_has_row() {
  local out
  out=$(wn_b --json messages timeline list "$1" --limit 100 2>/dev/null) || return 2
  printf '%s' "$out" | jq -e '.ok == true or (.result != null) or (.messages != null)' >/dev/null 2>&1 || return 2
  local hits
  hits=$(printf '%s' "$out" | jq_list messages | jq -r --arg n "$2" 'select((.plaintext // "") | contains($n)) | "x"' 2>/dev/null | wc -l)
  [[ "$hits" -gt 0 ]]
}

test_84_retention_expiry_both_sides() {
  banner "Test 84 — disappearing messages expire: amy prunes, wn sweeps (sweep-expired)"
  local id="84 retention expiry both sides"
  local secs="${EXPIRY_84_SECS:-40}"
  local out gid mls_gid b_gid b_ignore
  b_ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "Interop-Expiry-84" --disappearing-secs "$secs") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  mls_gid=$(printf '%s' "$out" | jq -r '.mls_group_id // empty')
  amy_json marmot group add "$gid" "$B_NPUB" >>"$LOG_FILE" || { record_result "$id" fail "amy could not add B"; return; }
  b_gid=$(wait_for_invite B 60 "$b_ignore") || { record_result "$id" fail "B never got the Welcome"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  wn_group_field_becomes "$mls_gid" '.group.group_id // empty' "$mls_gid" 90 || true

  # One message each way, while both sides hold them.
  local t0; t0=$(date +%s)
  amy_json marmot message send "$gid" "expires-from-amy-84" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wn_b messages send "$mls_gid" "expires-from-wn-84" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn send failed"; return; }
  wait_for_message B "$mls_gid" "expires-from-amy-84" 60 || { record_result "$id" fail "B never got amy's message"; return; }
  amy_json marmot await message "$gid" --match "expires-from-wn-84" --timeout 60 >/dev/null || { record_result "$id" fail "amy never got wn's message"; return; }
  local pinned
  pinned=$(amy_a marmot message list "$gid" --limit 0 2>/dev/null | jq_list messages | jq -r 'select(.content == "expires-from-wn-84") | .expires_at // empty')
  [[ -n "$pinned" ]] || { record_result "$id" fail "amy pinned no expiry on wn's message"; return; }
  if [[ $(( $(date +%s) - t0 )) -ge "$secs" ]]; then
    record_result "$id" fail "the setup took longer than the ${secs}s retention; raise EXPIRY_84_SECS"; return
  fi

  # wn defers a sweep while an expired row is unread, so read the chat first.
  wn_b chats mark-read "$mls_gid" >>"$LOG_FILE" 2>&1 || true
  # Past the retention plus MDK's 5 s sweep skew tolerance (a row that expired
  # inside it defers the whole group: `deferred_clock_skew`).
  local wait_for=$(( pinned - $(date +%s) + 7 ))
  [[ $wait_for -gt 0 ]] && sleep "$wait_for"
  local sweep status="" tries=0
  while (( tries < 5 )); do
    sweep=$(wn_b --json messages sweep-expired 2>>"$LOG_FILE") || { record_result "$id" fail "wn messages sweep-expired failed"; return; }
    printf '%s\n' "$sweep" >>"$LOG_FILE"
    status=$(printf '%s' "$sweep" | jq -r --arg g "$b_gid" '[.result.groups[]? | select(.group_id == $g) | .status][0] // "absent"')
    [[ "$status" == deferred_* ]] || break
    tries=$((tries + 1)); sleep 3
  done
  [[ "$status" == "pruned" || "$status" == "absent" ]] || log "sweep status for the group: $status"
  local why="" rc
  wn_b_has_row "$mls_gid" "expires-from-amy-84"; rc=$?
  [[ $rc -eq 1 ]] || why="wn still shows amy's expired message (rc $rc)"
  wn_b_has_row "$mls_gid" "expires-from-wn-84"; rc=$?
  [[ $rc -eq 1 ]] || why="${why:+$why; }wn still shows its own expired message (rc $rc)"
  local amy_left
  amy_left=$(amy_a marmot message list "$gid" --limit 0 2>/dev/null | jq_list messages | jq -r 'select((.content // "") | startswith("expires-from-")) | .content' | tr '\n' ' ')
  [[ -z "$amy_left" ]] || why="${why:+$why; }amy still lists: $amy_left"
  # A message sent after the sweep is unaffected.
  amy_json marmot message send "$gid" "after-expiry-84" >/dev/null || why="${why:+$why; }amy send after expiry failed"
  wait_for_message B "$mls_gid" "after-expiry-84" 60 || why="${why:+$why; }B never got the message after the sweep"
  [[ -z "$why" ]] && record_result "$id" pass "both messages gone on both sides ${secs}s after sending" || record_result "$id" fail "$why"
}

# ---------------------------------------------------------------------------
# Test 86: agents in chats (kinds 1201/1202 and kind 1009 versions), both ways.
# wn sends items and requests through `messages send-event`, which checks their
# shape against MDK's readers; wn's CLI cannot send a version (its `messages edit`
# carries no tags), so only amy's versions are exercised.
# ---------------------------------------------------------------------------
agent_item_tags_86() {
  # $1 v, $2 state, $3 title, $4 item_id, $5 seq, $6 fields JSON: the item's tag array.
  jq -cn --arg v "$1" --arg s "$2" --arg t "$3" --arg i "$4" --arg q "$5" --argjson f "$6" \
    '[["v",$v],["state",$s],["title",$t],["harness","amy-test"],["item_id",$i],["seq",$q],["fields",($f|tojson)],["session","sess-86"],["turn","turn-86"]]'
}

test_86_agent_items_both_ways() {
  banner "Test 86 — agent items, requests and versions (kinds 1201/1202/1009) both ways"
  local id="86 agent items both ways"
  if [[ "$(wn_minor)" -lt 20 ]]; then
    record_result "$id" gap "wn $(wn_version) predates agent items (kinds 1201/1202 from MDK 0.20, #3613)"; return
  fi
  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Agents-86") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "could not set up a wn-founded group with amy"; return; }

  # (a) wn, as the agent, asks for an approval; amy reads the item.
  local approval='{"type":"approval","body":{"subject":"call-1","choices":[{"id":"allow_once","label":"Allow once","effect":"allow"},{"id":"deny","label":"Deny","effect":"deny"}]}}'
  local fields; fields=$(jq -cn --argjson f "$approval" '$f | tojson')
  wn_b messages send-event "$mls_gid" 1201 \
    --tag '["v","1"]' --tag '["state","waiting"]' --tag '["title","Allow this command?"]' \
    --tag '["harness","wn-test"]' --tag '["item_id","approval-86"]' --tag '["seq","1"]' \
    --tag "[\"fields\",$fields]" -- "python3 greet-86.py" >>"$LOG_FILE" 2>&1 \
    || { record_result "$id" fail "wn send-event 1201 failed"; return; }
  wait_amy_row "$gid" '.kind == 1201 and .agent_item.state == "waiting" and .agent_item.type == "approval" and .agent_item.alerts == true and .author == $p' "$B_HEX" 60 \
    || { record_result "$id" fail "amy never read wn's approval item"; return; }
  local item_id
  item_id=$(amy_a marmot message list "$gid" --limit 100 2>/dev/null | jq_list messages | jq -r 'select(.kind == 1201 and .agent_item.item_id == "approval-86") | .event_id' | head -n 1)

  # (b) amy answers it; wn stores the request, and amy shows it pending.
  local req req_id
  req=$(amy_json marmot message agent-request "$gid" "$B_HEX" --details '{"action":"choice","choice":"allow_once"}' --item "$item_id" --text "Allow once") \
    || { record_result "$id" fail "amy agent-request failed"; return; }
  req_id=$(printf '%s' "$req" | jq -r '.inner_event_id // empty')
  local deadline=$(( $(date +%s) + 60 )) seen=""
  while [[ $(date +%s) -lt $deadline ]]; do
    seen=$(wn_b --json messages list "$mls_gid" --kind 1202 2>/dev/null | jq_list messages \
      | jq -r --arg a "$A_HEX" --arg b "$B_HEX" --arg e "$item_id" \
          'select(.from == $a and ((.tags // []) | (any(.[0] == "p" and .[1] == $b) and any(.[0] == "e" and .[1] == $e)))) | "x"' 2>/dev/null | head -n 1)
    [[ -n "$seen" ]] && break
    sleep 2
  done
  [[ -n "$seen" ]] || { record_result "$id" fail "wn never stored amy's kind 1202 answer"; return; }
  wait_amy_row "$gid" '.kind == 1202 and .agent_request.action == "choice" and .agent_request.settled == false' "" 5 \
    || { record_result "$id" fail "amy did not show its own request as pending"; return; }

  # (c) wn settles it with a refused notice naming the request; amy shows it settled.
  local notice='{"type":"notice","body":{"kind":"refused","reason":"not_supported"}}'
  fields=$(jq -cn --argjson f "$notice" '$f | tojson')
  wn_b messages send-event "$mls_gid" 1201 \
    --tag '["v","1"]' --tag '["state","done"]' --tag '["title","Not done"]' \
    --tag '["harness","wn-test"]' --tag '["item_id","refused-86"]' --tag '["seq","2"]' \
    --tag "[\"fields\",$fields]" --tag "[\"settles\",\"$req_id\"]" -- "This agent cannot do that." >>"$LOG_FILE" 2>&1 \
    || { record_result "$id" fail "wn send-event of the settling notice failed"; return; }
  wait_amy_row "$gid" '.kind == 1202 and .event_id == $p and .agent_request.settled == true' "$req_id" 60 \
    || { record_result "$id" fail "amy never saw wn's notice settle its request"; return; }

  # (d) amy, as an agent, sends a turn and then its finished version; wn shows the version.
  local turn='{"type":"turn","body":{"started_by":"user"}}' out first
  out=$(amy_json marmot message agent-item "$gid" --tags "$(agent_item_tags_86 1 running Working turn-86 1 "$turn")" "working-86") \
    || { record_result "$id" fail "amy agent-item failed"; return; }
  first=$(printf '%s' "$out" | jq -r '.inner_event_id // empty')
  wait_wn_b_row "$mls_gid" "working-86" '.agent_item.state == "running" and .agent_item.version == 1' "" 60 \
    || { record_result "$id" fail "wn never showed amy's running turn as an agent item"; return; }
  amy_json marmot message agent-item "$gid" --version-of "$first" \
    --tags "$(agent_item_tags_86 2 done Finished turn-86 2 "$turn")" "finished-86" >/dev/null \
    || { record_result "$id" fail "amy agent-item --version-of failed"; return; }
  wait_wn_b_row "$mls_gid" "$first" '.agent_item.state == "done" and .agent_item.version == 2 and .agent_item.title == "Finished"' "" 60 \
    || { record_result "$id" fail "wn never applied amy's version (row not done/v2)"; return; }
  wait_amy_row "$gid" '.event_id == $p and .agent_item.state == "done" and .content == "finished-86"' "$first" 10 \
    || { record_result "$id" fail "amy does not show its own item's current version"; return; }
  # A lower version changes nothing on either side.
  amy_json marmot message agent-item "$gid" --version-of "$first" \
    --tags "$(agent_item_tags_86 1 failed Stale turn-86 3 "$turn")" "stale-86" >/dev/null 2>&1 || true
  sleep 5
  wait_wn_b_row "$mls_gid" "$first" '.agent_item.state == "done" and .agent_item.version == 2' "" 10 \
    || { record_result "$id" fail "a lower version replaced wn's row"; return; }
  wait_amy_row "$gid" '.event_id == $p and .agent_item.state == "done"' "$first" 5 \
    || { record_result "$id" fail "a lower version replaced amy's row"; return; }
  record_result "$id" pass "wn->amy item and settling notice, amy->wn request, amy->wn item + version (v2 wins, v1 ignored); wn->amy versions are a gap: wn's messages edit carries no item tags"
}

# ---------------------------------------------------------------------------
# Test 82: a large group, both ways. N amy accounts (default 20) join at once.
# wn: B founds with one member, points the group's blobs at the loopback Blossom,
# then adds the first half and the second half in one add-members each (one per
# Commit when MDK's size cap refuses the batch); every member must join, read B's
# message and see N+1 members. amy: A adds all N plus B in one
# Commit; B must list N+2 members and read the newest member's message.
#
# Test 100 probes a size-limited group relay: MDK sizes a *durable invite
# plan* by its group relays' NIP-11 max_message_length (`invite_plans.rs`),
# but wn's `groups add-members` calls `invite_members_with_initial_admins`
# (no plan, pinned and master alike); only the app bindings reach
# `invite_members_with_plan`. amy has no size-split either (one Commit per
# invite, `MarmotManager.addMemberInvites`). So 100 records a gap when wn
# refuses with `event_too_large`, and passes if wn ever splits the invite.
# ---------------------------------------------------------------------------
LARGE_N="${LARGE_N:-20}"
LARGE_LIMIT="${LARGE_LIMIT:-8192}"

amy_m() { local i="$1"; shift; HOME="$STATE_DIR/M/$i" "$AMY_BIN" --account m --secret-backend plaintext --json "$@"; }

# Make the N amy accounts, each with relay lists and a KeyPackage on R1 (5 at a time).
# A bare `wait` would also wait for the relay, Blossom and daemons the harness
# runs in the background: wait only for these jobs.
_large_accounts() {
  local i out pids=()
  mkdir -p "$STATE_DIR/M"
  for (( i = 1; i <= LARGE_N; i++ )); do
    (
      mkdir -p "$STATE_DIR/M/$i"
      out=$(amy_m "$i" init 2>>"$LOG_FILE") || exit 1
      printf '%s' "$out" | jq -r '.npub' >"$STATE_DIR/M/$i/npub"
      amy_m "$i" relay add "$RELAY_URL" >/dev/null 2>&1
      amy_m "$i" relay publish-lists >/dev/null 2>&1
      amy_m "$i" marmot key-package publish >/dev/null 2>&1
    ) &
    pids+=("$!")
    (( i % 5 == 0 )) && { wait "${pids[@]}"; pids=(); }
  done
  [[ ${#pids[@]} -gt 0 ]] && wait "${pids[@]}"
  for (( i = 1; i <= LARGE_N; i++ )); do [[ -s "$STATE_DIR/M/$i/npub" ]] || return 1; done
}

_large_npubs() { local i; for (( i = 1; i <= LARGE_N; i++ )); do cat "$STATE_DIR/M/$i/npub"; done; }

# Every Mi joins the group named $1 and reads $2 in it; prints how many did.
_large_all_join_and_read() {
  local name="$1" needle="$2" i ok=0 pids=()
  rm -f "$STATE_DIR/M/"*/joined
  for (( i = 1; i <= LARGE_N; i++ )); do
    (
      local g
      g=$(amy_m "$i" marmot await group --name "$name" --timeout 180 2>/dev/null | jq -r '.group_id // empty')
      [[ -n "$g" ]] || exit 1
      amy_m "$i" marmot await message "$g" --match "$needle" --timeout 180 >/dev/null 2>&1 && echo "$g" >"$STATE_DIR/M/$i/joined"
    ) &
    pids+=("$!")
    (( i % 5 == 0 )) && { wait "${pids[@]}"; pids=(); }
  done
  [[ ${#pids[@]} -gt 0 ]] && wait "${pids[@]}"
  for (( i = 1; i <= LARGE_N; i++ )); do [[ -s "$STATE_DIR/M/$i/joined" ]] && ok=$((ok + 1)); done
  printf '%s\n' "$ok"
}

test_82_large_group_both_ways() {
  banner "Test 82 — a large group ($LARGE_N amy members), both ways"
  local id="82 large group both ways"
  _large_accounts || { record_result "$id" fail "could not make the $LARGE_N amy accounts"; return; }
  local why="" half=$(( LARGE_N / 2 ))
  local -a npubs=(); local line; while IFS= read -r line; do npubs+=("$line"); done < <(_large_npubs)  # no mapfile: macOS ships bash 3.2

  # (a) wn → amy: B founds with one member, points the group's blobs at the loopback Blossom, then
  # adds the first half and then the rest. A founding Welcome for many 0x0020 members carries its
  # tree by reference (MDK >= 0.24), and before set-endpoints that tree goes to the deployment's
  # public Blossom servers, which this offline run cannot reach: every founding member then fails
  # with "the referenced ratchet tree is unavailable at every locator". wn has no flag to name the
  # endpoint at create, so the group starts small.
  local name_a="Interop-Large-82" out mls_gid
  out=$(wn_b --json groups create "$name_a" "${npubs[0]}" 2>>"$LOG_FILE") || {
    printf 'B groups create failed: %s\n' "$out" >>"$LOG_FILE"
    record_result "$id" fail "wn groups create failed: $(printf '%s' "$out" | jq -r '.error.message // empty' 2>/dev/null | head -c 300)"; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  [[ -n "${BLOSSOM_PID:-}" ]] && { wn_b media set-endpoints "$mls_gid" "$BLOSSOM_URL" >>"$LOG_FILE" 2>&1 || warn "wn media set-endpoints failed"; }
  local split_note="" npub msg batch
  for batch in "1:$(( half - 1 ))" "$half:$(( LARGE_N - half ))"; do
    local from="${batch%%:*}" count="${batch##*:}"
    out=$(wn_b --json groups add-members "$mls_gid" "${npubs[@]:$from:$count}" 2>>"$LOG_FILE") && continue
    printf 'B add-members failed: %s\n' "$out" >>"$LOG_FILE"
    msg=$(printf '%s' "$out" | jq -r '.error.message // empty' 2>/dev/null | head -c 300)
    # MDK caps a Commit at 64 KiB on a relay that states no limit (mdk#2332, strfry's default),
    # and wn's CLI does not split an invite (test 100): several Adds in one Commit may not fit,
    # several 0x0020 KeyPackages (about 14 KiB each) never do. A tree by reference shrinks the
    # Welcome, not the Commit. wn then adds them one per Commit, so the group is still large.
    [[ "$msg" == "event too large: commit"* ]] || { record_result "$id" fail "wn add-members of $count failed: $msg"; return; }
    for npub in "${npubs[@]:$from:$count}"; do
      wn_b --json groups add-members "$mls_gid" "$npub" >>"$LOG_FILE" 2>&1 \
        || { record_result "$id" fail "wn refused a $count-Add Commit ($msg), then a single add failed"; return; }
    done
    split_note=" (wn refused a multi-Add Commit, $msg, under MDK's 64 KiB cap for a relay that states no limit, so it added members one per Commit)"
  done
  sleep 3
  wn_b messages send "$mls_gid" "large-from-wn-82" >>"$LOG_FILE" 2>&1 || why="wn send to the large group failed"
  local joined
  joined=$(_large_all_join_and_read "$name_a" "large-from-wn-82")
  [[ "$joined" == "$LARGE_N" ]] || why="${why:+$why; }only $joined/$LARGE_N amy members joined wn's group and read its message"
  # The last-added member sees everyone, at the epoch after one founding and one add.
  local g_last view n_seen epoch
  g_last=$(cat "$STATE_DIR/M/$LARGE_N/joined" 2>/dev/null)
  if [[ -n "$g_last" ]]; then
    view=$(amy_m "$LARGE_N" marmot group show "$g_last" 2>/dev/null)
    n_seen=$(printf '%s' "$view" | jq -r '.members | length')
    epoch=$(printf '%s' "$view" | jq -r '.epoch')
    [[ "$n_seen" == $(( LARGE_N + 1 )) ]] || why="${why:+$why; }member $LARGE_N sees $n_seen members, not $(( LARGE_N + 1 ))"
  fi
  info "wn's group: founded with one, then the rest; $joined/$LARGE_N joined (member $LARGE_N: epoch ${epoch:-?}, ${n_seen:-?} members)"

  # (b) amy → wn: A adds the same N accounts (fresh KeyPackages) and B, in one Commit.
  local i pids=()
  for (( i = 1; i <= LARGE_N; i++ )); do
    amy_m "$i" marmot key-package publish >/dev/null 2>&1 &
    pids+=("$!")
    (( i % 5 == 0 )) && { wait "${pids[@]}"; pids=(); }
  done
  [[ ${#pids[@]} -gt 0 ]] && wait "${pids[@]}"
  local b_ignore gid name_b="Interop-Large-82b" b_gid
  b_ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "$name_b") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  local mls_b; mls_b=$(printf '%s' "$out" | jq -r '.mls_group_id // empty')
  local add_out b_status
  add_out=$(amy_json marmot group add "$gid" "${npubs[@]}" "$B_NPUB" 2>>"$LOG_FILE") || why="${why:+$why; }amy group add of $((LARGE_N + 1)) members failed"
  printf '%s\n' "$add_out" >>"$LOG_FILE"
  b_status=$(printf '%s' "$add_out" | jq -r --arg b "$B_HEX" '.results[]? | select(.pubkey == $b) | .status' 2>/dev/null)
  # A group amy founds alone requires 0x8011 only under AMY_MARMOT_NEW_GROUP_PQ=require or on 0x0020
  # (account-identity-proof-v3.md, "New group creation"); then amy refuses a wn whose KeyPackages
  # carry no 0x8011 proof (MDK before 0.24, mdk#4210). The default keeps classical groups on {0x8009}.
  if [[ "$b_status" == lacks_pq_identity ]]; then
    local refusal="(b) not run: amy's group requires 0x8011 and wn's KeyPackages carry none, so amy refuses to add wn (lacks_pq_identity), as the spec says"
    if [[ -n "$why" ]]; then record_result "$id" fail "$why$split_note; $refusal"; else record_result "$id" gap "(a) passed$split_note; $refusal"; fi
    return
  fi
  b_gid=$(wait_for_invite B 120 "$b_ignore") || { record_result "$id" fail "${why:+$why; }B never got amy's Welcome to the large group${b_status:+ (amy: $b_status)}"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  # What A ingests right after B joins: whether B commits at once (MDK's post-join self-update).
  sleep 8
  amy_json marmot await message "$gid" --match "no-such-82" --timeout 8 >/dev/null 2>"$STATE_DIR/a82-ingest.err" || true
  { printf 'test 82 A ingest after B joined:\n'; grep -a "ingest 445" "$STATE_DIR/a82-ingest.err" | grep -v "already\|own message" | sort | uniq -c; } >>"$LOG_FILE" 2>/dev/null
  printf 'test 82 B epoch after accept: %s (amy A: %s)\n' "$(wn_b --json groups show "$mls_b" 2>/dev/null | jq -r '.result.mls.epoch // empty')" "$(amy_json marmot group show "$gid" 2>/dev/null | jq -r .epoch)" >>"$LOG_FILE"
  amy_json marmot message send "$gid" "large-from-amy-82" >/dev/null || why="${why:+$why; }amy send failed"
  wait_for_message B "$mls_b" "large-from-amy-82" 120 || why="${why:+$why; }B never read amy's message in the large group"
  local members
  members=$(wn_b --json groups members "$mls_b" 2>/dev/null | jq_list members | jq -s 'length')
  [[ "${members:-0}" -eq $((LARGE_N + 2)) ]] || why="${why:+$why; }B lists ${members:-0} members, not $((LARGE_N + 2))"
  joined=$(_large_all_join_and_read "$name_b" "large-from-amy-82")
  [[ "$joined" == "$LARGE_N" ]] || why="${why:+$why; }only $joined/$LARGE_N amy members joined amy's group"
  # The newest member speaks; B must read it after processing every Commit.
  local last; last=$(cat "$STATE_DIR/M/$LARGE_N/joined" 2>/dev/null)
  if [[ -n "$last" ]]; then
    amy_m "$LARGE_N" marmot await message "$last" --match "no-such-82" --timeout 8 >/dev/null 2>"$STATE_DIR/m82-ingest.err" || true
    { printf 'test 82 M%s (epoch %s) ingest after joining:\n' "$LARGE_N" "$(amy_m "$LARGE_N" marmot group show "$last" 2>/dev/null | jq -r .epoch)"
      grep -a "ingest 445" "$STATE_DIR/m82-ingest.err" | grep -v "already merged\|own message" | sort | uniq -c; } >>"$LOG_FILE" 2>/dev/null
  fi
  if [[ -n "$last" ]]; then
    { printf 'M%s send: ' "$LARGE_N"; amy_m "$LARGE_N" marmot message send "$last" "large-from-m$LARGE_N-82" 2>&1 | grep -v '^WARNING\|^Picked' | tail -n 3; } >>"$LOG_FILE" || true
    if ! wait_for_message B "$mls_b" "large-from-m$LARGE_N-82" 180; then
      local e_amy e_b
      e_amy=$(amy_m "$LARGE_N" marmot group show "$last" 2>/dev/null | jq -r '.epoch')
      e_b=$(wn_b --json groups show "$mls_b" 2>/dev/null | jq -r '.result.mls.epoch // empty')
      # Whether B and amy forked: B reads a later message from A, or not.
      amy_json marmot message send "$gid" "large-after-82" >/dev/null 2>&1 || true
      local a_after=no m_again=no a_reads_m=no
      # Whether amy (A) reads the member's message: if not, the member forked on amy's side.
      amy_json marmot await message "$gid" --match "large-from-m$LARGE_N-82" --timeout 30 >/dev/null 2>&1 && a_reads_m=yes
      wait_for_message B "$mls_b" "large-after-82" 60 && a_after=yes
      # And whether the member's own second message, sent now it has caught up, gets through.
      amy_m "$LARGE_N" marmot message send "$last" "large-again-m$LARGE_N-82" >/dev/null 2>&1 || true
      wait_for_message B "$mls_b" "large-again-m$LARGE_N-82" 60 && m_again=yes
      # Another member: whether it reads A's message and is read in turn, and its epoch.
      local o=$(( LARGE_N - 1 )) o_reads=no a_reads_o=no b_reads_o=no e_o
      amy_m "$o" marmot await message "$last" --match "large-after-82" --timeout 60 >/dev/null 2>"$STATE_DIR/m$o-await.err" && o_reads=yes
      { printf 'test 82 M%s ingest while awaiting A:\n' "$o"; grep -a "ingest" "$STATE_DIR/m$o-await.err" | sort | uniq -c; } >>"$LOG_FILE" 2>/dev/null
      e_o=$(amy_m "$o" marmot group show "$last" 2>/dev/null | jq -r '.epoch')
      amy_m "$o" marmot message send "$last" "large-from-m$o-82" >/dev/null 2>&1 || true
      amy_json marmot await message "$gid" --match "large-from-m$o-82" --timeout 30 >/dev/null 2>&1 && a_reads_o=yes
      wait_for_message B "$mls_b" "large-from-m$o-82" 60 && b_reads_o=yes
      printf 'test 82 diag: A epoch %s; M%s epoch %s reads A %s, A reads it %s, B reads it %s\n' \
        "$(amy_json marmot group show "$gid" 2>/dev/null | jq -r .epoch)" "$o" "$e_o" "$o_reads" "$a_reads_o" "$b_reads_o" >>"$LOG_FILE"
      why="${why:+$why; }[M$o at $e_o: reads A $o_reads, read by A $a_reads_o, by B $b_reads_o] B never read the last member's message (member $LARGE_N at amy epoch $e_amy, B at MDK epoch ${e_b:-?}; B reads A's next message: $a_after; the member's next one: $m_again; A reads the member's: $a_reads_m)"
      grep -a -i "error\|fail\|unable\|epoch" "$B_DIR/logs/"*.log 2>/dev/null | tail -n 30 >>"$LOG_FILE" || true
    fi
  fi
  # And B, last: amy reads wn in the group amy founded alone.
  if [[ -z "$why" ]]; then
    wn_b messages send "$mls_b" "large-from-wn-82" >>"$LOG_FILE" 2>&1 || why="wn send failed"
    amy_json marmot await message "$gid" --match "large-from-wn-82" --timeout 90 >/dev/null || why="${why:+$why; }amy never read B's message in the large group"
  fi
  [[ -z "$why" ]] && record_result "$id" pass "wn founded with one and added the other $(( LARGE_N - 1 ))${split_note:- in two Commits}, all $LARGE_N joined; amy founded alone, added $((LARGE_N + 1)) in one Commit, and amy and B read each other in a $((LARGE_N + 2))-member group" \
    || record_result "$id" fail "$why$split_note"
}

test_100_invite_split_by_relay_limit() {
  banner "Test 100 — wn invites $LARGE_N to a group whose relay takes $LARGE_LIMIT bytes"
  local id="100 invite split by relay limit"
  _large_accounts || { record_result "$id" fail "could not make the $LARGE_N amy accounts"; return; }
  local rl_port=$(( RELAY_PORT + 5 )) rl
  rl="ws://$RELAY_HOST:$rl_port"
  local rl_home="$STATE_DIR/relay-large"
  mkdir -p "$rl_home/home" "$rl_home/logs"
  HOME="$rl_home/home" "$AMY_BIN" --account relay --secret-backend plaintext --json init >"$rl_home/logs/init.log" 2>&1 || true
  nohup env HOME="$rl_home/home" "$AMY_BIN" --account relay --secret-backend plaintext \
    serve --host "$RELAY_HOST" --port "$rl_port" --max-message-length "$LARGE_LIMIT" \
    >"$rl_home/logs/stdout.log" 2>"$rl_home/logs/stderr.log" &
  echo "$!" >"$rl_home/pid"
  local deadline=$(( $(date +%s) + 60 ))
  until curl -sSf -m 1 -H 'Accept: application/nostr+json' "http://$RELAY_HOST:$rl_port/" >/dev/null 2>&1; do
    [[ $(date +%s) -lt $deadline ]] || { record_result "$id" fail "the size-limited relay never came up"; _stop_large; return; }
    sleep 0.5
  done
  # A new group's relays are wnd's `--relay` (else the first discovery relay).
  local L_DIR="$STATE_DIR/L" L_SOCKET
  L_SOCKET="$(short_socket_path "$L_DIR/wnd.sock")"
  wn_l() { "$WN_BIN" --socket "$L_SOCKET" "$@"; }
  rm -rf "$L_DIR"   # one account per run: wn refuses to guess between two
  mkdir -p "$L_DIR/logs"; chmod 700 "$L_DIR"
  nohup "$WND_BIN" --data-dir "$L_DIR" --logs-dir "$L_DIR/logs" --socket "$L_SOCKET" --secret-store file \
    --relay "$rl" --discovery-relays "$RELAY_URL" --default-account-relays "$rl" \
    >"$L_DIR/logs/stdout.log" 2>"$L_DIR/logs/stderr.log" &
  echo "$!" >"$L_DIR/pid"
  deadline=$(( $(date +%s) + 30 ))
  until [[ -S "$L_SOCKET" ]] && wn_l whoami >/dev/null 2>&1; do
    [[ $(date +%s) -lt $deadline ]] || { record_result "$id" fail "wnd L never came up"; _stop_large; return; }
    sleep 1
  done
  wn_l create-identity >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn create-identity on L failed"; _stop_large; return; }
  local i pids=()
  for (( i = 1; i <= LARGE_N; i++ )); do
    amy_m "$i" marmot key-package publish >/dev/null 2>&1 &
    pids+=("$!")
    (( i % 5 == 0 )) && { wait "${pids[@]}"; pids=(); }
  done
  [[ ${#pids[@]} -gt 0 ]] && wait "${pids[@]}"
  local out mls_gid t0
  out=$(wn_l --json groups create "Interop-Split-100" 2>>"$LOG_FILE") || { record_result "$id" fail "wn groups create on L failed"; _stop_large; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  t0=$(date +%s)
  # shellcheck disable=SC2046
  out=$(wn_l --json groups add-members "$mls_gid" $(_large_npubs) 2>>"$LOG_FILE")
  local rc=$? code
  code=$(printf '%s' "$out" | jq -r '.error.code // empty' 2>/dev/null)
  # Cell D: wn founded this chat on 0x0020, which the classical amy accounts cannot join
  # (tests-matrix.sh): every outcome reads incompatible_key_package and nothing is sent. The split
  # itself runs in the cells where both sides share a suite.
  if mx_wn_chat_excludes_amy; then
    local refused
    _stop_large
    refused=$(printf '%s' "$out" | jq -r '[(.result // .).member_outcomes[]? | select(.status == "incompatible_key_package")] | length' 2>/dev/null)
    printf 'L add-members: %s\n' "$out" >>"$LOG_FILE"
    if [[ "$refused" == "$LARGE_N" ]]; then record_result "$id" pass "expected refusal: wn's add-members reads incompatible_key_package for all $LARGE_N amy accounts (wn founded the chat on 0x0020 without them, they run 0x0001), nothing sent"
    else record_result "$id" fail "wn refused ${refused:-0} of the $LARGE_N amy accounts as incompatible_key_package (rc $rc)"; fi
    return
  fi
  if [[ $rc -ne 0 && "$code" == event_too_large ]]; then
    _stop_large
    record_result "$id" gap "wn add-members of $LARGE_N on a $LARGE_LIMIT-byte relay: event_too_large ($(printf '%s' "$out" | jq -r '.error.message')). wn's CLI never runs MDK's durable invite plan (invite_members_with_plan is reached only from the app bindings); amy has no size split either"
    return
  fi
  [[ $rc -eq 0 ]] || { printf 'L add-members: %s\n' "$out" >>"$LOG_FILE"; record_result "$id" fail "wn add-members failed: ${code:-rc $rc}"; _stop_large; return; }
  local commits n445 biggest
  commits=$(amy_a fetch --relay "$rl" --kind 445 --since "$t0" --limit 500 --timeout 10 2>/dev/null | jq -c '.events // []')
  n445=$(printf '%s' "$commits" | jq -r 'length')
  biggest=$(printf '%s' "$commits" | jq -r 'map(tojson | length) | max // 0')
  _stop_large
  if [[ "${n445:-0}" -ge 2 && "${biggest:-0}" -le "$LARGE_LIMIT" ]]; then
    record_result "$id" pass "wn split the invite into $n445 Commits, the largest $biggest bytes"
  else
    record_result "$id" fail "wn's invite went through as ${n445:-0} Commit(s), the largest ${biggest:-0} bytes"
  fi
}

_stop_large() {
  local f pid
  for f in "$STATE_DIR/L/pid" "$STATE_DIR/relay-large/pid"; do
    pid=$(cat "$f" 2>/dev/null || true)
    [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 1; kill -9 "$pid" 2>/dev/null; }
    rm -f "$f"
  done
}

# ---------------------------------------------------------------------------
# Test 88: the lifetime of a ratchet tree blob amy uploaded for a Welcome sent
# by reference ("Availability and lifetime"): a host that lost it gets the same
# bytes again, and after the delivery's 30 days amy deletes it from the host
# with the blob's own ephemeral key (the test Blossom store refuses a DELETE
# from any other key). `--now` judges the deadline 31 days on.
# ---------------------------------------------------------------------------
test_88_tree_blob_reupload_and_delete() {
  banner "Test 88 — amy re-uploads a lost tree blob and deletes it after 30 days"
  local id="88 tree blob lifetime"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi
  local caps
  caps=$(amy_json marmot key-package check "$B_NPUB" 2>/dev/null || true)
  if ! printf '%s' "$caps" | jq -e '(.mls_extensions // []) | index("0xf2e1")' >/dev/null 2>&1; then
    record_result "$id" gap "this MDK's KeyPackages do not advertise 0xf2e1"; return
  fi
  local out gid mls_gid b_ignore b_gid
  out=$(amy_json marmot group create --name "Interop-88") || { record_result "$id" fail "create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id'); mls_gid=$(printf '%s' "$out" | jq -r '.mls_group_id')
  amy_json marmot media set-policy "$gid" "$BLOSSOM_URL/" >/dev/null || { record_result "$id" fail "could not set the media policy"; return; }
  b_ignore=$(snapshot_invites B)
  AMY_MARMOT_TREE_REFERENCE=always amy_json marmot group add "$gid" "$B_NPUB" >>"$LOG_FILE" || { record_result "$id" fail "amy group add failed"; return; }
  local listing sha until
  listing=$(amy_json marmot tree-blobs list) || { record_result "$id" fail "amy tree-blobs list failed"; return; }
  printf 'tree blobs: %s\n' "$listing" >>"$LOG_FILE"
  sha=$(printf '%s' "$listing" | jq -r --arg r "$BLOSSOM_URL" '[.blobs[] | select(.roots | index($r))] | last | .sha256 // empty')
  until=$(printf '%s' "$listing" | jq -r --arg s "$sha" '.blobs[] | select(.sha256 == $s) | .available_until // empty')
  [[ -n "$sha" && -f "$STATE_DIR/blossom/blobs/$sha" ]] || { record_result "$id" fail "amy kept no record of a blob stored on $BLOSSOM_URL"; return; }
  local now; now=$(date +%s)
  [[ -n "$until" ]] && (( until > now + 29 * 86400 && until <= now + 30 * 86400 + 60 )) \
    || { record_result "$id" fail "the blob's deadline $until is not its delivery's 30 days"; return; }
  local b_note=""
  if b_gid=$(wait_for_invite B 90 "$b_ignore"); then
    wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  elif wn_holds_external_trees; then
    b_note="; B holds the Welcome for consent (MDK #4325)"
  else
    record_result "$id" fail "B never received the Welcome"; return
  fi

  # The host loses it; a maintenance pass stores the identical bytes again.
  rm -f "$STATE_DIR/blossom/blobs/$sha"
  out=$(amy_json marmot tree-blobs maintain) || { record_result "$id" fail "amy tree-blobs maintain failed"; return; }
  printf 'maintain: %s\n' "$out" >>"$LOG_FILE"
  printf '%s' "$out" | jq -e --arg s "$sha" 'any(.reuploaded[]; .sha256 == $s)' >/dev/null \
    && [[ -f "$STATE_DIR/blossom/blobs/$sha" ]] \
    && [[ "$(sha256sum "$STATE_DIR/blossom/blobs/$sha" | cut -d' ' -f1)" == "$sha" ]] \
    || { record_result "$id" fail "the lost blob was not uploaded again byte for byte"; return; }
  # Still inside its 30 days: nothing is deleted (not even because B joined).
  out=$(amy_json marmot tree-blobs maintain --now $(( now + 29 * 86400 ))) || { record_result "$id" fail "maintain at day 29 failed"; return; }
  [[ -f "$STATE_DIR/blossom/blobs/$sha" ]] || { record_result "$id" fail "the blob was deleted before its deadline"; return; }
  # Past it: deleted from the host with the blob's own key.
  out=$(amy_json marmot tree-blobs maintain --now $(( now + 31 * 86400 ))) || { record_result "$id" fail "maintain at day 31 failed"; return; }
  printf 'maintain +31d: %s\n' "$out" >>"$LOG_FILE"
  printf '%s' "$out" | jq -e --arg s "$sha" '.deleted | index($s)' >/dev/null \
    && [[ ! -f "$STATE_DIR/blossom/blobs/$sha" ]] \
    || { record_result "$id" fail "the blob was not deleted after its 30 days ($(grep -c delete_refused "$STATE_DIR/blossom/stdout.log" 2>/dev/null) refused deletes)"; return; }
  amy_json marmot tree-blobs list | jq -e --arg s "$sha" '[.blobs[] | select(.sha256 == $s)] | length == 0' >/dev/null \
    || { record_result "$id" fail "amy still lists the deleted blob"; return; }
  record_result "$id" pass "re-uploaded after loss, kept at day 29, deleted at day 31 with its own key$b_note"
}

# ---------------------------------------------------------------------------
# Tests 87 and 89: features amy has and wn cannot be driven to, recorded as
# gaps with what upstream would need. Each first checks that the counterpart
# still lacks the switch, so the gap is re-examined when it gains one.
# ---------------------------------------------------------------------------
test_87_push_gossip_gap() {
  banner "Test 87 — push notifications (MIP-05 v1, push v2): counterpart gap"
  local id="87 push tokens"
  local help; help=$("$WN_BIN" --help 2>&1; "$WN_BIN" notifications --help 2>&1)
  if printf '%s' "$help" | grep -qiE 'push|register.*token|token'; then
    record_result "$id" fail "wn now names a push/token verb; write the interop test (help: $(printf '%s' "$help" | grep -iE 'push|token' | head -n 3 | tr '\n' ' '))"; return
  fi
  record_result "$id" gap "wn has no verb to register a push token (MDK's runtime has upsert_push_registration[_v2], the CLI exposes none; 'notifications subscribe' is deprecated), so neither 447/448/449 gossip nor a 446 trigger can be driven from wn; push v2 also needs X-Wing token encryption (0xf2e3)"
}

test_89_group_image_gap() {
  banner "Test 89 — encrypted group image: counterpart gap"
  local id="89 group image"
  local help; help=$("$WND_BIN" --help 2>&1)
  if printf '%s' "$help" | grep -qiE 'image|media-server|blossom'; then
    record_result "$id" fail "wnd now has an image/media flag; write the interop test (help: $(printf '%s' "$help" | grep -iE 'image|media|blossom' | head -n 3 | tr '\n' ' '))"; return
  fi
  record_result "$id" gap "wn groups set-image uploads to, and MDK fetches group images from, only the deployment's group_image_endpoint (White Noise pins a public media server) and wnd has no flag to point it at a local Blossom store"
}

# ---------------------------------------------------------------------------
# Test 101: the name a wn user picks is the name amy reads. MDK's
# create-identity publishes a kind 0 with a generated pseudonym in BOTH name
# and display_name ("Cosmic Caribou"); `wn profile update --name X` alone keeps
# that display_name, and NIP-24 clients (amy, Amethyst) show display_name
# first. That was the "random name" the desktop app showed for wn's sender:
# the UI harnesses now set both. This checks what amy reads after each update.
# ---------------------------------------------------------------------------
test_101_wn_profile_name_reaches_amy() {
  banner "Test 101 — wn's chosen name, as amy reads it"
  local id="101 wn profile name reaches amy"
  local nm="Interop Name 101 $RANDOM" got shown
  wn_b profile update --name "$nm-only" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn profile update --name failed"; return; }
  sleep 2
  got=$(amy_a profile show "$B_NPUB" --refresh 2>/dev/null)
  shown=$(printf '%s' "$got" | jq -r '.metadata.display_name // .display_name // empty')
  info "after --name only: name=$(printf '%s' "$got" | jq -r '.metadata.name // .name // empty') display_name=$shown"
  wn_b profile update --name "$nm" --display-name "$nm" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn profile update failed"; return; }
  local deadline=$(( $(date +%s) + 30 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    got=$(amy_a profile show "$B_NPUB" --refresh 2>/dev/null)
    [[ "$(printf '%s' "$got" | jq -r '.metadata.display_name // .display_name // empty')" == "$nm" ]] && break
    sleep 2
  done
  if [[ "$(printf '%s' "$got" | jq -r '.metadata.display_name // .display_name // empty')" == "$nm" \
     && "$(printf '%s' "$got" | jq -r '.metadata.name // .name // empty')" == "$nm" ]]; then
    record_result "$id" pass "amy reads wn's name and display_name; a --name-only update had left display_name '$shown'"
  else
    record_result "$id" fail "amy reads $(printf '%s' "$got" | jq -c '.metadata // .' | head -c 300)"
  fi
}

# ---------------------------------------------------------------------------
# 149-153 helpers
# ---------------------------------------------------------------------------

# wn's kind-1210 rows in group $1 (mls id) as compact JSON {system_type, actor, subject, name}.
wn_system_rows() {
  wn_b_json messages list "$1" --limit 100 2>/dev/null | jq_list messages \
    | jq -c 'select(.kind == 1210) | (.plaintext | fromjson? // {}) | {system_type, actor: (.data.actor // null), subject: (.data.subject // null), name: (.data.name // null)}' 2>/dev/null
}

# amy's kind-1210 rows with the name a rename carries: {system_type, actor, name}.
amy_rename_rows() {
  amy_a marmot message list "$1" --limit 0 2>/dev/null | jq_list messages \
    | jq -c 'select(.kind == 1210) | (.content | fromjson? // {}) | select(.system_type == "group_renamed") | {system_type, actor: (.data.actor // null), name: (.data.name // null)}' 2>/dev/null
}

# amy's tally of poll $2 in group $1 as compact JSON {"0":n,"1":n,…}.
amy_poll_tally() {
  amy_a marmot message list "$1" --limit 0 2>/dev/null | jq_list messages \
    | jq -c --arg p "$2" 'select(.event_id == $p) | .poll.tally' 2>/dev/null | tail -n 1
}

# wn's CLI (MDK 0.24 wn-cli) has no poll verb and prints no tally: its `messages list --json`
# leaves MDK's PollProjection out and folds the 1018s away. So the voter here is a second amy
# account, V, and wn stays in each group as an MDK member that must keep reading it.
amy_v() { HOME="$STATE_DIR/M/V" "$AMY_BIN" --account v --secret-backend plaintext --json "$@"; }

# Make V once (relay lists and a KeyPackage on the harness relay); sets V_NPUB / V_HEX.
r6_voter() {
  if [[ -z "${V_NPUB:-}" ]]; then
    mkdir -p "$STATE_DIR/M/V"
    local out
    out=$(amy_v init 2>>"$LOG_FILE") || return 1
    V_NPUB=$(printf '%s' "$out" | jq -r '.npub'); V_HEX=$(printf '%s' "$out" | jq -r '.pubkey // .hex // empty')
    amy_v relay add "$RELAY_URL" >/dev/null 2>&1
    amy_v relay publish-lists >/dev/null 2>&1
    amy_v marmot key-package publish >/dev/null 2>&1 || return 1
  fi
}

# Wait until A and V both hold tally $3 for poll $2 in group $1 ($4 s). Sets R6_TALLY_SEEN.
wait_both_tallies() {
  local deadline=$(( $(date +%s) + ${4:-60} )) a v
  while [[ $(date +%s) -lt $deadline ]]; do
    a=$(amy_poll_tally "$1" "$2")
    v=$(amy_v marmot message list "$1" --limit 0 2>/dev/null | jq_list messages \
          | jq -c --arg p "$2" 'select(.event_id == $p) | .poll.tally' 2>/dev/null | tail -n 1)
    if [[ "$(jq -cS . <<<"${a:-null}")" == "$(jq -cS . <<<"$3")" && "$(jq -cS . <<<"${v:-null}")" == "$(jq -cS . <<<"$3")" ]]; then
      R6_TALLY_SEEN="A=$a V=$v"; return 0
    fi
    sleep 3
  done
  R6_TALLY_SEEN="A=${a:-<none>} V=${v:-<none>}, wanted $3"
  printf 'wait_both_tallies: %s\n' "$R6_TALLY_SEEN" >>"$LOG_FILE"
  return 1
}

# wn (B) still reads the group $2 (mls) after the votes, and amy (gid $1) reads wn: text both ways.
r6_wn_still_reads() {
  amy_json marmot message send "$1" "$3 amy after the votes" >/dev/null || return 1
  wait_for_message B "$2" "$3 amy after the votes" 90 || return 1
  wn_b messages send "$2" "$3 wn after the votes" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$1" --match "$3 wn after the votes" --timeout 90 >/dev/null
}

# amy founds group $1 with B as a member (and V too with $2 = with-voter); sets R6_GID / R6_MLS.
r6_group_with_b() {
  local out b_gid
  out=$(amy_json marmot group create --name "$1") || return 1
  R6_GID=$(printf '%s' "$out" | jq -r '.group_id'); R6_MLS=$(printf '%s' "$out" | jq -r '.mls_group_id')
  amy_json marmot group add "$R6_GID" "$B_NPUB" >/dev/null || return 1
  b_gid=$(wait_for_invite B 60) || return 1
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  wn_group_field_becomes "$R6_MLS" '.group.group_id // empty' "$R6_MLS" 120 || return 1
  if [[ "${2:-}" == with-voter ]]; then
    r6_voter || return 1
    amy_json marmot group add "$R6_GID" "$V_NPUB" >/dev/null || return 1
    [[ "$(amy_v marmot await group --name "$1" --timeout 90 2>/dev/null | jq -r '.group_id // empty')" == "$R6_GID" ]] || return 1
  fi
}

# ---------------------------------------------------------------------------
# Test 149: a vote changed and then withdrawn (audit M3, M6). wn's CLI can't vote, so amy votes;
# wn's PollProjection is MDK's own tally (`effective_poll_votes`), read from `messages list`.
# ---------------------------------------------------------------------------
test_149_poll_change_and_withdraw_amy_to_wn() {
  banner "Test 149 — a member votes, changes the vote, withdraws, votes again; every tally follows"
  local id="149 poll change+withdraw"
  r6_group_with_b "Interop-149" with-voter || { record_result "$id" fail "amy could not found a group with wn and V"; return; }
  local poll
  poll=$(amy_json marmot message poll "$R6_GID" "149 lunch?" "tacos" "ramen" | jq -r '.inner_event_id // empty')
  [[ -n "$poll" ]] || { record_result "$id" fail "amy poll failed"; return; }
  wait_both_tallies "$R6_GID" "$poll" '{"0":0,"1":0}' 90 || { record_result "$id" fail "the new poll: $R6_TALLY_SEEN"; return; }

  amy_v marmot message vote "$R6_GID" "$poll" 0 >/dev/null || { record_result "$id" fail "V's vote 0 failed"; return; }
  amy_json marmot message vote "$R6_GID" "$poll" 0 >/dev/null || { record_result "$id" fail "A's vote 0 failed"; return; }
  wait_both_tallies "$R6_GID" "$poll" '{"0":2,"1":0}' || { record_result "$id" fail "after two votes for tacos: $R6_TALLY_SEEN"; return; }
  # Changed within the same second as the vote: only the revision tag can rank it above.
  amy_v marmot message vote "$R6_GID" "$poll" 1 >/dev/null || { record_result "$id" fail "V's change to 1 failed"; return; }
  wait_both_tallies "$R6_GID" "$poll" '{"0":1,"1":1}' || { record_result "$id" fail "after V changed to ramen: $R6_TALLY_SEEN"; return; }

  local w
  w=$(amy_v marmot message withdraw "$R6_GID" "$poll") || { record_result "$id" fail "V's withdraw failed"; return; }
  [[ "$(printf '%s' "$w" | jq -r '.revision // 0')" -ge 1 ]] || { record_result "$id" fail "the withdrawal has no positive revision: $w"; return; }
  wait_both_tallies "$R6_GID" "$poll" '{"0":1,"1":0}' || { record_result "$id" fail "after V withdrew: $R6_TALLY_SEEN"; return; }

  amy_v marmot message vote "$R6_GID" "$poll" 1 >/dev/null || { record_result "$id" fail "V's vote after the withdrawal failed"; return; }
  wait_both_tallies "$R6_GID" "$poll" '{"0":1,"1":1}' || { record_result "$id" fail "a vote after the withdrawal: $R6_TALLY_SEEN"; return; }
  r6_wn_still_reads "$R6_GID" "$R6_MLS" "149" || { record_result "$id" fail "wn stopped reading the group after the votes"; return; }
  record_result "$id" pass "vote, change, withdraw (revision $(printf '%s' "$w" | jq -r .revision)), vote again: $R6_TALLY_SEEN; wn still reads it (wn-cli prints no tally)"
  save_state GROUP_149 "$R6_GID"; save_state GROUP_149_MLS "$R6_MLS"
}

# ---------------------------------------------------------------------------
# Test 150: once a poll closes, amy refuses a withdrawal and a vote (audit M3: the app's dialog
# "This vote can't be withdrawn"), nothing goes out, and wn's tally keeps the last vote.
# ---------------------------------------------------------------------------
test_150_closed_poll_refuses_withdraw() {
  banner "Test 150 — a closed poll: amy refuses to withdraw or vote; the last vote stands"
  local id="150 closed poll refuses withdraw"
  local gid mls
  gid=$(load_state GROUP_149 || true); mls=$(load_state GROUP_149_MLS || true)
  if [[ -z "$gid" || -z "$mls" ]]; then
    r6_group_with_b "Interop-150" with-voter || { record_result "$id" fail "amy could not found a group with wn and V"; return; }
    gid="$R6_GID"; mls="$R6_MLS"
  fi
  local ends=$(( $(date +%s) + 25 )) poll
  poll=$(amy_json marmot message poll "$gid" "150 closes soon?" "yes" "no" --ends-at "$ends" | jq -r '.inner_event_id // empty')
  [[ -n "$poll" ]] || { record_result "$id" fail "amy poll with --ends-at failed"; return; }
  amy_v marmot message vote "$gid" "$poll" 0 >/dev/null || { record_result "$id" fail "V's vote before the deadline failed"; return; }
  wait_both_tallies "$gid" "$poll" '{"0":1,"1":0}' 20 || { record_result "$id" fail "before the deadline: $R6_TALLY_SEEN"; return; }
  while [[ $(date +%s) -le $(( ends + 1 )) ]]; do sleep 1; done

  local before after out rc
  before=$(amy_v marmot message list "$gid" --limit 0 2>/dev/null | jq_list messages | jq -s 'map(select(.kind == 1018)) | length')
  # amy's --json errors go to stderr as {"error": code, "detail": …}.
  out=$(amy_v marmot message withdraw "$gid" "$poll" 2>&1 >/dev/null); rc=$?
  printf 'test 150 withdraw after close: rc=%s %s\n' "$rc" "$out" >>"$LOG_FILE"
  if [[ $rc -eq 0 || "$out" != *poll_closed* ]]; then
    record_result "$id" fail "amy did not refuse the withdrawal as poll_closed: rc=$rc $out"; return
  fi
  out=$(amy_v marmot message vote "$gid" "$poll" 1 2>&1); rc=$?
  [[ $rc -ne 0 ]] || { record_result "$id" fail "amy voted on a closed poll: $out"; return; }
  after=$(amy_v marmot message list "$gid" --limit 0 2>/dev/null | jq_list messages | jq -s 'map(select(.kind == 1018)) | length')
  [[ "$before" == "$after" ]] || { record_result "$id" fail "a response went out after the deadline ($before -> $after)"; return; }
  sleep 5
  wait_both_tallies "$gid" "$poll" '{"0":1,"1":0}' 20 || { record_result "$id" fail "after the deadline: $R6_TALLY_SEEN"; return; }
  local open
  open=$(amy_a marmot message list "$gid" --limit 0 2>/dev/null | jq_list messages | jq -r --arg p "$poll" 'select(.event_id == $p) | .poll.open')
  [[ "$open" == "false" ]] || { record_result "$id" fail "amy still reads the poll as open: $open"; return; }
  r6_wn_still_reads "$gid" "$mls" "150" || { record_result "$id" fail "wn stopped reading the group"; return; }
  record_result "$id" pass "withdraw (poll_closed) and vote refused after ends_at, nothing sent; $R6_TALLY_SEEN"
}

# ---------------------------------------------------------------------------
# Test 151: removing the group name, both ways (audit M2; the app's "X removed the group name").
# The rename row carries an empty name, and nobody keeps the old one.
# ---------------------------------------------------------------------------
test_151_group_name_removed_both_ways() {
  banner "Test 151 — the group name removed by wn, then by amy"
  local id="151 group name removed"
  r6_group_with_b "Interop-151" || { record_result "$id" fail "amy could not found a group with wn"; return; }
  amy_json marmot group promote "$R6_GID" "$B_NPUB" >/dev/null || { record_result "$id" fail "amy promote failed"; return; }
  sleep 5
  # (a) wn clears it.
  wn_b groups update "$R6_MLS" --name "" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn groups update --name '' failed"; return; }
  local deadline=$(( $(date +%s) + 90 )) rows="" name="x"
  while [[ $(date +%s) -lt $deadline ]]; do
    rows=$(amy_rename_rows "$R6_GID")
    name=$(amy_json marmot group show "$R6_GID" 2>/dev/null | jq -r '.name // ""')
    printf '%s' "$rows" | jq -e --arg a "$B_HEX" 'select(.actor == $a and ((.name // "") == ""))' >/dev/null 2>&1 && [[ -z "$name" ]] && break
    sleep 3
  done
  if ! printf '%s' "$rows" | jq -e --arg a "$B_HEX" 'select(.actor == $a and ((.name // "") == ""))' >/dev/null 2>&1; then
    record_result "$id" fail "amy has no group_renamed row by B with an empty name: $(tr '\n' ' ' <<<"$rows")"; return
  fi
  [[ -z "$name" ]] || { record_result "$id" fail "amy still names the group '$name' after wn removed the name"; return; }

  # (b) amy names it, then clears it; wn reads an empty name and a row by A.
  amy_json marmot group rename "$R6_GID" "Interop-151-back" >/dev/null || { record_result "$id" fail "amy rename failed"; return; }
  wn_group_field_becomes "$R6_MLS" '.group.profile.name // empty' "Interop-151-back" 90 || { record_result "$id" fail "wn never read amy's rename"; return; }
  amy_json marmot group rename "$R6_GID" "" >/dev/null || { record_result "$id" fail "amy rename to '' failed"; return; }
  wn_group_field_becomes "$R6_MLS" '.group.profile.name // ""' "" 90 || { record_result "$id" fail "wn still names the group after amy removed the name"; return; }
  local wrows
  deadline=$(( $(date +%s) + 60 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    wrows=$(wn_system_rows "$R6_MLS")
    printf '%s' "$wrows" | jq -e --arg a "$A_HEX" 'select(.system_type == "group_renamed" and .actor == $a and ((.name // "") == ""))' >/dev/null 2>&1 && break
    sleep 3
  done
  if ! printf '%s' "$wrows" | jq -e --arg a "$A_HEX" 'select(.system_type == "group_renamed" and .actor == $a and ((.name // "") == ""))' >/dev/null 2>&1; then
    record_result "$id" fail "wn has no group_renamed row by A with an empty name: $(tr '\n' ' ' <<<"$wrows")"; return
  fi
  record_result "$id" pass "an empty-name group_renamed row both ways, and no stale name"
}

# ---------------------------------------------------------------------------
# Test 152: the creator's own rows for the members it adds, the first one included
# (marmot-kmp 289d684: the first Add on a one-member group, the founding Add, used to get none,
# because the first sync recorded the baseline after it). A joiner's baseline starts at its
# Welcome, on MDK as on amy, so wn has no row for its own arrival: not checked here.
# ---------------------------------------------------------------------------
test_152_creator_rows_for_first_member() {
  banner "Test 152 — amy creates a group, adds B then C: a member_added row for each"
  local id="152 creator's first member_added row"
  local out gid c_gid c_ignore
  out=$(amy_json marmot group create --name "Interop-152") || { record_result "$id" fail "amy group create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  amy_json marmot group add "$gid" "$B_NPUB" >/dev/null || { record_result "$id" fail "amy add B failed"; return; }
  c_ignore=$(snapshot_invites C)
  amy_json marmot group add "$gid" "$C_NPUB" >/dev/null || { record_result "$id" fail "amy add C failed"; return; }
  c_gid=$(wait_for_invite C 60 "$c_ignore") || true
  sleep 2
  local rows
  rows=$(amy_system_rows "$gid")
  printf 'test 152 amy rows: %s\n' "$(tr '\n' ' ' <<<"$rows")" >>"$LOG_FILE"
  local has_b has_c
  has_b=$(printf '%s' "$rows" | jq -s --arg s "$B_HEX" --arg a "$A_HEX" 'map(select(.system_type == "member_added" and .subject == $s and .actor == $a)) | length')
  has_c=$(printf '%s' "$rows" | jq -s --arg s "$C_HEX" --arg a "$A_HEX" 'map(select(.system_type == "member_added" and .subject == $s and .actor == $a)) | length')
  if [[ "$has_b" == 1 && "$has_c" == 1 ]]; then
    record_result "$id" pass "one member_added row by A for B (the founding Add) and one for C"
  else
    record_result "$id" fail "member_added rows by A: B=$has_b C=$has_c (want 1 and 1): $(tr '\n' ' ' <<<"$rows")"
  fi
}

# ---------------------------------------------------------------------------
# Test 153: the sender after a commit (audit M5: the committer was read after the commit was
# merged). wn commits (a rename, then an add); every message after it keeps its own author on
# amy, and amy's message after amy's own commit keeps A on wn.
# ---------------------------------------------------------------------------
test_153_sender_after_commits() {
  banner "Test 153 — who wrote each message after wn's and amy's commits"
  local id="153 sender after commit"
  r6_group_with_b "Interop-153" || { record_result "$id" fail "amy could not found a group with wn"; return; }
  amy_json marmot group promote "$R6_GID" "$B_NPUB" >/dev/null || { record_result "$id" fail "amy promote failed"; return; }
  sleep 5
  wn_b groups rename "$R6_MLS" "Interop-153-by-wn" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await rename "$R6_GID" --name "Interop-153-by-wn" --timeout 120 >/dev/null || { record_result "$id" fail "amy never applied wn's rename"; return; }
  wn_b messages send "$R6_MLS" "153 B after B's rename" >>"$LOG_FILE" 2>&1 || true
  local c_ignore c_gid
  c_ignore=$(snapshot_invites C)
  wn_b groups add-members "$R6_MLS" "$C_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn add-members C failed"; return; }
  c_gid=$(wait_for_invite C 60 "$c_ignore") || { record_result "$id" fail "C never got the Welcome"; return; }
  wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1 || true
  sleep 3
  wn_c messages send "$R6_MLS" "153 C after B's add" >>"$LOG_FILE" 2>&1 || true
  wn_b messages send "$R6_MLS" "153 B after B's add" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$R6_GID" --match "153 B after B's add" --timeout 90 >/dev/null || { record_result "$id" fail "amy never read B's message after the add"; return; }
  amy_json marmot await message "$R6_GID" --match "153 C after B's add" --timeout 60 >/dev/null || { record_result "$id" fail "amy never read C's message"; return; }

  local list why=""
  list=$(amy_a marmot message list "$R6_GID" --limit 0 2>/dev/null | jq_list messages)
  author_of() { printf '%s' "$list" | jq -r --arg t "$1" 'select(.content == $t) | .author' | tail -n 1; }
  [[ "$(author_of "153 B after B's rename")" == "$B_HEX" ]] || why="B's message after B's rename reads as $(author_of "153 B after B's rename")"
  [[ "$(author_of "153 C after B's add")" == "$C_HEX" ]] || why="${why:+$why; }C's message reads as $(author_of "153 C after B's add")"
  [[ "$(author_of "153 B after B's add")" == "$B_HEX" ]] || why="${why:+$why; }B's message after the add reads as $(author_of "153 B after B's add")"
  local rows
  rows=$(amy_system_rows "$R6_GID")
  printf '%s' "$rows" | jq -e --arg s "$C_HEX" --arg a "$B_HEX" 'select(.system_type == "member_added" and .subject == $s and .actor == $a)' >/dev/null 2>&1 \
    || why="${why:+$why; }amy's row for C's add is not by B: $(tr '\n' ' ' <<<"$rows")"

  # amy commits (a rename), then speaks: wn must read A as the sender.
  amy_json marmot group rename "$R6_GID" "Interop-153-by-amy" >/dev/null || why="${why:+$why; }amy rename failed"
  amy_json marmot message send "$R6_GID" "153 A after A's rename" >/dev/null || why="${why:+$why; }amy send failed"
  if wait_for_message B "$R6_MLS" "153 A after A's rename" 90; then
    local sender
    sender=$(wn_b_json messages list "$R6_MLS" --limit 100 2>/dev/null | jq_list messages \
               | jq -r --arg t "153 A after A's rename" 'select(.plaintext == $t) | .from' | tail -n 1)
    [[ "$sender" == "$A_HEX" ]] || why="${why:+$why; }wn reads amy's message as from ${sender:-<none>}"
  else
    why="${why:+$why; }wn never read amy's message after amy's rename"
  fi
  if [[ -z "$why" ]]; then record_result "$id" pass "authors kept after wn's rename and add and after amy's rename"; else record_result "$id" fail "$why"; fi
}
