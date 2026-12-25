# Arti Build Tools (Android, iOS, Desktop)

Custom-built [Arti](https://gitlab.torproject.org/tpo/core/arti) (Tor in Rust) native libraries
for Amethyst on every platform: the JNI library in the Android APK and the desktop app (see
"Desktop"), the C ABI static libraries on iOS (see "iOS"). For Android this replaces the Guardian Project's `arti-mobile-ex` AAR with a minimal
JNI wrapper built directly from Arti source.

## Why custom build?

| | Guardian Project AAR | Custom build |
|---|---|---|
| **Size** | ~140MB | ~22MB for all four ABIs — 4-6MB in the APK a device installs |
| **16KB pages** | No | Yes on the 64-bit ABIs (rustc aligns them to 16 KiB) |
| **Stop/restart** | Broken (state file lock) | Works (TorClient persists, only SOCKS proxy stops) |
| **Version** | Behind | Pinned to latest (see [`ARTI_VERSION`](ARTI_VERSION)) |

## Quick start

Pre-built `.so` files should be committed to `apps/amethyst/src/main/jniLibs/`. You only need to
rebuild if you want to verify binaries, update the Arti version, or modify the JNI wrapper.

## Reproducible builds

The shipped `.so` is **built to be reproducible** so anyone — F-Droid, Zapstore,
or an independent auditor — can rebuild it from this tag and confirm the
committed binary wasn't tampered with. **Six** things have to be fixed:

| Source of non-determinism | Pinned by |
|---|---|
| `rustc` / cargo version | [`rust-toolchain.toml`](rust-toolchain.toml) (rustup auto-installs it) |
| **Android NDK revision** | [`ANDROID_NDK_VERSION`](ANDROID_NDK_VERSION); `build-arti.sh` refuses to build with any other revision |
| transitive dependency versions | committed [`Cargo.lock`](Cargo.lock); builds run `cargo --locked` |
| absolute paths *embedded* in the binary | `--remap-path-prefix` in [`repro-env.sh`](repro-env.sh) |
| codegen/link **ordering** keyed on the real build path | **canonical build path** (`build-arti.sh` builds in `/tmp/amethyst-arti-build`) |
| the build time and debug GUID MSVC's linker stamps into a Windows DLL | `/Brepro` in [`build-arti-desktop.sh`](build-arti-desktop.sh) |
| the desktop's C compiler and linker (gcc, Xcode, MSVC, the Windows SDK, clang) | [`LINUX_BUILD_IMAGE`](LINUX_BUILD_IMAGE), [`MACOS_XCODE_VERSION`](MACOS_XCODE_VERSION), [`WINDOWS_MSVC_TOOLSET`](WINDOWS_MSVC_TOOLSET), [`WINDOWS_SDK_VERSION`](WINDOWS_SDK_VERSION), [`WINDOWS_ARM64_LLVM`](WINDOWS_ARM64_LLVM); see "Desktop reproducibility" |

> **Why the NDK is pinned.** It is not just an SDK detail: the NDK supplies the
> clang that compiles Arti's C dependencies (`ring`, `zstd-sys`,
> `libsqlite3-sys`) and the `lld` that links the final `cdylib`, both of which
> stamp themselves into the binary's `.comment` section next to `rustc`'s own
> version. Swapping the NDK changes the bytes exactly like swapping `rustc`
> would. Before this was pinned the build picked the first directory matching
> `~/Android/Sdk/ndk/*/`, so the committed libraries were produced by r25b while
> this file told everyone to install r27 — two verifiers could both follow the
> README and get different, equally "correct" results. `build-arti.sh` now
> reads each candidate's `source.properties` and keeps looking until it finds
> the pinned revision, then re-checks the `.note.android.ident` stamp of every
> `.so` it produced.
>
> [`CARGO_NDK_VERSION`](CARGO_NDK_VERSION) records the `cargo-ndk` release the
> pinned output was verified with. `cargo-ndk` only wraps the NDK, so a mismatch
> is a warning rather than an error — but it is the next thing to check if your
> rebuild does not match.
>
> **The app build reads this pin too.** `apps/amethyst/build.gradle.kts` sets
> `ndkVersion` from `ANDROID_NDK_VERSION`, because AGP runs the NDK's
> `llvm-strip` over every native library it packages — the toolchain that strips
> a library is as much an APK input as the one that compiled it. Unset,
> `ndkVersion` follows AGP's own default (r28 on AGP 9.4.0) and moves with every
> AGP bump. So bumping this file changes what packagers need installed, not only
> what rebuilders need: bump it, rebuild the `.so`, and commit both.
>
> **`libarti_android.so` skips that strip step.** The release profile here
> already strips it — no `.symtab`, no `.debug_*` — so `llvm-strip
> --strip-unneeded` has nothing to remove and only rebuilds `.comment`, the
> section carrying the rustc/clang/lld stamps (273 bytes change on arm64-v8a).
> `packaging.jniLibs.keepDebugSymbols` in `apps/amethyst/build.gradle.kts` therefore
> excludes it, which costs no APK size and means the library inside a built APK
> is byte-identical to the one committed in `src/main/jniLibs/`: `unzip -p
> app.apk lib/arm64-v8a/libarti_android.so | sha256sum` can be checked straight
> against the file this script reproduces.

