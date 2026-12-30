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

/** A string resource's kind, as the element that declares it. */
enum class LocaleEntryType(
    val tag: String,
) {
    STRING("string"),
    PLURALS("plurals"),
    STRING_ARRAY("string-array"),
}

/**
 * One `<string>`, `<plurals>` or `<string-array>` of a [LocaleStrings] file, as raw text: where it
 * sits in the file, so an edit replaces exactly it and nothing around it.
 */
class LocaleEntry(
    val name: String,
    val type: LocaleEntryType,
    val translatable: Boolean,
    /** The element's opening tag, as written (`<string name="x" formatted="false">`). */
    val openTag: String,
    /** Where the element's line starts: its indentation is part of it. */
    val lineStart: Int,
    /** Where the element starts (its `<`). */
    val start: Int,
    /** Just past its closing tag. */
    val end: Int,
    /** Just past its line's end (the newline after it), or [end] when more follows on the line. */
    val lineEnd: Int,
    /** A `<string>`'s text between its tags; empty for the other kinds. */
    val rawText: String,
    /** Where [rawText] starts and ends in the file. */
    val textStart: Int,
    val textEnd: Int,
    /** A `<plurals>`'s items, quantity to raw text, in file order. */
    val rawItems: List<Pair<String, String>>,
    /** The indentation of the element's line. */
    val indent: String,
    /** The indentation of its first `<item>` line, when it has one on a line of its own. */
    val itemIndent: String?,
)

/**
 * A `strings.xml` read as text, never through a DOM, so an edit by key leaves every other byte as it
 * was: the license header, comments, the order and the indentation. [entries] are in file order; a
 * name declared twice (a broken file) is in [duplicates].
 */
