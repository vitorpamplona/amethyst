#!/usr/bin/env bash
#
# cashu-mints-headless.sh — amy's NIP-60 wallet against real Cashu mint implementations,
# each on its fake Lightning backend (invoices pay themselves, no real sats), over the
# embedded `amy serve` relay. No public mint, no public relay.
#
# Mints, each optional (a mint that is not given is skipped):
#   --nutshell BIN_DIR      a Nutshell install (the directory holding its `mint` script)
#   --old-nutshell BIN_DIR  a Nutshell before 0.19 (answers a reused output with 10002)
#   --cdk BIN               a cdk-mintd binary built with the fakewallet feature
#
# For every mint, one wallet key used from several installs (separate $HOMEs, as a phone
# and a laptop, or a reinstall, would):
#   mint            alice mints 128 sats (NUT-04)
#   second-install  alice2 spends without aligning her NUT-13 counter first: the mint
#                   refuses outputs alice signed, the wallet rescans (NUT-09) and retries
#   settle          alice3's `cashu sync` aligns her counter, publishes nothing, and
#                   counts alice2's unredeemed token as unheld; a second sync asks nothing
#   token-redeem    bob redeems alice2's token: the settle did not take it back
#   stale-mint      alice4 (unaligned) completes a paid mint quote: the refusal is
#                   retried on fresh slots, never read as "quote already issued"
#   melt            alice4 pays an invoice of another mint (NUT-05, change by NUT-08)
#   restore         alice5's "Recover from seed" finds the token alice4 never sent
#
# With a second mint to take invoices from, a payment the mint's Lightning leaves pending
# or fails (Nutshell: a mint started that way; cdk: told by the invoice's description):
#   pending         `send ln` ends `payment_unconfirmed`, and the sats in flight are not
#                   counted twice
#   failed          `send ln` ends `payment_failed`, and every sat is back
#
# Usage: ./cashu-mints-headless.sh [--no-build] [--relay-port N]
#          [--nutshell DIR] [--old-nutshell DIR] [--cdk BIN]
#
set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-cashu-mints"
LOG_DIR="$STATE_DIR/logs"

RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
NO_BUILD=0
RELAY_HOST=127.0.0.2
RELAY_PORT=7795
NUTSHELL_BIN=""
OLD_NUTSHELL_BIN=""
CDK_BIN=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --relay-port) RELAY_PORT="$2"; shift ;;
    --nutshell) NUTSHELL_BIN="$2"; shift ;;
    --old-nutshell) OLD_NUTSHELL_BIN="$2"; shift ;;
    --cdk) CDK_BIN="$2"; shift ;;
    -h|--help)
      sed -n '3,34p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'
      exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR"
: >"$LOG_FILE"
: >"$RESULTS_FILE"

# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"
# shellcheck source=../headless/helpers.sh
source "$SCRIPT_DIR/../headless/helpers.sh"

command -v jq >/dev/null || { fail_msg "jq is required"; exit 1; }
command -v curl >/dev/null || { fail_msg "curl is required"; exit 1; }

