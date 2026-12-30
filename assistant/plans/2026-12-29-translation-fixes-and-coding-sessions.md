# The assistant proposes translation fixes and starts coding sessions

**Date:** 2026-12-29
**Status:** Built (2026-12-29). Part 1 is `commons/…/nip34Git/translations/`,
`TranslationToolServer` (`amethyst-translations`) and `amy git translate` / `translate-find`; Part 2 is
`CodingSessionToolServer` (`amethyst-coding`) in `codingAgents`. Part 1b (pictures of where a label shows: pointing at it on screen, and the preview catalog) is `commonsUI/…/ui/translations/` and `StringPreviews`. The repository is fixed to the
official announcement (`AmethystRepository`), read at the tip its maintainers signed. The rules found
real bugs in today's catalogs, listed in `CatalogCorpusTest.knownBugs` and left for their own fix:
`%1$02d` in the call-duration strings of most locales, Latvian `cashu_sats*` without `zero`, and a
few French and Portuguese `one` items that drop their placeholder.
**Follows:** `commons/plans/2026-12-07-assistant-everywhere.md`, the translation-only PR exception
in `CONTRIBUTING-WITH-AI.md` ("Exception: translation-only PRs").

## The goal

Two new things the assistant can do:

1. **Fix a translation and send it as a pull request**, on every platform. Someone reading
   Amethyst in their own language sees a wrong or missing string and tells the assistant. The
   assistant drafts the fix, shows the change, and sends it as a NIP-34 proposal signed with the
   user's key. It needs no GitHub account, no clone and no Gradle. This is the path for the people
   we most want translations from: native speakers using the app, most of them on phones.
2. **Start a coding session for work that touches code**, on the desktop only. The assistant
   writes the brief from what the user showed it (a bug, a screen, a note) and asks to open a
   workstream. Once the user approves, the session belongs to the user. The assistant never sends
   the session's first message and never drives it afterwards.

## Rules both tools follow

- **Every call shows an approval card, in every permission mode.** The assistant reads untrusted
  content (notes, DMs, web pages, the source files themselves). A crafted note must not be able to
  publish under the user's key or start an agent with push rights. Both tools are in their
  server's `ALWAYS_ASK`, the same as posting (`PostingToolServer.ALWAYS_ASK`) and `add_repository`
  (`WorkstreamToolServer`).
- **Nothing hides the content.** The card shows the exact change or brief that will go out: every
  key with its old and new value, or every repository and the full brief.
- **A read-only login refuses**, the way posting does (`readOnlyRefusal()`).

## Part 1: translation fixes (all platforms)

### Survey: what exists

| Piece | Where | Reuse? |
|---|---|---|
| Edit files on a branch's tip and open a NIP-34 PR from the app: one commit by the user, pushed to the repo's GRASP servers, then the event published | `commons/…/nip34Git/proposal/GitProposals.kt`, `proposeEdit(target, sourceClones, branch, parent, changes, message, description, title)` | **Reuse as is.** It is in `commonMain`, so it runs on Android, iOS, desktop and web. `GitProposalViewModel.proposeEdit` and `amy git edit` (`GitProposeCommands.kt`) already call it |
| Finding a repository's announcement, clones and branch tip | `GitProposals.targetFor(repositoryNote)`, `branches(cloneUrl)`; the edit screen `commonsUI/…/gitRepo/GitNewPullRequest.kt` | Reuse |
| Reading the repo's files from the app | `SourceToolServer` (raw GitHub at the running version's tag) | Reuse it to **find** the key and show the current text. The edit itself is made from the file at the target branch's tip, read through `GitObjectSource`, not from GitHub |
| Locale rules: placeholder parity, Compose escaping, CLDR plural categories, regional values that repeat the base | Python only: `tools/agent-hooks/missing_translations_check.py`, `compose_escaping_check.py`, `locale_layout_check.py`, the `find-missing-translations` skill | **Write new in Kotlin** (below). The hooks don't run on a phone, and the proposal must pass them in CI |
| A `strings.xml` reader or writer in Kotlin | none | **Write new** |
| How a tool server gets on the assistant | `AssistantToolSpec` and `AssistantTools.SPECS`, bound through `AssistantRuntime.bind(extra = …)` / `ClaudeCodeService.bindAssistant` | Add one spec |

### What to build

1. **`commons/…/nip34Git/translations/LocaleStrings.kt`**: a reader and writer for one
   compose-resources `strings.xml` that edits by key and keeps everything else byte for byte
   (comments, order, indentation, the license header). It changes a `<string>`'s text and an
   `<item quantity=…>` inside a `<plurals>`, adds a missing key, and puts new keys at the position
   where the English catalog has them. It reads the file as text, not through a DOM that would
   reformat it. It's pure Kotlin in `commonMain`, and unit-tested on real locale files: a
   round trip with no edits must give back the same bytes.
