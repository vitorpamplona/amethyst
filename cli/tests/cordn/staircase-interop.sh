#!/usr/bin/env bash
#
# staircase-interop.sh — amy and Staircase, the second cordn reference implementation, in
# one group, on a local relay and a local coordinator.
#
# Staircase (https://code.relay.tools/opensauce/staircase, MIT, "Copyright (c) 2026
# relay.tools") is a Kotlin web app. This script clones it at a pinned commit into a state
# directory outside the repo, applies patches/staircase.patch (every public default pointed
# at the loopback relay or a closed port, the default coordinator replaced by the local one),
# builds its web distribution, serves it on loopback and drives two headless Chromiums on it
# through staircase-driver.mjs. No Staircase code is copied here: the patch holds only the
# diff context of the defaults it replaces.
#
# What it checks, each in both directions where both apps can do it:
#
#   1. messages: Staircase invites amy, amy joins, both talk.
#   2. identity proof (component 0x8009): amy confirms every member's key, and Staircase's
#      member list shows amy with no "key not confirmed", for a group Staircase made and
#      for one amy admitted Staircase into.
#   3. links with `?m=`: amy decodes the link and code Staircase copies (name, gid,
#      coordinator), and Staircase reads the group's name out of amy's code before it joins.
#   4. polls (kind 1068 / 1018): a poll from amy that Staircase votes on, and one from
#      Staircase that amy votes on.
#   5. admins: Staircase makes amy an admin; amy sees the Commit by its committer and itself
#      in the admin list, and then answers Staircase's join request as an admin.
#   6. forward: Staircase forwards amy's message into a second group; amy reads it there.
#   7. forgetting a group with a goodbye (`CordnGroupManager.forgetGroup`): amy forgets the
#      second group with a goodbye; Staircase shows it and still counts amy as a member.
#   8. live signals (online, typing): where the coordinator lists msg_post_live, SC1's typing
#      and presence reach amy and amy's reach SC1, and amy's stop ends it there; where it does
#      not, neither side posts or shows anything.
#
# Not here: amy has no verb to change admins, rename, forward or show system rows, so the
# rows Amethyst draws for those are unit tests in commons (CordnAdminChangesTest,
# CordnRuntimeCatchUpTest).
#
# Local only. geode and the coordinator listen on loopback; Chromium resolves no host
# name, aborts every request off the page's origin and closes every socket that is not to
# a loopback address, and the run fails if the network log shows any attempt. The only
# network use is fetching sources before the run: the Staircase clone (skip it with
# STAIRCASE_SRC, a local clone), the Gradle dependencies of its build, and Playwright
# from npm (skip it with PLAYWRIGHT_DIR).
#
# The coordinator is the reference one in Docker, which is UNLICENSED: read the header of
# stack.sh, which boots it, before running this. Nothing here is wired into a build.
#
# Prereqs: what stack.sh needs (Docker, the coordinator image, amy and geode installed),
# JDK 21 for Staircase's build (JAVA21_HOME, else `/usr/libexec/java_home -v 21`), Node 18+
# and npm, python3, git, bash.
#
# Usage:
#   ./cli/tests/cordn/staircase-interop.sh
#   STAIRCASE_SRC=~/src/staircase ./cli/tests/cordn/staircase-interop.sh
#   KEEP=1 ./cli/tests/cordn/staircase-interop.sh     # leave the stack and browsers up
#
# The first run builds Staircase (about 20 minutes cold); later runs reuse the build while
# the commit, the patch, the relay port and the coordinator key in STATE stay the same.
#
# Exit 0 only if every step passed; 2 when a prerequisite is missing.

set -uo pipefail

HERE="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
STAIRCASE_COMMIT="${STAIRCASE_COMMIT:-7591d138}"
STAIRCASE_REPO="${STAIRCASE_REPO:-https://code.relay.tools/opensauce/staircase}"
STATE="${STATE:-${TMPDIR:-/tmp}/amethyst-staircase-interop}"
STATE="${STATE%/}"
PORT="${PORT:-7448}"
HTTP_PORT="${HTTP_PORT:-7481}"
SC1_CONTROL="${SC1_CONTROL:-7493}"
SC2_CONTROL="${SC2_CONTROL:-7494}"
CONTAINER="${CONTAINER:-cordn-staircase-interop}"
LABEL="local-cordn"
# The coordinator key stays in STATE, so its pubkey, which the build bakes in, survives runs.
WORK="$STATE/stack"
RUN="$(mktemp -d "${TMPDIR:-/tmp}/staircase-run.XXXXXX")"
# shellcheck source=stack.sh
. "$HERE/stack.sh"

