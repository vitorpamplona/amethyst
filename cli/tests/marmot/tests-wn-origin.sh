# shellcheck shell=bash
#
# tests-wn-origin.sh — tests 55..67.
# Focus: the three features the suite used to run one way only, now started by wn.
#
# The README listed edits, retention and disband from wn as gaps of the reference
# CLI. They were not, or are no longer: `wn messages edit`, `wn groups retention
# --set` and `wn groups enable-disbanding` / `disband --confirm` have been in
# `wn` since MDK's #1789 (2026-09-14), so the White Noise side can originate
# each, and these tests check that Amethyst applies what it receives.

# A fresh group wn founds with A in it, as White Noise users start one. Echoes
# "<amy nostr id> <wn mls id>".
wn_founded_group() {
  local name="$1" out mls_gid a_out a_gid
  out=$(wn_b --json groups create "$name" "$A_NPUB" 2>>"$LOG_FILE") || return 1
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  [[ -n "$mls_gid" ]] || return 1
  a_out=$(amy_json marmot await group --name "$name" --timeout 60) || return 1
  a_gid=$(printf '%s' "$a_out" | jq -r '.group_id // empty')
  [[ -n "$a_gid" ]] || return 1
  printf '%s %s\n' "$a_gid" "$mls_gid"
}

# wn's id for the message it sent with body $2 in group $1.
wn_message_id() {
  local mls_gid="$1" body="$2"
  wn_b --json messages list "$mls_gid" --limit 20 2>/dev/null \
    | jq_list messages \
    | jq -r --arg b "$body" 'select((.plaintext // .content // .text // "") == $b) | (.message_id // .id)' \
    | head -n 1
}

test_55_message_edit_wn_to_amy() {
  banner "Test 55 — wn edits its message; amy overlays the kind 1009"
  local id="55 edit wn->amy"

  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Edit-Inbound") || true
  if [[ -z "${gid:-}" || -z "${mls_gid:-}" ]]; then
    record_result "$id" fail "amy never joined wn's group"; return
  fi

  local original="wn-edit-target-frist" replacement="wn-edit-target-first"
  wn_b messages send "$mls_gid" "$original" >>"$LOG_FILE" 2>&1 || {
    record_result "$id" fail "wn send failed"; return
  }
  if ! amy_json marmot await message "$gid" --match "$original" --timeout 90 >/dev/null; then
    record_result "$id" fail "amy never received the original"; return
  fi
  local target
  target=$(wn_message_id "$mls_gid" "$original")
  if [[ -z "$target" || "$target" == null ]]; then
    record_result "$id" fail "no wn id for the original"; return
  fi
  if ! wn_b messages edit "$mls_gid" "$target" "$replacement" >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "wn messages edit failed"; return
  fi

  # amy shows the target with the replacement body, flagged edited, and keeps
  # no row with the original text and no separate row for the edit.
  local deadline=$(( $(date +%s) + 120 )) rows body edited stale
  while [[ $(date +%s) -lt $deadline ]]; do
    rows=$(amy_json marmot message list "$gid" --limit 50 2>/dev/null | jq_list messages)
    body=$(printf '%s' "$rows" | jq -r --arg t "$target" 'select(.event_id == $t) | .content' | head -n 1)
    edited=$(printf '%s' "$rows" | jq -r --arg t "$target" 'select(.event_id == $t) | .edited' | head -n 1)
    [[ "$body" == "$replacement" && "$edited" == "true" ]] && break
    sleep 3
  done
  stale=$(printf '%s' "$rows" | jq -r --arg o "$original" 'select((.content // "") == $o) | .event_id' | head -n 1)
  if [[ "$body" != "$replacement" || "$edited" != "true" ]]; then
    record_result "$id" fail "amy shows '${body:-<no row for $target>}' (edited=${edited:-?})"; return
  fi
  if [[ -n "$stale" ]]; then
    record_result "$id" fail "amy still lists a row with the original text ($stale)"; return
  fi
  record_result "$id" pass
}

test_56_retention_set_by_wn() {
  banner "Test 56 — wn sets disappearing messages; amy reads the policy and pins it"
  local id="56 retention set by wn"

  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Retention-WN") || true
  if [[ -z "${gid:-}" || -z "${mls_gid:-}" ]]; then
    record_result "$id" fail "amy never joined wn's group"; return
  fi

  local want=86400
  if ! wn_b --json groups retention "$mls_gid" --set 1d >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "wn groups retention --set failed"; return
  fi

  local deadline=$(( $(date +%s) + 120 )) got=""
  while [[ $(date +%s) -lt $deadline ]]; do
    got=$(amy_json marmot group show "$gid" 2>/dev/null | jq -r '.disappearing_secs // empty')
    [[ "$got" == "$want" ]] && break
    sleep 3
  done
  if [[ "$got" != "$want" ]]; then
    record_result "$id" fail "amy reads disappearing_secs=${got:-<none>}, wanted $want"; return
  fi

  # And a message wn sends under it carries the pinned expiry on amy's side.
  local body="retention-set-by-wn"
  wn_b messages send "$mls_gid" "$body" >>"$LOG_FILE" 2>&1 || {
    record_result "$id" fail "wn could not send under the policy"; return
  }
  if ! amy_json marmot await message "$gid" --match "$body" --timeout 90 >/dev/null; then
    record_result "$id" fail "amy never received wn's message"; return
  fi
  local rows created expiry
  rows=$(amy_json marmot message list "$gid" --limit 50 2>/dev/null | jq_list messages)
  created=$(printf '%s' "$rows" | jq -r --arg c "$body" 'select((.content // "") == $c) | .created_at' | head -n 1)
  expiry=$(printf '%s' "$rows" | jq -r --arg c "$body" 'select((.content // "") == $c) | .expires_at' | head -n 1)
  if [[ -z "$expiry" || "$expiry" == null || "$expiry" -ne $(( created + want )) ]]; then
    record_result "$id" fail "the message expires at ${expiry:-<none>}, wanted $(( ${created:-0} + want ))"; return
  fi
  record_result "$id" pass
}

