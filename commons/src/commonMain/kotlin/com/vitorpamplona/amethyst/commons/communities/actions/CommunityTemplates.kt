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
package com.vitorpamplona.amethyst.commons.communities.actions

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RelayTag

/**
 * NIP-72 moderated communities: the owner's definition and a moderator's approval of a post, as
 * `Account` (the app's community screens) and `amy community` build them, with where an approval
 * goes. Pure: the callers sign and send.
 */
object CommunityTemplates {
    fun definition(
        name: String,
        description: String,
        moderators: List<ModeratorTag>,
        image: String? = null,
        rules: String? = null,
        relays: List<RelayTag>? = null,
        dTag: String,
    ): EventTemplate<CommunityDefinitionEvent> =
        CommunityDefinitionEvent.build(
            name = name.trim(),
            description = description.trim(),
            moderators = moderators.distinctBy { it.pubKey },
            image = image?.trim()?.ifBlank { null },
            rules = rules?.trim()?.ifBlank { null },
            relays = relays?.ifEmpty { null },
            dTag = dTag,
        )

    /** A moderator's approval (4550) of [post] into [community]: it carries the whole post. */
    fun approval(
        post: EventHintBundle<Event>,
        community: EventHintBundle<CommunityDefinitionEvent>,
    ): EventTemplate<CommunityPostApprovalEvent> = CommunityPostApprovalEvent.build(post, community)

    /**
     * Where an approval goes: the moderator's outbox, the community's own relays (as it lists them
     * and where it was seen), and the post author's inbox, so the author learns of it.
     */
    fun approvalRelays(
        outbox: Set<NormalizedRelayUrl>,
        community: CommunityDefinitionEvent,
        communitySeenOn: Collection<NormalizedRelayUrl>,
        postAuthorInbox: Collection<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = outbox + community.relayUrls() + communitySeenOn + postAuthorInbox
}