export AMY_PASSPHRASE="${AMY_PASSPHRASE:-staircase-interop}"

fail=0
step() { echo; echo "── $*"; }
ok() { echo "   ok: $*"; }
bad() { echo "   FAIL: $*"; fail=1; }
need() { command -v "$1" >/dev/null 2>&1 || { echo "missing $1 — $2"; exit 2; }; }

amy() { HOME="$RUN/amy" "$AMY" --account amy --secret-backend ncryptsec "$@" 2>>"$RUN/amy.err"; }
field() { python3 -c "import json,sys; d=json.load(sys.stdin); v=d$1; print(v if isinstance(v,str) else json.dumps(v))"; }

# sc WHO ACTION ARGS… — one driver action; prints the reply, fails the call on an error.
sc() {
    local who=$1 port
    shift
    case $who in SC1) port=$SC1_CONTROL ;; SC2) port=$SC2_CONTROL ;; esac
    local reply
    reply=$(python3 -c 'import json,sys; print(json.dumps({"action":sys.argv[1],"args":sys.argv[2:]}))' "$@" |
        curl -sS --noproxy '*' --max-time 90 --data-binary @- "http://127.0.0.1:$port/act")
    echo "$reply" >>"$RUN/$who-actions.log"
    echo "$reply" | python3 -c 'import json,sys; d=json.load(sys.stdin); sys.exit(0 if d.get("ok") else 1)'
}
# Every visible text of one browser, one per line.
sc_texts() {
    local port
    case $1 in SC1) port=$SC1_CONTROL ;; SC2) port=$SC2_CONTROL ;; esac
    curl -sS --noproxy '*' --max-time 30 --data-binary '{"action":"texts"}' "http://127.0.0.1:$port/act" |
        python3 -c 'import json,sys; [print(t) for t in json.load(sys.stdin).get("texts",[])]'
}
sc_wait() { sc "$1" waitfor "$2" "${3:-45000}"; }
sc_shot() { sc "$1" shot "$2" >/dev/null || true; }

# amy's reads, kept: a fetch moves the cursor, so every check reads what all fetches saw.
SEEN="$RUN/seen.jsonl"
: >"$SEEN"
amy_fetch() {
    amy cordn fetch --json >"$RUN/fetch.json" || return 0
    python3 -c '
import json,sys
d=json.load(open(sys.argv[1]))
with open(sys.argv[2],"a") as out:
    for m in d.get("messages",[]): out.write(json.dumps({"t":"msg",**m})+"\n")
    for e in d.get("epoch_changes",[]): out.write(json.dumps({"t":"epoch",**e})+"\n")
    for u in d.get("undecryptable",[]): out.write(json.dumps({"t":"undecryptable","v":u})+"\n")
' "$RUN/fetch.json" "$SEEN"
}
# seen PYTHON_EXPR — true when a row read so far matches (`r` is the row).
seen() {
    python3 -c '
import json,sys
rows=[json.loads(l) for l in open(sys.argv[1]) if l.strip()]
sys.exit(0 if any(eval(sys.argv[2],{},{"r":r}) for r in rows) else 1)
' "$SEEN" "$1"
}
# amy_until PYTHON_EXPR [tries] — fetch until a row matches.
amy_until() {
    for _ in $(seq "${2:-20}"); do
        amy_fetch
        seen "$1" && return 0
        sleep 2
    done
    return 1
}
seen_get() {
    python3 -c '
import json,sys
rows=[json.loads(l) for l in open(sys.argv[1]) if l.strip()]
hits=[r for r in rows if eval(sys.argv[2],{},{"r":r})]
print(eval(sys.argv[3],{},{"r":hits[-1]}) if hits else "")
' "$SEEN" "$1" "$2"
}

PIDS=()
cleanup() {
    if [ "${KEEP:-0}" = "1" ]; then
        echo
        echo "KEEP=1: Staircase on http://127.0.0.1:$HTTP_PORT, drivers on $SC1_CONTROL/$SC2_CONTROL (pids ${PIDS[*]:-}), run state in $RUN"
    else
        for p in "${PIDS[@]:-}"; do [ -n "$p" ] && kill "$p" 2>/dev/null && wait "$p" 2>/dev/null; done
    fi
    stack_down
}
trap cleanup EXIT

