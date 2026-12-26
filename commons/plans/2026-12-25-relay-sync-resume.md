# Relay Sync: resume, name what is missing, don't wait for the slowest

Relay Sync reads every relay the app knows and sends the user's events to their outbox, inbox and DM
relays. It can run for an hour on a phone. Three things went wrong after it stopped running out of
memory:

- closing the app, or Cancel, threw away everything it had read;
- a destination that stopped answering was dropped without a word, and the screen said "Sync complete";
- every destination got events at the pace of the slowest one.

All three need the same knowledge: how far each source was read for each destination.

## Lanes

`CopyProgress` keeps one position per lane: a walk (what the user wrote, or what tags them), a source
and a destination. The position is a `created_at`: the destination has answered for everything the
source served above it. It only moves at page ends, past pages whose every event was answered, so a
position is always safe to start from; the cost of an interruption is the pages in flight.

An event several sources serve is sent once and belongs to the lane of the first source. Another
source may move past it, because the first does not until it was answered. The reverse is the trap: on
a resumed copy, a source that is *through* with a destination may serve an event first that a second
source still owes it. `EventCopier.passedOver` keeps those, so the second source sends it.
`EventCopierResumeTest.anEventIsStillSentWhenTheFirstToServeItIsThroughWithTheTarget` covers it, and
`nothingIsLostWhateverStopsWhen` runs random overlaps and stops.

## Passes

`EventCopier.copy` reads for every destination first. `CopyWindow` takes a destination out of a pass
when it is silent (30 s without an answer) or when it kept the others waiting for 10 s, at least half
of the time. Later passes read the sources again for the ones left out, each from its own position.
A slow one always gets another pass, and so does one that got further in the last pass; otherwise a
silent one, or a source that broke off, gets one. What is still missing then comes back in
`CopyResult.missedTargets` and `unfinishedSources`.

A source that never answered at all does not make a sync incomplete: with hundreds of known relays,
some are always gone. It is tried once more when no other source said anything while it failed: that
is what a lost network looks like, and it can take hundreds of dials with it in seconds. When none
answers in the whole copy (`CopyResult.nothingAnswered`), the sync says the device seems offline, and
the checkpoint of the one before stays.

## Rate limits

`rate-limited:` is never a verdict on an event. Where the relay says how long to wait, the client
sends the event again. Where it does not, or the client had enough, the event stays in `CopyWindow`
(`putOff`), and `due` hands it out again after a pause: about twice as many as the relay took since
the last time, a few to try when it took none, each pause twice as long as the one before. New events for
that relay wait with those. After two minutes in which it took nothing it is left out of the pass.
Dropping the events for a later pass does not work: a relay that takes 60 a minute never finishes a
page of 500, so its position would never move.

## Checkpoint

`EventSync` writes the spec and the positions to `relay_sync/<pubkey>.json` every 10 s and when it
stops, and deletes the file when nothing is missing. Resume takes the sources from the file and the
destinations from the account's current lists; one that takes more kinds of events than before starts
from the top. Removing the account removes the file.

## Android

`RelaySyncForegroundService` (`dataSync`) keeps it running in the background. Android 15 allows six
hours a day; when that runs out, the sync is cancelled and can be resumed. It starts from
`AccountViewModelHost.keepRelaySyncAlive`, not from the screen, so a sync the system assistant starts
gets it too, where Android lets a service start from the background; elsewhere it runs without.

## One per account

`AccountEventSyncs` keeps one `EventSync` per `Account`, on the account's scope. The screen's view
model and the one behind Android's App Functions (Gemini) get the same one, so each shows and stops
what the other started, one checkpoint has one writer, and a sync outlives the Activity and a switch
to another account. Accounts can sync at the same time; the notification adds them up.

## What went wrong

A destination that won't take an event says why. `CopyWindow` passes its words on with the verdict
(`CopyObserver.onTurnedDown`), `CopyRefusals` counts them per relay (at most five wordings, without
ids, on one short line), and a source that ends early says how (`onSourceStopped`,
`ConnectionStatus.Stopped`). The screen shows both on the relay's row; the assistant gets them from
`relay_sync_status` (`RelaySyncReport`), quoted, because a relay writes them.

The assistant's tools: `start_relay_sync` (with `last_days`, `since`/`until` or `all_time`),
`resume_relay_sync`, `stop_relay_sync`, `relay_sync_status`.

## Not done

NIP-77 for Relay Sync is still off by default (`EventSync.useNegentropy`). Lanes read over NIP-77 only
move when the source is finished.

## The screen

`EventSyncScreen` wires, `EventSyncContent` draws from its arguments (`EventSyncRenderTest` renders
every state), with the Checkup's cards, rows and pills:

- The top card is only about this sync: progress, or how it ended, tinted green, amber or red.
- The card under it is only about the next one: the dates, closed to one row, and Start sync or
  Start over. Resume keeps the dates of the sync it continues, so the range is never next to it.
- A destination is listed once, with a line per list it is in; finished relays that had nothing fold.
- The dates are presets (`SyncDates.Last`, counted from when the sync starts), with the slider behind
  "Custom".
