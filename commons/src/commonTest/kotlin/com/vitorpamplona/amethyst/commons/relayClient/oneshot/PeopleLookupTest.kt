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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip05DnsIdentifiers.EmptyNip05Client
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Petname paths and profiles: who a name leads to, and where that person's profile is found. */
class PeopleLookupTest {
    private val me = "1".repeat(64)
    private val erin = "2".repeat(64)
    private val david = "3".repeat(64)
    private val asked = mutableListOf<Pair<HexKey, Boolean>>()

    private fun follows(vararg people: Pair<HexKey, String>): TagArray = people.map { (key, name) -> arrayOf("p", key, "", name) }.toTypedArray()

    private suspend fun walk(
        typed: String,
        stored: Map<HexKey, TagArray>,
        fresh: Map<HexKey, TagArray> = stored,
        reader: HexKey? = me,
    ) = PetnameInput.walk(
        path = PetnameInput.parseOrNull(typed)!!,
        reader = reader,
        followListOf = { key, refresh ->
            asked += key to refresh
            (if (refresh) fresh else stored)[key]
        },
        resolveNip05 = { if (it == "erin@example.com" || it == "_@example.com") erin else error("asked for $it") },
    )

    @Test
    fun everyWayOfWritingAPathIsTheSamePath() {
        val npub = NPub.create(erin)
        listOf("~/erin/david", "~erin/david", "nostr:~/erin/david", " ~erin/david/ ").forEach { assertEquals("~/erin/david", PetnameInput.parseOrNull(it)?.encode(), it) }
        listOf("~$npub/david", "~$erin/david", "nostr:~$npub/david").forEach { assertEquals("~$npub/david", PetnameInput.parseOrNull(it)?.encode(), it) }
        listOf("~", "~/", "~/er in", "~/erin//david", "~/er-in").forEach { assertNull(PetnameInput.parseOrNull(it), it) }
        assertFalse(PetnameInput.looksLikePath("erin"))
    }

    @Test
    fun aPathIsFollowedFromOneListToTheNext() =
        runTest {
            val lists = mapOf(me to follows(erin to "erin"), erin to follows(david to "david"))

            assertEquals(david, walk("~/erin/david", lists))
            assertEquals(david, walk("~erin@example.com/david", lists, reader = null))
            assertEquals(david, walk("~example.com/david", lists, reader = null))
            assertTrue(asked.none { it.second }, "stored lists that know the name are enough")
        }

    @Test
    fun aNameTheStoredListLacksIsAskedForAgain() =
        runTest {
            assertEquals(erin, walk("~/erin", stored = mapOf(me to follows()), fresh = mapOf(me to follows(erin to "erin"))))
            assertEquals(listOf(me to false, me to true), asked)
        }

    @Test
    fun theHopThatBreaksIsNamed() =
        runTest {
            val lists = mapOf(me to follows(erin to "erin"), erin to follows())

            assertContains(assertFailsWith<UnresolvedUser> { walk("~/erin/david", lists) }.message.orEmpty(), "stops at 'david'")
            assertContains(assertFailsWith<UnresolvedUser> { walk("~/erin/david", mapOf(me to follows(erin to "erin"))) }.message.orEmpty(), "no follow list found for 'erin'")
            assertContains(assertFailsWith<UnresolvedUser> { walk("~/erin", lists, reader = null) }.message.orEmpty(), "no account")
        }

    private val alice = NostrSignerInternal(KeyPair())

    @Test
    fun aProfileOnlyOnTheirOwnRelayIsFound() =
        runTest {
            val fake = FakeRelayAccess()
            val home = relay("home")
            fake.publish(relay("index"), AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(home, AdvertisedRelayType.WRITE)), alice, 100))
            fake.publish(home, alice.sign(MetadataEvent.createNew(name = "alice", createdAt = 100)))

            val found = ProfileLookup.find(fake, NamedUser(alice.pubKey), 1)

            assertEquals("alice", found.event?.contactMetaData()?.name)
            assertTrue(home in found.asked)
            assertFalse(found.fromStore)
            assertTrue(ProfileLookup.find(fake, NamedUser(alice.pubKey), 1).fromStore, "the second time it is stored")
        }

    @Test
    fun theRelaysACodeNamesAreAskedToo() =
        runTest {
            val fake = FakeRelayAccess()
            val hinted = relay("hinted")
            fake.publish(hinted, alice.sign(MetadataEvent.createNew(name = "alice", createdAt = 100)))

            assertEquals(
                "alice",
                ProfileLookup
                    .find(fake, NamedUser(alice.pubKey, setOf(hinted)), 1)
                    .event
                    ?.contactMetaData()
                    ?.name,
            )
        }

    private val noNip05 = EmptyNip05Client()

    @Test
    fun aFullProfileTakesOneRequestAndOneMoreForTheRelaysItNames() =
        runTest {
            val fake = FakeRelayAccess()
            val home = relay("home")
            fake.publish(relay("index"), AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(home, AdvertisedRelayType.WRITE)), alice, 100))
            fake.publish(home, alice.sign(MetadataEvent.createNew(name = "alice", createdAt = 100)))

            val (found, extras) = ProfileLookup.findWithExtras(fake, NamedUser(alice.pubKey), noNip05, 1)

            assertEquals("alice", found.event?.contactMetaData()?.name)
            assertEquals(setOf(home), extras.writeRelays)
            assertEquals(2, fake.requests.size)
            assertEquals(setOf(home), fake.requests[1].keys, "only what was not asked yet")
        }

    @Test
    fun someoneNobodyKnowsCostsOneRequest() =
        runTest {
            val fake = FakeRelayAccess()
            assertNull(ProfileLookup.findWithExtras(fake, NamedUser(alice.pubKey), noNip05, 1, refresh = true).first.event)
            assertEquals(1, fake.requests.size)
        }

    @Test
    fun aSearchThatHoldsAPrivateKeyIsRefused() {
        val nsec = "nsec1" + "q".repeat(58)
        assertFalse(nsec in assertFailsWith<IllegalArgumentException> { FilterInput(search = "is $nsec yours") }.message.orEmpty())
        assertTrue(UserInput.holdsPrivateKey("n" + nsec.drop(1).uppercase()))
        FilterInput(search = "what is an nsec1 key")
    }
}