step "prerequisites"
need git "install git"
need node "install Node.js 18 or later"
need npm "install npm"
need python3 "install python3"
need openssl "install openssl"
JAVA21="${JAVA21_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || true)}"
[ -n "$JAVA21" ] && [ -x "$JAVA21/bin/java" ] || { echo "missing JDK 21 — set JAVA21_HOME"; exit 2; }
stack_require
ok "state in $STATE, this run in $RUN"

step "geode on $RELAY, and the reference coordinator"
stack_up
ok "coordinator $COORD"

step "Staircase at $STAIRCASE_COMMIT, patched for this stack"
SRC="$STATE/staircase"
if [ ! -d "$SRC/.git" ]; then
    git clone -q "${STAIRCASE_SRC:-$STAIRCASE_REPO}" "$SRC" || { echo "could not clone Staircase"; exit 2; }
fi
git -C "$SRC" cat-file -e "$STAIRCASE_COMMIT^{commit}" 2>/dev/null || git -C "$SRC" fetch -q origin ||
    { echo "Staircase commit $STAIRCASE_COMMIT is not in $SRC"; exit 2; }
PATCH="$RUN/staircase.patch"
sed -e "s|@RELAY@|$RELAY|g" -e "s|@COORDINATOR@|$COORD|g" -e "s|@COORDINATOR_LABEL@|$LABEL|g" \
    "$HERE/patches/staircase.patch" >"$PATCH"
STAMP="$STAIRCASE_COMMIT $(openssl dgst -sha256 -r "$PATCH" | cut -c1-64)"
DIST="$SRC/app-web/build/dist/web"
if [ "$(cat "$STATE/build.stamp" 2>/dev/null)" = "$STAMP" ] && [ -f "$DIST/index.html" ]; then
    ok "reusing the build in $DIST"
else
    rm -f "$STATE/build.stamp"
    git -C "$SRC" checkout -q -f "$STAIRCASE_COMMIT" || { echo "could not check out $STAIRCASE_COMMIT"; exit 2; }
    git -C "$SRC" apply "$PATCH" || { echo "the lab patch does not apply to $STAIRCASE_COMMIT"; exit 1; }
    echo "   building (log $STATE/build.log)"
    (cd "$SRC" && JAVA_HOME="$JAVA21" ./gradlew --no-daemon -q :app-web:webDistribution >"$STATE/build.log" 2>&1) ||
        { echo "Staircase build failed"; tail -30 "$STATE/build.log"; exit 1; }
    [ -f "$DIST/index.html" ] || { echo "no $DIST/index.html after the build"; exit 1; }
    echo "$STAMP" >"$STATE/build.stamp"
    ok "built"
fi
grep -rqs "cordn.feeds.relay.tools" "$SRC/app-core/src/commonMain/kotlin/tools/relay/staircase/app/AppEnvironment.kt" &&
    bad "the patched sources still name a public coordinator"

step "Playwright"
PW="${PLAYWRIGHT_DIR:-$STATE/playwright}"
if [ ! -f "$PW/node_modules/playwright/package.json" ]; then
    mkdir -p "$PW"
    [ -f "$PW/package.json" ] || echo '{"private":true}' >"$PW/package.json"
    (cd "$PW" && npm install -s --no-audit --no-fund playwright@1 >"$STATE/npm.log" 2>&1) ||
        { echo "npm install playwright failed"; exit 2; }
fi
export PLAYWRIGHT_BROWSERS_PATH="${PLAYWRIGHT_BROWSERS_PATH:-$PW/ms-playwright}"
(cd "$PW" && npx -y playwright install chromium >>"$STATE/npm.log" 2>&1) || { echo "playwright install chromium failed"; exit 2; }
ok "playwright in $PW"

step "serve Staircase on http://127.0.0.1:$HTTP_PORT, two browsers on it"
ORIGIN="http://127.0.0.1:$HTTP_PORT"
python3 -I -m http.server "$HTTP_PORT" --bind 127.0.0.1 -d "$DIST" >"$RUN/http.log" 2>&1 &
PIDS+=($!)
NET="$RUN/net.log"
: >"$NET"
for who in SC1 SC2; do
    port=$SC1_CONTROL
    [ "$who" = SC2 ] && port=$SC2_CONTROL
    node "$HERE/staircase-driver.mjs" --who "$who" --control "$port" --origin "$ORIGIN" \
        --profile "$RUN/profile-$who" --log "$NET" --shots "$RUN/shots" --playwright "$PW" \
        >"$RUN/driver-$who.log" 2>&1 &
    PIDS+=($!)
