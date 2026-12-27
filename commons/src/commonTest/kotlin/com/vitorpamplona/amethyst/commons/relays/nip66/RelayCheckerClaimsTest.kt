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
package com.vitorpamplona.amethyst.commons.relays.nip66

import com.vitorpamplona.amethyst.commons.relays.nip66.RelayChecker.Companion.withClaims
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.RelayDiscoveryEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a relay says about itself, beside what was measured. */
class RelayCheckerClaimsTest {
    private val json =
        """{"supported_nips":[1,"FE",1],"tags":["sfw"],"limitation":{"auth_required":true,"payment_required":true,"restricted_writes":true,"min_pow_difficulty":20}}"""

    private fun claims(
        document: String = json,
        measured: Array<Array<String>> = emptyArray(),
        readWorked: Boolean = false,
        writeAccepted: Boolean = false,
    ): EventTemplate<RelayDiscoveryEvent> =
        EventTemplate<RelayDiscoveryEvent>(1, RelayDiscoveryEvent.KIND, measured, "")
            .withClaims(ServedNip11(document, Nip11RelayInformation.fromJson(document)), readWorked, writeAccepted)

    private fun EventTemplate<*>.values(name: String) = tags.filter { it[0] == name }.map { it[1] }

    @Test
    fun aClaimNothingContradictsIsKept() {
        val event = claims()
        assertEquals(listOf("auth", "payment", "writes", "pow"), event.values("R"))
        assertEquals(listOf("1", "FE"), event.values("N"))
        assertEquals(listOf("sfw"), event.values("t"))
        assertEquals(json, event.content)
    }

    @Test
    fun whatAStrangerCouldDoIsNotRestricted() {
        assertEquals(listOf("payment", "writes", "pow"), claims(readWorked = true).values("R"))
        assertEquals(emptyList(), claims(writeAccepted = true).values("R"))
    }

    @Test
    fun aMeasuredWallReplacesTheClaimThatThereIsNone() {
        val open = """{"limitation":{"auth_required":false}}"""
        assertEquals(listOf("!auth"), claims(open).values("R"))
        assertEquals(listOf("auth"), claims(open, arrayOf(arrayOf("R", "auth"))).values("R"))
    }
}
