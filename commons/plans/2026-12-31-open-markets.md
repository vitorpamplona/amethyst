# Open Markets: browse, buy and sell

Amethyst supports the whole [Open Markets](https://openmarkets.pub/) spec. Two texts define it: the
README of `OpenMarketsFoundation/specification` and the stricter pages at
<https://documentation.openmarkets.pub> (offers, orders, payments, resolution). The pages win where
they differ; the README's looser forms are still read.

## Decisions

- **One seller per checkout.** An order is a deal with one merchant.
- **The seller's own price is the main price.** An order's `amount` must be in sats, so a fiat price
  needs a rate. The checkout fetches it only when it opens, shows rate, source, time and sats
  before sending, and offers "Ask the seller" when the currency has no rate.
- **Unknown `payment_preference` values are manual**, as the spec says. `lightning` is common in the wild.
- **A seller's recommended app wins under `manual`** (NIP-89): Buy opens it.
- **No escrow, no refunds.** The UI says a paid cancellation is not a refund, and never calls a
  review a verified purchase.
- **Market relays are opt-in**, offered once inside the marketplace: asking them reveals the user is
  browsing.
- **iOS doesn't offer Buy for digital goods** until Apple's payment rules are checked; it offers Ask.
- **The address goes only in the encrypted order.** It is kept on the device only when the buyer asks.
- **Kind 16/17 are orders only as unsigned rumors.** A signed one stays a repost or a web reaction.

## Where it lives

| Layer | Package | Holds |
|---|---|---|
| quartz | `nip99Classifieds/` | 30402/30403 with weight, dim, ordered images, `supersedes`, collection references, strict validation; 31555 for products and merchants |
| quartz | `nip99Classifieds/orders/` | `OrderMessageEvent` (extends `BaseDMGroupEvent`) and its subclasses `OrderCreationEvent` (16/1), `PaymentRequestEvent` (16/2), `OrderStatusEvent` (16/3), `ShippingUpdateEvent` (16/4), `PaymentReceiptEvent` (17), plus tags, `OrderKey(buyer, merchant, orderId)` and validators |
| quartz | kind 0 | `paymentPreference()` |
| commons | `nip99Classifieds/` | listing facts, variants, prices, trust and duplicate grouping |
| commons | `nip99Classifieds/orders/` | `MarketOrder` (state), `OrderReducer` (pure), `OrderBook` (per account, `StateFlow`), `OrderActions` (build, sign, wrap, send), payment request and receipt checks |
| commons | `nip99Classifieds/checkout/` | cart lines, shipping eligibility and cost, `SellerCheckoutOptions` (preference, app, lud16, mint), `ExchangeRates`, `CheckoutViewModel` |
| commonsUI | `nip99Classifieds/ui/` | cards and pages; `…/orders/`, `…/checkout/`, `…/sell/` |
| cli | `order`, `classified` | verbs over the same actions |

## Order state

Messages are keyed by buyer, merchant and order id, deduplicated by rumor id, and ordered by rumor
`created_at` then id. A message from the wrong role is kept but ignored for state. The merchant may
set every status; the buyer only `cancelled`. Cancelling an unpaid order is final; after payment it
only records a wish. Shipping state is separate from order state. An unknown status is shown as
unsupported.

A payment request can be paid only when it is addressed to the buyer, belongs to an order the buyer
placed, is not expired (the invoice's own expiry counts too), and its BOLT11 amount equals `amount`.
Several live requests that differ in amount or destination need a confirmation.

## Status

Done. Bought and sold in the desktop app against a local relay and a pretend wallet (no real money); Android, iOS and the
browser only compile so far, so each still needs a run by hand.

Known limits:
- Two devices, or two programs on one data folder, can each pay the same order.
- Ecash lost between the mint's answer and the save comes back only from the wallet's seed.
- Old orders appear as the message history loads.
- Taking a listing off sale shows buyers "Sold": NIP-99 has no other word for it.
- A listing's picture can still be fetched from a public name that resolves to a private address.
- A buyer can close an order the seller confirmed by backdating a cancellation, if they never sent a
  receipt: cancelling an unpaid order is final, and the dates are all the order's reader has to go by.
- The first order of an unknown buyer shows in My Orders without a system notification, as a message
  request does. Notifying needs its own rate limit: a shop's address is public.