done
for who in SC1 SC2; do
    for _ in $(seq 60); do sc "$who" texts 2>/dev/null && break; sleep 1; done
done
sc SC1 texts && sc SC2 texts && ok "both drivers answer" || { bad "a driver never answered"; exit 1; }

step "amy: an account on the local relay"
mkdir -p "$RUN/amy"
amy create --name "Interop Amy" --json >/dev/null
AMY_PK=$(amy whoami --json | field "['hex']")
AMY_NPUB=$(amy whoami --json | field "['npub']")
amy cordn coordinator add --coordinator "$COORD" --relay "$RELAY" --label "$LABEL" --json >/dev/null
[ -n "$(amy cordn keypackage publish --json | field "['published'][0]['kp_ref']")" ] && ok "amy $AMY_PK has a key package" ||
    bad "amy published no key package"

# onboard WHO PASSPHRASE NAME — a new Staircase account, its key backup skipped.
onboard() {
    sc "$1" waitfor Skip 60000 && sc "$1" click Skip &&
        sc "$1" click "Create my account" &&
        sc "$1" field 0 && sc "$1" type "$2" &&
        sc "$1" field 1 && sc "$1" type "$2" &&
        sc "$1" click "Create my identity" &&
        sc_wait "$1" "Let's go" && sc "$1" click "Let's go" &&
        sc "$1" field 0 && sc "$1" type "$3" &&
        sc "$1" click Continue &&
        sc_wait "$1" Skip && sc "$1" click Skip &&
        sc_wait "$1" "Skip and finish" && sc "$1" click "Skip and finish" &&
        sc_wait "$1" "Save a copy of your key"
}

step "two Staircase accounts"
onboard SC1 "sc1-local-passphrase" "Staircase One" && ok "SC1 onboarded" || { bad "SC1 onboarding"; sc_shot SC1 onboarding; exit 1; }
onboard SC2 "sc2-local-passphrase" "Staircase Two" && ok "SC2 onboarded" || { bad "SC2 onboarding"; sc_shot SC2 onboarding; exit 1; }

# start_group NAME — SC1 makes a group and invites amy.
start_group() {
    sc SC1 click "New chat" 2>/dev/null || sc SC1 click "Start a group" || return 1
    sc SC1 click "Create a group" 2>/dev/null || true
    sc SC1 click "Got it" 2>/dev/null || true
    sc_wait SC1 "Create group" && sc SC1 field 0 && sc SC1 type "$1" || return 1
    sc SC1 click "Add people" 2>/dev/null || sc SC1 field 4 || return 1
    sc SC1 type "$AMY_NPUB" &&
        sc_wait SC1 "Can be invited" &&
        sc SC1 click "Create group" &&
        sc_wait SC1 "came in"
}

step "1. Staircase invites amy; both talk"
start_group "SC group one" && ok "SC1 made SC group one with amy in it" || { bad "SC1 could not make the group"; sc_shot SC1 group-one; }
G1=""
for _ in $(seq 20); do
    G1=$(amy cordn welcomes --json | python3 -c 'import json,sys; p=[w for w in json.load(sys.stdin).get("pending",[]) if w.get("name")=="SC group one"]; print(p[0]["gid"] if p else "")')
    [ -n "$G1" ] && break
    sleep 2
done
[ -n "$G1" ] && ok "amy sees the invitation, named, gid $G1" || bad "amy never saw the Welcome"
[ "$(amy cordn join --all --json | field "['joined']")" = "[\"$G1\"]" ] && ok "amy joined" || bad "amy could not join"
SC1_PK=$(amy cordn group info --gid "$G1" --json | python3 -c "import json,sys; d=json.load(sys.stdin); print([k for k in d.get('confirmed',{}) if k!='$AMY_PK'][0])")
amy cordn send --gid "$G1" --text "hello from amy" --json >/dev/null
sc_wait SC1 "hello from amy" && ok "SC1 read amy's message" || bad "SC1 never showed amy's message"
sc SC1 field -1 && sc SC1 type "hello from staircase" && sc SC1 key Enter
amy_until "r['t']=='msg' and r.get('content')=='hello from staircase' and r.get('sender')=='$SC1_PK'" &&
    ok "amy read SC1's message, sender $SC1_PK" || bad "amy never read SC1's message"

