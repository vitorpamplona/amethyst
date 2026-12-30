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

/** A string found by [TranslationSearch]: its English and what [locale] shows for it now. */
class TranslationMatch(
    val catalog: StringCatalog,
    val key: String,
    val english: StringValue,
    /** The locale's own value, its base language's when it is regional and has none, or null (English shows). */
    val current: StringValue?,
    /** Where [current] comes from: the locale's folder, its base folder, or null. */
    val currentFrom: String?,
)

/**
 * Finds strings by key or by the text the user saw: in English, or in their language as the app
 * shows it. A key that matches exactly comes first, then keys that hold the query, then texts.
 */
object TranslationSearch {
    const val DEFAULT_LIMIT = 15

    suspend fun find(
        query: String,
        locale: StringLocale?,
        read: suspend (StringCatalog, String) -> String?,
        limit: Int = DEFAULT_LIMIT,
    ): List<TranslationMatch> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, TranslationMatch>>()
        val seen = HashSet<Pair<StringCatalog, String>>()
        for (catalog in StringCatalog.entries) {
            val english = read(catalog, "values")?.let(::parseOrNull) ?: continue
            val own = locale?.let { read(catalog, it.folder)?.let(::parseOrNull) }
            val base = locale?.takeIf { it.isRegional }?.let { read(catalog, it.baseFolder)?.let(::parseOrNull) }
            for (entry in english.entries) {
                if (!entry.translatable || !seen.add(catalog to entry.name)) continue
                val englishValue = StringValue.of(entry, catalog) ?: continue
                val ownValue = own?.get(entry.name)?.let { StringValue.of(it, catalog) }
                val baseValue = if (ownValue == null) base?.get(entry.name)?.let { StringValue.of(it, catalog) } else null
                val current = ownValue ?: baseValue
                val score =
                    when {
                        entry.name.lowercase() == needle -> 0
                        needle in entry.name.lowercase() -> 1
                        textOf(englishValue).any { it.lowercase() == needle } -> 2
                        current != null && textOf(current).any { it.lowercase() == needle } -> 2
                        textOf(englishValue).any { needle in it.lowercase() } -> 3
                        current != null && textOf(current).any { needle in it.lowercase() } -> 3
                        else -> continue
                    }
                val from =
                    when {
                        ownValue != null -> locale.folder
                        baseValue != null -> locale?.baseFolder
                        else -> null
                    }
                scored.add(score to TranslationMatch(catalog, entry.name, englishValue, current, from))
            }
        }
        return scored.sortedBy { it.first }.take(limit).map { it.second }
    }

    private fun textOf(value: StringValue): List<String> =
        when (value) {
            is StringValue.Text -> listOf(value.text)
            is StringValue.Plural -> value.items.values.toList()
        }

    private fun parseOrNull(text: String): LocaleStrings? =
        try {
            LocaleStrings.parse(text)
        } catch (e: IllegalArgumentException) {
            null
        }
}