`repro-env.sh` (sourced by both build scripts) also sets `CARGO_INCREMENTAL=0`
and a fixed `SOURCE_DATE_EPOCH` derived from the Arti tag. The size-optimized
release profile in `Cargo.toml` (`lto`, `codegen-units = 1`, `strip`,
`panic = "abort"`) is itself deterministic for a fixed toolchain.

> **Why the canonical path matters.** Verified empirically: with the toolchain,
> lockfile, and path-remapping all in place, two builds at the **same** path are
> byte-for-byte identical, but two builds at **different** paths still differ —
> not in any embedded string (no path leaks into the binary) but in the *order*
> rustc lays out functions/data, which it derives from the real on-disk artifact
> paths. `--remap-path-prefix` only rewrites embedded strings, not that internal
> ordering. So `build-arti.sh` always compiles in a fixed location
> (`/tmp/amethyst-arti-build`, override with `ARTI_REPRO_DIR`); F-Droid and any
> verifier must use the **same** path to get matching bytes. This is the standard
> way Rust libraries are reproduced (F-Droid builds Rust at a fixed path too).

### Verify the committed binary reproduces

From `tools/arti-build/`, the helper builds twice from clean and diffs the output:

```bash
./verify-reproducible.sh            # all four shipped ABIs
./verify-reproducible.sh --release  # arm64-v8a only (faster)
./verify-reproducible.sh --target=armv7-linux-androideabi   # one ABI
```

It prints `✅ REPRODUCIBLE` when two clean builds produce identical bytes, then
reports whether that matches the committed `.so`. Both builds compile in the
canonical `/tmp/amethyst-arti-build`, so the result is independent of where the
repo is checked out.

## Prerequisites

1. **Rust toolchain** — the exact version is pinned in `rust-toolchain.toml`;
   rustup installs it automatically. You only need rustup itself:
   ```bash
   curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
   ```

2. **Android targets**
   ```bash
   rustup target add aarch64-linux-android x86_64-linux-android \
     armv7-linux-androideabi i686-linux-android
   ```
   One per ABI the APK is split for. They are also listed in
   `rust-toolchain.toml`, so a first invocation of the build scripts installs
   whatever is missing.

3. **cargo-ndk** — the release the pinned output was verified with:
   ```bash
   cargo install cargo-ndk --version "$(cat CARGO_NDK_VERSION)" --locked
   ```

4. **Android NDK** — the exact revision in [`ANDROID_NDK_VERSION`](ANDROID_NDK_VERSION)
   (currently **30.0.16248370**, r30). Any other revision is refused: it would
   produce a `.so` that does not match the committed one.
   ```bash
   # Via Android Studio: SDK Manager → SDK Tools → NDK (Side by side)
   # Or via command line:
   sdkmanager "ndk;$(cat ANDROID_NDK_VERSION)"
   ```
   `build-arti.sh` finds it automatically under `$ANDROID_HOME/ndk/`,
   `$ANDROID_SDK_ROOT/ndk/`, `~/Android/Sdk/ndk/`, `~/Library/Android/sdk/ndk/`
   or `/usr/local/lib/android/sdk/ndk/`. `ANDROID_NDK_HOME` and
   `ANDROID_NDK_ROOT` are tried first when set, but they are only hints: every
   candidate is checked against its own `source.properties`, and one at the
   wrong revision is reported and skipped rather than failing the build. CI
   images (GitHub runners among them) export both at a bundled NDK that is not
   ours.

## Building

```bash
cd tools/arti-build

# Build every shipped ABI (arm64-v8a, x86_64, armeabi-v7a, x86)
./build-arti.sh

# Build arm64-v8a only — a fast local loop, NOT enough to cut a release:
# the APK splits ship four ABIs and each one needs its own libarti_android.so
./build-arti.sh --release

# Build a single ABI without touching the other committed .so files
./build-arti.sh --target=armv7-linux-androideabi

# Print the jniLibs ABI dirs a given invocation would write, then exit
./build-arti.sh --print-abis --release      # -> arm64-v8a

# Clean rebuild from scratch
./build-arti.sh --clean
```

The script will:
1. Clone official Arti source from `gitlab.torproject.org`
2. Check out the version pinned in `ARTI_VERSION`
3. Copy the JNI wrapper into the source tree
4. Compile with `cargo-ndk` for each target architecture
5. Output `.so` files to `apps/amethyst/src/main/jniLibs/{arm64-v8a,x86_64,armeabi-v7a,x86}/`
6. Verify JNI symbols are exported correctly

## Output

```
apps/amethyst/src/main/jniLibs/
├── arm64-v8a/
│   └── libarti_android.so    (~5-6 MB)
├── x86_64/
│   └── libarti_android.so    (~6-7 MB, emulator support)
├── armeabi-v7a/
│   └── libarti_android.so    (~3-4 MB, 32-bit ARM devices)
└── x86/
    └── libarti_android.so    (~6 MB, 32-bit x86 images)
```

