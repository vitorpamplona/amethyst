#!/usr/bin/env bash
#
# git-nip34-headless.sh — drives the real `amy` binary against a real
# `amy serve` relay to prove the NIP-34 (git-over-nostr) collaboration surface
# end-to-end: repository announcement + state, patches, pull requests, issues,
# NIP-22 comments, and status events — plus the status-deriving reads.
#
# The verbs mirror `ngit` and `nak git`. This harness exercises the events amy publishes
# and reads back. Clone, fetch, pull, status, sync, pushes to a GRASP server and the other
# verbs that move git objects are in git-grasp-e2e.sh.
#
# Flow (single maintainer account against one relay):
#   announce (30617) → state (30618) → issue (1621) → patch (1617) →
#   pr (1618) → pr-update (1619) → comment (1111) → close the issue (1632) →
#   mark the pr applied (1631) → list issues/patches/prs (status derived) →
#   thread view (status timeline + comments) → edits that keep what they don't
#   name → triage by a second person → follows and the inbox.
#
# Usage: ./git-nip34-headless.sh [--port N] [--no-build]
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-git-nip34"
LOG_DIR="$STATE_DIR/logs"
RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
RELAY_HOST="127.0.0.1"
RELAY_PORT="${RELAY_PORT:-7793}"
RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
NO_BUILD=0
LIVE=0
LIVE_REPO="${LIVE_REPO:-https://github.com/octocat/Hello-World.git}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port)     RELAY_PORT="$2"; RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"; shift ;;
    --no-build) NO_BUILD=1 ;;
    --live)     LIVE=1 ;;
    *) echo "unknown arg: $1" >&2; exit 2 ;;
  esac
  shift
done

rm -rf "$STATE_DIR"
mkdir -p "$LOG_DIR"
: >"$RESULTS_FILE"

# --live is the one mode meant to reach the internet (github.com, relay.ngit.dev); every other run
# stays local. lib.sh keeps an AMY_LOCAL_ONLY already set, so this must come before it.
[[ "$LIVE" -eq 1 ]] && export AMY_LOCAL_ONLY=0
# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"

assert_eq() {
  local actual="$1" expected="$2" test_id="$3" note="${4:-}"
  if [[ "${actual// /}" == "${expected// /}" ]]; then
    info "assert: $test_id \"$actual\" == \"$expected\""
    record_result "$test_id" pass "$note"
    return 0
  fi
  fail_msg "$test_id: expected \"$expected\", got \"$actual\" (${note:-})"
  record_result "$test_id" fail "${note:-mismatch}"
  return 1
}

assert_nonempty() {
  local actual="$1" test_id="$2" note="${3:-}"
  if [[ -n "$actual" && "$actual" != "null" ]]; then
    info "assert: $test_id nonempty (\"$actual\")"
    record_result "$test_id" pass "$note"
    return 0
  fi
  fail_msg "$test_id: expected a value, got empty/null (${note:-})"
  record_result "$test_id" fail "${note:-empty}"
  return 1
}

