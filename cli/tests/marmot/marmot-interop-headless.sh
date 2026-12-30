#!/usr/bin/env bash
#
# marmot-interop-headless.sh — zero-prompt, zero-internet interop harness.
#
# Drives Identity A via the `amy` CLI (./gradlew :cli:installDist) and
# Identities B/C via MDK's `wn`/`wnd`. Spins up a local embedded relay
# (`amy serve`, i.e. geode) on ws://127.0.0.2:$RELAY_PORT so nothing ever
# leaves the machine. Matches the 13 test scenarios in marmot-interop.sh but without
# any human prompts — all checks run to completion and the exit code
# reflects pass/fail totals.
#
# Usage: ./marmot-interop-headless.sh [--port N] [--no-build] [--reuse-state]
#                                     [--tests "name ..."]
#
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
TESTS_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
# MARMOT_STATE_DIR gives a run its own state (marmot-matrix.sh: one per cell).
STATE_DIR="${MARMOT_STATE_DIR:-$SCRIPT_DIR/state-headless}"
LOG_DIR="$STATE_DIR/logs"
# A is the amy account inside the fake $HOME=$STATE_DIR layout. B and
# C are wnd (whitenoise) state dirs — different binary, separate
# convention, so they stay as plain $STATE_DIR siblings.
A_DIR="$STATE_DIR/.amy/A"
B_DIR="$STATE_DIR/B"
C_DIR="$STATE_DIR/C"
B_SOCKET="${B_SOCKET:-$B_DIR/wnd.sock}"
C_SOCKET="${C_SOCKET:-$C_DIR/wnd.sock}"

RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

WN_REPO="${WN_REPO:-$SCRIPT_DIR/state/mdk}"

# The post-quantum suite 0x0020 (tests 120-141): amy runs it beside 0x0001 by default, as the
# app does, and wn does when built from an MDK with #4310 (PQ on by default); preflight
# (setup.sh) then applies the local patch patches/mdk-wn-ciphersuites-env.patch, since wn-cli
# has no switch for the suite, and exports WN_SUPPORTED_CIPHERSUITES. The default pin (v0.24.0)
# has it; against v0.23.0 (classical only) those tests skip and the rest show classical wn beside
# PQ amy.
# WN_PQ_SUITES=1 builds an older MDK with its PQ feature instead. MDK_PIN picks the commit;
# AMY_MARMOT_CIPHERSUITES=0x0001 plays a classical-only amy.
if [[ "${WN_PQ_SUITES:-0}" == 1 ]]; then
  export MDK_PIN="${MDK_PIN:-073d7a32d339da9728af47c6c1059fd097a41af0}"
fi
WN_PQ_PATCH="$SCRIPT_DIR/patches/mdk-wn-ciphersuites-env.patch"
WN_BIN="$WN_REPO/target/release/wn"
WND_BIN="$WN_REPO/target/release/wnd"
AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"

# Local relay wiring — the embedded `amy serve` (geode), started on
# $RELAY_PORT by start_local_relay (../headless/helpers.sh). The harness
# never touches the public internet for test traffic; wn/wnd/amy all
# point at this one loopback endpoint.
#
# Bind to 127.0.0.2 rather than 127.0.0.1: Quartz's RelayUrlNormalizer
# strips literal 127.0.0.1 / localhost / 192.168.* out of NIP-17 inbox
# (kind:10050) and KeyPackage (kind:10051) relay-list events as a
# privacy guard, which would silently leave the harness publishing to
# Amethyst's public defaults instead of the loopback. 127.0.0.2 is
# still pure loopback (no network traffic) but isn't on the strip list.
RELAY_HOST="${RELAY_HOST:-127.0.0.2}"
RELAY_DATA="$STATE_DIR/relay"
RELAY_PORT="${RELAY_PORT:-8080}"
RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"

# A loopback Blossom blob store for the encrypted-media tests. Ciphertext only:
# the file key comes from each group's MLS exporter and never reaches it.
BLOSSOM_HOST="${BLOSSOM_HOST:-127.0.0.1}"
BLOSSOM_PORT="${BLOSSOM_PORT:-8456}"
BLOSSOM_URL="http://$BLOSSOM_HOST:$BLOSSOM_PORT"
BLOSSOM_PID=""

NO_BUILD=0
# Every run starts from empty stores. wnd already wipes B's and C's data dirs
# on each start, but A's amy home and the relay's state used to survive,
# and the leftovers are not inert: a KeyPackage A published in an earlier run
# is still on the relay for B to invite with, an old group's kind:445 events
# still arrive and fail to decrypt, and A's cursors still say it has seen them.
# That drift is what made tests 03 and 08 fail on a dirty tree and pass on a
# clean one. Pass --reuse-state when you are deliberately debugging carry-over.
RESET_STATE=1
# Space-separated test function names; empty means the full suite below.
ONLY_TESTS=""

