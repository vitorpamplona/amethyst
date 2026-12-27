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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentItem
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentVersions
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageEdit
import com.vitorpamplona.quartz.buzz.stream.BuzzEditTagOverlay
import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.buzz.stream.buzzOnBehalfOf
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatRules
import com.vitorpamplona.quartz.experimental.edits.TextNoteModificationEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip40Expiration.isExpirationBefore
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/*
 * Per-kind resolution of a message's edit overlay from its own `Note.edits`. Every edit that
 * targets a note is held there as a hard-referenced child (like a reaction), so these are cheap
 * in-memory folds — no cache scan, no LocalCache state involved, which is why they live on the
 * note rather than the cache.
 *
 * Every kind applies ONLY edits the message's author was entitled to make, checked here rather
 * than trusted to the relay (Buzz) or an encrypted-plane peer (Concord, Marmot), so a
 * foreign-authored edit never rewrites your message. For Concord, Marmot and kind-1010 that is the
 * note's own author. Buzz also lets the owner of an agent edit the agent's messages, and credits a
 * relay-signed message to the member it names ([buzzEffectiveAuthor], [buzzEditorsOf]).
 */

/**
 * Every kind-1010 post modification of this note, oldest first (author-only, dropping NIP-40
 * expired ones). A list because the post's EditState cycles through the original + each version.
 */
fun Note.textNoteModifications(): List<Note> {
    val noteAuthor = author ?: return emptyList()
    val now = TimeUtils.now()
    return edits
        .filter { item ->
            val e = item.event
            e is TextNoteModificationEvent && noteAuthor == item.author && !e.isExpirationBefore(now)
        }.sortedWith(compareBy({ it.createdAt() }, { it.idHex }))
}

/**
 * Who a Buzz message counts as written by. Normally its signer; but when the channel's relay signed
 * it on a member's behalf (a workflow posting, a legacy relay-attributed message) the member named in
 * its `actor` tag, else its first `p` tag. The relay's key is the author of the channel's
 * relay-signed 39000 metadata, so a user-signed message can never claim someone else this way.
 * Mirrors `effective_message_author` in Buzz's `buzz-relay/src/handlers/ingest.rs` and
 * `resolveEventAuthorPubkey` in its desktop client (which also wants the `h` tag before reading `p`).
 */
fun Note.buzzEffectiveAuthor(): HexKey? {
    val event = event ?: return author?.pubkeyHex
    return event.buzzEffectiveAuthor(inGatherers?.firstNotNullOfOrNull { (it as? RelayGroupChannel)?.event?.pubKey })
}

/** [Note.buzzEffectiveAuthor] for an event read outside the cache, from a relay whose key is [relayKey]. */
fun Event.buzzEffectiveAuthor(relayKey: HexKey?): HexKey = if (relayKey != null && pubKey == relayKey) tags.buzzOnBehalfOf() ?: pubKey else pubKey

/**
 * Whether [signer] may edit this Buzz message: its [buzzEffectiveAuthor], or the owner that author
 * declares through a verified NIP-OA `auth` tag on its kind-0 profile (Buzz lets the owning human
 * edit its agent's messages). Mirrors `validate_edit_ownership` on the relay and
 * `isAuthorizedMessageEdit` in Buzz's desktop client.
 */
fun Note.isBuzzEditableBy(
    signer: HexKey,
    users: (HexKey) -> User? = LocalCache::getUserIfExists,
): Boolean {
    val author = buzzEffectiveAuthor() ?: return false
    return signer == author || signer == buzzOwnerOf(author, users)
}

private fun buzzOwnerOf(
    author: HexKey,
    users: (HexKey) -> User?,
): HexKey? =
    users(author)
        ?.metadataOrNull()
        ?.flow
        ?.value
        ?.nipOaOwner

/**
 * [Note.latestBuzzEdit] for a [message] read outside the cache: the newest of the kind-40003
 * [edits] that name it and that its effective author, or the owner [ownerOf] resolves for that
 * author, made. [relayKey] is the workspace relay's own key.
 */
fun latestBuzzEdit(
    message: Event,
    edits: List<Event>,
    relayKey: HexKey?,
    ownerOf: (HexKey) -> HexKey?,
): StreamMessageEditEvent? {
    val candidates = edits.filterIsInstance<StreamMessageEditEvent>().filter { it.editedMessage() == message.id }
    if (candidates.isEmpty()) return null
    val author = message.buzzEffectiveAuthor(relayKey)
    val owner by lazy { ownerOf(author) }
    return candidates
        .filter { it.pubKey == author || it.pubKey == owner }
        .maxWithOrNull(compareBy({ it.createdAt }, { it.id }))
}

