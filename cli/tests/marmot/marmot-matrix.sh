#!/usr/bin/env bash
#
# marmot-matrix.sh — one cell of the Amethyst x White Noise suite matrix:
#
#   cell  amy (the account's post-quantum setting)   wn (MDK)
#   A     post-quantum  {0x0001, 0x0020}             classical, v0.23.0
#   B     post-quantum  {0x0001, 0x0020}             post-quantum, master 073d7a32 (+ local patch)
#   C     classical     {0x0001}                     classical, v0.23.0
#   D     classical     {0x0001}                     post-quantum, master 073d7a32 (+ local patch)
#   E     post-quantum  {0x0001, 0x0020}             the released White Noise Android app
#                                                    (android-v2026.11.17): MarmotKit 0.17.0, 4df811ae
#   F     post-quantum  {0x0001, 0x0020}             the released White Noise iOS app (v2026.11.23):
#                                                    MarmotKit 0.19.0, 3fce9546
#   G     post-quantum  {0x0001, 0x0020}             White Noise Android 2026.12.7 (release branch
#                                                    merged into master, untagged): MarmotKit 0.22.0,
#                                                    6ef5a348
#   H     post-quantum  {0x0001, 0x0020}             the released White Noise apps on MarmotKit
#                                                    0.24.0 stable: Android v2026.12.21 (build 32),
#                                                    iOS v2026.12.18; MDK v0.24.0 17ed8861, its
#                                                    ReInit upgrade on as shipped
#
# E, F and G run wn/wnd built at the MDK commit each White Noise release's MarmotKit names (its
# MARMOT_VERSION lock, `mdk-sha`): what a user who installed it runs. E and F are the last tagged
# releases (android-v2026.11.17, iOS v2026.11.23); White Noise's master has since merged release
# branches for Android 2026.12.7 (G) and iOS 2026.12.09, whose MDK v0.23.0 is cell A's. All predate
# PQ by default, so wn there is classical and the PQ tests skip. H is the first release on MDK 0.24
# (iOS v2026.12.18, Android v2026.12.21, the lock files agreeing on 17ed8861): PQ by default and the
# v3 account proof (0x8011). B and D keep wn from upgrading a group by ReInit on its own; H runs wn
# as the apps ship it, its upgrade on (MarmotAppConfig: both ReInit tiers), which starts once every
# leaf advertises 0x8010 and 0x0020, as amy's PQ leaves do: test 155 (tests-reinit.sh) checks amy
# follows it, test 154 the other way. The local patch still sets wn's ciphersuites.
#
# Usage: ./marmot-matrix.sh --cell A|B|C|D|E|F|G|H [--ui [SCRIPT]] [--port N] [any headless flag …]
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
# MDK checkouts: MATRIX_WN_CLASSICAL (default state/mdk-v023), MATRIX_WN_PQ (state/mdk-pq),
# MATRIX_WN_ANDROID (state/mdk-wn-android), MATRIX_WN_IOS (state/mdk-wn-ios),
# MATRIX_WN_ANDROID_DEC (state/mdk-wn-android-dec) and MATRIX_WN_V024 (state/mdk-wn-v024), one per
# pin so none is rebuilt for another; setup.sh clones a missing one, checks out the pin,
# applies the PQ patch where wn runs 0x0020 and builds once per commit.
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"

MDK_CLASSICAL_PIN="64d29df981a28d20c9280ecf49edb779ec225d73"  # v0.23.0
MDK_PQ_PIN="073d7a32d339da9728af47c6c1059fd097a41af0"         # master on 2026-12-18, PQ by default
WN_CLASSICAL="${MATRIX_WN_CLASSICAL:-$SCRIPT_DIR/state/mdk-v023}"
WN_PQ="${MATRIX_WN_PQ:-$SCRIPT_DIR/state/mdk-pq}"
# The MDK commits the store releases of White Noise ship (their MarmotKit MARMOT_VERSION lock).
MDK_WN_ANDROID_PIN="4df811aea99269b437a6023be9446a5141e93cbe"  # marmotkit-v0.17.0, android-v2026.11.17
MDK_WN_IOS_PIN="3fce95465cdea1edc8456dbd1c6691d1c8dc1f2e"      # marmotkit-v0.19.0, iOS v2026.11.23
MDK_WN_ANDROID_DEC_PIN="6ef5a3480b93e1f7ba7ab2f12b997b6ce535b91b"  # marmotkit-v0.22.0, Android 2026.12.7
WN_ANDROID="${MATRIX_WN_ANDROID:-$SCRIPT_DIR/state/mdk-wn-android}"
WN_IOS="${MATRIX_WN_IOS:-$SCRIPT_DIR/state/mdk-wn-ios}"
WN_ANDROID_DEC="${MATRIX_WN_ANDROID_DEC:-$SCRIPT_DIR/state/mdk-wn-android-dec}"
# White Noise iOS v2026.12.18 and Android v2026.12.21: MarmotKit 0.24.0, the first on MDK 0.24.
MDK_WN_V024_PIN="17ed88612429cab69d16886fd2660a4572bbfd75"     # v0.24.0, marmotkit-v0.24.0
WN_V024="${MATRIX_WN_V024:-$SCRIPT_DIR/state/mdk-wn-v024}"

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
    -h|--help) sed -n '3,47p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'; exit 0 ;;
    *) PASS+=("$1") ;;
  esac
  shift
done

case "$CELL" in
  A) wn="$WN_CLASSICAL"; pin="$MDK_CLASSICAL_PIN"; amy="" ;;
  B) wn="$WN_PQ"; pin="$MDK_PQ_PIN"; amy="" ;;
  C) wn="$WN_CLASSICAL"; pin="$MDK_CLASSICAL_PIN"; amy="0x0001" ;;
  D) wn="$WN_PQ"; pin="$MDK_PQ_PIN"; amy="0x0001" ;;
  E) wn="$WN_ANDROID"; pin="$MDK_WN_ANDROID_PIN"; amy="" ;;
  F) wn="$WN_IOS"; pin="$MDK_WN_IOS_PIN"; amy="" ;;
  G) wn="$WN_ANDROID_DEC"; pin="$MDK_WN_ANDROID_DEC_PIN"; amy="" ;;
  H) wn="$WN_V024"; pin="$MDK_WN_V024_PIN"; amy=""; export WN_REINIT_AUTO_UPGRADE=1 ;;
  *) printf 'usage: %s --cell A|B|C|D|E|F|G|H [--ui [SCRIPT]] [--port N] [flags…]\n' "$0" >&2; exit 2 ;;
esac

# Each cell gets its own ports (A=1 … H=8), unless --port says: headless relay 8100+n and Blossom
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
# MATRIX_STATE_DIR runs a second variant of a cell (other env) beside the first.
export MARMOT_STATE_DIR="${MATRIX_STATE_DIR:-$SCRIPT_DIR/state-matrix-$CELL}"
exec "$SCRIPT_DIR/marmot-interop-headless.sh" --port "$RELAY_PORT" "${PASS[@]}"
