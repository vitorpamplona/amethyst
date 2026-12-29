/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.nip34Git.translations

/** One string a translation fix sets: its key, and its text as the app should show it. */
class TranslationEdit(
    val key: String,
    val value: StringValue,
)

/** What a fix does to one key in one file. */
enum class TranslationChangeKind {
    /** The locale had the key; its text changes. */
    CHANGED,

    /** The locale lacked the key (the app showed English); it gets one. */
    ADDED,

    /** A regional value now says what its language's base file says, so the regional copy goes. */
    REMOVED_SAME_AS_BASE,
}

class TranslationChange(
    val catalog: StringCatalog,
    val key: String,
    val english: StringValue,
    /** What the locale had, or null when it showed English. */
    val before: StringValue?,
    /** What it will have; for [TranslationChangeKind.REMOVED_SAME_AS_BASE], the base value it falls back to. */
    val after: StringValue,
    val kind: TranslationChangeKind,
)

/**
 * A translation fix worked out against the files at one commit: what changes ([changes]), why
 * some edits can't go in ([problems]) and what was already so ([unchanged]), and the new text of
 * each file it touches ([files], path to text). Only a plan with no problems and some change is
 * proposed.
 */
class TranslationPlan(
    val locale: StringLocale,
    val changes: List<TranslationChange>,
    val problems: List<String>,
    val unchanged: List<String>,
    val files: Map<List<String>, String>,
) {
    val canPropose: Boolean get() = problems.isEmpty() && changes.isNotEmpty() && files.isNotEmpty()
}

/**
 * Works out a translation fix: [TranslationEdit]s by key, checked against English with
 * [TranslationRules] and applied to the locale's `strings.xml` files with [LocaleStrings], so the
 * rest of each file stays byte for byte. It reads files through [read] (catalog and folder to text,
 * null when there is none) and changes nothing itself: [TranslationProposer] reads them at a
 * commit and proposes the result.
 *
 * It writes only `values-<locale>/strings.xml` of the two catalogs, never English `values/`, which
 * would need every locale changed with it (`CONTRIBUTING-WITH-AI.md`, "Exception: translation-only
 * PRs"). A key in both catalogs with the same English changes in both.
 */
object TranslationFix {
    /** More than a fix: a batch this big goes through `tools/strings-translate/batch.py` instead. */
    const val MAX_EDITS = 60

    suspend fun plan(
        asked: StringLocale,
        edits: List<TranslationEdit>,
        read: suspend (StringCatalog, String) -> String?,
    ): TranslationPlan {
        val problems = ArrayList<String>()
        val unchanged = ArrayList<String>()
        val changes = ArrayList<TranslationChange>()
        val parsed = HashMap<Pair<StringCatalog, String>, LocaleStrings?>()

        suspend fun file(
            catalog: StringCatalog,
            folder: String,
        ): LocaleStrings? {
            val key = catalog to folder
            if (key in parsed) return parsed[key]
            val text = read(catalog, folder)
            val strings =
                text?.let {
                    try {
                        LocaleStrings.parse(it)
                    } catch (e: IllegalArgumentException) {
                        problems.add("${catalog.pathText(folder)} can't be read safely: ${e.message}.")
                        null
                    }
                }
            parsed[key] = strings
            return strings
        }

        // pt-BR, de-DE: with no folder of its own the app shows that region the base language, so the fix goes there.
        val locale = if (asked.region != null && read(StringCatalog.COMPOSE, asked.folder) == null) StringLocale(asked.language) else asked
        if (locale.region == null && locale.language == "en") {
            return TranslationPlan(locale, emptyList(), listOf("English (values/) is the source, not a translation: change it in a code change that updates every locale."), emptyList(), emptyMap())
        }
        if (edits.isEmpty()) return TranslationPlan(locale, emptyList(), listOf("No strings to change."), emptyList(), emptyMap())
        if (edits.size > MAX_EDITS) {
            return TranslationPlan(locale, emptyList(), listOf("${edits.size} strings is more than one fix ($MAX_EDITS at most); send them in smaller fixes."), emptyList(), emptyMap())
        }
        edits
            .groupBy { it.key }
            .filterValues { it.size > 1 }
            .keys
            .forEach { problems.add("$it is given more than once.") }

        val fileEdits = LinkedHashMap<Pair<StringCatalog, String>, MutableList<LocaleFileEdit>>()
        val composeLocale = file(StringCatalog.COMPOSE, locale.folder)
        if (composeLocale == null) {
            problems.add("Amethyst has no ${locale.folder} translation. Adding a language is a bigger change than a fix: ask in an issue.")
            return TranslationPlan(locale, emptyList(), problems, emptyList(), emptyMap())
        }

        for (edit in edits) {
            val key = edit.key.trim()
            val inCatalogs =
                StringCatalog.entries.mapNotNull { catalog ->
                    val english = file(catalog, "values") ?: return@mapNotNull null
                    val entry = english[key] ?: return@mapNotNull null
                    Triple(catalog, english, entry)
                }
            if (inCatalogs.isEmpty()) {
                problems.add("$key is not a string of Amethyst's English catalog.")
                continue
            }
            if (inCatalogs.all { !it.third.translatable }) {
                problems.add("$key is marked translatable=\"false\": it stays the same in every language.")
                continue
            }
            val first = inCatalogs.first { it.third.translatable }
            val firstEnglish = StringValue.of(first.third, first.first)
            if (firstEnglish == null) {
                problems.add("$key is a string-array, which a fix here can't change.")
                continue
            }
            // A key in both trees with different English is two strings: only the first one is meant.
            val targets = inCatalogs.filter { it.third.translatable && (it === first || StringValue.of(it.third, it.first) == firstEnglish) }
            for ((catalog, english, entry) in targets) {
                val englishValue = StringValue.of(entry, catalog) ?: continue
                val target = file(catalog, locale.folder)
                if (target == null) {
                    // The Android tree lacks some regional folders the Compose one has: nothing to do there.
                    if (catalog != first.first) continue
                    problems.add("${catalog.pathText(locale.folder)} doesn't exist.")
                    continue
                }
                val rule = TranslationRules.check(key, englishValue, edit.value, locale, catalog)
                if (rule.isNotEmpty()) {
                    problems.addAll(rule)
                    break
                }
                val current = target[key]?.let { StringValue.of(it, catalog) }
                val base = if (locale.isRegional) file(catalog, locale.baseFolder)?.get(key)?.let { StringValue.of(it, catalog) } else null
                val pending = fileEdits.getOrPut(catalog to locale.folder) { ArrayList() }
                when {
                    base != null && base == edit.value -> {
                        if (current != null) {
                            pending.add(LocaleFileEdit.Remove(key))
                            changes.add(TranslationChange(catalog, key, englishValue, current, base, TranslationChangeKind.REMOVED_SAME_AS_BASE))
                        } else {
                            unchanged.add("$key: ${locale.folder} already falls back to the same text in ${locale.baseFolder}.")
                        }
                    }

                    current == edit.value -> {
                        unchanged.add("$key: ${locale.folder} already says that.")
                    }

                    else -> {
                        val after = english.names.let { names -> names.subList(0, names.indexOf(key).coerceAtLeast(0)).lastOrNull { it in target } }
                        pending.add(fileEditOf(key, edit.value, englishValue, catalog, after))
                        changes.add(TranslationChange(catalog, key, englishValue, current, edit.value, if (current == null) TranslationChangeKind.ADDED else TranslationChangeKind.CHANGED))
                    }
                }
            }
        }

        val files = LinkedHashMap<List<String>, String>()
        if (problems.isEmpty()) {
            for ((where, list) in fileEdits) {
                if (list.isEmpty()) continue
                val (catalog, folder) = where
                val original = parsed[where] ?: continue
                val text =
                    try {
                        original.edit(list)
                    } catch (e: IllegalArgumentException) {
                        problems.add("${catalog.pathText(folder)}: ${e.message}.")
                        continue
                    }
                problems.addAll(verify(catalog, folder, original, text, list))
                files[catalog.path(folder)] = text
            }
        }
        return TranslationPlan(locale, changes, problems, unchanged, if (problems.isEmpty()) files else emptyMap())
    }

