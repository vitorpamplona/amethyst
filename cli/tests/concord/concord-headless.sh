#!/usr/bin/env bash
#
# concord-headless.sh — Concord chat verbs end to end, amy against amy on one loopback geode relay
# (`amy serve`), fresh keys every run, no public relay or server.
#
# What each member does to a message once it is posted, and what every member reads back through
# `amy concord read` (Quartz's chat fold: edits from the author only, deletes, moderation hides
# honored per the Control fold, reactions tallied once per reactor):
#
#   01 P creates a community; Q and R join through an invite link; Leo joins too
#   02 P defines a Moderator role (MANAGE_MESSAGES) and grants it to R
#   03 messages from P, Q and Leo read back in send order
#   04 Q edits its own message: everyone reads the new text, marked edited
#   05 R's edit of Q's message is refused (not_yours); readers would drop it anyway
#   06 reactions: Q and R react to P's message, one per reactor and key (+ is 👍)
#   07 Q withdraws its reaction (delete of its own kind 7): the tally drops it
#   08 Q deletes its own message: gone for every reader
#   09 Q's delete of P's message is refused (not_yours), and Q can't hide it (not_allowed)
#   10 R (moderator) hides Leo's message: gone for every reader, Leo included
#   11 R can't hide the owner's message (outranked): not_allowed
#   12 Leo leaves: a Guestbook LEAVE the owner's member list honors; the community is gone locally
#   13 P makes a Private channel public: its edition publishes the private era's plane in
#      `history` (CORD-03 §2), so N, who joins later and never held its key, reads what was said
#      while it was private (`concord read --history`), and only then
#   14 P refounds (removing R): every Public channel that held anything gets the pre-Refounding
#      plane in its `history`; M joins at the new epoch and reads general's earlier messages and
#      the vault's private era, carried through the compacted Control Plane
#   15 Roles v2 (CORD-04 §2): P creates a ranked community (`create --roles-v2`), defines a Mod
#      Role and grants it to Q and N (Grants are marked on v2); each Mod creates a Channel
#   16 P bans Q: Q's Tenure is written first (CORD-04 §9) and the Grant stripped alongside (§6),
#      so Q's Channel still stands for M
#   17 P kicks N: Tenure, then the strip, then the Guestbook Kick; N's Channel still stands
#   18 P unbans Q: the departure Kick dated at the Ban (`ms` "0") lands first (CORD-04 §6), so
#      Q's pre-ban Join doesn't count them again
#   19 disappearing messages (CORD-08): P sets a 5 s timer; the notice reaches readers, a message
#      carries `expiration` on its rumor and its wrap, and readers stop showing it once expired
#   20 categories (CORD-03 §4): create, file a Channel, sidebar order, rename
#   21 a Channel rename keeps its other fields (its Category); a Category delete unfiles it
#   22 a Role edit that drops a bit writes the holders' Tenure first (CORD-04 §9); a Role delete
#   23 one Grant of several Roles, then `none`
#   24 a self-delete retires the author's own wrap by its wrap-owner key (CORD-01 Deletions)
#   25 metadata: rename and description
#   26 a Refounding writes a Guestbook snapshot (kind 3312) members find themselves in
#   27 a ban on a Public community, by a member who holds only BAN, rotates the Private channel the
#      banned member could read (CORD-06 §3): they read nothing said after it
#
# Usage: ./concord-headless.sh [--port N] [--no-build]
#
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="${STATE_DIR:-$SCRIPT_DIR/state-concord-headless}"
LOG_DIR="$STATE_DIR/logs"
RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"
AMY_BIN="${AMY_BIN:-$REPO_ROOT/cli/build/install/amy/bin/amy}"
RELAY_PORT="${RELAY_PORT:-7783}"
NO_BUILD=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port) RELAY_PORT="$2"; shift ;;
    --no-build) NO_BUILD=1 ;;
    -h|--help) sed -n '3,45p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR"
: >"$LOG_FILE"; : >"$RESULTS_FILE"

# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"