# Required as of MDK 0.9.x. `validate_relay_url` accepts `wss://`
# unconditionally but `ws://` only for a loopback host AND only behind this
# explicit opt-in; without it wnd refuses the harness relay with "invalid relay
# URL" and exits before creating its socket. 127.0.0.2 is inside 127.0.0.0/8 and
# already passes MDK's own loopback test, so the env var is the gate, not the
# address. Exported once here so `wn` and `wnd` both inherit it — `wn` runs the
# same validation on any relay argument.
export WN_ALLOW_LOOPBACK_RELAYS=1
# Same shape for blob stores: wn refuses a loopback Blossom endpoint unless it
# is told this is a dev/test run. The harness's blob store is loopback by
# design — nothing in a test run may leave the machine.
export WN_ALLOW_LOOPBACK_BLOB_ENDPOINTS=1

A_NPUB=""
A_HEX=""
B_NPUB=""
B_HEX=""
C_NPUB=""
C_HEX=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port)      RELAY_PORT="$2"; RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"; shift ;;
    --host)      RELAY_HOST="$2"; RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"; shift ;;
    --no-build)  NO_BUILD=1 ;;
    --reuse-state) RESET_STATE=0 ;;
    --tests)     ONLY_TESTS="$2"; shift ;;
    -h|--help)
      sed -n '3,14p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'
      exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

if [[ $RESET_STATE -eq 1 && -d "$STATE_DIR" ]]; then
  # Keep the log and results history; drop everything that holds protocol
  # state (the relay is in-memory, so wiping its dir just drops its identity).
  #
  # run.env counts as protocol state: it is where tests hand each other group
  # ids. Leaving it behind a wipe leaves ids naming groups nobody is in any
  # more, and a later `--tests` subset that consumes without re-creating then
  # fails on "not a member" for a group id from a previous run.
  # Test 82's member accounts (M/) too: a member that kept an earlier run's group of the same
  # name, holding the same message, joined that one instead and spoke where B is not.
  rm -rf "$STATE_DIR/.amy" "$B_DIR" "$C_DIR" "$RELAY_DATA" "$STATE_DIR/run.env" "$STATE_DIR/M"
fi

mkdir -p "$STATE_DIR" "$LOG_DIR" "$B_DIR/logs" "$C_DIR/logs"
: >"$LOG_FILE"
: >"$RESULTS_FILE"

# Reuse colours / logging / dump_daemon_diagnostics from the interactive harness.
# shellcheck source=../lib.sh
source "$TESTS_DIR/lib.sh"

# shellcheck source=setup.sh
source "$SCRIPT_DIR/setup.sh"
# shellcheck source=../headless/helpers.sh
source "$TESTS_DIR/headless/helpers.sh"
B_SOCKET="$(short_socket_path "$B_SOCKET")"
C_SOCKET="$(short_socket_path "$C_SOCKET")"
# shellcheck source=tests-create.sh
source "$SCRIPT_DIR/tests-create.sh"
# shellcheck source=tests-manage.sh
source "$SCRIPT_DIR/tests-manage.sh"
# shellcheck source=tests-extras.sh
source "$SCRIPT_DIR/tests-extras.sh"
# shellcheck source=tests-media.sh
source "$SCRIPT_DIR/tests-media.sh"
# shellcheck source=tests-mdk014.sh
source "$SCRIPT_DIR/tests-mdk014.sh"
# shellcheck source=tests-mdk018.sh
source "$SCRIPT_DIR/tests-mdk018.sh"
# shellcheck source=tests-tree-reference.sh
source "$SCRIPT_DIR/tests-tree-reference.sh"
# shellcheck source=tests-mdk024.sh
source "$SCRIPT_DIR/tests-mdk024.sh"
# shellcheck source=tests-devices.sh
source "$SCRIPT_DIR/tests-devices.sh"
# shellcheck source=tests-wn-origin.sh
source "$SCRIPT_DIR/tests-wn-origin.sh"
# shellcheck source=tests-pq.sh
source "$SCRIPT_DIR/tests-pq.sh"
# shellcheck source=tests-gaps.sh
source "$SCRIPT_DIR/tests-gaps.sh"
# shellcheck source=tests-pq-suite.sh
source "$SCRIPT_DIR/tests-pq-suite.sh"
# shellcheck source=tests-reinit.sh
source "$SCRIPT_DIR/tests-reinit.sh"
# shellcheck source=tests-pqid.sh
source "$SCRIPT_DIR/tests-pqid.sh"
# shellcheck source=tests-pq-seed.sh
source "$SCRIPT_DIR/tests-pq-seed.sh"
# shellcheck source=tests-matrix.sh
source "$SCRIPT_DIR/tests-matrix.sh"

