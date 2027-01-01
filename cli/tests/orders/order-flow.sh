#!/usr/bin/env bash
#
# order-flow.sh — an Open Markets order between two amy accounts over the embedded `amy serve`
# relay (geode). Every message goes through the same commons code as the app (OrderActions,
# OrderBook), gift-wrapped like a direct message. We assert:
#
#   1. The buyer orders a listing: the seller reads items, total, address and contact, and the
#      relay holds only gift wraps, with none of it readable.
#   2. The seller asks for payment; the buyer sees what can be paid.
#   3. The buyer's receipt with an invoice's preimage proves the payment; the seller confirms,
#      ships and completes, and both sides read the same order at each step.
#   4. Moves out of turn are refused: a buyer can't confirm or ship, a cancelled order takes no
#      request, a stranger sees nothing.
#   5. Several listings add up, and paying without a wallet sends nothing.
#
# Usage: cli/tests/orders/order-flow.sh [--no-build] [--port N]
# Needs jq and python3. Local only: amy refuses every host but this machine (AMY_LOCAL_ONLY).

set -uo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../../.." && pwd)"
STATE_DIR="$SCRIPT_DIR/state-order-flow"
LOG_DIR="$STATE_DIR/logs"

RUN_TS="$(date +%Y%m%d-%H%M%S)"
LOG_FILE="$LOG_DIR/run-$RUN_TS.log"
RESULTS_FILE="$STATE_DIR/results-$RUN_TS.tsv"

AMY_BIN="$REPO_ROOT/cli/build/install/amy/bin/amy"
NO_BUILD=0
RELAY_HOST=127.0.0.1
RELAY_PORT=7799

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --port) RELAY_PORT="$2"; shift ;;
    -h|--help)
      sed -n '3,19p' "${BASH_SOURCE[0]}" | sed 's/^# \?//'
      exit 0 ;;
    *) printf 'unknown flag: %s\n' "$1" >&2; exit 2 ;;
  esac
  shift
done

RELAY_URL="ws://$RELAY_HOST:$RELAY_PORT"
RELAY_DATA="$STATE_DIR/relay"
export AMY_LOCAL_ONLY=1

rm -rf "$STATE_DIR"
mkdir -p "$STATE_DIR" "$LOG_DIR"
for who in buyer seller stranger; do mkdir -p "$STATE_DIR/$who"; done
: >"$LOG_FILE"
: >"$RESULTS_FILE"

source "$SCRIPT_DIR/../lib.sh"
source "$SCRIPT_DIR/../headless/helpers.sh"

command -v jq >/dev/null || { fail_msg "jq is required"; exit 1; }
command -v python3 >/dev/null || { fail_msg "python3 is required"; exit 1; }

if [[ $NO_BUILD -eq 0 ]]; then
  step "building amy (installDist)"
  (cd "$REPO_ROOT" && ./gradlew -q :cli:installDist) >>"$LOG_FILE" 2>&1 \
    || { fail_msg "gradle :cli:installDist failed"; exit 1; }
fi
[[ -x "$AMY_BIN" ]] || { fail_msg "amy binary missing at $AMY_BIN"; exit 1; }

trap stop_local_relay EXIT
start_local_relay

amy_as() { local who="$1"; shift; HOME="$STATE_DIR/$who" "$AMY_BIN" --account "$who" --secret-backend plaintext --json "$@"; }
buyer() { amy_as buyer "$@" 2>>"$LOG_FILE"; }
seller() { amy_as seller "$@" 2>>"$LOG_FILE"; }
stranger() { amy_as stranger "$@" 2>>"$LOG_FILE"; }

check() {
  local id="$1" json="$2" expr="$3" note="${4:-}"
  if jq -e "$expr" <<<"$json" >/dev/null 2>&1; then
    record_result "$id" pass "$note"
  else
    record_result "$id" fail "$(head -c 400 <<<"$json")"
  fi
}

refused() {
  local id="$1" code="$2" out
  shift 2
  if out="$(amy_as "$@" 2>&1)"; then
    record_result "$id" fail "accepted: $(head -c 200 <<<"$out")"
  elif grep -q "$code" <<<"$out"; then
    record_result "$id" pass "$code"
  else
    record_result "$id" fail "wrong error: $(head -c 200 <<<"$out")"
  fi
}

