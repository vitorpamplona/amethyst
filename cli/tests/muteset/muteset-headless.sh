#!/usr/bin/env bash
#
# muteset-headless.sh — `amy muteset` (NIP-51 mute sets: shareable lists of words
# to hide, and the subscription list) between two amy accounts, a curator and a
# subscriber, over the embedded `amy serve` relay. We assert that:
#
#   1. `create` publishes a set with its title, description and words; `list`
#      and `show` find it; `--d` refuses a d tag already in use.
#   2. `add` appends a word; a second add of it, a two-character word and an
#      add to a full set are each refused in words, and the set is unchanged.
#      A #hashtag and a reply's note1 become a hashtag and its thread's root,
#      and the same two remove them.
#   3. The subscriber `show`s the curator's set by naddr, `subscribe`s, and
#      `subscriptions` lists it as applied; a second `subscribe` signs nothing;
#      the list on the relay has no public entry for it. An account whose
#      relays do not answer signs nothing.
#   4. The curator `add`s a word; the subscriber's `subscriptions` shows it.
#   5. More sets take the subscriber past 5,000 words: the one that crosses the
#      limit and every one after it are not applied, and unsubscribing from an
#      earlier one lets them in.
#   6. `unsubscribe`, `edit` and `remove` round-trip; `delete` makes `show`
#      report not_found and the subscriber's `subscriptions` report the set
#      unavailable.
#   7. `create --subscribe` ends with the set and the subscription.
#   8. A repeated single-value flag is refused with exit 2, a repeated list is one list; bad arguments give exit 2;
#      `--json` on each verb is one object with the keys the README documents.
#
# Usage: ./muteset-headless.sh [--no-build] [--host IP] [--port N]
#
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-muteset-headless"
LOG_DIR="$STATE_DIR/logs"

RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
NO_BUILD=0
# The checks read only the two accounts' own events and each other's sets by
# address, never another account's relay list, so loopback is enough.
RELAY_HOST=127.0.0.1
RELAY_PORT=7801

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --host) RELAY_HOST="$2"; shift ;;
    --port) RELAY_PORT="$2"; shift ;;
    -h|--help)
      sed -n '3,27p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'
      exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR" "$STATE_DIR/curator" "$STATE_DIR/subscriber" "$STATE_DIR/stranded" "$STATE_DIR/anon"
: >"$LOG_FILE"
: >"$RESULTS_FILE"

# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"
# shellcheck source=../headless/helpers.sh
source "$SCRIPT_DIR/../headless/helpers.sh"

command -v jq >/dev/null || { fail_msg "jq is required"; exit 1; }

