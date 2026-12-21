# shellcheck shell=bash
#
# tests-pq.sh — tests 90-94 (90-99 are reserved for post-quantum features).
# Focus: post-quantum Welcomes (`0x8014`, kind 442, `transports/nostr.md`
# "Post-quantum Welcome outer envelope"). A KeyPackage carrying a valid
# X-Wing wrap key MUST get its Welcome as kind 442 and never a downgraded
# kind 444; one without the entry still gets kind 444. Each test checks the
# Welcome kind actually used, not only that the join worked, so a silent
# downgrade fails. Against a pinned MDK without `0x8014` (v0.23.0) the
# kind 442 checks become the kind 444 fallback they must be.

# The `welcome_wrap_key` state amy reads off NPUB's KeyPackage: valid, absent or invalid.
pq_wrap_key_state() {
  amy_json marmot key-package check "$1" 2>/dev/null | jq -r '.welcome_wrap_key // empty' 2>/dev/null
}

# The ids of every kind 1059 gift wrap addressed to A on the harness relay, one per line.
pq_wraps_to_a() {
  amy_a fetch --relay "$RELAY_URL" --kind 1059 --tag "p=$A_HEX" --limit 0 --timeout 8 2>/dev/null \
    | jq -r '(.events // [])[] | .id' 2>/dev/null | sort -u
}

# The rumor kinds inside the wraps to A whose ids are not in the file $1, one per line.
pq_new_rumor_kinds_to_a() {
  local before="$1" wrap
  amy_a fetch --relay "$RELAY_URL" --kind 1059 --tag "p=$A_HEX" --limit 0 --timeout 8 2>/dev/null \
    | jq -c '(.events // [])[]' 2>/dev/null \
    | while IFS= read -r wrap; do
        grep -qx "$(printf '%s' "$wrap" | jq -r '.id')" "$before" && continue
        amy_a gift unwrap "$wrap" 2>/dev/null | jq -r '.event.kind // empty' 2>/dev/null
      done
}

test_90_keypackages_carry_wrap_keys() {
  banner "Test 90 — KeyPackages carry an X-Wing welcome wrap key (0x8014) both ways"
  local id="90 0x8014 wrap key in KeyPackages"
  local a_state b_state a_caps b_caps
  a_state=$(pq_wrap_key_state "$A_NPUB"); b_state=$(pq_wrap_key_state "$B_NPUB")
  a_caps=$(amy_json marmot key-package check "$A_NPUB" 2>/dev/null | jq -c '.app_components // []' 2>/dev/null)
  b_caps=$(amy_json marmot key-package check "$B_NPUB" 2>/dev/null | jq -c '.app_components // []' 2>/dev/null)
  printf 'test 90: amy wrap key %s caps %s; wn wrap key %s caps %s\n' "$a_state" "$a_caps" "$b_state" "$b_caps" >>"$LOG_FILE"
  [[ "$a_state" == valid ]] || { record_result "$id" fail "amy's own KeyPackage has wrap key '$a_state', not a valid one"; return; }
  printf '%s' "$a_caps" | jq -e 'index("0x8014")' >/dev/null 2>&1 || { record_result "$id" fail "amy's KeyPackage does not list 0x8014: $a_caps"; return; }
  case "$b_state" in
    valid)
      printf '%s' "$b_caps" | jq -e 'index("0x8014")' >/dev/null 2>&1 || { record_result "$id" fail "wn's KeyPackage carries a wrap key but its app_components tag omits 0x8014: $b_caps"; return; }
      record_result "$id" pass ;;
    absent) record_result "$id" gap "this MDK predates 0x8014: wn's KeyPackage carries none; amy's carries a valid one" ;;
    *) record_result "$id" fail "amy reads wn's wrap key as '$b_state'" ;;
  esac
}

