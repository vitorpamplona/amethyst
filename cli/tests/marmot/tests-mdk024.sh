# shellcheck shell=bash
#
# tests-mdk024.sh — tests 72-80.
# Focus: what the coverage audit found untested against MDK: a wn Welcome to two
# invitees at once, `add-members --admin`, the group description both ways, wn
# offline while amy keeps committing, a poll amy -> wn, a group on two relays,
# and a device link the new amy device rejects (80, runs after the device tests
# and uses their account). Tests 74-76 reuse test 73's group; the rest build
# their own.

# The `profile.description` (or a flat `description`) of wn's group record.
wn_group_description() {
  wn_b --json groups show "$1" 2>/dev/null \
    | jq -r '.result.group.profile.description // .result.group.description // .result.profile.description // empty' 2>/dev/null
}

test_72_wn_welcomes_two_invitees() {
  banner "Test 72 — wn creates a group with amy and a second wn account in one Commit"
  local id="72 wn welcome to two invitees"
  local out mls_gid
  out=$(wn_b --json groups create "Interop-72" "$A_NPUB" "$C_NPUB" 2>>"$LOG_FILE") || { record_result "$id" fail "wn groups create with two invitees failed"; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  [[ -n "$mls_gid" ]] || { record_result "$id" fail "could not parse wn's group id"; return; }

  local a_out a_gid c_gid
  a_out=$(amy_json marmot await group --name "Interop-72" --timeout 60) || { record_result "$id" fail "amy never joined"; return; }
  a_gid=$(printf '%s' "$a_out" | jq -r '.group_id')
  if ! c_gid=$(wait_for_invite C 60); then record_result "$id" fail "C never received its Welcome"; return; fi
  wn_c groups accept "$c_gid" >/dev/null 2>&1 || true

  wn_b messages send "$mls_gid" "72 to both" >/dev/null 2>&1 || warn "wn send returned nonzero"
  amy_json marmot await message "$a_gid" --match "72 to both" --timeout 60 >/dev/null || { record_result "$id" fail "amy never read B's message"; return; }
  wait_for_message C "$mls_gid" "72 to both" 60 || { record_result "$id" fail "C never read B's message"; return; }
  amy_json marmot message send "$a_gid" "72 from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message C "$mls_gid" "72 from amy" 60 || { record_result "$id" fail "C never read amy's message"; return; }

  # Three members on every side.
  local n
  n=$(amy_json marmot group members "$a_gid" 2>/dev/null | jq '[.members[]?] | length' 2>/dev/null || echo 0)
  [[ "$n" == 3 ]] || { record_result "$id" fail "amy lists $n members, not 3"; return; }
  record_result "$id" pass
}

test_73_wn_adds_amy_as_admin() {
  banner "Test 73 — wn adds amy and makes it an admin in the same Commit"
  local id="73 add-members --admin wn->amy"
  local out mls_gid
  out=$(wn_b --json groups create "Interop-73" "$C_NPUB" 2>>"$LOG_FILE") || { record_result "$id" fail "wn groups create failed"; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  [[ -n "$mls_gid" ]] || { record_result "$id" fail "could not parse wn's group id"; return; }
  save_state GROUP_73_MLS "$mls_gid"
  if ! wn_b groups add-members "$mls_gid" "$A_NPUB" --admin "$A_NPUB" >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "wn groups add-members --admin failed"; return
  fi
  local a_out a_gid
  a_out=$(amy_json marmot await group --name "Interop-73" --timeout 60) || { record_result "$id" fail "amy never joined"; return; }
  a_gid=$(printf '%s' "$a_out" | jq -r '.group_id')
  save_state GROUP_73 "$a_gid"

  local admins
  admins=$(amy_json marmot group admins "$a_gid" 2>/dev/null)
  printf 'test 73 amy admins: %s\n' "$admins" >>"$LOG_FILE"
  if ! printf '%s' "$admins" | grep -q "$A_HEX"; then
    record_result "$id" fail "amy joined but is not an admin"; return
  fi
  # The admin power is real: amy's rename lands on wn.
  amy_json marmot group rename "$a_gid" "Interop-73 renamed by amy" >/dev/null || { record_result "$id" fail "amy, an admin, could not rename"; return; }
  local deadline=$(( $(date +%s) + 60 )) name=""
  while [[ $(date +%s) -lt $deadline ]]; do
    name=$(wn_b --json groups show "$mls_gid" 2>/dev/null | jq -r '.result.group.profile.name // .result.group.name // empty')
    [[ "$name" == "Interop-73 renamed by amy" ]] && break
    sleep 3
  done
  [[ "$name" == "Interop-73 renamed by amy" ]] || { record_result "$id" fail "wn never applied amy's rename (has '$name')"; return; }
  record_result "$id" pass
}

test_74_description_both_ways() {
  banner "Test 74 — the group description, wn -> amy and amy -> wn"
  local id="74 group description both ways"
  local gid mls_gid
  gid=$(load_state GROUP_73 || true); mls_gid=$(load_state GROUP_73_MLS || true)
  [[ -n "$gid" && -n "$mls_gid" ]] || { record_result "$id" skip "no group from test 73"; return; }

  wn_b groups update "$mls_gid" --description "described by wn" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn groups update --description failed"; return; }
  local deadline=$(( $(date +%s) + 60 )) desc=""
  while [[ $(date +%s) -lt $deadline ]]; do
    desc=$(amy_json marmot group show "$gid" 2>/dev/null | jq -r '.description // empty')
    [[ "$desc" == "described by wn" ]] && break
    sleep 3
  done
  [[ "$desc" == "described by wn" ]] || { record_result "$id" fail "amy shows description '$desc', not wn's"; return; }

  amy_json marmot group describe "$gid" "described by amy" >/dev/null || { record_result "$id" fail "amy group describe failed"; return; }
  deadline=$(( $(date +%s) + 60 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    desc=$(wn_group_description "$mls_gid")
    [[ "$desc" == "described by amy" ]] && break
    wn_b sync >/dev/null 2>&1 || true
    sleep 3
  done
  [[ "$desc" == "described by amy" ]] || { record_result "$id" fail "wn shows description '$desc', not amy's"; return; }
  # A description change keeps the name.
  local name
  name=$(wn_b --json groups show "$mls_gid" 2>/dev/null | jq -r '.result.group.profile.name // .result.group.name // empty')
  [[ "$name" == "Interop-73 renamed by amy" ]] || { record_result "$id" fail "the description commit changed the name to '$name'"; return; }
  record_result "$id" pass
}

test_75_wn_offline_amy_commits() {
  banner "Test 75 — wn is offline while amy commits and sends; it catches up after"
  local id="75 wn offline, amy online"
  local gid mls_gid
  gid=$(load_state GROUP_73 || true); mls_gid=$(load_state GROUP_73_MLS || true)
  [[ -n "$gid" && -n "$mls_gid" ]] || { record_result "$id" skip "no group from test 73"; return; }
  local pid
  pid=$(cat "$B_DIR/pid" 2>/dev/null || true)
  [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null || { record_result "$id" fail "no running wnd for B"; return; }

  kill -STOP "$pid"
  local ok=1 i
  amy_json marmot group rename "$gid" "Interop-75 renamed while wn slept" >/dev/null || ok=0
  for i in 1 2 3; do amy_json marmot message send "$gid" "75 while wn slept $i" >/dev/null || ok=0; done
  kill -CONT "$pid"
  [[ $ok -eq 1 ]] || { record_result "$id" fail "amy could not commit or send while wn was stopped"; return; }

  for i in 1 2 3; do
    wait_for_message B "$mls_gid" "75 while wn slept $i" 90 || { record_result "$id" fail "B missed message $i after waking"; return; }
  done
  local name
  name=$(wn_b --json groups show "$mls_gid" 2>/dev/null | jq -r '.result.group.profile.name // .result.group.name // empty')
  [[ "$name" == "Interop-75 renamed while wn slept" ]] || { record_result "$id" fail "B woke with name '$name'"; return; }
  # And wn speaks at the new epoch.
  wn_b messages send "$mls_gid" "75 awake" >/dev/null 2>&1 || warn "wn send returned nonzero"
  amy_json marmot await message "$gid" --match "75 awake" --timeout 60 >/dev/null || { record_result "$id" fail "amy never read B after it woke"; return; }
  record_result "$id" pass
}

test_76_poll_amy_to_wn() {
  banner "Test 76 — amy opens a poll and votes; wn tallies it"
  local id="76 poll amy->wn"
  local gid mls_gid
  gid=$(load_state GROUP_73 || true); mls_gid=$(load_state GROUP_73_MLS || true)
  [[ -n "$gid" && -n "$mls_gid" ]] || { record_result "$id" skip "no group from test 73"; return; }

  local out poll_id
  out=$(amy_json marmot message poll "$gid" "76 lunch?" "tacos" "ramen") || { record_result "$id" fail "amy message poll failed"; return; }
  poll_id=$(printf '%s' "$out" | jq -r '.inner_event_id // .event_id // empty')
  [[ -n "$poll_id" ]] || { record_result "$id" fail "amy returned no poll id: $out"; return; }

  local deadline=$(( $(date +%s) + 90 )) row=""
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(wn_b_json messages list "$mls_gid" --limit 30 2>/dev/null | jq_list messages \
            | jq -c 'select(.kind == 1068)' 2>/dev/null | tail -n 1)
    [[ -n "$row" ]] && break
    sleep 3
  done
  printf 'test 76 wn poll row: %s\n' "$row" >>"$LOG_FILE"
  [[ -n "$row" ]] || { record_result "$id" fail "wn never listed amy's kind 1068 poll"; return; }
  # wn's CLI lists the poll as a message row: the question as its text, the
  # options and the poll type as tags (it shows no tally of its own).
  if ! printf '%s' "$row" | jq -e '.plaintext == "76 lunch?"
        and ([.tags[]? | select(.[0] == "option")] == [["option","0","tacos"],["option","1","ramen"]])
        and ([.tags[]? | select(.[0] == "polltype")][0][1] == "singlechoice")' >/dev/null 2>&1; then
    record_result "$id" fail "wn lists the poll but not as amy's two-option single-choice poll: $(printf '%s' "$row" | head -c 300)"; return
  fi

  amy_json marmot message vote "$gid" "$poll_id" 1 >/dev/null || { record_result "$id" fail "amy message vote failed"; return; }
  # MDK folds a vote (kind 1018) into its poll and hides it from the timeline;
  # `messages list` may still show it. If it never does, the vote cannot be
  # read back through wn's CLI: that is a gap, not a pass.
  deadline=$(( $(date +%s) + 60 ))
  local vote=""
  while [[ $(date +%s) -lt $deadline ]]; do
    vote=$(wn_b_json messages list "$mls_gid" --limit 50 2>/dev/null | jq_list messages \
             | jq -c --arg p "$poll_id" 'select(.kind == 1018 and ([.tags[]? | select(.[0] == "e")][0][1] == $p))' 2>/dev/null | tail -n 1)
    [[ -n "$vote" ]] && break
    sleep 3
  done
  printf 'test 76 wn vote row: %s\n' "$vote" >>"$LOG_FILE"
  if [[ -z "$vote" ]]; then
    record_result "$id" skip "gap: wn shows amy's poll, but its CLI shows neither a tally nor the vote to read amy's vote back"; return
  fi
  if ! printf '%s' "$vote" | jq -e '[.tags[]? | select(.[0] == "response")][0][1] == "1"' >/dev/null 2>&1; then
    record_result "$id" fail "wn holds amy's vote but not for option 1: $(printf '%s' "$vote" | head -c 300)"; return
  fi
  record_result "$id" pass
}

# test 77: what MDK HEAD ships that amy does not implement, one line each, so the
# matrix shows the gap instead of hiding it. The post-quantum items need ML-KEM-768
# and ML-DSA-44, which crypto-kmp does not have yet. The first line checks what
# that costs today: wn's KeyPackages carry the v3 proof (0x8011), amy's do not, and
# wn still invites amy (every chat test above), because MDK requires 0x8011 only
# when the creator and every founding KeyPackage carry it.
test_77_mdk_features_amy_lacks() {
  banner "Test 77 — MDK features amy does not implement (recorded as gaps)"
  local wn_caps amy_caps
  wn_caps=$(amy_json marmot key-package check "$B_NPUB" 2>/dev/null | jq -c '.app_components // []' 2>/dev/null)
  amy_caps=$(amy_json marmot key-package check "$A_NPUB" 2>/dev/null | jq -c '.app_components // []' 2>/dev/null)
  printf 'test 77: wn KP app components %s, amy KP app components %s\n' "$wn_caps" "$amy_caps" >>"$LOG_FILE"
  if printf '%s' "$wn_caps" | jq -e 'index("0x8011")' >/dev/null 2>&1; then
    if printf '%s' "$amy_caps" | jq -e 'index("0x8011")' >/dev/null 2>&1; then
      record_result "77 0x8011 account-identity-proof v3" fail "amy's KeyPackage lists 0x8011, which amy does not implement"
    else
      record_result "77 0x8011 account-identity-proof v3" skip "gap: wn's KeyPackages carry 0x8011 and amy's do not; wn still invites amy, and links an amy device, since MDK requires 0x8011 only when every founding KeyPackage has it (needs ML-DSA-44 in crypto-kmp)"
    fi
  elif [[ "$wn_caps" == "[]" || -z "$wn_caps" ]]; then
    record_result "77 0x8011 account-identity-proof v3" fail "amy could not read the app components of wn's KeyPackage"
  else
    record_result "77 0x8011 account-identity-proof v3" skip "gap: wn's KeyPackages do not carry 0x8011 at this MDK ($wn_caps)"
  fi
  record_result "77 0x8014 PQ Welcomes (kind 442)" skip "gap: amy neither sends nor opens kind 442 (needs ML-KEM-768 HPKE in crypto-kmp); MDK still sends kind 444 to a KeyPackage without 0x8014"
  record_result "77 0x8010 ReInit (kinds 462/463)" skip "gap: amy does not implement group ReInit"
  record_result "77 PQ seed transfer (kinds 478/490)" skip "gap: amy does not implement the account PQ seed (needs ML-DSA-44)"
  record_result "77 push v2 (0xf2e3, kind 446 v2)" skip "gap: amy does not implement push v2 (needs ML-KEM-768)"
  record_result "77 leaf instance (0x8013)" skip "gap: amy does not advertise 0x8013; it accepts MDK leaves that carry it"
  record_result "77 0x0020 PQ ciphersuite" skip "gap: amy runs 0x0001 only (MDK keeps 0x0020 behind a cargo feature, off by default)"
  record_result "77 agents in chats (kinds 1201/1202)" skip "gap: amy does not implement agent chat events"
  record_result "77 in-group reports (kind 1984)" skip "gap: amy has no report verb, and wn's CLI shows no group's reports to read one back"
  record_result "77 large group, batched invites" skip "gap: not exercised (needs a dozen amy accounts behind a small-message relay)"
}

# test 78: a KeyPackage wn consumed is replaced. amy rotates a consumed
# KeyPackage when it processes the Welcome that used it (MIP-00), without a
# manual `key-package publish`, so the next inviter does not find the spent one.
test_78_amy_rotates_a_consumed_keypackage() {
  banner "Test 78 — amy replaces the KeyPackage a wn Welcome consumed"
  local id="78 consumed KeyPackage rotates amy->wn"
  local spent
  spent=$(wn_b --json keys check "$A_NPUB" 2>/dev/null | jq -r '.result.key_package.key_package_event_id // .result.event_id // empty')
  [[ -n "$spent" ]] || { record_result "$id" fail "wn cannot resolve a KeyPackage for A"; return; }
  wn_b --json groups create "Interop-78" "$A_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn groups create failed"; return; }
  amy_json marmot await group --name "Interop-78" --timeout 60 >/dev/null || { record_result "$id" fail "amy never joined"; return; }

  local deadline=$(( $(date +%s) + 90 )) now=""
  while [[ $(date +%s) -lt $deadline ]]; do
    now=$(wn_b --json keys check "$A_NPUB" 2>/dev/null | jq -r '.result.key_package.key_package_event_id // .result.event_id // empty')
    [[ -n "$now" && "$now" != "$spent" ]] && break
    # amy rotates in the same sync that joined; another sync costs nothing.
    amy_json marmot await group --name "Interop-78" --timeout 5 >/dev/null 2>&1 || true
    sleep 3
  done
  if [[ -z "$now" || "$now" == "$spent" ]]; then
    record_result "$id" fail "wn still resolves the consumed KeyPackage ${spent:0:8}… for A"; return
  fi
  info "consumed ${spent:0:8}… replaced by ${now:0:8}…"
  record_result "$id" pass
}

# Kind-445 event ids for group GID on one relay, sorted, one per line.
group_events_on() {
  amy_g fetch --kind 445 --tag "h=$2" --relay "$1" --limit 500 --timeout 6 2>>"$LOG_FILE" \
    | jq -r '.events[]?.id' 2>/dev/null | sort -u
}

amy_g() { HOME="$STATE_DIR" "$AMY_BIN" --account G --secret-backend plaintext --json "$@"; }

test_79_group_relays_two_relays() {
  banner "Test 79 — a group on two relays: wn reads its relays back, both sides publish to both"
  local id="79 group relays on two relays amy->wn"
  # The second relay is the tree-reference relay (test 71 stops it when done),
  # here with room for any Commit.
  if ! TREE_REF_RELAY_MAX=1048576 start_tree_ref_relay; then
    stop_tree_ref_relay
    record_result "$id" fail "the second loopback relay never came up"; return
  fi
  test_79_body "$id"
  stop_tree_ref_relay
}

test_79_body() {
  local id="$1" out gid relays
  # A fresh account G whose outbox (the relays a new group names) is both relays.
  out=$(amy_g init 2>>"$LOG_FILE") || { record_result "$id" fail "amy init G failed"; return; }
  {
    amy_g relay add "$RELAY_URL"
    amy_g relay add "$TREE_REF_RELAY_URL"
    amy_g relay publish-lists
  } >>"$LOG_FILE" 2>&1
  out=$(amy_g marmot group create --name "Interop-79" 2>>"$LOG_FILE") || { record_result "$id" fail "amy group create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  relays=$(amy_g marmot group show "$gid" 2>/dev/null | jq -r '.relays[]?' 2>/dev/null)
  printf 'test 79 amy group relays: %s\n' "$relays" >>"$LOG_FILE"
  if ! grep -qF "$RELAY_URL" <<<"$relays" || ! grep -qF "$TREE_REF_RELAY_URL" <<<"$relays"; then
    record_result "$id" fail "amy's group does not name both relays: $(tr '\n' ' ' <<<"$relays")"; return
  fi
  amy_g marmot group add "$gid" "$B_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy group add B failed"; return; }
  local b_gid
  b_gid=$(wait_for_invite B 60) || { record_result "$id" fail "wn never received the Welcome"; return; }
  wn_b groups accept "$b_gid" >/dev/null 2>&1 || true

  # Read-back. MDK keeps one endpoint per group (`groups relays` prints the
  # first of the group's relays), so require that it is one of the two.
  local wn_relays
  wn_relays=$(wn_b --json groups relays "$b_gid" 2>>"$LOG_FILE" | jq -r '.result.relays[]? // .relays[]?' 2>/dev/null)
  printf 'test 79 wn group relays: %s\n' "$wn_relays" >>"$LOG_FILE"
  local r ok=0
  while IFS= read -r r; do
    r="${r%/}"
    [[ "$r" == "$RELAY_URL" || "$r" == "$TREE_REF_RELAY_URL" ]] && ok=1
  done <<<"$wn_relays"
  (( ok )) || { record_result "$id" fail "wn reads back relays [$(tr '\n' ' ' <<<"$wn_relays")], neither of amy's two"; return; }

  amy_g marmot message send "$gid" "79 from amy" >/dev/null 2>>"$LOG_FILE" || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$b_gid" "79 from amy" 60 || { record_result "$id" fail "wn never read amy's message"; return; }
  wn_b messages send "$b_gid" "79 from wn" >/dev/null 2>&1 || warn "wn send returned nonzero"
  amy_g marmot await message "$gid" --match "79 from wn" --timeout 60 >/dev/null 2>>"$LOG_FILE" || { record_result "$id" fail "amy never read wn's message"; return; }

  # Redundant delivery: every group event (amy's Commit and message, wn's
  # message and anything else it sent) is on both relays.
  local one two deadline=$(( $(date +%s) + 30 ))
  while :; do
    one=$(group_events_on "$RELAY_URL" "$gid")
    two=$(group_events_on "$TREE_REF_RELAY_URL" "$gid")
    [[ -n "$one" && "$one" == "$two" ]] && break
    [[ $(date +%s) -ge $deadline ]] && break
    sleep 2
  done
  printf 'test 79 kind 445 on %s:\n%s\non %s:\n%s\n' "$RELAY_URL" "$one" "$TREE_REF_RELAY_URL" "$two" >>"$LOG_FILE"
  local n1 n2 only1 only2
  n1=$(grep -c . <<<"$one"); n2=$(grep -c . <<<"$two")
  only1=$(comm -23 <(printf '%s\n' "$one") <(printf '%s\n' "$two") | grep -c .)
  only2=$(comm -13 <(printf '%s\n' "$one") <(printf '%s\n' "$two") | grep -c .)
  # amy's first Add to a group of one publishes no Commit (the Welcome carries
  # it), so the group holds two events: amy's message and wn's.
  if (( n1 < 2 || only1 > 0 || only2 > 0 )); then
    record_result "$id" fail "group events not on both relays: $n1 on the first, $n2 on the second, $only1 only on the first, $only2 only on the second"; return
  fi
  info "all $n1 group events on both relays"
  record_result "$id" pass "both sides published to both relays; wn reads back one relay ($(head -n1 <<<"$wn_relays"))"
}

# Test 80 runs after the device-group tests (40-54) and needs their account K.
test_80_link_rejected_on_amy() {
  banner "Test 80 — a new amy device says the seven emoji differ: nothing links"
  local id="80 device link rejected on the new amy device"
  [[ -n "${K_HEX:-}" ]] || { record_result "$id" skip "no device-group account (tests 40-54 did not run)"; return; }
  local nsec="${K_NSEC:-}"
  [[ "$nsec" == nsec1* ]] || { record_result "$id" skip "K's nsec is not in this run's memory"; return; }
  amy_n() { HOME="$STATE_DIR" "$AMY_BIN" --account N --secret-backend plaintext --json "$@"; }
  amy_n init --nsec "$nsec" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init N failed"; return; }
  nsec=""
  amy_n relay add "$RELAY_URL" >>"$LOG_FILE" 2>&1
  amy_n marmot devices enable >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy marmot devices enable failed"; return; }

  local before out rc err="$STATE_DIR/n-link.err"
  before=$(wn_w --json devices list 2>>"$LOG_FILE" | wn_result | jq -c '[.devices[]?.slot_id_hex] | sort')
  out=$(amy_n marmot devices link --new --confirm no --code-file "$STATE_DIR/n-code.json" --timeout 150 --settle 5 2>"$err"); rc=$?
  # amy prints an error's JSON on stderr.
  out="$out$(grep '^{"error"' "$err" | tail -n 1)"
  cat "$err" >>"$LOG_FILE"
  printf 'test 80 amy link --confirm no (rc %s): %s\n' "$rc" "$out" >>"$LOG_FILE"
  if [[ "$rc" == 0 ]]; then record_result "$id" fail "amy linked although it answered that the codes differ"; return; fi
  if [[ ! -s "$STATE_DIR/n-code.json" ]]; then
    record_result "$id" fail "no existing device answered, so no code was compared (rc $rc: $(tail -c 200 <<<"$out"))"; return
  fi
  if ! grep -q "link_ended" <<<"$out"; then
    record_result "$id" fail "amy did not end the link on the mismatch (rc $rc: $(tail -c 200 <<<"$out"))"; return
  fi

  # wn W must not be left comparing, and must not have gained a device.
  local deadline=$(( $(date +%s) + 60 )) comparing after
  while :; do
    comparing=$(wn_w --json devices link status 2>>"$LOG_FILE" | wn_result | jq '[.prompts[]? | select(.state == "comparing")] | length' 2>/dev/null || echo 0)
    [[ "$comparing" == 0 ]] && break
    [[ $(date +%s) -ge $deadline ]] && break
    sleep 3
  done
  after=$(wn_w --json devices list 2>>"$LOG_FILE" | wn_result | jq -c '[.devices[]?.slot_id_hex] | sort')
  printf 'test 80 wn devices before %s after %s, comparing prompts %s\n' "$before" "$after" "$comparing" >>"$LOG_FILE"
  [[ "$before" == "$after" ]] || { record_result "$id" fail "wn's roster changed: $before -> $after"; return; }
  [[ "$comparing" == 0 ]] || { record_result "$id" fail "wn still shows a prompt comparing codes 60s after amy rejected"; return; }
  record_result "$id" pass "amy ended the link: $(jq -r '.detail // empty' <<<"$out" 2>/dev/null); wn's roster unchanged"
}
