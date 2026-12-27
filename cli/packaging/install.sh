#!/bin/sh
# Installs amy, the Amethyst command line (Linux and macOS):
#
#   curl -fsSL https://raw.githubusercontent.com/vitorpamplona/amethyst/main/cli/packaging/install.sh | sh
#
# It needs no root and touches two places: the release goes to ~/.local/share/amy/<version>, and
# ~/.local/bin/amy runs it. It never edits a shell profile; it says so when the folder is not on
# the PATH. Run it again to update.
#
#   INSTALL_DIR=DIR    put the `amy` command in DIR instead of ~/.local/bin
#   AMY_VERSION=X.Y.Z  install that release instead of the newest one
#   AMY_FORCE=1        download it even when that release is already installed, to repair it
#
# It downloads over HTTPS from the GitHub releases and checks each file against the SHA-256 GitHub
# recorded when the file was uploaded. That catches a damaged download, not a release somebody
# replaced: the file and its checksum come from the same place.
#
# Everything is in functions and the last line calls them, so half a download runs nothing.
set -eu

REPO=vitorpamplona/amethyst
MARKER='# Made by amy'\''s install.sh'

say() { printf '%s\n' "$*"; }
die() {
    printf 'install.sh: %s\n' "$*" >&2
    exit 1
}

# fetch URL [FILE]: to stdout, or into FILE. HTTPS only, redirects included.
fetch() {
    if command -v curl > /dev/null 2>&1; then
        if [ $# -eq 2 ]; then
            curl --proto '=https' --tlsv1.2 -fSL --progress-bar -o "$2" "$1"
        else
            curl --proto '=https' --tlsv1.2 -fsSL "$1"
        fi
    elif command -v wget > /dev/null 2>&1 && wget --help 2>&1 | grep -q -- --https-only; then
        wget --https-only -q -O "${2:--}" "$1"
    else
        die "needs curl (or GNU wget)"
    fi
}

sha256() {
    if command -v sha256sum > /dev/null 2>&1; then
        sha256sum < "$1"
    elif command -v shasum > /dev/null 2>&1; then
        shasum -a 256 < "$1"
    else
        die "needs sha256sum or shasum to check the download"
    fi | cut -d ' ' -f 1
}

# The end of this machine's asset name (scripts/asset-name.sh in the repository).
asset_suffix() {
    cpu=$(uname -m)
    case $cpu in
        x86_64 | amd64) cpu=x64 ;;
        aarch64 | arm64) cpu=arm64 ;;
        *) die "amy has no build for $(uname -s) on $cpu" ;;
    esac
    case $(uname -s) in
        Linux)
            [ -z "${ANDROID_ROOT:-}" ] || die "amy has no build for Android (Termux)"
            for musl in /lib/ld-musl-*; do
                [ ! -e "$musl" ] || [ -e /lib64/ld-linux-x86-64.so.2 ] || [ -e /lib/ld-linux-aarch64.so.1 ] ||
                    die "amy has no build for musl systems such as Alpine: its cryptography library needs glibc"
            done
            say "linux-$cpu.tar.gz"
            ;;
        Darwin)
            # A shell under Rosetta calls an Apple silicon Mac x86_64.
            if [ "$cpu" = x64 ] && [ "$(sysctl -n sysctl.proc_translated 2> /dev/null || true)" = 1 ]; then cpu=arm64; fi
            # Intel Macs have no bundle with a Java runtime: the jars, on the user's Java.
            if [ "$cpu" = arm64 ]; then say "macos-arm64.tar.gz"; else say "jvm.tar.gz"; fi
            ;;
        *) die "amy has no build for $(uname -s); on Windows, use the .zip of the release" ;;
    esac
}

need_java() {
    java=java
    [ -z "${JAVA_HOME:-}" ] || java=$JAVA_HOME/bin/java
    major=$("$java" -version 2>&1 | sed -n 's/^.* version "\([0-9]*\).*$/\1/p') || major=
    [ "${major:-0}" -ge 21 ] ||
        die "on this machine amy runs on your own Java, 21 or newer, and there is none; install one (brew install openjdk), or use \`brew install amy\`"
}

