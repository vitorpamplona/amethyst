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
 * A tree of `values-<locale>/strings.xml` files in the Amethyst repository that a translation fix may
 * write, with the escaping its build reads them with. Nearly every string is in [COMPOSE]; the few
 * a platform API reads synchronously are in [ANDROID] (AGENTS.md, "Strings").
 */
enum class StringCatalog(
    /** The resource root, from the repository's top folder. */
    val root: String,
) {
    /** compose-resources: resolves only `\n`, `\t`, `\uXXXX` and `\\`, and writes quotes bare. */
    COMPOSE("commonsUI/src/commonMain/composeResources"),

    /** Android `res/`: aapt also needs `\'` and `\"`, and collapses unquoted whitespace. */
    ANDROID("amethyst/src/main/res"),
    ;

    /** The `strings.xml` of [folder] (`values`, `values-pt`, `values-zh-rTW`) as a path of segments. */
    fun path(folder: String): List<String> = root.split('/') + listOf(folder, FILE)

    fun pathText(folder: String): String = path(folder).joinToString("/")

    companion object {
        const val FILE = "strings.xml"
    }
}

/**
 * A locale as the resource folders name it: a language (`pt`, `in` for Indonesian) and maybe a
 * region (`zh-rTW`). [folder] is `values-<it>`.
 */
data class StringLocale(
    val language: String,
    val region: String? = null,
) {
    /** The BCP 47 tag people write: `pt-BR`. */
    val tag: String get() = if (region == null) language else "$language-$region"

    /** The suffix after `values-`: `pt-rBR`. */
    val qualifier: String get() = if (region == null) language else "$language-r$region"

    val folder: String get() = "values-$qualifier"

    /** A regional folder (`values-es-rES`) holds only what that region says differently. */
    val isRegional: Boolean get() = region != null && qualifier !in FULL_REGIONAL

    /** The folder a regional value falls back to: the language's base folder, or English for `en-r*`. */
    val baseFolder: String get() = if (language == "en") "values" else "values-$language"

    override fun toString() = tag

    companion object {
        /** Full Traditional-Chinese files: `values-zh` is Simplified, so they can't fall back to it. */
        val FULL_REGIONAL = setOf("zh-rTW", "zh-rHK")

        /** The codes Android's folders use where the current ISO code differs. */
        private val OLD_CODES = mapOf("id" to "in", "he" to "iw", "yi" to "ji")

        /**
         * [text] as a locale: `pt`, `pt-BR`, `pt_BR`, `pt-rBR`, `values-pt-rBR`, `zh-Hant-TW`… The
         * language is lowercased and given its folder code (`id` → `in`); a script subtag is
         * dropped, except that `zh-Hant` with no region reads as `zh-TW`. Null when it isn't one.
         */
        fun parse(text: String): StringLocale? {
            val parts =
                text
                    .trim()
                    .removePrefix("values-")
                    .replace('_', '-')
                    .split('-')
                    .filter { it.isNotEmpty() }
            if (parts.isEmpty() || parts.size > 3) return null
            val language = parts[0].lowercase()
            if (language.length !in 2..3 || !language.all { it in 'a'..'z' }) return null
            var region: String? = null
            var script: String? = null
            for (part in parts.drop(1)) {
                val candidate = if (part.length == 3 && (part[0] == 'r' || part[0] == 'R') && part.drop(1).all { it.isLetter() }) part.drop(1) else part
                when {
                    candidate.length == 4 && candidate.all { it.isLetter() } -> {
                        script = candidate.lowercase()
                    }

                    candidate.length == 2 && candidate.all { it.isLetter() } -> {
                        if (region != null) return null
                        region = candidate.uppercase()
                    }

                    else -> {
                        return null
                    }
                }
            }
            // Folders here encode no script, but Chinese splits by one: values-zh is Simplified, and
            // Traditional lives in values-zh-rTW (and -rHK). A bare zh-Hant must not land in Simplified.
            if (language == "zh" && script == "hant" && region == null) region = "TW"
            return StringLocale(OLD_CODES[language] ?: language, region)
        }
    }
}

/**
 * Turns a value's text in a `strings.xml` into what the app shows and back, for one [StringCatalog].
 * A translation fix takes and shows text as the user reads it, so neither the user nor the
 * assistant has to know either build's escaping, and [encode] writes it the way the file's own
 * build reads it.
 */
object StringEscaping {
    /**
     * What the app shows for [raw], the text between a `<string>`'s (or an `<item>`'s) tags: CDATA
     * and XML entities resolved, then the catalog's backslash escapes. An escape the catalog does not
     * resolve stays as it is, the way the app would show it.
     */
    fun decode(
        raw: String,
        catalog: StringCatalog,
    ): String {
        val xml = decodeXml(raw)
        return when (catalog) {
            StringCatalog.COMPOSE -> decodeBackslashes(xml, android = false)
            StringCatalog.ANDROID -> decodeAndroid(xml)
        }
    }

