# Relay settings by job

**Status:** built (2026-12-26).

## Why

The relay settings were one long page: 15 sections in the words of the protocol (outbox, inbox,
indexer, proxy), each with the same rows and buttons. It answered "which relays are in the kind 10050
list?", not "do my DMs reach me?". What the Relay Checkup found was on other screens, a relay in four
lists had to be fixed four times, and "Default" replaced a published list on one tap.

## What it is now

A **job** (`RelayJob`) is what a relay does for the user; every list is one. The lists on the wire,
their kinds and `amy` are unchanged.

| Screen | Route | Shows |
|---|---|---|
| Relays | `Route.EditRelays` | What needs attention, then every job, or every relay |
| Relays, from 840 dp | `Route.EditRelays` | The switchboard: relays down, jobs across, each cell a switch; from 1040 dp the selected relay is beside it |
| A job | `Route.RelayJobSettings` | Its relays, their problems with the fix beside them, relays to add |
| A relay | `Route.RelayDetails` | Its jobs as switches, how it has been doing, move, block |
| Connected right now | `Route.ConnectedRelays` | Every relay the app uses, the user's own or not |

The layout follows the width the screen has, not the window's: it can be a column of the dock.

## Rules

- **One copy of the lists.** `RelaySettingsEditor` (`commons.relays.settings`, account-scoped in
  `BaseAccountViewModel.relaySettings`) holds them for all the screens. It publishes an edit after a
  second of quiet or when the screen closes, through `RelayListAutoSaver`. The outbox and the inbox are
  one event, so they are saved together.
- **Every edit can be undone.** There is no Save button, so each change shows a message with Undo. It
  survives moving to the next relay settings screen for 10 seconds. Undo publishes the old list again
  if the edit already went out.
- **A save only takes out what the user took out.** Right before signing it reads the account's list
  again, decrypted, and keeps every relay not removed in these screens: one added on another device
  meanwhile, or a private one the signer had not decrypted. A list the signer could not decrypt
  (`RelayJobLists.isReadable`) never replaces the one shown. A change made elsewhere ends the undo
  offer of that list.
- **A published empty list means "none".** So Undo on a job that was on the app's defaults publishes
  those defaults, and the first outbox saves the default inbox with it (and the reverse). Taking that
  first outbox back before the save publishes nothing.
- **A save that fails puts the account's list back** and says so: the screens never show a list that
  isn't there.
- **A status is one line, worst first** (`relayJobStatus`): a problem, nobody does it, the app's
  defaults, room for more, more than needed, working, a count. A relay that was not checked never
  shows as working.
- **Adding a relay to a job on defaults saves that relay alone**, never the defaults with it.
- **Giving a blocked relay a job unblocks it**, also through the app's defaults. Blocking a relay takes all its jobs away, and one undo
  gives them back.
- **"Replace with X" names X.** The offer is the app's defaults and, for the three public jobs, a relay
  the user already has in another of them; never one that is blocked or fails a job
  (`relaySuggestions`). Anything else goes to the Relay Finder.
- **A job at its recommended count gets no suggestions**, and one past it shows a plain count, not
  "13 of 3".
- **A typed address is checked harder than a received one** (`typedRelayUrlOrNull`, every relay field
  of the app): its host must be one a resolver takes, or it would be published in the user's lists.
- **"Use the app's defaults" asks first**, naming the relays that come in. The defaults never exceed
  the count the Checkup recommends (`DefaultRelayCountsTest`).
- **A row of the switchboard stays until the screen closes**, even once the relay lost its last job:
  the cell under the pointer must not move, and a second click gives the job back.

## Left as it was

The setup dialogs that ask for one list (DMs, search, inbox, outbox, Git servers) keep their own view
models: they edit a draft and save on a button.
