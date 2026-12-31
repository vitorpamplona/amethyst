# shellcheck shell=bash
#
# tests-reinit.sh — tests 154-155: Marmot's group ReInit (0x8010, kinds 462/463,
# `features/group-reinit.md`), a classical (0x0001) chat moved to the post-quantum suite 0x0020,
# as MDK 0.24 runs it.
#
#   154  amy, the admin, upgrades a classical chat with wn in it (`amy marmot group upgrade`): wn
#        answers the KeyPackage request (after MDK's 5-60 s jitter), follows the ReInit into the
#        successor, and messages cross both ways there. amy's step skips the auto-upgrade delays,
#        and after the commit it carries the group's convergence pass (MDK's Recovering) to its end
#        before it creates the successor.
#   155  wn, the admin, upgrades a classical chat with amy in it on its own (MDK's auto-upgrade,
#        WN_REINIT_AUTO_UPGRADE=1, matrix cell H): amy, PQ-off when it joined, turns PQ on, its
#        leaf then advertises 0x0020 and 0x8010, and its syncs answer wn's request and follow the
#        successor. wn sees amy's new leaf only at its next component recheck (MDK's
#        COMPONENT_MIGRATION_RECHECK, every 10 min), then waits a random 0-15 min before it asks
#        and again before it commits, each step on its next maintenance pass, so this takes up to
#        ~43 min; the cell waits 50 (REINIT_155_TIMEOUT). amy keeps MDK's 5-60 s answer jitter:
#        the answer it owes is in its store, and the next sync (each `upgrade-status` poll) sends
#        it once it is due. Each poll also logs "decrypts on no canonical epoch" for the group's
#        newest app message, wn's 462 among them: the sync re-fetches it and its key is spent.
#        That is a replay, not a fork.
#
# Both need the post-quantum suite on both sides (pq_enabled).

# The successor wn holds of the chat named $1 that is not the MLS group $2: its MLS group id.
wn_b_successor() {
  wn_b --json groups list 2>/dev/null | jq_list groups \
    | jq -r --arg n "$1" --arg old "$2" 'select((.profile.name // .name // "") == $n) | (.mls_group_id // .group_id // .id) | select(. != $old)' \
    | head -1
}

test_154_amy_upgrades_wn_follows() {
  banner "Test 154 — amy upgrades a classical chat to 0x0020 by ReInit; wn follows"
  local id="154 ReInit amy->wn"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  local out gid mls b_ignore b_gid suite
  b_ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "ReInit-154") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id'); mls=$(printf '%s' "$out" | jq -r '.mls_group_id')
  amy_json marmot group add "$gid" "$B_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy group add failed"; return; }
  b_gid=$(wait_for_invite B 90 "$b_ignore") || { record_result "$id" fail "wn never received the invite"; return; }
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "154 before" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls" "154 before" 90 || { record_result "$id" fail "wn did not read amy's message"; return; }
  suite=$(pq_group_suite "$gid")
  [[ "$suite" == 0x0001 ]] || { record_result "$id" skip "amy founded the chat on $suite, nothing to upgrade"; return; }

  out=$(amy_json marmot group upgrade "$gid" --wait 180) || { record_result "$id" fail "amy group upgrade failed: $(printf '%s' "$out" | head -c 300)"; return; }
  printf 'test 154 upgrade: %s\n' "$out" >>"$LOG_FILE"
  local successor
  successor=$(printf '%s' "$out" | jq -r '.successor_group_id // empty')
  [[ -n "$successor" ]] || { record_result "$id" fail "no successor after 180 s: $(printf '%s' "$out" | jq -c '{phase, missing_leaves, blocker, offers}')"; return; }
  suite=$(pq_group_suite "$successor")
  [[ "$suite" == 0x0020 ]] || { record_result "$id" fail "the successor runs $suite"; return; }

  local deadline=$(( $(date +%s) + 120 )) b_new=""
  while [[ $(date +%s) -lt $deadline ]]; do
    b_new=$(wn_b_successor "ReInit-154" "$mls")
    [[ -n "$b_new" ]] && break
    sleep 3
  done
  [[ -n "$b_new" ]] || { record_result "$id" fail "wn never joined the successor"; return; }
  amy_json marmot message send "$successor" "154 after from amy" >/dev/null || { record_result "$id" fail "amy send in the successor failed"; return; }
  wait_for_message B "$b_new" "154 after from amy" 90 || { record_result "$id" fail "wn did not read amy's message in the successor"; return; }
  wn_b messages send "$b_new" "154 after from wn" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$successor" --match "154 after from wn" --timeout 60 >/dev/null || { record_result "$id" fail "amy did not read wn's message in the successor"; return; }
  record_result "$id" pass "0x0001 -> 0x0020, both sides in the successor"
}

