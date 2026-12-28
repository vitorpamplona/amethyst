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
package com.vitorpamplona.amethyst.commons.lists.actions

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.PrivateReplaceableTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.utils.TimeUtils

/** Which half of a NIP-51 list an entry sits in: its tags, which anyone reads, or its encrypted content. */
enum class ListSide { PUBLIC, PRIVATE }

/**
 * The next version of a NIP-51 list being put together: its public tags and its decrypted private
 * ones, edited in memory and signed once by [sign]. Works on any list kind, so what one edit keeps
 * (entries of other types, unknown tags, relay hints, a private half it did not touch) does not
 * depend on the kind.
 *
 * An entry is the same as another when its name and value match, whatever hint or petname follows;
 * hashtags, geohashes and muted words match in any case, as the app matches them.
 */
class ListDraft private constructor(
    private val earlier: Event?,
    publicTags: TagArray,
    privateTags: TagArray,
) {
    private val public = publicTags.toMutableList()
    private val private = privateTags.toMutableList()
    private var publicChanged = earlier == null
    private var privateChanged = false

    val publicTags: List<Tag> get() = public
    val privateTags: List<Tag> get() = private

    val changed: Boolean get() = publicChanged || privateChanged

    private fun tagsOf(side: ListSide) = if (side == ListSide.PUBLIC) public else private

    private fun touched(side: ListSide) = if (side == ListSide.PUBLIC) publicChanged = true else privateChanged = true

    /** The half that holds [entry], the public one when both do; null when neither does. */
    fun sideOf(entry: Tag): ListSide? = ListSide.entries.firstOrNull { side -> tagsOf(side).any { isSame(it, entry) } }

    /**
     * Puts [entry] in [side] and says whether that changed the list. One already in the other half
     * stays there, so adding something kept private never makes it public, unless [move] is set:
     * then it changes sides, with the hint it had, and is left in one place only.
     */
    fun add(
        entry: Tag,
        side: ListSide,
        move: Boolean = false,
    ): Boolean {
        val other = if (side == ListSide.PUBLIC) ListSide.PRIVATE else ListSide.PUBLIC
        val here = tagsOf(side).any { isSame(it, entry) }
        val there = tagsOf(other).firstOrNull { isSame(it, entry) }
        if (here && (there == null || !move)) return false
        if (there != null) {
            if (!move) return false
            remove(entry, other)
        }
        if (!here) {
            tagsOf(side).add(there ?: entry)
            touched(side)
        }
        return true
    }

    /** Takes [entry] out of [side], or out of both halves without one; false when it was not there. */
    fun remove(
        entry: Tag,
        side: ListSide? = null,
    ): Boolean {
        var removed = false
        for (half in if (side == null) ListSide.entries else listOf(side)) {
            if (tagsOf(half).removeAll { isSame(it, entry) }) {
                touched(half)
                removed = true
            }
        }
        return removed
    }

    /**
     * Sets the public tag [name] (`title`, `description`, `image`) to [value], in its place, or
     * drops it when [value] is blank. Null leaves it as it is.
     */
    fun setHeader(
        name: String,
        value: String?,
    ) {
        if (value == null) return
        val text = value.trim()
        val at = public.indexOfFirst { it.isNotEmpty() && it[0] == name }
        if (at >= 0 && public[at].getOrNull(1) == text) return
        if (at < 0 && text.isEmpty()) return
        public.removeAll { it.isNotEmpty() && it[0] == name }
        if (text.isNotEmpty()) {
            val tag = arrayOf(name, text)
            if (at >= 0) public.add(minOf(at, public.size), tag) else public.add(tag)
        }
        publicChanged = true
    }

    /** [setHeader] for the three fields the app's list forms edit; a new title also replaces NIP-51's old `name`. */
    fun setHeaders(
        title: String?,
        description: String?,
        image: String?,
    ) {
        if (!title.isNullOrBlank()) setHeader("name", "")
        setHeader("title", title)
        setHeader("description", description)
        setHeader("image", image)
    }

    /**
     * The next version, dated after the one it replaces and after [notBefore] (a deletion of the same
     * address, which would otherwise cover it); null when nothing changed. A private half that was
     * not edited keeps its ciphertext, so an edit of the public one costs no encryption.
     */
    suspend fun <T : Event> sign(
        kind: Int,
        signer: NostrSigner,
        notBefore: Long? = null,
    ): T? {
        if (!changed) return null
        val content =
            when {
                !privateChanged -> earlier?.content.orEmpty()
                private.isEmpty() -> ""
                else -> PrivateTagsInContent.encryptNip44(private.toTypedArray(), signer)
            }
        val after = listOfNotNull(earlier?.createdAt, notBefore).maxOrNull()
        return signer.sign(TimeUtils.nextCreatedAt(after), kind, public.toTypedArray(), content)
    }

    companion object {
        private val ANY_CASE = setOf("t", "g", "word")

        /** Whether [a] and [b] name the same thing. */
        fun isSame(
            a: Tag,
            b: Tag,
        ): Boolean = a.has(1) && b.has(1) && a[0] == b[0] && a[1].equals(b[1], ignoreCase = a[0] in ANY_CASE)

        /**
         * The draft over [earlier], an empty one when there is no list yet. Throws the signer's
         * error when the private half can't be read: an edit built without it would drop it.
         */
        suspend fun of(
            earlier: Event?,
            signer: NostrSigner,
        ): ListDraft = ListDraft(earlier, earlier?.tags ?: emptyArray(), privateTagsOf(earlier, signer))

        /** A new set at [dTag] that starts from [entries] of another list, each in the half it was in. */
        fun newSet(
            dTag: String,
            publicEntries: List<Tag> = emptyList(),
            privateEntries: List<Tag> = emptyList(),
        ): ListDraft =
            ListDraft(null, arrayOf(arrayOf("d", dTag)) + publicEntries, emptyArray()).also { draft ->
                privateEntries.forEach { draft.add(it, ListSide.PRIVATE) }
            }

        private suspend fun privateTagsOf(
            list: Event?,
            signer: NostrSigner,
        ): TagArray =
            when {
                list == null || list.content.isBlank() -> emptyArray()
                list is PrivateTagArrayEvent -> list.decrypt(signer)
                list is PrivateReplaceableTagArrayEvent -> list.decrypt(signer)
                else -> emptyArray()
            }
    }
}
