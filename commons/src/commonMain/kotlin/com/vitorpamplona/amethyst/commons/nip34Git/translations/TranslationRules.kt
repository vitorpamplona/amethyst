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

/** A string resource's value as the app shows it: one text, or a text per plural category. */
sealed interface StringValue {
    data class Text(
        val text: String,
    ) : StringValue

    data class Plural(
        /** Category (`one`, `few`, `other`…) to text, in the order they are written. */
        val items: Map<String, String>,
    ) : StringValue

    companion object {
        /** [entry]'s value as [catalog]'s build shows it; null for a `<string-array>`. */
        fun of(
            entry: LocaleEntry,
            catalog: StringCatalog,
        ): StringValue? =
            when (entry.type) {
                LocaleEntryType.STRING -> Text(StringEscaping.decode(entry.rawText, catalog))
                LocaleEntryType.PLURALS -> Plural(entry.rawItems.associate { (q, raw) -> q to StringEscaping.decode(raw, catalog) })
                LocaleEntryType.STRING_ARRAY -> null
            }
    }
}

/**
 * What a translation must keep of its English so the app shows it right and CI takes it: the same
 * kind, the same placeholders, every plural category the language needs, no Android escapes in the
 * Compose catalog. The rules of `tools/strings-translate/batch.py validate` and
 * `tools/agent-hooks/compose_escaping_check.py`, read on the text the app shows. Each problem is one
 * sentence naming the key, for the user or the assistant to fix.
 */
object TranslationRules {
    /** Longer than any string in the catalog by far: a value this long is a mistake, not a translation. */
    const val MAX_LENGTH = 4_000

    private val CATEGORIES = setOf("zero", "one", "two", "few", "many", "other")

    fun check(
        key: String,
        english: StringValue,
        value: StringValue,
        locale: StringLocale,
        catalog: StringCatalog,
    ): List<String> {
        val problems = ArrayList<String>()
        when (english) {
            is StringValue.Text -> {
                if (value !is StringValue.Text) {
                    problems.add("$key is a single string in English, not a plural: give it one text.")
                    return problems
                }
                checkText(key, english.text, value.text, catalog, problems)
                val want = placeholders(english.text)
                val got = placeholders(value.text)
                if (want != got) problems.add("$key: the placeholders must be the same as English's ${want.sortedOrNone()}, not ${got.sortedOrNone()}.")
            }

            is StringValue.Plural -> {
                if (value !is StringValue.Plural) {
                    problems.add("$key is a plural in English: give a text for each of ${PluralCategories.of(locale).needed.sortedByCategory()}.")
                    return problems
                }
                val categories = PluralCategories.of(locale)
                val unknown = value.items.keys - CATEGORIES
                if (unknown.isNotEmpty()) problems.add("$key: ${unknown.sorted()} are not plural categories; use ${CATEGORIES.sortedByCategory()}.")
                val missing = categories.needed - value.items.keys
                if (missing.isNotEmpty()) problems.add("$key: ${locale.language} needs the categories ${categories.needed.sortedByCategory()}; missing ${missing.sortedByCategory()}.")
                val extra = (value.items.keys intersect CATEGORIES) - categories.allowed
                if (extra.isNotEmpty()) problems.add("$key: ${locale.language} has no ${extra.sortedByCategory()} category; use ${categories.allowed.sortedByCategory()}.")
                val want =
                    placeholders(
                        english.items["other"] ?: english.items.values
                            .lastOrNull()
                            .orEmpty(),
                    )
                value.items.forEach { (quantity, text) ->
                    val name = "$key[$quantity]"
                    checkText(name, english.items[quantity] ?: english.items["other"].orEmpty(), text, catalog, problems)
                    val got = placeholders(text)
                    val spelledOut = quantity == "one" && categories.oneIsExactlyOne && got.all { it in want } && (want - got).all { it.endsWith("d") }
                    // Arabic drops the numeral idiomatically.
                    if (!spelledOut && got != want && locale.language != "ar" && text.isNotBlank()) {
                        problems.add("$name: the placeholders must be the same as English's ${want.sortedOrNone()}, not ${got.sortedOrNone()}.")
                    }
                }
            }
        }
        return problems
    }

    private fun checkText(
        name: String,
        english: String,
        text: String,
        catalog: StringCatalog,
        problems: MutableList<String>,
    ) {
        if (text.isBlank()) {
            problems.add("$name is empty.")
            return
        }
        if (text.length > MAX_LENGTH) problems.add("$name is ${text.length} characters long; a translation is never that long.")
        if ("%%" in text) problems.add("$name: \"%%\" shows as two percent signs here; write one %.")
        if (catalog == StringCatalog.COMPOSE && ("\\'" in text || "\\\"" in text)) {
            problems.add("$name: write ' and \" without a backslash; this catalog shows the backslash.")
        }
        val wrapped = text.length > 1 && text.first() == '"' && text.last() == '"'
        val englishWrapped = english.length > 1 && english.first() == '"' && english.last() == '"'
        if (wrapped && !englishWrapped) problems.add("$name: the quotes around it would show; drop them.")
        bareFormat(text)?.let { problems.add("$name: \"$it\" is not positional; write %1\$s, %2\$d… as English does.") }
    }

    /**
     * The format placeholders of [text], as written: `%1$s`, `%2$d`, and also what compose-resources
     * does not format (a bare `%s`, a width as in `%1$02d`, a precision), so a translation that
     * uses one differs from an English that doesn't. `%%` and a `%` before anything else are text.
     */
    fun placeholders(text: String): Set<String> {
        val out = LinkedHashSet<String>()
        var i = 0
        while (i < text.length) {
            if (text[i] != '%') {
                i++
                continue
            }
            var j = i + 1
            while (j < text.length && text[j].isDigit()) j++
            if (j > i + 1 && text.getOrNull(j) != '$') j = i + 1
            if (text.getOrNull(j) == '$') j++
            while (j < text.length && text[j] in FLAGS) j++
            while (j < text.length && text[j].isDigit()) j++
            if (text.getOrNull(j) == '.') {
                j++
                while (j < text.length && text[j].isDigit()) j++
            }
            val type = text.getOrNull(j)
            if (type != null && type in CONVERSIONS) {
                out.add(text.substring(i, j + 1))
                i = j + 1
            } else {
                i++
            }
        }
        return out
    }

    private const val FLAGS = "-#+0"
    private const val CONVERSIONS = "sdf"

    private fun bareFormat(text: String): String? = placeholders(text).firstOrNull { '$' !in it }

    private fun Set<String>.sortedOrNone(): String = if (isEmpty()) "(none)" else sorted().joinToString(", ")

    private fun Set<String>.sortedByCategory(): String = sortedBy { listOf("zero", "one", "two", "few", "many", "other").indexOf(it).let { i -> if (i < 0) 99 else i } }.joinToString(", ")
}