**One per ABI split, always.** `apps/amethyst/build.gradle.kts` splits the APK four
ways and `create-release.yml` publishes all four, so an ABI missing from this
tree ships an APK that is complete except for Arti: the dependencies' native
libraries are all there (secp256k1's JNI, for one, ships every ABI), the app
installs and runs, and Tor alone is dead for that install. `System.loadLibrary`
throws, `TorManager`'s status flow swallows the error, and Tor reports Off
forever. With the defaults (`TorType.INTERNAL`, DM relays and unknown relays
routed over Tor) those relays then dial a SOCKS port nothing listens on and
never connect — so the ABI loses its DMs too, not just Tor.

The ABI list therefore lives in three places that must agree: `splits.abi` in
`apps/amethyst/build.gradle.kts`, `targets` in `rust-toolchain.toml`, and `TARGETS`
in `build-arti.sh`. (`verify-reproducible.sh` has no copy of its own — it asks
`build-arti.sh --print-abis`, so it can never hash a different set than the one
it just rebuilt.) The `verifyNativeAbis` Gradle task, wired into `preBuild`, fails
the build when an ABI split is missing any committed native library
(`libarti_android.so`, `libzxingcpp_android.so`) **or** has one that is
not an ELF of that architecture — a truncated file or arm64's library copied
into `x86/` loads as nothing on device, exactly like a missing one, and unlike a
missing one it looks fine in `git status`.

## Verifying 16KB page alignment

Google Play requires 16KB page-aligned native libraries. Verify with:

```bash
readelf -l apps/amethyst/src/main/jniLibs/arm64-v8a/libarti_android.so | grep LOAD
```

The first LOAD segment alignment should be `0x4000` (16384 bytes). This comes
from rustc's Android target spec (`max-page-size=16384`), not from the NDK, so
it holds for every NDK revision we could build with.

The requirement is a 64-bit one — 16 KB pages exist only on 64-bit Android
devices — so it applies to `arm64-v8a` and `x86_64`. The 32-bit libraries
(`armeabi-v7a`, `x86`) link at the 4 KB alignment their targets specify
(`0x1000`), which is correct for them and not a regression to fix.

## Checking which toolchain built a `.so`

The shipped binaries say so themselves — useful when a rebuild does not match, or
when auditing a `.so` you did not build:

```bash
# NDK release name + build number (the last component of the pinned revision)
readelf -p .note.android.ident apps/amethyst/src/main/jniLibs/arm64-v8a/libarti_android.so

# clang / lld (from the NDK) and rustc versions
readelf -p .comment apps/amethyst/src/main/jniLibs/arm64-v8a/libarti_android.so
```

For the pinned toolchain the first command prints `r30` and build `16248370`.
The second prints the `rustc` version from `rust-toolchain.toml`, the NDK's
`clang` and `LLD`, and a second, different clang string that comes from the
prebuilt runtime objects the NDK links in — two clang lines there is normal.
`build-arti.sh` runs the first check itself after every build, using the NDK's
own `llvm-readelf` so it works the same on macOS.

## Directory structure

```
tools/arti-build/
├── README.md            # This file
├── ARTI_VERSION         # Pinned Arti git tag (e.g., arti-v2.6.0)
├── ANDROID_NDK_VERSION  # Pinned NDK revision — enforced by build-arti.sh (reproducibility)
├── CARGO_NDK_VERSION    # cargo-ndk release the pinned output was verified with
├── rust-toolchain.toml  # Pinned rustc version + Android targets (reproducibility)
├── Cargo.toml           # Rust dependencies and build profile
├── Cargo.lock           # Pinned transitive dependency versions (reproducibility)
├── repro-env.sh         # Deterministic build env (path remapping, epoch) — sourced by both scripts
├── build-arti.sh        # Build script (Android targets, shipped in APK)
├── build-arti-desktop.sh # Build script (this desktop host: the desktop app's library + JVM tests) — see "Desktop"
├── build-arti-ios.sh    # Build script (iOS static libraries, C ABI) — see "iOS"
├── IOS_XCODE_VERSION    # Pinned Xcode for the iOS archives (reproducibility)
├── verify-reproducible-ios.sh # Two clean iOS builds (one from elsewhere) + compare with the committed archives
├── verify-reproducible.sh # Builds twice + diffs to prove byte-for-byte reproducibility
├── include/
│   └── arti_ffi.h       # C header of the iOS ABI (hand-written, checked by build-arti-ios.sh)
├── out/                 # build-arti-ios.sh logs, git-ignored (the archives go to apps/iosApp/libs/arti)
└── src/
    ├── lib.rs           # JNI bridge (Rust → Kotlin)
    └── ffi.rs           # C ABI for iOS, only with `--features ffi`

# The Arti source is cloned into the canonical build path
# (/tmp/amethyst-arti-build/.arti-source), not under this dir — see
# "Reproducible builds" for why the build location is fixed.
```

## Updating Arti version

1. Check available versions:
   ```bash
   git ls-remote --tags https://gitlab.torproject.org/tpo/core/arti.git | grep 'arti-v' | tail -10
   ```

2. Update the version file:
   ```bash
   echo "arti-v1.10.0" > ARTI_VERSION
   ```

3. Update crate versions in `Cargo.toml` to match the new release.
   Check the crate versions at:
   ```
   https://gitlab.torproject.org/tpo/core/arti/-/raw/arti-v1.10.0/crates/arti-client/Cargo.toml
   ```

4. Regenerate the committed lockfile so the new versions are pinned (builds run
   `--locked` and will fail until this is refreshed):
   ```bash
   ./build-arti.sh --regen-lock     # re-resolves + rewrites ./Cargo.lock, no compile
   ```
   If you also bump the Rust toolchain, edit `channel` in `rust-toolchain.toml`.

5. Rebuild, then re-verify reproducibility (see "Reproducible builds" above) and
   commit the regenerated `.so` files **together with** `Cargo.lock` /
   `rust-toolchain.toml`:
   ```bash
   ./build-arti.sh --clean
   ```

6. Rebuild the iOS archives (`./build-arti-ios.sh`, on a Mac) and the five desktop libraries:
   push the change and commit the artifacts of the `build-arti-desktop` workflow run (see
   "Desktop"). Every platform ships the same Arti; a desktop package without its library fails
   to build (`verifyDesktopArti`).

## Architecture: JNI bridge

The Rust wrapper (`src/lib.rs`) exposes these JNI functions to Kotlin:

| JNI function | Kotlin | Purpose |
|---|---|---|
| `initialize(dataDir)` | `ArtiNative.initialize()` | Create TorClient, bootstrap Tor network |
| `startSocksProxy(port)` | `ArtiNative.startSocksProxy()` | Bind SOCKS5 listener on localhost |
| `stopSocksProxy()` | `ArtiNative.stopSocksProxy()` | Abort listener, release port |
| `getVersion()` | `ArtiNative.getVersion()` | Return Arti version string |
| `setLogCallback(cb)` | `ArtiNative.setLogCallback()` | Register log callback; also installs the tracing forwarder below |
| `setStatusCallback(cb)` | `ArtiNative.setStatusCallback()` | Push every bootstrap status change, `onBootstrapStatus(permille, ready)` |
| `isBootstrapped()` / `bootstrapProgressPermille()` | same names | Live readiness and progress, read when a push (or the 5 s backup timer) wakes `TorService` |
| `rotateCircuits()` | `ArtiNative.rotateCircuits()` | New streams on fresh circuits and exits; client, guards and consensus stay |
| `setDormant(1/0)` | `ArtiNative.setDormant()` | Arti's soft dormancy: background work sleeps until the next stream |
| `destroy()` | `ArtiNative.destroy()` | Drop the client (self-heal resets) |

### Key design decisions

- **TorClient is created once** via `initialize()` and persists for the app's lifetime.
  Its state file lock is tied to the object's lifetime and released only on GC/process exit.
- **`stopSocksProxy()` only stops the TCP listener** — it does NOT destroy the TorClient.
  This allows clean stop/start cycles without state file lock conflicts.
- **SOCKS5 is implemented in Rust** using `tokio::net::TcpListener`, not delegated to Arti's
  built-in proxy. This gives us full control over the listener lifecycle.
- **The SOCKS5 handshake is read field by field** (`read_exact`, RFC 1928), with a 30 s
  deadline, so a request split across segments parses and a silent peer cannot hold a handler
  forever. Forwarding runs until either side ends, then shuts the other down cleanly (FIN to
  the app, END to the exit) after flushing what was read. Tor has no half-close, so waiting on
  the other direction would only keep the handler and the dead stream around. Restarting or
  stopping the listener waits for the old socket to close, so a restart keeps its port.
- **Connect failures still log one line each**, because Kotlin parses them:
  `Failed to connect through Tor to HOST:PORT: kind=KIND socks_reply=0xNN` (`TorFailureLedger`),
  plus ` AllGuardsDown` when the error says so (`TorService`'s guard detector). Only the long Debug
  dump of the error is thinned to one every 10 s, and handler errors (resets mid-stream) to one line
  per 10 s with a count.
- **Circuit rotation** keeps a second handle, `isolated_client()` of the client, that every new
  SOCKS stream connects through. `rotateCircuits()` replaces it, so new streams never share a
  circuit with the old ones: fresh exits without a re-bootstrap (`TorManager.onTorCircuitsDead`
  tries this first, and resets the client only if circuits are still dead after it).
- **Dormancy** is Arti's `DormantMode::Soft`: directory refreshes, guard probes and channel padding
  stop until a stream wakes the client. `TorService.stop()` sets it (no listener, nothing can use
  Tor); `TorManager` sets it while Tor is bootstrapped and `torRelayDemand` (Tor-routed relays
  connected or wanted, a background keep-alive) has been false for two minutes. A stream wakes
  Arti for good without telling us, so `TorManager` asks again every two minutes while idle.
- **Arti's own warnings reach the log.** A `tracing` subscriber forwards WARN and ERROR events as
  `WARN [target] message key=value`, at most one line per callsite per 10 s and 30 a minute, with
  a count of the ones held back. Nothing below WARN is recorded.

## Desktop: the same JNI library, per OS

The desktop app (`desktopApp`) runs the same crate, `lib.rs`, `Cargo.lock`, toolchain and Arti
clone as Android, through the same JNI bridge: `ArtiNative` and `ArtiNativeBridge` live in
`core/commons/src/jvmAndroid/kotlin/com/vitorpamplona/amethyst/ui/tor/` and serve both, and the same
`TorService` / `TorManager` lifecycle (watchdogs, self-heal, guard heuristics) runs above it.
`apps/desktopApp/src/jvmMain/kotlin/com/vitorpamplona/amethyst/desktop/tor/DesktopTor.kt` wires it.
This replaced kmp-tor, which ran the C `tor` daemon as a child process.

One library per platform the desktop release ships, committed where Compose packages it into that
platform's app only, and where `ArtiNative` loads it from (`compose.application.resources.dir`):

| Folder (`apps/desktopApp/src/jvmMain/appResources/…`) | File | Rust target |
|---|---|---|
| `linux-x64/` | `libarti_android.so` | `x86_64-unknown-linux-gnu` |
| `linux-arm64/` | `libarti_android.so` | `aarch64-unknown-linux-gnu` |
| `macos-arm64/` | `libarti_android.dylib` | `aarch64-apple-darwin` |
| `windows-x64/` | `arti_android.dll` | `x86_64-pc-windows-msvc` |
| `windows-arm64/` | `arti_android.dll` | `aarch64-pc-windows-msvc` |

The files keep the Android name because they export the same JNI symbols
(`Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_*`). The linux-x64 one doubles as the library
Android's JVM unit tests load (`TorArtiNativeIntegrationTest`).

### Building

Each library is built on its own OS, never cross-compiled: the C code inside (ring, SQLite, zstd)
would take the cross compiler's bytes.

```bash
./build-arti-desktop.sh                  # this host's library, into its appResources folder
./build-arti-desktop.sh --check          # also compare with the committed one
./build-arti-desktop.sh --linux          # on a Mac: the Linux library for Docker's architecture
DOCKER_DEFAULT_PLATFORM=linux/amd64 ./build-arti-desktop.sh --linux   # linux-x64 from a Mac
```

The script refuses a C toolchain other than the pinned one ("Desktop reproducibility"), unless
`--any-toolchain` says to build anyway. On Linux it needs only Docker: it runs itself inside the
pinned image. On Windows, run it from Git Bash inside a developer shell opened with the pinned
toolset and SDK, `vcvarsall.bat <x64|arm64> <WINDOWS_SDK_VERSION> -vcvars_ver=<WINDOWS_MSVC_TOOLSET>`,
with the pinned LLVM's `bin` first on `PATH` for arm64 (ring needs clang there). The `build-arti-desktop` workflow (`.github/workflows/build-arti-desktop.yml`) runs
it on one GitHub runner per platform on every push that touches `tools/arti-build/`, and uploads
each library as an artifact (`arti-desktop-<os>-<arch>`): after a version bump, commit those
five files. A leg whose library is committed fails when the source no longer builds those bytes.

`verifyDesktopArti` (in `apps/desktopApp/build.gradle.kts`) runs before every package task and fails
the build when the host's library is missing, as `verifyArtiAbis` does for an APK split: a
package without it would be whole except for Tor. A dev `:desktopApp:run` without it starts with
the built-in Tor off (`DesktopTor.hasBuiltInTor`), and the "external" SOCKS choice still works.

### Desktop reproducibility

Same pins as Android (rustc from `rust-toolchain.toml`, `Cargo.lock`, the canonical build path,
`repro-env.sh`). Where Android pins the NDK, the desktop pins each host's C toolchain, because it
stamps its version into the library and shapes its code:

| Platform | C toolchain | Pinned by |
|---|---|---|
| Linux (x64, arm64) | gcc 12.2 and binutils of Debian 12, in the official `rust:1.98.1-bookworm` image | [`LINUX_BUILD_IMAGE`](LINUX_BUILD_IMAGE), by digest; the script starts it through Docker, at `/work` |
| macOS (arm64) | Xcode 16.4's clang, ld and macOS 15.5 SDK | [`MACOS_XCODE_VERSION`](MACOS_XCODE_VERSION); select it with `DEVELOPER_DIR` |
| Windows (x64, arm64) | the frozen side-by-side MSVC 14.44 toolset and Windows SDK 10.0.26100.0 | [`WINDOWS_MSVC_TOOLSET`](WINDOWS_MSVC_TOOLSET), [`WINDOWS_SDK_VERSION`](WINDOWS_SDK_VERSION) |
| Windows arm64 | clang for ring's C code, from LLVM 23.1.8 | [`WINDOWS_ARM64_LLVM`](WINDOWS_ARM64_LLVM): tag, archive, sha256 |

GitHub's runner images are not a pin: they update these compilers in place. On 2026-12-15 one
commit reproduced on one image and not on the next, two jobs of the same run on either side of
the roll-out. On Linux, gcc `13.3.0-6ubuntu2~24.04.1` became `~24.04.2`, and the version string
plus the build-id note that hashes it changed linux-arm64 in 21 bytes. On Windows, the default
MSVC toolset went from 14.52.37029 to 14.52.37032 in the same image release, 363 bytes. Hence
the container image by digest, and on Windows a side-by-side toolset, which Visual Studio never
updates, in place of the default one, which it does.

`readelf -p .comment` shows a Linux library's gcc. The Linux libraries need glibc 2.34 or later
(the newest `GLIBC_` symbol version they reference).

Arti's own permission check of its state directory (fs-mistrust) is off on every host but Android
(`lib.rs`, `dangerously_trust_everyone`), so `DesktopTor` makes the Tor folder owner-only (700).

## iOS: C ABI and static libraries

iOS runs the same crate, `lib.rs`, `Cargo.lock`, toolchain and Arti clone as Android
(`core/commons/plans/2026-11-25-ios-tor.md`, B12a). Kotlin/Native cannot load a JNI library, so
`src/ffi.rs` adds a plain C face next to the JNI one:

| C function (`include/arti_ffi.h`) | Kotlin (`apps/iosApp/src/iosArtiMain/…/ios/tor/ArtiNative.kt`) | Same as JNI |
|---|---|---|
| `arti_version()` | `ArtiNative.version` | `getVersion` |
| `arti_set_log_callback(cb)` | `setLogCallback { line -> }` | `setLogCallback` (also forwards Rust panic messages) |
| `arti_initialize(data_dir)` | `initialize(dir)` | `initialize` |
| `arti_is_bootstrapped()` | `isBootstrapped()` | `isBootstrapped` |
| `arti_bootstrap_progress_permille()` | `bootstrapProgressPermille()` | `bootstrapProgressPermille` |
| `arti_start_socks_proxy(port)` | `startSocksProxy(port)` | `startSocksProxy`, but waits for a replaced listener to close, so a restart on the same port binds |
| `arti_stop_socks_proxy()` | `stopSocksProxy()` | `stopSocksProxy`, same wait |
| `arti_destroy()` | `destroy()` | `destroy` |
| `arti_socks_accepted_count()` | `socksAcceptedCount()` | none: a test hook proving traffic used the proxy |
| `arti_set_status_callback(cb)` | `setStatusCallback { permille, ready -> }` | `setStatusCallback` |
| `arti_rotate_circuits()` | `rotateCircuits()` | `rotateCircuits` |
| `arti_set_dormant(1/0)` | `setDormant(dormant)` | `setDormant` |

So iOS gets the pushed bootstrap status, circuit rotation and dormancy Android and the desktop
have. `arti_ffi.h` is an input of the archives' source digest: a change to it needs a rerun of
`build-arti-ios.sh` (`BUILD_INFO` records the new digest), committed with it.

**Android's `.so` does not change.** The C face is behind the `ffi` Cargo feature, which only
`build-arti-ios.sh` enables. `lib.rs` gained two things, placed so no existing line moves (rustc
bakes the line and column of every `unwrap()` into the binary): `mod ffi;` at the very end, and
the log hook on the line `send_log_to_java` already had. That is also why `ffi.rs` repeats the
JNI bodies instead of sharing helpers with them; fold the two the next time the `.so` is rebuilt
anyway. Checked on macOS: all four ABIs built from the unchanged sources and from these hash the
same, and `verify-reproducible.sh` passes on the changed ones (results in the plan's B12a).

> **Host OS matters for the `.so` bytes.** The committed libraries were built on Linux: their
> `.comment` names the Linux NDK's LLD. A macOS rebuild with the same pinned NDK reproduces
> itself byte for byte but not the committed file (arm64-v8a: `9e0b1a9f…` on macOS against the
> committed `069a0cd5…`), because the macOS NDK prebuilts are different binaries (the darwin LLD,
> and an extra clang stamp). Verify the committed `.so` on Linux.

### Building

iOS follows the Android model: the archives are built here by hand and **committed**, in
`apps/iosApp/libs/arti/` (the counterpart of `apps/amethyst/src/main/jniLibs/`). Building the app or its
tests only reads them, so neither needs Rust; only a change to this directory does.

```bash
cd tools/arti-build
./build-arti-ios.sh                              # device + simulator, into apps/iosApp/libs/arti
./build-arti-ios.sh --target=aarch64-apple-ios-sim
./verify-reproducible-ios.sh                     # then prove they reproduce, and commit them
```

Run it after any change to `src/`, `include/`, `Cargo.*`, `ARTI_VERSION`, `rust-toolchain.toml`,
`IOS_XCODE_VERSION`, `repro-env.sh` or `build-arti-ios.sh`, and commit `apps/iosApp/libs/arti` with that
change, as you would the `.so` files; `:iosApp:verifyArtiIosArchives` (and so CI) fails until you
do. It needs macOS, the pinned Xcode (another is refused; `--any-xcode` builds anyway) and rustup;
the two iOS targets are added on first use. It builds into a staging directory and moves the
archives and `BUILD_INFO` into place only once every check passed, so a failed run leaves the
committed files alone.
About 70 seconds per target cold, 35 after a change to `src/`.

```
apps/iosApp/libs/arti/                     # committed
├── aarch64-apple-ios/libarti.a       # device, ~12.7 MB (debug info stripped)
├── aarch64-apple-ios-sim/libarti.a   # simulator, ~12.7 MB
└── BUILD_INFO                        # rustc, Xcode, SDKs, native-static-libs, per slice its
                                      # sha256 and the digest of the inputs it was built from
```

What committing costs: git stores the two archives compressed, about 8.3 MB per Arti bump,
against about 11.3 MB for Android's four `.so` files. Before stripping they were 18.9 MB each
(11.8 MB compressed); `strip -S` removes the DWARF of Rust's prebuilt std and of ring's `-gfull`
objects, which nothing needs: linked into a stripped app the result is the same size.

How the iOS build finds them:

- **Compiling** `:iosApp` needs only `include/arti_ffi.h` (committed): the cinterop
  (`apps/iosApp/src/nativeInterop/cinterop/arti.def`) names the header, not the library. The cinterop
  and `src/iosArtiMain` are set up on a macOS host only (cinterop needs the Apple SDK).
- **`:iosApp:verifyArtiIosArchives`**, like Android's `verifyNativeAbis`: both archives must exist
  and be static archives whose every member is an arm64 Mach-O object built for the slice's
  platform (the `LC_BUILD_VERSION` / `LC_VERSION_MIN_IPHONEOS` load commands: iOS in the device
  slice, the iOS simulator in the other, so swapped slices fail), export every function the
  header declares, and match `BUILD_INFO`: its sha256 per slice, its Xcode against
  `IOS_XCODE_VERSION`, and its `<triple>.inputs` against the digest of the sources here now. So
  a change to this directory that lands without rebuilt archives fails CI. The test links and
  Xcode's pre-build step depend on it, so a missing or wrong archive fails with the fix instead
  of with undefined symbols. It streams the archives and writes a stamp, so it is up to date (and
  cacheable) until an input changes.

  The input digest, computed alike by `build-arti-ios.sh` (`inputs_digest`,
  `--print-inputs-digest`) and the task: for `ARTI_VERSION`, `Cargo.lock`, `Cargo.toml`,
  `IOS_XCODE_VERSION`, `build-arti-ios.sh`, `include/arti_ffi.h`, `repro-env.sh`,
  `rust-toolchain.toml` and every `src/*.rs` (paths relative to `tools/arti-build`, sorted
  bytewise), one line `"<hex sha256 of the file>  <path>\n"` each (the format of `shasum -a 256`),
  and the sha256 of those lines concatenated. Change the list or the format in both places; a
  build followed by the task shows at once whether they still agree.
- **Test executables** link `apps/iosApp/libs/arti/<triple>/libarti.a` with `-larti -liconv`
  (`apps/iosApp/build.gradle.kts`) and take the archive as a link input, so a new one relinks.
- **The app:** `AmethystKit` is a static framework, so Kotlin/Native leaves its `_arti_*`
  references undefined and Xcode resolves them when it links the app:
  `apps/iosApp/xcode/project.yml` sets `LIBRARY_SEARCH_PATHS` to `apps/iosApp/libs/arti/<triple>` per SDK
  and adds `-larti -liconv`.

Differences from the Android build:

- `panic = "unwind"` (`CARGO_PROFILE_RELEASE_PANIC`), so the `catch_unwind` around every C
  export is live and a panic in an Arti task ends that task, not the app. Android keeps "abort".
  Measured cost: linked into a stripped device binary Arti adds 5.01 MB with unwind, 4.21 MB
  with abort.
- `IPHONEOS_DEPLOYMENT_TARGET=16.0`, matching `apps/iosApp/xcode/project.yml`.
- `fs-mistrust` is off (`dangerously_trust_everyone`), as on every non-Android target: the iOS
  app container is OS-sandboxed, and the simulator's container sits under the developer's home.
- Reproducible, with the Xcode as a pin of its own; see "iOS reproducibility" below.
- Xcode's `nm` cannot read the `compiler_builtins` members (they carry bitcode from Rust's
  newer LLVM) and exits 1; the script ignores that. The linker is unaffected.

### iOS reproducibility

As for the Android `.so`, anyone can rebuild the committed archives from a tag and confirm the
bytes match:

```bash
./verify-reproducible-ios.sh                 # two clean builds, then git diff against the committed ones
./verify-reproducible-ios.sh --any-xcode     # another Xcode: reproducibility only (bytes will differ)
```

Its first build writes `apps/iosApp/libs/arti` (through `build-arti-ios.sh`'s staging, so only a
successful build replaces anything), so a clean `git diff` afterwards is the proof that the
committed archives and `BUILD_INFO` are the reproducible ones. With `--any-xcode` both builds go
to scratch directories and `apps/iosApp/libs/arti` is left alone.

The second of its two builds runs from a copy of `tools/arti-build` (without `out/` and other
build products) at another path, with an empty `CARGO_HOME` elsewhere whose path holds a space,
another `HOME` and another `TMPDIR`, so it sees what another machine sees; neither build inherits
the calling shell's environment; two builds in one place
cannot show a leaked path. Both compile at the canonical `/tmp/amethyst-arti-build`.

| Source of non-determinism | Pinned by |
|---|---|
| rustc, std and the iOS targets | `rust-toolchain.toml` |
| Xcode: the clang that compiles `ring`, `zstd-sys`, `libsqlite3-sys`, the SDK, and the `strip` that post-processes the archives | `IOS_XCODE_VERSION`; both scripts refuse another (override: `--any-xcode`), and `verifyArtiIosArchives` checks `BUILD_INFO`'s |
| the symbol table `strip` rewrites (it stamped the builder's uid/gid and the time on `__.SYMDEF`) | `ZERO_AR_DATE=1` |
| dependency versions | `Cargo.lock`, `--locked` |
| paths rustc embeds | `--remap-path-prefix` (`repro-env.sh`) |
| paths the C and assembly objects embed (`ring` builds them with `-gfull`: each source under `CARGO_HOME`, the compile directory, the SDK under the Xcode install) | `-ffile-prefix-map` for `CARGO_HOME`, the Arti clone and Xcode's developer dir, each in every spelling (as given, normalised, symlinks resolved), through `CFLAGS_<target>` (iOS targets only, so Android's bytes cannot move), shell-quoted with `CC_SHELL_ESCAPED_FLAGS=1` so a path with a space (`/Applications/Xcode 27.1.app`) stays one flag; rustc's maps go through `CARGO_ENCODED_RUSTFLAGS` for the same reason |
| the caller's environment (Xcode's pre-build phase exports its build settings; a stray `RUSTFLAGS`, `RUSTC_BOOTSTRAP`, `RUSTUP_TOOLCHAIN`, `CARGO_UNSTABLE_*`, `CFLAGS`, `CC_*`, a hyphenated `CFLAGS_aarch64-apple-ios` or `SDKROOT`) | every tool runs under `env -i` with an allowlist (`HOME`, `TMPDIR`, `USER`, `DEVELOPER_DIR`, `RUSTUP_HOME`, proxies) and a fixed `PATH` (rustup's proxies, then `/usr/bin` and the system dirs, since cc-rs finds `clang` on it); the toolchain is named with `RUSTUP_TOOLCHAIN` from `rust-toolchain.toml` |
| cargo config files (`[env]`, `[profile]`, `[build] rustflags`) in `CARGO_HOME` or above the working directory | cargo runs in the canonical build path with a `CARGO_HOME` of its own (`/tmp/amethyst-arti-build/cargo-home`, whose `registry/` and `git/` link to the real ones, so the downloads are shared); a `.cargo/config*` above the build path (`/tmp/.cargo/config.toml`) is refused |
| deployment target, panic strategy | `IPHONEOS_DEPLOYMENT_TARGET=16.0` and `panic = "unwind"`, set in the script |

What was measured (2026-11-27, one Mac, Xcode 27.1): before the C path mapping, a build from
another checkout and `CARGO_HOME` differed from the first in exactly `ring`'s 23 objects, by those
absolute paths. After it, the simulator archive was byte-identical across a different checkout
path, a different `CARGO_HOME`, `DEVELOPER_DIR` reaching Xcode through a symlink, and a calling
environment with `CFLAGS=-O0`, `RUSTFLAGS="-C opt-level=0"`, `CC_aarch64_apple_ios_sim=/usr/bin/false`,
`SDKROOT=/nonexistent` and another `TMPDIR`. A `CARGO_HOME` under `/var/folders` then still
leaked, twice: clang records the compile directory with symlinks resolved (`/private/var/…`),
and cargo hands the build scripts `CARGO_HOME` verbatim (`…/T//…`, from a `TMPDIR` ending in
`/`). So each path is mapped in every spelling. The only absolute paths left in the archive are
virtual (`/cargo`, `/arti`, `/xcode`, `/rustc/<hash>`) or come from Rust's own prebuilt `std`
(`/Applications/Xcode_26.2.app`, fixed by the toolchain pin). Archive members carry uid/gid 0 and
mtime 0. **Not yet verified:** the same bytes from a second Mac with the same Xcode.

The app binary itself cannot be byte-reproducible (code signing, and the App Store re-processes
it), so the claim stops at the committed archives that go into it.

### Tests

```bash
./gradlew :iosApp:iosSimulatorArm64Test                               # lifecycle, no network needed
./gradlew :iosApp:iosSimulatorArm64Test -Pamethyst.arti.network=true  # + the Tor routing spike
```

`ArtiNativeLifecycleTest` drives initialize, SOCKS (a raw SOCKS5 greeting), restart, stop,
destroy and re-initialize on the simulator. `TorNetworkSpikeTest` bootstraps Tor and checks what
NSURLSession sends through the SOCKS port; it only reads (check.torproject.org, one relay REQ up
to EOSE, an onion site) and is excluded unless the property is set.

## Cargo.toml features

Default features are disabled (`default-features = false`) to minimize binary size.

| Feature | Purpose | Why included |
|---|---|---|
| `tokio` | Async runtime | Required by our SOCKS proxy |
| `rustls` | TLS via pure Rust | No OpenSSL dependency, smaller binary |
| `compression` | zstd/deflate relay traffic | Reduces bandwidth on Tor circuits |
| `onion-service-client` | Access .onion addresses | Amethyst routes .onion relay connections through Tor |
| `static-sqlite` | Bundled SQLite | Android native code can't use system SQLite |

**Not included:**

| Feature | Why excluded |
|---|---|
| `native-tls` | Using `rustls` instead (smaller, no system dependency) |
| `bridge-client` | Amethyst doesn't expose bridge configuration in UI yet. Add back if needed. |
| `pt-client` | Pluggable transports — same reason as bridges |
| `onion-service-service` | We only connect to .onion, we don't host them |

### Release profile

```toml
[profile.release]
opt-level = "z"       # Optimize for size
lto = true            # Link-time optimization
codegen-units = 1     # Single codegen unit (smaller binary)
strip = true          # Strip debug symbols
panic = "abort"       # No unwinding (smaller binary)
```

## Troubleshooting

### `cargo-ndk` not found
```bash
cargo install cargo-ndk --version "$(cat CARGO_NDK_VERSION)" --locked
```

### NDK not found, or "wrong revision"
Install the pinned revision — the build refuses any other, and the error lists
every directory it looked at and what it found there:
```bash
sdkmanager "ndk;$(cat ANDROID_NDK_VERSION)"
```
Point `ANDROID_NDK_HOME` at it only if it lives outside the standard SDK
layouts; an `ANDROID_NDK_HOME` left over from another project is skipped, not
fatal.

### Rust targets not installed
```bash
rustup target add aarch64-linux-android x86_64-linux-android \
  armv7-linux-androideabi i686-linux-android
```

### Build fails with dependency errors
Try a clean build:
```bash
./build-arti.sh --clean
```

### JNI symbols missing after build
The build script verifies symbols automatically. If verification fails, check that
`src/lib.rs` function names match the Kotlin package path:
```
Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_<methodName>
```
