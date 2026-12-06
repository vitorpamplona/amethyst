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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Note
import kotlinx.serialization.json.JsonObject

/**
 * What a pending call to one of the app's own tools would do, for its approval card, as data:
 * which sentences ([CardKey]) with which names, amounts and quotes. The UI words it from string
 * resources (`commonsUI`, `ApprovalCardText`), so the card reads in the user's language while
 * commons stays headless. One line per entry of [lines].
 */
@Immutable
data class ApprovalCard(
    val lines: List<CardText>,
)

/** One piece of a card: a sentence, a counted sentence, the user's own data, or a list of pieces. */
@Immutable
sealed interface CardText {
    /** The sentence [key], its `%1$s`… filled by [args] in order. */
    data class Text(
        val key: CardKey,
        val args: List<CardText> = emptyList(),
    ) : CardText

    /** The plural sentence [key] for [count]: `%1$d` is the count, [args] fill `%2$s` onwards. */
    data class Count(
        val key: CardCountKey,
        val count: Long,
        val args: List<CardText> = emptyList(),
    ) : CardText

    /** Data shown as it is, never translated: a post's text, a name, a relay, a link. */
    data class Verbatim(
        val text: String,
    ) : CardText

    /** Several pieces in a row, comma-separated; [CardKey.NONE] when empty. */
    data class Items(
        val items: List<CardText>,
    ) : CardText
}

/**
 * A tool server whose approval cards are [ApprovalCard]s rather than English
 * ([com.vitorpamplona.agents.HostToolServer.describe]). The chat asks it first.
 */
interface ApprovalCards {
    /** What calling [tool] with [arguments] would do, or null to show the call's input. Changes nothing. */
    fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard?
}

/** A card of [lines], the null ones (an optional line that doesn't apply) left out. */
internal fun cardOf(vararg lines: CardText?): ApprovalCard = ApprovalCard(lines.filterNotNull())

internal fun phrase(
    key: CardKey,
    vararg args: CardText,
): CardText = CardText.Text(key, args.toList())

internal fun counted(
    key: CardCountKey,
    count: Long,
    vararg args: CardText,
): CardText = CardText.Count(key, count, args.toList())

internal fun counted(
    key: CardCountKey,
    count: Int,
    vararg args: CardText,
): CardText = CardText.Count(key, count.toLong(), args.toList())

internal fun verbatim(text: String): CardText = CardText.Verbatim(text)

internal fun itemsOf(items: List<String>): CardText = CardText.Items(items.map(::verbatim))

/** How much of a note's text a card quotes. */
internal const val CARD_SNIPPET = 80

/** The start of [text] on one line, as a card quotes it. */
internal fun snippetOf(text: String): String = shorten(text, CARD_SNIPPET)

/** [text] in quotation marks, the locale's own. */
internal fun quoted(text: String): CardText = phrase(CardKey.QUOTED, verbatim(text))

/** An amount in sats, or "an unknown amount" when the call didn't say. */
internal fun satsCard(sats: Long?): CardText = if (sats == null) phrase(CardKey.AMOUNT_UNKNOWN) else counted(CardCountKey.SATS, sats)

/** [name], or [fallback] when there is none. */
internal fun nameOr(
    name: String?,
    fallback: CardKey,
): CardText = name?.takeIf { it.isNotBlank() }?.let(::verbatim) ?: phrase(fallback)

/**
 * A note the card is about: "Alice's note “gm”" when it's loaded, its id when only the id is
 * known, "a note" when nothing is.
 */
internal fun noteCard(note: Note?): CardText {
    if (note == null) return phrase(CardKey.A_NOTE)
    val event = note.event ?: return phrase(CardKey.NOTE_ID, verbatim(noteIdOf(note)))
    val snippet = verbatim(snippetOf(event.content))
    val author = note.author?.toBestDisplayName()
    return if (author != null) phrase(CardKey.NOTE_BY, verbatim(author), snippet) else phrase(CardKey.NOTE_QUOTED, snippet)
}

/** "Comment: …" for a zap's `comment` argument, or null when there is none. */
internal fun commentLine(arguments: JsonObject): CardText? = arguments.string("comment")?.takeIf { it.isNotBlank() }?.let { phrase(CardKey.COMMENT, verbatim(it)) }

/** "Marked sensitive", with the reason when [reason] gives one. */
internal fun sensitiveLine(reason: String): CardText = if (reason.isBlank()) phrase(CardKey.MARKED_SENSITIVE) else phrase(CardKey.MARKED_SENSITIVE_BECAUSE, verbatim(reason))