/**
 * The kind-40003 Buzz edit overlaying this message, or null: the newest ([createdAt], then id) of
 * the edits its author or the author's agent owner made ([isBuzzEditableBy]).
 */
fun Note.latestBuzzEdit(users: (HexKey) -> User? = LocalCache::getUserIfExists): Note? {
    val candidates = edits.filter { it.event is StreamMessageEditEvent }
    if (candidates.isEmpty()) return null
    val author = buzzEffectiveAuthor() ?: return null
    // Resolve the owner only when some edit is not the author's own; it costs a signature check.
    val owner by lazy { buzzOwnerOf(author, users) }
    return candidates
        .filter {
            val signer = it.author?.pubkeyHex
            signer != null && (signer == author || signer == owner)
        }
        // idHex tie-break so a same-second pair resolves identically on every client.
        .maxWithOrNull(compareBy({ it.createdAt() ?: 0L }, { it.idHex }))
}

/**
 * Whether a Buzz edit (kind 40003) carrying [content] and [tags] would change nothing this message
 * shows: the same text as its newest edit (or the original), with the same attachments (`imeta`) and
 * custom emoji ([BuzzEditTagOverlay]). Sending one only adds an empty "(edited)" revision, so the
 * composer drops it instead.
 */
fun Note.isUnchangedByBuzzEdit(
    content: String,
    tags: TagArray,
): Boolean {
    val original = event ?: return false
    val latest = latestBuzzEdit()?.event
    if ((latest?.content ?: original.content) != content) return false
    val shown = BuzzEditTagOverlay.apply(original.tags, latest?.tags)
    return EDIT_VISIBLE_TAGS.all { name -> shown.valuesOf(name) == tags.valuesOf(name) }
}

/** The tags an edit replaces on screen: attachments and custom emoji. */
private val EDIT_VISIBLE_TAGS = listOf("imeta", "emoji")

private fun TagArray.valuesOf(name: String): Set<List<String>> = filter { it.getOrNull(0) == name }.mapTo(HashSet()) { it.toList() }

/**
 * The kind-1009 Marmot edit overlaying this message, or null: Marmot's rule
 * ([MarmotMessageEdit.isAuthorized], [MarmotMessageEdit.selectOverlay]), so every
 * client shows the same text. Only the original author's account may replace a
 * message, and the latest `created_at` wins with the event id breaking a tie.
 */
fun Note.latestMarmotEdit(): Note? {
    // Only a kind-9 chat message is editable; MDK ignores an edit naming anything else.
    if (event?.kind != ChatEvent.KIND) return null
    val authorHex = author?.pubkeyHex ?: return null
    val candidates =
        edits.mapNotNull { note ->
            val event = note.event?.takeIf { it.kind == MarmotAppEvent.KIND_EDIT } ?: return@mapNotNull null
            val edit = MarmotMessageEdit.fromAppEvent(MarmotAppEvent.fromEvent(event)) ?: return@mapNotNull null
            if (MarmotMessageEdit.isAuthorized(edit, authorHex)) edit to note else null
        }
    val winner = MarmotMessageEdit.selectOverlay(candidates.map { it.first }) ?: return null
    return candidates.first { it.first === winner }.second
}

/**
 * The current version of a Marmot agent item (a kind 1009 carrying the whole item again), or null
 * when this is not an agent item or its first event is still current: Marmot's rule
 * ([MarmotAgentVersions.current]), so every client shows the same state. Only the item's author's
 * account may version it and the highest `v` wins. A version is the item's state, not an edit:
 * it is never shown as one.
 */
fun Note.currentMarmotAgentVersion(): Note? {
    val first = event?.takeIf { it.kind == MarmotAgentItem.KIND } ?: return null
    val candidates = edits.mapNotNull { note -> note.event?.let { it to note } }
    val winner = MarmotAgentVersions.current(first, candidates.map { it.first }) ?: return null
    return candidates.first { it.first === winner }.second
}

/**
 * The kind-3302 Concord edit overlaying this message, or null: Quartz's shared rule
 * ([ConcordChatRules.latestEdit]), author-only, newest by CORD-02 §4 send time, the id breaking a tie.
 */
fun Note.latestConcordEdit(): Note? {
    val authorHex = author?.pubkeyHex ?: return null
    return ConcordChatRules.latestEdit(authorHex, edits) { it.event }
}