step "2. identity proof, group Staircase made"
CONF=$(amy cordn group info --gid "$G1" --json | field "['confirmed']")
echo "   amy: confirmed $CONF"
echo "$CONF" | python3 -c 'import json,sys; d=json.load(sys.stdin); sys.exit(0 if d and all(d.values()) and len(d)==2 else 1)' &&
    ok "amy confirmed both members' keys" || bad "amy did not confirm every key: $CONF"
if sc SC1 click "Group info" && sc_wait SC1 "More actions for Interop Amy"; then
    sc_texts SC1 >"$RUN/sc1-info.txt"
    grep -qi "key not confirmed" "$RUN/sc1-info.txt" && bad "Staircase shows amy's key as not confirmed" ||
        ok "Staircase lists amy with her key confirmed"
else
    bad "SC1 shows no member list with amy in it"
fi

step "3. links with ?m=, from Staircase"
if sc SC1 click "Share link" && sc SC1 click "Copy link"; then
    LINK=$(curl -sS --noproxy '*' --data-binary '{"action":"clipread"}' "http://127.0.0.1:$SC1_CONTROL/act" | field "['value']")
    echo "   $LINK"
    case "$LINK" in *"?m="*) ok "the link carries ?m=" ;; *) bad "no ?m= in Staircase's link" ;; esac
    DEC=$(amy cordn ref decode "$LINK" --json)
    echo "   amy: $DEC"
    [ "$(echo "$DEC" | field "['gid']")" = "$G1" ] && ok "amy decodes the gid" || bad "amy decoded another gid"
    [ "$(echo "$DEC" | field "['name']")" = "SC group one" ] && ok "amy reads the name out of ?m=" || bad "amy read no name"
    [ "$(echo "$DEC" | field "['coordinator']")" = "$COORD" ] && ok "and the coordinator" || bad "wrong coordinator"
    sc SC1 click "Copy code"
    CODE=$(curl -sS --noproxy '*' --data-binary '{"action":"clipread"}' "http://127.0.0.1:$SC1_CONTROL/act" | field "['value']")
    [ "$(amy cordn ref decode "$CODE" --json | field "['name']")" = "SC group one" ] && ok "and out of the bare code" ||
        bad "amy could not decode the code $CODE"
    sc SC1 key Escape
else
    bad "SC1 has no share link"
    sc_shot SC1 share
fi

step "4. polls"
sc SC1 chat "SC group one"
P1=$(amy cordn send --gid "$G1" --kind 1068 --text "amy poll: north or south?" \
    --tags '[["option","0","north"],["option","1","south"],["polltype","singlechoice"],["alt","Poll: amy poll: north or south?"]]' --json | field "['id']")
sc_wait SC1 "amy poll: north or south?" && ok "SC1 shows amy's poll" || bad "SC1 never showed amy's poll"
sc SC1 click north
amy_until "r['t']=='msg' and r.get('kind')==1018 and any(t[:2]==['e','$P1'] for t in r.get('tags',[])) and ['response','0'] in r.get('tags',[])" &&
    ok "amy read SC1's vote for north" || bad "amy never read SC1's vote"
sc SC1 click Attach && sc SC1 click Poll && sc_wait SC1 "New poll" &&
    sc SC1 field 0 && sc SC1 type "sc poll: tea or coffee?" &&
    sc SC1 field 1 && sc SC1 type "tea" &&
    sc SC1 field 2 && sc SC1 type "coffee" &&
    sc SC1 click "Create poll" || bad "SC1 could not make a poll"
amy_until "r['t']=='msg' and r.get('kind')==1068 and r.get('content')=='sc poll: tea or coffee?'" &&
    ok "amy read SC1's poll" || bad "amy never read SC1's poll"
P2=$(seen_get "r['t']=='msg' and r.get('kind')==1068 and r.get('content')=='sc poll: tea or coffee?'" "r['id']")
seen "r['t']=='msg' and r.get('id')=='$P2' and ['option','1','coffee'] in r.get('tags',[])" && ok "with its options" || bad "the poll has no options amy reads"
amy cordn send --gid "$G1" --kind 1018 --text "" \
    --tags "[[\"e\",\"$P2\"],[\"p\",\"$SC1_PK\"],[\"k\",\"1068\"],[\"response\",\"1\"]]" --json >/dev/null
