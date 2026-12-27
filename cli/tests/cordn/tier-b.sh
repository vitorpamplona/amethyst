#!/usr/bin/env bash
#
# tier-b.sh — the cordn binding, end to end against the REFERENCE coordinator.
#
# Tier B of cordn-kmp's cordn/plans/2026-09-17-cordn-interop.md §6.4: a live
# counterparty, not a fixture. Three amy accounts, one local relay (geode),
# one reference coordinator, and the whole lifecycle — publish a KeyPackage,
# create a group, invite, open the Welcome without joining, join, talk in both
# directions, and check both sides agree on epoch and membership.
#
# Then the parts that lifecycle never reaches, each driven directly, so that
# all eleven coordinator tools of `spec/00.md` are exercised against a real
# coordinator: a third account who ASKS to join rather than being invited
# (join_request_store, join_request_take_many), a withdrawn KeyPackage
# (kp_remove), a backlog big enough to be chunked (CEP-22), and a message
# pushed down an open stream (msg_sub_many).
#
# Last, two round-5 audit checks amy can reach: K2 (a reader away across a
# Commit gets the messages in order, each at its own epoch, and the Commit
# named by its committer between them) and K6 (a burst of twenty writes, then
# a restarted reader, loses and repeats nothing).
#
# The reference coordinator it runs against is UNLICENSED — read the header of
# stack.sh, which boots it, before running this. Nothing here is wired into a
# build, and it must not become so.
#
# Sibling: interop-client.sh puts amy and the reference CLIENT in one group,
# which is the test this one does not do — here both MLS endpoints are ours.
#
# Prereqs: see stack.sh.
#
# Usage:
#   ./cli/tests/cordn/tier-b.sh              # boot everything, run, tear down
#   KEEP=1 ./cli/tests/cordn/tier-b.sh       # leave the relay + coordinator up
#
# Exit 0 only if every step passed.

set -uo pipefail

WORK="${WORK:-$(mktemp -d)}"
PORT="${PORT:-7447}"
CONTAINER="${CONTAINER:-cordn-tier-b}"
# shellcheck source=stack.sh
. "$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)/stack.sh"

export AMY_PASSPHRASE="${AMY_PASSPHRASE:-tier-b}"

fail=0
step() { echo; echo "── $*"; }
ok() { echo "   ok: $*"; }
bad() { echo "   FAIL: $*"; fail=1; }

