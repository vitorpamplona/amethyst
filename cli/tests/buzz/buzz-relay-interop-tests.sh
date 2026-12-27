# shellcheck shell=bash
#
# buzz-relay-interop-tests.sh — the scenarios of buzz-relay-interop.sh. Sourced
# by it (needs amy_as, j, pass/fail/gap, HEX, RELAY, HTTP, psql_q, …).
#
# Where amy has no verb for something the app sends (thread replies, edits,
# reactions, deletes, the Buzz channel create), the event is built with
# `amy event` in exactly the shape the app's builder makes (the quartz builder
# named in each case), so the relay side is still checked, and the missing verb
# is recorded as a GAP row.

# Fetch helper: kind K events with tag filter T (e.g. d=UUID) as identity WHO,
# newline-separated JSON events in OUT.
fetch_as() {
  local who="$1" kind="$2" tag="$3"; shift 3
  amy_as "$who" fetch --kind "$kind" ${tag:+--tag "$tag"} --relay "$RELAY" --timeout 6 "$@"
}
# A tag's value from the first event in a fetch result: tagval NAME.
first_event() { printf '%s' "$OUT" | jq -c 'if type=="array" then .[0] elif .events then .events[0] else . end' 2>/dev/null; }

# ---------------------------------------------------------------------------
banner "1. AUTH on a cold socket"
# ---------------------------------------------------------------------------
# What an unauthenticated socket gets. amy's retry (Context.publish / drain with
# pendingOnAuthRequired) keys on the `auth-required:` prefix of these answers.
PROBE_EVENT=$(HOME="$STATE_DIR/home-B" "$AMY_BIN" --account B --secret-backend plaintext --json \
  event --kind 9 --content probe --tags '[["h","00000000-0000-4000-8000-000000000000"]]' 2>/dev/null | jq -c .event)
python3 "$SCRIPT_DIR/ws-probe.py" "$RELAY" \
  '["REQ","probe",{"kinds":[39000],"limit":1}]' \
  "[\"EVENT\",$PROBE_EVENT]" >"$LOG_DIR/ws-probe.out" 2>&1
cat "$LOG_DIR/ws-probe.out" >>"$LOG_FILE"
if grep -q '^\["AUTH"' "$LOG_DIR/ws-probe.out"; then
  pass auth-challenge "relay sends a NIP-42 challenge on connect"
else
  fail auth-challenge "no AUTH challenge: $(head -c 200 "$LOG_DIR/ws-probe.out")"
fi
REQ_ANS=$(grep -E '^\["(CLOSED|EOSE)","probe"' "$LOG_DIR/ws-probe.out" | head -n1)
OK_ANS=$(grep -E '^\["OK"' "$LOG_DIR/ws-probe.out" | head -n1)
info "unauthenticated REQ → $REQ_ANS"
info "unauthenticated EVENT → $OK_ANS"
if [[ "$OK_ANS" == *'false'*'auth-required'* ]]; then
  pass auth-event-refused "unauthenticated EVENT → OK false auth-required"
else
  fail auth-event-refused "unauthenticated EVENT answered: ${OK_ANS:-nothing}"
fi
if [[ "$REQ_ANS" == *CLOSED*auth-required* ]]; then
  pass auth-req-closed "unauthenticated REQ → CLOSED auth-required"
else
  # Buzz serves nothing to an unauthenticated socket: an EOSE (or silence) here is a regression.
  fail auth-req-closed "unauthenticated REQ answered '${REQ_ANS:-nothing}', not CLOSED auth-required"
fi

# ---------------------------------------------------------------------------
banner "2. Channels: create (stream / forum / announce)"
# ---------------------------------------------------------------------------
# 2a. The verb: `amy relaygroup create`. It sends a bare 9007 (no `name`), which
#     Buzz refuses before storage; the app's createRelayGroup puts the metadata
#     on the 9007 (CreateGroupEvent.build(name=, about=, visibility=, channelType=)).
amy_as A relaygroup create "$RELAY" --name "amy-verb-$RANDOM" --about "made by the verb"
VERB_GID=$(j '.group_id // empty'); VERB_RC=$RC
if [[ $RC -eq 0 && "$(j .published)" == "true" ]]; then
  pass create-verb "relaygroup create published on Buzz (group $VERB_GID)"
else
  # The relay's words for the 9007 the verb sends (bare, 16-hex id), and for the same with a UUID.
  amy_as A event --kind 9007 --relay "$RELAY" --tags "[[\"h\",\"$VERB_GID\"]]"
  WHY_HEX=$(last_reason A)
  amy_as A event --kind 9007 --relay "$RELAY" --tags "[[\"h\",\"$(new_uuid)\"]]"
  WHY_UUID=$(last_reason A)
  fail create-verb "relaygroup create rc=$VERB_RC published=$(j .published) $(last_err A); a bare 9007: '$WHY_HEX', with a UUID id: '$WHY_UUID'"
fi

# 2b. The app's shape, via amy event: UUID id + name/about/visibility/channel_type on the 9007.
create_channel() { # who name type visibility [extra-tags-json-fragment]
  local who="$1" name="$2" type="$3" vis="$4" extra="${5:-}"
  local id; id=$(new_uuid)
  amy_as "$who" event --kind 9007 --relay "$RELAY" \
    --tags "[[\"h\",\"$id\"],[\"name\",\"$name\"],[\"about\",\"$name about\"],[\"visibility\",\"$vis\"],[\"channel_type\",\"$type\"]$extra]"
  CREATED_ID="$id"
}
STREAM_NAME="stream-$RANDOM"
create_channel A "$STREAM_NAME" stream open
STREAM=$CREATED_ID
[[ $RC -eq 0 ]] && pass create-stream "9007 stream accepted ($STREAM)" || fail create-stream "rc=$RC $(last_err A)"
create_channel A "forum-$RANDOM" forum open
FORUM=$CREATED_ID
[[ $RC -eq 0 ]] && pass create-forum "9007 forum accepted ($FORUM)" || fail create-forum "rc=$RC $(last_err A)"
create_channel A "announce-$RANDOM" stream open
ANNOUNCE=$CREATED_ID
[[ $RC -eq 0 ]] || fail create-announce "rc=$RC $(last_err A)"
# Announce = open + join_role guest (owner/admin 9002).
amy_as A event --kind 9002 --relay "$RELAY" --tags "[[\"h\",\"$ANNOUNCE\"],[\"join_role\",\"guest\"]]"
[[ $RC -eq 0 ]] && pass create-announce "join_role guest set on $ANNOUNCE" || fail create-announce "9002 join_role: rc=$RC $(last_err A)"
create_channel A "dupe-check" stream open
create_channel A "DUPE-CHECK" stream open
if [[ $RC -ne 0 ]] && last_reason A | grep -q 'already exists'; then
  pass create-dupe-name "second listed channel with the same name (case-insensitive) refused"
else
  fail create-dupe-name "duplicate listed name not refused (rc=$RC)"
fi

# 2c. Reads: relaygroup info / browse see the relay-signed 39000-39002.
amy_as B relaygroup info "$RELAY" "$STREAM"
if [[ "$(j .name)" == "$STREAM_NAME" ]]; then
  pass info-cross-user "B reads A's channel name via relaygroup info"
else
  fail info-cross-user "relaygroup info as B: name=$(j .name) rc=$RC"