test_57_disband_wn_to_amy() {
  banner "Test 57 — wn disbands its group; amy accepts the terminal commit"
  local id="57 disband wn->amy"

  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Disband-WN") || true
  if [[ -z "${gid:-}" || -z "${mls_gid:-}" ]]; then
    record_result "$id" fail "amy never joined wn's group"; return
  fi

  # Live first, so a quiet amy afterwards cannot mean it never joined.
  local alive="before-wn-ends-it"
  amy_json marmot message send "$gid" "$alive" >/dev/null || {
    record_result "$id" fail "amy could not send into the group"; return
  }
  if ! wait_for_message B "$mls_gid" "$alive" 90; then
    record_result "$id" fail "wn never saw amy's message"; return
  fi

  # A group wn founds may not require lifecycle-v1 yet; installing it is its
  # own commit, and amy must apply that one too.
  if ! wn_b --json groups enable-disbanding "$mls_gid" >>"$LOG_FILE" 2>&1; then
    info "enable-disbanding refused (already enabled?); trying the disband anyway"
  fi
  sleep 3
  if ! wn_b --json groups disband "$mls_gid" --confirm >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "wn groups disband failed"; return
  fi

  local deadline=$(( $(date +%s) + 180 )) disbanded="" show
  while [[ $(date +%s) -lt $deadline ]]; do
    show=$(amy_json marmot group show "$gid" 2>/dev/null || true)
    disbanded=$(printf '%s' "$show" | jq -r '.disbanded // false')
    [[ "$disbanded" == true ]] && break
    wn_b sync >/dev/null 2>&1 || true
    sleep 3
  done
  wn_b --json groups disband-status "$mls_gid" >"$STATE_DIR/disband57-wn-status.json" 2>&1 || true
  if [[ "$disbanded" != true ]]; then
    record_result "$id" fail "amy does not read the group as disbanded (wn status in $STATE_DIR/disband57-wn-status.json)"; return
  fi
  # And wn, the committer, reads its own group as disbanded too.
  if ! jq -e '.ok == true and .result.disbanded == true' "$STATE_DIR/disband57-wn-status.json" >/dev/null 2>&1; then
    record_result "$id" fail "wn's disband-status does not read disbanded (see $STATE_DIR/disband57-wn-status.json)"; return
  fi
  record_result "$id" pass
}

# ----------------------------------------------------------------------------
# Tests 58..62 — features the suite named but never checked across the two
# implementations: replies, reactions and their removal, the group description,
# an admin demotion seen from wn, and an invite White Noise declines.

# A fresh group amy founds with B in it (B accepted). Echoes "<amy id> <wn mls id>".
amy_founded_group() {
  local name="$1" out gid mls_gid ignore b_gid
  ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "$name") || return 1
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  mls_gid=$(printf '%s' "$out" | jq -r '.mls_group_id // empty')
  [[ -n "$gid" && -n "$mls_gid" ]] || return 1
  amy_json marmot group add "$gid" "$B_NPUB" >/dev/null || return 1
  b_gid=$(wait_for_invite B 60 "$ignore") || return 1
  wn_b groups accept "$b_gid" >>"$LOG_FILE" 2>&1 || return 1
  printf '%s %s\n' "$gid" "$mls_gid"
}

# B's timeline row whose plaintext contains $2 (group $1), or the row with id $2.
wn_b_row() {
  wn_b --json messages timeline list "$1" --limit 50 2>/dev/null | jq_list messages \
    | jq -c --arg n "$2" 'select(.message_id == $n or ((.plaintext // "") | contains($n)))' 2>/dev/null | tail -n 1
}

# Poll until wn_b_row "$1" "$2" satisfies the jq filter $3 (with $p bound to $4); $5 s.
wait_wn_b_row() {
  local deadline=$(( $(date +%s) + ${5:-60} )) row
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(wn_b_row "$1" "$2")
    [[ -n "$row" ]] && printf '%s' "$row" | jq -e --arg p "${4:-}" "$3" >/dev/null 2>&1 && return 0
    sleep 2
  done
  printf '%s\n' "${row:-<no row>}" >>"$LOG_FILE"
  return 1
}

# Poll amy's message list until a row satisfies the jq filter $2 (with $p bound to $3); $4 s.
wait_amy_row() {
  local deadline=$(( $(date +%s) + ${4:-60} ))
  while [[ $(date +%s) -lt $deadline ]]; do
    amy_a marmot message list "$1" --limit 100 2>/dev/null | jq_list messages \
      | jq -e --arg p "${3:-}" "select($2)" >/dev/null 2>&1 && return 0
    sleep 2
  done
  return 1
}

# Whether B's `groups admins` lists $2 (hex or npub): 0 yes, 1 no, 2 no usable answer.
wn_b_admin() {
  local out
  out=$(wn_b --json groups admins "$1" 2>/dev/null) || return 2
  printf '%s' "$out" | jq -e '.ok == true' >/dev/null 2>&1 || return 2
  printf '%s' "$out" | jq -e --arg h "$2" --arg n "${3:-}" \
    '[.result.admins[]? | .. | strings] | any(. == $h or ($n != "" and . == $n))' >/dev/null 2>&1 && return 0
  return 1
}

test_58_reply_both_ways() {
  banner "Test 58 — replies both ways (q tag vs reply_to_message_id)"
  local id="58 reply both ways"
  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Reply") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "amy never joined wn's group"; return; }

  wn_b messages send "$mls_gid" "reply-anchor-58" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn send failed"; return; }
  amy_json marmot await message "$gid" --match "reply-anchor-58" --timeout 90 >/dev/null || {
    record_result "$id" fail "amy never received the anchor"; return; }
  local anchor
  anchor=$(wn_message_id "$mls_gid" "reply-anchor-58")
  [[ -n "$anchor" && "$anchor" != null ]] || { record_result "$id" fail "no wn id for the anchor"; return; }

  # amy -> wn: wn reads amy's q tag as the reply target.
  local r1
  r1=$(amy_json marmot message reply "$gid" "$anchor" "r1-from-amy-58" | jq -r '.inner_event_id // empty')
  [[ -n "$r1" ]] || { record_result "$id" fail "amy message reply failed (is wn's id amy's event id?)"; return; }
  if ! wait_wn_b_row "$mls_gid" "r1-from-amy-58" '.reply_to_message_id == $p' "$anchor" 90; then
    record_result "$id" fail "wn's row for amy's reply has no reply_to_message_id == $anchor"; return
  fi

  # wn -> amy: amy reads wn's reply target.
  # wn takes --reply-to only with --group, before the text.
  wn_b messages send --group "$mls_gid" --reply-to "$r1" "r2-from-wn-58" >>"$LOG_FILE" 2>&1 || {
    record_result "$id" fail "wn send --reply-to failed"; return; }
  if ! wait_amy_row "$gid" '.content == "r2-from-wn-58" and .reply_to == $p' "$r1" 90; then
    record_result "$id" fail "amy's row for wn's reply has no reply_to == $r1"; return
  fi
  record_result "$id" pass
}

