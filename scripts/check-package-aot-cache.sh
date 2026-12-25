#!/usr/bin/env bash
# Fails unless the app in a finished .deb, .rpm, .dmg or .msi starts from its trained AOT cache.
#
# Run it last, after every step that rewrites the package: one that changed a jar's modification time
# would cost users the cache without a word, since the JVM then loads the classes from the jars.
# -XX:AOTMode=on makes the JVM exit instead. On Linux it needs a display (xvfb-run).
#
# A .dmg's app is copied out of the image first, as a user does. An .msi is really installed and
# removed again, with the PC set to a time zone other than the build's: a cabinet stores local times
# without their zone, so the check would pass in the build's own zone and fail for users.
# It therefore refuses to run on a Windows machine that isn't a CI runner.
#
# Usage: check-package-aot-cache.sh <path-to-package>
set -euo pipefail

[[ $# -eq 1 && -f "$1" ]] || { echo "usage: $0 <path-to-package>" >&2; exit 1; }
package="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
work="$(mktemp -d)"
undo=()
cleanup() {
    local step
    for step in ${undo[@]+"${undo[@]}"}; do "$step" || true; done
    rm -rf "$work"
}
trap cleanup EXIT

# Where the JVM reads and writes, in the form the JVM takes.
data="$work/data"
limit=(timeout 120)

case "$package" in
    *.deb | *.rpm)
        mkdir "$work/root"
        if [[ "$package" == *.deb ]]; then
            dpkg-deb -x "$package" "$work/root"
        else
            (cd "$work/root" && rpm2cpio "$package" | cpio -idm --quiet)
        fi
        launchers=("$work"/root/opt/*/bin/Amethyst)
        launcher="${launchers[0]}"
        cfg="$(dirname "$launcher")/../lib/app/Amethyst.cfg"
        export HOME="$work/home" SKIKO_RENDER_API=SOFTWARE
        mkdir "$HOME"
        ;;
    *.dmg)
        detach() { hdiutil detach -force "$work/mount" > /dev/null; }
        undo+=(detach)
        hdiutil attach -nobrowse -readonly -mountpoint "$work/mount" "$package" > /dev/null
        ditto "$work/mount/Amethyst.app" "$work/Amethyst.app"
        # Training changed files the bundle's signature covers.
        codesign --verify --deep --strict "$work/Amethyst.app"
        launcher="$work/Amethyst.app/Contents/MacOS/Amethyst"
        cfg="$work/Amethyst.app/Contents/app/Amethyst.cfg"
        limit=() # macOS has no timeout(1); the app exits by itself, and the CI step has a limit.
        ;;
    *.msi)
        [[ "${CI:-}" == true ]] || { echo "error: this installs $package and changes the time zone; CI only" >&2; exit 1; }
        export MSYS_NO_PATHCONV=1
        msi="$(cygpath -w "$package")"
        zone="$(tzutil /g)"
        restore_zone() { tzutil /s "$zone"; }
        uninstall() { msiexec /x "$msi" /quiet /norestart; }
        undo+=(uninstall restore_zone)
        # Neither has the build machine's offset, which is UTC on GitHub's runners.
        if [[ "$zone" == "India Standard Time" ]]; then tzutil /s "Tokyo Standard Time"; else tzutil /s "India Standard Time"; fi
        msiexec /i "$msi" /quiet /norestart
        launcher="$(cygpath -u "$PROGRAMFILES")/Amethyst/Amethyst.exe"
        cfg="$(dirname "$launcher")/app/Amethyst.cfg"
        data="$(cygpath -m "$work")/data"
        ;;
    *)
        echo "error: not a .deb, .rpm, .dmg or .msi: $1" >&2
        exit 1
        ;;
esac

[[ -x "$launcher" ]] || { echo "error: no launcher in $1" >&2; exit 1; }
grep -q '^java-options=-XX:AOTCache=' "$cfg" || { echo "error: the launcher in $1 names no AOT cache" >&2; exit 1; }

status=0
_JAVA_OPTIONS="-XX:AOTMode=on -Damethyst.exitAfterSeconds=5 -Damethyst.dataDir=$data" \
    ${limit[@]+"${limit[@]}"} "$launcher" > "$work/log" 2>&1 || status=$?
if [[ $status -ne 0 ]] || ! grep -q 'Training run done after' "$work/log"; then
    echo "error: the app in $1 did not start from its AOT cache (exit $status):" >&2
    tail -40 "$work/log" >&2
    exit 1
fi
echo "Starts from its AOT cache: $1"
