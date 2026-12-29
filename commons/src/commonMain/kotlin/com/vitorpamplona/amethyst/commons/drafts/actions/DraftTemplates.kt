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
package com.vitorpamplona.amethyst.commons.drafts.actions

import com.vitorpamplona.amethyst.commons.model.refuseSecretKey
import com.vitorpamplona.quartz.experimental.zapPolls.tags.ClosedAtTag
import com.vitorpamplona.quartz.experimental.zapPolls.tags.ConsensusThresholdTag
import com.vitorpamplona.quartz.experimental.zapPolls.tags.MaximumTag
import com.vitorpamplona.quartz.experimental.zapPolls.tags.MinimumTag
import com.vitorpamplona.quartz.experimental.zapPolls.tags.PollOptionTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip14Subject.SubjectTag
import com.vitorpamplona.quartz.nip36SensitiveContent.ContentWarningTag
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip57Zaps.splits.BaseZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.ZapRaiserTag
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip88Polls.poll.tags.EndsAtTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.OptionTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollTypeTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.RelayTag
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nipA4PublicMessages.PublicMessageEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-37 drafts: an unsigned post wrapped, encrypted to oneself, at `31234:<me>:<draftTag>`, as
 * `Account.createAndSendDraft*` and `amy article --draft` save them, and where a draft goes.
 */
object DraftTemplates {
    /**
     * Marks a draft of a private note, so it reopens private instead of as a public post. Only the
     * draft carries it (it is encrypted to the author): the sent note never does.
     */
    const val PRIVATE_NOTE_TAG = "amethyst_private_note"

    /** Marks a draft of an anonymous post, so it reopens anonymous instead of under the account's key. */
    const val ANONYMOUS_POST_TAG = "amethyst_anonymous_post"

    fun isPrivateNote(draft: Event): Boolean = draft.tags.any { it.isNotEmpty() && it[0] == PRIVATE_NOTE_TAG }

    fun isAnonymousPost(draft: Event): Boolean = draft.tags.any { it.isNotEmpty() && it[0] == ANONYMOUS_POST_TAG }

    /** [template] carrying the [marker] of a draft that is not a plain public post. */
    fun marked(
        template: EventTemplate<out Event>,
        marker: String,
    ): EventTemplate<Event> = EventTemplate(template.createdAt, template.kind, template.tags + arrayOf(marker), template.content)

    /** [tags] of a draft without its markers: what the sent event carries. */
    fun withoutMarkers(tags: TagArray): TagArray = tags.filter { it.isEmpty() || (it[0] != PRIVATE_NOTE_TAG && it[0] != ANONYMOUS_POST_TAG) }.toTypedArray()

    /**
     * The tags of [draft] once its text is another: what its old text brought ([before]) goes, what
     * the new one brings ([after]) comes, and the rest stays, such as the thread it answers and its
     * markers. The people of a reply, a message or a private note stay too: nothing tells who was
     * there only for being named in the text. [content] is the new text, whose links keep their media tags.
     */
    fun retagged(
        draft: Event,
        before: TagArray,
        after: TagArray,
        content: String,
    ): TagArray {
        val fromOldText = before.mapTo(HashSet()) { it.toList() }
        // A poll is replaced whole: its options, deadline and limits belong together.
        val newPoll = after.any { it.firstOrNull() in POLL_OPTIONS }
        val setOnce = if (newPoll) SET_ONCE + POLL else SET_ONCE
        val replaced = if (newPoll) POLL.toHashSet() else HashSet()
        after.mapNotNullTo(replaced) { tag -> tag.firstOrNull()?.takeIf { it in setOnce } }
        val keepsPeople = draft.kind == PublicMessageEvent.KIND || isPrivateNote(draft) || draft.tags.any { it.isNotEmpty() && it[0] in THREAD }
        val kept =
            draft.tags.filter { tag ->
                val name = tag.firstOrNull() ?: return@filter false
                when {
                    name in replaced -> false
                    name == IMetaTag.TAG_NAME -> tag.any { it.startsWith("url ") && it.substring(4) in content }
                    name == PTag.TAG_NAME && keepsPeople -> true
                    else -> tag.toList() !in fromOldText
                }
            }
        val present = kept.mapTo(HashSet()) { it.take(2) }
        return (kept + after.filter { it.firstOrNull() in setOnce || present.add(it.take(2)) }).toTypedArray()
    }

    /** Tags a post has one set of: a new one takes the place of the old. */
    private val SET_ONCE = setOf(ContentWarningTag.TAG_NAME, ExpirationTag.TAG_NAME, GeoHashTag.TAG_NAME, SubjectTag.TAG_NAME, ZapRaiserTag.TAG_NAME, BaseZapSplitSetup.TAG_NAME)

    /** NIP-88's tags, then the zap poll's. */
    private val POLL =
        setOf(
            OptionTag.TAG_NAME,
            RelayTag.TAG_NAME,
            PollTypeTag.TAG_NAME,
            EndsAtTag.TAG_NAME,
            PollOptionTag.TAG_NAME,
            ClosedAtTag.TAG_NAME,
            MinimumTag.TAG_NAME,
            MaximumTag.TAG_NAME,
            ConsensusThresholdTag.TAG_NAME,
        )
    private val POLL_OPTIONS = setOf(OptionTag.TAG_NAME, PollOptionTag.TAG_NAME)
    private val THREAD = setOf("e", "E", "a", "A", "i", "I")

    /** What takes a draft away: an emptied version, for relays that keep replaceables, and the request to delete it. */
    class Deleted(
        val emptied: DraftWrapEvent,
        val request: DeletionRequestEvent,
    )

    suspend fun delete(
        draftTag: String,
        signer: NostrSigner,
        /** The date of the version being deleted: a relay keeps the older of two versions of the same second, so the emptied one is dated after it. */
        after: Long? = null,
    ): Deleted {
        val now = TimeUtils.now()
        val emptied = DraftWrapEvent.createDeletedEvent(draftTag, signer, if (after != null) maxOf(now, after + 1) else now)
        // A deletion only covers the versions of an address up to its own date.
        return Deleted(emptied, signer.sign(DeletionRequestEvent.build(listOf(emptied), createdAt = emptied.createdAt)))
    }

    class Wrapped(
        val rumor: Event,
        val wrap: DraftWrapEvent,
    )

    /**
     * Signs (encrypts) [template] as the draft [draftTag] of [signer]. [after] is the date of the
     * version it replaces, which may come from a device whose clock is ahead: relays drop whatever
     * is not newer.
     * Throws ([refuseSecretKey]) when it holds a private key: a draft goes to relays too.
     */
    suspend fun wrap(
        draftTag: String,
        template: EventTemplate<out Event>,
        signer: NostrSigner,
        after: Long? = null,
    ): Wrapped {
        signer.refuseSecretKey(template)
        val rumor = RumorAssembler.assembleRumor(signer.pubKey, template)
        val now = TimeUtils.now()
        return Wrapped(rumor, DraftWrapEvent.create(draftTag, rumor, signer, if (after != null) maxOf(now, after + 1) else now))
    }

    /**
     * A draft stays private: the private storage relays (NIP-37 kind 10013), the local relays, and
     * wherever the previous version of this draft was seen. Never the public outbox.
     */
    fun relays(
        privateStorage: Collection<NormalizedRelayUrl>,
        local: Collection<NormalizedRelayUrl>,
        previouslySeenOn: Collection<NormalizedRelayUrl> = emptyList(),
    ): Set<NormalizedRelayUrl> = (privateStorage + local + previouslySeenOn).toSet()
}