# Every amy run is its own process, which is the point: the cursor on disk is
# the only thing carrying continuity between them.
alice() { HOME="$WORK/alice" "$AMY" --account alice --secret-backend ncryptsec "$@" 2>/dev/null; }
bob() { HOME="$WORK/bob" "$AMY" --account bob --secret-backend ncryptsec "$@" 2>/dev/null; }
carol() { HOME="$WORK/carol" "$AMY" --account carol --secret-backend ncryptsec "$@" 2>/dev/null; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(json.dumps(d$1) if not isinstance(d$1,str) else d$1)"; }

trap stack_down EXIT

stack_require

step "boot geode on $RELAY, and the reference coordinator"
stack_up
ok "coordinator $COORD"

step "three accounts"
# Carol is here for the door nobody knocks on in the two-party flow: bob is
# invited, so he never sends a join request.
mkdir -p "$WORK/alice" "$WORK/bob" "$WORK/carol"
alice create --json >/dev/null
bob create --json >/dev/null
carol create --json >/dev/null
ALICE_PK=$(alice whoami --json | field "['hex']")
BOB_PK=$(bob whoami --json | field "['hex']")
CAROL_PK=$(carol whoami --json | field "['hex']")
ok "alice $ALICE_PK"
ok "bob   $BOB_PK"
ok "carol $CAROL_PK"

step "all three remember the coordinator"
alice cordn coordinator add --coordinator "$COORD" --relay "$RELAY" --label tier-b --json >/dev/null
bob cordn coordinator add --coordinator "$COORD" --relay "$RELAY" --label tier-b --json >/dev/null
carol cordn coordinator add --coordinator "$COORD" --relay "$RELAY" --label tier-b --json >/dev/null

step "the MCP handshake"
# The first thing to break if the transport regresses, and the cheapest to
# check. A timeout here means the coordinator never saw the request at all —
# which is exactly how §7.1's finding 1 presented.
INFO=$(alice cordn coordinator info --json)
echo "   $INFO"
[ "$(echo "$INFO" | field "['reachable']")" = "true" ] && ok "reachable" || bad "no initialize response"

step "bob publishes a KeyPackage"
KP=$(bob cordn keypackage publish --json)
echo "   $KP"
[ -n "$(echo "$KP" | field "['published'][0]['kp_ref']")" ] && ok "published" || bad "no kp_ref"

step "alice creates a group"
GROUP=$(alice cordn group create --name "Tier B" --about "live" --json)
echo "   $GROUP"
GID=$(echo "$GROUP" | field "['gid']")
[ -n "$GID" ] && ok "gid $GID" || bad "no gid"

step "alice invites bob"
INVITE=$(alice cordn invite --pubkey "$BOB_PK" --json)
echo "   $INVITE"
[ "$(echo "$INVITE" | field "['epoch']")" = "1" ] && ok "epoch 1 after the commit" || bad "epoch did not advance"

step "bob opens the invitation without joining"
PENDING=$(bob cordn welcomes --json)
echo "   $PENDING"
[ "$(echo "$PENDING" | field "['pending'][0]['gid']")" = "$GID" ] && ok "sees $GID" || bad "no pending welcome"
[ "$(echo "$PENDING" | field "['pending'][0]['name']")" = "Tier B" ] && ok "reads the name out of the Welcome" || bad "no metadata in the Welcome"

step "bob joins"
JOINED=$(bob cordn join --all --json)
echo "   $JOINED"
[ "$(echo "$JOINED" | field "['joined']")" = "[\"$GID\"]" ] && ok "joined" || bad "join failed"

step "alice sends, bob reads"
SENT=$(alice cordn send --text "hello from amy" --json)
MSG_ID=$(echo "$SENT" | field "['id']")
GOT=$(bob cordn fetch --json)
echo "   $GOT"
[ "$(echo "$GOT" | field "['messages'][0]['id']")" = "$MSG_ID" ] && ok "same envelope id" || bad "bob did not read it"
[ "$(echo "$GOT" | field "['messages'][0]['sender']")" = "$ALICE_PK" ] && ok "sender is what MLS authenticated" || bad "wrong sender"

step "bob replies, alice reads"
BACK=$(bob cordn send --text "and hello back" --json)
BACK_ID=$(echo "$BACK" | field "['id']")
GOT2=$(alice cordn fetch --json)
echo "   $GOT2"
echo "$GOT2" | grep -q "$BACK_ID" && ok "alice read the reply" || bad "alice did not read the reply"
# §7.1 finding 2: a sender must not report its own traffic as a gap in its own
# conversation. Everything alice posted came back at a cursor she re-reads,
# and recognising it needs bookkeeping that survives the process exit.
[ "$(echo "$GOT2" | field "['undecryptable']")" = "[]" ] && ok "no self-inflicted gaps" || bad "own traffic came back undecryptable: $(echo "$GOT2" | field "['undecryptable']")"

# ── The three tools the two-party flow never reaches, and CEP-22 ────────────
# Every other step above exercises a tool as a side effect of the lifecycle.
# These four do not happen on that path, so they are driven directly.

step "carol asks to join — join_request_store"
REQ=$(carol cordn request --gid "$GID" --json)
echo "   $REQ"
[ "$(echo "$REQ" | field "['gid']")" = "$GID" ] && ok "request stored" || bad "join request not stored"
# A ref is an invitation to ask, not membership (spec/01.md §5.3).
[ "$(echo "$REQ" | field "['member']")" = "false" ] && ok "asking is not joining" || bad "request reported membership"

step "alice reads it — join_request_take_many"
PEND=$(alice cordn requests list --json)
echo "   $PEND"
[ "$(echo "$PEND" | field "['requests'][0]['pubkey']")" = "$CAROL_PK" ] && ok "sees carol" || bad "no pending request"
[ "$(echo "$PEND" | field "['requests'][0]['gid']")" = "$GID" ] && ok "for $GID" || bad "wrong gid on the request"
# Listing must NOT consume. A request is retired by answering it, not by
# reading it, and the ack rides the next call — so a reader that lost the
# process between list and accept has to still find it. Two separate amy
# runs is exactly that case.
AGAIN=$(alice cordn requests list --json)
[ "$(echo "$AGAIN" | field "['requests'][0]['pubkey']")" = "$CAROL_PK" ] && ok "still there for a second reader" || bad "reading a join request consumed it"

step "alice accepts, carol joins"
ACC=$(alice cordn requests accept --pubkey "$CAROL_PK" --json)
echo "   $ACC"
[ "$(echo "$ACC" | field "['answered'][0]['pubkey']")" = "$CAROL_PK" ] && ok "accepted" || bad "accept failed"
CJOIN=$(carol cordn join --all --json)
[ "$(echo "$CJOIN" | field "['joined']")" = "[\"$GID\"]" ] && ok "carol joined" || bad "carol did not join"
# Now it is retired — and the ack for it rode a later call, so this also
# proves the retirement survived the process that issued it.
GONE=$(alice cordn requests list --json)
[ "$(echo "$GONE" | field "['requests']")" = "[]" ] && ok "answering retired it" || bad "an answered request is still pending: $(echo "$GONE" | field "['requests']")"

step "bob withdraws a KeyPackage — kp_remove"
# Two, so there is something left to prove the removal was targeted rather
# than a wipe.
PUB=$(bob cordn keypackage publish --count 2 --json)
KEEP=$(echo "$PUB" | field "['published'][0]['kp_ref']")
DROP=$(echo "$PUB" | field "['published'][1]['kp_ref']")
WD=$(bob cordn keypackage withdraw --kp-ref "$DROP" --json)
echo "   $WD"
[ "$(echo "$WD" | field "['removed']")" = "[\"$DROP\"]" ] && ok "coordinator confirms the removal" || bad "kp_remove did not confirm $DROP"
LIST=$(bob cordn keypackage list --json)
echo "$LIST" | grep -q "$DROP" && bad "the withdrawn package is still served" || ok "gone from kp_list"
echo "$LIST" | grep -q "$KEEP" && ok "the other one survived" || bad "kp_remove took more than it was asked for"

step "a response too big for one event — CEP-22"
# The reference coordinator switches to oversized transfer at a 48000-byte
# published envelope. One message does not reach it; a backlog of them does,
# and a fetch is where a backlog is delivered. Nothing below reads the
# messages differently — a reassembled response is meant to be invisible —
# so the count is the only thing that can tell us the profile ran.
BIG=$(python3 -c "print('x' * 6000)")
for i in $(seq 12); do
    alice cordn send --text "chunk-$i $BIG" --json >/dev/null
done
FETCH=$(bob cordn fetch --json)
COUNT=$(echo "$FETCH" | python3 -c "import json,sys; print(len(json.load(sys.stdin)['messages']))")
CHUNKED=$(echo "$FETCH" | field "['oversized_transfers']")
echo "   $COUNT messages, oversized_transfers=$CHUNKED"
[ "$COUNT" = "12" ] && ok "all 12 arrived" || bad "expected 12 messages, got $COUNT"
[ "${CHUNKED:-0}" -ge 1 ] && ok "reassembled over CEP-22" || bad "the response was never chunked — CEP-22 went unexercised"
# Carol was added at a later epoch, so she must read them too: an oversized
# response is still one response, not a per-member special case.
CGOT=$(carol cordn fetch --json)
CCOUNT=$(echo "$CGOT" | python3 -c "import json,sys; print(len(json.load(sys.stdin)['messages']))")
[ "$CCOUNT" = "12" ] && ok "carol read the same 12" || bad "carol got $CCOUNT of 12"

step "a message delivered over an open stream — msg_sub_many"
# The eleventh tool, and the only one a request/response client never
# reaches: `cordn watch` calls msg_sub_many and nothing else, so anything
# it prints arrived over an open CEP-41 stream rather than a poll.
#
# Ordering is the whole test. The watcher goes up FIRST and we wait for it
# to be listening; only then does alice send. A message sent beforehand
# would be backlog the subscription replays, which proves a stream opened
# but not that anything was pushed down it.
WATCH_OUT="$WORK/watch.json"
bob cordn watch --timeout 25000 --json >"$WATCH_OUT" 2>/dev/null &
WATCH_PID=$!
sleep 8
LIVE="live-$$-$(date +%s)"
alice cordn send --text "$LIVE" --json >/dev/null
wait "$WATCH_PID"
WATCHED=$(cat "$WATCH_OUT")
echo "   $(echo "$WATCHED" | head -c 400)"
[ "$(echo "$WATCHED" | field "['via']")" = "msg_sub_many" ] && ok "the stream was the source" || bad "cordn watch did not report a subscription"
echo "$WATCHED" | grep -q "$LIVE" && ok "pushed live, not polled for" || bad "the subscription never delivered $LIVE"
[ "$(echo "$WATCHED" | field "['messages'][0]['sender']")" = "$ALICE_PK" ] && ok "MLS authenticated the sender over the stream too" || bad "wrong sender on the streamed message"

step "the watcher saved what it ingested"
# Decrypting a streamed message advances the ratchet and the cursor. A
# subscription that ended without writing would leave that only in memory,
# and the next process would re-read its own progress as a gap.
AFTER=$(bob cordn fetch --json)
echo "$AFTER" | grep -q "$LIVE" && bad "the streamed message came back on the next fetch" || ok "the cursor survived the watching process"
[ "$(echo "$AFTER" | field "['undecryptable']")" = "[]" ] && ok "no gaps after the stream closed" || bad "gaps after the stream: $(echo "$AFTER" | field "['undecryptable']")"

step "both sides agree"
A=$(alice cordn group info --json)
B=$(bob cordn group info --json)
[ "$(echo "$A" | field "['epoch']")" = "$(echo "$B" | field "['epoch']")" ] && ok "same epoch" || bad "epochs differ"
[ "$(echo "$A" | field "['members']")" = "$(echo "$B" | field "['members']")" ] && ok "same members" || bad "membership differs"

# ── Round-5 audit checks that amy can reach (K2, K6) ─────────────────────────
# K1, K3, K4 and the app's catch-up batch path live in CordnRuntime and the
# screens, which amy does not run: they are unit tests (CordnRuntimeCatchUpTest,
# CordnAdminChangesTest, CordnCalendarZoneTest). See the README.

dave() { HOME="$WORK/dave" "$AMY" --account dave --secret-backend ncryptsec "$@" 2>/dev/null; }
# A JSON reader for lists: index of the first message whose content is $1.
msg_index() { python3 -c "import json,sys; m=json.load(sys.stdin)['messages']; print(next((i for i,x in enumerate(m) if x['content']==sys.argv[1]),-1))" "$1"; }
msg_field() { python3 -c "import json,sys; m=json.load(sys.stdin)['messages']; print(next((str(x[sys.argv[2]]) for x in m if x['content']==sys.argv[1]),''))" "$1" "$2"; }

step "K2 — order, epochs and committer across an epoch advance"
# Carol reads a stretch that holds a message, a Commit and a message, in one
# fetch, as a member who was away does. The Commit's delivery must name its
# committer (the app words "Alice added Dave" from it) and sort between the two
# messages, and each message must carry the epoch it was sealed at.
mkdir -p "$WORK/dave"
dave create --json >/dev/null
DAVE_PK=$(dave whoami --json | field "['hex']")
dave cordn coordinator add --coordinator "$COORD" --relay "$RELAY" --label tier-b --json >/dev/null
dave cordn keypackage publish --json >/dev/null
carol cordn fetch --json >/dev/null # carol starts level
E0=$(alice cordn group info --json | field "['epoch']")
bob cordn send --text "k2 before the commit" --json >/dev/null
K2INV=$(alice cordn invite --pubkey "$DAVE_PK" --json)
E1=$(echo "$K2INV" | field "['epoch']")
[ "$E1" = "$((E0 + 1))" ] && ok "alice's commit moved $E0 → $E1" || bad "the invite did not advance one epoch ($E0 → $E1)"
alice cordn send --text "k2 after the commit" --json >/dev/null
K2=$(carol cordn fetch --json)
BEFORE_I=$(echo "$K2" | msg_index "k2 before the commit")
AFTER_I=$(echo "$K2" | msg_index "k2 after the commit")
[ "$BEFORE_I" -ge 0 ] && [ "$AFTER_I" -gt "$BEFORE_I" ] && ok "the two messages arrive in send order" || bad "order after the epoch advance: before=$BEFORE_I after=$AFTER_I"
[ "$(echo "$K2" | msg_field "k2 before the commit" epoch)" = "$E0" ] && ok "the first was sealed at epoch $E0" || bad "the first message's epoch: $(echo "$K2" | msg_field "k2 before the commit" epoch)"
[ "$(echo "$K2" | msg_field "k2 after the commit" epoch)" = "$E1" ] && ok "the second at epoch $E1" || bad "the second message's epoch: $(echo "$K2" | msg_field "k2 after the commit" epoch)"
[ "$(echo "$K2" | msg_field "k2 after the commit" sender)" = "$ALICE_PK" ] && ok "the sender after the commit is alice" || bad "wrong sender after the commit"
CHANGE=$(echo "$K2" | python3 -c "import json,sys; d=json.load(sys.stdin); e=[x for x in d['epoch_changes'] if x['epoch']==int(sys.argv[1])]; print(json.dumps(e[0]) if e else '')" "$E1")
[ -n "$CHANGE" ] && ok "carol read the epoch change" || bad "no epoch change to $E1 in carol's fetch"
[ "$(echo "$CHANGE" | field "['committer']")" = "$ALICE_PK" ] && ok "and it names alice as the committer" || bad "the epoch change names committer '$(echo "$CHANGE" | field "['committer']")'"
CC=$(echo "$CHANGE" | field "['cursor']")
BC=$(echo "$K2" | msg_field "k2 before the commit" cursor)
AC=$(echo "$K2" | msg_field "k2 after the commit" cursor)
[ "$BC" -lt "$CC" ] && [ "$CC" -lt "$AC" ] && ok "the commit sorts between them ($BC < $CC < $AC)" || bad "commit cursor $CC is not between $BC and $AC"
dave cordn join --all --json >/dev/null

step "K6 — a burst of writes, then a restart, loses nothing"
# Twenty sends from two accounts as fast as processes start, then a reader in a
# fresh process. Every amy run is a restart, so the second fetch is the one that
# says the cursor and the ratchet were written before the first one exited.
#
# Bob reads to the end first. `cordn send` seals at the epoch the sender's
# state is at and does not catch up before it: bob had not read alice's
# commit adding dave, so without this his half of the burst goes out at the
# old epoch, carol (a member then) reads it, and dave, who joined at the new
# epoch, gets "no epoch key this device holds opens it" for every one of
# bob's ten. Round 6 found that; it is a cordn-kmp question (should a send
# read to the end first?), reported rather than worked around here.
bob cordn fetch --json >/dev/null
SENT_ORDER=()
for i in $(seq 10); do
    alice cordn send --text "k6 alice $i" --json >/dev/null
    SENT_ORDER+=("k6 alice $i")
    bob cordn send --text "k6 bob $i" --json >/dev/null
    SENT_ORDER+=("k6 bob $i")
done
K6=$(carol cordn fetch --json)
GOT_ORDER=$(echo "$K6" | python3 -c "import json,sys; print('|'.join(x['content'] for x in json.load(sys.stdin)['messages'] if x['content'].startswith('k6 ')))")
WANT_ORDER=$(IFS='|'; echo "${SENT_ORDER[*]}")
[ "$GOT_ORDER" = "$WANT_ORDER" ] && ok "all 20, in send order" || bad "burst order: got '$GOT_ORDER'"
[ "$(echo "$K6" | field "['undecryptable']")" = "[]" ] && ok "none undecryptable" || bad "gaps in the burst: $(echo "$K6" | field "['undecryptable']")"
K6B=$(carol cordn fetch --json)
[ "$(echo "$K6B" | python3 -c "import json,sys; print(len(json.load(sys.stdin)['messages']))")" = "0" ] && ok "a restarted reader does not read them twice" || bad "the burst came back on the next fetch"
DK6=$(dave cordn fetch --json)
DCOUNT=$(echo "$DK6" | python3 -c "import json,sys; print(sum(1 for x in json.load(sys.stdin)['messages'] if x['content'].startswith('k6 ')))")
[ "$DCOUNT" = "20" ] && ok "dave, added just before, reads all 20 too" || bad "dave read $DCOUNT of 20"

echo
if [ "$fail" = "0" ]; then
    echo "TIER B PASSED"
else
    echo "TIER B FAILED"
fi
exit "$fail"