export LC_ALL=C.UTF-8
export NO_PROXY='*' no_proxy='*'
for t in jq; do command -v "$t" >/dev/null || { fail_msg "missing $t"; exit 2; }; done
if [[ "$NO_BUILD" -eq 0 ]]; then
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 || { fail_msg "amy build failed (see $LOG_FILE)"; exit 2; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy not built: ./gradlew :cli:installDist"; exit 2; }

# The relay listens on a non-loopback local address and everyone names it by a hostname that amy's
# JVM resolves through a private hosts file: amy never dials a loopback relay it read from someone
# else's list (an invite link's relays), and nothing else resolves, so no public relay is reachable.
RELAY_IP="${RELAY_IP:-$(detect_routing_host || echo 127.0.0.2)}"
RELAY_NAME="${RELAY_NAME:-relay.concord-headless.test}"
RELAY_HOST="$RELAY_IP"
RELAY_URL="ws://$RELAY_IP:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"
printf '%s %s\n' "$RELAY_IP" "$RELAY_NAME" >"$STATE_DIR/hosts"
AMY_JAVA_OPTS="$(printf '%s' "${JAVA_TOOL_OPTIONS:-}" | sed -E 's/-D(https?|socks)\.(proxyHost|proxyPort|nonProxyHosts)=[^ ]*//g') -Djdk.net.hosts.file=$STATE_DIR/hosts"
NAMED_RELAY_URL="ws://$RELAY_NAME:$RELAY_PORT"
export AMY_BOOTSTRAP_RELAYS="$NAMED_RELAY_URL" AMY_LOCAL_ONLY=1

cleanup() {
  local rc=$?
  trap - EXIT INT TERM HUP
  stop_local_relay
  print_summary
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

banner "Concord chat verbs, amy vs amy on $NAMED_RELAY_URL ($RELAY_IP)"
start_local_relay
RELAY_URL="$NAMED_RELAY_URL"

AMY_HOME="$STATE_DIR/amy"
mkdir -p "$AMY_HOME"
LAST_ERR="$STATE_DIR/last.err"
declare -A HEX
amy_as() {
  local who="$1"; shift
  local rc
  HOME="$AMY_HOME" JAVA_TOOL_OPTIONS="$AMY_JAVA_OPTS" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>"$LAST_ERR"; rc=$?
  { printf '$ amy[%s] %s (rc=%d)\n' "$who" "$*" "$rc"; grep -v '^Picked up' "$LAST_ERR"; } >>"$LOG_FILE"
  return $rc
}
err_code() { grep '^{' "$LAST_ERR" | jq -r '.error // empty' 2>/dev/null | tail -1; }
for who in P Q R L N M; do
  HEX[$who]=$(amy_as "$who" init | jq -r .hex)
  amy_as "$who" relay add "$RELAY_URL" >/dev/null
  amy_as "$who" relay publish-lists >/dev/null
done

ok() { record_result "$1" pass "$2"; pass_msg "$1 — $2"; }
ko() { record_result "$1" fail "$2"; fail_msg "$1 — $2"; }
check() { if [[ $1 -eq 0 ]]; then ok "$2" "$3"; else ko "$2" "$4"; fi; }
read_as() { amy_as "$1" concord read "$C" general; }
row() { printf '%s' "$1" | jq -c --arg id "$2" '[.messages[] | select(.event_id == $id)][0] // empty'; }
rumor_id() { printf '%s' "$1" | jq -r --arg t "$2" '[.messages[] | select(.content == $t) | .event_id][0] // empty'; }

# 01 ----------------------------------------------------------------------------------------------
out=$(amy_as P concord create --name "Verbs Hall" --relay "$RELAY_URL")
C=$(printf '%s' "$out" | jq -r '.community_id // empty')
link=$(amy_as P concord invite "$C" | jq -r '.url // empty')
joined=0
for who in Q R L; do amy_as "$who" concord join "$link" >/dev/null && joined=$((joined + 1)); done
[[ -n "$C" && "$joined" -eq 3 ]]
check $? 01-create-and-join "community ${C:0:12}, Q R L joined by link" "create/join failed: $(err_code)"

# 02 ----------------------------------------------------------------------------------------------
role=$(amy_as P concord role "$C" Moderator 2 MANAGE_MESSAGES | jq -r '.role_id // empty')
amy_as P concord grant "$C" "${HEX[R]}" "$role" >/dev/null
holders=$(amy_as P concord roles "$C" | jq -c --arg r "${HEX[R]}" '[.grants[] | select(.member == $r) | .roles[]]')
[[ "$holders" == '["Moderator"]' ]]
check $? 02-moderator-role "R holds $holders" "R holds '$holders'"

# 03 ----------------------------------------------------------------------------------------------
amy_as P concord send "$C" general "p one" >/dev/null
amy_as Q concord send "$C" general "q one" >/dev/null
amy_as Q concord send "$C" general "q two" >/dev/null
amy_as L concord send "$C" general "leo one" >/dev/null
r=$(read_as R)
order=$(printf '%s' "$r" | jq -c '[.messages[].content]')
[[ "$order" == '["p one","q one","q two","leo one"]' ]]
check $? 03-send-order "R reads $order" "R reads $order"
P1=$(rumor_id "$r" "p one"); Q1=$(rumor_id "$r" "q one"); Q2=$(rumor_id "$r" "q two"); L1=$(rumor_id "$r" "leo one")

# 04 ----------------------------------------------------------------------------------------------
amy_as Q concord edit "$C" general "$Q1" "q one, edited" >/dev/null
r=$(read_as P)
[[ "$(row "$r" "$Q1" | jq -r '"\(.content)|\(.edited)"')" == "q one, edited|true" ]]
check $? 04-edit-own "P reads $(row "$r" "$Q1" | jq -c '{content, edited}')" "P reads $(row "$r" "$Q1")"

# 05 ----------------------------------------------------------------------------------------------
amy_as R concord edit "$C" general "$Q1" "rewritten by R" >/dev/null; rc=$?
[[ $rc -ne 0 && "$(err_code)" == "not_yours" ]]
check $? 05-edit-others-refused "refused: $(err_code)" "rc=$rc $(err_code)"

# 06 ----------------------------------------------------------------------------------------------
QR=$(amy_as Q concord react "$C" general "$P1" | jq -r '.rumor_id // empty')
amy_as R concord react "$C" general "$P1" "+" >/dev/null
amy_as R concord react "$C" general "$P1" "🤙" >/dev/null
r=$(read_as L)
tally=$(row "$r" "$P1" | jq -c '.reactions')
[[ "$(printf '%s' "$tally" | jq -r '.["👍"]')" == "2" && "$(printf '%s' "$tally" | jq -r '.["🤙"]')" == "1" ]]
check $? 06-reactions "Leo reads $tally on P's message" "Leo reads $tally"

# 07 ----------------------------------------------------------------------------------------------
amy_as Q concord delete "$C" general "$QR" >/dev/null
r=$(read_as L)
tally=$(row "$r" "$P1" | jq -c '.reactions')
[[ "$(printf '%s' "$tally" | jq -r '.["👍"]')" == "1" ]]
check $? 07-withdraw-reaction "Leo reads $tally" "Leo reads $tally"

# 08 ----------------------------------------------------------------------------------------------
amy_as Q concord delete "$C" general "$Q2" >/dev/null
r=$(read_as P)
[[ -z "$(row "$r" "$Q2")" ]]
check $? 08-delete-own "q two is gone for P" "P still reads $(row "$r" "$Q2")"

# 09 ----------------------------------------------------------------------------------------------
amy_as Q concord delete "$C" general "$P1" >/dev/null; d=$(err_code)
amy_as Q concord hide "$C" general "$P1" >/dev/null; h=$(err_code)
[[ "$d" == "not_yours" && "$h" == "not_allowed" ]]
check $? 09-member-cannot-remove-others "delete: $d, hide: $h" "delete: $d, hide: $h"

# 10 ----------------------------------------------------------------------------------------------
amy_as R concord hide "$C" general "$L1" >/dev/null; rc=$?
gone=0
for who in P Q L; do [[ -z "$(row "$(read_as "$who")" "$L1")" ]] && gone=$((gone + 1)); done
[[ $rc -eq 0 && "$gone" -eq 3 ]]
check $? 10-moderator-hide "R's hide honored by P, Q and Leo" "rc=$rc, gone for $gone of 3"

# 11 ----------------------------------------------------------------------------------------------
amy_as R concord hide "$C" general "$P1" >/dev/null; rc=$?
[[ $rc -ne 0 && "$(err_code)" == "not_allowed" ]]
check $? 11-hide-the-owner-refused "refused: $(err_code)" "rc=$rc $(err_code)"

# 12 ----------------------------------------------------------------------------------------------
out=$(amy_as L concord leave "$C")
left=$(printf '%s' "$out" | jq -r '"\(.left)|\(.announced)"')
amy_as L concord list | jq -e --arg c "$C" '[.communities[] | select(.community_id == $c)] | length == 0' >/dev/null; forgot=$?
members=$(amy_as P concord members "$C")
action=$(printf '%s' "$members" | jq -r --arg l "${HEX[L]}" '[.guestbook[] | select(.member == $l) | .action][0] // empty')
still=$(printf '%s' "$members" | jq -r --arg l "${HEX[L]}" '.members | index($l) != null')
[[ "$left" == "$C|true" && $forgot -eq 0 && "$action" == "leave" && "$still" == "false" ]]
check $? 12-leave "announced, forgotten locally; P's Guestbook reads Leo as '$action'" "leave: $left, forgotten rc=$forgot, P reads '$action', still listed: $still"

# 13 ----------------------------------------------------------------------------------------------
vault=$(amy_as P concord channel create "$C" vault --private | jq -r '.channel_id // empty')
amy_as P concord send "$C" vault "said while private" >/dev/null
planes=$(amy_as P concord channel publicize "$C" vault | jq -c '.history_planes // empty')
link=$(amy_as P concord invite "$C" | jq -r '.url // empty')
amy_as N concord join "$link" >/dev/null
has_text() { printf '%s' "$1" | jq -e --arg t "$2" '[.messages[] | select(.content == $t)] | length == 1' >/dev/null; }
plain=$(amy_as N concord read "$C" vault); hist=$(amy_as N concord read "$C" vault --history)
! has_text "$plain" "said while private" && has_text "$hist" "said while private" && [[ -n "$vault" && "$planes" == "[0]" ]]
check $? 13-publicize-history "history planes $planes; N reads the private era only with --history" "planes '$planes'; N plain: $(printf '%s' "$plain" | jq -c '[.messages[].content]'), --history: $(printf '%s' "$hist" | jq -c '[.messages[]?.content]')"

# 14 ----------------------------------------------------------------------------------------------
out=$(amy_as P concord refound "$C" --remove "${HEX[R]}")
published=$(printf '%s' "$out" | jq -r '.history_published // empty')
link=$(amy_as P concord invite "$C" | jq -r '.url // empty')
amy_as M concord join "$link" >/dev/null
plain=$(amy_as M concord read "$C" general); hist=$(amy_as M concord read "$C" general --history)
vault_hist=$(amy_as M concord read "$C" vault --history)
! has_text "$plain" "p one" && has_text "$hist" "p one" && has_text "$vault_hist" "said while private" && [[ "$published" == "1" ]]
check $? 14-refound-history "$published history edition (general; the vault's root plane was empty); M reads both eras with --history" "published '$published'; M plain: $(printf '%s' "$plain" | jq -c '[.messages[]?.content]'), --history: $(printf '%s' "$hist" | jq -c '[.messages[]?.content]'), vault: $(printf '%s' "$vault_hist" | jq -c '[.messages[]?.content]')"

# 15 ----------------------------------------------------------------------------------------------
out=$(amy_as P concord create --name "Ranked Hall" --relay "$RELAY_URL" --roles-v2)
V=$(printf '%s' "$out" | jq -r '.community_id // empty'); v2=$(printf '%s' "$out" | jq -r '.roles_v2')
link=$(amy_as P concord invite "$V" | jq -r '.url // empty')
for who in Q N M; do amy_as "$who" concord join "$link" >/dev/null; done
mod=$(amy_as P concord role "$V" Mod 1 MANAGE_CHANNELS MANAGE_ROLES | jq -r '.role_id // empty')
amy_as P concord grant "$V" "${HEX[Q]}" "$mod" >/dev/null
amy_as P concord grant "$V" "${HEX[N]}" "$mod" >/dev/null
annex=$(amy_as Q concord channel create "$V" annex | jq -r '.channel_id // empty')
annex2=$(amy_as N concord channel create "$V" annex2 | jq -r '.channel_id // empty')
names() { amy_as M concord channels "$V" | jq -c '[.channels[].name] | sort'; }
seen=$(names)
[[ "$v2" == "true" && -n "$mod" && -n "$annex" && -n "$annex2" && "$seen" == '["annex","annex2","general"]' ]]
check $? 15-roles-v2-mods-make-channels "ranked community; M sees $seen" "v2=$v2 mod='$mod' annex='$annex' annex2='$annex2' M sees $seen ($(err_code))"

# 16 ----------------------------------------------------------------------------------------------
out=$(amy_as P concord ban "$V" "${HEX[Q]}")
flags=$(printf '%s' "$out" | jq -r '"\(.banned)|\(.tenure)|\(.roles_stripped)"')
seen=$(names)
qroles=$(amy_as M concord roles "$V" | jq -c --arg q "${HEX[Q]}" '[.grants[]? | select(.member == $q) | .roles[]]')
[[ "$flags" == "true|true|true" && "$seen" == '["annex","annex2","general"]' && "$qroles" == "[]" ]]
check $? 16-ban-writes-tenure "banned|tenure|stripped = $flags; Q's Channel stands: $seen" "banned|tenure|stripped = $flags; M sees $seen; Q's roles $qroles ($(err_code))"

# 17 ----------------------------------------------------------------------------------------------
out=$(amy_as P concord kick "$V" "${HEX[N]}")
flags=$(printf '%s' "$out" | jq -r '"\(.kicked)|\(.tenure)|\(.roles_stripped)"')
seen=$(names)
action=$(amy_as P concord members "$V" | jq -r --arg n "${HEX[N]}" '[.guestbook[] | select(.member == $n) | .action][0] // empty')
[[ "$flags" == "true|true|true" && "$seen" == '["annex","annex2","general"]' && "$action" == "kick" ]]
check $? 17-kick-writes-tenure "kicked|tenure|stripped = $flags; N reads '$action'; N's Channel stands" "kicked|tenure|stripped = $flags; M sees $seen; N reads '$action' ($(err_code))"

# 18 ----------------------------------------------------------------------------------------------
out=$(amy_as P concord unban "$V" "${HEX[Q]}")
kick_at=$(printf '%s' "$out" | jq -r '.departure_kick_at // empty')
members=$(amy_as P concord members "$V")
action=$(printf '%s' "$members" | jq -r --arg q "${HEX[Q]}" '[.guestbook[] | select(.member == $q) | .action][0] // empty')
at=$(printf '%s' "$members" | jq -r --arg q "${HEX[Q]}" '[.guestbook[] | select(.member == $q) | .created_at][0] // empty')
still=$(printf '%s' "$members" | jq -r --arg q "${HEX[Q]}" '.members | index($q) != null')
[[ -n "$kick_at" && "$action" == "kick" && "$at" == "$kick_at" && "$still" == "false" ]]
check $? 18-unban-writes-the-departure "a Kick dated at the Ban ($kick_at); Q reads '$action', not a member" "kick_at='$kick_at'; Q reads '$action' at '$at'; still a member: $still ($(err_code))"

# 19 ----------------------------------------------------------------------------------------------
notices=$(amy_as P concord timer "$V" 5 | jq -r '.notices // 0')
out=$(amy_as P concord send "$V" general "gone in five")
exp=$(printf '%s' "$out" | jq -r '.expiration // empty'); wexp=$(printf '%s' "$out" | jq -r '.wrap_expiration // empty')
now=$(date +%s)
before=$(amy_as M concord read "$V" general)
timer=$(printf '%s' "$before" | jq -r '[.timer_notices[]?.timer] | last // empty')
sleep 7
after=$(amy_as M concord read "$V" general)
[[ "$notices" -ge 1 && "$timer" == "5" && -n "$exp" && "$wexp" == "$exp" && $((exp - now)) -le 5 && $((exp - now)) -ge 3 ]] \
  && has_text "$before" "gone in five" && ! has_text "$after" "gone in five"
check $? 19-disappearing "timer notice ($timer s) shown; rumor and wrap expire at $exp; hidden once expired" "notices=$notices timer='$timer' exp='$exp' wrap='$wexp' now=$now; before: $(printf '%s' "$before" | jq -c '[.messages[]?.content]'), after: $(printf '%s' "$after" | jq -c '[.messages[]?.content]')"

# 20 ----------------------------------------------------------------------------------------------
# Categories (CORD-03 §4): P files annex under a new Category; M's sidebar shows the uncategorized
# Channels first, then the Category's; a rename re-labels it; a delete unfiles its Channels.
cat=$(amy_as P concord category create "$V" Ops | jq -r '.category_id // empty')
amy_as P concord channel move "$V" annex Ops >/dev/null
side=$(amy_as M concord channels "$V")
order=$(printf '%s' "$side" | jq -c '[.channels[] | "\(.category_name // "-"):\(.name)"]')
cats=$(printf '%s' "$side" | jq -c '[.categories[]?.name]')
amy_as P concord category rename "$V" Ops Operations >/dev/null
renamed=$(amy_as M concord channels "$V" | jq -r --arg a "$annex" '[.channels[] | select(.id == $a) | .category_name][0] // empty')
[[ -n "$cat" && "$cats" == '["Ops"]' && "$renamed" == "Operations" ]] \
  && printf '%s' "$order" | jq -e '(.[-1] == "Ops:annex") and ((.[0:2] | sort) == ["-:annex2", "-:general"])' >/dev/null
check $? 20-categories "sidebar $order, categories $cats, renamed '$renamed'" "cat='$cat' sidebar $order categories $cats renamed '$renamed' ($(err_code))"

# 21 ----------------------------------------------------------------------------------------------
# A rename keeps the fields it doesn't change: annex stays filed under its Category.
amy_as P concord channel rename "$V" annex annexe >/dev/null
after=$(amy_as M concord channels "$V" | jq -c --arg a "$annex" '[.channels[] | select(.id == $a) | {name, category}][0]')
amy_as P concord category delete "$V" Operations >/dev/null
unfiled=$(amy_as M concord channels "$V")
[[ "$after" == "{\"name\":\"annexe\",\"category\":\"$cat\"}" ]] \
  && printf '%s' "$unfiled" | jq -e --arg a "$annex" '([.channels[] | select(.id == $a) | .category][0] == null) and ((.categories // []) | length == 0)' >/dev/null
check $? 21-rename-keeps-filing "renamed $after; the Category's delete unfiles it" "after rename $after; after delete $(printf '%s' "$unfiled" | jq -c '{c: .categories, ch: [.channels[] | {name, category}]}')"

# 22 ----------------------------------------------------------------------------------------------
# A Role edit that drops a bit writes each holder's Tenure first (CORD-04 §9), so what the holder
# made under it still stands; a delete is terminal.
scouts=$(amy_as P concord role "$V" Scouts 2 MANAGE_CHANNELS KICK | jq -r '.role_id // empty')
amy_as P concord grant "$V" "${HEX[M]}" "$scouts" >/dev/null
post=$(amy_as M concord channel create "$V" scout-post | jq -r '.channel_id // empty')
bits() { amy_as M concord roles "$V" | jq -r --arg s "$scouts" '[.roles[] | select(.id == $s) | .permissions][0] // empty'; }
p0=$(bits)
out=$(amy_as P concord role "$V" Scouts 2 KICK --id "$scouts")
tenures=$(printf '%s' "$out" | jq -r '.tenures // 0')
perm=$(bits)
stands=$(amy_as Q concord channels "$V" 2>/dev/null | jq -r '.channels | map(.name) | index("scout-post") != null')
[[ "$stands" == true ]] || stands=$(amy_as P concord channels "$V" | jq -r '.channels | map(.name) | index("scout-post") != null')
gone=$(amy_as P concord role "$V" --delete "$scouts" | jq -r '.deleted // empty')
left=$(amy_as M concord roles "$V" | jq -r '[.roles[] | select(.name == "Scouts")] | length')
[[ -n "$scouts" && -n "$post" && "$tenures" -ge 1 && "$stands" == true && -n "$p0" && -n "$perm" && "$perm" -gt 0 && "$perm" -lt "$p0" && "$gone" == "true" && "$left" == 0 ]]
check $? 22-role-edit-tenure-delete "edit wrote $tenures Tenure(s), Scouts bits $p0 → $perm, M's #scout-post stands; deleted" "scouts='$scouts' post='$post' tenures=$tenures stands=$stands bits $p0 → $perm deleted='$gone' left=$left ($(err_code))"

# 23 ----------------------------------------------------------------------------------------------
# One Grant of several Roles (CORD-04 §3 `roles` is a list), then `none` revokes them all.
r1=$(amy_as P concord role "$V" Greeters 3 | jq -r '.role_id // empty')
r2=$(amy_as P concord role "$V" Readers 4 | jq -r '.role_id // empty')
amy_as P concord grant "$V" "${HEX[M]}" "$r1,$r2" >/dev/null
both=$(amy_as M concord roles "$V" | jq -c --arg m "${HEX[M]}" '[.grants[]? | select(.member == $m) | .roles[]] | sort')
amy_as P concord grant "$V" "${HEX[M]}" none >/dev/null
none=$(amy_as M concord roles "$V" | jq -c --arg m "${HEX[M]}" '[.grants[]? | select(.member == $m) | .roles[]]')
[[ "$both" == '["Greeters","Readers"]' && "$none" == "[]" ]]
check $? 23-multi-role-grant "M holds $both, then $none" "M holds $both, then $none ($(err_code))"

# 24 ----------------------------------------------------------------------------------------------
# A self-delete retires the author's own wrap (CORD-01 Deletions): a kind 5 signed by the wrap's
# owner key, and the in-plane delete expires (min(timer, 30 d)) since both scrubs landed.
amy_as P concord timer "$V" off >/dev/null
sent=$(amy_as M concord send "$V" general "m scrubbed")
mr=$(printf '%s' "$sent" | jq -r '.rumor_id // empty')
out=$(amy_as M concord delete "$V" general "$mr")
scrub=$(printf '%s' "$out" | jq -r '"\(.wraps_scrubbed // 0)|\(.scrubbed_by_owner // 0)|\(.scrubbed_by_plane // 0)"')
dexp=$(printf '%s' "$out" | jq -r '.delete_expiration // empty')
now=$(date +%s)
[[ "$scrub" == "1|true|true" && -n "$dexp" && $((dexp - now)) -gt 2500000 && $((dexp - now)) -le 2592100 ]] && ! has_text "$(amy_as P concord read "$V" general)" "m scrubbed"
check $? 24-self-delete-scrubs-wrap "wraps|by-owner|by-plane = $scrub; the delete expires in $(( (dexp - now) / 86400 )) d" "scrub=$scrub delete_expiration='$dexp' now=$now: $(printf '%s' "$out" | head -c 300) ($(err_code))"

# 25 ----------------------------------------------------------------------------------------------
# Metadata: a rename and a description, read by every member; the timer it carries is kept.
amy_as P concord timer "$V" 3600 >/dev/null
amy_as P concord metadata "$V" --name "Ranked Hall II" --description "the second hall" >/dev/null
meta=$(amy_as M concord channels "$V" | jq -c '{name, description}')
timer=$(amy_as M concord timer "$V" | jq -r '.message_expiration // empty')
amy_as P concord timer "$V" off >/dev/null
[[ "$meta" == '{"name":"Ranked Hall II","description":"the second hall"}' && "$timer" == 3600 ]]
check $? 25-metadata-edit "M reads $meta, the timer kept at ${timer} s" "M reads $meta, timer '${timer}' ($(err_code))"

# 26 ----------------------------------------------------------------------------------------------
# A Refounding writes a Guestbook snapshot (kind 3312, CORD-06 §2) on the new epoch: M, re-keyed,
# finds itself in it, and the removed member is not.
out=$(amy_as P concord refound "$V" --remove "${HEX[Q]}")
snap=$(printf '%s' "$out" | jq -r '"\(.snapshot_members // 0)|\(.snapshot_chunks // 0)"')
amy_as M concord rekey "$V" >/dev/null
gb=$(amy_as M concord members "$V")
mine=$(printf '%s' "$gb" | jq -r --arg m "${HEX[M]}" '[.guestbook[] | select(.member == $m) | .snapshot][0] // empty')
q=$(printf '%s' "$gb" | jq -r --arg q "${HEX[Q]}" '.members | index($q) != null')
[[ "${snap%%|*}" -ge 1 && "${snap##*|}" == 1 && "$mine" == "true" && "$q" == "false" ]]
check $? 26-refound-snapshot "members|chunks = $snap; M listed from the snapshot, Q not" "snapshot=$snap; M's entry snapshot='$mine', Q a member: $q ($(err_code)): $(printf '%s' "$gb" | jq -c '[.guestbook[]? | {m: .member[0:8], action, snapshot}]')"

# 27 ----------------------------------------------------------------------------------------------
# A ban on a Public community (CORD-04 §6): no Refounding follows, so the ban itself rotates each
# Private channel the banned member could read (CORD-06 §3), also when the moderator only holds BAN.
W=$(amy_as P concord create --name "Ban Hall" --relay "$RELAY_URL" | jq -r '.community_id // empty')
link=$(amy_as P concord invite "$W" | jq -r '.url // empty')
mod=$(amy_as P concord role "$W" Mod 1 BAN | jq -r '.role_id // empty')
vault=$(amy_as P concord channel create "$W" vault --private --role vaulters)
VC=$(printf '%s' "$vault" | jq -r '.channel_id // empty'); vr=$(printf '%s' "$vault" | jq -r '.access_role_id // empty')
for who in M Q; do amy_as "$who" concord join "$link" >/dev/null; done
amy_as P concord grant "$W" "${HEX[M]}" "$vr,$mod" >/dev/null
amy_as P concord grant "$W" "${HEX[Q]}" "$vr" >/dev/null
for who in M Q; do
  wrap=$(amy_as "$who" concord invites | jq -r --arg w "$W" '[.invites[] | select(.community_id == $w) | .wrap_id][0] // empty')
  amy_as "$who" concord accept "$wrap" >/dev/null
done
amy_as P concord send "$W" "$VC" "before the ban" >/dev/null
q0=$(amy_as Q concord read "$W" "$VC")
cut=$(amy_as M concord ban "$W" "${HEX[Q]}" | jq -c '.channels_rotated // empty')
amy_as P concord rekey "$W" >/dev/null; amy_as Q concord rekey "$W" >/dev/null
amy_as P concord send "$W" "$VC" "after the ban" >/dev/null
q1=$(amy_as Q concord read "$W" "$VC"); m1=$(amy_as M concord read "$W" "$VC")
has_text "$q0" "before the ban" && [[ "$cut" == "[\"$VC\"]" ]] && has_text "$m1" "after the ban" && ! has_text "$q1" "after the ban"
check $? 27-public-ban-cuts-private-channel "M's ban rotated the vault; M reads on, Q does not" "rotated='$cut'; Q before: $(printf '%s' "$q0" | head -c 200); Q after: $(printf '%s' "$q1" | head -c 200); M: $(printf '%s' "$m1" | head -c 200) ($(err_code))"