fi
amy_as B relaygroup browse "$RELAY" --timeout 6
if [[ "$(j "[.groups[]?.group_id] | index(\"$STREAM\") != null")" == "true" ]]; then
  pass browse "browse lists the new channel ($(j .count) groups, $(j .unverified_dropped) unverified dropped)"
else
  fail browse "browse missing $STREAM: count=$(j .count) dropped=$(j .unverified_dropped)"
fi

# ---------------------------------------------------------------------------
banner "3. Metadata edit / rename / labels"
# ---------------------------------------------------------------------------
NEW_NAME="renamed-$RANDOM"
amy_as A relaygroup edit "$RELAY" "$STREAM" --name "$NEW_NAME" --about "new about"
[[ $RC -eq 0 ]] || fail edit-rename "relaygroup edit rc=$RC $(last_err A)"
amy_as B relaygroup info "$RELAY" "$STREAM"
if [[ "$(j .name)" == "$NEW_NAME" && "$(j .about)" == "new about" ]]; then
  pass edit-rename "relaygroup edit renamed the channel; B sees it"
else
  fail edit-rename "after edit B sees name=$(j .name) about=$(j .about)"
fi
# Labels: Buzz `t` tags on a 9002 are the channel's labels (the app's buzzLabels).
amy_as A event --kind 9002 --relay "$RELAY" --tags "[[\"h\",\"$STREAM\"],[\"t\",\"alpha\"],[\"t\",\"beta\"]]"
[[ $RC -eq 0 ]] || fail labels-set "9002 t labels rc=$RC $(last_err A)"
labels_of() { fetch_as "$1" 39000 "d=$2"; printf '%s' "$OUT" | jq -r '..|objects|select(.kind==39000)|.tags[]|select(.[0]=="t")|.[1]' 2>/dev/null | sort | tr '\n' ' '; }
L1=$(labels_of B "$STREAM")
[[ "$L1" == *alpha*beta* ]] && pass labels-set "39000 t tags: $L1" || fail labels-set "labels after set: '$L1'"
# A plain edit (about only) must keep the labels: relaygroup edit is Buzz-aware.
amy_as A relaygroup edit "$RELAY" "$STREAM" --about "about again"
L2=$(labels_of B "$STREAM")
if [[ "$L2" == "$L1" ]]; then
  pass labels-kept-by-edit "relaygroup edit --about kept labels ($L2)"
else
  fail labels-kept-by-edit "labels before '$L1' after '$L2' (rc=$RC $(last_err A))"
fi

# ---------------------------------------------------------------------------
banner "4. Join, join role, guests"
# ---------------------------------------------------------------------------
amy_as B relaygroup join "$RELAY" "$STREAM"
[[ $RC -eq 0 && "$(j .published)" == "true" ]] && pass join-stream "B joined $STREAM" || fail join-stream "rc=$RC $(last_err B)"
role_of() { # who-reads gid pubkey → role from 39002 p tag (or 39001)
  fetch_as "$1" 39002 "d=$2"
  # Buzz writes the role as the 4th value (`["p", pk, "", role]`), as quartz's buzzGuests reads it.
  printf '%s' "$OUT" | jq -r --arg p "$3" '..|objects|select(.kind==39002)|.tags[]|select(.[0]=="p" and .[1]==$p)|(.[3] // .[2] // "member")' 2>/dev/null | head -n1
}
R=$(role_of A "$STREAM" "${HEX[B]}")
[[ "$R" == "member" ]] && pass join-role-member "B is a member of the stream (39002 role '$R')" || fail join-role-member "B's 39002 role in stream: '$R'"

amy_as B relaygroup join "$RELAY" "$ANNOUNCE"
[[ $RC -eq 0 ]] || fail join-announce "rc=$RC $(last_err B)"
R=$(role_of A "$ANNOUNCE" "${HEX[B]}")
[[ "$R" == "guest" ]] && pass join-role-guest "self-join of an announce channel gives guest ('$R')" || fail join-role-guest "B's role in announce: '$R'"
fetch_as B 39000 "d=$ANNOUNCE"
JR=$(printf '%s' "$OUT" | jq -r '..|objects|select(.kind==39000)|.tags[]|select(.[0]=="join_role")|.[1]' 2>/dev/null | head -n1)
RESTR=$(printf '%s' "$OUT" | jq -r '..|objects|select(.kind==39000)|[.tags[]|.[0]]|index("restricted") != null' 2>/dev/null | head -n1)
[[ "$JR" == "guest" && "$RESTR" == "true" ]] && pass announce-39000 "39000 carries join_role=guest + restricted" || fail announce-39000 "join_role='$JR' restricted='$RESTR'"

amy_as B buzz post "$RELAY" "$ANNOUNCE" "guest trying to post"
if [[ $RC -ne 0 ]] && last_reason B | grep -q 'only members can post'; then
  pass guest-cannot-post "guest post refused: restricted: only members can post"
else
  fail guest-cannot-post "guest post rc=$RC $(last_err B)"
fi
amy_as A buzz post "$RELAY" "$ANNOUNCE" "announcement from the owner"
[[ $RC -eq 0 ]] && pass announce-owner-post "owner posts in announce channel" || fail announce-owner-post "rc=$RC $(last_err A)"
# Guest → member by a member/owner (kind 9000 role member).
amy_as A relaygroup put-user "$RELAY" "$ANNOUNCE" "${HEX[B]}" --buzz-role member
R=$(role_of A "$ANNOUNCE" "${HEX[B]}")
[[ $RC -eq 0 && "$R" == "member" ]] && pass guest-promoted "put-user --buzz-role member made B a member" || fail guest-promoted "rc=$RC role='$R'"
amy_as B buzz post "$RELAY" "$ANNOUNCE" "now I can post"
[[ $RC -eq 0 ]] && pass promoted-can-post "B posts after promotion" || fail promoted-can-post "rc=$RC $(last_err B)"

# ---------------------------------------------------------------------------
banner "5. Messages: post, thread reply, edit, react, delete"
# ---------------------------------------------------------------------------
amy_as A relaygroup message "$RELAY" "$STREAM" "plain nip29 kind 9 from A"
M_PLAIN=$(j '.event_id // empty')
[[ $RC -eq 0 ]] && pass post-relaygroup-message "relaygroup message accepted" || fail post-relaygroup-message "rc=$RC $(last_err A)"
amy_as A buzz post "$RELAY" "$STREAM" "buzz-shaped root from A"
ROOT=$(j '.event_id // empty')
[[ $RC -eq 0 ]] && pass post-buzz "buzz post accepted" || fail post-buzz "rc=$RC $(last_err A)"
amy_as B buzz post "$RELAY" "$STREAM" "hello from B"
M_B=$(j '.event_id // empty')
[[ $RC -eq 0 ]] && pass post-member "member B posts" || fail post-member "rc=$RC $(last_err B)"
amy_as B buzz read "$RELAY" "$STREAM" --limit 20
SEEN=$(j "[.messages[]?.id] | (index(\"$ROOT\") != null) and (index(\"$M_PLAIN\") != null)")
[[ "$SEEN" == "true" ]] && pass read-cross-user "B's buzz read sees A's two posts ($(j .count) messages)" || fail read-cross-user "B's read: count=$(j .count)"
amy_as C buzz read "$RELAY" "$STREAM" --limit 20
[[ $RC -eq 0 && "$(j "[.messages[]?.id] | index(\"$ROOT\") != null")" == "true" ]] \
  && pass read-non-member "non-member C reads an open channel" || fail read-non-member "C's read rc=$RC count=$(j .count)"

# Thread reply: `amy buzz reply` builds BuzzChatMessage.build(threadRoot=, replyTo=), the app's shape.
amy_as B buzz reply "$RELAY" "$STREAM" "$ROOT" "threaded reply from B"
REPLY=$(j '.event_id // empty')
[[ $RC -eq 0 && -n "$REPLY" ]] && pass reply-accepted "amy buzz reply accepted" || fail reply-accepted "rc=$RC $(last_err B)"
amy_as A fetch --kind 9 --tag "e=$ROOT" --relay "$RELAY" --timeout 6
R_TAGS=$(printf '%s' "$OUT" | jq -c "[..|objects|select(.id==\"$REPLY\")][0].tags // []" 2>/dev/null)
[[ "$(jq -r "[.[]|select(.[0]==\"e\" and .[1]==\"$ROOT\" and .[3]==\"reply\")]|length" <<<"$R_TAGS")" == "1" \
   && "$(jq -r "[.[]|select(.[0]==\"p\" and .[1]==\"${HEX[A]}\")]|length" <<<"$R_TAGS")" == "1" ]] \
  && pass reply-read "A fetches B's reply by #e: reply marker on the root, p on its author" || fail reply-read "reply tags $R_TAGS"
# A reply to a reply names the thread's root and its parent (NIP-10 root + reply), or the relay refuses.
amy_as A buzz reply "$RELAY" "$STREAM" "$REPLY" "nested reply from A"
NESTED=$(j '.event_id // empty')
amy_as C fetch --kind 9 --tag "e=$ROOT" --relay "$RELAY" --timeout 6
N_TAGS=$(printf '%s' "$OUT" | jq -c "[..|objects|select(.id==\"$NESTED\")][0].tags // []" 2>/dev/null)
[[ -n "$NESTED" && "$(jq -r "[.[]|select(.[0]==\"e\" and .[1]==\"$ROOT\" and .[3]==\"root\")]|length" <<<"$N_TAGS")" == "1" \
   && "$(jq -r "[.[]|select(.[0]==\"e\" and .[1]==\"$REPLY\" and .[3]==\"reply\")]|length" <<<"$N_TAGS")" == "1" ]] \
  && pass reply-nested "a nested amy reply carries root=$ROOT and reply=$REPLY, and the relay took it" || fail reply-nested "nested=$NESTED tags $N_TAGS"
amy_as B buzz reply "$RELAY" "$STREAM" "$(printf '%064d' 7)" "reply to nothing"
[[ $RC -ne 0 && "$(last_err B | jq -r .error)" == "not_found" ]] && pass reply-verb-unknown "amy buzz reply refuses a parent the relay does not serve" \
  || fail reply-verb-unknown "rc=$RC $(last_err B)"
# The relay's own check, with a raw event amy's verb would never build.
amy_as B event --kind 9 --content "reply to nothing" --relay "$RELAY" \
  --tags "[[\"h\",\"$STREAM\"],[\"e\",\"$(printf '%064d' 7)\",\"\",\"reply\"]]"
refused reply-unknown-parent B 'reply parent not found' "a raw reply to an unknown parent"

# Edit: `amy buzz edit` is StreamMessageEditEvent.build(channelId, target, text), kind 40003 [h][e].
amy_as B buzz edit "$RELAY" "$STREAM" "$M_B" "hello from B (edited)"
[[ $RC -eq 0 && "$(j .kind)" == "40003" ]] && pass edit-own "B edits own message (amy buzz edit, 40003)" || fail edit-own "rc=$RC $(last_err B)"
amy_as C buzz read "$RELAY" "$STREAM" --limit 50 --with-edits
EDITED=$(j ".messages[]? | select(.id==\"$M_B\") | .edited_content // empty")
[[ "$EDITED" == "hello from B (edited)" ]] && pass edit-own-read "C reads B's message with its edit applied" \
  || fail edit-own-read "C's read of $M_B: edited_content '$EDITED'"
amy_as C relaygroup join "$RELAY" "$STREAM"
amy_as C buzz edit "$RELAY" "$STREAM" "$M_B" "C hijacks"
refused edit-other-refused C 'not editable by you' "C editing B's message"

# Reaction: `amy buzz react` is the app's ReactionAction.reactTo: NIP-25 e/p/k plus the target's h.
amy_as C buzz react "$RELAY" "$STREAM" "$ROOT"
REACT=$(j '.event_id // empty')
[[ $RC -eq 0 && -n "$REACT" ]] && pass react "member C reacts (amy buzz react)" || fail react "rc=$RC $(last_err C)"
amy_as A fetch --kind 7 --tag "e=$ROOT" --relay "$RELAY" --timeout 6
RX=$(printf '%s' "$OUT" | jq -c "[..|objects|select(.id==\"$REACT\")][0] // {}" 2>/dev/null)
[[ "$(jq -r '.content' <<<"$RX")" == "+" && "$(jq -r "[.tags[]|select(.[0]==\"h\" and .[1]==\"$STREAM\")]|length" <<<"$RX")" == "1" ]] \
  && pass react-read "A sees C's reaction, h-scoped to the channel" || fail react-read "reaction $RX"
amy_as B buzz react "$RELAY" "$STREAM" "$ROOT" "🔥"
REACT2=$(j '.event_id // empty')
[[ $RC -eq 0 && -n "$REACT2" ]] && pass react-emoji "B reacts with an emoji" || fail react-emoji "rc=$RC $(last_err B)"

# Delete: `amy delete` (NIP-09 kind 5) on own message; admin delete 9005 by the owner (`amy buzz delete`).
amy_as B delete "$M_B" --relay "$RELAY"
[[ $RC -eq 0 ]] && pass delete-own-nip09 "amy delete (kind 5) of own message accepted" || fail delete-own-nip09 "rc=$RC $(last_err B)"
amy_as C buzz read "$RELAY" "$STREAM" --limit 50
[[ "$(j "[.messages[]?.id] | index(\"$M_B\") == null")" == "true" ]] && pass delete-own-gone "deleted message gone from C's read" \
  || fail delete-own-gone "B's deleted message still served"
amy_as A buzz delete "$RELAY" "$STREAM" "$REPLY"
[[ $RC -eq 0 && "$(j .kind)" == "9005" ]] && pass admin-delete "owner's amy buzz delete (9005) removes B's reply" || fail admin-delete "rc=$RC $(last_err A)"
amy_as C fetch --kind 9 --tag "e=$ROOT" --relay "$RELAY" --timeout 6
[[ $RC -eq 0 && "$(printf '%s' "$OUT" | jq -r "[..|objects|select(.id==\"$REPLY\")] | length" 2>/dev/null)" == "0" ]] \
  && pass admin-delete-gone "the 9005-deleted reply is no longer served by #e" || fail admin-delete-gone "B's reply still served after the 9005 (rc=$RC)"
amy_as C buzz delete "$RELAY" "$STREAM" "$ROOT"
refused admin-delete-refused C 'not deletable by you' "member C's 9005 of A's message"
# The owner can 9005 a message of its own too (Buzz accepts the author's 9005 as a self-delete).
amy_as A buzz delete "$RELAY" "$STREAM" "$NESTED"
[[ $RC -eq 0 ]] && pass delete-own-9005 "A removes its own nested reply with amy buzz delete" || fail delete-own-9005 "rc=$RC $(last_err A)"

# ---------------------------------------------------------------------------
banner "6. Roles: put-user, remove-user, ban"
# ---------------------------------------------------------------------------
amy_as A relaygroup put-user "$RELAY" "$STREAM" "${HEX[B]}" --buzz-role admin
fetch_as C 39001 "d=$STREAM"
ADM=$(printf '%s' "$OUT" | jq -r --arg p "${HEX[B]}" '..|objects|select(.kind==39001)|.tags[]|select(.[0]=="p" and .[1]==$p)|.[2]' 2>/dev/null | head -n1)
[[ $RC -eq 0 && "$ADM" == "admin" ]] && pass put-user-admin "B promoted to admin (39001 '$ADM')" || fail put-user-admin "39001 role for B: '$ADM'"
amy_as A relaygroup put-user "$RELAY" "$STREAM" "${HEX[B]}" --role moderator
# Buzz knows only its own roles (owner/admin/member/guest/bot/writer): a NIP-29 role name is refused.
refused put-user-nip29-role A 'invalid role' "a NIP-29 p-tag role 'moderator'"
amy_as B relaygroup put-user "$RELAY" "$STREAM" "${HEX[C]}" --buzz-role owner
refused admin-cannot-grant-owner B 'only owners may grant ownership' "admin B granting owner"
amy_as A relaygroup remove-user "$RELAY" "$STREAM" "${HEX[C]}"
[[ $RC -eq 0 ]] && pass remove-user "A removed C" || fail remove-user "rc=$RC $(last_err A)"
R=$(role_of B "$STREAM" "${HEX[C]}")
[[ -z "$R" ]] && pass remove-user-roster "C gone from 39002" || fail remove-user-roster "C still in 39002 as '$R'"
gap ban-verb "amy and the app send no Buzz community ban (kind 9040, quartz ModerationBanEvent; the app only renders it); raw check in section 11"
# ---------------------------------------------------------------------------
banner "7. Buzz DMs"
# ---------------------------------------------------------------------------
# The relay answers a DM command with the DM it made in the OK
# (`response:{"channel_id":…}`). Every amy run is a cold socket, so that OK is the
# one the pool's own re-send after AUTH gets; see dm-open-channel-id. When the ack
# carries no id, the DM is found through `buzz dm list` (44100 + 40099) instead.
dm_lookup() { # who pubkey… → the DM id whose participants are exactly these
  local who="$1"; shift
  local want; want=$(printf '%s\n' "$@" | sort | jq -R . | jq -sc .)
  amy_as "$who" buzz dm list --relays "$RELAY" --limit 200
  printf '%s' "$OUT" | jq -r --argjson w "$want" '[.dms[]? | select((.participants|sort) == $w) | .dm_id] | first // empty'
}

amy_as A buzz dm open "$RELAY" "${HEX[B]}"
ACK_ID=$(j '.channel_id // empty'); ACK_MSG=$(j '.relay_message // empty')
[[ $RC -eq 0 && "$(j .published)" == "true" ]] && pass dm-open "A opened a DM with B (41010 accepted)" || fail dm-open "rc=$RC $(last_reason A)"
if [[ -n "$ACK_ID" ]]; then
  pass dm-open-channel-id "the ack carried the relay-assigned DM id $ACK_ID"
else
  fail dm-open-channel-id "channel_id null, relay_message '$ACK_MSG'"
fi
DM1=$(dm_lookup A "${HEX[A]}" "${HEX[B]}")
[[ -n "$DM1" ]] && pass dm-list "A's dm list finds the DM {A,B} → $DM1" || fail dm-list "no {A,B} DM in A's dm list: $(j -c .)"
amy_as A buzz dm open "$RELAY" "${HEX[B]}"
amy_as A buzz dm list --relays "$RELAY" --limit 200
N=$(printf '%s' "$OUT" | jq --arg a "${HEX[A]}" --arg b "${HEX[B]}" '[.dms[]? | select((.participants|sort) == ([$a,$b]|sort))] | length')
[[ "$N" == "1" ]] && pass dm-open-idempotent "re-opening gives the same single DM" || fail dm-open-idempotent "$N DMs for {A,B}"
DM_B=$(dm_lookup B "${HEX[A]}" "${HEX[B]}")
[[ -n "$DM1" && "$DM_B" == "$DM1" ]] && pass dm-list-cross-user "B's dm list shows the same DM" || fail dm-list-cross-user "B sees '$DM_B', A '$DM1'"
DM1=${DM1:-00000000-0000-4000-8000-000000000001}

amy_as A buzz post "$RELAY" "$DM1" "secret history line"
DM_MSG=$(j '.event_id // empty')
[[ $RC -eq 0 ]] && pass dm-post "A posts in the DM" || fail dm-post "rc=$RC $(last_reason A)"
amy_as B buzz read "$RELAY" "$DM1"
[[ "$(j "[.messages[]?.id] | index(\"$DM_MSG\") != null")" == "true" ]] && pass dm-read "B reads A's DM message" || fail dm-read "B's DM read count=$(j .count)"
amy_as C buzz read "$RELAY" "$DM1"
[[ "$(j "[.messages[]?.id] | index(\"$DM_MSG\") != null")" != "true" ]] && pass dm-private "outsider C can't read the DM (rc=$RC, $(j .count) messages)" || fail dm-private "C read the DM"

# add-member: the default `ask` on a DM of two people → needs_history_choice.
amy_as A buzz dm add-member "$RELAY" "$DM1" "${HEX[D]}"
if [[ $RC -ne 0 && "$(last_err A | jq -r .error)" == "needs_history_choice" ]]; then
  pass dm-add-ask "default --history ask → needs_history_choice"
else
  fail dm-add-ask "ask: rc=$RC $(j -c .) $(last_reason A)"
fi
# exclude → a new DM {A,B,D} without the history.
amy_as A buzz dm add-member "$RELAY" "$DM1" "${HEX[D]}" --history exclude
[[ $RC -eq 0 && "$(j .history)" == "exclude" ]] && pass dm-add-exclude "exclude accepted (ack channel_id=$(j .channel_id), created=$(j .created))" \
  || fail dm-add-exclude "exclude: rc=$RC $(last_reason A)"
DM_EX=$(dm_lookup D "${HEX[A]}" "${HEX[B]}" "${HEX[D]}")
if [[ -n "$DM_EX" && "$DM_EX" != "$DM1" ]]; then
  amy_as D buzz read "$RELAY" "$DM_EX"
  [[ $RC -eq 0 && "$(j "[.messages[]?.id] | index(\"$DM_MSG\") == null")" == "true" ]] \
    && pass dm-exclude-no-history "D is in a new DM $DM_EX and does not see DM1's history" || fail dm-exclude-no-history "D's read: rc=$RC $(j -c '[.messages[]?.content]')"
else
  fail dm-exclude-no-history "no new {A,B,D} DM in D's dm list ('$DM_EX')"
fi
# include → DM1 grows in place to {A,B,C} and C sees its history.
amy_as A buzz dm add-member "$RELAY" "$DM1" "${HEX[C]}" --history include
[[ $RC -eq 0 && "$(j .history)" == "include" ]] && pass dm-add-include "include accepted (ack channel_id=$(j .channel_id))" || fail dm-add-include "include: rc=$RC $(last_reason A)"
DM_IN=$(dm_lookup C "${HEX[A]}" "${HEX[B]}" "${HEX[C]}")
amy_as C buzz read "$RELAY" "${DM_IN:-$DM1}"
[[ -n "$DM_IN" && "$(j "[.messages[]?.id] | index(\"$DM_MSG\") != null")" == "true" ]] && pass dm-include-history "C sees the DM's history in ${DM_IN:-$DM1} (same id as DM1: $([[ "$DM_IN" == "$DM1" ]] && echo yes || echo no))" \
  || fail dm-include-history "C can't see the history (dm '$DM_IN', count=$(j .count), rc=$RC)"

# The people cap: 9 people, the opener included; agents don't count.
amy_as A buzz dm open "$RELAY" "${EXTRA[@]:0:8}"
[[ $RC -eq 0 ]] && pass dm-cap-9-ok "DM of 9 people accepted" || fail dm-cap-9-ok "9 people: rc=$RC $(last_reason A)"
amy_as A buzz dm open "$RELAY" "${EXTRA[@]:0:9}"
if [[ $RC -ne 0 ]] && last_reason A | grep -q 'at most 9 people'; then
  pass dm-cap-10-refused "10 people refused: $(last_reason A)"
else
  fail dm-cap-10-refused "10 people: rc=$RC $(last_reason A)"
fi

# Agent G = A's agent, the way Buzz agents get one: A signs a NIP-OA attestation (amy buzz
# attest), G runs Buzz's own CLI with it in BUZZ_AUTH_TAG, and the relay links the owner on G's
# AUTH (users.agent_owner_pubkey). Without buzz-cli, the link is written straight to the table.
amy_as A buzz attest "${HEX[G]}"
AUTH_TAG=$(j -c .auth_tag)
if [[ -n "$CLI_BIN" && -n "$AUTH_TAG" && "$AUTH_TAG" != null ]]; then
  BUZZ_AUTH_TAG="$AUTH_TAG" buzz_as G users set-profile --name agent-g
  OWNER=$(psql_q "SELECT encode(agent_owner_pubkey,'hex') FROM users WHERE pubkey = decode('${HEX[G]}','hex')")
  [[ "$OWNER" == "${HEX[A]}" ]] && pass agent-register-nip-oa "buzz-cli as G with A's amy-signed NIP-OA tag: the relay links G's owner = A" \
    || fail agent-register-nip-oa "owner after G's NIP-OA AUTH = '${OWNER}' (cli rc=$CRC $(cli_err G))"
else
  gap agent-register-nip-oa "no buzz-cli (--cli-bin): G linked to A in SQL"
  amy_as G event --kind 0 --content '{"name":"agent-g"}' --relay "$RELAY"
  psql_q "UPDATE users SET agent_owner_pubkey = decode('${HEX[A]}','hex') WHERE pubkey = decode('${HEX[G]}','hex')" >/dev/null
fi
IS_AGENT=$(psql_q "SELECT count(*) FROM users WHERE pubkey = decode('${HEX[G]}','hex') AND agent_owner_pubkey IS NOT NULL")
[[ "$IS_AGENT" == "1" ]] && info "G registered as A's agent" || fail agent-register "no users row for G to register ($IS_AGENT)"
amy_as A buzz dm open "$RELAY" "${EXTRA[@]:0:8}" "${HEX[G]}"
[[ $RC -eq 0 ]] && pass dm-cap-agent-extra "9 people + an agent accepted (agents don't count)" || fail dm-cap-agent-extra "rc=$RC $(last_reason A)"
amy_as A buzz dm open "$RELAY" "${HEX[B]}" "${HEX[G]}"
DM_AG=$(dm_lookup A "${HEX[A]}" "${HEX[B]}" "${HEX[G]}")
[[ -n "$DM_AG" ]] || fail dm-agent-open "no {A,B,G} DM found"
amy_as G buzz dm add-member "$RELAY" "${DM_AG:-$DM1}" "${HEX[C]}"
if [[ $RC -eq 0 && "$(j .history)" == "exclude" ]]; then
  pass dm-agent-add-untagged "agent's default add refused for its history tag, re-sent untagged → history=exclude"
else
  fail dm-agent-add-untagged "agent add: rc=$RC history=$(j .history) $(last_reason G)"
fi
amy_as G buzz dm add-member "$RELAY" "${DM_AG:-$DM1}" "${HEX[D]}" --history include
if [[ $RC -ne 0 ]] && last_reason G | grep -q "only people can share"; then
  pass dm-agent-include-refused "agent --history include keeps the relay's refusal"
else
  fail dm-agent-include-refused "agent include: rc=$RC $(last_reason G)"
fi
amy_as B buzz dm hide "$RELAY" "$DM1"
[[ $RC -eq 0 ]] && pass dm-hide "dm hide (41012) accepted" || fail dm-hide "rc=$RC $(last_reason B)"

# ---------------------------------------------------------------------------
banner "8. Jobs (A files a job for agent G)"
# ---------------------------------------------------------------------------
amy_as A relaygroup put-user "$RELAY" "$STREAM" "${HEX[G]}" --buzz-role bot
amy_as A buzz job request "$RELAY" "say hi" --agent "${HEX[G]}" --channel "$STREAM"
JOB=$(j '.job_id // empty')
JOB_ERR=$(last_err A)
if [[ $RC -eq 0 ]]; then
  pass job-request "43001 accepted ($JOB)"
  amy_as G buzz agent serve "$RELAY" --exec 'cat' --accept-from "${HEX[A]}" --channel "$STREAM" --once --timeout 6
  amy_as A buzz job show "$RELAY" "$JOB"
  [[ "$(j .state)" == "completed" ]] && pass job-completed "agent served the job; A sees state=completed" || fail job-completed "job state=$(j .state)"
elif [[ "$(jq -r .error <<<"$JOB_ERR" 2>/dev/null)" == "unsupported" ]]; then
  # Upstream at 52cbc6113 ingests no 43001-43006 from clients (required_scope_for_kind has no arm;
  # its desktop marks job sounds "coming soon"): amy must say so instead of a bare rejection.
  pass job-request "amy says the relay takes no job events: '$(jq -r .detail <<<"$JOB_ERR")' (relay: '$(jq -r .relay_message <<<"$JOB_ERR")')"
  gap job-protocol "Buzz ingests no agent-job kinds (43001-43006) from clients yet; buzz-acp agents answer with plain stream messages"
else
  fail job-request "rc=$RC '$(last_reason A)': not the unknown-kind refusal amy should explain"
fi

# ---------------------------------------------------------------------------
banner "9. Pins (Buzz NIP-PM: 40010 pin / 40011 unpin / relay-signed 30623)"
# ---------------------------------------------------------------------------
# On Buzz, `relaygroup pin/unpin` send one NIP-PM command (not NIP-29's 9010, which Buzz
# refuses as an unknown kind) and read back the relay's 30623 by #h; `relaygroup pins` reads it.
pins_of() { printf '%s' "$OUT" | jq -r '(.pins // []) | join(",")' 2>/dev/null; }
amy_as A relaygroup pin "$RELAY" "$STREAM" "$ROOT"
if [[ $RC -eq 0 && "$(j .kind)" == "40010" && "$(pins_of)" == "$ROOT" ]]; then
  pass pin-verb "A pinned ROOT with a 40010; the relay's 30623 lists it"
else
  fail pin-verb "rc=$RC kind=$(j .kind) pins='$(pins_of)' $(last_err A)"
fi
amy_as A relaygroup pin "$RELAY" "$STREAM" "$M_PLAIN"
[[ $RC -eq 0 && "$(pins_of)" == "$M_PLAIN,$ROOT" ]] && pass pin-order "the newest pin comes first: $(pins_of)" || fail pin-order "rc=$RC pins='$(pins_of)'"
amy_as B relaygroup pins "$RELAY" "$STREAM"
[[ $RC -eq 0 && "$(j .dialect)" == "buzz" && "$(pins_of)" == "$M_PLAIN,$ROOT" ]] && pass pins-read "B reads the 30623 by #h: $(pins_of)" || fail pins-read "rc=$RC dialect=$(j .dialect) pins='$(pins_of)' $(last_err B)"
fetch_as C 30623 "h=$STREAM"
SIGNER=$(printf '%s' "$OUT" | jq -r '[..|objects|select(.kind==30623)|.pubkey]|first // empty' 2>/dev/null)
REL_SELF=$(curl -s -H 'Accept: application/nostr+json' "$HTTP" | jq -r '.self // empty')
[[ -n "$SIGNER" && "$SIGNER" == "$REL_SELF" ]] && pass pins-relay-signed "the 30623 is signed by the relay's NIP-11 self" || fail pins-relay-signed "30623 signer '$SIGNER' vs self '$REL_SELF'"
# Any member who may post can unpin, not only the one who pinned.
amy_as B relaygroup unpin "$RELAY" "$STREAM" "$ROOT"
[[ $RC -eq 0 && "$(j .kind)" == "40011" && "$(pins_of)" == "$M_PLAIN" ]] && pass unpin-verb "B unpinned A's pin with a 40011: $(pins_of)" || fail unpin-verb "rc=$RC kind=$(j .kind) pins='$(pins_of)' $(last_err B)"
# Deleting a pinned message takes it off the list (the relay rewrites the 30623 in the delete).
amy_as B buzz post "$RELAY" "$STREAM" "pin me, then delete me"
M_DEL=$(j '.event_id // empty')
amy_as B relaygroup pin "$RELAY" "$STREAM" "$M_DEL"
amy_as B delete "$M_DEL" --relay "$RELAY"
amy_as A relaygroup pins "$RELAY" "$STREAM"
[[ $RC -eq 0 && "$(pins_of)" == "$M_PLAIN" ]] && pass pin-deleted-dropped "a deleted pinned message left the list: $(pins_of)" || fail pin-deleted-dropped "rc=$RC pins='$(pins_of)'"
# A guest may not post, so may not pin (NIP-PM: the rule for posting decides).
amy_as C relaygroup join "$RELAY" "$ANNOUNCE"
amy_as A buzz post "$RELAY" "$ANNOUNCE" "an announcement"
ANN_MSG=$(j '.event_id // empty')
R=$(role_of A "$ANNOUNCE" "${HEX[C]}")
amy_as C relaygroup pin "$RELAY" "$ANNOUNCE" "$ANN_MSG"
if [[ $RC -ne 0 && "$(last_err C | jq -r .error)" == "rejected" ]]; then
  pass pin-guest-refused "guest C (role '$R') refused with the relay's reason: '$(last_reason C)'"
else
  fail pin-guest-refused "guest C (role '$R') pin: rc=$RC $(last_err C) $(j -c .)"
fi
amy_as A relaygroup pins "$RELAY" "$ANNOUNCE"
[[ $RC -eq 0 && -z "$(pins_of)" ]] && pass pin-guest-no-effect "the announce channel has no pins" || fail pin-guest-no-effect "pins='$(pins_of)'"
amy_as A relaygroup pin "$RELAY" "$STREAM" "30023:${HEX[A]}:an-article"
[[ $RC -ne 0 ]] && pass pin-address-refused "an address pin is refused locally on Buzz: $(last_err A | jq -r .detail)" || fail pin-address-refused "rc=$RC"

# ---------------------------------------------------------------------------
banner "10. Invite links"
# ---------------------------------------------------------------------------
# Mint as A (relay owner) with NIP-98 over plain HTTP, then claim with `amy buzz join`.
nip98() { # who method url body
  local body_hash; body_hash=$(printf '%s' "$4" | sha256sum | cut -d' ' -f1)
  local tags="[[\"u\",\"$3\"],[\"method\",\"$2\"]"
  [[ -n "$4" ]] && tags="$tags,[\"payload\",\"$body_hash\"]"
  tags="$tags]"
  HOME="$STATE_DIR/home-$1" "$AMY_BIN" --account "$1" --secret-backend plaintext --json \
    event --kind 27235 --tags "$tags" 2>/dev/null | jq -c .event | base64 -w0
}
MINT_BODY='{}'
MINT=$(curl -s -X POST "$HTTP/api/invites" -H 'Content-Type: application/json' \
  -H "Authorization: Nostr $(nip98 A POST "$HTTP/api/invites" "$MINT_BODY")" -d "$MINT_BODY")
printf 'mint: %s\n' "$MINT" >>"$LOG_FILE"
INVITE_URL=$(jq -r '.url // .invite_url // .link // empty' <<<"$MINT" 2>/dev/null)
if [[ -n "$INVITE_URL" ]]; then
  pass invite-mint "relay owner minted $INVITE_URL"
  amy_as C buzz join "$INVITE_URL"
  if [[ $RC -eq 0 ]]; then
    pass invite-claim "amy buzz join claimed it: status=$(j .status) role=$(j .role)"
  else
    fail invite-claim "amy buzz join $INVITE_URL: rc=$RC '$(last_reason C)'"
  fi
  # The same claim over the link's own scheme, NIP-98 signed by amy: does the relay side work?
  # A second apart from amy's own claim, or the two NIP-98 events are one event and the relay
  # answers `replay detected`.
  sleep 1
  CODE=${INVITE_URL##*/invite/}
  CLAIM_BODY="{\"code\":\"$CODE\"}"
  CLAIM=$(curl -s -X POST "$HTTP/api/invites/claim" -H 'Content-Type: application/json' \
    -H "Authorization: Nostr $(nip98 C POST "$HTTP/api/invites/claim" "$CLAIM_BODY")" -d "$CLAIM_BODY")
  printf 'claim: %s\n' "$CLAIM" >>"$LOG_FILE"
  [[ -n "$(jq -r '.status // empty' <<<"$CLAIM" 2>/dev/null)" ]] && pass invite-claim-http "the claim works over http with an amy-signed NIP-98: $(jq -c . <<<"$CLAIM")" \
    || fail invite-claim-http "claim over http: $CLAIM"
  LIST=$(curl -s "$HTTP/api/invites" -H "Authorization: Nostr $(nip98 A GET "$HTTP/api/invites" "")")
  printf 'list: %s\n' "$LIST" >>"$LOG_FILE"
  info "GET /api/invites (new upstream): $(jq -c . <<<"$LIST" 2>/dev/null | head -c 300)"
else
  fail invite-mint "mint answered: $MINT"
fi
gap invite-manage "list/revoke invite links (GET /api/invites, POST /api/invites/revoke, upstream 792a9ce56): no amy verb or app screen"

# ---------------------------------------------------------------------------
banner "11. Writer role (write-only; buzz 199778f42)"
# ---------------------------------------------------------------------------
# `amy relaygroup put-user --buzz-role writer`: the role for an integration that posts into a
# private channel and reads nothing of it. On a relay without it the role is `invalid role`.
NEW_RULES=0; has_ext buzz-dm-agents && NEW_RULES=1   # the newest of the post-pin extensions
# On the `latest` channel (BUZZ_EXPECT_HEAD_FEATURES=1, set by tools/interop-ci/suites/buzz.sh) a
# post-pin feature the relay does not advertise is a failure, so an upstream rename of an extension
# cannot quietly turn these sections into skips.
post_pin_missing() { # id note
  if [[ "${BUZZ_EXPECT_HEAD_FEATURES:-0}" == 1 ]]; then fail "$1" "expected on this relay, missing: $2"; else gap "$1" "$2"; fi
}
[[ $NEW_RULES -eq 0 ]] && post_pin_missing new-rules "the relay does not advertise buzz-dm-agents, so the post-pin rules count as absent"
create_channel A "priv-$RANDOM" stream private
PRIV=$CREATED_ID
[[ $RC -eq 0 ]] || fail writer-setup "private channel: rc=$RC $(last_err A)"
amy_as A relaygroup put-user "$RELAY" "$PRIV" "${HEX[B]}" --buzz-role member
amy_as A relaygroup put-user "$RELAY" "$PRIV" "${HEX[E]}" --buzz-role writer
if [[ $RC -ne 0 ]] && last_reason A | grep -qi 'role'; then
  post_pin_missing writer-role "this relay has no writer role (pre-199778f42): '$(last_reason A)'"
else
  [[ $RC -eq 0 ]] && pass writer-grant "owner A made E a writer of private $PRIV" || fail writer-grant "rc=$RC $(last_err A)"
  R=$(role_of A "$PRIV" "${HEX[E]}")
  amy_as A relaygroup info "$RELAY" "$PRIV"
  [[ "$R" == "writer" && "$(j "(.writers // []) | index(\"${HEX[E]}\") != null")" == "true" ]] \
    && pass writer-roster "39002 lists E as 'writer'; relaygroup info reports it under writers" || fail writer-roster "39002 role '$R', info writers $(j -c .writers)"
  amy_as E buzz post "$RELAY" "$PRIV" "written, never read"
  W_MSG=$(j '.event_id // empty')
  [[ $RC -eq 0 && -n "$W_MSG" ]] && pass writer-posts "writer E posts into the private channel" || fail writer-posts "rc=$RC $(last_err E)"
  amy_as B buzz read "$RELAY" "$PRIV" --limit 20
  [[ "$(j "[.messages[]?.id] | index(\"$W_MSG\") != null")" == "true" ]] && pass writer-post-read "member B reads E's post" || fail writer-post-read "B's read count=$(j .count)"
  amy_as E buzz read "$RELAY" "$PRIV" --limit 20
  if [[ $RC -ne 0 || "$(j "[.messages[]?.id] | index(\"$W_MSG\") == null")" == "true" ]]; then
    pass writer-cannot-read "writer E reads nothing of the channel (rc=$RC, $(j .count) messages; $(last_reason E))"
  else
    fail writer-cannot-read "writer E read its own post back"
  fi
  amy_as E relaygroup put-user "$RELAY" "$PRIV" "${HEX[F]}"
  refused writer-cannot-add E 'only members can add people' "writer E adding F"
  amy_as E event --kind 40010 --relay "$RELAY" --tags "[[\"h\",\"$PRIV\"],[\"e\",\"$W_MSG\"]]"
  refused writer-cannot-pin E 'not a channel member' "writer E's 40010 pin"
  # Nobody gets it by joining: F's self-add asking for writer is refused.
  amy_as F relaygroup put-user "$RELAY" "$STREAM" "${HEX[F]}" --buzz-role writer
  refused writer-not-self-granted F 'only owners/admins may grant the writer role' "a self-add asking for writer"
fi
# A plain member now adds people to a private channel too (NOSTR.md kind:9000: "anyone in the
# channel except a guest or writer"); the pinned relay left that to owners and admins.
amy_as B relaygroup put-user "$RELAY" "$PRIV" "${HEX[C]}"
if [[ $RC -eq 0 ]]; then
  pass member-adds-private "member B added C to the private channel"
elif [[ $NEW_RULES -eq 0 ]]; then
  pass member-adds-private "older relay: only owners and admins add to a private channel ($(last_reason B))"
else
  fail member-adds-private "member B's add refused: $(last_reason B)"
fi

# ---------------------------------------------------------------------------
banner "12. Admin-only adds (buzz d87e13874)"
# ---------------------------------------------------------------------------
if ! has_ext buzz-admin-adds; then
  post_pin_missing admin-adds "the relay does not advertise buzz-admin-adds"
else
  amy_as A relaygroup create "$RELAY" --name "admins-add-$RANDOM" --admin-adds
  AA=$(j '.group_id // empty')
  [[ $RC -eq 0 && "$(j .published)" == "true" ]] && pass admin-adds-create "relaygroup create --admin-adds ($AA)" || fail admin-adds-create "rc=$RC $(last_err A)"
  amy_as F relaygroup info "$RELAY" "$AA"
  fetch_as F 39000 "d=$AA"
  FLAGS=$(printf '%s' "$OUT" | jq -r '[..|objects|select(.kind==39000)|.tags[]|.[0]]|map(select(.=="admin_adds" or .=="restricted" or .=="closed"))|sort|join(",")' 2>/dev/null | head -n1)
  [[ "$FLAGS" == "admin_adds,closed,restricted" ]] && pass admin-adds-39000 "the 39000 carries admin_adds + restricted + closed" || fail admin-adds-39000 "39000 flags '$FLAGS'"
  amy_as F relaygroup info "$RELAY" "$AA"
  [[ "$(j .admin_adds)" == "true" ]] && pass admin-adds-info "relaygroup info reports admin_adds" || fail admin-adds-info "info admin_adds=$(j .admin_adds)"
  amy_as F relaygroup join "$RELAY" "$AA"
  [[ $RC -ne 0 ]] && last_reason F | grep -q 'only owners and admins' \
    && pass admin-adds-join-refused "F's self-join refused: $(last_reason F)" || fail admin-adds-join-refused "join rc=$RC '$(last_reason F)'"
  amy_as F buzz post "$RELAY" "$AA" "stranger posting"
  refused admin-adds-stranger-post F 'only members can post' "a non-member's post in an admin-only-adds channel"
  amy_as A relaygroup put-user "$RELAY" "$AA" "${HEX[B]}" --buzz-role member
  [[ $RC -eq 0 && "$(role_of A "$AA" "${HEX[B]}")" == "member" ]] && pass admin-adds-owner-adds "owner A added B" || fail admin-adds-owner-adds "rc=$RC $(last_err A)"
  amy_as B relaygroup put-user "$RELAY" "$AA" "${HEX[F]}"
  [[ $RC -ne 0 ]] && last_reason B | grep -q 'only owners and admins' \
    && pass admin-adds-member-add-refused "member B's add refused: $(last_reason B)" || fail admin-adds-member-add-refused "rc=$RC '$(last_reason B)'"
  amy_as B buzz post "$RELAY" "$AA" "a member still posts"
  [[ $RC -eq 0 ]] && pass admin-adds-member-posts "member B posts" || fail admin-adds-member-posts "rc=$RC $(last_err B)"
  amy_as A relaygroup edit "$RELAY" "$AA" --admin-adds false
  amy_as F relaygroup info "$RELAY" "$AA"
  [[ "$(j .admin_adds)" == "false" ]] && pass admin-adds-off "relaygroup edit --admin-adds false turned it off" || fail admin-adds-off "admin_adds=$(j .admin_adds)"
  amy_as F relaygroup join "$RELAY" "$AA"
  [[ $RC -eq 0 ]] && pass admin-adds-off-join "F joins once it is off" || fail admin-adds-off-join "rc=$RC $(last_reason F)"
  amy_as A relaygroup edit "$RELAY" "$AA" --admin-adds true
  amy_as F relaygroup info "$RELAY" "$AA"
  [[ "$(j .admin_adds)" == "true" ]] && pass admin-adds-on-again "edit --admin-adds true turns it back on" || fail admin-adds-on-again "admin_adds=$(j .admin_adds)"
  amy_as A relaygroup create "$RELAY" --name "welcome-everyone" --admin-adds
  if [[ $RC -ne 0 ]] && last_reason A | grep -qE 'not available on the general|already exists'; then
    pass admin-adds-starter-refused "a starter-channel name cannot have admin_adds: $(last_reason A)"
  else
    fail admin-adds-starter-refused "rc=$RC '$(last_reason A)'"
  fi
  amy_as A relaygroup edit "$RELAY" "$DM1" --admin-adds true
  refused admin-adds-not-on-dm A 'not authorized for .*admin_adds' "admin_adds on a DM"
fi

# ---------------------------------------------------------------------------
banner "13. Groups: named lists of people (buzz 59af4a0e8, 0e10182fd)"
# ---------------------------------------------------------------------------
if ! has_ext buzz-groups; then
  post_pin_missing groups "the relay does not advertise buzz-groups"
else
  GNAME="design-$RANDOM"
  amy_as A relaygroup create "$RELAY" --name "$GNAME" --about "design reviewers" --group
  GRP=$(j '.group_id // empty')
  [[ $RC -eq 0 && "$(j .published)" == "true" && "$(j .channel_type)" == "group" ]] && pass group-create "relaygroup create --group ($GRP)" || fail group-create "rc=$RC $(last_err A) $(j -c .)"
  amy_as B relaygroup info "$RELAY" "$GRP"
  [[ "$(j .channel_type)" == "group" && "$(j .admin_adds)" == "true" && "$(j .private)" == "false" ]] \
    && pass group-39000 "B reads the group: type group, admin_adds, open" || fail group-39000 "info $(j -c '{channel_type,admin_adds,private,name}')"
  amy_as A buzz post "$RELAY" "$GRP" "posting into a group"
  [[ $RC -ne 0 ]] && last_reason A | grep -q 'takes no posts' && pass group-no-posts "the owner's post refused: $(last_reason A)" || fail group-no-posts "rc=$RC '$(last_reason A)'"
  amy_as F relaygroup join "$RELAY" "$GRP"
  refused group-no-join F 'only owners and admins can add people' "F's self-join of a group"
  amy_as A relaygroup put-user "$RELAY" "$GRP" "${HEX[B]}"
  [[ $RC -eq 0 && "$(role_of A "$GRP" "${HEX[B]}")" == "member" ]] && pass group-owner-adds "owner A added B" || fail group-owner-adds "rc=$RC $(last_err A)"
  amy_as A relaygroup put-user "$RELAY" "$GRP" "${HEX[G]}"
  [[ $RC -ne 0 ]] && last_reason A | grep -q 'people, not agents' && pass group-no-agents "agent G refused: $(last_reason A)" || fail group-no-agents "rc=$RC '$(last_reason A)'"
  amy_as A relaygroup put-user "$RELAY" "$GRP" "${HEX[F]}" --buzz-role writer
  [[ $RC -ne 0 ]] && last_reason A | grep -q 'no writer role' && pass group-no-writer "writer refused: $(last_reason A)" || fail group-no-writer "rc=$RC '$(last_reason A)'"
  amy_as B relaygroup put-user "$RELAY" "$GRP" "${HEX[F]}"
  refused group-member-add-refused B 'only owners and admins can add people' "member B adding to a group"
  amy_as A relaygroup create "$RELAY" --name "#$GNAME" --group
  [[ $RC -ne 0 ]] && last_reason A | grep -q 'a group named' && pass group-name-unique "'#$GNAME' clashes: $(last_reason A)" || fail group-name-unique "rc=$RC '$(last_reason A)'"
  amy_as F relaygroup browse "$RELAY" --timeout 6
  [[ "$(j "[.groups[]?.group_id] | index(\"$GRP\") == null")" == "true" ]] && pass group-not-browsed "a plain browse leaves the group out" || fail group-not-browsed "browse lists the group"
  fetch_as F 39000 "t=group"
  [[ "$(printf '%s' "$OUT" | jq -r --arg g "$GRP" '[..|objects|select(.kind==39000)|.tags[]|select(.[0]=="d" and .[1]==$g)]|length' 2>/dev/null)" -ge 1 ]] \
    && pass group-by-type "#t:[\"group\"] lists it" || fail group-by-type "not in the #t group read"
  amy_as B relaygroup leave "$RELAY" "$GRP"
  [[ $RC -eq 0 ]] && pass group-leave "member B leaves" || fail group-leave "rc=$RC $(last_reason B)"
fi

# ---------------------------------------------------------------------------
banner "14. DMs: agents join in place, anyone removes an agent (buzz 5e00da8bb, 2196a157e)"
# ---------------------------------------------------------------------------
amy_as A relaygroup put-user "$RELAY" "$DM1" "${HEX[F]}"
refused dm-no-9000 A 'DM members change only through kind:41011' "a kind:9000 in a DM"
if ! has_ext buzz-dm-agents; then
  post_pin_missing dm-agents "the relay does not advertise buzz-dm-agents"
else
  amy_as A buzz dm add-member "$RELAY" "$DM1" "${HEX[G]}" --history agents
  [[ $RC -eq 0 && "$(j .history)" == "agents" ]] && pass dm-agents-in-place "agent G added with history=agents (ack channel_id=$(j .channel_id))" || fail dm-agents-in-place "rc=$RC $(last_reason A)"
  amy_as A relaygroup info "$RELAY" "$DM1"
  [[ "$(j "[(.members // [])[]] | index(\"${HEX[G]}\") != null")" == "true" ]] && pass dm-agents-member "G is in DM1 itself" || fail dm-agents-member "DM1 members $(j -c .members)"
  amy_as A buzz dm add-member "$RELAY" "$DM1" "${HEX[F]}" --history agents
  [[ $RC -ne 0 ]] && last_reason A | grep -q 'only agents join' && pass dm-agents-refuses-people "a person with history=agents: $(last_reason A)" || fail dm-agents-refuses-people "rc=$RC '$(last_reason A)'"
  amy_as B relaygroup remove-user "$RELAY" "$DM1" "${HEX[G]}"
  [[ $RC -eq 0 ]] && pass dm-anyone-removes-agent "B removed A's agent G from the DM" || fail dm-anyone-removes-agent "rc=$RC $(last_reason B)"
  amy_as B relaygroup remove-user "$RELAY" "$DM1" "${HEX[C]}"
  refused dm-no-removing-people B 'DM members change only through kind:41011' "B removing a person from a DM"
fi

# ---------------------------------------------------------------------------
banner "15. An edit names exactly one message (buzz 6e3b34350)"
# ---------------------------------------------------------------------------
amy_as B buzz post "$RELAY" "$STREAM" "edit target one"
E1=$(j '.event_id // empty')
amy_as B buzz post "$RELAY" "$STREAM" "edit target two"
E2=$(j '.event_id // empty')
amy_as B event --kind 40003 --content "one edit, two targets" --relay "$RELAY" --tags "[[\"h\",\"$STREAM\"],[\"e\",\"$E1\"],[\"e\",\"$E2\"]]"
if [[ $RC -ne 0 ]]; then
  pass edit-two-targets-refused "an edit with two e tags refused: $(last_reason B)"
elif [[ $NEW_RULES -eq 0 ]]; then
  pass edit-two-targets-refused "older relay accepts it (pre-6e3b34350)"
else
  fail edit-two-targets-refused "an edit naming two messages was accepted"
fi
amy_as B event --kind 40003 --content "edit target one (edited)" --relay "$RELAY" --tags "[[\"h\",\"$STREAM\"],[\"e\",\"$E1\"]]"
[[ $RC -eq 0 ]] && pass edit-one-target "the app's shape (one e) is accepted" || fail edit-one-target "rc=$RC $(last_err B)"

# ---------------------------------------------------------------------------
banner "16. Invites: a 30-day default, links that never expire (buzz 95cff20a2, 40bc07aaa)"
# ---------------------------------------------------------------------------
NOW=$(date +%s)
MINT=$(curl -s -X POST "$HTTP/api/invites" -H 'Content-Type: application/json' \
  -H "Authorization: Nostr $(nip98 A POST "$HTTP/api/invites" '{}')" -d '{}')
printf 'mint default: %s\n' "$MINT" >>"$LOG_FILE"
EXP=$(jq -r '.expires_at // empty' <<<"$MINT" 2>/dev/null)
if [[ -n "$EXP" ]]; then
  TTL_H=$(( (EXP - NOW) / 3600 ))
  if (( TTL_H >= 29 * 24 )); then
    pass invite-default-ttl "a default invite lasts ${TTL_H} h (30 days)"
  elif [[ $NEW_RULES -eq 0 ]]; then
    pass invite-default-ttl "older relay: a default invite lasts ${TTL_H} h"
  else
    fail invite-default-ttl "default invite lasts ${TTL_H} h, expected 30 days"
  fi
else
  fail invite-default-ttl "mint answered: $MINT"
fi
sleep 1
NE_BODY='{"never_expires":true}'
MINT_NE=$(curl -s -X POST "$HTTP/api/invites" -H 'Content-Type: application/json' \
  -H "Authorization: Nostr $(nip98 A POST "$HTTP/api/invites" "$NE_BODY")" -d "$NE_BODY")
printf 'mint never_expires: %s\n' "$MINT_NE" >>"$LOG_FILE"
NE_URL=$(jq -r '.url // .invite_url // empty' <<<"$MINT_NE" 2>/dev/null)
if [[ -n "$NE_URL" && "$(jq -r '.expires_at' <<<"$MINT_NE")" == "null" ]]; then
  pass invite-never-expires "never_expires mint: expires_at null"
  amy_as F buzz join "$NE_URL"
  [[ $RC -eq 0 ]] && pass invite-never-expires-claim "amy buzz join claims it: status=$(j .status)" || fail invite-never-expires-claim "rc=$RC $(last_reason F)"
elif [[ $NEW_RULES -eq 0 ]]; then
  gap invite-never-expires "older relay: $(head -c 160 <<<"$MINT_NE")"
else
  fail invite-never-expires "mint answered: $MINT_NE"
fi

# ---------------------------------------------------------------------------
banner "18. Buzz's own client (buzz-cli) and amy, both ways"
# ---------------------------------------------------------------------------
# Everything above is amy -> buzz-relay -> amy. Here Buzz's own CLI client writes and amy reads
# (cp->amy), and amy writes and buzz-cli reads (amy->cp). Without --cli-bin these are gaps.
if [[ -z "$CLI_BIN" ]]; then
  gap buzz-cli "no buzz-cli binary (pass --cli-bin, or build -p buzz-cli in --buzz-src)"
else
  export RESULT_DIRECTION="cp→amy"
  BC_TXT="buzz-cli says hi $RANDOM"
  buzz_as B messages send --channel "$STREAM" --content "$BC_TXT"
  BC_MSG=$(cj '.event_id // empty')
  [[ $CRC -eq 0 && -n "$BC_MSG" ]] && pass bc-send "buzz-cli (B) sent a message ($BC_MSG)" || fail bc-send "rc=$CRC $(cli_err B) $COUT"
  amy_as C buzz read "$RELAY" "$STREAM" --limit 50 --with-edits
  ROW=$(j -c ".messages[]? | select(.id==\"$BC_MSG\")")
  [[ "$(jq -r .content <<<"$ROW" 2>/dev/null)" == "$BC_TXT" && "$(jq -r .author <<<"$ROW" 2>/dev/null)" == "${HEX[B]}" ]] \
    && pass bc-read-by-amy "amy reads buzz-cli's message: kind $(jq -r .kind <<<"$ROW"), author B, same text" \
    || fail bc-read-by-amy "amy's read of $BC_MSG: '$ROW'"
  buzz_as B messages send --channel "$STREAM" --content "buzz-cli thread reply" --reply-to "$ROOT"
  BC_REPLY=$(cj '.event_id // empty')
  amy_as C buzz read "$RELAY" "$STREAM" --limit 80 --kinds 9,40002
  BC_ROOT=$(j -r ".messages[]? | select(.id==\"$BC_REPLY\") | [.tags[] | select(.[0]==\"e\" and (.[3]//\"\")==\"root\") | .[1]] | first // empty")
  BC_PARENT=$(j -r ".messages[]? | select(.id==\"$BC_REPLY\") | [.tags[] | select(.[0]==\"e\" and (.[3]//\"\")==\"reply\") | .[1]] | first // empty")
  [[ -n "$BC_REPLY" && ( "$BC_ROOT" == "$ROOT" || "$BC_PARENT" == "$ROOT" ) ]] \
    && pass bc-reply-thread "amy reads buzz-cli's reply under amy's root (root marker '$BC_ROOT', reply marker '$BC_PARENT')" \
    || fail bc-reply-thread "reply $BC_REPLY: root '$BC_ROOT' parent '$BC_PARENT' (want $ROOT); rc=$CRC $(cli_err B)"
  # A direct thread reply shared in its channel (["broadcast","1"]): buzz-app sends it since
  # dfefcced1, buzz-cli with --broadcast; Amethyst shows it in the channel (MinichatReply).
  buzz_as B messages send --channel "$STREAM" --content "buzz-cli shares a reply" --reply-to "$ROOT" --broadcast
  BC_BCAST=$(cj '.event_id // empty')
  amy_as C buzz read "$RELAY" "$STREAM" --limit 80 --kinds 9
  ROW=$(j -c ".messages[]? | select(.id==\"$BC_BCAST\")")
  [[ -n "$BC_BCAST" && "$(jq -r '[.tags[] | select(.[0]=="broadcast" and .[1]=="1")] | length' <<<"$ROW" 2>/dev/null)" == 1 \
     && "$(jq -r "[.tags[] | select(.[0]==\"e\" and .[1]==\"$ROOT\")] | length" <<<"$ROW" 2>/dev/null)" -ge 1 ]] \
    && pass bc-broadcast-reply-read-by-amy "amy reads buzz-cli's channel-shared reply: [broadcast,1] and an e tag to amy's root" \
    || fail bc-broadcast-reply-read-by-amy "reply '$BC_BCAST' read as '$ROW'; rc=$CRC $(cli_err B)"
  buzz_as B messages edit --event "$BC_MSG" --content "edited by buzz-cli"
  amy_as C buzz read "$RELAY" "$STREAM" --limit 50 --with-edits
  [[ "$(j ".messages[]? | select(.id==\"$BC_MSG\") | .edited_content // empty")" == "edited by buzz-cli" ]] \
    && pass bc-edit-read-by-amy "amy applies buzz-cli's 40003 edit" || fail bc-edit-read-by-amy "edited_content '$(j ".messages[]? | select(.id==\"$BC_MSG\") | .edited_content")'; cli rc=$CRC $(cli_err B)"
  buzz_as B reactions add --event "$ROOT" --emoji "+"
  amy_as A fetch --kind 7 --tag "e=$ROOT" --relay "$RELAY" --timeout 6
  [[ "$(printf '%s' "$OUT" | jq -r "[..|objects|select(.kind==7 and .pubkey==\"${HEX[B]}\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-react-read-by-amy "amy reads buzz-cli's reaction on amy's root" || fail bc-react-read-by-amy "no kind 7 by B on $ROOT; cli rc=$CRC $(cli_err B)"
  buzz_as B messages send-diff --channel "$STREAM" --diff=$'--- a/x.txt\n+++ b/x.txt\n@@ -1 +1 @@\n-old\n+new\n' \
    --repo "https://git.example.invalid/r.git" --commit "$(printf '%040d' 1)" --file x.txt --description "a diff from buzz-cli"
  BC_DIFF=$(cj '.event_id // empty')
  amy_as C buzz read "$RELAY" "$STREAM" --limit 80 --kinds 40008
  [[ -n "$BC_DIFF" && "$(j "[.messages[]?.id] | index(\"$BC_DIFF\") != null")" == "true" ]] \
    && pass bc-diff-read-by-amy "amy reads buzz-cli's 40008 diff message" || fail bc-diff-read-by-amy "diff $BC_DIFF not read (cli rc=$CRC $(cli_err B))"
  buzz_as B dms open --pubkey "${HEX[E]}"
  BC_DM=$(cj '.channel_id // .response.channel_id // empty')
  E_DM=$(dm_lookup E "${HEX[B]}" "${HEX[E]}")
  [[ -n "$E_DM" && ( -z "$BC_DM" || "$E_DM" == "$BC_DM" ) ]] && pass bc-dm-open-read-by-amy "E's amy dm list finds the DM buzz-cli (B) opened ($E_DM)" \
    || fail bc-dm-open-read-by-amy "cli channel '$BC_DM', amy found '$E_DM'; cli rc=$CRC $(cli_err B) $COUT"
  buzz_as B channels create --name "cli-made-$RANDOM" --type stream --visibility open --description "made by buzz-cli"
  BC_CH=$(cj '.channel_id // .id // empty')
  amy_as C relaygroup info "$RELAY" "$BC_CH"
  [[ -n "$BC_CH" && $RC -eq 0 && "$(j .name)" == cli-made-* ]] && pass bc-channel-read-by-amy "amy reads the channel buzz-cli created ($(j .name))" \
    || fail bc-channel-read-by-amy "channel '$BC_CH': rc=$RC name '$(j .name)'; cli rc=$CRC $(cli_err B) $COUT"

  export RESULT_DIRECTION="amy→cp"
  AM_TXT="amy says hi to buzz-cli $RANDOM"
  amy_as A buzz post "$RELAY" "$STREAM" "$AM_TXT"
  AM_MSG=$(j '.event_id // empty')
  buzz_as C messages get --channel "$STREAM" --limit 50
  [[ "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$AM_MSG\" and .content? == \"$AM_TXT\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-get-amy-post "buzz-cli reads amy's post with the same text" || fail bc-get-amy-post "not in buzz-cli's messages get (rc=$CRC $(cli_err C))"
  buzz_as C messages thread --channel "$STREAM" --event "$ROOT"
  [[ "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$BC_REPLY\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-thread-amy-root "buzz-cli's thread read of amy's root lists the reply" || fail bc-thread-amy-root "rc=$CRC $(cli_err C) $(head -c 300 <<<"$COUT")"
  amy_as A buzz edit "$RELAY" "$STREAM" "$AM_MSG" "edited by amy"
  buzz_as C messages get --channel "$STREAM" --limit 50 --kinds 9,40003
  [[ "$(printf '%s' "$COUT" | jq -r "[..|objects|select((.id? == \"$AM_MSG\") and ((.content? == \"edited by amy\") or (.edited_content? == \"edited by amy\") or (.effective_content? == \"edited by amy\")))] | length" 2>/dev/null)" -ge 1 \
     || "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.kind? == 40003 and .content? == \"edited by amy\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-get-amy-edit "buzz-cli sees amy's 40003 edit" || fail bc-get-amy-edit "rc=$CRC $(head -c 400 <<<"$COUT")"
  amy_as C buzz reply "$RELAY" "$STREAM" "$AM_MSG" "amy C replies in a thread"
  AM_REPLY=$(j '.event_id // empty')
  buzz_as B messages thread --channel "$STREAM" --event "$AM_MSG"
  [[ -n "$AM_REPLY" && "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$AM_REPLY\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-thread-amy-reply "buzz-cli's thread read of amy's post lists amy's buzz reply" || fail bc-thread-amy-reply "reply '$AM_REPLY'; rc=$CRC $(head -c 300 <<<"$COUT")"
  amy_as C buzz reply "$RELAY" "$STREAM" "$AM_MSG" "amy C shares a reply in the channel" --broadcast
  AM_BCAST=$(j '.event_id // empty')
  buzz_as B messages get --channel "$STREAM" --limit 50 --kinds 9
  [[ -n "$AM_BCAST" && "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$AM_BCAST\") | .tags[]? | select(.[0]==\"broadcast\" and .[1]==\"1\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-get-amy-broadcast-reply "buzz-cli's channel read holds amy's buzz reply --broadcast with [broadcast,1]" \
    || fail bc-get-amy-broadcast-reply "reply '$AM_BCAST' ($(last_err C)); rc=$CRC $(head -c 300 <<<"$COUT")"
  amy_as C buzz react "$RELAY" "$STREAM" "$AM_MSG" "👍"
  buzz_as B reactions get --event "$AM_MSG"
  [[ $RC -eq 0 && "$(printf '%s' "$COUT" | jq -r '[..|strings|select(. == "👍")] | length' 2>/dev/null)" -ge 1 ]] \
    && pass bc-reactions-amy-react "buzz-cli lists amy's reaction on amy's post" || fail bc-reactions-amy-react "rc=$RC/$CRC $(head -c 300 <<<"$COUT")"
  amy_as A buzz delete "$RELAY" "$STREAM" "$AM_REPLY"
  buzz_as B messages thread --channel "$STREAM" --event "$AM_MSG"
  [[ $RC -eq 0 && "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$AM_REPLY\")] | length" 2>/dev/null)" == "0" ]] \
    && pass bc-thread-amy-delete "after the owner's amy buzz delete (9005), buzz-cli's thread read drops the reply" || fail bc-thread-amy-delete "rc=$RC $(last_err A) $(head -c 300 <<<"$COUT")"
  export RESULT_DIRECTION="cp→amy"
  buzz_as B messages delete --event "$BC_MSG"
  amy_as C buzz read "$RELAY" "$STREAM" --limit 80
  [[ $CRC -eq 0 && "$(j "[.messages[]?.id] | index(\"$BC_MSG\") == null")" == "true" ]] \
    && pass bc-delete-read-by-amy "a message buzz-cli deleted is gone from amy's read" || fail bc-delete-read-by-amy "cli rc=$CRC $(cli_err B)"
  export RESULT_DIRECTION="amy→cp"
  amy_as A buzz dm open "$RELAY" "${HEX[F]}"
  A_DM=$(dm_lookup A "${HEX[A]}" "${HEX[F]}")
  buzz_as F dms list
  [[ -n "$A_DM" && "$(printf '%s' "$COUT" | jq -r "[..|strings|select(. == \"$A_DM\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass bc-dms-list-amy-dm "buzz-cli (F) lists the DM amy (A) opened ($A_DM)" || fail bc-dms-list-amy-dm "A_DM '$A_DM'; rc=$CRC $(head -c 300 <<<"$COUT")"
  unset RESULT_DIRECTION
fi

# ---------------------------------------------------------------------------
banner "19. Workflows on a real Buzz relay (30620 def, 46020 trigger, 46030/46031 approval)"
# ---------------------------------------------------------------------------
# `amy buzz workflow def` writes the app's WorkflowDefEvent (UUID d); only its owner may trigger
# it (`handle_workflow_trigger`), and a send_message step posts into the channel.
WF_TEXT="workflow ran $RANDOM"
WF_YAML="name: amy-wf
trigger:
  on: webhook
steps:
  - id: say
    action: send_message
    text: \"$WF_TEXT\""
amy_as A buzz workflow def "$RELAY" --channel "$STREAM" --yaml "$WF_YAML" --name amy-wf
WF=$(j '.workflow_id // empty')
[[ $RC -eq 0 && -n "$WF" ]] && pass wf-def "A's 30620 workflow accepted ($WF)" || fail wf-def "rc=$RC $(last_reason A)"
WF_OK=0
for _ in 1 2 3 4 5; do   # the relay indexes definitions asynchronously (buzz-cli TESTING.md)
  amy_as A buzz workflow trigger "$RELAY" "$WF" --task "run it" --channel "$STREAM"
  [[ $RC -eq 0 ]] && { WF_OK=1; break; }
  sleep 1
done
[[ $WF_OK -eq 1 ]] && pass wf-trigger-owner "owner A's 46020 trigger accepted" || fail wf-trigger-owner "rc=$RC $(last_reason A)"
WF_SEEN=0
for _ in 1 2 3 4 5 6 7 8; do
  amy_as C buzz read "$RELAY" "$STREAM" --limit 50 --kinds 9,40002
  [[ "$(j "[.messages[]? | select(.content == \"$WF_TEXT\")] | length")" -ge 1 ]] && { WF_SEEN=1; break; }
  sleep 1
done
[[ $WF_SEEN -eq 1 ]] && pass wf-ran "the run's send_message step posted '$WF_TEXT' (author $(j -r "[.messages[]? | select(.content == \"$WF_TEXT\") | .author][0]" | head -c 12)…)" \
  || fail wf-ran "no '$WF_TEXT' in the channel after the trigger"
amy_as B buzz workflow trigger "$RELAY" "$WF" --task "not mine" --channel "$STREAM"
refused wf-trigger-non-owner B "not triggerable by you" "B may not trigger A's workflow"
amy_as A buzz workflow trigger "$RELAY" "agent-build" --task "not a uuid" --channel "$STREAM"
refused wf-trigger-bad-id A "bad workflow_id format" "a workflow id that is not a UUID"
amy_as A buzz workflow def "$RELAY" --channel "$STREAM" --yaml "$WF_YAML" --id "agent-build"
refused wf-def-bad-id A 'bad workflow_id format' "a 30620 whose d is not a UUID"
# Approval: the grant's d is sha256(token). Buzz (still at 68eef03c1) issues no token (a run that reaches
# request_approval fails with approval_not_supported, WF-08), so only the lookup is checkable.
amy_as A buzz workflow approve "$RELAY" --token "$(new_uuid)"
refused wf-approve-unknown-token A "approval not found" "a grant for a token the relay never issued"
amy_as A buzz workflow deny "$RELAY" --token "$(new_uuid)"
refused wf-deny-unknown-token A "approval not found" "a denial for a token the relay never issued"
amy_as A buzz workflow def "$RELAY" --channel "$STREAM" --name gated \
  --yaml $'name: gated\ntrigger:\n  on: webhook\nsteps:\n  - id: gate\n    action: request_approval\n    from: "@owner"\n    message: "ship it?"'
WF_GATED=$(j '.workflow_id // empty')
sleep 1
amy_as A buzz workflow trigger "$RELAY" "$WF_GATED" --task "gated" --channel "$STREAM"
if [[ -n "$CLI_BIN" ]]; then
  sleep 3
  buzz_as A workflows runs --workflow "$WF_GATED"
  GATED=$(printf '%s' "$COUT" | jq -c '[..|objects|select(has("status"))|{status, error: (.error_code // .failure_code // .error // null)}] | first' 2>/dev/null)
  info "gated run (buzz-cli workflows runs): $GATED"
  if grep -q 'waiting' <<<"$GATED"; then
    fail wf-approval-gate "a run now waits for approval; teach amy and the app to read its token: $GATED"
  else
    gap wf-approval-gate "Buzz does not issue approval tokens yet; the gated run reports $GATED (WF-08: buzz-workflow lib.rs fails the run; it needs an approval record, a 46010 carrying the token, and 46030/46031 matched by hashed token)"
  fi
else
  gap wf-approval-gate "Buzz does not issue approval tokens yet (WF-08); no buzz-cli to read the run"
fi

# ---------------------------------------------------------------------------
banner "20. Forum: posts, comments, votes (45001/45003/45002)"
# ---------------------------------------------------------------------------
# `amy buzz forum` writes the app's ForumPostEvent / ForumCommentEvent / ForumVoteEvent.
amy_as A relaygroup join "$RELAY" "$FORUM"
amy_as B relaygroup join "$RELAY" "$FORUM"
FP_TXT="forum post $RANDOM"
amy_as A buzz forum post "$RELAY" "$FORUM" "$FP_TXT"
FP=$(j '.event_id // empty')
[[ $RC -eq 0 && -n "$FP" ]] && pass forum-post "A's 45001 accepted" || fail forum-post "rc=$RC $(last_reason A)"
amy_as B buzz forum comment "$RELAY" "$FORUM" "$FP" "a comment from B"
FC=$(j '.event_id // empty')
[[ $RC -eq 0 && -n "$FC" ]] && pass forum-comment "B's 45003 on the post accepted" || fail forum-comment "rc=$RC $(last_reason B)"
amy_as B buzz forum vote "$RELAY" "$FORUM" "$FP" up
[[ $RC -eq 0 ]] && pass forum-vote "B's 45002 up-vote accepted" || fail forum-vote "rc=$RC $(last_reason B)"
amy_as D buzz forum read "$RELAY" "$FORUM"
[[ "$(j "[.events[]? | select(.id==\"$FP\" and .content==\"$FP_TXT\")] | length")" -ge 1 ]] && pass forum-read-posts "D reads A's post by #h" || fail forum-read-posts "count=$(j .count)"
amy_as D buzz forum read "$RELAY" "$FORUM" --root "$FP"
[[ "$(j "[.events[]? | select(.id==\"$FC\")] | length")" -ge 1 && "$(j "[.events[]? | select(.kind==45002)] | length")" -ge 1 ]] \
  && pass forum-read-thread "D reads the comment and the vote by #e" || fail forum-read-thread "$(j -c '[.events[]?|{kind,id}]')"
amy_as B buzz forum comment "$RELAY" "$FORUM" "$(printf '%064d' 9)" "comment on nothing"
refused forum-comment-unknown-root B 'reply parent not found' "a comment on a post that does not exist"
amy_as A event --kind 40003 --content "$FP_TXT (edited)" --relay "$RELAY" --tags "[[\"h\",\"$FORUM\"],[\"e\",\"$FP\"]]"
[[ $RC -eq 0 ]] && pass forum-post-edit "A's 40003 edit of the forum post accepted (45001 is edit-governed)" || fail forum-post-edit "rc=$RC $(last_reason A)"
if [[ -n "$CLI_BIN" ]]; then
  export RESULT_DIRECTION="amy→cp"
  buzz_as D messages thread --channel "$FORUM" --event "$FP"
  [[ "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$FC\")] | length" 2>/dev/null)" -ge 1 ]] \
    && pass forum-thread-by-cli "buzz-cli reads amy's forum comment in the post's thread" || fail forum-thread-by-cli "rc=$CRC $(cli_err D) $(head -c 300 <<<"$COUT")"
  export RESULT_DIRECTION="cp→amy"
  buzz_as B messages send --channel "$FORUM" --kind 45003 --reply-to "$FP" --content "a comment from buzz-cli"
  BC_FC=$(cj '.event_id // empty')
  amy_as D buzz forum read "$RELAY" "$FORUM" --root "$FP"
  [[ -n "$BC_FC" && "$(j "[.events[]? | select(.id==\"$BC_FC\")] | length")" -ge 1 ]] \
    && pass forum-cli-comment-read-by-amy "amy reads buzz-cli's 45003 comment by #e" || fail forum-cli-comment-read-by-amy "cli rc=$CRC $(cli_err B); amy saw $(j -c '[.events[]?.id]')"
  unset RESULT_DIRECTION
fi

# ---------------------------------------------------------------------------
banner "21. Canvas (40100 with expected-revision)"
# ---------------------------------------------------------------------------
# `amy buzz canvas set` writes what BuzzCanvasWriter writes: the head it loaded, or `none`.
amy_as A buzz canvas set "$RELAY" "$STREAM" "# Canvas v1"
CV1=$(j '.event_id // empty')
[[ $RC -eq 0 && "$(j .expected)" == "none" ]] && pass canvas-first "A wrote the first revision with expected-revision none" || fail canvas-first "rc=$RC $(last_reason A) expected=$(j .expected)"
amy_as B buzz canvas get "$RELAY" "$STREAM"
[[ "$(j .head)" == "$CV1" && "$(j .content)" == "# Canvas v1" ]] && pass canvas-read "B reads it as the head" || fail canvas-read "$(j -c .)"
amy_as B buzz canvas set "$RELAY" "$STREAM" "# Canvas v2"
CV2=$(j '.event_id // empty')
[[ $RC -eq 0 && "$(j .expected)" == "$CV1" ]] && pass canvas-next "B's revision asserting A's head accepted" || fail canvas-next "rc=$RC $(last_reason B)"
amy_as A buzz canvas set "$RELAY" "$STREAM" "# stale" --expected "$CV1"
refused canvas-stale A 'canvas changed since it was loaded' "a revision asserting a head that moved on"
amy_as A buzz canvas set "$RELAY" "$STREAM" "# none again" --expected none
refused canvas-none-when-head A 'canvas changed since it was loaded' "expected-revision none when a head exists"
if [[ -n "$CLI_BIN" ]]; then
  export RESULT_DIRECTION="amy→cp"
  buzz_as C canvas get --channel "$STREAM"
  # `canvas get` prints the document itself, not JSON.
  [[ $CRC -eq 0 ]] && grep -qx '# Canvas v2' <<<"$COUT" \
    && pass canvas-get-by-cli "buzz-cli reads amy's head revision" || fail canvas-get-by-cli "rc=$CRC $(cli_err C) $(head -c 300 <<<"$COUT")"
  export RESULT_DIRECTION="cp→amy"
  buzz_as A canvas set --channel "$STREAM" --content "# Canvas v3 from buzz-cli" --expected "$CV2"
  # Older buzz-cli (the pin) has no --expected: it writes against the head it fetches itself.
  grep -q "unexpected argument '--expected'" "$LOG_DIR/last-cli-A.err" "$LOG_FILE" 2>/dev/null && [[ $CRC -ne 0 ]] \
    && buzz_as A canvas set --channel "$STREAM" --content "# Canvas v3 from buzz-cli"
  amy_as B buzz canvas get "$RELAY" "$STREAM"
  [[ "$(j .content)" == "# Canvas v3 from buzz-cli" ]] && pass canvas-cli-read-by-amy "amy reads buzz-cli's revision as the head" || fail canvas-cli-read-by-amy "cli rc=$CRC $(cli_err A); amy head $(j -c .)"
  unset RESULT_DIRECTION
fi

# ---------------------------------------------------------------------------
banner "22. Media: Blossom upload, imeta, private-channel reads (BUZZ_MEDIA_READ_MODE=$MEDIA_MODE)"
# ---------------------------------------------------------------------------
# Buzz keeps media in its own Blossom store (PUT /upload, GET /media/<sha256>), always behind a
# Blossom auth event, and in `enforce` a file is readable only through a reference the reader
# may read (docs/operator-private-media.md). B posts a picture in private PRIV (A owner, B
# member, E writer); C is not a member.
if [[ -z "$CLI_BIN" ]]; then
  gap media "no buzz-cli binary: Buzz's own uploader and authenticated reader are needed here"
else
  export RESULT_DIRECTION="cp→amy"
  png() { python3 -I - "$1" <<'PY'
import sys, zlib, struct, os
w = h = 4
raw = b"".join(b"\x00" + os.urandom(3 * w) for _ in range(h))
def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
open(sys.argv[1], "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
PY
  }
  IMG="$STATE_DIR/media-b.png"; png "$IMG"
  buzz_as B messages send --channel "$PRIV" --content "a picture from buzz-cli" --file "$IMG"
  MEDIA_MSG=$(cj '.event_id // empty')
  amy_as A buzz read "$RELAY" "$PRIV" --limit 30 --with-edits
  IMETA=$(j -c ".messages[]? | select(.id==\"$MEDIA_MSG\") | [.tags[] | select(.[0]==\"imeta\")] | first // empty")
  MEDIA_URL=$(jq -r '[.[]? | select(startswith("url "))] | first // empty | ltrimstr("url ")' <<<"$IMETA" 2>/dev/null)
  MEDIA_X=$(jq -r '[.[]? | select(startswith("x "))] | first // empty | ltrimstr("x ")' <<<"$IMETA" 2>/dev/null)
  if [[ -n "$MEDIA_URL" && "$MEDIA_X" =~ ^[0-9a-f]{64}$ && "$MEDIA_URL" == *"$MEDIA_X"* ]]; then
    pass media-imeta-read-by-amy "amy reads buzz-cli's attachment as imeta: $MEDIA_URL"
  else
    fail media-imeta-read-by-amy "no imeta url/x on $MEDIA_MSG (cli rc=$CRC $(cli_err B)): $IMETA"
  fi
  unset RESULT_DIRECTION

  # Reads. The anonymous one is what an image loader tries first; the app's BlossomReadAuthInterceptor
  # signs a host-scoped token after a 401.
  ANON=$(curl -s -o /dev/null -w '%{http_code}' "${MEDIA_URL:-$HTTP/media/none}")
  [[ "$ANON" == 401 ]] && pass media-anonymous-401 "an unsigned GET is answered 401, the cue the app's read-auth keys on" \
    || fail media-anonymous-401 "unsigned GET answered $ANON"
  got_file() { # who → pass if buzz-cli's Blossom-authed GET returns B's bytes
    buzz_as "$1" media get "$MEDIA_URL" -o "$STATE_DIR/media-got-$1"
    [[ $CRC -eq 0 && -s "$STATE_DIR/media-got-$1" && "$(sha256sum <"$STATE_DIR/media-got-$1" | cut -d' ' -f1)" == "$MEDIA_X" ]]
  }
  got_file A && pass media-owner-read "owner A reads the file with Blossom get auth" || fail media-owner-read "rc=$CRC $(cli_err A)"
  # F is in no private channel (C is: B added it to PRIV in section 11).
  if got_file F; then
    if [[ "$MEDIA_MODE" == enforce ]]; then fail media-nonmember-refused "non-member F read a file posted only in private $PRIV"
    else gap media-nonmember-refused "read mode $MEDIA_MODE: Buzz revokes by channel only in enforce"; fi
  else
    [[ "$MEDIA_MODE" == enforce ]] && pass media-nonmember-refused "non-member F is refused the file ($(cli_err F | cut -c1-120))" \
      || fail media-nonmember-refused "read mode $MEDIA_MODE, F refused anyway: $(cli_err F)"
  fi

  # amy's own upload: Buzz takes our BUD-02 auth and X-SHA-256.
  IMG_A="$STATE_DIR/media-a.png"; png "$IMG_A"
  amy_as A blossom upload --server "$HTTP" "$IMG_A"
  A_URL=$(j '.url // empty'); A_X=$(sha256sum <"$IMG_A" | cut -d' ' -f1)
  if [[ $RC -eq 0 && "$A_URL" == *"$A_X"* ]]; then
    pass media-amy-upload "Buzz's Blossom store took amy's upload: $A_URL"
  elif tail -n 50 "$LOG_DIR/relay.log" | grep '"/upload"' | grep -q server_mismatch && [[ "$HTTP" =~ :[0-9]+$ ]]; then
    # Our BUD-11 `server` tag is the bare host (BlossomServerUrl.domain drops the port); Buzz
    # binds it to host:port. Equal on a real deployment (443), never on this loopback port.
    gap media-amy-upload "server_mismatch on a non-default port: BUD-11 says the server tag MUST be a domain only, and amy sends that; Buzz compares it with host:port (buzz-media auth.rs normalize_server_host). A maintainer decision, not a client bug"
  else
    fail media-amy-upload "rc=$RC $(last_err A | jq -c . 2>/dev/null | cut -c1-200)"
  fi
  if [[ -n "$A_URL" ]]; then
    amy_as A event --kind 9 --content "amy's picture" --relay "$RELAY" \
      --tags "[[\"h\",\"$PRIV\"],[\"imeta\",\"url $A_URL\",\"x $A_X\",\"m image/png\",\"size $(stat -c %s "$IMG_A")\"]]"
    A_PIC=$(j '.event.id // .id // empty')
    [[ $RC -eq 0 ]] && pass media-amy-imeta-post "amy's kind-9 with its own upload in imeta accepted" || fail media-amy-imeta-post "rc=$RC $(last_reason A)"
    buzz_as B messages get --channel "$PRIV" --limit 20
    [[ "$(cj "[.. | objects | select(.id? == \"$A_PIC\")] | length")" -ge 1 && "$(cj -c '..|strings' | grep -c "$A_X")" -ge 1 ]] \
      && pass media-amy-imeta-read-by-cli "buzz-cli reads amy's attachment" || fail media-amy-imeta-read-by-cli "buzz-cli does not show $A_PIC / $A_X"
  fi

  # An edit with no imeta removes the attachment: the file is no longer readable through it.
  buzz_as B messages edit --event "$MEDIA_MSG" --content "picture removed" --clear-attachments
  [[ $CRC -eq 0 ]] || fail media-edit-clear "buzz-cli edit --clear-attachments: rc=$CRC $(cli_err B)"
  if got_file A; then
    [[ "$MEDIA_MODE" == enforce ]] && fail media-edit-clear "A still reads the file after B's edit removed it" \
      || gap media-edit-clear "read mode $MEDIA_MODE: removal is enforced only in enforce"
  else
    [[ "$MEDIA_MODE" == enforce ]] && pass media-edit-clear "after B's attachment-free edit, nobody reads the file through it ($(cli_err A | cut -c1-100))" \
      || fail media-edit-clear "mode $MEDIA_MODE refused A: $(cli_err A)"
  fi
  # Publication needs possession or a readable reference: F, in an open channel of its own,
  # knows B's URL but never uploaded those bytes and reads no message carrying them.
  create_channel A "open-for-f-$RANDOM" stream open
  F_OPEN=$CREATED_ID
  amy_as F relaygroup join "$RELAY" "$F_OPEN"
  amy_as F event --kind 9 --content "re-posting someone's picture" --relay "$RELAY" \
    --tags "[[\"h\",\"$F_OPEN\"],[\"imeta\",\"url $MEDIA_URL\",\"x $MEDIA_X\",\"m image/png\",\"size $(stat -c %s "$IMG")\"]]"
  if [[ "$MEDIA_MODE" == off && $RC -eq 0 ]]; then
    gap media-foreign-repost-refused "read mode off: publication is not checked"
  else
    refused media-foreign-repost-refused F 'attachment is not accessible|possess' "a re-post of a URL F never uploaded nor can read"
  fi
  amy_as A buzz read "$RELAY" "$PRIV" --limit 30 --with-edits
  [[ "$(j -r ".messages[]? | select(.id==\"$MEDIA_MSG\") | .edited_content")" == "picture removed" ]] \
    && pass media-edit-read-by-amy "amy shows B's edit text" || fail media-edit-read-by-amy "edited_content '$(j -r ".messages[]? | select(.id==\"$MEDIA_MSG\") | .edited_content")'"
fi

banner "23. Privacy, channel delete, timeouts, reports"
# ---------------------------------------------------------------------------
# A private stream channel is unreadable to a non-member (F is in no private channel).
amy_as B buzz read "$RELAY" "$PRIV" --limit 20
PRIV_B=$(j '.messages | length // 0')
amy_as F buzz read "$RELAY" "$PRIV" --limit 20
PRIV_F=$(j '.messages | length // 0')
if [[ "${PRIV_B:-0}" -ge 1 && "${PRIV_F:-0}" -eq 0 ]]; then
  pass priv-nonmember-reads-nothing "member B reads $PRIV_B messages of private $PRIV, non-member F none (rc=$RC $(last_reason F))"
else
  fail priv-nonmember-reads-nothing "member B read ${PRIV_B:-?}, non-member F read ${PRIV_F:-?}"
fi
amy_as F buzz post "$RELAY" "$PRIV" "F posts into a private channel it is not in"
refused priv-nonmember-post F 'not a channel member' "a non-member's post into a private channel"

# 9008 delete-group, as AccountRelayGroupActions.deleteRelayGroup writes it (DeleteGroupEvent).
create_channel A "doomed-$RANDOM" stream open
DOOMED=$CREATED_ID
amy_as A buzz post "$RELAY" "$DOOMED" "soon gone"
amy_as B relaygroup join "$RELAY" "$DOOMED"
amy_as B event --kind 9008 --relay "$RELAY" --tags "[[\"h\",\"$DOOMED\"]]"
refused delete-channel-non-owner B 'only owner can delete group' "member B's 9008 of A's channel"
amy_as A event --kind 9008 --relay "$RELAY" --tags "[[\"h\",\"$DOOMED\"]]"
[[ $RC -eq 0 ]] && pass delete-channel "owner A's 9008 accepted" || fail delete-channel "rc=$RC $(last_reason A)"
amy_as B relaygroup info "$RELAY" "$DOOMED"
INFO_RC=$RC; ARCH=$(j -c '[.labels[]?] + [.archived // empty]')
amy_as B buzz post "$RELAY" "$DOOMED" "posting into a deleted channel"
if [[ $RC -ne 0 ]]; then
  pass delete-channel-effect "after the 9008 a post is refused ($(last_reason B)); info rc=$INFO_RC $ARCH"
else
  fail delete-channel-effect "B still posts into the deleted channel (info rc=$INFO_RC $ARCH)"
fi

if [[ -z "$CLI_BIN" ]]; then
  gap moderation "no buzz-cli: timeouts and the reports queue are read through Buzz's own client"
else
  # Timeouts (9042/9043): A times C out with Buzz's CLI; amy must say why C's post fails.
  buzz_as A moderation timeout --pubkey "${HEX[C]}" --expires-in 120 --reason harness
  [[ $CRC -eq 0 ]] || fail timeout-set "buzz-cli moderation timeout: rc=$CRC $(cli_err A)"
  amy_as C buzz post "$RELAY" "$PRIV" "C while timed out"
  refused timeout-enforced C 'timed out until' "a timed-out member's post"
  buzz_as A moderation untimeout --pubkey "${HEX[C]}"
  amy_as C buzz post "$RELAY" "$PRIV" "C after the timeout"
  [[ $RC -eq 0 ]] && pass timeout-lifted "C posts again after the 9043" || fail timeout-lifted "rc=$RC $(last_reason C)"

  # NIP-56 report from amy, in the Buzz shape (channel h, the message e, its author p): it reaches
  # the owner's queue in buzz-cli.
  export RESULT_DIRECTION="amy→cp"
  amy_as B event --kind 1984 --content "harness report" --relay "$RELAY" \
    --tags "[[\"e\",\"$MEDIA_MSG\",\"spam\"],[\"p\",\"${HEX[B]}\"],[\"h\",\"$PRIV\"]]"
  REPORT=$(j '.event.id // empty')
  [[ $RC -eq 0 && -n "$REPORT" ]] || fail report-sent "amy's 1984: rc=$RC $(last_reason B)"
  buzz_as A moderation reports --limit 20
  [[ "$(cj "[..|strings|select(. == \"$REPORT\")] | length")" -ge 1 ]] \
    && pass report-in-queue "amy's NIP-56 report is in the owner's queue (buzz-cli moderation reports)" \
    || fail report-in-queue "queue: $(head -c 300 <<<"$COUT") $(cli_err A)"
  # The queue through amy (the app's BuzzReportsReader): the owner sees B's report, a member is refused.
  amy_as A buzz report list "$RELAY" --status open
  [[ $RC -eq 0 && "$(j "[.reports[]? | select(.report_event_id == \"$REPORT\")] | length")" == "1" ]] \
    && pass report-list-amy "amy buzz report list (owner) shows the report: $(j -c "[.reports[]? | select(.report_event_id == \"$REPORT\")][0] | {target_kind, report_type, channel_id}")" \
    || fail report-list-amy "rc=$RC $(last_err A) $(head -c 300 <<<"$OUT")"
  amy_as C buzz report list "$RELAY"
  [[ $RC -ne 0 ]] && pass report-list-member-refused "a plain member's queue read is refused: $(last_err C | jq -r .detail)" \
    || fail report-list-member-refused "member C read the queue: $(head -c 200 <<<"$OUT")"
  # Resolve with delete: the reported message goes (9005), then the 9044 closes the report.
  amy_as A buzz report resolve "$RELAY" "$REPORT" --action delete --reason "harness: removed"
  RES_DEL=$(j '.delete_event_id // empty')
  [[ $RC -eq 0 && -n "$RES_DEL" ]] && pass report-resolve-delete "amy resolved B's report with delete (9005 $RES_DEL + 9044 $(j .event_id))" \
    || fail report-resolve-delete "rc=$RC $(last_err A)"
  amy_as B buzz read "$RELAY" "$PRIV" --limit 50
  [[ "$(j "[.messages[]?.id] | index(\"$MEDIA_MSG\") == null")" == "true" ]] && pass report-resolve-delete-effect "the reported message is gone from the channel" \
    || fail report-resolve-delete-effect "$MEDIA_MSG still served"
  buzz_as A moderation reports --status resolved --limit 20
  [[ "$(cj "[..|objects|select(.report_event_id? == \"$REPORT\" and .status? == \"resolved\")] | length")" -ge 1 ]] \
    && pass report-resolved-in-cli "buzz-cli's queue shows amy's resolution: $(cj -c "[..|objects|select(.report_event_id? == \"$REPORT\")][0] | {status, resolved_by}")" \
    || fail report-resolved-in-cli "$(head -c 300 <<<"$COUT") $(cli_err A)"
  # Dismiss: a second report (on a person) closed as unfounded; then buzz-cli files and resolves one, amy reads it.
  amy_as C event --kind 1984 --content "second harness report" --relay "$RELAY" --tags "[[\"p\",\"${HEX[E]}\",\"spam\"]]"
  REPORT2=$(j '.event.id // empty')
  sleep 1
  amy_as A buzz report resolve "$RELAY" "$REPORT2" --action dismiss
  [[ $RC -eq 0 && "$(j .status)" == "dismissed" ]] && pass report-dismiss "amy dismissed C's report on a person (status dismissed)" || fail report-dismiss "rc=$RC $(last_err A)"
  amy_as A buzz report list "$RELAY" --status dismissed
  [[ "$(j "[.reports[]? | select(.report_event_id == \"$REPORT2\")] | length")" == "1" ]] && pass report-dismiss-listed "the dismissed report is in the dismissed queue" \
    || fail report-dismiss-listed "$(head -c 300 <<<"$OUT")"
  export RESULT_DIRECTION="cp→amy"
  buzz_as C messages report --pubkey "${HEX[F]}" --reason spam --note "from buzz-cli"
  amy_as A buzz report list "$RELAY" --status open
  CP_REPORT=$(j -r "[.reports[]? | select(.target == \"${HEX[F]}\" and .reporter == \"${HEX[C]}\")][0].report_event_id // empty")
  [[ -n "$CP_REPORT" ]] && pass report-cli-in-amy "amy's queue read shows buzz-cli's report ($CP_REPORT)" || fail report-cli-in-amy "cli rc=$CRC $(cli_err C); $(head -c 300 <<<"$OUT")"
  [[ -n "$CP_REPORT" ]] && buzz_as A moderation resolve --report "$CP_REPORT" --status resolved --action escalate --reason "to the operator"
  amy_as A buzz report list "$RELAY"
  [[ -n "$CP_REPORT" && "$(j -r "[.reports[]? | select(.report_event_id == \"$CP_REPORT\")][0].status // empty")" != "open" ]] \
    && pass report-cli-resolve-in-amy "amy sees buzz-cli's resolution: $(j -c "[.reports[]? | select(.report_event_id == \"$CP_REPORT\")][0] | {status, resolved_by}")" \
    || fail report-cli-resolve-in-amy "cli rc=$CRC $(cli_err A)"
  unset RESULT_DIRECTION
fi

# ---------------------------------------------------------------------------
banner "24. Unlisted channels (buzz-unlisted-channels)"
# ---------------------------------------------------------------------------
if ! has_ext buzz-unlisted-channels; then
  post_pin_missing unlisted "this relay does not advertise buzz-unlisted-channels"
else
  amy_as A relaygroup create "$RELAY" --name "unlisted-$RANDOM" --unlisted
  UNL=$(j '.group_id // empty')
  [[ $RC -eq 0 && "$(j .unlisted)" == "true" ]] && pass unlisted-create "amy relaygroup create --unlisted ($UNL)" || fail unlisted-create "rc=$RC $(last_err A)"
  amy_as A buzz post "$RELAY" "$UNL" "said in an unlisted channel"
  amy_as A relaygroup info "$RELAY" "$UNL"
  [[ "$(j .unlisted)" == "true" ]] && pass unlisted-flag "the relay's 39000 carries the bare unlisted flag" || fail unlisted-flag "info: $(head -c 300 <<<"$OUT")"
  amy_as E relaygroup browse "$RELAY"
  [[ "$(j "[.groups[]?.group_id] | index(\"$UNL\") == null")" == true && "$(j "[.groups[]?.group_id] | index(\"$STREAM\") != null")" == true ]] \
    && pass unlisted-hidden-from-browse "a non-member's directory read lists $STREAM but not the unlisted channel" || fail unlisted-hidden-from-browse "$(j -c '[.groups[]?.group_id]')"
  amy_as E relaygroup info "$RELAY" "$UNL"
  [[ $RC -eq 0 && -n "$(j '.name // empty')" ]] && pass unlisted-readable-by-id "a non-member reads its 39000 by #d" || fail unlisted-readable-by-id "rc=$RC"
  amy_as E buzz read "$RELAY" "$UNL" --limit 10
  [[ "$(j '[.messages[]?.content] | index("said in an unlisted channel") != null')" == true ]] && pass unlisted-readable-by-h "a non-member reads its messages by #h" \
    || fail unlisted-readable-by-h "read: $(head -c 200 <<<"$OUT")"
  amy_as E relaygroup join "$RELAY" "$UNL"
  amy_as E relaygroup browse "$RELAY"
  [[ "$(j "[.groups[]?.group_id] | index(\"$UNL\") != null")" == true ]] && pass unlisted-member-sees "after joining, E's directory read lists it" || fail unlisted-member-sees "$(j -c '[.groups[]?.group_id]')"
  amy_as A relaygroup edit "$RELAY" "$UNL" --unlisted false
  amy_as F relaygroup browse "$RELAY"
  [[ $RC -eq 0 && "$(j "[.groups[]?.group_id] | index(\"$UNL\") != null")" == true ]] && pass unlisted-edit-off "amy relaygroup edit --unlisted false lists it for non-member F" \
    || fail unlisted-edit-off "$(last_err A) $(j -c '[.groups[]?.group_id]')"
  if [[ -n "$CLI_BIN" ]]; then
    export RESULT_DIRECTION="cp→amy"
    buzz_as A channels create --name "cli-unlisted-$RANDOM" --type stream --visibility open --unlisted
    CU=$(cj '.channel_id // .id // empty')
    amy_as C relaygroup info "$RELAY" "$CU"
    [[ -n "$CU" && "$(j .unlisted)" == "true" ]] && pass unlisted-cli-read-by-amy "amy reads buzz-cli's unlisted channel as unlisted" || fail unlisted-cli-read-by-amy "cu '$CU' cli rc=$CRC $(cli_err A); $(head -c 200 <<<"$OUT")"
    export RESULT_DIRECTION="amy→cp"
    amy_as A relaygroup create "$RELAY" --name "amy-unlisted-$RANDOM" --unlisted
    AU=$(j '.group_id // empty')
    buzz_as F channels list
    [[ -n "$AU" && $CRC -eq 0 && "$(printf '%s' "$COUT" | jq -r "[..|strings|select(. == \"$AU\")] | length")" == "0" ]] \
      && pass unlisted-amy-hidden-in-cli "buzz-cli's channel list for a non-member leaves amy's unlisted channel out" || fail unlisted-amy-hidden-in-cli "cli rc=$CRC $(cli_err F)"
    # buzz-cli prints no unlisted field, so the flag crosses back the other way: buzz-cli lists
    # amy's channel again, amy reads the change.
    export RESULT_DIRECTION="cp→amy"
    buzz_as A channels update --channel "$AU" --unlisted false
    amy_as C relaygroup info "$RELAY" "$AU"
    [[ $CRC -eq 0 && "$(j .unlisted)" == "false" ]] && pass unlisted-cli-update-read-by-amy "buzz-cli's channels update --unlisted false on amy's channel: amy reads it listed" \
      || fail unlisted-cli-update-read-by-amy "cli rc=$CRC $(cli_err A); unlisted=$(j .unlisted)"
    unset RESULT_DIRECTION
  fi
fi

# ---------------------------------------------------------------------------
banner "25. Live membership notices (44100 added / 44101 removed)"
# ---------------------------------------------------------------------------
# A background amy keeps the `#p`=me read open; A adds E to a private channel and takes E out.
amy_bg() { # who outfile args… (a background amy; wait on it with `wait`)
  local who="$1" out="$2"; shift 2
  HOME="$STATE_DIR/home-$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" >"$out" 2>>"$LOG_DIR/amy-$who.err" &
}
create_channel A "live-members-$RANDOM" stream private
LIVE_CH=$CREATED_ID
amy_bg E "$STATE_DIR/membership-live.json" buzz membership "$RELAY" --live 25
BG=$!
sleep 10
amy_as A relaygroup put-user "$RELAY" "$LIVE_CH" "${HEX[E]}"
sleep 3
amy_as A relaygroup remove-user "$RELAY" "$LIVE_CH" "${HEX[E]}"
wait "$BG"
LIVE=$(cat "$STATE_DIR/membership-live.json"); printf 'membership live: %s\n' "$LIVE" >>"$LOG_FILE"
LIVE_TYPES=$(jq -r "[.live[]? | select(.channel == \"$LIVE_CH\") | .type] | join(\",\")" <<<"$LIVE" 2>/dev/null)
[[ "$LIVE_TYPES" == *added* ]] && pass membership-live-added "E's live amy read got the 44100 for $LIVE_CH as it was issued" || fail membership-live-added "live types '$LIVE_TYPES': $(head -c 300 <<<"$LIVE")"
[[ "$LIVE_TYPES" == *removed* ]] && pass membership-live-removed "and the 44101 when A took E out" || fail membership-live-removed "live types '$LIVE_TYPES'"
[[ "$(jq -r "[.live[]? | select(.channel == \"$LIVE_CH\") | .author] | unique | join(\",\")" <<<"$LIVE")" == "$RELAY_SELF" ]] \
  && pass membership-live-relay-signed "both are signed by the relay's own key" || fail membership-live-relay-signed "authors $(jq -c '[.live[]?.author]' <<<"$LIVE")"

# ---------------------------------------------------------------------------
banner "26. Live mentions (NIP-LM, buzz-live-mentions)"
# ---------------------------------------------------------------------------
if ! has_ext buzz-live-mentions; then
  post_pin_missing live-mentions "this relay does not advertise buzz-live-mentions"
else
  # buzz-cli refuses to mention someone who is not in the channel ("mentioned pubkeys are not
  # channel members", a client check), so E joins the stream first.
  amy_as A relaygroup put-user "$RELAY" "$STREAM" "${HEX[E]}"
  amy_as E buzz mentions "$RELAY" --limit 5
  [[ $RC -eq 0 ]] && pass lm-history "amy buzz mentions reads the marked filter's history ($(j '.history | length') rows)" || fail lm-history "rc=$RC $(last_err E)"
  amy_bg E "$STATE_DIR/mentions-live.json" buzz mentions "$RELAY" --live 25
  BG=$!
  sleep 10
  amy_as A buzz post "$RELAY" "$STREAM" "amy A mentions E $RANDOM" --mention "${HEX[E]}"
  LM_AMY=$(j '.event_id // empty')
  LM_CLI=""
  if [[ -n "$CLI_BIN" ]]; then
    buzz_as B messages send --channel "$STREAM" --content "buzz-cli B pings E $RANDOM" --mention "${HEX[E]}"
    LM_CLI=$(cj '.event_id // empty')
  fi
  wait "$BG"
  LM=$(cat "$STATE_DIR/mentions-live.json"); printf 'mentions live: %s\n' "$LM" >>"$LOG_FILE"
  [[ -n "$LM_AMY" && "$(jq -r "[.live[]?.id] | index(\"$LM_AMY\") != null" <<<"$LM")" == true ]] \
    && pass lm-live-amy "E's live NIP-LM read got amy A's mention as it was posted" || fail lm-live-amy "id '$LM_AMY', closed '$(jq -r .closed <<<"$LM")': $(head -c 300 <<<"$LM")"
  if [[ -n "$CLI_BIN" ]]; then
    export RESULT_DIRECTION="cp→amy"
    [[ -n "$LM_CLI" && "$(jq -r "[.live[]?.id] | index(\"$LM_CLI\") != null" <<<"$LM")" == true ]] \
      && pass lm-live-cli "and buzz-cli B's --mention message" || fail lm-live-cli "cli id '$LM_CLI' rc=$CRC $(cli_err B)"
    export RESULT_DIRECTION="amy→cp"
    buzz_as C messages get --channel "$STREAM" --limit 50
    [[ "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$LM_AMY\")][0] | [..|strings|select(. == \"${HEX[E]}\")] | length" 2>/dev/null)" -ge 1 ]] \
      && pass lm-amy-mention-in-cli "buzz-cli reads amy's mention of E (its p tag)" || fail lm-amy-mention-in-cli "$(printf '%s' "$COUT" | jq -c "[..|objects|select(.id? == \"$LM_AMY\")][0]" 2>/dev/null | head -c 300)"
    unset RESULT_DIRECTION
  fi
  [[ "$(jq -r '.closed // empty' <<<"$LM")" == "" ]] && pass lm-live-stayed-open "the relay kept the marked subscription open" || info "the relay closed it: $(jq -r .closed <<<"$LM")"
fi

# ---------------------------------------------------------------------------
banner "27. Send later (NIP-SL, nip-sl)"
# ---------------------------------------------------------------------------
if ! has_ext nip-sl; then
  post_pin_missing send-later "this relay does not advertise nip-sl"
else
  SL_TXT="scheduled by amy $RANDOM"
  amy_as B buzz send-later schedule "$RELAY" "$STREAM" "$SL_TXT" --in 6
  SL_ID=$(j '.send_id // empty'); SL_MSG=$(j '.message_id // empty')
  [[ $RC -eq 0 && -n "$SL_ID" ]] && pass sl-schedule "the relay took B's 30360 (send $SL_ID, message $SL_MSG)" || fail sl-schedule "rc=$RC $(last_err B)"
  amy_as C buzz read "$RELAY" "$STREAM" --limit 30
  [[ "$(j "[.messages[]?.id] | index(\"$SL_MSG\") == null")" == true ]] && pass sl-not-yet "before not_before the message is not in the channel" || fail sl-not-yet "already posted"
  amy_as B buzz send-later status "$RELAY" "$SL_ID" --wait 40
  [[ "$(j .status)" == "sent" && "$(j .posted_id)" == "$SL_MSG" && "$(j .status_author)" == "$RELAY_SELF" ]] \
    && pass sl-sent "the relay released it and reported sent in a relay-signed 30361" || fail sl-sent "status: $(head -c 300 <<<"$OUT")"
  amy_as C buzz read "$RELAY" "$STREAM" --limit 30
  ROW=$(j -c ".messages[]? | select(.id==\"$SL_MSG\")")
  [[ "$(jq -r .content <<<"$ROW" 2>/dev/null)" == "$SL_TXT" && "$(jq -r .author <<<"$ROW")" == "${HEX[B]}" ]] \
    && pass sl-posted "C reads the released message: B's own signature, the scheduled text" || fail sl-posted "row '$ROW'"
  if [[ -n "$CLI_BIN" ]]; then
    export RESULT_DIRECTION="amy→cp"
    buzz_as C messages get --channel "$STREAM" --limit 30
    [[ "$(printf '%s' "$COUT" | jq -r "[..|objects|select(.id? == \"$SL_MSG\")] | length" 2>/dev/null)" -ge 1 ]] \
      && pass sl-posted-in-cli "buzz-cli reads the message amy scheduled" || fail sl-posted-in-cli "rc=$CRC $(cli_err C)"
    unset RESULT_DIRECTION
  fi
  # Cancel: a second send cancelled before its time never posts. NIP-SL publishes no 30361 for an
  # author's cancel: the stored instruction becomes the empty cancel, and that is what reads back.
  amy_as B buzz send-later schedule "$RELAY" "$STREAM" "never posted $RANDOM" --in 30
  SL2=$(j '.send_id // empty'); SL2_MSG=$(j '.message_id // empty')
  sleep 1
  amy_as B buzz send-later cancel "$RELAY" "$SL2"
  [[ $RC -eq 0 ]] && pass sl-cancel "the relay took the cancel (generation $(j .generation))" || fail sl-cancel "rc=$RC $(last_err B)"
  amy_as B buzz send-later status "$RELAY" "$SL2"
  [[ "$(j .cancelled)" == true && "$(j '.status // "none"')" == none ]] \
    && pass sl-cancelled-status "the relay serves the author's cancel (generation $(j .generation)) and no status event" || fail sl-cancelled-status "$(head -c 300 <<<"$OUT")"
  amy_as B buzz send-later cancel "$RELAY" "$SL2"
  refused sl-cancel-again B 'send ended|stale generation' "a second cancel of an ended send"
  amy_as B buzz send-later list "$RELAY"
  [[ "$(j "[.sends[]? | select(.send_id == \"$SL_ID\" or .send_id == \"$SL2\")] | length")" == "2" ]] && pass sl-list "amy buzz send-later list shows both sends" || fail sl-list "$(head -c 300 <<<"$OUT")"
  # The relay's own checks, past amy's local ones (--force): a past date, a channel B may not post in.
  amy_as B buzz send-later schedule "$RELAY" "$STREAM" "from the past" --at $(( $(date +%s) - 3600 )) --force
  refused sl-past-refused B 'not_before in the past|past' "a send dated an hour ago"
  amy_as F buzz send-later schedule "$RELAY" "$PRIV" "F into a private channel" --in 20
  F_SL=$(j '.send_id // empty')
  if [[ $RC -ne 0 ]]; then
    pass sl-nonmember-refused "a non-member's send into a private channel is refused up front: $(last_reason F)"
  else
    amy_as F buzz send-later status "$RELAY" "$F_SL" --wait 40
    [[ "$(j .status)" == "failed" ]] && pass sl-nonmember-refused "the relay took it but reported failed at release: $(j .reason)" || fail sl-nonmember-refused "status $(head -c 300 <<<"$OUT")"
  fi
fi

banner "17. Community ban (raw kind 9040 by the relay owner)"
# ---------------------------------------------------------------------------
amy_as D relaygroup join "$RELAY" "$STREAM"
amy_as D buzz post "$RELAY" "$STREAM" "D before the ban"
[[ $RC -eq 0 ]] || fail ban-before "D could not post before the ban: $(last_reason D)"
amy_as A event --kind 9040 --relay "$RELAY" --tags "[[\"p\",\"${HEX[D]}\"],[\"reason\",\"harness\"]]"
if [[ $RC -eq 0 ]]; then
  # Buzz answers a banned key's AUTH `OK false "blocked: you are banned from this community"`
  # and closes the socket (relay log: auth denied, reason banned).
  amy_as D buzz post "$RELAY" "$STREAM" "D after the ban"
  BAN_MS=$(tail -n1 "$TIMINGS_FILE" | cut -f1)
  if [[ $RC -eq 0 ]]; then
    fail ban-enforced "D still posts after the ban"
  else
    pass ban-enforced "relay owner's 9040 ban: D's next post refused (exit $RC)"
    if last_reason D | grep -q 'banned' && (( BAN_MS < 20000 )); then
      pass ban-reported "amy reports the ban: '$(last_reason D)' after $BAN_MS ms"
    else
      fail ban-reported "amy took $BAN_MS ms and reported '$(last_err D | jq -r .error)': '$(last_reason D)'; the AUTH refusal (blocked: you are banned …) never reaches the caller"
    fi
  fi
else
  fail ban-enforced "9040 refused: $(last_reason A)"
fi

# Unban (9041) through Buzz's CLI: D is back.
if [[ -n "$CLI_BIN" ]]; then
  buzz_as A moderation unban --pubkey "${HEX[D]}"
  amy_as D buzz post "$RELAY" "$STREAM" "D after the unban"
  [[ $CRC -eq 0 && $RC -eq 0 ]] && pass unban "after buzz-cli's 9041, D posts again" || fail unban "cli rc=$CRC $(cli_err A); D rc=$RC $(last_reason D)"
else
  gap unban "no buzz-cli and no amy verb for 9041"
fi

# ---------------------------------------------------------------------------
banner "28. Members-only workspace: what an invite claim really unlocks"
# ---------------------------------------------------------------------------
# A community that admits only relay members (communities.require_relay_membership, Buzz's
# per-community setting; the operator route is POST /operator/communities/membership-policy)
# refuses a non-member's AUTH `restricted: not a relay member`. The invite claim is what makes a
# member: before it H cannot post, after `amy buzz join` H can, and C (who claimed in section 10)
# never noticed.
HAS_POLICY=$(psql_q "SELECT count(*) FROM information_schema.columns WHERE table_name = 'communities' AND column_name = 'require_relay_membership'")
if [[ "${HAS_POLICY:-0}" != 1 ]]; then
  post_pin_missing members-only "this relay has no per-community members-only setting (communities.require_relay_membership)"
else
  key=$("$AMY_BIN" --json key generate 2>/dev/null)
  HEX[H]=$(jq -r .pubkey <<<"$key"); NSEC[H]=$(jq -r .nsec <<<"$key")
  mkdir -p "$STATE_DIR/home-H"
  amy_as H init --nsec "${NSEC[H]}"; amy_as H relay add "$RELAY"
  psql_q "UPDATE communities SET require_relay_membership = true"
  sleep 2   # the relay leases the policy for a second
  amy_as H buzz post "$RELAY" "$STREAM" "H before any invite"
  # The relay refuses H's AUTH ("restricted: not a relay member"); the post is then auth-required.
  refused members-only-stranger H 'not a relay member|auth-required' "a stranger's post in a members-only workspace"
  amy_as C buzz post "$RELAY" "$STREAM" "C, a member through the invite it claimed"
  [[ $RC -eq 0 ]] && pass members-only-member-posts "C (claimed an invite in section 10) still posts" || fail members-only-member-posts "rc=$RC $(last_reason C)"
  sleep 1
  MO_BODY='{}'
  MO_MINT=$(curl -s -X POST "$HTTP/api/invites" -H 'Content-Type: application/json' \
    -H "Authorization: Nostr $(nip98 A POST "$HTTP/api/invites" "$MO_BODY")" -d "$MO_BODY")
  MO_URL=$(jq -r '.url // empty' <<<"$MO_MINT" 2>/dev/null)
  amy_as H buzz join "$MO_URL"
  [[ $RC -eq 0 ]] && pass members-only-claim "H claims an invite (amy buzz join): status=$(j .status)" || fail members-only-claim "rc=$RC $(last_reason H) mint '$MO_MINT'"
  MO_TXT="H after the invite $RANDOM"
  amy_as H buzz post "$RELAY" "$STREAM" "$MO_TXT"
  MO_MSG=$(j '.event_id // empty')
  [[ $RC -eq 0 ]] && pass members-only-unlocked "after the claim the relay takes H's AUTH and post" || fail members-only-unlocked "rc=$RC $(last_reason H)"
  amy_as C buzz read "$RELAY" "$STREAM" --limit 30
  [[ -n "$MO_MSG" && "$(j "[.messages[]?.id] | index(\"$MO_MSG\") != null")" == true ]] && pass members-only-unlocked-read "C reads H's post" \
    || fail members-only-unlocked-read "H's $MO_MSG not in C's read"
  psql_q "UPDATE communities SET require_relay_membership = false"
fi

# ---------------------------------------------------------------------------
banner "29. Profiles by tag, the reserved channel id (buzz f5c47f1a7, 65a966a0b)"
# ---------------------------------------------------------------------------
# A tag filter on kind 0 matches in SQL before the page limit (f5c47f1a7). One older profile
# carries the tag and five newer ones don't: {kinds:[0], #t:[T], limit:2} must still find it.
# Before, the relay read the newest two profiles, then dropped both for lacking the tag.
P0_TAG="interop-profile-$RANDOM$RANDOM"
amy_as E event --kind 0 --content '{"name":"tagged-e"}' --relay "$RELAY" --tags "[[\"t\",\"$P0_TAG\"],[\"k\",\"github\"]]"
P0_ID=$(j '.event.id // empty')
[[ $RC -eq 0 && -n "$P0_ID" ]] || fail profile-tag-setup "E's tagged kind 0: rc=$RC $(last_reason E)"
sleep 1
P0_NEWER=0
for n in 1 2 3 4 5; do
  who="P$n"
  key=$("$AMY_BIN" --json key generate 2>/dev/null)
  HEX[$who]=$(jq -r .pubkey <<<"$key"); NSEC[$who]=$(jq -r .nsec <<<"$key")
  mkdir -p "$STATE_DIR/home-$who"
  amy_as "$who" init --nsec "${NSEC[$who]}"; amy_as "$who" relay add "$RELAY"
  amy_as "$who" event --kind 0 --content "{\"name\":\"untagged-$n\"}" --relay "$RELAY"
  [[ $RC -eq 0 ]] && P0_NEWER=$((P0_NEWER + 1))
done
amy_as C fetch --kind 0 --tag "t=$P0_TAG" --limit 2 --relay "$RELAY" --timeout 6
P0_GOT=$(j '[.events[]?.id] | join(",")')
[[ $RC -eq 0 && "$P0_GOT" == "$P0_ID" ]] \
  && pass profile-tag-before-limit "{kinds:[0], #t, limit:2} finds E's older tagged profile past $P0_NEWER newer untagged ones" \
  || fail profile-tag-before-limit "rc=$RC got [$P0_GOT], want $P0_ID ($P0_NEWER newer untagged profiles)"
# Different tag names must all match (NIP-01): #t and #k both name E's profile, #t and a #k it lacks don't.
amy_as C fetch --kind 0 --tag "t=$P0_TAG,k=github" --limit 2 --relay "$RELAY" --timeout 6
P0_AND=$(j '[.events[]?.id] | join(",")')
amy_as C fetch --kind 0 --tag "t=$P0_TAG,k=gitlab" --limit 2 --relay "$RELAY" --timeout 6
P0_NONE=$(j '.count // ([.events[]?]|length)')
[[ "$P0_AND" == "$P0_ID" && "$P0_NONE" == 0 ]] \
  && pass profile-tags-all-names "#t+#k finds it, #t with a #k it lacks finds nothing" \
  || fail profile-tags-all-names "#t+#k got [$P0_AND] (want $P0_ID); #t+#k=gitlab count=$P0_NONE (want 0)"

# The all-zero UUID is the relay's id for rows of no channel (65a966a0b): an `h` naming it is
# refused for every event, not only migration writes.
amy_as B event --kind 9 --content "into the home id" --relay "$RELAY" --tags '[["h","00000000-0000-0000-0000-000000000000"]]'
refused home-channel-id-refused B 'channel ID is reserved' "a kind 9 whose h names the all-zero channel id"

# ---------------------------------------------------------------------------
banner "30. Community maintainers (kind 9034, buzz-community-maintainers; buzz #10048)"
# ---------------------------------------------------------------------------
# A grant is community-wide and independent of roles. Owners change the grants of admins and
# members, admins only of members, nobody an owner's; the target must be a member. The relay
# republishes its 13534 roster with a ["grant", <pubkey>, "maintainer"] after each member tag,
# which `amy buzz community members` (BuzzCommunityGrants.standingsOf, also behind the members
# screen) reads back.
if ! has_ext buzz-community-maintainers; then
  post_pin_missing maintainers "the relay does not advertise buzz-community-maintainers"
else
  grants_of() { # reader pubkey → the member's grants, comma-joined (empty when none), or "absent"
    amy_as "$1" buzz community members "$RELAY" --timeout 6
    j --arg p "$2" '[.members[]? | select(.pubkey == $p)] | if length == 0 then "absent" else (.[0].grants | join(",")) end'
  }
  amy_as A buzz community add "$RELAY" "${HEX[B]}"
  [[ $RC -eq 0 ]] || fail maint-setup "add B to the community: rc=$RC $(last_reason A)"
  amy_as A buzz community add "$RELAY" "${HEX[E]}" --role admin
  [[ $RC -eq 0 ]] || fail maint-setup "add E as a community admin: rc=$RC $(last_reason A)"
  amy_as A buzz community members "$RELAY" --timeout 6
  [[ "$(j .grants_supported)" == true && "$(j --arg p "${HEX[E]}" '.members[]? | select(.pubkey == $p) | .role')" == admin ]] \
    && pass maint-roster "the 13534 roster lists E as admin ($(j '.members | length') members) and NIP-11 advertises grants" \
    || fail maint-roster "$(head -c 400 <<<"$OUT")"

  amy_as A buzz community grant "$RELAY" "${HEX[B]}" maintainer
  [[ $RC -eq 0 ]] && pass maint-owner-grants "owner A made member B a maintainer" || fail maint-owner-grants "rc=$RC $(last_reason A)"
  sleep 1
  G1=$(grants_of B "${HEX[B]}")
  [[ "$G1" == maintainer ]] && pass maint-roster-grant "B reads its own grant on the relay's roster" || fail maint-roster-grant "B's grants on the roster: '$G1'"

  amy_as E buzz community grant "$RELAY" "${HEX[B]}" maintainer --revoke
  [[ $RC -eq 0 ]] && pass maint-admin-revokes "admin E revoked member B's grant" || fail maint-admin-revokes "rc=$RC $(last_reason E)"
  sleep 1
  G2=$(grants_of A "${HEX[B]}")
  [[ -z "$G2" ]] && pass maint-roster-revoked "the roster drops B's grant" || fail maint-roster-revoked "B's grants after the revoke: '$G2'"
  amy_as E buzz community grant "$RELAY" "${HEX[B]}" maintainer
  [[ $RC -eq 0 ]] && pass maint-admin-grants "admin E made member B a maintainer again" || fail maint-admin-grants "rc=$RC $(last_reason E)"

  amy_as E buzz community grant "$RELAY" "${HEX[A]}" maintainer
  refused maint-admin-not-owner E "cannot change this member's grants" "admin E granting the owner"
  amy_as E buzz community grant "$RELAY" "${HEX[E]}" maintainer
  refused maint-admin-not-admin E "cannot change this member's grants" "admin E granting an admin (itself)"
  amy_as B buzz community grant "$RELAY" "${HEX[B]}" maintainer --revoke
  refused maint-member-refused B 'must be admin or owner' "member B changing its own grant"
  # A key that never reached the relay (every harness identity that posted is a member by now).
  MAINT_STRANGER=$("$AMY_BIN" --json key generate 2>/dev/null | jq -r .pubkey)
  amy_as A buzz community grant "$RELAY" "$MAINT_STRANGER" maintainer
  refused maint-nonmember-refused A 'not a member of this community' "a grant to a key that is no member"
  amy_as A buzz community grant "$RELAY" "${HEX[B]}" superpowers
  refused maint-unknown-grant A 'grant' "an unknown grant name"
  # Two grant tags in one 9034 (no amy verb makes one): the app's builder never does either.
  amy_as A event --kind 9034 --relay "$RELAY" --tags "[[\"p\",\"${HEX[B]}\"],[\"grant\",\"maintainer\",\"true\"],[\"grant\",\"maintainer\",\"false\"]]"
  refused maint-two-grant-tags A 'exactly one grant tag' "a 9034 with two grant tags"

  # A role change (9032) keeps the grants.
  amy_as A buzz community role "$RELAY" "${HEX[B]}" admin
  [[ $RC -eq 0 ]] || fail maint-role-keeps "9032 B → admin: rc=$RC $(last_reason A)"
  sleep 1
  amy_as A buzz community members "$RELAY" --timeout 6
  G3=$(j --arg p "${HEX[B]}" '.members[]? | select(.pubkey == $p) | "\(.role) \(.grants | join(","))"')
  [[ "$G3" == "admin maintainer" ]] && pass maint-role-keeps "B, now admin, is still a maintainer" || fail maint-role-keeps "B on the roster: '$G3'"
  amy_as A buzz community role "$RELAY" "${HEX[B]}" member
fi

# ---------------------------------------------------------------------------
banner "31. Agent role grants (kind 30181, NIP-OA delegation; buzz #10212, BUZZ_AGENT_BINDINGS)"
# ---------------------------------------------------------------------------
# A (G's recorded owner) delegates G's `admin` role to a group: the group's members may then add
# the owner_only G to channels they are in, and remove it. Retirement is the only revocation.
# Before the grant B's add is refused by G's policy; after it, it is taken; after the retirement,
# refused again. The relay checks the rest of NIP-OA's rules on each grant.
HAS_GRANTS=$(psql_q "SELECT count(*) FROM information_schema.tables WHERE table_name = 'agent_grant_admissions'")
if [[ "${HAS_GRANTS:-0}" != 1 ]]; then
  post_pin_missing agent-grants "this relay has no agent role grants (no agent_grant_admissions table)"
elif ! has_ext buzz-groups; then
  post_pin_missing agent-grants "the relay does not advertise buzz-groups, which grants name"
else
  amy_as A relaygroup create "$RELAY" --name "agent-admins-$RANDOM" --group
  AG_GRP=$(j '.group_id // empty')
  amy_as A relaygroup put-user "$RELAY" "$AG_GRP" "${HEX[B]}"
  amy_as A relaygroup create "$RELAY" --name "agent-users-$RANDOM" --group
  AG_GRP2=$(j '.group_id // empty')
  create_channel A "agent-room-$RANDOM" stream open
  AG_ROOM=$CREATED_ID
  amy_as B relaygroup join "$RELAY" "$AG_ROOM"
  [[ -n "$AG_GRP" && -n "$AG_GRP2" && -n "$AG_ROOM" ]] || fail ag-setup "groups '$AG_GRP' '$AG_GRP2', room '$AG_ROOM'"
  psql_q "UPDATE users SET channel_add_policy = 'owner_only' WHERE pubkey = decode('${HEX[G]}','hex')" >/dev/null

  amy_as B relaygroup put-user "$RELAY" "$AG_ROOM" "${HEX[G]}"
  refused ag-before-grant B 'owner_only' "B adding the owner_only G before any grant"

  amy_as A buzz agent grant "$RELAY" "${HEX[G]}" "$AG_GRP"
  AG_ID=$(j '.event_id // empty')
  [[ $RC -eq 0 && -n "$AG_ID" ]] && pass ag-grant "owner A granted admin on G to group $AG_GRP" || fail ag-grant "rc=$RC $(last_reason A)"
  amy_as B buzz agent grants "$RELAY" --agent "${HEX[G]}"
  [[ "$(j --arg g "$AG_GRP" '[.grants[]? | select(.group_id == $g and .role == "admin" and .state == "active")] | length')" == 1 ]] \
    && pass ag-read-by-agent "B reads the active grant by #p" || fail ag-read-by-agent "$(head -c 400 <<<"$OUT")"
  amy_as B buzz agent grants "$RELAY" --group "$AG_GRP"
  [[ "$(j '[.grants[]? | select(.state == "active")] | length')" == 1 ]] \
    && pass ag-read-by-group "B reads it by #a (39000:<relay>:<group>)" || fail ag-read-by-group "$(head -c 400 <<<"$OUT")"

  amy_as B relaygroup put-user "$RELAY" "$AG_ROOM" "${HEX[G]}"
  [[ $RC -eq 0 ]] && pass ag-member-places "a member of the admin group adds the owner_only G" || fail ag-member-places "rc=$RC $(last_reason B)"
  amy_as B relaygroup remove-user "$RELAY" "$AG_ROOM" "${HEX[G]}"
  [[ $RC -eq 0 ]] && pass ag-member-removes "and removes it" || fail ag-member-removes "rc=$RC $(last_reason B)"

  amy_as A buzz agent grant "$RELAY" "${HEX[G]}" "$AG_GRP2"
  refused ag-one-admin-group A 'another group holds' "a second active admin grant"
  amy_as A buzz agent grant "$RELAY" "${HEX[G]}" "$AG_GRP2" --role use
  [[ $RC -eq 0 ]] && pass ag-use-grant "a use grant to a second group is taken" || fail ag-use-grant "rc=$RC $(last_reason A)"
  amy_as B buzz agent grant "$RELAY" "${HEX[G]}" "$AG_GRP" --role use
  refused ag-not-owner B "not the agent's recorded owner" "B granting A's agent"

  # Shapes amy's builder never makes, through amy event: an active grant with an e, a d that
  # does not match, and a NIP-09 deletion of the grant.
  AG_A="39000:$RELAY_SELF:$AG_GRP"
  amy_as A event --kind 30181 --relay "$RELAY" --tags "[[\"d\",\"${HEX[G]}:admin:$AG_GRP\"],[\"p\",\"${HEX[G]}\"],[\"role\",\"admin\"],[\"a\",\"$AG_A\"],[\"state\",\"active\"],[\"e\",\"$AG_ID\"]]"
  refused ag-active-with-e A 'active grant takes no e tag' "an active grant with an e tag"
  amy_as A event --kind 30181 --relay "$RELAY" --tags "[[\"d\",\"${HEX[G]}:use:$AG_GRP\"],[\"p\",\"${HEX[G]}\"],[\"role\",\"admin\"],[\"a\",\"$AG_A\"],[\"state\",\"active\"]]"
  refused ag-d-mismatch A 'd must be' "a grant whose d names another role"
  amy_as A event --kind 5 --relay "$RELAY" --tags "[[\"e\",\"$AG_ID\"],[\"k\",\"30181\"]]"
  refused ag-no-nip09 A 'not deletable' "a NIP-09 deletion of the grant"
  amy_as B buzz agent grants "$RELAY" --agent "${HEX[G]}"
  [[ "$(j --arg g "$AG_GRP" '[.grants[]? | select(.group_id == $g and .role == "admin")][0] | "\(.id) \(.state)"')" == "$AG_ID active" ]] \
    && pass ag-nip09-kept "the grant is still current and active after the deletion request" || fail ag-nip09-kept "$(head -c 400 <<<"$OUT")"

  amy_as A buzz agent retire "$RELAY" "${HEX[G]}" "$AG_GRP"
  [[ $RC -eq 0 && "$(j .state)" == retired && "$(j .retires)" == "$AG_ID" ]] && pass ag-retire "A retired the grant (e = $AG_ID)" || fail ag-retire "rc=$RC $(last_reason A) $(j -c '{state,retires}')"
  amy_as B buzz agent grants "$RELAY" --agent "${HEX[G]}"
  [[ "$(j --arg g "$AG_GRP" '[.grants[]? | select(.group_id == $g and .role == "admin")][0].state')" == retired ]] \
    && pass ag-read-retired "the current grant at that address reads retired" || fail ag-read-retired "$(head -c 400 <<<"$OUT")"
  amy_as B relaygroup put-user "$RELAY" "$AG_ROOM" "${HEX[G]}"
  refused ag-after-retire B 'owner_only' "B adding G after the retirement"
  amy_as A buzz agent retire "$RELAY" "${HEX[G]}" "$AG_GRP2" --role use
  psql_q "UPDATE users SET channel_add_policy = 'anyone' WHERE pubkey = decode('${HEX[G]}','hex')" >/dev/null
fi

# ---------------------------------------------------------------------------
banner "32. Groups people join, handles and mentions (buzz #10464, #10472, #10470)"
# ---------------------------------------------------------------------------
# A group's admin-only adds can be turned off (#10464): then people join it and members add
# people, as in an open channel, and it still takes no posts. A group has a handle, what people
# type after @ to mention it, and owners can make it mentionable (#10472, relay run with
# BUZZ_MENTIONABLE_GROUPS=true): the 39000 then carries a bare `mentionable` flag and a
# `["t","mentionable"]` read finds it. A message mentions a group with a `g` tag (#10470), which
# Buzz's CLI and amy send only to a relay advertising buzz-mentionable-groups.
if ! has_ext buzz-groups; then
  post_pin_missing group-handles "the relay does not advertise buzz-groups"
elif [[ -z "$(psql_q "SELECT 1 FROM information_schema.columns WHERE table_name = 'channels' AND column_name = 'handle'")" ]]; then
  post_pin_missing group-handles "the relay predates group handles (buzz #10472)"
else
  HN="ops-$RANDOM"
  amy_as A relaygroup create "$RELAY" --name "Ops crew $HN" --group --handle "@${HN^^}" --mentionable
  GH=$(j '.group_id // empty')
  [[ $RC -eq 0 && "$(j .handle)" == "$HN" && "$(j .mentionable)" == "true" ]] \
    && pass group-handle-create "relaygroup create --handle @${HN^^} --mentionable ($GH)" || fail group-handle-create "rc=$RC $(last_reason A) $(j -c '{handle,mentionable}')"
  amy_as B relaygroup info "$RELAY" "$GH"
  [[ "$(j .handle)" == "$HN" && "$(j .mentionable)" == "true" && "$(j '(.labels // []) | index("mentionable") == null')" == "true" ]] \
    && pass group-handle-39000 "B reads handle '$HN', mentionable, and no 'mentionable' label" || fail group-handle-39000 "info $(j -c '{handle,mentionable,labels}')"
  fetch_as F 39000 "t=mentionable"
  [[ "$(printf '%s' "$OUT" | jq -r --arg g "$GH" '[..|objects|select(.kind==39000)|.tags[]|select(.[0]=="d" and .[1]==$g)]|length' 2>/dev/null)" -ge 1 ]] \
    && pass group-mentionable-listed "#t:[\"mentionable\"] lists it" || fail group-mentionable-listed "not in the #t mentionable read"
  buzz_as B groups get --group "$GH"
  [[ $CRC -eq 0 && "$(cj '.handle // .group.handle // empty')" == "$HN" ]] \
    && pass group-handle-buzz-cli "Buzz's CLI reads amy's handle" || fail group-handle-buzz-cli "crc=$CRC $(cli_err B) $(head -c 300 <<<"$COUT")"

  DN="Night shift $RANDOM"
  amy_as A relaygroup create "$RELAY" --name "$DN" --group
  GD=$(j '.group_id // empty')
  WANT=$(tr 'A-Z ' 'a-z-' <<<"$DN")
  amy_as B relaygroup info "$RELAY" "$GD"
  [[ "$(j .handle)" == "$WANT" && "$(j .mentionable)" == "false" ]] \
    && pass group-handle-default "a group named '$DN' gets handle '$WANT', not mentionable" || fail group-handle-default "info $(j -c '{handle,mentionable}') want $WANT"
  amy_as A relaygroup create "$RELAY" --name "other $RANDOM" --group --handle "$HN"
  refused group-handle-taken A 'a group with handle' "a second group with handle $HN"
  amy_as A event --kind 9002 --relay "$RELAY" --tags "[[\"h\",\"$GD\"],[\"handle\",\"night shift\"]]"
  refused group-handle-invalid A 'a group handle is 1-64' "a handle with a space"
  amy_as A relaygroup edit "$RELAY" "$STREAM" --handle "$HN-stream"
  refused group-handle-stream A 'only available on groups' "a handle on a stream"
  amy_as A relaygroup edit "$RELAY" "$GD" --handle "@Night-$HN" --mentionable true
  amy_as B relaygroup info "$RELAY" "$GD"
  [[ "$(j .handle)" == "night-$HN" && "$(j .mentionable)" == "true" ]] \
    && pass group-handle-edit "relaygroup edit --handle --mentionable true" || fail group-handle-edit "info $(j -c '{handle,mentionable}')"
  amy_as A relaygroup edit "$RELAY" "$GD" --mentionable false
  amy_as B relaygroup info "$RELAY" "$GD"
  [[ "$(j .mentionable)" == "false" ]] && pass group-mentionable-off "relaygroup edit --mentionable false" || fail group-mentionable-off "info $(j -c '{handle,mentionable}')"

  amy_as A relaygroup edit "$RELAY" "$GH" --admin-adds false
  amy_as B relaygroup info "$RELAY" "$GH"
  [[ "$(j .admin_adds)" == "false" ]] && pass group-admin-adds-off "a group's admin-only adds turned off" || fail group-admin-adds-off "info $(j -c '{admin_adds,channel_type}')"
  amy_as F relaygroup join "$RELAY" "$GH"
  [[ $RC -eq 0 && "$(j .pending)" != "true" && "$(role_of A "$GH" "${HEX[F]}")" == "member" ]] \
    && pass group-open-join "F joins the group on their own" || fail group-open-join "rc=$RC $(last_reason F) role '$(role_of A "$GH" "${HEX[F]}")'"
  amy_as F relaygroup put-user "$RELAY" "$GH" "${HEX[C]}"
  [[ $RC -eq 0 && "$(role_of A "$GH" "${HEX[C]}")" == "member" ]] \
    && pass group-member-adds "member F adds C" || fail group-member-adds "rc=$RC $(last_reason F)"
  amy_as F buzz post "$RELAY" "$GH" "posting into an open group"
  [[ $RC -ne 0 ]] && last_reason F | grep -q 'takes no posts' && pass group-open-no-posts "still no posts: $(last_reason F)" || fail group-open-no-posts "rc=$RC '$(last_reason F)'"
  buzz_as B groups create --name "cli open $RANDOM" --admin-adds false
  GC=$(cj '.group_id // .channel_id // empty')
  amy_as F relaygroup info "$RELAY" "$GC"
  [[ $CRC -eq 0 && "$(j .channel_type)" == "group" && "$(j .admin_adds)" == "false" ]] \
    && pass group-cli-open "amy reads Buzz CLI's group with admin_adds off" || fail group-cli-open "crc=$CRC $(cli_err B) info $(j -c '{channel_type,admin_adds}')"
  amy_as F relaygroup join "$RELAY" "$GC"
  [[ $RC -eq 0 ]] && pass group-cli-open-join "F joins it" || fail group-cli-open-join "rc=$RC $(last_reason F)"

  amy_as B buzz post "$RELAY" "$STREAM" "ping the crew" --mention-group "$HN"
  if has_ext buzz-mentionable-groups; then
    [[ $RC -eq 0 && "$(j '.mentioned_groups // [] | length')" == 1 ]] \
      && pass group-mention "a kind:9 with a g tag for @$HN" || fail group-mention "rc=$RC $(last_err B)"
  else
    [[ $RC -ne 0 && "$(last_err B | jq -r .error)" == unsupported ]] \
      && pass group-mention-gated "no buzz-mentionable-groups: amy sends no group mention, as Buzz's CLI" || fail group-mention-gated "rc=$RC $(last_err B)"
    buzz_as B messages send --channel "$STREAM" --content "ping" --mention-group "$HN"
    [[ $CRC -ne 0 ]] && cli_err B | grep -q 'buzz-mentionable-groups' \
      && pass group-mention-gated-cli "Buzz's CLI refuses it too" || fail group-mention-gated-cli "crc=$CRC $(cli_err B)"
  fi
fi

# ---------------------------------------------------------------------------
banner "33. Group routing: h-scoped content reaches the channel's relay only"
# ---------------------------------------------------------------------------
# The relaygroup-headless.sh routing checks against a real Buzz relay. H is a new member whose
# outbox is the Buzz relay AND an embedded geode (`amy serve`): whatever reaches the geode left the
# channel. H's message (with a mention), reaction, repost and the kind 5s deleting them must carry
# the channel's `h`, be taken by Buzz, and never reach the geode.
ROUTE_OUTBOX_PORT=$((PORT + 20))
ROUTE_OUTBOX="ws://127.0.0.1:$ROUTE_OUTBOX_PORT"
key=$("$AMY_BIN" --json key generate 2>/dev/null)
HEX[H]=$(jq -r .pubkey <<<"$key"); NSEC[H]=$(jq -r .nsec <<<"$key")
mkdir -p "$STATE_DIR/home-H"
amy_as H init --nsec "${NSEC[H]}"
HOME="$STATE_DIR/home-H" "$AMY_BIN" --account H --secret-backend plaintext serve --port "$ROUTE_OUTBOX_PORT" >"$LOG_DIR/route-outbox.log" 2>&1 &
ROUTE_OUTBOX_PID=$!
for _ in $(seq 1 30); do grep -q listening "$LOG_DIR/route-outbox.log" 2>/dev/null && break; sleep 0.5; done
amy_as H relay add "$RELAY"
amy_as H relay add "$ROUTE_OUTBOX"
create_channel A "route-$RANDOM" stream open
ROUTE=$CREATED_ID
amy_as A buzz post "$RELAY" "$ROUTE" "A's message for H to react to"
ROUTE_ROOT=$(j '.event_id // empty')
amy_as H relaygroup join "$RELAY" "$ROUTE"

# route_check ID EVENT KIND WHAT → EVENT is on Buzz with h=$ROUTE and not on the geode outbox.
route_check() {
  local id="$1" ev="$2" kind="$3" what="$4" on_buzz on_geode
  amy_as A fetch --kind "$kind" --tag "h=$ROUTE" --relay "$RELAY" --timeout 6
  on_buzz=$(printf '%s' "$OUT" | jq --arg i "$ev" '[..|objects|select(.id? == $i)] | length' 2>/dev/null)
  amy_as H fetch --kind "$kind" --author "${HEX[H]}" --relay "$ROUTE_OUTBOX" --timeout 4
  on_geode=$(printf '%s' "$OUT" | jq --arg i "$ev" '[..|objects|select(.id? == $i)] | length' 2>/dev/null)
  if [[ -n "$ev" && "${on_buzz:-0}" -ge 1 && "${on_geode:-1}" -eq 0 ]]; then
    pass "$id" "$what $ev carries h=$ROUTE, Buzz took it, the outbox geode never saw it"
  else
    fail "$id" "$what ${ev:-<none>}: on Buzz with h ${on_buzz:-?}, on the outbox geode ${on_geode:-?}"
  fi
}

amy_as H relaygroup message "$RELAY" "$ROUTE" "hi nostr:$("$AMY_BIN" --json encode npub "${HEX[B]}" | jq -r .npub) from H"
ROUTE_MSG=$(j '.event_id // empty')
[[ $RC -eq 0 && "$(j "[.tags[]? | select(.[0]==\"p\" and .[1]==\"${HEX[B]}\")] | length")" == "1" ]] \
  && pass route-mention-p "H's mention of B carries B's p tag" || fail route-mention-p "rc=$RC $(last_err H) tags $(j -c '.tags // []')"
route_check route-message "$ROUTE_MSG" 9 "H's kind 9"

amy_as H notes react "$ROUTE_ROOT" --content "🚀" --relay "$RELAY"
ROUTE_REACT=$(j '.event_id // empty')
[[ $RC -eq 0 ]] || fail route-reaction-sent "rc=$RC $(last_err H)"
route_check route-reaction "$ROUTE_REACT" 7 "H's reaction"

amy_as H notes repost "$ROUTE_ROOT" --relay "$RELAY"
# Buzz takes no kind 6/16 (it answers "restricted: unknown event kind"), so amy, like the app, reads
# the host's NIP-11, sees Buzz and refuses the repost before signing anything: exit 1, error
# "unsupported", and no repost anywhere, neither on Buzz nor on the outbox geode.
if [[ $RC -ne 0 && "$(last_err H | jq -r .error)" == unsupported ]]; then
  amy_as H fetch --kind 16 --author "${HEX[H]}" --relay "$ROUTE_OUTBOX" --timeout 4
  on_geode=$(printf '%s' "$OUT" | jq '[..|objects|select(.kind? == 16)] | length' 2>/dev/null)
  amy_as A fetch --kind 16 --author "${HEX[H]}" --relay "$RELAY" --timeout 6
  on_buzz=$(printf '%s' "$OUT" | jq '[..|objects|select(.kind? == 16)] | length' 2>/dev/null)
  if [[ "${on_geode:-1}" -eq 0 && "${on_buzz:-1}" -eq 0 ]]; then
    pass route-repost "amy refuses H's repost of a Buzz channel message (Buzz takes no kind 6/16); nothing was published"
  else
    fail route-repost "amy refused the repost but a kind 16 of H's is on the outbox geode (${on_geode:-?}) or Buzz (${on_buzz:-?})"
  fi
  ROUTE_REPOST=""
  gap route-delete-repost "no repost on Buzz to delete (Buzz refuses kind 16, so amy sends none)"
elif [[ $RC -ne 0 ]]; then
  fail route-repost "H's repost of A's channel message: want error 'unsupported', got rc=$RC $(last_err H) $(last_reason H)"
  ROUTE_REPOST=""
else
  fail route-repost "amy sent a repost Buzz refuses: $(j -c '{event_id, kind}')"
  ROUTE_REPOST=""
fi

for target in "$ROUTE_REACT:reaction" "$ROUTE_REPOST:repost" "$ROUTE_MSG:message"; do
  tid="${target%%:*}"; what="${target#*:}"
  if [[ -z "$tid" ]]; then
    [[ "$what" == repost ]] && grep -q $'^route-delete-repost\tgap' "$RESULTS_FILE" || fail "route-delete-$what" "no $what to delete"
    continue
  fi
  amy_as H delete "$tid" --relay "$RELAY"
  route_check "route-delete-$what" "$(j '.deletions[0].event_id // empty')" 5 "the kind 5 deleting H's $what"
done
# Buzz applies a member's own kind 5: the deleted message is no longer served.
amy_as A buzz read "$RELAY" "$ROUTE" --limit 20
[[ -n "$ROUTE_MSG" && "$(j "[.messages[]?.id] | index(\"$ROUTE_MSG\") == null")" == "true" ]] \
  && pass route-delete-applied "Buzz no longer serves H's deleted message" || fail route-delete-applied "H's message $ROUTE_MSG still served"

kill "$ROUTE_OUTBOX_PID" 2>/dev/null; wait "$ROUTE_OUTBOX_PID" 2>/dev/null
