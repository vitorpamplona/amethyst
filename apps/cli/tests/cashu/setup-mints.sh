#!/usr/bin/env bash
#
# setup-mints.sh — install the mints cashu-mints-headless.sh runs against, under DEST:
#
#   DEST/nutshell-0.21.0/bin/mint   Nutshell 0.21.0 (PyPI `cashu`), the current release
#   DEST/nutshell-0.18.2/bin/mint   Nutshell 0.18.2, the last one that answers a reused
#                                   output with 10002 instead of 11003
#   DEST/cdk-mintd-0.18.3/bin/cdk-mintd   cdk-mintd 0.18.3, fakewallet + sqlite only
#
# Then prints the harness flags for them. Each install is skipped when already there.
#
# Needs: Python 3.11 (python3.11, or uv to fetch one), cargo, protoc (cdk's build compiles
# its .proto files). Network: PyPI and crates.io.
#
# Nutshell 0.21 needs three workarounds outside the mint itself, none of which touch the
# FakeWallet path the harness uses:
#   - breez-sdk-spark, a dependency of its Spark backend only, has no build for every
#     platform and is imported eagerly: it gets a stub module.
#   - marshmallow 4 breaks the pinned environs, limits 4 drops a strategy the pinned
#     slowapi uses: both are held below 4.
#
# Usage: ./setup-mints.sh DEST
#
set -euo pipefail

DEST="${1:?usage: setup-mints.sh DEST}"
mkdir -p "$DEST"
DEST="$(cd -- "$DEST" && pwd)"

NUTSHELL_VERSION=0.21.0
OLD_NUTSHELL_VERSION=0.18.2
CDK_VERSION=0.18.3

python311() {
  if command -v python3.11 >/dev/null; then
    command -v python3.11
  elif command -v uv >/dev/null; then
    uv python install 3.11 >&2 && uv python find 3.11
  else
    echo "setup-mints: needs python3.11 or uv" >&2
    return 1
  fi
}

# install_nutshell VERSION DIR — a venv with that release and its dependencies.
install_nutshell() {
  local version="$1" dir="$2" py wheel_dir reqs
  [[ -x "$dir/bin/mint" ]] && return 0
  py="$(python311)"
  rm -rf "$dir"
  "$py" -m venv "$dir"
  wheel_dir="$(mktemp -d)"
  "$dir/bin/pip" download -q --no-deps "cashu==$version" -d "$wheel_dir"
  # The wheel's own requirements, without the Breez SDK (stubbed below).
  reqs="$wheel_dir/requirements.txt"
  unzip -p "$wheel_dir"/cashu-"$version"-*.whl "cashu-$version.dist-info/METADATA" \
    | sed -n 's/^Requires-Dist: //p' | grep -vi '^breez' \
    | sed -E 's/ \((.*)\)/\1/; s/;.*//' >"$reqs"
  "$dir/bin/pip" install -q -r "$reqs" "marshmallow<4" "limits<4"
  "$dir/bin/pip" install -q --no-deps "$wheel_dir"/cashu-"$version"-*.whl
  rm -rf "$wheel_dir"
  local site
  site="$("$dir/bin/python" -c 'import sysconfig; print(sysconfig.get_paths()["purelib"])')"
  if ! "$dir/bin/python" -c 'import breez_sdk_spark' 2>/dev/null; then
    cat >"$site/breez_sdk_spark.py" <<'EOF'
# Test-only stub, from apps/cli/tests/cashu/setup-mints.sh: Nutshell imports its Spark backend
# eagerly, and the Breez SDK has no build for every platform. The FakeWallet backend the
# interop harness uses never calls it.
class _Anything:
    def __init__(self, *args, **kwargs):
        pass

    def __getattr__(self, name):
        return _Anything


def __getattr__(name):
    return _Anything
EOF
  fi
  [[ -x "$dir/bin/mint" ]]
}

install_cdk() {
  local dir="$1"
  [[ -x "$dir/bin/cdk-mintd" ]] && return 0
  command -v protoc >/dev/null || { echo "setup-mints: cdk-mintd's build needs protoc" >&2; return 1; }
  cargo install cdk-mintd --version "$CDK_VERSION" --locked \
    --no-default-features --features fakewallet,sqlite --root "$dir"
}

install_nutshell "$NUTSHELL_VERSION" "$DEST/nutshell-$NUTSHELL_VERSION"
install_nutshell "$OLD_NUTSHELL_VERSION" "$DEST/nutshell-$OLD_NUTSHELL_VERSION"
install_cdk "$DEST/cdk-mintd-$CDK_VERSION"

printf -- '--nutshell %s --old-nutshell %s --cdk %s\n' \
  "$DEST/nutshell-$NUTSHELL_VERSION/bin" \
  "$DEST/nutshell-$OLD_NUTSHELL_VERSION/bin" \
  "$DEST/cdk-mintd-$CDK_VERSION/bin/cdk-mintd"
