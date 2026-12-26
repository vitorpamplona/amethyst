#!/usr/bin/env bash
# staircase.sh start|stop|status — serves the Staircase web build (apps/staircase, commit 7591d138 +
# LOCAL patches/staircase.patch: every default relay = ws://relay.interop-lab.test:7777, default
# coordinator = lab-cordn, Blossom/push/call/release-check = closed port 127.0.0.1:9, no default
# welcome chat) on http://127.0.0.1:7880. Browsers: staircase-open.mjs <SC1|SC2>.
LAB="${AMETHYST_LAB_DIR:-${LAB:-$HOME/amethyst-interop-lab}}"; DIR="$LAB/apps/staircase/app-web/build/dist/web"
PIDF="$LAB/data/staircase/http.pid"; LOG="$LAB/logs/staircase-http.log"; PORT=7880
alive() { [[ -s "$PIDF" ]] && kill -0 "$(cat "$PIDF")" 2>/dev/null; }
case "${1:-status}" in
  start) alive && { echo "already running"; exit 0; }
    git -C "$LAB/apps/staircase" diff --quiet && { echo "refusing: lab patch not applied" >&2; exit 1; }
    mkdir -p "$(dirname "$PIDF")"
    nohup python3 -I -m http.server "$PORT" --bind 127.0.0.1 -d "$DIR" >>"$LOG" 2>&1 & echo $! >"$PIDF"; sleep 1; echo "serving $DIR on http://127.0.0.1:$PORT (pid $(cat "$PIDF"))" ;;
  stop) alive && kill "$(cat "$PIDF")" && echo stopped || echo "not running" ;;
  *) alive && echo "running (pid $(cat "$PIDF"))" || echo "not running" ;;
esac
