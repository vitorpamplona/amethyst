#!/usr/bin/env bash
#
# Build the Arti JNI shim for the desktop app, for the machine this runs on, and stage it in
# the desktop's per-platform resources:
#
#   desktopApp/src/jvmMain/appResources/<os>-<arch>/<library>
#
#   linux-x64      libarti_android.so      (x86_64-unknown-linux-gnu)
#   linux-arm64    libarti_android.so      (aarch64-unknown-linux-gnu)
#   macos-arm64    libarti_android.dylib   (aarch64-apple-darwin)
#   windows-x64    arti_android.dll        (x86_64-pc-windows-msvc, from Git Bash)
#   windows-arm64  arti_android.dll        (aarch64-pc-windows-msvc, from Git Bash)
#
# Compose packages <os>-<arch>/ into that platform's app only, and `ArtiNative` loads the file
# from there (commons/src/jvmMain/.../ui/tor/ArtiLibrary.jvm.kt). Same wrapper crate, lib.rs and
# Cargo.lock as the Android build (build-arti.sh): only the cargo target differs. The library
# keeps the Android name (`arti_android`) because the JNI symbols it exports are the same.
#
# The linux-x64 library is also the one Android's JVM unit tests load
# (TorArtiNativeIntegrationTest; amethyst/build.gradle.kts points java.library.path at it).
#
# Each library is built natively on its own OS (Rust cross-compiles, but the C code inside it —
# ring, sqlite, zstd — then takes the cross compiler's bytes). .github/workflows/
# build-arti-desktop.yml runs this on one runner per platform and uploads the results.
#
# Prerequisites: rustup (rust-toolchain.toml pins and installs the compiler), git, and a C
# compiler (gcc on Linux, Xcode's clang on macOS, MSVC Build Tools on Windows; ring also wants
# clang for aarch64-pc-windows-msvc).
#
# Usage:
#   ./build-arti-desktop.sh            # build for this host
#   ./build-arti-desktop.sh --check    # build into a temp dir and compare with the committed one

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
ARTI_VERSION=$(tr -d '[:space:]' < "$SCRIPT_DIR/ARTI_VERSION")
# Same canonical build path as build-arti.sh (see its comment for why): the bytes only
# reproduce when the compile happens at this path.
ARTI_BUILD_ROOT="${ARTI_REPRO_DIR:-/tmp/amethyst-arti-build}"
ARTI_SOURCE_DIR="$ARTI_BUILD_ROOT/.arti-source"
WRAPPER_DIR="$ARTI_SOURCE_DIR/arti-android-wrapper"
# The oldest macOS the dylib runs on; rustc's own default for aarch64-apple-darwin, written
# down so a toolchain bump cannot move it.
export MACOSX_DEPLOYMENT_TARGET=11.0

# rustup picks the compiler from rust-toolchain.toml in the *current* directory, not from the
# --manifest-path: run from here, or cargo silently builds with whatever the default is.
cd "$SCRIPT_DIR"
PINNED_RUST=$(sed -n 's/^channel = "\(.*\)"/\1/p' rust-toolchain.toml)
rustup toolchain install "$PINNED_RUST" --profile minimal >/dev/null
FOUND_RUST=$(rustc --version | awk '{print $2}')
if [ "$FOUND_RUST" != "$PINNED_RUST" ]; then
    echo "rustc is $FOUND_RUST here, rust-toolchain.toml pins $PINNED_RUST: the library would not reproduce"
    exit 1
fi

CHECK=false
for arg in "$@"; do
    case "$arg" in
        --check) CHECK=true ;;
        *) echo "Unknown option: $arg"; exit 1 ;;
    esac
done

