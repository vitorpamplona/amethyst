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
package com.vitorpamplona.amethyst.commons.model.composer

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Dao
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import kotlinx.coroutines.CancellationException

/**
 * Finds the people and events a message cites and rewrites each citation as a NIP-27 `nostr:` uri.
 *
 * People are written as `nostr:nprofile1…` (key plus relay hints), unless [npubMentions] asks for
 * `nostr:npub1…`. NIP-27 allows both; Buzz's clients only turn the `npub` form into a mention
 * (`MessageRow.tsx` matches `nostr:npub1…` alone), so Buzz workspace composers ask for it, and every
 * other composer keeps the hinted form.
 */
class NewMessageTagger(
    var message: String,
    var pTags: List<User>? = null,
    var eTags: List<Note>? = null,
    var dao: Dao,
    val npubMentions: Boolean = false,
) {
    private fun userUri(hex: String): String {
        val user = dao.getOrCreateUser(hex)
        return if (npubMentions) user.pubkeyNpub() else user.toNProfile()
    }

    val directMentions = mutableSetOf<HexKey>()
    val directMentionsNotes = mutableSetOf<Note>()
    val directMentionsUsers = mutableSetOf<User>()

    fun addUserToMentions(user: User) {
        directMentionsUsers.add(user)
        directMentions.add(user.pubkeyHex)
        pTags = if (pTags?.contains(user) == true) pTags else pTags?.plus(user) ?: listOf(user)
    }

    fun addNoteToReplyTos(note: Note) {
        directMentionsNotes.add(note)
        directMentions.add(note.idHex)

        note.author?.let { addUserToMentions(it) }
        eTags = if (eTags?.contains(note) == true) eTags else eTags?.plus(note) ?: listOf(note)
    }

    /** A stretch of [message]: text left as it is, or a code to tag, with the character after it. */
    private class Piece(
        val text: String,
        val entity: Entity? = null,
        val next: String? = null,
    )

    /**
     * Tags everyone and everything [message] cites with a code (`npub1…`, `@npub1…`, `nostr:nevent1…`)
     * and rewrites each code as a `nostr:` reference. A code counts wherever a word could start, so
     * `(npub1…)`, `"npub1…"` and `npub1…,npub1…` do; one inside a link or a code span is left alone,
     * for a changed link leads elsewhere.
     *
     * An `nsec1…` is no reference: it stays as typed, for
     * [com.vitorpamplona.amethyst.commons.model.refuseSecretKey] to stop, instead of quietly becoming a
     * mention of whoever it belongs to.
     */
    suspend fun run() {
        val pieces = split(message)
        pieces.forEach { piece ->
            when (val entity = piece.entity) {
                is NPub -> {
                    addUserToMentions(dao.getOrCreateUser(entity.hex))
                }

                is NProfile -> {
                    addUserToMentions(dao.getOrCreateUser(entity.hex))
                }

                is NNote -> {
                    addNoteToReplyTos(dao.getOrCreateNote(entity.hex))
                }

                is NEvent -> {
                    addNoteToReplyTos(dao.getOrCreateNote(entity.hex))
                }

                is NAddress -> {
                    dao.getOrCreateAddressableNote(entity.address())?.let { addNoteToReplyTos(it) }
                }

                else -> {}
            }
        }
        // Only now, so that a reference carries the hints every mention brought in.
        message =
            pieces.joinToString("") { piece ->
                when (val entity = piece.entity) {
                    is NPub -> reference(userUri(entity.hex), piece.next)
                    is NProfile -> reference(userUri(entity.hex), piece.next)
                    is NNote -> reference(dao.getOrCreateNote(entity.hex).toNEvent(), piece.next)
                    is NEvent -> reference(dao.getOrCreateNote(entity.hex).toNEvent(), piece.next)
                    is NAddress -> dao.getOrCreateAddressableNote(entity.address())?.let { reference(it.toNAddr(), piece.next) } ?: piece.text
                    else -> piece.text
                }
            }
    }

    /** A code runs on into any letter of its alphabet, so one of those after it needs a space. */
    private fun reference(
        code: String,
        next: String?,
    ): String = "nostr:$code" + if (next.isNullOrEmpty() || !Bech32.ALPHABET.contains(next[0], true)) "" else " "

    private fun split(text: String): List<Piece> {
        val pieces = mutableListOf<Piece>()
        val codeSpans by lazy { codeSpans(text) }
        var copied = 0
        var at = 0
        while (true) {
            val match = CODE.find(text, at) ?: break
            val start = match.range.first
            // The code itself, after `nostr:` and `@`.
            val codeStart = start + (match.groups[1]?.value?.length ?: 0)
            // When this one isn't taken, the search goes on inside it.
            at = codeStart + PREFIX_LENGTH
            val wordEnd = text.indexOfFirstFrom(codeStart) { it.isWhitespace() }
            val wordStart = text.substring(0, start).indexOfLast { it.isWhitespace() } + 1
            val isPlace = canStartReference(text, start, wordStart) && codeSpans.none { start in it }

            if (!isPlace) continue
            val word = text.substring(codeStart, wordEnd)
            val found = parseDirtyWordForKey(word) ?: continue
            val rest = found.restOfWord.orEmpty()
            // `(npub1…@domain)` and `(npub1….host)` are addresses, not mentions.
            if (start > wordStart && rest.length > 1 && rest[0] in "@." && rest[1].isLetterOrDigit()) continue
            val end = wordEnd - rest.length
            pieces += Piece(text.substring(copied, start))
            pieces += Piece(text.substring(start, end), found.key.entity, rest.take(1))
            copied = end
            at = end
        }
        pieces += Piece(text.substring(copied))
        return pieces
    }

    /** Whether a reference can start at [start] of the word that begins at [wordStart]: not inside a name, a path or a link. */
    private fun canStartReference(
        text: String,
        start: Int,
        wordStart: Int,
    ): Boolean {
        if (start == wordStart) return true
        val before = text[start - 1]
        if (before.isLetterOrDigit() || before in "/\\=?&#%_-+~$@") return false
        if (before == '.' && start - 2 >= wordStart && text[start - 2].isLetterOrDigit()) return false
        val lead = text.substring(wordStart, start)
        // `xnostr:npub1…`: a scheme of its own.
        return !lead.contains("://") && !lead.endsWith("nostr:", ignoreCase = true)
    }

    /** Markdown code: a run of backticks up to the next run as long, in one paragraph unless it is a fence. */
    private fun codeSpans(text: String): List<IntRange> {
        val spans = mutableListOf<IntRange>()
        val runs = BACKTICKS.findAll(text).toList()
        var next = 0
        while (next < runs.size) {
            val open = runs[next]
            val length = open.value.length
            val paragraphEnd = if (length >= FENCE_LENGTH) -1 else text.indexOf("\n\n", open.range.last)
            val close =
                (next + 1 until runs.size).firstOrNull { index ->
                    runs[index].value.length == length && (paragraphEnd < 0 || runs[index].range.first < paragraphEnd)
                }
            if (close == null) {
                next++
            } else {
                spans += open.range.first..runs[close].range.last
                next = close + 1
            }
        }
        return spans
    }

    private inline fun String.indexOfFirstFrom(
        from: Int,
        predicate: (Char) -> Boolean,
    ): Int {
        for (index in from until length) if (predicate(this[index])) return index
        return length
    }

    fun getNostrAddress(
        bechAddress: String,
        restOfTheWord: String?,
    ): String =
        if (restOfTheWord.isNullOrEmpty()) {
            "nostr:$bechAddress"
        } else {
            if (Bech32.ALPHABET.contains(restOfTheWord.get(0), true)) {
                "nostr:$bechAddress $restOfTheWord"
            } else {
                "nostr:${bechAddress}$restOfTheWord"
            }
        }

    @Immutable data class DirtyKeyInfo(
        val key: Nip19Parser.ParseReturn,
        val restOfWord: String?,
    )

    /** The reference [mightBeAKey] starts with, and what is glued after it. */
    fun parseDirtyWordForKey(mightBeAKey: String): DirtyKeyInfo? {
        var key = mightBeAKey
        if (key.startsWith("nostr:", true)) {
            key = key.substring("nostr:".length)
        }

        key = key.removePrefix("@")

        try {
            when {
                key.startsWith("npub1", true) -> {
                    if (key.length < 63) {
                        return null
                    }

                    val keyB32 = key.substring(0, 63)
                    val restOfWord = key.substring(63)

                    val pubkey = Nip19Parser.uriToRoute(keyB32) ?: return null

                    return DirtyKeyInfo(pubkey, restOfWord.ifEmpty { null })
                }

                key.startsWith("note1", true) -> {
                    if (key.length < 63) {
                        return null
                    }

                    val keyB32 = key.substring(0, 63)
                    val restOfWord = key.substring(63)

                    val noteId = Nip19Parser.uriToRoute(keyB32) ?: return null

                    return DirtyKeyInfo(noteId, restOfWord.ifEmpty { null })
                }

                key.startsWith("nprofile", true) -> {
                    val pubkeyRelay = Nip19Parser.uriToRoute(key) ?: return null

                    return DirtyKeyInfo(pubkeyRelay, pubkeyRelay.additionalChars)
                }

                key.startsWith("nevent1", true) -> {
                    val noteRelayId = Nip19Parser.uriToRoute(key) ?: return null

                    return DirtyKeyInfo(noteRelayId, noteRelayId.additionalChars)
                }

                key.startsWith("naddr1", true) -> {
                    val address = Nip19Parser.uriToRoute(key) ?: return null

                    return DirtyKeyInfo(
                        address,
                        address.additionalChars,
                    ) // no way to know when they address ends and dirt begins
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            e.printStackTrace()
        }

        return null
    }

    private companion object {
        const val PREFIX_LENGTH = 5
        const val FENCE_LENGTH = 3
        val CODE = Regex("((?:nostr:)?@?)(?:npub1|note1|nprofile1|nevent1|naddr1)", RegexOption.IGNORE_CASE)
        val BACKTICKS = Regex("`+")
    }
}
