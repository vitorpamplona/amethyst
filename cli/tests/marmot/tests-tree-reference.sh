# shellcheck shell=bash
#
# tests-tree-reference.sh — tests 70 and 71.
# Focus: a Welcome that carries its ratchet tree by reference
# (`features/ratchet-tree-reference.md`, `0xf2e1`, MDK ≥ 0.24): the inviter seals
# the tree under a key exported from the new epoch, stores the blob on Blossom and
# names it in the kind 444's `ratchet_tree` tag; the invitee fetches it, checks its
# hash and opens it before it joins.
#
# amy sends by reference only to KeyPackages that advertise `0xf2e1`, and only
# when the Welcome is large, unless `AMY_MARMOT_TREE_REFERENCE=always` (what this
# test sets). The blob goes to the group's default blob endpoint first, so the test
# sets the group's media policy to the loopback Blossom store.

# MDK from #4325 (0.24) fetches an invitation's tree automatically only from the
# deployment's own Blossom servers (White Noise's public ones) and holds a Welcome naming any
# other host until the user consents (accept_external_tree_invite, in MDK's app bindings);
# wn-cli has no verb for that consent, so wn cannot join from the loopback store here.
wn_holds_external_trees() {
  local v; v=$("$WN_BIN" --version 2>/dev/null | awk '{print $2}')
  [[ "$(printf '%s\n0.24\n' "${v%%-*}" | sort -V | head -n1)" == "0.24" ]]
}
# wn's version (0.24.0-dev) and its minor number (24).
wn_version() { "$WN_BIN" --version 2>/dev/null | awk '{print $2}'; }
wn_minor() { local v; v=$(wn_version); v=${v#*.}; printf '%s' "${v%%.*}"; }
WN_TREE_CONSENT_GAP="MDK >= 0.24 (#4325) holds a Welcome whose tree is on a non-deployment Blossom host until the user consents; wn-cli has no verb to consent"

# How many blobs the loopback Blossom store holds.
tree_ref_blob_count() {
  find "$STATE_DIR/blossom/blobs" -type f 2>/dev/null | wc -l | tr -d ' '
}

test_70_tree_by_reference_amy_to_wn() {
  banner "Test 70 — amy invites two wn accounts with the ratchet tree by reference"
  local id="70 tree by reference amy->wn"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi

  # Both invitees must advertise 0xf2e1 (MDK >= 0.23), else amy (rightly) sends the
  # tree inline: a gap of that MDK, recorded as such, not a pass.
  local caps who
  for who in "$B_NPUB" "$C_NPUB"; do
    caps=$(amy_json marmot key-package check "$who" 2>/dev/null || true)
    printf 'KP of %s: %s\n' "$who" "$caps" >>"$LOG_FILE"
    if ! printf '%s' "$caps" | jq -e '(.mls_extensions // []) | index("0xf2e1")' >/dev/null 2>&1; then
      record_result "$id" gap "this MDK's KeyPackages do not advertise 0xf2e1 (ratchet tree by reference needs MDK >= 0.23)"; return
    fi
  done

  local out gid mls_gid
  out=$(amy_json marmot group create --name "Interop-70") || { record_result "$id" fail "create failed"; return; }
  gid=$(printf '%s' "$out" | jq -r '.group_id')
  mls_gid=$(printf '%s' "$out" | jq -r '.mls_group_id')
  save_state GROUP_70 "$gid"
  save_state GROUP_70_MLS "$mls_gid"
  amy_json marmot media set-policy "$gid" "$BLOSSOM_URL/" >/dev/null || { record_result "$id" fail "could not set the media policy"; return; }

  local before after
  before=$(tree_ref_blob_count)
  AMY_MARMOT_TREE_REFERENCE=always amy_json marmot group add "$gid" "$B_NPUB" "$C_NPUB" >/dev/null || {
    record_result "$id" fail "amy group add failed"; return
  }
  # `amy marmot group add` commits one invitee at a time: one tree blob per Commit.
  after=$(tree_ref_blob_count)
  if (( after != before + 2 )); then
    record_result "$id" fail "expected a tree blob for each of the two Commits, Blossom went $before -> $after (did the KeyPackages advertise 0xf2e1?)"; return
  fi
  info "tree blob stored ($before -> $after)"

  # Each invitee joins from its own single-recipient Welcome and the shared blob.
  local b_gid c_gid
  if ! b_gid=$(wait_for_invite B 90); then
    if wn_holds_external_trees; then record_result "$id" gap "amy stored both blobs and sent both Welcomes; $WN_TREE_CONSENT_GAP"; return; fi
    record_result "$id" fail "B never received the invite"; return
  fi
  wn_b groups accept "$b_gid" >/dev/null 2>&1 || true
  if ! c_gid=$(wait_for_invite C 90); then record_result "$id" fail "C never received the invite"; return; fi
  wn_c groups accept "$c_gid" >/dev/null 2>&1 || true

  amy_json marmot message send "$gid" "tree-by-reference from amy" >/dev/null || { record_result "$id" fail "amy send failed"; return; }
  if ! wait_for_message B "$mls_gid" "tree-by-reference from amy" 90; then record_result "$id" fail "B never read amy's message (did it join?)"; return; fi
  if ! wait_for_message C "$mls_gid" "tree-by-reference from amy" 90; then record_result "$id" fail "C never read amy's message (did it join?)"; return; fi

  # The joiners hold the real tree: their own messages open on amy, and a Commit
  # from one of them (wn refreshes its leaf after a Welcome join) moves everyone.
  wn_b messages send "$mls_gid" "tree-by-reference from B" >/dev/null 2>&1 || warn "wn_b send returned nonzero"
  if ! amy_json marmot await message "$gid" --match "tree-by-reference from B" --timeout 60 >/dev/null; then
    record_result "$id" fail "amy never read B's message"; return
  fi
  wn_c messages send "$mls_gid" "tree-by-reference from C" >/dev/null 2>&1 || warn "wn_c send returned nonzero"
  if ! amy_json marmot await message "$gid" --match "tree-by-reference from C" --timeout 60 >/dev/null; then
    record_result "$id" fail "amy never read C's message"; return
  fi
  if ! wait_for_message B "$mls_gid" "tree-by-reference from C" 60; then
    record_result "$id" fail "B never read C's message"; return
  fi
  record_result "$id" pass
}

# test 71: the other way. MDK sends a tree by reference when the inline Welcome
# would not fit the invitee's inbox relay, as that relay's NIP-11 document states
# it. So the invitee here is a fresh amy account T whose only DM inbox (kind
# 10050) is a second loopback relay that advertises a small max_message_length;
# its other lists stay on $RELAY_URL. wn uploads the tree to the group's default
# blob endpoint, the loopback Blossom store.
TREE_REF_RELAY_HOST="${TREE_REF_RELAY_HOST:-127.0.0.3}"
TREE_REF_RELAY_PORT="${TREE_REF_RELAY_PORT:-$(( RELAY_PORT + 2 ))}"
TREE_REF_RELAY_URL="ws://$TREE_REF_RELAY_HOST:$TREE_REF_RELAY_PORT"
# Room for a Welcome without its tree, not for one with two MDK leaves inline: 16 KiB on
# 0x0001, 48 KiB on 0x0020, whose Welcome alone (ML-KEM and ML-DSA keys, signatures) is past 16.
tree_ref_relay_max() {
  if [[ -n "${TREE_REF_RELAY_MAX:-}" ]]; then printf '%s' "$TREE_REF_RELAY_MAX"
  elif declare -F pq_enabled >/dev/null && pq_enabled; then printf '49152'
  else printf '16384'
  fi
}

start_tree_ref_relay() {
  local home="$RELAY_DATA/home" logs="$RELAY_DATA/logs"
  mkdir -p "$home" "$logs"
  if (exec 3<>"/dev/tcp/$TREE_REF_RELAY_HOST/$TREE_REF_RELAY_PORT") 2>/dev/null; then
    warn "port $TREE_REF_RELAY_PORT already in use on $TREE_REF_RELAY_HOST"; return 1
  fi
  if [[ ! -d "$home/.amy/relay" ]]; then
    HOME="$home" "$AMY_BIN" --account relay --secret-backend plaintext --json init >"$logs/init-71.log" 2>&1 || return 1
  fi
  nohup env HOME="$home" "$AMY_BIN" --account relay --secret-backend plaintext \
    serve --host "$TREE_REF_RELAY_HOST" --port "$TREE_REF_RELAY_PORT" --max-message-length "$(tree_ref_relay_max)" \
    >"$logs/stdout-71.log" 2>"$logs/stderr-71.log" &
  echo "$!" >"$RELAY_DATA/pid-71"
  local deadline=$(( $(date +%s) + 60 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    if curl -sSf -m 1 -H 'Accept: application/nostr+json' "http://$TREE_REF_RELAY_HOST:$TREE_REF_RELAY_PORT/" >/dev/null 2>&1; then
      return 0
    fi
    kill -0 "$(cat "$RELAY_DATA/pid-71")" 2>/dev/null || break
    sleep 0.5
  done
  return 1
}

stop_tree_ref_relay() {
  local pid
  pid=$(cat "$RELAY_DATA/pid-71" 2>/dev/null || true)
  [[ -n "$pid" ]] && kill "$pid" 2>/dev/null
  rm -f "$RELAY_DATA/pid-71"
  return 0
}

amy_t() { HOME="$STATE_DIR" "$AMY_BIN" --account T --secret-backend plaintext --json "$@"; }

test_71_tree_by_reference_wn_to_amy() {
  banner "Test 71 — wn invites amy with the ratchet tree by reference"
  local id="71 tree by reference wn->amy"
  if [[ -z "${BLOSSOM_PID:-}" ]]; then record_result "$id" skip "no blossom blob store"; return; fi
  # MDK sends a tree by reference only from 0.24 (its inbox-relay size check); 0.23
  # joins from one but always sends inline. A gap of that MDK, not a pass.
  local wn_version
  wn_version=$("$WN_BIN" --version 2>/dev/null | awk '{print $2}')
  if [[ "$(printf '%s\n0.24\n' "${wn_version:-0}" | sort -V | head -n1)" != "0.24" ]]; then
    record_result "$id" gap "wn ${wn_version:-?} never sends a ratchet tree by reference (MDK >= 0.24)"; return
  fi
  if ! start_tree_ref_relay; then
    stop_tree_ref_relay
    record_result "$id" fail "the small-message relay never came up (see $RELAY_DATA/logs/stderr-71.log)"; return
  fi
  test_71_body "$id"
  stop_tree_ref_relay
}

test_71_body() {
  local id="$1" out t_npub
  out=$(amy_t init 2>>"$LOG_FILE") || { record_result "$id" fail "amy init T failed"; return; }
  t_npub=$(printf '%s' "$out" | jq -r '.npub')
  {
    amy_t relay add "$RELAY_URL"
    amy_t relay dm remove "$RELAY_URL"
    amy_t relay dm add "$TREE_REF_RELAY_URL"
    amy_t relay publish-lists
    amy_t marmot key-package publish
  } >>"$LOG_FILE" 2>&1
  printf 'T relay lists: %s\n' "$(amy_t relay list 2>/dev/null)" >>"$LOG_FILE"
  sleep 2

  local before after mls_gid
  before=$(tree_ref_blob_count)
  out=$(wn_b --json groups create "Interop-71" 2>>"$LOG_FILE") || { record_result "$id" fail "wn groups create failed"; return; }
  mls_gid=$(printf '%s' "$out" | jq_group_id)
  [[ -n "$mls_gid" ]] || { record_result "$id" fail "could not parse wn's group id"; return; }
  wn_b media set-endpoints "$mls_gid" "$BLOSSOM_URL" >>"$LOG_FILE" 2>&1 || { record_result "$id" fail "wn media set-endpoints failed"; return; }
  wn_b --json keys check "$t_npub" >>"$LOG_FILE" 2>&1 || true
  # Cell D: wn founded this chat on 0x0020, which the classical amy cannot join (tests-matrix.sh).
  if mx_wn_chat_excludes_amy; then
    if mx_wn_add_refused wn_b amy_t "$t_npub" "$mls_gid" "Interop-71"; then record_result "$id" pass "$MX_NOTE"; else record_result "$id" fail "$MX_NOTE"; fi
    return
  fi
  if ! wn_b groups add-members "$mls_gid" "$t_npub" >>"$LOG_FILE" 2>&1; then
    record_result "$id" fail "wn groups add-members T failed (see $LOG_FILE and B's wnd log)"; return
  fi

  local t_out t_gid
  t_out=$(amy_t marmot await group --name "Interop-71" --timeout 90 2>>"$LOG_FILE") || {
    record_result "$id" fail "T never joined wn's group"; return
  }
  t_gid=$(printf '%s' "$t_out" | jq -r '.group_id')
  after=$(tree_ref_blob_count)
  if (( after <= before )); then
    record_result "$id" fail "T joined, but wn stored no tree blob ($before -> $after): the Welcome went inline"; return
  fi
  info "T joined $t_gid from a referenced tree ($before -> $after blobs)"

  wn_b messages send "$mls_gid" "tree-by-reference from wn" >/dev/null 2>&1 || warn "wn send returned nonzero"
  if ! amy_t marmot await message "$t_gid" --match "tree-by-reference from wn" --timeout 60 >/dev/null 2>>"$LOG_FILE"; then
    record_result "$id" fail "T never read wn's message"; return
  fi
  amy_t marmot message send "$t_gid" "tree-by-reference from T" >/dev/null 2>>"$LOG_FILE" || { record_result "$id" fail "T send failed"; return; }
  if ! wait_for_message B "$mls_gid" "tree-by-reference from T" 90; then
    record_result "$id" fail "wn never read T's message"; return
  fi
  record_result "$id" pass
}