test_59_reactions_and_unreact() {
  banner "Test 59 — reactions wn->amy, unreact both ways, re-react"
  local id="59 react/unreact both ways"
  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-React") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "amy never joined wn's group"; return; }

  local anchor
  anchor=$(amy_json marmot message send "$gid" "react-anchor-59" | jq -r '.inner_event_id // .event_id // empty')
  [[ -n "$anchor" ]] || { record_result "$id" fail "amy send failed"; return; }
  wait_for_message B "$mls_gid" "react-anchor-59" 90 || { record_result "$id" fail "wn never got the anchor"; return; }

  # wn reacts: amy holds a kind 7 from B with that emoji whose e tag is the anchor.
  wn_b messages react "$mls_gid" "$anchor" "🌮" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn react failed"; return; }
  if ! wait_amy_row "$gid" ".kind == 7 and .content == \"🌮\" and .reaction_to == \$p and .author == \"$B_HEX\" and .deleted == false" "$anchor" 90; then
    record_result "$id" fail "amy has no live 🌮 from B on the anchor"; return
  fi
  # wn unreacts: amy reads that reaction as retracted.
  wn_b messages unreact "$mls_gid" "$anchor" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn unreact failed"; return; }
  # amy blanks a retracted row's content, so match on author and target.
  if ! wait_amy_row "$gid" ".kind == 7 and .reaction_to == \$p and .author == \"$B_HEX\" and .deleted == true" "$anchor" 90; then
    record_result "$id" fail "amy still shows B's 🌮 after wn unreact"; return
  fi

  # amy reacts, unreacts (a kind 5 on its own reaction), reacts again.
  local r
  r=$(amy_json marmot message react "$gid" "$anchor" "🚀" | jq -r '.inner_event_id // empty')
  [[ -n "$r" ]] || { record_result "$id" fail "amy react failed"; return; }
  wait_wn_b_row "$mls_gid" "$anchor" '(.reactions.by_emoji // {}) | has("🚀")' "" 90 || {
    record_result "$id" fail "wn shows no 🚀 from amy"; return; }
  amy_json marmot message delete "$gid" "$r" >/dev/null || { record_result "$id" fail "amy unreact (delete) failed"; return; }
  wait_wn_b_row "$mls_gid" "$anchor" '((.reactions.by_emoji // {}) | has("🚀")) | not' "" 90 || {
    record_result "$id" fail "wn still shows amy's 🚀 after amy's unreact"; return; }
  amy_json marmot message react "$gid" "$anchor" "🚀" >/dev/null || { record_result "$id" fail "amy re-react failed"; return; }
  wait_wn_b_row "$mls_gid" "$anchor" '(.reactions.by_emoji // {}) | has("🚀")' "" 90 || {
    record_result "$id" fail "wn does not show amy's re-added 🚀"; return; }
  # And wn re-reacts: amy gets a new live 🌮.
  wn_b messages react "$mls_gid" "$anchor" "🌮" >>"$LOG_FILE" 2>&1 || true
  if ! wait_amy_row "$gid" ".kind == 7 and .content == \"🌮\" and .reaction_to == \$p and .deleted == false" "$anchor" 90; then
    record_result "$id" fail "amy does not show wn's re-added 🌮"; return
  fi
  record_result "$id" pass
}