sc_wait SC1 "1 vote · vote to see the results" && ok "SC1 counts amy's vote" || bad "SC1 never counted amy's vote"

step "5. Staircase makes amy an admin"
sc SC1 click "Group info" && sc SC1 click "More actions for Interop Amy" && sc SC1 click "Make admin" &&
    sc_wait SC1 "Made admin" && ok "SC1 made amy an admin" || { bad "SC1 could not make amy an admin"; sc_shot SC1 admin; }
amy_until "r['t']=='epoch' and r.get('gid')=='$G1' and r.get('committer')=='$SC1_PK'" &&
    ok "amy read the Commit, committed by SC1" || bad "amy never read the admin Commit by its committer"
amy cordn group info --gid "$G1" --json | field "['admins']" | grep -q "$AMY_PK" && ok "amy is in the admin list" ||
    bad "amy is not an admin"

step "3b/2b. Staircase joins with amy's code; amy, an admin, lets it in"
CODE_AMY=$(amy cordn group info --gid "$G1" --json | field "['share_code']")
echo "   $CODE_AMY"
case "$CODE_AMY" in *"?m="*) ok "amy's code carries ?m=" ;; *) bad "no ?m= in amy's code" ;; esac
sc SC2 click "Join with a link or code" && sc SC2 field 0 && sc SC2 type "$CODE_AMY" &&
    sc_wait SC2 "Request to join" && sc_texts SC2 >"$RUN/sc2-preview.txt"
grep -qx "SC group one" "$RUN/sc2-preview.txt" && ok "SC2 reads the name out of amy's code before joining" ||
    bad "SC2 shows no name for amy's code"
sc SC2 click "Request to join"
SC2_PK=""
for _ in $(seq 20); do
    SC2_PK=$(amy cordn requests list --json | python3 -c "import json,sys; r=[x for x in json.load(sys.stdin).get('requests',[]) if x.get('gid')=='$G1']; print(r[0]['pubkey'] if r else '')")
    [ -n "$SC2_PK" ] && break
    sleep 2
done
[ -n "$SC2_PK" ] && ok "amy sees SC2's request ($SC2_PK)" || bad "amy never saw SC2's request"
[ "$(amy cordn requests accept --all --json | field "['accepted']")" = "true" ] && ok "amy let SC2 in" || bad "amy could not answer the request"
amy cordn send --gid "$G1" --text "welcome sc2" --json >/dev/null
# The list shows the request as "Waiting for an admin" until the Welcome is in; then the
# preview turns into amy's message.
sc_wait SC2 "Interop Amy: welcome sc2" 90000 && sc SC2 chat "SC group one" && sc_wait SC2 "welcome sc2" &&
    ok "SC2 joined and read amy" || { bad "SC2 never read amy's message"; sc_shot SC2 joined; }
if sc SC2 click "Group info" && sc_wait SC2 "More actions for Interop Amy" && sc_wait SC2 "More actions for Staircase One"; then
    sc_texts SC2 >"$RUN/sc2-info.txt"
    grep -qi "key not confirmed" "$RUN/sc2-info.txt" && bad "SC2 shows a key as not confirmed" ||
        ok "SC2, admitted by amy, confirms every key"
else
    bad "SC2 shows no member list with amy and SC1 in it"
fi
amy cordn group info --gid "$G1" --json | field "['confirmed']" |
    python3 -c "import json,sys; d=json.load(sys.stdin); sys.exit(0 if d.get('$SC2_PK') and all(d.values()) else 1)" &&
    ok "amy confirms SC2's key" || bad "amy did not confirm SC2's key"

step "6. Staircase forwards amy's message into a second group"
amy cordn keypackage publish --json >/dev/null
sc SC1 chat "SC group one"
start_group "SC group two" && ok "SC1 made SC group two with amy in it" || { bad "SC1 could not make group two"; sc_shot SC1 group-two; }
G2=""
for _ in $(seq 20); do
    G2=$(amy cordn welcomes --json | python3 -c 'import json,sys; p=[w for w in json.load(sys.stdin).get("pending",[]) if w.get("name")=="SC group two"]; print(p[0]["gid"] if p else "")')
    [ -n "$G2" ] && break
    sleep 2
done
amy cordn join --all --json >/dev/null
[ -n "$G2" ] && ok "amy joined group two, $G2" || bad "amy never saw group two"
sc SC1 chat "SC group one" && sc_wait SC1 "hello from amy" && sc SC1 menu "hello from amy" &&
    sc SC1 click "Forward…" && sc SC1 click "SC group two" 1 && sc SC1 click "Send to SC group two" ||
    { bad "SC1 could not forward"; sc_shot SC1 forward; }
