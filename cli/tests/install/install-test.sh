#!/usr/bin/env bash
# Tests cli/packaging/install.sh offline: a `curl` of its own first on the PATH answers for GitHub, and
# the release it serves holds a small script in amy's place. Needs only bash, tar and sha256sum or
# shasum, so it also runs in a bare container.
#
# Usage: cli/tests/install/install-test.sh [path to a shell to run the installer with, default sh]
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
installer="$here/../../packaging/install.sh"
shell="${1:-sh}"
work="$(mktemp -d)"
trap 'rm -rf "${work:?}"' EXIT

passed=0
failed=0
check() {
    if eval "$2"; then
        passed=$((passed + 1))
        echo "ok:   $1"
    else
        failed=$((failed + 1))
        echo "FAIL: $1"
        sed 's/^/      /' "$work/out"
    fi
}
sum() { if command -v sha256sum > /dev/null; then sha256sum < "$1"; else shasum -a 256 < "$1"; fi | cut -d ' ' -f 1; }

# --- the stand-ins --------------------------------------------------------------------------------
mkdir -p "$work/stubs" "$work/files"
cat > "$work/stubs/curl" <<'STUB'
#!/bin/sh
out=
while [ $# -gt 0 ]; do
    case $1 in
        -o) out=$2; shift ;;
        --proto) [ "$2" = =https ] || exit 9; shift ;;
        https://*) url=$1 ;;
        http://*) exit 9 ;;
    esac
    shift
done
case $url in
    */releases\?*) cat "$STUB_DIR/files/releases.json" ;;
    */releases/tags/v*) cat "$STUB_DIR/files/${url##*/}.json" 2> /dev/null || exit 22 ;;
    *) echo "$url" >> "$STUB_DIR/downloads"; cat "$STUB_DIR/files/${url##*/}" > "$out" || exit 22 ;;