SERVE_PID=""
cleanup() {
  [[ -n "$SERVE_PID" ]] && kill "$SERVE_PID" 2>/dev/null
  trap - EXIT INT TERM HUP
  print_summary
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

banner "amy git — NIP-34 collaboration headless ($RUN_TS)"

# ---- build ------------------------------------------------------------------
if [[ "$NO_BUILD" -eq 0 ]]; then
  step "Building amy (installDist)…"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 \
    || { fail_msg "build failed (see $LOG_FILE)"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary not found at $AMY_BIN"; exit 1; }

strip() { grep -vE "Picked up JAVA_TOOL|DEBUG:|INFO:"; }
mk_home() { mktemp -d "$STATE_DIR/home.XXXXXX"; }
# amy_run <home> <account> args...
amy_run() {
  local home="$1" acct="$2"; shift 2
  HOME="$home" "$AMY_BIN" --account "$acct" --secret-backend plaintext --json "$@" 2>>"$LOG_FILE" | strip
}

M_HOME="$(mk_home)"
amy_run "$M_HOME" m init >/dev/null
M() { amy_run "$M_HOME" m "$@"; }
# A command that must fail: its error line, which goes to stderr.
M_error() { HOME="$M_HOME" "$AMY_BIN" --account m --secret-backend plaintext --json "$@" 2>&1 >/dev/null | grep '^{"error"'; }

step "Starting amy serve on $RELAY_URL…"
HOME="$M_HOME" "$AMY_BIN" --account m --secret-backend plaintext \
  serve --host "$RELAY_HOST" --port "$RELAY_PORT" >>"$LOG_FILE" 2>&1 &
SERVE_PID=$!
for _ in $(seq 1 60); do
  grep -q "relay up at" "$LOG_FILE" && break
  sleep 0.5
done
grep -q "relay up at" "$LOG_FILE" || { fail_msg "relay did not come up"; exit 1; }

# An account's lists are only edited once its own relay list says where they are.
home_relays() { "$1" relay nip65 clear >/dev/null; "$1" relay add "$RELAY_URL" >/dev/null; "$1" relay publish-lists >/dev/null; }
home_relays M

# =============================================================================
# git init — bootstrap from a local (full, non-shallow) git checkout
# =============================================================================
banner "git init (from a full scratch checkout)"
INITREPO="$(mk_home)/initrepo"
git init -q "$INITREPO"
git -C "$INITREPO" config user.email a@b.c
git -C "$INITREPO" config user.name t
echo "hello" >"$INITREPO/README.md"
git -C "$INITREPO" add README.md
git -C "$INITREPO" commit -qm "initial commit"
ROOT_COMMIT="$(git -C "$INITREPO" rev-list --max-parents=0 --first-parent HEAD | tail -1)"
# With no remote, no --clone and no GRASP list there is no server to announce, and amy picks none by itself.
assert_eq "$(M_error git init --repo "$INITREPO" --relay "$RELAY_URL" | jq -r .error)" "no_servers" init.no_server "without a server it publishes nothing"
INIT="$(M git init --repo "$INITREPO" --relay "$RELAY_URL" --no-grasp)"
info "init: $INIT"
assert_eq "$(echo "$INIT" | jq -r '.from_git_repo')" "true" init.from_git "init derived fields from the git repo"
assert_nonempty "$(echo "$INIT" | jq -r '.name')" init.name "repo name derived"
assert_eq "$(echo "$INIT" | jq -r '.earliest_commit')" "$ROOT_COMMIT" init.euc "earliest-unique-commit is the first-parent root"
assert_nonempty "$(echo "$INIT" | jq -r '.state_event_id')" init.state "init also published a 30618 state event"

# Again, naming one field: the rest of the announcement and the signed state stay.
M git init --repo "$INITREPO" --relay "$RELAY_URL" --description "What it is" --web https://demo.example >/dev/null
AGAIN="$(M git init --repo "$INITREPO" --relay "$RELAY_URL")"
info "init again: $AGAIN"
assert_eq "$(echo "$AGAIN" | jq -r '.unchanged')" "true" init.unchanged "a second run without changes signs nothing"
assert_eq "$(echo "$AGAIN" | jq -r '.published_to | length')" "1" init.resent "but sends the signed announcement again"
INITADDR="$(echo "$INIT" | jq -r '.address')"
assert_eq "$(M git show "$INITADDR" --relay "$RELAY_URL" | jq -r '[.description, .web[0]] | join("|")')" "What it is|https://demo.example" init.merged "the description and page a run set are kept by the next"
assert_eq "$(git -C "$INITREPO" status --porcelain)" "" init.clean "what init writes to the checkout stays out of git's sight"
assert_nonempty "$(git -C "$INITREPO" config nostr.repo)" init.names_checkout "the checkout names its repository"

# nak keeps its tracking branches under refs/heads/nip34/: they are not the project's.
NAKREPO="$(mk_home)/nakrepo"
git clone -q "$INITREPO" "$NAKREPO" 2>/dev/null
git -C "$NAKREPO" update-ref refs/heads/nip34/state/main HEAD
NAKINIT="$(M git init --repo "$NAKREPO" --d nak-made --clone https://example.com/n.git --relay "$RELAY_URL")"
assert_eq "$(M fetch --id "$(echo "$NAKINIT" | jq -r .state_event_id)" --relay "$RELAY_URL" | jq -r '[.events[0].tags[] | select(.[0] | startswith("refs/heads/")) | .[0]] | join(" ")')" "refs/heads/$(git -C "$INITREPO" branch --show-current)" init.no_bookkeeping "nak's tracking branches are not published"

# --no-local leaves the checkout alone.
QUIETREPO="$(mk_home)/quietrepo"
git clone -q "$INITREPO" "$QUIETREPO" 2>/dev/null
M git init --repo "$QUIETREPO" --d quiet --clone https://example.com/q.git --relay "$RELAY_URL" --no-local >/dev/null
assert_eq "$(git -C "$QUIETREPO" config nostr.repo; ls "$QUIETREPO/nip34.json" 2>/dev/null)" "" init.no_local "--no-local writes nothing to the checkout"

# A SHALLOW clone must NOT invent an euc (it can't know the true root).
SHALLOWREPO="$(mk_home)/shallowrepo"
git clone -q --depth 1 "file://$INITREPO" "$SHALLOWREPO" 2>/dev/null || git clone -q --depth 1 "$INITREPO" "$SHALLOWREPO"
if [[ "$(git -C "$SHALLOWREPO" rev-parse --is-shallow-repository)" == "true" ]]; then
  SINIT="$(M git init --repo "$SHALLOWREPO" --d shallow-test --no-grasp --relay "$RELAY_URL")"
  assert_eq "$(echo "$SINIT" | jq -r '.earliest_commit')" "null" init.shallow_euc "shallow clone omits the euc (no wrong identity)"
else
  skip_msg "could not create a shallow clone for init.shallow_euc"
fi

# =============================================================================
# Repository announcement (30617) + state (30618)
# =============================================================================
banner "announce + state"
ANN="$(M git announce --name demo-repo --description "a demo" \
  --clone https://example.com/demo.git --earliest-commit abc123 --relay "$RELAY_URL")"
info "announce: $ANN"
ADDR="$(echo "$ANN" | jq -r '.address')"
assert_nonempty "$ADDR" announce.address "kind:pubkey:id coordinate returned"
assert_eq "$(echo "$ANN" | jq -r '.published_to | length')" "1" announce.published "relay accepted 30617"

STATE="$(M git state "$ADDR" --head main --branch main=deadbeef,dev=cafe00 --tag v1.0=abc123 --relay "$RELAY_URL")"
info "state: $STATE"
assert_eq "$(echo "$STATE" | jq -r '.branches')" "2" state.branches "two branch refs"
assert_eq "$(echo "$STATE" | jq -r '.head')" "main" state.head "HEAD=main"

# One ref more: the others and HEAD stay.
M git state "$ADDR" --branch next=beef00 --relay "$RELAY_URL" >/dev/null
MERGED="$(M git state "$ADDR" --remove refs/heads/dev --relay "$RELAY_URL")"
info "state merged: $MERGED"
assert_eq "$(M fetch --id "$(echo "$MERGED" | jq -r .event_id)" --relay "$RELAY_URL" | jq -r '[.events[0].tags[] | select(.[0] | test("^(refs/|HEAD)")) | .[0]] | sort | join(" ")')" "HEAD refs/heads/main refs/heads/next refs/tags/v1.0" state.merged "a state keeps every ref the command does not name"
M git state "$ADDR" --head main --branch main=deadbeef,dev=cafe00 --tag v1.0=abc123 --replace --relay "$RELAY_URL" >/dev/null

# --- ngit interop: wire-format checks --------------------------------------
banner "ngit interop wire format"
# Announce a repo with TWO clone URLs; NIP-34/ngit want ONE multi-value tag.
IADDR="$(M git announce --name interop --clone https://a.git,https://b.git --web https://a.com,https://b.com --earliest-commit abc123 --relay "$RELAY_URL" | jq -r '.address')"
IEID="$(M git show "$IADDR" --relay "$RELAY_URL" | jq -r '.event_id')"
ITAGS="$(M fetch --id "$IEID" --relay "$RELAY_URL")"
assert_eq "$(echo "$ITAGS" | jq -r '[.events[0].tags[] | select(.[0]=="clone")] | length')" "1" interop.clone_single "clone is one tag (not repeated)"
assert_eq "$(echo "$ITAGS" | jq -r '.events[0].tags[] | select(.[0]=="clone") | length')" "3" interop.clone_multivalue "clone tag carries both URLs (name + 2 values)"
# The tolerant reader must round-trip both URLs back.
assert_eq "$(M git show "$IADDR" --relay "$RELAY_URL" | jq -r '.clone | length')" "2" interop.clone_read "reader returns both clone URLs"
# Issue must p-tag the repository owner (maintainer routing).
IISS="$(M git issue "$IADDR" --subject "interop" "b" --relay "$RELAY_URL" | jq -r '.event_id')"
IOWNER="$(echo "$IADDR" | cut -d: -f2)"
assert_eq "$(M fetch --id "$IISS" --relay "$RELAY_URL" | jq -r "[.events[0].tags[] | select(.[0]==\"p\" and .[1]==\"$IOWNER\")] | length")" "1" interop.issue_ptag "issue carries the repo owner p tag"
# A PR (1618) also carries clone URLs as ONE multi-value tag (same fix as 30617).
IPR="$(M git pr "$IADDR" --commit tip1 --clone https://c1.git,https://c2.git --subject s --relay "$RELAY_URL" | jq -r '.event_id')"
IPRTAGS="$(M fetch --id "$IPR" --relay "$RELAY_URL")"
assert_eq "$(echo "$IPRTAGS" | jq -r '[.events[0].tags[] | select(.[0]=="clone")] | length')" "1" interop.pr_clone_single "PR clone is one tag"
assert_eq "$(echo "$IPRTAGS" | jq -r '.events[0].tags[] | select(.[0]=="clone") | length')" "3" interop.pr_clone_multivalue "PR clone tag carries both URLs"

# GRASP server list (10317) round-trip.
GRASP="$(M git grasp set "wss://grasp.example.com,wss://grasp2.example.com" --relay "$RELAY_URL")"
assert_eq "$(echo "$GRASP" | jq -r '.kind')" "10317" grasp.kind "grasp list is kind 10317"
GRASP_READ="$(M git grasp list --relay "$RELAY_URL")"
assert_eq "$(echo "$GRASP_READ" | jq -r '.count')" "2" grasp.count "two grasp servers read back"
assert_eq "$(echo "$GRASP_READ" | jq -r '.grasps[0]')" "wss://grasp.example.com" grasp.order "preference order preserved"

# =============================================================================
# Issue (1621) + patch (1617) + PR (1618) + PR update (1619)
# =============================================================================
banner "issue / patch / pr / pr-update"
ISS="$(M git issue "$ADDR" --subject "First bug" "the issue body" --relay "$RELAY_URL")"
ISSID="$(echo "$ISS" | jq -r '.event_id')"
assert_eq "$(echo "$ISS" | jq -r '.kind')" "1621" issue.kind "issue is kind 1621"
assert_nonempty "$ISSID" issue.id "issue event id"

PATCH="$(printf 'From abc\nSubject: [PATCH] fix the thing\n\ndiff --git a/x b/x\n' \
  | M git patch "$ADDR" --root --commit deadbeef --relay "$RELAY_URL")"
info "patch: $PATCH"
assert_eq "$(echo "$PATCH" | jq -r '.kind')" "1617" patch.kind "patch is kind 1617"
assert_eq "$(echo "$PATCH" | jq -r '.subject')" "fix the thing" patch.subject "subject parsed from format-patch"

PR="$(M git pr "$ADDR" --commit feed01 --clone https://example.com/demo.git \
  --subject "add feature" "pr description" --relay "$RELAY_URL")"
PRID="$(echo "$PR" | jq -r '.event_id')"
assert_eq "$(echo "$PR" | jq -r '.kind')" "1618" pr.kind "pr is kind 1618"

PRUP="$(M git pr-update "$PRID" --commit feed02 --clone https://example.com/demo.git --relay "$RELAY_URL")"
assert_eq "$(echo "$PRUP" | jq -r '.kind')" "1619" prupdate.kind "pr-update is kind 1619"

# =============================================================================
# Comment (1111) + status events (1632 close, 1631 applied)
# =============================================================================
banner "comment + status"
CMT="$(M git comment "$ISSID" "thanks for reporting" --relay "$RELAY_URL")"
assert_eq "$(echo "$CMT" | jq -r '.kind')" "1111" comment.kind "comment is NIP-22 kind 1111"

LABEL="$(M git label "$ISSID" "bug,help-wanted" --relay "$RELAY_URL")"
assert_eq "$(echo "$LABEL" | jq -r '.kind')" "1985" label.kind "label is NIP-32 kind 1985"
assert_eq "$(echo "$LABEL" | jq -r '.labels | length')" "2" label.count "two labels attached"

CLOSE="$(M git close "$ISSID" "wontfix" --relay "$RELAY_URL")"
assert_eq "$(echo "$CLOSE" | jq -r '.kind')" "1632" close.kind "close status is kind 1632"

APPLIED="$(M git applied "$PRID" "merged it" --merge-commit feed99 --commit feed02 --relay "$RELAY_URL")"
assert_eq "$(echo "$APPLIED" | jq -r '.kind')" "1631" applied.kind "applied status is kind 1631"

# =============================================================================
# git apply — publish a real patch and apply it to a local working tree
# =============================================================================
banner "git apply (nostr patch → local git am)"
SCRATCH="$(mk_home)/scratch"
git init -q "$SCRATCH"
git -C "$SCRATCH" config user.email a@b.c
git -C "$SCRATCH" config user.name t
echo "line1" >"$SCRATCH/f.txt"
git -C "$SCRATCH" add f.txt
git -C "$SCRATCH" commit -qm "init"
# Make a real commit, capture its format-patch, then roll it back so `apply` can re-add it.
echo "line2" >>"$SCRATCH/f.txt"
git -C "$SCRATCH" commit -qam "add line2"
PATCHTXT="$(git -C "$SCRATCH" format-patch -1 --stdout)"
git -C "$SCRATCH" reset -q --hard HEAD~1
APATCH="$(printf '%s' "$PATCHTXT" | M git patch "$ADDR" --root --relay "$RELAY_URL")"
APID="$(echo "$APATCH" | jq -r '.event_id')"
CHECK="$(M git apply "$APID" --check --repo "$SCRATCH")"
assert_eq "$(echo "$CHECK" | jq -r '.mode')" "check" apply.check "apply --check dry-runs cleanly"
APPLY="$(M git apply "$APID" --repo "$SCRATCH")"
info "apply: $APPLY"
assert_eq "$(echo "$APPLY" | jq -r '.applied')" "true" apply.applied "patch applied via git am"
assert_eq "$(git -C "$SCRATCH" log --oneline | head -1 | sed 's/^[0-9a-f]* //')" "add line2" apply.commit "commit landed in the working tree"

# The target moved under the patch: a three-way merge still places it.
git -C "$SCRATCH" reset -q --hard HEAD~1
assert_eq "$(M git apply "$APID" --repo "$SCRATCH" --mark-applied --relay "$RELAY_URL" | jq -r '.commits | length')" "1" apply.commits "apply names the commits it made"
assert_eq "$(M git patches "$ADDR" --applied --relay "$RELAY_URL" | jq -r '.count')" "1" apply.marked "--mark-applied published the status"

# An am of the user's own is not ours to abort.
git -C "$SCRATCH" reset -q --hard HEAD~1
echo "mine" >>"$SCRATCH/f.txt"
git -C "$SCRATCH" commit -qam "mine"
printf '%s\n' "$PATCHTXT" | git -C "$SCRATCH" am -q >/dev/null 2>&1
BUSY="$(M_error git apply "$APID" --repo "$SCRATCH")"
assert_eq "$(echo "$BUSY" | jq -r '.error')" "am_in_progress" apply.in_progress "apply refuses while an am is open"
assert_eq "$([[ -d "$SCRATCH/.git/rebase-apply" ]] && echo kept)" "kept" apply.session_kept "and leaves that session alone"
git -C "$SCRATCH" am --abort
CONF="$(M_error git apply "$APID" --repo "$SCRATCH")"
assert_eq "$(echo "$CONF" | jq -r '.conflicts[0]')" "f.txt" apply.conflict "a conflict names the file"
assert_eq "$([[ -d "$SCRATCH/.git/rebase-apply" ]] || echo undone)" "undone" apply.conflict_undone "and is undone"

# Naming an item by the start of its id.
assert_eq "$(M git thread "${ISSID:0:8}" --repo-addr "$ADDR" --relay "$RELAY_URL" | jq -r '.event_id // .id')" "$ISSID" prefix.thread "8 characters name the issue"

# =============================================================================
# Status-deriving reads
# =============================================================================
banner "reads derive status"
ISSUES="$(M git issues "$ADDR" --relay "$RELAY_URL")"
info "issues: $ISSUES"
assert_eq "$(echo "$ISSUES" | jq -r '.items[0].status')" "closed" issues.status "closed issue reads as closed"

PRS="$(M git prs "$ADDR" --relay "$RELAY_URL")"
assert_eq "$(echo "$PRS" | jq -r '.items[0].status')" "applied" prs.status "applied pr reads as applied"

PATCHES="$(M git patches "$ADDR" --relay "$RELAY_URL")"
assert_eq "$(echo "$PATCHES" | jq -r --arg id "$(echo "$PATCH" | jq -r .event_id)" '.items[] | select(.event_id == $id) | .status')" "open" patches.status "un-statused patch reads as open"

# --status filter: closed issues present, open issues empty.
FILTERED="$(M git issues "$ADDR" --closed --relay "$RELAY_URL")"
assert_eq "$(echo "$FILTERED" | jq -r '.count')" "1" issues.filter_closed "--closed keeps the closed issue"
OPEN_ONLY="$(M git issues "$ADDR" --open --relay "$RELAY_URL")"
assert_eq "$(echo "$OPEN_ONLY" | jq -r '.count')" "0" issues.filter_open "--open drops the closed issue"

# =============================================================================
# Thread view
# =============================================================================
banner "thread view"
THREAD="$(M git thread "$ISSID" --relay "$RELAY_URL")"
info "thread: $THREAD"
assert_eq "$(echo "$THREAD" | jq -r '.status')" "closed" thread.status "thread shows closed"
assert_eq "$(echo "$THREAD" | jq -r '.status_events | length')" "1" thread.status_events "one status event in timeline"
assert_eq "$(echo "$THREAD" | jq -r '.comments | length')" "1" thread.comments "one comment in thread"

# =============================================================================
# Edits of what is already there: each one keeps what it does not name
# =============================================================================
banner "update + state keep what they don't name"
UPD="$(M git update "$ADDR" --description "a better demo" --relay "$RELAY_URL")"
info "update: $UPD"
UPSHOW="$(M git show "$ADDR" --counts --relay "$RELAY_URL")"
assert_eq "$(echo "$UPSHOW" | jq -r '.description')" "a better demo" update.description "the named field changed"
assert_eq "$(echo "$UPSHOW" | jq -r '.clone[0]')" "https://example.com/demo.git" update.keeps_clone "the clone URL stayed"
assert_eq "$(echo "$UPSHOW" | jq -r '.earliest_commit')" "abc123" update.keeps_euc "the earliest commit stayed"
assert_eq "$(echo "$UPSHOW" | jq -r '.open_issues')" "0" show.counts "no open issue (the only one is closed)"

M git state "$ADDR" --branch fix=beef01 --relay "$RELAY_URL" >/dev/null
REFS="$(M git refs "$ADDR" --relay "$RELAY_URL")"
info "refs: $REFS"
assert_eq "$(echo "$REFS" | jq -r '.branches')" "3" state.merge "adding a branch keeps main and dev"
assert_eq "$(echo "$REFS" | jq -r '.tags')" "1" state.keeps_tags "and the tag"
assert_eq "$(echo "$REFS" | jq -r '.head')" "main" state.keeps_head "and the default branch"
M git state "$ADDR" --delete-branch dev --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git state "$ADDR" --relay "$RELAY_URL" | jq -r '[.refs[] | select(.kind=="branch") | .name] | sort | join(",")')" "fix,main" state.delete_branch "with no flags it reads the state back"

banner "grasp add / remove"
M git grasp add "wss://grasp3.example.com" --relay "$RELAY_URL" >/dev/null
M git grasp remove "wss://grasp.example.com" --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git grasp list --relay "$RELAY_URL" | jq -r '.grasps | map(sub("/$"; "")) | join(",")')" "wss://grasp2.example.com,wss://grasp3.example.com" grasp.edit "add and remove keep the others, in order"

# =============================================================================
# Triage, by a second person where that matters
# =============================================================================
banner "a piped body, an answer, labels, title, cover note, review threads"
S_HOME="$(mk_home)"
amy_run "$S_HOME" s init >/dev/null
S() { amy_run "$S_HOME" s "$@"; }
home_relays S
BUG="$(printf 'line one\nline two\n' | S git issue "$ADDR" --subject "Crash on start" --relay "$RELAY_URL" | jq -r '.event_id')"
assert_nonempty "$BUG" issue2.id "a stranger opens an issue"
assert_eq "$(M fetch --id "$BUG" --relay "$RELAY_URL" | jq -r '.events[0].content')" "$(printf 'line one\nline two')" issue2.piped "the piped body is the issue's body"

FIRST="$(M git comment "$BUG" "which version?" --relay "$RELAY_URL" | jq -r '.event_id')"
ANSWER="$(S git comment "$FIRST" "the last one" --relay "$RELAY_URL" | jq -r '.event_id')"
T2="$(M git thread "$BUG" --relay "$RELAY_URL")"
assert_eq "$(echo "$T2" | jq -r --arg a "$ANSWER" '.comments[] | select(.event_id==$a) | .parent_id')" "$FIRST" comment.answer "an answer names the comment it answers"
assert_eq "$(M git thread "$ANSWER" --relay "$RELAY_URL" | jq -r '.event_id')" "$BUG" thread.of_comment "thread on a comment shows its item"

M git label "$BUG" "Bug,ui" --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git issues "$ADDR" --label UI --relay "$RELAY_URL" | jq -r '.count')" "1" issues.by_label "--label finds it in any case"
UNLABEL="$(M git label remove "$BUG" bug --relay "$RELAY_URL")"
info "label remove: $UNLABEL"
assert_eq "$(M git thread "$BUG" --relay "$RELAY_URL" | jq -r '.labels | join(",")')" "ui" label.remove "one label gone, the other kept"
M git rename "$BUG" "Crash when opening settings" --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git issues "$ADDR" --search settings --relay "$RELAY_URL" | jq -r '.items[0].subject')" "Crash when opening settings" rename.search "--search finds the new title"
M git cover-note "$BUG" "Fixed in 2.1" --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git thread "$BUG" --relay "$RELAY_URL" | jq -r '.cover_note')" "Fixed in 2.1" covernote.read "the cover note is shown"

