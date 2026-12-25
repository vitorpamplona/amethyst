#!/usr/bin/env bash
#
# Build the Arti JNI shim for the desktop app, for the machine this runs on, and stage it in
# the desktop's per-platform resources:
#
#   apps/desktopApp/src/jvmMain/appResources/<os>-<arch>/<library>
#
#   linux-x64      libarti_android.so      (x86_64-unknown-linux-gnu)
#   linux-arm64    libarti_android.so      (aarch64-unknown-linux-gnu)
#   macos-arm64    libarti_android.dylib   (aarch64-apple-darwin)
#   windows-x64    arti_android.dll        (x86_64-pc-windows-msvc, from Git Bash)
#   windows-arm64  arti_android.dll        (aarch64-pc-windows-msvc, from Git Bash)
#
# Compose packages <os>-<arch>/ into that platform's app only, and `ArtiNative` loads the file
# from there (core/commons/src/jvmMain/.../ui/tor/ArtiLibrary.jvm.kt). Same wrapper crate, lib.rs and
# Cargo.lock as the Android build (build-arti.sh): only the cargo target differs. The library
# keeps the Android name (`arti_android`) because the JNI symbols it exports are the same.
#
# The linux-x64 library is also the one Android's JVM unit tests load
# (TorArtiNativeIntegrationTest; apps/amethyst/build.gradle.kts points java.library.path at it).
#
# Each library is built natively on its own OS (Rust cross-compiles, but the C code inside it —
# ring, sqlite, zstd — then takes the cross compiler's bytes). .github/workflows/
# build-arti-desktop.yml runs this on one runner per platform and uploads the results.
#
# The C compiler and linker are inputs of the library as much as rustc is: they stamp their
# version into it and shape its code. So each one is pinned too (README.md, "Reproducible builds"):
#   Linux   the build runs in the container image LINUX_BUILD_IMAGE names, by digest; this script
#           starts it through Docker when it is not already running inside it. A hosted runner's
#           own gcc moves with every image update (13.3.0-6ubuntu2~24.04.1 -> .2 changed the
#           linux-arm64 library in 21 bytes).
#   macOS   the Xcode MACOS_XCODE_VERSION names (its clang, SDK and ld), as IOS_XCODE_VERSION does
#           for iOS; select it with DEVELOPER_DIR or xcode-select.
#   Windows the MSVC toolset WINDOWS_MSVC_TOOLSET names and the SDK WINDOWS_SDK_VERSION names, from
#           a Visual Studio developer shell opened with them (vcvarsall.bat <arch> <sdk>
#           -vcvars_ver=<toolset>, as the workflow does): a frozen side-by-side toolset, because
#           the default one is updated in place (14.52.37029 -> .37032 changed windows-x64 in 363
#           bytes). windows-arm64 also needs the LLVM release WINDOWS_ARM64_LLVM names first on
#           PATH: ring compiles its C code there with clang.
#
# Prerequisites: rustup (rust-toolchain.toml pins and installs the compiler), git, and a C
# compiler (Xcode's clang on macOS, MSVC Build Tools on Windows; ring also wants clang for
# aarch64-pc-windows-msvc). Linux needs only Docker: the pinned image brings the rest.
#
# Usage:
#   ./build-arti-desktop.sh                  # build for this host
#   ./build-arti-desktop.sh --check          # also compare with the committed library
#   ./build-arti-desktop.sh --linux          # from macOS: the Linux library for Docker's own
#                                            # architecture (linux-arm64 on Apple silicon)
#   ./build-arti-desktop.sh --any-toolchain  # build with this machine's own C toolchain; the
#                                            # library will not match the committed one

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

CHECK=false
LINUX=false
ANY_TOOLCHAIN=false
for arg in "$@"; do
    case "$arg" in
        --check) CHECK=true ;;
        --linux) LINUX=true ;;
        --any-toolchain) ANY_TOOLCHAIN=true ;;
        *) echo "Unknown option: $arg"; exit 1 ;;
    esac