amy_until "r['t']=='msg' and r.get('gid')=='$G2' and r.get('content')=='hello from amy' and r.get('sender')=='$SC1_PK'" &&
    ok "amy read the forward in group two, from SC1" || bad "amy never read the forwarded message"

step "7. amy forgets group two with a goodbye"
FORGOT=$(amy cordn group forget --gid "$G2" --goodbye "bye from amy" --json)
echo "   $FORGOT"
[ "$(echo "$FORGOT" | field "['forgotten']")" = "true" ] && ok "forgotten" || bad "forget failed"
amy cordn group list --json | grep -q "$G2" && bad "amy still lists group two" || ok "amy no longer lists group two"
sc SC1 chat "SC group two" && sc_wait SC1 "bye from amy" && ok "SC1 shows the goodbye" || bad "SC1 never showed the goodbye"
sc_texts SC1 | grep -q "2 members" && ok "and still counts amy as a member" || bad "SC1's member count changed"

step "8. live signals: online and typing (draft live-signals.md)"
# Only a coordinator whose tools/list names msg_post_live carries them (none published as of
# v0.6.4; CORDN_IMAGE can name one built from Cordn-msg/cordn's spec/live-signals branch, see
# live-signals.sh). Without one, both apps must say nothing and show nothing.
LIVE=$(amy cordn coordinator info --json | field "['live_signals']")
echo "   live_signals: $LIVE"
sc SC1 chat "SC group one"
amy cordn live --gid "$G1" --hold 16000 --json >"$RUN/live-hear.json" &
HEAR=$!
sleep 3
# SC1 types and does not send: Staircase's TypingSender starts on the person's own edit.
sc SC1 field -1 && sc SC1 type "typing, not sending"
sleep 4
sc_texts SC1 >"$RUN/sc1-live-typing.txt"
wait "$HEAR"
if [ "$LIVE" = true ]; then
    python3 -c "import json,sys; d=json.load(open(sys.argv[1])); sys.exit(0 if sys.argv[2] in d['typing_seen'] else 1)" "$RUN/live-hear.json" "$SC1_PK" &&
        ok "amy saw SC1 typing" || bad "amy never saw SC1 typing"
    python3 -c "import json,sys; d=json.load(open(sys.argv[1])); sys.exit(0 if sys.argv[2] in d['online_seen'] else 1)" "$RUN/live-hear.json" "$SC1_PK" &&
        ok "amy saw SC1 online" || bad "amy never saw SC1 online"
    amy cordn live --gid "$G1" --online --typing --hold 15000 --json >"$RUN/live-say.json" &
    SAY=$!
    sc_wait SC1 "Interop Amy is typing" 15000 && ok "SC1 shows amy typing" || { bad "SC1 never showed amy typing"; sc_shot SC1 live-typing; }
    sc_texts SC1 | grep -q "online" && ok "SC1's header counts amy online" || bad "SC1's header shows nobody online"
    wait "$SAY"
    sleep 3
    sc_texts SC1 | grep -q "Interop Amy is typing" && bad "SC1 still shows amy typing after amy stopped" || ok "amy's stop ended it on SC1"
else
    python3 -c "import json,sys; d=json.load(open(sys.argv[1])); sys.exit(0 if not d['typing_seen'] and not d['online_seen'] and not d['sent'] else 1)" "$RUN/live-hear.json" &&
        ok "no live signals here: amy heard nothing and posted nothing" || bad "live signals on a coordinator that has none"
fi
sc SC1 key Escape 2>/dev/null || true

step "nothing left this machine"
BLOCKED=$(grep -c "blocked" "$NET" || true)
[ "$BLOCKED" = "0" ] && ok "no request or socket off loopback" || { bad "$BLOCKED blocked attempts:"; grep blocked "$NET" | head -10; }
grep -q "pageerror" "$NET" && echo "   note: page errors in $NET"
grep -qi "undecryptable" "$SEEN" && bad "amy could not open some messages: $(grep undecryptable "$SEEN" | head -3)"

echo
[ "$fail" = 0 ] && echo "staircase-interop: PASSED" || echo "staircase-interop: FAILED (state in $RUN, shots in $RUN/shots)"
exit "$fail"
