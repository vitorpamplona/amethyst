#!/usr/bin/env bash
# Puts the trained AOT cache of a release image into the jpackage-built .deb of the same build.
#
# The cache holds the app's classes already linked and the JIT's profiles of a start and a scroll of
# the feed (BUILDING.md, "Startup archives"). Without it the first scroll into new posts runs more
# than a core of JIT compilation, which the .deb's users saw as stutter.
#
# The JVM takes a cache only while every jar keeps the size and modification time it had in training.
# trainReleaseAotCache stamps the image's jars to time 0; jpackage writes its own times into the
# .deb, so this stamps the .deb's jars to 0 too. dpkg installs a file with the time its package gives.
#
# The jars and the runtime must be the image's own: this fails if one differs, because the JVM
# would silently skip the cache on every user's machine.
#
# It leaves the payload uncompressed: fix-deb-desktop-entry.sh, which must run after it, gives the
# .deb its final compression and checksums. check-deb-aot-cache.sh proves the result.
#
# Usage: add-deb-aot-cache.sh <trained image dir> <path-to-deb>
set -euo pipefail

if [[ $# -ne 2 ]]; then
    echo "usage: $0 <trained image dir> <path-to-deb>" >&2
    exit 1
fi
image="$1"
deb="$2"
trained="$image/lib/app"
[[ -f "$trained/amethyst.aot" ]] || { echo "error: no trained AOT cache in $trained" >&2; exit 1; }
[[ -f "$deb" ]] || { echo "error: not a file: $deb" >&2; exit 1; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
dpkg-deb -R "$deb" "$work/pkg"

cfgs=("$work"/pkg/opt/*/lib/app/Amethyst.cfg)
[[ ${#cfgs[@]} -eq 1 && -f "${cfgs[0]}" ]] || { echo "error: expected one Amethyst.cfg in $deb: ${cfgs[*]}" >&2; exit 1; }
cfg="${cfgs[0]}"
app="$(dirname "$cfg")"

differences="$(
    diff -rq --no-dereference "$image/lib/runtime" "$app/../runtime" || true
    diff -rq --no-dereference -x amethyst.aot -x Amethyst.cfg -x '.jpackage.xml' -x '.package' "$trained" "$app" || true
)"
if [[ -n "$differences" ]]; then
    echo "error: $deb and $image are not the same build:" >&2
    head -20 <<< "$differences" >&2
    exit 1
fi

# With no archive to write, the app still uses this property to delete the ~140 MB ones that
# earlier versions of the .deb left in the user's cache folder (StartupArchive).
old_archives="$(grep '^java-options=-Damethyst\.startupArchive=' "$cfg" || true)"
cp "$trained/Amethyst.cfg" "$cfg"
if [[ -n "$old_archives" ]] && ! grep -qF -- "$old_archives" "$cfg"; then
    echo "$old_archives" >> "$cfg"
fi
install -m 644 "$trained/amethyst.aot" "$app/amethyst.aot"
find "$app" -maxdepth 1 -name '*.jar' -exec touch -d @0 {} +

# In KiB, as jpackage and dpkg-gencontrol write it.
size="$(du -k -s --apparent-size --exclude=DEBIAN "$work/pkg" | cut -f1)"
sed -i -E "s/^Installed-Size:.*/Installed-Size: $size/" "$work/pkg/DEBIAN/control"

dpkg-deb --root-owner-group -Znone -b "$work/pkg" "$work/out.deb" > /dev/null
mv -f "$work/out.deb" "$deb"
echo "Added the AOT cache ($(($(stat -c %s "$trained/amethyst.aot") / 1048576)) MB): $deb"
