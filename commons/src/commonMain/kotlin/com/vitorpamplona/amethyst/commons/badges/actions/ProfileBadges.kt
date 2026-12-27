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
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.accepted.tags.AcceptedBadge
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent

/**
 * Which badges a user was given and which they show, as the app's profile badges screen and
 * `amy badge received` / `list --worn` read them.
 */
object ProfileBadges {
    /**
     * The badges shown on a profile, in order: the profile badges event (10008), else the 30008 set
     * that held them before it. A 30008 with any other `d` is a badge collection, not a profile.
     */
    fun accepted(
        profile: ProfileBadgesEvent?,
        legacy: AcceptedBadgeSetEvent?,
    ): List<AcceptedBadge> = profile?.acceptedBadges() ?: legacy?.takeIf { it.isLegacyProfileBadges() }?.acceptedBadges().orEmpty()

    /** The tags an edit of [accepted] starts from: everything on the list in force but the 30008's `d` and the client that wrote it. */
    fun acceptedTags(
        profile: ProfileBadgesEvent?,
        legacy: AcceptedBadgeSetEvent?,
    ): TagArray =
        (profile?.tags ?: legacy?.takeIf { it.isLegacyProfileBadges() }?.tags.orEmpty())
            .filter { it.isNotEmpty() && it[0] != "client" && (profile != null || it[0] != "d") }
            .toTypedArray()

    /** The awards [accepted] names, plus those listed without the badge they award. */
    fun acceptedAwardIds(
        profile: ProfileBadgesEvent?,
        legacy: AcceptedBadgeSetEvent?,
    ): Set<HexKey> = (profile?.badgeAwardEvents() ?: legacy?.takeIf { it.isLegacyProfileBadges() }?.badgeAwardEvents()).orEmpty().mapTo(HashSet()) { it.eventId }

    /** The [awards] given to [user], the accepted ones first, then the newest. */
    fun received(
        awards: Collection<BadgeAwardEvent>,
        user: HexKey,
        acceptedAwardIds: Set<HexKey>,
    ): List<BadgeAwardEvent> =
        awards
            .filter { user in it.awardeeIds() }
            .sortedWith(compareByDescending<BadgeAwardEvent> { it.id in acceptedAwardIds }.thenByDescending { it.createdAt })
}
