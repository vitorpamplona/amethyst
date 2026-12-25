#!/usr/bin/env bash
#
# offscreen.sh — drive a desktop window drawn off screen (AMETHYST_OFFSCREEN=1), through the
# protocol in codingAgents/…/devices/desktop/OffscreenProtocol.kt.
#
#   offscreen.sh tap X Y           tap at full-resolution frame pixels (not a thumbnail's)
#   offscreen.sh down|move|up X Y  one pointer step (a drag: down, move…, up)
#   offscreen.sh type TEXT         paste TEXT (sent as the POST body: any character goes)
#   offscreen.sh key NAME          a key: enter, tab, escape, backspace, …
#   offscreen.sh shot [FILE] [CROP_H]   save the frame as PNG (default $LAB/logs/<WIN>full.png); with
#                                  ffmpeg and CROP_H, also FILE-crop<offset>.png slices of that height
#   offscreen.sh size              the frame size, "W H"
#
# Which window: WIN=<name> reads $AMETHYST_LAB_DIR/desktop/<name>/agents/offscreen/*.json (lab.sh's
# layout); or OFFSCREEN_JSON=<registration file>. There is no wheel event: a window that must show
# more starts taller (lab.sh LAB_BOUNDS="40 60 1380 5200").
set -uo pipefail
LAB="${AMETHYST_LAB_DIR:-$HOME/amethyst-interop-lab}"
WIN="${WIN:-A1}"
J="${OFFSCREEN_JSON:-$(ls "$LAB/desktop/$WIN/agents/offscreen/"*.json 2>/dev/null | head -1)}"
[[ -r "$J" ]] || { echo "no off-screen registration for $WIN (OFFSCREEN_JSON or $LAB/desktop/$WIN/agents/offscreen/)" >&2; exit 2; }
PORT=$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["port"])' "$J")
TOK=$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["token"])' "$J")
c() { curl -sf --noproxy '*' -H "X-Amethyst-Token: $TOK" "$@"; }
BASE="http://127.0.0.1:$PORT"

case "${1:-}" in
  tap)  c -X POST "$BASE/pointer?action=down&x=$2&y=$3" >/dev/null; sleep 0.08
        c -X POST "$BASE/pointer?action=up&x=$2&y=$3" >/dev/null ;;
  down|move|up) c -X POST "$BASE/pointer?action=$1&x=$2&y=$3" >/dev/null ;;
  type) printf '%s' "$2" | c -X POST --data-binary @- "$BASE/type" >/dev/null ;;
  key)  c -X POST "$BASE/key?name=$2" >/dev/null ;;
  size) c "$BASE/size"; echo ;;
  shot)
    out="${2:-$LAB/logs/${WIN}full.png}"; mkdir -p "$(dirname "$out")"
    c "$BASE/frame" >"$out" || { echo "no frame" >&2; exit 1; }
    if [[ -n "${3:-}" ]] && command -v ffmpeg >/dev/null; then
      read -r w h < <(c "$BASE/size")
      for ((o = 0; o < h; o += $3)); do
        ffmpeg -loglevel error -y -i "$out" -vf "crop=$w:min($3\,ih-$o):0:$o" "${out%.png}-crop$o.png"
      done
    fi
    echo "$out" ;;
  *) sed -n '3,17p' "$0"; exit 2 ;;
esac
