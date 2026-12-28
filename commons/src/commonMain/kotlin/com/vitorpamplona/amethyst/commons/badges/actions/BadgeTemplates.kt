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
package com.vitorpamplona.amethyst.commons.badges.actions

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip58Badges.accepted.acceptedBadges
import com.vitorpamplona.quartz.nip58Badges.accepted.tags.AcceptedBadge
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.definition.tags.DescriptionTag
import com.vitorpamplona.quartz.nip58Badges.definition.tags.ImageTag
import com.vitorpamplona.quartz.nip58Badges.definition.tags.NameTag
import com.vitorpamplona.quartz.nip58Badges.definition.tags.ThumbTag
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-58 badges: the issuer's definition and award, and the awardee's profile badges list, as
 * `Account` (the app's badge screens) and `amy badge` build them, with where each one goes.
 * Pure: the callers sign and send.
 */
object BadgeTemplates {
    fun definition(
        badgeId: String,
        name: String?,
        imageUrl: String?,
        imageDimensions: DimensionTag?,
        description: String?,
        thumbs: List<ThumbTag> = emptyList(),
    ): EventTemplate<BadgeDefinitionEvent> =
        BadgeDefinitionEvent.build(
            badgeId = badgeId.trim(),
            name = name?.trim()?.ifBlank { null },
            imageUrl = imageUrl?.trim()?.ifBlank { null },
            imageDimensions = imageDimensions,
            description = description?.trim()?.ifBlank { null },
            thumbs = thumbs,
        )

    /**
     * [current] with some of its fields changed: null keeps one and a blank clears it. Dated after
     * [current], whose other tags are kept.
     */
    fun edit(
        current: BadgeDefinitionEvent,
        name: String? = null,
        imageUrl: String? = null,
        imageDimensions: DimensionTag? = null,
        description: String? = null,
        thumbs: List<ThumbTag>? = null,
        now: Long = TimeUtils.now(),
    ): EventTemplate<BadgeDefinitionEvent> =
        BadgeDefinitionEvent.build(
            badgeId = current.dTag(),
            name = (name ?: current.name())?.trim()?.ifBlank { null },
            imageUrl = (imageUrl ?: current.image())?.trim()?.ifBlank { null },
            // The old size says nothing about a new picture.
            imageDimensions = imageDimensions ?: if (imageUrl == null) current.imageWithDimensions()?.dimensions else null,
            description = (description ?: current.description())?.trim()?.ifBlank { null },
            thumbs = thumbs ?: current.thumbs(),
            createdAt = maxOf(now, current.createdAt + 1),
        ) {
            current.tags.forEach { tag -> if (tag.isNotEmpty() && tag[0] !in DEFINITION_TAGS) add(tag) }
        }

    private val DEFINITION_TAGS = setOf("d", NameTag.TAG_NAME, ImageTag.TAG_NAME, DescriptionTag.TAG_NAME, ThumbTag.TAG_NAME)

    /** The award of [definition] to [awardees]; null when there is nobody to award. */
    fun award(
        definition: BadgeDefinitionEvent,
        awardees: List<PTag>,
    ): EventTemplate<BadgeAwardEvent>? {
        if (awardees.isEmpty()) return null
        return BadgeAwardEvent.build(ATag(definition.kind, definition.pubKey, definition.dTag(), null), awardees.distinctBy { it.pubKey })
    }

    /** An award goes to the issuer's outbox and every awardee's inbox, so each one sees it. */
    fun awardRelays(
        outbox: Set<NormalizedRelayUrl>,
        awardeeInboxes: Collection<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = outbox + awardeeInboxes

    /**
     * The profile badges list with [award] of [definition] added to [current], the tags of the list
     * in force ([ProfileBadges.acceptedTags]), whose other entries are all kept. Dated after the list
     * it replaces ([latestCreatedAt]). Null when it is already there; one listed without the badge it
     * awards gets it.
     */
    fun accept(
        current: TagArray,
        award: BadgeAwardEvent,
        definition: BadgeDefinitionEvent,
        latestCreatedAt: Long,
        now: Long = TimeUtils.now(),
    ): EventTemplate<ProfileBadgesEvent>? {
        if (current.acceptedBadges().any { it.badgeAward.eventId == award.id }) return null
        val accepted = AcceptedBadge(ATag(definition.kind, definition.pubKey, definition.dTag(), null), ETag(award.id))
        return profileBadges(without(current, award.id) + AcceptedBadge.assemble(listOf(accepted)), latestCreatedAt, now)
    }

    /** The profile badges list without [awardId]; null when it was not there. */
    fun unaccept(
        current: TagArray,
        awardId: HexKey,
        latestCreatedAt: Long,
        now: Long = TimeUtils.now(),
    ): EventTemplate<ProfileBadgesEvent>? {
        val updated = without(current, awardId)
        if (updated.size == current.size) return null
        return profileBadges(updated, latestCreatedAt, now)
    }

    /** [tags] without the award [awardId] and the badge right before it that it awards. */
    private fun without(
        tags: TagArray,
        awardId: HexKey,
    ): List<Array<String>> {
        val kept = mutableListOf<Array<String>>()
        // Pairs run `a`, `e`: a badge goes with the award only while it is not another one's.
        var badgeIsFree = false
        for (tag in tags) {
            val isAward = tag.size > 1 && tag[0] == "e"
            if (isAward && tag[1] == awardId) {
                if (badgeIsFree) kept.removeAt(kept.lastIndex)
                badgeIsFree = false
            } else {
                kept += tag
                badgeIsFree = tag.size > 1 && tag[0] == "a"
            }
        }
        return kept
    }

    private fun profileBadges(
        tags: List<Array<String>>,
        latestCreatedAt: Long,
        now: Long,
    ) = EventTemplate<ProfileBadgesEvent>(maxOf(now, latestCreatedAt + 1), ProfileBadgesEvent.KIND, tags.toTypedArray(), "")
}