2. **`commons/…/nip34Git/translations/TranslationRules.kt`**: the checks CI would fail on,
   ported from the Python hooks and tested against them on the current catalog (both must agree
   on every file):
   - the same positional placeholders as English (`%1$s`, `%2$d`), and no bare `%s`;
   - Compose escaping: `'` and `"` bare, no `\'`, no value wrapped in quotes;
   - every CLDR plural category the locale needs (the table in `find-missing-translations`);
   - the key exists in English `values/` (no orphans);
   - a regional folder doesn't repeat its base value;
   - no raw invisible or bidirectional Unicode (`unicode_controls_check.py`).
   A fix that fails a check is refused with the reason, so the assistant can correct it.
3. **`commons/…/nip34Git/translations/TranslationFix.kt`**: the action (AGENTS.md, "Actions live
   in `commons`"). It takes a `GitProposals`, the repository (amethyst; quartz has no strings), a
   locale and a list of `key → value` (or `key → quantity → value`). It reads the locale file at
   the target branch's tip, applies the edits with `LocaleStrings`, runs `TranslationRules`, and
   calls `proposeEdit` with one commit. The paths it may write are limited to
   `commonsUI/src/commonMain/composeResources/values-*/strings.xml` and
   `amethyst/src/main/res/values-*/strings.xml`. **It never writes English `values/`**: a change to
   the English wording isn't translation-only (`CONTRIBUTING-WITH-AI.md`) and needs every locale.
   - Commit message: `fix(i18n): <locale> <n> strings`, conventional.
   - PR description: what `CONTRIBUTING.md` asks for a translation-only PR. It names the locale and
     the keys, says whether the user marked themselves a native speaker (the card has a checkbox,
     remembered per locale), lists the terms the assistant was unsure of, and has the AI
     disclosure line.
4. **`assistant/…/claudecode/TranslationToolServer.kt`**, `SPEC` in `AssistantTools.SPECS`. It has
   two tools:
   - `find_translation(locale, text_or_key)`, read-only: searches the English catalog and the
     locale for a key or for the text the user saw on screen, and returns key, English, current
     value and plural categories. Built on `SourceToolServer`'s cached files.
   - `propose_translation_fix(locale, edits, unsure_terms)`, in `ALWAYS_ASK`: its approval card
     lists every key as English, then old value, then new value, plus the target repository and
     branch, and says the PR is public and signed by the user. On approval it calls
     `TranslationFix` and answers with the proposal's `nostr:` link and its gitworkshop.dev URL.
   - Brief: the assistant prefers the locale's house terms (the `find-missing-translations`
     table: grep the file for a term before coining one), keeps placeholders, and asks the user
     when unsure instead of guessing.
5. **Approval card text** in `ApprovalCardKeys` (`assistant`), with its strings in `assistantUI`'s
   compose resources, **translated into all 40 locales** with every plural category ("Strings" in
   AGENTS.md). "%1$d strings" is a `<plurals>`.
6. **`amy git translate <locale> <key>=<value>…`** in `cli/…/GitProposeCommands.kt`. It calls the
   same `TranslationFix`, so the interop test in `cli/tests/` exercises the app's path.

### Open question for the maintainer

