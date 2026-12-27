# String resources

Two traps live here: retiring a key without cleaning up its translations, and
getting plural categories wrong.

## Renaming or removing a string key

Deleting or renaming a key in the default `values/strings.xml` **orphans every
`values-*/strings.xml` entry that still declares it**. Android lint reports each
orphan as an `[ExtraTranslation]` **error**, and lint errors abort
`:amethyst:lint<Variant>` — which fails the whole `test-and-build-android` CI job.

**Rule: retire the key in every locale in the same commit that changes the
default locale.** One `git grep -l 'name="old_key"' amethyst/src/main/res` and a
delete pass; there is no follow-up commit that makes it right.

Nothing cleans up after you: translations live only in this repo (Crowdin is
retired), and lint runs against the tree you push.

> 2026-08-31: `d6d5a72e49` renamed `route_video` → `route_media` and
> `new_short` → `new_media`, counting on the translation sync to drop the old keys.
> It cleaned 32 of the 47 locales and left both keys in 15 — 30
> `[ExtraTranslation]` errors, red main. Fixed in `1ce583ec92`.

Renaming rather than editing in place is still correct when the **meaning**
changes (an in-place edit silently keeps 47 translations of the old meaning).
The key is new; the obligation is to delete the old one everywhere at once.

### Checking before you push

Android lint catches this, but takes minutes, so it is a pre-push gate
(`:amethyst:lintPlayDebug` in `.git-hooks/pre-push`), not a per-commit one. Use the
sub-second scan at any time:

```bash
tools/agent-hooks/orphan_strings_check.py
```

It diffs every locale's resource names against its tree's default `values/` and
exits non-zero listing any orphan. It covers **both** resource
systems — the Android res trees (`amethyst/src/main/res`,
`commons/src/androidMain/res`) and the Compose-Multiplatform catalog
(`commonsUI/src/commonMain/composeResources`) — and says which consequence applies:
lint only polices the Android trees, but an orphan in the Compose catalog is the
same mistake and leaves a dead translation behind.

The same script runs at two other layers, so the rule is enforced rather than
merely described:

| Layer | Where | Covers |
|---|---|---|
| CI | the fast `lint` job in `.github/workflows/build.yml` | every PR and every push to `main` |
| Agent session | `tools/agent-hooks/pre-push-orphan-strings.sh`, wired as a `PreToolUse` hook in `.claude/settings.json` and `.codex/hooks.json` | a `git push` or PR creation from a Claude Code or Codex session |

The CI layer is the one that matters most: it catches a PR that no local
session touched. It sits in the 15-minute `lint` job rather than the 60-minute
`test-and-build-android` job that originally caught the 2026-08-31 desync.

The same hook and CI job also run `tools/agent-hooks/locale_layout_check.py`:
a regional folder (`values-es-rES`) may only hold what that region says
differently from its base (`values-es`). See root `AGENTS.md`, "Strings".

They also run `tools/agent-hooks/missing_translations_check.py`: every language must have every
translatable string of every catalog, so a new key is translated in the change that adds it.

## Plural rules

Always consider Slavic / Baltic / Semitic / Celtic languages when a string contains a count. The CLDR plural categories `one` / `other` that English uses are **not enough** — these language families decline the noun on `few`, `many`, `two`, `zero`, etc.

1. **Any string whose noun changes form with the count must be a `<plurals>` resource, not a `<string>`.** If the English reads naturally as "1 X" vs "N X" with a different noun form, it's a plural.
2. **The same applies to thresholds** ("more than %1$d hashtags"). The count IS the threshold, and the noun form depends on it in some languages.
3. **Never hardcode `"1"` in the English text** of a `quantity="one"` item — always use the `%1$d` placeholder. Hardcoding breaks every language whose `one` category covers numbers other than 1 (e.g. some Slavic languages).
4. **Each locale must include every CLDR category it uses**, not just the categories present in English. Quick reference:
   - English / German / Swedish / Brazilian Portuguese / Hungarian: `one`, `other`
   - Czech / Polish / Russian / Ukrainian / Croatian: `one`, `few`, `many`, `other`
   - Arabic: `zero`, `one`, `two`, `few`, `many`, `other`
   - Latvian: `zero`, `one`, `other`
   - Chinese / Japanese: `other` only

   Latvian's `zero` does **not** mean "no items" — it covers 0, 10, 11–19, 20, 30, … (`n % 10 = 0` or `n % 100 = 11..19`), so it fires on most counts and must read as a normal plural form. Never strip `<item quantity="zero">` from `values-lv`; among the locales we ship, only Arabic and Latvian have an integer-bearing `zero`.

## Plural anti-patterns to flag

When adding or reviewing strings, flag these. `tools/agent-hooks/plural_candidates_check.py` warns about
the shapes a regex can see in newly added keys on every push (`--all` scans the whole catalog):

- `<string name="…">%1$d items</string>` where the noun is countable → should be `<plurals>`.
- `<item quantity="one">1 reply</item>` → hardcoded `1`, should be `%1$d reply`.
- A locale `strings.xml` providing only `one`/`other` for Polish / Czech / Russian → missing `few`/`many`, will silently fall through to `other` for counts 2–4, 22–24, etc.
- Two counted nouns in one string (`"%1$d vertices · %2$d faces"`, `"… %2$d responses from %3$d relays"`) → a `<plurals>` picks one form for one count, so split it: one plural per noun, joined in code when the pieces are independent list items (`" · "`), or through a `"%1$s %2$s"` join string when they are sentences a language may punctuate differently. A stats line can be label: value instead (`"New: %1$d · Sent: %2$d"`), where nothing agrees with a number.

## Plural call-site patterns

In a `@Composable`:

```kotlin
import androidx.compose.ui.res.pluralStringResource
// ...
val n = items.size
Text(pluralStringResource(R.plurals.foo, n, n))
```

Pass the count **twice**: once as the CLDR selector, once as the `%1$d` format arg. Hoist the count to a local `val` if computing it is non-trivial (lists, mapNotNull, etc.) — the API forces two reads and you don't want two allocations.

Outside Compose (Workers, callbacks, services), use the project helper:

```kotlin
import com.vitorpamplona.amethyst.ui.pluralStringRes
// ...
pluralStringRes(ctx, R.plurals.foo, count, count)
```

Defined in `amethyst/src/main/java/com/vitorpamplona/amethyst/ui/StringResourceCache.kt` — wraps `ctx.resources.getQuantityString(id, count, *formatArgs)`.

## Workflow for new count strings

1. Add the new `<plurals>` to default `values/strings.xml` with `one` + `other`.
2. If you're also adding a locale-specific translation (e.g. zh, pl), give it that locale's **full CLDR category set** (Polish needs `one`/`few`/`many`/`other`, Chinese only `other`). An `other`-only block in a locale that has more categories fails lint's `MissingQuantity`.
3. If you're **converting** an existing `<string>` to `<plurals>`, you **must** convert it in every locale that already had the `<string>` — otherwise aapt2 will fail with a resource-type mismatch, and an orphaned locale `<string>` trips `ExtraTranslation`. Give each locale its **full CLDR category set** at conversion time. Carrying the old text over as an `other`-only block does **not** work: lint's `MissingQuantity` is an error, so CI fails. Mind the declension too — the retained text is usually the plural form, so reusing it verbatim for `one` yields "1 odpowiedzi".
4. Reference: [Android `<plurals>` docs](https://developer.android.com/guide/topics/resources/string-resource#Plurals) and [CLDR plural rules](https://unicode-org.github.io/cldr-staging/charts/latest/supplemental/language_plural_rules.html).
