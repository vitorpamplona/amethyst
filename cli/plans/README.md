# cli plans

_Audited 2026-06-30. 6 plans: 5 shipped (archived), 1 in-progress, 0 queued, 0 abandoned._

## In progress
| Plan | Summary |
| ---- | ------- |
| [2026-05-28-cashu-cli.md](2026-05-28-cashu-cli.md) | NIP-60/61/87 Cashu wallet verbs in amy; full command surface ships, production-mint interop harness still pending. |
| [2026-12-22-amy-real-account.md](2026-12-22-amy-real-account.md) | amy builds the apps' AppGraph and a real Account (`ctx.account()`): NIP-42 ledger, blocked and index relays, `amy settings`; Marmot, login and bunker still to move. |
| [2026-12-27-amy-completeness.md](2026-12-27-amy-completeness.md) | Audit of every command group: bugs to fix, and the list, show, edit, undo and create verbs amy lacks, by priority. |
| [2026-12-27-nak-parity.md](2026-12-27-nak-parity.md) | Review of every nak command against amy: coverage, bugs found, order of work. Items in [2026-12-27-nak-parity-backlog.md](2026-12-27-nak-parity-backlog.md). |
| [2026-12-29-amy-mcp-app-tools.md](2026-12-29-amy-mcp-app-tools.md) | `amy mcp --app` serves the in-app assistant's tool servers on amy's account, in the assistant's tiers, uploads through the desktop's `JvmMediaUploader`; scheduling and screen tools still missing. |

## Archived (shipped)
| Plan | Summary |
| ---- | ------- |
| [archive/2026-04-21-cli-distribution.md](archive/2026-04-21-cli-distribution.md) | Native amy distribution via jlink/jpackage with a CI release matrix and Homebrew formula. |
| [archive/2026-04-23-nip17-dm.md](archive/2026-04-23-nip17-dm.md) | NIP-17 DM send/list/await verbs in amy over quartz gift-wrap plumbing. |
| [archive/2026-04-24-file-event-store-nips.md](archive/2026-04-24-file-event-store-nips.md) | Part 3: per-NIP enforcement, slots, tombstones, scrub, and tests for the file-backed event store. |
| [archive/2026-04-24-file-event-store-overview.md](archive/2026-04-24-file-event-store-overview.md) | Part 1: goals and on-disk layout of the filesystem-native IEventStore for amy. |
| [archive/2026-04-24-file-event-store-pipelines.md](archive/2026-04-24-file-event-store-pipelines.md) | Part 2: insert/query/delete/transaction/concurrency pipelines for the file-backed event store. |
