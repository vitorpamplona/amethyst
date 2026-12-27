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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler

/**
 * NIP-37 drafts: an unsigned post wrapped, encrypted to oneself, at `31234:<me>:<draftTag>`, as
 * `Account.createAndSendDraft*` and `amy article --draft` save them, and where a draft goes.
 */
object DraftTemplates {
    /** What takes a draft away: an emptied version, for relays that keep replaceables, and the request to delete it. */
    class Deleted(
        val emptied: DraftWrapEvent,
        val request: DeletionRequestEvent,
    )

    suspend fun delete(
        draftTag: String,
        signer: NostrSigner,
    ): Deleted {
        val emptied = DraftWrapEvent.createDeletedEvent(draftTag, signer)
        return Deleted(emptied, signer.sign(DeletionRequestEvent.build(listOf(emptied))))
    }

    class Wrapped(
        val rumor: Event,
        val wrap: DraftWrapEvent,
    )

    /** Signs (encrypts) [template] as the draft [draftTag] of [signer]. */
    suspend fun wrap(
        draftTag: String,
        template: EventTemplate<out Event>,
        signer: NostrSigner,
    ): Wrapped {
        val rumor = RumorAssembler.assembleRumor(signer.pubKey, template)
        return Wrapped(rumor, DraftWrapEvent.create(draftTag, rumor, signer))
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
