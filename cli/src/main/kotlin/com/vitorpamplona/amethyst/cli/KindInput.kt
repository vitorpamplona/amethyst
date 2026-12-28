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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.kinds.KindNames
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent

/**
 * An event kind as someone typed it: its number, or its name in quartz's `KindNames`. Case and
 * punctuation don't matter (`relay-list`), but it is the whole name: an event of the wrong kind can't be
 * told from the right one by whoever asked, so part of a name only lists the kinds it could be.
 * Interim: quartz's next release resolves names itself (`KindNames.resolve`), aliases included.
 */
object KindInput {
    const val RANGE = "an event kind (0-65535, or its name: amy kind NAME)"

    /** The kind [raw] is. [flag] names where it was given in the error, a [BadArgs]. */
    fun parse(
        raw: String,
        flag: String,
    ): Int {
        numberOrNull(raw)?.let { return it }
        val hits = if (raw.trim().toBigDecimalOrNull() != null) emptyList() else search(raw)
        if (hits.isEmpty()) throw BadArgs("$flag expects $RANGE, got '$raw'")
        val exact = hits.filter { words(it.second.name) == words(raw) }
        exact.singleOrNull()?.let { return it.first }
        if (exact.isEmpty()) ALIASES[words(raw)]?.let { return it }
        val shown = exact.ifEmpty { hits }.take(SHOWN)
        val more = exact.ifEmpty { hits }.size - shown.size
        throw BadArgs("$flag: '$raw' could be ${shown.joinToString { (kind, info) -> "$kind (${info.name})" }}${if (more > 0) " and $more more" else ""}. Use the number")
    }

    fun numberOrNull(raw: String): Int? = raw.trim().toIntOrNull()?.takeIf { it in 0..65535 }

    /** Every kind whose name contains [query], the closest first: the name itself or another word for it, then names that start with it. */
    fun search(query: String): List<Pair<Int, KindName>> {
        val wanted = words(query)
        if (wanted.isEmpty()) return emptyList()
        return KindNames.names.entries
            .map { it.key to it.value }
            .filter { wanted in words(it.second.name) || ALIASES[wanted] == it.first }
            .sortedWith(
                compareBy(
                    { words(it.second.name) != wanted },
                    { ALIASES[wanted] != it.first },
                    { !words(it.second.name).startsWith(wanted) },
                    { it.first },
                ),
            )
    }

    /** [text] in lower-case words, without their plural `s`: the registry says "Reactions", a person `reaction`. */
    private fun words(text: String): String =
        text
            .lowercase()
            .replace(NOT_WORD, " ")
            .trim()
            .split(' ')
            .joinToString(" ") { if (it.length > 3 && !it.endsWith("ss")) it.removeSuffix("s") else it }

    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
    private const val SHOWN = 6

    /** What NIP-23 itself calls the kind the registry lists as "Blogs", as [words] has it. */
    private val ALIASES = listOf("article", "blog post", "long form content").associateWith { LongFormContentEvent.KIND }
}