# Make sure Ctrl+C / SIGTERM / SIGHUP all run the full cleanup path —
# otherwise wnd is nohup'd and keeps running after the script dies,
# and the next run's `ss` check then complains the port is in use.
# Trap INT/TERM/HUP forces `exit`, which triggers the EXIT handler once.
cleanup() {
  local rc=$?
  trap - EXIT INT TERM HUP
  stop_daemons
  stop_device_daemons
  stop_pq_daemons
  stop_blossom
  stop_tree_ref_relay
  stop_local_relay
  print_summary
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

banner "Marmot headless interop harness ($RUN_TS)"
preflight
start_local_relay
start_blossom || true
start_daemon B "$B_DIR" "$B_SOCKET"
start_daemon C "$C_DIR" "$C_SOCKET"
ensure_identity_a
ensure_identity B
ensure_identity C
configure_relays

ALL_TESTS=(
  test_01_keypackage_discovery
  test_02_a_creates_group
  test_03_b_creates_group
  test_04_three_member_group
  test_05_b_adds_a_existing
  test_06_member_removal
  test_07_metadata_rename
  test_08_admin_promote_demote
  test_17_group_image_commit
  test_09_reply_react_unreact
  test_10_concurrent_commits
  test_11_leave_group
  test_12_offline_catchup
  test_13_keypackage_rotation
  test_14_wn_removes_a
  test_15_wn_member_leaves
  test_16_wn_keypackage_rotation
  test_20_avatar_url_amy_to_wn
  test_21_avatar_url_wn_to_amy
  test_22_message_edit_amy_to_wn
  test_23_deletion_amy_to_wn
  test_24_media_v2_amy_to_wn
  test_25_media_v2_wn_to_amy
  test_26_retention_amy_to_wn
  test_27_deletion_wn_to_amy
  test_28_retention_wn_to_amy
  test_29_disband_amy_to_wn
  test_30_wn_commit_after_app_data_update
  test_31_reaction_materializes_on_wn
  test_32_amy_message_after_wn_commit
  test_33_wn_leaves_amy_admin_group
  test_34_amy_removes_last_other_member
  test_35_media_from_an_earlier_epoch_wn_to_amy
  test_36_admin_deletion_amy_to_wn
  test_37_admin_deletion_wn_to_amy
  test_38_thread_message_wn_to_amy
  test_55_message_edit_wn_to_amy
  test_56_retention_set_by_wn
  test_57_disband_wn_to_amy
  test_58_reply_both_ways
  test_59_reactions_and_unreact
  test_60_description_both_ways
  test_61_demote_amy_to_wn
  test_62_invite_decline
  test_63_poll_amy_to_wn
  test_64_png_amy_to_wn
  test_65_multi_attachment_wn_to_amy
  test_147_voice_note_amy_to_wn
  test_148_voice_note_wn_to_amy
  test_66_offline_catch_up_amy_to_wn
  test_67_welcome_routed_to_inbox_relay
  test_70_tree_by_reference_amy_to_wn
  test_71_tree_by_reference_wn_to_amy
  test_72_wn_welcomes_two_invitees
  test_73_wn_adds_amy_as_admin
  test_74_description_both_ways
  test_75_wn_offline_amy_commits
  test_76_poll_amy_to_wn
  test_77_mdk_features_amy_lacks
  test_78_amy_rotates_a_consumed_keypackage
  test_79_group_relays_two_relays
  test_90_keypackages_carry_wrap_keys
  test_91_pq_welcome_amy_to_wn
  test_92_pq_welcome_wn_to_amy
  test_93_pq_welcome_wn_adds_amy_existing
  test_94_pq_welcomes_batched_amy_to_two
  test_81_leave_reads_as_left
  test_83_report_amy_to_wn
  test_84_retention_expiry_both_sides
  test_86_agent_items_both_ways
  test_82_large_group_both_ways
  test_100_invite_split_by_relay_limit
  test_88_tree_blob_reupload_and_delete
  test_87_push_gossip_gap
  test_89_group_image_gap
  test_101_wn_profile_name_reaches_amy
  test_149_poll_change_and_withdraw_amy_to_wn
  test_150_closed_poll_refuses_withdraw
  test_151_group_name_removed_both_ways
  test_152_creator_rows_for_first_member
  test_153_sender_after_commits
  test_40_link_amy_new_to_wn_existing
  test_41_prelink_chat_reaches_amy
  test_45_history_reaches_amy
  test_47_chat_settings_cross
  test_48_read_position_reaches_amy
  test_49_renames_cross
  test_42_link_wn_new_to_amy_existing
  test_44_amy_adds_wn_device_to_chats
  test_46_history_reaches_wn
  test_50_that_was_me_persists
  test_43_amy_removes_wn_device
  test_51_archive_unpins
  test_52_move_amy_device
  test_53_rename_fork_recovers
  test_54_history_blossom_restart_attachment
  test_80_link_rejected_on_amy
  test_85_link_cancelled_by_wn
  # Last: they change C's and amy's post-quantum keys, which peers that pinned
  # the old ones then hold until confirmed.
  test_102_keypackages_carry_pq_proofs
  test_103_own_key_matches_keypackage
  test_104_amy_group_requires_v3
  test_105_wn_group_is_v2
  test_106_enable_v3_in_existing_group
  test_107_wn_commits_in_v3_group
  test_108_amy_adds_c_to_v3_group
  test_109_pins_list_peers
  test_110_peer_key_change_alerts
  test_111_add_with_changed_key_refused
  test_112_welcome_with_changed_key_held
  test_113_confirm_joins_held_group
  test_114_amy_lost_seed_regenerates
  test_115_wn_holds_amys_changed_key
  test_116_wn_enable_v3_gap
  test_117_wn_confirm_gap
  test_118_wn_alerts_gap
  test_119_require_pq_not_admin
)
# 120-141 need the post-quantum suite on both sides (tests-pq-suite.sh, tests-pq-seed.sh); a default run leaves them out.
# 120-123 run before 102: wn B pins amy's post-quantum key, and 114 changes it, which B then
# holds (115) with no CLI verb to confirm it, so a later wn->amy chat (122) never gets a Welcome.
if pq_enabled; then
  _PQ_CHAT_TESTS=(
    test_120_pq_keypackage_slots
    test_121_pq_group_amy_to_wn
    test_122_pq_group_wn_to_amy
    test_123_classical_group_with_pq_wn
    test_154_amy_upgrades_wn_follows
    test_155_wn_upgrades_amy_follows
  )
  _WITH_PQ_CHATS=()
  for _t in "${ALL_TESTS[@]}"; do
    [[ "$_t" == test_102_keypackages_carry_pq_proofs ]] && _WITH_PQ_CHATS+=("${_PQ_CHAT_TESTS[@]}")
    _WITH_PQ_CHATS+=("$_t")
  done
  ALL_TESTS=("${_WITH_PQ_CHATS[@]}")
  ALL_TESTS+=(
    test_124_pq_link_wn_existing_amy_new
    test_125_pq_link_amy_existing_wn_new
    test_126_pq_link_amy_to_amy_and_chat
    test_127_seed_wn_to_amy
    test_128_seed_amy_to_wn
    test_129_seed_chain_converges
    test_130_seed_peer_sees_one_key
    test_131_seed_history_keys_xwing
    test_139_seed_wn_state  # before 132-136 freeze, restart and re-key devices
    test_132_seed_hold
    test_133_seed_classical_device_group
    test_134_seed_amy_lost_seed
    test_135_seed_wn_lost_seed
    test_136_seed_founder_lost_seed
    test_137_seed_link_refusals
    test_138_seed_crafted_gap
    test_140_seed_wn_remove_gap
    test_141_seed_wn_signins_gap
  )
fi

# 142-146: the links and chats the spec forbids between the two sides, where this run's sides
# differ (tests-matrix.sh); a cell with both sides alike runs none.
read -r -a _MX_TESTS <<<"$(matrix_tests | tr '\n' ' ')"
ALL_TESTS+=("${_MX_TESTS[@]}")

# --tests runs a subset in the order given. Most tests read state a previous
# one saved (GROUP_02, GROUP_05, …), so a subset that skips a producer will
# report `skip`, not a false failure.
if [[ -n "$ONLY_TESTS" ]]; then
  read -r -a ALL_TESTS <<<"$ONLY_TESTS"
else
  # A full run produces every prerequisite, so a skip there is a failure that
  # CI would otherwise report as "skipped" (lib.sh record_result).
  export INTEROP_SKIP_AS_FAIL="${INTEROP_SKIP_AS_FAIL:-1}"
fi

for t in "${ALL_TESTS[@]}"; do
  if ! declare -F "$t" >/dev/null; then
    fail_msg "unknown test: $t"
    continue
  fi
  "$t"
done