THREADC="$(S git comment "$PRID" "why this?" --path src/a.kt --line 3-5 --commit "$(printf 'f%.0s' {1..40})" --relay "$RELAY_URL" | jq -r '.event_id')"
INLINE="$(M git thread "$PRID" --relay "$RELAY_URL" | jq -c --arg a "$THREADC" '.comments[] | select(.event_id==$a)')"
info "inline: $INLINE"
assert_eq "$(echo "$INLINE" | jq -r '"\(.path):\(.start_line)-\(.end_line)"')" "src/a.kt:3-5" inline.read "an inline comment names its file and lines"
M git resolve "$PRID" "$THREADC" --relay "$RELAY_URL" >/dev/null
resolved() { M git thread "$PRID" --relay "$RELAY_URL" | jq -r --arg a "$THREADC" '.comments[] | select(.event_id==$a) | .resolved'; }
assert_eq "$(resolved)" "true" resolve.read "the thread is resolved"
M git unresolve "$THREADC" --relay "$RELAY_URL" >/dev/null
assert_eq "$(resolved)" "false" unresolve.read "and open again"
M git review "$PRID" changes-required --summary "one thing" --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git prs "$ADDR" --relay "$RELAY_URL" | jq -r '.items[0].review_count')" "1" review.count "the review is counted"

