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
package com.vitorpamplona.amethyst.commons.claudecode

/**
 * This card with the data in it unable to pass for the card's own lines: a pull request's title is
 * its author's to write, line breaks and all. Names and titles go on one line; a [CardKey.QUOTED]
 * text keeps its lines. Neither keeps the invisible characters that reorder or hide text.
 */
fun ApprovalCard.tidied() = ApprovalCard(lines.map { it.tidied() }, pictures)

/** One piece of a card, tidied as [ApprovalCard.tidied] tidies a line. */
fun CardText.tidied(): CardText = tidied(keepLines = false)

private fun CardText.tidied(keepLines: Boolean): CardText =
    when (this) {
        is CardText.Text -> copy(args = args.map { it.tidied(key == CardKey.QUOTED) })

        is CardText.Count -> copy(args = args.map { it.tidied(keepLines = false) })

        is CardText.Items -> copy(items = items.map { it.tidied(keepLines) })

        is CardText.Verbatim -> CardText.Verbatim(cardTidy(text, keepLines))

        // Worded when shown, from the cache as it is then: the UI tidies those words (cardTidy).
        is CardText.Person, is CardText.Post -> this
    }

private val LINE_BREAKS = Regex("[\\s\\u0085\\u2028\\u2029]+")

/**
 * [text] as a card can show it: on one line unless [keepLines], without the invisible characters that
 * reorder or hide text. For data put on a card when it is shown, a name read from a profile.
 */
fun cardTidy(
    text: String,
    keepLines: Boolean,
): String {
    val lines = if (keepLines) text else text.replace(LINE_BREAKS, " ").trim()
    return lines.filter { it == '\n' || it == '\t' || it.code == ZWJ || it.code == ZWNJ || (it.category != CharCategory.FORMAT && it.category != CharCategory.CONTROL) }
}

/** Joiners that emoji and several scripts are written with. */
private const val ZWNJ = 0x200C
private const val ZWJ = 0x200D