done

# Linux builds happen inside the pinned image. Outside it, start it and run this script there,
# with the checkout mounted at /work: every path the build sees is then the same on every machine.
LINUX_IMAGE=$(tr -d '[:space:]' < "$SCRIPT_DIR/LINUX_BUILD_IMAGE")
if { [ "$(uname -s)" = "Linux" ] || [ "$LINUX" = true ]; } && [ "${ARTI_BUILD_IMAGE:-}" != "$LINUX_IMAGE" ] && [ "$ANY_TOOLCHAIN" = false ]; then
    if ! command -v docker >/dev/null 2>&1; then
        echo "✗ Linux builds run in the pinned image $LINUX_IMAGE (LINUX_BUILD_IMAGE), and there is no docker here." >&2
        echo "  Install Docker, or pass --any-toolchain to build with this machine's gcc anyway." >&2
        exit 1
    fi
    FORWARD=()
    [ "$CHECK" = true ] && FORWARD+=(--check)
    echo "Building inside $LINUX_IMAGE"
    exec docker run --rm \
        -v "$PROJECT_ROOT:/work" -w /work/tools/arti-build \
        -e "ARTI_BUILD_IMAGE=$LINUX_IMAGE" \
        "$LINUX_IMAGE" ./build-arti-desktop.sh ${FORWARD[@]+"${FORWARD[@]}"}
fi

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


# Rust host triple -> Compose resources folder and the file name the JVM looks for
# (System.mapLibraryName("arti_android")) next to the name cargo writes.
HOST_TARGET="$(rustc -vV | sed -n 's/^host: //p')"
case "$HOST_TARGET" in
    x86_64-unknown-linux-gnu) DEST_TAG="linux-x64";     BUILT="libarti_android.so";    LIB_FILE="libarti_android.so" ;;
    aarch64-unknown-linux-gnu) DEST_TAG="linux-arm64";  BUILT="libarti_android.so";    LIB_FILE="libarti_android.so" ;;
    aarch64-apple-darwin) DEST_TAG="macos-arm64";       BUILT="libarti_android.dylib"; LIB_FILE="libarti_android.dylib" ;;
    x86_64-apple-darwin) DEST_TAG="macos-x64";          BUILT="libarti_android.dylib"; LIB_FILE="libarti_android.dylib" ;;
    x86_64-pc-windows-msvc) DEST_TAG="windows-x64";     BUILT="arti_android.dll";      LIB_FILE="arti_android.dll" ;;
    aarch64-pc-windows-msvc) DEST_TAG="windows-arm64";  BUILT="arti_android.dll";      LIB_FILE="arti_android.dll" ;;
    *)
        echo "Unmapped host target $HOST_TARGET: add it to build-arti-desktop.sh"
        exit 1
        ;;
esac

