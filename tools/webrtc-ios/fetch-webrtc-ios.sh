#!/bin/sh
# Downloads the prebuilt WebRTC framework the iOS app's calls run on, checks it against the pinned
# SHA-256, and unpacks it to tools/webrtc-ios/out/WebRTC.xcframework (git ignores out/). Nothing of
# it is committed. Runs from :iosApp:fetchWebRtcIos (before the cinterop) and from XcodeGen's
# preGenCommand (before Xcode resolves the framework); a second run with the same pin does nothing.
#
# Source: https://github.com/stasel/WebRTC, Google's WebRTC built unmodified for iOS and macOS by a
# public GitHub Actions workflow. License: BSD-3-Clause (the repo's LICENSE.md, and the WebRTC
# project's own BSD-3-Clause text in WebRTC.xcframework/LICENSE). See README.md beside this script.
set -eu

VERSION=157.0.0
URL="https://github.com/stasel/WebRTC/releases/download/${VERSION}/WebRTC-M157.xcframework.zip"
# The same checksum stasel/WebRTC's Package.swift pins for this release (SwiftPM's is a SHA-256).
SHA256=ffb1221be2138ecc6bc92300ae4f0157e18694d652db9921e4251992ea91a328

cd "$(dirname "$0")"
OUT=out
STAMP="$OUT/WebRTC.xcframework/.amethyst-version"

if [ -f "$STAMP" ] && [ "$(cat "$STAMP")" = "$VERSION $SHA256" ]; then
  exit 0
fi

mkdir -p "$OUT"
ZIP="$OUT/WebRTC-$VERSION.xcframework.zip"
if [ ! -f "$ZIP" ]; then
  echo "Downloading WebRTC $VERSION for iOS"
  curl --fail --location --silent --show-error --retry 3 --output "$ZIP.part" "$URL"
  mv "$ZIP.part" "$ZIP"
fi

if command -v shasum >/dev/null 2>&1; then
  ACTUAL=$(shasum -a 256 "$ZIP" | cut -d' ' -f1)
else
  ACTUAL=$(sha256sum "$ZIP" | cut -d' ' -f1)
fi
if [ "$ACTUAL" != "$SHA256" ]; then
  echo "WebRTC download does not match the pinned SHA-256 (got $ACTUAL, want $SHA256)" >&2
  rm -f "$ZIP"
  exit 1
fi

rm -rf "$OUT/WebRTC.xcframework"
# ditto keeps the macOS slices' framework symlinks; unzip is the fallback off macOS.
if command -v ditto >/dev/null 2>&1; then
  ditto -x -k "$ZIP" "$OUT"
else
  unzip -q "$ZIP" -d "$OUT"
fi
echo "$VERSION $SHA256" > "$STAMP"
echo "WebRTC $VERSION ready in tools/webrtc-ios/$OUT/WebRTC.xcframework"