Should the target repository be fixed to the official amethyst announcement
(`nostr://npub1gcxz…/relay.ngit.dev/amethyst`) or picked from what the cache holds? Fixing it is
simpler and safer (a forged announcement can't redirect the proposal). The plan assumes fixed,
with the address in one constant.

### Tests

- `LocaleStrings`: byte-identical round trip over every locale file; an edit to a `<string>`, an
  edit to a plural item, a new key placed where English has it.
- `TranslationRules`: each rule, plus agreement with the Python hooks over the whole catalog (a
  test that runs both, skipped when there is no `python3`).
- `TranslationFix`: against an in-memory git transport, so it needs no network. It checks the
  commit holds one changed file, refuses `values/`, refuses a path outside the two roots, and
  refuses a broken placeholder.
- `TranslationToolServer`: the card's contents, the read-only refusal, and that the tool is
  always-ask in every permission mode.
- End to end: `amy git translate` against a local GRASP or relay setup in `cli/tests/`.
- Run on the device. Desktop: ask the assistant to fix a Portuguese string, approve the card, and
  see the proposal on gitworkshop.dev. Android: the same on an emulator with an AI key. iOS:
  simulator.

## Part 1b: seeing where a label shows (all platforms)

A translator thinks in screens, not keys. Two ways to tie a key to a picture of it:

- **Point at it** (`translation_point`). `LabelPointerHost` (commonsUI, around `AmethystAppContent`)
  arms a capture bar; the user goes to the label and taps Capture. It records two frames, one as
  is and one with `LocalStringKeys` set to a `StringKeyRecorder(showKeys = true)`, which makes
  every `stringRes` / `pluralStringRes` draw its key. The user then taps the label on the frozen
  frame. The tool gets both crops (720x400, a red ring on the tap) and the keys the screen drew.
  The model reads the key under the ring. `stringRes` reads a static local, so with no recorder
  the normal path costs one read. Desktop grabs the focused window through its `SkiaLayer`,
  popups included (`DesktopAppRoot.screenGrabber`); other platforms record the root's graphics
  layer, which misses dialogs drawn in their own windows.
- **The preview catalog.** `StringPreviewCatalogGenerator` (commonsUI jvmTest, off unless
  `-PstringPreviewsOut=<folder>`) finds every parameterless `@Preview` by a source scan and calls
  it through Compose's reflective invoker with a non-drawing recorder. It boxes each key by
  matching the text it drew against the semantics tree, and writes `manifest.json`
  (`StringPreviewCatalog`) and one PNG per preview named by its SHA-256, ready for Blossom. The
  apps read it through `AppServices.stringPreviews`: the folder or address in
  `AMETHYST_STRING_PREVIEWS`, else `StringPreviewCatalog.PUBLISHED_URL`, which stays null until
  the maintainer publishes one. `translation_find` then attaches a boxed crop for the first
  matches.

- **Try the fix in place** (`translation_try`). The recorder also takes overrides
  (`LabelOverride`, built by `labelOverrides` from the draft's changes), which `stringRes` draws
  instead of the app's text. While a try is armed, the whole app shows the fix, so the user can
  go to any screen with the label. Capture takes the fixed frame and then the frame as it is now;
  one tap gives aligned before and after crops, with no ring so the new text can be read. A
  plural's new form is picked by the category of the form the app chose, found among the old
  texts (the CLDR rule is internal to compose-resources). The model checks the fit, and the card
  and the pull request show both pictures. The card draws them pixel for pixel around their
  middle: scaled to its width, a label was too small to judge.

Either picture becomes a `picture_id` that `translation_draft` takes. The approval card shows it
and says anyone will see it. On approval it goes to the user's Blossom server and into the pull
request under "Where it shows", where only a plain http(s) address is written.

Open: publishing the catalog (who uploads it, and to which servers) and regenerating it in CI.

## Part 2: coding sessions (desktop only)

The phone and iOS apps have no Claude Code or Codex CLI and no `:codingAgents`, so this part leaves
them out ("Exception" in AGENTS.md, "One experience"). Doing it from a phone through cloud
sessions is separate work, not part of this plan.

### Survey: what exists

| Piece | Where | Reuse? |
|---|---|---|
| Creating a workstream: a folder, fresh clones on `agent/<name>` branches, the push guard, the first message | `ClaudeCodeService.newWorkstream(urls, name, agent, inContainer, permissionMode, environmentId, firstMessage, item, start)` | **Reuse.** Pass `firstMessage = null` and put the brief in the composer instead (below) |
| Repositories a session can clone (local mirrors, the user's GitHub, NIP-34 repos seen) | `RepoCatalog.kt`, `RepoCandidate` | Reuse to check and label the URLs on the card |
| A desktop-only tool server on the assistant | `ScreenToolServer` behind `AssistantRuntime(hasScreenTools)` | Same pattern: `hasCodingTools` |
| An approval card the app always asks | `WorkstreamToolServer` (`add_repository`, `confirm`) | Same pattern |

### What to build

1. **`codingAgents/…/claudecode/CodingSessionToolServer.kt`** with one tool,
   `start_coding_session(repositories, brief, title?)`, in `ALWAYS_ASK`. It is offered only when
   `ClaudeCodeService` finds a CLI that can run workstreams (`hasCodingTools`). Otherwise it isn't
   in the tool list at all, so the assistant doesn't suggest a session that can't open.
2. **The card** shows:
   - each repository with its `RepoCatalog` label, and a warning on a URL the catalog doesn't
     know;
   - the full brief;
   - the agent (Claude Code or Codex), and local or in a container;
   - what the session may push to (its `agent/<name>` branches, through the push guard).
   The user can edit the brief and the title on the card before approving.
3. **On approval**, it calls `newWorkstream` with no first message. Then it puts the brief in the
   new chat's composer as a draft and opens the chat on the coding screen. **The user sends it.**
   This matters because workstreams start in the agent's most hands-off mode
   (`workstreamModeOf`): one more look and one more tap from the user is what keeps an injected
   brief from running unseen.
4. **No tools into the session.** The assistant gets back the workstream's name and nothing that
   lets it read or prompt the session. To follow the work, the user opens the session.
5. **Card strings** in `assistantUI` (or `codingAgentsUI` if only it shows them), translated into
   all 40 locales.

### Tests

- `CodingSessionToolServer`: the card's contents, the tool is absent when no CLI is found, it is
  always-ask in every mode, and `newWorkstream` is called with `firstMessage = null`.
- Run on the desktop: ask the assistant to "open a session to fix X", check the card, approve, and
  see the workstream open with the brief in the composer and nothing sent. Then decline once and
  check that nothing was cloned.

## Order

1. `LocaleStrings` + `TranslationRules` with their tests. These are the risky part: a bad write
   corrupts a locale file in a public PR.
2. `TranslationFix` + `amy git translate`, tested end to end on a local setup.
3. `TranslationToolServer` + card strings in every locale; run on desktop, Android and iOS.
4. `CodingSessionToolServer`; run on desktop.

Parts 1 and 2 are independent and can ship separately. Part 1 comes first because it reaches the
most users and needs nothing installed.
