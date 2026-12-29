# The composer's options: design review and redesign

Status: implemented on `agent/redesign-new-post-screen`.

## Review: what the screen is today

The media flow (`MediaStudio`, the inline cards, `commonsUI/plans/2026-11-15-media-composer-redesign.md`)
has one visual language: filled tiles on a `surfaceContainer` panel, 12 dp corners, no outlines,
one text size, the accent only on what is selected. Everything else in the note composer
(`ShortNotePostScreen`) predates it and shows it:

- **Fifteen identical glyphs in the toolbar.** Gallery, files, camera, video, drawing, voice, emoji,
  private, poll, zap split, zapraiser, PoW, subject, content warning, expiration, schedule,
  location, secret emoji, invoice. Nothing tells the everyday tools from the rare ones, there are
  no labels, and on a phone most of them scroll out of sight. An active option is a tinted glyph
  somewhere in that strip.
- **Every option panel has its own header.** Expiration: 20 sp W500 title, an orange icon and a
  divider. Content warning: a hand-stacked red-and-yellow icon pair and a titleMedium. Zapraiser:
  a colour lightning bolt. Secret emoji: an "assistant" glyph. Each picks its own icon size, title
  style, padding and colours (`Color.Red`, `Color.Yellow`, `Color(0xFFFF6600)`).
- **No container.** The panels stack straight under the text with only padding between them, so
  three active options read as one long form with no edges, and none of them can be removed where
  it is: you go back to the right glyph in the toolbar.
- **Outlined fields next to filled tiles.** `FormTextField`/`OutlinedCard` in the panels, the
  Studio's filled tiles in the media flow.
- **The same panel block is copied into six screens** (note, comment, public message, long-form,
  classified, group DM), each with its own padding.

## Design

One language, the Studio's, for every option:

1. **Composer kit** (`note/creators/kit/`): the Studio's controls, made shared.
   `ComposerOptionCard` (the container every active option sits in: a tonal icon, a title, a
   one-line summary of what is set, an info tooltip, and × to remove the option),
   `ComposerTextTile`, `ComposerSwitchTile`, `ComposerChoiceTiles`, `ComposerActionTile` (a
   tappable row with a value and a chevron, for dates and pickers) and `ComposerButton`. The
   Studio uses them too.
2. **A toolbar with a hierarchy.** The strip keeps what people use while writing: media, voice,
   emoji, poll and the private lock. The rest move behind one **Options** button (badged with how
   many are on), which opens the **Options sheet**: labelled tiles in sections (Zaps, Reach and
   visibility, Extras), each showing whether it is on, the Studio's selected look when it is.
3. **Active options as cards.** Under the text, in a fixed order, each in a `ComposerOptionCard`
   with its × . The panels' own headers are gone: the card supplies it.
4. **One shared panel host.** `ComposerPostOptionCards` renders the cards for any
   `IComposerPostOptions` composer, so every public composer gets the same cards and the same
   sheet.

## What shipped

- **Kit** (`note/creators/kit/`): `ComposerOptionCard`, `ComposerTextTile` (String and
  `TextFieldState` forms), `ComposerSwitchTile`, `ComposerChoiceTile`/`Row` (with a busy state),
  `ComposerActionTile`, `ComposerButton`, `ComposerHelpText`; `ComposerOptionsButton`,
  `ComposerOptionsSheet`, `ComposerOptionsSection`, `ComposerOptionTile`. The Studio's
  `StudioTextField`/`SwitchRow` now delegate to it.
- **Host** (`toolbar/ComposerPostOptions.kt`): `ComposerPostOptionSheetSections`,
  `ComposerPostOptionCards`, `activePostOptionCount`. `IComposerPostOptions` now carries what the
  cards edit (it extends `IZapField`, `IZapRaiser`, `IExpiration`, `ILocationGrabber`).
- **Cards**, each with a summary of what is set:
  - zap split: a tile per recipient with a share slider, a search tile, and "keep a share";
  - zapraiser: an amount plus 1k/10k/21k/100k presets;
  - invoice: amount, message and create;
  - content warning: Nudity/Violence/Spoiler reasons plus free text;
  - expiration: 1 h / 1 day / 1 week / 1 month plus a custom date;
  - schedule: its presets plus a custom date, and the always-on warning as help text;
  - location: the place, which opens the picker, plus the location-exclusive switch;
  - proof of work: Default/Off/16–28 bits with this device's time estimates;
  - secret emoji, the poll (type, single/multiple, zap range, deadline presets) and the AI
    writing help panel.
- **Toolbar**: the note composer's strip keeps media, voice, emoji, private and poll; subject,
  schedule and PoW moved into the options. Every screen calls `ComposerOptions(activeCount) { sections }`
  among its tools: on the docked tier (a desktop-sized window, dialog included) the tiles are
  icons in the toolbar's own row (tooltip, accent when on), and that row wraps instead of scrolling;
  elsewhere they sit behind the badged Options button and sheet.
- **Other creators**: comments, public messages, long-form, classifieds and group DMs share the
  sheet and the cards (the copied panel blocks are gone). Edit post uses `ComposerToolbar` +
  `ComposerMediaTools` and the invoice card. Voice replies show anonymization and the server as
  cards. Highlights gain content warning and expiration (`HighlightTemplates.highlight`).
- Removed: the per-option toggle buttons (`ForwardZapToButton`, `MarkAsSensitiveButton`, …) and
  the old panel headers.

## Second pass: the other creators

- Composers on the shared toolbar, options and cards: Buzz forum posts (content warning and
  expiration through `ForumPostTemplates`, which `amy buzz forum post` also calls) and the
  Marmot poll sheet (the New Post poll's tiles and deadline presets; the old
  `PollComposerParts` pieces are gone).
- Content warning and expiration added where the event carries them: geocache found logs
  (`GeocacheTemplates.foundLog`), calendar appointments (`CalendarTemplates` day/time builders;
  an edit keeps both) and zap goals (`ZapGoalTemplates.goal`). The expiration is its own tag,
  apart from an appointment's end or a goal's deadline.
- Forms restyled with the kit, no new options: calendar collections, geocaches, cache hunts,
  workouts, communities, git repositories, music tracks and playlists, podcast episodes and
  trailers, nests, relay and geohash chats, Marmot groups. Section cards are
  `ComposerOptionCard(onRemove = null)`; `ComposerFormColumn` and `ComposerLabeledTile` joined
  the kit for them.

## Follow-ups

- The note composer's voice section still uses `VoiceAnonymizationSection` /
  `FileServerSelectionRow`; switch it to `VoiceAnonymizationOptionCard` / `FileServerOptionCard`.
- Voice replies: a content warning needs the event build moved into a commons action first.
- Git issues keep their media row in the description header (a form layout); workouts could
  take a location card.
- `EditNestSheet` and `EditPodcastShowScreen` share restyled pieces (`NestServerFields`,
  `V4VSplitEditor`, `UploadPlaceholder`) but their own fields are still in the old style.
- `MarmotGroupInfoScreen` still uses `MarmotRetentionPicker`; `CreateGroupScreen` keeps a
  private copy of its labels in the kit style.
