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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BadgeAwardValidityTest {
    private val issuer = NostrSignerSync(KeyPair())
    private val impostor = NostrSignerSync(KeyPair())
    private val owner = NostrSignerSync(KeyPair()).pubKey
    private val someoneElse = NostrSignerSync(KeyPair()).pubKey

    private val official = Address(BadgeDefinitionEvent.KIND, issuer.pubKey, "early-supporter")

    private fun award(
        by: NostrSignerSync,
        to: String,
        definition: Address = official,
    ): BadgeAwardEvent = by.sign(1_000, BadgeAwardEvent.KIND, arrayOf(arrayOf("a", definition.toValue()), arrayOf("p", to)), "")

    @Test
    fun theIssuersOwnAwardToTheOwnerShows() {
        assertEquals(official, BadgeAwardValidity.definitionFor(award(issuer, owner), owner))
    }

    @Test
    fun anAwardSignedBySomeoneElseThanTheDefinitionsAuthorDoesNotShow() {
        assertNull(BadgeAwardValidity.definitionFor(award(impostor, owner), owner))
        assertNull(BadgeAwardValidity.issuedDefinition(award(impostor, owner)))
    }

    @Test
    fun someoneElsesAwardListedOnAProfileDoesNotShow() {
        assertNull(BadgeAwardValidity.definitionFor(award(issuer, someoneElse), owner))
    }

    @Test
    fun anAddressOfAnotherKindIsNoDefinition() {
        val notABadge = Address(30023, issuer.pubKey, "post")
        assertNull(BadgeAwardValidity.definitionFor(award(issuer, owner, notABadge), owner))
    }
}
