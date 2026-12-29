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

/**
 * The CLDR plural categories a `<plurals>` of each language needs, the way
 * `tools/strings-translate/batch.py validate` asks Babel for them: [needed] are the categories an
 * ordinary count reaches (whole numbers to 10,000 and a few fractions), [allowed] every one the
 * language has. A category only whole millions reach (pt, fr, es, it `many`) is allowed but not
 * needed. Copied from CLDR through Babel for every language the catalogs have; a language not here
 * falls back to `one` + `other`.
 */
class PluralCategories(
    val needed: Set<String>,
    val allowed: Set<String>,
    /** `one` covers exactly 1, so a `one` item may spell the count out ("once") instead of `%1$d`. */
    val oneIsExactlyOne: Boolean,
) {
    companion object {
        private val ONE_OTHER = PluralCategories(setOf("one", "other"), setOf("one", "other"), oneIsExactlyOne = true)
        private val ONE_OTHER_LOOSE = PluralCategories(setOf("one", "other"), setOf("one", "other"), oneIsExactlyOne = false)
        private val ONE_OTHER_MILLIONS = PluralCategories(setOf("one", "other"), setOf("one", "many", "other"), oneIsExactlyOne = true)
        private val ONE_OTHER_MILLIONS_LOOSE = PluralCategories(setOf("one", "other"), setOf("one", "many", "other"), oneIsExactlyOne = false)
        private val OTHER = PluralCategories(setOf("other"), setOf("other"), oneIsExactlyOne = false)
        private val SLAVIC = PluralCategories(setOf("one", "few", "many", "other"), setOf("one", "few", "many", "other"), oneIsExactlyOne = true)
        private val SLAVIC_LOOSE = PluralCategories(setOf("one", "few", "many", "other"), setOf("one", "few", "many", "other"), oneIsExactlyOne = false)

        private val BY_LANGUAGE =
            mapOf(
                "ar" to PluralCategories(setOf("zero", "one", "two", "few", "many", "other"), setOf("zero", "one", "two", "few", "many", "other"), oneIsExactlyOne = true),
                "bn" to ONE_OTHER_LOOSE,
                "cs" to SLAVIC,
                "de" to ONE_OTHER,
                "el" to ONE_OTHER,
                "en" to ONE_OTHER,
                "eo" to ONE_OTHER,
                "es" to ONE_OTHER_MILLIONS,
                "fa" to ONE_OTHER_LOOSE,
                "fi" to ONE_OTHER,
                "fr" to ONE_OTHER_MILLIONS_LOOSE,
                "hi" to ONE_OTHER_LOOSE,
                "hu" to ONE_OTHER,
                "in" to OTHER,
                "it" to ONE_OTHER_MILLIONS,
                "ja" to OTHER,
                "ko" to OTHER,
                "lv" to PluralCategories(setOf("zero", "one", "other"), setOf("zero", "one", "other"), oneIsExactlyOne = false),
                "nl" to ONE_OTHER,
                "pl" to SLAVIC,
                "pt" to ONE_OTHER_MILLIONS_LOOSE,
                "ru" to SLAVIC_LOOSE,
                "sl" to PluralCategories(setOf("one", "two", "few", "other"), setOf("one", "two", "few", "other"), oneIsExactlyOne = false),
                "sr" to PluralCategories(setOf("one", "few", "other"), setOf("one", "few", "other"), oneIsExactlyOne = false),
                "sv" to ONE_OTHER,
                "sw" to ONE_OTHER,
                "ta" to ONE_OTHER,
                "th" to OTHER,
                "tr" to ONE_OTHER,
                "uk" to SLAVIC_LOOSE,
                "uz" to ONE_OTHER,
                // CLDR 48 gives Vietnamese a `one` (0 and 1); Android's ICU and every vi file here use `other` alone.
                "vi" to PluralCategories(setOf("other"), setOf("one", "other"), oneIsExactlyOne = false),
                "zh" to OTHER,
            )

        /** The categories of [locale]'s language (its region changes none of the catalog's). */
        fun of(locale: StringLocale): PluralCategories = BY_LANGUAGE[locale.language] ?: ONE_OTHER

        /** Whether [locale]'s language has a table here, rather than the `one` + `other` guess. */
        fun isKnown(locale: StringLocale): Boolean = locale.language in BY_LANGUAGE
    }
}
