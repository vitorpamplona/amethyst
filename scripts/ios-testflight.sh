#!/usr/bin/env bash
# Build the iOS app for a release tag on this Mac and upload it to App Store Connect, where it lands
# in TestFlight. Submitting it for App Review stays a step in App Store Connect
# (apps/iosApp/store/README.md, "Each release").
#
# Why not CI: the release link of AmethystKit needs a 10 GB heap, its JVM peaks near 11.6 GB and
# clang near 10 GB after it. GitHub's 7 GB macos-latest runs out of heap or thrashes in GC, and the
# paid 14 GB macos-15-xlarge spent an hour paging without reaching clang. A Mac with 32 GB or more
# links it in about 40 minutes.
#
# Usage: scripts/ios-testflight.sh <tag> [--no-upload]
#   e.g. scripts/ios-testflight.sh v1.22.2
#   --no-upload  build, sign and export the .ipa, and stop before the upload.
#
# One-time setup (RELEASE_OPS.md, "App Store (iOS)"):
#   - Xcode (the version in tools/arti-build/IOS_XCODE_VERSION, or a current one) and xcodegen.
#   - The App Store Connect API key at ~/.appstoreconnect/private_keys/AuthKey_<key id>.p8.
#   - ~/.appstoreconnect/amethyst-ios.env holding
#       APPLE_TEAM_ID=...   ASC_KEY_ID=...   ASC_ISSUER_ID=...
#     (or those three in the environment).
#
# Optional environment:
#   AMETHYST_IOS_BUILD_NUMBER   CFBundleVersion; default appCode.MMDDHHMM (UTC), so a second upload
#                               of the same version is still a newer build.
#   AMETHYST_IOS_IN_APP_WALLETS true to offer the Cashu and on-chain wallets (organization accounts
#                               only, App Store guideline 3.1.5(i)); default false.
#   AMETHYST_IOS_HEAP           the Gradle daemon heap for the link; default -Xmx24g.
set -euo pipefail

die() {
    echo "error: $*" >&2
    exit 1
}

TAG="${1:-}"
[[ -n "$TAG" ]] || die "usage: $0 <tag> [--no-upload]"
UPLOAD=1
case "${2:-}" in
    "") ;;
    --no-upload) UPLOAD=0 ;;
    *) die "unknown option: $2" ;;
esac

# "Amethyst: Nostr Client" in App Store Connect (App Information > Apple ID); not a secret.
APPLE_ID=6843478709

CONF="${AMETHYST_IOS_ENV:-$HOME/.appstoreconnect/amethyst-ios.env}"
# shellcheck source=/dev/null
[[ -f "$CONF" ]] && source "$CONF"
[[ -n "${APPLE_TEAM_ID:-}" && -n "${ASC_KEY_ID:-}" && -n "${ASC_ISSUER_ID:-}" ]] ||
    die "set APPLE_TEAM_ID, ASC_KEY_ID and ASC_ISSUER_ID in $CONF or the environment"
KEY="$HOME/.appstoreconnect/private_keys/AuthKey_${ASC_KEY_ID}.p8"
[[ -f "$KEY" ]] || die "no App Store Connect key at $KEY"
command -v xcodegen >/dev/null || die "xcodegen is missing (brew install xcodegen)"

REPO="$(git rev-parse --show-toplevel)"
git -C "$REPO" rev-parse -q --verify "refs/tags/$TAG" >/dev/null || die "no tag $TAG here (git fetch --tags)"

# A clean checkout of the tag, whatever this one holds. The .ipa and the dSYMs stay in build/.
OUT="$REPO/build/ios-testflight/$TAG"
WORK="$(mktemp -d)/amethyst-$TAG"
cleanup() {
    git -C "$REPO" worktree remove --force "$WORK" 2>/dev/null || true
}
trap cleanup EXIT
git -C "$REPO" worktree add -q --detach "$WORK" "$TAG"
rm -rf "$OUT"
mkdir -p "$OUT"
cd "$WORK"

