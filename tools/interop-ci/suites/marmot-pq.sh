# shellcheck shell=bash
# shellcheck disable=SC2034  # REF and VERSION are read by run-suite.sh, which sources this
#
# Marmot / MLS, post-quantum: tests 120-141 of apps/cli/tests/marmot/marmot-interop-headless.sh
# (the 0x0020 ciphersuite, the account key transfer of kind 478) against an MDK wn/wnd that
# runs 0x0020 by default (#4310) and the harness's one local patch
# (apps/cli/tests/marmot/patches/mdk-wn-ciphersuites-env.patch), which lets wn/wnd read
# WN_SUPPORTED_CIPHERSUITES and WN_REINIT_AUTO_UPGRADE. Sourced by tools/interop-ci/run-suite.sh.
#
# pinned  MDK master on 2026-12-18 (073d7a32), past v0.24.0, the first release with PQ on by default
#         (#4310).
#         The patch has to be redone when it stops applying, so this does not follow setup.sh's
#         MDK_PIN (v0.23.0, classical only).
# latest  not offered: the patch does not track MDK's default branch.
MDK_URL="https://github.com/marmot-protocol/mdk.git"
MDK_DIR="$SUITE_CACHE/mdk"
MDK_PQ_PIN="073d7a32d339da9728af47c6c1059fd097a41af0"
WN_PQ_PATCH="$REPO_ROOT/apps/cli/tests/marmot/patches/mdk-wn-ciphersuites-env.patch"

suite_resolve() {
  [[ "$1" == pinned ]] || return 1
  REF="$MDK_PQ_PIN"
  local tag; tag=$(git_tag_of "$MDK_URL" "$REF" | grep -E '^v[0-9]' | tail -n1)
  VERSION="${tag:-${REF:0:9}}+pq"
  return 0
}

# The same Odin step as suites/marmot.sh: MDK's own install-odin.sh, per script version.
install_odin() {
  local script="$MDK_DIR/scripts/install-odin.sh"
  [[ -f "$script" ]] || return 0
  local dir
  dir="$SUITE_CACHE/odin/$(sha256sum "$script" | cut -c1-16)"
  if [[ ! -x "$dir/odin" ]]; then
    echo "installing Odin with MDK's scripts/install-odin.sh into $dir"
    rm -rf "$dir"
    bash "$script" "$dir" || return 1
  fi
  export ODIN="$dir/odin"
  "$ODIN" version
}

suite_prepare() {
  git_checkout "$MDK_URL" "$MDK_DIR" "$REF" || return 1
  if ! git -C "$MDK_DIR" apply --reverse --check "$WN_PQ_PATCH" 2>/dev/null; then
    git -C "$MDK_DIR" apply "$WN_PQ_PATCH" || { echo "the PQ patch does not apply to mdk $REF"; return 1; }
  fi
  local bin="$SUITE_CACHE/bin/$REF" rel="$MDK_DIR/target/release"
  if [[ ! -x "$bin/wn" || ! -x "$bin/wnd" ]]; then
    install_odin || return 1
    echo "building wn + wnd at $REF (PQ on by default)"
    ( cd "$MDK_DIR" && cargo build --release -p wn-cli --bin wn --bin wnd ) || return 1
    rm -rf "${SUITE_CACHE:?}/bin"
    mkdir -p "$bin" && cp "$rel/wn" "$rel/wnd" "$bin/"
  fi
  mkdir -p "$rel"
  cp "$bin/wn" "$bin/wnd" "$rel/"
  printf '%s+pq\n' "$REF" >"$rel/.harness-built-sha"
}

suite_run() {
  local tests
  tests=$(grep -ho '^test_1[2-4][0-9]_[a-z0-9_]*' \
    "$REPO_ROOT/apps/cli/tests/marmot/tests-pq-suite.sh" "$REPO_ROOT/apps/cli/tests/marmot/tests-pq-seed.sh" | tr '\n' ' ')
  MDK_PIN="$REF" WN_REPO="$MDK_DIR" \
    "$REPO_ROOT/apps/cli/tests/marmot/marmot-interop-headless.sh" --no-build --tests "$tests"
}
