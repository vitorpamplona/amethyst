#!/usr/bin/env bash
# Finishes jpackage's amy .deb: adds /usr/bin/amy, so `amy` is on the PATH, as a file dpkg owns and
# removes; and gives the jars the time the image's AOT cache was trained with, which jpackage's copy
# reset (dpkg installs a file with the time its package gives). The .rpm does both in its spec
# (cli/build.gradle.kts, amyRpmSpec).
#
# Usage: finish-amy-deb.sh <trained image dir> <path-to-deb> <wrapper to install as /usr/bin/amy>
set -euo pipefail

[[ $# -eq 3 && -f "$1/lib/amy.aot" && -f "$2" && -f "$3" ]] ||
    { echo "usage: $0 <trained image dir> <path-to-deb> <wrapper>" >&2; exit 1; }
image="$1"
deb="$2"
wrapper="$3"

# The compression the package came with: a zstd .deb stays one.
case "$(ar t "$deb" | grep '^data\.tar')" in
    *.zst) compression=zstd ;;
    *.xz) compression=xz ;;
    *) echo "error: unexpected payload in $deb" >&2; exit 1 ;;
esac

work="$(mktemp -d)"
trap 'rm -rf "${work:?}"' EXIT
dpkg-deb -R "$deb" "$work/pkg"
app="$work/pkg/opt/amy/lib/app"

# The JVM would silently skip the cache with any other jar or runtime. (diff follows links: jpackage
# links the licence files that are the same in many modules.)
differences="$(
    diff -rq "$image/runtime" "$app/../runtime" || true
    diff -rq -x amy.cfg -x '.jpackage.xml' -x '.package' "$image/lib" "$app" || true
)"
if [[ -n "$differences" ]]; then
    echo "error: $deb and $image are not the same build:" >&2
    head -20 <<< "$differences" >&2
    exit 1
fi

find "$app" -maxdepth 1 -name '*.jar' -exec touch -d @0 {} +
install -D -m 755 "$wrapper" "$work/pkg/usr/bin/amy"

# In KiB, as jpackage and dpkg-gencontrol write it.
size="$(du -k -s --apparent-size --exclude=DEBIAN "$work/pkg" | cut -f1)"
sed -i -E "s/^Installed-Size:.*/Installed-Size: $size/" "$work/pkg/DEBIAN/control"
if [[ -f "$work/pkg/DEBIAN/md5sums" ]]; then
    (cd "$work/pkg" && find . -path ./DEBIAN -prune -o -type f -printf '%P\0' | sort -z | xargs -0 md5sum) > "$work/md5sums"
    mv -f "$work/md5sums" "$work/pkg/DEBIAN/md5sums"
fi

dpkg-deb --root-owner-group "-Z$compression" -b "$work/pkg" "$work/out.deb" > /dev/null
mv -f "$work/out.deb" "$deb"
echo "Added /usr/bin/amy and the AOT cache's jar times: $deb"
