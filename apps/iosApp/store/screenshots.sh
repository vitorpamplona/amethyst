#!/usr/bin/env bash
# Takes the App Store screenshots on the simulators and writes one folder per App Store Connect
# slot, ready to drag in. macOS only.
#
#   apps/iosApp/store/screenshots.sh path/to/Amethyst.app ["iPhone device name"] ["iPad device name"] [--light]
#
# Build the app for the simulator first, signed (Xcode's default "Sign to Run Locally", not
# CODE_SIGNING_ALLOWED=NO): an unsigned build cannot use the Keychain, so login fails with
# "Keychain read failed: OSStatus -34018". The .app is under
# DerivedData/…/Build/Products/Debug-iphonesimulator/.
#
# The script boots each simulator in dark mode (--light keeps light), sets the status bar App Store
# marketing asks for (9:41, full signal and Wi-Fi, a full battery that is not charging), installs
# and opens the app, then saves a screenshot each time you press Enter, until you type q. Navigate
# the app on the simulator between shots, or drive it with idb.
#
# App Store Connect rejects images with an alpha channel ("File dimensions are invalid"), and the
# simulator saves PNGs with one, so every shot is written as a JPEG. Output, in apps/iosApp/store/screenshots/:
#   iPhone_6.9/  1320 x 2868, the shots as taken (iPhone 17 Pro Max)
#   iPhone_6.3/  1206 x 2622, scaled from 6.9 (same aspect ratio)
#   iPhone_6.5/  1284 x 2778, scaled to 1284 wide, 12 px cropped off the bottom
#   iPad_13/     2064 x 2752, the shots as taken (iPad Pro 13-inch)
set -euo pipefail

LIGHT=0
ARGS=()
for a in "$@"; do
  if [ "$a" = "--light" ]; then LIGHT=1; else ARGS+=("$a"); fi
done
APP="${ARGS[0]:?usage: screenshots.sh path/to/Amethyst.app [iphone-name] [ipad-name] [--light]}"
IPHONE="${ARGS[1]:-iPhone 17 Pro Max}"
IPAD="${ARGS[2]:-iPad Pro 13-inch (M5)}"
# Read from the app: a Debug build is com.vitorpamplona.amethyst.ios.debug.
BUNDLE_ID=$(/usr/libexec/PlistBuddy -c "Print :CFBundleIdentifier" "$APP/Info.plist")
OUT="$(cd "$(dirname "$0")" && pwd)/screenshots"

udid_of() {
  xcrun simctl list devices available -j |
    python3 -c 'import json,sys; name=sys.argv[1]; d=json.load(sys.stdin)["devices"]; print(next((x["udid"] for r in d.values() for x in r if x["name"]==name), ""))' "$1"
}

# PNG with alpha in, JPEG without alpha out.
to_jpeg() {
  sips -s format jpeg -s formatOptions 95 "$1" --out "$2" >/dev/null
}

shoot() {
  local name="$1" dir="$2" prefix="$3" udid
  udid=$(udid_of "$name")
  if [ -z "$udid" ]; then
    echo "No available simulator named \"$name\". These exist:" >&2
    xcrun simctl list devices available | grep -E "iPhone|iPad" >&2
    exit 1
  fi
  xcrun simctl boot "$udid" 2>/dev/null || true
  xcrun simctl bootstatus "$udid" -b >/dev/null
  open -a Simulator --args -CurrentDeviceUDID "$udid" 2>/dev/null || true
  if [ "$LIGHT" = 1 ]; then xcrun simctl ui "$udid" appearance light; else xcrun simctl ui "$udid" appearance dark; fi
  xcrun simctl status_bar "$udid" override --time 9:41 --dataNetwork wifi --wifiMode active --wifiBars 3 \
    --cellularMode active --cellularBars 4 --batteryState discharging --batteryLevel 100
  xcrun simctl install "$udid" "$APP"
  xcrun simctl launch "$udid" "$BUNDLE_ID" >/dev/null

  mkdir -p "$dir"
  local tmp n=1
  tmp=$(mktemp -d)
  echo "== $name: press Enter to take a screenshot, q then Enter to move on"
  while true; do
    read -r answer
    [ "$answer" = "q" ] && break
    local file
    file=$(printf '%s/%s_%02d.jpg' "$dir" "$prefix" "$n")
    xcrun simctl io "$udid" screenshot --type=png "$tmp/shot.png" >/dev/null
    to_jpeg "$tmp/shot.png" "$file"
    echo "saved $file"
    n=$((n + 1))
  done
  rm -rf "$tmp"
  xcrun simctl status_bar "$udid" clear
}

shoot "$IPHONE" "$OUT/iPhone_6.9" iphone69
shoot "$IPAD" "$OUT/iPad_13" ipad13

# The smaller iPhone slots, from the 6.9-inch shots.
mkdir -p "$OUT/iPhone_6.3" "$OUT/iPhone_6.5"
tmp=$(mktemp -d)
for f in "$OUT"/iPhone_6.9/iphone69_*.jpg; do
  [ -e "$f" ] || continue
  n=$(basename "$f" .jpg); n=${n#iphone69_}
  sips -z 2622 1206 "$f" --out "$tmp/63.jpg" >/dev/null
  to_jpeg "$tmp/63.jpg" "$OUT/iPhone_6.3/iphone63_$n.jpg"
  sips --resampleWidth 1284 "$f" --out "$tmp/65.jpg" >/dev/null
  sips -c 2778 1284 --cropOffset 0 0 "$tmp/65.jpg" --out "$tmp/65c.jpg" >/dev/null
  to_jpeg "$tmp/65c.jpg" "$OUT/iPhone_6.5/iphone65_$n.jpg"
done
rm -rf "$tmp"
echo "Done: $OUT"