# A mainnet invoice of SATS for the preimage 01020304…20: a valid checksum, a signature of zeros.
test_invoice() {
  python3 - "$1" <<'PY'
import hashlib, sys, time
CHARS = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
def polymod(values):
    chk = 1
    for v in values:
        top = chk >> 25
        chk = (chk & 0x1FFFFFF) << 5 ^ v
        for i, g in enumerate((0x3B6A57B2, 0x26508E6D, 0x1EA119FA, 0x3D4233DD, 0x2A1462B3)):
            chk ^= g if (top >> i) & 1 else 0
    return chk
bits = "".join(f"{b:08b}" for b in hashlib.sha256(bytes(range(1, 33))).digest()) + "0000"
now = int(time.time())
data = [(now >> (5 * i)) & 31 for i in range(6, -1, -1)] + [1, 1, 20] + [int(bits[i:i + 5], 2) for i in range(0, 260, 5)] + [0] * 104
hrp = f"lnbc{int(sys.argv[1]) * 10}n"
expanded = [ord(c) >> 5 for c in hrp] + [0] + [ord(c) & 31 for c in hrp]
check = polymod(expanded + data + [0] * 6) ^ 1
print(hrp + "1" + "".join(CHARS[d] for d in data + [(check >> 5 * (5 - i)) & 31 for i in range(6)]))
PY
}
PREIMAGE="0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20"

banner "three accounts on $RELAY_URL"
for who in buyer seller stranger; do
  "$who" init >>"$LOG_FILE" || { record_result "$who-init" fail; exit 1; }
  "$who" relay nip65 clear >>"$LOG_FILE"
  "$who" relay add "$RELAY_URL" >>"$LOG_FILE"
  # Nothing is published before every relay list is known to name only this machine's relay.
  if ! "$who" relay list | jq -e --arg url "$RELAY_URL" '[.. | strings | select(test("^wss?://"))] | length > 0 and all(startswith($url))' >/dev/null; then
    record_result "$who-local-relays-only" fail "$("$who" relay list | head -c 400)"
    exit 1
  fi
  "$who" relay publish-lists >>"$LOG_FILE"
done
BUYER="$(buyer whoami | jq -r .hex)"
SELLER="$(seller whoami | jq -r .hex)"
record_result "setup" pass "buyer=${BUYER:0:8} seller=${SELLER:0:8}"

# --- 1. the order ------------------------------------------------------------------------
banner "1. an order, readable by two people"
MUG="$(seller classified publish --title Mug --price 21000 --stock 5 --image https://example.com/mug.jpg "A mug" | jq -r .address)"
CUP="$(seller classified publish --title Cup --price 500 --stock 5 --image https://example.com/cup.jpg "A cup" | jq -r .address)"
check quote "$(buyer order quote "$MUG=2")" '.total_sats == 42000 and .lines[0].quantity == 2 and (.lines[0].problems | length) == 0'
refused quote-past-the-stock not_orderable buyer order place "$MUG=6"
PLACED="$(buyer order place "$MUG=2" --name "Ann Buyer" --line1 "1 Main St" --city Miami --country US --email ann@example.com --note "Blue, please")"
check placed "$PLACED" ".amount_sats == 42000 and (.order | startswith(\"$BUYER:$SELLER:\"))"
ORDER="$(jq -r .order_id <<<"$PLACED")"
SEEN="$(seller order show "$ORDER")"
check seller-reads-the-order "$SEEN" \
  ".role == \"seller\" and .items[0].listing == \"$MUG\" and .items[0].quantity == 2 and .proposed_sats == 42000 and (.address | contains(\"Main St\")) and .email == \"ann@example.com\" and .note == \"Blue, please\" and .next_step == \"request_payment\""
check buyer-reads-it-too "$(buyer order show "$ORDER")" '.role == "buyer" and .next_step == "request_payment" and .actions == ["cancel"]'
stranger fetch --kind 16,17,1059 --relay "$RELAY_URL" --limit 0 >"$STATE_DIR/on-the-relay.json"
check only-wraps-on-the-relay "$(jq -s '[.[] | if type == "array" then .[] elif .events then .events[] else . end | select(.kind)]' "$STATE_DIR/on-the-relay.json")" \
  'length >= 2 and all(.[]; .kind == 1059)'