# =============================================================================
# Following and the inbox
# =============================================================================
banner "follow / following / unfollow / explore / inbox"
assert_eq "$(S git follow "$ADDR" --relay "$RELAY_URL" | jq -r '.changed')" "true" follow.changed "followed"
assert_eq "$(S git follow "$ADDR" --relay "$RELAY_URL" | jq -r '.changed')" "false" follow.twice "a second time changes nothing"
S git follow "$IADDR" --relay "$RELAY_URL" >/dev/null
assert_eq "$(S git following --relay "$RELAY_URL" | jq -r '[.repositories[].name] | sort | join(",")')" "demo-repo,interop" following.read "both are listed"
assert_eq "$(S git unfollow "$IADDR" --relay "$RELAY_URL" | jq -r '.changed')" "true" unfollow.changed "unfollowed"
assert_eq "$(S git following --relay "$RELAY_URL" | jq -r '[.repositories[].name] | join(",")')" "demo-repo" unfollow.keeps "the other one stays"
assert_eq "$(S git explore --relay "$RELAY_URL" | jq -r '[.repositories[].name] | index("interop") != null')" "true" explore.read "explore lists what others announce"

assert_eq "$(M git inbox --relay "$RELAY_URL" | jq -r --arg b "$BUG" '[.items[] | select(.event_id==$b)] | length')" "0" inbox.waiting "nothing to do on it: the maintainer acted last"
sleep 1
S git comment "$BUG" "still crashes" --relay "$RELAY_URL" >/dev/null
BOX="$(M git inbox --relay "$RELAY_URL")"
info "inbox: $BOX"
assert_eq "$(echo "$BOX" | jq -r --arg b "$BUG" '[.items[] | select(.event_id==$b)] | length')" "1" inbox.needs_you "the reporter answered: the issue waits on the maintainer"
assert_eq "$(echo "$BOX" | jq -r --arg b "$ISSID" '[.items[] | select(.event_id==$b)] | length')" "0" inbox.closed "the closed one does not"
M git inbox --mark-read --relay "$RELAY_URL" >/dev/null
assert_eq "$(M git inbox --unread --relay "$RELAY_URL" | jq -r '.count')" "0" inbox.mark_read "nothing is unread after --mark-read"