class LocaleStrings private constructor(
    val text: String,
    val entries: List<LocaleEntry>,
) {
    private val byName: Map<String, LocaleEntry> = entries.associateBy { it.name }

    val duplicates: Set<String> =
        entries
            .groupingBy { it.name }
            .eachCount()
            .filterValues { it > 1 }
            .keys

    operator fun get(name: String): LocaleEntry? = byName[name]

    operator fun contains(name: String): Boolean = name in byName

    val names: List<String> get() = entries.map { it.name }

    /** The file with [edits] applied, each by its key; untouched text stays byte for byte. */
    fun edit(edits: List<LocaleFileEdit>): String {
        if (edits.isEmpty()) return text
        // Replacements of the file's own text, applied from the end so earlier offsets hold.
        val replacements = ArrayList<Triple<Int, Int, String>>()
        val insertions = LinkedHashMap<Int, StringBuilder>()
        val closing = closingTagStart()
        for (edit in edits) {
            when (edit) {
                is LocaleFileEdit.SetString -> {
                    val entry = byName[edit.name]
                    if (entry != null) {
                        require(entry.type == LocaleEntryType.STRING) { "${edit.name} is a ${entry.type.tag}, not a string" }
                        replacements.add(Triple(entry.textStart, entry.textEnd, edit.raw))
                    } else {
                        insertions.getOrPut(insertionPoint(edit.after, closing)) { StringBuilder() }.append(stringElement(edit.name, edit.raw, DEFAULT_INDENT)).append('\n')
                    }
                }

                is LocaleFileEdit.SetPlurals -> {
                    val entry = byName[edit.name]
                    if (entry != null) {
                        require(entry.type == LocaleEntryType.PLURALS) { "${edit.name} is a ${entry.type.tag}, not a plurals" }
                        val element = pluralsElement(entry.openTag, edit.items, entry.indent, entry.itemIndent ?: (entry.indent + DEFAULT_INDENT))
                        replacements.add(Triple(entry.start, entry.end, element.removePrefix(entry.indent)))
                    } else {
                        val element = pluralsElement("<plurals name=\"${edit.name}\">", edit.items, DEFAULT_INDENT, DEFAULT_INDENT + DEFAULT_INDENT)
                        insertions.getOrPut(insertionPoint(edit.after, closing)) { StringBuilder() }.append(element).append('\n')
                    }
                }

                is LocaleFileEdit.Remove -> {
                    val entry = byName[edit.name] ?: continue
                    replacements.add(Triple(entry.lineStart, entry.lineEnd, ""))
                }
            }
        }
        insertions.forEach { (at, block) -> replacements.add(Triple(at, at, block.toString())) }
        // From the end. At one offset a replacement goes before an insertion, so the inserted block
        // lands in front of the replaced text, not inside it; two edits of one range would
        // overwrite each other, so the last one given wins and the other is skipped.
        val ordered =
            replacements.withIndex().sortedWith(
                compareByDescending<IndexedValue<Triple<Int, Int, String>>> { it.value.first }
                    .thenByDescending { it.value.second }
                    .thenByDescending { it.index },
            )
        val out = StringBuilder(text)
        var lowest = Int.MAX_VALUE
        for ((_, r) in ordered) {
            val (from, to, with) = r
            if (to > lowest && from != to) continue
            out.setRange(from, to, with)
            lowest = from
        }
        return out.toString()
    }

    /** Just past the line of [after], else the line of `</resources>`. */
    private fun insertionPoint(
        after: String?,
        closing: Int,
    ): Int {
        val entry = after?.let { byName[it] }
        if (entry != null && entry.lineEnd > entry.end) return entry.lineEnd
        return closing
    }

    /** Where the line holding `</resources>` starts (or the tag itself, when more is on its line). */
    private fun closingTagStart(): Int {
        val at = text.lastIndexOf("</resources>")
        require(at >= 0) { "no </resources> in the file" }
        val lineStart = text.lastIndexOf('\n', at - 1) + 1
        return if (text.substring(lineStart, at).isBlank()) lineStart else at
    }

    companion object {
        // `string-array` before `string`: the longer tag first, or `<string-array` reads as a `<string`.
        private val TYPES_LONGEST_FIRST = LocaleEntryType.entries.sortedByDescending { it.tag.length }

        const val DEFAULT_INDENT = "    "

        fun stringElement(
            name: String,
            raw: String,
            indent: String,
        ) = "$indent<string name=\"$name\">$raw</string>"

        fun pluralsElement(
            openTag: String,
            items: List<Pair<String, String>>,
            indent: String,
            itemIndent: String,
        ): String =
            buildString {
                append(indent).append(openTag).append('\n')
                items.forEach { (quantity, raw) ->
                    append(itemIndent)
                        .append("<item quantity=\"")
                        .append(quantity)
                        .append("\">")
                        .append(raw)
                        .append("</item>\n")
                }
                append(indent).append("</plurals>")
            }

        /** Reads [text]; throws [IllegalArgumentException] when it isn't a resources file it can edit safely. */
        fun parse(text: String): LocaleStrings = LocaleStrings(text, Scanner(text).entries())
    }

    /**
     * Where [marker] next occurs in [text] at or after a position, remembered: asked again from
     * anywhere up to that occurrence, it doesn't search again, so asking for every element of a
     * file costs one pass over it in all.
     */
    private class NextOf(
        val text: String,
        val marker: String,
    ) {
        private var from = Int.MAX_VALUE
        private var at = -1

        fun next(i: Int): Int {
            if (i < from || (at in 0 until i)) {
                from = i
                at = text.indexOf(marker, i)
            }
            return at
        }
    }

    /** Walks the file's elements, skipping comments and CDATA, the way an XML reader would. */
    private class Scanner(
        val text: String,
    ) {
        fun entries(): List<LocaleEntry> {
            val out = ArrayList<LocaleEntry>()
            var i = 0
            while (i < text.length) {
                val lt = text.indexOf('<', i)
                if (lt < 0) break
                when {
                    text.startsWith("<!--", lt) -> {
                        i = endOf("-->", lt + 4)
                    }

                    text.startsWith("<![CDATA[", lt) -> {
                        i = endOf("]]>", lt + 9)
                    }

                    text.startsWith("<?", lt) -> {
                        i = endOf("?>", lt + 2)
                    }

                    else -> {
                        val type = typeAt(lt)
                        if (type == null) {
                            i = lt + 1
                        } else {
                            val entry = element(type, lt)
                            out.add(entry)
                            i = entry.end
                        }
                    }
                }
            }
            return out
        }

        private fun endOf(
            close: String,
            from: Int,
        ): Int {
            val at = text.indexOf(close, from)
            require(at >= 0) { "unclosed ${close.reversed()} at $from" }
            return at + close.length
        }

        /** The next CDATA and comment from a position, each found once: searched per element, they made a parse quadratic. */
        private val cdatas = NextOf(text, "<![CDATA[")
        private val comments = NextOf(text, "<!--")

        private fun typeAt(lt: Int): LocaleEntryType? =
            TYPES_LONGEST_FIRST.firstOrNull { type ->
                text.startsWith("<" + type.tag, lt) && text.getOrNull(lt + 1 + type.tag.length).let { it == ' ' || it == '>' || it == '\t' || it == '\n' || it == '/' || it == '\r' }
            }

        private fun element(
            type: LocaleEntryType,
            start: Int,
        ): LocaleEntry {
            val openEnd = text.indexOf('>', start)
            require(openEnd > 0) { "unclosed <${type.tag} at $start" }
            val openTag = text.substring(start, openEnd + 1)
            val name = attribute(openTag, "name") ?: throw IllegalArgumentException("<${type.tag}> with no name at $start")
            val translatable = attribute(openTag, "translatable") != "false"
            val lineStart = text.lastIndexOf('\n', start - 1) + 1
            val before = text.substring(lineStart, start)
            val ownLine = before.isBlank()
            val indent = if (ownLine) before else ""
            val selfClosing = openTag.endsWith("/>")
            val closeTag = "</${type.tag}>"
            val textStart = openEnd + 1
            val textEnd = if (selfClosing) textStart else closeOf(closeTag, textStart)
            val end = if (selfClosing) textStart else textEnd + closeTag.length
            val lineEnd = lineEndAfter(end)
            val inner = text.substring(textStart, textEnd)
            val items = if (type == LocaleEntryType.PLURALS) items(inner) else emptyList()
            val itemIndent =
                if (type == LocaleEntryType.PLURALS) {
                    val firstItem = inner.indexOf("<item")
                    if (firstItem >= 0) {
                        val itemLineStart = inner.lastIndexOf('\n', firstItem - 1) + 1
                        inner.substring(itemLineStart, firstItem).takeIf { itemLineStart > 0 && it.isBlank() }
                    } else {
                        null
                    }
                } else {
                    null
                }
            return LocaleEntry(
                name = name,
                type = type,
                translatable = translatable,
                openTag = openTag,
                lineStart = if (ownLine) lineStart else start,
                start = start,
                end = end,
                lineEnd = if (ownLine) lineEnd else end,
                rawText = if (type == LocaleEntryType.STRING) inner else "",
                textStart = textStart,
                textEnd = textEnd,
                rawItems = items,
                indent = indent,
                itemIndent = itemIndent,
            )
        }

        /** The closing tag's position at or after [from], past any comment or CDATA in between. */
        private fun closeOf(
            closeTag: String,
            from: Int,
        ): Int {
            var i = from
            while (true) {
                val close = text.indexOf(closeTag, i)
                require(close >= 0) { "no $closeTag after $from" }
                val cdata = cdatas.next(i).takeIf { it in 0 until close }
                val comment = comments.next(i).takeIf { it in 0 until close }
                val skip = listOfNotNull(cdata, comment).minOrNull() ?: return close
                i = if (skip == cdata) endOf("]]>", skip + 9) else endOf("-->", skip + 4)
            }
        }

        private fun lineEndAfter(end: Int): Int {
            var i = end
            while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
            if (i < text.length && text[i] == '\r') i++
            return if (i < text.length && text[i] == '\n') i + 1 else end
        }

        private fun items(inner: String): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            var i = 0
            while (true) {
                val open = inner.indexOf("<item", i)
                if (open < 0) break
                val comment = inner.indexOf("<!--", i).takeIf { it in 0 until open }
                if (comment != null) {
                    val end = inner.indexOf("-->", comment + 4)
                    require(end >= 0) { "unclosed comment in a <plurals>" }
                    i = end + 3
                    continue
                }
                val openEnd = inner.indexOf('>', open)
                require(openEnd > 0) { "unclosed <item>" }
                val tag = inner.substring(open, openEnd + 1)
                val quantity = attribute(tag, "quantity") ?: throw IllegalArgumentException("<item> with no quantity")
                var close = inner.indexOf("</item>", openEnd + 1)
                val cdata = inner.indexOf("<![CDATA[", openEnd + 1)
                if (cdata in 0 until close) {
                    val cdataEnd = inner.indexOf("]]>", cdata + 9)
                    require(cdataEnd >= 0) { "unclosed CDATA in an <item>" }
                    close = inner.indexOf("</item>", cdataEnd + 3)
                }
                require(close >= 0) { "unclosed <item>" }
                out.add(quantity to inner.substring(openEnd + 1, close))
                i = close + "</item>".length
            }
            return out
        }
    }
}

/** The value of [name] in an opening tag, or null. */
internal fun attribute(
    tag: String,
    name: String,
): String? {
    var from = 0
    while (true) {
        val at = tag.indexOf("$name=", from)
        if (at < 0) return null
        val before = tag.getOrNull(at - 1)
        if (before == ' ' || before == '\t' || before == '\n' || before == '\r') {
            val quote = tag.getOrNull(at + name.length + 1)
            if (quote == '"' || quote == '\'') {
                val end = tag.indexOf(quote, at + name.length + 2)
                if (end > 0) return tag.substring(at + name.length + 2, end)
            }
        }
        from = at + name.length
    }
}

/** One change of a locale file, by key; raw text is already escaped for the file's catalog. */
sealed interface LocaleFileEdit {
    val name: String

    class SetString(
        override val name: String,
        val raw: String,
        /** For a key the file lacks: the key it goes after (the one before it in English), else the end. */
        val after: String? = null,
    ) : LocaleFileEdit

    class SetPlurals(
        override val name: String,
        val items: List<Pair<String, String>>,
        val after: String? = null,
    ) : LocaleFileEdit

    class Remove(
        override val name: String,
    ) : LocaleFileEdit
}