if grep -qE "Main St|ann@example|$ORDER" "$STATE_DIR/on-the-relay.json"; then record_result nothing-readable fail "the order is in the clear"; else record_result nothing-readable pass; fi
check a-stranger-sees-no-order "$(stranger order list)" '.count == 0'

# --- 2. the request -----------------------------------------------------------------------
banner "2. the seller asks for payment"
INVOICE="$(test_invoice 42000)"
refused wrong-invoice bad_invoice seller order request "$ORDER" --amount 42000 --lightning "$(test_invoice 41000)"
refused buyer-cannot-request not_possible buyer order request "$ORDER" --amount 1 --lightning "$INVOICE"
check requested "$(seller order request "$ORDER" --amount 42000 --lightning "$INVOICE" --message "Thanks")" '.amount_sats == 42000'
check buyer-can-pay-it "$(buyer order show "$ORDER")" \
  ".next_step == \"pay\" and .requests[0].payable and .requests[0].options[0].request == \"$INVOICE\" and (.requests[0].warnings | length) == 0"
refused no-wallet-pays-nothing no_wallet buyer order pay "$ORDER"

# --- 3. the receipt, and the way to the end -------------------------------------------------
banner "3. paid, confirmed, shipped, completed"
refused a-receipt-needs-a-reference bad_args buyer order receipt "$ORDER" --amount 42000 --medium lightning
check receipt "$(buyer order receipt "$ORDER" --amount 42000 --medium lightning --reference "$INVOICE" --proof "$PREIMAGE")" ".order_id == \"$ORDER\""
check seller-sees-the-proof "$(seller order show "$ORDER")" '.next_step == "verify_payment" and .receipts[0].verdict == "matches_my_invoice" and .status == null'
refused yes-needs-what bad_args buyer order pay "$ORDER" --yes
refused buyer-cannot-pay-twice not_payable buyer order pay "$ORDER"
refused buyer-cannot-confirm not_possible buyer order status "$ORDER" confirmed
check confirmed "$(seller order status "$ORDER" confirmed)" '.status == "confirmed"'
check buyer-sees-confirmed "$(buyer order show "$ORDER")" '.status == "confirmed" and .next_step == "ship"'
refused buyer-cannot-ship not_possible buyer order ship "$ORDER" shipped
check shipped "$(seller order ship "$ORDER" shipped --tracking TRACK1 --carrier Post --eta 3d)" '.status == "shipped"'
check buyer-sees-tracking "$(buyer order show "$ORDER")" '.shipping.status == "shipped" and .shipping.tracking == "TRACK1" and .shipping.carrier == "Post" and .shipping.eta != null and .next_step == "deliver"'
seller order ship "$ORDER" delivered >>"$LOG_FILE"
seller order status "$ORDER" completed >>"$LOG_FILE"
check completed "$(buyer order show "$ORDER")" '.status == "completed" and .next_step == "closed" and (.timeline | length) == 7 and all(.timeline[]; .ignored == null)'

# --- 4. cancelled ---------------------------------------------------------------------------
banner "4. an order called off"
LATE="$(buyer order place "$MUG" "$CUP=2" | jq -r .order_id)"
check two-listings "$(seller order show "$LATE")" '.proposed_sats == 22000 and (.items | length) == 2'
check cancelled "$(buyer order cancel "$LATE" --message "Changed my mind")" '.status == "cancelled"'
check seller-sees-cancelled "$(seller order show "$LATE")" '.status == "cancelled" and .cancelled_by == "buyer" and .cancelled_after_payment == false and .actions == []'
refused no-request-after-cancel not_possible seller order request "$LATE" --amount 22000 --lightning "$(test_invoice 22000)"
check lists "$(seller order list --as seller --with "$BUYER")" ".count == 2 and .orders[0].order_id == \"$LATE\""
refused unknown-order not_found buyer order show nothing

print_summary
! grep -q $'\tfail\t' "$RESULTS_FILE"
