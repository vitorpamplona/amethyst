# One glyph, one meaning

A screen that shows a state with a glyph instead of a sentence only works if each glyph means one
thing everywhere. Check a new icon against this list. If it already means something else, pick
another glyph or add a row here.

Shared composables for most of these live in `ui/components/visual/` (`ReadAccess`,
`ConversationKind`, `MemberRole`, `PaymentOutcome`, `HealthLevel`, `StepTrack`, `HopChain`).

| Glyph | Means | Not for |
|---|---|---|
| `Timer` | disappears / expires (expiring notes, ephemeral chats, disappearing messages) | scheduling |
| `Schedule`, `ScheduleSend` | publishes later (scheduled posts) | expiry, waiting |
| `HourglassTop` | waiting on someone else: pending payment, pending member, unconfirmed | failure |
| `Lock` | end-to-end encrypted / sealed content | payment, refusal |
| `LockPerson` | encrypted, but a server sees who talks and when (cordn) | |
| `Dns` | a relay or server holds and can read it (NIP-29 groups, relay rows) | encrypted groups |
| `Hub` | cordn coordinator groups | |
| `Public` | anyone can read it | a joinable invite link (use `Link`) |
| `Paid` | money is required (paid relay, payment-required media) | |
| `Block` | refused, banned, not allowed | |
| `Key` | signing, keys, auth | |
| `VisibilityOff` | read-only account; hidden content | |
| `MilitaryTech` / `Shield` / `Gavel` | owner or host / admin / moderator | |
| `CheckCircle` | done and confirmed (paid, verified) | handed off to another app |
| `OpenInNew` | handed off to another app (a wallet app paid it, we can't confirm) | success |
| `ReceiptLong` | paid, but no receipt recorded | |
| `Error` | failed | not confirmed yet |
| `LinkOff` | the link in a path that broke (`HopChain`) | |
| `CloudOff` | a server is down / not reachable | |
| `CloudSync` | still loading from relays | |