if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 \
    || { fail_msg "gradle :cli:installDist failed"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary missing at $AMY_BIN"; exit 1; }

# --- mints -------------------------------------------------------------------

MINT_PIDS=()

# wait_for_mint URL PID_FILE LOG — 0 once /v1/info answers, 1 when it never does.
wait_for_mint() {
  local url="$1" pid_file="$2" log="$3" deadline=$(( $(date +%s) + 90 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    curl -sSf -m 2 "$url/v1/info" >/dev/null 2>&1 && return 0
    kill -0 "$(cat "$pid_file")" 2>/dev/null || break
    sleep 0.5
  done
  warn "mint $url never came up; last lines of $log:"
  tail -n 15 "$log" | sed 's/^/  /' >&2
  return 1
}

# start_nutshell NAME PORT BIN_DIR [VAR=VALUE ...] — a Nutshell mint on FakeWallet.
start_nutshell() {
  local name="$1" port="$2" bin="$3" dir="$STATE_DIR/mints/$1"
  shift 3
  mkdir -p "$dir"
  port_in_use "$port" && { warn "port $port already in use"; return 1; }
  (
    cd "$dir" || exit 1
    # Nutshell's settings read VERSION (and much else) from the environment, and the nightly
    # runner exports VERSION for its report: a non-numeric one stops the mint at startup.
    nohup env -u VERSION -u REF \
      MINT_PRIVATE_KEY="amy-interop-$name" \
      MINT_LISTEN_HOST=127.0.0.1 MINT_LISTEN_PORT="$port" \
      MINT_DATABASE="$dir/data" \
      MINT_BACKEND_BOLT11_SAT=FakeWallet \
      FAKEWALLET_DELAY_INCOMING_PAYMENT=0 FAKEWALLET_DELAY_OUTGOING_PAYMENT=0 \
      "$@" "$bin/mint" >"$dir/mint.log" 2>&1 &
    echo "$!" >"$dir/pid"
  )
  MINT_PIDS+=("$dir/pid")
  wait_for_mint "http://127.0.0.1:$port" "$dir/pid" "$dir/mint.log"
}

# start_cdk NAME PORT BIN — cdk-mintd on its fake wallet. cdk-mintd 0.18 keeps its
# configuration in the database (`config init`), and takes the mnemonic only as a secret
# reference.
start_cdk() {
  local name="$1" port="$2" bin="$3" dir="$STATE_DIR/mints/$1"
  mkdir -p "$dir"
  port_in_use "$port" && { warn "port $port already in use"; return 1; }
  {
    printf '[info]\nurl = "http://127.0.0.1:%s/"\nlisten_host = "127.0.0.1"\nlisten_port = %s\n' "$port" "$port"
    printf 'mnemonic = "env:CDK_MINTD_MNEMONIC"\n\n'
    printf '[mint_info]\nname = "amy interop %s"\n\n' "$name"
    printf '[database]\nengine = "sqlite"\n\n'
    printf '[payment_backend]\nbackend = "fakewallet"\n\n'
    printf '[fake_wallet]\nfee_percent = 0.0\nreserve_fee_min = 1\n'
  } >"$dir/config.toml"
  export CDK_MINTD_MNEMONIC="abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
  "$bin" --work-dir "$dir" config init --new-mint --file "$dir/config.toml" >"$dir/config-init.log" 2>&1 \
    || { warn "cdk-mintd config init failed (see $dir/config-init.log)"; return 1; }
  (
    cd "$dir" || exit 1
    nohup "$bin" --work-dir "$dir" --enable-logging >"$dir/mint.log" 2>&1 &
    echo "$!" >"$dir/pid"
  )
  MINT_PIDS+=("$dir/pid")
  wait_for_mint "http://127.0.0.1:$port" "$dir/pid" "$dir/mint.log"
}

stop_mints() {
  local pid_file
  for pid_file in "${MINT_PIDS[@]}"; do
    [[ -f "$pid_file" ]] && kill "$(cat "$pid_file")" 2>/dev/null
  done
  return 0
}

cleanup() {
  stop_mints
  stop_local_relay
}
trap cleanup EXIT

# --- accounts ----------------------------------------------------------------

# amy_as SECTION WHO ARGS… — WHO's own $HOME under SECTION; stdout is amy's --json.
# Its stderr (logs and the --json error object) goes to $STATE_DIR/SECTION/WHO.err.
amy_as() {
  local section="$1" who="$2"
  shift 2
  mkdir -p "$STATE_DIR/$section/$who"
  HOME="$STATE_DIR/$section/$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@" \
    2>>"$STATE_DIR/$section/$who.err"
}

# last_error SECTION WHO — the code of WHO's last --json error, or empty.
last_error() {
  grep -o '^{"error":"[a-z_0-9]*"' "$STATE_DIR/$1/$2.err" | tail -1 | sed 's/.*:"//; s/"$//'
}

# new_account SECTION WHO [NSEC] — init (or import NSEC), on the local relay only.
new_account() {
  local section="$1" who="$2" nsec="${3:-}" out
  if [[ -n "$nsec" ]]; then
    out="$(amy_as "$section" "$who" init --nsec "$nsec")"
  else
    out="$(amy_as "$section" "$who" init)"
  fi
  amy_as "$section" "$who" relay nip65 clear >>"$LOG_FILE"
  amy_as "$section" "$who" relay add "$RELAY_URL" >>"$LOG_FILE"
  amy_as "$section" "$who" relay publish-lists >>"$LOG_FILE"
  printf '%s' "$out"
}

check() {
  # usage: check TEST_ID JSON JQ_EXPR [NOTE]
  local id="$1" json="$2" expr="$3" note="${4:-}"
  if jq -e "$expr" <<<"$json" >/dev/null 2>&1; then
    record_result "$id" pass "$note"
  else
    record_result "$id" fail "$(head -c 400 <<<"$json")"
  fi
}

# check_error TEST_ID SECTION WHO RC EXPECTED_CODE [NOTE]
check_error() {
  local id="$1" section="$2" who="$3" rc="$4" want="$5" note="${6:-}" got
  got="$(last_error "$section" "$who")"
  if [[ $rc -ne 0 && "$got" == "$want" ]]; then
    record_result "$id" pass "$note"
  else
    record_result "$id" fail "exit=$rc error=${got:-none}, wanted $want"
  fi
}

balance_of() { amy_as "$1" "$2" cashu balance | jq -r '.balance_sats // empty'; }

# mint_and_complete SECTION WHO SATS — receive ln + receive complete; prints the complete JSON.
# A fake wallet settles the invoice on its own, cdk's after a short random delay, so
# `complete` is asked again while it answers pending.
mint_and_complete() {
  local quote id out tries=0
  quote="$(amy_as "$1" "$2" cashu receive ln "$3")"
  id="$(jq -r .quote_id <<<"$quote")"
  while :; do
    out="$(amy_as "$1" "$2" cashu receive complete "$id")"
    [[ "$(jq -r '.status // empty' <<<"$out")" == pending && $tries -lt 20 ]] || break
    tries=$((tries + 1))
    sleep 1
  done
  printf '%s' "$out"
}

counterpart_of() { printf '%s %s' "$1" "$(curl -s -m 5 "$2/v1/info" | jq -r '.version // "?"')"; }

# --- the scenarios every mint runs -------------------------------------------

# mint_suite LABEL URL INVOICE_URL — see the header. LABEL prefixes every result id. The
# melt pays an invoice of INVOICE_URL: on fake Lightning a mint pays its own invoices the
# moment it issues them, and Nutshell before 0.19 then refuses to melt into one.
mint_suite() {
  local L="$1" URL="$2" INVOICE_URL="$3" S="$1"
  banner "$L ($URL)"
  INTEROP_COUNTERPART="$(counterpart_of "$L" "$URL")"
  info "counterpart: $INTEROP_COUNTERPART"

  local nsec out
  nsec="$(new_account "$S" alice | jq -r .nsec)"
  amy_as "$S" alice cashu wallet create --mint "$URL" >>"$LOG_FILE"
  check "$L-mint" "$(mint_and_complete "$S" alice 128)" '.status == "paid" and .amount_sats == 128'

  step "a second install of the same wallet spends before its counter is aligned"
  new_account "$S" alice2 "$nsec" >/dev/null
  amy_as "$S" alice2 cashu balance --sync >>"$LOG_FILE"
  local sent token held
  sent="$(amy_as "$S" alice2 cashu send token 10)"
  token="$(jq -r '.token // empty' <<<"$sent")"
  # What the wallet holds after the send: 10 sats went out and the mint kept its input fee.
  held="$(balance_of "$S" alice2)"
  if [[ -n "$token" ]] && grep -q "refused outputs it signed before" "$STATE_DIR/$S/alice2.err"; then
    record_result "$L-second-install" pass "refused once, rescanned, retried; $held sats left"
  elif [[ -n "$token" ]]; then
    record_result "$L-second-install" fail "the token was made, but the mint never refused alice's slots: the test proved nothing"
  else
    record_result "$L-second-install" fail "no token: $(tail -c 300 "$STATE_DIR/$S/alice2.err")"
  fi

  step "a third install settles its counter on sync"
  new_account "$S" alice3 "$nsec" >/dev/null
  out="$(amy_as "$S" alice3 cashu sync)"
  check "$L-settle" "$out" \
    ".counters_settled[\"$URL\"].status == \"settled\" and .counters_settled[\"$URL\"].unheld_sats == 10 and .balance_sats == ${held:-0}" \
    "the 10-sat token counted as unheld, not claimed"
  check "$L-settle-once" "$(amy_as "$S" alice3 cashu sync)" ".counters_settled[\"$URL\"].status == \"already_settled\""

  step "bob redeems alice2's token"
  new_account "$S" bob >/dev/null
  amy_as "$S" bob cashu wallet create --mint "$URL" >>"$LOG_FILE"
  if [[ -n "$token" ]]; then
    # 10, less the mint's input fee on the token's proofs.
    check "$L-token-redeem" "$(amy_as "$S" bob cashu receive token "$token")" '.amount_sats > 0 and .amount_sats <= 10'
  else
    record_result "$L-token-redeem" skip "no token from second-install"
  fi

  step "an unaligned install completes a mint quote"
  new_account "$S" alice4 "$nsec" >/dev/null
  amy_as "$S" alice4 cashu balance --sync >>"$LOG_FILE"
  out="$(mint_and_complete "$S" alice4 21)"
  check "$L-stale-mint" "$out" '.status == "paid" and .amount_sats == 21' \
    "$(grep -c 'refused outputs it signed before' "$STATE_DIR/$S/alice4.err") refusal(s) retried"
  check "$L-stale-mint-balance" "$(amy_as "$S" alice4 cashu balance)" ".balance_sats == (${held:-0} + 21)" \
    "$held held + 21 minted, nobody else's proofs"

  local invoice paid before fee
  if [[ "$INVOICE_URL" == "$URL" ]]; then
    for id in melt melt-change melt-recipient; do
      record_result "$L-$id" skip "needs a second mint to take an invoice from"
    done
  else
  step "alice4 pays an invoice of $INVOICE_URL"
  new_account "$S" dan >/dev/null
  amy_as "$S" dan cashu wallet create --mint "$INVOICE_URL" >>"$LOG_FILE"
  invoice="$(amy_as "$S" dan cashu receive ln 20)"
  before="$(balance_of "$S" alice4)"
  paid="$(amy_as "$S" alice4 cashu send ln "$(jq -r .invoice <<<"$invoice")")"
  check "$L-melt" "$paid" '.amount_sats == 20'
  fee="$(jq -r '.fee_paid_sats // 0' <<<"$paid")"
  check "$L-melt-change" "$(amy_as "$S" alice4 cashu balance)" ".balance_sats == ($before - 20 - $fee)" "fee $fee, the rest back as change"
  check "$L-melt-recipient" "$(amy_as "$S" dan cashu receive complete "$(jq -r .quote_id <<<"$invoice")")" \
    '.status == "paid" and .amount_sats == 20'
  fi

  step "Recover from seed finds a token that was never sent"
  amy_as "$S" alice4 cashu send token 5 >>"$LOG_FILE"
  new_account "$S" alice5 "$nsec" >/dev/null
  amy_as "$S" alice5 cashu sync >>"$LOG_FILE"
  check "$L-restore" "$(amy_as "$S" alice5 cashu maintenance restore "$URL")" '.sats_recovered == 5'
}

# melt_outcome_suite LABEL URL INVOICE_URL STATE [DESCRIPTION] — a payment URL's Lightning
# leaves in STATE (PENDING or FAILED), for an invoice of INVOICE_URL. A Nutshell mint is
# started that way; cdk's fake wallet reads the invoice's DESCRIPTION.
melt_outcome_suite() {
  local L="$1" URL="$2" INVOICE_URL="$3" STATE="$4" DESCRIPTION="${5:-}" S="$1"
  banner "$L: a payment its Lightning leaves $STATE"
  INTEROP_COUNTERPART="$(counterpart_of "$L" "$URL")"
  new_account "$S" carol >/dev/null
  amy_as "$S" carol cashu wallet create --mint "$URL" >>"$LOG_FILE"
  mint_and_complete "$S" carol 64 >>"$LOG_FILE"
  new_account "$S" dan >/dev/null
  amy_as "$S" dan cashu wallet create --mint "$INVOICE_URL" >>"$LOG_FILE"
  local invoice rc balance
  if [[ -n "$DESCRIPTION" ]]; then
    # amy's `receive ln` sets no description, so ask the invoice mint for the quote directly:
    # nobody redeems it, only its bolt11 matters.
    invoice="$(curl -s -m 10 -X POST -H 'Content-Type: application/json' "$INVOICE_URL/v1/mint/quote/bolt11" \
      -d "$(jq -nc --arg d "$DESCRIPTION" '{amount: 8, unit: "sat", description: $d}')" | jq -r '.request // empty')"
  else
    invoice="$(amy_as "$S" dan cashu receive ln 8 | jq -r .invoice)"
  fi
  amy_as "$S" carol cashu send ln "$invoice" >>"$LOG_FILE"
  rc=$?
  balance="$(balance_of "$S" carol)"
  if [[ "$STATE" == PENDING ]]; then
    check_error "$L-unconfirmed" "$S" carol "$rc" payment_unconfirmed
    # The pre-swap kept 64 - (8 + fee reserve) visible; the send side is at the mint, PENDING.
    if [[ -n "$balance" && "$balance" -lt 64 && "$balance" -ge 50 ]]; then
      record_result "$L-unconfirmed-balance" pass "$balance sats visible, the rest in flight"
    else
      record_result "$L-unconfirmed-balance" fail "balance $balance"
    fi
  else
    check_error "$L-failed" "$S" carol "$rc" payment_failed
    # Every sat but the pre-swap's input fee.
    if [[ -n "$balance" && "$balance" -ge 63 ]]; then
      record_result "$L-failed-balance" pass "$balance of 64 back"
    else
      record_result "$L-failed-balance" fail "balance $balance, wanted 63 or 64"
    fi
  fi
}

# --- run ---------------------------------------------------------------------

start_local_relay

# Start every mint first: a suite takes its invoices from another one.
declare -A URLS=()
if [[ -n "$NUTSHELL_BIN" ]]; then
  start_nutshell nutshell 3361 "$NUTSHELL_BIN" && URLS[nutshell]="http://127.0.0.1:3361" \
    || record_result nutshell-start fail "Nutshell did not start"
  start_nutshell nutshell-pending 3362 "$NUTSHELL_BIN" \
    FAKEWALLET_PAY_INVOICE_STATE=PENDING FAKEWALLET_PAYMENT_STATE=PENDING \
    && URLS[nutshell-pending]="http://127.0.0.1:3362"
  start_nutshell nutshell-failing 3363 "$NUTSHELL_BIN" \
    FAKEWALLET_PAY_INVOICE_STATE=FAILED FAKEWALLET_PAYMENT_STATE=FAILED \
    && URLS[nutshell-failing]="http://127.0.0.1:3363"
fi
if [[ -n "$OLD_NUTSHELL_BIN" ]]; then
  start_nutshell nutshell-old 3364 "$OLD_NUTSHELL_BIN" && URLS[nutshell-old]="http://127.0.0.1:3364" \
    || record_result nutshell-old-start fail "the old Nutshell did not start"
fi
if [[ -n "$CDK_BIN" ]]; then
  start_cdk cdk 3365 "$CDK_BIN" && URLS[cdk]="http://127.0.0.1:3365" \
    || record_result cdk-start fail "cdk-mintd did not start"
fi

# invoice_mint_for LABEL — another running mint to take invoices from, else LABEL's own.
invoice_mint_for() {
  local other
  for other in nutshell cdk nutshell-old; do
    [[ "$other" != "$1" && -n "${URLS[$other]:-}" ]] && { printf '%s' "${URLS[$other]}"; return; }
  done
  printf '%s' "${URLS[$1]}"
}

for label in nutshell nutshell-old cdk; do
  [[ -n "${URLS[$label]:-}" ]] && mint_suite "$label" "${URLS[$label]}" "$(invoice_mint_for "$label")"
done

if [[ -n "${URLS[nutshell-pending]:-}" ]]; then
  melt_outcome_suite nutshell-pending "${URLS[nutshell-pending]}" "${URLS[nutshell]}" PENDING
fi
if [[ -n "${URLS[nutshell-failing]:-}" ]]; then
  melt_outcome_suite nutshell-failing "${URLS[nutshell-failing]}" "${URLS[nutshell]}" FAILED
fi
if [[ -n "${URLS[cdk]:-}" ]] && [[ "$(invoice_mint_for cdk)" != "${URLS[cdk]}" ]]; then
  melt_outcome_suite cdk-pending "${URLS[cdk]}" "$(invoice_mint_for cdk)" PENDING \
    '{"pay_invoice_state":"PENDING","check_payment_state":"PENDING","pay_err":false,"check_err":false}'
  melt_outcome_suite cdk-failing "${URLS[cdk]}" "$(invoice_mint_for cdk)" FAILED \
    '{"pay_invoice_state":"FAILED","check_payment_state":"FAILED","pay_err":false,"check_err":false}'
fi

[[ ${#URLS[@]} -gt 0 ]] || record_result mints skip "no mint given: pass --nutshell, --old-nutshell and/or --cdk"

print_summary
! grep -q $'\tfail\t' "$RESULTS_FILE"