# The pinned C toolchain (see the top of this file). --any-toolchain builds anyway, for a
# library nobody compares with the committed one.
toolchain_mismatch() {
    if [ "$ANY_TOOLCHAIN" = true ]; then
        echo "warning: $1; --any-toolchain, so building anyway: the library will not match the committed one" >&2
    else
        echo "✗ $1." >&2
        echo "  The C toolchain is an input of the library: another one gives other bytes. $2" >&2
        echo "  Or pass --any-toolchain to build with this one anyway." >&2
        exit 1
    fi
}
case "$HOST_TARGET" in
    *-apple-darwin)
        XCODE_PIN=$(tr -d '[:space:]' < "$SCRIPT_DIR/MACOS_XCODE_VERSION")
        XCODE_FOUND=$(xcodebuild -version 2>/dev/null | awk '/^Xcode/{v=$2} /^Build version/{b=$3} END{print v"("b")"}')
        [ "$XCODE_FOUND" = "$XCODE_PIN" ] ||
            toolchain_mismatch "Xcode $XCODE_FOUND, but MACOS_XCODE_VERSION pins $XCODE_PIN" \
                "Select it with DEVELOPER_DIR=/Applications/Xcode_<version>.app/Contents/Developer or xcode-select -s."
        echo "Xcode $XCODE_FOUND"
        ;;
    *-pc-windows-msvc)
        MSVC_PIN=$(tr -d '[:space:]' < "$SCRIPT_DIR/WINDOWS_MSVC_TOOLSET")
        SDK_PIN=$(tr -d '[:space:]' < "$SCRIPT_DIR/WINDOWS_SDK_VERSION")
        FIX="Open a developer shell with them: vcvarsall.bat <x64|arm64> $SDK_PIN -vcvars_ver=$MSVC_PIN."
        case "${VCToolsVersion:-none}" in
            "$MSVC_PIN" | "$MSVC_PIN".*) ;;
            *) toolchain_mismatch "MSVC toolset ${VCToolsVersion:-none (no developer shell)}, but WINDOWS_MSVC_TOOLSET pins $MSVC_PIN" "$FIX" ;;
        esac
        [ "${WindowsSDKVersion:-none}" = "$SDK_PIN\\" ] || [ "${WindowsSDKVersion:-none}" = "$SDK_PIN" ] ||
            toolchain_mismatch "Windows SDK ${WindowsSDKVersion:-none}, but WINDOWS_SDK_VERSION pins $SDK_PIN" "$FIX"
        echo "MSVC ${VCToolsVersion:-?}, Windows SDK ${WindowsSDKVersion:-?}"
        # In a developer shell rustc runs the first link.exe on PATH, and Git Bash puts its own
        # /usr/bin/link (coreutils) there first. Name the pinned toolset's linker instead.
        if [ -n "${VCToolsInstallDir:-}" ]; then
            case "$HOST_TARGET" in
                x86_64-*) MSVC_BIN="bin\\Hostx64\\x64" ;;
                aarch64-*) MSVC_BIN="bin\\Hostarm64\\arm64" ;;
            esac
            MSVC_LINK="${VCToolsInstallDir%\\}\\$MSVC_BIN\\link.exe"
            [ -f "$(cygpath -u "$MSVC_LINK")" ] || toolchain_mismatch "no linker at $MSVC_LINK" "$FIX"
            TRIPLE_VAR=$(echo "$HOST_TARGET" | tr 'a-z-' 'A-Z_')
            export "CARGO_TARGET_${TRIPLE_VAR}_LINKER=$MSVC_LINK"
            echo "linker $MSVC_LINK"
        fi
        if [ "$HOST_TARGET" = aarch64-pc-windows-msvc ]; then
            LLVM_PIN=$(awk '{sub(/^llvmorg-/, "", $1); print $1}' "$SCRIPT_DIR/WINDOWS_ARM64_LLVM")
            LLVM_FOUND=$(clang --version 2>/dev/null | sed -n 's/.*clang version \([0-9.]*\).*/\1/p' | head -1)
            [ "$LLVM_FOUND" = "$LLVM_PIN" ] ||
                toolchain_mismatch "clang ${LLVM_FOUND:-not found}, but WINDOWS_ARM64_LLVM pins $LLVM_PIN" \
                    "Put that LLVM release's bin first on PATH."
            echo "clang $LLVM_FOUND ($(command -v clang))"
        fi
        ;;
    *-linux-gnu)
        [ "${ARTI_BUILD_IMAGE:-}" = "$LINUX_IMAGE" ] || toolchain_mismatch "not inside $LINUX_IMAGE" "Run this script without --any-toolchain: it starts the image."
        echo "$(gcc --version | head -1)"
        ;;
esac

# macOS has shasum but not always sha256sum.
sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }

COMMITTED="$PROJECT_ROOT/apps/desktopApp/src/jvmMain/appResources/$DEST_TAG/$LIB_FILE"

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