test_60_description_both_ways() {
  banner "Test 60 — group description both ways"
  local id="60 description both ways"
  local gid mls_gid
  read -r gid mls_gid < <(wn_founded_group "Interop-Description") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "amy never joined wn's group"; return; }

  wn_b groups update --description "described by wn 60" "$mls_gid" >>"$LOG_FILE" 2>&1 || {
    record_result "$id" fail "wn groups update --description failed"; return; }
  local deadline=$(( $(date +%s) + 90 )) d=""
  while [[ $(date +%s) -lt $deadline ]]; do
    d=$(amy_a marmot group show "$gid" 2>/dev/null | jq -r '.description // empty')
    [[ "$d" == "described by wn 60" ]] && break
    sleep 3
  done
  [[ "$d" == "described by wn 60" ]] || { record_result "$id" fail "amy shows description '${d}'"; return; }

  # B founded the group, so B is its admin: make amy one to set the description.
  wn_b groups promote "$mls_gid" "$A_NPUB" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn promote failed"; return; }
  amy_json marmot await admin "$gid" "$A_NPUB" --timeout 90 >/dev/null 2>&1 || true
  amy_json marmot group set-description "$gid" "described by amy 60" >/dev/null || {
    record_result "$id" fail "amy set-description failed"; return; }
  deadline=$(( $(date +%s) + 90 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    d=$(wn_b --json groups show "$mls_gid" 2>/dev/null | jq -r '.result.group.profile.description // .result.group.description // empty')
    [[ "$d" == "described by amy 60" ]] && break
    sleep 3
  done
  [[ "$d" == "described by amy 60" ]] || { record_result "$id" fail "wn shows description '${d}'"; return; }
  record_result "$id" pass
}

test_61_demote_amy_to_wn() {
  banner "Test 61 — amy demotes B; wn reads it and refuses B's admin action"
  local id="61 demote amy->wn"
  local gid mls_gid
  read -r gid mls_gid < <(amy_founded_group "Interop-Demote") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "B never joined amy's group"; return; }

  amy_json marmot group promote "$gid" "$B_NPUB" >/dev/null || { record_result "$id" fail "amy promote failed"; return; }
  local deadline=$(( $(date +%s) + 90 )) rc=2
  while [[ $(date +%s) -lt $deadline ]]; do
    wn_b_admin "$mls_gid" "$B_HEX" "$B_NPUB"; rc=$?
    [[ $rc -eq 0 ]] && break
    sleep 3
  done
  [[ $rc -eq 0 ]] || { record_result "$id" fail "wn never listed B as admin (rc $rc)"; return; }

  amy_json marmot group demote "$gid" "$B_NPUB" >/dev/null || { record_result "$id" fail "amy demote failed"; return; }
  deadline=$(( $(date +%s) + 90 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    wn_b_admin "$mls_gid" "$B_HEX" "$B_NPUB"; rc=$?
    [[ $rc -eq 1 ]] && break
    sleep 3
  done
  if [[ $rc -ne 1 ]]; then
    { printf 'wn admins after demote: '; wn_b --json groups admins "$mls_gid" 2>&1
      printf '\namy admins after demote: '; amy_a marmot group admins "$gid" 2>/dev/null; echo; } >>"$LOG_FILE"
    record_result "$id" fail "wn still lists B as admin, or its query failed (rc $rc)"; return
  fi

  # A non-admin's rename: wn must refuse it, and amy's name must not move.
  local out
  out=$(wn_b --json groups rename "$mls_gid" "renamed-by-demoted-61" 2>&1); rc=$?
  printf 'wn rename after demote: rc=%s %s\n' "$rc" "$out" >>"$LOG_FILE"
  sleep 8
  local name
  name=$(amy_a marmot group show "$gid" 2>/dev/null | jq -r '.name // empty')
  if [[ "$name" == "renamed-by-demoted-61" ]]; then
    record_result "$id" fail "amy applied a rename from demoted B"; return
  fi
  if [[ $rc -eq 0 ]] && printf '%s' "$out" | jq -e '.ok == true' >/dev/null 2>&1; then
    record_result "$id" fail "wn accepted a rename from demoted B (amy kept '$name')"; return
  fi
  record_result "$id" pass
}

test_62_invite_decline() {
  banner "Test 62 — B declines amy's invite; amy commits B's departure"
  local id="62 invite decline"
  local out gid mls_gid ignore b_gid
  ignore=$(snapshot_invites B)
  out=$(amy_json marmot group create --name "Interop-Decline") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  mls_gid=$(printf '%s' "$out" | jq -r '.mls_group_id // empty')
  amy_json marmot group add "$gid" "$B_NPUB" >/dev/null || { record_result "$id" fail "amy add failed"; return; }
  b_gid=$(wait_for_invite B 60 "$ignore") || { record_result "$id" fail "B got no invite"; return; }
  wn_b groups decline "$b_gid" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn groups decline failed"; return; }

  local deadline=$(( $(date +%s) + 120 )) members=""
  while [[ $(date +%s) -lt $deadline ]]; do
    members=$(amy_a marmot group members "$gid" 2>/dev/null | jq -r '[.members[]?.pubkey] | join(",")')
    [[ -n "$members" && "$members" != *"$B_HEX"* ]] && break
    sleep 3
  done
  if [[ -z "$members" || "$members" == *"$B_HEX"* ]]; then
    record_result "$id" fail "amy still lists B after the decline (members: ${members:-<no answer>})"; return
  fi
  local state
  state=$(wn_b --json groups show "$b_gid" 2>/dev/null | jq -r '.result.group.self_membership // empty')
  info "B after decline: self_membership=${state:-<none>}"
  if [[ "$state" == member ]]; then
    record_result "$id" fail "wn still reads B as a member"; return
  fi
  record_result "$id" pass "B: self_membership=${state:-<group gone>}"
}

# Polls cannot start at wn (MDK reserves kinds 1068/1018 and `wn` has no poll
# verb), so this checks the half that can be: wn receives amy's poll and vote as
# the events White Noise renders, with the option and response tags intact.
test_63_poll_amy_to_wn() {
  banner "Test 63 — amy's poll and vote reach wn (raw receipt)"
  local id="63 poll amy->wn"
  local gid mls_gid
  read -r gid mls_gid < <(amy_founded_group "Interop-Poll") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "B never joined amy's group"; return; }

  local poll vote
  poll=$(amy_json marmot message poll "$gid" "lunch-63?" "tacos" "pizza" | jq -r '.inner_event_id // empty')
  [[ -n "$poll" ]] || { record_result "$id" fail "amy poll failed"; return; }
  local deadline=$(( $(date +%s) + 90 )) row=""
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(wn_b --json messages list "$mls_gid" --limit 50 2>/dev/null | jq_list messages \
          | jq -c --arg p "$poll" 'select((.message_id // .id) == $p)' | tail -n 1)
    [[ -n "$row" ]] && break
    sleep 3
  done
  printf 'wn row for the poll: %s\n' "${row:-<none>}" >>"$LOG_FILE"
  if [[ -z "$row" ]]; then
    record_result "$id" fail "wn never listed amy's poll $poll"; return
  fi
  if ! printf '%s' "$row" | jq -e '(.kind // 1068) == 1068
        and ([.tags[]? | select(.[0] == "option") | .[2]] | index("tacos") != null and index("pizza") != null)' >/dev/null 2>&1; then
    record_result "$id" fail "wn's poll row lacks kind 1068 or the option tags: $row"; return
  fi

  vote=$(amy_json marmot message vote "$gid" "$poll" "1" | jq -r '.inner_event_id // empty')
  [[ -n "$vote" ]] || { record_result "$id" fail "amy vote failed"; return; }
  deadline=$(( $(date +%s) + 90 )); row=""
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(wn_b --json messages list "$mls_gid" --limit 50 2>/dev/null | jq_list messages \
          | jq -c --arg v "$vote" 'select((.message_id // .id) == $v)' | tail -n 1)
    [[ -n "$row" ]] && break
    # A client may fold a vote into its poll rather than list it as a row.
    wn_b --json messages timeline list "$mls_gid" --limit 50 2>/dev/null | grep -q "$vote" && { row='{"folded":true}'; break; }
    sleep 3
  done
  printf 'wn row for the vote: %s\n' "${row:-<none>}" >>"$LOG_FILE"
  [[ -n "$row" ]] || { record_result "$id" fail "wn never received amy's vote $vote"; return; }
  if [[ "$row" != '{"folded":true}' ]] && ! printf '%s' "$row" | jq -e \
      --arg p "$poll" '[.tags[]? | select(.[0] == "e") | .[1]] | index($p) != null' >/dev/null 2>&1; then
    record_result "$id" fail "wn's vote row does not reference the poll: $row"; return
  fi
  record_result "$id" pass
}

# Real media, not random octet-streams: a PNG with its dimensions, and wn's
# multi-attachment message (image, PDF, audio in one kind 9).
make_png() { # make_png <path> <width> <height>: a valid RGB PNG, one colour
  python3 -I - "$1" "$2" "$3" <<'PY'
import sys, struct, zlib
p, w, h = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
raw = b"".join(b"\x00" + b"\x30\x80\xd0" * w for _ in range(h))
def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
open(p, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                    + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
PY
}

test_64_png_amy_to_wn() {
  banner "Test 64 — amy sends a real PNG; wn reads its type and dimensions"
  local id="64 png amy->wn"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi
  local gid mls_gid
  read -r gid mls_gid < <(media_group) || true
  [[ -n "${gid:-}" ]] || { record_result "$id" fail "could not build the media group"; return; }
  media_policy_committed "$gid" || { record_result "$id" fail "amy could not commit the media policy"; return; }

  local png="$STATE_DIR/real-64.png"
  make_png "$png" 40 30
  local sent
  sent=$(amy_json marmot media send "$gid" "$png" --mime image/png --caption "png-from-amy-64" --server "$BLOSSOM_URL/") || {
    record_result "$id" fail "amy media send failed"; return; }
  [[ "$(printf '%s' "$sent" | jq -r '.dim // empty')" == "40x30" ]] || {
    record_result "$id" fail "amy did not put dim 40x30 on its imeta: $sent"; return; }
  local mid; mid=$(printf '%s' "$sent" | jq -r '.inner_event_id // .event_id // empty')
  local deadline=$(( $(date +%s) + 120 )) row=""
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(wn_b_row "$mls_gid" "$mid")
    [[ -n "$row" ]] && printf '%s' "$row" | jq -e '(.media // []) | length > 0' >/dev/null 2>&1 && break
    sleep 3
  done
  printf 'wn row for the png: %s\n' "${row:-<none>}" >>"$LOG_FILE"
  if ! printf '%s' "$row" | jq -e '[.media | .. | strings] | any(. == "m image/png") and any(. == "dim 40x30")' >/dev/null 2>&1; then
    record_result "$id" fail "wn's media entry lacks image/png or 40x30 (row in the log)"; return
  fi
  record_result "$id" pass
}

test_65_multi_attachment_wn_to_amy() {
  banner "Test 65 — wn sends a PNG, a PDF and an Ogg in one message; amy opens all three"
  local id="65 multi-attachment wn->amy"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi
  local gid mls_gid
  read -r gid mls_gid < <(media_group) || true
  [[ -n "${gid:-}" ]] || { record_result "$id" fail "could not build the media group"; return; }
  media_policy_committed "$gid" || { record_result "$id" fail "amy could not commit the media policy"; return; }

  local png="$STATE_DIR/multi-65.png" pdf="$STATE_DIR/multi-65.pdf" ogg="$STATE_DIR/multi-65.ogg"
  make_png "$png" 16 9
  printf '%%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj 2 0 obj<</Type/Pages/Kids[]/Count 0>>endobj\ntrailer<</Root 1 0 R>>\n%%%%EOF\n' >"$pdf"
  { printf 'OggS\0\2'; head -c 512 /dev/urandom; } >"$ogg"
  wn_b media upload "$mls_gid" "$png" "$pdf" "$ogg" --send --message "three-attachments-65" \
      --server "$BLOSSOM_URL/" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn media upload of three files failed"; return; }

  local deadline=$(( $(date +%s) + 150 )) event_id=""
  while [[ $(date +%s) -lt $deadline ]]; do
    event_id=$(amy_a marmot message list "$gid" --limit 50 2>/dev/null | jq_list messages \
                 | jq -r 'select((.content // "") | contains("three-attachments-65")) | .event_id' | head -n 1)
    [[ -n "$event_id" && "$event_id" != null ]] && break
    sleep 5
  done
  [[ -n "$event_id" && "$event_id" != null ]] || { record_result "$id" fail "amy never received wn's message"; return; }

  local i src got m out bad=""
  for i in 0 1 2; do
    case $i in 0) src=$png ;; 1) src=$pdf ;; 2) src=$ogg ;; esac
    out="$STATE_DIR/multi-65-got-$i"
    got=$(amy_json marmot media get "$gid" "$event_id" --out "$out" --index "$i") || { bad+=" #$i: amy media get failed"; continue; }
    m=$(printf '%s' "$got" | jq -r '.m // empty')
    [[ "$(sha256sum "$out" | cut -d' ' -f1)" == "$(sha256sum "$src" | cut -d' ' -f1)" ]] || bad+=" #$i: bytes differ ($m)"
    printf 'attachment %s: %s\n' "$i" "$got" >>"$LOG_FILE"
    case $i in
      0) [[ "$m" == image/png ]] || bad+=" #0 m=$m" ;;
      1) [[ "$m" == application/pdf ]] || bad+=" #1 m=$m" ;;
      2) [[ "$m" == audio/ogg ]] || bad+=" #2 m=$m" ;;
    esac
  done
  if [[ -n "$bad" ]]; then record_result "$id" fail "${bad# }"; return; fi
  record_result "$id" pass
}

