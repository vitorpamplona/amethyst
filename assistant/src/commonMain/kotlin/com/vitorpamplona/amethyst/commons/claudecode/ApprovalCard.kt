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
import com.vitorpamplona.amethyst.commons.model.User
import kotlinx.serialization.json.JsonObject

/**
 * What a pending call to one of the app's own tools would do, for its approval card, as data:
 * which sentences ([CardKey]) with which names, amounts and quotes. The UI words it from string
 * resources (`commonsUI`, `ApprovalCardText`), so the card reads in the user's language while
 * commons stays headless. One line per entry of [lines].
 */
@Immutable
class ApprovalCard(
    val lines: List<CardText>,
    /** Pictures the call would publish (PNG or JPEG bytes), drawn under the lines so the user sees them first. */
    val pictures: List<ByteArray> = emptyList(),
) {
    // By content: a card drawn again for the same call is the same card.
    override fun equals(other: Any?): Boolean = other is ApprovalCard && lines == other.lines && pictures.size == other.pictures.size && pictures.indices.all { pictures[it].contentEquals(other.pictures[it]) }

    override fun hashCode(): Int = lines.hashCode() * 31 + pictures.sumOf { it.contentHashCode() }

    override fun toString(): String = "ApprovalCard(lines=$lines, pictures=${pictures.size})"
}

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

    /**
     * A person, by name: the UI watches [user] and asks the relays for their profile, so the name
     * shows once it is known and the npub only until then. Holding [user] keeps it in the cache,
     * which forgets a user nothing points to.
     */
    data class Person(
        val user: User,
        /** Also shows the npub, as `name (npub1…)`, where telling two people apart matters. */
        val withNpub: Boolean = false,
    ) : CardText

    /**
     * A note, by its author and the start of its text ([resolved]): the UI watches [note] and asks
     * the relays for it, so a note the cache doesn't hold yet fills in when it arrives. Holding
     * [note] keeps it in the cache.
     */
    data class Post(
        val note: Note,
    ) : CardText {
        /** The note as it stands now: by its author with a snippet, or its id while it isn't loaded. */
        fun resolved(): CardText {
            val event = note.event ?: return phrase(CardKey.NOTE_ID, verbatim(noteIdOf(note)))
            val snippet = verbatim(snippetOf(event.content))
            val author = note.author
            return if (author != null) phrase(CardKey.NOTE_BY, Person(author), snippet) else phrase(CardKey.NOTE_QUOTED, snippet)
        }
    }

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

    /**
     * Loads what [card] needs to say what calling [tool] with [arguments] would do (a recipient's
     * relays, to warn that a message may not reach them), before the card is shown. The chat waits
     * for it a short while at most ([PREPARE_TIMEOUT_MS]), then shows the card with what it has.
     */
    suspend fun prepare(
        tool: String,
        arguments: JsonObject,
    ) {}

    companion object {
        /** How long a card waits for [prepare] before it shows. */
        const val PREPARE_TIMEOUT_MS = 3_000L
    }
}

/** A card of [lines], the null ones (an optional line that doesn't apply) left out. */
fun cardOf(vararg lines: CardText?): ApprovalCard = ApprovalCard(lines.filterNotNull())

fun phrase(
    key: CardKey,
    vararg args: CardText,
): CardText = CardText.Text(key, args.toList())

fun counted(
    key: CardCountKey,
    count: Long,
    vararg args: CardText,
): CardText = CardText.Count(key, count, args.toList())

fun counted(
    key: CardCountKey,
    count: Int,
    vararg args: CardText,
): CardText = CardText.Count(key, count.toLong(), args.toList())

fun verbatim(text: String): CardText = CardText.Verbatim(text)

fun itemsOf(items: List<String>): CardText = CardText.Items(items.map(::verbatim))

/** How much of a note's text a card quotes. */
const val CARD_SNIPPET = 80

/** The start of [text] on one line, as a card quotes it. */
fun snippetOf(text: String): String = shorten(text, CARD_SNIPPET)

/** [text] in quotation marks, the locale's own. */
fun quoted(text: String): CardText = phrase(CardKey.QUOTED, verbatim(text))

/** An amount in sats, or "an unknown amount" when the call didn't say. */
fun satsCard(sats: Long?): CardText = if (sats == null) phrase(CardKey.AMOUNT_UNKNOWN) else counted(CardCountKey.SATS, sats)

/** [name], or [fallback] when there is none. */
fun nameOr(
    name: String?,
    fallback: CardKey,
): CardText = name?.takeIf { it.isNotBlank() }?.let(::verbatim) ?: phrase(fallback)

/**
 * A note the card is about: "Alice's note “gm”" when it's loaded, its id when only the id is
 * known, "a note" when nothing is.
 */
fun noteCard(note: Note?): CardText = if (note == null) phrase(CardKey.A_NOTE) else CardText.Post(note)

/** [user] by name, watched: see [CardText.Person]. */
fun personCard(
    user: User,
    withNpub: Boolean = false,
): CardText = CardText.Person(user, withNpub)

/** Each of [users] by name, comma-separated. */
fun peopleCard(users: List<User>): CardText = CardText.Items(users.map { personCard(it) })

/** "Comment: …" for a zap's `comment` argument, or null when there is none. */
fun commentLine(arguments: JsonObject): CardText? = arguments.string("comment")?.takeIf { it.isNotBlank() }?.let { phrase(CardKey.COMMENT, verbatim(it)) }

/** "Marked sensitive", with the reason when [reason] gives one. */
fun sensitiveLine(reason: String): CardText = if (reason.isBlank()) phrase(CardKey.MARKED_SENSITIVE) else phrase(CardKey.MARKED_SENSITIVE_BECAUSE, verbatim(reason))

/** The people the card names outside its notes, each once, in the order they come. */
fun ApprovalCard.people(): List<User> {
    val out = LinkedHashSet<User>()

    fun walk(text: CardText) {
        when (text) {
            is CardText.Person -> out.add(text.user)
            is CardText.Text -> text.args.forEach(::walk)
            is CardText.Count -> text.args.forEach(::walk)
            is CardText.Items -> text.items.forEach(::walk)
            is CardText.Post, is CardText.Verbatim -> Unit
        }
    }
    lines.forEach(::walk)
    return out.toList()
}

/** The notes the card names, each once, in the order they come. */
fun ApprovalCard.notes(): List<Note> {
    val out = LinkedHashSet<Note>()

    fun walk(text: CardText) {
        when (text) {
            is CardText.Post -> out.add(text.note)
            is CardText.Text -> text.args.forEach(::walk)
            is CardText.Count -> text.args.forEach(::walk)
            is CardText.Items -> text.items.forEach(::walk)
            is CardText.Person, is CardText.Verbatim -> Unit
        }
    }
    lines.forEach(::walk)
    return out.toList()
}
