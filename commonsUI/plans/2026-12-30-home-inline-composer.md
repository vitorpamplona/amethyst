# Home's inline composer, and where the other FABs go

Status: step 1 (Home) built; steps 2–4 are proposals.

## Why

On a wide window the floating New Post button is a phone idiom: a 56dp disc in the bottom-right
corner of a 900px column, far from where the eye reads. Desktop social clients (X, Bluesky's web
app, Mastodon's advanced UI) put the composer where the feed starts. Beside the docked drawer
(`NavigationStyle.PERMANENT_DRAWER`, `MultiPaneShell(resizableLeading = true)`) Home now does the
same, with the composer kit the full screen uses.

![Inline composer, dark, suggesting a mention](screenshots/home-inline-composer-dark.png)

## Step 1: Home (built)

- `InlineNoteComposer` (`screen/loggedIn/home/`) is the first item of Home's LazyColumn
  (`FeedLoaded`'s `header`), and sits above the nudges when the feed is empty
  (`WithHomeCards`), so it scrolls away with the feed.
- It renders `NewPostScreenBody(inline = true)`: same `ShortNotePostViewModel`, mentions, emoji,
  uploads, polls, zap split, content warning, scheduling, AI assistant, autosaved drafts. The
  composer's options stay behind their button (`LocalComposerOptionsInSheet`) so the row stays
  one line; the field doesn't take focus on open.
- Post (or Ctrl/⌘+Enter) sends with `sendPostSync` and clears it for the next note. Expand
  (`OpenInFull`) moves what's written to the full composer: the signed draft when there is one,
  else the text as `Route.NewShortNote(message = …)` (a read-only account can't sign a draft).
- `LocalHomeInlineComposer` is provided by `MultiPaneShell` from `resizableLeading`, and
  `NewNoteButton` returns early while it is true. Phones, the rail tier and every other screen
  keep their FAB. ⌘N (menu bar → New Post) still opens the full composer.

## Step 2: the other FABs

About 55 screens hand a button to `DisappearingScaffold.floatingButton` (or a Material
`Scaffold.floatingActionButton`). They fall into three groups:

| Group | Examples | Wide-window home |
|---|---|---|
| Post into this feed | Hashtag, Geohash, Community, Relay feed, URL, Pictures, Shorts, Longs, Video, Highlights, Polls | The same inline composer as the feed's first item, prefilled (hashtag, geohash, community, relay). Pictures/video open the media picker from it. |
| Create a thing in a list | Articles, Calendars, Badges, Products, Bounties, Workouts, Geocaches, Chess, Nests, Bookmark/emoji/interest/mute sets, Git repos, Music | A labelled button in the top bar's trailing actions ("+ New article"): a list doesn't want a text field at its top. |
| Chat lists | Messages, public chats, Marmot, Concord, relay groups, Buzz | The top bar's trailing "+" (new conversation), like a desktop mail/chat client. |

The mechanism generalises Home's: one `LocalFabPlacement` (or a `ScreenLayoutSpec` flag) that
says "the shell is docked", read by `DisappearingScaffold`, which then draws `floatingButton`
nowhere and asks the screen for a `topAction` / `feedHeader` instead. Screens migrate one at a
time; an unmigrated screen keeps its FAB.

## Step 3: back to top

Today `BackToTopButton` (a small FAB) stacks above the screen's FAB in `DisappearingScaffold`'s
floating slot, independent of it: with Home's FAB gone it already shows alone in the corner,
which is where it is now:

![Back to top alone in the corner once Home's FAB is gone](screenshots/home-inline-composer-back-to-top.png)

Options once the FABs leave:

1. **Keep it in the corner** (current behaviour). Cheap, consistent with phones, but a lone
   floating disc is the idiom we're removing.
2. **A pill at the top of the feed**, under the top bar: "↑ Back to top", or "↑ 12 new posts"
   when the feed has unseen items above. `NewPostsChip` / `NewPostsChipState`
   (`ui/feeds/`) already implements the counting pill and is tested, but nothing composes it
   yet. One pill does both jobs, and it sits where the reader looks. **Recommended.**
3. **Re-select the screen in the drawer/sidebar**: `TabReselectCoordinator` already scrolls
   Home to the top when its row is clicked again. Keep it as the keyboard/mouse path, plus
   Home/End or ⌘↑ in the menu bar, but it's invisible, so not the only way.

So: 2 as the visible affordance and 3 as the shortcut, both reading the same `BackToTopState`.

## Step 4: phones

Nothing changes on phones: the FAB is the right idiom with a thumb. Every switch above is
keyed on the docked shell, so the bottom bar tier is untouched.
