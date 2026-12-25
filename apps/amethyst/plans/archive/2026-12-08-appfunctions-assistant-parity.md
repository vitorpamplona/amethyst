# App Functions and the assistant: one set of tools

**Status:** done (2026-12-08). Android `play` flavor only.

## Problem

Android's App Functions (for Gemini, `appfunctions/AmethystAppFunctions.kt`) and the in-app
Amethyst assistant (`:features:assistant`'s tool servers) were written apart: 22 hand-written functions
against about 150 assistant tools, with different coverage and behavior, and nothing that kept
them in step as either side grew.

## Design

- **The assistant's tools are the source.** `AssistantTools.ALL` (`:features:assistant`) lists every tool
  server's tools: settings, account and screen (`CORE`) plus `SPECS`.
- **Generated App Functions run the assistant's own code.** Each assistant tool without a
  hand-written twin gets a typed App Function in the generated region of `AmethystAppFunctions`:
  its KDoc is the tool's description (minus the approval-card sentences), its parameters are
  typed from the JSON schema (`string`, `integer` → `Long`, `number`, `boolean`, string arrays →
  `List<String>`, anything else as JSON text), and its body calls `AssistantToolBridge.call`.
  It returns `AssistantToolResult(text, isError)`.
- **`AssistantToolBridge`** builds the tool servers for the signed-in account on an
  `AccountViewModel` of their own (`AndroidAppRoot.createAccountViewModel` in a private
  `ViewModelStore`), with no screen, and rebuilds them when the account changes.
- **No approval cards.** The assistant asks on a card before signing, paying or sending; an App
  Function can't show one, so it runs straight away, as the hand-written write verbs always did,
  and Gemini's own confirmation is the gate. An external NIP-55 signer (Amber) can't show its
  approval from a background dispatch either, so every tool that isn't read-only refuses with it.
- **`AppFunctionParity`** maps each hand-written function to its assistant twins (`HAND_WRITTEN`),
  marks the tools a hand-written function does in full (`COVERED`, not generated again), and
  gives the reason for each tool with no App Function (`SKIPPED`: navigation and screen tools,
  and `upload_file`, which takes a path Gemini can't give).

## The guard

`AppFunctionParityTest` (`apps/amethyst/src/testPlay`, run by the pre-push hook and CI through
`:amethyst:testPlayDebugUnitTest`) fails when:

- a hand-written App Function is missing from `HAND_WRITTEN`, or names a tool that doesn't exist;
- an assistant tool is neither generated, `COVERED` nor `SKIPPED`;
- the generated region differs from what the tool specs generate (whitespace and trailing commas
  aside, so spotless can format it).

After adding or changing an assistant tool:

```bash
REGENERATE_APP_FUNCTIONS=1 ./gradlew :amethyst:testPlayDebugUnitTest --tests "*AppFunctionParityTest*"
./gradlew spotlessApply
```

## Gaps closed on the assistant side

What the hand-written functions did that no assistant tool did: `read_my_account`;
`search_notes` `type` (notes or articles); NIP-05 checks in `search_people`; `read_home_feed`
`refresh` and its digest (counts, top hashtags, most mentioned); `read_live_streams` `everyone`;
`read_recent_messages` (DMs across conversations, asked each time).

## Open

- On the API 36 emulator the system indexes no App Functions of the `.debug` package at all
  (`AppSearchAppsUtil: buildAppFunctionMetadataFromPackageInfo: Failed to get property`), the
  hand-written ones included, so Gemini discovery of the generated functions is unverified there.
  The APK's `amethyst_app_functions.xml` lists all of them.
- 140-odd functions is many for Gemini's picker; if it chooses poorly, move tools to `SKIPPED`.