test_91_pq_welcome_amy_to_wn() {
  banner "Test 91 — amy invites wn with a kind 442 post-quantum Welcome"
  local id="91 kind 442 Welcome amy->wn"
  local b_state expected out gid kinds b_ignore b_gid
  b_state=$(pq_wrap_key_state "$B_NPUB")
  expected=442; [[ "$b_state" == absent ]] && expected=444
  b_ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "Interop-91") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  out=$(amy_json marmot group add "$gid" "$B_NPUB") || { record_result "$id" fail "amy could not add B"; return; }
  printf 'test 91 amy group add: %s\n' "$out" >>"$LOG_FILE"
  kinds=$(printf '%s' "$out" | jq -c '[.results[]?.welcome_kinds[]?]')
  [[ "$kinds" == "[$expected]" ]] || { record_result "$id" fail "amy sent Welcome kinds $kinds to a KeyPackage whose wrap key is '$b_state' (want [$expected])"; return; }
  b_gid=$(wait_for_invite B 90 "$b_ignore") || { record_result "$id" fail "wn never received the kind $expected Welcome"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "91 from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$b_gid" "91 from amy" 90 || { record_result "$id" fail "wn joined but never read amy's message"; return; }
  wn_b messages send "$b_gid" "91 from wn" >/dev/null 2>&1 || warn "wn send returned nonzero"
  amy_json marmot await message "$gid" --match "91 from wn" --timeout 60 >/dev/null || { record_result "$id" fail "amy never read wn's reply"; return; }
  save_state GROUP_91 "$gid"; save_state GROUP_91_MLS "$b_gid"
  if [[ "$expected" == 444 ]]; then
    record_result "$id" pass "transitional: wn's KeyPackage has no 0x8014 at this MDK: amy sent kind 444, as it must, and the chat works"; return
  fi
  record_result "$id" pass
}

test_92_pq_welcome_wn_to_amy() {
  banner "Test 92 — wn invites amy with a kind 442 post-quantum Welcome"
  local id="92 kind 442 Welcome wn->amy"
  local before out mls_gid a_out a_gid kinds want=442
  # An MDK without 0x8014 (its own KeyPackages carry none) cannot seal a kind 442: it sends kind 444.
  [[ "$(pq_wrap_key_state "$B_NPUB")" == absent ]] && want=444
  before=$(mktemp); pq_wraps_to_a >"$before"
  out=$(wn_b --json groups create "Interop-92" "$A_NPUB" 2>>"$LOG_FILE") || { rm -f "$before"; record_result "$id" fail "wn groups create failed"; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  a_out=$(amy_json marmot await group --name "Interop-92" --timeout 90) || { rm -f "$before"; record_result "$id" fail "amy never joined"; return; }
  a_gid=$(printf '%s' "$a_out" | jq -r '.group_id')
  kinds=$(pq_new_rumor_kinds_to_a "$before" | sort | uniq | paste -sd, -)
  rm -f "$before"
  printf 'test 92: rumor kinds in the new wraps to A: %s\n' "$kinds" >>"$LOG_FILE"
  wn_b messages send "$mls_gid" "92 from wn" >/dev/null 2>&1 || warn "wn send returned nonzero"
  amy_json marmot await message "$a_gid" --match "92 from wn" --timeout 60 >/dev/null || { record_result "$id" fail "amy joined but never read wn's message"; return; }
  amy_json marmot message send "$a_gid" "92 from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls_gid" "92 from amy" 90 || { record_result "$id" fail "wn never read amy's reply"; return; }
  if [[ "$want" == 444 ]]; then
    [[ ",$kinds," == *,444,* ]] || { record_result "$id" fail "no new kind 444 Welcome wrap to amy on the relay (kinds: '$kinds')"; return; }
    record_result "$id" pass "transitional: wn has no 0x8014 at this MDK: it sent kind 444 and amy, whose KeyPackage carries a wrap key, still joined"; return
  fi
  case ",$kinds," in
    *,442,*) ;;
    *,444,*) record_result "$id" fail "wn delivered a kind 444 Welcome to amy's 0x8014 KeyPackage (kinds: $kinds)"; return ;;
    *) record_result "$id" fail "no new Welcome wrap to amy on the relay (kinds: '$kinds')"; return ;;
  esac
  # The KeyPackage the Welcome consumed is replaced by one with a fresh wrap key.
  local state
  state=$(pq_wrap_key_state "$A_NPUB")
  [[ "$state" == valid ]] || { record_result "$id" fail "amy's replacement KeyPackage has wrap key '$state'"; return; }
  record_result "$id" pass
}

