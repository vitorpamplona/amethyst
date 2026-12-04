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
package com.vitorpamplona.amethyst.commons.badges

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent

/**
 * Which badge definition a NIP-58 award may show. A kind 8 can be signed by anyone and can name
 * any definition and any awardee, so a badge counts only when the award's signer is the author of
 * the definition it names, and, on a profile, when the profile's owner is one of its awardees.
 * Without these checks anyone could hand themselves an "official" badge, or list someone else's.
 */
object BadgeAwardValidity {
    /** The badge definition [award]'s own signer defined, or null when it names none of theirs. */
    fun issuedDefinition(award: BadgeAwardEvent): Address? = award.awardDefinition().firstOrNull { it.kind == BadgeDefinitionEvent.KIND && it.pubKeyHex == award.pubKey }

    /** The definition [award] puts on [profileOwner]'s profile, or null when it must not show there. */
    fun definitionFor(
        award: BadgeAwardEvent,
        profileOwner: HexKey,
    ): Address? = if (profileOwner in award.awardeeIds()) issuedDefinition(award) else null
}
