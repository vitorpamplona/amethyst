#!/usr/bin/env bash
#
# marmot-matrix.sh — one cell of the Amethyst x White Noise suite matrix:
#
#   cell  amy (the account's post-quantum setting)   wn (MDK)
#   A     post-quantum  {0x0001, 0x0020}             classical, v0.23.0
#   B     post-quantum  {0x0001, 0x0020}             post-quantum, master 020739fe (+ local patch)
#   C     classical     {0x0001}                     classical, v0.23.0
#   D     classical     {0x0001}                     post-quantum, master 020739fe (+ local patch)
#
# Usage: ./marmot-matrix.sh --cell A|B|C|D [--ui [SCRIPT]] [--port N] [any headless flag …]
#
# Headless (default) runs marmot-interop-headless.sh with the cell's wn and amy, its own state dir
# (state-matrix-<cell>) and its own relay and Blossom ports, so one cell does not wipe another's
# results. --ui runs the desktop app suite (marmot-ui.sh, or the named marmot-ui-*.sh) the same way,
# its mode (run, start, stop) among the flags: in cells C and D the app turns its post-quantum
# setting off in the UI after sign-up (UI_MX_APP_PQ=off), the way a user makes it classical. 142-146 (tests-matrix.sh) run in the cells
# where they apply: the refusals marmot-spec #565 asks for, which pass as "expected refusal".
#
# The classical amy runs with AMY_MARMOT_CIPHERSUITES=0x0001, which overrides every amy account's
# setting for the run; 142-146 and the device-group accounts (40-54) take the setting instead.
#
# MDK checkouts: MATRIX_WN_CLASSICAL (default state/mdk-v023) and MATRIX_WN_PQ (state/mdk-pq), one
# per side so neither is rebuilt for the other; setup.sh clones a missing one, checks out the pin,
# applies the PQ patch where wn runs 0x0020 and builds once per commit.
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"

MDK_CLASSICAL_PIN="64d29df981a28d20c9280ecf49edb779ec225d73"  # v0.23.0
MDK_PQ_PIN="020739fee6471cea5e0034cb7fee93f4abb69129"         # master on 2026-12-15, PQ by default
WN_CLASSICAL="${MATRIX_WN_CLASSICAL:-$SCRIPT_DIR/state/mdk-v023}"
WN_PQ="${MATRIX_WN_PQ:-$SCRIPT_DIR/state/mdk-pq}"

CELL=""
UI=""
PORT=""
PASS=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --cell) CELL="$2"; shift ;;
    --ui)
      UI="marmot-ui.sh"
      if [[ "${2:-}" == marmot-ui*.sh ]]; then UI="$2"; shift; fi ;;
    --port) PORT="$2"; shift ;;
    -h|--help) sed -n '3,24p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 0 ;;
    *) PASS+=("$1") ;;
  esac
  shift
done

case "$CELL" in
  A) wn="$WN_CLASSICAL"; pin="$MDK_CLASSICAL_PIN"; amy="" ;;
  B) wn="$WN_PQ"; pin="$MDK_PQ_PIN"; amy="" ;;
  C) wn="$WN_CLASSICAL"; pin="$MDK_CLASSICAL_PIN"; amy="0x0001" ;;
  D) wn="$WN_PQ"; pin="$MDK_PQ_PIN"; amy="0x0001" ;;
  *) printf 'usage: %s --cell A|B|C|D [--ui [SCRIPT]] [--port N] [flags…]\n' "$0" >&2; exit 2 ;;
esac

# Each cell gets its own ports (A=1 … D=4), unless --port says: headless relay 8100+n and Blossom
# 8500+n; the UI suites take a block of ten from 7820+10n (relay first, the rest from it).
n=$(( $(printf '%d' "'$CELL") - 64 ))
if [[ -n "$UI" ]]; then
  export RELAY_PORT="${PORT:-$(( 7820 + 10 * n ))}"
else
  export RELAY_PORT="${PORT:-$(( 8100 + n ))}"
  export BLOSSOM_PORT="${BLOSSOM_PORT:-$(( 8500 + n ))}"
fi
export WN_REPO="$wn" MDK_PIN="$pin"
export INTEROP_SUITE="marmot-matrix-$CELL"
export INTEROP_COUNTERPART="MDK wn/wnd $(git -C "$wn" describe --tags --always 2>/dev/null)"
if [[ -n "$amy" ]]; then
  export AMY_MARMOT_CIPHERSUITES="$amy" AMETHYST_MARMOT_CIPHERSUITES="$amy"
else
  unset AMY_MARMOT_CIPHERSUITES AMETHYST_MARMOT_CIPHERSUITES
fi

printf 'matrix cell %s: amy %s, wn %s at %s, relay port %s\n' \
  "$CELL" "${amy:-0x0001,0x0020}" "$wn" "${pin:0:9}" "$RELAY_PORT"

if [[ -n "$UI" ]]; then
  export MARMOT_UI_STATE_DIR="$SCRIPT_DIR/state-matrix-ui-$CELL"
  # The classical app runs on its own setting, turned off in the UI as a user would
  # (marmot-ui-matrix.sh): the env override would lock the switch that ui_50 turns back on.
  if [[ -n "$amy" ]]; then
    unset AMETHYST_MARMOT_CIPHERSUITES
    export UI_MX_APP_PQ=off
  fi
  # The UI suites read their mode (run, start, stop) first; run when none is given.
  mode=run; rest=()
  for a in "${PASS[@]}"; do
    case "$a" in run|start|stop) mode="$a" ;; *) rest+=("$a") ;; esac
  done
  exec "$SCRIPT_DIR/$UI" "$mode" --port "$RELAY_PORT" "${rest[@]}"
fi
export MARMOT_STATE_DIR="$SCRIPT_DIR/state-matrix-$CELL"
exec "$SCRIPT_DIR/marmot-interop-headless.sh" --port "$RELAY_PORT" "${PASS[@]}"