test_93_pq_welcome_wn_adds_amy_existing() {
  banner "Test 93 — wn adds amy to an existing group: Commit, then a kind 442 Welcome"
  local id="93 kind 442 Welcome to an existing group wn->amy"
  local out mls_gid c_ignore c_gid before kinds a_out a_gid want=442
  [[ "$(pq_wrap_key_state "$B_NPUB")" == absent ]] && want=444
  out=$(wn_b --json groups create "Interop-93" "$C_NPUB" 2>>"$LOG_FILE") || { record_result "$id" fail "wn groups create failed"; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  # Cell D: wn founded this chat on 0x0020, which the classical amy cannot join (tests-matrix.sh).
  if mx_wn_chat_excludes_amy; then
    if mx_wn_add_refused wn_b amy_json "$A_NPUB" "$mls_gid" "Interop-93"; then record_result "$id" pass "$MX_NOTE"; else record_result "$id" fail "$MX_NOTE"; fi
    return
  fi
  before=$(mktemp); pq_wraps_to_a >"$before"
  wn_b groups add-members "$mls_gid" "$A_NPUB" >>"$LOG_FILE" 2>&1 || { rm -f "$before"; record_result "$id" fail "wn add-members failed"; return; }
  a_out=$(amy_json marmot await group --name "Interop-93" --timeout 90) || { rm -f "$before"; record_result "$id" fail "amy never joined"; return; }
  a_gid=$(printf '%s' "$a_out" | jq -r '.group_id')
  kinds=$(pq_new_rumor_kinds_to_a "$before" | sort | uniq | paste -sd, -)
  rm -f "$before"
  printf 'test 93: rumor kinds in the new wraps to A: %s\n' "$kinds" >>"$LOG_FILE"
  if [[ "$want" == 444 ]]; then
    [[ ",$kinds," == *,444,* ]] || { record_result "$id" fail "no new kind 444 Welcome wrap to amy (kinds: '$kinds')"; return; }
  else
    [[ ",$kinds," == *,442,* && ",$kinds," != *,444,* ]] || { record_result "$id" fail "the Welcome to amy was not kind 442 alone (kinds: '$kinds')"; return; }
  fi
  local n
  n=$(amy_json marmot group members "$a_gid" 2>/dev/null | jq '[.members[]?] | length' 2>/dev/null || echo 0)
  [[ "$n" == 3 ]] || { record_result "$id" fail "amy lists $n members, not 3"; return; }
  amy_json marmot message send "$a_gid" "93 from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls_gid" "93 from amy" 90 || { record_result "$id" fail "wn never read amy's message"; return; }
  [[ "$want" == 444 ]] && { record_result "$id" pass "transitional: wn has no 0x8014 at this MDK: it sent kind 444, and amy joined and talks"; return; }
  record_result "$id" pass
}

test_94_pq_welcomes_batched_amy_to_two() {
  banner "Test 94 — amy adds two wn accounts at once, each with its own kind 442 Welcome"
  local id="94 kind 442 Welcomes to two invitees amy->wn"
  local b_state c_state out gid kinds b_ignore c_ignore b_gid c_gid
  b_state=$(pq_wrap_key_state "$B_NPUB"); c_state=$(pq_wrap_key_state "$C_NPUB")
  if [[ "$b_state" != valid || "$c_state" != valid ]]; then
    record_result "$id" gap "this MDK predates 0x8014: wn's KeyPackages carry no valid wrap key (B '$b_state', C '$c_state')"; return
  fi
  b_ignore=$(snapshot_invites B); c_ignore=$(snapshot_invites C)
  out=$(amy_json marmot group create --name "Interop-94") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  out=$(amy_json marmot group add "$gid" "$B_NPUB" "$C_NPUB") || { record_result "$id" fail "amy could not add B and C"; return; }
  printf 'test 94 amy group add: %s\n' "$out" >>"$LOG_FILE"
  kinds=$(printf '%s' "$out" | jq -c '[.results[]?.welcome_kinds[]?]')
  [[ "$kinds" == "[442,442]" ]] || { record_result "$id" fail "amy sent Welcome kinds $kinds, not two kind 442"; return; }
  b_gid=$(wait_for_invite B 90 "$b_ignore") || { record_result "$id" fail "B never received its Welcome"; return; }
  c_gid=$(wait_for_invite C 90 "$c_ignore") || { record_result "$id" fail "C never received its Welcome"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "94 to both" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$b_gid" "94 to both" 90 || { record_result "$id" fail "B never read amy's message"; return; }
  wait_for_message C "$c_gid" "94 to both" 90 || { record_result "$id" fail "C never read amy's message"; return; }
  record_result "$id" pass
}