if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 \
    || { fail_msg "gradle :cli:installDist failed"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary missing at $AMY_BIN"; exit 1; }

trap stop_local_relay EXIT
start_local_relay

as() { local who="$1"; shift; HOME="$STATE_DIR/$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>>"$LOG_FILE"; }
curator() { as curator "$@"; }
subscriber() { as subscriber "$@"; }
stranded() { as stranded "$@"; }
# Reads the relay with no account, so nothing is decrypted: what anyone sees.
anon() { HOME="$STATE_DIR/anon" "$AMY_BIN" --json "$@" 2>>"$LOG_FILE"; }

check() {
  # usage: check TEST_ID JSON JQ_EXPR [NOTE]
  local id="$1" json="$2" expr="$3" note="${4:-}"
  if jq -e "$expr" <<<"$json" >/dev/null 2>&1; then
    record_result "$id" pass "$note"
  else
    record_result "$id" fail "$(head -c 400 <<<"$json")"
  fi
}

# usage: check_exit TEST_ID EXPECTED_RC CMD… — runs CMD, wants that exit code.
check_exit() {
  local id="$1" want="$2"; shift 2
  local out rc
  out="$("$@" 2>&1)"; rc=$?
  [[ $rc -eq $want ]] && record_result "$id" pass "exit $rc" || record_result "$id" fail "exit $rc (want $want): $(head -c 300 <<<"$out")"
}

# N comma-separated words, each long enough for the rules: PREFIX-1,PREFIX-2,…
words() { seq -f "$1-%g" 1 "$2" | paste -sd, -; }

# Every verb's `--json` is one object on one line; record its keys for the last check.
SHAPES="$STATE_DIR/shapes.tsv"
: >"$SHAPES"
shape() { printf '%s\t%s\n' "$1" "$2" >>"$SHAPES"; }

banner "curator and subscriber on $RELAY_URL"
for who in curator subscriber; do
  as "$who" init >>"$LOG_FILE" || { record_result "$who-init" fail; exit 1; }
  as "$who" relay nip65 clear >>"$LOG_FILE"
  as "$who" relay add "$RELAY_URL" >>"$LOG_FILE"
  as "$who" relay publish-lists >>"$LOG_FILE"
done
CURATOR_HEX="$(curator whoami | jq -r .hex)"
SUBSCRIBER_HEX="$(subscriber whoami | jq -r .hex)"
record_result "setup" pass "curator=${CURATOR_HEX:0:8} subscriber=${SUBSCRIBER_HEX:0:8}"

step "1. create, list, show"
CREATE="$(curator muteset create --title "Crypto spam" --description "Giveaways" --words "Airdrop, giveaway,claim now,xy,airdrop" --d spam)"
shape create "$CREATE"
check create "$CREATE" '.d_tag == "spam" and .title == "Crypto spam" and .description == "Giveaways" and .words == ["airdrop","giveaway","claim now"] and .word_count == 3 and (.published_to | length) == 1'
check_exit create-dup 1 curator muteset create --title "Again" --d spam
LIST="$(curator muteset list)"
shape list "$LIST"
check list "$LIST" '.count == 1 and .sets[0].d_tag == "spam" and .sets[0].word_count == 3'
SHOW="$(curator muteset show spam)"
shape show "$SHOW"
check show "$SHOW" ".author == \"$CURATOR_HEX\" and .mine and .subscribed == false and .words == [\"airdrop\",\"giveaway\",\"claim now\"]"
NADDR="$(jq -r .naddr <<<"$SHOW")"
SPAM_ADDR="$(jq -r .address <<<"$SHOW")"

step "2. add and its refusals"
ADD="$(curator muteset add spam "Free BTC")"
shape add "$ADD"
check add "$ADD" '.changed and .added == ["free btc"] and .refused == [] and .word_count == 4'
REFUSED="$(curator muteset add spam "free btc,ab")"
check add-refused "$REFUSED" '.changed == false and .added == [] and .refused == [{"word":"free btc","reason":"already_there"},{"word":"ab","reason":"too_short"}] and .word_count == 4 and (has("event_id") | not)'
FULL="$(curator muteset create --title "Big one" --words "$(words big1 1000)" --d big1)"
check full-create "$FULL" '.word_count == 1000'
check add-full "$(curator muteset add big1 "one-more")" '.changed == false and .refused == [{"word":"one-more","reason":"list_full"}] and .word_count == 1000'
check add-unchanged "$(curator muteset show spam)" '.word_count == 4'

ROOT_ID="$(curator event --kind 1 --content "the thread" --relay "$RELAY_URL" | jq -r .event.id)"
REPLY_ID="$(curator event --kind 1 --content "a reply" --tags "[[\"e\",\"$ROOT_ID\",\"$RELAY_URL\",\"root\"]]" --relay "$RELAY_URL" | jq -r .event.id)"
REPLY_NOTE="$(curator encode note "$REPLY_ID" | jq -r .note)"
check add-entries "$(curator muteset add spam "#Ads,$REPLY_NOTE")" '.changed and (.added | length) == 2 and .word_count == 4 and .entry_count == 2'
check add-thread-root "$(curator muteset show spam)" ".hashtags == [\"ads\"] and .threads == [\"$ROOT_ID\"] and .users == []"
check remove-by-reply "$(curator muteset remove spam "#ads,$REPLY_NOTE")" '.changed and .missing == [] and .entry_count == 0'

step "3. subscribe by naddr"
BSHOW="$(subscriber muteset show "$NADDR")"
check sub-show "$BSHOW" ".author == \"$CURATOR_HEX\" and .mine == false and .subscribed == false and .word_count == 4"
SUB="$(subscriber muteset subscribe "$NADDR")"
shape subscribe "$SUB"
check subscribe "$SUB" ".changed and .found and .title == \"Crypto spam\" and .address == \"$SPAM_ADDR\" and .based_on == null and (.published_to | length) == 1"
SUBS="$(subscriber muteset subscriptions)"
shape subscriptions "$SUBS"
check subscriptions "$SUBS" ".count == 1 and .subscriptions[0].address == \"$SPAM_ADDR\" and .subscriptions[0].state == \"applied\" and .subscriptions[0].private and .subscriptions[0].word_count == 4 and .applied_word_count == 4 and .word_limit == 5000"
check subscribe-again "$(subscriber muteset subscribe "$NADDR")" '.changed == false and (has("event_id") | not)'
LIST_ID="$(jq -r .event_id <<<"$SUBS")"
RAW="$(anon fetch --id "$LIST_ID" --relay "$RELAY_URL")"
check list-is-private "$RAW" ".count == 1 and ([.events[0].tags[] | select(.[0] == \"a\")] | length) == 0 and (.events[0].content | length) > 0"
check sub-show-subscribed "$(subscriber muteset show "$NADDR")" '.subscribed'
# An account whose relays never answer: no list is known, so nothing may be signed.
stranded init >>"$LOG_FILE"
stranded relay nip65 clear >>"$LOG_FILE"
stranded relay add "ws://$RELAY_HOST:$((RELAY_PORT + 1))" >>"$LOG_FILE"
# stderr is where the error object goes, so it is read here instead of logged.
STRANDED="$(HOME="$STATE_DIR/stranded" "$AMY_BIN" --account stranded --secret-backend plaintext --json muteset subscribe "$NADDR" --timeout 2 2>&1 >/dev/null)"; STRANDED_RC=$?
if [[ $STRANDED_RC -eq 1 ]] && jq -e '.error == "no_relay_served"' <<<"$(grep '^{' <<<"$STRANDED" | tail -1)" >/dev/null 2>&1; then
  record_result subscribe-unanswered pass "exit 1 no_relay_served"
else
  record_result subscribe-unanswered fail "exit $STRANDED_RC: $(head -c 300 <<<"$STRANDED")"
fi

step "4. the curator adds a word"
curator muteset add spam pump >>"$LOG_FILE"
check sub-sees-new-word "$(subscriber muteset subscriptions)" '.subscriptions[0].word_count == 5 and .applied_word_count == 5'

step "5. past the total limit"
for n in 2 3 4 5; do
  curator muteset create --title "Big $n" --words "$(words "big$n" 1000)" --d "big$n" >>"$LOG_FILE"
done
curator muteset create --title "Tiny" --words "tiny-word" --d tiny >>"$LOG_FILE"
# The set kind as amy prints it, so no number is written down here.
SET_KIND="${SPAM_ADDR%%:*}"
ref() { printf '%s:%s:%s' "$SET_KIND" "$CURATOR_HEX" "$1"; }
for d in big1 big2 big3 big4 big5 tiny; do
  subscriber muteset subscribe "$(ref "$d")" >>"$LOG_FILE"
done
OVER="$(subscriber muteset subscriptions)"
check over-limit "$OVER" '[.subscriptions[].state] == ["applied","applied","applied","applied","applied","over_limit","over_limit"] and .applied_word_count == 4005'
UNSUB="$(subscriber muteset unsubscribe "$(ref big1)")"
shape unsubscribe "$UNSUB"
check unsubscribe "$UNSUB" ".changed and .address == \"$(ref big1)\" and (.published_to | length) == 1"
check under-limit-again "$(subscriber muteset subscriptions)" '.count == 6 and ([.subscriptions[].state] | all(. == "applied")) and .applied_word_count == 4006'
check unsubscribe-again "$(subscriber muteset unsubscribe "$(ref big1)")" '.changed == false'

step "6. edit, remove, delete"
EDIT="$(curator muteset edit spam --title "Crypto spam v2" --description "")"
shape edit "$EDIT"
check edit "$EDIT" '.changed and .title == "Crypto spam v2" and .description == null and .word_count == 5'
check edit-unchanged "$(curator muteset edit spam --title "Crypto spam v2")" '.changed == false'
REMOVE="$(curator muteset remove spam "pump,nothing")"
shape remove "$REMOVE"
check remove "$REMOVE" '.changed and .removed == ["pump"] and .missing == ["nothing"] and .word_count == 4'
check sub-sees-edit "$(subscriber muteset subscriptions)" '.subscriptions[0].title == "Crypto spam v2" and .subscriptions[0].word_count == 4'
DELETE="$(curator muteset delete spam)"
shape delete "$DELETE"
check delete "$DELETE" '.d_tag == "spam" and .still_subscribed == false and (.published_to | length) == 1'
check_exit show-deleted 1 subscriber muteset show "$NADDR"
check sub-sees-deleted "$(subscriber muteset subscriptions)" ".subscriptions[0].address == \"$SPAM_ADDR\" and .subscriptions[0].state == \"unavailable\" and .subscriptions[0].title == null"
check list-after-delete "$(curator muteset list)" '([.sets[].d_tag] | index("spam")) == null'

step "7. create --subscribe"
CSUB="$(curator muteset create --title "Mine too" --words "own-word" --subscribe)"
shape create-subscribe "$CSUB"
check create-subscribe "$CSUB" '.word_count == 1 and (.published_to | length) == 1 and .subscription.changed and (.subscription.published_to | length) == 1'
MINE_D="$(jq -r .d_tag <<<"$CSUB")"
check create-subscribe-listed "$(curator muteset subscriptions)" ".count == 1 and .subscriptions[0].d_tag == \"$MINE_D\" and .subscriptions[0].state == \"applied\""
check delete-still-subscribed "$(curator muteset delete "$MINE_D")" '.still_subscribed'

step "8. argument errors and the --json shapes"
check_exit repeated-flag 2 curator muteset create --title A --title B
check repeated-words "$(curator muteset create --title A --words one-word --words two-word)" '.word_count == 2'
check_exit bad-set 2 subscriber muteset show naddr1nothing
check_exit not-your-set 2 subscriber muteset add "$(ref big2)" some-word
check_exit missing-word 2 curator muteset add big2
check_exit missing-title 2 curator muteset create --words one-word
check_exit edit-nothing 2 curator muteset edit big2
SHAPE_FAIL=""
while IFS=$'\t' read -r verb json; do
  case "$verb" in
    list) keys='["count","pubkey","sets"]' ;;
    show) keys='["address","author","created_at","d_tag","description","entry_count","event_id","hashtags","mine","naddr","subscribed","threads","title","users","word_count","words"]' ;;
    create) keys='["address","author","created_at","d_tag","description","entry_count","event_id","hashtags","naddr","published_to","rejected_by","threads","title","users","word_count","words"]' ;;
    create-subscribe) keys='["address","author","created_at","d_tag","description","entry_count","event_id","hashtags","naddr","published_to","rejected_by","subscription","threads","title","users","word_count","words"]' ;;
    edit) keys='["address","author","based_on","changed","created_at","d_tag","description","entry_count","event_id","naddr","published_to","rejected_by","title","word_count"]' ;;
    add) keys='["added","based_on","changed","created_at","d_tag","entry_count","event_id","published_to","refused","rejected_by","word_count"]' ;;
    remove) keys='["based_on","changed","created_at","d_tag","entry_count","event_id","missing","published_to","rejected_by","removed","word_count"]' ;;
    delete) keys='["address","created_at","d_tag","deleted_event_id","event_id","published_to","rejected_by","still_subscribed"]' ;;
    subscriptions) keys='["applied_word_count","count","event_id","pubkey","subscriptions","word_limit"]' ;;
    subscribe) keys='["address","based_on","changed","created_at","event_id","found","naddr","published_to","rejected_by","title"]' ;;
    unsubscribe) keys='["address","based_on","changed","created_at","event_id","naddr","published_to","rejected_by"]' ;;
    *) keys='null' ;;
  esac
  [[ "$(wc -l <<<"$json" | tr -d ' ')" == 1 ]] && jq -e "(keys == $keys)" <<<"$json" >/dev/null 2>&1 \
    || SHAPE_FAIL+="$verb: $(jq -c keys <<<"$json" 2>/dev/null || echo "$json" | head -c 100); "
done <"$SHAPES"
[[ -z "$SHAPE_FAIL" ]] && record_result json-shapes pass "$(wc -l <"$SHAPES" | tr -d ' ') verbs" || record_result json-shapes fail "$SHAPE_FAIL"
check subscription-row-keys "$OVER" '(.subscriptions[0] | keys) == ["address","created_at","curator","d_tag","naddr","private","raw_word_count","relay_hint","state","title","word_count"]'

print_summary
grep -q $'\tfail\t' "$RESULTS_FILE" && exit 1
exit 0