# =============================================================================
# Read repo content over git smart-HTTP (--live only — needs a reachable host).
# =============================================================================
if [[ "$LIVE" -eq 1 ]]; then
  banner "live: git browse / cat / log ($LIVE_REPO)"
  BROWSE="$(M git browse "$LIVE_REPO" --json)"
  info "browse: $BROWSE"
  assert_nonempty "$(echo "$BROWSE" | jq -r '.head_commit')" live.browse "browse resolves a head commit"
  FIRST_FILE="$(echo "$BROWSE" | jq -r '.entries[] | select(.type=="file") | .name' | head -1)"
  if [[ -n "$FIRST_FILE" ]]; then
    CAT="$(M git cat "$LIVE_REPO" "$FIRST_FILE" --json)"
    assert_eq "$(echo "$CAT" | jq -r '.path')" "$FIRST_FILE" live.cat "cat returns the requested file"
    assert_nonempty "$(echo "$CAT" | jq -r '.oid')" live.cat_oid "cat resolves a blob oid"
  fi
  LOG="$(M git log "$LIVE_REPO" --depth 2 --json)"
  assert_nonempty "$(echo "$LOG" | jq -r '.commits[0].oid')" live.log "log returns at least one commit"

  # ngit interop against the REAL amethyst repo (published by ngit to relay.ngit.dev).
  # Proves our reader parses ngit's actual multi-value `clone` tag (4 URLs) — the
  # exact case the pre-fix reader collapsed to one.
  banner "live: reading the real ngit-published amethyst repo"
  NGIT_RELAY="${NGIT_RELAY:-wss://relay.ngit.dev}"
  NGIT_REPO="30617:460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c:amethyst"
  RSHOW="$(M git show "$NGIT_REPO" --relay "$NGIT_RELAY")"
  if [[ -n "$RSHOW" && "$(echo "$RSHOW" | jq -r '.name // empty')" == "amethyst" ]]; then
    CLONES="$(echo "$RSHOW" | jq -r '.clone | length')"
    if [[ "$CLONES" -ge 2 ]]; then
      pass_msg "ngit.clone_multivalue: read $CLONES clone URLs from ngit's multi-value tag"
      record_result ngit.clone_multivalue pass "$CLONES clone URLs"
    else
      fail_msg "ngit.clone_multivalue: only $CLONES clone URL parsed from ngit's multi-value tag"
      record_result ngit.clone_multivalue fail "expected >=2, got $CLONES"
    fi
    RISS="$(M git issues "$NGIT_REPO" --relay "$NGIT_RELAY" --limit 1 | jq -r '.count')"
    assert_nonempty "$RISS" ngit.issues "read ngit-published issues"
  else
    skip_msg "ngit live repo unreachable (relay.ngit.dev) — skipping real-repo interop check"
  fi
else
  skip_msg "live git smart-HTTP reads (browse/cat/log) + real ngit repo — pass --live to run"
fi

grep -q $'\tfail\t' "$RESULTS_FILE" && exit 1
exit 0