# Reads GitHub's JSON and prints "<version> <sha256> <url>" of the newest release that has the asset $1
# with a checksum. A release still being uploaded lacks some, so the one before it is taken. A
# prerelease counts only when $2 is yes.
pick_asset() {
    awk -v suffix="$1" -v any="$2" '
        function value(line) {
            sub(/^[^:]*: */, "", line)
            sub(/[, \r]*$/, "", line)
            gsub(/^"|"$/, "", line)
            return line
        }
        # One key per line, however the JSON came. A quote inside a string is escaped, so no text in a
        # release note can pass for a key.
        { gsub(/,"/, ",\n\""); gsub(/[{]"/, "{\n\""); n = split($0, lines, "\n") }
        {
            for (i = 1; i <= n; i++) {
                line = lines[i]
                sub(/^[ \t]+/, "", line)
                if (line ~ /^"tag_name":/) { tag = value(line); sub(/^v/, "", tag); name = digest = "" }
                else if (line ~ /^"draft":/) draft = value(line)
                else if (line ~ /^"prerelease":/) pre = value(line)
                else if (line ~ /^"name":/) { name = value(line); digest = "" }
                else if (line ~ /^"digest":/) digest = value(line)
                else if (line ~ /^"browser_download_url":/) {
                    url = value(line)
                    sub(/[}\]]+.*$/, "", url)
                    gsub(/"/, "", url)
                    if (name == "amy-" tag "-" suffix && draft ~ /^false/ && (any == "yes" || pre ~ /^false/) && digest ~ /^sha256:[0-9a-f]+$/) {
                        sub(/^sha256:/, "", digest)
                        print tag, digest, url
                        exit
                    }
                }
            }
        }'
}

# $1 as one word of a shell script.
quote() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }

# Makes $command run $target. A script, not a symlink: the launchers of releases up to 1.22.2 do not work
# through one.
make_command() {
    printf '#!/bin/sh\n%s\nexec %s "$@"\n' "$MARKER" "$(quote "$target/bin/amy")" > "$work/command"
    chmod 755 "$work/command"
    mv -f "$work/command" "$command"
}

main() {
    [ -n "${HOME:-}" ] || die "HOME is not set"
    bin_dir=${INSTALL_DIR:-$HOME/.local/bin}
    case $bin_dir in /*) ;; *) bin_dir=$PWD/$bin_dir ;; esac
    data_dir=${XDG_DATA_HOME:-$HOME/.local/share}/amy
    command=$bin_dir/amy
    if [ -e "$command" ] || [ -h "$command" ]; then
        grep -qF "$MARKER" "$command" 2> /dev/null ||
            die "$command exists and this script did not make it; move it away, or set INSTALL_DIR"
    fi

    suffix=$(asset_suffix)
    [ "$suffix" != jvm.tar.gz ] || need_java

    api=https://api.github.com/repos/$REPO/releases
    if [ -n "${AMY_VERSION:-}" ]; then
        releases=$(fetch "$api/tags/v${AMY_VERSION#v}") || die "found no release ${AMY_VERSION#v} on GitHub (or GitHub refused: it allows 60 requests an hour)"
        found=$(printf '%s\n' "$releases" | pick_asset "$suffix" yes)
    else
        releases=$(fetch "$api?per_page=10") || die "could not list the releases (GitHub allows 60 requests an hour from one address)"
        found=$(printf '%s\n' "$releases" | pick_asset "$suffix" no)
    fi
    [ -n "$found" ] || die "found no release with a file amy-*-$suffix and its checksum"
    version=${found%% *}
    rest=${found#* }
    checksum=${rest%% *}
    url=${rest#* }
    case $url in
        "https://github.com/$REPO/releases/download/"*) ;;
        *) die "unexpected download address: $url" ;;
    esac

    mkdir -p "$data_dir" "$bin_dir"
    work=$(mktemp -d "$data_dir/.install.XXXXXX")
    trap 'rm -rf "${work:?}"' EXIT
    trap 'exit 1' HUP INT TERM

    target=$data_dir/$version
    if [ -z "${AMY_FORCE:-}" ] && "$target/bin/amy" kind 1 < /dev/null > /dev/null 2>&1; then
        make_command
        say "amy $version is already installed: $command (AMY_FORCE=1 downloads it again)"
        exit 0
    fi

    say "Downloading amy $version ($suffix)"
    fetch "$url" "$work/amy.tar.gz" || die "could not download $url"
    actual=$(sha256 "$work/amy.tar.gz")
    [ "$actual" = "$checksum" ] || die "the download is damaged: its SHA-256 is $actual, not $checksum. Nothing was installed."

    mkdir "$work/unpacked"
    # -o: root would otherwise give the files to whichever user has the number of the one who built them.
    tar -xzof "$work/amy.tar.gz" -C "$work/unpacked"
    new=$work/unpacked
    [ ! -d "$new/amy" ] || new=$new/amy
    # Before anything is replaced: a system too old for the runtime shows here.
    "$new/bin/amy" kind 1 > /dev/null || die "amy $version does not run on this system. Nothing was installed."

    [ ! -e "$target" ] || mv "$target" "$work/replaced"
    mv "$new" "$target"

    make_command
    say "Installed amy $version: $command"
    for old in "$data_dir"/*/; do
        old=${old%/}
        [ ! -d "$old" ] || [ "$old" = "$target" ] || say "An older version is still in $old; delete it when nothing runs it."
    done
    case :${PATH:-}: in
        *:"$bin_dir":*) say "Try: amy --help" ;;
        *)
            say "$bin_dir is not on your PATH. Add this line to your shell's profile (~/.profile, ~/.bashrc or ~/.zshrc):"
            say "  export PATH=\"$bin_dir:\$PATH\""
            ;;
    esac
}

main "$@"
