# shellcheck shell=bash
# shellcheck disable=SC2034  # REF and VERSION are read by run-suite.sh, which sources this
#
# Cashu mints: amy's NIP-60 wallet against Nutshell (current and pre-0.19) and cdk-mintd,
# each on its fake Lightning backend (apps/cli/tests/cashu/cashu-mints-headless.sh). Sourced by
# tools/interop-ci/run-suite.sh.
#
# Nutshell is MIT, cdk is MIT OR Apache-2.0. The mints are processes on loopback, so the
# run happens in a network namespace (`isolation: netns`).
#
# pinned only: the versions are pinned in apps/cli/tests/cashu/setup-mints.sh, and REF is that
# script's hash, so changing a version rebuilds the cache.
SETUP="$REPO_ROOT/apps/cli/tests/cashu/setup-mints.sh"

suite_resolve() {
  [[ "$1" == pinned ]] || return 1
  REF="$(sha256sum "$SETUP" | cut -c1-12)"
  VERSION="$(sed -n 's/^\(NUTSHELL_VERSION\|OLD_NUTSHELL_VERSION\|CDK_VERSION\)=//p' "$SETUP" | paste -sd ' ')"
  VERSION="nutshell/cdk $VERSION"
  return 0
}

suite_prepare() {
  "$SETUP" "$SUITE_CACHE/bin" >"$SUITE_CACHE/harness-flags.txt" || return 1
}

suite_run() {
  local flags
  read -r -a flags <"$SUITE_CACHE/harness-flags.txt"
  "$REPO_ROOT/apps/cli/tests/cashu/cashu-mints-headless.sh" --no-build "${flags[@]}"
}