esac
STUB
cat > "$work/stubs/uname" <<'STUB'
#!/bin/sh
case $1 in -m) echo "${STUB_CPU:-x86_64}" ;; *) echo "${STUB_OS:-Linux}" ;; esac
STUB
printf '#!/bin/sh\necho 0\n' > "$work/stubs/sysctl"
chmod +x "$work"/stubs/*

# make_asset VERSION SUFFIX: a tarball whose amy prints its version.
make_asset() {
    local tree="$work/tree-$1-$2" top=.
    [[ "$2" == jvm.tar.gz ]] || top=amy
    mkdir -p "$tree/$top/bin"
    printf '#!/bin/sh\necho "amy %s" "$@"\n' "$1" > "$tree/$top/bin/amy"
    chmod +x "$tree/$top/bin/amy"
    if [[ "$top" == amy ]]; then tar -czf "$work/files/amy-$1-$2" -C "$tree" amy; else tar -czf "$work/files/amy-$1-$2" -C "$tree" bin; fi
}
asset_json() {
    printf '{"url":"x","name":"%s","label":null,"uploader":{"login":"b"},"digest":%s,"browser_download_url":"https://github.com/vitorpamplona/amethyst/releases/download/v%s/%s"}' "$1" "$2" "$3" "$1"
}
# release VERSION PRERELEASE [ASSET…]: one release as GitHub's API gives it, minified.
release() {
    local version=$1 pre=$2 assets="" sep="" name
    shift 2
    for name in "$@"; do
        assets="$assets$sep$(asset_json "$name" "\"sha256:$(sum "$work/files/$name")\"" "$version")"
        sep=","
    done
    printf '{"url":"x","tag_name":"v%s","name":"v%s: \\"tag_name\\":","draft":false,"prerelease":%s,"assets":[%s],"body":"notes,\\"digest\\":\\"sha256:00\\" {\\"name\\":"}' "$version" "$version" "$pre" "$assets"
}
make_asset 1.0.0 linux-x64.tar.gz
make_asset 1.1.0 linux-x64.tar.gz
make_asset 1.1.0 macos-arm64.tar.gz
make_asset 1.1.0 jvm.tar.gz
make_asset 2.0.0-rc1 linux-x64.tar.gz
old="$(release 1.0.0 false amy-1.0.0-linux-x64.tar.gz)"
new="$(release 1.1.0 false amy-1.1.0-jvm.tar.gz amy-1.1.0-linux-x64.tar.gz amy-1.1.0-macos-arm64.tar.gz)"
rc="$(release 2.0.0-rc1 true amy-2.0.0-rc1-linux-x64.tar.gz)"
uploading="$(release 1.2.0 false)"
printf '%s' "$old" > "$work/files/v1.0.0.json"
printf '%s' "$new" > "$work/files/v1.1.0.json"
printf '%s' "$rc" > "$work/files/v2.0.0-rc1.json"
serve() { local IFS=,; printf '[%s]' "$*" > "$work/files/releases.json"; }

# run HOME [VAR=VALUE…]: the installer's exit status in $status, its output in $work/out.
status=0
run() {
    local home=$1
    shift
    mkdir -p "$home"
    : > "$work/downloads"
    status=0
    env -u INSTALL_DIR -u AMY_VERSION -u XDG_DATA_HOME -u ANDROID_ROOT -u JAVA_HOME HOME="$home" STUB_DIR="$work" \
        PATH="$work/stubs:$PATH" "$@" "$shell" "$installer" > "$work/out" 2>&1 || status=$?
}

# --- the tests ------------------------------------------------------------------------------------
serve "$rc" "$uploading" "$new" "$old"
h="$work/a home's \$dir"
run "$h"
check "installs the newest stable release that has its file" '[[ $status -eq 0 && "$("$h/.local/bin/amy" "a b" c)" == "amy 1.1.0 a b c" ]]'
check "says that the folder is not on the PATH" 'grep -q "not on your PATH" "$work/out"'
check "leaves only its two folders behind" '[[ "$(cd "$h" && find . -mindepth 1 -maxdepth 3 | LC_ALL=C sort | tr "\n" " ")" == "./.local ./.local/bin ./.local/bin/amy ./.local/share ./.local/share/amy " && "$(ls -A "$h/.local/share/amy")" == 1.1.0 ]]'
run "$h"
check "downloads nothing when that release is there" '[[ $status -eq 0 && ! -s "$work/downloads" && "$("$h/.local/bin/amy")" == "amy 1.1.0" && "$(ls -A "$h/.local/share/amy")" == 1.1.0 ]] && grep -q "already installed" "$work/out"'
run "$h" AMY_FORCE=1
check "AMY_FORCE installs over itself" '[[ $status -eq 0 && -s "$work/downloads" && "$("$h/.local/bin/amy")" == "amy 1.1.0" && "$(ls -A "$h/.local/share/amy")" == 1.1.0 ]]'
printf '#!/bin/sh\nexit 127\n' > "$h/.local/share/amy/1.1.0/bin/amy"
run "$h"
check "repairs a release that does not run" '[[ $status -eq 0 && -s "$work/downloads" && "$("$h/.local/bin/amy")" == "amy 1.1.0" ]]'
run "$h" AMY_VERSION=v1.0.0
check "AMY_VERSION picks a release" '[[ $status -eq 0 && "$("$h/.local/bin/amy")" == "amy 1.0.0" ]] && grep -q "older version is still in" "$work/out"'
run "$h" AMY_VERSION=1.1.0
check "goes back to a release still there without a download" '[[ $status -eq 0 && ! -s "$work/downloads" && "$("$h/.local/bin/amy")" == "amy 1.1.0" ]]'
run "$h" AMY_VERSION=2.0.0-rc1
check "AMY_VERSION may be a prerelease" '[[ $status -eq 0 && "$("$h/.local/bin/amy")" == "amy 2.0.0-rc1" ]]'
run "$h" AMY_VERSION=9.9.9
check "an unknown version is an error" '[[ $status -eq 1 && "$("$h/.local/bin/amy")" == "amy 2.0.0-rc1" ]]'

h="$work/dirs"
run "$h" INSTALL_DIR="$h/cmd" XDG_DATA_HOME="$h/data" PATH="$h/cmd:$work/stubs:$PATH"
check "INSTALL_DIR and XDG_DATA_HOME move both folders" '[[ $status -eq 0 && "$("$h/cmd/amy")" == "amy 1.1.0" && -d "$h/data/amy/1.1.0" ]] && ! grep -q "not on your PATH" "$work/out"'

cp "$work/files/amy-1.1.0-linux-x64.tar.gz" "$work/good"
printf 'x' >> "$work/files/amy-1.1.0-linux-x64.tar.gz"
h="$work/damaged"
run "$h"
check "refuses a file that does not match its checksum" '[[ $status -eq 1 && ! -e "$h/.local/bin/amy" && -z "$(ls -A "$h/.local/share/amy")" ]] && grep -q "SHA-256" "$work/out"'
cp "$work/good" "$work/files/amy-1.1.0-linux-x64.tar.gz"

serve "$(printf '%s' "$new" | sed 's/"digest":"[^"]*"/"digest":null/g')" "$old"
h="$work/no-digest"
run "$h"
check "never installs a file that has no checksum" '[[ $status -eq 0 && "$("$h/.local/bin/amy")" == "amy 1.0.0" ]]'

serve "$(printf '%s' "$new" | sed 's|https://github.com/vitorpamplona|https://example.com/evil|g')"
run "$work/address"
check "refuses an address outside the releases" '[[ $status -eq 1 && ! -s "$work/downloads" ]]'

serve "$new"
h="$work/theirs"
mkdir -p "$h/.local/bin"
echo mine > "$h/.local/bin/amy"
run "$h"
check "leaves a command it did not make alone" '[[ $status -eq 1 && "$(cat "$h/.local/bin/amy")" == mine ]]'

# As CI's user made it: whoever has that number here must not own what root installs.
if [[ "$(id -u)" == 0 ]] && [[ "$(tar --version 2> /dev/null)" == *"GNU tar"* ]]; then
    tar --owner=12345 --group=12345 -czf "$work/files/amy-1.1.0-linux-x64.tar.gz" -C "$work/tree-1.1.0-linux-x64.tar.gz" amy
    serve "$(release 1.1.0 false amy-1.1.0-linux-x64.tar.gz)"
    h="$work/as-root"
    run "$h"
    check "root owns what root installs" '[[ $status -eq 0 && -z "$(find "$h" ! -user 0)" ]]'
fi

h="$work/broken"
printf '#!/bin/sh\nexit 127\n' > "$work/tree-1.1.0-linux-x64.tar.gz/amy/bin/amy"
tar -czf "$work/files/amy-1.1.0-linux-x64.tar.gz" -C "$work/tree-1.1.0-linux-x64.tar.gz" amy
serve "$(release 1.1.0 false amy-1.1.0-linux-x64.tar.gz)"
run "$h"
check "installs nothing that does not start" '[[ $status -eq 1 && ! -e "$h/.local/bin/amy" ]]'
cp "$work/good" "$work/files/amy-1.1.0-linux-x64.tar.gz"
serve "$new"

run "$work/mac" STUB_OS=Darwin STUB_CPU=arm64
check "Apple silicon gets the macOS bundle" '[[ $status -eq 0 ]] && grep -q "macos-arm64" "$work/downloads"'
printf '#!/bin/sh\necho "openjdk version \\"25.0.1\\" 2026" >&2\n' > "$work/stubs/java"
chmod +x "$work/stubs/java"
run "$work/intel" STUB_OS=Darwin STUB_CPU=x86_64
check "an Intel Mac gets the jars for its own Java" '[[ $status -eq 0 ]] && grep -q "jvm.tar.gz" "$work/downloads"'
printf '#!/bin/sh\necho "openjdk version \\"17.0.1\\" 2021" >&2\n' > "$work/stubs/java"
run "$work/intel17" STUB_OS=Darwin STUB_CPU=x86_64
check "an Intel Mac with an old Java gets an error" '[[ $status -eq 1 && ! -s "$work/downloads" ]]'
run "$work/riscv" STUB_CPU=riscv64
check "a CPU with no build gets an error" '[[ $status -eq 1 && ! -s "$work/downloads" ]]'
run "$work/bsd" STUB_OS=FreeBSD
check "a system with no build gets an error" '[[ $status -eq 1 && ! -s "$work/downloads" ]]'

# A connection cut anywhere: the last line has not come, so nothing may have run.
h="$work/cut"
mkdir -p "$h"
size=$(wc -c < "$installer")
for part in 4 3 2; do
    head -c $((size * (part - 1) / part)) "$installer" > "$work/part.sh"
    env HOME="$h" STUB_DIR="$work" PATH="$work/stubs:$PATH" "$shell" "$work/part.sh" > "$work/out" 2>&1 || true
done
check "half a script does nothing" '[[ -z "$(ls -A "$h")" ]]'

echo "$passed passed, $failed failed"
[[ $failed -eq 0 ]]
