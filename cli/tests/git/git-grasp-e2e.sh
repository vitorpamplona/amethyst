#!/usr/bin/env bash
#
# git-grasp-e2e.sh — pull requests, PR updates, in-app edits and merges against
# a GRASP server, end to end, with nothing leaving this machine.
#
# `amy serve --git-root` is a relay that is also a dev GRASP server on the same
# port: git smart HTTP for announced repositories, refs/nostr/<id> open to
# anyone, branch pushes only as the maintainers' signed state (30618) says, and
# NIP-98 on every request of a private repository (GRASP-08). A second relay is
# the maintainer's outbox, to check what a private repository must not reach.
#
# Flow: announce + state + push main → refuse an unsigned branch push → fork →
# `amy git pr --source` (commits to refs/nostr/<id>, event names the server) →
# `amy git pr-update --source` → `amy git edit` (a commit made from file text) →
# `amy git merge --yes` → a local checkout (`clone`, `fetch`, `pull`, reads without naming the
# repository) → the same from a checkout (`pr --local`, `send`, `checkout`, `apply --series`) →
# branches, tags and reading the repository → a second GRASP server that was down (`status`,
# `sync`) → private repo: anonymous fetch refused, a maintainer's edit and clone work, nothing on
# the outbox relay.
#
# Uses three ports: N (GRASP server), N+1 (outbox relay), N+2 (second GRASP server).
#
# Usage: ./git-grasp-e2e.sh [--port N] [--no-build] [--keep]
#   --keep  leave both relays running afterwards, for the desktop app to be pointed at
#           (the maintainer's key is in state-git-grasp/m.nsec; stop with --stop)
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-git-grasp"
LOG_DIR="$STATE_DIR/logs"
RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
HOST="127.0.0.1"
PORT="${PORT:-7795}"
NO_BUILD=0
KEEP=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --port) PORT="$2"; shift ;;
    --no-build) NO_BUILD=1 ;;
    --keep) KEEP=1 ;;
    --stop)
      for f in "$STATE_DIR"/*.pid; do [[ -f "$f" ]] && kill "$(cat "$f")" 2>/dev/null; done
      echo stopped; exit 0 ;;
    *) echo "unknown arg: $1" >&2; exit 2 ;;
  esac
  shift
done
OUTBOX_PORT=$((PORT + 1))
RELAY="ws://$HOST:$PORT"
OUTBOX="ws://$HOST:$OUTBOX_PORT"
PORT2=$((PORT + 2))
RELAY2="ws://$HOST:$PORT2"
HTTP="http://$HOST:$PORT"

# Relays a --keep run left behind hold the ports.
for f in "$STATE_DIR"/*.pid; do [[ -f "$f" ]] && kill "$(cat "$f")" 2>/dev/null; done
rm -rf "$STATE_DIR"
mkdir -p "$LOG_DIR"
: >"$RESULTS_FILE"
# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"

assert_eq() {
  if [[ "$1" == "$2" ]]; then info "assert: $3 \"$1\""; record_result "$3" pass "${4:-}"; return 0; fi
  fail_msg "$3: expected \"$2\", got \"$1\" (${4:-})"; record_result "$3" fail "${4:-mismatch}"; return 1
}
assert_true() {
  if eval "$1"; then info "assert: $2"; record_result "$2" pass "${3:-}"; return 0; fi
  fail_msg "$2: $1 was false (${3:-})"; record_result "$2" fail "${3:-false}"; return 1
}
# A refusal: the command fails AND says why (matching $2), so a crash or a typo never passes.
# git never prints the server's text: a 403 shows as "HTTP 403", a 401 as a username prompt.
assert_refused() {
  local out rc
  out="$(eval "$1" 2>&1)"; rc=$?
  printf '%s\n' "$out" >>"$LOG_FILE"
  if [[ $rc -ne 0 ]] && grep -qE "$2" <<<"$out"; then info "assert: $3"; record_result "$3" pass "${4:-}"; return 0; fi
  fail_msg "$3: expected a refusal matching /$2/, got rc=$rc (${4:-})"; record_result "$3" fail "${4:-not refused}"; return 1
}
# A value later steps build on: without it every later assert would test "null".
need() {
  [[ -n "$2" && "$2" != null ]] && return 0
  fail_msg "$1: missing, stopping"; record_result "$1" fail "missing"; exit 1
}

PIDS=()
cleanup() {
  if [[ "$KEEP" -eq 1 ]]; then
    printf '%s\n' "${PIDS[0]}" >"$STATE_DIR/relay.pid"
    printf '%s\n' "${PIDS[1]}" >"$STATE_DIR/outbox.pid"
    info "kept: GRASP relay $RELAY, outbox $OUTBOX; maintainer key $STATE_DIR/m.nsec"
  else
    for pid in "${PIDS[@]}"; do kill "$pid" 2>/dev/null; done
  fi
  trap - EXIT INT TERM HUP
  print_summary
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

banner "amy git — GRASP end to end ($RUN_TS)"
command -v jq >/dev/null || { fail_msg "jq is required"; exit 1; }
if [[ "$NO_BUILD" -eq 0 ]]; then
  step "Building amy (installDist)…"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 || { fail_msg "build failed (see $LOG_FILE)"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary not found at $AMY_BIN"; exit 1; }

strip() { grep -vE "Picked up JAVA_TOOL|DEBUG:|INFO:"; }
amy_as() {
  local who="$1"; shift
  HOME="$STATE_DIR/$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" 2>>"$LOG_FILE" | strip
}
# The same with the exit code and stderr kept, for assert_refused.
amy_rc() { local who="$1"; shift; HOME="$STATE_DIR/$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@"; }
M() { amy_as m "$@"; }
C() { amy_as c "$@"; }
# git over plain HTTP to this machine: no proxy, no prompts.
# push.negotiate off: a global push.negotiate=true makes git 2.43 print "push negotiation failed"
# on pushes that are fine, even to a local bare repository, which reads like a server fault.
g() { NO_PROXY="$HOST,localhost" no_proxy="$HOST,localhost" GIT_TERMINAL_PROMPT=0 git -c http.proxy= -c push.negotiate=false -c user.email=t@e.st -c user.name=tester "$@"; }

mkdir -p "$STATE_DIR"/{m,c,relay,relay2,outbox}
step "Starting the GRASP relay on $RELAY and the outbox relay on $OUTBOX…"
HOME="$STATE_DIR/relay" "$AMY_BIN" --account r --secret-backend plaintext init >>"$LOG_FILE" 2>&1
HOME="$STATE_DIR/relay" "$AMY_BIN" --account r --secret-backend plaintext serve --host "$HOST" --port "$PORT" --git-root "$STATE_DIR/git" >>"$LOG_DIR/relay.log" 2>&1 &
PIDS+=($!)
HOME="$STATE_DIR/outbox" "$AMY_BIN" --account o --secret-backend plaintext init >>"$LOG_FILE" 2>&1
HOME="$STATE_DIR/outbox" "$AMY_BIN" --account o --secret-backend plaintext serve --host "$HOST" --port "$OUTBOX_PORT" >>"$LOG_DIR/outbox.log" 2>&1 &
PIDS+=($!)
for _ in $(seq 1 90); do
  grep -q "relay up at" "$LOG_DIR/relay.log" 2>/dev/null && grep -q "relay up at" "$LOG_DIR/outbox.log" 2>/dev/null && break
  sleep 0.5
done
grep -q "relay up at" "$LOG_DIR/relay.log" || { fail_msg "GRASP relay did not come up"; exit 1; }
grep -q "relay up at" "$LOG_DIR/outbox.log" || { fail_msg "outbox relay did not come up"; exit 1; }

# Accounts whose relay lists name only these relays: nothing goes to public relays. The
# maintainer's key is kept, so the desktop app can log in as them (--keep).
M_NSEC="$("$AMY_BIN" --json key generate 2>>"$LOG_FILE" | strip | jq -r .nsec)"
need m_nsec "$M_NSEC"
( umask 077; printf '%s\n' "$M_NSEC" >"$STATE_DIR/m.nsec" )
amy_as m init --nsec "$M_NSEC" >/dev/null
amy_as c init >/dev/null
for who in m c; do
  amy_as "$who" relay nip65 clear >/dev/null
  amy_as "$who" relay add "$OUTBOX" >/dev/null
  amy_as "$who" relay publish-lists >/dev/null
done
M_NPUB="$(M whoami | jq -r .npub)"
need m_npub "$M_NPUB"
C_NPUB="$(C whoami | jq -r .npub)"
need c_npub "$C_NPUB"
info "maintainer $M_NPUB, contributor $C_NPUB"

# =============================================================================
banner "what the server says about itself (GRASP-01)"
c() { curl -sS --noproxy '*' "$@"; }
assert_eq "$(c -H 'Accept: application/nostr+json' "$HTTP/" | jq -r '.supported_grasps[0]')" "GRASP-01" grasp.nip11 "its NIP-11 names the GRASP it implements"
assert_eq "$(c -o /dev/null -w '%{http_code} %header{access-control-allow-origin}' -X OPTIONS "$HTTP/$M_NPUB/demo.git/info/refs")" "204 *" grasp.preflight "a browser's preflight is answered"
UNLISTED="$(M git announce --name elsewhere --d elsewhere --clone "https://grasp.invalid/$M_NPUB/elsewhere.git" --relay "$RELAY" 2>&1)"
info "unlisted: $UNLISTED"
assert_eq "$(c -o /dev/null -w '%{http_code} %header{access-control-allow-origin}' "$HTTP/$M_NPUB/elsewhere.git/info/refs?service=git-upload-pack")" "404 *" grasp.unlisted "a repository that does not list the server is not hosted, and a browser can read why"

# =============================================================================
banner "repository: announce, sign the state, push main"
WORK="$STATE_DIR/work"
g init -q -b main "$WORK"
printf 'hello\n' >"$WORK/README.md"
g -C "$WORK" add README.md
g -C "$WORK" commit -qm "initial commit"
ROOT="$(g -C "$WORK" rev-parse HEAD)"
UP="$HTTP/$M_NPUB/demo.git"
ADDR="$(M git announce --name demo --d demo --clone "$UP" --relay "$RELAY" --earliest-commit "$ROOT" | jq -r .address)"
need addr "$ADDR"
M git state "$ADDR" --head main --branch "main=$ROOT" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$UP" main:main >>"$LOG_FILE" 2>&1
assert_eq "$(g ls-remote "$UP" refs/heads/main | cut -f1)" "$ROOT" grasp.push_signed "a push the signed state names is taken"

printf 'unsigned\n' >>"$WORK/README.md"
g -C "$WORK" commit -qam "not signed"
assert_refused 'g -C "$WORK" push -q "$UP" main:main' "HTTP 403" grasp.push_unsigned "a branch push the state does not name is refused"
g -C "$WORK" reset -q --hard "$ROOT"

# =============================================================================
banner "fork and open a pull request (amy git pr --source)"
FORK="$HTTP/$C_NPUB/demo.git"
FADDR="$(C git announce --name demo --d demo --clone "$FORK" --relay "$RELAY" --earliest-commit "$ROOT" | jq -r .address)"
need faddr "$FADDR"
g -C "$WORK" checkout -qb feature
printf 'a feature\n' >"$WORK/feature.txt"
g -C "$WORK" add feature.txt
g -C "$WORK" commit -qm "Add a feature"
FTIP="$(g -C "$WORK" rev-parse HEAD)"
C git state "$FADDR" --head main --branch "main=$ROOT,feature=$FTIP" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$FORK" main:main feature:feature >>"$LOG_FILE" 2>&1

PR="$(C git pr "$ADDR" --source "$FORK" --branch feature --subject "Add a feature" "Adds feature.txt" --relay "$RELAY")"
info "pr: $PR"
PRID="$(echo "$PR" | jq -r .event_id)"
need prid "$PRID"
UPDIR="$STATE_DIR/git/$M_NPUB/demo.git"
assert_eq "$(g --git-dir "$UPDIR" rev-parse "refs/nostr/$PRID" 2>/dev/null)" "$FTIP" pr.ref "the PR's commits are on the upstream server under refs/nostr/<id>"
assert_eq "$(echo "$PR" | jq -r '.servers[0]')" "$UP" pr.servers "the event names the server that holds them"
PREV="$(C fetch --id "$PRID" --relay "$RELAY")"
assert_eq "$(echo "$PREV" | jq -r '.events[0].tags[] | select(.[0]=="c") | .[1]')" "$FTIP" pr.tip_tag "the PR's c tag is the tip"
assert_eq "$(echo "$PREV" | jq -r '[.events[0].tags[] | select(.[0]=="clone")][0][1]')" "$UP" pr.clone_tag "its clone tag is the GRASP server"

# =============================================================================
banner "update the pull request (amy git pr-update --source)"
printf 'more\n' >>"$WORK/feature.txt"
g -C "$WORK" commit -qam "More feature"
FTIP2="$(g -C "$WORK" rev-parse HEAD)"
C git state "$FADDR" --head main --branch "main=$ROOT,feature=$FTIP2" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$FORK" feature:feature >>"$LOG_FILE" 2>&1
UPD="$(C git pr-update "$PRID" --source "$FORK" --relay "$RELAY")"
info "update: $UPD"
UPDID="$(echo "$UPD" | jq -r .event_id)"
need updid "$UPDID"
assert_eq "$(echo "$UPD" | jq -r .kind)" "1619" update.kind "a kind 1619"
assert_eq "$(g --git-dir "$UPDIR" rev-parse "refs/nostr/$UPDID" 2>/dev/null)" "$FTIP2" update.ref "the new tip is under refs/nostr/<update id>"

# =============================================================================
banner "propose an edit (amy git edit)"
EDIT="$(C git edit "$ADDR" --path README.md --text $'hello, edited\n' --message "Edit the README" --relay "$RELAY")"
info "edit: $EDIT"
EDID="$(echo "$EDIT" | jq -r .event_id)"
need edid "$EDID"
assert_eq "$(echo "$EDIT" | jq -r .parent)" "$ROOT" edit.parent "made on the signed tip of main"
assert_eq "$(g --git-dir "$UPDIR" show "refs/nostr/$EDID:README.md" 2>/dev/null)" "hello, edited" edit.content "the commit made from the text is on the server"
assert_eq "$(g --git-dir "$UPDIR" rev-parse "refs/nostr/$EDID^" 2>/dev/null)" "$ROOT" edit.on_parent "and sits on main"
assert_true 'g --git-dir "$UPDIR" fsck --no-progress --strict >>"$LOG_FILE" 2>&1' edit.fsck "the server's repository is valid"

# =============================================================================
banner "merge the pull request (amy git merge --yes)"
MERGE="$(M git merge "$PRID" --yes --relay "$RELAY")"
info "merge: $MERGE"
NEWMAIN="$(g ls-remote "$UP" refs/heads/main | cut -f1)"
assert_true '[[ "$NEWMAIN" != "$ROOT" ]]' merge.moved "main moved on the server"
assert_true 'g --git-dir "$UPDIR" merge-base --is-ancestor "$FTIP2" "$NEWMAIN"' merge.contains "and holds the updated PR's tip"

# amy inside a checkout: in_dir DIR WHO ARGS…
in_dir() { local dir="$1"; shift; (cd "$dir" && amy_as "$@"); }

# =============================================================================
banner "read without cloning (amy git browse|cat|download|log)"
assert_eq "$(M git browse "$ADDR" --relay "$RELAY" | jq -r '[.head_commit, .ref_type, .matches_signed] | join(" ")')" "$NEWMAIN branch true" read.signed_head "without --ref it reads the signed HEAD branch"
g -C "$WORK" checkout -q main
g -C "$WORK" fetch -q "$UP" main >>"$LOG_FILE" 2>&1
g -C "$WORK" reset -q --hard "$NEWMAIN"
printf 'bin\0\377 no newline' >"$WORK/blob.bin"
g -C "$WORK" add blob.bin
g -C "$WORK" commit -qm "A binary file"
g -C "$WORK" tag -a v1 -m "one"
TAGOID="$(g -C "$WORK" rev-parse v1)"
BIN="$(g -C "$WORK" rev-parse HEAD)"
M git state "$ADDR" --branch "main=$BIN" --tag "v1=$TAGOID" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$UP" main:main v1 >>"$LOG_FILE" 2>&1
HOME="$STATE_DIR/c" "$AMY_BIN" --account c --secret-backend plaintext git cat "$ADDR" blob.bin --raw --relay "$RELAY" >"$STATE_DIR/raw.bin" 2>>"$LOG_FILE"
assert_true 'cmp -s "$STATE_DIR/raw.bin" "$WORK/blob.bin"' read.raw "cat --raw writes the file's exact bytes"
mkdir -p "$STATE_DIR/dl"
in_dir "$STATE_DIR/dl" c git download "$ADDR" blob.bin --relay "$RELAY" >/dev/null
assert_true 'cmp -s "$STATE_DIR/dl/blob.bin" "$WORK/blob.bin"' read.download "download saves it under its own name"
assert_eq "$(M git log "$ADDR" --depth 1 --relay "$RELAY" | jq -r .truncated)" "true" read.log_truncated "a cut history says so"
assert_eq "$(M git log "$ADDR" --all --relay "$RELAY" | jq -r '.commits | length')" "$(g -C "$WORK" rev-list --count HEAD)" read.log_all "--all prints the whole history"

# =============================================================================
banner "clone a checkout (amy git clone)"
CLONE="$STATE_DIR/clone"
CLONED="$(C git clone "$ADDR" "$CLONE" --relay "$RELAY")"
info "clone: $CLONED"
GRASP_REMOTE="nip34/grasp/${HOST}__$PORT"
assert_eq "$(echo "$CLONED" | jq -r '[.branch, .commit, .verified] | join(" ")')" "main $BIN true" clone.verified "on the commit the maintainers signed"
assert_eq "$(g -C "$CLONE" rev-parse HEAD)" "$BIN" clone.head "HEAD is that commit"
assert_eq "$(g -C "$CLONE" remote)" "$GRASP_REMOTE" clone.remote "the GRASP server is a remote, named as nak names it"
assert_eq "$(g -C "$CLONE" rev-parse v1)" "$TAGOID" clone.tag "the signed tag is a tag"
assert_eq "$(g -C "$CLONE" status --porcelain)" "" clone.clean "nak's file is there, unseen by git"
assert_eq "$(jq -r .identifier "$CLONE/nip34.json")" "demo" clone.nak_file "nip34.json names the repository"
assert_eq "$(in_dir "$CLONE" c git show --relay "$RELAY" | jq -r .address)" "$ADDR" checkout.show "a verb inside the checkout needs no REPO"
assert_eq "$(in_dir "$CLONE" c git prs --relay "$RELAY" --applied | jq -r '.items[0].current_commit')" "$FTIP2" prs.tip "a list shows the pull request's updated tip"
g -C "$CLONE" config --unset nostr.repo
assert_eq "$(in_dir "$CLONE" c git show --relay "$RELAY" | jq -r .address)" "$ADDR" checkout.nak "a checkout only nak described is recognised"
assert_refused 'amy_rc c git clone "$ADDR" "$CLONE" --relay "$RELAY"' "not empty" clone.not_empty "it never writes into a folder that has files"
PLAIN="$(C git clone "$UP" "$STATE_DIR/plain")"
assert_eq "$(echo "$PLAIN" | jq -r '[.commit, .verified] | join(" ")')" "$BIN false" clone.url "a plain URL clones, unverified"

# =============================================================================
banner "fetch and pull (amy git fetch|pull)"
printf 'two\n' >>"$WORK/README.md"
g -C "$WORK" commit -qam "Second change"
TWO="$(g -C "$WORK" rev-parse HEAD)"
M git state "$ADDR" --branch "main=$TWO" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$UP" main:main >>"$LOG_FILE" 2>&1
# A tag nobody signed, put on the server behind everyone's back.
g --git-dir "$UPDIR" update-ref refs/tags/evil "$ROOT"
FETCHED="$(in_dir "$CLONE" c git fetch "$ADDR" --relay "$RELAY")"
info "fetch: $FETCHED"
assert_eq "$(g -C "$CLONE" rev-parse nostr-state/main)" "$TWO" fetch.signed_tip "the signed tip is nostr-state/main"
assert_eq "$(g -C "$CLONE" rev-parse HEAD)" "$BIN" fetch.head_stays "and the user's branch did not move"
assert_eq "$(g -C "$CLONE" tag)" "v1" fetch.unsigned_tag "an unsigned tag reaches no tag"
assert_eq "$(echo "$FETCHED" | jq -r '.unsigned_tags[0]')" "evil" fetch.unsigned_tag_named "but is reported"
PULLED="$(in_dir "$CLONE" c git pull --relay "$RELAY")"
info "pull: $PULLED"
assert_eq "$(echo "$PULLED" | jq -r '[.strategy, .to, .updated] | join(" ")')" "fast-forward $TWO true" pull.ff "a pull fast-forwards"

printf 'mine\n' >"$CLONE/mine.txt"
g -C "$CLONE" add mine.txt
g -C "$CLONE" commit -qm "Mine"
printf 'three\n' >>"$WORK/README.md"
g -C "$WORK" commit -qam "Third change"
THREE="$(g -C "$WORK" rev-parse HEAD)"
M git state "$ADDR" --branch "main=$THREE" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$UP" main:main >>"$LOG_FILE" 2>&1
g -C "$CLONE" config user.email t@e.st; g -C "$CLONE" config user.name tester
assert_refused '(cd "$CLONE" && amy_rc c git pull --relay "$RELAY")' "not_fast_forward" pull.diverged "a diverged branch is not merged unasked"
in_dir "$CLONE" c git pull --rebase --relay "$RELAY" >/dev/null
assert_eq "$(g -C "$CLONE" rev-parse HEAD^)" "$THREE" pull.rebase "--rebase puts the local commit on the signed one"
printf 'conflict here\n' >"$CLONE/README.md"
g -C "$CLONE" commit -qam "Conflicting"
printf 'conflict there\n' >"$WORK/README.md"
g -C "$WORK" commit -qam "Fourth change"
FOUR="$(g -C "$WORK" rev-parse HEAD)"
M git state "$ADDR" --branch "main=$FOUR" --relay "$RELAY" >/dev/null
g -C "$WORK" push -q "$UP" main:main >>"$LOG_FILE" 2>&1
CONFLICT="$(cd "$CLONE" && amy_rc c git pull --no-ff --relay "$RELAY" 2>&1 >/dev/null | grep '^{"error"')"
assert_eq "$(echo "$CONFLICT" | jq -r '[.error, .conflicts[0]] | join(" ")')" "merge_conflict README.md" pull.conflict "a conflict is named"
assert_eq "$(g -C "$CLONE" diff --name-only --diff-filter=U)" "README.md" pull.conflict_kept "and left for the user to resolve"
g -C "$CLONE" merge --abort

# A signed commit no server has.
M git state "$ADDR" --branch "main=$(printf 'f%.0s' {1..40})" --relay "$RELAY" >/dev/null
assert_refused 'amy_rc c git clone "$ADDR" "$STATE_DIR/missing" --relay "$RELAY"' "signed_commit_missing" clone.missing "a clone without the signed commit fails"
assert_true '[[ ! -e "$STATE_DIR/missing" ]]' clone.cleaned "and leaves nothing behind"
assert_eq "$(C git clone "$ADDR" "$STATE_DIR/unverified" --unverified --relay "$RELAY" | jq -r '[.commit, .verified] | join(" ")')" "$FOUR false" clone.unverified "--unverified takes what the server has"
M git state "$ADDR" --branch "main=$FOUR" --relay "$RELAY" >/dev/null

# =============================================================================
banner "replies reach the repository (amy git comment)"
ISSUE="$(C git issue "$ADDR" --subject "A question" "how?" | jq -r .event_id)"
need issue "$ISSUE"
REMARK="$(M git comment "$ISSUE" "like this" --repo-addr "$ADDR" | jq -r .event_id)"
need remark "$REMARK"
REPLY="$(C git comment "$REMARK" "thanks" --repo-addr "$ADDR" | jq -r .event_id)"
need reply "$REPLY"
assert_eq "$(M fetch --id "$REPLY" --relay "$RELAY" | jq -r '.events | length')" "1" comment.reply_relay "a reply to a comment is on the repository's relay"
assert_eq "$(M git thread "$ISSUE" --relay "$RELAY" | jq -c '[.comments[].depth]')" "[1,2]" thread.replies "and the thread shows it under the comment"
M_ISSUE="$(M git issue "$ADDR" --subject "The maintainer's" "text" | jq -r .event_id)"
need m_issue "$M_ISSUE"
assert_refused 'amy_rc c git close "$M_ISSUE" --repo-addr "$ADDR"' "not_authorized" status.stranger "a status nobody would honour is refused"

# =============================================================================
banner "a GRASP server that was down (amy git status|sync)"
MIRROR="$HTTP/$M_NPUB/mirror.git"
MIRROR2="http://$HOST:$PORT2/$M_NPUB/mirror.git"
# The second server isn't running yet, so it hears of neither event.
RADDR="$(M git announce --name mirror --d mirror --grasp "$RELAY,$RELAY2" --earliest-commit "$ROOT" | jq -r .address)"
need raddr "$RADDR"
assert_refused 'amy_rc m git state "$RADDR" --head main --branch "main=$ROOT"' '"timeout".*allow-stale' state.relay_down "no state is signed while a relay of the repository can't say whether there is a newer one"
M git state "$RADDR" --head main --branch "main=$ROOT" --allow-stale >/dev/null
g -C "$WORK" push -q "$MIRROR" "$ROOT:refs/heads/main" >>"$LOG_FILE" 2>&1
DOWN="$(M git status "$RADDR")"
info "status: $DOWN"
assert_eq "$(echo "$DOWN" | jq -r '[.servers[] | .announcement] | join(" ")')" "current unreachable" status.down "a server that is down is unreachable, not missing"
HOME="$STATE_DIR/relay2" "$AMY_BIN" --account r --secret-backend plaintext init >>"$LOG_FILE" 2>&1
HOME="$STATE_DIR/relay2" "$AMY_BIN" --account r --secret-backend plaintext serve --host "$HOST" --port "$PORT2" --git-root "$STATE_DIR/git2" >>"$LOG_DIR/relay2.log" 2>&1 &
PIDS+=($!)
for _ in $(seq 1 90); do grep -q "relay up at" "$LOG_DIR/relay2.log" 2>/dev/null && break; sleep 0.5; done
assert_eq "$(M git status "$RADDR" | jq -r '.servers[1] | [.announcement, .state] | join(" ")')" "missing missing" status.missing "back up, it lacks both events"
assert_refused 'g -C "$WORK" push -q "$MIRROR2" "$ROOT:refs/heads/main"' "HTTP|fatal" sync.before "and takes no push"
assert_eq "$(C git sync "$RADDR" --dry-run | jq -r '[.sent, (.servers[1].sent | length)] | join(" ")')" "0 2" sync.dry_run "--dry-run only says what it would send"
SYNC="$(C git sync "$RADDR")"
info "sync: $SYNC"
assert_eq "$(echo "$SYNC" | jq -r '[.sent, .accepted] | join(" ")')" "2 2" sync.sent "anyone can re-send the signed events"
g -C "$WORK" push -q "$MIRROR2" "$ROOT:refs/heads/main" >>"$LOG_FILE" 2>&1
assert_eq "$(M git status "$RADDR" | jq -r .healthy)" "true" sync.healthy "after the push both servers are healthy"
C git clone "$RADDR" "$STATE_DIR/two" >/dev/null
assert_eq "$(g -C "$STATE_DIR/two" remote | wc -l | tr -d ' ')" "2" clone.two_servers "a clone knows both servers"
kill "${PIDS[2]}" 2>/dev/null; wait "${PIDS[2]}" 2>/dev/null
ONE_DOWN="$(in_dir "$STATE_DIR/two" c git fetch)"
assert_eq "$(echo "$ONE_DOWN" | jq -r '[.servers[].fetched] | sort | join(" ")')" "false true" fetch.one_down "one server down does not stop a fetch"
assert_eq "$(echo "$ONE_DOWN" | jq -r .stale)" "true" fetch.one_down_stale "but its state may not be the newest, and the result says so"
assert_eq "$(g -C "$STATE_DIR/two" rev-parse nostr-state/main)" "$ROOT" fetch.one_down_tips "and the signed tips stay"
assert_refused '(cd "$STATE_DIR/two" && amy_rc m git state "$RADDR" --branch "next=$ROOT")' '"timeout"' state.one_down "a state is not changed while one of them is silent"
M git state "$RADDR" --branch "next=$ROOT" --allow-stale >/dev/null
assert_eq "$(M fetch --kind 30618 --author "$M_NPUB" --relay "$RELAY" | jq -r '[.events[] | select(.tags[] | .[0]=="d" and .[1]=="mirror") | .tags[] | .[0] | select(startswith("refs/heads/"))] | sort | join(" ")')" "refs/heads/main refs/heads/next" state.allow_stale "--allow-stale adds to the newest state known"

# =============================================================================
banner "a clone that fails takes only its own files along"
EVIL="$STATE_DIR/evil"
g init -q -b main "$EVIL"
mkdir -p "$STATE_DIR/box/victim"
printf 'mine\n' >"$STATE_DIR/box/victim/notes"
ln -s ../victim "$EVIL/a-link"
ln -s .. "$EVIL/up"
printf '* filter=boom\n' >"$EVIL/.gitattributes"
printf 'x\n' >"$EVIL/z"
g -C "$EVIL" add -A
g -C "$EVIL" commit -qm "links"
ETIP="$(g -C "$EVIL" rev-parse HEAD)"
EURL="$HTTP/$M_NPUB/evil.git"
EADDR="$(M git announce --name evil --d evil --clone "$EURL" --relay "$RELAY" --earliest-commit "$ETIP" | jq -r .address)"
need eaddr "$EADDR"
assert_refused 'amy_rc c git clone "$EADDR" "$STATE_DIR/box/none" --relay "$RELAY"' "no_signed_state" clone.no_state "a repository without a signed state isn't cloned as if it were verified"
M git state "$EADDR" --head main --branch "main=$ETIP" --relay "$RELAY" >/dev/null
g -C "$EVIL" push -q "$EURL" main:main >>"$LOG_FILE" 2>&1
printf '[filter "boom"]\n\tsmudge = false\n\trequired = true\n' >"$STATE_DIR/boom.gitconfig"
assert_refused 'GIT_CONFIG_GLOBAL="$STATE_DIR/boom.gitconfig" amy_rc c git clone "$EADDR" "$STATE_DIR/box/dst" --relay "$RELAY"' "git_failed" clone.failed_checkout "a checkout that fails fails the clone"
assert_eq "$(cd "$STATE_DIR/box" && find . -mindepth 1 | sort | tr '\n' ' ')" "./victim ./victim/notes " clone.links_kept "which leaves nothing behind, and what the repository's links point at untouched"

# =============================================================================
banner "propose from a checkout (amy git pr --local, diff, checkout)"
NEWMAIN="$FOUR"
g -C "$WORK" checkout -q main
g -C "$WORK" fetch -q "$UP" main >>"$LOG_FILE" 2>&1
g -C "$WORK" reset -q --hard FETCH_HEAD
g -C "$WORK" config user.email t@e.st
g -C "$WORK" config user.name tester
g -C "$WORK" checkout -qb local-fix
printf 'a local fix\n' >"$WORK/local.txt"
g -C "$WORK" add local.txt
g -C "$WORK" commit -qm "A local fix"
LTIP="$(g -C "$WORK" rev-parse HEAD)"
LPR="$(C git pr "$ADDR" --local --repo "$WORK" --into main "From my disk" --relay "$RELAY")"
info "pr --local: $LPR"
LPRID="$(echo "$LPR" | jq -r .event_id)"
need lprid "$LPRID"
assert_eq "$(g --git-dir "$UPDIR" rev-parse "refs/nostr/$LPRID" 2>/dev/null)" "$LTIP" local.pushed "the checkout's commits are on the server"
assert_eq "$(echo "$LPR" | jq -r .merge_base)" "$NEWMAIN" local.merge_base "based on the signed main"
printf 'and more\n' >>"$WORK/local.txt"
g -C "$WORK" commit -qam "More of it"
LTIP2="$(g -C "$WORK" rev-parse HEAD)"
LUP="$(C git pr-update "$LPRID" --local --repo "$WORK" --relay "$RELAY")"
assert_eq "$(g --git-dir "$UPDIR" rev-parse "refs/nostr/$(echo "$LUP" | jq -r .event_id)" 2>/dev/null)" "$LTIP2" local.updated "pr-update --local pushes the new tip"
assert_eq "$(M git thread "$LPRID" --relay "$RELAY" | jq -r .current_commit)" "$LTIP2" local.current "the PR stands at the new tip"

DIFF="$(M git diff "$LPRID" --relay "$RELAY")"
info "diff: $DIFF"
assert_eq "$(echo "$DIFF" | jq -r '"\(.revision)/\(.revisions) \(.additions) \(.files[0].path)"')" "2/2 2 local.txt" diff.latest "the latest revision's changes"
assert_eq "$(M git diff "$LPRID" --revision 1 --stat --relay "$RELAY" | jq -r .additions)" "1" diff.revision "and the first one's"

CO="$STATE_DIR/checkout"
g clone -q "$UP" "$CO" >>"$LOG_FILE" 2>&1
COUT="$(M git checkout "$LPRID" --repo "$CO" --relay "$RELAY")"
info "checkout: $COUT"
assert_eq "$(g -C "$CO" rev-parse HEAD)" "$LTIP2" checkout.tip "the PR's latest commit is checked out"
assert_eq "$(g -C "$CO" symbolic-ref --short HEAD)" "$(echo "$COUT" | jq -r .branch)" checkout.branch "on the branch it names"

# =============================================================================
banner "patch series (amy git send, apply --series)"
SEND="$(C git send "$ADDR" --repo "$WORK" --title "Two commits" --description "as patches" --relay "$RELAY")"
info "send: $SEND"
SERIES="$(echo "$SEND" | jq -r .event_id)"
need series "$SERIES"
assert_eq "$(echo "$SEND" | jq -r .patch_count)" "2" send.count "two patches"
assert_eq "$(M git patches "$ADDR" --relay "$RELAY" | jq -r --arg s "$SERIES" '[.items[].event_id] | index($s) != null')" "true" send.listed "the series is listed once, by its first event"
g -C "$CO" checkout -q main
g -C "$CO" config user.email t@e.st
g -C "$CO" config user.name tester
M git apply "$SERIES" --series --repo "$CO" --relay "$RELAY" >>"$LOG_FILE"
assert_eq "$(g -C "$CO" log --format=%s -2 | paste -sd,)" "More of it,A local fix" apply.series "both commits are applied, in order"
assert_eq "$(M git diff "$SERIES" --name-only --relay "$RELAY" | jq -r '[.. | strings | select(. == "local.txt")] | length > 0')" "true" diff.series "diff reads a series"

# =============================================================================
banner "branches and tags on the server"
PUSH="$(M git push-ref "$ADDR" --branch release --commit "$NEWMAIN" --relay "$RELAY")"
info "push-ref: $PUSH"
assert_eq "$(g ls-remote "$UP" refs/heads/release | cut -f1)" "$NEWMAIN" pushref.server "the branch is on the server"
M git tag "$ADDR" v1.0 main --relay "$RELAY" >>"$LOG_FILE"
assert_eq "$(g ls-remote "$UP" refs/tags/v1.0 | cut -f1)" "$NEWMAIN" tag.server "the tag is on the server"
M git delete-branch "$ADDR" release --yes --relay "$RELAY" >>"$LOG_FILE"
assert_eq "$(g ls-remote "$UP" refs/heads/release | wc -l | tr -d ' ')" "0" deletebranch.server "the branch is gone from the server"
assert_eq "$(M git refs "$ADDR" --relay "$RELAY" | jq -r '[.refs[].name] | sort | join(",")')" "main,v1,v1.0" deletebranch.state "and from the state; main and the tags stay"
# pushing takes the maintainers' signature: a stranger's is refused.
assert_refused 'amy_rc c git push-ref "$ADDR" --branch main --commit "$ROOT" --relay "$RELAY"' "maintainer" pushref.stranger "someone else cannot move a branch"

# =============================================================================
banner "read the repository"
assert_eq "$(M git log "$ADDR" --path feature.txt --relay "$RELAY" | jq -r '[.commits[].summary] | join(",")')" "More feature,Add a feature" log.path "the commits that changed one file"
assert_eq "$(M git blame "$ADDR" feature.txt --relay "$RELAY" | jq -r '[.blocks[] | "\(.start_line) \(.summary)"] | join(",")')" "1 Add a feature,2 More feature" blame.lines "who wrote each line"
assert_eq "$(M git show-commit "$ADDR" "$FTIP2" --relay "$RELAY" | jq -r '"\(.summary) \(.files[0].path) +\(.additions)"')" "More feature feature.txt +1" showcommit.read "one commit and its change"
assert_eq "$(M git grep "$ADDR" "A FEATURE" --relay "$RELAY" | jq -r '"\(.matches[0].path):\(.matches[0].line)"')" "feature.txt:1" grep.read "search in any case"
assert_eq "$(M git find "$ADDR" readme --relay "$RELAY" | jq -r '.matches[0]')" "README.md" find.read "file names"

# =============================================================================
banner "private repository (GRASP-08)"
SECRET="$HTTP/$M_NPUB/secret.git"
SADDR="$(M git announce --name secret --d secret --private --clone "$SECRET" --relay "$RELAY" --earliest-commit "$ROOT" | jq -r .address)"
need saddr "$SADDR"
M git state "$SADDR" --head main --branch "main=$ROOT" --relay "$RELAY" >/dev/null
# Announced and signed without --relay: the repository's own relays, never the outbox.
QADDR="$(M git announce --name quiet --d quiet --private --grasp "$RELAY" | jq -r .address)"
need qaddr "$QADDR"
M git state "$QADDR" --head main --branch "main=$ROOT" >>"$LOG_FILE"
QISS="$(M git issue "$QADDR" --subject "quiet bug" "body" | jq -r .event_id)"
need qiss "$QISS"
M git comment "$QISS" "quiet comment" >>"$LOG_FILE"
assert_eq "$(M fetch --author "$M_NPUB" --relay "$OUTBOX" --limit 500 | jq -r '[.events[] | select(tostring | test("quiet"))] | length')" "0" private.announce_not_outbox "a private repository and what is in it stay off the outbox"
assert_eq "$(M git show "$QADDR" --relay "$RELAY" | jq -r '.private')" "true" private.announced "and are on its own relay"
M git follow "$QADDR" --relay "$RELAY" >>"$LOG_FILE"
assert_eq "$(M fetch --kind 10018 --author "$M_NPUB" --relay "$RELAY" | jq -r 'tostring | test("quiet")')" "false" private.follow "following it names it only in the encrypted half"
assert_eq "$(M git following --relay "$RELAY" | jq -r '.repositories[0].followed_privately')" "true" private.following "which its owner reads back"
# Seed its main from disk (git's command line has no NIP-98): what a maintainer's client would push.
SDIR="$STATE_DIR/git/$M_NPUB/secret.git"
mkdir -p "$(dirname "$SDIR")"
g init -q --bare "$SDIR"
g --git-dir "$SDIR" config http.receivepack true
g --git-dir "$SDIR" config uploadpack.allowFilter true
g --git-dir "$SDIR" config uploadpack.allowAnySHA1InWant true
g -C "$WORK" push -q "$SDIR" "$ROOT:refs/heads/main" >>"$LOG_FILE" 2>&1
assert_refused 'g ls-remote "$SECRET"' "could not read Username|HTTP 401" private.anonymous "an anonymous fetch is refused"
SEDIT="$(M git edit "$SADDR" --path README.md --text $'secret\n' --message "A private edit" --relay "$RELAY")"
info "private edit: $SEDIT"
SEDID="$(echo "$SEDIT" | jq -r .event_id)"
need sedid "$SEDID"
assert_eq "$(g --git-dir "$SDIR" show "refs/nostr/$SEDID:README.md" 2>/dev/null)" "secret" private.maintainer "a maintainer's signed requests are served"
assert_eq "$(M git clone "$SADDR" "$STATE_DIR/secret-clone" --relay "$RELAY" | jq -r '[.commit, .verified] | join(" ")')" "$ROOT true" private.clone "a maintainer clones it with their signature"
assert_true '! grep -rq "Nostr " "$STATE_DIR/secret-clone/.git/config"' private.no_header "and the signature is not written to the checkout"
assert_eq "$(M git browse "$SADDR" --relay "$RELAY" | jq -r .head_commit)" "$ROOT" private.browse "and browses it"
assert_refused 'amy_rc c git clone "$SADDR" "$STATE_DIR/stolen" --relay "$RELAY"' "unreachable" private.clone_stranger "someone else's clone is refused"
assert_eq "$(M git browse "$SADDR" --relay "$RELAY" | jq -r '.entries[0].name')" "README.md" private.browse_files "with its files"
# Not a maintainer: the server refuses their signed requests.
assert_refused 'amy_rc c git edit "$SADDR" --path README.md --text x --message no --relay "$RELAY"' "401|sign in" private.stranger "someone else's requests are refused"
assert_eq "$(M fetch --id "$SEDID" --relay "$OUTBOX" | jq -r '.events | length')" "0" private.not_outbox "the private PR is not on the outbox relay"
assert_eq "$(M fetch --id "$SEDID" --relay "$RELAY" | jq -r '.events | length')" "1" private.on_repo "it is on the repository's relay"
assert_eq "$(M fetch --id "$PRID" --relay "$OUTBOX" | jq -r '.events | length')" "0" public.relay_flag "a pull request made with --relay goes only there"
OPEN="$(C git edit "$ADDR" --path NOTES.md --text $'notes\n' --message "Add notes" | jq -r .event_id)"
need open "$OPEN"
assert_eq "$(M fetch --id "$OPEN" --relay "$OUTBOX" | jq -r '.events | length')" "1" public.outbox "one made without it reaches the outbox too"

# A maintainer merges the private edit: the merge reads and pushes with NIP-98, and its state stays put.
SMERGE="$(M git merge "$SEDID" --yes --relay "$RELAY")"
info "private merge: $SMERGE"
assert_eq "$(g --git-dir "$SDIR" show main:README.md 2>/dev/null)" "secret" private.merge "a private merge pushes with the maintainer's signature"
SSTATE="$(echo "$SMERGE" | jq -r '.state_event_id // empty')"
if [[ -n "$SSTATE" ]]; then
  assert_eq "$(M fetch --id "$SSTATE" --relay "$OUTBOX" | jq -r '.events | length')" "0" private.state_not_outbox "the private repo's new state is not on the outbox relay"
fi
assert_eq "$(M fetch --kind 30618 --author "$M_NPUB" --relay "$OUTBOX" | jq -r '[.events[] | select(.tags[] | .[0]=="d" and .[1]=="secret")] | length')" "0" private.no_state_outbox "no state of the private repo on the outbox relay"

! grep -q $'\tfail\t' "$RESULTS_FILE"