# Voice notes as both apps record them: AAC in an MPEG-4 file whose brand is `isom` (Android's
# MediaRecorder MPEG_4, Amethyst's VoiceMessageRecorder and White Noise's alike), declared
# audio/mp4. MDK sniffs those bytes as MP4 video, not M4A, and takes the declaration as long as it
# names an audio or video type; White Noise 2026.12.21 plays such a note (whitenoise-android#5793)
# and keeps it as audio when forwarded (#5802), so the declared type is what must cross intact.
make_voice_note() { # make_voice_note <path>: two seconds of AAC tone in an isom MP4
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "sine=frequency=440:duration=2" \
    -c:a aac -b:a 64k -f mp4 -brand isom "$1" </dev/null
}

test_147_voice_note_amy_to_wn() {
  banner "Test 147 — amy sends an AAC voice note (audio/mp4); wn keeps the type and decrypts it"
  local id="147 voice note amy->wn"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi
  command -v ffmpeg >/dev/null 2>&1 || { record_result "$id" skip "no ffmpeg to record a voice note"; return; }
  local gid mls_gid
  read -r gid mls_gid < <(media_group) || true
  [[ -n "${gid:-}" ]] || { record_result "$id" fail "could not build the media group"; return; }
  media_policy_committed "$gid" || { record_result "$id" fail "amy could not commit the media policy"; return; }

  local src="$STATE_DIR/voice-147.m4a"
  make_voice_note "$src" || { record_result "$id" fail "ffmpeg could not make the voice note"; return; }
  local sent
  sent=$(amy_json marmot media send "$gid" "$src" --mime audio/mp4 --caption "voice-from-amy-147" --server "$BLOSSOM_URL/") || {
    record_result "$id" fail "amy media send failed"; return; }
  local mid; mid=$(printf '%s' "$sent" | jq -r '.inner_event_id // .event_id // empty')
  # amy strips the recording's metadata before it encrypts it: the hash is of what it sent.
  local want; want=$(printf '%s' "$sent" | jq -r '.plaintext_sha256 // empty')

  local deadline=$(( $(date +%s) + 120 )) row=""
  while [[ $(date +%s) -lt $deadline ]]; do
    row=$(wn_b_row "$mls_gid" "$mid")
    [[ -n "$row" ]] && printf '%s' "$row" | jq -e '(.media // []) | length > 0' >/dev/null 2>&1 && break
    wn_b sync >/dev/null 2>&1 || true
    sleep 3
  done
  printf 'wn row for the voice note: %s\n' "${row:-<none>}" >>"$LOG_FILE"
  if ! printf '%s' "$row" | jq -e '[.media | .. | strings] | any(. == "m audio/mp4")' >/dev/null 2>&1; then
    record_result "$id" fail "wn's media entry is not audio/mp4 (row in the log)"; return
  fi
  local out="$STATE_DIR/voice-147-at-wn.m4a" ok=1
  deadline=$(( $(date +%s) + 120 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    if wn_b media download "$mls_gid" "$want" --output "$out" >>"$LOG_FILE" 2>&1; then ok=0; break; fi
    sleep 5
  done
  [[ "$ok" -eq 0 ]] || { record_result "$id" fail "wn could not download the voice note"; return; }
  [[ "$(sha256sum "$out" | cut -d' ' -f1)" == "$want" ]] || { record_result "$id" fail "wn decrypted different bytes"; return; }
  ffmpeg -hide_banner -v error -xerror -i "$out" -f null - >>"$LOG_FILE" 2>&1 || {
    record_result "$id" fail "the voice note wn decrypted does not play"; return; }
  record_result "$id" pass
}

test_148_voice_note_wn_to_amy() {
  banner "Test 148 — wn sends an AAC voice note (audio/mp4); amy keeps the type and decrypts it"
  local id="148 voice note wn->amy"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi
  command -v ffmpeg >/dev/null 2>&1 || { record_result "$id" skip "no ffmpeg to record a voice note"; return; }
  local gid mls_gid
  read -r gid mls_gid < <(media_group) || true
  [[ -n "${gid:-}" ]] || { record_result "$id" fail "could not build the media group"; return; }
  media_policy_committed "$gid" || { record_result "$id" fail "amy could not commit the media policy"; return; }

  local src="$STATE_DIR/voice-148.m4a"
  make_voice_note "$src" || { record_result "$id" fail "ffmpeg could not make the voice note"; return; }
  wn_b media upload "$mls_gid" "$src" --media-type audio/mp4 --send --message "voice-from-wn-148" \
      --server "$BLOSSOM_URL/" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn media upload failed"; return; }

  local deadline=$(( $(date +%s) + 150 )) event_id=""
  while [[ $(date +%s) -lt $deadline ]]; do
    event_id=$(amy_a marmot message list "$gid" --limit 50 2>/dev/null | jq_list messages \
                 | jq -r 'select((.content // "") | contains("voice-from-wn-148")) | .event_id' | head -n 1)
    [[ -n "$event_id" && "$event_id" != null ]] && break
    sleep 5
  done
  [[ -n "$event_id" && "$event_id" != null ]] || { record_result "$id" fail "amy never received wn's voice note"; return; }
  local out="$STATE_DIR/voice-148-at-amy.m4a" got
  got=$(amy_json marmot media get "$gid" "$event_id" --out "$out" --index 0) || { record_result "$id" fail "amy media get failed"; return; }
  printf 'voice note at amy: %s\n' "$got" >>"$LOG_FILE"
  local m; m=$(printf '%s' "$got" | jq -r '.m // empty')
  [[ "$m" == audio/mp4 ]] || { record_result "$id" fail "amy read the voice note as ${m:-no type}, not audio/mp4"; return; }
  [[ "$(sha256sum "$out" | cut -d' ' -f1)" == "$(sha256sum "$src" | cut -d' ' -f1)" ]] || {
    record_result "$id" fail "amy decrypted different bytes"; return; }
  record_result "$id" pass
}

# B goes offline (wnd stopped, its data kept) while amy sends, renames and adds
# C; B comes back and must catch up on all of it, as a phone does every morning.
test_66_offline_catch_up_amy_to_wn() {
  banner "Test 66 — wn offline while amy sends, renames, adds C; wn catches up"
  local id="66 offline catch-up amy->wn"
  local gid mls_gid
  read -r gid mls_gid < <(amy_founded_group "Interop-Offline") || true
  [[ -n "${gid:-}" && -n "${mls_gid:-}" ]] || { record_result "$id" fail "B never joined amy's group"; return; }

  local pid; pid=$(cat "$B_DIR/pid" 2>/dev/null || true)
  [[ -n "$pid" ]] || { record_result "$id" fail "no B daemon pid"; return; }
  kill "$pid" 2>/dev/null; sleep 2; kill -9 "$pid" 2>/dev/null || true
  rm -f "$B_DIR/pid"

  local i why="" c_ignore c_gid
  for i in 1 2 3 4 5; do
    amy_json marmot message send "$gid" "while-b-offline-66-$i" >/dev/null || why="amy send $i failed"
  done
  amy_json marmot group rename "$gid" "Interop-Offline-renamed" >/dev/null || why="${why:+$why; }amy rename failed"
  c_ignore=$(snapshot_invites C)
  amy_json marmot group add "$gid" "$C_NPUB" >/dev/null || why="${why:+$why; }amy add C failed"
  if c_gid=$(wait_for_invite C 60 "$c_ignore"); then wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1 || true; fi

  WN_KEEP_DATA=1 start_daemon B "$B_DIR" "$B_SOCKET"
  [[ -z "$why" ]] || { record_result "$id" fail "$why"; return; }

  local missing=""
  for i in 1 2 3 4 5; do
    wait_for_message B "$mls_gid" "while-b-offline-66-$i" 120 || missing+=" $i"
  done
  [[ -z "$missing" ]] || { record_result "$id" fail "B never caught up on message(s)$missing"; return; }
  wn_group_field_becomes "$mls_gid" '.group.profile.name // empty' "Interop-Offline-renamed" 90 || {
    record_result "$id" fail "B never caught up on the rename"; return; }
  local deadline=$(( $(date +%s) + 90 )) rc=2
  while [[ $(date +%s) -lt $deadline ]]; do
    wn_lists b "$mls_gid" members "$C_HEX"; rc=$?
    [[ $rc -eq 0 ]] && break
    sleep 3
  done
  [[ $rc -eq 0 ]] || { record_result "$id" fail "B never caught up on C's add (rc $rc)"; return; }
  record_result "$id" pass
}

# Routing. With one shared relay a Welcome sent to the wrong place still arrives,
# so nothing here could fail. C moves its inbox list (10050) to a second relay,
# R2; amy must find C's KeyPackage on the shared relay and gift-wrap the Welcome
# to R2, the relay White Noise reads.
test_67_welcome_routed_to_inbox_relay() {
  banner "Test 67 — amy routes the Welcome to C's inbox relay on a second relay"
  local id="67 welcome to inbox relay"
  local r2_port="${RELAY2_PORT:-$(( RELAY_PORT + 3 ))}"
  # In an isolated namespace with a global-unicast address on lo (tools/interop-ci/netns-run.sh
  # --addr 192.0.1.2/32), the inbox relay can sit on an address amy dials for another user.
  # Not TEST-NET: quartz's isDialableFromOthers refuses the documentation blocks.
  local routable=""
  if [[ "${NETNS_ISOLATED:-0}" == 1 ]]; then routable=$(detect_routing_host 2>/dev/null || true); fi
  if [[ -n "$routable" ]]; then
    _test_67_routable "$id" "$r2_port" "$routable"
    return
  fi
  local r2="ws://$RELAY_HOST:$r2_port"
  if ! ( RELAY_PORT=$r2_port RELAY_URL=$r2 RELAY_DATA="$STATE_DIR/relay2"; start_local_relay ) >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "the second relay did not start on $r2"; return
  fi
  _test_67_body "$id" "$r2"
  # Put C back on the shared relay alone, and stop R2.
  wn_c relays add --type inbox "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true
  wn_c relays remove --type inbox "$r2" >>"$LOG_FILE" 2>&1 || true
  ( RELAY_DATA="$STATE_DIR/relay2"; stop_local_relay ) >>"$LOG_FILE" 2>&1 || true
}

# Test 67 on a routable address. MDK refuses a plain ws:// relay that is not loopback
# (transport-nostr's safety rules), and amy refuses another user's loopback relay, so
# no single URL suits both. R2 listens on every address of the namespace; a fresh wn
# account X reads its inbox from R2 by its loopback name, while X's kind 10050, signed
# by amy holding the same key, names R2 by that routable address. amy A must then send
# the Welcome to ws://<routable>:R2 — a relay it dials as it would a stranger's.
_test_67_routable() {
  local id="$1" r2_port="$2" ip="$3"
  local r2_lo="ws://$RELAY_HOST:$r2_port" r2_pub="ws://$ip:$r2_port"
  # AMY_LOCAL_ONLY refuses this host like any public one; in this namespace it is lo.
  export AMY_ALLOW_HOSTS="${AMY_ALLOW_HOSTS:+$AMY_ALLOW_HOSTS,}$ip"
  if ! ( RELAY_PORT=$r2_port RELAY_URL=$r2_lo RELAY_BIND=0.0.0.0 RELAY_DATA="$STATE_DIR/relay2"; start_local_relay ) >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "the second relay did not start on 0.0.0.0:$r2_port"; return
  fi
  local X_DIR="$STATE_DIR/X67" X_SOCKET key nsec x_npub x_hex
  X_SOCKET="$(short_socket_path "$X_DIR/wnd.sock")"
  wn_x() { "$WN_BIN" --socket "$X_SOCKET" "$@"; }
  amy_x67() { HOME="$STATE_DIR" "$AMY_BIN" --account X67 --secret-backend plaintext --json "$@"; }
  _stop_x67() {
    local pid; pid=$(cat "$X_DIR/pid" 2>/dev/null || true)
    [[ -n "$pid" ]] && { kill "$pid" 2>/dev/null; sleep 1; kill -9 "$pid" 2>/dev/null; }
    rm -f "$X_DIR/pid"
    ( RELAY_DATA="$STATE_DIR/relay2"; stop_local_relay ) >>"$LOG_FILE" 2>&1 || true
  }
  key=$("$AMY_BIN" --json key generate) || { record_result "$id" fail "amy key generate failed"; _stop_x67; return; }
  nsec=$(printf '%s' "$key" | jq -r '.nsec'); x_npub=$(printf '%s' "$key" | jq -r '.npub'); x_hex=$(printf '%s' "$key" | jq -r '.pubkey')
  mkdir -p "$X_DIR/logs"
  start_daemon X67 "$X_DIR" "$X_SOCKET"
  printf '%s\n' "$nsec" | wn_x login --nsec-stdin --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn login for X failed"; _stop_x67; return; }
  wn_x relays add --type nip65 "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true
  wn_x relays add --type key_package "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true
  wn_x relays add --type inbox "$r2_lo" >>"$LOG_FILE" 2>&1 || true
  wn_x relays remove --type inbox "$RELAY_URL" >>"$LOG_FILE" 2>&1 || true
  wn_x keys publish >>"$LOG_FILE" 2>&1 || warn "wn keys publish for X failed"
  sleep 3
  # The same key, in amy, publishes X's inbox list under the routable name — after wn's,
  # so it is the newest kind 10050 on R1.
  amy_x67 init --nsec "$nsec" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "amy init X failed"; _stop_x67; return; }
  nsec=""
  amy_x67 event --kind 10050 --tags "[[\"relay\",\"$r2_pub/\"]]" --relay "$RELAY_URL" >>"$LOG_FILE" 2>&1 \
    || { record_result "$id" fail "amy could not publish X's kind 10050"; _stop_x67; return; }
  local out gid
  out=$(amy_json marmot group create --name "Interop-Routing-67") || { record_result "$id" fail "amy create failed"; _stop_x67; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  out=$(amy_json marmot group add "$gid" "$x_npub") || { record_result "$id" fail "amy could not add X"; _stop_x67; return; }
  printf 'amy group add (routable): %s\n' "$out" >>"$LOG_FILE"
  if ! printf '%s' "$out" | jq -e --arg u "$r2_pub/" '(.results[0].welcome_targets // []) | index($u) != null' >/dev/null 2>&1; then
    record_result "$id" fail "amy did not target X's inbox $r2_pub (targets: $(printf '%s' "$out" | jq -c '.results[0].welcome_targets'))"; _stop_x67; return
  fi
  local deadline=$(( $(date +%s) + 30 )) f n=0
  while [[ $(date +%s) -lt $deadline ]]; do
    # No --since: a gift wrap's created_at is randomized into the past (NIP-59), and X is new.
    f=$(amy_a fetch --relay "$r2_pub" --kind 1059 --tag "p=$x_hex" --timeout 5 2>/dev/null)
    n=$(printf '%s' "$f" | jq -r '.count // (.events | length) // 0' 2>/dev/null)
    [[ "${n:-0}" -ge 1 ]] && break
    sleep 3
  done
  [[ "${n:-0}" -ge 1 ]] || { record_result "$id" fail "no gift-wrapped Welcome for X on $r2_pub"; _stop_x67; return; }
  local x_gid="" raw
  deadline=$(( $(date +%s) + 90 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    raw=$(wn_x --json groups invites 2>/dev/null || true)
    x_gid=$(printf '%s' "$raw" | jq_list invites | head -n 1 | jq_group_id 2>/dev/null)
    [[ -n "$x_gid" ]] && break
    sleep 3
  done
  [[ -n "$x_gid" ]] || { record_result "$id" fail "wn X never received the Welcome from its inbox relay"; _stop_x67; return; }
  wn_x groups accept "$x_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "routed-67" >/dev/null || true
  local got=""
  deadline=$(( $(date +%s) + 90 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    got=$(wn_x --json messages list "$x_gid" --limit 20 2>/dev/null | jq_list messages | jq -r 'select((.plaintext // "") | contains("routed-67")) | "x"' 2>/dev/null | head -n 1)
    [[ -n "$got" ]] && break
    sleep 3
  done
  _stop_x67
  [[ -n "$got" ]] || { record_result "$id" fail "X joined but never got amy's message"; return; }
  record_result "$id" pass "$n Welcome wrap(s) on $r2_pub (isolated namespace); X joined and read amy's message"
}

_test_67_body() {
  local id="$1" r2="$2" t0 n
  # Only the inbox list moves: wn has no verb for its KeyPackage relay list, so
  # C's KeyPackage stays on R1, where amy finds it; the Welcome must go to R2.
  wn_c relays add --type inbox "$r2" >>"$LOG_FILE" 2>&1 \
    && wn_c relays remove --type inbox "$RELAY_URL" >>"$LOG_FILE" 2>&1 || {
    record_result "$id" fail "could not move C's inbox list to R2"; return; }
  sleep 3
  t0=$(date +%s)
  local out gid c_ignore c_gid
  c_ignore=$(snapshot_invites C)
  out=$(amy_json marmot group create --name "Interop-Routing") || { record_result "$id" fail "amy create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id // empty')
  out=$(amy_json marmot group add "$gid" "$C_NPUB") || { record_result "$id" fail "amy could not add C"; return; }
  printf 'amy group add: %s\n' "$out" >>"$LOG_FILE"
  # amy never dials a relay on this machine or its LAN that someone ELSE's list
  # names (commons/relays/OthersRelays.kt): here every relay is loopback, so it
  # must withhold C's inbox and keep the Welcome on the group's own relays.
  # Routing to a real second inbox relay needs a routable host: a gap here.
  if printf '%s' "$out" | jq -e '.results[0].welcome_inbox_withheld == true and ((.results[0].welcome_targets // []) | index("'"$r2"'/") == null)' >/dev/null 2>&1; then
    record_result "$id" gap "amy withholds a loopback inbox named by another user (by design), so a loopback run cannot route to R2; it kept the Welcome on the group relays"
    return
  fi
  local deadline=$(( $(date +%s) + 30 )) f
  while [[ $(date +%s) -lt $deadline ]]; do
    f=$(amy_a fetch --relay "$r2" --kind 1059 --tag "p=$C_HEX" --since "$t0" --timeout 5 2>/dev/null)
    n=$(printf '%s' "$f" | jq -r '.count // (.events | length) // 0' 2>/dev/null)
    [[ "${n:-0}" -ge 1 ]] && break
    sleep 3
  done
  if [[ "${n:-0}" -lt 1 ]]; then
    { printf 'R2 fetch: %s\nR1 fetch: ' "$f"
      amy_a fetch --relay "$RELAY_URL" --kind 1059 --tag "p=$C_HEX" --since "$t0" --timeout 5 2>/dev/null | head -c 600
      printf '\nC inbox list as amy sees it: '
      amy_a fetch --relay "$RELAY_URL" --kind 10050 --author "$C_HEX" --timeout 5 2>/dev/null | head -c 800; echo; } >>"$LOG_FILE"
    record_result "$id" fail "no gift-wrapped Welcome for C on its inbox relay $r2"; return
  fi
  c_gid=$(wait_for_invite C 90 "$c_ignore") || { record_result "$id" fail "C never received the Welcome on R2"; return; }
  wn_c groups accept "$c_gid" >>"$LOG_FILE" 2>&1 || true
  amy_json marmot message send "$gid" "routed-67" >/dev/null || true
  wait_for_message C "$c_gid" "routed-67" 90 || { record_result "$id" fail "C joined but never got amy's message"; return; }
  record_result "$id" pass "$n Welcome wrap(s) on R2"
}
