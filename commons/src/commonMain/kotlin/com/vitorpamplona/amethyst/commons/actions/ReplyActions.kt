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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.signTemplate
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.isClient

/**
 * Replies, as the note composer writes them: the reply branch of [NotePostBuilder].
 *
 * Builds and signs; the caller publishes (the app with `signAndComputeBroadcast`, amy with
 * `Context.publish`, both routed by `BroadcastRelayPlanner.computeRelayListToBroadcast`). Start
 * from [replyOptions], which sets what the composer sets when it opens on a parent (the thread
 * members to notify, the reply chain), add what the user asked for (content warning,
 * expiration, zap splits…), then [reply].
 *
 * The rules are the builder's, so the app and amy share them: NIP-10 marked e tags with
 * authors and relay hints repaired from the cache, every thread member p-tagged, a NIP-29
 * group's `h` carried over, and a NIP-22 comment instead of a kind-1 reply for every parent that
 * is not a kind 1 and for the kind-1s [repliesAsComment] selects.
 */
object ReplyActions {
    /**
     * Amethyst answers a top-level kind:1 that was itself posted from Amethyst (it
     * carries Amethyst's NIP-89 client tag) with a NIP-22 comment instead of a NIP-10
     * reply. Every other kind:1 gets a NIP-10 reply. The composer
     * (`ShortNotePostViewModel`) and amy share this rule so both put the same kind on
     * the wire.
     */
    fun repliesAsComment(parent: Event): Boolean =
        parent is TextNoteEvent &&
            parent.isNewThread() &&
            parent.isClient(AMETHYST_CLIENT_TAG_NAME)

    /**
     * The composer's state when it opens as a reply to [parent] with [message] typed: the reply
     * chain ([NotePostBuilder.threadNotes]) and everyone in it to notify
     * ([NotePostBuilder.threadMembers]). A parent that is not a kind 1 gets a NIP-22 comment.
     */
    fun replyOptions(
        parent: Note,
        message: String,
        cache: EventCache,
    ): NotePostOptions {
        val thread = NotePostBuilder.threadNotes(parent)
        return NotePostOptions(
            message = message,
            audience = NotePostBuilder.threadMembers(parent, thread, cache),
            threadNotes = thread,
            replyingTo = parent,
            asComment = parent.event !is TextNoteEvent,
        )
    }

    /**
     * Builds and signs the reply [options] describe ([replyOptions] plus extras) over [cache].
     * [emojiTags] resolves the text's `:shortcode:`s, as the composer resolves them against its packs.
     * Refuses private rumors (empty signature) unless the reply is private too: a public one would
     * e-tag a private id onto public relays.
     */
    suspend fun reply(
        options: NotePostOptions,
        signer: NostrSigner,
        cache: EventCache,
        emojiTags: (String) -> List<EmojiUrlTag> = { emptyList() },
    ): Event = signer.signTemplate(replyTemplate(options, signer, cache, emojiTags))

    /** What [reply] signs. */
    suspend fun replyTemplate(
        options: NotePostOptions,
        signer: NostrSigner,
        cache: EventCache,
        emojiTags: (String) -> List<EmojiUrlTag> = { emptyList() },
    ): EventTemplate<out Event> {
        check(signer.isWriteable()) { "Cannot reply: signer is not writeable" }
        val parent = checkNotNull(options.replyingTo?.event) { "Cannot reply: the parent event is not loaded" }
        check(parent.sig.isNotEmpty() || options.privateNote) { "Cannot publicly reply to a private rumor" }
        return checkNotNull(NotePostBuilder(cache, emojiTags = emojiTags).build(options)) { "Cannot reply to ${parent.id}" }
    }

    /** [reply] to [parent] with [message] and nothing else asked for. */
    suspend fun reply(
        parent: Note,
        message: String,
        signer: NostrSigner,
        cache: EventCache,
    ): Event = reply(replyOptions(parent, message, cache), signer, cache)

    /**
     * [reply] to [parent] for a caller holding the event but no cache: the parent goes into a
     * fresh [EventCache], seen on its hint relay, so the reply carries the same tags the
     * composer would write knowing only that event.
     */
    suspend fun reply(
        parent: EventHintBundle<out Event>,
        message: String,
        signer: NostrSigner,
    ): Event {
        val cache = EventCache()
        cache.justConsume(parent.event, parent.relay, true)
        val note = checkNotNull(cache.getNoteIfExists(parent.event)) { "Cannot reply to ${parent.event.id}" }
        return reply(note, message, signer, cache)
    }
}