    private fun fileEditOf(
        key: String,
        value: StringValue,
        english: StringValue,
        catalog: StringCatalog,
        after: String?,
    ): LocaleFileEdit =
        when (value) {
            is StringValue.Text -> {
                LocaleFileEdit.SetString(key, StringEscaping.encode(value.text, catalog), after)
            }

            is StringValue.Plural -> {
                // English's order first (zero, one, two, few, many, other), as the files write them.
                val order = listOf("zero", "one", "two", "few", "many", "other")
                val items =
                    value.items.entries
                        .sortedBy { order.indexOf(it.key).let { i -> if (i < 0) order.size else i } }
                        .map { it.key to StringEscaping.encode(it.value, catalog) }
                LocaleFileEdit.SetPlurals(key, items, after)
            }
        }

    /**
     * Reads [text] back and checks the fix did only what it says: every edited key reads as the new
     * value, no key appeared twice, and every other key is exactly as it was.
     */
    private fun verify(
        catalog: StringCatalog,
        folder: String,
        original: LocaleStrings,
        text: String,
        edits: List<LocaleFileEdit>,
    ): List<String> {
        val path = catalog.pathText(folder)
        val reread =
            try {
                LocaleStrings.parse(text)
            } catch (e: IllegalArgumentException) {
                return listOf("$path would no longer read: ${e.message}. Nothing was changed.")
            }
        val problems = ArrayList<String>()
        if (reread.duplicates.isNotEmpty() && reread.duplicates != original.duplicates) problems.add("$path would declare ${reread.duplicates.sorted()} twice.")
        val edited = edits.associateBy { it.name }
        for (entry in original.entries) {
            if (entry.name in edited) continue
            val after = reread[entry.name]
            if (after == null || text.substring(after.start, after.end) != original.text.substring(entry.start, entry.end)) {
                problems.add("$path: ${entry.name} would change too, which it shouldn't. Nothing was changed.")
            }
        }
        for (edit in edits) {
            val entry = reread[edit.name]
            when (edit) {
                is LocaleFileEdit.Remove -> {
                    if (entry != null) problems.add("$path: ${edit.name} would still be there.")
                }

                is LocaleFileEdit.SetString -> {
                    if (entry?.rawText != edit.raw) problems.add("$path: ${edit.name} would not read back as written.")
                }

                is LocaleFileEdit.SetPlurals -> {
                    if (entry?.rawItems != edit.items) problems.add("$path: ${edit.name} would not read back as written.")
                }
            }
        }
        return problems
    }
}