CODE=$(sed -n 's/^appCode = "\(.*\)"$/\1/p' gradle/libs.versions.toml)
export AMETHYST_IOS_BUILD_NUMBER="${AMETHYST_IOS_BUILD_NUMBER:-$CODE.$(date -u +%m%d%H%M)}"
export AMETHYST_IOS_IN_APP_WALLETS="${AMETHYST_IOS_IN_APP_WALLETS:-false}"
HEAP="${AMETHYST_IOS_HEAP:--Xmx24g}"
echo "==> $TAG, build $AMETHYST_IOS_BUILD_NUMBER, wallets $AMETHYST_IOS_IN_APP_WALLETS, into $OUT"

tools/webrtc-ios/fetch-webrtc-ios.sh

# Linked first with the big heap. Xcode's pre-build step runs Gradle again
# (embedAndSignAppleFrameworkForXcode) and finds it up to date; GRADLE_OPTS gives that Gradle the
# same heap in case it links again, since ~/.gradle/gradle.properties overrides a project setting.
export GRADLE_OPTS="-Dorg.gradle.jvmargs=$HEAP"
echo "==> linking AmethystKit (about 40 minutes)"
./gradlew -Dorg.gradle.jvmargs="$HEAP" :iosApp:linkReleaseFrameworkIosArm64

# Archived unsigned: automatic signing at archive time signs for development, which needs a
# registered device ("Your team has no devices"), and Automatic refuses a manually set distribution
# identity. The export signs it for App Store distribution.
echo "==> archiving"
(cd apps/iosApp/xcode && xcodegen)
xcodebuild \
    -project apps/iosApp/xcode/Amethyst.xcodeproj \
    -scheme Amethyst \
    -configuration Release \
    -destination 'generic/platform=iOS' \
    -archivePath "$OUT/Amethyst.xcarchive" \
    DEVELOPMENT_TEAM="$APPLE_TEAM_ID" \
    CODE_SIGN_STYLE=Automatic \
    CODE_SIGNING_ALLOWED=NO \
    archive

# Homebrew stays off the PATH from here: Xcode's /usr/bin/rsync starts its other end from the PATH,
# and Homebrew's rsync rejects Apple's -E, which fails the export with "Copy failed".
export PATH=/usr/bin:/bin:/usr/sbin:/sbin

echo "==> signing and exporting"
OPTIONS="$OUT/ExportOptions.plist"
cp apps/iosApp/xcode/ExportOptions.plist "$OPTIONS"
# Always to a local .ipa: tags before v1.22.2 still say destination upload, which would upload from
# the export, --no-upload or not.
/usr/libexec/PlistBuddy -c "Set :destination export" "$OPTIONS"
/usr/libexec/PlistBuddy -c "Add :teamID string $APPLE_TEAM_ID" "$OPTIONS"
xcodebuild \
    -exportArchive \
    -archivePath "$OUT/Amethyst.xcarchive" \
    -exportOptionsPlist "$OPTIONS" \
    -exportPath "$OUT" \
    -allowProvisioningUpdates \
    -authenticationKeyPath "$KEY" \
    -authenticationKeyID "$ASC_KEY_ID" \
    -authenticationKeyIssuerID "$ASC_ISSUER_ID"

INFO="$OUT/Amethyst.xcarchive/Products/Applications/Amethyst.app/Info.plist"
VERSION=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$INFO")
BUILD=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleVersion' "$INFO")

if [[ "$UPLOAD" -eq 0 ]]; then
    echo "==> not uploaded (--no-upload): $OUT/Amethyst.ipa, $VERSION ($BUILD)"
    exit 0
fi

# Not xcodebuild's own upload: it and `altool --upload-app` find the app through App Store Connect's
# app list (GET /v1/apps), which answers this account with HTTP 500. With the Apple ID, altool
# skips that lookup.
echo "==> uploading $VERSION ($BUILD)"
xcrun altool --upload-package "$OUT/Amethyst.ipa" -t ios \
    --apple-id "$APPLE_ID" \
    --bundle-id "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$INFO")" \
    --bundle-version "$BUILD" \
    --bundle-short-version-string "$VERSION" \
    --apiKey "$ASC_KEY_ID" \
    --apiIssuer "$ASC_ISSUER_ID"

echo "==> uploaded $VERSION ($BUILD). App Store Connect emails when it has processed it (10 to 30 minutes)."
echo "    dSYMs: $OUT/Amethyst.xcarchive/dSYMs"