    /** [text] as the catalog's build reads it back into exactly [text]. */
    fun encode(
        text: String,
        catalog: StringCatalog,
    ): String {
        val out = StringBuilder(text.length + 8)
        text.forEachIndexed { index, c ->
            when {
                c == '\\' -> {
                    out.append("\\\\")
                }

                c == '\n' -> {
                    out.append("\\n")
                }

                c == '\t' -> {
                    out.append("\\t")
                }

                c == '&' -> {
                    out.append("&amp;")
                }

                c == '<' -> {
                    out.append("&lt;")
                }

                catalog == StringCatalog.ANDROID && (c == '\'' || c == '"') -> {
                    out.append('\\').append(c)
                }

                catalog == StringCatalog.ANDROID && index == 0 && (c == '@' || c == '?') -> {
                    out.append('\\').append(c)
                }

                isInvisibleControl(c) || c.code < 0x20 -> {
                    out.append("\\u").append(
                        c.code
                            .toString(16)
                            .uppercase()
                            .padStart(4, '0'),
                    )
                }

                else -> {
                    out.append(c)
                }
            }
        }
        val encoded = out.toString()
        // aapt collapses runs of whitespace and trims the ends unless the value is in quotes.
        return if (catalog == StringCatalog.ANDROID && (encoded.startsWith(' ') || encoded.endsWith(' ') || "  " in encoded)) "\"$encoded\"" else encoded
    }

    /**
     * The invisible and bidirectional characters no source file may hold raw
     * (`tools/agent-hooks/unicode_controls_check.py`): [encode] writes them as `\uXXXX`, which
     * both builds resolve.
     */
    fun isInvisibleControl(c: Char): Boolean {
        val code = c.code
        return code in 0x202A..0x202E ||
            code in 0x2066..0x2069 ||
            code == 0x200E ||
            code == 0x200F ||
            code == 0x061C ||
            code in 0x200B..0x200D ||
            code == 0xFEFF ||
            code == 0x2060
    }

    private fun decodeXml(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            if (raw.startsWith(CDATA_OPEN, i)) {
                val end = raw.indexOf(CDATA_CLOSE, i + CDATA_OPEN.length)
                if (end < 0) {
                    out.append(raw, i + CDATA_OPEN.length, raw.length)
                    break
                }
                out.append(raw, i + CDATA_OPEN.length, end)
                i = end + CDATA_CLOSE.length
                continue
            }
            val c = raw[i]
            if (c == '&') {
                val end = raw.indexOf(';', i)
                val entity = if (end > i) raw.substring(i + 1, end) else null
                val decoded = entity?.let(::entityOf)
                if (decoded != null) {
                    out.append(decoded)
                    i = end + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun entityOf(name: String): String? =
        when {
            name == "amp" -> "&"
            name == "lt" -> "<"
            name == "gt" -> ">"
            name == "quot" -> "\""
            name == "apos" -> "'"
            name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let(::codePointText)
            name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePointText)
            else -> null
        }

    private fun codePointText(code: Int): String? =
        when {
            code < 0 || code > 0x10FFFF -> {
                null
            }

            code < 0x10000 -> {
                Char(code).toString()
            }

            else -> {
                val v = code - 0x10000
                charArrayOf(Char(0xD800 + (v shr 10)), Char(0xDC00 + (v and 0x3FF))).concatToString()
            }
        }

    /** `\n`, `\t`, `\uXXXX` and `\\`; on [android] also `\'`, `\"`, `\@` and `\?`. */
    private fun decodeBackslashes(
        text: String,
        android: Boolean,
    ): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) {
                out.append(c)
                i++
                continue
            }
            val next = text[i + 1]
            when {
                next == 'n' -> {
                    out.append('\n')
                    i += 2
                }

                next == 't' -> {
                    out.append('\t')
                    i += 2
                }

                next == '\\' -> {
                    out.append('\\')
                    i += 2
                }

                next == 'u' && i + 6 <= text.length && text.substring(i + 2, i + 6).toIntOrNull(16) != null -> {
                    out.append(Char(text.substring(i + 2, i + 6).toInt(16)))
                    i += 6
                }

                android && (next == '\'' || next == '"' || next == '@' || next == '?') -> {
                    out.append(next)
                    i += 2
                }

                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    /** aapt's reading: whitespace runs collapse outside quotes, unescaped quotes delimit, then escapes. */
    private fun decodeAndroid(text: String): String {
        val out = StringBuilder(text.length)
        var quoted = false
        var i = 0
        var pendingSpace = false
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length -> {
                    if (pendingSpace) out.append(' ').also { pendingSpace = false }
                    out.append(decodeBackslashes(text.substring(i, minOf(text.length, if (text[i + 1] == 'u') i + 6 else i + 2)), android = true))
                    i += if (text[i + 1] == 'u' && i + 6 <= text.length) 6 else 2
                    continue
                }

                c == '"' -> {
                    quoted = !quoted
                }

                !quoted && (c == ' ' || c == '\n' || c == '\t' || c == '\r') -> {
                    pendingSpace = out.isNotEmpty()
                }

                else -> {
                    if (pendingSpace) out.append(' ').also { pendingSpace = false }
                    out.append(c)
                }
            }
            i++
        }
        return out.toString()
    }

    private const val CDATA_OPEN = "<![CDATA["
    private const val CDATA_CLOSE = "]]>"
}
