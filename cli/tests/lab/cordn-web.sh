#!/usr/bin/env bash
# cordn-web.sh start|stop|status|restart — the Cordn web client's Vite dev server for the interop lab.
#   Serves $LAB/src/cordn-web (a scratch clone carrying the LOCAL, uncommitted
#   patches/cordn-web.patch: every default relay = ws://relay.interop-lab.test:7777, default
#   coordinator = lab-cordn, Blossom/call service = a closed loopback port) on
#   http://127.0.0.1:7860 (--strictPort).  Log: logs/cordn-web.log   pid: data/cordn-web/vite.pid
#   Browsers: cordn-web-open.mjs <CW1|CW2> (isolated persistent Chromium profiles).
set -uo pipefail
LAB="${AMETHYST_LAB_DIR:-${LAB:-$HOME/amethyst-interop-lab}}"
DIR="$LAB/src/cordn-web"
PORT="${CORDN_WEB_PORT:-7860}"
LOG="$LAB/logs/cordn-web.log"
PIDF="$LAB/data/cordn-web/vite.pid"
export PATH="/opt/homebrew/bin:$PATH"
export NO_PROXY='*' no_proxy='*'

alive() { [[ -s "$PIDF" ]] && kill -0 "$(cat "$PIDF")" 2>/dev/null; }
answers() { curl -s --noproxy '*' -o /dev/null --max-time 3 "http://127.0.0.1:$PORT/"; }
patched() { git -C "$DIR" diff --quiet -- src/lib/services/relay-pool.ts && echo "NOT PATCHED" || echo "lab patch applied"; }

case "${1:-status}" in
  start)
    if alive; then echo "already running (pid $(cat "$PIDF")) on http://127.0.0.1:$PORT"; exit 0; fi
    if lsof -nP -iTCP:"$PORT" -sTCP:LISTEN >/dev/null 2>&1; then echo "port $PORT is in use by another process" >&2; exit 1; fi
    if git -C "$DIR" diff --quiet -- src/lib/services/relay-pool.ts; then
      echo "refusing to start: the lab patch is not applied (git -C $DIR apply $LAB/patches/cordn-web.patch)" >&2; exit 1
    fi
    mkdir -p "$(dirname "$PIDF")" "$(dirname "$LOG")"
    ( cd "$DIR" && exec nohup ./node_modules/.bin/vite dev --host 127.0.0.1 --port "$PORT" --strictPort ) >>"$LOG" 2>&1 &
    echo $! >"$PIDF"
    for _ in $(seq 120); do answers && break; sleep 1; done
    if answers; then echo "cordn-web $(git -C "$DIR" rev-parse --short HEAD) ($(patched)) on http://127.0.0.1:$PORT (pid $(cat "$PIDF"), log $LOG)"
    else echo "Vite never answered; see $LOG" >&2; exit 1; fi
    ;;
  stop)
    if alive; then
      pid=$(cat "$PIDF"); pkill -P "$pid" 2>/dev/null; kill "$pid" 2>/dev/null
      for _ in $(seq 10); do kill -0 "$pid" 2>/dev/null || break; sleep 0.5; done
      echo "stopped (pid $pid)"
    else echo "not running"; fi
    rm -f "$PIDF"
    ;;
  restart) "$0" stop; exec "$0" start ;;
  status)
    if alive && answers; then echo "cordn-web running (pid $(cat "$PIDF")) on http://127.0.0.1:$PORT, $(git -C "$DIR" rev-parse --short HEAD), $(patched)"
    elif alive; then echo "cordn-web pid $(cat "$PIDF") alive but http://127.0.0.1:$PORT not answering"; exit 1
    else echo "cordn-web not running"; exit 3; fi
    ;;
  *) echo "usage: $0 start|stop|status|restart" >&2; exit 2 ;;
esac
