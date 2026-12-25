# shellcheck shell=bash
# shellcheck disable=SC2034  # REF and VERSION are read by run-suite.sh, which sources this
#
# Concord: amy against Armada (apps/cli/tests/concord/armada-interop.sh).
# Sourced by tools/interop-ci/run-suite.sh.
#
# Armada is AGPL-3.0. It is fetched here as a separate program and run on its
# own: nothing of it is copied into this repository or any artifact. (The
# harness copies OUR two driver files into the scratch Armada checkout, not the
# other way round.)
#
# Its canonical repository is the ngit (NIP-34) one below; the GitLab mirror
# stopped updating in September 2026.
#
# pinned  ARMADA_PIN. Bump it after a run against `latest` stays green, and
#         write down what changed in the harness if it did not.
# latest  Armada's default branch.
ARMADA_URL="https://relay.ngit.dev/npub10qdp2fc9ta6vraczxrcs8prqnv69fru2k6s2dj48gqjcylulmtjsg9arpj/armada.git"
ARMADA_PIN="8895c645aa5e87dcf6a93c8bad98c5ac2644f3b8"   # 2026-12-18, late wraps replayed, who joined, DM pins as kind 9010
ARMADA_DIR_CI="$SUITE_CACHE/armada"
# quartz's ConcordAppEventVectorTest replays golden files Armada wrote; their "source" names the
# Armada commit. On the pinned channel that commit must be ARMADA_PIN, or the unit vectors and
# this live run test two different Armadas. QUARTZ_VECTORS=<armada.json> reads a local copy (a
# -PquartzDir build) instead of the file at the quartz version gradle/libs.versions.toml names.
QUARTZ_URL="https://github.com/vitorpamplona/quartz.git"
VECTOR_PATH="quartz/src/commonTest/resources/concord/app-events/armada.json"
VECTOR_COMMIT_FILE="$STATE_OUT/armada-vector-commit"

# vector_armada_commit — the Armada commit the vectors were generated from (8+ hex), or nothing.
vector_armada_commit() {
  local file="${QUARTZ_VECTORS:-}"
  if [[ -z "$file" ]]; then
    local v dir="$SUITE_CACHE/quartz-vectors"
    v=$(sed -n 's/^quartzKmp = "\(.*\)"/\1/p' "$REPO_ROOT/gradle/libs.versions.toml")
    [[ -n "$v" ]] || return 1
    rm -rf "$dir"
    git -c advice.detachedHead=false clone --quiet --depth 1 --filter=blob:none --sparse --branch "v$v" "$QUARTZ_URL" "$dir" || return 1
    git -C "$dir" sparse-checkout set --no-cone "/$VECTOR_PATH" || return 1
    file="$dir/$VECTOR_PATH"
  fi
  jq -r '.source // empty' "$file" | sed -n 's/^Armada \([0-9a-f]\{8,40\}\).*/\1/p'
}

suite_resolve() {
  if [[ "$1" == pinned ]]; then REF="$ARMADA_PIN"; else REF=$(git_head "$ARMADA_URL"); fi
  [[ -n "$REF" ]] || return 1
  VERSION="${REF:0:8}"
  [[ "$1" == latest ]] && VERSION="main@${REF:0:8}"
  return 0
}

suite_prepare() {
  git_checkout "$ARMADA_URL" "$ARMADA_DIR_CI" "$REF" || return 1
  # node_modules is cached per commit; reinstall only when the lockfile moved.
  local lock_sum
  lock_sum=$(sha256sum "$ARMADA_DIR_CI/package-lock.json" | cut -d' ' -f1)
  if [[ ! -d "$ARMADA_DIR_CI/node_modules/vitest" || "$(cat "$ARMADA_DIR_CI/node_modules/.lock-sum" 2>/dev/null)" != "$lock_sum" ]]; then
    ( cd "$ARMADA_DIR_CI" && npm ci --no-audit --no-fund ) || return 1
    printf '%s\n' "$lock_sum" >"$ARMADA_DIR_CI/node_modules/.lock-sum"
  fi
  # Read here, where the network is: the run itself is isolated.
  vector_armada_commit >"$VECTOR_COMMIT_FILE" 2>/dev/null || : >"$VECTOR_COMMIT_FILE"
}

suite_run() {
  # 192.0.2.2 is on the namespace's lo (suites.json `addresses`): Direct Invites
  # resolve the recipient's relay lists, and amy never dials a loopback relay
  # named in someone else's list.
  local expect=""
  [[ "$CHANNEL" == pinned ]] && expect="$ARMADA_PIN"
  ARMADA_DIR="$ARMADA_DIR_CI" STATE_DIR="$STATE_OUT/state" RELAY_IP="${RELAY_IP:-192.0.2.2}" \
    ARMADA_EXPECT_VECTORS="$expect" ARMADA_VECTOR_COMMIT="$(cat "$VECTOR_COMMIT_FILE" 2>/dev/null)" \
    "$REPO_ROOT/apps/cli/tests/concord/armada-interop.sh"
}