test_155_wn_upgrades_amy_follows() {
  banner "Test 155 — wn upgrades a classical chat with amy to 0x0020 on its own; amy follows"
  local id="155 ReInit wn->amy (auto)"
  pq_enabled || { record_result "$id" skip "post-quantum not turned on"; return; }
  [[ "${WN_REINIT_AUTO_UPGRADE:-0}" == 1 ]] || { record_result "$id" skip "wn's auto-upgrade is off (WN_REINIT_AUTO_UPGRADE=1, cell H)"; return; }
  # A classical chat from wn: amy offers only 0x0001 when invited.
  amy_json marmot pq-suite off >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy pq-suite off failed"; return; }
  local out mls a_gid suite
  out=$(wn_b --json groups create "ReInit-155" "$A_NPUB" 2>>"$LOG_FILE") || { amy_json marmot pq-suite on >>"$LOG_FILE" 2>&1; record_result "$id" fail "wn groups create failed"; return; }
  mls=$(printf '%s' "$out" | jq_group_id)
  out=$(amy_json marmot await group --name "ReInit-155" --timeout 90) || { amy_json marmot pq-suite on >>"$LOG_FILE" 2>&1; record_result "$id" fail "amy never joined"; return; }
  a_gid=$(printf '%s' "$out" | jq -r '.group_id')
  amy_json marmot pq-suite on >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy pq-suite on failed"; return; }
  suite=$(pq_group_suite "$a_gid")
  [[ "$suite" == 0x0001 ]] || { record_result "$id" fail "wn founded the chat on $suite with a classical amy"; return; }
  # amy's leaf now lacks 0x0020 and 0x8010: the refresh commits it, as the app's timer would.
  amy_json marmot pq-key refresh >>"$LOG_FILE" 2>&1 || warn "amy pq-key refresh returned nonzero"

  # Worst case 10 + 15 + 15 min of MDK timers plus its passes and amy's answer jitter (above).
  local deadline=$(( $(date +%s) + ${REINIT_155_TIMEOUT:-3000} )) status successor=""
  while [[ $(date +%s) -lt $deadline ]]; do
    status=$(amy_json marmot group upgrade-status "$a_gid" 2>/dev/null)
    successor=$(printf '%s' "$status" | jq -r '.successor_group_id // empty')
    [[ -n "$successor" ]] && break
    sleep 10
  done
  printf 'test 155 status: %s\n' "$status" >>"$LOG_FILE"
  [[ -n "$successor" ]] || { record_result "$id" fail "amy never followed a ReInit in ${REINIT_155_TIMEOUT:-3000} s: $(printf '%s' "$status" | jq -c '{reinitialized, successor_group_id}')"; return; }
  suite=$(pq_group_suite "$successor")
  [[ "$suite" == 0x0020 ]] || { record_result "$id" fail "the successor runs $suite"; return; }
  local b_new
  b_new=$(wn_b_successor "ReInit-155" "$mls")
  [[ -n "$b_new" ]] || { record_result "$id" fail "wn lists no successor"; return; }
  wn_b messages send "$b_new" "155 after from wn" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot await message "$successor" --match "155 after from wn" --timeout 90 >/dev/null || { record_result "$id" fail "amy did not read wn's message in the successor"; return; }
  amy_json marmot message send "$successor" "155 after from amy" >/dev/null || { record_result "$id" fail "amy send in the successor failed"; return; }
  wait_for_message B "$b_new" "155 after from amy" 90 || { record_result "$id" fail "wn did not read amy's message in the successor"; return; }
  record_result "$id" pass "wn's automatic upgrade, amy in the successor"
}
