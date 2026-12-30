# Inline feed composers, and where the other FABs go

Status: step 1 (Home) and step 2a (the feeds that post comments, and the relay feed) built;
the rest of step 2 and steps 3–4 are proposals.

## Why

On a wide window the floating New Post button is a phone idiom: a 56dp disc in the bottom-right
corner of a 900px column, far from where the eye reads. Desktop social clients (X, Bluesky's web
app, Mastodon's advanced UI) put the composer where the feed starts. Beside the docked drawer
(`NavigationStyle.PERMANENT_DRAWER`, `MultiPaneShell(resizableLeading = true)`) Home now does the
same, with the composer kit the full screen uses.

![Inline composer, dark, suggesting a mention](screenshots/home-inline-composer-dark.png)

## Step 1: Home (built)

- `rememberInlineNoteComposer` (`screen/loggedIn/home/`) is the first item of Home's LazyColumn
  (`FeedLoaded`'s `header`), and sits above the nudges when the feed is empty
  (`WithHomeCards`), so it scrolls away with the feed.
- It renders `NewPostScreenBody(inline = true)`: same `ShortNotePostViewModel`, mentions, emoji,
  uploads, polls, zap split, content warning, scheduling, AI assistant, autosaved drafts. The
  composer's options stay behind their button (`LocalComposerOptionsInSheet`) so the row stays
  one line; the field doesn't take focus on open.
- Post (or Ctrl/⌘+Enter) sends with `sendPostSync` and clears it for the next note. Expand
  (`OpenInFull`) moves what's written to the full composer: the signed draft when there is one,
  else the text as `Route.NewShortNote(message = …)` (a read-only account can't sign a draft).
- It writes what Home's FAB would (`rememberHomeInlineComposer`, beside `HomeScreenFloatingButton`): a
  comment to the place for Around Me and a geohash feed, to the topic for a hashtag feed, a note
  for every other feed.
- `LocalInlineFeedComposer` (`note/creators/kit/InlineComposer.kt`) is provided by
  `MultiPaneShell` from `resizableLeading`; a screen reading it passes no `floatingButton`.
  Phones, the rail tier and every unmigrated screen keep their FAB. ⌘N (menu bar → New Post)
  still opens the full composer.

## Step 2a: the feeds that post comments (built)

The FABs of the hashtag, geohash, URL and community feeds open the NIP-22 comment composer
(`GenericCommentPostScreen`, `CommentPostViewModel`) aimed at that feed. Beside the docked
drawer each feed now opens with it instead, built the same way as Home's:

| Feed | Inline composer | Writes | Expand opens |
|---|---|---|---|
| Hashtag | `rememberInlineHashtagComposer` | a comment to `#t` (`HashtagId`) | `Route.HashtagPost` |
| Geohash | `rememberInlineGeohashComposer` | a comment to the cell (`GeohashId`) | `Route.GeoPost` |
| URL | `rememberInlineUrlComposer` (under the link's preview) | a comment to the URL (`UrlId`) | `Route.UrlPost` |
| Community (Feed tab only) | `rememberInlineCommunityComposer` | a reply to the definition, checked against its rules | `Route.GenericCommentPost` |
| Relay feed | `rememberInlineNoteComposer` keyed per relay | a note, as its FAB | `Route.NewShortNote` |

- `rememberInlineCommentComposer` (`note/nip22Comments/`) hosts
  `GenericCommentPostBody(inline = true)`, which drops what the feed around it already says (the
  place or post it comments on), its own scrolling and the field's autofocus. `scopeTo` aims the
  composer at the feed when its `scopeKey` is new (Home's topic or place changes keep the text),
  and again after a post, a failed post or an Expand clears it.
- `InlineComposerFrame` and `InlineComposerActions` (the kit) are shared by both composers:
  Ctrl/⌘+Enter, read-only while posting, options behind their button, Expand and Post.
- `RefresheableFeedView` / `RenderFeedState` take a `header`: the list's first item once loaded,
  and above the empty, error and loading states before (`WithFeedHeader`), so the composer is
  there before the feed has anything.

### How the composers are held

The feed item that draws a composer comes and goes: it scrolls out of the LazyColumn, moves
between `RenderFeedState`'s states (loading, empty, loaded) and between Home's pager pages. On iOS
`rememberViewModel` gives each call its own store and clears it when the call leaves composition.
So:

- The screen calls `remember…Composer` **outside** its feed. The view model, its one-time set-up,
  the emoji list and the stripping dialog live there, and the returned composable, the only part
  inside the feed item, just draws.
- Posting, expanding and set-up state is an `InlineComposerSession` owned by the view model, never
  `remember`ed in the item: a post on its way keeps its spinner and its lock when the item comes
  back, and the signature is applied once, so one the user deleted stays deleted.
- Home draws the composer on the page the pager settled on only: every page shares the view
  model, and two text fields must not edit one text.
- Expand is off while files or a voice note are attached (a draft carries no local files), and
  Post and Expand lock each other out while either runs.
- A comment that can't be built (no scope) is not reported as sent:
  `CommentPostViewModel.sendPostSync` returns false and the text stays.
- The writing assistant starts when the composer takes the focus, not when the feed opens.

![Hashtag feed with its composer, after two comments](screenshots/hashtag-inline-composer.png)
![Community feed with its composer](screenshots/community-inline-composer.png)

## Step 2: the other FABs

About 55 screens hand a button to `DisappearingScaffold.floatingButton` (or a Material
`Scaffold.floatingActionButton`). They fall into three groups:

| Group | Examples | Wide-window home |
|---|---|---|
| Post into this feed | ~~Hashtag, Geohash, Community, Relay feed, URL~~ (2a), Pictures, Shorts, Longs, Video, Highlights, Polls | The same inline composer as the feed's first item. The media feeds and polls have their own composers (a picker first, a poll form): each wants a compact inline form of its own, a step per composer. |
| Create a thing in a list | Articles, Calendars, Badges, Products, Bounties, Workouts, Geocaches, Chess, Nests, Bookmark/emoji/interest/mute sets, Git repos, Music | A labelled button in the top bar's trailing actions ("+ New article"): a list doesn't want a text field at its top. |
| Chat lists | Messages, public chats, Marmot, Concord, relay groups, Buzz | The top bar's trailing "+" (new conversation), like a desktop mail/chat client. |

The mechanism is 2a's: the screen reads `LocalInlineFeedComposer`, passes no
`floatingButton` and hands its feed a `header` (or, for the list screens, a top-bar action).
Screens migrate one at a time; an unmigrated screen keeps its FAB.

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
