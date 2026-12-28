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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `relay checkup --remove-dead` and `relay move` decide on the list this machine held, and the
 * published one may be newer. They signed the finished old list over it, and a relay added
 * elsewhere was lost: an edit now says what to change, on whatever list is the published one.
 */
class RelayListEditTest {
    private fun relay(name: String) = RelayUrlNormalizer.normalize("wss://$name.example.com")

    private val a = relay("a")
    private val b = relay("b")
    private val dead = relay("dead")
    private val added = relay("added")

    @Test
    fun removingKeepsARelayAddedElsewhere() {
        val edit = RelayListEdit.removing(held = listOf(a, dead), wanted = listOf(a))
        assertEquals(listOf(a, added), edit(listOf(a, dead, added)))
        assertEquals(listOf(a), edit(listOf(a)), "already gone from the published list")
    }

    @Test
    fun removingNeverEmptiesTheList() {
        val edit = RelayListEdit.removing(held = listOf(a, dead), wanted = listOf(a))
        assertEquals(listOf(dead), edit(listOf(dead)))
    }

    @Test
    fun replacingKeepsARelayAddedElsewhereAndItsPlace() {
        val edit = RelayListEdit.replacing(b, replacing = a)
        assertEquals(listOf(b, added), edit(listOf(a, added)))
        assertEquals(listOf(b, added), edit(listOf(a, added, b)))
        assertEquals(listOf(added, b), edit(listOf(added)), "the old one is gone already")
        assertEquals(listOf(a, b), RelayListEdit.replacing(b, replacing = null)(listOf(a)))
    }

    // After `relay move`, the relay the user left kept the old DM list, and senders kept writing there.
    @Test
    fun aRoutingListNamesTheRelaysThatMustHearOfItsNextVersion() {
        val signer = NostrSignerSync(KeyPair())
        assertEquals(setOf(a, b), RelayListSync.advertisedIn(DmRelayListEvent.create(listOf(a, b), signer)))
        assertEquals(emptySet(), RelayListSync.advertisedIn(SearchRelayListEvent.create(listOf(a), signer)), "private lists are for the user alone")
        assertEquals(emptySet(), RelayListSync.advertisedIn(null))
    }
}