# Rust host triple -> Compose resources folder and the file name the JVM looks for
# (System.mapLibraryName("arti_android")) next to the name cargo writes.
HOST_TARGET="$(rustc -vV | sed -n 's/^host: //p')"
case "$HOST_TARGET" in
    x86_64-unknown-linux-gnu) DEST_TAG="linux-x64";     BUILT="libarti_android.so";    LIB="libarti_android.so" ;;
    aarch64-unknown-linux-gnu) DEST_TAG="linux-arm64";  BUILT="libarti_android.so";    LIB="libarti_android.so" ;;
    aarch64-apple-darwin) DEST_TAG="macos-arm64";       BUILT="libarti_android.dylib"; LIB="libarti_android.dylib" ;;
    x86_64-apple-darwin) DEST_TAG="macos-x64";          BUILT="libarti_android.dylib"; LIB="libarti_android.dylib" ;;
    x86_64-pc-windows-msvc) DEST_TAG="windows-x64";     BUILT="arti_android.dll";      LIB="arti_android.dll" ;;
    aarch64-pc-windows-msvc) DEST_TAG="windows-arm64";  BUILT="arti_android.dll";      LIB="arti_android.dll" ;;
    *)
        echo "Unmapped host target $HOST_TARGET: add it to build-arti-desktop.sh"
        exit 1
        ;;
esac

# macOS has shasum but not always sha256sum.
sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }

COMMITTED="$PROJECT_ROOT/desktopApp/src/jvmMain/appResources/$DEST_TAG/$LIB"

# The Arti source at the pinned tag (the wrapper builds against its crates, as on Android).
mkdir -p "$ARTI_BUILD_ROOT"
if [ ! -d "$ARTI_SOURCE_DIR" ]; then
    git clone --depth 1 --branch "$ARTI_VERSION" https://gitlab.torproject.org/tpo/core/arti.git "$ARTI_SOURCE_DIR"
else
    git -C "$ARTI_SOURCE_DIR" fetch --depth 1 origin tag "$ARTI_VERSION"
    git -C "$ARTI_SOURCE_DIR" checkout -q "$ARTI_VERSION"
fi

# The wrapper crate, exactly as build-arti.sh lays it out.
mkdir -p "$WRAPPER_DIR/src"
cp "$SCRIPT_DIR/Cargo.toml" "$WRAPPER_DIR/Cargo.toml"
cp "$SCRIPT_DIR"/src/*.rs "$WRAPPER_DIR/src/"
cp "$SCRIPT_DIR/Cargo.lock" "$WRAPPER_DIR/Cargo.lock"
cat >> "$WRAPPER_DIR/Cargo.toml" << 'PATCH'

[patch.crates-io]
arti-client = { path = "../crates/arti-client" }
tor-rtcompat = { path = "../crates/tor-rtcompat" }
PATCH

# Same deterministic build env as the Android path (path remapping, pinned epoch).
# shellcheck source=repro-env.sh
source "$SCRIPT_DIR/repro-env.sh"

# MSVC's linker stamps every DLL with the build time and a fresh debug GUID (the COFF header,
# the debug directory and its CodeView record), so two runs of the same source differ in ~28
# bytes. /Brepro derives both from the image's content instead. Here and not in repro-env.sh,
# whose bytes are an input of the iOS archives' source digest.
case "$HOST_TARGET" in
    *-pc-windows-msvc) export RUSTFLAGS="${RUSTFLAGS} -C link-arg=/Brepro" ;;
esac

echo "Building Arti $ARTI_VERSION shim for $HOST_TARGET"
# rust-toolchain.toml lists only the Android targets; the host's own std ships with the toolchain.
cargo build --release --locked \
    --manifest-path "$WRAPPER_DIR/Cargo.toml" \
    --target "$HOST_TARGET"

SRC="$WRAPPER_DIR/target/$HOST_TARGET/release/$BUILT"

if [ "$CHECK" = true ]; then
    if [ ! -f "$COMMITTED" ]; then
        echo "Nothing committed at $COMMITTED to compare with"
        exit 1
    fi
    if cmp -s "$SRC" "$COMMITTED"; then
        echo "MATCH: $COMMITTED is what this source builds ($(sha256 "$SRC"))"
        exit 0
    fi
    echo "MISMATCH: built $(sha256 "$SRC"), committed $(sha256 "$COMMITTED")"
    exit 1
fi

mkdir -p "$(dirname "$COMMITTED")"
cp "$SRC" "$COMMITTED"
echo "Built $COMMITTED ($(du -h "$COMMITTED" | cut -f1), sha256 $(sha256 "$COMMITTED"))"
