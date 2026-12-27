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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.DescriptionTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ImageTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.NameTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RelayTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RulesTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesValidator
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.KindRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.MaxEventSizeTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.MinRulesCreatedAtTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.PubkeyRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.WotTag
import com.vitorpamplona.quartz.utils.TimeUtils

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

    /**
     * The next version of [current], changing only the fields given: null keeps a field, a blank one
     * (or an empty list) removes it. A definition replaces the whole previous one, so everything
     * else, tags this app doesn't model included, is carried over as it was. The name and
     * description tags are always written, as [definition] does.
     */
    fun editDefinition(
        current: CommunityDefinitionEvent,
        name: String? = null,
        description: String? = null,
        moderators: List<ModeratorTag>? = null,
        image: String? = null,
        rules: String? = null,
        relays: List<RelayTag>? = null,
    ): EventTemplate<CommunityDefinitionEvent> {
        val replaced = mutableListOf<Array<String>>()
        val dropped = mutableSetOf<String>()

        fun set(
            tagName: String,
            tags: List<Array<String>>,
        ) {
            dropped += tagName
            replaced += tags
        }

        fun optional(value: String) = value.trim().ifBlank { null }
        name?.let { set(NameTag.TAG_NAME, listOf(NameTag.assemble(it.trim()))) }
        description?.let { set(DescriptionTag.TAG_NAME, listOf(DescriptionTag.assemble(it.trim()))) }
        moderators?.let { list -> set(ModeratorTag.TAG_NAME, list.distinctBy { it.pubKey }.map { it.toTagArray() }) }
        relays?.let { list -> set(RelayTag.TAG_NAME, list.distinct().map { it.toTagArray() }) }
        rules?.let { text -> set(RulesTag.TAG_NAME, listOfNotNull(optional(text)?.let { RulesTag.assemble(it) })) }
        image?.let { url -> set(ImageTag.TAG_NAME, listOfNotNull(optional(url)?.let { ImageTag.assemble(it, null) })) }

        val kept = current.tags.filter { tag -> tag.firstOrNull() !in dropped }
        return EventTemplate(
            createdAt = TimeUtils.nextCreatedAt(current.createdAt),
            kind = CommunityDefinitionEvent.KIND,
            tags = (kept + replaced).toTypedArray(),
            content = current.content,
        )
    }

    /**
     * The machine-readable rules (NIP-9B, kind 34551) of the community [owner] defined at
     * [communityDTag]. It shares that `d`, so a new version replaces the last. The tags of [previous]
     * that are none of these fields are kept, as [editDefinition] does.
     */
    fun rules(
        owner: HexKey,
        communityDTag: String,
        kindRules: List<KindRuleTag>,
        pubkeyRules: List<PubkeyRuleTag> = emptyList(),
        wotGates: List<WotTag> = emptyList(),
        maxEventSize: Int? = null,
        minRulesCreatedAt: Long? = null,
        previous: CommunityRulesEvent? = null,
        createdAt: Long = TimeUtils.now(),
    ): EventTemplate<CommunityRulesEvent> {
        val built =
            CommunityRulesEvent.build(
                dTag = communityDTag,
                communityAddress = ATag(CommunityDefinitionEvent.KIND, owner, communityDTag, null),
                kindRules = kindRules,
                pubkeyRules = pubkeyRules,
                wotGates = wotGates,
                maxEventSize = maxEventSize,
                minRulesCreatedAt = minRulesCreatedAt,
                createdAt = createdAt,
            ) {
                previous?.tags?.forEach { tag -> if (tag.isNotEmpty() && tag[0] !in RULES_TAGS) add(tag) }
            }
        if (kindRules.none { it.maxBytes == null && it.maxPerAuthorPerDay != null }) return built
        // A quota without a size limit leaves the size's place empty ("k", kind, "", quota); the codec
        // drops that place, which would turn the quota into the size limit.
        val kindTags =
            kindRules.map { rule ->
                val quota = rule.maxPerAuthorPerDay
                if (rule.maxBytes == null && quota != null) arrayOf(KindRuleTag.TAG_NAME, rule.kind.toString(), "", quota.toString()) else rule.toTagArray()
            }
        return EventTemplate(built.createdAt, built.kind, (built.tags.filter { it.firstOrNull() != KindRuleTag.TAG_NAME } + kindTags).toTypedArray(), built.content)
    }

    private val RULES_TAGS = setOf("d", "a", KindRuleTag.TAG_NAME, PubkeyRuleTag.TAG_NAME, WotTag.TAG_NAME, MaxEventSizeTag.TAG_NAME, MinRulesCreatedAtTag.TAG_NAME, "client")

    /**
     * What [rules] say against [author] posting [content] as a kind-1111 community post, or null when
     * it may go out. The size is the content's bytes: tags add more, so this can under-count on the
     * boundary, but relays still enforce the real cap. Web-of-trust gates and per-day quotas are not
     * checked.
     */
    fun postViolation(
        rules: CommunityRulesEvent,
        author: HexKey,
        content: String,
    ): CommunityRulesValidator.Violation? =
        CommunityRulesValidator(rules).validate(
            author = author,
            kind = CommentEvent.KIND,
            sizeBytes = content.encodeToByteArray().size,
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
